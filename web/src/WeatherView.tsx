import {
  airLevel,
  airScaleEnds,
  beaufort,
  moonAt,
  temperature,
  temperatureColor,
  weatherText,
  windDirection,
  windDirectionName,
} from 'bridge';
import type { ComponentChildren } from 'preact';
import { useEffect, useRef, useState } from 'preact/hooks';
import type { AirQuality, Weather } from './api';
import { clock, dateKey, dayLabel, duration, hex, hour, kmh, mm } from './format';
import { Glyph, WeatherIcon } from './icons';

/*
 * The weather sections under the rain, as the app's WeatherSections: now, the next 24 hours, the
 * coming days (each opens to its hours), air quality, sun, moon and wind, then the sources.
 */

const H = 3600_000;

/** "ZW 4", or just "4" without a direction (WeatherFormat.wind). */
function windShort(speed: number | null | undefined, degrees: number | null | undefined): string | null {
  if (speed == null) return null;
  return degrees == null ? `${beaufort(speed)}` : `${windDirection(degrees)} ${beaufort(speed)}`;
}

const percent = (value: number) => `${value}%`;

interface Props {
  weather: Weather;
  air: AirQuality | null;
  now: number;
}

export function WeatherView({ weather, air, now }: Props) {
  return (
    <>
      <CurrentBlock weather={weather} now={now} />
      <HoursCard weather={weather} now={now} />
      <DaysCard weather={weather} now={now} />
      {air && <AirQualityCard air={air} now={now} />}
      <SunCard weather={weather} now={now} />
      <MoonCard now={now} />
      <WindCard weather={weather} />
    </>
  );
}

/** Index of today's day in the daily lists, or -1. */
const todayIndex = (weather: Weather, now: number) => weather.daily.time.findIndex((t) => dateKey(t * 1000) === dateKey(now));

/** The hourly indices from the hour that holds [now], [count] of them. */
function hoursFrom(weather: Weather, now: number, count: number): number[] {
  const thisHour = Math.floor(now / H) * H;
  const first = weather.hourly.time.findIndex((t) => t * 1000 >= thisHour);
  if (first < 0) return [];
  return weather.hourly.time.slice(first, first + count).map((_, k) => first + k);
}

interface FactProps {
  icon: string;
  label: string;
  value: string;
  /** The label as shown, in a word; without it the icon has to say it. */
  word?: string;
  size?: number;
}

function Fact({ icon, label, value, word, size = 18 }: FactProps) {
  return (
    <span class="fact" aria-label={`${label}: ${value}`}>
      <Glyph name={icon} size={size} />
      <span aria-hidden="true">
        {word && <span class="fact-word">{word} </span>}
        {value}
      </span>
    </span>
  );
}

function CurrentBlock({ weather, now }: { weather: Weather; now: number }) {
  const c = weather.current;
  const day = todayIndex(weather, now);
  const isDay = c.is_day === 1;
  const detail = [
    c.apparent_temperature != null ? `Voelt als ${temperature(c.apparent_temperature)}` : null,
    day >= 0 ? `max ${temperature(weather.daily.temperature_2m_max[day])} · min ${temperature(weather.daily.temperature_2m_min[day])}` : null,
  ].filter(Boolean);
  const uv = day >= 0 ? weather.daily.uv_index_max[day] : null;
  return (
    <section class="now">
      <WeatherIcon code={c.weather_code} isDay={isDay} size={112} />
      <div>
        <div class="now-temp">{temperature(c.temperature_2m)}</div>
        <div class="now-text">{weatherText(c.weather_code, isDay)}</div>
        {detail.length > 0 && <div class="muted now-detail">{detail.join(' · ')}</div>}
        {(c.relative_humidity_2m != null || uv != null) && (
          <div class="now-facts muted">
            {c.relative_humidity_2m != null && (
              <Fact icon="ic_fact_humidity" label="Vochtigheid" word="Vocht" value={percent(c.relative_humidity_2m)} size={16} />
            )}
            {uv != null && <Fact icon="ic_fact_uv" label="UV-index" word="UV" value={uv.toFixed(0)} size={16} />}
          </div>
        )}
      </div>
    </section>
  );
}

function SectionCard({ title, children }: { title: string; children: ComponentChildren }) {
  return (
    <section class="card section">
      <h2>{title}</h2>
      {children}
    </section>
  );
}

