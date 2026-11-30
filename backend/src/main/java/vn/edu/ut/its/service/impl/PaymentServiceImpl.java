package vn.edu.ut.its.service.impl;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import vn.edu.ut.its.config.VnpayConfig;
import vn.edu.ut.its.constant.BookingStatus;
import vn.edu.ut.its.constant.FeeType;
import vn.edu.ut.its.constant.PaymentMethod;
import vn.edu.ut.its.constant.PaymentStatus;
import vn.edu.ut.its.constant.RideSessionStatus;
import vn.edu.ut.its.dto.request.ManualStatusRequestDTO;
import vn.edu.ut.its.dto.request.PaymentRequestDTO;
import vn.edu.ut.its.dto.response.PaymentListResponseDTO;
import vn.edu.ut.its.dto.response.PaymentResponseDTO;
import vn.edu.ut.its.entity.Booking;
import vn.edu.ut.its.entity.RideSession;
import vn.edu.ut.its.entity.Payment;
import vn.edu.ut.its.entity.PricingPolicy;
import vn.edu.ut.its.entity.User;
import vn.edu.ut.its.exception.BusinessRuleViolationException;
import vn.edu.ut.its.exception.InvalidStateTransitionException;
import vn.edu.ut.its.exception.ResourceNotFoundException;
import vn.edu.ut.its.repository.BookingRepository;
import vn.edu.ut.its.repository.RideSessionRepository;
import vn.edu.ut.its.repository.PaymentCustomRepository;
import vn.edu.ut.its.repository.PaymentRepository;
import vn.edu.ut.its.repository.UserRepository;
import vn.edu.ut.its.repository.VehicleRepository;
import vn.edu.ut.its.security.SecurityUtils;
import vn.edu.ut.its.service.PaymentService;
import vn.edu.ut.its.util.VnpayUtil;

/**
 * Implementation of PaymentService. Handles all payment business logic
 * Supports booking deposits, ride fares, cash and electronic payments.
 */
@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
public class PaymentServiceImpl implements PaymentService {

    private final PaymentRepository paymentRepository;
    private final PaymentCustomRepository paymentCustomRepository;
    private final RideSessionRepository rideSessionRepository;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final VehicleRepository vehicleRepository;
    private final VnpayConfig vnpayConfig;

    private static final DateTimeFormatter RESPONSE_DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");
    private static final DateTimeFormatter REQUEST_DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-uuuu")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter VNPAY_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private static final long VNPAY_ORDER_MINUTES = 15;

