import type { ReactNode } from "react";
import { Activity, CarFront, Map as MapIcon, Route } from "lucide-react";
import type { ViewKey } from "../../app/router";
import { Microbar } from "./Microbar";
import styles from "./AppShell.module.css";

const DOCK_ITEMS: Array<{ key: ViewKey; label: string; icon: ReactNode }> = [
  { key: "cabina", label: "Cabina", icon: <CarFront size={20} strokeWidth={1.75} aria-hidden="true" /> },
  { key: "rutas", label: "Rutas", icon: <MapIcon size={20} strokeWidth={1.75} aria-hidden="true" /> },
  { key: "publicar", label: "Publicar", icon: <Route size={20} strokeWidth={1.75} aria-hidden="true" /> },
  { key: "sistema", label: "Sistema", icon: <Activity size={20} strokeWidth={1.75} aria-hidden="true" /> },
];

interface AppShellProps {
  view: ViewKey;
  onNavigate: (view: ViewKey) => void;
  children: ReactNode;
}

/** Cascarón visual del prototipo: microbar superior + contenido + dock inferior. */
export function AppShell({ view, onNavigate, children }: AppShellProps) {
  return (
    <div className={styles.shell}>
      <Microbar />
      <main className={styles.main}>{children}</main>
      <nav className={styles.dock} aria-label="Vistas principales">
        <div className={styles.dockInner}>
          {DOCK_ITEMS.map((item) => (
            <button
              key={item.key}
              type="button"
              className={`${styles.dockItem} ${view === item.key ? styles.dockItemActive : ""}`}
              aria-current={view === item.key ? "page" : undefined}
              onClick={() => onNavigate(item.key)}
            >
              {item.icon}
              <span>{item.label}</span>
            </button>
          ))}
        </div>
      </nav>
    </div>
  );
}
