package com.example.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume

class IntruderCameraEngine(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor()

    fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    fun getIntruderPhotosDir(): File =
        File(context.filesDir, "intruders").apply { mkdirs() }

    suspend fun captureIntruderSelfie(lifecycleOwner: LifecycleOwner): Result<File> {
        if (!hasCameraPermission()) {
            return Result.failure(SecurityException("Camera permission not granted for intruder selfie."))
        }

        val cameraProvider = getCameraProvider() ?: return Result.failure(
            IllegalStateException("CameraProvider unavailable on this device.")
        )

        val selector = when {
            cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
            cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
            else -> return Result.failure(IllegalStateException("No camera hardware available."))
        }

        val imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()

        return suspendCancellableCoroutine { cont ->
            val mainExecutor = ContextCompat.getMainExecutor(context)
            mainExecutor.execute {
                try {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(lifecycleOwner, selector, imageCapture)

                    val outFile = File(
                        getIntruderPhotosDir(),
                        "intruder_${System.currentTimeMillis()}.jpg"
                    )
                    val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile).build()
                    imageCapture.takePicture(
                        outputOptions,
                        executor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                mainExecutor.execute { cameraProvider.unbindAll() }
                                if (cont.isActive) cont.resume(Result.success(outFile))
                            }

                            override fun onError(exception: ImageCaptureException) {
                                mainExecutor.execute { cameraProvider.unbindAll() }
                                if (cont.isActive) cont.resume(Result.failure(exception))
                            }
                        }
                    )
                } catch (e: Exception) {
                    cameraProvider.unbindAll()
                    if (cont.isActive) cont.resume(Result.failure(e))
                }
            }
        }
    }

    private suspend fun getCameraProvider(): ProcessCameraProvider? =
        suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    if (cont.isActive) cont.resume(future.get())
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }, ContextCompat.getMainExecutor(context))
        }
}
