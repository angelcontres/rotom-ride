import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

// En desarrollo (`npm run dev`) el proxy evita CORS: /api* -> api-gateway local.
// En producción no aplica: Nginx hace de reverse proxy hacia api-gateway:8080 (ADR-007).
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      "/api": {
        target: "http://localhost:8080",
        changeOrigin: true,
      },
    },
  },
});
