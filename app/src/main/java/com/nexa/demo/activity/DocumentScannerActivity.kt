package com.nexa.demo.activity

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.gyf.immersionbar.ktx.immersionBar
import com.nexa.demo.R
import com.nexa.demo.databinding.ActivityDocumentScannerBinding
import com.nexa.demo.utils.inflate
import java.io.File
import java.io.FileOutputStream

/**
 * Full-screen Clinical Obsidian document scanner with live Camera2 viewfinder,
 * torch control, gallery upload, and direct OCR/LLM handoff back to MainActivity.
 */
class DocumentScannerActivity : AppCompatActivity() {

    private val binding: ActivityDocumentScannerBinding by inflate()

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var imageReader: ImageReader? = null
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private var isFlashEnabled = false
    private var isCapturing = false
    private var previewSize: Size = Size(1280, 960)

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                binding.llCameraFallback.visibility = View.GONE
                if (binding.previewTexture.isAvailable) {
                    openCamera()
                }
            } else {
                binding.llCameraFallback.visibility = View.VISIBLE
            }
        }

    private val galleryPickerLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri ?: return@registerForActivityResult
            val outFile = copyUriToPictures(uri)
            if (outFile != null) {
                finishWithImage(outFile, autoAnalyze = true)
            } else {
                Toast.makeText(this, "Could not load selected image", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        immersionBar {
            statusBarColorInt(Color.parseColor("#08090C"))
            navigationBarColorInt(Color.parseColor("#08090C"))
            statusBarDarkFont(false)
            navigationBarDarkIcon(false)
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.scannerSafeArea) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        binding.btnScannerClose.setOnClickListener { finish() }

        binding.btnScannerFlash.setOnClickListener {
            isFlashEnabled = !isFlashEnabled
            updateFlashUi()
            updatePreviewTorch()
        }

        binding.btnGrantCamera.setOnClickListener {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        binding.btnScannerGallery.setOnClickListener {
            galleryPickerLauncher.launch("image/*")
        }

        binding.btnScannerCapture.setOnClickListener {
            capturePhoto()
        }

        binding.btnScannerAnalyze.setOnClickListener {
            if (cameraDevice != null) {
                capturePhoto()
            } else {
                galleryPickerLauncher.launch("image/*")
            }
        }

        binding.previewTexture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                if (hasCameraPermission()) {
                    openCamera()
                } else {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
    }

    override fun onResume() {
        super.onResume()
        startCameraThread()
        if (hasCameraPermission()) {
            binding.llCameraFallback.visibility = View.GONE
            if (binding.previewTexture.isAvailable && cameraDevice == null) {
                openCamera()
            }
        } else {
            binding.llCameraFallback.visibility = View.VISIBLE
        }
    }

    override fun onPause() {
        closeCamera()
        stopCameraThread()
        super.onPause()
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun updateFlashUi() {
        binding.btnScannerFlash.setImageResource(
            if (isFlashEnabled) R.drawable.ic_sym_flash_on else R.drawable.ic_sym_flash_off
        )
        binding.btnScannerFlash.imageTintList = android.content.res.ColorStateList.valueOf(
            Color.parseColor(if (isFlashEnabled) "#06B6D4" else "#9CA3AF")
        )
    }

    private fun startCameraThread() {
        if (cameraThread == null) {
            cameraThread = HandlerThread("ScannerCamera").also { it.start() }
            cameraHandler = Handler(cameraThread!!.looper)
        }
    }

    private fun stopCameraThread() {
        cameraThread?.quitSafely()
        try {
            cameraThread?.join(500)
        } catch (_: Exception) {
        }
        cameraThread = null
        cameraHandler = null
    }

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        if (!hasCameraPermission()) return
        try {
            val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.firstOrNull() ?: run {
                binding.llCameraFallback.visibility = View.VISIBLE
                return
            }

            val chars = manager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val outputSizes = map?.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray()
            previewSize = outputSizes
                .filter { it.width <= 1920 && it.height <= 1920 }
                .maxByOrNull { it.width * it.height } ?: Size(1280, 960)

            val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG) ?: emptyArray()
            val captureSize = jpegSizes
                .filter { it.width <= 2048 && it.height <= 2048 }
                .maxByOrNull { it.width * it.height } ?: previewSize

            imageReader?.close()
            imageReader = ImageReader.newInstance(captureSize.width, captureSize.height, ImageFormat.JPEG, 2)

            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createPreviewSession()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    runOnUiThread {
                        binding.llCameraFallback.visibility = View.VISIBLE
                    }
                }
            }, cameraHandler)
        } catch (e: Exception) {
            Log.e(TAG, "Error opening camera", e)
            binding.llCameraFallback.visibility = View.VISIBLE
        }
    }

    private fun createPreviewSession() {
        val device = cameraDevice ?: return
        val texture = binding.previewTexture.surfaceTexture ?: return
        texture.setDefaultBufferSize(previewSize.width, previewSize.height)
        val previewSurface = Surface(texture)
        val readerSurface = imageReader?.surface ?: return

        try {
            previewRequestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(
                    CaptureRequest.FLASH_MODE,
                    if (isFlashEnabled) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF
                )
            }

            device.createCaptureSession(
                listOf(previewSurface, readerSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        previewRequestBuilder?.let { builder ->
                            session.setRepeatingRequest(builder.build(), null, cameraHandler)
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.w(TAG, "Camera preview configure failed")
                    }
                },
                cameraHandler
            )
        } catch (e: Exception) {
            Log.e(TAG, "Preview session error", e)
        }
    }

    private fun updatePreviewTorch() {
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        try {
            builder.set(
                CaptureRequest.FLASH_MODE,
                if (isFlashEnabled) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF
            )
            session.setRepeatingRequest(builder.build(), null, cameraHandler)
        } catch (_: Exception) {
        }
    }

    private fun capturePhoto() {
        if (isCapturing) return
        val device = cameraDevice
        val session = captureSession
        val reader = imageReader
        if (device == null || session == null || reader == null) {
            galleryPickerLauncher.launch("image/*")
            return
        }

        isCapturing = true
        binding.tvAutoDetectBadge.text = "CAPTURING..."

        val outFile = File(
            getExternalFilesDir(Environment.DIRECTORY_PICTURES),
            "scan_${System.currentTimeMillis()}.jpg"
        )

        reader.setOnImageAvailableListener({ imgReader ->
            val image = imgReader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                FileOutputStream(outFile).use { it.write(bytes) }
                runOnUiThread {
                    isCapturing = false
                    finishWithImage(outFile, autoAnalyze = true)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed saving capture", e)
                runOnUiThread {
                    isCapturing = false
                    binding.tvAutoDetectBadge.text = "AUTO-DETECT READY"
                    Toast.makeText(this, "Capture failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                image.close()
            }
        }, cameraHandler)

        try {
            val captureBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.JPEG_ORIENTATION, 90)
                set(
                    CaptureRequest.FLASH_MODE,
                    if (isFlashEnabled) CameraMetadata.FLASH_MODE_SINGLE else CameraMetadata.FLASH_MODE_OFF
                )
            }
            session.capture(captureBuilder.build(), null, cameraHandler)
        } catch (e: Exception) {
            isCapturing = false
            binding.tvAutoDetectBadge.text = "AUTO-DETECT READY"
            Log.e(TAG, "Capture request error", e)
        }
    }

    private fun copyUriToPictures(uri: Uri): File? {
        return try {
            val outFile = File(
                getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "scan_gallery_${System.currentTimeMillis()}.jpg"
            )
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (outFile.exists() && outFile.length() > 0L) outFile else null
        } catch (e: Exception) {
            Log.e(TAG, "Gallery copy error", e)
            null
        }
    }

    private fun finishWithImage(file: File, autoAnalyze: Boolean) {
        setResult(
            RESULT_OK,
            Intent()
                .putExtra(EXTRA_IMAGE_PATH, file.absolutePath)
                .putExtra(EXTRA_AUTO_ANALYZE, autoAnalyze)
        )
        finish()
    }

    private fun closeCamera() {
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null
        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null
        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null
    }

    companion object {
        private const val TAG = "DocumentScannerActivity"
        const val EXTRA_IMAGE_PATH = "image_path"
        const val EXTRA_AUTO_ANALYZE = "auto_analyze"
    }
}
