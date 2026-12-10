import {
  beaufort,
  needleAngle,
  smoothPath,
  windDirection,
  windGraphStops,
  windGuideForces,
  windGuideKmh,
  windScaleMax,
  windScaleTopKmh,
} from 'bridge';
import { useEffect, useRef, useState } from 'preact/hooks';
import { clock, hex, weekday } from './format';
import { LegendMark } from './Legend';
import { type WindHour, windCss } from './wind';

/** "Nu" for the current hour, "07:00" later today, else "vr 07:00" (hourLabel in the app). */
function hourLabel(ms: number): string {
  const now = Date.now();
  if (Math.abs(ms - now) < 30 * 60_000) return 'Nu';
  return new Date(ms).toDateString() === new Date(now).toDateString() ? clock(ms) : `${weekday(ms)} ${clock(ms)}`;
}

/** Keeps track of an element's width in px. */
function useWidth() {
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

/** "09:00 · windstoten 34 km/u", or "Nu · ..." for the current hour (readout in the app). */
function readout(hour: WindHour): string {
  const time = Math.abs(hour.time - Date.now()) < 30 * 60_000 ? 'Nu' : clock(hour.time);
  return hour.gustKmh !== null ? `${time} · windstoten ${Math.round(hour.gustKmh)} km/u` : time;
}

/**
 * The wind map's card, as the app's WindTimelineCard: a compass with the speed and Beaufort, then, as
 * on the rain card, a blue readout (time and gusts) above the wind at the place for the next day.
 * Press or slide along the graph to move the map to that hour; let go and it returns to now after a
 * moment. The "i" swaps in the colour legend.
 */
export function WindCard(props: { hours: WindHour[]; selected: number; onSelect: (i: number | null) => void }) {
  const { hours, onSelect } = props;
  const [legendOpen, setLegendOpen] = useState(false);
  if (hours.length === 0) return null;
  const sel = Math.max(0, Math.min(props.selected, hours.length - 1));
  const hour = hours[sel];
  return (
    <div class="wt-card">
      <div class="wt-head">
        <Compass direction={hour.directionDegrees} />
        <div class="wt-speed">
          {Math.round(hour.speedKmh)} <span>km/u · {beaufort(hour.speedKmh)} Bft</span>
        </div>
        <LegendMark onClick={() => setLegendOpen(!legendOpen)} />
      </div>
      {/* The rain graph's readout: the time on show and the gusts, in the same blue type. */}
      <div class="graph-readout wt-readout" aria-live="polite">
        {readout(hour)}
      </div>
      <div class={legendOpen ? 'wt-body legend-shown' : 'wt-body'}>
        <WindGraph hours={hours} selected={sel} onSelect={onSelect} />
        {legendOpen && (
          <div class="wt-legend" onClick={() => setLegendOpen(false)}>
            <WindLegend />
          </div>
        )}
      </div>
    </div>
  );
}

/** A dial with N, O, Z, W and a needle pointing downwind; it turns smoothly, the short way round. */
function Compass({ direction }: { direction: number }) {
  const angle = useRef(direction);
  angle.current = needleAngle(angle.current, direction);
  const ticks = Array.from({ length: 8 }, (_, k) => k * 45);
  return (
    <svg class="wt-compass" viewBox="-34 -34 68 68" role="img" aria-label={`Wind uit het ${windDirection(direction)}`}>
      <circle class="face" r="33" />
      {ticks.map((t, k) => (
        <line class="tick" x1="0" y1="-31" x2="0" y2={k % 2 ? -28 : -26} transform={`rotate(${t})`} />
      ))}
      <text class="north" y="-15">N</text>
      <text x="19" y="3.5">O</text>
      <text y="23">Z</text>
      <text x="-19" y="3.5">W</text>
      <g class="needle" style={{ transform: `rotate(${angle.current + 180}deg)` }}>
        <line x1="0" y1="-19" x2="0" y2="21" />
        <path d="M0,-31 L6.8,-17.7 L-6.8,-17.7 Z" />
      </g>
      <circle class="hub" r="3.5" />
    </svg>
  );
}

const LEGEND_KMH = [0, 25, 50, 75, 100];

/** The speed colours, labelled in km/h. */
export function WindLegend() {
  const maxKmh = windScaleMax() * 3.6;
  const stops = Array.from({ length: 13 }, (_, k) => `${windCss(((k / 12) * maxKmh) / 3.6)} ${((k / 12) * 100).toFixed(1)}%`);
  return (
    <>
      <div class="wind-bar" style={{ background: `linear-gradient(to right, ${stops.join(', ')})` }} />
      <div class="wind-labels">
        {LEGEND_KMH.map((kmh) => (
          <span style={{ left: `${Math.min(100, (kmh / maxKmh) * 100)}%` }}>
            {kmh === LEGEND_KMH[LEGEND_KMH.length - 1] ? `${kmh} km/u` : kmh}
          </span>
        ))}
      </div>
    </>
  );
}

const H = 96;

/** Speed (line and area), gusts (dotted), Beaufort guides, direction arrows every 3 hours and times. */
function WindGraph({ hours, selected, onSelect }: { hours: WindHour[]; selected: number; onSelect: (i: number | null) => void }) {
  const [box, width] = useWidth();
  const dragging = useRef(false);
  const W = Math.max(width, 1);
  const n = hours.length;
  const top = windScaleTopKmh(Math.max(...hours.map((h) => Math.max(h.speedKmh, h.gustKmh ?? 0))));
  const yOf = (kmh: number) => H * (1 - Math.min(1, Math.max(0, kmh / top)));
  const step = n > 1 ? W / (n - 1) : W;
  const xs = hours.map((_, i) => i * step);
  const ys = hours.map((h) => yOf(h.speedKmh));
  const line = smoothPath(xs, ys);
  const area = `${line} L${xs[n - 1]} ${H} L0 ${H} Z`;
  const gusts = hours.every((h) => h.gustKmh !== null) ? smoothPath(xs, hours.map((h) => yOf(h.gustKmh!))) : null;
  const forces = windGuideForces();
  const flat = windGraphStops(top);
  const stops: [number, number][] = [];
  for (let k = 0; k + 1 < flat.length; k += 2) stops.push([flat[k], flat[k + 1]]);

  const indexAt = (event: PointerEvent) => {
    const rect = (event.currentTarget as Element).getBoundingClientRect();
    return Math.max(0, Math.min(n - 1, Math.round((event.clientX - rect.left) / step)));
  };
  const labels = hours
    .map((h, i) => {
      const at = new Date(h.time);
      if (i === 0) return { i, text: hourLabel(h.time) };
      if (at.getHours() % 6 === 0 && i >= 2 && i <= n - 2) return { i, text: clock(h.time) };
      return null;
    })
    .filter((l): l is { i: number; text: string } => l !== null);

  return (
    <figure class="graph wt-graph">
      <div class="graph-row">
        <div class="graph-draw" ref={box} style={{ height: `${H}px` }}>
          <svg
            width={W}
            height={H}
            role="img"
            aria-label={`Wind de komende ${n} uur op jouw plek`}
            onPointerDown={(e) => {
              dragging.current = true;
              (e.currentTarget as Element).setPointerCapture?.(e.pointerId);
              onSelect(indexAt(e));
            }}
            onPointerMove={(e) => {
              if (dragging.current || e.pointerType === 'mouse') onSelect(indexAt(e));
            }}
            onPointerUp={() => {
              dragging.current = false;
              onSelect(null);
            }}
            onPointerCancel={() => {
              dragging.current = false;
              onSelect(null);
            }}
            onPointerLeave={(e) => {
              if (e.pointerType === 'mouse' && !dragging.current) onSelect(null);
            }}
          >
            <defs>
              {/* The map's own speed colours, each at the height of its speed, as the rain graph does. */}
              <linearGradient id="wind-colours" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="0" y2={H}>
                {stops.map(([at, rgb]) => (
                  <stop offset={at} stop-color={hex(rgb)} />
                ))}
              </linearGradient>
            </defs>
            {forces.map((f) => (
              <line class="guide" x1="0" x2={W} y1={yOf(windGuideKmh(f))} y2={yOf(windGuideKmh(f))} />
            ))}
            <path d={area} fill="url(#wind-colours)" opacity="0.8" />
            {gusts && <path class="wt-gusts" d={gusts} />}
            <path class="wt-line" d={line} />
            <line class="baseline" x1="0" x2={W} y1={H} y2={H} />
            <g class="marker">
              <line x1={xs[selected]} x2={xs[selected]} y1="0" y2={H} />
              <circle cx={xs[selected]} cy={ys[selected]} r="5" />
              <circle class="hole" cx={xs[selected]} cy={ys[selected]} r="2.5" />
            </g>
          </svg>
        </div>
        <div class="bands" style={{ height: `${H}px` }} aria-hidden="true">
          {forces.map((f) => (
            <span style={{ top: `${Math.max(0, yOf(windGuideKmh(f)) - 8)}px` }}>{f} Bft</span>
          ))}
        </div>
      </div>
      <div class="wt-arrows" style={{ marginRight: '46px' }} aria-hidden="true">
        {hours.map((h, i) =>
          i % 3 === 0 ? (
            <svg viewBox="-6 -6 12 12" style={{ left: `${(i / Math.max(1, n - 1)) * 100}%`, transform: `translateX(-50%) rotate(${h.directionDegrees + 180}deg)` }}>
              <path d="M0,-6 L4.2,4.8 L0,2.4 L-4.2,4.8 Z" />
            </svg>
          ) : null,
        )}
      </div>
      <div class="wt-times" style={{ marginRight: '46px' }}>
        {labels.map((l) => (
          <span style={{ left: `${(l.i / Math.max(1, n - 1)) * 100}%` }} class={l.i === 0 ? 'start' : ''}>
            {l.text}
          </span>
        ))}
      </div>
    </figure>
  );
}
