const clockFormat = new Intl.DateTimeFormat('nl-NL', { hour: '2-digit', minute: '2-digit' });
const dayFormat = new Intl.DateTimeFormat('nl-NL', { weekday: 'short' });

/** "14:35" in the browser's own time zone. */
export const clock = (ms: number) => clockFormat.format(ms);
export const weekday = (ms: number) => dayFormat.format(ms).replace('.', '');
