import type {ProjectStratigraphy, StratigraphyLink, StratigraphyPlace, StratigraphyUnit, TypeRef} from "./types";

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

type Pair = [string, string];
type PlacesById = Map<string, StratigraphyPlace>;
type UnitsById = Map<string, StratigraphyUnit>;
type Order = (a: string, b: string) => number;

interface Tile {
  id: string;
  label: string;
  column: string;
  lane: string;
  unitId: string;
}

interface ColumnHeader {
  height: number;
  label: (column: string) => string;
}

const NO_COLUMN = "~none";
// Separates a cell key's parts: its column, its lane and its row.
const SEP = "\u0000";

const labelOf = (u: StratigraphyUnit) => u.label ?? u.id;
const cellKey = (d: { column: string; lane: string }, row: number) => `${d.column}${SEP}${d.lane}${SEP}${row}`;
const laneOfCell = (key: string) => key.split(SEP).slice(0, 2).join(SEP);
const yOf = (row: number) => HEADER_HEIGHT + row * ROW_HEIGHT + (ROW_HEIGHT - NODE_HEIGHT) / 2;

export function layoutHarris(data: ProjectStratigraphy, labels: HarrisLabels, options: HarrisOptions = {}): HarrisLayout {
  const { columnType = null, groupTypes: grouping = [], collapsed = new Set<string>() } = options;
  const unitsById: UnitsById = new Map(data.units.map((u) => [u.id, u]));
  const placesById: PlacesById = new Map(data.places.map((p) => [p.id, p]));
  const linked = data.units.filter((u) => u.linked);

  // Columns: the nearest place of the column type, up from the unit's place. Boxes: the nearest containing unit of a
  // grouping type, one box per column it has units in.
  const columnOf = columnsOf(linked, placesById, columnType);
  const boxOf = boxesOf(linked, unitsById, grouping, columnOf);

  // Each unit's tile. A folded box is laid out unfolded, then drawn as one tile where it is: folding moves nothing.
  const repOf = new Map<string, string>();
  const display = new Map<string, Tile>();
  for (const u of linked) {
    const id = `unit:${u.id}`;
    repOf.set(u.id, id);
    display.set(id, { id, label: labelOf(u), column: columnOf.get(u.id)!, lane: boxOf.get(u.id) ?? "", unitId: u.id });
  }

  // The order between units, from the more recent to the older; synchronous units share a row (one rank node each).
  const orderLinks = linkPairs(data.links, repOf, "stratigraphy");
  const syncLinks = linkPairs(data.links, repOf, "synchronous");
  const find = syncGroups([...display.keys()], orderLinks, syncLinks);
  const byLabelOf: Order = (a, b) => collator.compare(display.get(a)!.label, display.get(b)!.label);
  const rankNodes = [...new Set([...display.keys()].map(find))].sort(byLabelOf);

  // Each rank node as low as its more recent units push it: the longest path from the top, contradictory relations
  // (a cycle) left out of the count so that the rest still reads from top to bottom.
  const rank = longestPath(rankNodes, rankSuccessors(orderLinks, find));
  const sequence = syncSequence(syncLinks, find, byLabelOf);
  const edges = edgesOf(data.links, repOf);

  // Columns, then lanes in each: the units in no box first, then one lane per box.
  const boxLabel = (boxId: string) => boxLabelOf(boxId, unitsById);
  const columnKeys = [...new Set([...display.values()].map((d) => d.column))].sort((a, b) => compareColumns(a, b, placesById));
  const lanesOf = lanesByColumn(display, boxLabel);

  // The tiles of each lane on each row, ordered to cross as few links as can be.
  const passRow = new Map<string, number>();
  const rowOf = (id: string) => passRow.get(id) ?? rank.get(find(id)) ?? 0;
  const cells = unitCells(display, rowOf);
  const { chains, passesOf } = addPasses(edges, display, cells, passRow, rowOf);
  const laneWidth = laneWidths(cells, passRow);

  // The x of each lane, and of each column.
  const maxRow = Math.max(0, ...rank.values());
  const noColumn = labels.noColumn(columnTypeLabelOf(data, columnType));
  const header: ColumnHeader | null = columnType
    ? { height: HEADER_HEIGHT + (maxRow + 1) * ROW_HEIGHT + COLUMN_PADDING, label: (c) => columnLabel(c, placesById, noColumn) }
    : null;
  const { laneX, columns } = placeColumns(columnKeys, lanesOf, laneWidth, header);

  // A tile's x, its left side; a pass's x, the line's.
  const position = new Map<string, number>();
  const place = () => placeCells(cells, passRow, laneWidth, laneX, position);
  place();
  const centerOf = (id: string) => position.get(id)! + (passRow.has(id) ? 0 : NODE_WIDTH / 2);
  orderCells(cells, chains, find, centerOf, place, sequence);

  // Boxes behind their tiles.
  const { members, boxes } = boxNodes(display, rowOf, position, boxLabel);
  const nodes: HarrisNode[] = [...columns, ...boxes];
  for (const d of display.values()) {
    nodes.push({ id: d.id, kind: "unit", x: position.get(d.id)!, y: yOf(rowOf(d.id)), width: NODE_WIDTH, height: NODE_HEIGHT, label: d.label, unitId: d.unitId });
  }
  attachPasses(edges, passesOf, position, passRow);

  const folded = fold(nodes, edges, members, collapsed, labels);
  const byId = new Map(folded.nodes.map((n) => [n.id, n]));
  const tiles = folded.nodes.filter((n) => n.kind === "unit" || n.kind === "folded");
  for (const e of folded.edges) e.points = route(e, byId.get(e.source)!, byId.get(e.target)!, tiles);
  markRedundant(folded.edges);
  return { ...folded, columnTypes: typesOf(data.places), groupTypes: typesOf(containers(data)) };
}

