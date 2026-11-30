package vn.edu.ut.its;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import vn.edu.ut.its.constant.StationStatus;
import vn.edu.ut.its.repository.StationRepository;
import vn.edu.ut.its.repository.SystemConfigRepository;
import vn.edu.ut.its.repository.UserRepository;
import vn.edu.ut.its.repository.VehicleRepository;
import vn.edu.ut.its.service.RuntimeConfigProvider;
import vn.edu.ut.its.util.JwtUtil;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "its.demo.seed=true",
        "app.security.require-auth=true"
})
@ActiveProfiles("test")
@DirtiesContext
class MobilityHttpLifecycleTest {
    @LocalServerPort
    private int port;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JwtUtil jwt;
    @Autowired
    private UserRepository users;
    @Autowired
    private VehicleRepository vehicles;
    @Autowired
    private StationRepository stations;
    @Autowired
    private SystemConfigRepository configs;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    @Test
    void multipleRidersCompeteForOneVehicleAcrossHttp() throws Exception {
        long vehicleId = vehicles.findByVehicleCode("ITS-BK-003").orElseThrow().getId();
        var tokens = new ArrayList<String>();
        for (int n = 0; n < 5; n++) {
            tokens.add(register("racer" + n, n));
        }
        var attempts = new ArrayList<CompletableFuture<HttpResponse<String>>>();
        for (String token : tokens) {
            attempts.add(send("POST", "/mobility/reserve", token, Map.of("vehicleId", vehicleId), null));
        }
        var statuses = finish(attempts);
        assertEquals(List.of(200, 409, 409, 409, 409), statuses);
        response(200, send("POST", "/mobility/vehicles/" + vehicleId + "/cancel-reserve",
                token("admin"), null, null));
    }

    @Test
    void reserveAndOpenSerializeAcrossHttp() throws Exception {
        long vehicleId = vehicles.findByVehicleCode("ITS-EB-005").orElseThrow().getId();
        String renter = register("openracer", 6);
        var reserve = send("POST", "/mobility/reserve", token("user"), Map.of("vehicleId", vehicleId), null);
        var open = send("POST", "/mobility/rides/start", renter, Map.of("vehicleId", vehicleId), null);
        assertEquals(List.of(200, 409), finish(List.of(reserve, open)));
        if (open.get().statusCode() == 200) {
            long sessionId = json.readTree(open.get().body()).get("sessionId").asLong();
            response(200, send("POST", "/mobility/rides/" + sessionId + "/end", renter, null, null));
        } else {
            response(200, send("POST", "/mobility/vehicles/" + vehicleId + "/cancel-reserve",
                    token("user"), null, null));
        }
    }

