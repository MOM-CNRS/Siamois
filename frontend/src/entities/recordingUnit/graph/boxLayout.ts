import {layoutHarris, NODE_HEIGHT, NODE_WIDTH, type Point} from "../../project/stratigraphy/harrisLayout";
import type {GraphUnitRef, GraphZone, RelationGraph, ZoneKey} from "./types";
import {isMore, type LayoutLabels, type LayoutLink, type LayoutNode, relationLinks, zoneItems} from "./layout";

// The stratigraphy view of a unit's relations, after a Harris matrix: the hierarchy is drawn as boxes, a parent of the
// center as a frame around it and the units it also contains, the center as a box around its own children. The
// stratigraphic relations sit by meaning: the more recent above the center, the older below it, the synchronous on its
// level, on either side.

export const BOX_TILE_WIDTH = 140;
export const BOX_TILE_HEIGHT = 40;
const GAP = 14;
const MAX_COLUMNS = 3;
// A synchronous column stacks this many units before another column starts.
const PER_COLUMN = 6;
// The parent's units with no relation to the center: at most this many rows, then more columns, up to this many.
const SAME_PARENT_ROWS = 4;
const SAME_PARENT_MAX_COLUMNS = 5;
const TITLE_HEIGHT = 24;
const TITLE_GAP = 6;
// A zone title's width, by character (12px uppercase), and its "+" button's.
const TITLE_CHAR_WIDTH = 8;
const TITLE_ADD_WIDTH = 36;
// Room between the center's level and the bands above and below it, and between the center and the columns: the relations
// under the pointer are drawn there.
const BAND_GAP = 60;
const COLUMN_GAP = 70;
const CENTER_MIN_WIDTH = 180;
const CENTER_HEADER = 34;
const CONTAINER_PADDING = 14;
// The parent's box: this much room around what it holds; its tabs sit on its top border, outside it.
const BOX_PADDING = 20;
// The least room left between the box and a tile it keeps out.
const BOX_CLEARANCE = 4;
const BOX_MIN_PADDING = 6;
// Between a zone's units in the parent and its others, in the zone's frame: room for the box's border to pass.
const OUTSIDE_GAP = 48;

// The tinted frame behind a stratigraphic zone.
const FRAME_PADDING = 10;

export interface BoxLayout {
  nodes: LayoutNode[];
  links: LayoutLink[];
  connectors: Connector[];
  // The stratigraphy among the center's children, drawn inside it.
  childLines: ChildLine[];
}

export interface ChildLine {
  id: string;
  // The node ids: from the more recent unit to the older one.
  source: string;
  target: string;
  points: Point[];
  double: boolean;
  uncertain: boolean;
}

// A line from the center to each stratigraphic zone, empty or not: upright to the posterior one (above) and the anterior
// one (below), double and level to the synchronous one.
export interface Connector {
  id: string;
  double?: boolean;
  from: { x: number; y: number };
  to: { x: number; y: number };
}

// How far from a tile's or a frame's corner an upright line stays.
const CONNECTOR_INSET = 16;

export interface BoxLayoutOptions {
  editable?: boolean;
  // The parent whose box is drawn; the first when absent or not among the center's parents.
  parent?: string;
  // The units of the parent shown, as far as they were read: those the graph doesn't show already are placed in its box,
  // on the center's level, left of everything.
  parentUnits?: GraphZone;
}

type Item = GraphUnitRef | { more: number };

interface Rect {
  x: number;
  y: number;
  width: number;
  height: number;
}

// Something of a known size, placed once the rest is measured.
interface Block {
  w: number;
  h: number;
  emit: (left: number, top: number) => void;
}

const STEP_X = BOX_TILE_WIDTH + GAP;
const STEP_Y = BOX_TILE_HEIGHT + GAP;

