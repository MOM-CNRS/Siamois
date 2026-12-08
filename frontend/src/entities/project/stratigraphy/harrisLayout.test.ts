import {describe, expect, it} from "vitest";
import {bridges, type HarrisLabels, type HarrisNode, layoutHarris} from "./harrisLayout";
import type {ProjectStratigraphy, StratigraphyLink, StratigraphyPlace, StratigraphyUnit} from "./types";

const labels: HarrisLabels = { noColumn: (type) => `no ${type}`, folded: (label, count) => `${label} (${count})` };

const SECTOR = { id: "s", label: "Secteur" };
const STRUCTURE = { id: "st", label: "Structure" };

const unit = (id: string, extra: Partial<StratigraphyUnit> = {}): StratigraphyUnit =>
  ({ id, label: `US ${id}`, type: null, placeId: null, parentIds: [], linked: true, ...extra });
const place = (id: string, extra: Partial<StratigraphyPlace> = {}): StratigraphyPlace =>
  ({ id, label: `P ${id}`, type: null, parentIds: [], ...extra });
const order = (from: string, to: string): StratigraphyLink => ({ from, to, kind: "stratigraphy", type: null, uncertain: false });
const sync = (from: string, to: string): StratigraphyLink => ({ from, to, kind: "synchronous", type: null, uncertain: false });

const data = (units: StratigraphyUnit[], links: StratigraphyLink[], places: StratigraphyPlace[] = []): ProjectStratigraphy => ({ units, places, links });
const node = (nodes: HarrisNode[], id: string) => nodes.find((n) => n.id === id)!;


// The segments of a layout's links that pass through a tile other than their ends, or not at right angles.
function badSegments(layout: { nodes: HarrisNode[]; edges: Array<{ id: string; source: string; target: string; points: Array<{ x: number; y: number }> }> }) {
  const tiles = layout.nodes.filter((n) => n.kind === "unit" || n.kind === "folded");
  const bad: string[] = [];
  for (const e of layout.edges) {
    for (let i = 1; i < e.points.length; i++) {
      const [p, q] = [e.points[i - 1], e.points[i]];
      if (p.x !== q.x && p.y !== q.y) bad.push(`${e.id} slanted`);
      const [l, r, t, b] = [Math.min(p.x, q.x), Math.max(p.x, q.x), Math.min(p.y, q.y), Math.max(p.y, q.y)];
      for (const n of tiles) {
        if (n.id === e.source || n.id === e.target) continue;
        if (l < n.x + n.width && r > n.x && t < n.y + n.height && b > n.y) bad.push(`${e.id} through ${n.id}`);
      }
    }
  }
  return bad;
}

