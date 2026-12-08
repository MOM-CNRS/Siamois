import {useCallback, useEffect, useMemo, useRef, useState} from "react";
import {
    Background,
    Controls,
    type Edge,
    Handle,
    MarkerType,
    type Node,
    type NodeProps,
    Position,
    ReactFlow,
    Panel,
    ViewportPortal
} from "@xyflow/react";
import "@xyflow/react/dist/style.css";
import {useQuery} from "@tanstack/react-query";
import {Button} from "primereact/button";
import {OverlayPanel} from "primereact/overlaypanel";
import {queryKeys} from "../../../api/queryKeys";
import {usePersistedPaneState} from "../../../panels/pane/persistedPaneState";
import {useCanEdit} from "../../../panels/pane/writeMode";
import {entityChipStyle} from "../../../fields/display";
import {editContextOf} from "../../../fields/editContext";
import {t} from "../../../i18n";
import type {EntityPreview} from "../../shared/types";
import {layoutGraph, type LayoutLabels, type LayoutLink, type LayoutNode, type LinkKind, type SectionKey} from "./layout";
import {type ChildLine, type Connector, layoutBoxes} from "./boxLayout";
import {routePath} from "../../project/stratigraphy/StratigraphyTab";
import {getParentUnits} from "./api";
import {kindLabel, zoneTitle} from "./labels";
import {type HoverRelations, typeLabel, useHoverRelations} from "./hoverRelations";
import {focusOf, nextHovered} from "./graphFocus";
import {RelationsList, RelationsListControls, RelationsListEnd} from "./RelationsList";
import {type RelationsMode, RelationsToolbar} from "./RelationsToolbar";
import {isHierarchy, isStratigraphy, useRelationLinkEditor} from "./useRelationLinkEditor";
import {useRelationGraph} from "./useRelationGraph";
import {useRelationList} from "./useRelationList";
import type {GraphUnitRef, GraphZone, RelationGraph, ZoneKey} from "./types";
import {useToastOnChange} from "../../../notify/NotifyProvider";

// What a node can do. Absent when the caller cannot write (a read-only graph still opens units).
interface NodeActions {
  open: (unitId: string, label: string) => void;
  // The pointer enters (on) or leaves a unit: its relations with the other units show while it is on it.
  hover?: (nodeId: string, on: boolean) => void;
  add?: (zone: ZoneKey, anchor: HTMLElement) => void;
  edit?: (zone: ZoneKey, ref: GraphUnitRef, anchor: HTMLElement) => void;
  remove?: (zone: ZoneKey, ref: GraphUnitRef, anchor: HTMLElement) => void;
  // Stratigraphy view: relates a unit of the parent with no relation yet to the current unit.
  link?: (unitId: string, label: string, anchor: HTMLElement) => void;
}

interface GraphNodeData extends Record<string, unknown> {
  label: string;
  kind: LayoutNode["kind"];
  muted?: boolean;
  zone?: ZoneKey;
  section?: SectionKey;
  alignStart?: boolean;
  unitId?: string;
  // The unit under the pointer ("self") and the ones it is related to, by kind of relation.
  focus?: "self" | LinkKind;
  addable?: boolean;
  // How many relations the unit has with units other than the center.
  linkCount?: number;
  ref?: GraphUnitRef;
  // Stratigraphy view: the center holds its children; a zone's frame is tinted.
  container?: boolean;
  tinted?: boolean;
  // Boxes view: where a unit stands with the parent shown.
  inParent?: boolean;
  outsideParent?: boolean;
  sameParent?: boolean;
  actions: NodeActions;
}

const SIDES: Array<[string, Position]> = [["top", Position.Top], ["bottom", Position.Bottom], ["left", Position.Left], ["right", Position.Right]];

// The side of the center an edge leaves from and the side of the unit it reaches, by zone: hierarchy
// runs vertically, stratigraphy goes out to the right.
function handlesOf(zone: ZoneKey): { source: string; target: string; type: string } {
  if (zone === "parents") return { source: "src-top", target: "tgt-bottom", type: "smoothstep" };
  if (zone === "children") return { source: "src-bottom", target: "tgt-top", type: "smoothstep" };
  return { source: "src-right", target: "tgt-left", type: "default" };
}

