import { GrayF, Mask } from './buffers';
import { label } from './components';
import { GradientOp, gaussianBlur, gradients } from './convolve';
import { NOISE } from './spec.generated';
import { crossingOf, pruneSpurs } from './thinning';

const FILTERED_KINDS: ReadonlySet<string> = new Set(['TEXTURED', 'SMOOTH_OBJECT', 'PHOTOGRAPH']);

const OCTAVE = 1 << 23;

const VALLEY_REACH = 3;

export interface TextureOutcome {
  readonly mask: Mask;
  readonly dropped: number;
}

export function filters(kind: string | null): boolean {
  return kind !== null && FILTERED_KINDS.has(kind);
}

export function separate(skeleton: Mask, ink: Mask, gray: GrayF): TextureOutcome {
  const strengths = edgeStrengths(skeleton, ink, gray);
  const pixels = measuredPixels(strengths);
  const kept: TextureOutcome = { mask: skeleton, dropped: 0 };
  if (pixels.length < NOISE.textureMinPixels) return kept;
  const levels = lineLevels(strengths, pixels, skeleton.width, skeleton.height);
  const cut = textureCut(levels);
  if (cut === null) return kept;
  const weak = shortRuns(weakPixels(skeleton, pixels, levels, cut));
  if (weak === null) return kept;
  const mask = trimCuts(skeleton, weak);
  return { mask, dropped: label(skeleton.subtract(mask), 8).count };
}

export function describe(dropped: number): string {
  return (
    `Left out ${dropped === 1 ? '1 line' : `${dropped} lines`} as faint as the surface texture. ` +
    'Set "Ignore surface texture" to Off to trace every line.'
  );
}

function measuredPixels(strengths: Float32Array): Int32Array {
  let count = 0;
  for (let i = 0; i < strengths.length; i++) if (strengths[i] > 0) count++;
  const out = new Int32Array(count);
  let n = 0;
  for (let i = 0; i < strengths.length; i++) if (strengths[i] > 0) out[n++] = i;
  return out;
}

function edgeReach(ink: Mask, x: number, y: number): number {
  for (let reach: number = NOISE.textureReach; reach <= NOISE.textureReachMax; reach *= 2) {
    if (!isSolid(ink, x, y, reach)) return reach;
  }
  return 0;
}

function isSolid(ink: Mask, x: number, y: number, reach: number): boolean {
  for (let ny = Math.max(0, y - reach); ny <= Math.min(ink.height - 1, y + reach); ny++) {
    for (let nx = Math.max(0, x - reach); nx <= Math.min(ink.width - 1, x + reach); nx++) {
      const dx = nx - x;
      const dy = ny - y;
      if (dx * dx + dy * dy <= reach * reach && ink.data[ny * ink.width + nx] === 0) return false;
    }
  }
  return true;
}

function edgeStrengths(skeleton: Mask, ink: Mask, gray: GrayF): Float32Array {
  const w = gray.width;
  const h = gray.height;
  const g = gradients(gaussianBlur(gray, NOISE.textureBlurSigma), GradientOp.SCHARR);
  const gx = g.gx.data;
  const gy = g.gy.data;
  const out = new Float32Array(w * h);
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      if (skeleton.data[y * w + x] === 0) continue;
      const reach = edgeReach(ink, x, y);
      if (reach === 0) continue;
      let strongest: number = NOISE.textureFloor;
      for (let ny = Math.max(0, y - reach); ny <= Math.min(h - 1, y + reach); ny++) {
        for (let nx = Math.max(0, x - reach); nx <= Math.min(w - 1, x + reach); nx++) {
          const dx = nx - x;
          const dy = ny - y;
          if (dx * dx + dy * dy > reach * reach) continue;
          const j = ny * w + nx;
          const v = gx[j] * gx[j] + gy[j] * gy[j];
          if (v > strongest) strongest = v;
        }
      }
      out[y * w + x] = strongest;
    }
  }
  return out;
}

function lineLevels(strengths: Float32Array, pixels: Int32Array, w: number, h: number): Int32Array {
  const span = 2 * NOISE.textureWindow + 1;
  const near = new Int32Array(span * span);
  const values = new Float32Array(span * span);
  const seen = new Int32Array(w * h);
  const medians = new Float32Array(pixels.length);
  for (let k = 0; k < pixels.length; k++) {
    near[0] = pixels[k];
    seen[pixels[k]] = k + 1;
    let from = 0;
    let n = 1;
    for (let step = 0; step < NOISE.textureWindow && from < n; step++) {
      const until = n;
      for (; from < until; from++) {
        const y = (near[from] / w) | 0;
        const x = near[from] - y * w;
        for (let ny = Math.max(0, y - 1); ny <= Math.min(h - 1, y + 1); ny++) {
          for (let nx = Math.max(0, x - 1); nx <= Math.min(w - 1, x + 1); nx++) {
            const j = ny * w + nx;
            if (strengths[j] === 0 || seen[j] === k + 1) continue;
            seen[j] = k + 1;
            near[n++] = j;
          }
        }
      }
    }
    for (let i = 0; i < n; i++) values[i] = strengths[near[i]];
    medians[k] = values.subarray(0, n).sort()[n >> 1];
  }
  return new Int32Array(medians.buffer);
}