function push<K, V>(map: Map<K, V[]>, key: K, value: V) {
  map.set(key, [...(map.get(key) ?? []), value]);
}

// The key of a link between two tiles: a synchrony the same either way.
function linkKey(kind: HarrisEdge["kind"], a: string, b: string): string {
  if (kind !== "synchronous") return `o:${a}|${b}`;
  const [first, second] = a < b ? [a, b] : [b, a];
  return `s:${first}|${second}`;
}

function columnTypeLabelOf(data: ProjectStratigraphy, columnType: string | null): string {
  if (!columnType) return "";
  return data.places.find((p) => p.type?.id === columnType)?.type?.label ?? "";
}

function columnLabel(column: string, placesById: PlacesById, noColumn: string): string {
  if (column === NO_COLUMN) return noColumn;
  return placesById.get(column)?.label ?? column;
}

// Each unit's column: the nearest place of the column type, up from its place; "" when there are no columns.
function columnsOf(linked: StratigraphyUnit[], placesById: PlacesById, columnType: string | null): Map<string, string> {
  const columnOf = new Map<string, string>();
  for (const u of linked) {
    if (!columnType) {
      columnOf.set(u.id, "");
      continue;
    }
    const place = nearest(u.placeId ? [u.placeId] : [], (id) => placesById.get(id)?.parentIds ?? [],
      (id) => placesById.get(id)?.type?.id === columnType);
    columnOf.set(u.id, place ?? NO_COLUMN);
  }
  return columnOf;
}

// Each unit's box: its nearest containing unit of a grouping type, in its column.
function boxesOf(linked: StratigraphyUnit[], unitsById: UnitsById, grouping: readonly string[],
                 columnOf: Map<string, string>): Map<string, string> {
  const boxOf = new Map<string, string>();
  const wanted = new Set(grouping);
  if (!wanted.size) return boxOf;
  for (const u of linked) {
    const parent = nearest(u.parentIds, (id) => unitsById.get(id)?.parentIds ?? [], (id) => wanted.has(unitsById.get(id)?.type?.id ?? ""));
    if (parent) boxOf.set(u.id, `box:${parent}:${columnOf.get(u.id)}`);
  }
  return boxOf;
}

