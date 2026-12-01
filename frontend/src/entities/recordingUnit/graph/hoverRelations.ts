import {useQuery} from "@tanstack/react-query";
import {getRelationList} from "./api";
import type {LayoutLink, LinkKind} from "./layout";
import type {RelationKind, RelationList, RelationRow} from "./types";

// The stratigraphy view reads the relations of the unit under the pointer whole, not only those the graph carries: the
// ones with units on the graph are drawn as arcs, the others listed beside it.

// How many relations of the hovered unit are read: past them, the list says how many more there are.
export const HOVER_LIMIT = 100;

export function useHoverRelations(unitId: string | undefined, enabled: boolean) {
  return useQuery({
    queryKey: ["relation-hover", unitId ?? ""] as const,
    queryFn: () => getRelationList(unitId!, { kinds: [], offset: 0, limit: HOVER_LIMIT, sort: "kind:asc" }),
    enabled: enabled && !!unitId,
    staleTime: 30_000,
  });
}

export interface HoverRelations {
  // A relation with a unit on the graph, drawn as an arc.
  links: LayoutLink[];
  // The relations with units the graph doesn't show.
  absent: RelationRow[];
  // How many relations weren't read at all.
  unread: number;
}

const plain = (text: string) => text.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase().trim();

// A relation's type, unless it only says its kind again ("antérieur à" on an anterior one, "synchrone avec" on a
// synchronous one): then it adds nothing.
export function typeLabel(row: RelationRow, kind: string): string | undefined {
  const label = row.unit.qualifier?.concept?.label?.trim();
  if (!label) return undefined;
  const word = plain(kind).split(/\s+/)[0];
  return word && plain(label).startsWith(word) ? undefined : label;
}

// The key of a drawn relation: a synchronous one has no direction, so its two readings are one.
export function linkKey(link: { source: string; target: string; kind: string }): string {
  const ends = link.kind === "synchronous" ? [link.source, link.target].sort((a, b) => a.localeCompare(b)) : [link.source, link.target];
  return `${ends[0]}>${ends[1]}:${link.kind}`;
}

// Where a relation of kind `kind` (where the other unit stands for the hovered one) runs: from the parent to the child,
// from the more recent unit to the older one.
function directed(kind: RelationKind, hovered: string, other: string): { source: string; target: string; kind: LinkKind } {
  switch (kind) {
    case "parents": return { source: other, target: hovered, kind: "hierarchy" };
    case "children": return { source: hovered, target: other, kind: "hierarchy" };
    case "anterior": return { source: hovered, target: other, kind: "stratigraphy" };
    case "posterior": return { source: other, target: hovered, kind: "stratigraphy" };
    default: return { source: hovered, target: other, kind: "synchronous" };
  }
}

// Splits the hovered unit's relations: those with a unit that has a node (`nodeOfUnit`, by unit id) become links between
// the two nodes, the others are absent; a unit in `elsewhere` (the parent drawn as a box) is neither. The center's
// relations are its zones: a unit shown in more than one (a child that is also older) is taken in the zone of the
// relation, when `zoneNodes` (every node id) has it.
export function splitHoverRelations(
  hoveredNode: string,
  list: RelationList,
  nodeOfUnit: Map<string, string>,
  elsewhere: Set<string>,
  phrase: (kind: RelationKind) => string,
  zoneNodes?: Set<string>,
): HoverRelations {
  const links: LayoutLink[] = [];
  const absent: RelationRow[] = [];
  for (const row of list.data) {
    const id = row.unit.resourceId;
    const inZone = `${row.kind}:${id}`;
    const node = zoneNodes?.has(inZone) ? inZone : nodeOfUnit.get(id);
    if (node === hoveredNode || elsewhere.has(id)) continue;
    if (!node) {
      absent.push(row);
      continue;
    }
    const way = directed(row.kind, hoveredNode, node);
    links.push({
      id: `hover:${way.source}>${way.target}:${row.kind}`, ...way,
      label: typeLabel(row, phrase(row.kind)), phrase: phrase(row.kind), uncertain: !!row.unit.qualifier?.uncertain,
    });
  }
  return { links, absent, unread: Math.max(0, list.meta.total - list.data.length) };
}
