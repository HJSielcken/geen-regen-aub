import { windColor, windDirectionFrom } from 'bridge';
import type { WindResponse } from './api';

type Bounds = WindResponse['bounds'];

/** One hour of the relay's wind grid, sampled between its points (as WindField.sample in the app). */
export class WindField {
  private readonly latStep: number;
  private readonly lonStep: number;

  constructor(
    readonly bounds: Bounds,
    private readonly nx: number,
    private readonly ny: number,
    private readonly u: number[],
    private readonly v: number[],
  ) {
    this.latStep = (bounds.north - bounds.south) / (ny - 1);
    this.lonStep = (bounds.east - bounds.west) / (nx - 1);
  }

  /** [u, v] in m/s at a point, or null outside the grid. */
  sample(lat: number, lon: number): [number, number] | null {
    const b = this.bounds;
    if (lat > b.north || lat < b.south || lon < b.west || lon > b.east) return null;
    const fy = Math.min(Math.max((b.north - lat) / this.latStep, 0), this.ny - 1);
    const fx = Math.min(Math.max((lon - b.west) / this.lonStep, 0), this.nx - 1);
    const r0 = Math.min(Math.floor(fy), this.ny - 2);
    const c0 = Math.min(Math.floor(fx), this.nx - 2);
    const ty = fy - r0;
    const tx = fx - c0;
    const i00 = r0 * this.nx + c0;
    const lerp = (a: number, c: number, t: number) => a + (c - a) * t;
    const at = (g: number[]) =>
      lerp(lerp(g[i00], g[i00 + 1], tx), lerp(g[i00 + this.nx], g[i00 + this.nx + 1], tx), ty);
    return [at(this.u), at(this.v)];
  }
}

/** The wind at one place in one hour, for the timeline card (WindHour in the app). */
export interface WindHour {
  time: number;
  speedKmh: number;
  gustKmh: number | null;
  /** Where the wind comes from, degrees. */
  directionDegrees: number;
}

/** Hour by hour wind at a place from the map's own grid (WindForecast.timelineAt); empty outside it. */
export function windTimeline(data: WindResponse, lat: number, lon: number): WindHour[] {
  const hours: WindHour[] = [];
  for (const frame of data.frames) {
    const uv = new WindField(data.bounds, data.nx, data.ny, frame.u, frame.v).sample(lat, lon);
    if (!uv) continue;
    const g = frame.gust ? new WindField(data.bounds, data.nx, data.ny, frame.gust, frame.gust).sample(lat, lon) : null;
    hours.push({
      time: Date.parse(frame.time),
      speedKmh: Math.hypot(uv[0], uv[1]) * 3.6,
      gustKmh: g ? g[0] * 3.6 : null,
      directionDegrees: windDirectionFrom(uv[0], uv[1]),
    });
  }
  return hours;
}

const mercX = (lon: number) => (lon + 180) / 360;
export const mercY = (lat: number) => {
  const r = (Math.max(-85, Math.min(85, lat)) * Math.PI) / 180;
  return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2;
};
const latOf = (y: number) => (Math.atan(Math.sinh(Math.PI * (1 - 2 * y))) * 180) / Math.PI;

const hex = (rgb: number) => `#${rgb.toString(16).padStart(6, '0')}`;
export const windCss = (speed: number) => hex(windColor(speed));

/**
 * The hour's wind speed as a picture to stretch between the grid's bounds on the map. Rows are spaced
 * evenly in Web Mercator, as a map image is, so it lines up (WindColors.bitmap in the app).
 */
export function windPicture(field: WindField, size = 160): string {
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext('2d')!;
  const image = ctx.createImageData(size, size);
  const top = mercY(field.bounds.north);
  const bottom = mercY(field.bounds.south);
  const { west, east } = field.bounds;
  for (let row = 0; row < size; row++) {
    const lat = latOf(top + ((bottom - top) * (row + 0.5)) / size);
    for (let col = 0; col < size; col++) {
      const lon = west + ((east - west) * (col + 0.5)) / size;
      const uv = field.sample(lat, lon);
      const rgb = windColor(uv ? Math.hypot(uv[0], uv[1]) : 0);
      const o = (row * size + col) * 4;
      image.data[o] = (rgb >> 16) & 0xff;
      image.data[o + 1] = (rgb >> 8) & 0xff;
      image.data[o + 2] = rgb & 0xff;
      image.data[o + 3] = 255;
    }
  }
  ctx.putImageData(image, 0, 0);
  return canvas.toDataURL();
}

const SPEED = 0.09; // px per frame per m/s, as the app (SPEED_DP)
const AREA_PER_PARTICLE = 260;
const MAX_PARTICLES = 3000;
const MIN_AGE = 40;
const MAX_AGE = 110;

