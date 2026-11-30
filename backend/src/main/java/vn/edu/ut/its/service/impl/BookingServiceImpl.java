package vn.edu.ut.its.service.impl;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import vn.edu.ut.its.constant.BookingStatus;
import vn.edu.ut.its.constant.StationDockStatus;
import vn.edu.ut.its.dto.request.BookingRequestDTO;
import vn.edu.ut.its.dto.response.BookingListResponseDTO;
import vn.edu.ut.its.dto.response.BookingResponseDTO;
import vn.edu.ut.its.entity.Booking;
import vn.edu.ut.its.entity.Station;
import vn.edu.ut.its.entity.StationDock;
import vn.edu.ut.its.entity.User;
import vn.edu.ut.its.entity.Vehicle;
import vn.edu.ut.its.exception.BusinessRuleViolationException;
import vn.edu.ut.its.exception.ResourceNotFoundException;
import vn.edu.ut.its.repository.BookingRepository;
import vn.edu.ut.its.repository.StationDockRepository;
import vn.edu.ut.its.repository.StationRepository;
import vn.edu.ut.its.repository.UserRepository;
import vn.edu.ut.its.repository.VehicleRepository;
import vn.edu.ut.its.security.SecurityUtils;
import vn.edu.ut.its.service.BookingService;
import vn.edu.ut.its.service.DockAvailabilityService;
import vn.edu.ut.its.service.RuntimeConfigProvider;
import vn.edu.ut.its.service.SseEmitterManager;

@Service
@RequiredArgsConstructor
@Transactional
public class BookingServiceImpl implements BookingService {

    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final VehicleRepository vehicleRepository;
    private final StationDockRepository stationDockRepository;
    private final StationRepository stationRepository;
    private final DockAvailabilityService dockAvailabilityService;
    private final RuntimeConfigProvider runtimeConfigProvider;
    private final SseEmitterManager sseEmitterManager;

    private User resolveUser(Long explicitUserId) {
        return SecurityUtils.resolveAuthorizedUser(explicitUserId, userRepository);
    }

