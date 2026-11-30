import type {ProjectStratigraphy, StratigraphyUnit, TypeRef} from "./types";

// A Harris matrix of a project: each unit on a row by its stratigraphic order (the more recent above), synchronous
// units on the same row, in columns by a type of place (the sector the unit lies in) and in boxes by a type of
// containing unit (the structure it belongs to). A box can be folded into one tile.

export const NODE_WIDTH = 92;
export const NODE_HEIGHT = 30;
const CELL_WIDTH = NODE_WIDTH + 16;
const ROW_HEIGHT = 90;
// The gap between two rows, and how far below the upper row a link runs across it (clear of the boxes' title bars).
const ROW_GAP = ROW_HEIGHT - NODE_HEIGHT;
const CHANNEL = 14;
// The room a link takes on each row it crosses, between the tiles, so that it passes behind none.
const PASS_WIDTH = 16;
const HEADER_HEIGHT = 44;
const COLUMN_PADDING = 22;
const LANE_GAP = 26;
const COLUMN_GAP = 0;
const COLUMN_MIN_WIDTH = 160;
const BOX_PADDING = 10;
const BOX_HEADER = 22;
const SWEEPS = 6;

export interface HarrisOptions {
  // The type of place whose places are the columns; none: one column.
  columnType?: string | null;
  // The types of containing unit whose units are the boxes: a unit is in the box of its nearest containing unit of
  // one of them; none: no box.
  groupTypes?: readonly string[];
  // The boxes folded into one tile, by node id.
  collapsed?: ReadonlySet<string>;
}

export interface HarrisLabels {
  // The column of the units in no place of the column type.
  noColumn: (type: string) => string;
  // A folded box: its label and how many units it holds.
  folded: (label: string, count: number) => string;
}

export interface HarrisNode {
  id: string;
  kind: "unit" | "folded" | "box" | "column";
  x: number;
  y: number;
  width: number;
  height: number;
  label: string;
  // unit: the unit; folded and box: the containing unit.
  unitId?: string;
  // folded and box: how many linked units it holds.
  count?: number;
  // column: its place in the row of columns, for alternating tints.
  index?: number;
}

export interface Point {
  x: number;
  y: number;
}

export interface HarrisEdge {
  id: string;
  source: string;
  target: string;
  kind: "stratigraphy" | "synchronous";
  uncertain: boolean;
  label?: string;
  // The line drawn, at right angles: from the source to the target.
  points: Point[];
  // Where it crosses the rows between its ends: the x kept for it on each, by the row's top.
  via?: Point[];
  // An order another path of links already says (1 over 3 when 1 over 2 over 3): shown only with its unit's links.
  redundant?: boolean;
}

export interface HarrisLayout {
  nodes: HarrisNode[];
  edges: HarrisEdge[];
  // The types offered as columns and as boxes: those of the places and of the containing units there are.
  columnTypes: TypeRef[];
  groupTypes: TypeRef[];
}

const collator = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });
const byLabel = (a: { label: string }, b: { label: string }) => collator.compare(a.label, b.label);