/** "40%" in rain blue, or an empty line of the same height when rain is unlikely. */
function RainChance({ probability }: { probability: number | null | undefined }) {
  return <span class="rain-chance">{probability != null && probability >= 10 ? percent(probability) : ' '}</span>;
}

/** A sideways-scrolling row of hours: time, icon, temperature, chance of rain and wind. */
function HourStrip({ weather, hours, firstIsNow, openAt = 0 }: { weather: Weather; hours: number[]; firstIsNow: boolean; openAt?: number }) {
  const h = weather.hourly;
  const row = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const cell = row.current?.children[openAt] as HTMLElement | undefined;
    if (cell && openAt > 0) row.current!.scrollLeft = cell.offsetLeft - (row.current!.children[0] as HTMLElement).offsetLeft;
  }, [openAt]);
  return (
    <div class="hours" ref={row}>
      {hours.map((i, k) => {
        const label = firstIsNow && k === 0 ? 'Nu' : hour(h.time[i] * 1000);
        const isDay = h.is_day[i] === 1;
        return (
          <div class="hour">
            <span class="muted small">{label}</span>
            <WeatherIcon code={h.weather_code[i]} isDay={isDay} size={40} label={weatherText(h.weather_code[i], isDay)} />
            <strong class="hour-temp">{temperature(h.temperature_2m[i])}</strong>
            <RainChance probability={h.precipitation_probability[i]} />
            <span class="muted tiny">{windShort(h.wind_speed_10m[i], h.wind_direction_10m[i]) ?? ''}</span>
          </div>
        );
      })}
    </div>
  );
}

function HoursCard({ weather, now }: { weather: Weather; now: number }) {
  const hours = hoursFrom(weather, now, 24);
  if (hours.length === 0) return null;
  return (
    <SectionCard title="Komende 24 uur">
      <HourStrip weather={weather} hours={hours} firstIsNow />
    </SectionCard>
  );
}

function DaysCard({ weather, now }: { weather: Weather; now: number }) {
  const [open, setOpen] = useState<string | null>(null);
  const d = weather.daily;
  const today = dateKey(now);
  const days = d.time.map((_, i) => i).filter((i) => dateKey(d.time[i] * 1000) >= today);
  if (days.length === 0) return null;
  const low = Math.min(...days.map((i) => d.temperature_2m_min[i]));
  const high = Math.max(...days.map((i) => d.temperature_2m_max[i]));
  return (
    <SectionCard title="Komende dagen">
      <ul class="days">
        {days.map((i) => {
          const key = dateKey(d.time[i] * 1000);
          const label = dayLabel(d.time[i] * 1000, now);
          const expanded = open === key;
          return (
            <li>
              <button class="day" aria-expanded={expanded} aria-label={`Details voor ${label}`} onClick={(e) => {
                  if (!expanded && open) keepInPlace(e.currentTarget);
                  setOpen(expanded ? null : key);
                }}>
                <span class="day-name">{label}</span>
                <WeatherIcon code={d.weather_code[i]} size={36} label={weatherText(d.weather_code[i], true)} />
                <span class="day-chance">
                  <RainChance probability={d.precipitation_probability_max[i]} />
                </span>
                <span class="day-min">{temperature(d.temperature_2m_min[i])}</span>
                <TemperatureBar min={d.temperature_2m_min[i]} max={d.temperature_2m_max[i]} low={low} high={high} />
                <span class="day-max">{temperature(d.temperature_2m_max[i])}</span>
              </button>
              {/* Slides open and shut as the app's AnimatedVisibility: height and fade together. */}
              <div class={`day-more ${expanded ? 'open' : ''}`} inert={!expanded} aria-hidden={!expanded}>
                <div class="day-more-inner">
                  <DayDetail weather={weather} index={i} now={now} />
                </div>
              </div>
            </li>
          );
        })}
      </ul>
    </SectionCard>
  );
}

/** Opening a day shuts the one above it: scrolls along, so the tapped row stays under the finger. */
function keepInPlace(row: HTMLElement) {
  const top = row.getBoundingClientRect().top;
  const until = performance.now() + 400;
  const follow = () => {
    const moved = row.getBoundingClientRect().top - top;
    if (moved) window.scrollBy({ top: moved, behavior: 'instant' });
    if (performance.now() < until) requestAnimationFrame(follow);
  };
  requestAnimationFrame(follow);
}

