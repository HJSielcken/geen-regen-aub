import { useEffect, useRef, useState } from 'preact/hooks';
import { type Place, searchPlaces, townAt } from './api';
import { useEscape } from './escape';
import { Glyph } from './icons';
import { forgetPlace, recentPlaces, samePlace } from './recent';

interface Props {
  place: Place;
  onPick: (place: Place) => void;
}

/** Searches as you type; [now] searches at once, for Enter. */
export function usePlaceSearch(query: string) {
  const [found, setFound] = useState<{ query: string; places: Place[] }>({ query: '', places: [] });
  const wanted = query.trim();
  const latest = useRef(wanted);
  latest.current = wanted;
  const now = async (): Promise<Place[]> => {
    if (wanted.length < 2) return [];
    if (found.query === wanted) return found.places;
    const places = await searchPlaces(wanted).catch(() => []);
    if (latest.current !== wanted) return [];
    setFound({ query: wanted, places });
    return places;
  };
  useEffect(() => {
    const timer = setTimeout(now, 250);
    return () => clearTimeout(timer);
  }, [wanted]);
  const done = wanted.length >= 2 && found.query === wanted;
  return { results: wanted.length >= 2 ? found.places : [], done, now };
}

/** The place name; tap it to search a town, postcode or address, or use your own location. */
export function PlacePicker({ place, onPick }: Props) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const { results, done, now: searchNow } = usePlaceSearch(query);
  const [recent, setRecent] = useState<Place[]>([]);
  const [locating, setLocating] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  // Every search for the location has a number: one that was overtaken by a choice, or by closing
  // the list, changes nothing any more.
  const asked = useRef(0);
  const input = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!open) return;
    input.current?.focus();
    setRecent(recentPlaces());
    setProblem(null);
    return () => {
      asked.current++;
      setLocating(false);
    };
  }, [open]);
  useEscape(() => setOpen(false), open);

  const pick = (p: Place) => {
    onPick(p);
    setOpen(false);
    setQuery('');
  };
  const pickFirst = async () => {
    const first = (await searchNow())[0];
    if (first) pick(first);
  };
  const others = recent.filter((p) => !samePlace(p, place));

  const locate = () => {
    const mine = ++asked.current;
    setLocating(true);
    setProblem(null);
    navigator.geolocation.getCurrentPosition(
      async ({ coords }) => {
        const name = (await townAt(coords.latitude, coords.longitude).catch(() => null)) ?? 'Mijn locatie';
        if (mine !== asked.current) return;
        setLocating(false);
        pick({ name, lat: coords.latitude, lon: coords.longitude });
      },
      (error) => {
        if (mine !== asked.current) return;
        setLocating(false);
        setProblem(
          error.code === error.PERMISSION_DENIED
            ? 'Je browser geeft je locatie niet door. Zet dat aan bij de instellingen van de browser, of zoek een plaats.'
            : 'Je locatie is nu niet te vinden. Zoek een plaats, of probeer het zo nog eens.',
        );
      },
      { maximumAge: 300_000, timeout: 15_000 },
    );
  };

  return (
    <div class="place">
      <button class="place-chip" onClick={() => setOpen(!open)} aria-expanded={open} aria-label={`Plaats: ${place.name.split(',')[0]}`}>
        <Glyph name="ic_place" size={18} />
        <span class="place-label">{place.name.split(',')[0]}</span>
        <Glyph name="ic_expand" size={18} />
      </button>
      {open && <div class="backdrop" onClick={() => setOpen(false)} />}
      {open && (
        <div class="place-panel card">
          <input
            ref={input}
            type="search"
            placeholder="Zoek plaats, postcode of adres"
            value={query}
            onInput={(e) => setQuery((e.target as HTMLInputElement).value)}
            onKeyDown={(e) => e.key === 'Enter' && pickFirst()}
          />
          {'geolocation' in navigator && (
            <button class="link place-here" onClick={locate} disabled={locating}>
              <Glyph name="ic_my_location" size={18} /> {locating ? 'Locatie zoeken…' : 'Huidige locatie'}
            </button>
          )}
          {problem && (
            <p class="place-note" role="alert">
              {problem}
            </p>
          )}
          {query.trim().length < 2 && others.length > 0 && (
            <>
              <h2 class="place-recent">Laatst bekeken</h2>
              <ul>
                {others.map((p) => (
                  <li class="place-row">
                    <button class="link" onClick={() => pick(p)}>
                      {p.name}
                    </button>
                    <button class="icon-button" onClick={() => setRecent(forgetPlace(p))} aria-label={`Vergeet ${p.name}`} title="Vergeten">
                      <Glyph name="ic_close" size={18} />
                    </button>
                  </li>
                ))}
              </ul>
            </>
          )}
          {done && results.length === 0 && <p class="place-note">Niets gevonden.</p>}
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
