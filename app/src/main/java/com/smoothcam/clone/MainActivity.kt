package com.smoothcam.clone

import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.view.GestureDetector
import android.Manifest
import android.animation.ValueAnimator
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.media.MediaCodecList
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.TextureView
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.smoothcam.clone.databinding.ActivityMainBinding
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Kamera memakai Camera2 API murni (tanpa CameraX).
 * Preview: TextureView (id viewFinder).
 * Foto: ImageReader JPEG. Video: MediaRecorder + Surface. Live Photo: video 1,5 dtk + foto di sesi yang sama.
 */
class MainActivity : AppCompatActivity(), TextureView.SurfaceTextureListener {
    private lateinit var binding: ActivityMainBinding
    private lateinit var gridOverlay: GridOverlayView
    private lateinit var zoomBar: LinearLayout
    private lateinit var scaleDetector: ScaleGestureDetector
    private lateinit var cameraManager: CameraManager

    // Thread
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val photoExecutor = Executors.newSingleThreadExecutor()

    // Camera2
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var requestBuilder: CaptureRequest.Builder? = null
    private var characteristics: CameraCharacteristics? = null

    // Mode DAYLIGHT HD: aktif otomatis kalau cahaya terang (lux tinggi), mati kalau redup
    private var lux = 0f
    private var daylight = false
    private var lastIso = 100
    private var lastExposureNs = 1_000_000L
    private val sensorManager by lazy { getSystemService(SENSOR_SERVICE) as SensorManager }
    private val lightListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            lux = event.values[0]
            val nowDay = if (daylight) lux >= 2500f else lux >= 5000f
            if (nowDay != daylight) {
                daylight = nowDay
                mainHandler.post { updateRepeating() }
            }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    // Catat ISO dan shutter yang dipilih AE, dipakai untuk membatasi ISO saat memotret di tempat redup
    private val repeatCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { lastIso = it }
            result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { lastExposureNs = it }
        }
    }
    private var previewSurface: Surface? = null
    private var imageReader: ImageReader? = null
    private var sensorOrientation = 90
    private var previewSize = Size(1920, 1080)
    private var photoSize = Size(1920, 1080)
    private var videoSize = Size(1920, 1080)
    private var safeMode = false          // dipakai kalau kombinasi resolusi ditolak HP
    private var cameraFront = false
    private var zoomRatio = 1f
    private var zoomAnimator: ValueAnimator? = null
    private var torchOn = false
    private var targetFps = 30
    private var recFps = 30
    private var transformToasted = false
    private val stripViews = mutableListOf<TextView>()

    private companion object {
        const val MODE_VIDEO = 0
        const val MODE_PHOTO = 1
        const val MODE_LIVE = 3
        const val MODE_SLOMO = 4
        const val MODE_CINE = 5
        const val VIDEO_BITRATE = 12_000_000
        val stripModes = listOf(MODE_SLOMO, MODE_CINE, MODE_VIDEO, MODE_PHOTO, MODE_LIVE)
        val stripLabels = listOf("SLO-MO", "CINEMATIC", "VIDEO", "PHOTO", "Foto Live")
    }

    // Rekaman
    private var mediaRecorder: MediaRecorder? = null
    private var recordPfd: ParcelFileDescriptor? = null
    private var recordUri: Uri? = null
    private var recordLive = false
    private var isRecording = false

    // Foto
    private var photoBusy = false
    private var pendingPhotoName: String? = null
    private var pendingFlip = false
    private var lastPhotoUri: Uri? = null

    // Mode dan pengaturan
    private var modeIndex = 1             // 0 = Video, 1 = Photo, 2 = Pro (sementara seperti Photo), 3 = Live Photo
    private var timerSeconds = 0
    private var stabilizerOn = true
    private var watermarkOn = false
    private var mirrorFrontPreview = true
    private var mirrorFrontPhoto = true
    private var fpsChip: TextView? = null
    private val filterNames = listOf("Normal", "Dramatis Sejuk", "Hangat", "Vivid", "Hitam Putih", "Vintage", "Daun")
    private var filterIndex = 0
    private var filterBar: HorizontalScrollView? = null
    private val filterChips = mutableListOf<TextView>()

    // Gestur
    private var multiTouch = false
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop by lazy { ViewConfiguration.get(this@MainActivity).scaledTouchSlop }

    // ---------- Siklus hidup ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        cameraManager = getSystemService(CAMERA_SERVICE) as CameraManager

        // Grid di atas preview, di bawah panel kontrol
        gridOverlay = GridOverlayView(this).apply { visibility = View.GONE }
        (binding.root as ViewGroup).addView(
            gridOverlay, 1,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        binding.panelCinematic.visibility = View.GONE

        binding.viewFinder.surfaceTextureListener = this
        buildZoomBar()
        binding.btnTrack.setImageResource(android.R.drawable.ic_menu_recent_history)
        setupGalleryButton()
        setupGestures()

        binding.btnShutter.setOnClickListener {
            if (timerSeconds > 0 && !isRecording) {
                toast("Mulai dalam $timerSeconds detik")
                mainHandler.postDelayed({ doCapture() }, timerSeconds * 1000L)
            } else {
                doCapture()
            }
        }
        buildModeStrip()
        buildDynamicIsland()
        attachPress(binding.btnShutter)
        attachPress(binding.btnFlip)
        attachPress(binding.imgGallery)

        binding.btnFlip.setOnClickListener {
            if (isRecording) { toast("Stop rekam dulu"); return@setOnClickListener }
            cameraFront = !cameraFront
            torchOn = false
            zoomRatio = 1f
            reopenCamera()
        }
        binding.btnFlash.setOnClickListener { toggleTorch() }
        binding.btnGrid.setOnClickListener {
            gridOverlay.visibility = if (gridOverlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        binding.btnTrack.setOnClickListener { cycleTimer() }
        binding.btnSettings.setOnClickListener { showSettings() }

        setMode(1)
        if (!allPermissionsGranted()) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), 10)
        }
    }

    override fun onResume() {
        super.onResume()
        startCameraThread()
        sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)?.let {
            sensorManager.registerListener(lightListener, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        if (binding.viewFinder.isAvailable) openCamera()
    }

    override fun onPause() {
        sensorManager.unregisterListener(lightListener)
        if (isRecording) finishRecording(keep = true)
        closeCamera()
        stopCameraThread()
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        photoExecutor.shutdown()
    }

    // Dipanggil setelah user menjawab dialog izin
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10) {
            if (allPermissionsGranted()) openCamera()
            else toast("Izin kamera dan mikrofon dibutuhkan")
        }
    }

    // ---------- TextureView ----------

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        previewSurface = Surface(st)
        openCamera()
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        configureTransform()
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        closeCamera()
        previewSurface?.release()
        previewSurface = null
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    // ---------- Thread kamera ----------

    private fun startCameraThread() {
        if (cameraThread != null) return
        val t = HandlerThread("Camera2").also { it.start() }
        cameraThread = t
        cameraHandler = Handler(t.looper)
    }

    private fun stopCameraThread() {
        cameraThread?.quitSafely()
        try { cameraThread?.join() } catch (e: InterruptedException) { }
        cameraThread = null
        cameraHandler = null
    }

    private fun toast(msg: String) {
        mainHandler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }

    private fun stamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun allPermissionsGranted() = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    // ---------- Buka kamera dan sesi ----------

    private fun openCamera() {
        val handler = cameraHandler ?: return
        if (!allPermissionsGranted() || previewSurface == null || cameraDevice != null) return

        val wantFacing = if (cameraFront) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = try {
            cameraManager.cameraIdList.firstOrNull {
                cameraManager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == wantFacing
            }
        } catch (e: CameraAccessException) {
            null
        }
        if (id == null) {
            toast("Kamera tidak ditemukan")
            return
        }

        val ch = cameraManager.getCameraCharacteristics(id)
        characteristics = ch
        sensorOrientation = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: run {
            toast("Konfigurasi kamera tidak terbaca")
            return
        }

        // Preview 1080p, foto resolusi tertinggi 16:9, video sampai 4K (1080p kalau mode aman)
        val photoMaxW = if (safeMode) 3840 else Int.MAX_VALUE
        val photoMaxH = if (safeMode) 2160 else Int.MAX_VALUE
        previewSize = chooseSize(map.getOutputSizes(SurfaceTexture::class.java), 1920, 1080) ?: Size(1920, 1080)
        photoSize = chooseSize(map.getOutputSizes(ImageFormat.JPEG), photoMaxW, photoMaxH) ?: Size(1920, 1080)
        videoSize = chooseSize(
            map.getOutputSizes(MediaRecorder::class.java),
            1920,
            1080
        ) ?: Size(1920, 1080)

        binding.viewFinder.surfaceTexture?.setDefaultBufferSize(previewSize.width, previewSize.height)
        configureTransform()
        updatePreviewMirror()

        imageReader?.close()
        imageReader = ImageReader.newInstance(photoSize.width, photoSize.height, ImageFormat.JPEG, 3).also {
            it.setOnImageAvailableListener(onPhotoAvailable, handler)
        }

        try {
            cameraManager.openCamera(id, deviceCallback, handler)
        } catch (e: Exception) {
            toast("Gagal membuka kamera: ${e.message}")
        }
    }

    private fun reopenCamera() {
        closeCamera()
        openCamera()
    }

    private fun closeCamera() {
        try { captureSession?.close() } catch (e: Exception) { }
        captureSession = null
        requestBuilder = null
        cameraDevice?.close()
        cameraDevice = null
        imageReader?.close()
        imageReader = null
        characteristics = null
    }

    private val deviceCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(camera: CameraDevice) {
            cameraDevice = camera
            createSession(null)
        }

        override fun onDisconnected(camera: CameraDevice) {
            camera.close()
            cameraDevice = null
        }

        override fun onError(camera: CameraDevice, error: Int) {
            camera.close()
            cameraDevice = null
            toast("Kamera error ($error)")
        }
    }

    // Sesi berisi: preview + ImageReader foto (+ recorder saat merekam).
    // onReady dipanggil di main thread setelah sesi siap dan preview berjalan.
    private fun createSession(recorderSurface: Surface?, onReady: (() -> Unit)? = null) {
        val device = cameraDevice ?: return
        val preview = previewSurface ?: return
        val reader = imageReader ?: return
        val ch = characteristics ?: return
        val handler = cameraHandler ?: return

        try { captureSession?.close() } catch (e: Exception) { }
        captureSession = null

        val builder = try {
            device.createCaptureRequest(
                if (recorderSurface != null) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
            )
        } catch (e: CameraAccessException) {
            toast("Kamera error")
            return
        }
        builder.addTarget(preview)
        if (recorderSurface != null) builder.addTarget(recorderSurface)
        requestBuilder = builder

        val targets = if (recorderSurface == null || recordLive) listOfNotNull(preview, reader.surface, recorderSurface)
            else listOfNotNull(preview, recorderSurface)
        try {
            device.createCaptureSession(targets, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    captureSession = session
                    try {
                        applySettings(builder, ch)
                        session.setRepeatingRequest(builder.build(), repeatCallback, handler)
                    } catch (e: Exception) {
                        toast("Gagal memulai preview")
                        return
                    }
                    if (onReady != null) mainHandler.post(onReady)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    // Kombinasi resolusi ditolak HP: coba lagi dengan mode aman (resolusi lebih kecil)
                    if (!safeMode) {
                        safeMode = true
                        mainHandler.post { reopenCamera() }
                    } else {
                        toast("Kamera tidak bisa dinyalakan di HP ini")
                    }
                }
            }, handler)
        } catch (e: Exception) {
            toast("Gagal membuat sesi kamera")
        }
    }

    // Terapkan ulang pengaturan ke request berulang (zoom, flash, fps, dll.)
    private fun updateRepeating() {
        val session = captureSession ?: return
        val builder = requestBuilder ?: return
        val ch = characteristics ?: return
        applySettings(builder, ch)
        try {
            session.setRepeatingRequest(builder.build(), repeatCallback, cameraHandler)
        } catch (e: Exception) {
        }
    }

    // ---------- Pengaturan Camera2 ----------

    // Dipaksa hanya kalau HP mendukung nilainya, supaya kamera tidak gagal jalan.
    private fun applySettings(b: CaptureRequest.Builder, ch: CameraCharacteristics) {
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        if (daylight) {
            // DAYLIGHT HD: ISO 125 dan shutter 1/1500 dikunci
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            b.set(CaptureRequest.SENSOR_SENSITIVITY,
                ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.clamp(125) ?: 125)
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME,
                ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.clamp(666_666L) ?: 666_666L)
        } else {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
        }
        // PRO CAMERA ENGINE: gunakan kontrol otomatis yang benar-benar tersedia di sensor.
        setIfSupported(b, ch, CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES,
            CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        setIfSupported(b, ch, CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES,
            CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)

        // Photo/video denoise dan edge processing: HIGH_QUALITY hanya dipasang jika didukung.
        // Jangan mematikan noise reduction pada daylight; sensor kecil tetap bisa menghasilkan noise.
        setIfSupported(b, ch, CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES,
            CaptureRequest.NOISE_REDUCTION_MODE,
            if (daylight) CameraMetadata.NOISE_REDUCTION_MODE_OFF else CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
        setIfSupported(b, ch, CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES,
            CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY)
        setIfSupported(b, ch, CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES,
            CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)

        // Saat merekam gunakan EIS bila tersedia. Untuk foto/preview gunakan OIS bila tersedia.
        val recordingVideo = mediaRecorder != null
        setIfSupported(b, ch, CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION,
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
            if (!recordingVideo && stabilizerOn) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
            else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        setIfSupported(b, ch, CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES,
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            if (recordingVideo && stabilizerOn) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        if (ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
            b.set(CaptureRequest.FLASH_MODE,
                if (torchOn) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF)
        }
        pickFpsRange(ch, if (mediaRecorder != null) recFps else targetFps)?.let { b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        applyZoom(b, ch)
    }

    private fun supports(ch: CameraCharacteristics, key: CameraCharacteristics.Key<IntArray>, value: Int): Boolean =
        ch.get(key)?.contains(value) == true

    private fun setIfSupported(
        b: CaptureRequest.Builder,
        ch: CameraCharacteristics,
        key: CameraCharacteristics.Key<IntArray>,
        reqKey: CaptureRequest.Key<Int>,
        value: Int
    ) {
        if (supports(ch, key, value)) b.set(reqKey, value)
    }

    private fun pickFpsRange(ch: CameraCharacteristics, fps: Int): Range<Int>? =
        ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.filter { it.upper == fps }
            ?.maxByOrNull { it.lower }

    // Ukuran terbesar dengan rasio yang diminta, di bawah batas maksimum
    private fun chooseSize(choices: Array<Size>?, maxW: Int, maxH: Int, ratio: Float = 16f / 9f): Size? {
        val all = choices ?: return null
        val sameRatio = all.filter { abs(it.width.toFloat() / it.height - ratio) < 0.02f }
        val pool: List<Size> = if (sameRatio.isNotEmpty()) sameRatio else all.toList()
        return pool.filter { it.width <= maxW && it.height <= maxH }.maxByOrNull { it.width.toLong() * it.height }
            ?: pool.minByOrNull { it.width.toLong() * it.height }
    }

    // Transform preview untuk layar portrait: buffer kamera diputar sesuai orientasi layar, isi layar tanpa distorsi
    private fun configureTransform() {
        val view = binding.viewFinder
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        if (vw == 0f || vh == 0f) return
        val displayDeg = windowManager.defaultDisplay.rotation * 90
        // Rumus resmi Camera2: belakang = sensor - rotasi layar, depan = sensor + rotasi layar
        val rawRot = if (cameraFront) (sensorOrientation + displayDeg) % 360
                     else (sensorOrientation - displayDeg + 360) % 360
        // Uji di HP: rot 90 dan 270 sama-sama meleset 90 derajat ke arah berlawanan, jadi yang benar di tengah (0 untuk belakang)
        // Belakang sudah benar (rot 0). Depan terbalik 180 derajat dari uji, jadi ditambah 180
        val rot = if (cameraFront) (rawRot + 90) % 360 else (rawRot - 90 + 360) % 360
        val bw = previewSize.width.toFloat()
        val bh = previewSize.height.toFloat()
        val sx = vw / bw   // cara TextureView meregangkan buffer ke layar
        val sy = vh / bh
        val swapped = rot == 90 || rot == 270
        val rw = if (swapped) bh else bw
        val rh = if (swapped) bw else bh
        val s = max(vw / rw, vh / rh)  // isi layar penuh tanpa distorsi
        val cx = vw / 2f
        val cy = vh / 2f
        val m = Matrix()
        m.postTranslate(-cx, -cy)
        m.postScale(1f / sx, 1f / sy)
        m.postRotate(rot.toFloat())
        m.postScale(s, s)
        m.postTranslate(cx, cy)
        view.setTransform(m)
        if (!transformToasted) {
            transformToasted = true
            toast("DEBUG rot=$rot sensor=$sensorOrientation layar=$displayDeg view=${vw.toInt()}x${vh.toInt()} buf=${previewSize.width}x${previewSize.height} depan=$cameraFront")
        }
    }

    private fun updatePreviewMirror() {
        binding.viewFinder.scaleX = if (cameraFront && mirrorFrontPreview) -1f else 1f
    }

    // ---------- Zoom ----------

    private fun zoomRange(): Pair<Float, Float> {
        val ch = characteristics ?: return 1f to 1f
        if (Build.VERSION.SDK_INT >= 30) {
            ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.let { return it.lower to it.upper }
        }
        return 1f to (ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f)
    }

    private fun applyZoom(b: CaptureRequest.Builder, ch: CameraCharacteristics) {
        if (Build.VERSION.SDK_INT >= 30 && ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) != null) {
            b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
            return
        }
        // Fallback: perbesar dengan memotong area sensor
        val active = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val z = zoomRatio.coerceAtLeast(1f)
        val cw = (active.width() / z).toInt()
        val chh = (active.height() / z).toInt()
        val left = active.left + (active.width() - cw) / 2
        val top = active.top + (active.height() - chh) / 2
        b.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cw, top + chh))
    }

    private fun setZoom(target: Float) {
        val (lo, hi) = zoomRange()
        val end = target.coerceIn(lo, hi)
        if (end != target) toast("Zoom ${"%.1f".format(target)}× tidak didukung, memakai ${"%.1f".format(end)}×")
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(zoomRatio, end).apply {
            duration = 300
            addUpdateListener {
                zoomRatio = it.animatedValue as Float
                updateRepeating()
            }
            start()
        }
    }

    // ---------- Fokus, flash, fps, timer ----------

    private fun focusAt(x: Float, y: Float) {
        val ch = characteristics ?: return
        val session = captureSession ?: return
        val builder = requestBuilder ?: return
        val active = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val view = binding.viewFinder
        if (view.width == 0 || view.height == 0) return

        var nx = x / view.width
        val ny = y / view.height
        if (cameraFront && mirrorFrontPreview) nx = 1f - nx
        // Pemetaan titik layar (portrait) ke koordinat sensor
        val (sx, sy) = when (sensorOrientation) {
            90 -> ny to 1f - nx
            270 -> 1f - ny to nx
            else -> nx to ny
        }
        val half = (min(active.width(), active.height()) * 0.08f).toInt()
        val cx = (active.left + sx * active.width()).toInt()
        val cy = (active.top + sy * active.height()).toInt()
        val left = (cx - half).coerceIn(active.left, active.right - 2 * half)
        val top = (cy - half).coerceIn(active.top, active.bottom - 2 * half)
        val regions = arrayOf(MeteringRectangle(left, top, half * 2, half * 2, MeteringRectangle.METERING_WEIGHT_MAX))
        try {
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, regions)
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, regions)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            session.capture(builder.build(), null, cameraHandler)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
            updateRepeating()
        } catch (e: Exception) {
        }
    }

    private fun toggleTorch() {
        val ch = characteristics ?: return
        if (ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) != true) {
            toast("Kamera ini tidak punya flash")
            return
        }
        torchOn = !torchOn
        updateRepeating()
    }

    // Tombol fps: 30 <-> 60. Berlaku mulai sesi berikutnya.
    private fun cycleFps() {
        if (isRecording) { toast("Stop rekam dulu"); return }
        val next = if (targetFps == 30) 60 else 30
        val ch = characteristics
        if (ch != null && pickFpsRange(ch, next) == null) {
            toast("$next fps tidak didukung HP ini")
            return
        }
        targetFps = next
        fpsChip?.text = "${targetFps}fps"
        updateRepeating()
        toast("Video $targetFps fps")
    }

    private fun cycleTimer() {
        timerSeconds = when (timerSeconds) {
            0 -> 3
            3 -> 10
            else -> 0
        }
        toast(if (timerSeconds == 0) "Timer mati" else "Timer $timerSeconds detik")
    }

    // ---------- Tombol shutter ----------

    private fun doCapture() {
        when (modeIndex) {
            MODE_VIDEO, MODE_SLOMO, MODE_CINE -> if (isRecording) finishRecording(keep = true) else startRecording(live = false)
            MODE_LIVE -> if (!isRecording) startRecording(live = true)
            else -> takePhoto()
        }
    }

    // ---------- Foto ----------

    private val onPhotoAvailable = ImageReader.OnImageAvailableListener { reader ->
        val image = reader.acquireLatestImage() ?: return@OnImageAvailableListener
        val bytes = try {
            val buf = image.planes[0].buffer
            ByteArray(buf.remaining()).also { buf.get(it) }
        } finally {
            image.close()
        }
        val name = pendingPhotoName ?: stamp()
        val flip = pendingFlip
        photoExecutor.execute { processPhoto(bytes, name, flip) }
    }

    private fun takePhoto() {
        if (photoBusy) return
        if (captureSession == null) {
            toast("Kamera belum siap")
            return
        }
        photoBusy = true
        pendingPhotoName = stamp()
        pendingFlip = cameraFront && mirrorFrontPhoto
        captureStill()
    }

    // Foto JPEG dari ImageReader. Orientasi dan mirror dikerjakan sendiri (bukan EXIF).
    private fun captureStill() {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val reader = imageReader ?: return
        val ch = characteristics ?: return
        try {
            val req = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                applySettings(this, ch)
                if (!daylight && lastIso > 800) {
                    val maxExp = ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.upper ?: lastExposureNs
                    set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                    set(CaptureRequest.SENSOR_SENSITIVITY, 800)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, (lastExposureNs * lastIso / 800L).coerceAtMost(maxExp))
                }
                set(CaptureRequest.JPEG_QUALITY, 100.toByte())
                set(CaptureRequest.JPEG_ORIENTATION, 0)
            }.build()
            session.capture(req, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, f: CaptureFailure) {
                    mainHandler.post { photoBusy = false }
                    toast("Gagal mengambil foto")
                }
            }, cameraHandler)
        } catch (e: Exception) {
            mainHandler.post { photoBusy = false }
            toast("Gagal mengambil foto")
        }
    }

    // Jalan di thread background: decode, rotasi, mirror, sharpen, filter, watermark, simpan.
    private fun processPhoto(jpeg: ByteArray, name: String, flip: Boolean) {
        val fileName = "IMG_$name.jpg"
        var uri: Uri? = null
        try {
            uri = try {
                saveProcessed(jpeg, fileName, flip)
            } catch (t: Throwable) {
                null
            }
            // Kalau pemrosesan gagal (misal memori habis), simpan JPEG asli supaya foto tidak hilang
            if (uri == null) {
                uri = insertMedia(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, fileName, "image/jpeg", "Pictures/SmoothCam") {
                    it.write(jpeg)
                }
            }
        } finally {
            val saved = uri
            mainHandler.post {
                photoBusy = false
                if (saved != null) {
                    lastPhotoUri = saved
                    try {
                        binding.imgGallery.setImageURI(saved)
                    } catch (e: Exception) {
                    }
                    toast("Foto Tersimpan")
                } else {
                    toast("Gagal menyimpan foto")
                }
            }
        }
    }

    private fun saveProcessed(jpeg: ByteArray, fileName: String, flip: Boolean): Uri? {
        val bmp = decodeUpright(jpeg, flip)
        try {
            // PHOTO ENHANCER pipeline: edge-aware denoise -> exposure/contrast -> natural sharpening.
            // Semua pemrosesan dilakukan pada foto hasil sensor, bukan sekadar preview UI.
            reduceImageNoise(bmp)
            correctPhotoExposure(bmp)
            sharpen(bmp)
            applyFilter(bmp)
            if (watermarkOn) drawWatermark(bmp)
            return insertMedia(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, fileName, "image/jpeg", "Pictures/SmoothCam") { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 100, out)
            }
        } finally {
            bmp.recycle()
        }
    }

    /**
     * Edge-aware denoise ringan per baris. Pixel yang berbeda jauh dari pusat dianggap tepi
     * sehingga tidak ikut dirata-ratakan. Pemrosesan per baris menghindari alokasi array 8MP.
     */
    private fun reduceImageNoise(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        if (w < 3 || h < 3) return
        val previous = IntArray(w)
        val current = IntArray(w)
        val next = IntArray(w)
        val output = IntArray(w)
        bmp.getPixels(previous, 0, w, 0, 0, w, 1)
        bmp.getPixels(current, 0, w, 0, 1, w, 1)

        for (y in 1 until h - 1) {
            bmp.getPixels(next, 0, w, 0, y + 1, w, 1)
            System.arraycopy(current, 0, output, 0, w)
            for (x in 1 until w - 1) {
                val center = current[x]
                val centerLuma = (((center shr 16) and 255) * 30 +
                    ((center shr 8) and 255) * 59 + (center and 255) * 11) / 100
                var sumR = ((center shr 16) and 255) * 5
                var sumG = ((center shr 8) and 255) * 5
                var sumB = (center and 255) * 5
                var weight = 5
                for (n in 0 until 8) {
                    val neighbor = when (n) {
                        0 -> previous[x - 1]; 1 -> previous[x]; 2 -> previous[x + 1]
                        3 -> current[x - 1]; 4 -> current[x + 1]
                        5 -> next[x - 1]; 6 -> next[x]; else -> next[x + 1]
                    }
                    val luma = (((neighbor shr 16) and 255) * 30 +
                        ((neighbor shr 8) and 255) * 59 + (neighbor and 255) * 11) / 100
                    if (kotlin.math.abs(luma - centerLuma) <= 22) {
                        sumR += (neighbor shr 16) and 255
                        sumG += (neighbor shr 8) and 255
                        sumB += neighbor and 255
                        weight++
                    }
                }
                output[x] = Color.rgb(sumR / weight, sumG / weight, sumB / weight)
            }
            bmp.setPixels(output, 0, w, 0, y, w, 1)
            System.arraycopy(current, 0, previous, 0, w)
            System.arraycopy(next, 0, current, 0, w)
        }
    }

    /** Koreksi exposure konservatif berdasarkan sampling luminance; tidak mengangkat bayangan ekstrem. */
    private fun correctPhotoExposure(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        if (w < 2 || h < 2) return
        var total = 0L
        var samples = 0
        val stepX = max(1, w / 48)
        val stepY = max(1, h / 48)
        var y = stepY / 2
        while (y < h) {
            var x = stepX / 2
            while (x < w) {
                val c = bmp.getPixel(x, y)
                val lum = (((c shr 16) and 255) * 30 + ((c shr 8) and 255) * 59 + (c and 255) * 11) / 100
                total += lum
                samples++
                x += stepX
            }
            y += stepY
        }
        if (samples == 0) return
        val average = total.toFloat() / samples
        val exposureGain = when {
            average < 55f -> 1.05f
            average < 85f -> 1.08f
            average < 112f -> 1.04f
            average > 205f -> 0.97f
            else -> 1.0f
        }
        val contrast = 1.035f
        val scale = contrast * exposureGain
        val offset = 128f * (1f - contrast)
        if (kotlin.math.abs(scale - 1f) < 0.005f) return
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, false) ?: return
        try {
            val matrix = ColorMatrix(floatArrayOf(
                scale, 0f, 0f, 0f, offset,
                0f, scale, 0f, 0f, offset,
                0f, 0f, scale, 0f, offset,
                0f, 0f, 0f, 1f, 0f
            ))
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(matrix) }
            Canvas(bmp).drawBitmap(copy, 0f, 0f, paint)
        } finally {
            copy.recycle()
        }
    }

    // Putar sesuai orientasi sensor (mode portrait), lalu cerminkan kalau kamera depan
    private fun decodeUpright(jpeg: ByteArray, flip: Boolean): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        // Batas memori: kalau foto terlalu besar untuk heap, diturunkan dengan inSampleSize
        val maxPixels = (Runtime.getRuntime().maxMemory() * 0.30 / 4).toLong()
        var sample = 1
        while ((bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > maxPixels) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts)
            ?: throw IllegalStateException("Foto tidak bisa di-decode")
        val m = Matrix().apply {
            postRotate(sensorOrientation.toFloat())
            if (flip) postScale(-1f, 1f)
        }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        return out
    }

    // ---------- Rekaman video dan Live Photo ----------

    private fun startRecording(live: Boolean) {
        if (isRecording || cameraDevice == null) return
        mediaRecorder?.release()
        mediaRecorder = null

        val stamp = stamp()
        val prefix = if (live) "LIVE_" else "VID_"
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$prefix$stamp.mp4")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/SmoothCam")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)
        if (uri == null) {
            toast("Gagal membuat file video")
            return
        }
        val pfd = try {
            contentResolver.openFileDescriptor(uri, "rw")
        } catch (e: Exception) {
            null
        }
        if (pfd == null) {
            contentResolver.delete(uri, null, null)
            toast("Gagal membuka file video")
            return
        }

        val slomo = modeIndex == MODE_SLOMO
        val slomoFps = if (slomo && characteristics?.let { pickFpsRange(it, 60) } != null) 60 else 30
        if (slomo && slomoFps == 30) toast("HP tidak dukung 60fps, SLO-MO 30fps")
        recFps = if (slomo) slomoFps else targetFps
        val recSize = if (slomo) Size(1280, 720) else videoSize
        val withAudio = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        val rec = MediaRecorder()
        try {
            // Urutan setter penting: sumber dulu, lalu format output, baru encoder
            if (withAudio) rec.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setOutputFile(pfd.fileDescriptor)
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            rec.setVideoEncodingBitRate(VIDEO_BITRATE)
            rec.setVideoFrameRate(recFps)
            rec.setVideoSize(recSize.width, recSize.height)
            rec.setOrientationHint(sensorOrientation)
            if (withAudio) {
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                rec.setAudioEncodingBitRate(192_000)
                rec.setAudioSamplingRate(48_000)
                rec.setAudioChannels(2)
            }
            rec.prepare()
        } catch (e: Exception) {
            rec.release()
            pfd.close()
            contentResolver.delete(uri, null, null)
            toast("Perekaman tidak didukung: ${e.message}")
            return
        }

        mediaRecorder = rec
        recordPfd = pfd
        recordUri = uri
        recordLive = live
        createSession(rec.surface, onReady = {
            try {
                rec.start()
                isRecording = true
                if (live) {
                    // Live Photo: foto diambil di tengah video 1,5 dtk, dalam sesi yang sama
                    mainHandler.postDelayed({ takePhoto() }, 300)
                    mainHandler.postDelayed({ if (isRecording) finishRecording(keep = true) }, 1800)
                } else {
                    toast("Merekam...")
                    showIsland("● Merekam", big = true)
                }
            } catch (e: Exception) {
                finishRecording(keep = false)
                toast("Gagal mulai merekam")
            }
        })
    }

    // Stop rekam, lalu kembali ke sesi preview. keep = false membuang file (misal rekaman gagal).
    private fun finishRecording(keep: Boolean) {
        var ok = keep
        mediaRecorder?.let { rec ->
            try { rec.stop() } catch (e: Exception) { ok = false }
            try { rec.release() } catch (e: Exception) { }
        }
        mediaRecorder = null
        try { recordPfd?.close() } catch (e: Exception) { }
        recordPfd = null
        val uri = recordUri
        recordUri = null
        isRecording = false
        if (uri != null) {
            if (ok) markFinished(uri) else contentResolver.delete(uri, null, null)
        }
        createSession(null)
        if (ok) toast(if (recordLive) "Live Photo tersimpan" else "Video Tersimpan")
        showIsland(if (ok) "✓ Tersimpan" else "Gagal menyimpan", big = false)
    }

    // Bitrate tertinggi yang didukung encoder H.264 di HP ini, dibatasi 100 Mbps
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

    // ---------- Penyimpanan ke galeri (MediaStore) ----------

    private fun insertMedia(
        collection: Uri,
        name: String,
        mime: String,
        dir: String,
        write: (OutputStream) -> Unit
    ): Uri? {
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = contentResolver.insert(collection, cv) ?: return null
        return try {
            contentResolver.openOutputStream(uri)?.use(write) ?: throw IllegalStateException("Output tidak terbuka")
            markFinished(uri)
            uri
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            null
        }
    }

    private fun markFinished(uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
    }

    // Thumbnail di kiri bawah: klik untuk membuka foto terakhir di galeri
    private fun setupGalleryButton() {
        binding.imgGallery.setOnClickListener {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(lastPhotoUri ?: MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(intent)
            } catch (e: Exception) {
                toast("Galeri tidak ditemukan")
            }
        }
    }

    // ---------- Gestur: geser kiri-kanan = ganti mode, cubit = zoom, tap = fokus ----------

    private fun setupGestures() {
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val (lo, hi) = zoomRange()
                zoomAnimator?.cancel()
                zoomRatio = (zoomRatio * d.scaleFactor).coerceIn(lo, hi)
                updateRepeating()
                return true
            }
        })
        binding.viewFinder.setOnTouchListener { v, event ->
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    multiTouch = false
                    dragging = false
                    downX = event.x
                    downY = event.y
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                    pageViews().forEach { it.animate().cancel() }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    multiTouch = true
                    if (dragging) {
                        dragging = false
                        resetPage(animated = false)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(event)
                    if (!multiTouch && !scaleDetector.isInProgress) {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (!dragging && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.5f) dragging = true
                        if (dragging) followFinger(dx)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    velocityTracker?.addMovement(event)
                    if (dragging) {
                        velocityTracker?.computeCurrentVelocity(1000)
                        finishSwipe(event.x - downX, velocityTracker?.xVelocity ?: 0f)
                    } else if (!multiTouch && abs(event.x - downX) < 30 && abs(event.y - downY) < 30) {
                        focusAt(event.x, event.y)
                    }
                    dragging = false
                    velocityTracker?.recycle()
                    velocityTracker = null
                    v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) resetPage(animated = true)
                    dragging = false
                    velocityTracker?.recycle()
                    velocityTracker = null
                }
            }
            true
        }
    }

    private fun pageViews(): List<View> = listOf(binding.viewFinder, gridOverlay)

    private fun followFinger(dx: Float) {
        val w = binding.viewFinder.width.toFloat().coerceAtLeast(1f)
        val offset = dx.coerceIn(-w * 0.5f, w * 0.5f) * 0.6f
        val fade = 1f - min(abs(offset) / w, 0.4f)
        pageViews().forEach {
            it.translationX = offset
            it.alpha = fade
        }
    }

    private fun finishSwipe(dx: Float, vx: Float) {
        val w = binding.viewFinder.width.toFloat().coerceAtLeast(1f)
        val far = abs(dx) > w * 0.2f || abs(vx) > 900f
        if (!far) {
            resetPage(animated = true)
            return
        }
        val dir = if (dx < 0) 1 else -1
        stepMode(dir)
        pageViews().forEach {
            it.translationX = dir * w * 0.35f
            it.alpha = 0.4f
            it.animate().translationX(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    private fun resetPage(animated: Boolean) {
        pageViews().forEach {
            if (animated) {
                it.animate().translationX(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
            } else {
                it.translationX = 0f
                it.alpha = 1f
            }
        }
    }

    // ---------- Mode ----------

    private fun buildModeStrip() {
        val strip = binding.modeSelector
        strip.removeAllViews()
        // Liquid glass: kaca tipis, highlight di tepi atas
        strip.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x55FFFFFF, 0x22FFFFFF)
        ).apply {
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), 0x66FFFFFF)
        }
        stripViews.clear()
        stripLabels.forEach { label ->
            val tv = TextView(this).apply {
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            stripViews.add(tv)
            strip.addView(tv)
        }
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val idx = stripViews.indexOfFirst { e.x >= it.left && e.x <= it.right }
                if (idx >= 0) setMode(stripModes[idx])
                return true
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null || abs(vx) < abs(vy) || abs(e2.x - e1.x) < dp(30)) return false
                stepMode(if (vx < 0) 1 else -1)
                return true
            }
        })
        strip.setOnTouchListener { _, e -> detector.onTouchEvent(e) }
        refreshModeStrip()
    }

    // ---------- Dynamic Island (status di atas layar) ----------

    private var island: TextView? = null
    private val islandHide = Runnable { hideIsland() }

    private fun buildDynamicIsland() {
        val container = binding.modeSelector.parent as ConstraintLayout
        val tv = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(8), dp(18), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(30).toFloat()
                setColor(0xFF000000.toInt())
            }
            alpha = 0f
            visibility = View.GONE
            id = View.generateViewId()
        }
        val lp = ConstraintLayout.LayoutParams(
            ConstraintLayout.LayoutParams.WRAP_CONTENT, ConstraintLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            topMargin = dp(8)
        }
        container.addView(tv, lp)
        island = tv
    }

    private fun showIsland(text: String, big: Boolean) {
        val tv = island ?: return
        mainHandler.removeCallbacks(islandHide)
        tv.text = text
        tv.visibility = View.VISIBLE
        tv.animate().cancel()
        tv.scaleX = if (big) 0.85f else 0.7f
        tv.scaleY = tv.scaleX
        tv.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(320).setInterpolator(OvershootInterpolator(1.4f)).start()
        // Rekaman tetap tampil sampai berhenti, notifikasi lain hilang sendiri
        if (!big) mainHandler.postDelayed(islandHide, 2200)
    }

    private fun hideIsland() {
        val tv = island ?: return
        tv.animate().cancel()
        tv.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).setDuration(220)
            .withEndAction { tv.visibility = View.GONE }.start()
    }

    // Efek tekan: tombol mengecil sedikit saat ditekan, kembali saat dilepas.
    // Tidak mengganggu klik, karena listener mengembalikan false.
    private fun attachPress(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(180)
                        .setInterpolator(OvershootInterpolator(2f)).start()
            }
            false
        }
    }

    private fun refreshModeStrip() {
        val pill = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(0x33FFC107)
        }
        stripModes.forEachIndexed { i, mode ->
            val tv = stripViews.getOrNull(i) ?: return@forEachIndexed
            val sel = mode == modeIndex
            tv.setTextColor(ContextCompat.getColor(this, if (sel) R.color.accent_yellow else R.color.text_sub))
            tv.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tv.background = if (sel) pill else null
            val scale = if (sel) 1.08f else 1f
            tv.animate().scaleX(scale).scaleY(scale).setDuration(180).start()
        }
    }

    private fun setMode(mode: Int) {
        if (isRecording) {
            toast("Stop rekam dulu")
            return
        }
        modeIndex = mode
        refreshModeStrip()
        toast(
            when (mode) {
                MODE_SLOMO -> "SLO-MO 720p 60fps"
                MODE_CINE -> "CINEMATIC: rekam video, blur menyusul"
                MODE_VIDEO -> "VIDEO 1080p 30fps"
                MODE_LIVE -> "Foto Live"
                else -> "PHOTO"
            }
        )
    }

    private fun stepMode(dir: Int) {
        val pos = stripModes.indexOf(modeIndex).coerceAtLeast(0)
        val next = (pos + dir).coerceIn(0, stripModes.lastIndex)
        if (next != pos) setMode(stripModes[next])
    }

    // ---------- Bar zoom, fps, dan filter ----------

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
        fpsChip = chip("30fps") { cycleFps() }
        zoomBar.addView(fpsChip)
        zoomBar.addView(chip("Filter") { toggleFilterBar() })

        val lp = ConstraintLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomToTop = binding.modeSelector.id
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            bottomMargin = dp(12)
        }
        container.addView(zoomBar, lp)

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        filterNames.forEachIndexed { i, name ->
            val tv = chip(name) { selectFilter(i) }
            filterChips.add(tv)
            bar.addView(tv)
        }
        val scroll = HorizontalScrollView(this).apply {
            visibility = View.GONE
            isHorizontalScrollBarEnabled = false
            addView(bar)
        }
        filterBar = scroll
        val filterLp = ConstraintLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomToTop = zoomBar.id
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            bottomMargin = dp(8)
        }
        container.addView(scroll, filterLp)
        highlightFilter()
    }

    private fun toggleFilterBar() {
        val bar = filterBar ?: return
        bar.visibility = if (bar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun selectFilter(i: Int) {
        filterIndex = i
        highlightFilter()
        toast("Filter: ${filterNames[i]}")
    }

    private fun highlightFilter() {
        filterChips.forEachIndexed { i, tv ->
            tv.setTextColor(ContextCompat.getColor(this, if (i == filterIndex) R.color.accent_yellow else R.color.text_sub))
        }
    }

    private fun chip(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
        textSize = 12f
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setBackgroundResource(R.drawable.bg_glass)
        setOnClickListener { onClick() }
    }

    // ---------- Pengaturan ----------

    private fun showSettings() {
        val options = arrayOf(
            "Stabilisasi video",
            "Watermark SmoothCam di foto",
            "Balik preview kamera depan",
            "Balik foto kamera depan"
        )
        val checked = booleanArrayOf(stabilizerOn, watermarkOn, mirrorFrontPreview, mirrorFrontPhoto)
        AlertDialog.Builder(this)
            .setTitle("Pengaturan")
            .setMultiChoiceItems(options, checked) { _, which, isChecked ->
                when (which) {
                    0 -> stabilizerOn = isChecked
                    1 -> watermarkOn = isChecked
                    2 -> mirrorFrontPreview = isChecked
                    else -> mirrorFrontPhoto = isChecked
                }
            }
            .setPositiveButton("Simpan") { _, _ ->
                updatePreviewMirror()
                updateRepeating()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ---------- Pemrosesan gambar foto ----------

    // Filter warna diterapkan ke hasil foto (bukan preview)
    private fun applyFilter(bmp: Bitmap) {
        val cm = when (filterIndex) {
            1 -> ColorMatrix(floatArrayOf(1.05f, 0f, 0f, 0f, 0f, 0f, 1.02f, 0f, 0f, 0f, 0f, 0f, 1.15f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            2 -> ColorMatrix(floatArrayOf(1.08f, 0f, 0f, 0f, 6f, 0f, 1.02f, 0f, 0f, 0f, 0f, 0f, 0.92f, 0f, -4f, 0f, 0f, 0f, 1f, 0f))
            3 -> ColorMatrix().apply { setSaturation(1.35f) }
            4 -> ColorMatrix().apply { setSaturation(0f) }
            6 -> ColorMatrix().apply {
                // Daun/sawah: saturasi naik (hijau ikut naik), kontras +15%
                setSaturation(1.2f)
                val c = 1.15f
                val t = 128f * (1f - c)
                postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
            }
            5 -> ColorMatrix(floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            else -> return
        }
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, false) ?: return
        try {
            val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
            Canvas(bmp).drawBitmap(copy, 0f, 0f, paint)
        } finally {
            copy.recycle()
        }
    }

    // Teks watermark: merek dan model HP otomatis
    private fun watermarkText(): String {
        val brand = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        return "SmoothCam · $brand ${Build.MODEL}"
    }

    private fun drawWatermark(bmp: Bitmap) {
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = bmp.width * 0.03f
            setShadowLayer(bmp.width * 0.004f, 0f, 0f, Color.BLACK)
        }
        canvas.drawText(watermarkText(), bmp.width * 0.03f, bmp.height - bmp.width * 0.03f, paint)
    }

    // Sharpen ringan 3x3, diproses per pita dan langsung di bitmap yang sama
    private fun sharpen(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        if (w < 3 || h < 3) return
        val amt = if (daylight) 40 else 32  // kekuatan, skala 256 (40 = sekitar 0,16 saat daylight)
        val center = 256 + 4 * amt
        val bandRows = (1_000_000 / w).coerceIn(16, 512)
        var prev = IntArray(w)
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
            val tmp = prev
            prev = lastOrig
            lastOrig = tmp
            y += rows
        }
    }

    private fun sharpChannel(c: Int, l: Int, r: Int, u: Int, d: Int, shift: Int, center: Int, amt: Int): Int {
        val v = (center * ((c shr shift) and 0xFF) -
                amt * (((l shr shift) and 0xFF) + ((r shr shift) and 0xFF) + ((u shr shift) and 0xFF) + ((d shr shift) and 0xFF))) shr 8
        return if (v < 0) 0 else if (v > 255) 255 else v
    }
}
