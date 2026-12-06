package com.safer247.mobile.ui.onboarding

import android.content.Context
import android.content.ContextWrapper
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.ChecksumException
import com.google.zxing.DecodeHintType
import com.google.zxing.FormatException
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors

/**
 * Live camera preview that reports the text of any QR code it sees. It decodes with ZXing, a
 * classical image-processing library (no machine-learning model, no network), and knows nothing
 * about what the text means: the caller passes it to [com.safer247.mobile.identity.OnboardingQr].
 *
 * [onText] is called on the main thread, possibly many times for the same code while it stays in
 * view. [onUnavailable] is called if the camera cannot be opened.
 */
@Composable
fun QrScanner(
    onText: (String) -> Unit,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    val latestOnText by rememberUpdatedState(onText)
    val latestOnUnavailable by rememberUpdatedState(onUnavailable)
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val providerHolder = remember { arrayOfNulls<ProcessCameraProvider>(1) }

    DisposableEffect(Unit) {
        onDispose {
            providerHolder[0]?.unbindAll()
            analysisExecutor.shutdown()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener({
                try {
                    val provider = providerFuture.get()
                    providerHolder[0] = provider

                    val preview = Preview.Builder().build()
                        .also { it.surfaceProvider = previewView.surfaceProvider }

                    // 1280 x 720 is enough to read a printed card at arm's length.
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        Size(1280, 720),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                    )
                                )
                                .build()
                        )
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { a ->
                            a.setAnalyzer(analysisExecutor, QrAnalyzer { text ->
                                mainExecutor.execute { latestOnText(text) }
                            })
                        }

                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                } catch (_: Exception) {
                    latestOnUnavailable()
                }
            }, mainExecutor)
            previewView
        }
    )
}

/** Runs ZXing's QR reader on the brightness (Y) plane of each camera frame. */
private class QrAnalyzer(private val onText: (String) -> Unit) : ImageAnalysis.Analyzer {

    private val reader = QRCodeReader()
    private val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true
    )

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes[0]
            val width = image.width
            val height = image.height
            val rowStride = plane.rowStride
            val buffer = plane.buffer

            // The camera pads each row to rowStride; copy just the `width` bytes of every row.
            val luminance = ByteArray(width * height)
            for (row in 0 until height) {
                buffer.position(row * rowStride)
                buffer.get(luminance, row * width, width)
            }

            val source = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
            onText(reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text)
        } catch (_: NotFoundException) {
            // No QR code in this frame: normal, try the next one.
        } catch (_: ChecksumException) {
        } catch (_: FormatException) {
        } finally {
            reader.reset()
            image.close()
        }
    }
}

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> error("QrScanner needs to be shown inside an Activity")
}
