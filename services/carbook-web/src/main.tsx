import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./shared/styles/tokens.css";
import "./shared/styles/base.css";
import { App } from "./app/App";

const rootElement = document.getElementById("root");
if (!rootElement) throw new Error("No se encontró #root en index.html");

createRoot(rootElement).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
