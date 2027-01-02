import { rainGraphFraction, rainGraphTop, rainTypeRuns, smoothPath, soften } from 'bridge';
import { useEffect, useId, useRef, useState } from 'preact/hooks';
import type { PrecipType } from './api';
import { PALETTE, PRECIP_DUTCH, THRESHOLDS } from './colors';
import { clock, mmPerHour } from './format';
import { LegendMark, LegendOverlay } from './Legend';

const LIGHT = 0.1;
const MODERATE = 2.5;
const HEAVY = 10;
/** "droog" at 12 px and a little air; a narrower gap goes without its label. */
export const GAP_LABEL_WIDTH = 36;

interface Props {
  startMs: number;
  values: number[];
  types: (PrecipType | null | undefined)[];
  stepMinutes: number;
  /** Height of the drawing in px: 180 on the home page, 96 under the full map, as in the app. */
  height?: number;
  /** A tiny "i" at the readout's end for the colour legend, where the graph has no heading. */
  legendMark?: boolean;
  /** Pass both to steer the marker from outside (the full map keeps it in step with its frames). */
  selected?: number | null;
  onSelect?: (index: number | null) => void;
  /** Pass both to open the colour legend from outside (the heading's "i"); else the graph keeps its own. */
  legendOpen?: boolean;
  onLegendOpen?: (open: boolean) => void;
  /** What the readout says when no moment is picked. */
  idle?: string;
  /** Dry gaps to shade, as the advice names them: first and last dry step of each, flattened. */
  gaps?: number[];
}

/** Keeps track of an element's width in px. */
export function useWidth() {
  const ref = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(0);
  useEffect(() => {
    const element = ref.current!;
    const observer = new ResizeObserver(() => setWidth(element.clientWidth));
    observer.observe(element);
    setWidth(element.clientWidth);
    return () => observer.disconnect();
  }, []);
  return [ref, width] as const;
}

/**
 * The 2-hour rain graph as the app draws it (RainGraph.kt): a smooth area on a logarithmic scale,
 * dashed lines at moderate and heavy with their names beside them, each run of rain, sleet, snow or
 * hail in its own colours. Tap or slide along it to read a moment; tap the same moment again to let go.
 */
