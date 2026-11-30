package vn.edu.ut.its.mobility.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import org.json.JSONObject
import vn.edu.ut.its.mobility.data.SessionManager
import vn.edu.ut.its.mobility.model.*
import vn.edu.ut.its.mobility.network.RetrofitClient

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionManager = SessionManager(application)
    private var initialDataJob: Job? = null
    private var fleetRefreshJob: Job? = null

    var isAuthenticated by mutableStateOf(false)
        private set
    var currentUser by mutableStateOf<UserResponse?>(null)
        private set

    var stations by mutableStateOf<List<StationDto>>(emptyList())
        private set
    var vehicles by mutableStateOf<List<FleetVehicleDto>>(emptyList())
        private set
    var selectedVehicle by mutableStateOf<FleetVehicleDto?>(null)
        private set
    var reservedVehicleId by mutableStateOf<Long?>(null)
        private set
    var reservationExpiresAtMillis by mutableStateOf<Long?>(null)
        private set
    var activeRide by mutableStateOf<RideSessionDto?>(null)
        private set
    var completedRideForPayment by mutableStateOf<RideSessionDto?>(null)
        private set
    var vnpayPaymentUrl by mutableStateOf<String?>(null)
        private set
    var paymentDebt by mutableStateOf<PaymentDebtDto?>(null)
        private set
    var rideHistory by mutableStateOf<List<RideSessionDto>>(emptyList())
        private set
    var isLoadingHistory by mutableStateOf(false)
        private set
    var isLoadingProfile by mutableStateOf(false)
        private set

    var isLoading by mutableStateOf(false)
        private set
    var isLoadingDebt by mutableStateOf(false)
        private set
    var isRefreshingFleet by mutableStateOf(false)
        private set
    var isMobilityStateReady by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf<String?>(null)
    var errorMessage by mutableStateOf<String?>(null)

    // Vị trí mặc định: ĐH Giao thông Vận tải TP.HCM (UTH Cơ sở 1 - Bình Thạnh)
    var userLat by mutableStateOf(10.8045)
        private set
    var userLng by mutableStateOf(106.7166)
        private set

    init {
        RetrofitClient.onUnauthorized = {
            viewModelScope.launch {
                if (isAuthenticated) {
                    logout()
                    errorMessage = "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại."
                }
            }
        }
        val savedToken = sessionManager.getToken()
        if (!savedToken.isNullOrBlank()) {
            RetrofitClient.authToken = savedToken
            isAuthenticated = true
            loadInitialData()
        }
    }

    fun updateUserLocation(lat: Double, lng: Double) {
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0 || (lat == 0.0 && lng == 0.0)) return
        userLat = lat
        userLng = lng
        if (isAuthenticated) {
            refreshFleet()
        }
    }

    fun clearMessages() {
        statusMessage = null
        errorMessage = null
    }

    fun selectVehicle(vehicle: FleetVehicleDto?) {
        selectedVehicle = vehicle
    }

    fun login(username: String, password: String) {
        if (isLoading) return
        viewModelScope.launch {
            isLoading = true
            clearMessages()
            try {
                val res = RetrofitClient.api.login(LoginRequest(username.trim(), password))
                if (res.isSuccessful && res.body() != null) {
                    val body = res.body()!!
                    sessionManager.saveToken(body.token)
                    RetrofitClient.authToken = body.token
                    isAuthenticated = true
                    statusMessage = body.message
                    loadInitialData()
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Đăng nhập thất bại")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errorMessage = "Không kết nối được máy chủ."
            } finally {
                isLoading = false
            }
        }
    }

    fun register(username: String, password: String, fullName: String, phoneNumber: String) {
        if (isLoading) return
        viewModelScope.launch {
            isLoading = true
            clearMessages()
            try {
                val res = RetrofitClient.api.register(
                    RegisterRequest(username.trim(), password, fullName.trim(), phoneNumber.trim())
                )
                if (res.isSuccessful && res.body() != null) {
                    val body = res.body()!!
                    sessionManager.saveToken(body.token)
                    RetrofitClient.authToken = body.token
                    isAuthenticated = true
                    statusMessage = body.message
                    loadInitialData()
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Đăng ký thất bại")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errorMessage = "Mất kết nối. Bạn thử lại nhé."
            } finally {
                isLoading = false
            }
        }
    }

    fun logout() {
        isAuthenticated = false
        isMobilityStateReady = false
        isLoadingProfile = false
        viewModelScope.coroutineContext.cancelChildren()
        sessionManager.clearToken()
        RetrofitClient.authToken = null
        currentUser = null
        reservedVehicleId = null
        reservationExpiresAtMillis = null
        activeRide = null
        completedRideForPayment = null
        vnpayPaymentUrl = null
        paymentDebt = null
        selectedVehicle = null
        stations = emptyList()
        vehicles = emptyList()
        rideHistory = emptyList()
        clearMessages()
    }

    fun refreshProfile() {
        if (!isAuthenticated || isLoadingProfile) return
        viewModelScope.launch {
            isLoadingProfile = true
            try {
                val res = RetrofitClient.api.getMe()
                if (res.isSuccessful && res.body() != null) {
                    currentUser = res.body()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            } finally {
                isLoadingProfile = false
            }
        }
    }

    fun loadInitialData() {
        if (!isAuthenticated || initialDataJob?.isActive == true) return
        isMobilityStateReady = false
        initialDataJob = viewModelScope.launch {
            try {
                val meRes = RetrofitClient.api.getMe()
                if (meRes.isSuccessful) {
                    currentUser = meRes.body()
                }
                val response = RetrofitClient.api.getMobilityState()
                val state = response.body()
                if (response.isSuccessful && state != null) {
                    reservedVehicleId = state.reservation?.vehicleId
                    reservationExpiresAtMillis = state.reservation?.expiresAtEpochMillis
                    activeRide = state.activeRide
                    if (completedRideForPayment?.sessionId != state.awaitingPayment?.sessionId) {
                        paymentDebt = null
                        vnpayPaymentUrl = null
                    }
                    completedRideForPayment = state.awaitingPayment
                    isMobilityStateReady = true
                    errorMessage = null
                } else {
                    errorMessage = parseError(response.errorBody()?.string(), "Chưa khôi phục được trạng thái chuyến đi.")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errorMessage = "Chưa kết nối được để khôi phục trạng thái chuyến đi."
            } finally {
                if (isAuthenticated) refreshFleet()
            }
        }
    }

    fun refreshFleet() {
        if (!isAuthenticated) return
        fleetRefreshJob?.cancel()
        fleetRefreshJob = viewModelScope.launch {
            isRefreshingFleet = true
            try {
                val stRes = RetrofitClient.api.getStations()
                if (stRes.isSuccessful && stRes.body() != null) {
                    stations = stRes.body()!!
                }
                val vRes = RetrofitClient.api.getNearbyVehicles(userLat, userLng, 25.0, false)
                if (vRes.isSuccessful && vRes.body() != null) {
                    vehicles = vRes.body()!!
                    selectedVehicle?.let { sel ->
                        selectedVehicle = vehicles.find { it.id == sel.id }
                    }
                }
                if (!stRes.isSuccessful || !vRes.isSuccessful) {
                    errorMessage = "Chưa cập nhật được dữ liệu xe và trạm. Hãy thử lại."
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errorMessage = "Mất kết nối khi cập nhật xe và trạm."
            } finally {
                isRefreshingFleet = false
            }
        }
    }

    fun refreshMap() {
        clearMessages()
        if (!isLoading) loadInitialData()
    }

    fun resumePendingRecovery() {
        if (!isMobilityStateReady && !isLoading) loadInitialData()
    }

    private fun recoverAfterInterruptedMobilityAction() {
        isMobilityStateReady = false
        errorMessage = "Kết nối bị gián đoạn. Đang kiểm tra thao tác vừa gửi."
        loadInitialData()
    }

    private fun canChangeMobilityState(): Boolean {
        if (isLoading) return false
        if (isMobilityStateReady) return true
        loadInitialData()
        errorMessage = "Đang đồng bộ trạng thái. Vui lòng thử lại sau khi kết nối."
        return false
    }

    fun finishReservationCountdown() {
        reservedVehicleId = null
        reservationExpiresAtMillis = null
        refreshFleet()
    }

    fun reserveSelectedVehicle() {
        if (!canChangeMobilityState()) return
        val vehicle = selectedVehicle ?: return
        viewModelScope.launch {
            isLoading = true
            clearMessages()
            try {
                val res = RetrofitClient.api.reserveVehicle(ReserveRequest(vehicle.id, currentUser?.id))
                val reservation = res.body()
                if (res.isSuccessful && reservation != null) {
                    statusMessage = reservation.message
                    reservedVehicleId = vehicle.id
                    reservationExpiresAtMillis = reservation.expiresAtEpochMillis
                    refreshFleet()
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Đặt giữ xe thất bại")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                recoverAfterInterruptedMobilityAction()
            } finally {
                isLoading = false
            }
        }
    }

    fun cancelSelectedReservation() {
        if (!canChangeMobilityState()) return
        val vehicle = selectedVehicle ?: return
        viewModelScope.launch {
            isLoading = true
            clearMessages()
            try {
                val res = RetrofitClient.api.cancelReservation(vehicle.id)
                if (res.isSuccessful) {
                    statusMessage = "Đã hủy giữ xe ${vehicle.vehicleCode}."
                    if (reservedVehicleId == vehicle.id) {
                        reservedVehicleId = null
                        reservationExpiresAtMillis = null
                    }
                    refreshFleet()
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Không thể hủy đặt giữ xe")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                recoverAfterInterruptedMobilityAction()
            } finally {
                isLoading = false
            }
        }
    }

    fun loadRideHistory() {
        viewModelScope.launch {
            isLoadingHistory = true
            try {
                val res = RetrofitClient.api.getRideHistory(currentUser?.id)
                if (res.isSuccessful && res.body() != null) {
                    rideHistory = res.body()!!
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Không thể tải lịch sử chuyến đi")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errorMessage = "Không tải được lịch sử chuyến đi."
            } finally {
                isLoadingHistory = false
            }
        }
    }

    fun startRideByCode(rawCode: String) {
        if (!canChangeMobilityState()) return
        val normalizedCode = extractVehicleCodeFromQr(rawCode)
        if (normalizedCode.isBlank()) {
            errorMessage = "Mã xe không hợp lệ."
            return
        }
        viewModelScope.launch {
            isLoading = true
            clearMessages()
            try {
                val res = RetrofitClient.api.startRide(
                    StartRideRequest(
                        vehicleCode = normalizedCode,
                        userId = currentUser?.id
                    )
                )
                if (res.isSuccessful && res.body() != null) {
                    activeRide = res.body()
                    reservedVehicleId = null
                    reservationExpiresAtMillis = null
                    statusMessage = "Mở khóa xe ${activeRide?.vehicleCode} thành công!"
                    refreshFleet()
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Không thể mở khóa xe")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                recoverAfterInterruptedMobilityAction()
            } finally {
                isLoading = false
            }
        }
    }

    fun simulateIotRideStep() {
        if (!canChangeMobilityState()) return
        val sessionId = activeRide?.sessionId ?: return
        viewModelScope.launch {
            isLoading = true
            clearMessages()
            try {
                val res = RetrofitClient.api.simulateRideStep(sessionId)
                if (res.isSuccessful && res.body() != null) {
                    activeRide = res.body()
                    statusMessage = "Đã cập nhật vị trí xe."
                    refreshFleet()
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Không thể mô phỏng di chuyển")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                recoverAfterInterruptedMobilityAction()
            } finally {
                isLoading = false
            }
        }
    }

    fun endCurrentRide() {
        if (!canChangeMobilityState()) return
        val ride = activeRide ?: return
        viewModelScope.launch {
            isLoading = true
            clearMessages()
            try {
                val res = RetrofitClient.api.endRide(
                    ride.sessionId,
                    EndRideRequest()
                )
                if (res.isSuccessful && res.body() != null) {
                    completedRideForPayment = res.body()?.takeUnless { it.paid }
                    paymentDebt = null
                    activeRide = null
                    vnpayPaymentUrl = null
                    statusMessage = if (completedRideForPayment != null) {
                        "Đã khóa xe. Bạn có thể thanh toán cước chuyến đi."
                    } else {
                        "Đã khóa xe. Chuyến đi đã hoàn tất."
                    }
                    refreshFleet()
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Không thể kết thúc chuyến đi")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                recoverAfterInterruptedMobilityAction()
            } finally {
                isLoading = false
            }
        }
    }

    fun openRideForPayment(ride: RideSessionDto) {
        if (ride.paid) return
        clearMessages()
        vnpayPaymentUrl = null
        paymentDebt = null
        completedRideForPayment = ride
    }

    fun dismissPaymentScreen() {
        completedRideForPayment = null
        vnpayPaymentUrl = null
        paymentDebt = null
        clearMessages()
        loadRideHistory()
    }

    fun initiatePayment(method: String) {
        if (isLoading || isLoadingDebt) return
        val ride = completedRideForPayment ?: return
        val debt = paymentDebt ?: return
        val amount = debt.remainingFee
        if (amount <= 0.0 || (method == "Vnpay" && !debt.vnpayAvailable)) return
        viewModelScope.launch {
            isLoading = true
            clearMessages()
            try {
                val res = RetrofitClient.api.createPayment(
                    PaymentRequestDto(
                        rideSessionId = ride.sessionId,
                        amount = amount,
                        paymentMethod = method
                    ),
                    idempotencyKey = if (method == "Cash") "ride-${ride.sessionId}-cash-${amount}" else null
                )
                if (res.isSuccessful && res.body() != null) {
                    val payment = res.body()!!
                    if (method == "Vnpay" && !payment.paymentUrl.isNullOrBlank()) {
                        vnpayPaymentUrl = payment.paymentUrl
                        statusMessage = "Đang mở VNPay…"
                    } else {
                        completedRideForPayment = null
                        vnpayPaymentUrl = null
                        paymentDebt = null
                        statusMessage = "Đã thanh toán chuyến ${ride.sessionCode}."
                        refreshFleet()
                        loadRideHistory()
                    }
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Tạo giao dịch thất bại")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                refreshPaymentDebt()
            } finally {
                isLoading = false
            }
        }
    }

    fun finishVnpayFlow() {
        vnpayPaymentUrl = null
        refreshPaymentDebt(checkVnpay = true)
    }

    fun refreshPaymentDebt(checkVnpay: Boolean = false) {
        val sessionId = completedRideForPayment?.sessionId ?: return
        if (isLoadingDebt) return
        viewModelScope.launch {
            isLoadingDebt = true
            clearMessages()
            try {
                val response = RetrofitClient.api.getPaymentDebt(sessionId)
                val debt = response.body()
                if (completedRideForPayment?.sessionId != sessionId) return@launch
                if (!response.isSuccessful || debt == null) {
                    paymentDebt = null
                    errorMessage = parseError(response.errorBody()?.string(), "Chưa tải được số tiền cần thanh toán.")
                } else if (debt.remainingFee <= 0.0) {
                    completedRideForPayment = null
                    vnpayPaymentUrl = null
                    paymentDebt = null
                    statusMessage = "Chuyến đi đã được thanh toán."
                    refreshFleet()
                    loadRideHistory()
                } else {
                    paymentDebt = debt
                    if (checkVnpay) statusMessage = "Chưa nhận được xác nhận thanh toán. Hãy kiểm tra lại sau ít giây."
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                paymentDebt = null
                errorMessage = "Mất kết nối khi kiểm tra thanh toán."
            } finally {
                isLoadingDebt = false
            }
        }
    }

    fun submitRideFeedback(
        rideSessionId: Long,
        issueType: String,
        description: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            isLoading = true
            clearMessages()
            try {
                val res = RetrofitClient.api.createFeedback(
                    FeedbackRequestDto(
                        rideSessionId = rideSessionId,
                        issueType = issueType,
                        description = description.trim().ifBlank { "Báo cáo sự cố từ ứng dụng di động" }
                    )
                )
                if (res.isSuccessful) {
                    statusMessage = "Đã gửi báo cáo sự cố thành công!"
                    onSuccess()
                } else {
                    errorMessage = parseError(res.errorBody()?.string(), "Gửi báo cáo sự cố thất bại")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errorMessage = "Lỗi kết nối: ${e.localizedMessage}"
            } finally {
                isLoading = false
            }
        }
    }

    private fun parseError(raw: String?, fallback: String): String {
        if (raw.isNullOrBlank()) return fallback
        return try {
            val json = JSONObject(raw)
            json.optString("message").ifBlank { fallback }
        } catch (_: Exception) {
            fallback
        }
    }
}

internal fun extractVehicleCodeFromQr(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.startsWith("{")) {
        try {
            val json = com.google.gson.JsonParser.parseString(trimmed).asJsonObject
            val codeEl = json.get("code")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val vehicleCodeEl = json.get("vehicleCode")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val fromJson = codeEl.ifBlank { vehicleCodeEl }
            if (fromJson.isNotBlank()) return fromJson.trim().uppercase()
        } catch (_: Exception) {
        }
    }
    val codeIdx = trimmed.indexOf("code=", ignoreCase = true)
    if (codeIdx >= 0) {
        val after = trimmed.substring(codeIdx + 5)
        val endIdx = after.indexOf('&')
        val value = if (endIdx >= 0) after.substring(0, endIdx) else after
        if (value.isNotBlank()) return value.trim().uppercase()
    }
    return trimmed.uppercase()
}