function boxLabelOf(boxId: string, unitsById: UnitsById): string {
  const parent = unitsById.get(boxId.split(":")[1]);
  return parent ? labelOf(parent) : boxId;
}

// The links of a kind between two different tiles.
function linkPairs(links: StratigraphyLink[], repOf: Map<string, string>, kind: StratigraphyLink["kind"]): Pair[] {
  const out: Pair[] = [];
  for (const l of links) {
    if (l.kind !== kind) continue;
    const a = repOf.get(l.from);
    const b = repOf.get(l.to);
    if (a && b && a !== b) out.push([a, b]);
  }
  return out;
}

// Synchronous units share a row: one rank node for each set of them, found by `find`. A synchrony that contradicts the
// order (a unit above another, both said synchronous with a third) joins nothing: its units keep the rows the order
// gives them.
function syncGroups(ids: string[], orderLinks: Pair[], syncLinks: Pair[]): (id: string) => string {
  const root = new Map(ids.map((id) => [id, id]));
  const find = (id: string): string => {
    let r = id;
    while (root.has(r) && root.get(r) !== r) r = root.get(r)!;
    root.set(id, r);
    return r;
  };
  const below = new Map<string, string[]>();
  for (const [a, b] of orderLinks) push(below, a, b);
  const membersOf = new Map(ids.map((id) => [id, [id]]));
  const next = (r: string) => membersOf.get(r)!.flatMap((m) => (below.get(m) ?? []).map(find));
  for (const [a, b] of syncLinks) {
    const ra = find(a);
    const rb = find(b);
    if (ra === rb || reaches(ra, rb, next) || reaches(rb, ra, next)) continue;
    root.set(ra, rb);
    membersOf.set(rb, [...membersOf.get(rb)!, ...membersOf.get(ra)!]);
  }
  return find;
}

// The order between rank nodes.
function rankSuccessors(orderLinks: Pair[], find: (id: string) => string): Map<string, Set<string>> {
  const successors = new Map<string, Set<string>>();
  for (const [a, b] of orderLinks) {
    const ra = find(a);
    const rb = find(b);
    if (ra === rb) continue;
    const targets = successors.get(ra) ?? new Set<string>();
    targets.add(rb);
    successors.set(ra, targets);
  }
  return successors;
}

// In a set of synchronous units, each next to those it is declared synchronous with, as far as a line allows.
function syncSequence(syncLinks: Pair[], find: (id: string) => string, byLabelOf: Order): Map<string, number> {
  const declared = new Map<string, string[]>();
  for (const [a, b] of syncLinks) {
    if (find(a) !== find(b)) continue;
    push(declared, a, b);
    push(declared, b, a);
  }
  const members = [...declared.keys()].sort((a, b) => (declared.get(a)!.length - declared.get(b)!.length) || byLabelOf(a, b));
  const sequence = new Map<string, number>();
  for (const start of members) {
    if (!sequence.has(start)) walkSequence(start, declared, byLabelOf, sequence);
  }
  return sequence;
}

function walkSequence(start: string, declared: Map<string, string[]>, byLabelOf: Order, sequence: Map<string, number>) {
  const stack = [start];
  while (stack.length) {
    const id = stack.pop()!;
    if (sequence.has(id)) continue;
    sequence.set(id, sequence.size);
    stack.push(...[...declared.get(id)!].sort(byLabelOf).reverse().filter((n) => !sequence.has(n)));
  }
}

