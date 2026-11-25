#!/usr/bin/env python3
"""Scan a slippy-map tile directory and politely fetch missing topo tiles."""

from __future__ import annotations

import argparse
import math
import os
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path


def deg2num(lat_deg: float, lon_deg: float, zoom: int) -> tuple[int, int]:
    """Convert latitude/longitude (WGS84) and zoom to slippy-map (x, y) tile indices."""
    lat_rad = math.radians(lat_deg)
    n = 2.0 ** zoom
    xtile = int((lon_deg + 180.0) / 360.0 * n)
    ytile = int((1.0 - math.asinh(math.tan(lat_rad)) / math.pi) / 2.0 * n)
    max_idx = (1 << zoom) - 1
    return max(0, min(max_idx, xtile)), max(0, min(max_idx, ytile))


def iter_missing_tiles(
    tile_dir: Path,
    zooms: list[int],
    min_lat: float,
    max_lat: float,
    min_lon: float,
    max_lon: float,
) -> tuple[int, list[tuple[int, int, int, Path]]]:
    """Return (total_expected_count, list_of_missing_(z, x, y, path))."""
    total_expected = 0
    missing: list[tuple[int, int, int, Path]] = []

    for z in zooms:
        # In slippy tiles, y increases southward, so max_lat gives min_y and min_lat gives max_y
        x_min, y_min = deg2num(max_lat, min_lon, z)
        x_max, y_max = deg2num(min_lat, max_lon, z)

        for x in range(min(x_min, x_max), max(x_min, x_max) + 1):
            for y in range(min(y_min, y_max), max(y_min, y_max) + 1):
                total_expected += 1
                out_path = tile_dir / str(z) / str(x) / f"{y}.png"
                if not out_path.is_file() or out_path.stat().st_size == 0:
                    missing.append((z, x, y, out_path))

    return total_expected, missing


def download_tile(
    url: str,
    out_path: Path,
    user_agent: str,
    timeout: float = 15.0,
    max_retries: int = 3,
) -> str:
    """Download a single tile. Returns 'ok', 'rate_limited', or 'error'."""
    out_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = out_path.with_suffix(".png.part")

    headers = {
        "User-Agent": user_agent,
        "Accept": "image/png,image/*;q=0.8,*/*;q=0.5",
    }

    for attempt in range(1, max_retries + 1):
        req = urllib.request.Request(url, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                data = resp.read()
                if not data:
                    return "error"
                tmp_path.write_bytes(data)
                os.replace(tmp_path, out_path)
                return "ok"
        except urllib.error.HTTPError as exc:
            if tmp_path.exists():
                tmp_path.unlink(missing_ok=True)
            if exc.code in (429, 503):
                retry_after = exc.headers.get("Retry-After")
                wait = float(retry_after) if retry_after and retry_after.isdigit() else (2.0 * attempt)
                print(f"  [!] HTTP {exc.code} on {url} — backing off {wait:.1f}s")
                time.sleep(wait)
                if attempt == max_retries:
                    return "rate_limited"
            elif exc.code == 404:
                return "error"
            else:
                print(f"  [!] HTTP {exc.code} on {url} (attempt {attempt}/{max_retries})")
                time.sleep(1.0 * attempt)
        except (urllib.error.URLError, TimeoutError, OSError) as exc:
            if tmp_path.exists():
                tmp_path.unlink(missing_ok=True)
            print(f"  [!] Network error on {url}: {exc} (attempt {attempt}/{max_retries})")
            time.sleep(1.0 * attempt)

    return "error"


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Check a tile directory for missing zoom 8-11 topo tiles and fetch them politely."
    )
    parser.add_argument("tile_dir", type=Path, help="Root tile directory (contains <z>/<x>/<y>.png)")
    parser.add_argument("--min-lat", type=float, required=True, help="Southern latitude bound")
    parser.add_argument("--max-lat", type=float, required=True, help="Northern latitude bound")
    parser.add_argument("--min-lon", type=float, required=True, help="Western longitude bound")
    parser.add_argument("--max-lon", type=float, required=True, help="Eastern longitude bound")
    parser.add_argument(
        "--zooms",
        type=int,
        nargs="+",
        default=[8, 9, 10, 11],
        help="Zoom levels to check (default: 8 9 10 11)",
    )
    parser.add_argument(
        "--url-template",
        default="https://tile.opentopomap.org/{z}/{x}/{y}.png",
        help="Tile URL template with {z}, {x}, {y}",
    )
    parser.add_argument(
        "--user-agent",
        required=True,
        help="Identifying User-Agent string, e.g. 'HikerShadowApp/1.0 (contact@example.com)'",
    )
    parser.add_argument(
        "--delay",
        type=float,
        default=0.5,
        help="Seconds to sleep between requests (default: 0.5)",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Only report missing tiles without downloading",
    )
    args = parser.parse_args()

    if args.min_lat >= args.max_lat or args.min_lon >= args.max_lon:
        print("Error: min bounds must be less than max bounds.", file=sys.stderr)
        return 1

    total_expected, missing = iter_missing_tiles(
        tile_dir=args.tile_dir,
        zooms=args.zooms,
        min_lat=args.min_lat,
        max_lat=args.max_lat,
        min_lon=args.min_lon,
        max_lon=args.max_lon,
    )

    existing_count = total_expected - len(missing)
    print(f"Zooms {args.zooms}: {existing_count}/{total_expected} tiles present, {len(missing)} missing.")

    if not missing or args.dry_run:
        return 0

    fetched = 0
    failed = 0
    for idx, (z, x, y, out_path) in enumerate(missing, start=1):
        url = args.url_template.format(z=z, x=x, y=y)
        status = download_tile(url=url, out_path=out_path, user_agent=args.user_agent)
        if status == "ok":
            fetched += 1
            print(f"[{idx}/{len(missing)}] Downloaded z={z} x={x} y={y}")
        else:
            failed += 1
            print(f"[{idx}/{len(missing)}] Failed ({status}) z={z} x={x} y={y}")

        if idx < len(missing):
            time.sleep(args.delay)

    print(f"Done. Downloaded: {fetched}, Failed: {failed}")
    return 0 if failed == 0 else 2


if __name__ == "__main__":
    raise SystemExit(main())
