package com.alinagari.transfrer_android

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.format.DateUtils
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

class SendActivity : AppCompatActivity() {

    private lateinit var bitGridView: BitGridView
    private lateinit var inputField: TextInputEditText
    private lateinit var speedGroup: ChipGroup
    private lateinit var brightnessSwitch: MaterialSwitch
    private lateinit var sendButton: MaterialButton
    private lateinit var statusText: android.widget.TextView
    private lateinit var progressBar: LinearProgressIndicator

    private val handler = Handler(Looper.getMainLooper())
    private var frames: List<ByteArray> = emptyList()
    private var frameIndex = 0
    private var isSending = false

    /** The file being sent instead of the typed text, if any. */
    private var file: Pair<String, ByteArray>? = null
    private lateinit var gridGroup: ChipGroup

    private val pickFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) loadFile(uri)
        }

    private var frameDelayMs = DEFAULT_FRAME_DELAY_MS
    private var savedBrightness = -1f

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isSending) return

            // Loops until the user stops it: the receiver picks up anything it missed.
            val index = frameIndex % frames.size
            bitGridView.setFrame(frames[index])
            progressBar.progress = (index + 1) * 100 / frames.size
            val seconds = frames.size * frameDelayMs / 1000
            statusText.text = getString(
                R.string.send_status_running,
                index + 1, frames.size, frameIndex / frames.size + 1,
                DateUtils.formatElapsedTime(seconds)
            )

            frameIndex++
            handler.postDelayed(this, frameDelayMs)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_send)

        val root = findViewById<View>(R.id.main)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        bitGridView = findViewById(R.id.bitGridView)
        inputField = findViewById(R.id.inputField)
        speedGroup = findViewById(R.id.speedGroup)
        brightnessSwitch = findViewById(R.id.switchBrightness)
        sendButton = findViewById(R.id.sendButton)
        statusText = findViewById(R.id.statusText)
        progressBar = findViewById(R.id.progressBar)

        savedBrightness = window.attributes.screenBrightness
        gridGroup = findViewById(R.id.gridGroup)
        findViewById<View>(R.id.btnPickFile).setOnClickListener { pickFile.launch(arrayOf("*/*")) }
        findViewById<View>(R.id.btnRemoveFile).setOnClickListener { setFile(null) }

        inputField.addTextChangedListener(SimpleTextWatcher { onTextChanged() })
        speedGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isSending) return@setOnCheckedStateChangeListener
            frameDelayMs = when (checkedIds.firstOrNull()?.toInt()) {
                R.id.chipSlow -> DELAY_SLOW_MS
                R.id.chipFast -> DELAY_FAST_MS
                else -> DEFAULT_FRAME_DELAY_MS
            }
        }

        findViewById<MaterialButton>(R.id.btnBack).setOnClickListener {
            if (isSending) stopSending()
            finish()
        }

        sendButton.setOnClickListener {
            if (isSending) stopSending() else startSending()
        }

        onTextChanged()
    }

    private fun onTextChanged() {
        val hasText = !inputField.text.isNullOrBlank()
        sendButton.isEnabled = file != null || hasText || isSending
        if (isSending) return
        val selected = file
        statusText.text = when {
            selected != null -> getString(R.string.send_bytes_count, selected.second.size)
            hasText -> getString(R.string.send_bytes_count, inputField.text.toString().toByteArray().size)
            else -> getString(R.string.send_status_idle)
        }
    }

    /** Reads off the UI thread: the document may live on a slow or remote provider. */
    private fun loadFile(uri: Uri) {
        statusText.setText(R.string.send_status_loading)
        thread {
            val result = runCatching {
                val name = contentResolver
                    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    ?: "file.bin"
                val data = contentResolver.openInputStream(uri)!!.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (out.size() <= FrameCodec.MAX_CONTENT_BYTES) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
                name to data
            }
            runOnUiThread {
                val loaded = result.getOrNull()
                when {
                    loaded == null -> statusText.setText(R.string.send_status_read_failed)
                    loaded.second.size > FrameCodec.MAX_CONTENT_BYTES -> statusText.text =
                        getString(R.string.send_status_too_long, FrameCodec.MAX_CONTENT_BYTES)
                    else -> setFile(loaded)
                }
            }
        }
    }

    private fun setFile(selected: Pair<String, ByteArray>?) {
        file = selected
        findViewById<View>(R.id.fileRow).visibility = if (selected == null) View.GONE else View.VISIBLE
        findViewById<View>(R.id.messageInputLayout).visibility =
            if (selected == null) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.fileName).text = selected?.first
        // Files are large, so default to the fast grid for them.
        gridGroup.check(if (selected == null) R.id.chipStandard else R.id.chipDense)
        onTextChanged()
    }

    private fun startSending() {
        val selected = file
        val text = inputField.text?.toString().orEmpty()
        if (selected == null && text.isBlank()) {
            statusText.setText(R.string.send_status_empty)
            inputField.requestFocus()
            return
        }

        val grid = if (gridGroup.checkedChipId == R.id.chipDense) FrameCodec.DENSE else FrameCodec.STANDARD
        frames = try {
            val message = if (selected != null) {
                FrameCodec.packFile(selected.first, selected.second)
            } else {
                FrameCodec.packText(text)
            }
            FrameCodec.encodeFrames(message, grid)
        } catch (e: IllegalArgumentException) {
            statusText.text = e.message
            return
        }
        frameIndex = 0
        isSending = true

        setControlsEnabled(false)
        sendButton.setText(R.string.send_stop)
        sendButton.isEnabled = true
        sendButton.setIconResource(R.drawable.ic_close)

        progressBar.progress = 0
        progressBar.visibility = View.VISIBLE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (brightnessSwitch.isChecked) setScreenBrightness(1f)

        handler.post(frameRunnable)
    }

    private fun stopSending() {
        isSending = false
        handler.removeCallbacks(frameRunnable)
        restoreUi()
        statusText.setText(R.string.send_status_stopped)
        bitGridView.setFrame(null)
    }

    private fun restoreUi() {
        setControlsEnabled(true)
        sendButton.setText(R.string.send_button)
        sendButton.setIconResource(R.drawable.ic_send)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setScreenBrightness(savedBrightness)
    }

    /** Hidden while sending so the grid gets the screen. */
    private fun setControlsEnabled(enabled: Boolean) {
        val visibility = if (enabled) View.VISIBLE else View.GONE
        for (id in intArrayOf(
            R.id.btnPickFile, R.id.gridLabel, R.id.gridGroup,
            R.id.speedLabel, R.id.speedGroup, R.id.switchBrightness
        )) {
            findViewById<View>(id).visibility = visibility
        }
        findViewById<View>(R.id.messageInputLayout).visibility =
            if (enabled && file == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.fileRow).visibility =
            if (enabled && file != null) View.VISIBLE else View.GONE
    }

    private fun setScreenBrightness(value: Float) {
        val params = window.attributes
        params.screenBrightness = value
        window.attributes = params
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(frameRunnable)
        setScreenBrightness(savedBrightness)
    }

    private class SimpleTextWatcher(private val action: () -> Unit) :
        android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = action()
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }

    private companion object {
        const val DELAY_SLOW_MS = 350L
        const val DEFAULT_FRAME_DELAY_MS = 200L
        const val DELAY_FAST_MS = 130L
    }
}