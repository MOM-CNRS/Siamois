import type {LayoutLink, LayoutNode, LinkKind} from "./layout";
import {type HoverRelations, linkKey, splitHoverRelations} from "./hoverRelations";
import {kindLabel} from "./labels";
import type {RelationKind, RelationList, ZoneKey} from "./types";

// What the focus reads of a node: the unit it stands for, and where it sits.
export interface FocusNodeData {
  label: string;
  kind: LayoutNode["kind"];
  zone?: ZoneKey;
  unitId?: string;
  sameParent?: boolean;
  // The unit under the pointer ("self") and the ones it is related to, by kind of relation.
  focus?: "self" | LinkKind;
}

export interface FocusNode<D extends FocusNodeData> {
  id: string;
  data: D;
}

export interface Focus<N> {
  links: LayoutLink[];
  nodes: N[];
  offGraph: HoverRelations | null;
  label: string;
}

// The state of the hover: the node under the pointer, kept until the pointer leaves it.
export function nextHovered(current: string | null, nodeId: string, on: boolean): string | null {
  if (on) return nodeId;
  return current === nodeId ? null : current;
}

// Where a unit shown twice (a child that is also synchronous) is reached first: the center, then its place in the
// stratigraphy, then among the parent's units, then among the children.
function reachRank(data: FocusNodeData): number {
  if (data.kind === "center") return 0;
  if (data.sameParent) return 2;
  return data.zone === "children" ? 3 : 1;
}

// The node of each unit the graph shows, by unit id.
export function nodeOfUnits<D extends FocusNodeData>(nodes: Array<FocusNode<D>>): Map<string, string> {
  const nodeOfUnit = new Map<string, string>();
  for (const n of [...nodes].sort((a, b) => reachRank(a.data) - reachRank(b.data))) {
    const isTile = n.data.kind === "unit" || n.data.kind === "center";
    if (isTile && n.data.unitId && !nodeOfUnit.has(n.data.unitId)) nodeOfUnit.set(n.data.unitId, n.id);
  }
  return nodeOfUnit;
}

// The boxes view, once the hovered unit's relations are read: they are all there, each the right way round (the graph's,
// which run from the center whatever their way, only stand in while they load). The center's own relations are where
// its units sit: no arc, only those off the graph, beside it.
function readRelations<D extends FocusNodeData>(
  nodes: Array<FocusNode<D>>,
  hovered: string,
  list: RelationList,
  phrase: (kind: RelationKind) => string,
): { links: LayoutLink[]; offGraph: HoverRelations } {
  const boxes = new Set(nodes.flatMap((n) => (n.data.kind === "box" && n.data.unitId ? [n.data.unitId] : [])));
  const hoveredIsCenter = nodes.find((n) => n.id === hovered)?.data.kind === "center";
  const offGraph = splitHoverRelations(hovered, list, nodeOfUnits(nodes), boxes, phrase,
    hoveredIsCenter ? new Set(nodes.map((n) => n.id)) : undefined);
  return { links: hoveredIsCenter ? [] : offGraph.links, offGraph };
}

// The relations of the unit under the pointer, and the tiles they join, marked by kind. The boxes view reads the
// hovered unit's relations whole (`hoverList`, once read): those with units off the graph are listed beside it.
export function focusOf<D extends FocusNodeData, N extends FocusNode<D>>(
  flow: { nodes: N[]; links: LayoutLink[] },
  hovered: string | null,
  boxes: boolean,
  hoverList?: RelationList,
  phrase: (kind: RelationKind) => string = kindLabel,
): Focus<N> | null {
  if (!hovered) return null;
  const hoveredNode = flow.nodes.find((n) => n.id === hovered);
  // The graph view draws the center's relations already.
  if (!boxes && hoveredNode?.data.kind === "center") return null;
  let links = flow.links.filter((l) => l.source === hovered || l.target === hovered);
  let offGraph: HoverRelations | null = null;
  if (boxes && hoverList) ({ links, offGraph } = readRelations(flow.nodes, hovered, hoverList, phrase));
  // A relation read twice (a synchronous one from each end) draws once.
  const seen = new Set<string>();
  links = links.filter((l) => !seen.has(linkKey(l)) && !!seen.add(linkKey(l)));
  if (boxes) {
    // The center holds its children: that it contains them needs no arc.
    const dataOf = new Map(flow.nodes.map((n) => [n.id, n.data]));
    links = links.filter((l) => !(l.kind === "hierarchy" && dataOf.get(l.source)?.kind === "center" && dataOf.get(l.target)?.zone === "children"));
  }
  const joined = new Map<string, LinkKind>();
  for (const l of links) {
    const other = l.source === hovered ? l.target : l.source;
    // A unit related in both ways keeps the hierarchy's color.
    if (joined.get(other) !== "hierarchy") joined.set(other, l.kind);
  }
  const nodes = flow.nodes.map((n) => {
    const mark: FocusNodeData["focus"] = n.id === hovered ? "self" : joined.get(n.id);
    return mark ? ({ ...n, data: { ...n.data, focus: mark } } as N) : n;
  });
  return { links, nodes, offGraph, label: hoveredNode?.data.label ?? "" };
}
