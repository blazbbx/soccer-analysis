"""Builds the lens catalog the backend imports from lensfun and hand-calibrated lenses.

Usage (from this folder):
    uv run export_lens_catalog.py
        downloads the latest lensfun release and writes
        backend/football-analysis/src/main/resources/lens-catalog/lens-catalog.json
    uv run export_lens_catalog.py --xml-folder path/to/lensfun/data/db --lensfun-version v0.3.4
        uses an already extracted lensfun database instead of downloading

See README.md for the conversion and for adding hand-calibrated lenses.
"""

import argparse
import json
import re
import tarfile
import tempfile
import unicodedata
import urllib.request
from collections import Counter
from dataclasses import dataclass, field
from datetime import UTC, datetime
from pathlib import Path
from statistics import median
from types import MappingProxyType

from distortion_model_fitter import DistortionModelFitter, LensConversionError
from lensfun_database import LensfunDatabase, LensfunLens

TOOL_FOLDER = Path(__file__).resolve().parent
REPOSITORY_ROOT = TOOL_FOLDER.parents[2]
DEFAULT_OUTPUT_PATH = REPOSITORY_ROOT / "backend/football-analysis/src/main/resources/lens-catalog/lens-catalog.json"
DEFAULT_HAND_CALIBRATED_PATH = TOOL_FOLDER / "hand_calibrated_lenses.json"

LENSFUN_LATEST_RELEASE_URL = "https://api.github.com/repos/lensfun/lensfun/releases/latest"
LENSFUN_TARBALL_URL = "https://api.github.com/repos/lensfun/lensfun/tarball/{tag}"

EXPECTED_COEFFICIENT_COUNT = MappingProxyType({"FISHEYE": 4, "RADIAL": 5, "NONE": 0})
COEFFICIENT_DECIMALS = 8


class LensfunReleaseDownloader:
    """Fetches the database XML files of a lensfun GitHub release.

    Only `data/db/*.xml` is taken from the release tarball; the native lensfun
    library is not needed because `LensfunDatabase` reads the XML directly.
    """

    def latest_release_tag(self) -> str:
        """Tag name of the latest lensfun release, e.g. "v0.3.4"."""
        with urllib.request.urlopen(self._github_request(LENSFUN_LATEST_RELEASE_URL), timeout=30) as response:
            return json.load(response)["tag_name"]

    def download_database(self, tag: str, destination_folder: Path) -> Path:
        """Download the release and extract its database files into `destination_folder`."""
        tarball_path = destination_folder / f"lensfun-{tag}.tar.gz"
        with urllib.request.urlopen(self._github_request(LENSFUN_TARBALL_URL.format(tag=tag)), timeout=120) as response:
            tarball_path.write_bytes(response.read())

        xml_folder = destination_folder / "db"
        xml_folder.mkdir()
        with tarfile.open(tarball_path, "r:gz") as tarball:
            for member in tarball.getmembers():
                # GitHub tarballs have one top folder ("lensfun-lensfun-<sha>/").
                path_parts = member.name.split("/")
                is_database_file = len(path_parts) == 4 and path_parts[1:3] == ["data", "db"]
                if not (member.isfile() and is_database_file and path_parts[3].endswith(".xml")):
                    continue
                # Writing under the bare file name keeps every file inside
                # xml_folder whatever the archive's paths say.
                content = tarball.extractfile(member).read()
                (xml_folder / Path(path_parts[3]).name).write_bytes(content)
        return xml_folder

    @staticmethod
    def _github_request(url: str) -> urllib.request.Request:
        return urllib.request.Request(
            url, headers={"Accept": "application/vnd.github+json", "User-Agent": "lens-catalog-export"}
        )


