"""Reads the lensfun lens database XML files into plain Python objects.

Only the parts the lens catalog needs are read: lens names, mounts, projection
type, calibration sensor (crop factor and aspect ratio) and the distortion
calibration. Vignetting and TCA calibrations are ignored.

The XML format is described in lensfun's `docs/manual-main.txt` (pages
"el_camera", "el_lens" and "elem_calibration"); the defaults used below are the
ones lensfun's own parser applies in `libs/lensfun/database.cpp`.
"""

import re
import xml.etree.ElementTree as ElementTree
from dataclasses import dataclass
from pathlib import Path
from types import MappingProxyType

# lensfun's parser defaults (database.cpp, _xml_start_element for <lens>).
DEFAULT_LENS_TYPE = "rectilinear"
DEFAULT_ASPECT_RATIO = 1.5

DISTORTION_PARAMETER_NAMES = MappingProxyType(
    {
        "poly3": ("k1",),
        "poly5": ("k1", "k2"),
        "ptlens": ("a", "b", "c"),
    }
)


@dataclass(frozen=True)
class LensfunDistortion:
    """One distortion calibration of a lens at one focal length.

    `parameters` holds the model's terms by their lensfun attribute names:
    poly3 → k1; poly5 → k1, k2; ptlens → a, b, c.
    `real_focal_length_mm` is lensfun's `<real-focal-length>` for the same
    focal length when the database has one; it only matters for fisheye lenses.
    """

    model: str
    parameters: dict[str, float]
    focal_length_mm: float
    real_focal_length_mm: float | None = None


@dataclass(frozen=True)
class LensfunLens:
    """A lensfun lens reduced to the single calibration the catalog uses.

    `crop_factor` and `aspect_ratio` describe the sensor the calibration was
    made with (aspect ratio is long side / short side, always >= 1).
    `camera_names` lists the fixed-lens cameras this lens is built into; it is
    empty for interchangeable lenses (see `LensfunDatabase`).
    """

    maker: str
    model: str
    mounts: list[str]
    camera_names: list[str]
    lens_type: str
    crop_factor: float
    aspect_ratio: float
    distortion: LensfunDistortion


