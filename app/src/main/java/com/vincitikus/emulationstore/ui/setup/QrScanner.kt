package com.vincitikus.emulationstore.ui.setup

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import androidx.compose.ui.res.stringResource
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.util.CrashLog
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.theme.Neon
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * The rule for "this device can scan": it must declare a camera AND the camera service must list
 * at least one camera that can actually be described. Either sign alone can be wrong.
 */
fun cameraUsable(declaresCamera: Boolean, readableCameraIds: List<String>?): Boolean =
    declaresCamera && readableCameraIds.orEmpty().any { it.isNotBlank() }

/** True when the device really has a camera to scan with. Never throws. */
fun hasUsableCamera(context: Context): Boolean = try {
    val declared = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    // A camera that is listed but can't be described isn't one we can open.
    val ids = manager?.cameraIdList?.filter { id -> runCatching { manager.getCameraCharacteristics(id) }.isSuccess }
    cameraUsable(declared, ids)
} catch (e: Throwable) {
    false
}

/** How screens ask whether there is a camera; replaceable so previews and tests can choose. */
val LocalCameraCheck = staticCompositionLocalOf<(Context) -> Boolean> { ::hasUsableCamera }

fun hasCameraPermission(context: Context): Boolean =
    runCatching { ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

/** Why the scanner gave up. */
enum class QrFailure { NoCamera, NoPermission, CameraError }

/** The back camera if there is one, else the front one, else whatever the device offers. */
private fun pickCamera(provider: ProcessCameraProvider): CameraSelector? = when {
    runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false) -> CameraSelector.DEFAULT_BACK_CAMERA
    runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false) -> CameraSelector.DEFAULT_FRONT_CAMERA
    else -> runCatching { provider.availableCameraInfos.firstOrNull()?.cameraSelector }.getOrNull()
}

/**
 * A camera view that reports each QR code it reads until [onResult] accepts one (returns true).
 *
 * It never asks for the camera permission and never throws: with no camera, no permission, or a
 * camera that won't start it reports the reason through [onFailure] once and shows nothing but a
 * short message, so the caller can close it and explain.
 */
@Composable
fun QrScanner(onResult: (String) -> Boolean, onFailure: (QrFailure) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val cameraCheck = LocalCameraCheck.current
    var failure by remember {
        mutableStateOf(
            when {
                !runCatching { cameraCheck(context) }.getOrDefault(false) -> QrFailure.NoCamera
                !hasCameraPermission(context) -> QrFailure.NoPermission
                else -> null
            },
        )
    }
    val latestOnFailure by rememberUpdatedState(onFailure)
    LaunchedEffect(failure) { failure?.let { runCatching { latestOnFailure(it) } } }
    if (failure != null) {
        MessageState(stringResource(if (failure == QrFailure.NoPermission) R.string.qr_permission_denied else R.string.qr_camera_failed), modifier = modifier)
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnResult by rememberUpdatedState(onResult)
    val main = remember { Handler(Looper.getMainLooper()) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val disposed = remember { AtomicBoolean(false) }
    val accepted = remember { AtomicBoolean(false) }
    val reporting = remember { AtomicBoolean(false) }
    val rejected = remember { AtomicReference<String?>(null) }
    var wrongCode by remember { mutableStateOf(false) }
    // What has to be undone when the scanner leaves the screen.
    val bound = remember { AtomicReference<ProcessCameraProvider?>(null) }
    val boundAnalysis = remember { AtomicReference<ImageAnalysis?>(null) }
    val watched = remember { AtomicReference<Pair<LiveData<CameraState>, Observer<CameraState>>?>(null) }

    fun fail(error: Throwable) {
        runCatching { Log.w("QrScanner", "Camera could not start", error) }
        runCatching { CrashLog.write(context, "QR scanner", error) }
        // Posted, so a failure in the middle of building the view can't disturb composition.
        main.post { if (!disposed.get()) failure = if (error is SecurityException) QrFailure.NoPermission else QrFailure.CameraError }
    }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            runCatching { watched.getAndSet(null)?.let { (states, observer) -> states.removeObserver(observer) } }
            runCatching { boundAnalysis.getAndSet(null)?.clearAnalyzer() }
            runCatching { bound.getAndSet(null)?.unbindAll() }
            runCatching { executor.shutdown() }
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val view = try {
                    PreviewView(ctx)
                } catch (e: Throwable) {
                    fail(e)
                    return@AndroidView View(ctx)
                }
                try {
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    // The listener runs once the future is finished, so get() below never waits.
                    providerFuture.addListener({
                        try {
                            if (disposed.get()) return@addListener
                            val provider = providerFuture.get()
                            val camera = pickCamera(provider) ?: throw IllegalStateException("No camera available")
                            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(executor) { image ->
                                val text = runCatching { image.use(::decodeQr) }.getOrNull()
                                if (text != null && !disposed.get() && !accepted.get() && text != rejected.get() && reporting.compareAndSet(false, true)) {
                                    main.post {
                                        try {
                                            if (!disposed.get()) {
                                                if (latestOnResult(text)) accepted.set(true) else { rejected.set(text); wrongCode = true }
                                            }
                                        } catch (e: Throwable) {
                                            rejected.set(text)
                                        } finally {
                                            reporting.set(false)
                                        }
                                    }
                                }
                            }
                            provider.unbindAll()
                            val running = provider.bindToLifecycle(lifecycleOwner, camera, preview, analysis)
                            bound.set(provider)
                            boundAnalysis.set(analysis)
                            // A camera that dies after starting (taken away, disabled) closes the scanner too.
                            val states = running.cameraInfo.cameraState
                            val observer = Observer<CameraState> { state ->
                                val error = state.error
                                if (error != null && error.type == CameraState.ErrorType.CRITICAL) {
                                    fail(error.cause ?: IllegalStateException("Camera error ${error.code}"))
                                }
                            }
                            states.observe(lifecycleOwner, observer)
                            watched.set(states to observer)
                        } catch (e: Throwable) {
                            fail(e)
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                } catch (e: Throwable) {
                    fail(e)
                }
                view
            },
        )
        Box(Modifier.size(240.dp).border(3.dp, Neon.Stripe, RoundedCornerShape(20.dp)))
        if (wrongCode) Text(
            stringResource(R.string.qr_not_pairing), color = Neon.Text, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp).background(Neon.Night.copy(alpha = 0.8f), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

private val reader = MultiFormatReader().apply {
    setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
}

private fun decodeQr(image: ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    // The last row may come without its padding; the reader needs every row at full stride.
    val available = buffer.remaining()
    val bytes = ByteArray(maxOf(available, plane.rowStride * image.height)).also { buffer.get(it, 0, available) }
    val source = PlanarYUVLuminanceSource(bytes, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
    return runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text }
        .getOrNull()
        .also { reader.reset() }
}
