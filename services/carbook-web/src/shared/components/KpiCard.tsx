import type { ReactNode } from "react";
import styles from "./KpiCard.module.css";

interface KpiCardProps {
  label: string;
  icon?: ReactNode;
  children: ReactNode;
  unit?: string;
  foot?: ReactNode;
}

/** Tarjeta KPI mate de la cabina (W01): etiqueta, valor monoespaciado y pie opcional. */
export function KpiCard({ label, icon, children, unit, foot }: KpiCardProps) {
  return (
    <section className={styles.card} aria-label={label}>
      <div className={styles.label}>
        {icon}
        <span>{label}</span>
      </div>
      <div className={styles.value}>
        <span className="tabular-nums">{children}</span>
        {unit ? <span className={styles.unit}>{unit}</span> : null}
      </div>
      {foot ? <div className={styles.foot}>{foot}</div> : null}
    </section>
  );
}
