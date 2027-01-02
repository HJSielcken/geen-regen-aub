// The demo build (pnpm build --mode demo): the page with made-up data, signed in, without a relay.
// It answers the page's own requests in place of the relay and Open-Meteo, so the page can be tried
// anywhere, also where those can't be reached. Never part of the real build.

const H = 3600_000;
const realFetch = window.fetch.bind(window);

const json = (body: unknown) => new Response(JSON.stringify(body), { headers: { 'Content-Type': 'application/json' } });

/** A rain shower over the Netherlands, drifting east from frame to frame, as a PNG data URL. */
function radarFrame(k: number): string {
  const canvas = document.createElement('canvas');
  canvas.width = 230;
  canvas.height = 180;
  const ctx = canvas.getContext('2d')!;
  const blobs = [
    [40, 120, 38, 0.55],
    [70, 135, 26, 0.8],
    [150, 60, 30, 0.5],
    [20, 40, 22, 0.45],
  ];
  for (const [x, y, r, a] of blobs) {
    const cx = x + k * 4;
    const cy = y - k * 1.5;
    const g = ctx.createRadialGradient(cx, cy, 0, cx, cy, r);
    g.addColorStop(0, `rgba(22, 64, 143, ${a})`);
    g.addColorStop(0.5, `rgba(61, 127, 224, ${a * 0.8})`);
    g.addColorStop(1, 'rgba(141, 184, 245, 0)');
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, 230, 180);
  }
  return canvas.toDataURL('image/png');
}

/**
 * The demo's weather, picked with ?demo=…: each shows another answer at the top of the page.
 * Runs of [steps of 5 minutes, mm/h]; the last one runs on to the end.
 */
const SCENES: Record<string, { rain: [number, number][]; type?: 'snow' | 'sleet' | 'hail'; dryDay?: boolean; old?: boolean }> = {
  straks: { rain: [[10, 0], [1, 0.4], [1, 0.9], [1, 2.2], [2, 3.6], [1, 1.8], [1, 0.7], [20, 0.3]] },
  gaatje: { rain: [[2, 2.4], [2, 3.2], [2, 1.1], [1, 0.3], [6, 0], [1, 0.8], [2, 6], [2, 9], [3, 4], [1, 2]] },
  tweemaal: { rain: [[5, 0], [1, 0.8], [2, 5], [2, 12], [3, 3], [1, 0.5], [1, 0]] },
  droog: { rain: [[1, 0]], dryDay: true },
  avond: { rain: [[1, 0]] },
  miezer: { rain: [[3, 0.4], [3, 0.7], [4, 0.3], [5, 0.6], [1, 0.4]] },
  nat: { rain: [[6, 6], [5, 9], [1, 5]] },
  sneeuw: { rain: [[8, 0], [2, 0.6], [1, 1.4]], type: 'snow' },
  hagel: { rain: [[8, 0], [2, 6], [3, 12], [1, 0]], type: 'hail' },
  oud: { rain: [[1, 0]], old: true },
};
const scene = SCENES[new URLSearchParams(location.search).get('demo') ?? ''] ?? SCENES.gaatje;

/** The shower drifts east: the further east, the later the same rain. */
function rain(lon: number) {
  const issued = Math.floor(Date.now() / 300_000) * 300_000 - (scene.old ? 3600_000 : 0);
  const values = scene.rain.flatMap(([steps, mm]) => Array<number>(steps).fill(mm));
  while (values.length < 25) values.push(values[values.length - 1]);
  const late = Math.round((lon - 5.12) * 20);
  if (late > 0) values.unshift(...Array<number>(late).fill(values[0]));
  else values.splice(0, -late);
  while (values.length < 25) values.push(values[values.length - 1]);
  return {
    point: { lat: 52.09, lon: 5.12 },
    source: 'knmi',
    issued_at: new Date(issued).toISOString(),
    interval_minutes: 5,
    unit: 'mm/h',
    series: values.slice(0, 25).map((v, i) => ({
      time: new Date(issued + i * 300_000).toISOString(),
      mm_per_hour: v,
      type: v >= 0.1 ? (scene.type ?? 'rain') : null,
    })),
    stale: false,
    attribution: 'Radardata: KNMI, CC BY 4.0 (demo)',
  };
}