export function layoutBoxes(graph: RelationGraph, labels: LayoutLabels, options: BoxLayoutOptions = {}): BoxLayout {
  const editable = options.editable ?? false;
  const nodes: LayoutNode[] = [];
  const centerId = `unit:${graph.center.resourceId}`;
  const shownParent = graph.parents.values.find((p) => p.resourceId === options.parent) ?? graph.parents.values[0];
  const grouped = groupByParent(graph, shownParent?.resourceId);

  const tile = (zone: ZoneKey, item: Item, x: number, y: number): string | null => {
    if (isMore(item)) {
      nodes.push({ id: `more:${zone}`, kind: "more", x, y, width: BOX_TILE_WIDTH, height: BOX_TILE_HEIGHT, label: labels.more(item.more), zone, muted: true });
      return null;
    }
    const id = `${zone}:${item.resourceId}`;
    nodes.push({ id, kind: "unit", unitId: item.resourceId, ref: item, x, y, width: BOX_TILE_WIDTH, height: BOX_TILE_HEIGHT, label: item.label ?? item.resourceId, zone });
    return id;
  };
  // How wide a zone's title is (its label, uppercase, and its "+"): the zone is at least as wide.
  const titleWidth = (zone: ZoneKey) => Math.max(BOX_TILE_WIDTH, labels.zone[zone].length * TITLE_CHAR_WIDTH + TITLE_ADD_WIDTH);
  const title = (zone: ZoneKey, x: number, y: number, width: number, empty: boolean) => {
    nodes.push({ id: `zone:${zone}`, kind: "zone", x, y, width, height: TITLE_HEIGHT, label: labels.zone[zone], zone, muted: empty, addable: editable, alignStart: zone !== "children" });
  };

  // The center, a box around its children when it has any (or may get some): its label on top, then "Contient", then them.
  const children = zoneItems(graph.children);
  const holdsChildren = children.length > 0 || editable;
  // Those related to one another as a Harris matrix, the others in rows under it.
  const matrix = childMatrix(graph);
  const unrelated = children.filter((i) => isMore(i) || !matrix.ids.has(i.resourceId));
  const restGrid = gridOf(unrelated.length, MAX_COLUMNS);
  const matrixGap = matrix.h && unrelated.length ? GAP : 0;
  const childGrid = {
    cols: restGrid.cols, rows: restGrid.rows + (matrix.h ? 1 : 0),
    w: Math.max(matrix.w, restGrid.w), h: matrix.h + matrixGap + restGrid.h,
  };
  const childLines: ChildLine[] = [];
  const { width: centerWidth, height: centerHeight } = centerSize(holdsChildren, childGrid);
  const centerTop = -centerHeight / 2;
  nodes.push({
    id: centerId, kind: "center", unitId: graph.center.resourceId, container: holdsChildren,
    x: -centerWidth / 2, y: centerTop, width: centerWidth, height: centerHeight,
    label: graph.center.label ?? graph.center.resourceId,
  });
  if (holdsChildren) {
    title("children", -centerWidth / 2 + CONTAINER_PADDING, centerTop + CENTER_HEADER, centerWidth - 2 * CONTAINER_PADDING, graph.children.total === 0);
    const top = centerTop + CENTER_HEADER + TITLE_HEIGHT + TITLE_GAP;
    const left = -matrix.w / 2;
    for (const { ref, x, y } of matrix.tiles) tile("children", ref, left + x, top + y);
    for (const line of matrix.lines) childLines.push({ ...line, points: line.points.map((p) => ({ x: left + p.x, y: top + p.y })) });
    unrelated.forEach((item, index) => {
      const { x, y } = rowCell(index, unrelated.length, restGrid.cols, 0, top + matrix.h + matrixGap, false);
      tile("children", item, x, y);
    });
  }

  // Units of a zone above or below the center: its title on top at its left edge (on one block of the zone only), like
  // every zone title of its column, then rows, the nearest to the center first.
  const band = (zone: ZoneKey, items: Item[], below: boolean, withTitle: boolean): Block | null => {
    if (items.length === 0 && !withTitle) return null;
    const grid = gridOf(items.length, MAX_COLUMNS);
    const head = withTitle ? titleHead(items.length) : 0;
    const w = Math.max(grid.w, withTitle ? titleWidth(zone) : BOX_TILE_WIDTH);
    const h = head + (items.length ? grid.h : 0);
    return {
      w, h,
      emit: (left, top) => {
        // The rows start at the zone's left edge, under its title, whatever its width.
        const cx = left + Math.max(grid.w, BOX_TILE_WIDTH) / 2;
        if (withTitle) title(zone, left, top, w, graph[zone].total === 0);
        const gridTop = top + head;
        const cells = items.map((_, index) => rowCell(index, items.length, grid.cols, cx, gridTop, !below));
        nearestFirst(cells).forEach((cell, k) => tile(zone, items[k], cell.x, cell.y));
      },
    };
  };

  // Synchronous units on one side of the center: columns of PER_COLUMN.
  const beside = (items: Item[], side: "left" | "right", withTitle: boolean): Block | null => {
    if (items.length === 0 && !withTitle) return null;
    const columns = Math.max(1, Math.min(MAX_COLUMNS, Math.ceil(items.length / PER_COLUMN)));
    const perColumn = Math.max(1, Math.ceil(items.length / columns));
    const w = Math.max(columns * STEP_X - GAP, withTitle ? titleWidth("synchronous") : 0);
    const rows = Math.min(items.length, perColumn);
    const h = (withTitle ? TITLE_HEIGHT + TITLE_GAP : 0) + (rows ? rows * STEP_Y - GAP : 0);
    return {
      w, h,
      emit: (left, top) => {
        if (withTitle) title("synchronous", left, top, w, graph.synchronous.total === 0);
        const gridTop = top + (withTitle ? TITLE_HEIGHT + TITLE_GAP : 0);
        const cells = items.map((_, index) => {
          const column = Math.floor(index / perColumn);
          const x = side === "right" ? left + column * STEP_X : left + w - BOX_TILE_WIDTH - column * STEP_X;
          return { x, y: gridTop + (index % perColumn) * STEP_Y };
        });
        nearestFirst(cells).forEach((cell, k) => tile("synchronous", items[k], cell.x, cell.y));
      },
    };
  };

  const sameParent = (): Block | null => {
    const units = options.parentUnits;
    if (!shownParent || !units) return null;
    const shown = new Set([graph.center.resourceId, ...(["parents", "children", "anterior", "synchronous", "posterior", "others"] as const)
      .flatMap((zone) => graph[zone].values.map((v) => v.resourceId))]);
    const items: Item[] = units.values.filter((u) => !shown.has(u.resourceId));
    // The units not read, less those of them the graph already shows: never less than none.
    const unread = Math.max(0, units.total - units.values.length);
    if (unread > 0) items.push({ more: unread });
    if (items.length === 0) return null;
    const cols = Math.min(SAME_PARENT_MAX_COLUMNS, Math.max(1, Math.ceil(items.length / SAME_PARENT_ROWS)));
    const rows = Math.ceil(items.length / cols);
    const w = Math.max(BOX_TILE_WIDTH, cols * STEP_X - GAP);
    const h = rows * STEP_Y - GAP;
    return {
      w, h,
      emit: (left, top) => {
        const cells = items.map((_, index) => ({
          // Filled from the right, the side of the center.
          x: left + w - BOX_TILE_WIDTH - (index % cols) * STEP_X,
          y: top + Math.floor(index / cols) * STEP_Y,
        }));
        items.forEach((item, index) => {
          const { x, y } = cells[index];
          if (isMore(item)) {
            nodes.push({ id: "more:sameParent", kind: "more", x, y, width: BOX_TILE_WIDTH, height: BOX_TILE_HEIGHT, label: labels.more(item.more), muted: true, sameParent: true });
          } else {
            nodes.push({ id: `sameParent:${item.resourceId}`, kind: "unit", unitId: item.resourceId, x, y, width: BOX_TILE_WIDTH, height: BOX_TILE_HEIGHT, label: item.label ?? item.resourceId, sameParent: true });
          }
        });
      },
    };
  };

  // Where each band sits: the center's level is as tall as the tallest thing on it.
  const above: Array<[Block, number]> = [];
  const below: Array<[Block, number]> = [];
  // Past the parent's box, above and below.
  const aboveFar: Array<[Block, number]> = [];
  const belowFar: Array<[Block, number]> = [];
  const level: Array<[Block, number]> = [];
  const besideLeft = (block: Block | null, right: number) => { if (block) level.push([block, right - block.w]); };
  const besideRight = (block: Block | null, left: number) => { if (block) level.push([block, left]); };
  const at = (list: Array<[Block, number]>, block: Block | null, left: number) => { if (block) list.push([block, left]); };
  // Each zone gets a tinted frame.
  // One frame per zone, around all its blocks: the part in the parent and the part past the box's border.
  const frames = new Map<string, Rect[]>();
  const framed = (block: Block | null, zone: string): Block | null => block && {
    ...block,
    emit: (left, top) => { frames.set(zone, [...(frames.get(zone) ?? []), { x: left, y: top, width: block.w, height: block.h }]); block.emit(left, top); },
  };

  // With a parent shown, each zone splits: its units in the parent next to the center, inside the parent's box; the
  // others further out the same way, past the box's border. The zone's title goes on its first block.
  const contained = new Set((graph.links ?? []).filter((l) => l.kind === "hierarchy" && l.from === shownParent?.resourceId).map((l) => l.to));
  const split = (items: Item[]): [Item[], Item[]] => (shownParent
    ? [items.filter((i) => !isMore(i) && contained.has(i.resourceId)), items.filter((i) => isMore(i) || !contained.has(i.resourceId))]
    : [items, []]);
  // The blocks inside the parent's box: it is drawn around them, so their frames and titles stay inside it.
  const insideRects: Rect[] = [];
  const inside = (block: Block | null): Block | null => block && {
    ...block,
    emit: (left, top) => { insideRects.push({ x: left, y: top, width: block.w, height: block.h }); block.emit(left, top); },
  };
  const bandBlocks = (zone: "posterior" | "anterior", below: boolean): [Block | null, Block | null] => {
    const [near, far] = split(grouped(zoneItems(graph[zone])));
    if (near.length === 0 && far.length === 0) return [framed(band(zone, [], below, true), zone), null];
    // The title on top of the zone's frame: on the part past the box above the center, on the part in it below.
    const titleOnFar = below ? near.length === 0 : far.length > 0;
    return [inside(framed(band(zone, near, below, !titleOnFar && near.length > 0), zone)), framed(band(zone, far, below, titleOnFar), zone)];
  };
  const [posteriorNear, posteriorFar] = bandBlocks("posterior", false);
  const [anteriorNear, anteriorFar] = bandBlocks("anterior", true);
  // The zones above and below start at the same edge, so their titles line up.
  const columnLeft = -Math.max(...[posteriorNear, posteriorFar, anteriorNear, anteriorFar].map((b) => b?.w ?? 0)) / 2;
  at(above, posteriorNear, columnLeft);
  at(aboveFar, posteriorFar, columnLeft);
  at(below, anteriorNear, columnLeft);
  at(belowFar, anteriorFar, columnLeft);

  const synchronous = grouped(zoneItems(graph.synchronous));
  const rightOfCenter = centerWidth / 2 + COLUMN_GAP;
  const leftOfCenter = -centerWidth / 2 - COLUMN_GAP;
  if (shownParent) {
    // On the right, the synchronous units in the parent, then the others past the box; on the left, the parent's units
    // with no relation to the center.
    const [near, far] = split(synchronous);
    // An empty zone (its title alone, for adding) has nothing in the parent: it stays out of the box.
    const nearBlock = near.length > 0 ? inside(framed(beside(near, "right", true), "synchronous")) : framed(beside(near, "right", far.length === 0), "synchronous");
    besideRight(nearBlock, rightOfCenter);
    besideRight(framed(beside(far, "right", near.length === 0 && far.length > 0), "synchronous"), rightOfCenter + (nearBlock ? nearBlock.w + OUTSIDE_GAP : 0));
    besideLeft(inside(sameParent()), leftOfCenter);
  } else {
    const right = synchronous.slice(0, Math.ceil(synchronous.length / 2));
    besideRight(framed(beside(right, "right", true), "synchronous"), rightOfCenter);
    besideLeft(framed(beside(synchronous.slice(right.length), "left", false), "synchronous-left"), leftOfCenter);
  }

  const levelHalf = Math.max(centerHeight, ...level.map(([b]) => b.h)) / 2;
  let edge = -levelHalf - BAND_GAP;
  for (const [block, left] of above) { block.emit(left, edge - block.h); edge = Math.min(edge, edge - block.h - OUTSIDE_GAP); }
  for (const [block, left] of aboveFar) block.emit(left, edge - block.h);
  for (const [block, left] of level) block.emit(left, -block.h / 2);
  edge = levelHalf + BAND_GAP;
  for (const [block, left] of below) { block.emit(left, edge); edge = edge + block.h + OUTSIDE_GAP; }
  for (const [block, left] of belowFar) block.emit(left, edge);

  nodes.push(...parentBox(graph, nodes, shownParent, insideRects));

  // The frames behind the zones.
  nodes.unshift(...frameNodes(frames));

  const links = relationLinks(graph, nodes, labels);
  return { nodes, links, connectors: connectorsOf(nodes), childLines };
}

