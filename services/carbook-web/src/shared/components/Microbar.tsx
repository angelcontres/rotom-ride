import { useEffect, useState } from "react";
import { useSelection } from "../../app/providers/SelectionContext";
import { getWallet } from "../api/wallets";
import { PASSENGERS, type WalletResponse } from "../api/types";
import { formatMoney } from "../utils/formatters";
import styles from "./Microbar.module.css";

function useClock(): string {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(new Date()), 30_000);
    return () => window.clearInterval(timer);
  }, []);
  return now.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
}

/** Barra superior del prototipo: marca + billeteras reales de los pasajeros + reloj. */
export function Microbar() {
  const { passengerId, setPassengerId } = useSelection();
  const clock = useClock();
  const [wallets, setWallets] = useState<Record<string, WalletResponse | null>>({});

  useEffect(() => {
    let cancelled = false;
    for (const passenger of PASSENGERS) {
      getWallet(passenger.studentId)
        .then((wallet) => {
          if (!cancelled) setWallets((prev) => ({ ...prev, [passenger.studentId]: wallet }));
        })
        .catch(() => {
          if (!cancelled) setWallets((prev) => ({ ...prev, [passenger.studentId]: null }));
        });
    }
    return () => {
      cancelled = true;
    };
  }, [passengerId]);

  return (
    <header className={styles.microbar}>
      <div className={styles.brand}>
        <span className={styles.brandName}>CARBOOK</span>
        <span className={styles.brandSub}>Biblioteca Estudiantil</span>
      </div>
      <div className={styles.microRight}>
        {PASSENGERS.map((passenger) => {
          const wallet = wallets[passenger.studentId];
          const active = passenger.studentId === passengerId;
          return (
            <button
              key={passenger.studentId}
              type="button"
              className={`${styles.walletChip} ${active ? styles.walletChipActive : ""}`}
              aria-pressed={active}
              aria-label={`Pasajero ${wallet?.displayName ?? passenger.displayName}`}
              onClick={() => setPassengerId(passenger.studentId)}
            >
              <span>{wallet?.displayName ?? passenger.displayName}</span>
              <span className={`${styles.walletAmount} tabular-nums`}>
                {wallet ? formatMoney(wallet.balanceCents) : "—"}
              </span>
            </button>
          );
        })}
        <span className={`${styles.clock} tabular-nums`} aria-label="Hora actual">
          {clock}
        </span>
      </div>
    </header>
  );
}