    @Test
    void guardsFleetAndSettlementAndReplaysConcurrentCashRequests() throws Exception {
        String renter = register("faretester", 7);
        String admin = token("admin");
        long vehicleId = vehicles.findByVehicleCode("ITS-BK-003").orElseThrow().getId();
        var distanceRate = configs.findByConfigKey(RuntimeConfigProvider.KEY_DISTANCE_RATE_PER_KM).orElseThrow();
        String originalRate = distanceRate.getConfigValue();

        response(200, send("POST", "/mobility/reserve", renter, Map.of("vehicleId", vehicleId), null));
        response(409, send("POST", "/iot/vehicles/" + vehicleId + "/control", admin,
                Map.of("command", "SET_AVAILABLE"), null));
        JsonNode started = response(200, send("POST", "/mobility/rides/start", renter,
                Map.of("vehicleId", vehicleId), null));
        long sessionId = started.get("sessionId").asLong();
        assertEquals(sessionId, response(200, send("POST", "/mobility/rides/start", renter,
                Map.of("vehicleId", vehicleId), null)).get("sessionId").asLong());
        String ride = "/mobility/rides/" + sessionId;
        String payment = "/payments/ride-sessions/" + sessionId + "/debt";

        response(409, send("POST", "/iot/vehicles/" + vehicleId + "/control", admin,
                Map.of("command", "LOCK"), null));
        response(409, send("PATCH", "/ride-sessions/" + sessionId + "/status", admin,
                Map.of("status", "COMPLETED"), null));
        response(409, send("DELETE", "/ride-sessions/" + sessionId, admin, null, null));
        response(409, send("POST", "/iot/telemetry", admin,
                Map.of("vehicleId", vehicleId, "latitude", 10.0, "longitude", 106.0, "lockStatus", "LOCKED"), null));
        response(400, send("POST", "/iot/telemetry", admin,
                Map.of("vehicleId", vehicleId, "latitude", 91.0, "longitude", 106.0), null));
        response(400, send("POST", "/iot/telemetry", admin,
                Map.of("vehicleId", vehicleId, "latitude", 10.0, "longitude", 106.0, "batteryLevel", 101), null));
        response(400, send("GET", payment, renter, null, null));

        distanceRate.setConfigValue("99000");
        configs.save(distanceRate);
        JsonNode ended;
        try {
            double farLatitude = started.get("startLatitude").asDouble() + 0.06;
            var point = Map.of("vehicleId", vehicleId, "latitude", farLatitude,
                    "longitude", started.get("startLongitude").asDouble(), "lockStatus", "UNLOCKED");
            response(200, send("POST", "/iot/telemetry", admin, point, null));
            var station = stations.findByStatus(StationStatus.ACTIVE).get(0);
            response(400, send("POST", ride + "/end", renter,
                    Map.of("endStationId", station.getId(), "endLatitude", station.getLatitude(),
                            "endLongitude", station.getLongitude()), null));
            ended = response(200, send("POST", ride + "/end", renter, null, null));
            assertEquals("AWAITING_PAYMENT", ended.get("status").asText());
            assertEquals(farLatitude, ended.get("endLatitude").asDouble());
            assertNull(vehicles.findById(vehicleId).orElseThrow().getCurrentStationId());
            assertTrue(ended.get("distanceKm").asDouble() > 5);
            assertTrue(ended.get("totalFee").decimalValue().compareTo(new BigDecimal("50000")) < 0);
        } finally {
            distanceRate.setConfigValue(originalRate);
            configs.save(distanceRate);
        }

        var fare = response(200, send("GET", payment, renter, null, null)).get("remainingFee").decimalValue();
        var part = Map.of("rideSessionId", sessionId, "amount", fare.subtract(new BigDecimal("0.50")),
                "paymentMethod", "Cash", "feeType", "RIDE_FEE");
        var first = send("POST", "/payments", renter, part, "cash-part");
        var retry = send("POST", "/payments", renter, part, "cash-part");
        assertEquals(response(201, first).get("id"), response(201, retry).get("id"));
        assertEquals(0, new BigDecimal("0.50").compareTo(
                response(200, send("GET", payment, renter, null, null)).get("remainingFee").decimalValue()));
        var balance = Map.of("rideSessionId", sessionId, "amount", new BigDecimal("0.50"),
                "paymentMethod", "Cash", "feeType", "RIDE_FEE");
        response(409, send("POST", "/payments", renter, balance, "cash-part"));
        response(201, send("POST", "/payments", renter, balance, "cash-balance"));
        assertEquals("COMPLETED", response(200, send("GET", ride, renter, null, null)).get("status").asText());
    }

    @Test
    void neverOpensAnOrphanedReservation() throws Exception {
        String rider = register("orphanrider", 8);
        var vehicle = vehicles.findByVehicleCode("ITS-EB-005").orElseThrow();
        vehicle.setFleetStatus("RESERVED");
        vehicles.save(vehicle);
        try {
            response(409, send("POST", "/mobility/rides/start", rider, Map.of("vehicleId", vehicle.getId()), null));
            response(200, send("POST", "/mobility/vehicles/" + vehicle.getId() + "/cancel-reserve",
                    token("admin"), null, null));
            assertEquals("AVAILABLE", vehicles.findById(vehicle.getId()).orElseThrow().getFleetStatus());
        } finally {
            if ("RESERVED".equals(vehicles.findById(vehicle.getId()).orElseThrow().getFleetStatus())) {
                response(200, send("POST", "/mobility/vehicles/" + vehicle.getId() + "/cancel-reserve",
                        token("admin"), null, null));
            }
        }
    }

    private String register(String name, int suffix) throws Exception {
        return response(200, send("POST", "/auth/register", null, Map.of(
                "username", name, "password", "local-fixture-2026", "fullName", name,
                "phoneNumber", "091500002" + suffix), null)).get("token").asText();
    }

    private String token(String username) {
        var user = users.findByUsername(username).orElseThrow();
        return jwt.generateToken(username, user.getRole().name());
    }

    private CompletableFuture<HttpResponse<String>> send(String method, String path, String token,
                                                        Object body, String idempotencyKey) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
                .timeout(Duration.ofSeconds(15));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (idempotencyKey != null) request.header("Idempotency-Key", idempotencyKey);
        if (body != null) request.header("Content-Type", "application/json");
        return http.sendAsync(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode response(int status, CompletableFuture<HttpResponse<String>> future) throws Exception {
        var response = future.get(20, TimeUnit.SECONDS);
        assertEquals(status, response.statusCode(), response.body());
        return response.body().isEmpty() ? null : json.readTree(response.body());
    }

    private List<Integer> finish(List<CompletableFuture<HttpResponse<String>>> attempts) throws Exception {
        CompletableFuture.allOf(attempts.toArray(CompletableFuture[]::new)).get(20, TimeUnit.SECONDS);
        return attempts.stream().map(CompletableFuture::join).map(HttpResponse::statusCode).sorted().toList();
    }
}
