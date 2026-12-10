"""Radar map frames: each KNMI grid step drawn as a transparent PNG for the app's map.

The KNMI grid is polar stereographic; map apps draw an image stretched linearly between four
corners in Web Mercator. So every frame is resampled once onto a Web Mercator raster that covers the
whole grid, and the app places it between `bounds`. The lookup from output pixel to grid position is
computed once per grid and reused for every frame.

To keep the 1 km radar cells from showing as blocks, the output raster has UPSCALE times as many
pixels as the grid across, the rain field is smoothed lightly on the grid and then sampled
bilinearly, and only then cut into colour classes. The bands get smooth, rounded edges.

PNGs are palette images (one byte per pixel, transparent where dry), written with zlib directly so
no imaging library is needed.
"""

from __future__ import annotations

import struct
import zlib
from dataclasses import dataclass

import numpy as np
from pyproj import Proj

from .precip import classify
from .radar import Grid, Step, km_per_unit

EARTH_RADIUS = 6378137.0
# Output pixels per grid cell across; 3 gives smooth band edges at street-level zoom.
UPSCALE = 3

# Upper edges (mm/h) of each colour class; class 0 is dry and fully transparent.
THRESHOLDS = (0.1, 0.5, 1.0, 2.5, 5.0, 10.0, 20.0, 50.0)
# RGBA per rain class, from drizzle (soft blue) to cloudburst (magenta). Matches the app's rain blues.
RAIN_COLORS = (
    (141, 184, 245, 150),
    (110, 160, 240, 175),
    (61, 127, 224, 195),
    (35, 95, 190, 210),
    (22, 64, 143, 225),
    (110, 40, 170, 235),
    (200, 30, 140, 245),
    (255, 120, 40, 250),
)
# The same classes for sleet (pink), snow (white to lavender grey) and hail (yellow to amber).
SLEET_COLORS = (
    (250, 200, 225, 160),
    (244, 175, 210, 175),
    (236, 150, 195, 190),
    (226, 122, 180, 205),
    (214, 95, 165, 215),
    (198, 70, 150, 225),
    (178, 48, 135, 235),
    (150, 30, 115, 245),
)
SNOW_COLORS = (
    (228, 232, 252, 205),
    (210, 216, 248, 212),
    (192, 199, 242, 218),
    (172, 178, 232, 224),
    (150, 155, 220, 230),
    (128, 132, 205, 236),
    (106, 108, 188, 242),
    (86, 86, 168, 248),
)
HAIL_COLORS = (
    (255, 236, 110, 220),
    (255, 226, 80, 225),
    (255, 214, 50, 230),
    (250, 200, 30, 235),
    (245, 185, 20, 240),
    (238, 168, 10, 245),
    (228, 150, 0, 250),
    (215, 130, 0, 255),
)
# Colours per precipitation type, in the order of precip.RAIN, SLEET, SNOW, HAIL.
TYPE_COLORS = (RAIN_COLORS, SLEET_COLORS, SNOW_COLORS, HAIL_COLORS)
CLASSES = len(THRESHOLDS)
# PNG palette: 0 is dry and fully transparent, then CLASSES entries per type: type * CLASSES + class.
PALETTE = ((0, 0, 0, 0),) + tuple(c for colors in TYPE_COLORS for c in colors)


@dataclass(frozen=True)
class Bounds:
    north: float
    south: float
    east: float
    west: float

    def as_dict(self) -> dict:
        return {"north": self.north, "south": self.south, "east": self.east, "west": self.west}