    // ==================== CREATE - Tạo thanh toán ====================
    @Override
    public PaymentResponseDTO createPayment(PaymentRequestDTO requestDTO, HttpServletRequest request) {
        validateMutualExclusivity(requestDTO);

        FeeType feeType = requestDTO.getFeeType();
        if (feeType == FeeType.HISTORICAL_ADJUSTMENT) {
            throw new BusinessRuleViolationException("Hệ thống chỉ nhận thanh toán cước chuyến đi hoặc tiền cọc đặt giữ xe.");
        }

        if (requestDTO.getBookingId() != null && feeType != FeeType.BOOKING_DEPOSIT) {
            throw new BusinessRuleViolationException(
                    "Loại phí của lượt đặt giữ phải là BOOKING_DEPOSIT.");
        }
        if (requestDTO.getRideSessionId() != null && feeType == FeeType.BOOKING_DEPOSIT) {
            throw new BusinessRuleViolationException(
                    "Loại phí của chuyến đi phải là RIDE_FEE.");
        }

        PaymentMethod paymentMethod = requestDTO.getPaymentMethod();
        if (paymentMethod != PaymentMethod.Cash && paymentMethod != PaymentMethod.Vnpay) {
            throw new BusinessRuleViolationException("Phương thức thanh toán được hỗ trợ: tiền mặt hoặc VNPay.");
        }
        if (paymentMethod == PaymentMethod.Vnpay && !isVnpayAvailable()) {
            throw new BusinessRuleViolationException("VNPay Sandbox hiện không khả dụng.");
        }
        if (paymentMethod == PaymentMethod.Vnpay && requestDTO.getAmount().compareTo(BigDecimal.valueOf(1000)) < 0) {
            throw new BusinessRuleViolationException("Số tiền VNPay tối thiểu là 1.000đ. Có thể dùng tiền mặt.");
        }
        String cashRequestKey = paymentMethod == PaymentMethod.Cash && request != null
                ? request.getHeader("Idempotency-Key") : null;
        if (cashRequestKey != null && !cashRequestKey.matches("[a-z0-9][a-z0-9._:-]{0,99}")) {
            throw new BusinessRuleViolationException("Idempotency-Key phải có 1–100 ký tự chữ thường, số hoặc dấu . _ : -.");
        }

        RideSession rideSession = null;
        Booking booking = null;
        List<Payment> pending;

        if (requestDTO.getRideSessionId() != null) {
            rideSession = rideSessionRepository.findByIdForUpdate(requestDTO.getRideSessionId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                    "Không tìm thấy chuyến đi với ID: " + requestDTO.getRideSessionId()));

            SecurityUtils.assertAdminOrOwner(
                    rideSession.getUser() != null ? rideSession.getUser().getId() : null,
                    userRepository,
                    "Bạn không có quyền thanh toán cho chuyến đi của người dùng khác.");

            if (cashRequestKey != null) {
                var previous = paymentRepository.findByRideSession_IdAndCashRequestKey(rideSession.getId(), cashRequestKey);
                if (previous.isPresent()) {
                    return replayCashPayment(previous.get(), requestDTO);
                }
            }
            if (feeType == FeeType.RIDE_FEE) {
                validateOverpayment(requestDTO.getAmount(), rideSession);
            }
            pending = paymentRepository.findByRideSession_IdAndStatus(rideSession.getId(), PaymentStatus.PENDING);
        } else {
            booking = lockBooking(requestDTO.getBookingId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                    "Không tìm thấy lượt đặt giữ với ID: " + requestDTO.getBookingId()));

            SecurityUtils.assertAdminOrOwner(
                    booking.getUser() != null ? booking.getUser().getId() : null,
                    userRepository,
                    "Bạn không có quyền thanh toán cho lượt đặt giữ của người dùng khác.");

