"""Tests of the court-corner predictor that replaced the mock : the coordinate and order conversion, the fallback to the mean court and the deployed files.

Run (from python/ml/, CPU, standard library only):
    uv run python -m unittest tests.test_corner_predictor -v
"""
import hashlib
import json
import os
import unittest
from unittest import mock

import numpy as np

from config import config
from field_detection.corner_predictor import (
    CornerPredictor,
    MeanCourtPrior,
    MockCornerPredictor,
    UltralyticsCourtModel,
    load_corner_predictor,
)
from field_detection.court_canvas import MARGIN_FRAC, PAD_COLOR, margins

ML_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODELS_DIR = os.path.join(ML_DIR, "ml_models")

# A 200x100 frame: the margin is 100 px left/right and 50 px top/bottom, the canvas 400x200. This prior puts every corner exactly on
# the frame's own corner (canvas 100/300 of 400, 50/150 of 200), so the expected fallback values are easy to read.
FRAME_W, FRAME_H = 200, 100
PRIOR = MeanCourtPrior(np.array([[0.25, 0.25], [0.75, 0.25], [0.25, 0.75], [0.75, 0.75]]))  # zigzag P1 TL, P2 TR, P3 BL, P4 BR
PRIOR_CLOCKWISE = [(0, 0), (200, 0), (200, 100), (0, 100)]


class FakeModel:
    """Returns a fixed prediction (canvas pixels, zigzag order, confidences) and remembers the canvas it was given."""

    def __init__(self, xy, conf):
        self.prediction = None if xy is None else (np.array(xy, dtype=np.float32), np.array(conf, dtype=np.float32))
        self.canvases = []

    def predict(self, canvas):
        self.canvases.append(canvas)
        return self.prediction


# canvas pixels of P1 TL, P2 TR, P3 BL, P4 BR; minus the margin (100, 50) they are the frame pixels (20,20) (230,10) (10,120) (240,130)
CANVAS_XY = [(120, 70), (330, 60), (110, 170), (340, 180)]


def frame_image():
    return np.random.default_rng(0).integers(0, 256, (FRAME_H, FRAME_W, 3), dtype=np.uint8)


class CoordinatesAndOrder(unittest.TestCase):
    def test_canvas_pixels_become_frame_pixels_in_clockwise_order(self):
        predictor = CornerPredictor(FakeModel(CANVAS_XY, [0.9] * 4), PRIOR, 0.5)

        corners = predictor.predict_corners(frame_image())

        # zigzag P1 TL, P2 TR, P3 BL, P4 BR -> clockwise TL, TR, BR, BL: the last two swapped
        self.assertEqual(corners, [(20, 20), (230, 10), (240, 130), (10, 120)])
        self.assertEqual(predictor.last_sources, ["model"] * 4)

    def test_the_model_gets_the_frame_centred_on_the_padded_canvas(self):
        model = FakeModel(CANVAS_XY, [0.9] * 4)
        image = frame_image()

        CornerPredictor(model, PRIOR, 0.5).predict_corners(image)

        canvas = model.canvases[0]
        self.assertEqual(canvas.shape, (FRAME_H + 100, FRAME_W + 200, 3))
        self.assertTrue(np.array_equal(canvas[50:150, 100:300], image))  # the frame in the middle
        self.assertTrue((canvas[:50] == PAD_COLOR).all() and (canvas[:, :100] == PAD_COLOR).all())  # the grey margin

    def test_corners_beyond_the_frame_keep_their_negative_and_large_values(self):
        xy = [(30, 10), (390, 10), (30, 190), (390, 190)]  # canvas pixels: outside the frame on every side
        corners = CornerPredictor(FakeModel(xy, [0.9] * 4), PRIOR, 0.5).predict_corners(frame_image())

        self.assertEqual(corners, [(-70, -40), (290, -40), (290, 140), (-70, 140)])


class FallbackToTheMeanCourt(unittest.TestCase):
    def test_a_corner_below_the_confidence_threshold_is_the_mean_courts(self):
        predictor = CornerPredictor(FakeModel(CANVAS_XY, [0.9, 0.2, 0.9, 0.49]), PRIOR, 0.5)

        corners = predictor.predict_corners(frame_image())

        # P2 (top-right) and P4 (bottom-right) are not confident: they come from the mean court
        self.assertEqual(corners, [(20, 20), (200, 0), (200, 100), (10, 120)])
        self.assertEqual(predictor.last_sources, ["model", "mean_court", "mean_court", "model"])

    def test_a_confidence_exactly_at_the_threshold_is_accepted(self):
        predictor = CornerPredictor(FakeModel(CANVAS_XY, [0.5] * 4), PRIOR, 0.5)

        self.assertEqual(predictor.predict_corners(frame_image()), [(20, 20), (230, 10), (240, 130), (10, 120)])

    def test_no_detection_gives_the_mean_court(self):
        predictor = CornerPredictor(FakeModel(None, None), PRIOR, 0.5)

        self.assertEqual(predictor.predict_corners(frame_image()), PRIOR_CLOCKWISE)
        self.assertEqual(predictor.last_sources, ["mean_court"] * 4)

    def test_without_a_model_the_mean_court_alone_is_used(self):
        predictor = CornerPredictor(None, PRIOR, 0.5)

        self.assertEqual(predictor.predict_corners(frame_image()), PRIOR_CLOCKWISE)