let pictures: string[] | null = null;
function radar() {
  const issued = Math.floor(Date.now() / 300_000) * 300_000 - 300_000;
  pictures ??= Array.from({ length: 30 }, (_, k) => radarFrame(k));
  return {
    issued_at: new Date(issued).toISOString(),
    bounds: { north: 54.0, south: 50.5, east: 7.5, west: 2.8 },
    frames: pictures.map((url, k) => ({
      time: new Date(issued + (k - 6) * 300_000).toISOString(),
      kind: k <= 6 ? 'observed' : 'forecast',
      url,
    })),
    attribution: 'Radardata: KNMI, CC BY 4.0 (demo)',
  };
}

function wind() {
  const nx = 31;
  const ny = 19;
  const hour0 = Math.floor(Date.now() / H) * H;
  return {
    bounds: { north: 57, south: 48, east: 13, west: -2 },
    nx,
    ny,
    frames: Array.from({ length: 24 }, (_, h) => ({
      time: new Date(hour0 + h * H).toISOString(),
      u: Array.from({ length: nx * ny }, (_, i) => -4 + 6 * Math.sin(i / 9 + h / 5)),
      v: Array.from({ length: nx * ny }, (_, i) => -5 + 4 * Math.cos(i / 13 - h / 7)),
      gust: Array.from({ length: nx * ny }, (_, i) => 1.6 * Math.hypot(-4 + 6 * Math.sin(i / 9 + h / 5), -5 + 4 * Math.cos(i / 13 - h / 7))),
    })),
    attribution: 'Weather data: Open-Meteo.com, CC BY 4.0',
  };
}

/** Local midnight of the day [offset] days from today, in seconds. */
function midnight(offset: number): number {
  const d = new Date();
  d.setHours(0, 0, 0, 0);
  d.setDate(d.getDate() + offset);
  return d.getTime() / 1000;
}

function weather() {
  const hour0 = Math.floor(Date.now() / H) * 3600;
  const start = midnight(0);
  const hours = Array.from({ length: 240 }, (_, i) => start + i * 3600);
  const codes = [3, 3, 61, 80, 2, 3, 51, 61, 1, 0, 2, 3];
  const temp = (t: number) => 6 + 3 * Math.sin(((new Date(t * 1000).getHours() - 9) / 24) * 2 * Math.PI) + (t - start) / 86400 / 3;
  const isDay = (t: number) => (new Date(t * 1000).getHours() >= 8 && new Date(t * 1000).getHours() < 17 ? 1 : 0);
  const days = Array.from({ length: 10 }, (_, i) => midnight(i));
  return {
    current: {
      time: hour0,
      temperature_2m: temp(hour0),
      apparent_temperature: temp(hour0) - 4,
      weather_code: 3,
      is_day: isDay(hour0),
      wind_speed_10m: 22,
      wind_gusts_10m: 52,
      wind_direction_10m: 315,
      relative_humidity_2m: 90,
    },
    hourly: {
      time: hours,
      temperature_2m: hours.map(temp),
      weather_code: hours.map((_, i) => codes[Math.floor(i / 3) % codes.length]),
      is_day: hours.map(isDay),
      // Dry for some hours, then a wet spell; or next to nothing on a dry day.
      precipitation_probability: hours.map((t) => (scene.dryDay ? 4 : Math.max(3, Math.round(85 * Math.sin((t - hour0) / 3600 / 3 - 1.6))))),
      precipitation: hours.map((t) => (scene.dryDay ? 0 : Math.max(0, Math.sin((t - hour0) / 3600 / 3 - 1.6)) * 3)),
      wind_speed_10m: hours.map((_, i) => 14 + 8 * Math.sin(i / 7)),
      wind_direction_10m: hours.map((_, i) => (290 + i * 3) % 360),
    },
    daily: {
      time: days,
      weather_code: [61, 61, 61, 80, 61, 3, 3, 80, 3, 61],
      temperature_2m_max: [12, 8, 8, 9, 9, 11, 10, 10, 10, 9],
      temperature_2m_min: [5, 3, 2, 4, 7, 9, 8, 5, 5, 5],
      precipitation_sum: [7.4, 3.0, 2.7, 6.7, 4.8, 0.6, 0, 1.1, 0.4, 2.2],
      precipitation_probability_max: [100, 86, 37, 90, 45, 26, 44, 59, 69, 65],
      wind_speed_10m_max: [30, 22, 18, 26, 20, 15, 12, 19, 24, 21],
      wind_gusts_10m_max: [52, 44, 35, 47, 38, 29, 25, 37, 45, 40],
      wind_direction_10m_dominant: [300, 290, 200, 270, 230, 220, 250, 260, 280, 300],
      sunrise: days.map((d) => d + 8 * 3600 + 38 * 60),
      sunset: days.map((d) => d + 16 * 3600 + 27 * 60),
      uv_index_max: [1, 1, 0, 0, 1, 1, 0, 1, 1, 0],
    },
  };
}

