import { rainSummary } from 'bridge';
import { useEffect, useRef, useState } from 'preact/hooks';
import {
  type AirQuality,
  OutsideNl,
  type Place,
  type RainResponse,
  SignedOut,
  type Weather,
  airQuality,
  rain,
  signOut,
  signedIn,
  weather,
} from './api';
import { clock } from './format';
import { Glyph } from './icons';
import { LegendMark } from './Legend';
import { Login } from './Login';
import { PlacePicker } from './PlacePicker';
import { RadarFullMap, RadarPreview } from './RadarMap';
import { RainGraph } from './RainGraph';
import { WeatherFooter, WeatherView } from './WeatherView';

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

/** The app's home screen, top to bottom: header, verdict, the 2-hour graph, the radar, the weather. */
function Home({ onSignedOut }: { onSignedOut: () => void }) {
  const [place, setPlace] = useState<Place>(savedPlace);
  const [forecast, setForecast] = useState<RainResponse | null>(null);
  const [rainError, setRainError] = useState<string | null>(null);
  const [sky, setSky] = useState<Weather | null>(null);
  const [air, setAir] = useState<AirQuality | null>(null);
  const [weatherFailed, setWeatherFailed] = useState(false);
  const [fetchedAt, setFetchedAt] = useState(0);
  const [now, setNow] = useState(Date.now());
  // The full map is a step in the browser's history, so the back button (or gesture) closes it
  // instead of leaving the page.
  const [mapOpen, setMapOpen] = useState(() => history.state?.map === true);
  useEffect(() => {
    const onPop = () => setMapOpen(history.state?.map === true);
    window.addEventListener('popstate', onPop);
    return () => window.removeEventListener('popstate', onPop);
  }, []);
  const openMap = () => {
    if (history.state?.map !== true) history.pushState({ map: true }, '');
    setMapOpen(true);
  };
  const closeMap = () => {
    if (history.state?.map === true) history.back();
    else setMapOpen(false);
  };
  // The moment picked on the graph (the radar card shows the same moment) and the colour legend.
  const [selectedIndex, setSelectedIndex] = useState<number | null>(null);
  const [legendOpen, setLegendOpen] = useState(false);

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
          setFetchedAt(Date.now());
          setRainError(null);
        },
        (error) => {
          if (cancelled) return;
          if (error instanceof SignedOut) onSignedOut();
          else if (error instanceof OutsideNl) setRainError('De regenradar werkt alleen in Nederland.');
          else setRainError('De regenverwachting is nu niet op te halen.');
        },
      );
      weather(place.lat, place.lon).then(
        (w) => {
          if (cancelled) return;
          setSky(w);
          setWeatherFailed(false);
        },
        () => !cancelled && setWeatherFailed(true),
      );
      airQuality(place.lat, place.lon).then((a) => !cancelled && setAir(a), () => {});
    };
    setForecast(null);
    setSelectedIndex(null);
    setSky(null);
    setAir(null);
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
  const graph =
    summary && forecast
      ? { startMs: summary.startMs, values: summary.values, types, stepMinutes: forecast.interval_minutes }
      : null;
  const age = Math.floor((now - fetchedAt) / 60_000);
  const updated = age >= 30 ? `Bijgewerkt ${age} min geleden` : `Bijgewerkt ${clock(fetchedAt)}`;

  return (
    <div class="page">
      <header class="top">
        <span class="title">Geen regen aub</span>
        <PlacePicker place={place} onPick={pick} />
        <button class="icon-button" onClick={openMap} aria-label="Radarkaart" title="Radarkaart">
          <Glyph name="ic_map" />
        </button>
        <SettingsMenu onSignOut={() => signOut().then(onSignedOut)} />
      </header>

      {rainError ? (
        <section class="verdict">
          <h1 class="headline">{rainError}</h1>
        </section>
      ) : summary && graph ? (
        <>
          <section class="verdict" aria-live="polite">
            <h1 class={`headline ${summary.isRain ? 'wet' : ''}`}>{summary.headline}</h1>
            <p class="detail">{summary.detail}</p>
          </section>
          {forecast!.stale && <p class="notice">De radar loopt achter: dit is de laatst bekende verwachting.</p>}
          <section class="card graph-card">
            <div class="graph-head">
              <h2>
                Komende 2 uur
                <LegendMark onClick={() => setLegendOpen(!legendOpen)} />
              </h2>
              <span class="muted small">{updated}</span>
            </div>
            <RainGraph
              {...graph}
              selected={selectedIndex}
              onSelect={setSelectedIndex}
              legendOpen={legendOpen}
              onLegendOpen={setLegendOpen}
            />
          </section>
        </>
      ) : (
        <p class="loading-line">
          <span class="spinner" aria-hidden="true" /> Regenradar ophalen…
        </p>
      )}

      <RadarPreview
        lat={place.lat}
        lon={place.lon}
        onOpen={openMap}
        selectedTime={graph && selectedIndex !== null ? graph.startMs + selectedIndex * graph.stepMinutes * 60_000 : null}
      />

      {sky && <WeatherView weather={sky} air={air} now={now} />}
      {weatherFailed && !sky && (
        <section class="card error">Het weerbericht kan nu niet worden opgehaald. Het wordt zo opnieuw geprobeerd.</section>
      )}
      {sky && <WeatherFooter weather={sky} />}

      {mapOpen && (
        <RadarFullMap lat={place.lat} lon={place.lon} graph={graph} onClose={closeMap} onPick={pick} />
      )}
    </div>
  );
}

/**
 * Where the data, maps and icons come from, as the app's settings list them (SettingsScreen.kt). Their
 * licences ask for credit, so it is all here, in one place, rather than under each card; the full map
 * keeps MapLibre's own (i) as well.
 */
const SOURCES = [
  'Radardata: KNMI, CC BY 4.0',
  'Weer- en winddata: Open-Meteo.com, CC BY 4.0',
  'Luchtkwaliteit: Copernicus CAMS via Open-Meteo.com',
  'Kaart: OpenFreeMap © OpenMapTiles, data © OpenStreetMap',
  'Reservekaart en plaatsen: Kadaster / PDOK',
];

/** The app's settings button: the sources, and signing out. */
function SettingsMenu({ onSignOut }: { onSignOut: () => void }) {
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const close = (e: PointerEvent) => !box.current?.contains(e.target as Node) && setOpen(false);
    document.addEventListener('pointerdown', close);
    return () => document.removeEventListener('pointerdown', close);
  }, [open]);
  return (
    <div class="menu" ref={box}>
      <button class="icon-button" onClick={() => setOpen(!open)} aria-label="Instellingen" aria-expanded={open} title="Instellingen">
        <Glyph name="ic_settings" />
      </button>
      {open && (
        <div class="menu-card" role="menu">
          <section class="menu-sources" aria-label="Over en bronnen">
            <h2>Over en bronnen</h2>
            {SOURCES.map((line) => (
              <p>{line}</p>
            ))}
            <a href="/meteocons-license.txt" target="_blank" rel="noopener">
              Iconen: Meteocons door Bas Milius (MIT-licentie)
            </a>
          </section>
          <button role="menuitem" onClick={onSignOut}>
            Uitloggen
          </button>
        </div>
      )}
    </div>
  );
}
