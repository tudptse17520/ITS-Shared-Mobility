package vn.edu.ut.its.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import vn.edu.ut.its.constant.StationStatus;
import vn.edu.ut.its.entity.Station;
import vn.edu.ut.its.exception.BusinessRuleViolationException;
import vn.edu.ut.its.exception.ResourceNotFoundException;
import vn.edu.ut.its.repository.StationRepository;
import vn.edu.ut.its.util.GeoUtils;

import java.util.Comparator;

@Component
@RequiredArgsConstructor
public class FleetStationLocator {
    private static final double STATION_RADIUS_METERS = 300;

    private final StationRepository stations;

    public Long locate(double latitude, double longitude, Long preferredStationId) {
        if (preferredStationId != null) {
            Station station = stations.findById(preferredStationId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy trạm trả xe."));
            if (station.getStatus() != StationStatus.ACTIVE || distance(station, latitude, longitude) > STATION_RADIUS_METERS) {
                throw new BusinessRuleViolationException("Xe cần ở trong phạm vi 300 m của trạm đang hoạt động.");
            }
            return station.getId();
        }
        return stations.findByStatus(StationStatus.ACTIVE).stream()
                .filter(station -> distance(station, latitude, longitude) <= STATION_RADIUS_METERS)
                .min(Comparator.<Station>comparingDouble(station -> distance(station, latitude, longitude))
                        .thenComparing(Station::getId))
                .map(Station::getId)
                .orElse(null);
    }

    private double distance(Station station, double latitude, double longitude) {
        if (!GeoUtils.isValidCoordinatePair(station.getLatitude(), station.getLongitude())) {
            return Double.POSITIVE_INFINITY;
        }
        return GeoUtils.haversineMeters(latitude, longitude, station.getLatitude(), station.getLongitude());
    }
}