    @Override
    public BookingResponseDTO createBooking(BookingRequestDTO request) {
        // 1. Validate User from JWT
        User user = resolveUser(null);

        // 2. Validate Vehicle
        Vehicle vehicle = vehicleRepository.findByIdForUpdate(request.getVehicleId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phương tiện với ID: " + request.getVehicleId()));

        // 3. Validate Station Dock
        StationDock dock = stationDockRepository.findByIdForUpdate(request.getStationDockId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vị trí dock trạm với ID: " + request.getStationDockId()));

        // Check dock availability
        if (dock.getStatus() != StationDockStatus.AVAILABLE) {
            throw new BusinessRuleViolationException("Vị trí dock trạm '" + dock.getDockName() + "' hiện tại không khả dụng để đặt giữ.");
        }

        // 4. Parse Dates
        LocalDateTime plannedStartAt = parseDateTime(request.getPlannedStartAt(), "Thời điểm bắt đầu dự kiến");
        LocalDateTime plannedEndAt = parseDateTime(request.getPlannedEndAt(), "Thời điểm kết thúc dự kiến");

        if (!plannedEndAt.isAfter(plannedStartAt) || !plannedEndAt.isAfter(LocalDateTime.now())) {
            throw new BusinessRuleViolationException("Thời điểm kết thúc phải sau thời điểm bắt đầu và chưa trôi qua.");
        }

        // 5. Build and save Booking
        Booking booking = Booking.builder()
                .user(user)
                .vehicle(vehicle)
                .stationDock(dock)
                .createdAt(LocalDateTime.now())
                .expiredAt(plannedEndAt)
                .plannedStartAt(plannedStartAt)
                .plannedEndAt(plannedEndAt)
                .status(BookingStatus.PENDING)
                .build();

        Booking savedBooking = bookingRepository.save(booking);

        // 6. Update Dock status to RESERVED to hold the dock
        dockAvailabilityService.updateDockStatus(dock.getId(), StationDockStatus.RESERVED);

        return BookingResponseDTO.builder()
                .id(savedBooking.getId())
                .status(savedBooking.getStatus())
                .message("Tạo đơn đặt chỗ thành công. Trạng thái: PENDING.")
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BookingListResponseDTO> getBookingsByUserId(Long userId) {
        User targetUser = resolveUser(userId);
        Map<Long, String> stationNames = loadStationNameMap();
        List<Booking> bookings = bookingRepository.findByUserId(targetUser.getId());

        return bookings.stream()
                .sorted(Comparator.comparing(Booking::getId).reversed())
                .map(b -> mapToBookingListResponseDTO(b, stationNames))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<BookingListResponseDTO> getAllBookings() {
        Map<Long, String> stationNames = loadStationNameMap();
        return bookingRepository.findAll().stream()
                .sorted(Comparator.comparing(Booking::getId).reversed())
                .map(b -> mapToBookingListResponseDTO(b, stationNames))
                .collect(Collectors.toList());
    }

    @Override
    public void cancelBooking(Long bookingId) {
        Booking booking = findBookingForUpdate(bookingId);

        SecurityUtils.assertAdminOrOwner(
                booking.getUser() != null ? booking.getUser().getId() : null,
                userRepository,
                "Bạn không có quyền hủy lượt đặt giữ của người dùng khác.");

        if (booking.getStatus() != BookingStatus.PENDING && booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new BusinessRuleViolationException("Chỉ có thể hủy đặt chỗ khi đang ở trạng thái PENDING hoặc CONFIRMED.");
        }

        booking.setStatus(BookingStatus.CANCELLED);
        bookingRepository.save(booking);

        if (booking.getStationDock() != null) {
            dockAvailabilityService.updateDockStatus(booking.getStationDock().getId(), StationDockStatus.AVAILABLE);
        } else {
            releaseReservedVehicleIfNeeded(booking.getVehicle());
        }
    }

    @Override
    public BookingListResponseDTO updateBookingStatus(Long bookingId, BookingStatus status) {
        Booking booking = findBookingForUpdate(bookingId);
        BookingStatus previous = booking.getStatus();
        if (previous == status) {
            return mapToBookingListResponseDTO(booking, loadStationNameMap());
        }
        boolean active = previous == BookingStatus.PENDING || previous == BookingStatus.CONFIRMED;
        boolean ending = status == BookingStatus.CANCELLED || status == BookingStatus.EXPIRED;
        if ((!active || !ending) && !(previous == BookingStatus.PENDING && status == BookingStatus.CONFIRMED
                && (booking.getExpiredAt() == null || booking.getExpiredAt().isAfter(LocalDateTime.now())))) {
            throw new BusinessRuleViolationException("Không thể chuyển lượt giữ xe từ " + previous + " sang " + status + ".");
        }

        booking.setStatus(status);
        Booking saved = bookingRepository.save(booking);

        if (booking.getStationDock() != null) {
            if (status == BookingStatus.CANCELLED || status == BookingStatus.EXPIRED) {
                dockAvailabilityService.updateDockStatus(booking.getStationDock().getId(), StationDockStatus.AVAILABLE);
            } else {
                dockAvailabilityService.updateDockStatus(booking.getStationDock().getId(), StationDockStatus.RESERVED);
            }
        } else if (ending) {
            releaseReservedVehicleIfNeeded(saved.getVehicle());
        }

        return mapToBookingListResponseDTO(saved, loadStationNameMap());
    }

    @Override
    public void deleteBooking(Long bookingId) {
        Booking booking = findBookingForUpdate(bookingId);

        Long dockId = booking.getStationDock() != null ? booking.getStationDock().getId() : null;
        boolean wasReserved = booking.getStationDock() != null
                && booking.getStationDock().getStatus() == StationDockStatus.RESERVED;

        try {
            bookingRepository.delete(booking);
            bookingRepository.flush();
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
            throw new BusinessRuleViolationException("Không thể xóa đặt chỗ đã phát sinh giao dịch thanh toán liên quan.");
        }

        if (dockId != null && wasReserved) {
            dockAvailabilityService.updateDockStatus(dockId, StationDockStatus.AVAILABLE);
        } else if (dockId == null) {
            releaseReservedVehicleIfNeeded(booking.getVehicle());
        }
    }

    private Booking findBookingForUpdate(Long bookingId) {
        bookingRepository.findVehicleId(bookingId).flatMap(vehicleRepository::findByIdForUpdate)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đặt chỗ với ID: " + bookingId));
        return bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đặt chỗ với ID: " + bookingId));
    }

    private Map<Long, String> loadStationNameMap() {
        return stationRepository.findAll().stream()
                .collect(Collectors.toMap(Station::getId, Station::getStationName, (a, b) -> a));
    }

    private void releaseReservedVehicleIfNeeded(Vehicle vehicle) {
        if (vehicle == null || !"RESERVED".equalsIgnoreCase(vehicle.getFleetStatus())) {
            return;
        }
        boolean hasActiveHold = bookingRepository
                .findFirstByVehicleIdAndStatusAndStationDockIsNullOrderByIdDesc(vehicle.getId(), BookingStatus.CONFIRMED)
                .isPresent();
        if (!hasActiveHold) {
            vehicle.setFleetStatus(runtimeConfigProvider.getParkedFleetStatus(vehicle.getBatteryLevel()));
            vehicleRepository.save(vehicle);
            Map<String, Object> payload = new HashMap<>();
            payload.put("vehicleId", vehicle.getId());
            payload.put("vehicleCode", vehicle.getVehicleCode());
            payload.put("latitude", vehicle.getLatitude());
            payload.put("longitude", vehicle.getLongitude());
            payload.put("batteryLevel", vehicle.getBatteryLevel());
            payload.put("lockStatus", vehicle.getLockStatus());
            payload.put("fleetStatus", vehicle.getFleetStatus());
            payload.put("timestamp", LocalDateTime.now().toString());
            sseEmitterManager.broadcastFleetEvent(payload);
        }
    }

    private BookingListResponseDTO mapToBookingListResponseDTO(Booking booking, Map<Long, String> stationNames) {
        User u = booking.getUser();
        String customerName = null;
        if (u != null) {
            customerName = (u.getFullName() != null && !u.getFullName().isBlank()) ? u.getFullName() : u.getUsername();
        }
        Vehicle v = booking.getVehicle();
        String stationName = (v != null && v.getCurrentStationId() != null)
                ? stationNames.get(v.getCurrentStationId())
                : null;
        return BookingListResponseDTO.builder()
                .bookingId(booking.getId())
                .stationDockId(booking.getStationDock() != null ? booking.getStationDock().getId() : null)
                .stationDockName(booking.getStationDock() != null ? booking.getStationDock().getDockName() : null)
                .stationName(stationName)
                .createdAt(booking.getCreatedAt() != null ? booking.getCreatedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : null)
                .expiredAt(booking.getExpiredAt() != null ? booking.getExpiredAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : null)
                .plannedStartAt(booking.getPlannedStartAt() != null ? booking.getPlannedStartAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : null)
                .plannedEndAt(booking.getPlannedEndAt() != null ? booking.getPlannedEndAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : null)
                .customerName(customerName)
                .customerPhone(u != null ? u.getPhoneNumber() : null)
                .vehicleCode(v != null ? v.getVehicleCode() : null)
                .licensePlate(v != null ? v.getPlate() : null)
                .vehicleTypeName(v != null && v.getVehicleType() != null ? v.getVehicleType().getTypeName() : null)
                .status(booking.getStatus())
                .build();
    }

    private LocalDateTime parseDateTime(String text, String fieldName) {
        if (text == null || text.trim().isEmpty()) {
            throw new BusinessRuleViolationException(fieldName + " không được để trống.");
        }
        try {
            return LocalDateTime.parse(text.trim());
        } catch (DateTimeParseException e1) {
            try {
                return ZonedDateTime.parse(text.trim()).toLocalDateTime();
            } catch (DateTimeParseException e2) {
                try {
                    // Try pattern yyyy-MM-dd HH:mm:ss
                    return LocalDateTime.parse(text.trim(), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                } catch (DateTimeParseException e3) {
                    throw new BusinessRuleViolationException(
                            "Định dạng " + fieldName + " không hợp lệ. Vui lòng sử dụng định dạng ISO (yyyy-MM-ddTHH:mm:ss) hoặc yyyy-MM-dd HH:mm:ss");
                }
            }
        }
    }
}
