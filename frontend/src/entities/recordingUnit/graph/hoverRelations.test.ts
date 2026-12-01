import {describe, expect, it} from "vitest";
import {linkKey, splitHoverRelations, typeLabel} from "./hoverRelations";
import type {RelationList, RelationRow} from "./types";

const row = (kind: RelationRow["kind"], id: string, extra: Partial<RelationRow["unit"]> = {}): RelationRow =>
  ({ kind, unit: { resourceId: id, resourceType: "recording-units", label: `US ${id}`, ...extra } });
const list = (data: RelationRow[], total = data.length): RelationList => ({ data, meta: { total, limit: 100, offset: 0 } });

describe("splitHoverRelations", () => {
  const nodes = new Map([["42", "unit:42"], ["1", "posterior:1"], ["7", "sameParent:7"]]);

  it("draws the relations with units on the graph, from the parent or the more recent unit, and lists the others", () => {
    const result = splitHoverRelations("sameParent:7", list([
      row("anterior", "42", { qualifier: { concept: { label: "coupe" }, uncertain: true } }),
      row("posterior", "1"),
      row("synchronous", "99"),
      row("parents", "10"),
    ], 5), nodes, new Set(["10"]), (kind) => kind);
    expect(result.links.map((l) => [l.source, l.target, l.kind, l.label ?? null, l.uncertain])).toEqual([
      ["sameParent:7", "unit:42", "stratigraphy", "coupe", true],
      ["posterior:1", "sameParent:7", "stratigraphy", null, false],
    ]);
    // 10 is the parent drawn as the box: neither an arc nor off the graph.
    expect(result.absent.map((r) => r.unit.resourceId)).toEqual(["99"]);
    expect(result.unread).toBe(1);
  });

  it("runs a hierarchy link from the parent to the child", () => {
    const result = splitHoverRelations("unit:42", list([row("children", "1"), row("parents", "7")]), nodes, new Set(), (kind) => kind);
    expect(result.links.map((l) => [l.source, l.target, l.kind])).toEqual([
      ["unit:42", "posterior:1", "hierarchy"],
      ["sameParent:7", "unit:42", "hierarchy"],
    ]);
  });

  it("takes the center's relations in the zone of the relation when a unit shows in two", () => {
    const zoneNodes = new Set(["unit:42", "children:5", "anterior:5"]);
    const byUnit = new Map([["42", "unit:42"], ["5", "children:5"]]);
    const result = splitHoverRelations("unit:42", list([row("anterior", "5")]), byUnit, new Set(), (kind) => kind, zoneNodes);
    expect(result.links.map((l) => l.target)).toEqual(["anterior:5"]);
  });

  it("drops a type that only says the relation's kind again", () => {
    expect(typeLabel(row("anterior", "1", { qualifier: { concept: { label: "antérieur à" } } }), "Antérieur")).toBeUndefined();
    expect(typeLabel(row("synchronous", "1", { qualifier: { concept: { label: "Synchrone avec" } } }), "Synchrone")).toBeUndefined();
    expect(typeLabel(row("anterior", "1", { qualifier: { concept: { label: "coupe" } } }), "Antérieur")).toBe("coupe");
    const result = splitHoverRelations("unit:42", list([row("posterior", "1", { qualifier: { concept: { label: "postérieur à" } } })]), nodes, new Set(), () => "Postérieur");
    expect(result.links[0].label).toBeUndefined();
  });

  it("keys a synchronous relation the same from both ends, an ordered one not", () => {
    expect(linkKey({ source: "a", target: "b", kind: "synchronous" })).toBe(linkKey({ source: "b", target: "a", kind: "synchronous" }));
    expect(linkKey({ source: "a", target: "b", kind: "stratigraphy" })).not.toBe(linkKey({ source: "b", target: "a", kind: "stratigraphy" }));
  });
});