/** The day's min–max span on a track that covers the whole week's range, cool to warm. */
function TemperatureBar({ min, max, low, high }: { min: number; max: number; low: number; high: number }) {
  const span = high - low > 0 ? high - low : 1;
  const start = Math.min(1, Math.max(0, (min - low) / span)) * 100;
  const end = Math.min(1, Math.max(0, (max - low) / span)) * 100;
  return (
    <span class="temp-track" aria-hidden="true">
      <i
        style={{
          left: `${start}%`,
          width: `max(${end - start}%, 6px)`,
          background: `linear-gradient(to right, ${hex(temperatureColor(min))}, ${hex(temperatureColor(max))})`,
        }}
      />
    </span>
  );
}

function DayDetail({ weather, index, now }: { weather: Weather; index: number; now: number }) {
  const d = weather.daily;
  const key = dateKey(d.time[index] * 1000);
  const hours = weather.hourly.time.map((_, i) => i).filter((i) => dateKey(weather.hourly.time[i] * 1000) === key);
  // The night is over when most people look: start at seven, or at this hour today. The rest is a swipe back.
  const from = key === dateKey(now) ? new Date(now).getHours() : 7;
  const openAt = Math.max(0, hours.findIndex((i) => new Date(weather.hourly.time[i] * 1000).getHours() >= from));
  const facts: FactProps[] = [];
  const wind = windShort(d.wind_speed_10m_max[index], d.wind_direction_10m_dominant[index]);
  if (wind) facts.push({ icon: 'ic_fact_wind', label: 'Wind', word: 'Wind', value: `${wind} Bft` });
  const gusts = d.wind_gusts_10m_max[index];
  if (gusts != null) facts.push({ icon: 'ic_fact_gust', label: 'Windstoten', word: 'Windstoten', value: kmh(gusts) });
  const rain = d.precipitation_sum[index];
  if (rain != null) facts.push({ icon: 'ic_fact_rain', label: 'Neerslag', word: 'Neerslag', value: mm(rain) });
  const chance = d.precipitation_probability_max[index];
  if (chance != null) facts.push({ icon: 'ic_fact_rain_chance', label: 'Kans op neerslag', word: 'Regenkans', value: percent(chance) });
  if (d.sunrise[index] && d.sunset[index]) {
    facts.push({ icon: 'ic_fact_sunrise', label: 'Zonsopkomst', word: 'Zon op', value: clock(d.sunrise[index] * 1000) });
    facts.push({ icon: 'ic_fact_sunset', label: 'Zonsondergang', word: 'Zon onder', value: clock(d.sunset[index] * 1000) });
  }
  const uv = d.uv_index_max[index];
  if (uv != null) facts.push({ icon: 'ic_fact_uv', label: 'UV-index', word: 'UV', value: uv.toFixed(0) });
  return (
    <div class="day-detail">
      {hours.length > 0 && <HourStrip weather={weather} hours={hours} firstIsNow={false} openAt={openAt} />}
      <div class="facts">
        {facts.map((f) => (
          <Fact {...f} />
        ))}
      </div>
    </div>
  );
}

/** European AQI now with its band and advice, the next 24 hours as bars, and the scale. */
function AirQualityCard({ air, now }: { air: AirQuality; now: number }) {
  const thisHour = Math.floor(now / H) * H;
  const hours = air.hourly.time
    .map((t, i) => ({ time: t * 1000, index: air.hourly.european_aqi[i] }))
    .filter((h): h is { time: number; index: number } => h.index != null && h.time >= thisHour)
    .slice(0, 24);
  const index = air.current?.european_aqi ?? hours[0]?.index;
  if (index == null) return null;
  const level = airLevel(index);
  const [good, worst] = airScaleEnds();
  const top = Math.max(50, ...hours.map((h) => h.index));
  const stops = [0, 20, 40, 60, 80, 100].map((v) => `${hex(airLevel(Math.max(v, 1)).rgb)} ${v}%`);
  return (
    <SectionCard title="Luchtkwaliteit">
      <div class="air">
        <div class="air-now">
          <span class="air-index">{index}</span>
          <div>
            <div class="air-level">
              <i style={{ background: hex(level.rgb) }} />
              {level.dutch}
            </div>
            <div class="muted">{level.advice}</div>
          </div>
        </div>
        {hours.length >= 2 && (
          <>
            <div class="air-bars" role="img" aria-label="Luchtkwaliteit komende 24 uur">
              {hours.map((h) => (
                <i style={{ height: `max(2px, ${(h.index / top) * 100}%)`, background: hex(airLevel(h.index).rgb) }} />
              ))}
            </div>
            <div class="axis3 muted tiny">
              <span>{clock(hours[0].time)}</span>
              <span>{clock(hours[Math.floor(hours.length / 2)].time)}</span>
              <span>{clock(hours[hours.length - 1].time)}</span>
            </div>
          </>
        )}
        <div class="air-scale" style={{ '--stops': stops.join(', ') }}>
          <i style={{ left: `${Math.min(100, Math.max(0, index))}%`, background: hex(level.rgb) }} />
        </div>
        <div class="axis2 muted tiny">
          <span>{good}</span>
          <span>{worst}</span>
        </div>
      </div>
    </SectionCard>
  );
}

