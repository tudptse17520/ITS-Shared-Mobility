package vn.edu.ut.its.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vn.edu.ut.its.constant.RideSessionStatus;
import vn.edu.ut.its.entity.RideSession;

import java.util.Optional;

/**
 * Repository for RideSession entity.
 * Provides query method for VehicleType deactivation check (E3).
 */
@Repository
public interface RideSessionRepository extends JpaRepository<RideSession, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select ride from RideSession ride where ride.id = :id")
    Optional<RideSession> findByIdForUpdate(@Param("id") Long id);

    @Query("select ride.vehicle.id from RideSession ride where ride.id = :id")
    Optional<Long> findVehicleId(@Param("id") Long id);

    boolean existsByVehicle_IdAndEndedAtIsNull(Long vehicleId);

    boolean existsByUser_IdAndEndedAtIsNull(Long userId);

    /**
     * Check if any ride session with the given status exists for vehicles of a specific vehicle type.
     * Uses Spring Data JPA derived query through nested property: vehicle -> vehicleType -> id.
     *
     * @param vehicleTypeId the vehicle type ID to check
     * @param status        the ride session status to match (IN_PROGRESS)
     * @return true if at least one active ride session exists for vehicles of this type
     */
    boolean existsByVehicle_VehicleType_IdAndStatusAndEndedAtIsNull(Long vehicleTypeId, RideSessionStatus status);

    java.util.Optional<RideSession> findFirstByVehicle_IdAndStatusAndEndedAtIsNullOrderByStartedAtDesc(Long vehicleId, RideSessionStatus status);

    java.util.List<RideSession> findByUser_IdOrderByStartedAtDesc(Long userId);

    java.util.Optional<RideSession> findFirstByUser_IdAndStatusAndEndedAtIsNullOrderByStartedAtDesc(Long userId, RideSessionStatus status);

    Optional<RideSession> findFirstByUser_IdAndStatusAndEndedAtIsNotNullOrderByEndedAtDesc(
            Long userId, RideSessionStatus status);

    @org.springframework.data.jpa.repository.Query("""
            SELECT DISTINCT r FROM RideSession r
            LEFT JOIN FETCH r.vehicle v
            LEFT JOIN FETCH v.vehicleType
            LEFT JOIN FETCH r.stationDock sd
            LEFT JOIN FETCH sd.stationZone sz
            LEFT JOIN FETCH sz.vehicleType
            WHERE (r.startedAt >= :start AND r.startedAt < :exclusiveEnd)
               OR (r.endedAt IS NOT NULL AND r.endedAt >= :start AND r.endedAt < :exclusiveEnd)
            """)
    java.util.List<RideSession> findOverlappingPeriod(
            @org.springframework.data.repository.query.Param("start") java.time.LocalDateTime start,
            @org.springframework.data.repository.query.Param("exclusiveEnd") java.time.LocalDateTime exclusiveEnd);

    @org.springframework.data.jpa.repository.Query("""
            SELECT r FROM RideSession r
            LEFT JOIN FETCH r.vehicle v
            LEFT JOIN FETCH v.vehicleType
            LEFT JOIN FETCH r.stationDock sd
            LEFT JOIN FETCH sd.stationZone sz
            LEFT JOIN FETCH sz.vehicleType
            WHERE r.status = :status AND r.endedAt IS NULL
            """)
    java.util.List<RideSession> findActiveByStatusWithVehicle(
            @org.springframework.data.repository.query.Param("status") RideSessionStatus status);
}
