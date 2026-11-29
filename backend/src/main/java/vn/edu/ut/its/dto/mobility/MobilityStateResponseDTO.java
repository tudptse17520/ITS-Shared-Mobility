package vn.edu.ut.its.dto.mobility;

public record MobilityStateResponseDTO(
        Reservation reservation,
        RideSessionResponseDTO activeRide,
        RideSessionResponseDTO awaitingPayment) {

    public record Reservation(Long vehicleId, long expiresAtEpochMillis) {
    }
}
