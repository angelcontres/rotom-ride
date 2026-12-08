import styles from "./CapacityBar.module.css";

/** Medidor segmentado de cupos: disponibles (verde), ocupados (rojo si no quedan). */
export function CapacityBar({ available, total }: { available: number; total: number }) {
  const segments = Array.from({ length: total }, (_, i) => i);
  const tone = available === 0 ? styles.segmentFull : styles.segmentFilled;
  return (
    <div
      className={styles.bar}
      role="img"
      aria-label={`${available} de ${total} cupos disponibles`}
    >
      {segments.map((i) => (
        <span key={i} className={`${styles.segment} ${i < available ? tone : ""}`} />
      ))}
    </div>
  );
}
