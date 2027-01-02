import type { OutlookBar } from 'bridge';
import { useEffect, useRef, useState } from 'preact/hooks';
import { PALETTE, THRESHOLDS } from './colors';
import { hour } from './format';
import { LegendOverlay } from './Legend';
import { GAP_LABEL_WIDTH, useWidth } from './RainGraph';

const H = 180;
/** Px per percent: 100% leaves room for its label under the top. */
const PER_PERCENT = 1.6;
/** Room for "waarschijnlijk droog": further ahead than the radar sees, dry is a forecast. */
const LONG_LABEL_WIDTH = 150;

/** The radar's colour class for an hour's rain; a chance without an amount gets the lightest. */
const colorOf = (bar: OutlookBar) =>
  PALETTE[bar.snow ? 'snow' : 'rain'][Math.max(0, THRESHOLDS.filter((mm) => bar.mm >= mm).length - 1)];

/** A bar from the baseline up with a rounded top. */
function barPath(x: number, width: number, height: number): string {
  const r = Math.min(3, height);
  return `M${x} ${H} V${H - height + r} q0 ${-r} ${r} ${-r} h${width - 2 * r} q${r} 0 ${r} ${r} V${H} Z`;
}

interface Props {
  bars: OutlookBar[];
  /** So many hours (not always whole) from the first bar stay dry, shaded as the gap on the 2-hour graph. */
  dryHours: number;
  /** What the chart comes down to, for screen readers. */
  summary: string;
  legendOpen: boolean;
  onLegendOpen: (open: boolean) => void;
}

/**
 * The next 12 hours in place of an empty 2-hour graph, as the app's OutlookGraph: a bar per hour, as
 * high as the chance of rain and in the radar's colour for how much. Tap or slide to read an hour.
 */
export function OutlookGraph({ bars, dryHours, summary, legendOpen, onLegendOpen }: Props) {
  const [box, width] = useWidth();
  const [selected, setSelected] = useState<number | null>(null);
  const dragging = useRef(false);
  const startMs = bars[0]?.startMs;
  useEffect(() => setSelected(null), [startMs]);
  const W = Math.max(width, 1);
  const slot = W / bars.length;
  // A scale with nothing on it says nothing.
  const guides = bars.every((bar) => bar.isDry) ? [] : [50, 100];
  const dryWidth = dryHours * slot;

  const indexAt = (event: PointerEvent) => {
    const rect = (event.currentTarget as Element).getBoundingClientRect();
    return Math.max(0, Math.min(bars.length - 1, Math.floor((event.clientX - rect.left) / slot)));
  };

  return (
    <figure class={legendOpen ? 'graph legend-shown' : 'graph'}>
      <div class="graph-readout" aria-live="polite">
        {selected !== null ? bars[selected]?.readout : ' '}
      </div>
      <div class="graph-row">
        <div class="graph-draw" ref={box} style={{ height: `${H}px` }}>
          <svg
            width={W}
            height={H}
            role="img"
            aria-label={summary}
            onPointerDown={(e) => {
              dragging.current = true;
              const i = indexAt(e);
              setSelected(selected === i && e.pointerType !== 'mouse' ? null : i);
            }}
            onPointerMove={(e) => {
              if (dragging.current || e.pointerType === 'mouse') setSelected(indexAt(e));
            }}
            onPointerUp={() => (dragging.current = false)}
            onPointerCancel={() => (dragging.current = false)}
            onPointerLeave={(e) => {
              dragging.current = false;
              if (e.pointerType === 'mouse') setSelected(null);
            }}
          >
            {/* The whole drawing takes the pointer, not only the bars. */}
            <rect width={W} height={H} fill="transparent" />
            {dryHours > 0 && <rect class="gap" width={dryWidth} height={H} />}
            {selected !== null && <rect class="slot" x={selected * slot} width={slot} height={H} rx="4" />}
            {guides.map((percent) => (
              <>
                <line class="guide" x1="0" x2={W} y1={H - percent * PER_PERCENT} y2={H - percent * PER_PERCENT} />
                <text class="guide-label" x="0" y={H - percent * PER_PERCENT - 4}>
                  {percent}%
                </text>
              </>
            ))}
            {bars.map((bar, i) =>
              bar.isDry && i < dryHours ? null : bar.isDry ? (
                <path class="stub" d={barPath(i * slot + 2, slot - 4, 3)} />
              ) : (
                <path class="bar" d={barPath(i * slot + 2, slot - 4, bar.probability * PER_PERCENT)} fill={colorOf(bar)} />
              ),
            )}
            <line class="baseline" x1="0" x2={W} y1={H} y2={H} />
            {dryHours > 0 && (
              <>
                <line class="gap-line" x1="0" x2={dryWidth} y1={H - 2} y2={H - 2} />
                {dryWidth >= GAP_LABEL_WIDTH && (
                  <text class="gap-label" x={dryWidth / 2} y={H / 2 - 24} text-anchor="middle">
                    {dryWidth >= LONG_LABEL_WIDTH ? 'waarschijnlijk droog' : 'droog'}
                  </text>
                )}
              </>
            )}
          </svg>
        </div>
      </div>
      <div class="graph-axis">
        {[0, 3, 6, 9].map((i) => (
          <span class={i === 0 ? 'start' : ''} style={{ left: i === 0 ? '0' : `${((i + 0.5) / bars.length) * 100}%` }}>
            {i === 0 ? 'Nu' : `${hour(bars[i].startMs).padStart(2, '0')}:00`}
          </span>
        ))}
      </div>
      {legendOpen && <LegendOverlay onClose={() => onLegendOpen(false)} note="Hoogte: kans op regen. Kleur: hoeveel regen." />}
    </figure>
  );
}
