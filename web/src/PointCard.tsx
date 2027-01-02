import { beaufort, rainSummary, temperature, weatherText, windDirection } from 'bridge';
import { useEffect, useState } from 'preact/hooks';
import { OutsideNl, type Place, type RainResponse, type Weather, rain, townAt, weather } from './api';
import { clock, dateKey } from './format';
import { Glyph, WeatherIcon } from './icons';
import { RainGraph } from './RainGraph';
import { WindCard } from './WindCard';
import type { WindHour } from './wind';

/** "52,13° N 5,43° O", as the app's MapPoint.coordinates. */
export function coordinates(lat: number, lon: number): string {
  const f = (v: number) => Math.abs(v).toFixed(2).replace('.', ',');
  return `${f(lat)}° ${lat >= 0 ? 'N' : 'Z'} ${f(lon)}° ${lon >= 0 ? 'O' : 'W'}`;
}

interface Props {
  lat: number;
  lon: number;
  /** On the wind map: the wind here hour by hour, on the map's timeline; it shows instead of the rain. */
  wind: WindHour[] | null;
  windIndex: number;
  onWindHour: (i: number | null) => void;
  onClose: () => void;
  /** Show this point's full forecast on the page. */
  onUse: (place: Place) => void;
}

/**
 * Any point held on the full map, as the app's PointCard: its town, then its rain (or, on the wind
 * map, its wind) and the weather there, each shown as it comes in, and a button for its full forecast.
 * The web page keeps one place, so there is no "Bewaar plek" as in the app.
 */
export function PointCard({ lat, lon, wind, windIndex, onWindHour, onClose, onUse }: Props) {
  const [name, setName] = useState<string | null | undefined>(undefined);
  const [forecast, setForecast] = useState<RainResponse | null>(null);
  const [rainError, setRainError] = useState<string | null>(null);
  const [sky, setSky] = useState<Weather | null>(null);

  useEffect(() => {
    let cancelled = false;
    setName(undefined);
    setForecast(null);
    setRainError(null);
    setSky(null);
    townAt(lat, lon).then(
      (n) => !cancelled && setName(n),
      () => !cancelled && setName(null),
    );
    rain(lat, lon).then(
      (r) => !cancelled && setForecast(r),
      (e) =>
        !cancelled &&
        setRainError(
          e instanceof OutsideNl ? 'Deze plek ligt buiten het bereik van de Nederlandse radar.' : 'De regen is hier nu niet op te halen.',
        ),
    );
    weather(lat, lon).then(
      (w) => !cancelled && setSky(w),
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, [lat, lon]);

  const where = coordinates(lat, lon);
  return (
    <div class="point-card" role="dialog" aria-label="Deze plek">
      <div class="point-head">
        <div>
          <h2>{name ?? (name === undefined ? '…' : where)}</h2>
          {name && <p class="muted small">{where}</p>}
        </div>
        <button class="icon-button" onClick={onClose} aria-label="Sluiten" title="Sluiten">
          <Glyph name="ic_close" />
        </button>
      </div>
      {wind && wind.length > 0 ? (
        <WindCard hours={wind} selected={windIndex} onSelect={onWindHour} />
      ) : (
        <PointRain forecast={forecast} error={rainError} />
      )}
      {/* When the radar says rain, a chance of rain beside it would only argue. */}
      {sky && <PointWeather weather={sky} showChance={!forecast?.series.some((s) => s.mm_per_hour >= 0.1)} />}
      <div class="point-foot">
        <button class="point-use" onClick={() => onUse({ name: name ?? where, lat, lon })}>
          Volledige verwachting
        </button>
      </div>
    </div>
  );
}

function PointRain({ forecast, error }: { forecast: RainResponse | null; error: string | null }) {
  if (error) return <p class="point-line">{error}</p>;
  if (!forecast) {
    return (
      <p class="point-line">
        <span class="spinner small" aria-hidden="true" /> Regen ophalen…
      </p>
    );
  }
  const now = Date.now();
  const summary = rainSummary(
    Date.parse(forecast.issued_at),
    forecast.interval_minutes,
    forecast.series.map((s) => s.mm_per_hour),
    forecast.series.map((s) => s.type ?? null),
    forecast.source === 'knmi',
    now,
    clock,
  );
  const types = forecast.series.slice(forecast.series.length - summary.values.length).map((s) => s.type);
  return (
    <>
      <div aria-live="polite">
        <h3 class={`point-headline ${summary.isRain ? 'wet' : ''}`}>{summary.headline}</h3>
        <p class="muted small">{summary.detail}</p>
      </div>
      <RainGraph startMs={summary.startMs} values={summary.values} types={types} stepMinutes={forecast.interval_minutes} height={72} legendMark />
    </>
  );
}

/** Icon, temperature and sky, today's max and min, wind and the chance of rain, as the app's point card. */
function PointWeather({ weather: w, showChance }: { weather: Weather; showChance: boolean }) {
  const now = Date.now();
  const isDay = w.current.is_day === 1;
  const today = w.daily.time.findIndex((t) => dateKey(t * 1000) === dateKey(now));
  const hourIndex = w.hourly.time.findIndex((t) => t * 1000 >= Math.floor(now / 3600_000) * 3600_000);
  const chance = hourIndex >= 0 ? w.hourly.precipitation_probability[hourIndex] : null;
  const speed = w.current.wind_speed_10m;
  const dir = w.current.wind_direction_10m;
  return (
    <div class="point-weather">
      <WeatherIcon code={w.current.weather_code} isDay={isDay} size={48} />
      <div class="grow">
        <div class="point-temp">
          {temperature(w.current.temperature_2m)} {weatherText(w.current.weather_code, isDay)}
        </div>
        {today >= 0 && (
          <div class="muted small">
            max {temperature(w.daily.temperature_2m_max[today])} · min {temperature(w.daily.temperature_2m_min[today])}
          </div>
        )}
      </div>
      <div class="point-side muted small">
        {speed != null && <div>Wind {dir != null ? `${windDirection(dir)} ` : ''}{beaufort(speed)} Bft</div>}
        {showChance && chance != null && <div>{chance}% kans op neerslag</div>}
      </div>
    </div>
  );
}
