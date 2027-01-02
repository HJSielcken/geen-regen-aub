// Talks to the relay (same origin; the sign-in cookie goes along), Open-Meteo and PDOK.
// Shapes follow docs/api.md.

import { placeName } from 'bridge';

export class SignedOut extends Error {}
export class OutsideNl extends Error {}

async function relay<T>(path: string): Promise<T> {
  const response = await fetch(path, { credentials: 'same-origin' });
  if (response.status === 401) throw new SignedOut();
  if (response.status === 422) throw new OutsideNl();
  if (!response.ok) throw new Error(`${path}: ${response.status}`);
  return response.json() as Promise<T>;
}

export async function signedIn(): Promise<boolean> {
  const response = await fetch('/web/session', { credentials: 'same-origin' });
  if (!response.ok) return false;
  return ((await response.json()) as { signed_in: boolean }).signed_in;
}

/** null when signed in, else what went wrong. */
export async function signIn(password: string): Promise<string | null> {
  const response = await fetch('/web/login', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ password }),
  });
  if (response.ok) return null;
  if (response.status === 429) return 'Te vaak fout geprobeerd. Wacht een paar minuten.';
  if (response.status === 401) return 'Dat wachtwoord klopt niet.';
  return `Inloggen lukt nu niet (${response.status}).`;
}

export async function signOut(): Promise<void> {
  await fetch('/web/logout', { method: 'POST', credentials: 'same-origin' });
}

export type PrecipType = 'rain' | 'sleet' | 'snow' | 'hail';

export interface RainResponse {
  point: { lat: number; lon: number };
  source: string;
  issued_at: string;
  interval_minutes: number;
  series: { time: string; mm_per_hour: number; type?: PrecipType }[];
  stale: boolean;
  attribution: string;
}

export const rain = (lat: number, lon: number) =>
  relay<RainResponse>(`/v1/rain?lat=${lat.toFixed(2)}&lon=${lon.toFixed(2)}`);

export interface RadarResponse {
  issued_at: string;
  bounds: { north: number; south: number; east: number; west: number };
  frames: { time: string; kind: 'observed' | 'forecast'; url: string }[];
  attribution: string;
}

export const radar = () => relay<RadarResponse>('/v1/radar');

export interface Weather {
  current: {
    time: number;
    temperature_2m: number;
    apparent_temperature: number | null;
    weather_code: number;
    is_day: number;
    wind_speed_10m: number | null;
    wind_gusts_10m: number | null;
    wind_direction_10m: number | null;
    relative_humidity_2m: number | null;
  };
  hourly: {
    time: number[];
    temperature_2m: number[];
    weather_code: number[];
    is_day: number[];
    /** About the hour that starts at [time], as is [precipitation]. */
    precipitation_probability: (number | null)[];
    precipitation: (number | null)[];
    wind_speed_10m: (number | null)[];
    wind_direction_10m: (number | null)[];
  };
  daily: {
    time: number[];
    weather_code: number[];
    temperature_2m_max: number[];
    temperature_2m_min: number[];
    precipitation_sum: (number | null)[];
    precipitation_probability_max: (number | null)[];
    wind_speed_10m_max: (number | null)[];
    wind_gusts_10m_max: (number | null)[];
    wind_direction_10m_dominant: (number | null)[];
    sunrise: number[];
    sunset: number[];
    uv_index_max: (number | null)[];
  };
  /** When the page fetched it (ms). */
  fetchedAt: number;
}

const coordinates = (lat: number, lon: number) => `latitude=${lat.toFixed(2)}&longitude=${lon.toFixed(2)}`;

/** The general forecast straight from Open-Meteo (free, no key, CC BY 4.0), with the app's query (OpenMeteoWeatherApi). */
export async function weather(lat: number, lon: number): Promise<Weather> {
  const query =
    'current=temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,' +
    'wind_gusts_10m,wind_direction_10m,relative_humidity_2m' +
    '&hourly=temperature_2m,weather_code,is_day,precipitation_probability,precipitation,' +
    'wind_speed_10m,wind_direction_10m' +
    '&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,' +
    'precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant,' +
    'sunrise,sunset,uv_index_max' +
    '&timezone=auto&timeformat=unixtime&forecast_days=10&wind_speed_unit=kmh';
  const response = await fetch(`https://api.open-meteo.com/v1/forecast?${coordinates(lat, lon)}&${query}`);
  if (!response.ok) throw new Error(`Open-Meteo: ${response.status}`);
  const body = (await response.json()) as Omit<Weather, 'fetchedAt'>;
  const h = body.hourly;
  // Open-Meteo's rain is about the hour before each time; the page (and the app) show an hour by its start.
  h.precipitation_probability = [...h.precipitation_probability.slice(1), null];
  h.precipitation = [...h.precipitation.slice(1), null];
  return { ...body, fetchedAt: Date.now() };
}

export interface AirQuality {
  current: { european_aqi: number | null } | null;
  hourly: { time: number[]; european_aqi: (number | null)[] };
}

/** The European AQI now and per hour (Copernicus CAMS through Open-Meteo), as the app asks for it. */
export async function airQuality(lat: number, lon: number): Promise<AirQuality> {
  const query = 'current=european_aqi&hourly=european_aqi&timezone=auto&timeformat=unixtime&forecast_days=2';
  const response = await fetch(`https://air-quality-api.open-meteo.com/v1/air-quality?${coordinates(lat, lon)}&${query}`);
  if (!response.ok) throw new Error(`Open-Meteo air quality: ${response.status}`);
  return response.json() as Promise<AirQuality>;
}

export interface Place {
  name: string;
  lat: number;
  lon: number;
}

const PDOK = 'https://api.pdok.nl/bzk/locatieserver/search/v3_1';

function point(wkt: string): { lat: number; lon: number } | null {
  const match = /POINT\(([-\d.]+) ([-\d.]+)\)/.exec(wkt);
  return match ? { lon: Number(match[1]), lat: Number(match[2]) } : null;
}

/** Towns, postcodes and addresses from PDOK Locatieserver, the Dutch government's open geocoder. */
export async function searchPlaces(query: string): Promise<Place[]> {
  const fq = encodeURIComponent('type:(woonplaats OR postcode OR adres)');
  const response = await fetch(
    `${PDOK}/free?q=${encodeURIComponent(query)}&fq=${fq}&rows=8&fl=weergavenaam,type,centroide_ll`,
  );
  if (!response.ok) return [];
  const body = (await response.json()) as { response: { docs: { weergavenaam: string; centroide_ll: string }[] } };
  return body.response.docs.flatMap((doc) => {
    const p = point(doc.centroide_ll);
    return p ? [{ name: placeName(doc.weergavenaam), ...p }] : [];
  });
}

/** The town at a point, e.g. "Utrecht". */
export async function townAt(lat: number, lon: number): Promise<string | null> {
  const response = await fetch(`${PDOK}/reverse?lat=${lat}&lon=${lon}&type=woonplaats&rows=1&fl=weergavenaam`);
  if (!response.ok) return null;
  const body = (await response.json()) as { response: { docs: { weergavenaam: string }[] } };
  const name = body.response.docs[0]?.weergavenaam;
  return name?.split(',')[0] ?? null;
}

export interface WindResponse {
  bounds: { north: number; south: number; east: number; west: number };
  nx: number;
  ny: number;
  /** `gust` (m/s) may be missing from older relays. */
  frames: { time: string; u: number[]; v: number[]; gust?: number[] }[];
  attribution: string;
}

export const wind = () => relay<WindResponse>('/v1/wind');