interface ChildMatrix {
  ids: Set<string>;
  tiles: Array<{ ref: GraphUnitRef; x: number; y: number }>;
  lines: ChildLine[];
  w: number;
  h: number;
}

// The project matrix's layout for the children related to one another, stretched to this view's tiles, from (0, 0).
function childMatrix(graph: RelationGraph): ChildMatrix {
  const refs = new Map(graph.children.values.map((v) => [v.resourceId, v]));
  const links = (graph.links ?? []).flatMap((l) => (l.kind !== "hierarchy" && l.from !== l.to && refs.has(l.from) && refs.has(l.to)
    ? [{ from: l.from, to: l.to, kind: l.kind, type: null, uncertain: !!l.uncertain }] : []));
  const ids = new Set(links.flatMap((l) => [l.from, l.to]));
  if (ids.size === 0) return { ids, tiles: [], lines: [], w: 0, h: 0 };
  const units = [...ids].map((id) => ({ id, label: refs.get(id)!.label ?? id, type: null, placeId: null, parentIds: [], linked: true }));
  const laid = layoutHarris({ units, places: [], links }, { noColumn: () => "", folded: () => "" });
  const sx = BOX_TILE_WIDTH / NODE_WIDTH;
  const sy = BOX_TILE_HEIGHT / NODE_HEIGHT;
  const stretch = (p: Point) => ({ x: p.x * sx, y: p.y * sy });
  const tiles = laid.nodes.filter((n) => n.kind === "unit").map((n) => ({ ref: refs.get(n.unitId!)!, ...stretch(n) }));
  const lines = laid.edges.filter((e) => !e.redundant).map((e) => ({
    id: e.id,
    source: e.source.replace("unit:", "children:"),
    target: e.target.replace("unit:", "children:"),
    points: e.points.map(stretch),
    double: e.kind === "synchronous",
    uncertain: e.uncertain,
  }));
  const all = lines.flatMap((l) => l.points);
  const minX = Math.min(...tiles.map((t) => t.x), ...all.map((p) => p.x));
  const minY = Math.min(...tiles.map((t) => t.y), ...all.map((p) => p.y));
  const move = (p: Point) => ({ x: p.x - minX, y: p.y - minY });
  return {
    ids,
    tiles: tiles.map((t) => ({ ref: t.ref, ...move(t) })),
    lines: lines.map((l) => ({ ...l, points: l.points.map(move) })),
    w: Math.max(...tiles.map((t) => t.x + BOX_TILE_WIDTH), ...all.map((p) => p.x)) - minX,
    h: Math.max(...tiles.map((t) => t.y + BOX_TILE_HEIGHT), ...all.map((p) => p.y)) - minY,
  };
}

