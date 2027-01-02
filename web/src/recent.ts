import type { Place } from './api';

// The last places picked, on this device only: the web page's stand-in for the app's saved places.

const KEY = 'geenregen.recent';
const MAX = 5;

export function recentPlaces(): Place[] {
  try {
    const list = JSON.parse(localStorage.getItem(KEY) ?? '[]') as Place[];
    return Array.isArray(list) ? list.filter((p) => typeof p?.name === 'string' && typeof p.lat === 'number' && typeof p.lon === 'number') : [];
  } catch {
    return [];
  }
}

/** Within about a kilometre, as far apart as the rain forecast tells places. */
export const samePlace = (a: Place, b: Place) => Math.abs(a.lat - b.lat) < 0.01 && Math.abs(a.lon - b.lon) < 0.01;

const save = (list: Place[]) => localStorage.setItem(KEY, JSON.stringify(list.slice(0, MAX)));

export const rememberPlace = (place: Place) => save([place, ...recentPlaces().filter((p) => !samePlace(p, place))]);

export function forgetPlace(place: Place): Place[] {
  const rest = recentPlaces().filter((p) => !samePlace(p, place));
  save(rest);
  return rest;
}
