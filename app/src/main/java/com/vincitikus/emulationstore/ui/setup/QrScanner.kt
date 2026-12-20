package com.vincitikus.emulationstore.ui.setup

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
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

/** True when the device really has a camera to scan with (feature flags alone can't be trusted). */
fun hasUsableCamera(context: Context): Boolean = runCatching {
    (context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager)?.cameraIdList?.isNotEmpty() == true
}.getOrDefault(false)

/** The back camera if there is one, else the front one, else whatever the device offers. */
private fun pickCamera(provider: ProcessCameraProvider): CameraSelector? = when {
    runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false) -> CameraSelector.DEFAULT_BACK_CAMERA
    runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false) -> CameraSelector.DEFAULT_FRONT_CAMERA
    else -> runCatching { provider.availableCameraInfos.firstOrNull()?.cameraSelector }.getOrNull()
}

/**
 * A camera view that reports the first QR code it reads. When the device has no working camera
 * it shows a message instead; the caller provides the way to close it.
 */
@Composable
fun QrScanner(onResult: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(!hasUsableCamera(context)) }
    if (failed) {
        MessageState(stringResource(R.string.qr_no_camera), modifier = modifier)
        return
    }

    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) runCatching { launcher.launch(Manifest.permission.CAMERA) } }

    if (!granted) {
        MessageState(
            stringResource(R.string.qr_permission),
            actionLabel = stringResource(R.string.qr_allow),
            onAction = { runCatching { launcher.launch(Manifest.permission.CAMERA) } },
            modifier = modifier,
        )
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnResult by rememberUpdatedState(onResult)
    val executor = remember { Executors.newSingleThreadExecutor() }
    var bound by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var disposed by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            disposed = true
            runCatching { bound?.unbindAll() }
            executor.shutdown()
        }
    }

    fun fail(error: Throwable) {
        Log.w("QrScanner", "Camera could not start", error)
        runCatching { CrashLog.write(context, "QR scanner", error) }
        failed = true
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val view = PreviewView(ctx)
                try {
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    // The listener runs once the future is finished, so get() below never waits.
                    providerFuture.addListener({
                        try {
                            if (disposed) return@addListener
                            val provider = providerFuture.get()
                            val camera = pickCamera(provider) ?: throw IllegalStateException("No camera available")
                            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                            var delivered = false
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                                .also {
                                    it.setAnalyzer(executor) { image ->
                                        val text = runCatching { image.use(::decodeQr) }.getOrNull()
                                        if (text != null && !delivered) {
                                            delivered = true
                                            view.post { latestOnResult(text) }
                                        }
                                    }
                                }
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, camera, preview, analysis)
                            bound = provider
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
    }
}

private val reader = MultiFormatReader().apply {
    setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
}

private fun decodeQr(image: ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
    val source = PlanarYUVLuminanceSource(bytes, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
    return runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text }
        .getOrNull()
        .also { reader.reset() }
}
