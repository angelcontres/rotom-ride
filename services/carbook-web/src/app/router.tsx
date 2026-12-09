import { useEffect, useState } from "react";

export type ViewKey = "cabina" | "rutas" | "publicar" | "sistema";

export const VIEW_KEYS: ViewKey[] = ["cabina", "rutas", "publicar", "sistema"];

const HASH_TO_VIEW: Record<string, ViewKey> = {
  "#/cabina": "cabina",
  "#/rutas": "rutas",
  "#/publicar": "publicar",
  "#/sistema": "sistema",
};

/** Router mínimo por hash: sin dependencia extra, navegable y retrocedible. */
export function useHashView(): [ViewKey, (view: ViewKey) => void] {
  const read = (): ViewKey => HASH_TO_VIEW[window.location.hash] ?? "cabina";
  const [view, setView] = useState<ViewKey>(read);

  useEffect(() => {
    const onHashChange = () => setView(read());
    window.addEventListener("hashchange", onHashChange);
    return () => window.removeEventListener("hashchange", onHashChange);
  }, []);

  const navigate = (next: ViewKey) => {
    window.location.hash = `/${next}`;
    setView(next);
  };

  return [view, navigate];
}