def _mercator(lon: np.ndarray, lat: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    x = np.radians(lon) * EARTH_RADIUS
    y = np.log(np.tan(np.pi / 4 + np.radians(lat) / 2)) * EARTH_RADIUS
    return x, y


def _inverse_mercator(x: np.ndarray, y: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    lon = np.degrees(x / EARTH_RADIUS)
    lat = np.degrees(2 * np.arctan(np.exp(y / EARTH_RADIUS)) - np.pi / 2)
    return lon, lat


class FrameRenderer:
    """Resamples grid steps of one [Grid] to Web Mercator PNGs."""

    def __init__(self, grid: Grid, width: int | None = None):
        proj = Proj(grid.proj4)
        axis = km_per_unit(grid.proj4)

        # The grid's outline in lon/lat, sampled along all four edges.
        cols = np.arange(grid.columns + 1, dtype=float)
        rows = np.arange(grid.rows + 1, dtype=float)
        edge_c = np.concatenate([cols, cols, np.zeros_like(rows), np.full_like(rows, grid.columns)])
        edge_r = np.concatenate([np.zeros_like(cols), np.full_like(cols, grid.rows), rows, rows])
        ex = (edge_c + grid.column_offset) * grid.pixel_size_x / axis
        ey = (edge_r + grid.row_offset) * grid.pixel_size_y / axis
        lon, lat = proj(ex, ey, inverse=True)
        self.bounds = Bounds(
            north=round(float(np.max(lat)), 5),
            south=round(float(np.min(lat)), 5),
            east=round(float(np.max(lon)), 5),
            west=round(float(np.min(lon)), 5),
        )

        # Output raster in Web Mercator, UPSCALE times as many pixels wide as the grid.
        mx0, my0 = _mercator(np.array([self.bounds.west]), np.array([self.bounds.south]))
        mx1, my1 = _mercator(np.array([self.bounds.east]), np.array([self.bounds.north]))
        self.width = width or grid.columns * UPSCALE
        self.height = max(1, int(round(self.width * float(my1[0] - my0[0]) / float(mx1[0] - mx0[0]))))
        xs = mx0[0] + (np.arange(self.width) + 0.5) * (mx1[0] - mx0[0]) / self.width
        ys = my1[0] - (np.arange(self.height) + 0.5) * (my1[0] - my0[0]) / self.height
        gx, gy = np.meshgrid(xs, ys)
        plon, plat = _inverse_mercator(gx, gy)
        px, py = proj(plon, plat)
        del gx, gy, plon, plat
        # Position in the grid with cell centres on whole numbers.
        u = px * axis / grid.pixel_size_x - grid.column_offset - 0.5
        v = py * axis / grid.pixel_size_y - grid.row_offset - 0.5
        del px, py
        self._inside = (v >= -0.5) & (v < grid.rows - 0.5) & (u >= -0.5) & (u < grid.columns - 0.5)
        # Bilinear lookup into the grid padded by one cell on each side.
        u = np.clip(u + 1, 0, grid.columns + 0.999)
        v = np.clip(v + 1, 0, grid.rows + 0.999)
        col = np.floor(u).astype(np.int32)
        row = np.floor(v).astype(np.int32)
        self._fx = (u - col).astype(np.float32)
        self._fy = (v - row).astype(np.float32)
        self._stride = grid.columns + 2
        self._index = row * self._stride + col  # flat index of the top-left neighbour

    def _sample(self, field: np.ndarray, at: np.ndarray | None = None) -> np.ndarray:
        """Bilinear sample of a (rows, columns) field at every output pixel, or at flat indices `at`."""
        f = np.pad(field.astype(np.float32), 1, mode="edge").ravel()
        i, fx, fy = self._index, self._fx, self._fy
        if at is not None:
            i, fx, fy = i.ravel()[at], fx.ravel()[at], fy.ravel()[at]
        top = f[i] * (1 - fx) + f[i + 1] * fx
        bottom = f[i + self._stride] * (1 - fx) + f[i + self._stride + 1] * fx
        return top * (1 - fy) + bottom * fy

    def classes(self, step: Step, wet_bulb: np.ndarray | None = None, hail: np.ndarray | None = None) -> np.ndarray:
        """Palette index per output pixel (uint8, 0 = dry or no data).

        `wet_bulb` (°C per grid cell) splits rain, sleet and snow; `hail` (bool per grid cell) marks
        hail. Without them everything wet is rain.
        """
        raw = step.raw
        mm = np.maximum(0.0, (step.scale * raw.astype(np.float64) + step.offset) * step.per_hour)
        missing = np.isin(raw, list(step.missing)) if step.missing else np.zeros(raw.shape, dtype=bool)
        mm[missing] = 0.0
        out = np.digitize(self._sample(_smooth(mm)), THRESHOLDS).astype(np.uint8)
        if wet_bulb is not None or hail is not None:
            wet = np.flatnonzero((out > 0) & self._inside)  # only wet pixels need a type
            kind = classify(
                None if wet_bulb is None else self._sample(wet_bulb, wet),
                np.zeros(wet.shape, dtype=bool) if hail is None else self._sample(hail, wet) > 0.5,
            )
            out.ravel()[wet] += kind * CLASSES
        out[~self._inside] = 0
        if missing.any():
            out[self._sample(missing) > 0.5] = 0
        return out

    def png(self, step: Step, wet_bulb: np.ndarray | None = None, hail: np.ndarray | None = None) -> bytes:
        return encode_png(self.classes(step, wet_bulb, hail))


def _smooth(field: np.ndarray) -> np.ndarray:
    """3x3 binomial blur, which rounds off the corners of single radar cells."""
    f = np.pad(field, 1, mode="edge")
    f = (f[:-2] + 2 * f[1:-1] + f[2:]) / 4
    return (f[:, :-2] + 2 * f[:, 1:-1] + f[:, 2:]) / 4


def _chunk(kind: bytes, data: bytes) -> bytes:
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)


def encode_png(classes: np.ndarray) -> bytes:
    """Palette PNG of a 2-D array of colour classes."""
    height, width = classes.shape
    header = struct.pack(">IIBBBBB", width, height, 8, 3, 0, 0, 0)
    plte = bytes(c for rgba in PALETTE for c in rgba[:3])
    trns = bytes(rgba[3] for rgba in PALETTE)
    rows = np.zeros((height, width + 1), dtype=np.uint8)  # filter byte 0 at the start of each row
    rows[:, 1:] = classes
    return b"".join(
        [
            b"\x89PNG\r\n\x1a\n",
            _chunk(b"IHDR", header),
            _chunk(b"PLTE", plte),
            _chunk(b"tRNS", trns),
            _chunk(b"IDAT", zlib.compress(rows.tobytes(), 6)),
            _chunk(b"IEND", b""),
        ]
    )