const SUN = '#ffb74d';

/** Sunrise and sunset with the sun's path, the sun where it is now, and the day's length. */
function SunCard({ weather, now }: { weather: Weather; now: number }) {
  const d = weather.daily;
  const today = dateKey(now);
  const days = d.time.map((_, i) => i).filter((i) => dateKey(d.time[i] * 1000) >= today && d.sunrise[i] && d.sunset[i]);
  const todays = days.find((i) => dateKey(d.time[i] * 1000) === today);
  // After sunset, tomorrow's sun is the one that matters.
  const day =
    (todays !== undefined && now < d.sunset[todays] * 1000 ? todays : undefined) ??
    days.find((i) => dateKey(d.time[i] * 1000) > today) ??
    todays;
  if (day === undefined) return null;
  const sunrise = d.sunrise[day] * 1000;
  const sunset = d.sunset[day] * 1000;
  const isToday = dateKey(d.time[day] * 1000) === today;
  const progress = isToday && now >= sunrise ? (now - sunrise) / Math.max(1000, sunset - sunrise) : null;
  const status = !isToday
    ? `Morgen komt de zon op om ${clock(sunrise)}`
    : progress === null
      ? `De zon komt op over ${duration(sunrise - now)}`
      : `Nog ${duration(sunset - now)} daglicht`;

  // Drawn in a 300 × 110 box that stretches sideways, as the app's Canvas.
  const W = 300;
  const Ht = 110;
  const r = 7;
  const horizon = Ht - 4;
  const left = r * 2;
  const right = W - r * 2;
  const rx = (right - left) / 2;
  const ry = horizon - r * 2;
  const cx = left + rx;
  let sun = null;
  if (progress !== null) {
    const p = Math.min(1, Math.max(0, progress));
    const angle = Math.PI * (1 - p);
    const x = cx + rx * Math.cos(angle);
    const y = horizon - ry * Math.sin(angle);
    const arc = `M${left} ${horizon} A${rx} ${ry} 0 0 1 ${x} ${y}`;
    sun = (
      <>
        <path d={`${arc} L${x} ${horizon} Z`} fill={SUN} opacity="0.18" />
        <path d={arc} fill="none" stroke={SUN} stroke-width="2" stroke-linecap="round" vector-effect="non-scaling-stroke" />
        <ellipse cx={x} cy={y} rx={r * 1.7} ry={r * 1.7} fill={SUN} opacity="0.3" />
        <ellipse cx={x} cy={y} rx={r} ry={r} fill={SUN} />
      </>
    );
  }
  return (
    <SectionCard title="Zon">
      <div class="sun">
        <svg viewBox={`0 0 ${W} ${Ht}`} class="sun-path" role="img" aria-label={status}>
          <path
            d={`M${left} ${horizon} A${rx} ${ry} 0 0 1 ${right} ${horizon}`}
            fill="none"
            class="sun-arc"
            stroke-width="1.5"
            stroke-dasharray="4 4"
            vector-effect="non-scaling-stroke"
          />
          <line x1="0" x2={W} y1={horizon} y2={horizon} class="sun-horizon" vector-effect="non-scaling-stroke" />
          <circle cx={left} cy={horizon} r="3.5" fill={SUN} />
          <circle cx={right} cy={horizon} r="3.5" fill={SUN} />
          {sun}
        </svg>
        <div class="sun-times">
          <Fact icon="ic_fact_sunrise" label="Zonsopkomst" value={clock(sunrise)} />
          <span class="muted small">Daglengte {duration(sunset - sunrise)}</span>
          <Fact icon="ic_fact_sunset" label="Zonsondergang" value={clock(sunset)} />
        </div>
        <div class="muted small">{status}</div>
      </div>
    </SectionCard>
  );
}