// A node's classes: its kind, and where it stands.
function nodeClass(data: GraphNodeData): string {
  return [
    "sia-graph-node",
    `sia-graph-node-${data.kind}`,
    data.container && "sia-graph-node-container",
    data.inParent && "sia-graph-node-in-parent",
    data.alignStart && "sia-graph-node-start",
    data.sameParent && "sia-graph-node-same-parent",
    data.outsideParent && "sia-graph-node-outside-parent",
    data.focus && `sia-graph-node-focus-${data.focus}`,
  ].filter(Boolean).join(" ");
}

function IconButton({ icon, title, onClick }: Readonly<{ icon: string; title: string; onClick: (anchor: HTMLElement) => void }>) {
  return (
    <button
      type="button"
      className="sia-graph-icon-button nodrag nopan"
      title={title}
      aria-label={title}
      onClick={(e) => { e.stopPropagation(); onClick(e.currentTarget); }}
    >
      <i className={icon} />
    </button>
  );
}

function GraphNode({ id, data }: Readonly<NodeProps<Node<GraphNodeData>>>) {
  const [hovered, setHovered] = useState(false);
  const leaveTimer = useRef<ReturnType<typeof setTimeout>>();
  const { actions } = data;
  const isUnit = data.kind === "unit";
  // The center's relations show too, where the view says so (the stratigraphy view lists those off the graph).
  const hoverable = isUnit || data.kind === "center";
  const enter = () => { clearTimeout(leaveTimer.current); setHovered(true); if (hoverable) actions.hover?.(id, true); };
  // A short grace period, so crossing from the node to its buttons doesn't close them.
  const leave = () => { leaveTimer.current = setTimeout(() => { setHovered(false); if (hoverable) actions.hover?.(id, false); }, 250); };
  useEffect(() => () => clearTimeout(leaveTimer.current), []);

  const hasHandles = isUnit || data.kind === "center" || data.kind === "zone";
  const open = isUnit && data.unitId ? () => actions.open(data.unitId!, data.label) : undefined;
  return (
    <div className="sia-graph-node-wrap" onMouseEnter={enter} onMouseLeave={leave} onFocus={enter} onBlur={leave}>
      <div
        className={nodeClass(data)}
        title={data.label}
        // A unit opens on click or Enter.
        role={open ? "link" : undefined}
        tabIndex={open ? 0 : undefined}
        onClick={open}
        onKeyDown={open ? (e) => { if (e.key === "Enter") open(); } : undefined}
      >
        {hasHandles && SIDES.map(([name, position]) => (
          <span key={name}>
            <Handle id={`src-${name}`} type="source" position={position} className="sia-graph-handle" isConnectable={false} />
            <Handle id={`tgt-${name}`} type="target" position={position} className="sia-graph-handle" isConnectable={false} />
          </span>
        ))}
        {data.label}
        {data.kind === "zone" && data.addable && actions.add && data.zone && (
          <IconButton icon="pi pi-plus" title={t("recordingUnit.graph.add")} onClick={(anchor) => actions.add?.(data.zone!, anchor)} />
        )}
      </div>
      {isUnit && !!data.linkCount && !data.focus && (
        // The unit has other relations than the one with the center: the pointer shows them.
        <span className="sia-graph-node-links">
          <i className="pi pi-share-alt" aria-hidden="true" />{data.linkCount}
        </span>
      )}
      {isUnit && hovered && data.unitId && (
        <div className="sia-graph-node-actions">
          {actions.edit && isStratigraphy(data.zone) && data.ref && (
            <IconButton icon="pi pi-pencil" title={t("recordingUnit.graph.edit")} onClick={(anchor) => actions.edit?.(data.zone!, data.ref!, anchor)} />
          )}
          {actions.link && data.sameParent && (
            <IconButton icon="pi pi-link" title={t("recordingUnit.graph.linkToCurrent")} onClick={(anchor) => actions.link?.(data.unitId!, data.label, anchor)} />
          )}
          {actions.remove && data.ref && !data.sameParent && (
            <IconButton icon="pi pi-trash" title={t("recordingUnit.graph.delete")} onClick={(anchor) => actions.remove?.(data.zone!, data.ref!, anchor)} />
          )}
        </div>
      )}
    </div>
  );
}

