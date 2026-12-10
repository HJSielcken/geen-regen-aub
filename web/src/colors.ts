import type { PrecipType } from './api';

/**
 * The radar map's colour classes, exactly as the relay draws them (relay/geenregen_relay/frames.py,
 * alpha included); the app has the same in PrecipPalette.kt. The graph and the legend use them too,
 * so one intensity has one colour everywhere. Change all three together.
 */
export const THRESHOLDS = [0.1, 0.5, 1, 2.5, 5, 10, 20, 50];

const rgba = (list: number[][]) => list.map(([r, g, b, a]) => `rgba(${r}, ${g}, ${b}, ${(a / 255).toFixed(3)})`);

export const PALETTE: Record<PrecipType, string[]> = {
  rain: rgba([
    [141, 184, 245, 150], [110, 160, 240, 175], [61, 127, 224, 195], [35, 95, 190, 210],
    [22, 64, 143, 225], [110, 40, 170, 235], [200, 30, 140, 245], [255, 120, 40, 250],
  ]),
  sleet: rgba([
    [250, 200, 225, 160], [244, 175, 210, 175], [236, 150, 195, 190], [226, 122, 180, 205],
    [214, 95, 165, 215], [198, 70, 150, 225], [178, 48, 135, 235], [150, 30, 115, 245],
  ]),
  snow: rgba([
    [228, 232, 252, 205], [210, 216, 248, 212], [192, 199, 242, 218], [172, 178, 232, 224],
    [150, 155, 220, 230], [128, 132, 205, 236], [106, 108, 188, 242], [86, 86, 168, 248],
  ]),
  hail: rgba([
    [255, 236, 110, 220], [255, 226, 80, 225], [255, 214, 50, 230], [250, 200, 30, 235],
    [245, 185, 20, 240], [238, 168, 10, 245], [228, 150, 0, 250], [215, 130, 0, 255],
  ]),
};

export const PRECIP_DUTCH: Record<PrecipType, string> = {
  rain: 'regen',
  sleet: 'natte sneeuw',
  snow: 'sneeuw',
  hail: 'hagel',
};
