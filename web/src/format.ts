// Dutch labels, as the app's WeatherFormat writes them, in the browser's own time zone.

const clockFormat = new Intl.DateTimeFormat('nl-NL', { hour: '2-digit', minute: '2-digit' });
const dayFormat = new Intl.DateTimeFormat('nl-NL', { weekday: 'short' });
const shortDayFormat = new Intl.DateTimeFormat('nl-NL', { weekday: 'short', day: 'numeric', month: 'short' });
const numberFormat = new Intl.NumberFormat('nl-NL', { minimumFractionDigits: 1, maximumFractionDigits: 1 });

/** "14:35". */
export const clock = (ms: number) => clockFormat.format(ms);
/** "wo". */
export const weekday = (ms: number) => dayFormat.format(ms).replace('.', '');
/** The bare hour for a narrow column, e.g. "14". */
export const hour = (ms: number) => String(new Date(ms).getHours());

/** The local date as "2026-12-10", to compare days. */
export function dateKey(ms: number): string {
  const d = new Date(ms);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** "Vandaag", "Morgen", else e.g. "za 12 dec". */
export function dayLabel(ms: number, now: number): string {
  const key = dateKey(ms);
  if (key === dateKey(now)) return 'Vandaag';
  const tomorrow = new Date(now);
  tomorrow.setDate(tomorrow.getDate() + 1);
  if (key === dateKey(tomorrow.getTime())) return 'Morgen';
  return shortDayFormat.format(ms).replace(/\./g, '');
}

/** "0,4 mm". */
export const mm = (value: number) => `${numberFormat.format(value)} mm`;
/** "1,8 mm/u". */
export const mmPerHour = (value: number) => `${numberFormat.format(value)} mm/u`;
export const kmh = (value: number) => `${Math.round(value)} km/u`;

/** "3u 12m" or "40m". */
export function duration(ms: number): string {
  const minutes = Math.max(0, Math.floor(ms / 60_000));
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return h > 0 ? `${h}u ${m}m` : `${m}m`;
}

/** "#50ccaa" from 0xRRGGBB. */
export const hex = (rgb: number) => `#${rgb.toString(16).padStart(6, '0')}`;
