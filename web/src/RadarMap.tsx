import * as maplibregl from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
// MapLibre's worker as a bundled module chunk: Vite can't follow MapLibre's own worker URL.
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
import { useEffect, useRef, useState } from 'preact/hooks';
import { type RadarResponse, radar } from './api';
import { clock } from './format';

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
    map.current = m;
    marker.current = new maplibregl.Marker({ color: '#1f6feb' }).setLngLat([lon, lat]).addTo(m);
    return () => m.remove();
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
      <div class="map" ref={container} />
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
    </section>
  );
}
