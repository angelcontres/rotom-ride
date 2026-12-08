---
name: css-architecture
description: Reglas estrictas para modularizar estilos en React + Vite mediante Design Tokens y CSS Modules, evitando archivos CSS monolíticos.
---

# Skill: Arquitectura Modular de Estilos (Tokens + CSS Modules)

> Adaptado a **CARBOOK**. Las tokens provienen del prototipo real
> (`docs/prototype/index.html`), que es la fuente de verdad visual junto con
> `docs/wireframes/WIREFRAMES.md`. No inventes colores fuera de esas tokens.

## 1. Regla de Oro (Cero Monolitos)

- **Prohibido** crear o engrosar archivos globales como `styles.css` o `App.css`
  con reglas de componentes específicos.
- Ningún archivo `.css` debe superar las **120 líneas**. Si crece más, divide el
  componente y su hoja de estilos.

## 2. Estructura de Estilos Obligatoria en `frontend/src/`

1. **`shared/styles/tokens.css` (Variables globales `:root`):**
   - Solo tokens extraídos de `docs/prototype/index.html`:
     `--paper: #0b0c0e`, `--outer: #17191e`, `--card: #131417`,
     `--card-hover: #181a1f`, `--ink: #f4f1ea`, `--ink-dim: #b5bac4`,
     `--ink-faint: #9298a4`, `--bone: #ece8df`, `--bone-hover: #faf7f2`,
     `--ink-on-bone: #0b0c0e`, `--line: rgba(255,255,255,0.12)`,
     `--line-ctrl: rgba(255,255,255,0.24)`, `--accent-red: #f26b5b`,
     `--accent-green: #4ade80`, `--accent-amber: #facc15`,
     `--f-sans: "Inter", ...`, `--f-mono: "IBM Plex Mono", ...`,
     `--ease: cubic-bezier(0.22, 1, 0.36, 1)`.
2. **`shared/styles/base.css` (Reset mínimo):**
   - Solo `box-sizing: border-box`, tipografía base (`--f-sans`), fondo
     `--paper` en `body`, y la clase utilitaria
     `.tabular-nums { font-variant-numeric: tabular-nums; }`.
3. **Estilos por Componente (`*.module.css`):**
   - Cada componente o página debe tener su hoja aislada al lado:
     - `features/publish/components/PublishForm.tsx`
     - `features/publish/components/PublishForm.module.css`
   - Importar siempre como `import styles from './PublishForm.module.css'` y usar
     `className={styles.contenedor}`.
4. **Overrides de Leaflet:**
   - Los ajustes del mapa oscuro (`.leaflet-container { background: #0d0e11; }`,
     zoom/atribución) viven junto al componente `CarbookMap`
     (`shared/components/CarbookMap.module.css`), no en un CSS global.

## 3. Reglas de Escritura CSS

- Consumir siempre variables de `tokens.css` (`var(--accent-green)`) en lugar de
  colores hexadecimales sueltos.
- Animaciones/transiciones con `var(--ease)`; evitar `ease-in-out` ad hoc.
- Diseño **responsive mobile-first**: `@media (min-width: 768px)` solo cuando haya
  que escalar; el dock inferior y los KPIs del prototipo ya son responsive.
- No romper el contraste del prototipo (texto dim ≥ 4.5:1, controles ≥ 3:1).
- Prohibido `!important` salvo para vencer estilos de terceros (Leaflet), y en ese
  caso limitarlo al archivo del componente que envuelve a ese tercero.
