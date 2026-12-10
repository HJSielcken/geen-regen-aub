import * as maplibregl from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
// MapLibre's worker as a bundled module chunk: Vite can't follow MapLibre's own worker URL.
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
import { windScaleMax } from 'bridge';
import { useEffect, useRef, useState } from 'preact/hooks';
import { type PrecipType, type RadarResponse, type WindResponse, radar, wind } from './api';
import { clock, weekday } from './format';
import { Glyph } from './icons';
import { RainGraph } from './RainGraph';
import { WindField, WindParticles, windCss, windPicture } from './wind';

// OpenFreeMap's worldwide vector style (OpenStreetMap data), as in the app (BaseMap.kt).
const STYLE = 'https://tiles.openfreemap.org/styles/liberty';
const FRAME_MS = 600;
const ATTRIBUTION = 'Radardata: KNMI, CC BY 4.0 · Kaart: OpenFreeMap © OpenMapTiles, data © OpenStreetMap';
const WIND_ATTRIBUTION = 'Winddata: Open-Meteo.com, CC BY 4.0 · Kaart: OpenFreeMap © OpenMapTiles, data © OpenStreetMap';

maplibregl.setWorkerUrl(workerUrl);

type Corners = [[number, number], [number, number], [number, number], [number, number]];
const corners = (b: RadarResponse['bounds']): Corners => [
  [b.west, b.north],
  [b.east, b.north],
  [b.east, b.south],
  [b.west, b.south],
];

/** The relay's radar frames, refreshed every 5 minutes, played in a loop until paused. */
function useRadarFrames() {
  const [data, setData] = useState<RadarResponse | null>(null);
  const [index, setIndex] = useState(0);
  const [playing, setPlaying] = useState(true);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let cancelled = false;
    const load = () =>
      radar().then(
        (r) => {
          if (cancelled) return;
          setData(r);
          setFailed(false);
          setIndex(Math.max(0, r.frames.findLastIndex((f) => f.kind === 'observed')));
          // Warm the browser cache so playing doesn't stutter.
          for (const f of r.frames) new Image().src = f.url;
        },
        () => !cancelled && setFailed(true),
      );
    load();
    const timer = setInterval(load, 5 * 60_000);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, []);

  useEffect(() => {
    if (!playing || !data) return;
    const timer = setInterval(() => setIndex((i) => (i + 1) % data.frames.length), FRAME_MS);
    return () => clearInterval(timer);
  }, [playing, data]);

  return { data, index, setIndex, playing, setPlaying, failed };
}

/** A MapLibre map on [container], with the place's dot as the app draws it. */
function useMap(container: { current: HTMLDivElement | null }, lat: number, lon: number, interactive: boolean, zoom: number) {
  const map = useRef<maplibregl.Map | null>(null);
  const dot = useRef<maplibregl.Marker | null>(null);
  const [loaded, setLoaded] = useState(false);
  useEffect(() => {
    const m = new maplibregl.Map({
      container: container.current!,
      style: STYLE,
      center: [lon, lat],
      zoom,
      interactive,
      attributionControl: interactive ? { compact: true } : false,
    });
    m.on('load', () => setLoaded(true));
    const element = document.createElement('div');
    element.className = 'place-dot';
    dot.current = new maplibregl.Marker({ element }).setLngLat([lon, lat]).addTo(m);
    map.current = m;
    return () => m.remove();
  }, []);
  useEffect(() => {
    dot.current?.setLngLat([lon, lat]);
    map.current?.jumpTo({ center: [lon, lat] });
  }, [lat, lon]);
  return { map, loaded };
}

/** Shows [url] as the image layer [id] over the map, made the first time. */
function showImage(m: maplibregl.Map, id: string, url: string, coordinates: Corners, opacity: number) {
  const source = m.getSource(id) as maplibregl.ImageSource | undefined;
  if (source) {
    source.updateImage({ url, coordinates });
    m.setLayoutProperty(id, 'visibility', 'visible');
  } else {
    m.addSource(id, { type: 'image', url, coordinates });
    m.addLayer({
      id,
      type: 'raster',
      source: id,
      paint: { 'raster-opacity': opacity, 'raster-resampling': 'linear', 'raster-fade-duration': 0 },
    });
  }
}

/** "Nu", "Gemeten, 10 min geleden" or "Verwachting, over 25 min", as the app's frameLabel. */
function frameLabel(data: RadarResponse, index: number): string {
  const frame = data.frames[index];
  const minutes = Math.round((Date.parse(frame.time) - Date.parse(data.issued_at)) / 60_000);
  if (frame.kind === 'observed') return minutes === 0 ? 'Nu' : `Gemeten, ${-minutes} min geleden`;
  return `Verwachting, over ${minutes} min`;
}