// Edges between the tiles drawn: every link, once.
function edgesOf(links: StratigraphyLink[], repOf: Map<string, string>): HarrisEdge[] {
  const edges: HarrisEdge[] = [];
  const seen = new Set<string>();
  for (const l of links) {
    const a = repOf.get(l.from);
    const b = repOf.get(l.to);
    if (!a || !b || a === b) continue;
    const key = linkKey(l.kind, a, b);
    if (seen.has(key)) continue;
    seen.add(key);
    edges.push({ id: `edge:${key}`, source: a, target: b, kind: l.kind, uncertain: l.uncertain, label: l.type?.label, points: [] });
  }
  return edges;
}

// The columns by their place's label, the units in no place of the column type last.
function compareColumns(a: string, b: string, placesById: PlacesById): number {
  if (a === NO_COLUMN) return 1;
  if (b === NO_COLUMN) return -1;
  return collator.compare(placesById.get(a)?.label ?? a, placesById.get(b)?.label ?? b);
}

// The lanes of a column: the units in no box first, then the boxes by label.
function compareLanes(a: string, b: string, boxLabel: (boxId: string) => string): number {
  if (a === "") return -1;
  if (b === "") return 1;
  return collator.compare(boxLabel(a), boxLabel(b));
}

function lanesByColumn(display: Map<string, Tile>, boxLabel: (boxId: string) => string): Map<string, string[]> {
  const lanesOf = new Map<string, string[]>();
  for (const d of display.values()) {
    const lanes = lanesOf.get(d.column) ?? [];
    if (!lanes.includes(d.lane)) lanes.push(d.lane);
    lanesOf.set(d.column, lanes);
  }
  for (const lanes of lanesOf.values()) lanes.sort((a, b) => compareLanes(a, b, boxLabel));
  return lanesOf;
}

function unitCells(display: Map<string, Tile>, rowOf: (id: string) => number): Map<string, string[]> {
  const cells = new Map<string, string[]>();
  for (const d of [...display.values()].sort(byLabel)) push(cells, cellKey(d, rowOf(d.id)), d.id);
  return cells;
}

// A link down more than one row keeps a pass on each row between its ends, in its older unit's lane: the tiles make
// room for it, so that it crosses the rows between them. The links of a lane share one pass on a row, so they run down
// as one line rather than side by side (the pointer tells them apart). Each link's chain, from its more recent end down, orders the
// rows.
function addPasses(edges: HarrisEdge[], display: Map<string, Tile>, cells: Map<string, string[]>,
                   passRow: Map<string, number>, rowOf: (id: string) => number) {
  const chains: Pair[] = [];
  const passesOf = new Map<string, string[]>();
  for (const e of edges) {
    const synchronous = e.kind === "synchronous";
    // A synchrony runs from its upper end, when the order keeps its ends apart.
    const [top, bottom] = synchronous && rowOf(e.target) < rowOf(e.source) ? [e.target, e.source] : [e.source, e.target];
    const from = rowOf(top);
    const to = rowOf(bottom);
    if (synchronous && from === to) continue;
    let upper = top;
    const passes: string[] = [];
    for (let row = from + 1; row < to; row++) {
      const key = cellKey(display.get(bottom)!, row);
      const id = `pass:${e.kind}:${key}`;
      if (!passRow.has(id)) {
        passRow.set(id, row);
        push(cells, key, id);
      }
      passes.push(id);
      chains.push([upper, id]);
      upper = id;
    }
    chains.push([upper, bottom]);
    if (passes.length) passesOf.set(e.id, passes);
  }
  return { chains, passesOf };
}

function widthOf(id: string, passRow: Map<string, number>): number {
  return passRow.has(id) ? PASS_WIDTH : CELL_WIDTH;
}

function cellWidth(ids: string[], passRow: Map<string, number>): number {
  return ids.reduce((sum, id) => sum + widthOf(id, passRow), 0);
}

function laneWidths(cells: Map<string, string[]>, passRow: Map<string, number>): Map<string, number> {
  const laneWidth = new Map<string, number>();
  for (const [key, ids] of cells) {
    const lane = laneOfCell(key);
    laneWidth.set(lane, Math.max(laneWidth.get(lane) ?? 0, cellWidth(ids, passRow)));
  }
  return laneWidth;
}

