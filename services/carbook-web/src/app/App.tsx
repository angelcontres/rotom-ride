import { AppShell } from "../shared/components/AppShell";
import { ToastProvider } from "../shared/components/Toast";
import { CabinPage } from "../features/cabin/pages/CabinPage";
import { RoutesPage } from "../features/routes/pages/RoutesPage";
import { PublishPage } from "../features/publish/pages/PublishPage";
import { SystemPage } from "../features/system/pages/SystemPage";
import { useHashView } from "./router";
import { SelectionProvider } from "./providers/SelectionContext";

/** Composición raíz: proveedores mínimos + cascarón + vista activa según el hash. */
export function App() {
  const [view, navigate] = useHashView();

  return (
    <SelectionProvider>
      <ToastProvider>
        <AppShell view={view} onNavigate={navigate}>
          {view === "cabina" ? (
            <CabinPage onNavigate={(next) => navigate(next)} />
          ) : view === "rutas" ? (
            <RoutesPage onNavigate={(next) => navigate(next)} />
          ) : view === "publicar" ? (
            <PublishPage onNavigate={(next) => navigate(next)} />
          ) : (
            <SystemPage />
          )}
        </AppShell>
      </ToastProvider>
    </SelectionProvider>
  );
}
