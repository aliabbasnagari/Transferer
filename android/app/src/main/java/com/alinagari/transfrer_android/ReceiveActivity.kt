package com.alinagari.transfrer_android

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.util.Size
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.concurrent.thread

class ReceiveActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var overlay: DetectionOverlayView
    private lateinit var statusPanel: MaterialCardView
    private lateinit var resultPanel: MaterialCardView
    private lateinit var statusText: TextView
    private lateinit var metaText: TextView
    private lateinit var progressBar: LinearProgressIndicator
    private lateinit var receivedText: TextView
    private lateinit var torchButton: MaterialButton

    private val assembler = Assembler()
    private var content: FrameCodec.Content? = null

    private val createDocument =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri != null) saveTo(uri)
        }
    private val reader = QrReader()
    private val progress = TransferProgress()

    /** UI-thread state describing the latest camera frame. */
    private var codeSeenAtMs = 0L
    private var codeReadAtMs = 0L
    private var framesRead = 0
    private var startedAtMs = System.currentTimeMillis()

    private var camera: Camera? = null
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var torchOn = false
    private var cameraExecutor: ExecutorService? = null
    private var cameraProvider: ProcessCameraProvider? = null

    private val requestCameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCamera()
            } else {
                statusText.setText(R.string.receive_permission_title)
                metaText.setText(R.string.receive_permission_message)
                Toast.makeText(this, R.string.receive_permission_title, Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_receive)

        previewView = findViewById(R.id.previewView)
        overlay = findViewById(R.id.overlay)
        statusPanel = findViewById(R.id.statusPanel)
        resultPanel = findViewById(R.id.resultPanel)
        statusText = findViewById(R.id.statusText)
        metaText = findViewById(R.id.metaText)
        progressBar = findViewById(R.id.progressBar)
        receivedText = findViewById(R.id.receivedText)
        torchButton = findViewById(R.id.btnTorch)

        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER

        applyInsets()

        findViewById<MaterialButton>(R.id.btnBack).setOnClickListener { finish() }

        torchButton.setOnClickListener { toggleTorch() }

        findViewById<MaterialButton>(R.id.btnFlip).setOnClickListener {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            torchOn = false
            overlay.show(null, false)
            bindCamera()
        }

        findViewById<MaterialButton>(R.id.btnCopy).setOnClickListener { copyResult() }
        findViewById<MaterialButton>(R.id.btnShare).setOnClickListener { shareResult() }
        findViewById<MaterialButton>(R.id.btnSave).setOnClickListener {
            content?.name?.let { createDocument.launch(it) }
        }
        findViewById<MaterialButton>(R.id.btnScanAgain).setOnClickListener { restartScan() }

        updateUi()

        if (hasCameraPermission()) {
            startCamera()
        } else {
            requestCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun applyInsets() {
        val topBar = findViewById<android.view.View>(R.id.topBar)
        ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top + dp(8f))
            insets
        }
        for (id in intArrayOf(R.id.statusPanel, R.id.resultPanel)) {
            val panel = findViewById<android.view.View>(id)
            ViewCompat.setOnApplyWindowInsetsListener(panel) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.updatePadding(bottom = bars.bottom)
                insets
            }
        }
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        if (cameraExecutor == null) {
            cameraExecutor = Executors.newSingleThreadExecutor()
        }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                cameraProvider = future.get()
                bindCamera()
            } catch (e: Exception) {
                statusText.setText(R.string.receive_status_error)
                metaText.text = e.message
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        provider.unbindAll()

        // Both streams use 16:9 so that analysed pixels line up with the preview.
        val preview = Preview.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .build()
            )
            .build()
            .apply { surfaceProvider = previewView.surfaceProvider }

        // The default analysis size (640x480) is too coarse for the larger QR codes.
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1920, 1080),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
            .apply {
                setAnalyzer(cameraExecutor!!) { proxy -> onFrame(proxy) }
            }

        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()

        camera = try {
            provider.bindToLifecycle(this, selector, preview, analysis)
        } catch (e: Exception) {
            null
        }

        torchButton.visibility =
            if (camera?.cameraInfo?.hasFlashUnit() == true) android.view.View.VISIBLE else android.view.View.GONE
        torchOn = false
        torchButton.setIconResource(R.drawable.ic_flash_off)
        reduceExposure()
    }

    /** A lit screen easily blooms; about one stop less keeps the modules separate. */
    private fun reduceExposure() {
        val camera = camera ?: return
        val state = camera.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return
        val index = (-1f / state.exposureCompensationStep.toFloat()).roundToInt()
        camera.cameraControl.setExposureCompensationIndex(
            index.coerceIn(state.exposureCompensationRange.lower, state.exposureCompensationRange.upper)
        )
    }

    private fun onFrame(proxy: ImageProxy) {
        try {
            if (assembler.data != null) return
            val found = reader.decode(proxy)
            found?.frame?.let { if (assembler.add(it)) progress.update(assembler) }
            runOnUiThread { onDetection(found) }
        } catch (e: Exception) {
            // A dropped or malformed frame must never kill the analysis stream.
            Log.w(TAG, "Frame skipped", e)
        } finally {
            proxy.close()
        }
    }

    private fun onDetection(found: QrReader.Detection?) {
        val now = System.currentTimeMillis()
        if (found != null) {
            codeSeenAtMs = now
            if (found.frame != null) {
                codeReadAtMs = now
                framesRead++
            }
            overlay.show(toViewCorners(found.corners, found.width, found.height), found.frame != null)
        } else if (now - codeSeenAtMs > OVERLAY_HOLD_MS) {
            overlay.show(null, false)
        }
        updateUi()
    }

    private fun updateUi() {
        val message = assembler.data
        statusPanel.visibility = if (message == null) View.VISIBLE else View.GONE
        resultPanel.visibility = if (message == null) View.GONE else View.VISIBLE
        if (message != null) {
            if (content == null) showResult(message)
            overlay.show(null, false)
            return
        }

        val now = System.currentTimeMillis()
        val total = assembler.total
        val percent = if (total == 0) 0 else assembler.received * 100 / total
        // A code that changed mid-capture is normal; only report a lasting problem.
        val unreadable = now - codeSeenAtMs <= OVERLAY_HOLD_MS && now - codeReadAtMs > UNREADABLE_MS
        statusText.text = when {
            unreadable -> getString(R.string.receive_status_unreadable)
            total > 0 -> getString(R.string.receive_status_receiving, percent)
            else -> getString(R.string.receive_status_waiting)
        }
        progressBar.progress = percent
        val rate = progress.rate
        metaText.text = when {
            total > 0 && rate > 0f -> {
                val left = (total - assembler.received) * assembler.blockSize / rate
                getString(R.string.receive_speed, rate / 1024f, left.toInt() + 1)
            }
            framesRead == 0 && now - codeSeenAtMs > OVERLAY_HOLD_MS &&
                now - startedAtMs > NO_SIGNAL_HINT_MS -> getString(R.string.receive_no_signal_hint)
            else -> getString(R.string.receive_frames, framesRead)
        }
    }

    private fun showResult(message: ByteArray) {
        val result = try {
            FrameCodec.unpack(message)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Damaged message", e)
            null
        }
        // Kept even when damaged, so the panel is filled in only once.
        content = result ?: FrameCodec.Content(null, ByteArray(0))

        val name = result?.name
        receivedText.text = when {
            result == null -> getString(R.string.receive_damaged)
            name == null -> String(result.data, Charsets.UTF_8)
            else -> getString(R.string.receive_file_summary, name, result.data.size)
        }
        val kilobytes = message.size / 1024f
        findViewById<TextView>(R.id.resultLabel).text = if (progress.seconds > 0f) {
            getString(R.string.receive_result_timing, kilobytes, progress.seconds, kilobytes / progress.seconds)
        } else {
            getString(R.string.receive_result_label)
        }
        val textVisibility = if (result != null && name == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnCopy).visibility = textVisibility
        findViewById<View>(R.id.btnShare).visibility = textVisibility
        findViewById<View>(R.id.btnSave).visibility = if (name == null) View.GONE else View.VISIBLE
    }

    private fun saveTo(uri: Uri) {
        val data = content?.data ?: return
        thread {
            val saved = runCatching {
                contentResolver.openOutputStream(uri)!!.use { it.write(data) }
            }.isSuccess
            runOnUiThread {
                val message = if (saved) R.string.receive_saved else R.string.receive_save_failed
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun restartScan() {
        content = null
        assembler.reset()
        progress.reset()
        framesRead = 0
        startedAtMs = System.currentTimeMillis()
        overlay.show(null, false)
        updateUi()
    }

    private fun toggleTorch() {
        val camera = this.camera ?: return
        if (camera.cameraInfo.hasFlashUnit().not()) return
        torchOn = !torchOn
        camera.cameraControl.enableTorch(torchOn)
        torchButton.setIconResource(
            if (torchOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off
        )
    }

    private fun copyResult() {
        val text = receivedText.text.toString()
        if (text.isEmpty()) return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
        Toast.makeText(this, R.string.copy, Toast.LENGTH_SHORT).show()
    }

    private fun shareResult() {
        val text = receivedText.text.toString()
        if (text.isEmpty()) return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share)))
    }

    /** Analysed image pixels to view coordinates of the FIT_CENTER preview. */
    private fun toViewCorners(corners: FloatArray, width: Int, height: Int): FloatArray {
        val viewWidth = previewView.width.toFloat()
        val viewHeight = previewView.height.toFloat()
        val scale = min(viewWidth / width, viewHeight / height)
        val offsetX = (viewWidth - width * scale) / 2f
        val offsetY = (viewHeight - height * scale) / 2f
        // The front preview is shown mirrored while the analysed image is not.
        val mirrored = lensFacing == CameraSelector.LENS_FACING_FRONT
        return FloatArray(corners.size) { i ->
            if (i % 2 == 0) {
                val x = if (mirrored) width - corners[i] else corners[i]
                offsetX + x * scale
            } else {
                offsetY + corners[i] * scale
            }
        }
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        cameraProvider?.unbindAll()
        cameraExecutor?.shutdown()
        cameraExecutor = null
    }

    private companion object {
        const val TAG = "ReceiveActivity"
        const val OVERLAY_HOLD_MS = 500L
        const val UNREADABLE_MS = 1000L
        const val NO_SIGNAL_HINT_MS = 5000L
    }
}