describe("layoutHarris", () => {
  it("puts the more recent units above the older, the synchronous on one row", () => {
    const { nodes } = layoutHarris(data([unit("1"), unit("2"), unit("3"), unit("4")], [order("1", "2"), order("2", "3"), sync("3", "4")]), labels);
    const y = (id: string) => node(nodes, `unit:${id}`).y;
    expect(y("1")).toBeLessThan(y("2"));
    expect(y("2")).toBeLessThan(y("3"));
    expect(y("3")).toBe(y("4"));
  });

  it("places a unit below the lowest of the units above it", () => {
    const { nodes } = layoutHarris(data([unit("1"), unit("2"), unit("3")], [order("1", "2"), order("2", "3"), order("1", "3")]), labels);
    expect(node(nodes, "unit:3").y).toBeGreaterThan(node(nodes, "unit:2").y);
  });

  it("draws every link, even one another path implies", () => {
    const d = data([unit("1"), unit("2"), unit("3")], [order("1", "2"), order("2", "3"), order("1", "3")]);
    expect(layoutHarris(d, labels).edges).toHaveLength(3);
  });

  it("still lays out units whose relations contradict each other", () => {
    const { nodes } = layoutHarris(data([unit("1"), unit("2")], [order("1", "2"), order("2", "1")]), labels);
    expect(nodes.filter((n) => n.kind === "unit")).toHaveLength(2);
  });

  it("keeps the units below a cycle below the units above it", () => {
    // 2 and 3 contradict each other; 4 still hangs under them, 1 above them.
    const links = [order("1", "2"), order("2", "3"), order("3", "2"), order("3", "4")];
    const { nodes } = layoutHarris(data(["1", "2", "3", "4"].map((id) => unit(id)), links), labels);
    const y = (id: string) => node(nodes, `unit:${id}`).y;
    expect(y("1")).toBeLessThan(y("2"));
    expect(y("1")).toBeLessThan(y("3"));
    expect(y("4")).toBeGreaterThan(Math.max(y("2"), y("3")));
  });

  it("leaves on their rows the units of a synchrony that contradicts the order", () => {
    // 1 above 2, both said synchronous with 3: 3 joins one of them only, and 1 stays above 2.
    const links = [order("1", "2"), sync("1", "3"), sync("2", "3"), order("2", "4")];
    const { nodes, edges } = layoutHarris(data(["1", "2", "3", "4"].map((id) => unit(id)), links), labels);
    const y = (id: string) => node(nodes, `unit:${id}`).y;
    expect(y("1")).toBeLessThan(y("2"));
    expect(y("2")).toBeLessThan(y("4"));
    expect([y("1"), y("2")]).toContain(y("3"));
    expect(edges.filter((e) => e.kind === "synchronous")).toHaveLength(2);
  });

  it("puts each synchronous unit next to those it is declared synchronous with", () => {
    // A chain 1 = 2 = 3: 2 between the others, whatever the labels' order.
    const units = [unit("1", { label: "A" }), unit("2", { label: "C" }), unit("3", { label: "B" })];
    const { nodes } = layoutHarris(data(units, [sync("1", "2"), sync("2", "3")]), labels);
    const x = (id: string) => node(nodes, `unit:${id}`).x;
    expect(Math.min(x("1"), x("3")) < x("2") && x("2") < Math.max(x("1"), x("3"))).toBe(true);
  });

  it("draws every link at right angles, through no tile, long links on room kept between the tiles", () => {
    // 1 over 5 three rows down, past the units of the rows between; 2 = 3 = 4 with 2 = 4 across 3.
    const units = ["1", "2", "3", "4", "5", "6", "7", "8", "9"].map((id) => unit(id));
    const links = [order("1", "2"), order("1", "3"), order("1", "4"), order("2", "6"), order("3", "7"), order("4", "8"),
      order("6", "5"), order("7", "5"), order("1", "5"), order("1", "9"), order("8", "9"), sync("2", "3"), sync("3", "4"), sync("2", "4")];
    const layout = layoutHarris(data(units, links), labels);
    expect(badSegments(layout)).toEqual([]);
    const across = layout.edges.find((e) => e.id === "edge:s:unit:2|unit:4")!;
    expect(across.points.length).toBeGreaterThan(2);
    // Folded, still clear of the tiles.
    const boxed = data([...units.map((u) => (["2", "3", "6"].includes(u.id) ? { ...u, parentIds: ["B"] } : u)), unit("B", { type: STRUCTURE, linked: false })], links);
    const box = layoutHarris(boxed, labels, { groupTypes: ["st"] }).nodes.find((n) => n.kind === "box")!;
    expect(badSegments(layoutHarris(boxed, labels, { groupTypes: ["st"], collapsed: new Set([box.id]) }))).toEqual([]);
  });

  it("bridges a stretch across over another link's upright, not where links meet", () => {
    const hops = bridges([
      { id: "across", points: [{ x: 0, y: 50 }, { x: 100, y: 50 }, { x: 100, y: 90 }] },
      { id: "upright", points: [{ x: 40, y: 0 }, { x: 40, y: 100 }] },
      // Ends on the stretch: meets it, does not cross it.
      { id: "meets", points: [{ x: 70, y: 0 }, { x: 70, y: 50 }] },
    ]);
    expect(hops.get("across")).toEqual([{ segment: 0, x: 40 }]);
    expect(hops.has("upright")).toBe(false);
  });

  it("marks an order another path already says as redundant, and only it", () => {
    const { edges } = layoutHarris(data(["1", "2", "3"].map((id) => unit(id)), [order("1", "2"), order("2", "3"), order("1", "3")]), labels);
    expect(edges.filter((e) => e.redundant).map((e) => e.id)).toEqual(["edge:o:unit:1|unit:3"]);
  });

  it("makes a column of each place of the chosen type, up from the unit's place", () => {
    const places = [place("A", { type: SECTOR }), place("B", { type: SECTOR }), place("a1", { parentIds: ["A"] })];
    const units = [unit("1", { placeId: "a1" }), unit("2", { placeId: "B" }), unit("3")];
    const { nodes, columnTypes } = layoutHarris(data(units, [order("1", "2"), order("2", "3")], places), labels, { columnType: "s" });
    expect(columnTypes).toEqual([SECTOR]);
    const columns = nodes.filter((n) => n.kind === "column");
    expect(columns.map((c) => c.label)).toEqual(["P A", "P B", "no Secteur"]);
    const inColumn = (unitId: string, column: HarrisNode) => {
      const n = node(nodes, `unit:${unitId}`);
      return n.x >= column.x && n.x + n.width <= column.x + column.width;
    };
    expect(inColumn("1", columns[0]) && inColumn("2", columns[1]) && inColumn("3", columns[2])).toBe(true);
  });

  it("draws one column and none of its frame without a column type", () => {
    const { nodes } = layoutHarris(data([unit("1"), unit("2")], [order("1", "2")]), labels);
    expect(nodes.some((n) => n.kind === "column")).toBe(false);
  });

  it("boxes the units of each containing unit of the chosen type, apart from the others", () => {
    const units = [
      unit("1", { parentIds: ["10"] }), unit("2", { parentIds: ["10"] }), unit("3"), unit("4"),
      unit("10", { type: STRUCTURE, linked: false, label: "ST 10" }),
    ];
    const { nodes, groupTypes } = layoutHarris(data(units, [order("3", "1"), order("1", "2"), order("2", "4"), order("3", "4")]), labels, { groupTypes: ["st"] });
    expect(groupTypes).toEqual([STRUCTURE]);
    const box = node(nodes, "box:10:");
    expect(box.label).toBe("ST 10");
    const holds = (n: HarrisNode) => n.x >= box.x && n.y >= box.y && n.x + n.width <= box.x + box.width && n.y + n.height <= box.y + box.height;
    const overlaps = (n: HarrisNode) => n.x < box.x + box.width && n.x + n.width > box.x && n.y < box.y + box.height && n.y + n.height > box.y;
    expect(holds(node(nodes, "unit:1")) && holds(node(nodes, "unit:2"))).toBe(true);
    expect(overlaps(node(nodes, "unit:3")) || overlaps(node(nodes, "unit:4"))).toBe(false);
  });

  it("folds a box into one tile that carries its links", () => {
    const units = [unit("1", { parentIds: ["10"] }), unit("2", { parentIds: ["10"] }), unit("3"), unit("10", { type: STRUCTURE, linked: false, label: "ST 10" })];
    const { nodes, edges } = layoutHarris(data(units, [order("3", "1"), order("1", "2")]), labels, { groupTypes: ["st"], collapsed: new Set(["box:10:"]) });
    const folded = node(nodes, "folded:box:10:");
    expect(folded.label).toBe("ST 10 (2)");
    expect(nodes.some((n) => n.id === "unit:1" || n.kind === "box")).toBe(false);
    expect(edges.map((e) => `${e.source}>${e.target}`)).toEqual(["unit:3>folded:box:10:"]);
  });

  it("folds a box where it stands, moving no other tile", () => {
    const units = [unit("1", { parentIds: ["10"] }), unit("2", { parentIds: ["10"] }), unit("3"), unit("4"), unit("10", { type: STRUCTURE, linked: false, label: "ST 10" })];
    const d = data(units, [order("3", "1"), order("1", "2"), order("2", "4"), order("3", "4")]);
    const open = layoutHarris(d, labels, { groupTypes: ["st"] }).nodes;
    const shut = layoutHarris(d, labels, { groupTypes: ["st"], collapsed: new Set(["box:10:"]) }).nodes;
    const box = node(open, "box:10:");
    const tile = node(shut, "folded:box:10:");
    expect([tile.x, tile.width]).toEqual([box.x, box.width]);
    expect(tile.y).toBeGreaterThan(box.y);
    expect(tile.y + tile.height).toBeLessThanOrEqual(node(open, "unit:1").y + node(open, "unit:1").height);
    for (const id of ["unit:3", "unit:4"]) expect([node(shut, id).x, node(shut, id).y]).toEqual([node(open, id).x, node(open, id).y]);
  });

  it("groups by several types, each unit in the box of its nearest containing unit of one of them", () => {
    const FILL = { id: "f", label: "Comblement" };
    const units = [
      unit("1", { parentIds: ["10"] }), unit("2", { parentIds: ["11"] }), unit("3", { parentIds: ["12"] }),
      unit("10", { type: STRUCTURE, linked: false, label: "ST 10" }),
      unit("11", { type: FILL, linked: false, label: "C 11", parentIds: ["10"] }),
      unit("12", { type: null, linked: false, label: "X", parentIds: ["10"] }),
    ];
    const { nodes, groupTypes } = layoutHarris(data(units, [order("1", "2"), order("2", "3")]), labels, { groupTypes: ["st", "f"] });
    expect(groupTypes.map((g) => g.id).sort()).toEqual(["f", "st"]);
    expect(nodes.filter((n) => n.kind === "box").map((n) => `${n.label}:${n.count}`).sort()).toEqual(["C 11:1", "ST 10:2"]);
  });

  it("orders a row's tiles under the tiles they hang from", () => {
    // 1 and 2 on top; 4 under 2 and 3 under 1, though 3 sorts first by label the other way round.
    const units = [unit("1", { label: "B" }), unit("2", { label: "A" }), unit("3", { label: "C" }), unit("4", { label: "D" })];
    const { nodes } = layoutHarris(data(units, [order("1", "4"), order("2", "3")]), labels);
    const x = (id: string) => node(nodes, `unit:${id}`).x;
    expect(Math.sign(x("1") - x("2"))).toBe(Math.sign(x("4") - x("3")));
  });
});