// The frame around a zone: pure background, nothing in it reacts. In the stratigraphy view, also the parent's box (its
// name, on its bottom border, opens it; the parents' tabs and "+" stand apart, in the graph's corner).
function FrameNode({ data }: Readonly<NodeProps<Node<GraphNodeData>>>) {
  if (data.kind === "box") {
    const open = data.unitId ? () => data.actions.open(data.unitId!, data.label) : undefined;
    return (
      <div className="sia-graph-box">
        <div className="sia-graph-box-tabs nodrag nopan">
          <button type="button" className="sia-graph-box-name" title={t("recordingUnit.graph.openParent", { label: data.label })} onClick={open}>
            {data.label}
            <i className="bi bi-box-arrow-up-right" aria-hidden="true" />
          </button>
        </div>
      </div>
    );
  }
  if (data.section) {
    return <div className={`sia-graph-section sia-graph-section-${data.section}`}><span className="sia-graph-section-title">{data.label}</span></div>;
  }
  return <div className={`sia-graph-frame sia-graph-frame-${data.zone ?? "none"}${data.tinted ? " sia-graph-frame-tinted" : ""}${data.muted ? " sia-graph-frame-muted" : ""}`} />;
}

export const nodeTypes = { graph: GraphNode, frame: FrameNode };


// Stratigraphy view: the relations of the unit under the pointer with units the graph doesn't show.
export function OffGraphRelations({ label, relations }: Readonly<{ label: string; relations: HoverRelations }>) {
  const shown = relations.absent.slice(0, OFF_GRAPH_MAX);
  const more = relations.absent.length - shown.length + relations.unread;
  return (
    <div className="sia-graph-off-graph">
      <div className="sia-graph-off-graph-title">{t("recordingUnit.graph.offGraph", { label })}</div>
      <ul>
        {shown.map((row) => (
          <li key={`${row.kind}:${row.unit.resourceId}`}>
            <span className="sia-graph-off-graph-kind">{kindLabel(row.kind)}</span>
            <span>{row.unit.label ?? row.unit.resourceId}</span>
            {typeLabel(row, kindLabel(row.kind)) && <span className="sia-graph-off-graph-type">{typeLabel(row, kindLabel(row.kind))}</span>}
            {row.unit.link?.uncertain && <span className="sia-graph-off-graph-type">?</span>}
          </li>
        ))}
      </ul>
      {more > 0 && <div className="sia-graph-off-graph-more">{t("recordingUnit.graph.more", { count: more })}</div>}
    </div>
  );
}

const OFF_GRAPH_MAX = 15;

interface ParentPickerProps {
  // Opens the parent of the active tab.
  onOpen?: () => void;
  parents: GraphUnitRef[];
  // Parents the graph doesn't carry.
  hidden: number;
  active?: string;
  onPick: (id: string) => void;
  // Absent when the caller cannot write.
  onAdd?: (anchor: HTMLElement) => void;
}

// Stratigraphy view: the parent whose box shows, one tab per parent of the center (the first by default), and "+" to add one.
export function ParentPicker({ onOpen, parents, hidden, active, onPick, onAdd }: Readonly<ParentPickerProps>) {
  const current = parents.some((p) => p.resourceId === active) ? active : parents[0]?.resourceId;
  return (
    <div className="sia-graph-parent-picker" role="tablist" aria-label={t("recordingUnit.graph.parents")}>
      <span className="sia-graph-parent-picker-title">{t("recordingUnit.graph.parents")}</span>
      {parents.map((p) => {
        const isCurrent = p.resourceId === current;
        const label = p.label ?? p.resourceId;
        return (
          <button
            key={p.resourceId}
            type="button"
            role="tab"
            aria-selected={isCurrent}
            className={`sia-graph-parent-tab${isCurrent ? " is-active" : ""}`}
            title={isCurrent && onOpen ? t("recordingUnit.graph.openParent", { label }) : label}
            onClick={() => (isCurrent && onOpen ? onOpen() : onPick(p.resourceId))}
          >
            {label}
            {isCurrent && onOpen && <i className="bi bi-box-arrow-up-right" aria-hidden="true" />}
          </button>
        );
      })}
      {hidden > 0 && <span className="sia-graph-parent-picker-more">{t("recordingUnit.graph.more", { count: hidden })}</span>}
      {onAdd && (
        <Button
          type="button"
          icon="pi pi-plus"
          text
          rounded
          size="small"
          className="sia-graph-parent-add"
          aria-label={t("recordingUnit.graph.addParent")}
          tooltip={t("recordingUnit.graph.addParent")}
          tooltipOptions={{ position: "bottom" }}
          onClick={(e) => onAdd(e.currentTarget)}
        />
      )}
    </div>
  );
}

