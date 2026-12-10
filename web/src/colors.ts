import type { PrecipType } from './api';

// The app's colours (GeenRegenColors in android/core/ui): light, moderate and heavy per type.
export const PRECIP_COLORS: Record<PrecipType, [string, string, string]> = {
  rain: ['#8db8f5', '#3d7fe0', '#16408f'],
  sleet: ['#f4afd2', '#d65fa5', '#962073'],
  snow: ['#c0c7f2', '#8c92ce', '#56569f'],
  hail: ['#ffe266', '#f5b914', '#d78200'],
};

export const PRECIP_DUTCH: Record<PrecipType, string> = {
  rain: 'regen',
  sleet: 'natte sneeuw',
  snow: 'sneeuw',
  hail: 'hagel',
};
