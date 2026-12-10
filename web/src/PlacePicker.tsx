import { useEffect, useRef, useState } from 'preact/hooks';
import { type Place, searchPlaces, townAt } from './api';

interface Props {
  place: Place;
  onPick: (place: Place) => void;
}

/** The place name; tap it to search a town, postcode or address, or use your own location. */
export function PlacePicker({ place, onPick }: Props) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<Place[]>([]);
  const [locating, setLocating] = useState(false);
  const input = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (open) input.current?.focus();
  }, [open]);

  useEffect(() => {
    if (query.trim().length < 2) {
      setResults([]);
      return;
    }
    const timer = setTimeout(() => searchPlaces(query).then(setResults, () => setResults([])), 250);
    return () => clearTimeout(timer);
  }, [query]);

  const pick = (p: Place) => {
    onPick(p);
    setOpen(false);
    setQuery('');
  };

  const locate = () => {
    setLocating(true);
    navigator.geolocation.getCurrentPosition(
      async ({ coords }) => {
        const name = (await townAt(coords.latitude, coords.longitude).catch(() => null)) ?? 'Mijn locatie';
        setLocating(false);
        pick({ name, lat: coords.latitude, lon: coords.longitude });
      },
      () => setLocating(false),
      { maximumAge: 300_000, timeout: 15_000 },
    );
  };

  return (
    <div class="place">
      <button class="place-name" onClick={() => setOpen(!open)} aria-expanded={open}>
        {place.name.split(',')[0]} <span aria-hidden="true">▾</span>
      </button>
      {open && (
        <div class="place-panel card">
          <input
            ref={input}
            type="search"
            placeholder="Plaats, postcode of adres"
            value={query}
            onInput={(e) => setQuery((e.target as HTMLInputElement).value)}
            onKeyDown={(e) => e.key === 'Escape' && setOpen(false)}
          />
          {'geolocation' in navigator && (
            <button class="link" onClick={locate} disabled={locating}>
              {locating ? 'Locatie zoeken…' : '◎ Mijn locatie'}
            </button>
          )}
          <ul>
            {results.map((p) => (
              <li>
                <button class="link" onClick={() => pick(p)}>
                  {p.name}
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
