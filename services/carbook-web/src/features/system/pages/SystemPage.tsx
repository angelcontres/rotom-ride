import { useCallback, useRef, useState } from "react";
import { useRoutes } from "../../../shared/hooks/useRoutes";
import { useResilientSse, type ResilientSseState } from "../../../shared/hooks/useResilientSse";
import type { AuditEvent } from "../../../shared/api/types";
import type { SseConnectionState } from "../services/auditService";
import { EventFeed } from "../components/EventFeed";
import { MonitoringPanel } from "../components/MonitoringPanel";
import { SagaLookupPanel } from "../components/SagaLookupPanel";
import { TimelinePanel } from "../components/TimelinePanel";
import styles from "./SystemPage.module.css";

const MAX_FEED = 80;

function toFeedState(state: ResilientSseState): SseConnectionState {
  switch (state) {
    case "idle":
    case "closed":
      return "closed";
    case "connecting":
      return "connecting";
    case "open":
      return "open";
    case "reconnecting":
      return "reconnecting";
  }
}

/** W04 · Sistema: monitoreo real + eventos SSE resilientes con resincronización REST. */
export function SystemPage() {
  const { routes } = useRoutes();
  const [live, setLive] = useState(false);
  const [feed, setFeed] = useState<AuditEvent[]>([]);

  const [correlationId, setCorrelationId] = useState("");
  const [reloadTick, setReloadTick] = useState(0);
  const [overviewTick, setOverviewTick] = useState(0);
  const correlationRef = useRef("");
  correlationRef.current = correlationId;

  const handleEvent = useCallback((event: AuditEvent) => {
    setFeed((current) => {
      if (current.some((item) => item.eventId === event.eventId)) return current;
      return [event, ...current].slice(0, MAX_FEED);
    });
    setCorrelationId((current) => current || event.correlationId);
  }, []);

  // Al reconectar tras una caída se resincroniza el estado persistido vía REST
  // (timeline de la saga en curso + overview), sin depender solo del replay SSE.
  const handleReconnect = useCallback(() => {
    setOverviewTick((tick) => tick + 1);
    if (correlationRef.current) setReloadTick((tick) => tick + 1);
  }, []);

  const { state, attempt } = useResilientSse({
    enabled: live,
    onEvent: handleEvent,
    onReconnect: handleReconnect,
  });

  const loadTimelineFor = (id: string) => {
    setCorrelationId(id);
    correlationRef.current = id;
    setReloadTick((tick) => tick + 1);
  };

  return (
    <div className={styles.page}>
      <div className={styles.head}>
        <h1>Sistema · Monitoreo y diagnóstico en vivo</h1>
        <p>
          Salud real de servicios, Sagas y colas sin recargar; el SSE se reconecta con backoff
          {attempt > 0 ? ` (intento ${attempt})` : ""} y resincroniza por REST. Rutas publicadas
          ahora: <span className="tabular-nums">{routes.length}</span>.
        </p>
      </div>

      <div className={styles.grid}>
        <EventFeed
          feed={feed}
          conn={toFeedState(state)}
          connected={live}
          onToggleConnection={() => setLive((value) => !value)}
          onSelectEvent={loadTimelineFor}
        />

        <div className={styles.sideStack}>
          <MonitoringPanel refreshTick={overviewTick} />
          <SagaLookupPanel onUseCorrelation={loadTimelineFor} />
          <TimelinePanel
            correlationId={correlationId}
            onCorrelationChange={setCorrelationId}
            reloadTick={reloadTick}
          />
        </div>
      </div>
    </div>
  );
}
