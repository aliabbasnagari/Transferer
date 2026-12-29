package com.alinagari.transfrer_android

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {

    private lateinit var bitGridView: BitGridView
    private lateinit var inputField: EditText
    private lateinit var sendButton: Button
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var controlPanel: View

    private val handler = Handler(Looper.getMainLooper())
    private var isSending = false
    private var currentFrameIndex = 0
    private var encodedData: ByteArray? = null

    private val frameDelayMs = 150L

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isSending || encodedData == null) return

            val data = encodedData!!
            if (currentFrameIndex >= data.size) {
                stopSending()
                return
            }

            val byte = data[currentFrameIndex]
            bitGridView.setByte(byte)

            val progress = ((currentFrameIndex + 1).toFloat() / data.size * 100).toInt()
            progressBar.progress = progress
            statusText.text = "Sending: $progress% (Frame ${currentFrameIndex + 1}/${data.size})"

            currentFrameIndex++
            handler.postDelayed(this, frameDelayMs)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        bitGridView = findViewById(R.id.bitGridView)
        inputField = findViewById(R.id.inputField)
        sendButton = findViewById(R.id.sendButton)
        statusText = findViewById(R.id.statusText)
        progressBar = findViewById(R.id.progressBar)
        controlPanel = findViewById(R.id.controlPanel)

        bitGridView.cols = 2
        bitGridView.rows = 4

        sendButton.setOnClickListener {
            if (isSending) {
                stopSending()
            } else {
                startSending()
            }
        }
    }

    private fun startSending() {
        val text = inputField.text.toString()
        if (text.isEmpty()) {
            statusText.text = "Please enter text to send"
            return
        }

        val dataBytes = TransferProtocol.textToBytes(text)
        encodedData = TransferProtocol.encodeMessage(dataBytes)

        isSending = true
        currentFrameIndex = 0

        sendButton.text = "STOP"
        controlPanel.visibility = View.GONE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        statusText.text = "Sending..."
        progressBar.progress = 0
        progressBar.visibility = View.VISIBLE

        handler.post(frameRunnable)
    }

    private fun stopSending() {
        isSending = false
        handler.removeCallbacks(frameRunnable)

        sendButton.text = "SEND"
        controlPanel.visibility = View.VISIBLE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        statusText.text = "Transfer complete!"
        progressBar.progress = 100

        bitGridView.setByte(0)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(frameRunnable)
    }
}