function placeColumns(columnKeys: string[], lanesOf: Map<string, string[]>, laneWidth: Map<string, number>,
                      header: ColumnHeader | null) {
  const laneX = new Map<string, number>();
  const columns: HarrisNode[] = [];
  let x = 0;
  for (const [index, column] of columnKeys.entries()) {
    const start = x;
    let lx = start + COLUMN_PADDING;
    for (const lane of lanesOf.get(column) ?? []) {
      const key = `${column}${SEP}${lane}`;
      const padding = lane ? BOX_PADDING : 0;
      laneX.set(key, lx + padding);
      lx += (laneWidth.get(key) ?? CELL_WIDTH) + 2 * padding + LANE_GAP;
    }
    const width = Math.max(COLUMN_MIN_WIDTH, lx - LANE_GAP + COLUMN_PADDING - start);
    if (header) {
      columns.push({ id: `column:${column}`, kind: "column", x: start, y: 0, width, height: header.height, label: header.label(column), index });
    }
    x = start + width + COLUMN_GAP;
  }
  return { laneX, columns };
}

function placeCells(cells: Map<string, string[]>, passRow: Map<string, number>, laneWidth: Map<string, number>,
                    laneX: Map<string, number>, position: Map<string, number>) {
  for (const [key, ids] of cells) {
    const lane = laneOfCell(key);
    const width = laneWidth.get(lane) ?? CELL_WIDTH;
    let at = laneX.get(lane)! + (width - cellWidth(ids, passRow)) / 2;
    for (const id of ids) {
      position.set(id, at);
      at += widthOf(id, passRow);
    }
  }
}

function boxNodes(display: Map<string, Tile>, rowOf: (id: string) => number, position: Map<string, number>,
                  boxLabel: (boxId: string) => string) {
  const members = new Map<string, string[]>();
  for (const d of display.values()) if (d.lane) push(members, d.lane, d.id);
  const boxes: HarrisNode[] = [];
  for (const [boxId, ids] of members) {
    const rows = ids.map(rowOf);
    const xs = ids.map((id) => position.get(id)!);
    const left = Math.min(...xs) - BOX_PADDING;
    const top = yOf(Math.min(...rows)) - BOX_PADDING - BOX_HEADER;
    boxes.push({
      id: boxId, kind: "box", x: left, y: top,
      width: Math.max(...xs) + NODE_WIDTH + BOX_PADDING - left,
      height: yOf(Math.max(...rows)) + NODE_HEIGHT + BOX_PADDING - top,
      label: boxLabel(boxId), unitId: boxId.split(":")[1], count: ids.length,
    });
  }
  return { members, boxes };
}