function connectorsOf(nodes: LayoutNode[]): Connector[] {
  const center = nodes.find((n) => n.kind === "center")!;
  const frameOf = (zone: string) => nodes.find((n) => n.id === `frame:strati:${zone}`);
  const out: Connector[] = [];
  const upright = (zone: "posterior" | "anterior") => {
    const frame = frameOf(zone);
    if (!frame) return;
    // Under (or over) the center's middle, moved aside when the zone's frame doesn't reach it.
    const left = Math.max(center.x, frame.x) + CONNECTOR_INSET;
    const right = Math.min(center.x + center.width, frame.x + frame.width) - CONNECTOR_INSET;
    const x = Math.min(Math.max(0, left), right);
    const above = zone === "posterior";
    out.push({ id: zone, from: { x, y: above ? frame.y + frame.height : center.y + center.height }, to: { x, y: above ? center.y : frame.y } });
  };
  upright("posterior");
  upright("anterior");
  const right = frameOf("synchronous");
  const left = frameOf("synchronous-left");
  if (right) out.push({ id: "synchronous", double: true, from: { x: center.x + center.width, y: 0 }, to: { x: right.x, y: 0 } });
  // Without a parent's box the synchronous units sit on both sides: a line to the left only when some are there.
  if (left) out.push({ id: "synchronous-left", double: true, from: { x: left.x + left.width, y: 0 }, to: { x: center.x, y: 0 } });
  return out;
}

