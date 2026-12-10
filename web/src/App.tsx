import { rainSummary } from 'bridge';
import { useEffect, useState } from 'preact/hooks';
import {
  OutsideNl,
  type Place,
  type RainResponse,
  SignedOut,
  type Weather,
  rain,
  signOut,
  signedIn,
  weather,
} from './api';
import { clock } from './format';
import { Login } from './Login';
import { PlacePicker } from './PlacePicker';
import { RadarMap } from './RadarMap';
import { RainGraph } from './RainGraph';
import { WeatherView } from './WeatherView';

const PLACE_KEY = 'geenregen.place';
const UTRECHT: Place = { name: 'Utrecht', lat: 52.09, lon: 5.12 };
const REFRESH_MS = 5 * 60_000;

function savedPlace(): Place {
  try {
    const p = JSON.parse(localStorage.getItem(PLACE_KEY) ?? 'null') as Place | null;
    if (p && typeof p.lat === 'number' && typeof p.lon === 'number') return p;
  } catch {
    // Fall through to the default.
  }
  return UTRECHT;
}

type Session = 'checking' | 'signed-out' | 'signed-in';

export function App() {
  const [session, setSession] = useState<Session>('checking');

  useEffect(() => {
    signedIn().then(
      (yes) => setSession(yes ? 'signed-in' : 'signed-out'),
      () => setSession('signed-out'),
    );
  }, []);

  if (session === 'checking') return <main class="loading">Laden…</main>;
  if (session === 'signed-out') return <Login onSignedIn={() => setSession('signed-in')} />;
  return <Home onSignedOut={() => setSession('signed-out')} />;
}

function Home({ onSignedOut }: { onSignedOut: () => void }) {
  const [place, setPlace] = useState<Place>(savedPlace);
  const [forecast, setForecast] = useState<RainResponse | null>(null);
  const [rainError, setRainError] = useState<string | null>(null);
  const [sky, setSky] = useState<Weather | null>(null);
  const [now, setNow] = useState(Date.now());

  const pick = (p: Place) => {
    localStorage.setItem(PLACE_KEY, JSON.stringify(p));
    setPlace(p);
  };

  useEffect(() => {
    let cancelled = false;
    const load = () => {
      rain(place.lat, place.lon).then(
        (r) => {
          if (cancelled) return;
          setForecast(r);
          setRainError(null);
        },
        (error) => {
          if (cancelled) return;
          if (error instanceof SignedOut) onSignedOut();
          else if (error instanceof OutsideNl) setRainError('De regenradar werkt alleen in Nederland.');
          else setRainError('De regenverwachting is nu niet op te halen.');
        },
      );
      weather(place.lat, place.lon).then((w) => !cancelled && setSky(w), () => {});
    };
    setForecast(null);
    load();
    const timer = setInterval(load, REFRESH_MS);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [place.lat, place.lon]);

  // The verdict ("Regen over 25 min") counts down with the clock.
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 30_000);
    return () => clearInterval(timer);
  }, []);

  const summary = forecast
    ? rainSummary(
        Date.parse(forecast.issued_at),
        forecast.interval_minutes,
        forecast.series.map((s) => s.mm_per_hour),
        forecast.source === 'knmi',
        now,
        clock,
      )
    : null;
  // The types of the steps still ahead, aligned with summary.values.
  const types = forecast && summary ? forecast.series.slice(forecast.series.length - summary.values.length).map((s) => s.type) : [];

  return (
    <div class="page">
      <header class="top">
        <PlacePicker place={place} onPick={pick} />
        <button class="link" onClick={() => signOut().then(onSignedOut)}>
          Uitloggen
        </button>
      </header>

      <main class="grid">
        <div class="column">
          <section class="card verdict">
            {rainError ? (
              <h1 class="headline">{rainError}</h1>
            ) : summary ? (
              <>
                <h1 class={`headline ${summary.isRain ? 'wet' : ''}`}>{summary.headline}</h1>
                <p class="detail">{summary.detail}</p>
                <RainGraph
                  startMs={summary.startMs}
                  values={summary.values}
                  types={types}
                  stepMinutes={forecast!.interval_minutes}
                />
                <p class="attribution">
                  {forecast!.attribution}
                  {forecast!.stale && ` · laatst bijgewerkt ${clock(Date.parse(forecast!.issued_at))}`}
                </p>
              </>
            ) : (
              <h1 class="headline muted">Laden…</h1>
            )}
          </section>
          {sky && <WeatherView weather={sky} />}
        </div>
        <div class="column">
          <RadarMap lat={place.lat} lon={place.lon} />
        </div>
      </main>
    </div>
  );
}