const FRAME_KINDS = new Set<LayoutNode["kind"]>(["frame", "section", "box"]);

// Behind the tiles and the arrows: a section behind everything, a frame or a box behind the tiles.
function zIndexOf(kind: LayoutNode["kind"]): number | undefined {
  if (kind === "section") return -2;
  return kind === "frame" || kind === "box" ? -1 : undefined;
}

// The hierarchy keeps the hierarchy section's color, the stratigraphy (synchronous included) its own.
const KIND_COLORS: Record<LinkKind, string> = {
  hierarchy: "var(--primary-color, #3b82f6)",
  stratigraphy: "var(--orange-500, #f97316)",
  synchronous: "var(--orange-500, #f97316)",
};

interface Point {
  x: number;
  y: number;
}

const centerOf = (n: Node): Point => ({ x: n.position.x + (n.width ?? 0) / 2, y: n.position.y + (n.height ?? 0) / 2 });

// Where the line from a tile's center to a point leaves the tile's border.
function borderToward(node: Node, toward: Point): Point {
  const c = centerOf(node);
  const w = (node.width ?? 0) / 2 || 1;
  const h = (node.height ?? 0) / 2 || 1;
  const dx = toward.x - c.x;
  const dy = toward.y - c.y;
  if (dx === 0 && dy === 0) return c;
  const scale = 1 / Math.max(Math.abs(dx) / w, Math.abs(dy) / h);
  return { x: c.x + dx * scale, y: c.y + dy * scale };
}

// An arc from a tile to another, bulging to the side of its direction: however near the two tiles are, the arc
// leaves room to be seen and to carry its label at its top.
function arcBetween(from: Node, to: Node): { path: string; label: Point } {
  const a = centerOf(from);
  const b = centerOf(to);
  const dist = Math.hypot(b.x - a.x, b.y - a.y) || 1;
  const bulge = Math.max(ARC_MIN_BULGE, dist * 0.25);
  // A quadratic curve's top is half way to its control point.
  const control = { x: (a.x + b.x) / 2 - ((b.y - a.y) / dist) * bulge * 2, y: (a.y + b.y) / 2 + ((b.x - a.x) / dist) * bulge * 2 };
  const start = borderToward(from, control);
  const end = borderToward(to, control);
  return {
    path: `M ${start.x} ${start.y} Q ${control.x} ${control.y} ${end.x} ${end.y}`,
    label: { x: (start.x + 2 * control.x + end.x) / 4, y: (start.y + 2 * control.y + end.y) / 4 },
  };
}

const ARC_MIN_BULGE = 45;

// The relations no line draws already: those between related children light their line instead.
function undrawn(links: LayoutLink[], lines: ChildLine[] = []): LayoutLink[] {
  const drawn = new Set(lines.flatMap((l) => [`${l.source}|${l.target}`, `${l.target}|${l.source}`]));
  return links.filter((l) => l.kind === "hierarchy" || !drawn.has(`${l.source}|${l.target}`));
}

