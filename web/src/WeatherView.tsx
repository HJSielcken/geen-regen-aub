import { beaufort, temperature, weatherCondition, weatherText, windDirection } from 'bridge';
import type { Weather } from './api';
import { clock, weekday } from './format';

const ICONS: Record<string, string> = {
  CLEAR: '☀️',
  MAINLY_CLEAR: '🌤️',
  PARTLY_CLOUDY: '⛅',
  OVERCAST: '☁️',
  FOG: '🌫️',
  DRIZZLE: '🌦️',
  FREEZING_DRIZZLE: '🌧️',
  LIGHT_RAIN: '🌦️',
  RAIN: '🌧️',
  HEAVY_RAIN: '🌧️',
  FREEZING_RAIN: '🧊',
  LIGHT_SNOW: '🌨️',
  SNOW: '🌨️',
  HEAVY_SNOW: '❄️',
  SNOW_GRAINS: '🌨️',
  RAIN_SHOWERS: '🌦️',
  HEAVY_RAIN_SHOWERS: '⛈️',
  SNOW_SHOWERS: '🌨️',
  THUNDERSTORM: '⛈️',
  THUNDERSTORM_HAIL: '⛈️',
};

function icon(code: number, isDay: boolean): string {
  const condition = weatherCondition(code);
  if (!isDay && (condition === 'CLEAR' || condition === 'MAINLY_CLEAR')) return '🌙';
  return ICONS[condition] ?? '🌡️';
}

/** Weather now, the next hours and the coming days (Open-Meteo), worded by the shared Kotlin. */
export function WeatherView({ weather }: { weather: Weather }) {
  const c = weather.current;
  const now = Date.now() / 1000;
  const first = Math.max(0, weather.hourly.time.findIndex((t) => t + 3600 > now));
  const hours = weather.hourly.time.slice(first, first + 12).map((t, k) => first + k);

  return (
    <>
      <section class="card now">
        <div class="now-main">
          <span class="now-icon" aria-hidden="true">
            {icon(c.weather_code, c.is_day === 1)}
          </span>
          <span class="now-temp">{temperature(c.temperature_2m)}</span>
          <div>
            <div class="now-text">{weatherText(c.weather_code, c.is_day === 1)}</div>
            <div class="muted">Voelt als {temperature(c.apparent_temperature)}</div>
          </div>
        </div>
        <div class="muted">
          Wind {windDirection(c.wind_direction_10m)} {beaufort(c.wind_speed_10m)} · {Math.round(c.wind_speed_10m)} km/u
        </div>
      </section>

      <section class="card">
        <h2>Komende uren</h2>
        <div class="hours">
          {hours.map((i) => (
            <div class="hour">
              <span class="muted">{clock(weather.hourly.time[i] * 1000)}</span>
              <span aria-label={weatherText(weather.hourly.weather_code[i], weather.hourly.is_day[i] === 1)}>
                {icon(weather.hourly.weather_code[i], weather.hourly.is_day[i] === 1)}
              </span>
              <strong>{temperature(weather.hourly.temperature_2m[i])}</strong>
              <span class="rain-chance">{weather.hourly.precipitation_probability[i] ?? 0}%</span>
            </div>
          ))}
        </div>
      </section>

      <section class="card">
        <h2>Komende dagen</h2>
        <ul class="days">
          {weather.daily.time.map((t, i) => (
            <li>
              <span class="day-name">{i === 0 ? 'Vandaag' : weekday(t * 1000)}</span>
              <span aria-hidden="true">{icon(weather.daily.weather_code[i], true)}</span>
              <span class="muted day-text">{weatherText(weather.daily.weather_code[i], true)}</span>
              <span class="rain-chance">
                {weather.daily.precipitation_sum[i] >= 0.1 ? `${weather.daily.precipitation_sum[i].toFixed(1)} mm` : ''}
              </span>
              <span class="day-temp">
                <strong>{temperature(weather.daily.temperature_2m_max[i])}</strong>{' '}
                <span class="muted">{temperature(weather.daily.temperature_2m_min[i])}</span>
              </span>
            </li>
          ))}
        </ul>
        <p class="attribution">Weerdata: Open-Meteo.com, CC BY 4.0</p>
      </section>
    </>
  );
}