// The center's size: a box around its children (its label, "Contient", then their grid) when it holds them, else a tile.
function centerSize(holdsChildren: boolean, childGrid: { rows: number; w: number; h: number }): { width: number; height: number } {
  if (!holdsChildren) return { width: CENTER_MIN_WIDTH, height: BOX_TILE_HEIGHT };
  return {
    width: Math.max(CENTER_MIN_WIDTH, childGrid.w + 2 * CONTAINER_PADDING),
    height: CENTER_HEADER + titleHead(childGrid.rows) + childGrid.h + CONTAINER_PADDING,
  };
}

// The height of a zone's title, and the gap under it when units follow.
function titleHead(count: number): number {
  return count > 0 ? TITLE_HEIGHT + TITLE_GAP : TITLE_HEIGHT;
}

// One tinted frame per zone, around all its blocks.
function frameNodes(frames: Map<string, Rect[]>): LayoutNode[] {
  return [...frames.entries()].map(([zone, rects]) => {
    const x = Math.min(...rects.map((r) => r.x)) - FRAME_PADDING;
    const y = Math.min(...rects.map((r) => r.y)) - FRAME_PADDING;
    const right = Math.max(...rects.map((r) => r.x + r.width)) + FRAME_PADDING;
    const bottom = Math.max(...rects.map((r) => r.y + r.height)) + FRAME_PADDING;
    return { id: `frame:strati:${zone}`, kind: "frame", tinted: true, label: "", x, y, width: right - x, height: bottom - y };
  });
}

