import { type Departure, PointForecast, Ride, type RideResult, rainFraction, rideFailed, rideLoading, rideOutside } from 'bridge';
import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { OutsideNl, type Place, type PrecipType, type RainResponse, rain } from './api';
import { PALETTE, THRESHOLDS } from './colors';
import { clock } from './format';
import { Glyph } from './icons';
import { usePlaceSearch } from './PlacePicker';
import { useWidth } from './RainGraph';
import { recentPlaces, rememberPlace, samePlace } from './recent';

type Mode = 'bike' | 'walk';
const MODES: { mode: Mode; label: string }[] = [
  { mode: 'bike', label: 'Fietsen' },
  { mode: 'walk', label: 'Lopen' },
];

const KEY = 'geenregen.ride';
const REFRESH_MS = 5 * 60_000;

/** Where to and how, kept in this browser. */
interface Saved {
  to: Place | null;
  mode: Mode;
}

function saved(): Saved {
  try {
    const s = JSON.parse(localStorage.getItem(KEY) ?? 'null') as Saved | null;
    if (s && (s.to === null || (typeof s.to?.lat === 'number' && typeof s.to.lon === 'number'))) {
      return { to: s.to, mode: s.mode === 'walk' ? 'walk' : 'bike' };
    }
  } catch {
    // Fall through to nothing chosen.
  }
  return { to: null, mode: 'bike' };
}

const shortName = (place: Place) => place.name.split(',')[0];

/**
 * Het droge ritje, as the app's RideCard: where to, by bike or on foot, and when to leave to stay
 * dry. The rain is asked for at points along a straight line (RidePlan in the shared Kotlin); nothing
 * is asked until there is a destination.
 */
export function RideCard({ from, now, coarse }: { from: Place; now: number; /** The rain comes from the fallback source. */ coarse: boolean }) {
  const [{ to, mode }, setRide] = useState<Saved>(saved);
  const [searching, setSearching] = useState(false);
  const [open, setOpen] = useState(false);
  // The way back is for now; the ride stays as chosen.
  const [back, setBack] = useState(false);
  const save = (next: Saved) => {
    localStorage.setItem(KEY, JSON.stringify(next));
    setRide(next);
  };

  if (searching) {
    return (
      <section class="card ride">
        <Destination
          from={from}
          chosen={to}
          onCancel={() => setSearching(false)}
          onPick={(place) => {
            save({ to: place, mode });
            if (place) rememberPlace(place);
            setBack(false);
            setSearching(false);
            setOpen(place !== null);
          }}
        />
      </section>
    );
  }
  if (!to) {
    return (
      <section class="card ride">
        <button class="ride-head" onClick={() => setSearching(true)}>
          <span class="ride-icon">
            <Glyph name="ic_ride_bike" />
          </span>
          <span class="ride-words">
            <strong>Het droge ritje</strong>
            <span class="muted">Wanneer vertrek je droog?</span>
          </span>
        </button>
      </section>
    );
  }
  return (
    <section class="card ride">
      <Answer
        from={back ? to : from}
        to={back ? from : to}
        label={`${back ? 'Van' : 'Naar'} ${shortName(to)}`}
        mode={mode}
        now={now}
        coarse={coarse}
        open={open}
        onOpen={setOpen}
        onMode={(m) => save({ to, mode: m })}
        onBack={() => setBack(!back)}
        onChange={() => setSearching(true)}
      />
    </section>
  );
}

interface DestinationProps {
  from: Place;
  chosen: Place | null;
  /** null clears the destination. */
  onPick: (place: Place | null) => void;
  onCancel: () => void;
}