// Where each link crosses the rows between its ends.
function attachPasses(edges: HarrisEdge[], passesOf: Map<string, string[]>, position: Map<string, number>,
                      passRow: Map<string, number>) {
  for (const e of edges) {
    const passes = passesOf.get(e.id);
    if (passes) e.via = passes.map((id) => ({ x: position.get(id)!, y: yOf(passRow.get(id)!) }));
  }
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
// link id. Links to the same unit join: none between them.
export function bridges(edges: Array<Pick<HarrisEdge, "id" | "points"> & { target?: string }>): Map<string, Hop[]> {
  const uprights = uprightsOf(edges);
  const out = new Map<string, Hop[]>();
  for (const e of edges) {
    const hops = hopsOf(e, uprights);
    if (hops.length) out.set(e.id, hops);
  }
  return out;
}

interface Upright {
  edge: string;
  target?: string;
  x: number;
  top: number;
  bottom: number;
}

function uprightsOf(edges: Array<Pick<HarrisEdge, "id" | "points"> & { target?: string }>): Upright[] {
  const uprights: Upright[] = [];
  for (const e of edges) {
    for (let i = 1; i < e.points.length; i++) {
      const [p, q] = [e.points[i - 1], e.points[i]];
      if (p.x === q.x && p.y !== q.y) uprights.push({ edge: e.id, target: e.target, x: p.x, top: Math.min(p.y, q.y), bottom: Math.max(p.y, q.y) });
    }
  }
  return uprights;
}

function hopsOf(e: Pick<HarrisEdge, "id" | "points"> & { target?: string }, uprights: Upright[]): Hop[] {
  const hops: Hop[] = [];
  for (let i = 1; i < e.points.length; i++) {
    const [p, q] = [e.points[i - 1], e.points[i]];
    if (p.y !== q.y) continue;
    for (const x of spaced(crossings(e, p, q, uprights))) hops.push({ segment: i - 1, x });
  }
  return hops;
}

// Where a stretch across crosses the uprights of the other links, neither at its end.
function crossings(edge: { id: string; target?: string }, p: Point, q: Point, uprights: Upright[]): number[] {
  const [left, right] = [Math.min(p.x, q.x), Math.max(p.x, q.x)];
  const xs = new Set<number>();
  for (const u of uprights) {
    if (u.edge === edge.id || (edge.target && u.target === edge.target) || u.x <= left + 2 * HOP_RADIUS || u.x >= right - 2 * HOP_RADIUS) continue;
    if (u.top < p.y - 1 && u.bottom > p.y + 1) xs.add(u.x);
  }
  return [...xs];
}

// Bridges too close together make one.
function spaced(xs: number[]): number[] {
  const out: number[] = [];
  let last = -Infinity;
  const sorted = [...xs].sort((a, b) => a - b);
  for (const x of sorted) {
    if (x - last < 2 * HOP_RADIUS + 2) continue;
    out.push(x);
    last = x;
  }
  return out;
}

// Without repeated points, nor points in the middle of a straight line.
function simplify(points: Point[]): Point[] {
  const out: Point[] = [];
  for (const p of points) {
    const last = out[out.length - 1];
    if (last?.x === p.x && last?.y === p.y) continue;
    const before = out[out.length - 2];
    if (before && last && ((before.x === last.x && last.x === p.x) || (before.y === last.y && last.y === p.y))) out.pop();
    out.push(p);
  }
  return out;
}

// Each folded box drawn as one tile on its top row, as wide as the box, carrying its units' links.
function fold(nodes: HarrisNode[], edges: HarrisEdge[], members: Map<string, string[]>, collapsed: ReadonlySet<string>, labels: HarrisLabels) {
  const { tileOf, tiles } = foldedTiles(nodes, members, collapsed, labels);
  if (!tileOf.size) return { nodes, edges };
  const kept = nodes.filter((n) => !tileOf.has(n.id) && !(n.kind === "box" && collapsed.has(n.id)));
  return { nodes: [...kept, ...tiles], edges: foldEdges(edges, tileOf) };
}

function foldedTiles(nodes: HarrisNode[], members: Map<string, string[]>, collapsed: ReadonlySet<string>, labels: HarrisLabels) {
  const tileOf = new Map<string, string>();
  const tiles: HarrisNode[] = [];
  for (const n of nodes) {
    if (n.kind !== "box" || !collapsed.has(n.id)) continue;
    const id = `folded:${n.id}`;
    for (const m of members.get(n.id) ?? []) tileOf.set(m, id);
    tiles.push({
      id, kind: "folded", x: n.x, y: n.y + BOX_HEADER + BOX_PADDING, width: n.width, height: NODE_HEIGHT,
      label: labels.folded(n.label, n.count ?? 0), unitId: n.unitId, count: n.count,
    });
  }
  return { tileOf, tiles };
}

// The links of the folded units carried by their tile, once.
function foldEdges(edges: HarrisEdge[], tileOf: Map<string, string>): HarrisEdge[] {
  const seen = new Set<string>();
  const folded: HarrisEdge[] = [];
  for (const e of edges) {
    const source = tileOf.get(e.source) ?? e.source;
    const target = tileOf.get(e.target) ?? e.target;
    if (source === target) continue;
    const key = linkKey(e.kind, source, target);
    if (seen.has(key)) continue;
    seen.add(key);
    const same = source === e.source && target === e.target;
    folded.push(same ? e : { ...e, id: `edge:${key}`, source, target });
  }
  return folded;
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
  return ranksOf(nodes, acyclicLinks(nodes, successors));
}

// The links kept: all but those that close a cycle, found walking down from the nodes nothing is above.
function acyclicLinks(nodes: string[], successors: Map<string, Set<string>>): Map<string, string[]> {
  const state = new Map<string, 1 | 2>();
  const kept = new Map<string, string[]>();
  const indegree = new Map(nodes.map((n) => [n, 0]));
  for (const targets of successors.values()) {
    for (const t of targets) indegree.set(t, (indegree.get(t) ?? 0) + 1);
  }
  const starts = [...nodes.filter((n) => indegree.get(n) === 0), ...nodes];
  for (const start of starts) {
    if (!state.has(start)) walkDown(start, successors, state, kept);
  }
  return kept;
}

// An iterative depth-first walk: a link to a node still on the walk closes a cycle.
function walkDown(start: string, successors: Map<string, Set<string>>, state: Map<string, 1 | 2>, kept: Map<string, string[]>) {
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
    push(kept, top.node, t);
    if (!state.has(t)) {
      state.set(t, 1);
      stack.push({ node: t, next: [...(successors.get(t) ?? [])] });
    }
  }
}

