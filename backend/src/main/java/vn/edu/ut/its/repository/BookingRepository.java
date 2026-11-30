package vn.edu.ut.its.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vn.edu.ut.its.constant.BookingStatus;
import vn.edu.ut.its.entity.Booking;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface BookingRepository extends JpaRepository<Booking, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select booking from Booking booking where booking.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            select booking.id from Booking booking
            where booking.status in :statuses and (booking.expiredAt <= :now
                or (booking.expiredAt is null and booking.stationDock is null))
            order by booking.vehicle.id, booking.id
            """)
    List<Long> findExpiredBookingIds(@Param("statuses") List<BookingStatus> statuses, @Param("now") LocalDateTime now);

    @Query("select booking.vehicle.id from Booking booking where booking.id = :id")
    Optional<Long> findVehicleId(@Param("id") Long id);

    List<Booking> findByUserId(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Booking> findFirstByVehicleIdAndStatusAndStationDockIsNullOrderByIdDesc(Long vehicleId, BookingStatus status);

    Optional<Booking> findFirstByUserIdAndStatusAndStationDockIsNullAndExpiredAtAfterOrderByIdDesc(
            Long userId, BookingStatus status, LocalDateTime now);
}