            if (cashRequestKey != null) {
                var previous = paymentRepository.findByBooking_IdAndCashRequestKey(booking.getId(), cashRequestKey);
                if (previous.isPresent()) {
                    return replayCashPayment(previous.get(), requestDTO);
                }
            }
            validateBookingDeposit(requestDTO.getAmount(), booking);
            pending = paymentRepository.findByBooking_IdAndStatus(booking.getId(), PaymentStatus.PENDING);
        }

        Payment openOrder = null;
        LocalDateTime now = LocalDateTime.now();
        for (Payment candidate : pending) {
            if (candidate.getPaymentMethod() != PaymentMethod.Vnpay) {
                continue;
            }
            if (openOrder == null || candidate.getId() < openOrder.getId()) {
                openOrder = candidate;
            }
        }
        if (openOrder != null) {
            if (isVnpayOrderExpired(openOrder, now)) {
                throw new BusinessRuleViolationException("Liên kết VNPay đã hết hạn. Cần đối chiếu giao dịch cũ trước khi thanh toán lại.");
            }
            if (paymentMethod != PaymentMethod.Vnpay || openOrder.getAmount().compareTo(requestDTO.getAmount()) != 0) {
                throw new BusinessRuleViolationException("Giao dịch VNPay đang chờ xác nhận. Hãy kiểm tra lại trước khi thanh toán tiếp.");
            }
            PaymentResponseDTO response = mapToResponseDTO(openOrder);
            response.setPaymentUrl(generateVnpayUrl(openOrder, request));
            return response;
        }

        Payment payment = Payment.builder()
                .amount(requestDTO.getAmount())
                .paymentMethod(paymentMethod)
                .cashRequestKey(cashRequestKey)
                .feeType(feeType)
                .rideSession(rideSession)
                .booking(booking)
                .status(paymentMethod == PaymentMethod.Cash ? PaymentStatus.SUCCESS : PaymentStatus.PENDING)
                .paymentTime(now)
                .build();

        Payment savedPayment = paymentRepository.save(payment);

        PaymentResponseDTO responseDTO = mapToResponseDTO(savedPayment);

        if (paymentMethod == PaymentMethod.Vnpay) {
            String vnpayUrl = generateVnpayUrl(savedPayment, request);
            responseDTO.setPaymentUrl(vnpayUrl);
        }

        if (savedPayment.getStatus() == PaymentStatus.SUCCESS && savedPayment.getRideSession() != null) {
            checkAndCompleteRideSession(savedPayment.getRideSession());
        }
        if (savedPayment.getStatus() == PaymentStatus.SUCCESS && savedPayment.getBooking() != null) {
            confirmBookingDeposit(savedPayment.getBooking());
        }

        return responseDTO;
    }

    private PaymentResponseDTO replayCashPayment(Payment payment, PaymentRequestDTO request) {
        if (payment.getAmount().compareTo(request.getAmount()) != 0 || payment.getFeeType() != request.getFeeType()) {
            throw new vn.edu.ut.its.exception.ConflictException("Idempotency-Key đã được dùng cho nội dung thanh toán khác.");
        }
        return mapToResponseDTO(payment);
    }

    // ==================== GET - Danh sách giao dịch ====================
    @Override
    @Transactional(readOnly = true)
    public PaymentListResponseDTO getPayments(String paymentMethod, String status, String fromDate) {
        PaymentMethod parsedMethod = null;
        if (paymentMethod != null && !paymentMethod.isBlank()) {
            try {
                parsedMethod = PaymentMethod.fromString(paymentMethod);
            } catch (IllegalArgumentException ex) {
                throw new BusinessRuleViolationException("Phương thức thanh toán không hợp lệ.");
            }
        }

        // Convert status String to PaymentStatus enum (nullable)
        PaymentStatus parsedStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                parsedStatus = PaymentStatus.valueOf(status.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new BusinessRuleViolationException(
                        "Trạng thái '" + status + "' không hợp lệ. Các giá trị hợp lệ: PENDING, SUCCESS, FAILED.");
            }
        }

        // Convert fromDate String (DD-MM-YYYY) to LocalDateTime (nullable)
        LocalDateTime parsedFromDateTime = null;
        if (fromDate != null && !fromDate.isBlank()) {
            try {
                parsedFromDateTime = LocalDate.parse(fromDate.trim(), REQUEST_DATE_FORMAT).atStartOfDay();
            } catch (DateTimeParseException ex) {
                throw new BusinessRuleViolationException("Ngày bắt đầu phải là ngày hợp lệ theo định dạng dd-MM-yyyy.");
            }
        }

        List<Payment> payments = paymentCustomRepository.findByFilters(parsedMethod, parsedStatus, parsedFromDateTime);

        User currentUser = SecurityUtils.getAuthenticatedUser(userRepository).orElse(null);
        if (currentUser != null && !SecurityUtils.isAdmin(currentUser)) {
            Long uid = currentUser.getId();
            payments = payments.stream()
                    .filter(p -> isOwnedByUser(p, uid))
                    .collect(Collectors.toList());
        }

        List<PaymentResponseDTO> data = payments.stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());

        return PaymentListResponseDTO.builder()
                .totalItems(data.size())
                .message("Lấy danh sách giao dịch thành công")
                .data(data)
                .build();
    }

    // ==================== GET - Chi tiết biên lai ====================
    @Override
    @Transactional(readOnly = true)
    public PaymentResponseDTO getPaymentById(Long id) {
        Payment payment = paymentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                "Không tìm thấy giao dịch thanh toán với ID: " + id));

        SecurityUtils.assertAdminOrOwner(resolvePaymentOwnerId(payment), userRepository,
                "Bạn không có quyền xem biên lai thanh toán của người dùng khác.");

        return mapToResponseDTO(payment);
    }

    @Override
    @Transactional(readOnly = true)
    public vn.edu.ut.its.dto.response.PaymentDebtResponseDTO getRemainingDebt(Long sessionId) {
        RideSession session = rideSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + sessionId));

        SecurityUtils.assertAdminOrOwner(
                session.getUser() != null ? session.getUser().getId() : null,
                userRepository,
                "Bạn không có quyền xem công nợ chuyến đi của người dùng khác.");

        BigDecimal totalFee = requireFinalRideFee(session);

        BigDecimal sumPaid = paymentCustomRepository.sumSuccessfulAmountBySessionId(session.getId());
        if (session.getBooking() != null) {
            sumPaid = sumPaid.add(paymentCustomRepository.sumSuccessfulAmountByBookingId(session.getBooking().getId()));
        }

        BigDecimal remainingDebt = totalFee.subtract(sumPaid).max(BigDecimal.ZERO);

        return vn.edu.ut.its.dto.response.PaymentDebtResponseDTO.builder()
                .sessionId(session.getId())
                .totalFee(totalFee)
                .paidFee(sumPaid)
                .remainingFee(remainingDebt)
                .vnpayAvailable(isVnpayAvailable() && remainingDebt.compareTo(BigDecimal.valueOf(1000)) >= 0)
                .build();
    }

    @Override
    public PaymentResponseDTO updatePaymentStatus(Long id, ManualStatusRequestDTO requestDTO) {
        Payment payment = findPaymentForSettlement(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                "Không tìm thấy giao dịch thanh toán với ID: " + id));

        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new InvalidStateTransitionException(
                    "Giao dịch này đã ở trạng thái " + payment.getStatus() + ", không thể can thiệp thay đổi.");
        }

        if (requestDTO.getNote() == null || requestDTO.getNote().isBlank()
                || requestDTO.getNote().trim().length() < 10) {
            throw new InvalidStateTransitionException(
                    "Lý do cập nhật thủ công phải có ít nhất 10 ký tự.",
                    "MISSING_AUDIT_NOTE");
        }

        PaymentStatus newStatus = requestDTO.getStatus();
        if (newStatus != PaymentStatus.SUCCESS && newStatus != PaymentStatus.FAILED) {
            throw new BusinessRuleViolationException(
                    "Chỉ được phép cập nhật thủ công sang trạng thái SUCCESS hoặc FAILED.");
        }

        if (newStatus == PaymentStatus.SUCCESS) {
            if (payment.getRideSession() != null) {
                validateOverpayment(payment.getAmount(), payment.getRideSession());
            } else if (payment.getBooking() != null) {
                validateBookingDeposit(payment.getAmount(), payment.getBooking());
            }
            payment.setPaymentTime(LocalDateTime.now());
        }
        payment.setStatus(newStatus);

        Payment updatedPayment = paymentRepository.save(payment);

        if (newStatus == PaymentStatus.SUCCESS && updatedPayment.getRideSession() != null) {
            checkAndCompleteRideSession(updatedPayment.getRideSession());
        }
        if (newStatus == PaymentStatus.SUCCESS && updatedPayment.getBooking() != null) {
            confirmBookingDeposit(updatedPayment.getBooking());
        }

        return mapToResponseDTO(updatedPayment);
    }

    // ==================== PATCH - Hủy giao dịch ====================
    @Override
    public PaymentResponseDTO cancelPayment(Long id) {
        Payment payment = findPaymentForSettlement(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                "Không tìm thấy giao dịch thanh toán với ID: " + id));

        SecurityUtils.assertAdminOrOwner(resolvePaymentOwnerId(payment), userRepository,
                "Bạn không có quyền hủy giao dịch thanh toán của người dùng khác.");

        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new InvalidStateTransitionException(
                    "Chỉ có thể hủy giao dịch đang ở trạng thái PENDING. Giao dịch hiện tại đang ở trạng thái "
                    + payment.getStatus() + ".");
        }
        if (payment.getPaymentMethod() == PaymentMethod.Vnpay) {
            throw new BusinessRuleViolationException("Kết quả VNPay cần được xác nhận từ cổng thanh toán hoặc đối chiếu bởi quản trị viên.");
        }

        payment.setStatus(PaymentStatus.FAILED);
        Payment cancelledPayment = paymentRepository.save(payment);
        return mapToResponseDTO(cancelledPayment);
    }

    // ==================== VNPAY IPN Webhook ====================
    @Override
    public ResponseEntity<String> processVnpayIpn(HttpServletRequest request) {
        try {
            if (!isVnpayAvailable()) {
                return ResponseEntity.ok("{\"RspCode\":\"97\",\"Message\":\"Invalid Checksum\"}");
            }

            Map<String, String> fields = new HashMap<>();
            for (java.util.Enumeration<String> params = request.getParameterNames(); params.hasMoreElements();) {
                String fieldName = params.nextElement();
                String fieldValue = request.getParameter(fieldName);
                if (fieldValue != null && fieldValue.length() > 0) {
                    fields.put(fieldName, fieldValue);
                }
            }

            String vnp_SecureHash = request.getParameter("vnp_SecureHash");
            if (vnp_SecureHash == null || vnp_SecureHash.isBlank()) {
                return ResponseEntity.ok("{\"RspCode\":\"97\",\"Message\":\"Invalid Checksum\"}");
            }
            fields.remove("vnp_SecureHashType");
            fields.remove("vnp_SecureHash");

            // Validate signature
            String signValue = VnpayUtil.hashAllFields(fields, vnpayConfig.getSecretKey());
            if (!signValue.equalsIgnoreCase(vnp_SecureHash)) {
                return ResponseEntity.ok("{\"RspCode\":\"97\",\"Message\":\"Invalid Checksum\"}");
            }

            Long paymentId;
            try {
                paymentId = Long.parseLong(fields.get("vnp_TxnRef"));
            } catch (Exception e) {
                return ResponseEntity.ok("{\"RspCode\":\"01\",\"Message\":\"Order not found\"}");
            }

            Payment payment = findPaymentForSettlement(paymentId).orElse(null);
            if (payment == null || payment.getPaymentMethod() != PaymentMethod.Vnpay) {
                return ResponseEntity.ok("{\"RspCode\":\"01\",\"Message\":\"Order not found\"}");
            }

            BigDecimal vnpAmount;
            try {
                vnpAmount = new BigDecimal(fields.get("vnp_Amount")).divide(new BigDecimal("100"));
            } catch (Exception e) {
                return ResponseEntity.ok("{\"RspCode\":\"04\",\"Message\":\"Invalid amount\"}");
            }
            if (payment.getAmount().compareTo(vnpAmount) != 0) {
                return ResponseEntity.ok("{\"RspCode\":\"04\",\"Message\":\"Invalid amount\"}");
            }

            if (payment.getStatus() != PaymentStatus.PENDING) {
                return ResponseEntity.ok("{\"RspCode\":\"02\",\"Message\":\"Order already confirmed\"}");
            }

            if ("00".equals(fields.get("vnp_ResponseCode")) && "00".equals(fields.get("vnp_TransactionStatus"))) {
                // Guard against duplicate settlement after the ride/booking is already paid
                if (payment.getRideSession() != null) {
                    RideSession session = payment.getRideSession();
                    if (session.getStatus() == RideSessionStatus.COMPLETED || remainingDebtForSession(session).compareTo(payment.getAmount()) < 0) {
                        payment.setStatus(PaymentStatus.FAILED);
                        paymentRepository.save(payment);
                        return ResponseEntity.ok("{\"RspCode\":\"02\",\"Message\":\"Order already confirmed\"}");
                    }
                }
                if (payment.getBooking() != null
                        && paymentCustomRepository.sumSuccessfulAmountByBookingId(payment.getBooking().getId()).signum() > 0) {
                    payment.setStatus(PaymentStatus.FAILED);
                    paymentRepository.save(payment);
                    return ResponseEntity.ok("{\"RspCode\":\"02\",\"Message\":\"Order already confirmed\"}");
                }
                payment.setStatus(PaymentStatus.SUCCESS);
                payment.setPaymentTime(LocalDateTime.now());
            } else {
                payment.setStatus(PaymentStatus.FAILED);
            }

            paymentRepository.save(payment);

            // If this payment was for a Booking, confirm it
            if (payment.getStatus() == PaymentStatus.SUCCESS && payment.getBooking() != null) {
                confirmBookingDeposit(payment.getBooking());
            }

            // If this payment was for a RideSession, check if fully paid to complete it
            if (payment.getStatus() == PaymentStatus.SUCCESS && payment.getRideSession() != null) {
                checkAndCompleteRideSession(payment.getRideSession());
            }

            return ResponseEntity.ok("{\"RspCode\":\"00\",\"Message\":\"Confirm Success\"}");
        } catch (Exception e) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            log.error("Không thể xác nhận giao dịch VNPay.", e);
            return ResponseEntity.ok("{\"RspCode\":\"99\",\"Message\":\"Unknown error\"}");
        }
    }

    @Override
    public ResponseEntity<String> processVnpayReturn() {
        String html = """
                <!DOCTYPE html>
                <html lang="vi">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>Trạng thái thanh toán VNPay</title>
                  <style>
                    body { font-family: system-ui, sans-serif; display: flex; justify-content: center; align-items: center; min-height: 100vh; margin: 0; background: #f8fafc; }
                    .card { background: #fff; padding: 28px; border-radius: 16px; box-shadow: 0 8px 24px rgba(0,0,0,0.08); text-align: center; max-width: 360px; }
                    h2 { color: #1e293b; margin-bottom: 8px; }
                    p { color: #475569; font-size: 14px; }
                  </style>
                </head>
                <body>
                  <div class="card">
                    <h2>Kiểm tra thanh toán VNPay</h2>
                    <p>Quay lại ứng dụng ITS Shared Mobility để xem trạng thái giao dịch đã được xác nhận.</p>
                  </div>
                </body>
                </html>
                """;
        return ResponseEntity.ok()
                .header("Content-Type", "text/html; charset=UTF-8")
                .header("Cache-Control", "no-store")
                .body(html);
    }

    // ==================== Private Helpers ====================
    private Optional<Payment> findPaymentForSettlement(Long id) {
        var target = paymentRepository.findTarget(id).orElse(null);
        if (target == null) {
            return Optional.empty();
        }
        if (target.getRideSessionId() != null) {
            rideSessionRepository.findByIdForUpdate(target.getRideSessionId());
        } else if (target.getBookingId() != null) {
            lockBooking(target.getBookingId());
        }
        return paymentRepository.findById(id);
    }

    private Optional<Booking> lockBooking(Long bookingId) {
        return bookingRepository.findVehicleId(bookingId)
                .flatMap(vehicleRepository::findByIdForUpdate)
                .flatMap(vehicle -> bookingRepository.findByIdForUpdate(bookingId));
    }

    private boolean canPayBookingDeposit(Booking booking) {
        return (booking.getStatus() == BookingStatus.PENDING || booking.getStatus() == BookingStatus.CONFIRMED)
                && (booking.getExpiredAt() == null || booking.getExpiredAt().isAfter(LocalDateTime.now()));
    }

    private void confirmBookingDeposit(Booking booking) {
        if (booking.getStatus() == BookingStatus.PENDING && canPayBookingDeposit(booking)) {
            booking.setStatus(BookingStatus.CONFIRMED);
        }
    }

    private String generateVnpayUrl(Payment payment, HttpServletRequest request) {
        String vnp_Version = VnpayConfig.VNP_VERSION;
        String vnp_Command = VnpayConfig.VNP_COMMAND;
        String vnp_TxnRef = String.valueOf(payment.getId());
        String vnp_IpAddr = VnpayUtil.getIpAddress(request);
        String vnp_TmnCode = vnpayConfig.getVnpTmnCode();

        Map<String, String> vnp_Params = new HashMap<>();
        vnp_Params.put("vnp_Version", vnp_Version);
        vnp_Params.put("vnp_Command", vnp_Command);
        vnp_Params.put("vnp_TmnCode", vnp_TmnCode);

        // VNPAY expects amount * 100
        BigDecimal amountInVND = payment.getAmount().multiply(new BigDecimal("100"));
        vnp_Params.put("vnp_Amount", String.valueOf(amountInVND.longValue()));

        vnp_Params.put("vnp_CurrCode", "VND");
        vnp_Params.put("vnp_TxnRef", vnp_TxnRef);

        // Order Info
        vnp_Params.put("vnp_OrderInfo", "Thanh toan don hang " + vnp_TxnRef);
        vnp_Params.put("vnp_OrderType", "other");

        vnp_Params.put("vnp_Locale", "vn");
        vnp_Params.put("vnp_ReturnUrl", vnpayConfig.getVnpReturnUrl());
        vnp_Params.put("vnp_IpAddr", vnp_IpAddr);

        var issuedAt = payment.getPaymentTime().atZone(ZoneId.systemDefault());
        vnp_Params.put("vnp_CreateDate", VNPAY_DATE_FORMAT.format(issuedAt));
        vnp_Params.put("vnp_ExpireDate", VNPAY_DATE_FORMAT.format(issuedAt.plusMinutes(VNPAY_ORDER_MINUTES)));

        String queryUrl = VnpayUtil.getPaymentURL(vnp_Params, true);
        String hashData = VnpayUtil.getPaymentURL(vnp_Params, false);
        String vnp_SecureHash = VnpayUtil.hmacSHA512(vnpayConfig.getSecretKey(), hashData);
        queryUrl += "&vnp_SecureHash=" + vnp_SecureHash;

        return vnpayConfig.getVnpPayUrl() + "?" + queryUrl;
    }

    /**
     * Validate rằng client phải truyền đúng 1 trong 2 tham số rideSessionId
     * hoặc bookingId.
     */
    private void validateMutualExclusivity(PaymentRequestDTO dto) {
        boolean hasSession = dto.getRideSessionId() != null;
        boolean hasBooking = dto.getBookingId() != null;

        if (hasSession && hasBooking) {
            throw new BusinessRuleViolationException(
                    "Không thể truyền đồng thời cả ride_session_id và booking_id. Vui lòng chỉ truyền một trong hai.");
        }
        if (!hasSession && !hasBooking) {
            throw new BusinessRuleViolationException(
                    "Bắt buộc phải truyền ride_session_id hoặc booking_id.");
        }
    }

    /**
     * E2: Validate Fixed Fee Mismatch. Kiểm tra số tiền thanh toán phải khớp
     * 100% với mức niêm yết.
     */
    private void validateBookingDeposit(BigDecimal amount, Booking booking) {
        if (!canPayBookingDeposit(booking)) {
            throw new BusinessRuleViolationException("Đơn đặt giữ xe hiện ở trạng thái " + booking.getStatus() + ", không thể thanh toán tiền cọc.");
        }
        if (paymentCustomRepository.sumSuccessfulAmountByBookingId(booking.getId()).signum() > 0) {
            throw new BusinessRuleViolationException("Đơn đặt giữ xe này đã được thanh toán tiền cọc trước đó.");
        }
        if (booking.getVehicle() == null || booking.getVehicle().getVehicleType() == null) {
            throw new BusinessRuleViolationException("Không xác định được loại xe để tra cứu tiền cọc.");
        }
        List<PricingPolicy> policies = booking.getVehicle().getVehicleType().getPricingPolicies();
        if (policies == null || policies.isEmpty()) {
            throw new BusinessRuleViolationException("Chưa có bảng giá cho loại xe này.");
        }

        LocalDateTime now = LocalDateTime.now();
        PricingPolicy latestPolicy = policies.stream()
                .filter(policy -> !policy.getEffectiveDate().isAfter(now))
                .max(Comparator.comparing(PricingPolicy::getEffectiveDate))
                .orElseThrow(() -> new BusinessRuleViolationException("Không tìm thấy bảng giá đang có hiệu lực."));
        if (amount.compareTo(latestPolicy.getBasePrice()) != 0) {
            throw new BusinessRuleViolationException(
                    "Số tiền thanh toán không khớp với tiền cọc đặt giữ xe.");
        }
    }

    /**
     * E3: Validate Overpayment Violation. Kiểm tra tổng tiền thanh toán không
     * vượt quá total_fee còn nợ của chuyến đi.
     */
    private void validateOverpayment(BigDecimal amount, RideSession session) {
        if (session.getStatus() == RideSessionStatus.COMPLETED) {
            throw new BusinessRuleViolationException("Chuyến đi này đã hoàn tất thanh toán.");
        }
        BigDecimal remainingDebt = remainingDebtForSession(session);
        if (remainingDebt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleViolationException("Chuyến đi này không còn dư nợ cần thanh toán.");
        }
        if (amount.compareTo(remainingDebt) > 0) {
            throw new BusinessRuleViolationException(
                    "Tổng số tiền thanh toán vượt quá cước chuyến đi.");
        }
    }

    private BigDecimal remainingDebtForSession(RideSession session) {
        BigDecimal totalFee = requireFinalRideFee(session);
        BigDecimal sumPaid = paymentCustomRepository.sumSuccessfulAmountBySessionId(session.getId());
        if (session.getBooking() != null) {
            sumPaid = sumPaid.add(paymentCustomRepository.sumSuccessfulAmountByBookingId(session.getBooking().getId()));
        }
        BigDecimal remaining = totalFee.subtract(sumPaid);
        return remaining.compareTo(BigDecimal.ZERO) > 0 ? remaining : BigDecimal.ZERO;
    }

    private boolean isVnpayAvailable() {
        return vnpayConfig.isEnabled()
                && vnpayConfig.getSecretKey() != null && !vnpayConfig.getSecretKey().isBlank()
                && vnpayConfig.getVnpTmnCode() != null && !vnpayConfig.getVnpTmnCode().isBlank()
                && vnpayConfig.getVnpReturnUrl() != null && !vnpayConfig.getVnpReturnUrl().isBlank()
                && vnpayConfig.getVnpPayUrl() != null && !vnpayConfig.getVnpPayUrl().isBlank();
    }

    private boolean isVnpayOrderExpired(Payment payment, LocalDateTime now) {
        return !payment.getPaymentTime().plusMinutes(VNPAY_ORDER_MINUTES).isAfter(now);
    }

    private Long resolvePaymentOwnerId(Payment payment) {
        if (payment.getRideSession() != null && payment.getRideSession().getUser() != null) {
            return payment.getRideSession().getUser().getId();
        }
        if (payment.getBooking() != null && payment.getBooking().getUser() != null) {
            return payment.getBooking().getUser().getId();
        }
        return null;
    }

    private boolean isOwnedByUser(Payment payment, Long userId) {
        Long ownerId = resolvePaymentOwnerId(payment);
        return ownerId != null && ownerId.equals(userId);
    }

    private BigDecimal requireFinalRideFee(RideSession session) {
        if (session.getEndedAt() == null || session.getTotalFee() == null) {
            throw new BusinessRuleViolationException("Vui lòng kết thúc chuyến đi trước khi thanh toán.");
        }
        return session.getTotalFee();
    }

    /**
     * Tự động kiểm tra và chuyển trạng thái RideSession sang COMPLETED nếu
     * đã thanh toán đủ.
     */
    private void checkAndCompleteRideSession(RideSession session) {
        if (session.getEndedAt() == null || session.getTotalFee() == null
                || session.getStatus() == vn.edu.ut.its.constant.RideSessionStatus.COMPLETED) {
            return;
        }

        BigDecimal sumPaid = paymentCustomRepository.sumSuccessfulAmountBySessionId(session.getId());
        if (session.getBooking() != null) {
            sumPaid = sumPaid.add(paymentCustomRepository.sumSuccessfulAmountByBookingId(session.getBooking().getId()));
        }
        BigDecimal remainingDebt = session.getTotalFee().subtract(sumPaid);

        if (remainingDebt.compareTo(BigDecimal.ZERO) <= 0) {
            session.setStatus(vn.edu.ut.its.constant.RideSessionStatus.COMPLETED);
            rideSessionRepository.save(session);
        }
    }



    /**
     * Map Payment entity to PaymentResponseDTO.
     */
    private PaymentResponseDTO mapToResponseDTO(Payment payment) {
        return PaymentResponseDTO.builder()
                .id(payment.getId())
                .rideSessionId(payment.getRideSession() != null ? payment.getRideSession().getId() : null)
                .bookingId(payment.getBooking() != null ? payment.getBooking().getId() : null)
                .amount(payment.getAmount())
                .paymentMethod(payment.getPaymentMethod())
                .feeType(payment.getFeeType())
                .paymentTime(payment.getPaymentTime() != null
                        ? payment.getPaymentTime().format(RESPONSE_DATE_FORMAT)
                        : null)
                .status(payment.getStatus())
                .build();
    }
}