export function layoutHarris(data: ProjectStratigraphy, labels: HarrisLabels, options: HarrisOptions = {}): HarrisLayout {
  const { columnType = null, groupTypes: grouping = [], collapsed = new Set<string>() } = options;
  const unitsById = new Map(data.units.map((u) => [u.id, u]));
  const placesById = new Map(data.places.map((p) => [p.id, p]));
  const linked = data.units.filter((u) => u.linked);
  const labelOf = (u: StratigraphyUnit) => u.label ?? u.id;

  // Columns: the nearest place of the column type, up from the unit's place.
  const columnTypeLabel = columnType ? data.places.find((p) => p.type?.id === columnType)?.type?.label ?? "" : "";
  const columnOf = new Map<string, { key: string; label: string }>();
  for (const u of linked) {
    if (!columnType) {
      columnOf.set(u.id, { key: "", label: "" });
      continue;
    }
    const place = nearest(u.placeId ? [u.placeId] : [], (id) => placesById.get(id)?.parentIds ?? [],
      (id) => placesById.get(id)?.type?.id === columnType);
    columnOf.set(u.id, place
      ? { key: place, label: placesById.get(place)?.label ?? place }
      : { key: "~none", label: labels.noColumn(columnTypeLabel) });
  }

  // Boxes: the nearest containing unit of a grouping type, one box per column it has units in.
  const boxOf = new Map<string, { id: string; parent: string; column: string }>();
  if (grouping.length) {
    const wanted = new Set(grouping);
    for (const u of linked) {
      const parent = nearest(u.parentIds, (id) => unitsById.get(id)?.parentIds ?? [], (id) => wanted.has(unitsById.get(id)?.type?.id ?? ""));
      if (!parent) continue;
      const column = columnOf.get(u.id)!.key;
      boxOf.set(u.id, { id: `box:${parent}:${column}`, parent, column });
    }
  }
  const boxSize = new Map<string, number>();
  for (const b of boxOf.values()) boxSize.set(b.id, (boxSize.get(b.id) ?? 0) + 1);

  // Each unit's tile. A folded box is laid out unfolded, then drawn as one tile where it is: folding moves nothing.
  const repOf = new Map<string, string>();
  const display = new Map<string, { id: string; label: string; column: string; lane: string; unitId: string }>();
  for (const u of linked) {
    const id = `unit:${u.id}`;
    repOf.set(u.id, id);
    display.set(id, { id, label: labelOf(u), column: columnOf.get(u.id)!.key, lane: boxOf.get(u.id)?.id ?? "", unitId: u.id });
  }

  // The order between units, from the more recent to the older.
  const orderLinks: Array<[string, string]> = [];
  for (const l of data.links) {
    const a = repOf.get(l.from);
    const b = repOf.get(l.to);
    if (l.kind === "stratigraphy" && a && b && a !== b) orderLinks.push([a, b]);
  }

  // Synchronous units share a row: one rank node for each set of them. A synchrony that contradicts the order (a unit
  // above another, both said synchronous with a third) joins nothing: its units keep the rows the order gives them.
  const root = new Map<string, string>();
  const find = (id: string): string => {
    let r = id;
    while (root.has(r) && root.get(r) !== r) r = root.get(r)!;
    root.set(id, r);
    return r;
  };
  for (const id of display.keys()) root.set(id, id);
  const syncLinks = data.links
    .filter((l) => l.kind === "synchronous")
    .map((l) => [repOf.get(l.from), repOf.get(l.to)] as const)
    .filter((p): p is readonly [string, string] => !!p[0] && !!p[1] && p[0] !== p[1]);
  const below = new Map<string, string[]>();
  for (const [a, b] of orderLinks) below.set(a, [...(below.get(a) ?? []), b]);
  const membersOf = new Map([...display.keys()].map((id) => [id, [id]]));
  const next = (r: string) => membersOf.get(r)!.flatMap((m) => (below.get(m) ?? []).map(find));
  for (const [a, b] of syncLinks) {
    const ra = find(a);
    const rb = find(b);
    if (ra === rb || reaches(ra, rb, next) || reaches(rb, ra, next)) continue;
    root.set(ra, rb);
    membersOf.set(rb, [...membersOf.get(rb)!, ...membersOf.get(ra)!]);
  }

  // The order between rank nodes.
  const successors = new Map<string, Set<string>>();
  for (const [a, b] of orderLinks) {
    const ra = find(a);
    const rb = find(b);
    if (ra === rb) continue;
    if (!successors.has(ra)) successors.set(ra, new Set());
    successors.get(ra)!.add(rb);
  }
  const rankNodes = [...new Set([...display.keys()].map(find))].sort((a, b) => collator.compare(display.get(a)!.label, display.get(b)!.label));

  // Each rank node as low as its more recent units push it: the longest path from the top, contradictory relations
  // (a cycle) left out of the count so that the rest still reads from top to bottom.
  const rank = longestPath(rankNodes, successors);

  // In a set of synchronous units, each next to those it is declared synchronous with, as far as a line allows.
  const sequence = new Map<string, number>();
  {
    const declared = new Map<string, string[]>();
    for (const [a, b] of syncLinks) {
      if (find(a) !== find(b)) continue;
      declared.set(a, [...(declared.get(a) ?? []), b]);
      declared.set(b, [...(declared.get(b) ?? []), a]);
    }
    const byLabelOf = (a: string, b: string) => collator.compare(display.get(a)!.label, display.get(b)!.label);
    const members = [...declared.keys()].sort((a, b) => (declared.get(a)!.length - declared.get(b)!.length) || byLabelOf(a, b));
    let i = 0;
    for (const start of members) {
      if (sequence.has(start)) continue;
      const stack = [start];
      while (stack.length) {
        const id = stack.pop()!;
        if (sequence.has(id)) continue;
        sequence.set(id, i++);
        stack.push(...[...declared.get(id)!].sort(byLabelOf).reverse().filter((n) => !sequence.has(n)));
      }
    }
  }

  // Edges between the tiles drawn: every link, once.
  const edges: HarrisEdge[] = [];
  const seen = new Set<string>();
  for (const l of data.links) {
    const a = repOf.get(l.from);
    const b = repOf.get(l.to);
    if (!a || !b || a === b) continue;
    const key = l.kind === "synchronous" ? `s:${[a, b].sort().join("|")}` : `o:${a}|${b}`;
    if (seen.has(key)) continue;
    seen.add(key);
    edges.push({ id: `edge:${key}`, source: a, target: b, kind: l.kind, uncertain: l.uncertain, label: l.type?.label, points: [] });
  }

  // Columns, then lanes in each: the units in no box first, then one lane per box.
  const columnKeys = [...new Set([...display.values()].map((d) => d.column))].sort((a, b) => {
    if (a === "~none") return 1;
    if (b === "~none") return -1;
    return collator.compare(placesById.get(a)?.label ?? a, placesById.get(b)?.label ?? b);
  });
  const lanesOf = new Map<string, string[]>();
  for (const d of display.values()) {
    const lanes = lanesOf.get(d.column) ?? [];
    if (!lanes.includes(d.lane)) lanes.push(d.lane);
    lanesOf.set(d.column, lanes);
  }
  for (const [column, lanes] of lanesOf) {
    lanesOf.set(column, lanes.sort((a, b) => (a === "" ? -1 : b === "" ? 1 : collator.compare(boxLabel(a), boxLabel(b)))));
  }
  function boxLabel(boxId: string): string {
    const parent = unitsById.get(boxId.split(":")[1]);
    return parent ? labelOf(parent) : boxId;
  }

  // The tiles of each lane on each row, ordered to cross as few links as can be.
  // A link down more than one row keeps a pass on each row between its ends, in its older unit's lane: the tiles
  // make room for it, so that it crosses the rows between them.
  const passRow = new Map<string, number>();
  const passesOf = new Map<string, string[]>();
  const rowOf = (id: string) => passRow.get(id) ?? rank.get(find(id)) ?? 0;
  const cells = new Map<string, string[]>();
  const cellKey = (d: { column: string; lane: string }, row: number) => `${d.column}\u0000${d.lane}\u0000${row}`;
  for (const d of [...display.values()].sort(byLabel)) {
    const key = cellKey(d, rowOf(d.id));
    cells.set(key, [...(cells.get(key) ?? []), d.id]);
  }
  // Each link's chain, from its more recent end down: what orders the rows.
  const chains: Array<[string, string]> = [];
  for (const e of edges) {
    // A synchrony runs from its upper end, when the order keeps its ends apart.
    const [top, bottom] = e.kind === "synchronous" && rowOf(e.target) < rowOf(e.source) ? [e.target, e.source] : [e.source, e.target];
    if (e.kind === "synchronous" && rowOf(top) === rowOf(bottom)) continue;
    const from = rowOf(top);
    const to = rowOf(bottom);
    let upper = top;
    const passes: string[] = [];
    for (let row = from + 1; row < to; row++) {
      const id = `pass:${e.id}:${row}`;
      passRow.set(id, row);
      passes.push(id);
      const key = cellKey(display.get(bottom)!, row);
      cells.set(key, [...(cells.get(key) ?? []), id]);
      chains.push([upper, id]);
      upper = id;
    }
    chains.push([upper, bottom]);
    if (passes.length) passesOf.set(e.id, passes);
  }
  const widthOf = (id: string) => (passRow.has(id) ? PASS_WIDTH : CELL_WIDTH);
  const cellWidth = (ids: string[]) => ids.reduce((sum, id) => sum + widthOf(id), 0);
  const laneWidth = new Map<string, number>();
  for (const [key, ids] of cells) {
    const lane = key.split("\u0000").slice(0, 2).join("\u0000");
    laneWidth.set(lane, Math.max(laneWidth.get(lane) ?? 0, cellWidth(ids)));
  }

  // The x of each lane, and of each column.
  const laneX = new Map<string, number>();
  const columns: HarrisNode[] = [];
  const maxRow = Math.max(0, ...rank.values());
  let x = 0;
  columnKeys.forEach((column, index) => {
    const start = x;
    let lx = start + COLUMN_PADDING;
    for (const lane of lanesOf.get(column) ?? []) {
      const key = `${column}\u0000${lane}`;
      laneX.set(key, lx + (lane ? BOX_PADDING : 0));
      lx += (laneWidth.get(key) ?? CELL_WIDTH) + (lane ? 2 * BOX_PADDING : 0) + LANE_GAP;
    }
    const width = Math.max(COLUMN_MIN_WIDTH, lx - LANE_GAP + COLUMN_PADDING - start);
    if (columnType) {
      const label = column === "~none" ? labels.noColumn(columnTypeLabel) : placesById.get(column)?.label ?? column;
      columns.push({ id: `column:${column}`, kind: "column", x: start, y: 0, width, height: HEADER_HEIGHT + (maxRow + 1) * ROW_HEIGHT + COLUMN_PADDING, label, index });
    }
    x = start + width + COLUMN_GAP;
  });

  // A tile's x, its left side; a pass's x, the line's.
  const position = new Map<string, number>();
  const place = () => {
    for (const [key, ids] of cells) {
      const [column, lane] = key.split("\u0000");
      const width = laneWidth.get(`${column}\u0000${lane}`) ?? CELL_WIDTH;
      let at = laneX.get(`${column}\u0000${lane}`)! + (width - cellWidth(ids)) / 2;
      for (const id of ids) {
        position.set(id, at);
        at += widthOf(id);
      }
    }
  };
  place();
  const centerOf = (id: string) => position.get(id)! + (passRow.has(id) ? 0 : NODE_WIDTH / 2);
  orderCells(cells, chains, find, centerOf, place, sequence);

  const nodes: HarrisNode[] = [...columns];
  const yOf = (row: number) => HEADER_HEIGHT + row * ROW_HEIGHT + (ROW_HEIGHT - NODE_HEIGHT) / 2;
  // Boxes behind their tiles.
  const members = new Map<string, string[]>();
  for (const d of display.values()) if (d.lane) members.set(d.lane, [...(members.get(d.lane) ?? []), d.id]);
  for (const [boxId, ids] of members) {
    const rows = ids.map(rowOf);
    const xs = ids.map((id) => position.get(id)!);
    const parent = boxId.split(":")[1];
    const left = Math.min(...xs) - BOX_PADDING;
    const top = yOf(Math.min(...rows)) - BOX_PADDING - BOX_HEADER;
    nodes.push({
      id: boxId, kind: "box", x: left, y: top,
      width: Math.max(...xs) + NODE_WIDTH + BOX_PADDING - left,
      height: yOf(Math.max(...rows)) + NODE_HEIGHT + BOX_PADDING - top,
      label: boxLabel(boxId), unitId: parent, count: ids.length,
    });
  }
  for (const d of display.values()) {
    nodes.push({ id: d.id, kind: "unit", x: position.get(d.id)!, y: yOf(rowOf(d.id)), width: NODE_WIDTH, height: NODE_HEIGHT, label: d.label, unitId: d.unitId });
  }

  for (const e of edges) {
    const passes = passesOf.get(e.id);
    if (passes) e.via = passes.map((id) => ({ x: position.get(id)!, y: yOf(passRow.get(id)!) }));
  }

  const folded = fold(nodes, edges, members, collapsed, labels);
  const byId = new Map(folded.nodes.map((n) => [n.id, n]));
  const tiles = folded.nodes.filter((n) => n.kind === "unit" || n.kind === "folded");
  for (const e of folded.edges) e.points = route(e, byId.get(e.source)!, byId.get(e.target)!, tiles);
  markRedundant(folded.edges);
  return { ...folded, columnTypes: typesOf(data.places), groupTypes: typesOf(containers(data)) };
}

