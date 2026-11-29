package vn.edu.ut.its.mobility.model

data class LoginRequest(
    val username: String,
    val password: String
)

data class RegisterRequest(
    val username: String,
    val password: String,
    val fullName: String,
    val phoneNumber: String
)

data class LoginResponse(
    val token: String,
    val message: String,
    val role: String
)

data class UserResponse(
    val id: Long,
    val username: String,
    val fullName: String,
    val phoneNumber: String,
    val role: String,
    val status: String
)

data class StationDto(
    val id: Long,
    val stationName: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val totalDocks: Int,
    val availableVehicles: Int,
    val status: String
)

data class FleetVehicleDto(
    val id: Long,
    val vehicleCode: String,
    val plate: String,
    val brand: String,
    val color: String,
    val vehicleTypeId: Long?,
    val vehicleTypeName: String?,
    val currentStationId: Long?,
    val currentStationName: String?,
    val latitude: Double,
    val longitude: Double,
    val batteryLevel: Int,
    val lockStatus: String,
    val fleetStatus: String,
    val distanceMeters: Double?,
    val unlockFee: Double,
    val hourlyRate: Double
)

data class ReserveRequest(
    val vehicleId: Long,
    val userId: Long? = null
)

data class BookingResponseDto(
    val id: Long,
    val status: String,
    val message: String,
    val expiresAtEpochMillis: Long? = null
)

data class MobilityStateDto(
    val reservation: ActiveReservationDto?,
    val activeRide: RideSessionDto?,
    val awaitingPayment: RideSessionDto?
)

data class ActiveReservationDto(val vehicleId: Long, val expiresAtEpochMillis: Long)

data class StartRideRequest(
    val vehicleId: Long? = null,
    val vehicleCode: String? = null,
    val userId: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class EndRideRequest(
    val endLatitude: Double? = null,
    val endLongitude: Double? = null,
    val endStationId: Long? = null
)

data class RideSessionDto(
    val sessionId: Long,
    val sessionCode: String,
    val userId: Long?,
    val username: String?,
    val vehicleId: Long?,
    val vehicleCode: String?,
    val plate: String?,
    val vehicleBrand: String?,
    val vehicleTypeName: String?,
    val startLatitude: Double?,
    val startLongitude: Double?,
    val currentLatitude: Double?,
    val currentLongitude: Double?,
    val endLatitude: Double?,
    val endLongitude: Double?,
    val distanceKm: Double,
    val currentBatteryLevel: Int?,
    val lockStatus: String?,
    val startTime: String?,
    val endTime: String?,
    val durationMinutes: Long,
    val estimatedFee: Double,
    val totalFee: Double?,
    val status: String,
    val paid: Boolean
)

data class PaymentRequestDto(
    val rideSessionId: Long,
    val amount: Double,
    val paymentMethod: String, // "Vnpay" | "Cash"
    val feeType: String = "RIDE_FEE"
)

data class PaymentDebtDto(
    val totalFee: Double,
    val paidFee: Double,
    val remainingFee: Double,
    val vnpayAvailable: Boolean
)

data class PaymentResponseDto(
    val id: Long,
    val rideSessionId: Long?,
    val amount: Double,
    val paymentMethod: String,
    val feeType: String,
    val paymentTime: String?,
    val status: String,
    val paymentUrl: String?
)

data class FeedbackRequestDto(
    val rideSessionId: Long,
    val issueType: String,
    val description: String,
    val status: String = "REPORTED"
)

data class FeedbackResponseDto(
    val id: Long,
    val rideSessionId: Long,
    val issueType: String,
    val description: String?,
    val status: String
)

