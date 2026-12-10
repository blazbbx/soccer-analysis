
// Pitch dimensions in metres (small-sided pitch proportions for the 105x68 view).
export const PITCH_W = 105;
export const PITCH_H = 68;

export const PENALTY_DEPTH = 16.5;
export const PENALTY_WIDTH = 40.32;
export const GOAL_DEPTH = 5.5;
export const GOAL_WIDTH = 18.32;
export const GOAL_POST_DEPTH = 2.44;
export const GOAL_POST_WIDTH = 7.32;
export const CENTER_R = 9.15;
export const PENALTY_SPOT = 11;
export const CORNER_R = 1;

export const PLAYER_RADIUS = 1.6;
export const BALL_RADIUS = 0.9;

// The visible area contains, beyond the pitch, the goals and some margin as well.
export const PITCH_VIEW = { x: -3, y: -2, w: PITCH_W + 6, h: PITCH_H + 4 } as const;

// The internal (logical) resolution of the 2D view. It is fixed, so that the display and the recording use the same image,
// and the normalized coordinates of the drawings do not depend on the screen size.
export const PX_PER_METER = 12;
export const PITCH_CANVAS = {
  width: PITCH_VIEW.w * PX_PER_METER,
  height: PITCH_VIEW.h * PX_PER_METER,
} as const;
