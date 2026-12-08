import {describe, expect, it} from "vitest";
import {layoutBoxes} from "./boxLayout";
import type {LayoutLabels, LayoutNode} from "./layout";
import type {GraphLink, GraphUnitRef, GraphZone, RelationGraph} from "./types";

const labels: LayoutLabels = {
  zone: { parents: "P", children: "C", anterior: "A", synchronous: "S", posterior: "N", others: "O" },
  section: { hierarchy: "H", stratigraphy: "S" },
  notApplicable: "n/a",
  more: (count) => `+${count}`,
};

const ref = (id: string, extra: Partial<GraphUnitRef> = {}): GraphUnitRef => ({ resourceId: id, resourceType: "recording-units", label: `US ${id}`, ...extra });
const zone = (values: GraphUnitRef[], total = values.length): GraphZone => ({ values, total, complete: total === values.length });
const empty = zone([]);

function graph(over: Partial<RelationGraph>): RelationGraph {
  return { center: ref("42"), parents: empty, children: empty, anterior: empty, synchronous: empty, posterior: empty, others: empty, fields: { anterior: "-328", synchronous: "-330", posterior: "-329" }, ...over };
}

const layout = (g: RelationGraph, editable = false) => layoutBoxes(g, labels, { editable });
const strat = graph({ posterior: zone([ref("1")]), synchronous: zone([ref("2"), ref("3")]), anterior: zone([ref("4")]) });

const BOX_W = 140;
const find = (nodes: LayoutNode[], id: string) => nodes.find((n) => n.id === id)!;
const holds = (box: LayoutNode, tile: LayoutNode) =>
  box.x < tile.x && box.y < tile.y && box.x + box.width > tile.x + tile.width && box.y + box.height > tile.y + tile.height;

