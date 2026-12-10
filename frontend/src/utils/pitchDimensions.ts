import type { MatchResponse } from '../api/generated/model';
import { MatchResponsePitchType } from '../api/generated/model/matchResponsePitchType';
import futsalPlaceholder from '../assets/pitches/futsal-placeholder.svg';
import smallSidedPlaceholder from '../assets/pitches/small-sided-placeholder.svg';
import footballPlaceholder from '../assets/pitches/football-placeholder.svg';
import { PITCH_H, PITCH_W } from '../constants/pitch';

export type PitchDimensions = {
  lengthInMeters: number;
  widthInMeters: number;
  placeholderImage: string;
  // Football pitches keep the detailed hand-drawn markings; the other types
  // draw `placeholderImage` instead.
  isFootball: boolean;
};

// Space around the pitch inside the SVG viewBox / canvas, in metres.
const MARGIN_X = 3;
const MARGIN_Y = 2;

export const FOOTBALL_PITCH: PitchDimensions = {
  lengthInMeters: PITCH_W,
  widthInMeters: PITCH_H,
  placeholderImage: footballPlaceholder,
  isFootball: true,
};

const PLACEHOLDERS: Record<string, string> = {
  [MatchResponsePitchType.FUTSAL]: futsalPlaceholder,
  [MatchResponsePitchType.SMALL_SIDED]: smallSidedPlaceholder,
  [MatchResponsePitchType.FOOTBALL]: footballPlaceholder,
};

/** Pitch size and artwork for a match; matches without pitch fields are football 105 x 68. */
export function pitchDimensionsFor(match: MatchResponse): PitchDimensions {
  const { pitchType, pitchLengthInMeters, pitchWidthInMeters } = match;
  if (!pitchType || !pitchLengthInMeters || !pitchWidthInMeters) return FOOTBALL_PITCH;
  return {
    lengthInMeters: pitchLengthInMeters,
    widthInMeters: pitchWidthInMeters,
    placeholderImage: PLACEHOLDERS[pitchType] ?? footballPlaceholder,
    isFootball: pitchType === MatchResponsePitchType.FOOTBALL,
  };
}

/** The region shown by the 2D view: the pitch plus a margin on every side. */
export function pitchViewBox(pitch: PitchDimensions) {
  return {
    x: -MARGIN_X,
    y: -MARGIN_Y,
    width: pitch.lengthInMeters + 2 * MARGIN_X,
    height: pitch.widthInMeters + 2 * MARGIN_Y,
  };
}

const placeholderImageCache = new Map<string, HTMLImageElement>();

/** Cached image element for canvas drawing; check `.complete` before drawing it. */
export function getPlaceholderImage(pitch: PitchDimensions): HTMLImageElement {
  let image = placeholderImageCache.get(pitch.placeholderImage);
  if (!image) {
    image = new Image();
    image.src = pitch.placeholderImage;
    placeholderImageCache.set(pitch.placeholderImage, image);
  }
  return image;
}