// The units of a zone reordered so those in the parent shown sit together and first (nearest the center, which is in it);
// the "+N" tile stays last.
function groupByParent(graph: RelationGraph, parentId: string | undefined): (items: Item[]) => Item[] {
  const inParent = new Set((graph.links ?? []).filter((l) => l.kind === "hierarchy" && l.from === parentId).map((l) => l.to));
  const rank = (item: Item) => {
    if (isMore(item)) return 2;
    return inParent.has(item.resourceId) ? 0 : 1;
  };
  return (items) => items
    .map((item, index) => ({ item, index }))
    .sort((a, b) => rank(a.item) - rank(b.item) || a.index - b.index)
    .map((entry) => entry.item);
}

// A zone's places, the nearest to the center first: its units, the parent's first, take them in that order, so the parent's
// box around them and the center stays small.
function nearestFirst<T extends { x: number; y: number }>(cells: T[]): T[] {
  const distance = (c: T) => Math.hypot(c.x + BOX_TILE_WIDTH / 2, c.y + BOX_TILE_HEIGHT / 2);
  return cells.map((cell, index) => ({ cell, index })).sort((a, b) => distance(a.cell) - distance(b.cell) || a.index - b.index).map((e) => e.cell);
}

// How many columns and rows `count` tiles take, at most `maxColumns` wide, and their size.
function gridOf(count: number, maxColumns: number): { cols: number; rows: number; w: number; h: number } {
  const cols = Math.max(1, Math.min(maxColumns, count));
  const rows = count ? Math.ceil(count / cols) : 0;
  return { cols, rows, w: cols * STEP_X - GAP, h: rows ? rows * STEP_Y - GAP : 0 };
}

// The place of tile `index` in rows of `cols` centered on `cx`, from `top` down; `upward`, the first row is the lowest.
function rowCell(index: number, count: number, cols: number, cx: number, top: number, upward: boolean): { x: number; y: number; row: number } {
  const row = Math.floor(index / cols);
  const rows = Math.ceil(count / cols);
  const inRow = Math.min(cols, count - row * cols);
  const x = cx + ((index % cols) - (inRow - 1) / 2) * STEP_X - BOX_TILE_WIDTH / 2;
  const y = top + (upward ? rows - 1 - row : row) * STEP_Y;
  return { x, y, row };
}

