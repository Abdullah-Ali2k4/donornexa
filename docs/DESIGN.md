# Frontend design decisions

DonorNexa uses hand-written CSS custom properties in `tokens.css`, shared
component styles in `base.css`, and page layouts in `pages.css` with no build
step or CSS framework.

## Color system and dark mode

The palette follows a 60-30-10 split between neutral surfaces, lifted cards,
and reserved accent/status colors:

| Surface / role | Light mode | Dark mode |
|---|---|---|
| Canvas (`--bg`) | `#f6f8fc` | `#0e0f12` (neutral charcoal) |
| Card (`--surface`) | `#ffffff` | `#16181d` |
| Border (`--border`) | `#dce4f0` | `#2a2e37` |
| Primary accent (`--accent`) | `#1d4ed8` | `#3b82f6` |
| Critical flare (`--flare`) | `#e11d48` | `#fb7185` |

Dark mode deliberately uses neutral charcoal rather than saturated navy so
surfaces do not compete with blue actions or status colors (avoiding chroma
wash). On `/admin/`, Chart.js reads CSS tokens so each series has one meaning:
accent blue for weekly request volume, flare coral for open demand,
`--chart-supply` teal (`#0d9488` / `#2dd4bf`) for hospital stock,
`--chart-fulfilled` emerald (`#059669` / `#10b981`) for completed units, and
neutral `--chart-track` for unfulfilled shortfall.

## Typography

All six HTML entry points load `Onest` (display/headings), `Geist` (UI and body
copy), and `Geist Mono` (timers, tags, and numeric labels) from Google Fonts:

- `h1`–`h4`, `.stat-value`, `.emergency-city`, and `.protocol-tag` use `--font-display`.
- Body text, navigation, and form controls inherit `--font-sans`.
- `.status-tag`, `.countdown-value`, and `.tabular` metadata use `--font-mono`
  with `tabular-nums` so live countdowns do not jitter horizontally.

## Layout and components

- **Landing page (`index.html`):** Centers the hero headline, actions, and
  three live KPI cards in one focal column, placing Active Emergencies below in
  a full-width, open-by-default collapsible accordion followed by the four-step
  `The Protocol` grid.
- **Urgency tags and blood tiles:** Urgency levels use sharp `4px` left-striped
  `.status-tag` labels rather than rounded pills. On the emergency board,
  `.badge-blood` uses `6px` corners and a fixed minimum width (`3.15rem`) so
  city names align vertically regardless of blood group length, while card
  borders stay uniform to avoid competing stripes.
- **Buttons:** `.btn` variants and `.theme-toggle` use `8px` corners, 16px
  Lucide icons, and flat color/border hover and active transitions without 3D
  lips, vertical bounce, or outer glow so controls stay subordinate to content.