// The relations of the unit under the pointer, drawn over the graph: an arc in the color of its kind, from the
// parent to the child or the more recent unit to the older one, saying what the relation is — its type, or its
// kind when it has none. Above the tiles and the other lines, so it reads whatever is behind it.
function FocusLines({ links, nodes }: Readonly<{ links: LayoutLink[]; nodes: Node<GraphNodeData>[] }>) {
  const byId = new Map(nodes.map((n) => [n.id, n]));
  const lines = links.flatMap((link) => {
    const from = byId.get(link.source);
    const to = byId.get(link.target);
    return from && to ? [{ link, ...arcBetween(from, to) }] : [];
  });
  const kinds = [...new Set(lines.map((l) => l.link.kind))];
  return (
    <ViewportPortal>
      <svg className="sia-graph-focus" width={1} height={1}>
        <defs>
          {kinds.map((kind) => (
            <marker key={kind} id={`sia-focus-arrow-${kind}`} viewBox="0 0 10 10" refX="9" refY="5" markerWidth="8" markerHeight="8" orient="auto-start-reverse">
              <path d="M 0 0 L 10 5 L 0 10 z" fill={KIND_COLORS[kind]} />
            </marker>
          ))}
        </defs>
        {lines.map(({ link, path }) => (
          <path
            key={link.id}
            d={path} fill="none"
            stroke={KIND_COLORS[link.kind]} strokeWidth={2}
            strokeDasharray={link.uncertain ? "5 4" : undefined}
            markerEnd={link.kind === "synchronous" ? undefined : `url(#sia-focus-arrow-${link.kind})`}
          />
        ))}
      </svg>
      {lines.map(({ link, label }) => (
        <div
          key={link.id}
          className="sia-graph-focus-label"
          style={{ left: label.x, top: label.y, borderColor: KIND_COLORS[link.kind], color: KIND_COLORS[link.kind] }}
        >
          {link.label ?? link.phrase}{link.uncertain ? " ?" : ""}
        </div>
      ))}
    </ViewportPortal>
  );
}

// The boxes view's lines from the center to its stratigraphic zones, drawn over the frames and the parent's box.
function ZoneConnectors({ connectors }: Readonly<{ connectors: Connector[] }>) {
  return (
    <ViewportPortal>
      <svg className="sia-graph-connectors" width={1} height={1}>
        {connectors.flatMap(({ id, double, from, to }) =>
          (double ? [-3, 3] : [0]).map((offset) => (
            <line key={`${id}:${offset}`} x1={from.x} y1={from.y + offset} x2={to.x} y2={to.y + offset} />
          )),
        )}
      </svg>
    </ViewportPortal>
  );
}

// The stratigraphy among the center's children; the lines of the unit under the pointer are lit.
function ChildLines({ lines, hovered }: Readonly<{ lines: ChildLine[]; hovered: string | null }>) {
  return (
    <ViewportPortal>
      <svg className="sia-graph-connectors" width={1} height={1}>
        <defs>
          <marker id="sia-child-arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="5" markerHeight="5" orient="auto">
            <path d="M 0 0 L 10 5 L 0 10 z" fill="context-stroke" stroke="none" />
          </marker>
        </defs>
        {lines.flatMap((line) =>
          (line.double ? [-2.5, 2.5] : [0]).map((offset) => (
            <path
              key={`${line.id}:${offset}`}
              d={routePath(line.points, [], offset)}
              className={line.source === hovered || line.target === hovered ? "is-lit" : undefined}
              fill="none"
              strokeDasharray={line.uncertain ? "5 4" : undefined}
              markerEnd={line.double ? undefined : "url(#sia-child-arrow)"}
            />
          )),
        )}
      </svg>
    </ViewportPortal>
  );
}

function labelsFor(): LayoutLabels {
  const zones: ZoneKey[] = ["parents", "children", "anterior", "synchronous", "posterior", "others"];
  return {
    zone: Object.fromEntries(zones.map((zone) => [zone, zoneTitle(zone)])) as LayoutLabels["zone"],
    section: { hierarchy: t("recordingUnit.graph.section.hierarchy"), stratigraphy: t("recordingUnit.graph.section.stratigraphy") },
    notApplicable: t("recordingUnit.graph.notApplicable"),
    more: (count) => t("recordingUnit.graph.more", { count }),
  };
}

function flowNodes(layoutNodes: LayoutNode[], actions: NodeActions): Node<GraphNodeData>[] {
  return layoutNodes.map<Node<GraphNodeData>>((n) => ({
    id: n.id,
    type: FRAME_KINDS.has(n.kind) ? "frame" : "graph",
    position: { x: n.x, y: n.y },
    width: n.width,
    height: n.height,
    data: {
      label: n.label, kind: n.kind, muted: n.muted, zone: n.zone, section: n.section, unitId: n.unitId, addable: n.addable,
      linkCount: n.linkCount, ref: n.ref, container: n.container, tinted: n.tinted,
      inParent: n.inParent, outsideParent: n.outsideParent, sameParent: n.sameParent, alignStart: n.alignStart,
      actions,
    },
    draggable: false,
    // React Flow switches pointer events off on a node that can't be dragged or selected, and ours hold buttons (a box, its title).
    selectable: !FRAME_KINDS.has(n.kind) || n.kind === "box",
    connectable: false,
    zIndex: zIndexOf(n.kind),
  }));
}