interface PlaceProps {
  lat: number;
  lon: number;
}

/** The small looping radar map on the home page, as the app's RadarPreview. Tap it to open the full map. */
export function RadarPreview({
  lat,
  lon,
  onOpen,
  selectedTime,
}: PlaceProps & { onOpen: () => void; /** A moment picked on the graph: hold there. */ selectedTime?: number | null }) {
  const container = useRef<HTMLDivElement>(null);
  const { map, loaded } = useMap(container, lat, lon, false, 7);
  const { data, index, setIndex, setPlaying, failed } = useRadarFrames();

  // While a moment is picked on the rain graph, show that frame; let go and the loop carries on.
  useEffect(() => {
    if (selectedTime == null || !data) {
      setPlaying(true);
      return;
    }
    let best = 0;
    data.frames.forEach((f, k) => {
      if (Math.abs(Date.parse(f.time) - selectedTime) < Math.abs(Date.parse(data.frames[best].time) - selectedTime)) best = k;
    });
    setPlaying(false);
    setIndex(best);
  }, [selectedTime, data]);

  useEffect(() => {
    const m = map.current;
    if (!m || !loaded || !data?.frames[index]) return;
    showImage(m, 'radar', new URL(data.frames[index].url, location.href).href, corners(data.bounds), 0.85);
  }, [index, data, loaded]);

  const frame = data?.frames[index];
  return (
    <section class="card map-preview">
      <div class="map" ref={container} />
      <button class="map-open" onClick={onOpen} aria-label="Open de radarkaart" />
      <div class="map-chip">
        {data && frame ? (
          <>
            <strong>{clock(Date.parse(frame.time))}</strong>
            <span>{frameLabel(data, index)}</span>
          </>
        ) : (
          <strong>{failed ? 'Radar niet beschikbaar' : 'Radar'}</strong>
        )}
      </div>
    </section>
  );
}

interface FullProps extends PlaceProps {
  /** The 2-hour graph's data, so its marker follows the map. */
  graph: { startMs: number; values: number[]; types: (PrecipType | null | undefined)[]; stepMinutes: number } | null;
  onClose: () => void;
}

