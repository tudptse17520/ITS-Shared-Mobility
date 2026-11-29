package vn.edu.ut.its.mobility.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatWriter
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.edu.ut.its.mobility.ui.ItsButton
import vn.edu.ut.its.mobility.ui.ItsNotice
import vn.edu.ut.its.mobility.ui.extractVehicleCodeFromQr
import java.io.File
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrScannerDialog(
    availableCodes: List<String>,
    initialCode: String? = null,
    onDismiss: () -> Unit,
    onConfirmCode: (String) -> Unit
) {
    val defaultCode = initialCode ?: availableCodes.firstOrNull() ?: "ITS-EB-001"
    var codeInput by rememberSaveable { mutableStateOf(defaultCode) }
    var decodedStatus by remember { mutableStateOf<String?>(null) }
    var isDecodingError by remember { mutableStateOf(false) }

    var isDecoding by remember { mutableStateOf(false) }
    var showSample by remember { mutableStateOf(false) }
    var pendingPhoto by rememberSaveable { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val normalizedPreviewCode = remember(codeInput) {
        extractVehicleCodeFromQr(codeInput).ifBlank { "ITS-EB-001" }
    }
    val qrPayload = "its://unlock?code=$normalizedPreviewCode"
    val qrBitmap = remember(qrPayload) { generateQrBitmap(qrPayload, sizePx = 360) }

    fun decodeImage(uri: Uri, deleteAfterRead: Boolean = false) {
        if (isDecoding) return
        isDecoding = true
        decodedStatus = null
        scope.launch {
            try {
                val extracted = withContext(Dispatchers.IO) {
                    try {
                        readQrImage(context, uri)?.let(::extractVehicleCodeFromQr)
                    } finally {
                        if (deleteAfterRead) context.contentResolver.delete(uri, null, null)
                    }
                }
                isDecodingError = extracted.isNullOrBlank()
                if (isDecodingError) {
                    decodedStatus = "Không tìm thấy mã xe hợp lệ trong ảnh."
                } else {
                    codeInput = extracted.orEmpty()
                    decodedStatus = "Đã đọc mã $codeInput. Kiểm tra mã trước khi mở khóa."
                }
            } catch (_: IOException) {
                decodedStatus = "Không thể đọc ảnh. Chọn ảnh khác hoặc nhập mã xe."
                isDecodingError = true
            } catch (_: SecurityException) {
                decodedStatus = "Không có quyền đọc ảnh đã chọn."
                isDecodingError = true
            } finally {
                isDecoding = false
            }
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) decodeImage(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = pendingPhoto?.let(Uri::parse)
        pendingPhoto = null
        if (uri != null && captured) {
            decodeImage(uri, deleteAfterRead = true)
        } else if (uri != null) {
            scope.launch(Dispatchers.IO) { context.contentResolver.delete(uri, null, null) }
        }
    }

    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Mở khóa bằng mã QR", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Chụp mã QR, chọn ảnh hoặc nhập mã xe.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            OutlinedTextField(codeInput, { codeInput = it }, label = { Text("Mã xe") }, singleLine = true,
                enabled = !isDecoding, modifier = Modifier.fillMaxWidth())
            if (availableCodes.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(availableCodes.take(5), key = { it }) { code ->
                        FilterChip(selected = codeInput == code, onClick = { codeInput = code },
                            enabled = !isDecoding, label = { Text(code) })
                    }
                }
            }
            ItsNotice(decodedStatus, isError = isDecodingError)
            if (isDecoding) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            ItsButton(
                onClick = { onConfirmCode(codeInput) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = codeInput.isNotBlank() && !isDecoding,
            ) { Text("Mở khóa") }
            ItsButton(
                onClick = {
                    scope.launch {
                        val uri = try {
                            withContext(Dispatchers.IO) { createQrPhotoUri(context) }
                        } catch (_: IOException) {
                            decodedStatus = "Không thể tạo ảnh. Hãy chọn ảnh có sẵn hoặc nhập mã."
                            isDecodingError = true
                            return@launch
                        }
                        pendingPhoto = uri.toString()
                        try {
                            cameraLauncher.launch(uri)
                        } catch (_: ActivityNotFoundException) {
                            pendingPhoto = null
                            withContext(Dispatchers.IO) { context.contentResolver.delete(uri, null, null) }
                            decodedStatus = "Thiết bị chưa có ứng dụng camera. Hãy chọn ảnh hoặc nhập mã."
                            isDecodingError = true
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !isDecoding && pendingPhoto == null,
                outlined = true,
            ) { Text("Chụp mã QR") }
            ItsButton(
                onClick = { imagePickerLauncher.launch("image/*") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !isDecoding,
                outlined = true,
            ) {
                Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Chọn ảnh QR")
            }
            HorizontalDivider()
            TextButton(onClick = { showSample = !showSample }, enabled = !isDecoding) {
                Icon(Icons.Outlined.QrCode, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (showSample) "Ẩn mã QR dùng thử" else "Xem mã QR dùng thử")
            }
            AnimatedVisibility(showSample) {
                if (qrBitmap != null) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(qrBitmap.asImageBitmap(), "Mã QR $normalizedPreviewCode",
                            Modifier.background(Color.White, MaterialTheme.shapes.medium).padding(10.dp).size(132.dp))
                        TextButton(onClick = { codeInput = normalizedPreviewCode }, enabled = !isDecoding) { Text("Dùng mã này") }
                    }
                }
            }
        }
    }
}

private fun createQrPhotoUri(context: Context): Uri {
    val directory = File(context.cacheDir, "qr-captures")
    if (!directory.isDirectory && !directory.mkdirs()) {
        throw IOException("Could not create QR capture directory")
    }
    val photo = File.createTempFile("qr-", ".jpg", directory)
    return FileProvider.getUriForFile(context, "${context.packageName}.qrimages", photo)
}

private fun readQrImage(context: Context, uri: Uri): String? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    val maxDimension = maxOf(options.outWidth, options.outHeight)
    var sample = 1
    while (maxDimension / sample > 1600) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: return null
    return try {
        decodeQrFromBitmap(bitmap)
    } finally {
        bitmap.recycle()
    }
}

private fun generateQrBitmap(content: String, sizePx: Int): Bitmap? {
    return runCatching {
        val bitMatrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val width = bitMatrix.width
        val height = bitMatrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (bitMatrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE
            }
        }
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }.getOrNull()
}

private fun decodeQrFromBitmap(bitmap: Bitmap): String? {
    return runCatching {
        val softwareBitmap = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
        val w = softwareBitmap.width
        val h = softwareBitmap.height
        val pixels = IntArray(w * h)
        softwareBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
        QRCodeReader().decode(binaryBitmap).text
    }.getOrNull()
}