function Destination({ from, chosen, onPick, onCancel }: DestinationProps) {
  const [query, setQuery] = useState('');
  const { results, done, now: searchNow } = usePlaceSearch(query);
  const input = useRef<HTMLInputElement>(null);
  useEffect(() => {
    input.current?.focus({ preventScroll: true });
    // Up to the top of the screen, or the phone's keyboard covers what is found.
    input.current?.closest('.ride')?.scrollIntoView({ block: 'start', behavior: 'smooth' });
  }, []);
  const places = query.trim().length < 2 ? recentPlaces().filter((p) => !samePlace(p, from)) : results;
  return (
    <div class="ride-search">
      <div class="ride-field">
        <input
          ref={input}
          type="search"
          placeholder="Waarheen?"
          aria-label="Waarheen?"
          value={query}
          onInput={(e) => setQuery((e.target as HTMLInputElement).value)}
          onKeyDown={async (e) => {
            if (e.key === 'Escape') onCancel();
            if (e.key !== 'Enter') return;
            const first = (await searchNow())[0];
            if (first) onPick(first);
          }}
        />
        <button class="icon-button" onClick={onCancel} aria-label="Annuleren" title="Annuleren">
          <Glyph name="ic_close" />
        </button>
      </div>
      {done && results.length === 0 && <p class="place-note">Niets gevonden.</p>}
      <ul>
        {places.slice(0, 5).map((p) => (
          <li>
            <button onClick={() => onPick(p)}>{p.name}</button>
          </li>
        ))}
        {chosen && (
          <li>
            <button class="clear" onClick={() => onPick(null)}>
              Bestemming wissen
            </button>
          </li>
        )}
      </ul>
    </div>
  );
}

const pointForecast = (r: RainResponse) =>
  new PointForecast(
    Date.parse(r.issued_at),
    r.interval_minutes,
    r.series.map((s) => s.mm_per_hour),
    r.series.map((s) => s.type ?? null),
    r.source === 'knmi',
  );

/** The rain at [lat, lon, lat, lon, …], each spot (as the relay rounds them) asked for once. */
async function rainAlong(points: number[]): Promise<PointForecast[]> {
  const asked = new Map<string, Promise<PointForecast>>();
  const all: Promise<PointForecast>[] = [];
  for (let i = 0; i < points.length; i += 2) {
    const [lat, lon] = [points[i], points[i + 1]];
    const key = `${lat.toFixed(2)},${lon.toFixed(2)}`;
    const one =
      asked.get(key) ??
      rain(lat, lon)
        .catch((e) => {
          if (e instanceof OutsideNl) throw e;
          return rain(lat, lon);
        })
        .then(pointForecast);
    asked.set(key, one);
    all.push(one);
  }
  return Promise.all(all);
}

interface AnswerProps {
  from: Place;
  to: Place;
  label: string;
  mode: Mode;
  now: number;
  coarse: boolean;
  open: boolean;
  onOpen: (open: boolean) => void;
  onMode: (mode: Mode) => void;
  onBack: () => void;
  onChange: () => void;
}

