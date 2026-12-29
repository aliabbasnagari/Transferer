package com.alinagari.transfrer_android

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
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

    private val receiver = BitGridReceiver()
    private val stabilizer = ByteStabilizer()

    private var orientation = GridDecoder.Orientation.NORMAL
    private var manualRegion: GridDecoder.Region? = null
    private var lastFrame: LumaFrameExtractor.Frame? = null
    private var lastAnalysisMs = 0L
    private var lastOverlayMs = 0L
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

        overlay.onRegionSelected = { rect ->
            val frame = lastFrame
            if (frame != null) {
                manualRegion = toLumaRegion(rect, frame)
                if (manualRegion == null) {
                    Toast.makeText(this, R.string.receive_drag_hint, Toast.LENGTH_SHORT).show()
                }
            }
        }

        findViewById<MaterialButton>(R.id.btnBack).setOnClickListener { finish() }

        findViewById<MaterialButton>(R.id.btnRotate).setOnClickListener {
            orientation = orientation.next()
            restartScan()
            Toast.makeText(this, orientationLabel(), Toast.LENGTH_SHORT).show()
        }

        findViewById<MaterialButton>(R.id.btnSelectArea).setOnClickListener { toggleManualMode() }

        torchButton.setOnClickListener { toggleTorch() }

        findViewById<MaterialButton>(R.id.btnFlip).setOnClickListener {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            torchOn = false
            restartScan()
            bindCamera()
        }

        findViewById<MaterialButton>(R.id.btnCopy).setOnClickListener { copyResult() }
        findViewById<MaterialButton>(R.id.btnShare).setOnClickListener { shareResult() }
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

        val preview = Preview.Builder().build().apply {
            setSurfaceProvider(previewView.surfaceProvider)
        }

        val analysis = ImageAnalysis.Builder()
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
    }

    private fun onFrame(proxy: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastAnalysisMs < ANALYZE_INTERVAL_MS) return
            if (receiver.state == BitGridReceiver.State.COMPLETE) return
            lastAnalysisMs = now

            val frame = LumaFrameExtractor.extract(proxy) ?: return
            lastFrame = frame
            processFrame(frame, now)
        } catch (e: Exception) {
            // A dropped or malformed frame must never kill the analysis stream.
        } finally {
            proxy.close()
        }
    }

    private fun processFrame(frame: LumaFrameExtractor.Frame, now: Long) {
        val decoded = GridDecoder.decodeFrame(
            luma = frame.luma,
            width = frame.width,
            height = frame.height,
            orientation = orientation,
            manualRegion = manualRegion
        )

        if (decoded == null) {
            if (now - lastOverlayMs > OVERLAY_INTERVAL_MS) {
                lastOverlayMs = now
                runOnUiThread {
                    overlay.highlight = false
                    overlay.regionInView = null
                }
            }
            return
        }

        if (now - lastOverlayMs > OVERLAY_INTERVAL_MS) {
            lastOverlayMs = now
            val rect = toViewRect(decoded.region, frame)
            runOnUiThread {
                overlay.regionInView = rect
                overlay.highlight = true
            }
        }

        val committed = stabilizer.accept(decoded.byte, now) ?: return
        receiver.accept(committed, now)
        receiver.watchdog(now)

        runOnUiThread { updateUi() }
    }

    private fun updateUi() {
        val snapshot = receiver.snapshot()

        when (snapshot.state) {
            BitGridReceiver.State.WAITING -> {
                statusPanel.visibility = android.view.View.VISIBLE
                resultPanel.visibility = android.view.View.GONE
                statusText.setText(R.string.receive_status_waiting)
                progressBar.progress = 0
                metaText.text = noSignalHint(snapshot)
            }

            BitGridReceiver.State.SYNCING -> {
                statusPanel.visibility = android.view.View.VISIBLE
                resultPanel.visibility = android.view.View.GONE
                statusText.text = getString(
                    R.string.receive_status_syncing,
                    snapshot.syncCount,
                    TransferProtocol.SYNC_COUNT
                )
                progressBar.progress = snapshot.syncCount * 100 / TransferProtocol.SYNC_COUNT
                metaText.text = metaLine(snapshot)
            }

            BitGridReceiver.State.HEADER,
            BitGridReceiver.State.PAYLOAD -> {
                statusPanel.visibility = android.view.View.VISIBLE
                resultPanel.visibility = android.view.View.GONE
                statusText.text = getString(
                    R.string.receive_status_receiving,
                    snapshot.receivedBytes,
                    snapshot.expectedBytes
                )
                progressBar.progress = if (snapshot.expectedBytes == 0) {
                    0
                } else {
                    snapshot.receivedBytes * 100 / snapshot.expectedBytes
                }
                metaText.text = metaLine(snapshot)
            }

            BitGridReceiver.State.CHECKSUM -> {
                statusText.setText(R.string.receive_status_verifying)
                progressBar.setIndeterminate(true)
                metaText.text = metaLine(snapshot)
            }

            BitGridReceiver.State.COMPLETE -> {
                progressBar.setIndeterminate(false)
                progressBar.progress = 100
                receivedText.text = String(snapshot.data, Charsets.UTF_8)
                statusPanel.visibility = android.view.View.GONE
                resultPanel.visibility = android.view.View.VISIBLE
            }

            BitGridReceiver.State.ERROR -> {
                progressBar.setIndeterminate(false)
                progressBar.progress = 0
                statusPanel.visibility = android.view.View.VISIBLE
                resultPanel.visibility = android.view.View.GONE
                statusText.setText(R.string.receive_status_error)
                metaText.setText(R.string.receive_checksum_error)
            }
        }
    }

    private fun noSignalHint(snapshot: BitGridReceiver.Snapshot): String {
        val idleMs = System.currentTimeMillis() - startedAtMs
        return if (snapshot.frames == 0 && idleMs > NO_SIGNAL_HINT_MS) {
            getString(R.string.receive_no_signal_hint)
        } else {
            metaLine(snapshot)
        }
    }

    private fun metaLine(snapshot: BitGridReceiver.Snapshot): String {
        return getString(R.string.receive_frames, snapshot.frames) + " · " + orientationLabel()
    }

    private fun orientationLabel(): String = when (orientation) {
        GridDecoder.Orientation.NORMAL -> getString(R.string.orientation_normal)
        GridDecoder.Orientation.ROT90 -> getString(R.string.orientation_rot90)
        GridDecoder.Orientation.ROT180 -> getString(R.string.orientation_rot180)
        GridDecoder.Orientation.ROT270 -> getString(R.string.orientation_rot270)
    }

    private fun restartScan() {
        receiver.reset()
        stabilizer.reset()
        startedAtMs = System.currentTimeMillis()
        progressBar.setIndeterminate(false)
        progressBar.progress = 0
        resultPanel.visibility = android.view.View.GONE
        statusPanel.visibility = android.view.View.VISIBLE
        updateUi()
    }

    private fun toggleManualMode() {
        val enable = !overlay.manualMode
        overlay.manualMode = enable
        if (!enable) {
            manualRegion = null
            overlay.regionInView = null
            overlay.highlight = false
        } else {
            Toast.makeText(this, R.string.receive_drag_hint, Toast.LENGTH_LONG).show()
        }
        updateSelectAreaIcon(enable)
    }

    private fun updateSelectAreaIcon(active: Boolean) {
        val button = findViewById<MaterialButton>(R.id.btnSelectArea)
        button.iconTint = ContextCompat.getColorStateList(
            this,
            if (active) R.color.success else R.color.text_primary
        )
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
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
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

    /** Camera image coordinates (display orientation) to view coordinates. */
    private fun toViewRect(region: GridDecoder.Region, frame: LumaFrameExtractor.Frame): android.graphics.Rect {
        val (scale, offsetX, offsetY) = previewMapping(frame)
        val scaleX = scale * frame.width / frame.displayWidth.toFloat()
        val scaleY = scale * frame.height / frame.displayHeight.toFloat()
        return android.graphics.Rect(
            (offsetX + region.left * scaleX).toInt(),
            (offsetY + region.top * scaleY).toInt(),
            (offsetX + region.right * scaleX).toInt(),
            (offsetY + region.bottom * scaleY).toInt()
        )
    }

    /** View coordinates back to the downscaled luminance grid used by [GridDecoder]. */
    private fun toLumaRegion(
        rect: android.graphics.Rect,
        frame: LumaFrameExtractor.Frame
    ): GridDecoder.Region? {
        val (scale, offsetX, offsetY) = previewMapping(frame)
        if (scale <= 0f) return null
        val scaleX = frame.displayWidth.toFloat() / (scale * frame.width)
        val scaleY = frame.displayHeight.toFloat() / (scale * frame.height)

        val left = (((rect.left - offsetX) * scaleX).toInt()).coerceIn(0, frame.width - 1)
        val top = (((rect.top - offsetY) * scaleY).toInt()).coerceIn(0, frame.height - 1)
        val right = (((rect.right - offsetX) * scaleX).toInt()).coerceIn(left + 1, frame.width)
        val bottom = (((rect.bottom - offsetY) * scaleY).toInt()).coerceIn(top + 1, frame.height)
        return GridDecoder.Region(left, top, right - left, bottom - top)
    }

    private fun previewMapping(frame: LumaFrameExtractor.Frame): Triple<Float, Float, Float> {
        val viewWidth = previewView.width.toFloat()
        val viewHeight = previewView.height.toFloat()
        if (viewWidth <= 0f || viewHeight <= 0f) return Triple(1f, 0f, 0f)
        val scale = min(viewWidth / frame.displayWidth, viewHeight / frame.displayHeight)
        val offsetX = (viewWidth - frame.displayWidth * scale) / 2f
        val offsetY = (viewHeight - frame.displayHeight * scale) / 2f
        return Triple(scale, offsetX, offsetY)
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        cameraProvider?.unbindAll()
        cameraExecutor?.shutdown()
        cameraExecutor = null
    }

    private companion object {
        const val ANALYZE_INTERVAL_MS = 35L
        const val OVERLAY_INTERVAL_MS = 100L
        const val NO_SIGNAL_HINT_MS = 5000L
    }
}
