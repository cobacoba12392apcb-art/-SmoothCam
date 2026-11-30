package com.smoothcam.clone

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.smoothcam.clone.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var gridOverlay: GridOverlayView
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var camera: Camera? = null
    private var activeRecording: Recording? = null
    private var cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    private var isRecordingVideo = false
    private var isLivePhoto = false
    private var torchOn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Grid ditaruh di atas preview, di bawah panel kontrol
        gridOverlay = GridOverlayView(this).apply { visibility = View.GONE }
        (binding.root as ViewGroup).addView(
            gridOverlay, 1,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        if (allPermissionsGranted()) startCamera() else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), 10)
        }

        binding.btnShutter.setOnClickListener {
            when {
                isRecordingVideo -> if (activeRecording != null) stopRecording() else startVideo()
                isLivePhoto -> takeLivePhoto()
                else -> takePhoto()
            }
        }

        binding.modeCine.setOnClickListener { isLivePhoto = true; isRecordingVideo = false; Toast.makeText(this, "Mode Live Photo", Toast.LENGTH_SHORT).show() }
        binding.modeVideo.setOnClickListener { isRecordingVideo = true; isLivePhoto = false; Toast.makeText(this, "Mode Video", Toast.LENGTH_SHORT).show() }
        binding.modePhoto.setOnClickListener { isRecordingVideo = false; isLivePhoto = false; Toast.makeText(this, "Mode Photo", Toast.LENGTH_SHORT).show() }

        binding.btnFlip.setOnClickListener {
            cameraSelector = if (cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            torchOn = false
            startCamera()
        }

        binding.btnFlash.setOnClickListener { toggleTorch() }

        binding.btnGrid.setOnClickListener {
            gridOverlay.visibility = if (gridOverlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        binding.btnTrack.setOnClickListener { Toast.makeText(this, "Auto Track belum tersedia", Toast.LENGTH_SHORT).show() }
        binding.btnSettings.setOnClickListener { Toast.makeText(this, "Pengaturan belum tersedia", Toast.LENGTH_SHORT).show() }
    }

    // Dipanggil setelah user menjawab dialog izin. Tanpa ini, kamera tidak jalan sampai app dibuka ulang.
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10) {
            if (allPermissionsGranted()) startCamera()
            else Toast.makeText(this, "Izin kamera dan mikrofon dibutuhkan", Toast.LENGTH_LONG).show()
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(binding.viewFinder.surfaceProvider) }
            val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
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

    private fun toggleTorch() {
        val cam = camera ?: return
        if (!cam.cameraInfo.hasFlashUnit()) {
            Toast.makeText(this, "Kamera ini tidak punya flash", Toast.LENGTH_SHORT).show()
            return
        }
        torchOn = !torchOn
        cam.cameraControl.enableTorch(torchOn)
    }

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

    private fun allPermissionsGranted() = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }
}