describe("layoutBoxes", () => {
  it("puts the more recent above, the synchronous on the sides and the older below", () => {
    const { nodes, links } = layout(strat);
    const find = (id: string) => nodes.find((n) => n.id === id)!;
    const center = find("unit:42");
    expect(find("posterior:1").y + find("posterior:1").height).toBeLessThan(center.y);
    expect(find("anterior:4").y).toBeGreaterThan(center.y + center.height);
    const sides = [find("synchronous:2"), find("synchronous:3")].map((n) => Math.sign(n.x + n.width / 2));
    expect(sides.sort()).toEqual([-1, 1]);
    // No line is drawn, but the relations with the center are there for the pointer.
    expect(links.filter((l) => l.source === "unit:42").map((l) => l.target).sort()).toEqual(["anterior:4", "posterior:1", "synchronous:2", "synchronous:3"]);
  });



  it("draws the children inside the center", () => {
    const { nodes } = layout(graph({ children: zone([ref("7"), ref("8")]) }));
    const center = nodes.find((n) => n.kind === "center")!;
    expect(center.container).toBe(true);
    for (const child of nodes.filter((n) => n.zone === "children" && n.kind === "unit")) {
      expect(child.x).toBeGreaterThanOrEqual(center.x);
      expect(child.x + child.width).toBeLessThanOrEqual(center.x + center.width);
      expect(child.y + child.height).toBeLessThanOrEqual(center.y + center.height);
    }
  });

  it("draws the first parent as a box around the center and the units it contains", () => {
    const links: GraphLink[] = [{ from: "10", to: "1", kind: "hierarchy" }];
    const { nodes } = layout({ ...strat, parents: zone([ref("10"), ref("11")]), links });
    const box = find(nodes, "box:parent");
    expect(box.unitId).toBe("10");
    expect(holds(box, find(nodes, "unit:42"))).toBe(true);
    expect(holds(box, find(nodes, "posterior:1"))).toBe(true);
    expect(find(nodes, "posterior:1").inParent).toBe(true);
    expect(holds(box, find(nodes, "anterior:4"))).toBe(false);
    expect(nodes.filter((n) => n.kind === "box")).toHaveLength(1);
  });

  it("draws the parent asked for, and the first when it is not one of the center's", () => {
    const links: GraphLink[] = [{ from: "11", to: "4", kind: "hierarchy" }];
    const g = { ...strat, parents: zone([ref("10"), ref("11")]), links };
    const shown = layoutBoxes(g, labels, { parent: "11" }).nodes;
    expect(find(shown, "box:parent").unitId).toBe("11");
    expect(holds(find(shown, "box:parent"), find(shown, "anterior:4"))).toBe(true);
    expect(find(layoutBoxes(g, labels, { parent: "99" }).nodes, "box:parent").unitId).toBe("10");
  });

  it("keeps the parent's units near the center, and marks those inside its box that aren't in it", () => {
    const posterior = zone([ref("1"), ref("2"), ref("3"), ref("5")]);
    const links: GraphLink[] = [{ from: "10", to: "5", kind: "hierarchy" }, { from: "10", to: "1", kind: "hierarchy" }];
    const { nodes } = layout({ ...strat, posterior, parents: zone([ref("10")]), links });
    const box = find(nodes, "box:parent");
    expect(holds(box, find(nodes, "posterior:1")) && holds(box, find(nodes, "posterior:5"))).toBe(true);
    for (const n of nodes.filter((t) => t.kind === "unit" && !t.inParent && t.zone !== "children")) {
      expect(!!n.outsideParent).toBe(holds(box, n));
    }
    expect(find(nodes, "anterior:4").outsideParent).toBeUndefined();
  });

  it("gives the parent's units the places nearest the center, and cuts through no tile", () => {
    const posterior = zone(["1", "2", "3", "5", "6", "7"].map((id) => ref(id)));
    const links: GraphLink[] = [{ from: "10", to: "7", kind: "hierarchy" }];
    {
      const { nodes } = layout({ ...strat, posterior, parents: zone([ref("10")]), links });
      const member = find(nodes, "posterior:7");
      const center = find(nodes, "unit:42");
      const gap = (n: LayoutNode) => Math.hypot(n.x + n.width / 2 - (center.x + center.width / 2), n.y + n.height / 2 - (center.y + center.height / 2));
      const others = nodes.filter((n) => n.zone === "posterior" && n.kind === "unit" && n.id !== member.id);
      expect(others.every((n) => gap(n) >= gap(member))).toBe(true);
      const box = find(nodes, "box:parent");
      for (const tile of nodes.filter((n) => n.kind === "unit" || n.kind === "center")) {
        const touches = box.x < tile.x + tile.width && box.x + box.width > tile.x && box.y < tile.y + tile.height && box.y + box.height > tile.y;
        if (touches) expect(holds(box, tile) ? "ok" : `${tile.id} cut`).toBe("ok");
      }
    }
  });

  it("keeps every unit not in the parent out of its box, each zone's in the parent inside", () => {
    const g = {
      ...strat,
      posterior: zone(["1", "5", "6", "7"].map((id) => ref(id))),
      synchronous: zone(["2", "3", "8"].map((id) => ref(id))),
      anterior: zone(["4", "9"].map((id) => ref(id))),
      parents: zone([ref("10")]),
      links: ["5", "3", "9"].map((to): GraphLink => ({ from: "10", to, kind: "hierarchy" })),
    };
    const { nodes } = layoutBoxes(g, labels, { editable: true, parentUnits: zone([ref("20")]) });
    const box = find(nodes, "box:parent");
    const touches = (n: LayoutNode) => box.x < n.x + n.width && box.x + box.width > n.x && box.y < n.y + n.height && box.y + box.height > n.y;
    for (const id of ["posterior:5", "synchronous:3", "anterior:9", "sameParent:20", "unit:42"]) expect(holds(box, find(nodes, id))).toBe(true);
    for (const id of ["posterior:1", "posterior:6", "posterior:7", "synchronous:2", "synchronous:8", "anterior:4"]) expect(touches(find(nodes, id))).toBe(false);
    // The titles: one per zone, on top of its frame — past the box above the center, in it below and beside.
    expect(touches(find(nodes, "zone:posterior"))).toBe(false);
    for (const id of ["zone:synchronous", "zone:anterior"]) expect(holds(box, find(nodes, id))).toBe(true);
    // One frame per zone, around its units in the parent and its others alike.
    const frame = find(nodes, "frame:strati:posterior");
    for (const id of ["posterior:5", "posterior:1", "posterior:7"]) expect(holds(frame, find(nodes, id))).toBe(true);
    expect(nodes.filter((n) => n.kind === "frame").map((n) => n.id).sort()).toEqual(["frame:strati:anterior", "frame:strati:posterior", "frame:strati:synchronous"]);
    expect(nodes.some((n) => n.outsideParent)).toBe(false);
  });

  it("puts a zone's title on its units outside the parent when none is in it", () => {
    const g = { ...strat, parents: zone([ref("10")]), links: [] };
    const { nodes } = layoutBoxes(g, labels, { editable: true });
    const box = find(nodes, "box:parent");
    const title = find(nodes, "zone:posterior");
    expect(title.y + title.height).toBeLessThan(box.y);
    expect(find(nodes, "posterior:1").y).toBeGreaterThan(title.y);
  });

  it("leaves an empty zone's title out of the box", () => {
    const g = graph({ parents: zone([ref("10")]) });
    const { nodes } = layoutBoxes(g, labels, { editable: true });
    const box = find(nodes, "box:parent");
    const touches = (n: LayoutNode) => box.x < n.x + n.width && box.x + box.width > n.x && box.y < n.y + n.height && box.y + box.height > n.y;
    for (const id of ["zone:synchronous", "zone:posterior", "zone:anterior"]) expect(touches(find(nodes, id))).toBe(false);
  });

  it("draws no box without a parent", () => {
    expect(layout(strat).nodes.some((n) => n.kind === "box")).toBe(false);
  });

  it("lines up the titles above and below the center, and tints each zone's frame", () => {
    const wide = { ...strat, posterior: zone([ref("1"), ref("5"), ref("6")]) };
    const { nodes } = layout(wide, true);
    const titles = ["zone:posterior", "zone:anterior"].map((id) => find(nodes, id));
    expect(titles[0].x).toBe(titles[1].x);
    expect(titles.every((n) => n.alignStart)).toBe(true);
    expect(nodes.filter((n) => n.kind === "frame" && n.tinted).length).toBeGreaterThanOrEqual(3);
    expect(nodes.some((n) => n.kind === "section")).toBe(false);
  });


  it("puts the parent's units with no relation to the center in its box, apart from those the graph shows", () => {
    const links: GraphLink[] = [{ from: "10", to: "1", kind: "hierarchy" }];
    const parentUnits = zone([ref("1"), ref("42"), ref("20"), ref("21")], 6);
    const { nodes } = layoutBoxes({ ...strat, parents: zone([ref("10")]), links }, labels, { parentUnits });
    const box = find(nodes, "box:parent");
    const same = nodes.filter((n) => n.sameParent);
    // 1 is in a zone already and 42 is the center: 20 and 21 remain, and "+2" for the two units not read.
    expect(same.map((n) => n.id)).toEqual(["sameParent:20", "sameParent:21", "more:sameParent"]);
    expect(find(nodes, "more:sameParent").label).toBe("+2");
    for (const n of same) expect(holds(box, n)).toBe(true);
    expect(nodes.some((n) => n.id === "zone:sameParent")).toBe(false);
    // On the center's level, left of it.
    const center = find(nodes, "unit:42");
    expect(find(nodes, "sameParent:20").x + BOX_W).toBeLessThan(center.x);
  });

  it("shows no parent's units without a parent", () => {
    const parentUnits = zone([ref("20")]);
    expect(layoutBoxes(strat, labels, { parentUnits }).nodes.some((n) => n.sameParent)).toBe(false);
  });
});