class CatalogIdAssigner:
    """Gives every lensfun lens a stable, unique slug ("maker-model").

    lensfun has several entries with the same maker and model (one per mount or
    calibration sensor). Those get the mount, then the crop factor appended, and
    a counter as the last resort. The ids depend only on the database content,
    never on which lenses fit, so re-running the export keeps them stable.
    """

    def assign(self, lenses: list[LensfunLens]) -> list[str]:
        """Catalog ids in the same order as `lenses`."""
        positions_by_base_id: dict[str, list[int]] = {}
        for position, lens in enumerate(lenses):
            positions_by_base_id.setdefault(self.base_id(lens.maker, lens.model), []).append(position)

        catalog_ids = [""] * len(lenses)
        for base_id, positions in positions_by_base_id.items():
            if len(positions) == 1:
                catalog_ids[positions[0]] = base_id
                continue
            used_ids: set[str] = set()
            for position in sorted(positions, key=lambda position: self._ordering_key(lenses[position])):
                candidate = self._disambiguated_id(base_id, lenses[position], used_ids)
                used_ids.add(candidate)
                catalog_ids[position] = candidate

        # A suffixed id could in theory equal another lens' plain id; the
        # backend stores ids as unique slugs, so fail loudly instead.
        duplicates = sorted(catalog_id for catalog_id, count in Counter(catalog_ids).items() if count > 1)
        if duplicates:
            raise ValueError(f"Catalog ids are not unique: {duplicates}")
        return catalog_ids

    def base_id(self, maker: str, model: str) -> str:
        """Slug of maker and model, without repeating a maker the model already starts with."""
        name = model if model.lower().startswith(maker.lower()) else f"{maker} {model}"
        return self.slugify(name)

    @staticmethod
    def slugify(text: str) -> str:
        ascii_text = unicodedata.normalize("NFKD", text).encode("ascii", "ignore").decode("ascii")
        return re.sub(r"[^a-z0-9]+", "-", ascii_text.lower()).strip("-")

    def _disambiguated_id(self, base_id: str, lens: LensfunLens, used_ids: set[str]) -> str:
        mount_suffix = self.slugify(lens.mounts[0]) if lens.mounts else "no-mount"
        candidate = f"{base_id}-{mount_suffix}"
        if candidate in used_ids:
            candidate = f"{candidate}-crop-{self.slugify(f'{lens.crop_factor:g}')}"
        counter = 2
        unique_candidate = candidate
        while unique_candidate in used_ids:
            unique_candidate = f"{candidate}-{counter}"
            counter += 1
        return unique_candidate

    @staticmethod
    def _ordering_key(lens: LensfunLens) -> tuple:
        return (
            lens.mounts,
            lens.crop_factor,
            lens.aspect_ratio,
            lens.lens_type,
            lens.distortion.focal_length_mm,
            sorted(lens.distortion.parameters.items()),
        )


class HandCalibratedLensFile:
    """Reads and validates `hand_calibrated_lenses.json`.

    Each entry already has the catalog's shape; an optional `calibrationNotes`
    field documents how it was measured and is not exported.
    """

    CATALOG_KEYS = ("id", "maker", "model", "cameraNames", "lensModel", "coefficients", "zoom", "source")

    def __init__(self, path: Path) -> None:
        self.path = path

    def entries(self) -> list[dict]:
        """The catalog entries, validated, without the documentation-only fields."""
        content = json.loads(self.path.read_text(encoding="utf-8"))
        entries = []
        for raw_entry in content["entries"]:
            self._validate(raw_entry)
            entries.append({key: raw_entry[key] for key in self.CATALOG_KEYS})
        return entries

    def _validate(self, entry: dict) -> None:
        missing = [key for key in self.CATALOG_KEYS if key not in entry]
        if missing:
            raise ValueError(f"{self.path.name}: entry {entry.get('id')!r} is missing {missing}")
        if entry["source"] != "hand-calibrated":
            raise ValueError(f"{self.path.name}: entry {entry['id']!r} must have source 'hand-calibrated'")
        expected_count = EXPECTED_COEFFICIENT_COUNT.get(entry["lensModel"])
        if expected_count is None:
            raise ValueError(f"{self.path.name}: entry {entry['id']!r} has unknown lensModel {entry['lensModel']!r}")
        if len(entry["coefficients"]) != expected_count:
            raise ValueError(
                f"{self.path.name}: {entry['lensModel']} entry {entry['id']!r} needs {expected_count} coefficients"
            )
        if not entry["zoom"] > 0:
            raise ValueError(f"{self.path.name}: entry {entry['id']!r} needs a positive zoom")
        if entry["id"] != CatalogIdAssigner.slugify(entry["id"]):
            raise ValueError(f"{self.path.name}: id {entry['id']!r} must be a lower-case slug")


@dataclass
class ExportStatistics:
    """What happened to every lensfun lens; printed at the end of the export."""

    lensfun_version: str = ""
    lenses_in_database: int = 0
    lenses_without_distortion: int = 0
    lenses_with_distortion: int = 0
    fitted_by_model: Counter = field(default_factory=Counter)
    skipped_by_reason: Counter = field(default_factory=Counter)
    fit_errors_pixels: list[float] = field(default_factory=list)
    lenses_with_black_border: int = 0
    rectilinear_lenses_fitted_with_fisheye_fallback: int = 0
    hand_calibrated_entries: int = 0
    lensfun_entries_replaced_by_hand_calibration: int = 0
    entries_written: int = 0

    def describe(self) -> str:
        lines = [
            f"lensfun {self.lensfun_version}: {self.lenses_in_database} lenses in the database",
            f"  without a distortion calibration (skipped): {self.lenses_without_distortion}",
            f"  with a distortion calibration: {self.lenses_with_distortion}",
            f"  fitted: {sum(self.fitted_by_model.values())} ({dict(sorted(self.fitted_by_model.items()))})",
            "    of which rectilinear lenses fitted with the FISHEYE fallback: "
            f"{self.rectilinear_lenses_fitted_with_fisheye_fallback}",
        ]
        for reason, count in sorted(self.skipped_by_reason.items()):
            lines.append(f"  skipped, {reason}: {count}")
        if self.fit_errors_pixels:
            lines.append(
                f"  fit error at 1920 px width: max {max(self.fit_errors_pixels):.3f} px, "
                f"median {median(self.fit_errors_pixels):.3f} px"
            )
        lines.append(f"  pincushion lenses that keep a black border at zoom 1: {self.lenses_with_black_border}")
        lines.append(
            f"hand-calibrated entries: {self.hand_calibrated_entries} "
            f"(replacing {self.lensfun_entries_replaced_by_hand_calibration} lensfun entries)"
        )
        lines.append(f"entries written: {self.entries_written}")
        return "\n".join(lines)


