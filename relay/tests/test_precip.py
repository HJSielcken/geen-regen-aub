import io
from datetime import UTC, datetime, timedelta

import h5py
import numpy as np
import pytest

from geenregen_relay.forecast import HAIL_DATASET, STATIONS_DATASET, ForecastService
from geenregen_relay.frames import CLASSES, PALETTE, FrameRenderer
from geenregen_relay.precip import (
    HAIL,
    RAIN,
    SLEET,
    SNOW,
    classify,
    decode_hail,
    decode_stations,
    hail_distance,
    wet_bulb,
)

from .knmi_fixture import COLUMNS, ISSUED, PROJ4, ROWS, grids, hdf5_bytes, knmi_time
from .test_forecast import DE_BILT, SETTINGS, FakeKnmi, FakeOpenMeteo


def hail_file(when: datetime, cells: list[tuple[int, int]], percent: float = 80.0) -> bytes:
    """A file in the layout of KNMI's radar_hail_warning_5min (RAD_NL25_HAW_NA)."""
    raw = np.zeros((ROWS, COLUMNS), dtype=np.uint8)
    raw[:5, :] = 255  # out of the radars' range
    for row, col in cells:
        raw[row, col] = int(round(percent / 0.393701 + 1))
    buffer = io.BytesIO()
    with h5py.File(buffer, "w") as h5:
        geo = h5.create_group("geographic")
        geo.attrs["geo_number_columns"] = np.int32(COLUMNS)
        geo.attrs["geo_number_rows"] = np.int32(ROWS)
        geo.attrs["geo_pixel_size_x"] = np.float32(1.0000035)
        geo.attrs["geo_pixel_size_y"] = np.float32(-1.0000048)
        geo.attrs["geo_column_offset"] = np.float32(0.0)
        geo.attrs["geo_row_offset"] = np.float32(3649.982)
        geo.create_group("map_projection").attrs["projection_proj4_params"] = PROJ4.encode()
        image = h5.create_group("image1")
        image.attrs["image_geo_parameter"] = b"PROBABILITY_[PERC]"
        image.create_dataset("image_data", data=raw)
        cal = image.create_group("calibration")
        cal.attrs["calibration_formulas"] = b"GEO = 0.393701 * PV + -0.393701"
        cal.attrs["calibration_missing_data"] = np.int32(0)
        cal.attrs["calibration_out_of_image"] = np.int32(255)
        h5.create_group("overview").attrs["product_datetime_end"] = knmi_time(when)
    return buffer.getvalue()


def stations_file(when: datetime, temp: float, rh: float) -> bytes:
    """A small file in the layout of KNMI's 10-minute in-situ observations (NetCDF4 = HDF5)."""
    lat = np.array([52.10, 53.39, 51.45, 12.15])  # De Bilt, Eelde, Vlissingen, Bonaire
    lon = np.array([5.18, 6.58, 3.60, -68.28])
    ta = np.array([[temp], [temp], [temp], [31.0]])
    hum = np.array([[rh], [rh], [np.nan], [60.0]])
    buffer = io.BytesIO()
    with h5py.File(buffer, "w") as nc:
        nc["lat"], nc["lon"], nc["ta"], nc["rh"] = lat, lon, ta, hum
        nc["time"] = np.array([(when - datetime(1950, 1, 1, tzinfo=UTC)).total_seconds()])
    return buffer.getvalue()


def test_wet_bulb():
    assert wet_bulb(0.0, 100.0) == pytest.approx(0.0, abs=0.4)
    assert wet_bulb(20.0, 50.0) == pytest.approx(13.7, abs=0.3)  # Stull's own check value
    assert wet_bulb(3.0, 50.0) < 0.5  # dry air: snow still reaches the ground at 3 °C


def test_classify():
    tw = np.array([5.0, 1.5, 0.0, 0.0])
    hail = np.array([False, False, False, True])
    assert list(classify(tw, hail)) == [RAIN, SLEET, SNOW, HAIL]
    assert list(classify(None, hail)) == [RAIN, RAIN, RAIN, HAIL]


