package vn.edu.ut.its.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vn.edu.ut.its.constant.StationDockStatus;
import vn.edu.ut.its.entity.StationDock;

import java.util.List;
import java.util.Optional;

@Repository
public interface StationDockRepository extends JpaRepository<StationDock, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select dock from StationDock dock where dock.id = :id")
    Optional<StationDock> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT d.stationZone.station.id, COUNT(d) FROM StationDock d WHERE d.status = :status GROUP BY d.stationZone.station.id")
    List<Object[]> countDocksGroupedByStation(@Param("status") StationDockStatus status);
}