// A link's line, at right angles. Down the order: from the bottom of the more recent tile, across the gap below it,
// down each row between on the pass kept for it, and into the top of the older tile. A synchrony: straight across
// between two tiles side by side, else over the row from the top of one to the top of the other.
function route(e: HarrisEdge, s: HarrisNode, t: HarrisNode, tiles: HarrisNode[]): Point[] {
  const center = (n: HarrisNode) => n.x + n.width / 2;
  if (e.kind === "synchronous" && s.y === t.y) {
    const [l, r] = s.x <= t.x ? [s, t] : [t, s];
    const between = tiles.some((n) => n.y === s.y && n.x > l.x && n.x < r.x);
    if (!between) return [{ x: l.x + l.width, y: l.y + l.height / 2 }, { x: r.x, y: r.y + r.height / 2 }];
    const over = l.y - 10;
    const from = l.x + (l.width * 3) / 4;
    const to = r.x + r.width / 4;
    return [{ x: from, y: l.y }, { x: from, y: over }, { x: to, y: over }, { x: to, y: r.y }];
  }
  // The upper end first (a synchrony between rows, or a contradictory order, may run the other way).
  const down = t.y > s.y;
  const [a, b] = down || e.kind === "stratigraphy" ? [s, t] : [t, s];
  const points: Point[] = [{ x: center(a), y: a.y + a.height }];
  if (b.y > a.y) {
    let x = center(a);
    for (const v of e.via ?? []) {
      if (v.y <= a.y || v.y >= b.y) continue;
      const y = v.y - ROW_GAP + CHANNEL;
      points.push({ x, y }, { x: v.x, y });
      x = v.x;
    }
    const y = b.y - ROW_GAP + CHANNEL;
    points.push({ x, y }, { x: center(b), y }, { x: center(b), y: b.y });
  } else {
    // Up: across the gap below the more recent tile, then up into the bottom of the older.
    const y = a.y + a.height + CHANNEL;
    points.push({ x: center(a), y }, { x: center(b), y }, { x: center(b), y: b.y + b.height });
  }
  return simplify(points);
}

