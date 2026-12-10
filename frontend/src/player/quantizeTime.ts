// The slow consumers (time display, slider) thus re-render only when the value really
// crosses a step, not at every frame.
export function quantizeTime(seconds: number, resolution: number): number {
  return resolution > 0 ? Math.floor(seconds / resolution) * resolution : seconds;
}
