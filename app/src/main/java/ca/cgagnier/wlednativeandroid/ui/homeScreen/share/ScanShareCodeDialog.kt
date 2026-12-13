package ca.cgagnier.wlednativeandroid.ui.homeScreen.share

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraInfoUnavailableException
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import ca.cgagnier.wlednativeandroid.R
import ca.cgagnier.wlednativeandroid.domain.DeepLink
import ca.cgagnier.wlednativeandroid.domain.DeepLinkHandler
import com.google.common.util.concurrent.ListenableFuture
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.Executors

private const val TAG = "ScanShareCode"

/**
 * Full-screen "Scan Parol QR code" screen. It reads the code with the phone's camera and ZXing, entirely on
 * the phone: no frame is saved or sent anywhere, and no Google Play services or ML Kit code is involved.
 * A Sinag code opens the share link, which adds the lantern and shows it.
 */
@Composable
fun ScanShareCodeDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                topBar = {
                    CenterAlignedTopAppBar(
                        title = { Text(stringResource(R.string.share_scan_menu_item)) },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.description_back_button),
                                )
                            }
                        },
                    )
                },
            ) { padding ->
                Column(
                    modifier = Modifier
                        .padding(padding)
                        .padding(16.dp)
                        .fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ScanContent(onOpened = onDismiss)
                }
            }
        }
    }
}

/** The camera once allowed, otherwise the reason Sinag asks for it. */
@Composable
private fun ScanContent(onOpened: () -> Unit) {
    val context = LocalContext.current
    var hasCamera by remember { mutableStateOf(hasCameraPermission(context)) }
    var askedOnce by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCamera = granted
        askedOnce = true
    }
    var notParol by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }

    when {
        unavailable -> CenteredText(stringResource(R.string.share_scan_unavailable))

        hasCamera -> {
            CameraQrScanner(
                onQrCode = { text ->
                    if (!opened) {
                        val uri = text.toUri()
                        if (DeepLinkHandler().parseUri(uri) is DeepLink.Address) {
                            opened = true
                            context.startActivity(DeepLinkHandler.createViewIntent(context, uri))
                            onOpened()
                        } else {
                            notParol = true
                        }
                    }
                },
                onUnavailable = { unavailable = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(24.dp)),
            )
            CenteredText(stringResource(R.string.share_scan_hint))
            if (notParol) {
                Text(
                    text = stringResource(R.string.share_scan_not_parol),
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
        }

        else -> CameraPermissionPrompt(
            denied = askedOnce,
            onAllow = { permission.launch(Manifest.permission.CAMERA) },
        )
    }
}

/** Says why Sinag wants the camera before Android's own prompt, and how to turn it back on once refused. */
@Composable
private fun CameraPermissionPrompt(denied: Boolean, onAllow: () -> Unit) {
    val context = LocalContext.current
    CenteredText(stringResource(R.string.share_scan_camera_rationale))
    Button(onClick = onAllow) { Text(stringResource(R.string.share_scan_allow_camera)) }
    if (denied) {
        CenteredText(stringResource(R.string.share_scan_camera_denied))
        TextButton(
            onClick = {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.fromParts("package", context.packageName, null))
                runCatching { context.startActivity(intent) }
            },
        ) {
            Text(stringResource(R.string.provision_wifi_open_settings))
        }
    }
}

@Composable
private fun CenteredText(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
}

/** Live camera preview that reports each QR code it reads, on the main thread. */
@Composable
private fun CameraQrScanner(onQrCode: (String) -> Unit, onUnavailable: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnQrCode by rememberUpdatedState(onQrCode)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycleOwner) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                val bound = bindCamera(
                    providerFuture = providerFuture,
                    lifecycleOwner = lifecycleOwner,
                    previewView = previewView,
                    analyzer = QrCodeAnalyzer { text -> mainExecutor.execute { currentOnQrCode(text) } },
                    analysisExecutor = analysisExecutor,
                )
                if (!bound) currentOnUnavailable()
            },
            mainExecutor,
        )
        onDispose {
            if (providerFuture.isDone) runCatching { providerFuture.get().unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    Box(modifier = modifier) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
    }
}

/** Binds preview + QR analysis to the back camera (front if there is none). Returns false if no camera works. */
private fun bindCamera(
    providerFuture: ListenableFuture<ProcessCameraProvider>,
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    analyzer: ImageAnalysis.Analyzer,
    analysisExecutor: Executor,
): Boolean = try {
    val cameraProvider = providerFuture.get()
    val preview = Preview.Builder().build()
    preview.setSurfaceProvider(previewView.surfaceProvider)
    // The default analysis size (640x480) is enough for a QR code on another phone's screen and keeps
    // low-end phones responsive.
    val analysis = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()
    analysis.setAnalyzer(analysisExecutor, analyzer)
    val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
        CameraSelector.DEFAULT_BACK_CAMERA
    } else {
        CameraSelector.DEFAULT_FRONT_CAMERA
    }
    cameraProvider.unbindAll()
    cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
    true
} catch (e: ExecutionException) {
    Log.w(TAG, "Camera provider failed", e)
    false
} catch (e: CameraInfoUnavailableException) {
    Log.w(TAG, "No camera information", e)
    false
} catch (e: IllegalStateException) {
    Log.w(TAG, "Camera could not be bound", e)
    false
} catch (e: IllegalArgumentException) {
    Log.w(TAG, "No usable camera", e)
    false
}

/** Decodes QR codes from the camera's brightness (Y) plane with ZXing. */
internal class QrCodeAnalyzer(private val onQrCode: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val reader = QRCodeReader()

    override fun analyze(image: ImageProxy) {
        image.use { frame ->
            val plane = frame.planes[0]
            val rowStride = plane.rowStride
            val buffer = plane.buffer.apply { rewind() }
            // The last row can be shorter than rowStride; pad so ZXing never reads past the end.
            val luminance = ByteArray(rowStride * frame.height)
            buffer.get(luminance, 0, minOf(buffer.remaining(), luminance.size))
            decode(luminance, rowStride, frame.width, frame.height)?.let(onQrCode)
        }
    }

    internal fun decode(luminance: ByteArray, rowStride: Int, width: Int, height: Int): String? {
        val source = PlanarYUVLuminanceSource(luminance, rowStride, height, 0, 0, width, height, false)
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(source))).text
        } catch (ignored: ReaderException) {
            null // Most frames have no readable code.
        } finally {
            reader.reset()
        }
    }
}

private fun hasCameraPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
