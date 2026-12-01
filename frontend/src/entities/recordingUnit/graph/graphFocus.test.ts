import {describe, expect, it} from "vitest";
import {focusOf, nextHovered, nodeOfUnits, type FocusNodeData} from "./graphFocus";
import type {LayoutLink} from "./layout";
import type {RelationList, RelationRow} from "./types";

const node = (id: string, data: Partial<FocusNodeData> = {}) => ({ id, data: { label: id, kind: "unit" as const, ...data } });
const link = (source: string, target: string, kind: LayoutLink["kind"]): LayoutLink => ({ id: `${source}>${target}`, source, target, kind, phrase: kind, uncertain: false });
const row = (kind: RelationRow["kind"], id: string): RelationRow => ({ kind, unit: { resourceId: id, resourceType: "recording-units", label: `US ${id}` } });
const list = (data: RelationRow[], total = data.length): RelationList => ({ data, meta: { total, limit: 100, offset: 0 } });

describe("nextHovered", () => {
  it("takes the node entered, and lets go only of the one left", () => {
    expect(nextHovered(null, "a", true)).toBe("a");
    expect(nextHovered("a", "a", false)).toBeNull();
    expect(nextHovered("b", "a", false)).toBe("b");
  });
});

describe("nodeOfUnits", () => {
  it("reaches a unit shown twice at the center, then in the stratigraphy, then among the parent's units, then the children", () => {
    const map = nodeOfUnits([
      node("children:1", { unitId: "1", zone: "children" }),
      node("sameParent:1", { unitId: "1", sameParent: true }),
      node("synchronous:2", { unitId: "2", zone: "synchronous" }),
      node("children:2", { unitId: "2", zone: "children" }),
      node("unit:42", { unitId: "42", kind: "center" }),
      node("box:parent", { unitId: "9", kind: "box" }),
    ]);
    expect(Object.fromEntries(map)).toEqual({ 1: "sameParent:1", 2: "synchronous:2", 42: "unit:42" });
  });
});

describe("focusOf", () => {
  const nodes = [
    node("unit:42", { kind: "center", unitId: "42" }),
    node("children:2", { unitId: "2", zone: "children" }),
    node("anterior:3", { unitId: "3", zone: "anterior" }),
    node("synchronous:4", { unitId: "4", zone: "synchronous" }),
    node("box:parent", { kind: "box", unitId: "1", zone: "parents" }),
  ];
  const links = [
    link("unit:42", "children:2", "hierarchy"),
    link("anterior:3", "synchronous:4", "stratigraphy"),
    link("children:2", "anterior:3", "hierarchy"),
    link("children:2", "anterior:3", "stratigraphy"),
    link("synchronous:4", "anterior:3", "synchronous"),
    link("anterior:3", "synchronous:4", "synchronous"),
  ];

  it("has nothing to show without a unit under the pointer, nor for the center in the graph view", () => {
    expect(focusOf({ nodes, links }, null, true)).toBeNull();
    expect(focusOf({ nodes, links }, "unit:42", false)).toBeNull();
  });

  it("marks the unit, and the units it is related to by kind, the hierarchy over any other; a synchronous relation draws once", () => {
    const focus = focusOf({ nodes, links }, "anterior:3", false)!;

    expect(focus.label).toBe("anterior:3");
    expect(focus.links.filter((l) => l.kind === "synchronous")).toHaveLength(1);
    expect(Object.fromEntries(focus.nodes.map((n) => [n.id, n.data.focus]))).toEqual({
      "unit:42": undefined, "children:2": "hierarchy", "anterior:3": "self", "synchronous:4": "synchronous", "box:parent": undefined,
    });
  });

  it("boxes view: the center holding its children draws no arc to them", () => {
    const focus = focusOf({ nodes, links }, "unit:42", true)!;
    expect(focus.links).toEqual([]);
    expect(focus.offGraph).toBeNull();
  });

  it("boxes view, once read: draws the unit's relations the right way round and lists those off the graph", () => {
    const focus = focusOf({ nodes, links: [] }, "anterior:3", true, list([row("posterior", "4"), row("parents", "1"), row("anterior", "77")], 4), (k) => k)!;

    expect(focus.links.map((l) => [l.source, l.target, l.kind])).toEqual([["synchronous:4", "anterior:3", "stratigraphy"]]);
    expect(focus.offGraph!.absent.map((r) => r.unit.resourceId)).toEqual(["77"]);
    expect(focus.offGraph!.unread).toBe(1);
  });

  it("boxes view, the center once read: no arc, its relations off the graph only", () => {
    const focus = focusOf({ nodes, links }, "unit:42", true, list([row("children", "2"), row("anterior", "77")]), (k) => k)!;

    expect(focus.links).toEqual([]);
    expect(focus.offGraph!.absent.map((r) => r.unit.resourceId)).toEqual(["77"]);
  });
});