function Answer({ from, to, label, mode, now, coarse, open, onOpen, onMode, onBack, onChange }: AnswerProps) {
  const ride = useMemo(() => new Ride(from.lat, from.lon, to.lat, to.lon, mode, coarse), [from, to, mode, coarse]);
  const [forecasts, setForecasts] = useState<PointForecast[] | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  // By bike or on foot asks for the same points: then the rain is already here.
  const where = ride.points.join();
  useEffect(() => {
    setForecasts(null);
    setFailure(null);
    if (ride.points.length === 0) return;
    let cancelled = false;
    const load = () =>
      rainAlong(ride.points).then(
        (f) => {
          if (cancelled) return;
          setForecasts(f);
          setFailure(null);
        },
        (e) => !cancelled && setFailure(e instanceof OutsideNl ? rideOutside() : rideFailed()),
      );
    load();
    const timer = setInterval(load, REFRESH_MS);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [where, attempt]);

  // An answer that has come in stays while a refresh fails; it says itself when it gets too old.
  const result: RideResult | null = forecasts && forecasts.length * 2 === ride.points.length ? ride.answer(forecasts, now, clock) : null;
  const text = ride.problem ?? result?.text ?? failure ?? rideLoading();
  const canRetry = !ride.problem && !result && failure === rideFailed();
  const chart = !ride.problem && !result?.departures.length && !failure ? 'loading' : result?.departures.length ? 'shown' : null;
  return (
    <>
      <button class="ride-head" aria-expanded={open} onClick={() => onOpen(!open)}>
        <span class={`ride-icon ${result?.isDry ? 'dry' : ''}`}>
          <Glyph name={`ic_ride_${mode}`} />
        </span>
        <span class="ride-words">
          <span class="muted">
            {label}
            {ride.summary && ` · ${ride.summary}`}
          </span>
          <strong aria-live="polite">{text}</strong>
        </span>
        <Glyph name="ic_expand" class={open ? 'up' : ''} />
      </button>
      <div class={`day-more ${open ? 'open' : ''}`} inert={!open} aria-hidden={!open}>
        <div class="day-more-inner">
          <div class="ride-more">
            {result?.note && <p class="muted">{result.note}</p>}
            {canRetry && (
              <button class="ride-action" onClick={() => setAttempt(attempt + 1)}>
                Opnieuw
              </button>
            )}
            {chart === 'shown' && <Departures departures={result!.departures} advised={result!.advised ?? null} summary={text} />}
            {chart === 'loading' && <div class="ride-chart-room" />}
            <div class="ride-actions">
              <div class="ride-modes" role="radiogroup" aria-label="Hoe ga je?">
                {MODES.map((m) => (
                  <label class={m.mode === mode ? 'on' : ''}>
                    <input type="radio" name="ride-mode" checked={m.mode === mode} onChange={() => onMode(m.mode)} />
                    {m.label}
                  </label>
                ))}
              </div>
              <div class="ride-buttons">
                <button class="ride-action" onClick={onBack}>
                  {label.startsWith('Van') ? 'Heenweg' : 'Terugweg'}
                </button>
                <button class="ride-action" onClick={onChange}>
                  Wijzig
                </button>
              </div>
            </div>
            <p class="muted small">Geschat langs een rechte lijn, niet je echte route.</p>
          </div>
        </div>
      </div>
    </>
  );
}

const H = 72;

const colorOf = (d: Departure) => PALETTE[d.type as PrecipType][Math.max(0, THRESHOLDS.filter((mm) => d.mmPerHour >= mm).length - 1)];

/** A bar per departure: how hard it rains on you under way, and a green line where you stay dry. */
function Departures({ departures, advised, summary }: { departures: Departure[]; advised: number | null; summary: string }) {
  const [box, width] = useWidth();
  const [picked, setPicked] = useState<number | null>(null);
  const dragging = useRef(false);
  useEffect(() => setPicked(null), [departures.length, advised]);
  const selected = picked ?? advised;
  const W = Math.max(width, 1);
  const slot = W / departures.length;
  const bar = Math.min(20, slot - 3);
  const indexAt = (event: PointerEvent) => {
    const rect = (event.currentTarget as Element).getBoundingClientRect();
    return Math.max(0, Math.min(departures.length - 1, Math.floor((event.clientX - rect.left) / slot)));
  };
  return (
    <figure class="graph ride-chart">
      <div class="graph-readout" aria-live="polite">
        {selected !== null ? departures[selected]?.readout : ' '}
      </div>
      <div class="graph-draw" ref={box} style={{ height: `${H}px`, marginTop: '4px' }}>
        <svg
          width={W}
          height={H}
          role="img"
          aria-label={summary}
          onPointerDown={(e) => {
            dragging.current = true;
            setPicked(indexAt(e));
          }}
          onPointerMove={(e) => {
            if (dragging.current || e.pointerType === 'mouse') setPicked(indexAt(e));
          }}
          onPointerUp={() => (dragging.current = false)}
          onPointerCancel={() => (dragging.current = false)}
          onPointerLeave={(e) => {
            dragging.current = false;
            if (e.pointerType === 'mouse') setPicked(null);
          }}
        >
          <rect width={W} height={H} fill="transparent" />
          {selected !== null && <rect class="slot" x={selected * slot} width={slot} height={H} rx="4" />}
          <line class="baseline" x1="0" x2={W} y1={H} y2={H} />
          {departures.map((d, i) => {
            if (d.isDry) return <line class="gap-line" shape-rendering="crispEdges" x1={i * slot} x2={(i + 1) * slot} y1={H - 2} y2={H - 2} />;
            const h = Math.max(4, rainFraction(d.mmPerHour) * H);
            const x = i * slot + (slot - bar) / 2;
            return (
              <path class="bar" fill={colorOf(d)} d={`M${x} ${H} V${H - h + 3} q0 -3 3 -3 h${bar - 6} q3 0 3 3 V${H} Z`} />
            );
          })}
        </svg>
      </div>
      <div class="graph-axis">
        {departures.map(
          (d, i) =>
            i % 6 === 0 && (
              <span class={i === 0 ? 'start' : ''} style={{ left: i === 0 ? '0' : `${((i + 0.5) / departures.length) * 100}%` }}>
                {i === 0 ? 'Nu' : clock(d.atMs)}
              </span>
            ),
        )}
      </div>
    </figure>
  );
}
