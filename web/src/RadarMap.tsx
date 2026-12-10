import * as maplibregl from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
// MapLibre's worker as a bundled module chunk: Vite can't follow MapLibre's own worker URL.
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
import { useEffect, useRef, useState } from 'preact/hooks';
import { type RadarResponse, type WindResponse, radar, wind } from './api';
import { clock, weekday } from './format';
import { windScaleMax } from 'bridge';
import { WindField, WindParticles, windCss, windPicture } from './wind';

// OpenFreeMap's worldwide vector style (OpenStreetMap data), as in the app (BaseMap.kt).
const STYLE = 'https://tiles.openfreemap.org/styles/liberty';
const FRAME_MS = 600;

maplibregl.setWorkerUrl(workerUrl);

interface Props {
  lat: number;
  lon: number;
}

/** The radar map: KNMI's frames from the relay over OpenFreeMap, played like the app does. */
export function RadarMap({ lat, lon }: Props) {
  const container = useRef<HTMLDivElement>(null);
  const map = useRef<maplibregl.Map | null>(null);
  const marker = useRef<maplibregl.Marker | null>(null);
  const [data, setData] = useState<RadarResponse | null>(null);
  const [index, setIndex] = useState(0);
  const [playing, setPlaying] = useState(true);
  const [loaded, setLoaded] = useState(false);
  const [failed, setFailed] = useState(false);
  // Rain or wind, as the app's Regen / Wind switch.
  const [layer, setLayer] = useState<'rain' | 'wind'>('rain');
  const [windData, setWindData] = useState<WindResponse | null>(null);
  const [windFailed, setWindFailed] = useState(false);
  const [windIndex, setWindIndex] = useState(0);
  const streaks = useRef<HTMLCanvasElement>(null);
  const particles = useRef<WindParticles | null>(null);

  useEffect(() => {
    const m = new maplibregl.Map({
      container: container.current!,
      style: STYLE,
      center: [lon, lat],
      zoom: 7.5,
      attributionControl: { compact: true },
      // Page scrolling wins: on a phone the map pans with two fingers, on a computer it zooms with Ctrl + scroll.
      cooperativeGestures: true,
      locale: {
        'CooperativeGesturesHandler.WindowsHelpText': 'Gebruik Ctrl + scrollen om in te zoomen op de kaart',
        'CooperativeGesturesHandler.MacHelpText': 'Gebruik ⌘ + scrollen om in te zoomen op de kaart',
        'CooperativeGesturesHandler.MobileHelpText': 'Gebruik twee vingers om de kaart te verschuiven',
      },
    });
    m.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');
    m.on('load', () => setLoaded(true));
    particles.current = new WindParticles(streaks.current!, (lng, lat) => m.project([lng, lat]));
    m.on('move', () => particles.current?.clear());
    m.on('resize', () => particles.current?.clear());
    map.current = m;
    marker.current = new maplibregl.Marker({ color: '#1f6feb' }).setLngLat([lon, lat]).addTo(m);
    return () => {
      particles.current?.stop();
      m.remove();
    };
  }, []);

  useEffect(() => {
    marker.current?.setLngLat([lon, lat]);
    map.current?.easeTo({ center: [lon, lat] });
  }, [lat, lon]);

  useEffect(() => {
    let cancelled = false;
    const load = () =>
      radar().then(
        (r) => {
          if (cancelled) return;
          setData(r);
          setFailed(false);
          // Start at "now": the newest observed frame.
          const now = r.frames.findLastIndex((f) => f.kind === 'observed');
          setIndex(Math.max(0, now));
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

  useEffect(() => {
    const m = map.current;
    if (!m || !loaded || !data) return;
    const frame = data.frames[index];
    if (!frame) return;
    const url = new URL(frame.url, location.href).href;
    const b = data.bounds;
    const coordinates: [[number, number], [number, number], [number, number], [number, number]] = [
      [b.west, b.north],
      [b.east, b.north],
      [b.east, b.south],
      [b.west, b.south],
    ];
    const source = m.getSource('radar') as maplibregl.ImageSource | undefined;
    if (source) {
      source.updateImage({ url, coordinates });
    } else {
      m.addSource('radar', { type: 'image', url, coordinates });
      m.addLayer({
        id: 'radar',
        type: 'raster',
        source: 'radar',
        paint: { 'raster-opacity': 0.85, 'raster-resampling': 'linear', 'raster-fade-duration': 0 },
      });
    }
  }, [index, data, loaded]);

  // The wind grid, loaded the first time the wind map is picked and every 10 minutes while it shows.
  useEffect(() => {
    if (layer !== 'wind') return;
    let cancelled = false;
    const load = () =>
      wind().then(
        (w) => {
          if (cancelled) return;
          setWindData(w);
          setWindFailed(false);
          // Start at the current hour.
          const now = w.frames.findLastIndex((f) => Date.parse(f.time) <= Date.now());
          setWindIndex((i) => (windData ? i : Math.max(0, now)));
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

  const windFrame = windData?.frames[Math.min(windIndex, windData.frames.length - 1)];
  const windField = windData && windFrame ? new WindField(windData.bounds, windData.nx, windData.ny, windFrame.u, windFrame.v) : null;

  // Show one layer: the radar frames or the wind colours with their streaks.
  useEffect(() => {
    const m = map.current;
    if (!m || !loaded) return;
    if (m.getLayer('radar')) m.setLayoutProperty('radar', 'visibility', layer === 'rain' ? 'visible' : 'none');
    if (layer !== 'wind' || !windField || !windData) {
      if (m.getLayer('wind')) m.setLayoutProperty('wind', 'visibility', 'none');
      particles.current?.setField(null);
      return;
    }
    const b = windData.bounds;
    const coordinates: [[number, number], [number, number], [number, number], [number, number]] = [
      [b.west, b.north],
      [b.east, b.north],
      [b.east, b.south],
      [b.west, b.south],
    ];
    const url = windPicture(windField);
    const source = m.getSource('wind') as maplibregl.ImageSource | undefined;
    if (source) {
      source.updateImage({ url, coordinates });
      m.setLayoutProperty('wind', 'visibility', 'visible');
    } else {
      m.addSource('wind', { type: 'image', url, coordinates });
      m.addLayer({
        id: 'wind',
        type: 'raster',
        source: 'wind',
        paint: { 'raster-opacity': 0.7, 'raster-resampling': 'linear', 'raster-fade-duration': 0 },
      });
    }
    particles.current?.setField(windField);
  }, [layer, loaded, windData, windIndex]);

  const frame = data?.frames[index];
  const issued = data ? Date.parse(data.issued_at) : 0;
  const label = frame
    ? (() => {
        const minutes = Math.round((Date.parse(frame.time) - issued) / 60_000);
        if (frame.kind === 'observed') return minutes === 0 ? 'Nu' : `${-minutes} min geleden`;
        return `Over ${minutes} min`;
      })()
    : '';

  return (
    <section class="card map-card">
      <div class="map-wrap">
        <div class="map" ref={container} />
        <canvas class="wind-streaks" ref={streaks} hidden={layer !== 'wind'} aria-hidden="true" />
        <div class="layer-switch" role="radiogroup" aria-label="Kaartlaag">
          {(['rain', 'wind'] as const).map((l) => (
            <button role="radio" aria-checked={layer === l} class={layer === l ? 'on' : ''} onClick={() => setLayer(l)}>
              {l === 'rain' ? 'Regen' : 'Wind'}
            </button>
          ))}
        </div>
      </div>
      {layer === 'wind' ? (
        <WindControls data={windData} failed={windFailed} index={windIndex} onIndex={setWindIndex} />
      ) : (
      <>
      <div class="map-controls">
        <button class="round" onClick={() => setPlaying(!playing)} aria-label={playing ? 'Pauzeren' : 'Afspelen'}>
          {playing ? '❚❚' : '▶'}
        </button>
        <input
          type="range"
          min={0}
          max={Math.max(0, (data?.frames.length ?? 1) - 1)}
          value={index}
          aria-label="Tijdstip op de radar"
          onInput={(e) => {
            setPlaying(false);
            setIndex(Number((e.target as HTMLInputElement).value));
          }}
        />
        <span class="map-time">
          {failed ? 'Radar niet beschikbaar' : frame ? `${clock(Date.parse(frame.time))} · ${label}` : 'Laden…'}
        </span>
      </div>
      {data && <p class="attribution">{data.attribution}</p>}
      </>
      )}
    </section>
  );
}

const LEGEND_KMH = [0, 25, 50, 75, 100];

/** The hour slider and the speed legend under the wind map, as the app's WindControls. */
function WindControls(props: { data: WindResponse | null; failed: boolean; index: number; onIndex: (i: number) => void }) {
  const { data, failed, index, onIndex } = props;
  if (!data) return <p class="map-message muted">{failed ? 'De wind is nu niet te laden.' : 'Wind laden…'}</p>;
  const i = Math.min(index, data.frames.length - 1);
  const time = Date.parse(data.frames[i].time);
  const label = Math.abs(time - Date.now()) < 30 * 60_000 ? 'Nu' : `${weekday(time)} ${clock(time)}`;
  const maxKmh = windScaleMax() * 3.6;
  const stops = Array.from({ length: 13 }, (_, k) => `${windCss(((k / 12) * maxKmh) / 3.6)} ${((k / 12) * 100).toFixed(1)}%`);
  return (
    <>
      <div class="map-controls">
        <input
          type="range"
          min={0}
          max={data.frames.length - 1}
          value={i}
          aria-label="Tijdstip van de windkaart"
          onInput={(e) => onIndex(Number((e.target as HTMLInputElement).value))}
        />
        <span class="map-time">{label}</span>
      </div>
      <div class="wind-legend">
        <div class="wind-bar" style={{ background: `linear-gradient(to right, ${stops.join(', ')})` }} />
        <div class="wind-labels">
          {LEGEND_KMH.map((kmh) => (
            <span style={{ left: `${Math.min(100, (kmh / maxKmh) * 100)}%` }}>
              {kmh === LEGEND_KMH[LEGEND_KMH.length - 1] ? `${kmh} km/u` : kmh}
            </span>
          ))}
        </div>
      </div>
      <p class="attribution">{data.attribution.replace('Weather data', 'Winddata')}</p>
    </>
  );
}