def test_decode_hail_and_distance():
    hail = decode_hail("RAD_NL25_HAW_NA_202611022100.h5", hail_file(ISSUED, [(400, 300)]))
    assert hail.time == ISSUED
    assert hail.probability[400, 300] == pytest.approx(80, abs=0.5)
    assert hail.probability[0, 0] == 0  # out of range counts as no hail
    assert hail.probability.max() <= 100
    dist = hail_distance(hail.probability)
    assert dist[400, 300] == 0 and dist[400, 310] == 10 and dist[395, 303] == 5
    assert dist[100, 100] > 40


def test_decode_stations_skips_the_caribbean_and_gaps():
    stations = decode_stations("obs.nc", stations_file(ISSUED, 0.0, 95.0))
    assert len(stations.lat) == 2
    assert stations.time == ISSUED
    assert (stations.wet_bulb < 0.5).all()


def _service(temp: float, rh: float, hail_cells=(), hail_time=ISSUED):
    images = grids(steps=4)
    probe = ForecastService(SETTINGS, knmi=FakeKnmi({"x": hdf5_bytes(images[:1])}).client())
    probe.refresh()
    row, col = probe.radar.grid.pixel(*DE_BILT)
    for _, data in images:
        data[row - 3 : row + 4, col - 3 : col + 4] = 100  # 1 mm per 5 min = 12 mm/h around De Bilt
    hail_cells = [(row + dr, col + dc) for dr, dc in hail_cells]
    extra = {
        HAIL_DATASET[0]: {"RAD_NL25_HAW_NA.h5": hail_file(hail_time, hail_cells)},
        STATIONS_DATASET[0]: {"KMDS.nc": stations_file(ISSUED, temp, rh)},
    }
    knmi = FakeKnmi({"RAD.h5": hdf5_bytes(images)}, extra=extra)
    service = ForecastService(
        SETTINGS, knmi=knmi.client(), open_meteo=FakeOpenMeteo(), clock=lambda: ISSUED + timedelta(minutes=3)
    )
    assert service.refresh() is True
    return service


def test_snow_in_the_series_and_on_the_map():
    service = _service(temp=-1.0, rh=90.0)
    body = service.forecast(*DE_BILT).body
    assert [e["type"] for e in body["series"][:4]] == ["snow"] * 4
    assert body["series"][5]["type"] is None  # dry
    renderer = FrameRenderer(service.radar.grid)
    _, _, frames = service.map_frames()
    precip = service.precip_fields()
    classes = renderer.classes(service.radar.steps[1], precip.wet_bulb, None)
    wet = classes[classes > 0]
    assert wet.size and ((wet > SNOW * CLASSES) & (wet <= (SNOW + 1) * CLASSES)).all()
    assert len(PALETTE) == 1 + 4 * CLASSES


def test_rain_when_mild_and_hail_where_measured():
    service = _service(temp=8.0, rh=80.0, hail_cells=[(0, 0)])
    types = [e["type"] for e in service.forecast(*DE_BILT).body["series"][:4]]
    # Measured hail now; the forecast steps keep it because heavy rain stays right there.
    assert types == ["hail"] * 4
    service = _service(temp=8.0, rh=80.0, hail_cells=[(60, 60)])
    types = [e["type"] for e in service.forecast(*DE_BILT).body["series"][:4]]
    # Hail 60 km away: not here now, and too far to arrive within 15 minutes.
    assert types == ["rain"] * 4


def test_old_hail_and_no_extras_fall_back_to_rain():
    service = _service(temp=8.0, rh=80.0, hail_cells=[(0, 0)], hail_time=ISSUED - timedelta(hours=2))
    assert [e["type"] for e in service.forecast(*DE_BILT).body["series"][:2]] == ["rain", "rain"]
    plain = ForecastService(SETTINGS, knmi=FakeKnmi({"x": hdf5_bytes(grids(steps=2))}).client(), clock=lambda: ISSUED)
    plain.refresh()
    assert "type" not in plain.forecast(*DE_BILT).body["series"][0]