/** The moon at [age] (0 new, 0.5 full), lit from the right while waxing, as seen from the north. */
function MoonDisc({ age }: { age: number }) {
  const r = 26;
  const phase = 2 * Math.PI * age;
  const lit = (1 - Math.cos(phase)) / 2;
  let light = null;
  if (lit > 0.99) light = <circle cx={r} cy={r} r={r} class="moonlight" />;
  else if (lit >= 0.01) {
    const rx = r * Math.abs(Math.cos(phase));
    // The right half, then back along the terminator: bulging out past full half, in before it.
    const sweep = lit < 0.5 ? 0 : 1;
    const d = `M${r} 0 A${r} ${r} 0 0 1 ${r} ${2 * r} A${rx} ${r} 0 0 ${sweep} ${r} 0 Z`;
    light = <path d={d} class="moonlight" transform={age < 0.5 ? undefined : `translate(${2 * r} 0) scale(-1 1)`} />;
  }
  return (
    <svg viewBox={`0 0 ${2 * r} ${2 * r}`} width="52" height="52" aria-hidden="true">
      <circle cx={r} cy={r} r={r} class="moon-dark" />
      {light}
    </svg>
  );
}

/** Tonight's moon, then the next new and full moon, whichever comes first. Worked out in the shared Kotlin. */
function MoonCard({ now }: { now: number }) {
  const moon = moonAt(now);
  const next = [
    { time: moon.nextNewMs, age: 0, name: moon.newName },
    { time: moon.nextFullMs, age: 0.5, name: moon.fullName },
  ].sort((a, b) => a.time - b.time);
  return (
    <SectionCard title="Maan">
      <div class="moons">
        <div class="moon">
          <MoonDisc age={moon.age} />
          <strong>Vandaag</strong>
          <span class="muted small">{moon.name}</span>
          <span class="muted small">{Math.round(moon.illumination * 100)}% verlicht</span>
        </div>
        {next.map((m) => (
          <div class="moon">
            <MoonDisc age={m.age} />
            <strong>{dayLabel(m.time, now)}</strong>
            <span class="muted small">{m.name}</span>
          </div>
        ))}
      </div>
    </SectionCard>
  );
}

/** Speed, direction and gusts now, with a compass arrow pointing where the wind blows to. */
function WindCard({ weather }: { weather: Weather }) {
  const c = weather.current;
  const speed = c.wind_speed_10m;
  if (speed == null) return null;
  const from = c.wind_direction_10m;
  return (
    <SectionCard title="Wind">
      <div class="wind">
        <div class="compass">
          <svg viewBox="0 0 80 80" class="compass-ring" aria-hidden="true">
            <circle cx="40" cy="40" r="39" fill="none" stroke-width="1.5" />
            {Array.from({ length: 8 }, (_, i) => {
              const a = ((i * 45 - 90) * Math.PI) / 180;
              return (
                <line x1={40 + 35 * Math.cos(a)} y1={40 + 35 * Math.sin(a)} x2={40 + 39 * Math.cos(a)} y2={40 + 39 * Math.sin(a)} />
              );
            })}
          </svg>
          {from != null && (
            // Drawn pointing up (north), turned to where the wind blows to.
            <svg viewBox="0 0 64 64" class="compass-arrow" style={{ transform: `rotate(${from + 180}deg)` }} aria-hidden="true">
              <path d="M32 0 L42.56 17.6 L35.84 14.08 L35.84 64 L28.16 64 L28.16 14.08 L21.44 17.6 Z" />
            </svg>
          )}
          <span class="n">N</span>
          <span class="o">O</span>
          <span class="z">Z</span>
          <span class="w">W</span>
        </div>
        <div>
          <div>
            <span class="wind-speed">{Math.round(speed)}</span>
            <span class="muted"> km/u</span>
          </div>
          <div class="wind-name">{[from != null ? windDirectionName(from) : null, `${beaufort(speed)} Bft`].filter(Boolean).join(' · ')}</div>
          {c.wind_gusts_10m != null && <div class="muted">Windstoten {kmh(c.wind_gusts_10m)}</div>}
        </div>
      </div>
    </SectionCard>
  );
}

/** When the weather was fetched, as the app's footer. The sources are in the settings menu. */
export function WeatherFooter({ weather }: { weather: Weather | null }) {
  if (!weather) return null;
  return (
    <footer class="sources">
      <span>Bijgewerkt {clock(weather.fetchedAt)}</span>
    </footer>
  );
}
