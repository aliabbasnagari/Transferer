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
    private var encodedData: ByteArray? = null
    private var frameIndex = 0
    private var isSending = false

    private var frameDelayMs = DEFAULT_FRAME_DELAY_MS
    private var savedBrightness = -1f

    private val frameRunnable = object : Runnable {
        override fun run() {
            val data = encodedData ?: return
            if (!isSending) return

            if (frameIndex >= data.size) {
                finishTransfer()
                return
            }

            bitGridView.setByte(data[frameIndex])

            val percent = ((frameIndex + 1) * 100 / data.size)
            progressBar.progress = percent
            statusText.text = getString(R.string.send_status_running, percent)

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

        bitGridView.cols = GridDecoder.COLS
        bitGridView.rows = GridDecoder.ROWS
        bitGridView.idle()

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
                getString(R.string.send_bytes_count, TransferProtocol.textToBytes(inputField.text.toString()).size)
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

        encodedData = TransferProtocol.encodeMessage(TransferProtocol.textToBytes(text))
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
        bitGridView.idle()
    }

    private fun finishTransfer() {
        isSending = false
        handler.removeCallbacks(frameRunnable)
        val size = encodedData?.size ?: 0
        restoreUi()
        statusText.text = getString(R.string.send_status_done, size)
        progressBar.progress = 100
        bitGridView.idle()
    }

    private fun restoreUi() {
        setControlsEnabled(true)
        sendButton.setText(R.string.send_button)
        sendButton.setIconResource(R.drawable.ic_send)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setScreenBrightness(savedBrightness)
    }

    private fun setControlsEnabled(enabled: Boolean) {
        inputField.isEnabled = enabled
        speedGroup.isEnabled = enabled
        brightnessSwitch.isEnabled = enabled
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
        const val DELAY_SLOW_MS = 300L
        const val DEFAULT_FRAME_DELAY_MS = 180L
        const val DELAY_FAST_MS = 120L
    }
}