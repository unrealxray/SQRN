package dev.sqrn.android.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class QrScannerActivity : ComponentActivity() {

    private val delivered = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val isRu = intent?.getBooleanExtra(EXTRA_IS_RU, false) ?: false

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF7C6CF6),
                    background = Color(0xFF090A0D),
                    surface = Color(0xFF13151B),
                    onBackground = Color(0xFFF5F7FC),
                    onSurface = Color(0xFFF5F7FC),
                ),
            ) {
                QrScannerScreen(
                    isRu = isRu,
                    onClose = { finish() },
                    onQrDecoded = { raw ->
                        val parsed = parsePairingPayload(raw)
                        if (parsed != null && delivered.compareAndSet(false, true)) {
                            val data = Intent().apply {
                                putExtra(EXTRA_SYNC_URL, parsed.first)
                                putExtra(EXTRA_SYNC_TOKEN, parsed.second)
                            }
                            setResult(Activity.RESULT_OK, data)
                            finish()
                        }
                    },
                )
            }
        }
    }

    companion object {
        const val EXTRA_IS_RU = "extra_is_ru"
        const val EXTRA_SYNC_URL = "extra_sync_url"
        const val EXTRA_SYNC_TOKEN = "extra_sync_token"

        fun parsePairingPayload(raw: String): Pair<String, String>? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            if (trimmed.startsWith("sqrn://", ignoreCase = true)) {
                val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
                val url = uri.getQueryParameter("url")?.trim().orEmpty()
                val token = uri.getQueryParameter("token")?.trim().orEmpty()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    return url to token
                }
            }

            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                return trimmed to ""
            }
            return null
        }
    }
}

@Composable
private fun QrScannerScreen(
    isRu: Boolean,
    onClose: () -> Unit,
    onQrDecoded: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        permissionRequested = true
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090A0D)),
    ) {
        if (hasCameraPermission) {
            val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
            DisposableEffect(Unit) {
                onDispose {
                    analysisExecutor.shutdownNow()
                }
            }

            AndroidView(
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener(
                        {
                            val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull()
                                ?: return@addListener
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val analyzer = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                                .also { analysis ->
                                    analysis.setAnalyzer(
                                        analysisExecutor,
                                        ZxingQrAnalyzer { decoded ->
                                            previewView.post { onQrDecoded(decoded) }
                                        },
                                    )
                                }
                            runCatching {
                                cameraProvider.unbindAll()
                                val camera = cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analyzer,
                                )
                                boundCamera = camera
                            }
                        },
                        ContextCompat.getMainExecutor(ctx),
                    )
                    previewView
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Smoked Obsidian viewfinder cutout & iris corner brackets
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
            ) {
                val frameSide = minOf(size.width, size.height) * 0.68f
                val left = (size.width - frameSide) * 0.5f
                val top = (size.height - frameSide) * 0.44f
                val rect = Rect(left, top, left + frameSide, top + frameSide)
                val r = 24.dp.toPx()

                drawRect(Color(0xAA090A0D))
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(rect.left, rect.top),
                    size = Size(rect.width, rect.height),
                    cornerRadius = CornerRadius(r, r),
                    blendMode = BlendMode.Clear,
                )

                val bracket = 34.dp.toPx()
                val stroke = 4.dp.toPx()
                val accent = Color(0xFF7C6CF6)

                // Top-left
                drawLine(accent, Offset(rect.left, rect.top + bracket), Offset(rect.left, rect.top + 8f), stroke, StrokeCap.Round)
                drawLine(accent, Offset(rect.left + 8f, rect.top), Offset(rect.left + bracket, rect.top), stroke, StrokeCap.Round)
                // Top-right
                drawLine(accent, Offset(rect.right - bracket, rect.top), Offset(rect.right - 8f, rect.top), stroke, StrokeCap.Round)
                drawLine(accent, Offset(rect.right, rect.top + 8f), Offset(rect.right, rect.top + bracket), stroke, StrokeCap.Round)
                // Bottom-left
                drawLine(accent, Offset(rect.left, rect.bottom - bracket), Offset(rect.left, rect.bottom - 8f), stroke, StrokeCap.Round)
                drawLine(accent, Offset(rect.left + 8f, rect.bottom), Offset(rect.left + bracket, rect.bottom), stroke, StrokeCap.Round)
                // Bottom-right
                drawLine(accent, Offset(rect.right - bracket, rect.bottom), Offset(rect.right - 8f, rect.bottom), stroke, StrokeCap.Round)
                drawLine(accent, Offset(rect.right, rect.bottom - bracket), Offset(rect.right, rect.bottom - 8f), stroke, StrokeCap.Round)
            }

            // Bottom helper caption
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xCC13151B),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (isRu) {
                            "Наведите камеру на QR-код в SQRN на ПК"
                        } else {
                            "Point camera at QR code in SQRN Desktop"
                        },
                        color = Color(0xFFF5F7FC),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = if (isRu) {
                            "ПК: Настройки → Синк и Local API"
                        } else {
                            "Desktop: Settings → Sync & Local API"
                        },
                        color = Color(0xFF9AA3B8),
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            // Permission rationale / fallback
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    tint = Color(0xFF7C6CF6),
                    modifier = Modifier.size(52.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = if (isRu) "Нужен доступ к камере" else "Camera access required",
                    color = Color(0xFFF5F7FC),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (isRu) {
                        "Камера используется локально только для сканирования QR-кода синхронизации с вашего ПК."
                    } else {
                        "Camera is used locally only to scan the sync pairing QR code from your PC."
                    },
                    color = Color(0xFF9AA3B8),
                    fontSize = 13.5.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        if (permissionRequested) {
                            val settingsIntent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                            context.startActivity(settingsIntent)
                        } else {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C6CF6)),
                ) {
                    Text(
                        text = if (isRu) "Разрешить камеру" else "Grant camera access",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Top controls bar (Close + Torch)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color(0x9913151B)),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = if (isRu) "Закрыть" else "Close",
                    tint = Color.White,
                )
            }

            if (hasCameraPermission && boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                IconButton(
                    onClick = {
                        val next = !torchOn
                        torchOn = next
                        boundCamera?.cameraControl?.enableTorch(next)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0x9913151B)),
                ) {
                    Icon(
                        imageVector = if (torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = if (isRu) "Фонарик" else "Flashlight",
                        tint = if (torchOn) Color(0xFFF5B041) else Color.White,
                    )
                }
            }
        }
    }
}

private class ZxingQrAnalyzer(
    private val onDecoded: (String) -> Unit,
) : ImageAnalysis.Analyzer {

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            )
        )
    }

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val data = ByteArray(buffer.remaining())
            buffer.get(data)

            val width = image.width
            val height = image.height
            val rowStride = plane.rowStride

            val luminanceData = if (rowStride == width) {
                data
            } else {
                ByteArray(width * height).also { compact ->
                    for (y in 0 until height) {
                        val srcOffset = y * rowStride
                        val dstOffset = y * width
                        if (srcOffset + width <= data.size) {
                            System.arraycopy(data, srcOffset, compact, dstOffset, width)
                        }
                    }
                }
            }

            val source = PlanarYUVLuminanceSource(
                luminanceData,
                width,
                height,
                0,
                0,
                width,
                height,
                false,
            )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val result = runCatching { reader.decodeWithState(bitmap) }.getOrNull()
            if (result != null && result.text.isNotBlank()) {
                onDecoded(result.text)
            }
        } finally {
            reader.reset()
            image.close()
        }
    }
}
