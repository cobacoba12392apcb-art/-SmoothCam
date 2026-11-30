package com.smoothcam.clone

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import android.util.Size
import androidx.appcompat.app.AlertDialog
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.smoothcam.clone.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var gridOverlay: GridOverlayView
    private lateinit var zoomBar: LinearLayout

    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var camera: Camera? = null
    private var activeRecording: Recording? = null
    private var cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    private var modeIndex = 1          // 0 = Video, 1 = Photo, 2 = Pro (sementara seperti Photo), 3 = Live Photo
    private var isRecordingVideo = false
    private var isLivePhoto = false
    private var torchOn = false
    private var timerSeconds = 0
    private var stabilizerOn = true
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Grid di atas preview, di bawah panel kontrol
        gridOverlay = GridOverlayView(this).apply { visibility = View.GONE }
        (binding.root as ViewGroup).addView(
            gridOverlay, 1,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        // Panel cinematic belum punya fungsi, jadi disembunyikan dulu
        binding.panelCinematic.visibility = View.GONE

        buildZoomBar()
        binding.btnTrack.setImageResource(android.R.drawable.ic_menu_recent_history)

        // Swipe kiri-kanan = ganti mode, tap = fokus
        binding.viewFinder.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downTime = event.eventTime
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    val dt = event.eventTime - downTime
                    if (abs(dx) > 150 && dt < 600) {
                        setMode(modeIndex + if (dx < 0) 1 else -1)
                    } else if (abs(dx) < 30 && abs(dy) < 30) {
                        focusAt(event.x, event.y)
                    }
                    v.performClick()
                }
            }
            true
        }

        if (allPermissionsGranted()) startCamera() else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), 10)
        }

        setMode(1)

        binding.btnShutter.setOnClickListener {
            if (timerSeconds > 0 && activeRecording == null) {
                Toast.makeText(this, "Mulai dalam $timerSeconds detik", Toast.LENGTH_SHORT).show()
                Handler(Looper.getMainLooper()).postDelayed({ doCapture() }, timerSeconds * 1000L)
            } else {
                doCapture()
            }
        }

        binding.modeVideo.setOnClickListener { setMode(0) }
        binding.modePhoto.setOnClickListener { setMode(1) }
        binding.modePro.setOnClickListener { setMode(2) }
        binding.modeCine.setOnClickListener { setMode(3) }

        binding.btnFlip.setOnClickListener {
            cameraSelector = if (cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            torchOn = false
            startCamera()
        }

        binding.btnFlash.setOnClickListener { toggleTorch() }

        binding.btnGrid.setOnClickListener {
            gridOverlay.visibility = if (gridOverlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        binding.btnTrack.setOnClickListener { cycleTimer() }
        binding.btnSettings.setOnClickListener { showSettings() }
    }

    // Dipanggil setelah user menjawab dialog izin. Tanpa ini, kamera tidak jalan sampai app dibuka ulang.
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10) {
            if (allPermissionsGranted()) startCamera()
            else Toast.makeText(this, "Izin kamera dan mikrofon dibutuhkan", Toast.LENGTH_LONG).show()
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()

            // Stabilisasi video bawaan HP (EIS). Kalau driver kamera tidak mendukung, nilai ini diabaikan.
            val previewBuilder = Preview.Builder()
            Camera2Interop.Extender(previewBuilder).setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (stabilizerOn) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
            val preview = previewBuilder.build().also { it.setSurfaceProvider(binding.viewFinder.surfaceProvider) }

            // Foto dan video dibatasi di 1080p
            val resolution = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                )
                .build()
            val ic = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(resolution)
                .build()
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.higherQualityOrLowerThan(Quality.HD)))
                .build()
            val vc = VideoCapture.withOutput(recorder)
            imageCapture = ic
            videoCapture = vc

            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, cameraSelector, preview, ic, vc)
            } catch (e: Exception) {
                Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    // ---------- Mode: tombol dan swipe kiri-kanan ----------

    private fun setMode(index: Int) {
        modeIndex = ((index % 4) + 4) % 4
        isRecordingVideo = modeIndex == 0
        isLivePhoto = modeIndex == 3

        val tvs = listOf(binding.modeVideo, binding.modePhoto, binding.modePro, binding.modeCine)
        tvs.forEachIndexed { i, tv ->
            tv.setTextColor(ContextCompat.getColor(this, if (i == modeIndex) R.color.accent_yellow else R.color.text_sub))
        }

        val label = if (modeIndex == 2) "Pro belum tersedia, memakai Photo" else "Mode " + listOf("Video", "Photo", "Pro", "Live Photo")[modeIndex]
        Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
    }

    private fun doCapture() {
        when {
            isRecordingVideo -> if (activeRecording != null) stopRecording() else startVideo()
            isLivePhoto -> takeLivePhoto()
            else -> takePhoto()
        }
    }

    // ---------- Zoom, resolusi, timer ----------

    private fun buildZoomBar() {
        val container = binding.modeSelector.parent as ConstraintLayout
        zoomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            id = View.generateViewId()
        }
        for (z in listOf(0.6f, 1f, 2f, 3f, 5f)) {
            zoomBar.addView(chip(if (z < 1f) "0,6×" else "${z.toInt()}×") { setZoom(z) })
        }

        val lp = ConstraintLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomToTop = binding.modeSelector.id
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            bottomMargin = dp(12)
        }
        container.addView(zoomBar, lp)
    }

    private fun chip(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
        textSize = 12f
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setBackgroundResource(R.drawable.bg_glass)
        setOnClickListener { onClick() }
    }

    private fun setZoom(z: Float) {
        val cam = camera ?: return
        val state = cam.cameraInfo.zoomState.value ?: return
        val ratio = z.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        if (ratio != z) {
            Toast.makeText(this, "Zoom ${z}× tidak didukung, memakai ${"%.1f".format(ratio)}×", Toast.LENGTH_SHORT).show()
        }
        cam.cameraControl.setZoomRatio(ratio)
    }

    private fun showSettings() {
        val options = arrayOf("Stabilisasi video bawaan HP")
        val checked = booleanArrayOf(stabilizerOn)
        AlertDialog.Builder(this)
            .setTitle("Pengaturan")
            .setMultiChoiceItems(options, checked) { _, _, isChecked -> stabilizerOn = isChecked }
            .setPositiveButton("Simpan") { _, _ -> startCamera() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun cycleTimer() {
        timerSeconds = when (timerSeconds) {
            0 -> 3
            3 -> 10
            else -> 0
        }
        Toast.makeText(this, if (timerSeconds == 0) "Timer mati" else "Timer $timerSeconds detik", Toast.LENGTH_SHORT).show()
    }

    // ---------- Fokus dan flash ----------

    private fun focusAt(x: Float, y: Float) {
        val cam = camera ?: return
        val point = binding.viewFinder.meteringPointFactory.createPoint(x, y)
        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    private fun toggleTorch() {
        val cam = camera ?: return
        if (!cam.cameraInfo.hasFlashUnit()) {
            Toast.makeText(this, "Kamera ini tidak punya flash", Toast.LENGTH_SHORT).show()
            return
        }
        torchOn = !torchOn
        cam.cameraControl.enableTorch(torchOn)
    }

    // ---------- Foto dan video ----------

    private fun takePhoto() {
        val imgCap = imageCapture ?: return
        val name = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val cv = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_$name"); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg") }
        val output = ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv).build()
        imgCap.takePicture(output, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(results: ImageCapture.OutputFileResults) { Toast.makeText(this@MainActivity, "Foto Tersimpan", Toast.LENGTH_SHORT).show() }
            override fun onError(exc: ImageCaptureException) { Toast.makeText(this@MainActivity, "Gagal", Toast.LENGTH_SHORT).show() }
        })
    }

    private fun startVideo() {
        val vidCap = videoCapture ?: return
        val name = "VID_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val cv = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4") }
        val output = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(cv).build()

        activeRecording = vidCap.output.prepareRecording(this, output)
            .withAudioEnabled()
            .start(ContextCompat.getMainExecutor(this)) { event ->
                if (event is VideoRecordEvent.Start) {
                    Toast.makeText(this, "Merekam...", Toast.LENGTH_SHORT).show()
                }
            }
    }

    private fun takeLivePhoto() {
        takePhoto()
        val vidCap = videoCapture ?: return
        val name = "LIVE_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val cv = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4") }
        val output = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(cv).build()

        activeRecording = vidCap.output.prepareRecording(this, output)
            .withAudioEnabled()
            .start(ContextCompat.getMainExecutor(this)) { event ->
                if (event is VideoRecordEvent.Start) {
                    Handler(Looper.getMainLooper()).postDelayed({
                        activeRecording?.stop()
                        activeRecording = null
                    }, 1500)
                }
            }
    }

    private fun stopRecording() {
        activeRecording?.stop()
        activeRecording = null
        Toast.makeText(this, "Video Tersimpan", Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun allPermissionsGranted() = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }
}