describe("layoutBoxes connectors", () => {
  it("draws upright lines to the posterior and anterior zones and double level ones to the synchronous", () => {
    const { nodes, connectors } = layout(strat);
    const center = find(nodes, "unit:42");
    const of = (id: string) => connectors.find((c) => c.id === id)!;
    expect(of("posterior").from.x).toBe(of("posterior").to.x);
    expect(of("posterior").to.y).toBe(center.y);
    expect(of("anterior").from.y).toBe(center.y + center.height);
    for (const id of ["synchronous", "synchronous-left"]) {
      expect(of(id).double).toBe(true);
      expect(of(id).from.y).toBe(of(id).to.y);
    }
  });

  it("draws them to empty zones too, writer or not", () => {
    for (const editable of [true, false]) {
      expect(layout(graph({}), editable).connectors.map((c) => c.id)).toEqual(["posterior", "anterior", "synchronous"]);
    }
  });
});

describe("layoutBoxes children stratigraphy", () => {
  it("lays the related children out in order inside the center, the others under them", () => {
    const links: GraphLink[] = [{ from: "7", to: "8", kind: "stratigraphy" }];
    const { nodes, childLines } = layout(graph({ children: zone([ref("7"), ref("8"), ref("9")]), links }));
    const center = find(nodes, "unit:42");
    expect(find(nodes, "children:7").y).toBeLessThan(find(nodes, "children:8").y);
    expect(find(nodes, "children:9").y).toBeGreaterThan(find(nodes, "children:8").y);
    for (const id of ["children:7", "children:8", "children:9"]) expect(holds(center, find(nodes, id))).toBe(true);
    expect(childLines).toMatchObject([{ source: "children:7", target: "children:8", double: false }]);
  });
});