/**
 * Windy-style moving streaks over the map, as the app's WindParticleView: each particle drifts with the
 * wind at its spot and leaves a fading trail. The canvas takes no pointer events, so the map pans as usual.
 */
export class WindParticles {
  private readonly ctx: CanvasRenderingContext2D;
  private xs = new Float32Array(0);
  private ys = new Float32Array(0);
  private ages = new Int32Array(0);
  private frame = 0;
  private field: WindField | null = null;

  constructor(
    private readonly canvas: HTMLCanvasElement,
    private readonly project: (lng: number, lat: number) => { x: number; y: number },
  ) {
    this.ctx = canvas.getContext('2d')!;
  }

  /** The hour on show; while the timeline plays it changes under the streaks, which simply drift on. */
  setField(field: WindField | null) {
    if (!this.field && field) this.clear();
    this.field = field;
    if (field && !this.frame) this.frame = requestAnimationFrame(this.tick);
    if (!field) this.stop();
  }

  /** The map moved: old trails would sit in the wrong place. */
  clear() {
    const { width, height } = this.canvas.getBoundingClientRect();
    const dpr = Math.min(devicePixelRatio, 2);
    if (this.canvas.width !== Math.round(width * dpr) || this.canvas.height !== Math.round(height * dpr)) {
      this.canvas.width = Math.round(width * dpr);
      this.canvas.height = Math.round(height * dpr);
      const count = Math.min(MAX_PARTICLES, Math.round((width * height) / AREA_PER_PARTICLE));
      this.xs = new Float32Array(count);
      this.ys = new Float32Array(count);
      this.ages = new Int32Array(count);
      for (let i = 0; i < count; i++) this.respawn(i, width, height, true);
    }
    this.ctx.setTransform(1, 0, 0, 1, 0, 0);
    this.ctx.clearRect(0, 0, this.canvas.width, this.canvas.height);
  }

  stop() {
    cancelAnimationFrame(this.frame);
    this.frame = 0;
    this.ctx.setTransform(1, 0, 0, 1, 0, 0);
    this.ctx.clearRect(0, 0, this.canvas.width, this.canvas.height);
  }

  private respawn(i: number, w: number, h: number, randomAge: boolean) {
    this.xs[i] = Math.random() * w;
    this.ys[i] = Math.random() * h;
    this.ages[i] = randomAge ? 1 + Math.floor(Math.random() * MAX_AGE) : MIN_AGE + Math.floor(Math.random() * (MAX_AGE - MIN_AGE));
  }

  private tick = () => {
    const field = this.field;
    if (!field) return;
    if (document.hidden) {
      this.frame = requestAnimationFrame(this.tick);
      return;
    }
    const dpr = this.canvas.width / Math.max(1, this.canvas.getBoundingClientRect().width);
    const w = this.canvas.width / dpr;
    const h = this.canvas.height / dpr;
    // Screen = a * mercator + b per axis, from two projected points (the map doesn't turn or tilt),
    // so no per-particle call into the map (as the app's WindParticleView).
    const pa = this.project(-20, 60);
    const pb = this.project(30, 40);
    const ax = (pb.x - pa.x) / (mercX(30) - mercX(-20));
    const bx = pa.x - ax * mercX(-20);
    const ay = (pb.y - pa.y) / (mercY(40) - mercY(60));
    const by = pa.y - ay * mercY(60);
    const ctx = this.ctx;
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    // Fade the old trails.
    ctx.globalCompositeOperation = 'destination-in';
    ctx.fillStyle = 'rgba(0,0,0,0.89)';
    ctx.fillRect(0, 0, this.canvas.width, this.canvas.height);
    ctx.globalCompositeOperation = 'source-over';
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.strokeStyle = 'rgba(255,255,255,0.86)';
    ctx.lineWidth = 1.6;
    ctx.lineCap = 'round';
    ctx.beginPath();
    for (let i = 0; i < this.xs.length; i++) {
      const x = this.xs[i];
      const y = this.ys[i];
      const lon = ((x - bx) / ax) * 360 - 180;
      const lat = latOf((y - by) / ay);
      const uv = this.ages[i] > 0 ? field.sample(lat, lon) : null;
      if (!uv) {
        this.respawn(i, w, h, false);
        continue;
      }
      const nx = x + uv[0] * SPEED;
      const ny = y - uv[1] * SPEED;
      ctx.moveTo(x, y);
      ctx.lineTo(nx, ny);
      // Calm air leaves no streak to speak of, so it just fades.
      if (Math.hypot(uv[0], uv[1]) < 0.3 || nx < 0 || ny < 0 || nx > w || ny > h) {
        this.ages[i] = 0;
      } else {
        this.xs[i] = nx;
        this.ys[i] = ny;
        this.ages[i]--;
      }
    }
    ctx.stroke();
    this.frame = requestAnimationFrame(this.tick);
  };
}