function textureCut(levels: Int32Array): number | null {
  const bins = NOISE.textureBins;
  let lo = levels[0];
  let hi = levels[0];
  for (let k = 1; k < levels.length; k++) {
    if (levels[k] < lo) lo = levels[k];
    if (levels[k] > hi) hi = levels[k];
  }
  const span = hi - lo;
  if (span < bins) return null;
  const counts = new Float64Array(bins);
  for (let k = 0; k < levels.length; k++) {
    counts[Math.min(bins - 1, Math.floor(((levels[k] - lo) * bins) / span))]++;
  }
  const split = otsuSplit(counts, levels.length);
  if (split.gap * span < NOISE.textureMinOctaves * OCTAVE * bins) return null;
  if (!hasValley(counts, split.bin)) return null;
  return lo + Math.ceil(((split.bin + 1) * span) / bins);
}

function otsuSplit(counts: Float64Array, total: number): { bin: number; gap: number } {
  let sum = 0;
  for (let b = 0; b < counts.length; b++) sum += b * counts[b];
  let below = 0;
  let belowSum = 0;
  let best = 0;
  let bin = 0;
  let gap = 0;
  for (let b = 0; b < counts.length - 1; b++) {
    below += counts[b];
    belowSum += b * counts[b];
    const above = total - below;
    if (below === 0 || above === 0) continue;
    const distance = (sum - belowSum) / above - belowSum / below;
    const spread = below * above * distance * distance;
    if (spread > best) {
      best = spread;
      bin = b;
      gap = distance;
    }
  }
  return { bin, gap };
}

function hasValley(counts: Float64Array, split: number): boolean {
  const smooth = new Float64Array(counts.length);
  for (let b = 0; b < counts.length; b++) {
    for (let k = -VALLEY_REACH; k <= VALLEY_REACH; k++) {
      if (b + k < 0 || b + k >= counts.length) continue;
      smooth[b] += (VALLEY_REACH + 1 - Math.abs(k)) * counts[b + k];
    }
  }
  let low = 0;
  for (let b = 1; b <= split; b++) if (smooth[b] > smooth[low]) low = b;
  let high = split + 1;
  for (let b = split + 2; b < smooth.length; b++) if (smooth[b] >= smooth[high]) high = b;
  let floor = smooth[low];
  for (let b = low; b <= high; b++) if (smooth[b] < floor) floor = smooth[b];
  return floor <= (1 - NOISE.textureMinValley) * Math.min(smooth[low], smooth[high]);
}

function weakPixels(skeleton: Mask, pixels: Int32Array, levels: Int32Array, cut: number): Mask {
  const weak = skeleton.blank();
  for (let k = 0; k < pixels.length; k++) if (levels[k] < cut) weak.data[pixels[k]] = 1;
  return weak;
}

function shortRuns(weak: Mask): Mask | null {
  const w = weak.width;
  const h = weak.height;
  const pieces = label(weak, 8);
  const breaks = new Int32Array(pieces.count + 1);
  let total = 0;
  let totalBreaks = 0;
  for (let i = 0; i < weak.data.length; i++) {
    if (weak.data[i] === 0) continue;
    total++;
    const y = (i / w) | 0;
    if (crossingOf(weak.data, w, h, i - y * w, y) === 2) continue;
    breaks[pieces.labels[i]]++;
    totalBreaks++;
  }
  if (total > NOISE.textureMaxRun * Math.max(1, totalBreaks)) return null;
  const out = weak.copy();
  for (let i = 0; i < out.data.length; i++) {
    if (out.data[i] === 0) continue;
    const piece = pieces.labels[i];
    if (pieces.area[piece] >= NOISE.textureLongRun * Math.max(1, breaks[piece])) out.data[i] = 0;
  }
  return out;
}

function trimCuts(skeleton: Mask, weak: Mask): Mask {
  const w = skeleton.width;
  const h = skeleton.height;
  const strong = skeleton.subtract(weak);
  const cuts = skeleton.blank();
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      if (weak.data[y * w + x] === 0) continue;
      for (let ny = Math.max(0, y - 1); ny <= Math.min(h - 1, y + 1); ny++) {
        for (let nx = Math.max(0, x - 1); nx <= Math.min(w - 1, x + 1); nx++) {
          cuts.data[ny * w + nx] = strong.data[ny * w + nx];
        }
      }
    }
  }
  return pruneSpurs(strong, NOISE.textureStub, undefined, cuts);
}