/** The full-screen radar map, as the app's RadarMapScreen: back, Regen / Wind, and the graph or the wind's hours below. */
export function RadarFullMap({ lat, lon, graph, onClose }: FullProps) {
  const container = useRef<HTMLDivElement>(null);
  const streaks = useRef<HTMLCanvasElement>(null);
  const particles = useRef<WindParticles | null>(null);
  const { map, loaded } = useMap(container, lat, lon, true, 8);
  const radarFrames = useRadarFrames();
  const { data, index, setIndex, setPlaying, failed } = radarFrames;
  const [layer, setLayer] = useState<'rain' | 'wind'>('rain');
  const [windData, setWindData] = useState<WindResponse | null>(null);
  const [windFailed, setWindFailed] = useState(false);
  const [windIndex, setWindIndex] = useState(0);

  useEffect(() => {
    const m = map.current!;
    particles.current = new WindParticles(streaks.current!, (lng, la) => m.project([lng, la]));
    m.on('move', () => particles.current?.clear());
    m.on('resize', () => particles.current?.clear());
    const close = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    document.addEventListener('keydown', close);
    document.body.classList.add('locked');
    return () => {
      particles.current?.stop();
      document.removeEventListener('keydown', close);
      document.body.classList.remove('locked');
    };
  }, []);

  useEffect(() => {
    const m = map.current;
    if (!m || !loaded || !data?.frames[index]) return;
    showImage(m, 'radar', new URL(data.frames[index].url, location.href).href, corners(data.bounds), 0.85);
    m.setLayoutProperty('radar', 'visibility', layer === 'rain' ? 'visible' : 'none');
  }, [index, data, loaded, layer]);

  // The wind grid, loaded the first time the wind map is picked and every 10 minutes while it shows.
  useEffect(() => {
    if (layer !== 'wind') return;
    let cancelled = false;
    const load = () =>
      wind().then(
        (w) => {
          if (cancelled) return;
          setWindData((old) => {
            if (!old) setWindIndex(Math.max(0, w.frames.findLastIndex((f) => Date.parse(f.time) <= Date.now())));
            return w;
          });
          setWindFailed(false);
        },
        () => !cancelled && setWindFailed(true),
      );
    load();
    const timer = setInterval(load, 10 * 60_000);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [layer]);

  useEffect(() => {
    const m = map.current;
    if (!m || !loaded) return;
    const frame = windData?.frames[Math.min(windIndex, windData.frames.length - 1)];
    if (layer !== 'wind' || !windData || !frame) {
      if (m.getLayer('wind')) m.setLayoutProperty('wind', 'visibility', 'none');
      particles.current?.setField(null);
      return;
    }
    const field = new WindField(windData.bounds, windData.nx, windData.ny, frame.u, frame.v);
    showImage(m, 'wind', windPicture(field), corners(windData.bounds), 0.7);
    particles.current?.setField(field);
  }, [layer, loaded, windData, windIndex]);

  // The graph's marker sits on the map's frame while it is a forecast within the two hours.
  const frame = data?.frames[index];
  let graphIndex: number | null = null;
  if (graph && frame) {
    const offset = (Date.parse(frame.time) - graph.startMs) / (graph.stepMinutes * 60_000);
    const i = Math.round(offset);
    if (offset >= -0.5 && i < graph.values.length) graphIndex = i;
  }
  const selectGraph = (i: number | null) => {
    if (i === null || !graph || !data) {
      setPlaying(true);
      return;
    }
    setPlaying(false);
    const time = graph.startMs + i * graph.stepMinutes * 60_000;
    let best = 0;
    data.frames.forEach((f, k) => {
      if (Math.abs(Date.parse(f.time) - time) < Math.abs(Date.parse(data.frames[best].time) - time)) best = k;
    });
    setIndex(best);
  };

  return (
    <div class="full-map" role="dialog" aria-label="Radarkaart">
      <div class="map" ref={container} />
      <canvas class="wind-streaks" ref={streaks} hidden={layer !== 'wind'} aria-hidden="true" />
      <button class="map-back" onClick={onClose} aria-label="Terug">
        <Glyph name="ic_back" />
      </button>
      <div class="layer-switch" role="radiogroup" aria-label="Kaartlaag">
        {(['rain', 'wind'] as const).map((l) => (
          <button
            role="radio"
            aria-checked={layer === l}
            class={layer === l ? 'on' : ''}
            onClick={() => setLayer(l)}
            aria-label={l === 'rain' ? 'Regen' : 'Wind'}
            title={l === 'rain' ? 'Regen' : 'Wind'}
          >
            <Glyph name={l === 'rain' ? 'ic_layer_rain' : 'ic_layer_wind'} size={16} />
          </button>
        ))}
      </div>
      <div class="map-sheet">
        {layer === 'wind' ? (
          <WindControls data={windData} failed={windFailed} index={windIndex} onIndex={setWindIndex} />
        ) : (
          <>
            {failed ? (
              <p class="map-message">De radarbeelden zijn nu niet te laden.</p>
            ) : !data ? (
              <p class="map-message">Radarbeelden laden…</p>
            ) : graph ? (
              <RainGraph {...graph} height={96} legendMark selected={graphIndex} onSelect={selectGraph} />
            ) : null}
            <p class="attribution">{ATTRIBUTION}</p>
          </>
        )}
      </div>
    </div>
  );
}

const LEGEND_KMH = [0, 25, 50, 75, 100];

/** The hour slider and the speed legend under the wind map, as the app's WindControls. */
function WindControls(props: { data: WindResponse | null; failed: boolean; index: number; onIndex: (i: number) => void }) {
  const { data, failed, index, onIndex } = props;
  if (!data) {
    return (
      <>
        <p class="map-message">{failed ? 'De wind is nu niet te laden.' : 'Wind laden…'}</p>
        <p class="attribution">{WIND_ATTRIBUTION}</p>
      </>
    );
  }
  const i = Math.min(index, data.frames.length - 1);
  const time = Date.parse(data.frames[i].time);
  const label = Math.abs(time - Date.now()) < 30 * 60_000 ? 'Nu' : `${weekday(time)} ${clock(time)}`;
  const maxKmh = windScaleMax() * 3.6;
  const stops = Array.from({ length: 13 }, (_, k) => `${windCss(((k / 12) * maxKmh) / 3.6)} ${((k / 12) * 100).toFixed(1)}%`);
  return (
    <>
      <div class="wind-hour">{label}</div>
      {data.frames.length > 1 && (
        <input
          type="range"
          class="slider"
          min={0}
          max={data.frames.length - 1}
          value={i}
          aria-label="Tijdstip van de windkaart"
          onInput={(e) => onIndex(Number((e.target as HTMLInputElement).value))}
        />
      )}
      <div class="wind-bar" style={{ background: `linear-gradient(to right, ${stops.join(', ')})` }} />
      <div class="wind-labels">
        {LEGEND_KMH.map((kmh) => (
          <span style={{ left: `${Math.min(100, (kmh / maxKmh) * 100)}%` }}>
            {kmh === LEGEND_KMH[LEGEND_KMH.length - 1] ? `${kmh} km/u` : kmh}
          </span>
        ))}
      </div>
      <p class="attribution">{WIND_ATTRIBUTION}</p>
    </>
  );
}