export const HOP_RADIUS = 4;

export type Hop = { segment: number; x: number };

// An order is redundant when another path of orders leads from its source to its target.
function markRedundant(edges: HarrisEdge[]) {
  const below = new Map<string, HarrisEdge[]>();
  for (const e of edges) if (e.kind === "stratigraphy") below.set(e.source, [...(below.get(e.source) ?? []), e]);
  for (const e of edges) {
    if (e.kind !== "stratigraphy") continue;
    const seen = new Set([e.source]);
    const stack = (below.get(e.source) ?? []).filter((o) => o !== e).map((o) => o.target);
    let found = false;
    while (stack.length && !found) {
      const n = stack.pop()!;
      if (n === e.target) found = true;
      else if (!seen.has(n)) {
        seen.add(n);
        stack.push(...(below.get(n) ?? []).map((o) => o.target));
      }
    }
    if (found) e.redundant = true;
  }
}

// The bridges of the links drawn: where a link's stretch across crosses another's upright, neither at its end; by
// link id.
export function bridges(edges: Array<Pick<HarrisEdge, "id" | "points">>): Map<string, Hop[]> {
  const out = new Map<string, Hop[]>();
  const uprights: Array<{ edge: string; x: number; top: number; bottom: number }> = [];
  for (const e of edges) {
    for (let i = 1; i < e.points.length; i++) {
      const [p, q] = [e.points[i - 1], e.points[i]];
      if (p.x === q.x && p.y !== q.y) uprights.push({ edge: e.id, x: p.x, top: Math.min(p.y, q.y), bottom: Math.max(p.y, q.y) });
    }
  }
  for (const e of edges) {
    const hops: Hop[] = [];
    for (let i = 1; i < e.points.length; i++) {
      const [p, q] = [e.points[i - 1], e.points[i]];
      if (p.y !== q.y) continue;
      const [left, right] = [Math.min(p.x, q.x), Math.max(p.x, q.x)];
      const xs = new Set<number>();
      for (const u of uprights) {
        if (u.edge === e.id || u.x <= left + 2 * HOP_RADIUS || u.x >= right - 2 * HOP_RADIUS) continue;
        if (u.top < p.y - 1 && u.bottom > p.y + 1) xs.add(u.x);
      }
      // Bridges too close together make one.
      let last = -Infinity;
      for (const x of [...xs].sort((a, b) => a - b)) {
        if (x - last < 2 * HOP_RADIUS + 2) continue;
        hops.push({ segment: i - 1, x });
        last = x;
      }
    }
    if (hops.length) out.set(e.id, hops);
  }
  return out;
}