// The boxes view (boxLayout.ts) as React Flow nodes. No edge: the lines to the zones are drawn apart, and the relations
// of the unit under the pointer show.
export function toBoxFlow(graph: RelationGraph, actions: NodeActions, editable: boolean, parent?: string, parentUnits?: GraphZone): { nodes: Node<GraphNodeData>[]; edges: Edge[]; links: LayoutLink[]; connectors: Connector[]; childLines: ChildLine[] } {
  // Each stratigraphic zone says what its units are to this one: "Postérieur à US 12" above, "Antérieur à US 12" below.
  const base = labelsFor();
  const center = graph.center.label ?? graph.center.resourceId;
  const labels: LayoutLabels = {
    ...base,
    zone: {
      ...base.zone,
      posterior: t("recordingUnit.graph.box.posterior", { label: center }),
      anterior: t("recordingUnit.graph.box.anterior", { label: center }),
      synchronous: t("recordingUnit.graph.box.synchronous", { label: center }),
    },
  };
  const layout = layoutBoxes(graph, labels, { editable, parent, parentUnits });
  return { nodes: flowNodes(layout.nodes, actions), edges: [], links: layout.links, connectors: layout.connectors, childLines: layout.childLines };
}

export function toFlow(graph: RelationGraph, actions: NodeActions, editable: boolean, detailed = false): { nodes: Node<GraphNodeData>[]; edges: Edge[]; links: LayoutLink[] } {
  const layout = layoutGraph(graph, labelsFor(), { editable, detailed });
  const nodes = flowNodes(layout.nodes, actions);
  const edges = layout.edges.map<Edge>((e) => ({
    id: e.id,
    source: e.source,
    target: e.target,
    label: e.label,
    sourceHandle: handlesOf(e.zone).source,
    targetHandle: handlesOf(e.zone).target,
    type: handlesOf(e.zone).type,
    style: e.dashed ? { strokeDasharray: "5 4" } : undefined,
    markerEnd: isHierarchy(e.zone) || !detailed ? { type: MarkerType.ArrowClosed } : undefined,
  }));
  return { nodes, edges, links: layout.links };
}

interface Props {
  entity: { id: string | number; projectId?: string | null; type?: { id?: string | number; resourceId?: string | number } | null; _permissions?: { canEdit?: boolean } };
  organizationId?: number;
  onNavigate?: (entityType: string, id?: string | number) => void;
  // A unit opens in the overview panel when the fiche has one (it is in the main panel), else in place.
  onOpenOverview?: (entityType: string, id: string | number, preview?: EntityPreview) => void;
  // After a link changed: the fiche's own counts and lists are stale.
  onChanged?: () => void;
}

// The relations of a recording unit, as a graph or as a list. The graph has the unit in the middle,
// its parents above, its children below, its stratigraphic relations on the right (the more recent
// above its level, the synchronous ones on it, the older below), and the rest (not applicable yet)
// on the left once it has any; the list has them all in one table, each saying what kind of relation it is. Both
// read zone-grouped resources, so they don't know how a relation is stored; every unit can be
// opened, edited or unlinked, and added to, from either.
// The key the canvas is remounted with when the display changes, so the view fits the new layout.
function viewKey(mode: RelationsMode, detailed: boolean): string {
  if (mode === "boxes") return "boxes";
  return detailed ? "detailed" : "simplified";
}

// Whether the unit under the pointer has relations the graph doesn't show, to list beside it.
// The parent whose box the boxes view draws: the one picked, else the first.
function shownParentOf(data: RelationGraph | undefined, picked: string | undefined): GraphUnitRef | undefined {
  const parents = data?.parents.values ?? [];
  return parents.find((p) => p.resourceId === picked) ?? parents[0];
}

