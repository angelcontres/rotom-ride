import { useEffect, useRef, useState } from "react";
import type { AuditEvent } from "../api/types";

/**
 * SSE resiliente (CBK-27/P12/P14): el EventSource nativo reintenta solo y sin
 * visibilidad; aquí la reconexión es manual con backoff exponencial + jitter
 * (1 s → 15 s), conserva el Last-Event-ID para pedir el replay al backend y
 * avisa onReconnect para resincronizar por REST (historial/timeline/overview).
 */
export type ResilientSseState = "idle" | "connecting" | "open" | "reconnecting" | "closed";

const KNOWN_TYPES = [
  "SeatReserved",
  "ContributionApproved",
  "ContributionRejected",
  "RideConfirmed",
  "RideCancelled",
] as const;

const BASE_DELAY_MS = 1000;
const MAX_DELAY_MS = 15000;

interface Options {
  enabled: boolean;
  onEvent: (event: AuditEvent, lastEventId: string) => void;
  onReconnect?: () => void;
}

export function useResilientSse({ enabled, onEvent, onReconnect }: Options): {
  state: ResilientSseState;
  attempt: number;
  lastEventId: string | null;
} {
  const [state, setState] = useState<ResilientSseState>("idle");
  const [attempt, setAttempt] = useState(0);
  const [lastEventId, setLastEventId] = useState<string | null>(null);

  const onEventRef = useRef(onEvent);
  onEventRef.current = onEvent;
  const onReconnectRef = useRef(onReconnect);
  onReconnectRef.current = onReconnect;

  useEffect(() => {
    if (!enabled) {
      setState("idle");
      setAttempt(0);
      return;
    }

    let disposed = false;
    let source: EventSource | null = null;
    let timer: number | null = null;
    let failures = 0;
    let hasOpened = false;
    let lastId: string | null = null;

    const connect = () => {
      if (disposed) return;
      setState(failures === 0 ? "connecting" : "reconnecting");
      const suffix = lastId ? `?lastEventId=${encodeURIComponent(lastId)}` : "";
      source = new EventSource(`/api/v1/audit/stream${suffix}`);

      const listener = (message: MessageEvent<string>) => {
        try {
          const event = JSON.parse(message.data) as AuditEvent;
          const eventId = message.lastEventId || event.eventId;
          if (eventId) {
            lastId = eventId;
            setLastEventId(eventId);
          }
          onEventRef.current(event, eventId);
        } catch {
          // Keep-alive u otro mensaje no-JSON: se ignora en la UI.
        }
      };
      for (const type of KNOWN_TYPES) source.addEventListener(type, listener as EventListener);

      source.onopen = () => {
        if (disposed) return;
        const isReconnect = hasOpened;
        hasOpened = true;
        failures = 0;
        setAttempt(0);
        setState("open");
        if (isReconnect) onReconnectRef.current?.();
      };

      source.onerror = () => {
        source?.close();
        if (disposed) return;
        failures += 1;
        setAttempt(failures);
        setState("reconnecting");
        const backoff = Math.min(BASE_DELAY_MS * 2 ** (failures - 1), MAX_DELAY_MS);
        const jittered = Math.round(backoff * (0.75 + Math.random() * 0.5));
        timer = window.setTimeout(connect, jittered);
      };
    };

    connect();

    return () => {
      disposed = true;
      if (timer !== null) window.clearTimeout(timer);
      source?.close();
      setState("closed");
    };
  }, [enabled]);

  return { state, attempt, lastEventId };
}
