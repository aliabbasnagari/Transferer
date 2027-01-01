package com.alinagari.transfrer_android

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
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

    private lateinit var qrView: QrView
    private lateinit var inputField: TextInputEditText
    private lateinit var speedGroup: ChipGroup
    private lateinit var sizeGroup: ChipGroup
    private lateinit var brightnessSwitch: MaterialSwitch
    private lateinit var sendButton: MaterialButton
    private lateinit var statusText: TextView
    private lateinit var progressBar: LinearProgressIndicator

    /** The running transmission; codes are built on its own thread. */
    private class Transmission(val encoder: Encoder, val delayMs: Long) {
        val thread = HandlerThread("qr-encoder").apply { start() }
        val handler = Handler(thread.looper)

        @Volatile
        var stopped = false

        fun stop() {
            stopped = true
            handler.removeCallbacksAndMessages(null)
            thread.quitSafely()
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var transmission: Transmission? = null
    private val isSending get() = transmission != null

    /** The file being sent instead of the typed text, if any. */
    private var file: Pair<String, ByteArray>? = null

    private val pickFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) loadFile(uri)
        }

    private var savedBrightness = -1f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_send)

        val root = findViewById<View>(R.id.main)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        qrView = findViewById(R.id.qrView)
        inputField = findViewById(R.id.inputField)
        speedGroup = findViewById(R.id.speedGroup)
        sizeGroup = findViewById(R.id.sizeGroup)
        brightnessSwitch = findViewById(R.id.switchBrightness)
        sendButton = findViewById(R.id.sendButton)
        statusText = findViewById(R.id.statusText)
        progressBar = findViewById(R.id.progressBar)

        savedBrightness = window.attributes.screenBrightness
        findViewById<View>(R.id.btnPickFile).setOnClickListener { pickFile.launch(arrayOf("*/*")) }
        findViewById<View>(R.id.btnRemoveFile).setOnClickListener { setFile(null) }

        inputField.addTextChangedListener(SimpleTextWatcher { onTextChanged() })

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

        val frameSize = when (sizeGroup.checkedChipId) {
            R.id.chipSmall -> FrameCodec.FRAME_SMALL
            R.id.chipLarge -> FrameCodec.FRAME_LARGE
            else -> FrameCodec.FRAME_MEDIUM
        }
        val delayMs = when (speedGroup.checkedChipId) {
            R.id.chipSlow -> DELAY_SLOW_MS
            R.id.chipFast -> DELAY_FAST_MS
            else -> DELAY_NORMAL_MS
        }
        val encoder = try {
            val message = if (selected != null) {
                FrameCodec.packFile(selected.first, selected.second)
            } else {
                FrameCodec.packText(text)
            }
            Encoder(message, frameSize)
        } catch (e: IllegalArgumentException) {
            statusText.text = e.message
            return
        }

        val started = Transmission(encoder, delayMs)
        transmission = started

        setControlsEnabled(false)
        sendButton.setText(R.string.send_stop)
        sendButton.isEnabled = true
        sendButton.setIconResource(R.drawable.ic_close)
        statusText.setText(R.string.send_status_loading)

        progressBar.progress = 0
        progressBar.visibility = View.VISIBLE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (brightnessSwitch.isChecked) setScreenBrightness(1f)

        showFrame(started, 0)
    }

    /** Builds and shows one code, then schedules the next. Loops until stopped. */
    private fun showFrame(current: Transmission, sequence: Int) {
        current.handler.post {
            if (current.stopped) return@post
            val startedAtMs = SystemClock.uptimeMillis()
            val picture = QrView.render(current.encoder.frame(sequence))
            mainHandler.post {
                if (current.stopped) return@post
                qrView.show(picture)
                updateProgress(current, sequence)
            }
            // A single code has nothing to animate.
            if (current.encoder.total > 1) {
                current.handler.postAtTime(
                    { showFrame(current, sequence + 1) }, startedAtMs + current.delayMs
                )
            }
        }
    }

    private fun updateProgress(current: Transmission, sequence: Int) {
        val total = current.encoder.total
        progressBar.progress = minOf(sequence + 1, total) * 100 / total
        statusText.text = if (total == 1) {
            getString(R.string.send_status_single)
        } else {
            getString(
                R.string.send_status_running,
                sequence + 1, total,
                DateUtils.formatElapsedTime((total * current.delayMs + 999) / 1000)
            )
        }
    }

    private fun stopSending() {
        transmission?.stop()
        transmission = null
        restoreUi()
        statusText.setText(R.string.send_status_stopped)
        qrView.show(null)
    }

    private fun restoreUi() {
        setControlsEnabled(true)
        sendButton.setText(R.string.send_button)
        sendButton.setIconResource(R.drawable.ic_send)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setScreenBrightness(savedBrightness)
    }

    /** Hidden while sending so the code gets the screen. */
    private fun setControlsEnabled(enabled: Boolean) {
        val visibility = if (enabled) View.VISIBLE else View.GONE
        for (id in intArrayOf(
            R.id.btnPickFile, R.id.sizeLabel, R.id.sizeGroup,
            R.id.speedLabel, R.id.speedGroup, R.id.switchBrightness
        )) {
            findViewById<View>(id).visibility = visibility
        }
        findViewById<View>(R.id.qrCard).visibility = if (enabled) View.GONE else View.VISIBLE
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
        transmission?.stop()
        setScreenBrightness(savedBrightness)
    }

    private class SimpleTextWatcher(private val action: () -> Unit) :
        android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = action()
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }

    private companion object {
        const val DELAY_SLOW_MS = 200L
        const val DELAY_NORMAL_MS = 100L
        const val DELAY_FAST_MS = 66L
    }
}
