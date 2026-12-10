import { useEffect, useRef, useState } from 'preact/hooks';
import { PRECIP_COLORS, PRECIP_DUTCH } from './colors';

/** A tiny raised "i" that opens the colour legend, as in the app. Click elsewhere to close. */
export function LegendMark() {
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    if (!open) return;
    const close = (e: PointerEvent) => {
      if (!box.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener('pointerdown', close);
    return () => document.removeEventListener('pointerdown', close);
  }, [open]);
  return (
    <span class="legend" ref={box}>
      <button
        type="button"
        class="legend-mark"
        aria-label="Kleuren uitleggen"
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        <svg viewBox="0 0 12 12" aria-hidden="true">
          <circle cx="6" cy="6" r="5.46" fill="none" stroke="currentColor" stroke-width="1.08" />
          <circle cx="6" cy="3.72" r="0.84" fill="currentColor" />
          <line x1="6" y1="5.52" x2="6" y2="8.46" stroke="currentColor" stroke-width="1.32" stroke-linecap="round" />
        </svg>
      </button>
      {open && (
        <div class="legend-card" role="dialog" aria-label="Kleuren">
          <strong>Kleuren</strong>
          {(Object.keys(PRECIP_COLORS) as (keyof typeof PRECIP_COLORS)[]).map((type) => (
            <div class="legend-row">
              <span>{PRECIP_DUTCH[type]}</span>
              <i style={{ background: `linear-gradient(90deg, ${PRECIP_COLORS[type].join(', ')})` }} />
            </div>
          ))}
          <div class="legend-scale">
            <span>licht</span>
            <span>zwaar</span>
          </div>
        </div>
      )}
    </span>
  );
}