// The parent shown, as a box around the center and the units shown it also contains; the units inside the box that
// aren't in it say so. Which parent shows is picked outside the graph.
function parentBox(graph: RelationGraph, nodes: LayoutNode[], parent: GraphUnitRef | undefined, insideRects: Rect[] = []): LayoutNode[] {
  const center = nodes.find((n) => n.kind === "center")!;
  const out: LayoutNode[] = [];
  const boxes: LayoutNode[] = [];
  if (parent) {
    const contained = new Set((graph.links ?? []).filter((l) => l.kind === "hierarchy" && l.from === parent.resourceId).map((l) => l.to));
    const tiles = nodes.filter((n) => (n.kind === "unit" || n.kind === "more") && n.zone !== "children");
    const members = tiles.filter((n) => n.sameParent || (n.kind === "unit" && contained.has(n.unitId!)));
    for (const member of members) member.inParent = true;
    const box = fitBox([center, ...members, ...insideRects], tiles.filter((t) => !t.inParent));
    for (const tile of tiles) if (!tile.inParent && overlaps(box, tile)) tile.outsideParent = true;
    boxes.push({
      id: "box:parent", kind: "box", unitId: parent.resourceId, ref: parent, zone: "parents",
      label: parent.label ?? parent.resourceId, ...box,
    });
    out.push(...boxes);
  }
  return out;
}

interface Sides {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

// The box once tile `r`, which it cuts through, is kept out: the side facing it pulls back in front of it, if that leaves
// the box at least BOX_MIN_PADDING around what it holds (`extent`); otherwise the tile is taken in, and `extent` grows.
function keepOut(box: Sides, extent: Sides, r: Sides): Sides {
  if (r.bottom + BOX_CLEARANCE <= extent.top - BOX_MIN_PADDING) return { ...box, top: r.bottom + BOX_CLEARANCE };
  if (r.top - BOX_CLEARANCE >= extent.bottom + BOX_MIN_PADDING) return { ...box, bottom: r.top - BOX_CLEARANCE };
  if (r.right + BOX_CLEARANCE <= extent.left - BOX_MIN_PADDING) return { ...box, left: r.right + BOX_CLEARANCE };
  if (r.left - BOX_CLEARANCE >= extent.right + BOX_MIN_PADDING) return { ...box, right: r.left - BOX_CLEARANCE };
  extent.left = Math.min(extent.left, r.left); extent.top = Math.min(extent.top, r.top);
  extent.right = Math.max(extent.right, r.right); extent.bottom = Math.max(extent.bottom, r.bottom);
  return {
    left: Math.min(box.left, r.left - BOX_PADDING), top: Math.min(box.top, r.top - BOX_PADDING),
    right: Math.max(box.right, r.right + BOX_PADDING), bottom: Math.max(box.bottom, r.bottom + BOX_PADDING),
  };
}

const overlaps = (a: Rect, b: Rect) => a.x < b.x + b.width && a.x + a.width > b.x && a.y < b.y + b.height && a.y + a.height > b.y;

// The box around `inside` that cuts through no other tile: a tile past the members' extent on one side pulls that side
// back in front of it; one among them (between two members) is taken in whole.
function fitBox(inside: Rect[], others: Rect[]): Rect {
  const extent = {
    left: Math.min(...inside.map((n) => n.x)), top: Math.min(...inside.map((n) => n.y)),
    right: Math.max(...inside.map((n) => n.x + n.width)), bottom: Math.max(...inside.map((n) => n.y + n.height)),
  };
  let box: Sides = { left: extent.left - BOX_PADDING, top: extent.top - BOX_PADDING, right: extent.right + BOX_PADDING, bottom: extent.bottom + BOX_PADDING };
  for (let pass = 0; pass < 6; pass++) {
    let changed = false;
    for (const t of others) {
      const r = { left: t.x, top: t.y, right: t.x + t.width, bottom: t.y + t.height };
      const touches = r.left < box.right && r.right > box.left && r.top < box.bottom && r.bottom > box.top;
      const whole = r.left >= box.left && r.right <= box.right && r.top >= box.top && r.bottom <= box.bottom;
      if (!touches || whole) continue;
      changed = true;
      box = keepOut(box, extent, r);
    }
    if (!changed) break;
  }
  return { x: box.left, y: box.top, width: box.right - box.left, height: box.bottom - box.top };
}