// Without repeated points, nor points in the middle of a straight line.
function simplify(points: Point[]): Point[] {
  const out: Point[] = [];
  for (const p of points) {
    const last = out[out.length - 1];
    if (last && last.x === p.x && last.y === p.y) continue;
    const before = out[out.length - 2];
    if (before && last && ((before.x === last.x && last.x === p.x) || (before.y === last.y && last.y === p.y))) out.pop();
    out.push(p);
  }
  return out;
}

// Each folded box drawn as one tile on its top row, as wide as the box, carrying its units' links.
function fold(nodes: HarrisNode[], edges: HarrisEdge[], members: Map<string, string[]>, collapsed: ReadonlySet<string>, labels: HarrisLabels) {
  const tileOf = new Map<string, string>();
  const out: HarrisNode[] = [];
  for (const n of nodes) {
    if (n.kind !== "box" || !collapsed.has(n.id)) continue;
    const id = `folded:${n.id}`;
    for (const m of members.get(n.id) ?? []) tileOf.set(m, id);
    out.push({
      id, kind: "folded", x: n.x, y: n.y + BOX_HEADER + BOX_PADDING, width: n.width, height: NODE_HEIGHT,
      label: labels.folded(n.label, n.count ?? 0), unitId: n.unitId, count: n.count,
    });
  }
  if (!tileOf.size) return { nodes, edges };
  const kept = nodes.filter((n) => !tileOf.has(n.id) && !(n.kind === "box" && collapsed.has(n.id)));
  const seen = new Set<string>();
  const folded: HarrisEdge[] = [];
  for (const e of edges) {
    const source = tileOf.get(e.source) ?? e.source;
    const target = tileOf.get(e.target) ?? e.target;
    if (source === target) continue;
    const key = e.kind === "synchronous" ? `s:${[source, target].sort().join("|")}` : `o:${source}|${target}`;
    if (seen.has(key)) continue;
    seen.add(key);
    folded.push(source === e.source && target === e.target ? e : { ...e, id: `edge:${key}`, source, target });
  }
  return { nodes: [...kept, ...out], edges: folded };
}

