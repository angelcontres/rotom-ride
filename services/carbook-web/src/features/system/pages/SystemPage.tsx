import { useEffect, useRef, useState } from "react";
import { useRoutes } from "../../../shared/hooks/useRoutes";
import type { AuditEvent } from "../../../shared/api/types";
import {
  subscribeAuditStream,
  type SseConnectionState,
} from "../services/auditService";
import { EventFeed } from "../components/EventFeed";
import { SagaLookupPanel } from "../components/SagaLookupPanel";
import { TimelinePanel } from "../components/TimelinePanel";
import styles from "./SystemPage.module.css";

const MAX_FEED = 80;

/** W04 · Sistema: eventos en vivo por SSE + estado real de la Saga e historial REST. */
export function SystemPage() {
  const { routes } = useRoutes();
  const [conn, setConn] = useState<SseConnectionState>("closed");
  const [connected, setConnected] = useState(false);
  const [feed, setFeed] = useState<AuditEvent[]>([]);

  const [correlationId, setCorrelationId] = useState("");
  const [reloadTick, setReloadTick] = useState(0);
  const correlationRef = useRef("");
  correlationRef.current = correlationId;
  const wasOpenRef = useRef(false);

  useEffect(() => {
    if (!connected) return;
    const unsubscribe = subscribeAuditStream(
      (event) => {
        setFeed((current) => {
          if (current.some((item) => item.eventId === event.eventId)) return current;
          return [event, ...current].slice(0, MAX_FEED);
        });
        setCorrelationId((current) => current || event.correlationId);
      },
      (state) => {
        setConn(state);
        // Al reconectar tras una caída se reconcilia con el historial REST (ADR-002/ADR-007).
        if (state === "open" && wasOpenRef.current && correlationRef.current) {
          setReloadTick((tick) => tick + 1);
        }
        if (state === "open") wasOpenRef.current = true;
      },
    );
    return unsubscribe;
  }, [connected]);

  const loadTimelineFor = (id: string) => {
    setCorrelationId(id);
    correlationRef.current = id;
    setReloadTick((tick) => tick + 1);
  };

  return (
    <div className={styles.page}>
      <div className={styles.head}>
        <h1>Sistema · Diagnóstico en vivo</h1>
        <p>
          Saga, outbox y RabbitMQ sin recargar: suscríbete al stream y consulta cualquier
          solicitud. Rutas publicadas ahora: <span className="tabular-nums">{routes.length}</span>.
        </p>
      </div>

      <div className={styles.grid}>
        <EventFeed
          feed={feed}
          conn={conn}
          connected={connected}
          onToggleConnection={() => {
            setConnected((value) => !value);
            if (connected) setConn("closed");
          }}
          onSelectEvent={loadTimelineFor}
        />

        <div className={styles.sideStack}>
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
