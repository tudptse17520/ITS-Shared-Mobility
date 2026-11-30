"use client";

import { useEffect, useState } from "react";
import { API_BASE_URL } from "@/lib/axios-client";
import type { FleetVehicleItem } from "@/services/mobility.service";
import { getCookie } from "@/utils/storage";

export type FleetUpdate = Pick<FleetVehicleItem, "id"> &
  Partial<Pick<FleetVehicleItem, "latitude" | "longitude" | "batteryLevel" | "lockStatus" | "fleetStatus" | "currentStationId">>;

type FleetConnection = "connecting" | "live" | "retrying" | "unauthorized";

function readFleetUpdate(frame: string): FleetUpdate | null {
  const lines = frame.split(/\r?\n/);
  if (!lines.some((line) => line.trimEnd() === "event:fleet-telemetry" || line.trimEnd() === "event: fleet-telemetry")) {
    return null;
  }
  const payload = lines.filter((line) => line.startsWith("data:")).map((line) => line.slice(5).trimStart()).join("\n");
  try {
    const { vehicleId, latitude, longitude, batteryLevel, lockStatus, fleetStatus, currentStationId } = JSON.parse(payload);
    if (typeof vehicleId !== "number") return null;
    return { id: vehicleId, latitude, longitude, batteryLevel, lockStatus, fleetStatus, currentStationId };
  } catch {
    return null;
  }
}

export function useFleetTelemetry(onUpdate: (update: FleetUpdate | null) => void) {
  const [connection, setConnection] = useState<FleetConnection>("connecting");

  useEffect(() => {
    let disposed = false;
    let controller: AbortController | undefined;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const connect = async () => {
      const token = getCookie("access_token");
      if (!token) {
        setConnection("unauthorized");
        return;
      }
      controller = new AbortController();
      const signal = controller.signal;
      const abort = controller.abort.bind(controller);
      let timeout = setTimeout(abort, 55000);
      let reconnect = true;
      try {
        const response = await fetch(`${API_BASE_URL.replace(/\/$/, "")}/iot/stream`, {
          headers: { Accept: "text/event-stream", Authorization: `Bearer ${token}` },
          cache: "no-store",
          signal,
        });
        if (response.status === 401 || response.status === 403) {
          reconnect = false;
          if (!disposed) setConnection("unauthorized");
          return;
        }
        if (!response.ok || !response.body || !response.headers.get("content-type")?.startsWith("text/event-stream")) {
          return;
        }

        if (disposed) return;
        setConnection("live");
        onUpdate(null);
        const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
        let partial = "";
        try {
          while (true) {
            const chunk = await reader.read();
            if (chunk.done) break;
            clearTimeout(timeout);
            timeout = setTimeout(abort, 55000);
            const frames = (partial + chunk.value).split(/\r?\n\r?\n/);
            partial = frames.pop() ?? "";
            if (partial.length > 65536) break;
            for (const frame of frames) {
              const update = readFleetUpdate(frame);
              if (update) onUpdate(update);
            }
          }
        } finally {
          await reader.cancel().catch(() => undefined);
          reader.releaseLock();
        }
      } catch {
        // The pages keep their polling fallback while the stream reconnects.
      } finally {
        clearTimeout(timeout);
        if (!disposed && reconnect) {
          setConnection("retrying");
          timer = setTimeout(() => void connect(), 5000);
        }
      }
    };

    void connect();
    return () => {
      disposed = true;
      controller?.abort();
      clearTimeout(timer);
    };
  }, [onUpdate]);

  return connection;
}
