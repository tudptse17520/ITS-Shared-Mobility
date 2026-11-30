package vn.edu.ut.its.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.ut.its.constant.BookingStatus;
import vn.edu.ut.its.constant.StationDockStatus;
import vn.edu.ut.its.constant.StationStatus;
import vn.edu.ut.its.constant.RideSessionStatus;
import vn.edu.ut.its.dto.mobility.*;
import vn.edu.ut.its.dto.response.BookingResponseDTO;
import vn.edu.ut.its.entity.*;
import vn.edu.ut.its.exception.BusinessRuleViolationException;
import vn.edu.ut.its.exception.ConflictException;
import vn.edu.ut.its.exception.ResourceNotFoundException;
import vn.edu.ut.its.repository.*;
import vn.edu.ut.its.security.SecurityUtils;
import vn.edu.ut.its.service.DockAvailabilityService;
import vn.edu.ut.its.service.FleetStationLocator;
import vn.edu.ut.its.service.RuntimeConfigProvider;
import vn.edu.ut.its.service.SharedMobilityService;
import vn.edu.ut.its.service.SseEmitterManager;
import vn.edu.ut.its.util.GeoUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class SharedMobilityServiceImpl implements SharedMobilityService {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");
    private static final BigDecimal DEFAULT_UNLOCK_FEE = BigDecimal.valueOf(10000);
    private static final BigDecimal DEFAULT_HOURLY_RATE = BigDecimal.valueOf(10000);

    private final StationRepository stationRepository;
    private final VehicleRepository vehicleRepository;
    private final UserRepository userRepository;
    private final BookingRepository bookingRepository;
    private final RideSessionRepository rideSessionRepository;
    private final PricingPolicyRepository pricingPolicyRepository;
    private final VehicleTelemetryLogRepository telemetryLogRepository;
    private final PaymentCustomRepository paymentCustomRepository;
    private final DockAvailabilityService dockAvailabilityService;
    private final FleetStationLocator fleetStationLocator;
    private final RuntimeConfigProvider runtimeConfigProvider;
    private final SseEmitterManager sseEmitterManager;

    @Override
    @Transactional(readOnly = true)
    public List<StationResponseDTO> getStations() {
        List<Station> stations = stationRepository.findAll();
        List<Vehicle> fleet = vehicleRepository.findByVehicleCodeIsNotNull();

        Map<Long, Long> availableCountByStation = fleet.stream()
                .filter(v -> v.getCurrentStationId() != null && "AVAILABLE".equalsIgnoreCase(v.getFleetStatus()))
                .collect(Collectors.groupingBy(Vehicle::getCurrentStationId, Collectors.counting()));

        return stations.stream()
                .filter(b -> b.getLatitude() != null && b.getLongitude() != null)
                .map(b -> StationResponseDTO.builder()
                        .id(b.getId())
                        .stationName(b.getStationName())
                        .address(b.getAddress())
                        .latitude(b.getLatitude())
                        .longitude(b.getLongitude())
                        .totalDocks(b.getTotalDocks() != null ? b.getTotalDocks() : 20)
                        .availableVehicles(availableCountByStation.getOrDefault(b.getId(), 0L).intValue())
                        .status(b.getStatus() != null ? b.getStatus().name() : StationStatus.ACTIVE.name())
                        .build())
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<FleetVehicleResponseDTO> getAllFleetVehicles() {
        Map<Long, String> stationNames = stationRepository.findAll().stream()
                .collect(Collectors.toMap(Station::getId, Station::getStationName, (a, b) -> a));
        Map<Long, PricingPolicy> latestPolicies = loadLatestPolicyMap();

        return vehicleRepository.findByVehicleCodeIsNotNull().stream()
                .map(v -> mapToFleetVehicleDTO(v, null, stationNames, latestPolicies))
                .sorted(Comparator.comparing(FleetVehicleResponseDTO::getId))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<FleetVehicleResponseDTO> getNearbyVehicles(Double lat, Double lng, Double radiusKm, Long vehicleTypeId, Boolean onlyAvailable) {
        validateCoordinates(lat, lng);
        if (radiusKm != null && (!Double.isFinite(radiusKm) || radiusKm <= 0)) {
            throw new BusinessRuleViolationException("Bán kính tìm kiếm phải lớn hơn 0.");
        }
        double userLat = lat != null ? lat : 10.8045;
        double userLng = lng != null ? lng : 106.7166;
        double maxRadiusKm = (radiusKm != null && radiusKm > 0) ? radiusKm : runtimeConfigProvider.getDefaultSearchRadiusKm();
        boolean filterAvailable = Boolean.TRUE.equals(onlyAvailable);
        boolean fleetOperator = SecurityUtils.getAuthenticatedUser(userRepository)
                .map(SecurityUtils::isAdmin).orElse(false);

        Map<Long, String> stationNames = stationRepository.findAll().stream()
                .collect(Collectors.toMap(Station::getId, Station::getStationName, (a, b) -> a));
        Map<Long, PricingPolicy> latestPolicies = loadLatestPolicyMap();

        return vehicleRepository.findByVehicleCodeIsNotNull().stream()
                .filter(v -> v.getLatitude() != null && v.getLongitude() != null)
                .filter(v -> fleetOperator || !"IN_USE".equalsIgnoreCase(v.getFleetStatus()))
                .filter(v -> vehicleTypeId == null || (v.getVehicleType() != null && vehicleTypeId.equals(v.getVehicleType().getId())))
                .filter(v -> !filterAvailable || "AVAILABLE".equalsIgnoreCase(v.getFleetStatus()))
                .map(v -> {
                    double meters = GeoUtils.haversineMeters(userLat, userLng, v.getLatitude(), v.getLongitude());
                    return mapToFleetVehicleDTO(v, meters, stationNames, latestPolicies);
                })
                .filter(dto -> dto.getDistanceMeters() <= maxRadiusKm * 1000.0)
                .sorted(Comparator.comparing(FleetVehicleResponseDTO::getDistanceMeters))
                .collect(Collectors.toList());
    }

    /**
     * Đặt giữ xe với Pessimistic Write Lock để xử lý cạnh tranh đồng thời (Concurrency Control).
     */
    @Override
    public BookingResponseDTO reserveVehicle(ReserveVehicleRequestDTO request) {
        User user = lockRider(request.getUserId());

        // Khóa dòng dữ liệu xe (SELECT ... WITH (UPDLOCK, ROWLOCK) trong SQL Server)
        Vehicle vehicle = vehicleRepository.findByIdForUpdate(request.getVehicleId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phương tiện với ID: " + request.getVehicleId()));

        LocalDateTime now = LocalDateTime.now();
        releaseIfExpiredLocked(vehicle, now);

        if (rideSessionRepository.existsByUser_IdAndEndedAtIsNull(user.getId())) {
            throw new ConflictException("Hãy kết thúc chuyến đi hiện tại trước khi đặt giữ xe khác.");
        }
        if (findActiveReservation(user.getId(), now).isPresent()) {
            throw new ConflictException("Bạn đã có xe đang giữ. Hãy hủy lượt giữ hiện tại trước khi chọn xe khác.");
        }

        if (!"AVAILABLE".equalsIgnoreCase(vehicle.getFleetStatus())) {
            throw new ConflictException("Phương tiện " + vehicle.getVehicleCode()
                    + " hiện đang ở trạng thái " + vehicle.getFleetStatus() + ", không thể đặt giữ.");
        }
        ensureParkedVehicleCanBeRented(vehicle);

        int lowBatteryThreshold = runtimeConfigProvider.getLowBatteryThreshold();
        if (vehicle.getBatteryLevel() != null && vehicle.getBatteryLevel() < lowBatteryThreshold) {
            throw new BusinessRuleViolationException("Phương tiện " + vehicle.getVehicleCode()
                    + " đang yếu pin (" + vehicle.getBatteryLevel() + "%), vui lòng chọn xe khác.");
        }

        int holdMinutes = runtimeConfigProvider.getHoldDurationMinutes();

        vehicle.setFleetStatus("RESERVED");
        vehicleRepository.save(vehicle);

        Booking booking = Booking.builder()
                .user(user)
                .vehicle(vehicle)
                .createdAt(now)
                .expiredAt(now.plusMinutes(holdMinutes))
                .plannedStartAt(now)
                .plannedEndAt(now.plusHours(2))
                .status(BookingStatus.CONFIRMED)
                .build();

        Booking savedBooking = bookingRepository.save(booking);

        broadcastFleetSnapshot(vehicle, null);

        return BookingResponseDTO.builder()
                .id(savedBooking.getId())
                .status(savedBooking.getStatus())
                .message("Đặt giữ xe " + vehicle.getVehicleCode() + " thành công trong " + holdMinutes + " phút.")
                .expiresAtEpochMillis(savedBooking.getExpiredAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                .build();
    }

    @Override
    public void cancelReservation(Long vehicleId) {
        Vehicle vehicle = vehicleRepository.findByIdForUpdate(vehicleId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phương tiện với ID: " + vehicleId));

        releaseIfExpiredLocked(vehicle, LocalDateTime.now());

        if (!"RESERVED".equalsIgnoreCase(vehicle.getFleetStatus())) {
            throw new BusinessRuleViolationException("Phương tiện không ở trạng thái đặt giữ (RESERVED).");
        }

        Booking activeBooking = bookingRepository.findFirstByVehicleIdAndStatusAndStationDockIsNullOrderByIdDesc(vehicleId, BookingStatus.CONFIRMED)
                .orElse(null);
        if (activeBooking != null) {
            SecurityUtils.assertAdminOrOwner(
                    activeBooking.getUser() != null ? activeBooking.getUser().getId() : null,
                    userRepository,
                    "Bạn không có quyền hủy lượt đặt giữ xe của người dùng khác.");
            activeBooking.setStatus(BookingStatus.CANCELLED);
            bookingRepository.save(activeBooking);
        } else {
            SecurityUtils.getAuthenticatedUser(userRepository).ifPresent(caller -> {
                if (!SecurityUtils.isAdmin(caller)) {
                    throw new AccessDeniedException("Chỉ quản trị viên mới có thể giải phóng xe giữ chỗ không gắn đơn đặt.");
                }
            });
        }

        resetParkedFleetStatus(vehicle);
        vehicleRepository.save(vehicle);
        broadcastFleetSnapshot(vehicle, null);
    }

    @Override
    public RideSessionResponseDTO startRide(StartRideRequestDTO request) {
        validateCoordinates(request.getLatitude(), request.getLongitude());
        User user = lockRider(request.getUserId());

        Vehicle vehicle;
        if (request.getVehicleId() != null) {
            vehicle = vehicleRepository.findByIdForUpdate(request.getVehicleId())
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phương tiện với ID: " + request.getVehicleId()));
        } else if (request.getVehicleCode() != null && !request.getVehicleCode().isBlank()) {
            vehicle = vehicleRepository.findByVehicleCodeForUpdate(request.getVehicleCode().trim())
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phương tiện với mã QR: " + request.getVehicleCode()));
        } else {
            throw new BusinessRuleViolationException("Vui lòng cung cấp vehicleId hoặc vehicleCode (mã QR).");
        }

        LocalDateTime now = LocalDateTime.now();
        releaseIfExpiredLocked(vehicle, now);

        // Idempotency / single-active-ride check for the user
        Optional<RideSession> existingActive = rideSessionRepository
                .findFirstByUser_IdAndStatusAndEndedAtIsNullOrderByStartedAtDesc(user.getId(), RideSessionStatus.IN_PROGRESS);
        if (existingActive.isPresent()) {
            RideSession current = existingActive.get();
            if (current.getVehicle() != null && current.getVehicle().getId().equals(vehicle.getId())) {
                return mapToRideSessionDTO(current);
            }
            throw new ConflictException("Bạn đang có chuyến đi chưa kết thúc trên xe "
                    + (current.getVehicle() != null ? current.getVehicle().getVehicleCode() : current.getPlate())
                    + ". Vui lòng kết thúc trước khi mở khóa xe khác.");
        }

        if (rideSessionRepository.existsByUser_IdAndEndedAtIsNull(user.getId())) {
            throw new ConflictException("Khách thuê đang có chuyến đi chưa kết thúc.");
        }
        if (findActiveReservation(user.getId(), now)
                .filter(booking -> !booking.getVehicle().getId().equals(vehicle.getId())).isPresent()) {
            throw new ConflictException("Hãy hủy lượt giữ hiện tại trước khi mở khóa xe khác.");
        }
        ensureParkedVehicleCanBeRented(vehicle);

        Booking matchedBooking = null;
        if ("RESERVED".equalsIgnoreCase(vehicle.getFleetStatus())) {
            matchedBooking = bookingRepository.findFirstByVehicleIdAndStatusAndStationDockIsNullOrderByIdDesc(vehicle.getId(), BookingStatus.CONFIRMED)
                    .orElse(null);
            if (matchedBooking == null || matchedBooking.getExpiredAt() == null) {
                throw new ConflictException("Lượt giữ xe không hợp lệ. Vui lòng làm mới danh sách xe.");
            }
            if (matchedBooking.getUser() == null || !matchedBooking.getUser().getId().equals(user.getId())) {
                throw new ConflictException("Phương tiện " + vehicle.getVehicleCode() + " đang được người dùng khác đặt giữ.");
            }
            matchedBooking.setStatus(BookingStatus.USED);
            bookingRepository.save(matchedBooking);
        } else if (!"AVAILABLE".equalsIgnoreCase(vehicle.getFleetStatus())) {
            throw new ConflictException("Phương tiện " + vehicle.getVehicleCode() + " hiện không khả dụng (" + vehicle.getFleetStatus() + ").");
        }

        int lowBatteryThreshold = runtimeConfigProvider.getLowBatteryThreshold();
        if (vehicle.getBatteryLevel() != null && vehicle.getBatteryLevel() < lowBatteryThreshold) {
            throw new BusinessRuleViolationException("Dung lượng pin quá thấp (" + vehicle.getBatteryLevel() + "%), không thể mở khóa.");
        }

        boolean hasVehicleLocation = GeoUtils.isValidCoordinatePair(vehicle.getLatitude(), vehicle.getLongitude());
        if (!hasVehicleLocation && request.getLatitude() == null) {
            throw new BusinessRuleViolationException("Chưa xác định được vị trí bắt đầu của xe.");
        }
        double startLat = hasVehicleLocation ? vehicle.getLatitude() : request.getLatitude();
        double startLng = hasVehicleLocation ? vehicle.getLongitude() : request.getLongitude();
        PricingPolicy fare = resolvePricingPolicy(vehicle, now);

        vehicle.setFleetStatus("IN_USE");
        vehicle.setLockStatus("UNLOCKED");
        vehicle.setCurrentStationId(null);
        vehicle.setLatitude(startLat);
        vehicle.setLongitude(startLng);
        vehicleRepository.save(vehicle);

        String sessionCode = "RIDE-" + UUID.randomUUID();

        RideSession session = RideSession.builder()
                .sessionCode(sessionCode)
                .plate(vehicle.getPlate())
                .user(user)
                .vehicle(vehicle)
                .booking(matchedBooking)
                .startedAt(now)
                .status(RideSessionStatus.IN_PROGRESS)
                .fareUnlockFee(fare != null ? fare.getBasePrice() : DEFAULT_UNLOCK_FEE)
                .fareHourlyRate(fare != null ? fare.getExtraFeePerHour() : DEFAULT_HOURLY_RATE)
                .fareDistanceRate(runtimeConfigProvider.getDistanceRatePerKm())
                .startLatitude(startLat)
                .startLongitude(startLng)
                .distanceKm(0.0)
                .startBatteryLevel(vehicle.getBatteryLevel())
                .build();

        RideSession savedSession = rideSessionRepository.save(session);

        VehicleTelemetryLog initialLog = VehicleTelemetryLog.builder()
                .vehicle(vehicle)
                .rideSession(savedSession)
                .latitude(startLat)
                .longitude(startLng)
                .batteryLevel(vehicle.getBatteryLevel() != null ? vehicle.getBatteryLevel() : 100)
                .speedKmh(0.0)
                .lockStatus("UNLOCKED")
                .recordedAt(now)
                .build();
        telemetryLogRepository.save(initialLog);

        broadcastFleetSnapshot(vehicle, savedSession);
        return mapToRideSessionDTO(savedSession);
    }

    @Override
    public RideSessionResponseDTO endRide(Long sessionId, EndRideRequestDTO request) {
        Long vehicleId = rideSessionRepository.findVehicleId(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + sessionId));
        Vehicle vehicle = vehicleRepository.findByIdForUpdate(vehicleId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phương tiện của chuyến đi."));
        RideSession session = rideSessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + sessionId));

        SecurityUtils.assertAdminOrOwner(
                session.getUser() != null ? session.getUser().getId() : null,
                userRepository,
                "Bạn không có quyền kết thúc chuyến đi của người dùng khác.");

        if (session.getEndedAt() != null) {
            return mapToRideSessionDTO(session);
        }
        if (session.getStatus() != RideSessionStatus.IN_PROGRESS) {
            throw new ConflictException("Chuyến đi không ở trạng thái có thể kết thúc.");
        }

        if (request != null) {
            validateCoordinates(request.getEndLatitude(), request.getEndLongitude());
        }
        LocalDateTime now = LocalDateTime.now();
        Double endLat = vehicle.getLatitude();
        Double endLng = vehicle.getLongitude();
        if (!GeoUtils.isValidCoordinatePair(endLat, endLng) && request != null) {
            endLat = request.getEndLatitude();
            endLng = request.getEndLongitude();
        }
        if (!GeoUtils.isValidCoordinatePair(endLat, endLng)) {
            throw new BusinessRuleViolationException("Chưa xác định được vị trí trả xe.");
        }

        Long nearestStationId = fleetStationLocator.locate(endLat, endLng, request != null ? request.getEndStationId() : null);

        vehicle.setLatitude(endLat);
        vehicle.setLongitude(endLng);
        vehicle.setLockStatus("LOCKED");
        vehicle.setCurrentStationId(nearestStationId);
        int battery = vehicle.getBatteryLevel() != null ? vehicle.getBatteryLevel() : 100;
        vehicle.setFleetStatus(runtimeConfigProvider.getParkedFleetStatus(battery));
        vehicleRepository.save(vehicle);

        session.setEndedAt(now);
        session.setEndLatitude(endLat);
        session.setEndLongitude(endLng);
        session.setEndBatteryLevel(battery);
        BigDecimal totalFee = calculateRideFee(session, now);
        session.setTotalFee(totalFee);
        BigDecimal alreadyPaid = paymentCustomRepository.sumSuccessfulAmountBySessionId(session.getId());
        if (session.getBooking() != null) {
            alreadyPaid = alreadyPaid.add(paymentCustomRepository.sumSuccessfulAmountByBookingId(session.getBooking().getId()));
        }
        if (alreadyPaid.compareTo(totalFee) >= 0) {
            session.setStatus(RideSessionStatus.COMPLETED);
        }
        // Nếu chưa thanh toán đủ, giữ IN_PROGRESS (DTO trả status AWAITING_PAYMENT) tới khi PaymentService hoàn tất
        RideSession updatedSession = rideSessionRepository.save(session);

        VehicleTelemetryLog endLog = VehicleTelemetryLog.builder()
                .vehicle(vehicle)
                .rideSession(updatedSession)
                .latitude(endLat)
                .longitude(endLng)
                .batteryLevel(battery)
                .speedKmh(0.0)
                .lockStatus("LOCKED")
                .recordedAt(now)
                .build();
        telemetryLogRepository.save(endLog);

        broadcastFleetSnapshot(vehicle, updatedSession);
        return mapToRideSessionDTO(updatedSession);
    }

    @Override
    @Transactional(readOnly = true)
    public RideSessionResponseDTO getRideSession(Long sessionId) {
        RideSession session = rideSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + sessionId));
        SecurityUtils.assertAdminOrOwner(
                session.getUser() != null ? session.getUser().getId() : null,
                userRepository,
                "Bạn không có quyền xem chuyến đi của người dùng khác.");
        return mapToRideSessionDTO(session);
    }

    @Override
    @Transactional(readOnly = true)
    public RideSessionResponseDTO getActiveRideForCurrentUser(Long userId) {
        User user = resolveUser(userId);
        return rideSessionRepository.findFirstByUser_IdAndStatusAndEndedAtIsNullOrderByStartedAtDesc(user.getId(), RideSessionStatus.IN_PROGRESS)
                .map(this::mapToRideSessionDTO)
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public MobilityStateResponseDTO getCurrentMobilityState() {
        Long userId = resolveUser(null).getId();
        var reservation = findActiveReservation(userId, LocalDateTime.now())
                .map(booking -> new MobilityStateResponseDTO.Reservation(
                        booking.getVehicle().getId(),
                        booking.getExpiredAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))
                .orElse(null);
        var activeRide = rideSessionRepository
                .findFirstByUser_IdAndStatusAndEndedAtIsNullOrderByStartedAtDesc(userId, RideSessionStatus.IN_PROGRESS)
                .map(this::mapToRideSessionDTO)
                .orElse(null);
        var awaitingPayment = rideSessionRepository
                .findFirstByUser_IdAndStatusAndEndedAtIsNotNullOrderByEndedAtDesc(userId, RideSessionStatus.IN_PROGRESS)
                .map(this::mapToRideSessionDTO)
                .filter(ride -> !Boolean.TRUE.equals(ride.getPaid()))
                .orElse(null);
        return new MobilityStateResponseDTO(reservation, activeRide, awaitingPayment);
    }

    @Override
    @Transactional(readOnly = true)
    public List<RideSessionResponseDTO> getRideHistory(Long userId) {
        User user = resolveUser(userId);
        return rideSessionRepository.findByUser_IdOrderByStartedAtDesc(user.getId()).stream()
                .map(this::mapToRideSessionDTO)
                .collect(Collectors.toList());
    }

    @Override
    @Scheduled(fixedDelay = 30000)
    public int releaseExpiredReservations() {
        LocalDateTime now = LocalDateTime.now();
        List<BookingStatus> expirable = List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED);
        List<Long> expired = bookingRepository.findExpiredBookingIds(expirable, now);
        int released = 0;
        for (Long bookingId : expired) {
            Vehicle vehicle = bookingRepository.findVehicleId(bookingId)
                    .flatMap(vehicleRepository::findByIdForUpdate).orElse(null);
            Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
            if (vehicle == null || booking == null || !expirable.contains(booking.getStatus())
                    || (booking.getExpiredAt() != null && booking.getExpiredAt().isAfter(now))
                    || (booking.getExpiredAt() == null && booking.getStationDock() != null)) {
                continue;
            }
            booking.setStatus(BookingStatus.EXPIRED);
            if (booking.getStationDock() != null) {
                dockAvailabilityService.updateDockStatus(booking.getStationDock().getId(), StationDockStatus.AVAILABLE);
            } else if ("RESERVED".equalsIgnoreCase(vehicle.getFleetStatus())
                    && bookingRepository.findFirstByVehicleIdAndStatusAndStationDockIsNullOrderByIdDesc(
                            vehicle.getId(), BookingStatus.CONFIRMED).isEmpty()) {
                resetParkedFleetStatus(vehicle);
                broadcastFleetSnapshot(vehicle, null);
            }
            released++;
        }
        return released;
    }

    @Scheduled(fixedDelay = 30000)
    public void releaseOrphanedReservations() {
        for (Long vehicleId : vehicleRepository.findOrphanedReservationVehicleIds(BookingStatus.CONFIRMED)) {
            vehicleRepository.findByIdForUpdate(vehicleId).ifPresent(vehicle -> {
                if ("RESERVED".equalsIgnoreCase(vehicle.getFleetStatus())
                        && bookingRepository.findFirstByVehicleIdAndStatusAndStationDockIsNullOrderByIdDesc(
                                vehicleId, BookingStatus.CONFIRMED).isEmpty()
                        && !rideSessionRepository.existsByVehicle_IdAndEndedAtIsNull(vehicleId)) {
                    resetParkedFleetStatus(vehicle);
                    broadcastFleetSnapshot(vehicle, null);
                }
            });
        }
    }

    private void releaseIfExpiredLocked(Vehicle vehicle, LocalDateTime now) {
        if (!"RESERVED".equalsIgnoreCase(vehicle.getFleetStatus())) {
            return;
        }
        bookingRepository.findFirstByVehicleIdAndStatusAndStationDockIsNullOrderByIdDesc(vehicle.getId(), BookingStatus.CONFIRMED)
                .ifPresent(active -> {
                    if (active.getExpiredAt() == null || !active.getExpiredAt().isAfter(now)) {
                        active.setStatus(BookingStatus.EXPIRED);
                        bookingRepository.save(active);
                        resetParkedFleetStatus(vehicle);
                        vehicleRepository.save(vehicle);
                        broadcastFleetSnapshot(vehicle, null);
                    }
                });
    }

    private void ensureParkedVehicleCanBeRented(Vehicle vehicle) {
        if (!"LOCKED".equalsIgnoreCase(vehicle.getLockStatus())
                || rideSessionRepository.existsByVehicle_IdAndEndedAtIsNull(vehicle.getId())) {
            throw new ConflictException("Phương tiện chưa ở trạng thái an toàn để cho thuê.");
        }
    }

    private void resetParkedFleetStatus(Vehicle vehicle) {
        if (rideSessionRepository.existsByVehicle_IdAndEndedAtIsNull(vehicle.getId())) {
            vehicle.setFleetStatus("IN_USE");
            vehicle.setLockStatus("UNLOCKED");
        } else {
            vehicle.setLockStatus("LOCKED");
            vehicle.setFleetStatus(runtimeConfigProvider.getParkedFleetStatus(vehicle.getBatteryLevel()));
        }
    }

    private User resolveUser(Long explicitUserId) {
        return SecurityUtils.resolveAuthorizedUser(explicitUserId, userRepository);
    }

    private User lockRider(Long requestedUserId) {
        Long userId = resolveUser(requestedUserId).getId();
        return userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách thuê."));
    }

    private Optional<Booking> findActiveReservation(Long userId, LocalDateTime now) {
        return bookingRepository.findFirstByUserIdAndStatusAndStationDockIsNullAndExpiredAtAfterOrderByIdDesc(
                userId, BookingStatus.CONFIRMED, now);
    }

    private BigDecimal calculateRideFee(RideSession session, LocalDateTime endedAt) {
        BigDecimal unlockFee = session.getFareUnlockFee();
        BigDecimal hourlyRate = session.getFareHourlyRate();
        BigDecimal ratePerKm = session.getFareDistanceRate();
        if (unlockFee == null || hourlyRate == null || ratePerKm == null) {
            PricingPolicy policy = resolvePricingPolicy(session.getVehicle(), session.getStartedAt());
            unlockFee = policy != null ? policy.getBasePrice() : DEFAULT_UNLOCK_FEE;
            hourlyRate = policy != null ? policy.getExtraFeePerHour() : DEFAULT_HOURLY_RATE;
            ratePerKm = runtimeConfigProvider.getDistanceRatePerKm();
        }

        long minutes = Math.max(1, Duration.between(session.getStartedAt(), endedAt).toMinutes());
        BigDecimal timeFee = hourlyRate
                .multiply(BigDecimal.valueOf(minutes))
                .divide(BigDecimal.valueOf(60), 0, RoundingMode.CEILING);

        double km = session.getDistanceKm() != null ? session.getDistanceKm() : 0.0;
        BigDecimal distanceFee = ratePerKm
                .multiply(BigDecimal.valueOf(km))
                .setScale(0, RoundingMode.HALF_UP);

        return unlockFee.add(timeFee).add(distanceFee).setScale(2, RoundingMode.HALF_UP);
    }

    private Map<Long, PricingPolicy> loadLatestPolicyMap() {
        Map<Long, PricingPolicy> map = new HashMap<>();
        for (PricingPolicy p : pricingPolicyRepository.findEffectivePoliciesUpTo(LocalDateTime.now())) {
            if (p.getVehicleType() != null) {
                map.putIfAbsent(p.getVehicleType().getId(), p);
            }
        }
        return map;
    }

    private PricingPolicy resolvePricingPolicy(Vehicle vehicle, LocalDateTime at) {
        if (vehicle == null || vehicle.getVehicleType() == null) {
            return null;
        }
        return pricingPolicyRepository
                .findFirstByVehicleType_IdAndEffectiveDateLessThanEqualOrderByEffectiveDateDescIdDesc(
                        vehicle.getVehicleType().getId(), at)
                .orElse(null);
    }

    private void validateCoordinates(Double lat, Double lng) {
        if (lat == null && lng == null) {
            return;
        }
        if (!GeoUtils.isValidCoordinatePair(lat, lng)) {
            throw new BusinessRuleViolationException("Cần cung cấp cặp vĩ độ và kinh độ hợp lệ.");
        }
    }

    private FleetVehicleResponseDTO mapToFleetVehicleDTO(
            Vehicle v,
            Double distanceMeters,
            Map<Long, String> stationNames,
            Map<Long, PricingPolicy> latestPolicies) {
        Long vtId = v.getVehicleType() != null ? v.getVehicleType().getId() : null;
        PricingPolicy policy = vtId != null ? latestPolicies.get(vtId) : null;
        return FleetVehicleResponseDTO.builder()
                .id(v.getId())
                .vehicleCode(v.getVehicleCode())
                .plate(v.getPlate())
                .brand(v.getBrand())
                .color(v.getColor())
                .vehicleTypeId(v.getVehicleType() != null ? v.getVehicleType().getId() : null)
                .vehicleTypeName(v.getVehicleType() != null ? v.getVehicleType().getTypeName() : null)
                .currentStationId(v.getCurrentStationId())
                .currentStationName(v.getCurrentStationId() != null ? stationNames.get(v.getCurrentStationId()) : null)
                .latitude(v.getLatitude())
                .longitude(v.getLongitude())
                .batteryLevel(v.getBatteryLevel())
                .lockStatus(v.getLockStatus())
                .fleetStatus(v.getFleetStatus())
                .distanceMeters(distanceMeters != null ? Math.round(distanceMeters * 10.0) / 10.0 : null)
                .unlockFee(policy != null ? policy.getBasePrice() : DEFAULT_UNLOCK_FEE)
                .hourlyRate(policy != null ? policy.getExtraFeePerHour() : DEFAULT_HOURLY_RATE)
                .build();
    }

    private RideSessionResponseDTO mapToRideSessionDTO(RideSession s) {
        Vehicle v = s.getVehicle();
        LocalDateTime effectiveEnd = s.getEndedAt() != null ? s.getEndedAt() : LocalDateTime.now();
        long durationMinutes = Math.max(1, Duration.between(s.getStartedAt(), effectiveEnd).toMinutes());
        BigDecimal estimated = s.getTotalFee() != null ? s.getTotalFee()
                : calculateRideFee(s, effectiveEnd);

        BigDecimal paidAmount = paymentCustomRepository.sumSuccessfulAmountBySessionId(s.getId());
        if (s.getBooking() != null) {
            paidAmount = paidAmount.add(paymentCustomRepository.sumSuccessfulAmountByBookingId(s.getBooking().getId()));
        }
        boolean isPaid = s.getStatus() == RideSessionStatus.COMPLETED
                || (s.getTotalFee() != null && paidAmount.compareTo(s.getTotalFee()) >= 0);

        return RideSessionResponseDTO.builder()
                .sessionId(s.getId())
                .sessionCode(s.getSessionCode())
                .userId(s.getUser() != null ? s.getUser().getId() : null)
                .username(s.getUser() != null ? s.getUser().getUsername() : null)
                .vehicleId(v != null ? v.getId() : null)
                .vehicleCode(v != null ? v.getVehicleCode() : null)
                .plate(s.getPlate())
                .vehicleBrand(v != null ? v.getBrand() : null)
                .vehicleTypeName(v != null && v.getVehicleType() != null ? v.getVehicleType().getTypeName() : null)
                .startLatitude(s.getStartLatitude())
                .startLongitude(s.getStartLongitude())
                .currentLatitude(s.getEndedAt() != null ? s.getEndLatitude() : v != null ? v.getLatitude() : null)
                .currentLongitude(s.getEndedAt() != null ? s.getEndLongitude() : v != null ? v.getLongitude() : null)
                .endLatitude(s.getEndLatitude())
                .endLongitude(s.getEndLongitude())
                .distanceKm(s.getDistanceKm() != null ? s.getDistanceKm() : 0.0)
                .currentBatteryLevel(s.getEndedAt() != null ? s.getEndBatteryLevel() : v != null ? v.getBatteryLevel() : null)
                .lockStatus(s.getEndedAt() != null ? "LOCKED" : v != null ? v.getLockStatus() : null)
                .startTime(s.getStartedAt().format(DATE_FORMAT))
                .endTime(s.getEndedAt() != null ? s.getEndedAt().format(DATE_FORMAT) : null)
                .durationMinutes(durationMinutes)
                .estimatedFee(estimated)
                .totalFee(s.getTotalFee())
                .status(s.getEndedAt() != null && !isPaid ? "AWAITING_PAYMENT" : s.getStatus().name())
                .paid(isPaid)
                .build();
    }

    private void broadcastFleetSnapshot(Vehicle v, RideSession session) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("vehicleId", v.getId());
        payload.put("vehicleCode", v.getVehicleCode());
        payload.put("latitude", v.getLatitude());
        payload.put("longitude", v.getLongitude());
        payload.put("batteryLevel", v.getBatteryLevel());
        payload.put("lockStatus", v.getLockStatus());
        payload.put("fleetStatus", v.getFleetStatus());
        payload.put("currentStationId", v.getCurrentStationId());
        payload.put("sessionId", session != null ? session.getId() : null);
        payload.put("timestamp", LocalDateTime.now().toString());
        sseEmitterManager.broadcastFleetEvent(payload);
    }
}
