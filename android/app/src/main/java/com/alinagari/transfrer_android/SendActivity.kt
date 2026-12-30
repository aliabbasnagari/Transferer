package com.alinagari.transfrer_android

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText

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

    private var frameDelayMs = DEFAULT_FRAME_DELAY_MS
    private var savedBrightness = -1f

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isSending) return

            // Loops until the user stops it: the receiver picks up anything it missed.
            val index = frameIndex % frames.size
            bitGridView.setFrame(frames[index])
            progressBar.progress = (index + 1) * 100 / frames.size
            statusText.text = getString(
                R.string.send_status_running, index + 1, frames.size, frameIndex / frames.size + 1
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
        sendButton.isEnabled = hasText || isSending
        if (!isSending) {
            statusText.text = if (hasText) {
                getString(R.string.send_bytes_count, inputField.text.toString().toByteArray().size)
            } else {
                getString(R.string.send_status_idle)
            }
        }
    }

    private fun startSending() {
        val text = inputField.text?.toString().orEmpty()
        if (text.isBlank()) {
            statusText.setText(R.string.send_status_empty)
            inputField.requestFocus()
            return
        }

        val data = text.toByteArray()
        if (data.size > FrameCodec.MAX_MESSAGE_BYTES) {
            statusText.text = getString(R.string.send_status_too_long, FrameCodec.MAX_MESSAGE_BYTES)
            return
        }
        frames = FrameCodec.encodeFrames(data)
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
        for (id in intArrayOf(R.id.messageInputLayout, R.id.speedLabel, R.id.speedGroup, R.id.switchBrightness)) {
            findViewById<View>(id).visibility = visibility
        }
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