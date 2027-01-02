import * as maplibregl from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
// MapLibre's worker as a bundled module chunk: Vite can't follow MapLibre's own worker URL.
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
import { Timeline, mapBounds, mapLabel } from 'bridge';
import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { type Place, type PrecipType, type RadarResponse, type WindResponse, radar, wind } from './api';
import { clock } from './format';
import { Glyph } from './icons';
import { PointCard } from './PointCard';
import { RainGraph } from './RainGraph';
import { WindCard } from './WindCard';
import { WindField, WindParticles, windPicture, windTimeline } from './wind';

// OpenFreeMap's worldwide vector style (OpenStreetMap data), as in the app (BaseMap.kt).
const STYLE = 'https://tiles.openfreemap.org/styles/liberty';

maplibregl.setWorkerUrl(workerUrl);

type Corners = [[number, number], [number, number], [number, number], [number, number]];
const corners = (b: RadarResponse['bounds']): Corners => [
  [b.west, b.north],
  [b.east, b.north],
  [b.east, b.south],
  [b.west, b.south],
];

/** The relay's radar frames, refreshed every 5 minutes. */
function useRadarFrames() {
  const [data, setData] = useState<RadarResponse | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let cancelled = false;
    const load = () =>
      radar().then(
        (r) => {
          if (cancelled) return;
          setData(r);
          setFailed(false);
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

  return { data, failed };
}

/**
 * The map's timeline for rain or wind: the app's own MapTimeline (through the bridge), so both play
 * by themselves from now, hold while a graph is pressed and play on when let go, exactly as in the app.
 * A new [frames] list starts it afresh at [start]. It only moves while [active].
 */
function useTimeline(mode: 'rain' | 'wind', frames: unknown[] | undefined, start: number, active = true) {
  const timeline = useRef<Timeline | null>(null);
  const [index, setIndex] = useState(start);
  useEffect(() => {
    timeline.current = frames ? new Timeline(mode, frames.length, start, true) : null;
    setIndex(timeline.current?.index ?? 0);
  }, [frames]);
  useEffect(() => {
    if (!active) return;
    const timer = setInterval(() => {
      const t = timeline.current;
      if (t && t.tick(Date.now())) setIndex(t.index);
    }, 50);
    return () => clearInterval(timer);
  }, [active]);
  /** Holds frame [i] (a finger on the graph), or lets go with null and plays on. */
  const hold = (i: number | null) => {
    const t = timeline.current;
    if (!t) return;
    if (i === null) t.release();
    else t.hold(i);
    setIndex(t.index);
  };
  return { index, hold };
}

/** The radar frame closest to [time] (ms). */
function frameAt(data: RadarResponse, time: number): number {
  let best = 0;
  data.frames.forEach((f, k) => {
    if (Math.abs(Date.parse(f.time) - time) < Math.abs(Date.parse(data.frames[best].time) - time)) best = k;
  });
  return best;
}

const nowFrame = (data: RadarResponse | null) => (data ? Math.max(0, data.frames.findLastIndex((f) => f.kind === 'observed')) : 0);

/** "Den Haag" and "Nederland", as in the app (BaseMap.kt): the style itself prefers English names. */
function dutchNames(m: maplibregl.Map) {
  for (const { id, type } of m.getStyle().layers) {
    if (type !== 'symbol' || !(id.startsWith('label_') || id.startsWith('water'))) continue;
    m.setLayoutProperty(id, 'text-field', ['coalesce', ['get', 'name:nl'], ['get', 'name:latin'], ['get', 'name']]);
  }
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
      // The full map stays within the wind data's frame (MapArea): no zooming out past it, no panning off it.
      ...(interactive ? { maxBounds: mapBounds() as unknown as [number, number, number, number], renderWorldCopies: false } : {}),
      attributionControl: false,
    });
    if (interactive) {
      // The map's credits as a small "i" under the layer switch, folded until tapped (as in the app),
      // so they no longer cover the card at the bottom.
      m.addControl(new maplibregl.AttributionControl({ compact: true }), 'top-right');
      m.once('idle', () => {
        const credits = m.getContainer().querySelector('.maplibregl-ctrl-attrib');
        credits?.classList.remove('maplibregl-compact-show');
        credits?.removeAttribute('open');
      });
    }
    m.on('load', () => {
      dutchNames(m);
      setLoaded(true);
    });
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

/** "Nu", "Gemeten, 10 min geleden" or "Verwachting, over 25 min", counted from now. */
const frameLabel = ({ time, kind }: RadarResponse['frames'][number]) => mapLabel(Date.parse(time), kind === 'observed', Date.now());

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
  const { data, failed } = useRadarFrames();
  const { index, hold } = useTimeline('rain', data?.frames, nowFrame(data));

  // While a moment is picked on the rain graph, show that frame; let go and the loop carries on.
  useEffect(() => {
    if (!data) return;
    hold(selectedTime == null ? null : frameAt(data, selectedTime));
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
            <span>{frameLabel(frame)}</span>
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
  /** A held point's "Volledige verwachting": show that place on the page. */
  onPick: (place: Place) => void;
}

/** The full-screen radar map, as the app's RadarMapScreen: back, Regen / Wind, and the graph or the wind's hours below. */
export function RadarFullMap({ lat, lon, graph, onClose, onPick }: FullProps) {
  const container = useRef<HTMLDivElement>(null);
  const streaks = useRef<HTMLCanvasElement>(null);
  const backButton = useRef<HTMLButtonElement>(null);
  const particles = useRef<WindParticles | null>(null);
  const { map, loaded } = useMap(container, lat, lon, true, 8);
  const { data, failed } = useRadarFrames();
  const [layer, setLayer] = useState<'rain' | 'wind'>('rain');
  const [windData, setWindData] = useState<WindResponse | null>(null);
  const [windFailed, setWindFailed] = useState(false);
  // Rain and wind share one kind of timeline; only the one on show moves.
  const rain = useTimeline('rain', data?.frames, nowFrame(data), layer === 'rain');
  const index = rain.index;
  const windStart = windData ? Math.max(0, windData.frames.findLastIndex((f) => Date.parse(f.time) <= Date.now())) : 0;
  const windLine = useTimeline('wind', windData?.frames, windStart, layer === 'wind');
  const windIndex = windLine.index;
  const windPictures = useRef(new Map<string, string>());
  // A point held on the map (long press, or right-click), with its marker; Escape or the cross closes it.
  const [point, setPoint] = useState<{ lat: number; lon: number } | null>(null);
  const pointDot = useRef<maplibregl.Marker | null>(null);
  // Your own place has gone off the screen: offer the way back.
  const [away, setAway] = useState(false);
  const pointRef = useRef(point);
  pointRef.current = point;
  useEffect(() => {
    const m = map.current;
    if (!m) return;
    if (!point) {
      pointDot.current?.remove();
      pointDot.current = null;
      return;
    }
    if (!pointDot.current) {
      const element = document.createElement('div');
      element.className = 'point-dot';
      pointDot.current = new maplibregl.Marker({ element }).setLngLat([point.lon, point.lat]).addTo(m);
    } else {
      pointDot.current.setLngLat([point.lon, point.lat]);
    }
  }, [point]);
  // On the wind map the point shows its wind, on the same timeline as the map.
  const pointWind = useMemo(
    () => (point && layer === 'wind' && windData ? windTimeline(windData, point.lat, point.lon) : null),
    [point, layer, windData],
  );

  useEffect(() => {
    const m = map.current!;
    particles.current = new WindParticles(streaks.current!, (lng, la) => m.project([lng, la]));
    m.on('move', () => particles.current?.clear());
    m.on('resize', () => particles.current?.clear());
    m.on('moveend', () => setAway(!m.getBounds().contains([lon, lat])));
    const hold = (e: maplibregl.MapMouseEvent | maplibregl.MapTouchEvent) => setPoint({ lat: e.lngLat.lat, lon: e.lngLat.lng });
    m.on('contextmenu', (e) => {
      e.preventDefault();
      hold(e);
    });
    // A finger held still for half a second, as the app's long press.
    let pressTimer: ReturnType<typeof setTimeout> | null = null;
    const cancelPress = () => {
      if (pressTimer) clearTimeout(pressTimer);
      pressTimer = null;
    };
    m.on('touchstart', (e) => {
      cancelPress();
      if (e.originalEvent.touches.length === 1) pressTimer = setTimeout(() => hold(e), 500);
    });
    m.on('touchend', cancelPress);
    m.on('touchcancel', cancelPress);
    m.on('movestart', cancelPress);
    // The same with a mouse.
    m.on('mousedown', (e) => {
      cancelPress();
      if (e.originalEvent.button === 0) pressTimer = setTimeout(() => hold(e), 500);
    });
    m.on('mousemove', (e) => {
      if (Math.abs(e.originalEvent.movementX) + Math.abs(e.originalEvent.movementY) > 2) cancelPress();
    });
    m.on('mouseup', cancelPress);
    m.on('mouseout', cancelPress);
    const close = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return;
      if (pointRef.current) setPoint(null);
      else onClose();
    };
    document.addEventListener('keydown', close);
    document.body.classList.add('locked');
    // The keyboard goes along to the map, and back to where it was.
    const before = document.activeElement as HTMLElement | null;
    backButton.current?.focus({ preventScroll: true });
    return () => {
      before?.focus({ preventScroll: true });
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
          setWindData(w);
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
    // One picture per hour, made once, so playing the hours stays smooth.
    const key = `${windData.frames[0].time}/${windIndex}`;
    let picture = windPictures.current.get(key);
    if (!picture) {
      picture = windPicture(field);
      windPictures.current.set(key, picture);
    }
    showImage(m, 'wind', picture, corners(windData.bounds), 0.7);
    particles.current?.setField(field);
  }, [layer, loaded, windData, windIndex]);

  // The wind at the place, from the map's own grid (De Bilt outside it), for the timeline card.
  const windHours = useMemo(() => {
    if (!windData) return [];
    const here = windTimeline(windData, lat, lon);
    return here.length ? here : windTimeline(windData, 52.1, 5.18);
  }, [windData, lat, lon]);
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
      rain.hold(null);
      return;
    }
    rain.hold(frameAt(data, graph.startMs + i * graph.stepMinutes * 60_000));
  };

  return (
    <div class="full-map" role="dialog" aria-label="Radarkaart">
      <div class="map" ref={container} />
      <canvas class="wind-streaks" ref={streaks} hidden={layer !== 'wind'} aria-hidden="true" />
      <button class="map-back" ref={backButton} onClick={onClose} aria-label="Terug">
        <Glyph name="ic_back" />
      </button>
      {away && (
        <button
          class="map-home"
          onClick={() => map.current?.easeTo({ center: [lon, lat] })}
          aria-label="Terug naar je plek"
          title="Terug naar je plek"
        >
          <Glyph name="ic_place" />
        </button>
      )}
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
        {point ? (
          <PointCard
            lat={point.lat}
            lon={point.lon}
            wind={pointWind}
            windIndex={windIndex}
            onWindHour={windLine.hold}
            onClose={() => setPoint(null)}
            onUse={(place) => {
              onPick(place);
              onClose();
            }}
          />
        ) : layer === 'wind' ? (
          windData ? (
            <WindCard hours={windHours} selected={windIndex} onSelect={windLine.hold} />
          ) : (
            <p class="map-message">{windFailed ? 'De wind is nu niet te laden.' : 'Wind laden…'}</p>
          )
        ) : failed ? (
          <p class="map-message">De radarbeelden zijn nu niet te laden.</p>
        ) : !data ? (
          <p class="map-message">Radarbeelden laden…</p>
        ) : graph ? (
          // Before now the graph has nothing to mark, so the time stands there alone.
          <RainGraph
            {...graph}
            height={96}
            legendMark
            idle={frame ? `${clock(Date.parse(frame.time))} · ${frameLabel(frame)}` : undefined}
            selected={graphIndex}
            onSelect={selectGraph}
          />
        ) : null}
      </div>
    </div>
  );
}
