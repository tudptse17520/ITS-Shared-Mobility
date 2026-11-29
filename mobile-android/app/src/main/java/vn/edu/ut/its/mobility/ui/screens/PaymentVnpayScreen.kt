package vn.edu.ut.its.mobility.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Payment
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import vn.edu.ut.its.mobility.BuildConfig
import vn.edu.ut.its.mobility.model.RideSessionDto
import vn.edu.ut.its.mobility.ui.ItsButton
import vn.edu.ut.its.mobility.ui.ItsPanel
import vn.edu.ut.its.mobility.ui.ItsNotice
import vn.edu.ut.its.mobility.ui.MainViewModel
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentVnpayScreen(
    ride: RideSessionDto,
    viewModel: MainViewModel
) {
    val colors = MaterialTheme.colorScheme
    val vndFormat = remember { NumberFormat.getNumberInstance(Locale("vi", "VN")) }
    val debt = viewModel.paymentDebt
    val paymentUrl = viewModel.vnpayPaymentUrl
    val busy = viewModel.isLoading || viewModel.isLoadingDebt

    LaunchedEffect(ride.sessionId) { viewModel.refreshPaymentDebt() }
    BackHandler {
        if (!busy) {
            if (paymentUrl != null) viewModel.finishVnpayFlow()
            else viewModel.dismissPaymentScreen()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Thanh toán", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background)
            )
        }
    ) { padding ->
        if (!paymentUrl.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                VnpayWebView(
                    url = paymentUrl,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
                ItsButton(
                    onClick = { viewModel.finishVnpayFlow() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                ) {
                    Text("Kiểm tra giao dịch")
                }
            }
        } else {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    Surface(
                        color = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                        shape = MaterialTheme.shapes.extraLarge,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp), tint = colors.primary)
                                Text("Đã kết thúc chuyến đi", color = colors.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
                            }
                            Text("Số tiền còn phải trả", style = MaterialTheme.typography.labelLarge)
                            if (debt != null) {
                                Text("${vndFormat.format(debt.remainingFee)} đ", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                            } else if (viewModel.isLoadingDebt) {
                                CircularProgressIndicator(Modifier.size(24.dp))
                            } else {
                                Text("Chưa có dữ liệu thanh toán.", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    ItsPanel {
                        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Chi tiết chuyến đi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            InvoiceRow("Mã chuyến", ride.sessionCode)
                            InvoiceRow("Xe", listOfNotNull(ride.vehicleCode, ride.vehicleBrand).joinToString(" · "))
                            InvoiceRow("Thời gian", "${ride.durationMinutes} phút")
                            InvoiceRow("Quãng đường", "${ride.distanceKm} km")
                            if (debt != null) {
                                InvoiceRow("Cước chuyến đi", "${vndFormat.format(debt.totalFee)} đ")
                                InvoiceRow("Đã thanh toán", "${vndFormat.format(debt.paidFee)} đ")
                            }
                        }
                    }
                    ItsNotice(viewModel.errorMessage ?: viewModel.statusMessage, isError = viewModel.errorMessage != null)
                    if (debt?.vnpayAvailable == true) {
                        ItsButton(
                            onClick = { viewModel.initiatePayment("Vnpay") },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        ) {
                            Icon(Icons.Outlined.Payment, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(7.dp))
                            Text("Thanh toán qua VNPay Sandbox", fontWeight = FontWeight.SemiBold)
                        }
                    } else if (debt != null) {
                        Text("VNPay Sandbox chưa được cấu hình.", style = MaterialTheme.typography.bodySmall)
                    }
                    ItsButton(
                        onClick = { viewModel.initiatePayment("Cash") },
                        enabled = !busy && debt != null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        outlined = true,
                    ) {
                        Text("Ghi nhận tiền mặt mô phỏng")
                    }
                    if (!busy && (debt == null || debt.vnpayAvailable)) {
                        TextButton(
                            onClick = { viewModel.refreshPaymentDebt() },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(if (debt == null) "Tải lại" else "Cập nhật số tiền còn phải trả")
                        }
                    }
                    TextButton(
                        onClick = { viewModel.dismissPaymentScreen() },
                        enabled = !busy,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text("Để sau · Quay về bản đồ")
                    }
                }
            }
        }
    }
}


@Composable
private fun InvoiceRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(.75f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1.25f), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun VnpayWebView(
    url: String,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val target = request?.url ?: return true
                        if (BuildConfig.DEBUG && target.scheme == "http" && target.host == "localhost"
                            && target.port == 8080
                        ) {
                            view?.loadUrl(target.buildUpon().encodedAuthority("10.0.2.2:8080").build().toString())
                            return true
                        }
                        return target.scheme != "https"
                            && !(BuildConfig.DEBUG && target.scheme == "http" && target.host == "10.0.2.2")
                    }
                }
                loadUrl(url)
            }
        },
        onRelease = { it.destroy() }
    )
}