// The unit under the pointer, in the boxes view only (the one whose relations are read whole).
function hoveredUnitOf(flow: { nodes: Array<Node<GraphNodeData>> } | null, hovered: string | null, boxes: boolean): string | undefined {
  if (!boxes || !hovered) return undefined;
  return flow?.nodes.find((n) => n.id === hovered)?.data.unitId;
}

// Opens a unit, when there is one.
function opener(unit: GraphUnitRef | undefined, open: (unitId: string, label: string) => void): (() => void) | undefined {
  return unit && (() => open(unit.resourceId, unit.label ?? unit.resourceId));
}

function showsOffGraph(offGraph: HoverRelations | null | undefined): offGraph is HoverRelations {
  return !!offGraph && (offGraph.absent.length > 0 || offGraph.unread > 0);
}

export function RelationGraphTab({ entity, organizationId, onNavigate, onOpenOverview, onChanged }: Readonly<Props>) {
  const recordingUnitId = entity.id;
  const canEdit = useCanEdit(entity);
  const list = useRelationList(recordingUnitId);
  const [mode, setMode] = usePersistedPaneState<RelationsMode>("relationsMode", "graph", {
    isValid: (saved) => saved === "graph" || saved === "boxes" || saved === "list",
  });
  const { data, isLoading, isError } = useRelationGraph(recordingUnitId);
  const [detailed, setDetailed] = usePersistedPaneState("detailedLinks", false, { isValid: (saved) => typeof saved === "boolean" });
  const [hovered, setHovered] = useState<string | null>(null);
  const typeConceptId = editContextOf(entity, "recordingUnit", organizationId).typeConceptId;
  const editor = useRelationLinkEditor({
    unitId: recordingUnitId,
    projectId: entity.projectId,
    organizationId,
    typeConceptId,
    fields: data?.fields,
    onChanged,
  });
  const { add, edit, remove } = editor;
  // The unit of the parent being linked to this one, and the menu that picks how.
  const linkMenu = useRef<OverlayPanel>(null);
  const [linking, setLinking] = useState<{ unitId: string; label: string } | null>(null);
  const link = useCallback((unitId: string, label: string, anchor: HTMLElement) => {
    setLinking({ unitId, label });
    linkMenu.current?.show(null, anchor);
  }, []);
  useToastOnChange(list.error != null ? t("recordingUnit.relations.error") : null);
  useToastOnChange(editor.failure);

  const open = useMemo(
    () => (unitId: string, label: string) => (onOpenOverview ?? onNavigate)?.("recordingUnit", unitId, { label, tab: "graph" }),
    [onNavigate, onOpenOverview],
  );
  const hover = useCallback((nodeId: string, on: boolean) => setHovered((current) => nextHovered(current, nodeId, on)), []);
  // The parent whose box the boxes view draws: the first until another tab is picked.
  const [parent, setParent] = useState<string | undefined>(undefined);
  const shownParent = shownParentOf(data, parent);
  // The shown parent's units, so those with no relation to this one show in its box too.
  const parentUnits = useQuery({
    queryKey: queryKeys.parentUnits(shownParent?.resourceId ?? ""),
    queryFn: () => getParentUnits(shownParent!.resourceId),
    enabled: mode === "boxes" && !!shownParent,
  });
  const actions = useMemo<NodeActions>(() => ({
    open,
    hover,
    ...(canEdit ? { add, edit, remove, link } : {}),
  }), [canEdit, open, hover, add, edit, remove, link]);

  const flow = useMemo<(ReturnType<typeof toFlow> & { connectors?: Connector[]; childLines?: ChildLine[] }) | null>(() => {
    if (!data) return null;
    if (mode === "boxes") return toBoxFlow(data, actions, canEdit, parent, parentUnits.data);
    return toFlow(data, actions, canEdit, detailed);
  }, [data, actions, canEdit, detailed, mode, parent, parentUnits.data]);

  // The relations of the unit under the pointer, and the tiles they join, colored by kind.
  // The stratigraphy view reads the hovered unit's relations whole: those with units off the graph are listed beside it.
  const hoveredUnit = hoveredUnitOf(flow, hovered, mode === "boxes");
  const hoverRelations = useHoverRelations(hoveredUnit, mode === "boxes");
  // Only the hovered unit's own relations count: a unit left keeps its read list in the cache.
  const hoverList = hoveredUnit ? hoverRelations.data : undefined;
  const focus = useMemo(() => flow && focusOf(flow, hovered, mode === "boxes", hoverList), [flow, hovered, mode, hoverList]);

  // The list's own controls, in the list mode; its "+" for a writer.
  const writer = canEdit ? editor : undefined;
  const listSlots = mode === "list"
    ? { start: <RelationsListControls list={list} />, end: <RelationsListEnd list={list} editor={data && writer} /> }
    : {};
  const toolbar = (
    <RelationsToolbar
      mode={mode}
      onModeChange={setMode}
      detailed={detailed}
      onDetailedChange={setDetailed}
      {...listSlots}
    />
  );

  if (mode === "list") {
    return (
      <div className="sia-relation-graph" style={entityChipStyle("recordingUnit")}>
        {toolbar}
        <div className="entity-list-panel embedded">
          <RelationsList list={list} onOpen={open} editor={writer} />
        </div>
        {editor.overlays}
      </div>
    );
  }

  if (isLoading) return <p className="sia-relation-graph-message">{t("recordingUnit.graph.loading")}</p>;
  if (isError || !flow) return <p className="sia-relation-graph-message">{t("recordingUnit.graph.error")}</p>;

  return (
    <div className="sia-relation-graph" style={entityChipStyle("recordingUnit")}>
      {toolbar}
      <div className="sia-relation-graph-canvas">
      <ReactFlow
        // Remounted with the unit shown and the display mode, so the view fits (centered) each new fiche and layout.
        key={`${data?.center.resourceId ?? recordingUnitId}|${viewKey(mode, detailed)}`}
        nodes={focus?.nodes ?? flow.nodes}
        edges={flow.edges}
        nodeTypes={nodeTypes}
        // The center holds its children's tiles: selecting it mustn't lift it over them.
        elevateNodesOnSelect={false}
        fitView
        // A zone with many units is tall: the default minimum zoom (0.5) would keep it from fitting.
        minZoom={0.1}
        fitViewOptions={{ padding: 0.15 }}
        // Fit again once the canvas has its final size: the first fit can run while it is still settling.
        onInit={(instance) => requestAnimationFrame(() => void instance.fitView({ padding: 0.15 }))}
        nodesDraggable={false}
        nodesConnectable={false}
        elementsSelectable
        proOptions={{ hideAttribution: true }}
      >
        <Background />
        {/* The parents apart from the box: which one it draws, and "+" to add one. */}
        {mode === "boxes" && data && (canEdit || data.parents.values.length > 0) && (
          <Panel position="top-left">
            <ParentPicker
              parents={data.parents.values}
              hidden={data.parents.total - data.parents.values.length}
              active={parent}
              onPick={setParent}
              onOpen={opener(shownParent, actions.open)}
              onAdd={canEdit ? (anchor) => add("parents", anchor) : undefined}
            />
          </Panel>
        )}
        {flow.connectors && <ZoneConnectors connectors={flow.connectors} />}
        {flow.childLines && <ChildLines lines={flow.childLines} hovered={hovered} />}
        {focus && <FocusLines links={undrawn(focus.links, flow.childLines)} nodes={focus.nodes} />}
        {focus && showsOffGraph(focus.offGraph) && (
          <Panel position="top-right">
            <OffGraphRelations label={focus.label} relations={focus.offGraph} />
          </Panel>
        )}
        <Controls showInteractive={false} />
      </ReactFlow>
      </div>
      <OverlayPanel ref={linkMenu} onHide={() => setLinking(null)} className="sia-graph-link-menu">
        {linking && (
          <div className="sia-graph-link-menu-body">
            <span className="sia-graph-link-menu-title">{t("recordingUnit.graph.linkTitle", { label: linking.label })}</span>
            {(["posterior", "synchronous", "anterior"] as const).map((zone) => (
              <Button
                key={zone}
                type="button"
                text
                size="small"
                label={zoneTitle(zone)}
                onClick={() => {
                  linkMenu.current?.hide();
                  void editor.link(zone, linking.unitId);
                }}
              />
            ))}
          </div>
        )}
      </OverlayPanel>
      {editor.overlays}
    </div>
  );
}
