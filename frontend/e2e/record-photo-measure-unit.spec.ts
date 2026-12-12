import { expect, test } from "@playwright/test";

import {
  measurementMethodsFor,
  NO_ACCEPTED_MEASUREMENTS,
  rememberAcceptance
} from "@/components/forms/measurementMethods";
import {
  COLUMN_DECIMALS,
  DEFAULT_GRID_PITCH_ID,
  GRID_PITCHES,
  gridPitchById,
  gridSpan,
  proposalFor
} from "@/components/media/recordMeasure";
import type { MeasurementMethodMarker } from "@/lib/media";
import { measureBySameScale } from "@/lib/photoMeasure";

test.describe("counting grid squares into a reference length", () => {
  test("a metric sheet is 2.54 times a different answer, which is why the sheet is a stated choice", () => {
    expect(gridSpan("6", gridPitchById("CM_1"))).toMatchObject({ ok: true, length: 6, unit: "cm" });
    expect(gridSpan("6", gridPitchById("MM_5"))).toMatchObject({ ok: true, length: 30, unit: "mm" });
    expect(DEFAULT_GRID_PITCH_ID).toBe("IN_1");
    expect(GRID_PITCHES[0].id).toBe("IN_1");
  });
});

test("an object twice the length of a six-square reference measures 12 inches", () => {
  const reference = gridSpan("6", gridPitchById("IN_1"));
  expect(reference.ok).toBe(true);
  if (!reference.ok) return;

  const result = measureBySameScale({
    reference: { from: { x: 0, y: 0 }, to: { x: 600, y: 0 }, length: reference.length, unit: reference.unit },
    target: { from: { x: 0, y: 400 }, to: { x: 1200, y: 400 } },
    markSigmaPx: 2
  });
  expect(result.ok).toBe(true);
  if (!result.ok) return;
  expect(result.value).toBeCloseTo(12, 9);
  expect(result.unit).toBe("in");

  const proposal = proposalFor(result.value, result.uncertainty, result.unit, "in");
  expect(proposal.ok).toBe(true);
  if (!proposal.ok) return;
  expect(Number(proposal.text)).toBeCloseTo(12, 2);
  expect(Number(proposal.doubt)).toBeGreaterThan(0);
});

test("a millimetre reference still proposes inches, because the COLUMN's unit is what a box stores", () => {
  const proposal = proposalFor(254, 0.5, "mm", "in");
  expect(proposal.ok).toBe(true);
  if (!proposal.ok) return;
  expect(Number(proposal.text)).toBeCloseTo(10, 6);
  expect(proposal.unit).toBe("in");
});

test.describe("getting a measured value into a Decimal(10, 2) box", () => {
  test("a value quoted finer than the column holds is rounded to it, and says so", () => {
    const fine = proposalFor(4.2137, 0.0008, "in", "in");
    expect(fine.ok).toBe(true);
    if (!fine.ok) return;
    expect(fine.text).toBe("4.21");
    expect(fine.decimals).toBeLessThanOrEqual(COLUMN_DECIMALS);
    expect(fine.clamped).toBe(true);
  });
});

const GEOMETRY: MeasurementMethodMarker = { method: "PHOTO_GEOMETRY", technique: "SCALE" };

test.describe("what a save may still claim about a dimension", () => {
  test("an accepted reading left alone travels with its marker", () => {
    const accepted = rememberAcceptance(NO_ACCEPTED_MEASUREMENTS, "lengthInches", "6.25", GEOMETRY);
    expect(measurementMethodsFor(accepted, { lengthInches: "6.25" })).toEqual({ lengthInches: GEOMETRY });
  });

  test("typed over after acceptance, the marker is dropped — UNRECORDED is the honest answer", () => {
    const accepted = rememberAcceptance(NO_ACCEPTED_MEASUREMENTS, "lengthInches", "6.25", GEOMETRY);
    expect(measurementMethodsFor(accepted, { lengthInches: "7" })).toBeUndefined();
  });

  test("cleared after acceptance, the marker is dropped — and the save is not a 422", () => {
    const accepted = rememberAcceptance(NO_ACCEPTED_MEASUREMENTS, "heightInches", "3.50", GEOMETRY);
    expect(measurementMethodsFor(accepted, { heightInches: "" })).toBeUndefined();
    expect(measurementMethodsFor(accepted, { heightInches: "   " })).toBeUndefined();
  });

  test("a marker naming a column outside DIMENSION_FIELDS is never recorded at all", () => {
    const accepted = rememberAcceptance(NO_ACCEPTED_MEASUREMENTS, "height", "12", GEOMETRY);
    expect(accepted).toEqual({});
    expect(measurementMethodsFor(accepted, { height: "12" } as Record<string, string>)).toBeUndefined();
  });

  test("nothing accepted sends no key at all, not an empty object and not a null", () => {
    expect(measurementMethodsFor(NO_ACCEPTED_MEASUREMENTS, { lengthInches: "6.25" })).toBeUndefined();
    const body = JSON.stringify({
      lengthInches: 6.25,
      measurementMethods: measurementMethodsFor(NO_ACCEPTED_MEASUREMENTS, { lengthInches: "6.25" })
    });
    expect(body).toBe('{"lengthInches":6.25}');
  });
});