class LensCatalogExporter:
    """Converts a lensfun database plus the hand-calibrated lenses into catalog JSON."""

    def __init__(self, fitter: DistortionModelFitter, id_assigner: CatalogIdAssigner) -> None:
        self.fitter = fitter
        self.id_assigner = id_assigner

    def export(
        self, database: LensfunDatabase, lensfun_version: str, hand_calibrated_entries: list[dict], output_path: Path
    ) -> ExportStatistics:
        """Write the catalog file and return what was converted and skipped."""
        export_statistics = ExportStatistics(
            lensfun_version=lensfun_version,
            lenses_in_database=database.total_lens_count,
            lenses_without_distortion=database.lenses_without_distortion_count,
            hand_calibrated_entries=len(hand_calibrated_entries),
        )
        lenses = database.fixed_focal_lenses()
        export_statistics.lenses_with_distortion = len(lenses)
        catalog_ids = self.id_assigner.assign(lenses)

        entries_by_id: dict[str, dict] = {}
        for lens, catalog_id in zip(lenses, catalog_ids):
            entry = self._lensfun_entry(lens, catalog_id, export_statistics)
            if entry is not None:
                entries_by_id[entry["id"]] = entry

        # A hand calibration of the same lens is measured on our own footage,
        # so it wins over lensfun.
        for entry in hand_calibrated_entries:
            if entry["id"] in entries_by_id:
                export_statistics.lensfun_entries_replaced_by_hand_calibration += 1
            entries_by_id[entry["id"]] = entry

        catalog = {
            "source": "lensfun",
            "lensfunVersion": lensfun_version,
            "generatedAt": datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "entries": [entries_by_id[entry_id] for entry_id in sorted(entries_by_id)],
        }
        output_path.parent.mkdir(parents=True, exist_ok=True)
        output_path.write_text(json.dumps(catalog, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        export_statistics.entries_written = len(catalog["entries"])
        return export_statistics

    def _lensfun_entry(self, lens: LensfunLens, catalog_id: str, export_statistics: ExportStatistics) -> dict | None:
        try:
            fitted = self.fitter.fit(lens)
        except LensConversionError as error:
            export_statistics.skipped_by_reason[error.reason] += 1
            return None
        if fitted is None:
            export_statistics.skipped_by_reason["fit error above 1.5 px (every model)"] += 1
            return None

        export_statistics.fitted_by_model[fitted.model] += 1
        export_statistics.fit_errors_pixels.append(fitted.max_error_pixels)
        if fitted.has_black_border:
            export_statistics.lenses_with_black_border += 1
        if lens.lens_type == "rectilinear" and fitted.model == "FISHEYE":
            export_statistics.rectilinear_lenses_fitted_with_fisheye_fallback += 1
        return {
            "id": catalog_id,
            "maker": lens.maker,
            "model": lens.model,
            "cameraNames": lens.camera_names,
            "lensModel": fitted.model,
            # "+ 0.0" turns a rounded -0.0 into 0.0.
            "coefficients": [round(value, COEFFICIENT_DECIMALS) + 0.0 for value in fitted.coefficients],
            "zoom": fitted.zoom,
            "source": "lensfun",
        }


def parse_arguments() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--xml-folder", type=Path, help="extracted lensfun data/db folder (skips the download)")
    parser.add_argument("--lensfun-version", help="release tag of --xml-folder, e.g. v0.3.4")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT_PATH)
    parser.add_argument("--hand-calibrated", type=Path, default=DEFAULT_HAND_CALIBRATED_PATH)
    arguments = parser.parse_args()
    if (arguments.xml_folder is None) != (arguments.lensfun_version is None):
        parser.error("--xml-folder and --lensfun-version go together")
    return arguments


def main() -> None:
    arguments = parse_arguments()
    hand_calibrated_entries = HandCalibratedLensFile(arguments.hand_calibrated).entries()
    exporter = LensCatalogExporter(DistortionModelFitter(), CatalogIdAssigner())

    if arguments.xml_folder is not None:
        database = LensfunDatabase(arguments.xml_folder)
        export_statistics = exporter.export(
            database, arguments.lensfun_version, hand_calibrated_entries, arguments.output
        )
    else:
        downloader = LensfunReleaseDownloader()
        tag = downloader.latest_release_tag()
        print(f"Downloading lensfun {tag} ...")
        with tempfile.TemporaryDirectory(prefix="lensfun-") as download_folder:
            database = LensfunDatabase(downloader.download_database(tag, Path(download_folder)))
            export_statistics = exporter.export(database, tag, hand_calibrated_entries, arguments.output)

    print(export_statistics.describe())
    print(f"Wrote {arguments.output}")


if __name__ == "__main__":
    main()
