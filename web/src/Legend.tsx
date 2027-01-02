import type { PrecipType } from './api';
import { PALETTE, PRECIP_DUTCH, THRESHOLDS } from './colors';
import { useEscape } from './escape';

/** The tiny raised "i" that opens the colour legend over the graph, as the app's GraphTitle/LegendMark. */
export function LegendMark({ onClick }: { onClick: () => void }) {
  return (
    <span class="legend">
      <button type="button" class="legend-mark" aria-label="Kleuren uitleggen" onClick={onClick}>
        <svg viewBox="0 0 12 12" aria-hidden="true">
          <circle cx="6" cy="6" r="5.46" fill="none" stroke="currentColor" stroke-width="1.08" />
          <circle cx="6" cy="3.72" r="0.84" fill="currentColor" />
          <line x1="6" y1="5.52" x2="6" y2="8.46" stroke="currentColor" stroke-width="1.32" stroke-linecap="round" />
        </svg>
      </button>
    </span>
  );
}

const TYPES: PrecipType[] = ['rain', 'sleet', 'snow', 'hail'];
const mm = (v: number) => (v < 1 ? String(v).replace('.', ',') : String(v));

/**
 * The colour legend, laid exactly over the graph (readout, drawing and time axis), as the app's
 * LegendOverlay: per type the radar map's eight classes, light to heavy. A click closes it.
 */
export function LegendOverlay({ onClose, note }: { onClose: () => void; /** A line above the colours. */ note?: string }) {
  useEscape(onClose);
  const starts = THRESHOLDS.filter((_, i) => i % 2 === 0);
  return (
    <div class="legend-overlay" role="dialog" aria-label="Kleuren" onClick={onClose}>
      {note && <p class="legend-note">{note}</p>}
      {TYPES.map((type) => (
        <div class="legend-row">
          <span>{PRECIP_DUTCH[type]}</span>
          <div class="legend-bar">
            {PALETTE[type].map((color) => (
              <i style={{ background: color }} />
            ))}
          </div>
        </div>
      ))}
      <div class="legend-scale">
        <b>mm/u</b>
        {starts.map((v) => (
          <span>{mm(v)}</span>
        ))}
      </div>
    </div>
  );
}