// The units above the linked ones: those a box can be made of.
function containers(data: ProjectStratigraphy): StratigraphyUnit[] {
  const byId = new Map(data.units.map((u) => [u.id, u]));
  const out = new Map<string, StratigraphyUnit>();
  const stack = data.units.filter((u) => u.linked).flatMap((u) => u.parentIds);
  while (stack.length) {
    const id = stack.pop()!;
    const u = byId.get(id);
    if (!u || out.has(id)) continue;
    out.set(id, u);
    stack.push(...u.parentIds);
  }
  return [...out.values()];
}

function typesOf(items: Array<{ type: TypeRef | null }>): TypeRef[] {
  const out = new Map<string, TypeRef>();
  for (const item of items) if (item.type && !out.has(item.type.id)) out.set(item.type.id, item.type);
  return [...out.values()].sort(byLabel);
}

// The nearest id matching, breadth first up from the starts.
function nearest(starts: string[], parents: (id: string) => string[], matches: (id: string) => boolean): string | undefined {
  const seen = new Set<string>();
  let level = [...starts];
  while (level.length) {
    const next: string[] = [];
    for (const id of [...level].sort(collator.compare)) {
      if (seen.has(id)) continue;
      seen.add(id);
      if (matches(id)) return id;
      next.push(...parents(id));
    }
    level = next;
  }
  return undefined;
}

