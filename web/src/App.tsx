import { HourlyWeather, homeAnswer } from 'bridge';
import { useEffect, useState } from 'preact/hooks';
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
import { useEscape } from './escape';
import { clock } from './format';
import { Glyph } from './icons';
import { LegendMark } from './Legend';
import { Login } from './Login';
import { OutlookGraph } from './OutlookGraph';
import { PlacePicker } from './PlacePicker';
import { rememberPlace } from './recent';
import { RadarFullMap, RadarPreview } from './RadarMap';
import { RainGraph } from './RainGraph';
import { RideCard } from './RideCard';
import { WeatherFooter, WeatherView } from './WeatherView';

const PLACE_KEY = 'geenregen.place';
const UTRECHT: Place = { name: 'Utrecht', lat: 52.09, lon: 5.12 };
const REFRESH_MS = 5 * 60_000;
/** The last forecast stays on the page under this. */
const OFFLINE = 'De regenverwachting is nu niet op te halen.';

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

/** The app's home screen, top to bottom: header, verdict, the 2-hour graph, the dry ride, the radar, the weather. */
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
    rememberPlace(place);
    rememberPlace(p);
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
          else setRainError(OFFLINE);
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
    setRainError(null);
    setSelectedIndex(null);
    setSky(null);
    setAir(null);
    load();
    const timer = setInterval(load, REFRESH_MS);
    window.addEventListener('online', load);
    return () => {
      cancelled = true;
      clearInterval(timer);
      window.removeEventListener('online', load);
    };
  }, [place.lat, place.lon]);

  // The verdict ("Regen over 25 min") counts down with the clock.
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 30_000);
    return () => clearInterval(timer);
  }, []);

  const answer = forecast
    ? homeAnswer(
        Date.parse(forecast.issued_at),
        forecast.interval_minutes,
        forecast.series.map((s) => s.mm_per_hour),
        forecast.series.map((s) => s.type ?? null),
        forecast.source === 'knmi',
        now,
        sky && hourlyWeather(sky),
        clock,
        (ms) => new Date(ms).getHours(),
      )
    : null;
  // The types of the steps still ahead, aligned with answer.values.
  const types = forecast && answer ? forecast.series.slice(forecast.series.length - answer.values.length).map((s) => s.type) : [];
  const graph =
    answer && forecast && answer.values.length > 0
      ? { startMs: answer.startMs, values: answer.values, types, stepMinutes: forecast.interval_minutes }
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

      {rainError && !(forecast && rainError === OFFLINE) ? (
        <section class="verdict">
          <h1 class="headline">{rainError}</h1>
        </section>
      ) : answer ? (
        <>
          <section class="verdict" aria-live="polite">
            <h1 class={`headline ${answer.isRain ? 'wet' : ''}`}>{answer.headline}</h1>
            <p class="detail">{answer.detail}</p>
            {answer.advice && (
              <Advice
                text={answer.advice}
                spoken={answer.adviceSpoken ?? answer.advice}
                dry={answer.adviceIsDry}
                roomy={answer.isAllDry}
                step={answer.adviceStep ?? null}
                selected={selectedIndex}
                onSelect={(i) => {
                  setLegendOpen(false);
                  setSelectedIndex(i);
                }}
              />
            )}
          </section>
          {rainError && <p class="notice">{OFFLINE} Dit is de laatst opgehaalde.</p>}
          {forecast!.stale && <p class="notice">De radar loopt achter: dit is de laatst bekende verwachting.</p>}
          {graph && (
            <section class="card graph-card">
              <div class="graph-head">
                <h2>
                  {answer.outlook ? 'Komende 12 uur' : 'Komende 2 uur'}
                  <LegendMark onClick={() => setLegendOpen(!legendOpen)} />
                </h2>
                <span class="muted small">{updated}</span>
              </div>
              {answer.outlook ? (
                <div class="fade-in" key="outlook">
                  <OutlookGraph
                    bars={answer.outlook}
                    dryHours={answer.dryHours}
                    summary={answer.advice ?? ''}
                    legendOpen={legendOpen}
                    onLegendOpen={setLegendOpen}
                  />
                </div>
              ) : (
                <RainGraph
                  key="rain"
                  {...graph}
                  gaps={answer.gaps}
                  selected={selectedIndex}
                  onSelect={setSelectedIndex}
                  legendOpen={legendOpen}
                  onLegendOpen={setLegendOpen}
                />
              )}
            </section>
          )}
        </>
      ) : (
        // As high as the answer that comes, so nothing jumps.
        <>
          <section class="verdict verdict-loading" />
          <section class="card graph-card graph-loading">
            <p class="loading-line">
              <span class="spinner" aria-hidden="true" /> Regenradar ophalen…
            </p>
          </section>
        </>
      )}

      {forecast && <RideCard from={place} now={now} coarse={forecast.source !== 'knmi'} />}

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

/** The weather forecast as the shared Kotlin reads it, for the advice. */
const hourlyWeather = ({ hourly: h, current, fetchedAt }: Weather) =>
  new HourlyWeather(
    fetchedAt,
    h.time,
    h.precipitation_probability,
    h.precipitation,
    h.weather_code,
    h.temperature_2m,
    h.wind_speed_10m,
    h.is_day,
    current.temperature_2m,
    current.apparent_temperature,
  );

interface AdviceProps {
  text: string;
  spoken: string;
  dry: boolean;
  /** Keeps room for two lines: the sentence changes when the weather comes in. */
  roomy: boolean;
  /** The step of the 2-hour graph it is about, or null when there is nothing to point at. */
  step: number | null;
  selected: number | null;
  onSelect: (index: number | null) => void;
}

/** When to go: the dry gap in one sentence, as the app's AdviceBlock. A tap shows the gap on the graph and the radar. */
function Advice({ text, spoken, dry, roomy, step, selected, onSelect }: AdviceProps) {
  const look = `advice ${dry ? 'dry' : ''} ${roomy ? 'roomy' : ''}`;
  const words = (
    <>
      <span aria-hidden="true">{text}</span>
      <span class="sr-only">{spoken}</span>
    </>
  );
  if (step === null) return <p class={look}>{words}</p>;
  const pressed = selected === step;
  return (
    <button class={look} aria-pressed={pressed} title="Toon in de grafiek" onClick={() => onSelect(pressed ? null : step)}>
      {words}
      <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
        <path d="M10 1v5M10 14v5" stroke-linecap="round" />
        <circle cx="10" cy="10" r="3.5" />
      </svg>
    </button>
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
  useEscape(() => setOpen(false), open);
  return (
    <div class="menu">
      {open && <div class="backdrop" onClick={() => setOpen(false)} />}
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
