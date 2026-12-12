import { expect, test } from "@playwright/test";

import {
  applyHomography,
  convertLength,
  measureByRectification,
  measureBySameScale,
  methodMarker,
  roundToUncertainty,
  type Homography,
  type Point
} from "@/lib/photoMeasure";

const TILT: Homography = [1.2, 0.15, 300, 0.05, 1.1, 250, 0.0004, 0.0002, 1];

const A4 = { width: 210, height: 297, unit: "mm" as const };

const A4_CORNERS: Point[] = [
  { x: 0, y: 0 },
  { x: A4.width, y: 0 },
  { x: A4.width, y: A4.height },
  { x: 0, y: A4.height }
];

function projectAll(h: Homography, points: Point[]): Point[] {
  return points.map((point) => applyHomography(h, point));
}

test.describe("photoMeasure — same-plane scale", () => {
  test("an exact scale of two returns exactly twice the reference length", () => {
    const result = measureBySameScale({
      reference: { from: { x: 100, y: 100 }, to: { x: 300, y: 100 }, length: 100, unit: "mm" },
      target: { from: { x: 100, y: 400 }, to: { x: 500, y: 400 } }
    });
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.value).toBe(200);
    expect(result.referencePixels).toBe(200);
    expect(result.targetPixels).toBe(400);
    expect(result.method).toBe("SCALE");
    expect(result.unit).toBe("mm");
  });
});

test.describe("photoMeasure — rectified (four-point) measurement", () => {
  test("a length measured across a known tilt comes back to a micron", () => {
    const worldFrom: Point = { x: 30, y: 40 };
    const worldTo: Point = { x: 150, y: 140 };
    const imaged = projectAll(TILT, A4_CORNERS);
    const [targetFrom, targetTo] = projectAll(TILT, [worldFrom, worldTo]);

    const result = measureByRectification({
      corners: [imaged[0], imaged[1], imaged[2], imaged[3]],
      rectangle: A4,
      target: { from: targetFrom, to: targetTo }
    });
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.method).toBe("RECTIFIED");
    expect(result.unit).toBe("mm");
    expect(result.value).toBeCloseTo(156.20499351813308, 6);
    expect(Number.isFinite(result.uncertainty)).toBe(true);
    expect(result.uncertainty).toBeGreaterThan(0);
  });

  test("collinear corners are refused with a reason and never with a number", () => {
    const result = measureByRectification({
      corners: [
        { x: 100, y: 100 },
        { x: 200, y: 100 },
        { x: 300, y: 100 },
        { x: 400, y: 100 }
      ],
      rectangle: A4,
      target: { from: { x: 120, y: 200 }, to: { x: 260, y: 260 } }
    });
    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.reason.length).toBeGreaterThan(20);
    expect(Object.prototype.hasOwnProperty.call(result, "value")).toBe(false);
  });

  test("corners marked in a crossing order are refused rather than folded", () => {
    const imaged = projectAll(TILT, A4_CORNERS);
    const result = measureByRectification({
      corners: [imaged[0], imaged[1], imaged[3], imaged[2]],
      rectangle: A4,
      target: { from: imaged[0], to: imaged[2] }
    });
    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.reason).toContain("order");
  });
});

test.describe("photoMeasure — refusals", () => {

  test("NaN and Infinity in, refusal out — never a finite-looking answer", () => {
    const poisoned = measureBySameScale({
      reference: { from: { x: Number.NaN, y: 0 }, to: { x: 200, y: 0 }, length: 100, unit: "mm" },
      target: { from: { x: 0, y: 50 }, to: { x: 400, y: 50 } }
    });
    expect(poisoned.ok).toBe(false);

    const infinite = measureByRectification({
      corners: [
        { x: 0, y: 0 },
        { x: Number.POSITIVE_INFINITY, y: 0 },
        { x: 400, y: 500 },
        { x: 0, y: 500 }
      ],
      rectangle: A4,
      target: { from: { x: 10, y: 10 }, to: { x: 20, y: 20 } }
    });
    expect(infinite.ok).toBe(false);
  });
});

test.describe("photoMeasure — proposing at an honest precision", () => {
  test("a value is rounded to the decimal place its own error bar reaches", () => {
    expect(roundToUncertainty(199.847123, 3.3541)).toEqual({ value: 200, decimals: 0 });
    expect(roundToUncertainty(19.98471, 0.335)).toEqual({ value: 20, decimals: 1 });
    expect(roundToUncertainty(19.98471, 0.0335)).toEqual({ value: 19.98, decimals: 2 });
    expect(roundToUncertainty(19.98471, 0.00335)).toEqual({ value: 19.985, decimals: 3 });
  });

  test("the rounded proposal survives the unit conversion into a record column", () => {
    const result = measureBySameScale({
      reference: { from: { x: 0, y: 0 }, to: { x: 200, y: 0 }, length: 100, unit: "mm" },
      target: { from: { x: 0, y: 50 }, to: { x: 400, y: 50 } },
      markSigmaPx: 3 / Math.SQRT2
    });
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    const asCm = convertLength(result.value, result.unit, "cm");
    const doubtCm = convertLength(result.uncertainty, result.unit, "cm");
    expect(asCm).not.toBeNull();
    expect(doubtCm).not.toBeNull();
    expect(asCm!).toBeCloseTo(20, 12);
    expect(doubtCm!).toBeCloseTo(0.33541019662496847, 12);
    expect(roundToUncertainty(asCm!, doubtCm!)).toEqual({ value: 20, decimals: 1 });
  });
});

test.describe("photoMeasure — units", () => {
  test("converts between the units a reference or a column can declare", () => {
    expect(convertLength(1, "m", "cm")).toBeCloseTo(100, 12);
    expect(convertLength(250, "mm", "cm")).toBeCloseTo(25, 12);
    expect(convertLength(1, "in", "mm")).toBeCloseTo(25.4, 12);
    expect(convertLength(30.48, "cm", "in")).toBeCloseTo(12, 12);
    expect(convertLength(7, "cm", "cm")).toBe(7);
  });
});

test.describe("photoMeasure — how the answer describes itself", () => {
  test("a scale measurement is PHOTO_GEOMETRY by the SCALE technique", () => {
    const result = measureBySameScale({
      reference: { from: { x: 100, y: 100 }, to: { x: 300, y: 100 }, length: 100, unit: "mm" },
      target: { from: { x: 100, y: 400 }, to: { x: 500, y: 400 } }
    });
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(methodMarker(result)).toEqual({ method: "PHOTO_GEOMETRY", technique: "SCALE" });
  });

  test("a rectified measurement is the SAME method and a different technique", () => {
    const imaged = projectAll(TILT, A4_CORNERS);
    const [targetFrom, targetTo] = projectAll(TILT, [
      { x: 30, y: 40 },
      { x: 150, y: 140 }
    ]);
    const result = measureByRectification({
      corners: [imaged[0], imaged[1], imaged[2], imaged[3]],
      rectangle: A4,
      target: { from: targetFrom, to: targetTo }
    });
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(methodMarker(result)).toEqual({ method: "PHOTO_GEOMETRY", technique: "RECTIFIED" });
  });
});
