package vn.edu.ut.its.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vn.edu.ut.its.constant.PaymentStatus;
import vn.edu.ut.its.entity.Payment;

import java.util.List;
import java.util.Optional;

/**
 * Repository interface for Payment entity.
 */
@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    interface PaymentTarget {
        Long getRideSessionId();
        Long getBookingId();
    }

    @Query("""
            select ride.id as rideSessionId, booking.id as bookingId
            from Payment payment left join payment.rideSession ride left join payment.booking booking
            where payment.id = :id
            """)
    Optional<PaymentTarget> findTarget(@Param("id") Long id);

    List<Payment> findByRideSession_IdAndStatus(Long rideSessionId, PaymentStatus status);

    List<Payment> findByBooking_IdAndStatus(Long bookingId, PaymentStatus status);

    Optional<Payment> findByRideSession_IdAndCashRequestKey(Long rideSessionId, String cashRequestKey);

    Optional<Payment> findByBooking_IdAndCashRequestKey(Long bookingId, String cashRequestKey);

    @org.springframework.data.jpa.repository.Query("""
            SELECT DISTINCT p FROM Payment p
            LEFT JOIN FETCH p.rideSession rs
            LEFT JOIN FETCH rs.vehicle rsv
            LEFT JOIN FETCH rsv.vehicleType
            LEFT JOIN FETCH p.booking bk
            LEFT JOIN FETCH bk.vehicle bkv
            LEFT JOIN FETCH bkv.vehicleType
            WHERE p.status = :status
              AND p.feeType <> vn.edu.ut.its.constant.FeeType.HISTORICAL_ADJUSTMENT
              AND p.paymentTime >= :start
              AND p.paymentTime < :exclusiveEnd
            """)
    List<Payment> findRevenuePaymentsInRange(
            @org.springframework.data.repository.query.Param("status") PaymentStatus status,
            @org.springframework.data.repository.query.Param("start") java.time.LocalDateTime start,
            @org.springframework.data.repository.query.Param("exclusiveEnd") java.time.LocalDateTime exclusiveEnd);
}