function air() {
  const hour0 = Math.floor(Date.now() / H) * 3600;
  const hours = Array.from({ length: 48 }, (_, i) => hour0 - 3600 * 2 + i * 3600);
  return {
    current: { european_aqi: 21 },
    hourly: { time: hours, european_aqi: hours.map((_, i) => Math.round(19 + 4 * Math.sin(i / 4))) },
  };
}

/** A plain map style for where OpenFreeMap can't be reached: land-coloured ground. */
const plainStyle = { version: 8, sources: {}, layers: [{ id: 'ground', type: 'background', paint: { 'background-color': '#e6e4dc' } }] };

const PLACES = [
  { weergavenaam: 'Utrecht, Utrecht, Utrecht', centroide_ll: 'POINT(5.12 52.09)' },
  { weergavenaam: 'Amsterdam, Amsterdam, Noord-Holland', centroide_ll: 'POINT(4.9 52.37)' },
  { weergavenaam: 'Zeist, Zeist, Utrecht', centroide_ll: 'POINT(5.23 52.09)' },
  { weergavenaam: 'Breukelen, Stichtse Vecht, Utrecht', centroide_ll: 'POINT(5.0 52.17)' },
];

window.fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
  const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, location.href);
  const path = url.pathname;
  if (url.origin === location.origin) {
    if (path.endsWith('/web/session')) return json({ signed_in: true });
    if (path.endsWith('/web/logout')) return json({});
    if (path.endsWith('/v1/rain')) {
      const [lat, lon] = [Number(url.searchParams.get('lat')), Number(url.searchParams.get('lon'))];
      // Outside the radar, as the relay answers it.
      if (lat < 50 || lat > 54 || lon < 2.8 || lon > 7.6) return new Response('{}', { status: 422 });
      return json(rain(lon));
    }
    if (path.endsWith('/v1/radar')) return json(radar());
    if (path.endsWith('/v1/wind')) return json(wind());
  }
  if (url.host === 'api.open-meteo.com') return json(weather());
  if (url.host === 'air-quality-api.open-meteo.com') return json(air());
  if (url.host === 'api.pdok.nl') {
    const q = (url.searchParams.get('q') ?? '').toLowerCase();
    return json({ response: { docs: path.endsWith('/reverse') ? PLACES.slice(0, 1) : PLACES.filter((p) => p.weergavenaam.toLowerCase().includes(q)) } });
  }
  if (url.host === 'tiles.openfreemap.org' && path.startsWith('/styles/')) {
    try {
      const response = await realFetch(input, init);
      if (response.ok) return response;
    } catch {
      // Fall back to the plain style.
    }
    return json(plainStyle);
  }
  return realFetch(input, init);
};
export {};
