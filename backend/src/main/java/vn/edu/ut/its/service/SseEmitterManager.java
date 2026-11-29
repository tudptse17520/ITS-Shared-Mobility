package vn.edu.ut.its.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class SseEmitterManager {

    private record Channel(String eventName, Long stationId) {
    }

    private static final Channel GLOBAL_AVAILABILITY = new Channel("dock-availability", null);
    private static final Channel FLEET_TELEMETRY = new Channel("fleet-telemetry", null);
    private final Map<Channel, CopyOnWriteArrayList<SseEmitter>> clients = new ConcurrentHashMap<>();

    public SseEmitter subscribe(Long stationId) {
        var channel = stationId == null ? GLOBAL_AVAILABILITY : new Channel("dock-availability", stationId);
        return subscribeToChannel(channel);
    }

    public SseEmitter subscribeToFleet() {
        return subscribeToChannel(FLEET_TELEMETRY);
    }

    private SseEmitter subscribeToChannel(Channel key) {
        SseEmitter emitter = new SseEmitter(600000L); // 10 minutes timeout

        clients.compute(key, (ignored, existing) -> {
            var subscribers = existing != null ? existing : new CopyOnWriteArrayList<SseEmitter>();
            subscribers.add(emitter);
            return subscribers;
        });

        emitter.onCompletion(() -> removeEmitter(key, emitter));
        emitter.onTimeout(() -> removeEmitter(key, emitter));
        emitter.onError(e -> removeEmitter(key, emitter));

        try {
            emitter.send(SseEmitter.event().comment("connected"));
        } catch (IOException ex) {
            removeEmitter(key, emitter);
            emitter.completeWithError(ex);
        }
        return emitter;
    }

    private void removeEmitter(Channel channel, SseEmitter emitter) {
        clients.computeIfPresent(channel, (ignored, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }

    public void broadcastToStation(Long stationId, Object eventData) {
        if (stationId != null) {
            broadcastToChannel(new Channel("dock-availability", stationId), eventData);
        }
        broadcastToChannel(GLOBAL_AVAILABILITY, eventData);
    }

    public void broadcastFleetEvent(Object eventData) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            broadcastToChannel(FLEET_TELEMETRY, eventData);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                broadcastToChannel(FLEET_TELEMETRY, eventData);
            }
        });
    }

    @Scheduled(fixedRate = 25000)
    public void sendHeartbeat() {
        clients.forEach((key, list) -> {
            for (SseEmitter emitter : list) {
                try {
                    emitter.send(SseEmitter.event().comment("keepalive"));
                } catch (Exception e) {
                    removeEmitter(key, emitter);
                }
            }
        });
    }

    private void broadcastToChannel(Channel key, Object eventData) {
        CopyOnWriteArrayList<SseEmitter> list = clients.get(key);
        if (list != null && !list.isEmpty()) {
            for (SseEmitter emitter : list) {
                try {
                    emitter.send(SseEmitter.event()
                            .name(key.eventName())
                            .data(eventData));
                } catch (Exception e) {
                    removeEmitter(key, emitter);
                }
            }
        }
    }
}