export function RainGraph(props: Props) {
  const { startMs, values, types, stepMinutes, height = 180, legendMark, selected, onSelect, idle = ' ', gaps = [] } = props;
  const [own, setOwn] = useState<number | null>(null);
  const [ownLegend, setOwnLegend] = useState(false);
  const legendOpen = props.onLegendOpen ? !!props.legendOpen : ownLegend;
  const setLegend = props.onLegendOpen ?? setOwnLegend;
  const [box, width] = useWidth();
  // The page can hold more than one graph, each with its own gradients.
  const id = useId();
  const dragging = useRef(false);
  useEffect(() => setOwn(null), [startMs]);
  const steered = onSelect !== undefined;
  const sel = steered ? (selected ?? null) : own;
  const select = (index: number | null) => (steered ? onSelect!(index) : setOwn(index));

  const H = height;
  const W = Math.max(width, 1);
  const top = rainGraphTop(values);
  const yOf = (v: number) => H * (1 - rainGraphFraction(v, top));
  const n = values.length;
  const step = n > 1 ? W / (n - 1) : W;
  const xs = values.map((_, i) => i * step);
  // Below drizzle counts as dry and sits on the baseline; the steps are softened as in the app.
  const soft = soften(values.map((v) => (v < LIGHT ? 0 : H - yOf(v))));
  // A shaded gap is dry to its edges: the softening would let the showers run into it.
  const bands: { first: number; last: number }[] = [];
  for (let k = 0; k + 1 < gaps.length; k += 2) if (gaps[k + 1] < n) bands.push({ first: gaps[k], last: gaps[k + 1] });
  const ys = soft.map((h, i) => (bands.some((b) => i >= b.first && i <= b.last) ? H : H - h));
  const wet = ys.some((y) => y < H);
  // The rain after a gap starts late in the gap's last step, not halfway the green.
  const points = xs.map((x, i) => [x, ys[i]]);
  for (const b of bands.toReversed()) if (b.last < n - 1) points.splice(b.last + 1, 0, [xs[b.last] + 0.6 * step, H]);
  const line = n > 0 ? smoothPath(points.map((p) => p[0]), points.map((p) => p[1])) : '';
  const area = `${line} L${xs[n - 1] ?? 0} ${H} L0 ${H} Z`;
  const flat = rainTypeRuns(values, types.map((t) => t ?? null));
  const runs: { type: PrecipType; first: number; last: number }[] = [];
  for (let k = 0; k + 2 < flat.length; k += 3) runs.push({ type: flat[k] as PrecipType, first: +flat[k + 1], last: +flat[k + 2] });

  const indexAt = (event: PointerEvent) => {
    const rect = (event.currentTarget as Element).getBoundingClientRect();
    const x = event.clientX - rect.left;
    return Math.max(0, Math.min(n - 1, Math.round(x / step)));
  };

  const readout =
    sel !== null && sel >= 0 && sel < n
      ? `${clock(startMs + sel * stepMinutes * 60_000)} · ${
          values[sel] < LIGHT
            ? 'droog'
            : (types[sel] ?? 'rain') === 'rain'
              ? mmPerHour(values[sel])
              : `${PRECIP_DUTCH[types[sel]!]} · ${mmPerHour(values[sel])}`
        }`
      : idle;

  const marks = [0, Math.floor(n / 4), Math.floor(n / 2), Math.floor((n * 3) / 4), n - 1];
  const bandY = (band: number) => yOf(band);
  // Band names beside the dashed lines, kept apart as the app's BandLabels does.
  // Inside the graph, just above their dashed lines (BandLabels in the app).
  const heavyLabel = Math.max(0, bandY(HEAVY) - 16);
  const moderateLabel = Math.max(0, bandY(MODERATE) - 16);

  return (
    <figure class={legendOpen ? 'graph legend-shown' : 'graph'}>
      <div class="graph-readout" aria-live="polite">
        {readout}
        {legendMark && <LegendMark onClick={() => setLegend(!legendOpen)} />}
      </div>
      <div class="graph-row">
        <div class="graph-draw" ref={box} style={{ height: `${H}px` }}>
          <svg
            width={W}
            height={H}
            role="img"
            aria-label="Neerslag de komende twee uur"
            onPointerDown={(e) => {
              dragging.current = true;
              const i = indexAt(e);
              // Steered (the radar map follows): hold while pressed, let go and the map plays on.
              select(!steered && sel === i && e.pointerType !== 'mouse' ? null : i);
            }}
            onPointerMove={(e) => {
              if (dragging.current || e.pointerType === 'mouse') select(indexAt(e));
            }}
            onPointerUp={(e) => {
              dragging.current = false;
              if (steered && e.pointerType !== 'mouse') select(null);
            }}
            onPointerCancel={() => {
              dragging.current = false;
              if (steered) select(null);
            }}
            onPointerLeave={(e) => {
              dragging.current = false;
              if (e.pointerType === 'mouse') select(null);
            }}
          >
            <defs>
              {runs.map((run, k) => {
                // The radar map's own classes, each colour at the height where its class starts.
                const stops = THRESHOLDS.map((mm, i) => ({ at: Math.min(1, Math.max(0, bandY(mm) / H)), color: PALETTE[run.type][i] }))
                  .sort((a, b) => a.at - b.at);
                const left = run.first === 0 ? -step : xs[run.first] - step / 2;
                const right = run.last === n - 1 ? W + step : xs[run.last] + step / 2;
                return (
                  <>
                    <linearGradient id={`${id}-rain-${k}`} gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="0" y2={H}>
                      {stops.map((s) => (
                        <stop offset={s.at} stop-color={s.color} />
                      ))}
                    </linearGradient>
                    <clipPath id={`${id}-run-${k}`}>
                      <rect x={left} y={-step} width={right - left} height={H + 2 * step} />
                    </clipPath>
                  </>
                );
              })}
            </defs>
            {bands.map((b) => (
              <rect class="gap" x={xs[b.first]} y="0" width={(xs[b.last + 1] ?? W) - xs[b.first]} height={H} />
            ))}
            {[MODERATE, HEAVY].map((band) => (
              <line class="guide" x1="0" x2={W} y1={bandY(band)} y2={bandY(band)} />
            ))}
            {wet &&
              runs.map((_, k) => (
                <g clip-path={`url(#${id}-run-${k})`}>
                  <path d={area} fill={`url(#${id}-rain-${k})`} opacity="0.8" />
                  <path
                    d={line}
                    fill="none"
                    stroke={`url(#${id}-rain-${k})`}
                    stroke-width="2.5"
                    stroke-linecap="round"
                    stroke-linejoin="round"
                  />
                </g>
              ))}
            <line class="baseline" x1="0" x2={W} y1={H} y2={H} />
            {bands.map((b) => {
              const left = xs[b.first];
              const right = xs[b.last + 1] ?? W;
              return (
                <>
                  <line class="gap-line" x1={left} x2={right} y1={H - 2} y2={H - 2} />
                  {right - left >= GAP_LABEL_WIDTH && (
                    <text class="gap-label" x={(left + right) / 2} y={bandY(HEAVY) + 18} text-anchor="middle">
                      droog
                    </text>
                  )}
                </>
              );
            })}
            {sel !== null && sel >= 0 && sel < n && (
              <g class="marker">
                <line x1={xs[sel]} x2={xs[sel]} y1="0" y2={H} />
                <circle cx={xs[sel]} cy={ys[sel]} r="5" />
                <circle class="hole" cx={xs[sel]} cy={ys[sel]} r="2.5" />
              </g>
            )}
          </svg>
        </div>
        <div class="bands" style={{ height: `${H}px` }} aria-hidden="true">
          <span style={{ top: `${heavyLabel}px` }}>zwaar</span>
          <span style={{ top: `${moderateLabel}px` }}>matig</span>
          <span style={{ bottom: 0 }}>licht</span>
        </div>
      </div>
      <div class="graph-axis">
        {marks.map((i, k) => (
          <span class={k === 0 ? 'start' : k === marks.length - 1 ? 'end' : ''} style={{ left: `${(i / Math.max(1, n - 1)) * 100}%` }}>
            {k === 0 ? 'Nu' : clock(startMs + i * stepMinutes * 60_000)}
          </span>
        ))}
      </div>
      {legendOpen && <LegendOverlay onClose={() => setLegend(false)} />}
    </figure>
  );
}
