import { expect, test } from "@playwright/test";
import {
  VERB_CUBIC,
  VERB_LINE,
  VERB_QUAD,
  buildSvg,
  shapePathData,
  type FlatGeometry,
  type GeometryStyle
} from "@/components/trace/geometryToSvg";

const INK: GeometryStyle = {
  stroke: 0xff000000,
  strokeWidth: 1.5,
  fill: null,
  fillRule: "EVENODD",
  cap: "ROUND",
  join: "ROUND",
  miterLimit: 4,
  opacity: 1
};

function geometryOf(
  coords: number[],
  verbs: number[],
  closed = 0,
  styleTable: readonly GeometryStyle[] = [INK]
): FlatGeometry {
  return {
    coords: new Float32Array(coords),
    verbs: new Uint8Array(verbs),
    verbStarts: new Uint32Array([0, verbs.length]),
    coordStarts: new Uint32Array([0, coords.length]),
    closed: new Uint8Array([closed]),
    styleTable,
    styleIndex: new Uint32Array([0])
  };
}

test.describe("shapePathData walks the flat arrays the worker actually sends", () => {
  test("a start point and three verb kinds", () => {
    const g = geometryOf([0, 0, 10, 0, 20, 0, 30, 0, 40, 0, 50, 0, 60, 0], [VERB_LINE, VERB_QUAD, VERB_CUBIC]);
    expect(shapePathData(g, 0, 2)).toBe("M0 0 L10 0 Q20 0 30 0 C40 0 50 0 60 0");
  });
});

test.describe("buildSvg follows engine/svgWriter.ts's own conventions", () => {

  test("a transparent document writes no background rectangle and an opaque one does", () => {
    const clear = buildSvg({
      geometry: geometryOf([0, 0, 1, 1], [VERB_LINE]),
      width: 10,
      height: 10,
      background: null
    }).svg;
    expect(clear).not.toContain("<rect");

    const white = buildSvg({
      geometry: geometryOf([0, 0, 1, 1], [VERB_LINE]),
      width: 10,
      height: 10,
      background: 0xffffffff
    }).svg;
    expect(white).toContain('<rect x="0" y="0"');
    expect(white).toContain('fill="#ffffff"');
  });

  test("a provenance note is written and cannot break the XML", () => {
    const { svg } = buildSvg(
      { geometry: geometryOf([0, 0, 1, 1], [VERB_LINE]), width: 10, height: 10, background: null },
      { provenanceNote: "Traced on the device -- from photo.jpg" }
    );
    const body = svg.slice(svg.indexOf("<!--") + 4, svg.indexOf("-->"));
    expect(body).toContain("Traced on the device");
    expect(body).not.toContain("--");
  });

  test("NOTHING IDENTIFYING reaches the file unless the caller put it there", () => {
    const { svg } = buildSvg({
      geometry: geometryOf([0, 0, 1, 1], [VERB_LINE]),
      width: 10,
      height: 10,
      background: null
    });
    expect(svg).not.toContain("<!--");
    expect(svg).not.toMatch(/\d{4}-\d{2}-\d{2}/);
  });
});