describe("layoutHarris shared routes", () => {
  it("runs the links of a lane crossing a row down one line, whatever their ends", () => {
    const links = [order("a", "b"), order("b", "c"), order("c", "z"), order("c", "w"), order("x", "z"), order("y", "w"), order("a", "x"), order("a", "y")];
    const layout = layoutHarris(data(["a", "b", "c", "w", "x", "y", "z"].map((id) => unit(id)), links), labels);
    const via = (source: string, target: string) => layout.edges.find((e) => e.source === `unit:${source}` && e.target === `unit:${target}`)!.via!;
    expect(via("x", "z")).toHaveLength(1);
    expect(via("x", "z")).toEqual(via("y", "w"));
    expect(badSegments(layout)).toEqual([]);
  });

  it("runs the links to the same unit down one line across the rows between", () => {
    const links = [order("a", "b"), order("b", "c"), order("c", "z"), order("x", "z"), order("y", "z"), order("a", "x"), order("a", "y")];
    const layout = layoutHarris(data(["a", "b", "c", "x", "y", "z"].map((id) => unit(id)), links), labels);
    const via = (source: string) => layout.edges.find((e) => e.source === `unit:${source}` && e.target === "unit:z")!.via!;
    expect(via("x")).toHaveLength(1);
    expect(via("x")).toEqual(via("y"));
    expect(badSegments(layout)).toEqual([]);
  });
});
