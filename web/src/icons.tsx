import { weatherCondition } from 'bridge';

// The app's icons, made from its vector drawables by scripts/vector2svg.py: Meteocons by Bas Milius
// (MIT) for the weather, Material Symbols (Apache 2.0) for the rest.
const weather = import.meta.glob<string>('./icons/wx_*.svg', { eager: true, query: '?url', import: 'default' });
const symbols = import.meta.glob<string>('./icons/ic_*.svg', { eager: true, query: '?raw', import: 'default' });

/** The app's WeatherCondition.icon(isDay), by the condition's name. */
function iconName(condition: string, isDay: boolean): string {
  const dayNight = (day: string, night: string) => (isDay ? day : night);
  switch (condition) {
    case 'CLEAR':
      return dayNight('clear_day', 'clear_night');
    case 'MAINLY_CLEAR':
    case 'PARTLY_CLOUDY':
      return dayNight('partly_cloudy_day', 'partly_cloudy_night');
    case 'OVERCAST':
      return 'overcast';
    case 'FOG':
      return 'fog';
    case 'DRIZZLE':
      return 'drizzle';
    case 'LIGHT_RAIN':
    case 'RAIN':
    case 'HEAVY_RAIN':
    case 'HEAVY_RAIN_SHOWERS':
      return 'rain';
    case 'FREEZING_DRIZZLE':
    case 'FREEZING_RAIN':
      return 'sleet';
    case 'LIGHT_SNOW':
    case 'SNOW':
    case 'HEAVY_SNOW':
    case 'SNOW_GRAINS':
      return 'snow';
    case 'RAIN_SHOWERS':
      return dayNight('partly_cloudy_day_rain', 'partly_cloudy_night_rain');
    case 'SNOW_SHOWERS':
      return dayNight('partly_cloudy_day_snow', 'partly_cloudy_night_snow');
    case 'THUNDERSTORM':
      return dayNight('thunderstorms_day_rain', 'thunderstorms_night_rain');
    case 'THUNDERSTORM_HAIL':
      return 'thunderstorms_rain';
    default:
      return 'cloudy';
  }
}

/** The weather picture for an Open-Meteo (WMO) code. */
export function WeatherIcon({ code, isDay = true, size, label }: { code: number; isDay?: boolean; size: number; label?: string }) {
  const url = weather[`./icons/wx_${iconName(weatherCondition(code), isDay)}.svg`];
  return <img src={url} width={size} height={size} alt={label ?? ''} class="wx" draggable={false} />;
}

/** One of the app's line icons, in the text's colour. */
export function Glyph({ name, size = 24, class: className }: { name: string; size?: number; class?: string }) {
  return (
    <span
      class={`glyph ${className ?? ''}`}
      style={{ width: `${size}px`, height: `${size}px` }}
      aria-hidden="true"
      // Our own files from the repository, not user input.
      dangerouslySetInnerHTML={{ __html: symbols[`./icons/${name}.svg`] ?? '' }}
    />
  );
}