class LensfunDatabase:
    """All lenses of a lensfun `data/db` folder that have a distortion calibration.

    Zoom lenses keep only their shortest-focal (widest) calibration, because the
    catalog stores one set of coefficients per lens and wide angles are what
    sports recordings use. Lenses without a distortion calibration are skipped.

    Camera names are attached only to fixed-lens cameras. lensfun marks those
    by a mount name that starts with a lower-case letter (manual, page
    "el_mount"); such a camera always records through exactly that lens on the
    sensor it was calibrated with. An interchangeable lens fits dozens of bodies
    with different sensor sizes, and the coefficients depend on the sensor size,
    so listing bodies there would be misleading.
    """

    def __init__(self, xml_folder: Path) -> None:
        self.xml_folder = Path(xml_folder)
        xml_files = sorted(self.xml_folder.glob("*.xml"))
        if not xml_files:
            raise FileNotFoundError(f"No lensfun XML files in {self.xml_folder}")
        roots = [ElementTree.parse(xml_file).getroot() for xml_file in xml_files]

        camera_names_by_mount = self._collect_fixed_lens_camera_names(roots)
        self._lenses: list[LensfunLens] = []
        self._total_lens_count = 0
        self._lenses_without_distortion_count = 0
        for root in roots:
            for lens_element in root.findall("lens"):
                self._total_lens_count += 1
                lens = self._read_lens(lens_element, camera_names_by_mount)
                if lens is None:
                    self._lenses_without_distortion_count += 1
                else:
                    self._lenses.append(lens)

    @property
    def total_lens_count(self) -> int:
        """Number of `<lens>` elements in the database."""
        return self._total_lens_count

    @property
    def lenses_without_distortion_count(self) -> int:
        """Number of lenses skipped because they have no distortion calibration."""
        return self._lenses_without_distortion_count

    def fixed_focal_lenses(self) -> list[LensfunLens]:
        """Every calibrated lens with its shortest-focal distortion calibration."""
        return list(self._lenses)

    # -- cameras -------------------------------------------------------------

    def _collect_fixed_lens_camera_names(self, roots: list[ElementTree.Element]) -> dict[str, list[str]]:
        camera_names_by_mount: dict[str, list[str]] = {}
        for root in roots:
            for camera_element in root.findall("camera"):
                mount = (camera_element.findtext("mount") or "").strip()
                if not self._is_fixed_lens_mount(mount):
                    continue
                names = camera_names_by_mount.setdefault(mount, [])
                for camera_name in self._camera_display_names(camera_element):
                    self._append_if_new(names, camera_name)
        return camera_names_by_mount

    @staticmethod
    def _is_fixed_lens_mount(mount: str) -> bool:
        return bool(mount) and mount[0].islower()

    def _camera_display_names(self, camera_element: ElementTree.Element) -> list[str]:
        """Searchable names of a camera: the EXIF model and its English name.

        lensfun stores the model exactly as the camera writes it into EXIF
        (e.g. "FC3411"); a `lang="en"` model is the marketing name ("Air 2S").
        Both are useful when a user searches for the camera.
        """
        maker = self._english_or_default_text(camera_element, "maker")
        variant = self._default_text(camera_element, "variant")
        models = [self._default_text(camera_element, "model"), self._english_text(camera_element, "model")]

        names: list[str] = []
        for model in models:
            if not model:
                continue
            name = model if model.lower().startswith(maker.lower()) else f"{maker} {model}"
            if variant:
                name = f"{name} ({variant})"
            self._append_if_new(names, name)
        return names

    @staticmethod
    def _append_if_new(names: list[str], name: str) -> None:
        """Append unless an equal name is listed, ignoring case and punctuation.

        lensfun's EXIF and English names often differ only in punctuation
        ("G5 X 4:3" and "G5 X (4:3)").
        """

        def comparison_key(text: str) -> str:
            return re.sub(r"[^a-z0-9]+", "", text.lower())

        if all(comparison_key(existing) != comparison_key(name) for existing in names):
            names.append(name)

    # -- lenses --------------------------------------------------------------

    def _read_lens(
        self, lens_element: ElementTree.Element, camera_names_by_mount: dict[str, list[str]]
    ) -> LensfunLens | None:
        distortion = self._shortest_focal_distortion(lens_element)
        crop_factor_text = lens_element.findtext("cropfactor")
        if distortion is None or crop_factor_text is None:
            return None

        mounts = [mount.text.strip() for mount in lens_element.findall("mount") if mount.text]
        camera_names: list[str] = []
        for mount in mounts:
            for camera_name in camera_names_by_mount.get(mount, []):
                self._append_if_new(camera_names, camera_name)

        return LensfunLens(
            maker=self._english_or_default_text(lens_element, "maker"),
            # The English model of a fixed lens is just "fixed lens"; the
            # default one is the name that identifies it.
            model=self._default_text(lens_element, "model"),
            mounts=mounts,
            camera_names=camera_names,
            lens_type=(lens_element.findtext("type") or DEFAULT_LENS_TYPE).strip().lower(),
            crop_factor=float(crop_factor_text),
            aspect_ratio=self._parse_aspect_ratio(lens_element.findtext("aspect-ratio")),
            distortion=distortion,
        )

    def _shortest_focal_distortion(self, lens_element: ElementTree.Element) -> LensfunDistortion | None:
        calibration = lens_element.find("calibration")
        if calibration is None:
            return None

        shortest: ElementTree.Element | None = None
        for distortion_element in calibration.findall("distortion"):
            if distortion_element.get("model") not in DISTORTION_PARAMETER_NAMES:
                # "none" or an unknown model: nothing to convert.
                continue
            focal = float(distortion_element.get("focal", "0"))
            if shortest is None or focal < float(shortest.get("focal", "0")):
                shortest = distortion_element
        if shortest is None:
            return None

        model = shortest.get("model")
        focal_length_mm = float(shortest.get("focal", "0"))
        # lensfun zero-initialises missing terms (memset in database.cpp).
        parameters = {name: float(shortest.get(name, "0")) for name in DISTORTION_PARAMETER_NAMES[model]}
        return LensfunDistortion(
            model=model,
            parameters=parameters,
            focal_length_mm=focal_length_mm,
            real_focal_length_mm=self._real_focal_length(calibration, focal_length_mm),
        )

    @staticmethod
    def _real_focal_length(calibration: ElementTree.Element, focal_length_mm: float) -> float | None:
        """The `<real-focal-length>` measured at exactly this focal length, if any."""
        for element in calibration.findall("real-focal-length"):
            if abs(float(element.get("focal", "0")) - focal_length_mm) < 1e-6:
                return float(element.get("real-focal"))
        return None

    @staticmethod
    def _parse_aspect_ratio(text: str | None) -> float:
        """Parse "4:3" or "1.333"; lensfun's default is 3:2."""
        if text is None or not text.strip():
            return DEFAULT_ASPECT_RATIO
        text = text.strip()
        if ":" in text:
            long_side, short_side = text.split(":", 1)
            return float(long_side) / float(short_side)
        return float(text)

    # -- multi-language text -------------------------------------------------

    @staticmethod
    def _default_text(element: ElementTree.Element, tag: str) -> str:
        """The text of the child without a `lang` attribute (lensfun's main value)."""
        for child in element.findall(tag):
            if child.get("lang") is None and child.text:
                return child.text.strip()
        return ""

    @staticmethod
    def _english_text(element: ElementTree.Element, tag: str) -> str:
        for child in element.findall(tag):
            if child.get("lang") == "en" and child.text:
                return child.text.strip()
        return ""

    def _english_or_default_text(self, element: ElementTree.Element, tag: str) -> str:
        return self._english_text(element, tag) or self._default_text(element, tag)