class MeanCourt(unittest.TestCase):
    def test_it_is_scaled_by_the_canvas_and_shifted_by_the_margin(self):
        np.testing.assert_allclose(PRIOR.corners_in_frame(FRAME_W, FRAME_H), [[0, 0], [200, 0], [0, 100], [200, 100]])

    def test_the_canvas_size_is_the_frame_plus_the_margin_on_both_sides(self):
        for width, height in ((200, 100), (1921, 1081), (640, 360), (5120, 2880)):
            margin_x, margin_y = margins(width, height)
            prior = MeanCourtPrior(np.array([[0.0, 0.0], [1.0, 0.0], [0.0, 1.0], [1.0, 1.0]]))
            corners = prior.corners_in_frame(width, height)
            # the canvas corners (0,0) and (1,1) are the frame's (-margin) and (width + margin)
            np.testing.assert_allclose(corners[0], [-margin_x, -margin_y])
            np.testing.assert_allclose(corners[3], [width + margin_x, height + margin_y])

    def test_a_bad_mean_court_is_refused(self):
        with self.assertRaises(ValueError):
            MeanCourtPrior(np.zeros((3, 2)))
        with self.assertRaises(ValueError):
            MeanCourtPrior(np.array([[0.1, 0.1]] * 3 + [[float("nan"), 0.0]]))
        with self.assertRaises(ValueError):
            MeanCourtPrior(np.full((4, 2), 0.5), margin_frac=0.25)  # built for another canvas

    def test_the_shipped_mean_court_loads_and_matches_the_canvas(self):
        prior = MeanCourtPrior.load(os.path.join(MODELS_DIR, "court_mean_prior.json"))
        self.assertEqual(prior.canvas_normalised.shape, (4, 2))
        # all four corners inside the unit canvas, and the zigzag geometry: left < right, top < bottom
        self.assertTrue(((prior.canvas_normalised > 0) & (prior.canvas_normalised < 1)).all())
        left, right = prior.canvas_normalised[[0, 2], 0], prior.canvas_normalised[[1, 3], 0]
        self.assertTrue((left < right).all())
        self.assertTrue((prior.canvas_normalised[[0, 1], 1] < prior.canvas_normalised[[2, 3], 1]).all())


def sha256(path):
    with open(path, "rb") as f:
        data = f.read()
    if path.endswith(".json"):  # the manifest records the LF form; a Windows checkout may turn it into CRLF
        data = data.replace(b"\r\n", b"\n")
    return hashlib.sha256(data).hexdigest()


class DeployedFiles(unittest.TestCase):
    def setUp(self):
        with open(os.path.join(MODELS_DIR, "court_pose.manifest.json"), encoding="utf-8") as f:
            self.manifest = json.load(f)

    def test_the_weights_and_the_mean_court_are_the_ones_the_manifest_records(self):
        self.assertEqual(sha256(os.path.join(MODELS_DIR, "court_pose.pt")), self.manifest["weights"]["sha256"])
        self.assertEqual(sha256(os.path.join(MODELS_DIR, "court_mean_prior.json")), self.manifest["mean_court_prior"]["sha256"])

    def test_the_manifest_says_there_is_no_held_out_measurement(self):
        self.assertIsNone(self.manifest["evaluation"]["held_out_measurement_of_this_model"])
        self.assertIn("ESTIMATE", self.manifest["evaluation"]["note"])

    def test_the_inference_configuration_is_the_one_the_manifest_states(self):
        self.assertEqual(config.COURT_POSE_IMGSZ, self.manifest["inference"]["imgsz"])
        self.assertEqual(config.COURT_POSE_IMGSZ, self.manifest["recipe"]["imgsz"])
        self.assertEqual(MARGIN_FRAC, self.manifest["dataset"]["canvas"]["margin_frac"])


class Loading(unittest.TestCase):
    def test_missing_weights_give_the_mean_court_alone(self):
        with mock.patch.object(config, "COURT_POSE_MODEL_PATH", os.path.join(MODELS_DIR, "does-not-exist.pt")):
            predictor = load_corner_predictor()

        self.assertIsInstance(predictor, CornerPredictor)
        self.assertIsNone(predictor.model)

    def test_a_missing_mean_court_gives_the_old_mock(self):
        with mock.patch.object(config, "COURT_MEAN_PRIOR_PATH", os.path.join(MODELS_DIR, "does-not-exist.json")):
            predictor = load_corner_predictor()

        self.assertIsInstance(predictor, MockCornerPredictor)
        self.assertEqual(predictor.predict_corners(np.zeros((100, 200, 3), dtype=np.uint8)), [(30, 30), (170, 30), (170, 70), (30, 70)])

    def test_the_shipped_files_give_the_model(self):
        predictor = load_corner_predictor()

        self.assertIsInstance(predictor, CornerPredictor)
        self.assertIsInstance(predictor.model, UltralyticsCourtModel)
        self.assertEqual(predictor.kpt_conf, 0.5)


class PolygonWithCornersOutsideTheFrame(unittest.TestCase):
    """The corners may lie outside the frame; the zone used for the jersey-color suggestion and the object detection must still work."""

    def test_the_court_zone_classifies_players_with_corners_beyond_the_frame(self):
        import supervision as sv

        from util.court_zone import build_player_zone

        zone = build_player_zone([(-300, 500), (2300, 500), (2400, 1300), (-420, 1250)])  # the top edge crosses the frame at y = 500
        feet_outside = [900, 300, 1000, 450]  # bottom centre y = 450: above the court
        feet_inside = [900, 800, 1000, 950]
        self.assertEqual(list(zone.trigger(sv.Detections(xyxy=np.array([feet_outside, feet_inside], dtype=float)))), [False, True])


if __name__ == "__main__":
    unittest.main()
