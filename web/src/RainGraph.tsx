import { rainFraction, smoothPath, soften } from 'bridge';
import { useState } from 'preact/hooks';
import type { PrecipType } from './api';
import { PRECIP_COLORS, PRECIP_DUTCH } from './colors';
import { clock } from './format';
import { LegendMark } from './Legend';

const W = 600;
const H = 160;

interface Props {
  startMs: number;
  values: number[];
  types: (PrecipType | null | undefined)[];
  stepMinutes: number;
}

/** The 2-hour rain graph: the app's log scale and monotone curve, from the shared Kotlin. */
export function RainGraph({ startMs, values, types, stepMinutes }: Props) {
  const [selected, setSelected] = useState<number | null>(null);
  if (values.length < 2) return null;

  const heights = soften(values.map((v) => rainFraction(v)));
  const step = W / (values.length - 1);
  const xs = heights.map((_, i) => i * step);
  const ys = heights.map((h) => H - h * (H - 8));
  const line = smoothPath(xs, ys);
  const area = `${line} L${W} ${H} L0 ${H} Z`;

  // The graph takes the colours of the most wintry type that falls (hail > snow > sleet > rain).
  const falling = new Set(values.flatMap((v, i) => (v >= 0.1 ? [types[i] ?? 'rain'] : [])));
  const shown: PrecipType = (['hail', 'snow', 'sleet', 'rain'] as const).find((t) => falling.has(t)) ?? 'rain';
  const [light, moderate, heavy] = PRECIP_COLORS[shown];

  const pick = (event: PointerEvent) => {
    const box = (event.currentTarget as SVGElement).getBoundingClientRect();
    const x = ((event.clientX - box.left) / box.width) * W;
    setSelected(Math.max(0, Math.min(values.length - 1, Math.round(x / step))));
  };

  const ticks = [0, 6, 12, 18, 24].filter((i) => i < values.length);
  const sel = selected;

  return (
    <figure class="graph">
      <div class="graph-readout" aria-live="polite">
        {sel === null
          ? 'Tik of wijs in de grafiek voor een tijdstip'
          : `${clock(startMs + sel * stepMinutes * 60_000)} · ${
              values[sel] < 0.1 ? 'droog' : `${values[sel].toFixed(1)} mm/u ${PRECIP_DUTCH[types[sel] ?? 'rain']}`
            }`}
        <LegendMark />
      </div>
      <svg
        viewBox={`0 0 ${W} ${H}`}
        preserveAspectRatio="none"
        role="img"
        aria-label="Neerslag de komende twee uur"
        onPointerMove={pick}
        onPointerDown={pick}
        onPointerLeave={() => setSelected(null)}
      >
        <defs>
          <linearGradient id="rain-fill" x1="0" y1="1" x2="0" y2="0">
            <stop offset="0" stop-color={light} />
            <stop offset="0.5" stop-color={moderate} />
            <stop offset="1" stop-color={heavy} />
          </linearGradient>
        </defs>
        {[0.25, 0.5, 0.75].map((f) => (
          <line class="grid" x1="0" x2={W} y1={H * f} y2={H * f} />
        ))}
        <path d={area} fill="url(#rain-fill)" opacity="0.9" />
        <path d={line} fill="none" stroke={moderate} stroke-width="2" vector-effect="non-scaling-stroke" />
        {sel !== null && <line class="marker" x1={sel * step} x2={sel * step} y1="0" y2={H} />}
      </svg>
      <div class="graph-axis">
        {ticks.map((i) => (
          <span style={{ left: `${(i / (values.length - 1)) * 100}%` }}>
            {i === 0 ? 'Nu' : clock(startMs + i * stepMinutes * 60_000)}
          </span>
        ))}
      </div>
    </figure>
  );
}
