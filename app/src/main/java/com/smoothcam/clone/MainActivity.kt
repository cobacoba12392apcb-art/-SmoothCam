package com.smoothcam.clone

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.ExifInterface
import android.media.MediaCodecList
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
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import android.animation.ValueAnimator
import android.util.Range
import android.util.Size
import android.view.ScaleGestureDetector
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
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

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
    private var currentZoom = 1f
    private var zoomAnimator: ValueAnimator? = null
    private var multiTouch = false
    private lateinit var scaleDetector: ScaleGestureDetector
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private val photoExecutor = Executors.newSingleThreadExecutor()
    private var photoBusy = false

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
        // Cubit dua jari = zoom, swipe = ganti mode, tap = fokus
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val cam = camera ?: return false
                val state = cam.cameraInfo.zoomState.value ?: return false
                zoomAnimator?.cancel()
                currentZoom = (currentZoom * detector.scaleFactor).coerceIn(state.minZoomRatio, state.maxZoomRatio)
                cam.cameraControl.setZoomRatio(currentZoom)
                return true
            }
        })
        binding.viewFinder.setOnTouchListener { v, event ->
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    multiTouch = false
                    downX = event.x
                    downY = event.y
                    downTime = event.eventTime
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    multiTouch = true
                }
                MotionEvent.ACTION_UP -> {
                    if (!multiTouch) {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        val dt = event.eventTime - downTime
                        if (abs(dx) > 150 && dt < 600) {
                            setMode(modeIndex + if (dx < 0) 1 else -1)
                        } else if (abs(dx) < 30 && abs(dy) < 30) {
                            focusAt(event.x, event.y)
                        }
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

            // Info kamera yang sedang dipakai, untuk mengecek fitur mana yang didukung hardware
            val camInfo: CameraInfo? = cameraSelector.filter(provider.availableCameraInfos).firstOrNull()

            // Preview: stabilisasi video (EIS), hanya dipasang kalau didukung driver kamera
            val eisOn = stabilizerOn && supports(
                camInfo, CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES,
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            )
            val previewBuilder = Preview.Builder()
            Camera2Interop.Extender(previewBuilder).setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (eisOn) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
            val preview = previewBuilder.build().also { it.setSurfaceProvider(binding.viewFinder.surfaceProvider) }

            // Coba kualitas maksimal dulu. Kalau HP menolak kombinasinya, jatuh ke setelan lama (foto 1080p, video FHD).
            try {
                bindUseCases(provider, preview, camInfo, eisOn, highQuality = true)
            } catch (e: Exception) {
                try {
                    bindUseCases(provider, preview, camInfo, eisOn, highQuality = false)
                } catch (e2: Exception) {
                    Toast.makeText(this, "Error: ${e2.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindUseCases(provider: ProcessCameraProvider, preview: Preview, camInfo: CameraInfo?, eisOn: Boolean, highQuality: Boolean) {
        val ic = buildImageCapture(camInfo, highQuality)
        val vc = buildVideoCapture(camInfo, eisOn, highQuality)
        provider.unbindAll()
        camera = provider.bindToLifecycle(this, cameraSelector, preview, ic, vc)
        imageCapture = ic
        videoCapture = vc
        currentZoom = 1f
    }

    // Foto: resolusi terbesar yang didukung HP, JPEG quality 100, noise reduction dan edge enhancement mode FAST.
    // Setiap setting hanya dipasang kalau HP mendukungnya, supaya kamera tidak gagal jalan.
    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildImageCapture(camInfo: CameraInfo?, highQuality: Boolean): ImageCapture {
        val resolution = if (highQuality) {
            ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
                .build()
        } else {
            ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                )
                .build()
        }
        val icBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(resolution)
            .setJpegQuality(100)
        val icExt = Camera2Interop.Extender(icBuilder)
        icExt.setCaptureRequestOption(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        icExt.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
        if (supports(camInfo, CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES,
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
            icExt.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        if (supports(camInfo, CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES,
                CameraMetadata.NOISE_REDUCTION_MODE_FAST)) {
            icExt.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_FAST)
        }
        if (supports(camInfo, CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES,
                CameraMetadata.EDGE_MODE_FAST)) {
            icExt.setCaptureRequestOption(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_FAST)
        }
        if (supports(camInfo, CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES,
                CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)) {
            icExt.setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
            )
        }
        if (supports(camInfo, CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION,
                CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
            icExt.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
            )
        }
        return icBuilder.build()
    }

    // Video: 1080p, 60fps, bitrate setinggi mungkin, EIS ON, continuous autofocus.
    // Nilai EIS dan AF sengaja SAMA dengan yang dipakai Preview / ImageCapture supaya tidak bentrok antar use case.
    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildVideoCapture(camInfo: CameraInfo?, eisOn: Boolean, highQuality: Boolean): VideoCapture<Recorder> {
        val recorderBuilder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.higherQualityOrLowerThan(Quality.HD)))
        if (highQuality) recorderBuilder.setTargetVideoEncodingBitRate(maxVideoBitrate())
        val vcBuilder = VideoCapture.Builder(recorderBuilder.build())
        if (highQuality) vcBuilder.setTargetFrameRate(Range(60, 60))
        val vcExt = Camera2Interop.Extender(vcBuilder)
        vcExt.setCaptureRequestOption(
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            if (eisOn) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
        )
        if (supports(camInfo, CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES,
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
            vcExt.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        return vcBuilder.build()
    }

    // Bitrate tertinggi yang didukung encoder H.264 di HP ini, dibatasi 100 Mbps. Ubah angka batas kalau mau lebih besar.
    private fun maxVideoBitrate(): Int {
        val cap = 100_000_000
        return try {
            val upper = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals("video/avc", ignoreCase = true) } }
                .maxOfOrNull { it.getCapabilitiesForType("video/avc").videoCapabilities.bitrateRange.upper }
            (upper ?: cap).coerceAtMost(cap)
        } catch (e: Exception) {
            50_000_000
        }
    }

    // Cek apakah hardware kamera mendukung nilai tertentu. Kalau info tidak tersedia, dianggap tidak didukung.
    @OptIn(ExperimentalCamera2Interop::class)
    private fun supports(info: CameraInfo?, key: CameraCharacteristics.Key<IntArray>, value: Int): Boolean {
        if (info == null) return false
        val modes = Camera2CameraInfo.from(info).getCameraCharacteristic(key) ?: return false
        return modes.contains(value)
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
        val end = z.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        if (end != z) {
            Toast.makeText(this, "Zoom ${z}× tidak didukung, memakai ${"%.1f".format(end)}×", Toast.LENGTH_SHORT).show()
        }
        // Zoom berubah bertahap supaya tidak patah-patah
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(currentZoom, end).apply {
            duration = 300
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                currentZoom = v
                cam.cameraControl.setZoomRatio(v)
            }
            start()
        }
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

    // Foto: HDR 3 frame (-2, 0, +2 EV) lalu digabung, lalu di-sharpen. Kalau HP tidak support exposure compensation,
    // atau hdr = false (Live Photo), cukup 1 frame lalu tetap di-sharpen.
    private fun takePhoto(hdr: Boolean = true) {
        val imgCap = imageCapture ?: return
        if (photoBusy) return
        photoBusy = true

        val cam = camera
        val name = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val mainExec = ContextCompat.getMainExecutor(this)
        val bracket = if (hdr) hdrExposureIndexes(cam) else null
        val originalEv = cam?.cameraInfo?.exposureState?.exposureCompensationIndex ?: 0
        val steps: List<Int?> = bracket ?: listOf(null)   // null = jangan ubah exposure
        val frames = mutableListOf<File>()

        fun restoreEv() {
            if (bracket != null) cam?.cameraControl?.setExposureCompensationIndex(originalEv)
        }

        fun fail() {
            restoreEv()
            frames.forEach { it.delete() }
            photoBusy = false
            Toast.makeText(this, "Gagal", Toast.LENGTH_SHORT).show()
        }

        fun finish() {
            restoreEv()
            photoExecutor.execute { processAndSave(frames, name) }
        }

        fun shoot(i: Int) {
            if (i >= steps.size) { finish(); return }
            val ev = steps[i]
            val go = {
                val file = File(cacheDir, "frame_${name}_$i.jpg")
                frames.add(file)
                imgCap.takePicture(
                    ImageCapture.OutputFileOptions.Builder(file).build(),
                    mainExec,
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(results: ImageCapture.OutputFileResults) { shoot(i + 1) }
                        override fun onError(exc: ImageCaptureException) { fail() }
                    }
                )
            }
            if (ev != null && cam != null) {
                // Tunggu exposure baru benar-benar terpasang, plus jeda singkat supaya AE stabil
                cam.cameraControl.setExposureCompensationIndex(ev).addListener({
                    Handler(Looper.getMainLooper()).postDelayed({ go() }, 150)
                }, mainExec)
            } else {
                go()
            }
        }
        shoot(0)
    }

    // Index exposure compensation untuk -2 EV, 0, +2 EV. null kalau HP tidak support.
    private fun hdrExposureIndexes(cam: Camera?): List<Int>? {
        val state = cam?.cameraInfo?.exposureState ?: return null
        if (!state.isExposureCompensationSupported) return null
        val step = state.exposureCompensationStep.toFloat()
        if (step <= 0f) return null
        val range = state.exposureCompensationRange
        val under = (-2f / step).roundToInt().coerceIn(range.lower, range.upper)
        val over = (2f / step).roundToInt().coerceIn(range.lower, range.upper)
        if (under >= 0 || over <= 0) return null
        return listOf(under, 0, over)
    }

    // Jalan di thread background: gabung frame, sharpen, simpan ke galeri.
    // Kalau gagal (misal memori habis), simpan frame tengah apa adanya supaya foto tidak hilang.
    private fun processAndSave(frames: List<File>, name: String) {
        val merged = File(cacheDir, "merged_$name.jpg")
        var saved = false
        try {
            fuseAndSharpen(frames, merged)
            saveToGallery(merged, name)
            saved = true
        } catch (t: Throwable) {
            try {
                saveToGallery(frames[frames.size / 2], name)
                saved = true
            } catch (t2: Throwable) {
            }
        } finally {
            frames.forEach { it.delete() }
            merged.delete()
        }
        runOnUiThread {
            photoBusy = false
            Toast.makeText(this, if (saved) "Foto Tersimpan" else "Gagal", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveToGallery(file: File, name: String) {
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_$name")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
            ?: throw IllegalStateException("Gagal membuat file di galeri")
        contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    // Gabung frame (exposure fusion: tiap piksel diberi bobot sesuai seberapa "pas" terangnya), lalu sharpen, lalu JPEG 100.
    // Diproses per pita baris supaya tidak butuh memori sebesar 3 foto penuh.
    // Kalau resolusi sensor terlalu besar untuk heap aplikasi, hasil gabungan diturunkan 2x per sisi.
    @Suppress("DEPRECATION")
    private fun fuseAndSharpen(files: List<File>, out: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(files[0].absolutePath, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        require(srcW > 0 && srcH > 0) { "Ukuran foto tidak terbaca" }

        val maxPixels = (Runtime.getRuntime().maxMemory() * 0.30 / 4).toLong()
        var sample = 1
        while ((srcW / sample).toLong() * (srcH / sample) > maxPixels) sample *= 2
        val w = srcW / sample
        val h = srcH / sample
        val n = files.size

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val decoders = ArrayList<BitmapRegionDecoder>()
        try {
            for (f in files) {
                val d = BitmapRegionDecoder.newInstance(f.absolutePath, false)
                    ?: throw IllegalStateException("Decoder gagal dibuat")
                decoders.add(d)
                if (d.width != srcW || d.height != srcH) throw IllegalStateException("Ukuran frame tidak sama")
            }

            val lut = FloatArray(256) {
                val l = it / 255f
                exp(-((l - 0.5f) * (l - 0.5f)) / (2f * 0.2f * 0.2f)) + 0.001f
            }
            val bandRows = (1_000_000 / w).coerceIn(16, 256)
            val px = Array(n) { IntArray(w * bandRows) }
            val fused = IntArray(w * bandRows)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            var y = 0
            while (y < h) {
                val rows = minOf(bandRows, h - y)
                val rect = Rect(0, y * sample, w * sample, (y + rows) * sample)
                for (k in 0 until n) {
                    val b = decoders[k].decodeRegion(rect, opts) ?: throw IllegalStateException("Decode pita gagal")
                    if (b.width != w || b.height != rows) {
                        b.recycle()
                        throw IllegalStateException("Ukuran pita tidak cocok")
                    }
                    b.getPixels(px[k], 0, w, 0, 0, w, rows)
                    b.recycle()
                }
                val count = w * rows
                if (n == 1) {
                    System.arraycopy(px[0], 0, fused, 0, count)
                } else {
                    for (i in 0 until count) {
                        var sr = 0f; var sg = 0f; var sb = 0f; var sw = 0f
                        for (k in 0 until n) {
                            val p = px[k][i]
                            val r = (p shr 16) and 0xFF
                            val g = (p shr 8) and 0xFF
                            val b = p and 0xFF
                            val wt = lut[(r * 77 + g * 150 + b * 29) shr 8]
                            sr += r * wt; sg += g * wt; sb += b * wt; sw += wt
                        }
                        val rr = (sr / sw).toInt().coerceIn(0, 255)
                        val gg = (sg / sw).toInt().coerceIn(0, 255)
                        val bb = (sb / sw).toInt().coerceIn(0, 255)
                        fused[i] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
                    }
                }
                result.setPixels(fused, 0, w, 0, y, w, rows)
                y += rows
            }
        } catch (t: Throwable) {
            result.recycle()
            throw t
        } finally {
            decoders.forEach { it.recycle() }
        }

        try {
            sharpen(result)
            FileOutputStream(out).use { result.compress(Bitmap.CompressFormat.JPEG, 100, it) }
        } finally {
            result.recycle()
        }

        // Orientasi dari frame asli dipindah ke hasil gabungan
        val orientation = try {
            ExifInterface(files[files.size / 2].absolutePath).getAttribute(ExifInterface.TAG_ORIENTATION)
        } catch (e: Exception) {
            null
        }
        if (orientation != null) {
            try {
                ExifInterface(out.absolutePath).apply {
                    setAttribute(ExifInterface.TAG_ORIENTATION, orientation)
                    saveAttributes()
                }
            } catch (e: Exception) {
            }
        }
    }

    // Sharpen ringan 3x3, diproses per pita dan langsung di bitmap yang sama (tanpa salinan penuh).
    private fun sharpen(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        if (w < 3 || h < 3) return
        val amt = 80                    // kekuatan, skala 256 (80 = sekitar 0,31)
        val center = 256 + 4 * amt
        val bandRows = (1_000_000 / w).coerceIn(16, 512)
        var prev = IntArray(w)          // baris asli tepat di atas pita
        var lastOrig = IntArray(w)
        val cur = IntArray(w * bandRows)
        val next = IntArray(w)
        val res = IntArray(w * bandRows)

        var y = 0
        while (y < h) {
            val rows = minOf(bandRows, h - y)
            bmp.getPixels(cur, 0, w, 0, y, w, rows)
            val hasBelow = y + rows < h
            if (hasBelow) bmp.getPixels(next, 0, w, 0, y + rows, w, 1)
            if (y == 0) System.arraycopy(cur, 0, prev, 0, w)
            System.arraycopy(cur, (rows - 1) * w, lastOrig, 0, w)

            for (r in 0 until rows) {
                for (x in 0 until w) {
                    val i = r * w + x
                    val c = cur[i]
                    val l = cur[if (x > 0) i - 1 else i]
                    val rt = cur[if (x < w - 1) i + 1 else i]
                    val u = if (r > 0) cur[i - w] else prev[x]
                    val d = if (r < rows - 1) cur[i + w] else if (hasBelow) next[x] else c
                    val rr = sharpChannel(c, l, rt, u, d, 16, center, amt)
                    val gg = sharpChannel(c, l, rt, u, d, 8, center, amt)
                    val bb = sharpChannel(c, l, rt, u, d, 0, center, amt)
                    res[i] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
                }
            }
            bmp.setPixels(res, 0, w, 0, y, w, rows)
            val tmp = prev; prev = lastOrig; lastOrig = tmp
            y += rows
        }
    }

    private fun sharpChannel(c: Int, l: Int, r: Int, u: Int, d: Int, shift: Int, center: Int, amt: Int): Int {
        val v = (center * ((c shr shift) and 0xFF) -
                amt * (((l shr shift) and 0xFF) + ((r shr shift) and 0xFF) + ((u shr shift) and 0xFF) + ((d shr shift) and 0xFF))) shr 8
        return if (v < 0) 0 else if (v > 255) 255 else v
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
        takePhoto(hdr = false)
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

    override fun onDestroy() {
        super.onDestroy()
        photoExecutor.shutdown()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun allPermissionsGranted() = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }
}