// Each node one below the lowest of the nodes above it, along the links kept.
function ranksOf(nodes: string[], kept: Map<string, string[]>): Map<string, number> {
  const remaining = new Map(nodes.map((n) => [n, 0]));
  for (const targets of kept.values()) {
    for (const t of targets) remaining.set(t, (remaining.get(t) ?? 0) + 1);
  }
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
  chains: Pair[],
  find: (id: string) => string,
  centerOf: (id: string) => number,
  place: () => void,
  sequence: Map<string, number>,
) {
  const up = new Map<string, string[]>();
  const down = new Map<string, string[]>();
  for (const [upper, lower] of chains) {
    push(down, upper, lower);
    push(up, lower, upper);
  }
  const byRow = new Map<number, string[]>();
  for (const key of cells.keys()) push(byRow, Number(key.split(SEP)[2]), key);
  const rows = [...byRow.keys()].sort((a, b) => a - b);
  const reversed = [...rows].reverse();
  for (let sweep = 0; sweep < SWEEPS; sweep++) {
    const downward = sweep % 2 === 0;
    const around = downward ? up : down;
    const weightOf = (id: string) => meanCenter(around.get(id), centerOf) ?? centerOf(id);
    for (const row of downward ? rows : reversed) {
      for (const key of byRow.get(row)!) sortCell(cells.get(key)!, weightOf, find, sequence, centerOf);
      place();
    }
  }
}

function meanCenter(ids: string[] | undefined, centerOf: (id: string) => number): number | undefined {
  if (!ids?.length) return undefined;
  return ids.reduce((s, id) => s + centerOf(id), 0) / ids.length;
}

// Synchronous tiles side by side: a set of them sorts by the mean of its members.
function sortCell(ids: string[], weightOf: (id: string) => number, find: (id: string) => string,
                  sequence: Map<string, number>, centerOf: (id: string) => number) {
  const groupWeight = new Map<string, number[]>();
  for (const id of ids) push(groupWeight, find(id), weightOf(id));
  const keyOf = (id: string) => {
    const ws = groupWeight.get(find(id))!;
    return ws.reduce((s, w) => s + w, 0) / ws.length;
  };
  ids.sort((a, b) => keyOf(a) - keyOf(b) || collator.compare(find(a), find(b))
    || (sequence.get(a) ?? 0) - (sequence.get(b) ?? 0) || centerOf(a) - centerOf(b));
}
