package vn.edu.ut.its;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import vn.edu.ut.its.constant.FeeType;
import vn.edu.ut.its.constant.PaymentMethod;
import vn.edu.ut.its.constant.PaymentStatus;
import vn.edu.ut.its.dto.mobility.StartRideRequestDTO;
import vn.edu.ut.its.dto.request.PaymentRequestDTO;
import vn.edu.ut.its.exception.BusinessRuleViolationException;
import vn.edu.ut.its.exception.ConflictException;
import vn.edu.ut.its.repository.UserRepository;
import vn.edu.ut.its.repository.PaymentRepository;
import vn.edu.ut.its.repository.RideSessionRepository;
import vn.edu.ut.its.service.PaymentService;
import vn.edu.ut.its.service.RideSessionService;
import vn.edu.ut.its.service.ReportService;
import vn.edu.ut.its.service.SharedMobilityService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "its.demo.seed=true")
@ActiveProfiles("test")
@DirtiesContext
class RideLifecycleTest {

    @Autowired
    private UserRepository users;
    @Autowired
    private SharedMobilityService mobility;
    @Autowired
    private PaymentService payments;
    @Autowired
    private PaymentRepository paymentRecords;
    @Autowired
    private RideSessionService sessions;
    @Autowired
    private RideSessionRepository rideSessions;
    @Autowired
    private ReportService reports;

    @Test
    void chargesTheFinalFareOnlyAfterTheRideEnds() {
        String today = LocalDate.now().toString();
        var before = reports.getRideFlowReport(today, today, null);
        Long userId = users.findByUsername("user").orElseThrow().getId();
        var started = mobility.startRide(StartRideRequestDTO.builder()
                .userId(userId).vehicleCode("ITS-BK-003").build());
        Long sessionId = started.getSessionId();

        assertEquals(sessionId, mobility.getActiveRideForCurrentUser(userId).getSessionId());
        assertThrows(BusinessRuleViolationException.class, () -> payments.getRemainingDebt(sessionId));
        var prematurePayment = new PaymentRequestDTO(
                sessionId, null, BigDecimal.valueOf(10000), PaymentMethod.Cash, FeeType.RIDE_FEE);
        assertThrows(BusinessRuleViolationException.class, () -> payments.createPayment(prematurePayment, null));

        var ended = mobility.endRide(sessionId, null);
        assertEquals("AWAITING_PAYMENT", ended.getStatus());
        var active = mobility.getActiveRideForCurrentUser(userId);
        assertTrue(active == null || !sessionId.equals(active.getSessionId()));
        var awaitingPayment = sessions.getRideSessions(null, "AWAITING_PAYMENT", null).getData();
        assertTrue(awaitingPayment.stream().anyMatch(s -> sessionId.equals(s.getId())
                && "AWAITING_PAYMENT".equals(s.getStatus())
                && started.getSessionCode().equals(s.getSessionCode())));
        var ride = rideSessions.findById(sessionId).orElseThrow();
        ride.setStartedAt(ride.getStartedAt().minusDays(1));
        rideSessions.save(ride);
        var flow = reports.getRideFlowReport(today, today, null);
        assertEquals(before.getTotalRidesStarted(), flow.getTotalRidesStarted());
        assertEquals(before.getTotalRidesEnded() + 1, flow.getTotalRidesEnded());

        var obsoletePayment = new PaymentRequestDTO(
                sessionId, null, ended.getTotalFee(), PaymentMethod.Cash, FeeType.HISTORICAL_ADJUSTMENT);
        assertThrows(BusinessRuleViolationException.class, () -> payments.createPayment(obsoletePayment, null));

        var fare = payments.getRemainingDebt(sessionId).getRemainingFee();
        assertEquals(0, ended.getTotalFee().compareTo(fare));
        var payment = new PaymentRequestDTO(sessionId, null, fare, PaymentMethod.Cash, FeeType.RIDE_FEE);
        assertEquals(PaymentStatus.SUCCESS, payments.createPayment(payment, null).getStatus());
        assertEquals("COMPLETED", mobility.getRideSession(sessionId).getStatus());
        assertEquals(0, payments.getRemainingDebt(sessionId).getRemainingFee().signum());
    }

    @Test
    void simultaneousCashConfirmationsRecordOnlyTheFinalFare() throws Exception {
        Long userId = users.findByUsername("user").orElseThrow().getId();
        var started = mobility.startRide(StartRideRequestDTO.builder()
                .userId(userId).vehicleCode("ITS-BK-003").build());
        var ended = mobility.endRide(started.getSessionId(), null);
        var payment = new PaymentRequestDTO(ended.getSessionId(), null, ended.getTotalFee(),
                PaymentMethod.Cash, FeeType.RIDE_FEE);

        var executor = Executors.newFixedThreadPool(2);
        var ready = new CyclicBarrier(2);
        Callable<Boolean> confirm = () -> {
            ready.await(10, TimeUnit.SECONDS);
            try {
                return payments.createPayment(payment, null).getStatus() == PaymentStatus.SUCCESS;
            } catch (BusinessRuleViolationException ex) {
                return false;
            }
        };
        try {
            var attempts = executor.invokeAll(List.of(confirm, confirm), 30, TimeUnit.SECONDS);
            assertNotEquals(attempts.get(0).get(), attempts.get(1).get());
            assertEquals(1, paymentRecords.findByRideSession_IdAndStatus(
                    ended.getSessionId(), PaymentStatus.SUCCESS).size());
            assertEquals(0, payments.getRemainingDebt(ended.getSessionId()).getRemainingFee().signum());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void riderCanOpenOnlyOneVehicleAtATime() throws Exception {
        Long userId = users.findByUsername("user").orElseThrow().getId();
        var executor = Executors.newFixedThreadPool(2);
        var ready = new CyclicBarrier(2);
        var attempts = List.of("ITS-BK-003", "ITS-EB-005").stream()
                .<Callable<Long>>map(vehicleCode -> () -> {
                    ready.await(10, TimeUnit.SECONDS);
                    try {
                        return mobility.startRide(StartRideRequestDTO.builder()
                                .userId(userId).vehicleCode(vehicleCode).build()).getSessionId();
                    } catch (ConflictException ex) {
                        return null;
                    }
                })
                .toList();
        try {
            var results = executor.invokeAll(attempts, 30, TimeUnit.SECONDS);
            Long first = results.get(0).get();
            Long second = results.get(1).get();
            assertTrue((first == null) != (second == null));
            assertEquals(first != null ? first : second,
                    mobility.getActiveRideForCurrentUser(userId).getSessionId());
            var ended = mobility.endRide(first != null ? first : second, null);
            payments.createPayment(new PaymentRequestDTO(ended.getSessionId(), null, ended.getTotalFee(),
                    PaymentMethod.Cash, FeeType.RIDE_FEE), null);
        } finally {
            executor.shutdownNow();
        }
    }
}