// Each node's row: one below the lowest of the nodes above it. The links that close a cycle (contradictory relations)
// are found by a walk down from the top and left out, so that a cycle lifts nothing to the top.
function longestPath(nodes: string[], successors: Map<string, Set<string>>): Map<string, number> {
  const state = new Map<string, 1 | 2>();
  const kept = new Map<string, string[]>();
  const indegree = new Map(nodes.map((n) => [n, 0]));
  for (const targets of successors.values()) for (const t of targets) indegree.set(t, (indegree.get(t) ?? 0) + 1);
  const starts = [...nodes.filter((n) => indegree.get(n) === 0), ...nodes];
  for (const start of starts) {
    if (state.has(start)) continue;
    // An iterative depth-first walk: a link to a node still on the walk closes a cycle.
    const stack: Array<{ node: string; next: string[] }> = [{ node: start, next: [...(successors.get(start) ?? [])] }];
    state.set(start, 1);
    while (stack.length) {
      const top = stack[stack.length - 1];
      const t = top.next.shift();
      if (t === undefined) {
        state.set(top.node, 2);
        stack.pop();
        continue;
      }
      if (state.get(t) === 1) continue;
      kept.set(top.node, [...(kept.get(top.node) ?? []), t]);
      if (!state.has(t)) {
        state.set(t, 1);
        stack.push({ node: t, next: [...(successors.get(t) ?? [])] });
      }
    }
  }
  const remaining = new Map(nodes.map((n) => [n, 0]));
  for (const targets of kept.values()) for (const t of targets) remaining.set(t, (remaining.get(t) ?? 0) + 1);
  const rank = new Map(nodes.map((n) => [n, 0]));
  const queue = nodes.filter((n) => remaining.get(n) === 0);
  while (queue.length) {
    const n = queue.shift()!;
    for (const t of kept.get(n) ?? []) {
      rank.set(t, Math.max(rank.get(t)!, rank.get(n)! + 1));
      remaining.set(t, remaining.get(t)! - 1);
      if (remaining.get(t) === 0) queue.push(t);
    }
  }
  return rank;
}

// Whether a node leads to another, down the links.
function reaches(from: string, to: string, next: (n: string) => string[]): boolean {
  const seen = new Set([from]);
  const stack = [from];
  while (stack.length) {
    for (const n of next(stack.pop()!)) {
      if (n === to) return true;
      if (!seen.has(n)) {
        seen.add(n);
        stack.push(n);
      }
    }
  }
  return false;
}

// Orders each cell's tiles by the mean x of their neighbours, sweeping down then up, a few times.
function orderCells(
  cells: Map<string, string[]>,
  chains: Array<[string, string]>,
  find: (id: string) => string,
  centerOf: (id: string) => number,
  place: () => void,
  sequence: Map<string, number>,
) {
  const up = new Map<string, string[]>();
  const down = new Map<string, string[]>();
  for (const [upper, lower] of chains) {
    down.set(upper, [...(down.get(upper) ?? []), lower]);
    up.set(lower, [...(up.get(lower) ?? []), upper]);
  }
  const byRow = new Map<number, string[]>();
  for (const key of cells.keys()) {
    const row = Number(key.split("\u0000")[2]);
    byRow.set(row, [...(byRow.get(row) ?? []), key]);
  }
  const rows = [...byRow.keys()].sort((a, b) => a - b);
  const mean = (ids: string[] | undefined) => (ids?.length ? ids.reduce((s, id) => s + centerOf(id), 0) / ids.length : undefined);
  for (let sweep = 0; sweep < SWEEPS; sweep++) {
    const downward = sweep % 2 === 0;
    for (const row of downward ? rows : [...rows].reverse()) {
      for (const key of byRow.get(row)!) {
        const ids = cells.get(key)!;
        // Synchronous tiles side by side: a set of them sorts by the mean of its members.
        const weight = new Map<string, number>();
        for (const id of ids) weight.set(id, mean(downward ? up.get(id) : down.get(id)) ?? centerOf(id));
        const groupWeight = new Map<string, number[]>();
        for (const id of ids) groupWeight.set(find(id), [...(groupWeight.get(find(id)) ?? []), weight.get(id)!]);
        const keyOf = (id: string) => {
          const ws = groupWeight.get(find(id))!;
          return ws.reduce((s, w) => s + w, 0) / ws.length;
        };
        ids.sort((a, b) => keyOf(a) - keyOf(b) || collator.compare(find(a), find(b))
          || (sequence.get(a) ?? 0) - (sequence.get(b) ?? 0) || centerOf(a) - centerOf(b));
      }
      place();
    }
  }
}
