import { expect, test } from "@playwright/test";
import { documentFrom } from "@/components/trace/geometryToDocument";
import {
  VERB_CUBIC,
  VERB_LINE,
  type FlatGeometry,
  type GeometryStyle,
  type SvgInput
} from "@/components/trace/geometryToSvg";
import { FillRule, LineCap, LineJoin } from "@/lib/trace/engine/path";

const INK: GeometryStyle = {
  stroke: 0xff101010,
  strokeWidth: 1.5,
  fill: null,
  fillRule: "EVENODD",
  cap: "ROUND",
  join: "ROUND",
  miterLimit: 4,
  opacity: 1
};

function drawing(): SvgInput {
  const geometry: FlatGeometry = {
    coords: new Float32Array([
      10, 10, 90, 10, 90, 90, 10, 90,
      20, 50, 40, 20, 60, 80, 80, 50
    ]),
    verbs: new Uint8Array([VERB_LINE, VERB_LINE, VERB_LINE, VERB_CUBIC]),
    verbStarts: new Uint32Array([0, 3, 4]),
    coordStarts: new Uint32Array([0, 8, 16]),
    closed: new Uint8Array([1, 0]),
    styleTable: [INK],
    styleIndex: new Uint32Array([0, 0])
  };
  return { geometry, width: 100, height: 100, background: null };
}

test.describe("geometryToDocument is the inverse of the worker's serializeGeometry", () => {
  test("every shape comes back, with its verbs and its closed flag", () => {
    const built = documentFrom(drawing());
    expect(built.shapesWritten).toBe(2);
    expect(built.truncationNote).toBeNull();
    const shapes = built.document.layers[0].shapes;
    expect(shapes).toHaveLength(2);
    expect(shapes[0].path.closed).toBe(true);
    expect(shapes[0].path.segments).toHaveLength(3);
    expect(shapes[1].path.closed).toBe(false);
    expect(shapes[1].path.segments).toHaveLength(1);
  });

  test("the worker's plain-string style enums are MAPPED, never cast", () => {
    const style = documentFrom(drawing()).document.layers[0].shapes[0].style;
    expect(style.cap).toBe(LineCap.ROUND);
    expect(style.join).toBe(LineJoin.ROUND);
    expect(style.fillRule).toBe(FillRule.EVENODD);
    expect(style.stroke).toBe(INK.stroke);
  });
});
