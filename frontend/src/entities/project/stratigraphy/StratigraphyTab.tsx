import {memo, useCallback, useEffect, useMemo, useRef, useState} from "react";
import {
  Background,
  Controls,
  type Edge,
  EdgeLabelRenderer,
  type EdgeProps,
  Handle,
  MarkerType,
  type Node,
  type NodeProps,
  Position,
  ReactFlow,
} from "@xyflow/react";
import "@xyflow/react/dist/style.css";
import {useQuery} from "@tanstack/react-query";
import {Button} from "primereact/button";
import {MultiSelect} from "primereact/multiselect";
import {OverlayPanel} from "primereact/overlaypanel";
import {Toolbar} from "primereact/toolbar";
import {queryKeys} from "../../../api/queryKeys";
import {usePersistedPaneState} from "../../../panels/pane/persistedPaneState";
import {entityChipStyle} from "../../../fields/display";
import {t} from "../../../i18n";
import type {DetailTabHelpers} from "../../shared/types";
import {getProjectStratigraphy} from "./api";
import {
  bridges,
  type HarrisEdge,
  type HarrisLabels,
  type HarrisLayout,
  type HarrisNode,
  type Hop,
  HOP_RADIUS,
  layoutHarris,
  type Point,
} from "./harrisLayout";

interface Props {
  projectId: string | number;
  helpers: DetailTabHelpers;
}

interface HarrisData extends Record<string, unknown> {
  node: HarrisNode;
  // The pointer is on it, or on a tile it is linked to.
  focus?: "self" | "near";
  dim?: boolean;
  open?: (unitId: string, label: string) => void;
  toggle?: (boxId: string) => void;
}

const LABELS: HarrisLabels = {
  noColumn: (type) => t("project.stratigraphy.noColumn", { type }),
  folded: (label, count) => t("project.stratigraphy.folded", { label, count }),
};

// The class names that apply, in order.
const classes = (...names: Array<string | false | undefined>) => names.filter(Boolean).join(" ");

// A unit, or a folded box: opens on click; a folded box unfolds from its button.
const UnitNode = memo(function UnitNode({ data }: Readonly<NodeProps<Node<HarrisData>>>) {
  const { node, focus, dim } = data;
  const folded = node.kind === "folded";
  return (
    <div className={classes("sia-harris-unit", folded && "is-folded", focus && `is-${focus}`, dim && "is-dim")}>
      <Handle type="target" position={Position.Top} className="sia-harris-handle" isConnectable={false} />
      <button
        type="button"
        className="sia-harris-unit-label"
        title={t("project.stratigraphy.open", { label: node.label })}
        onClick={() => node.unitId && data.open?.(node.unitId, node.label)}
      >
        {node.label}
      </button>
      {folded && (
        <button
          type="button"
          className="sia-harris-toggle"
          aria-label={t("project.stratigraphy.unfold")}
          title={t("project.stratigraphy.unfold")}
          onClick={() => data.toggle?.(node.id.slice("folded:".length))}
        >
          <i className="bi bi-arrows-angle-expand" aria-hidden="true" />
        </button>
      )}
      <Handle type="source" position={Position.Bottom} className="sia-harris-handle" isConnectable={false} />
    </div>
  );
});

// A box around the units of a containing unit, its title bar opening it and folding the box.
const BoxNode = memo(function BoxNode({ data }: Readonly<NodeProps<Node<HarrisData>>>) {
  const { node } = data;
  return (
    <div className="sia-harris-box">
      <div className="sia-harris-box-title">
        <button type="button" className="sia-harris-box-label" title={t("project.stratigraphy.open", { label: node.label })}
          onClick={() => node.unitId && data.open?.(node.unitId, node.label)}>
          {node.label}
        </button>
        <button type="button" className="sia-harris-toggle" aria-label={t("project.stratigraphy.fold")} title={t("project.stratigraphy.fold")}
          onClick={() => data.toggle?.(node.id)}>
          <i className="bi bi-dash-lg" aria-hidden="true" />
        </button>
      </div>
    </div>
  );
});

// A column: a place of the chosen type, its name on top.
const ColumnNode = memo(function ColumnNode({ data }: Readonly<NodeProps<Node<HarrisData>>>) {
  const { node } = data;
  return (
    <div className={`sia-harris-column${(node.index ?? 0) % 2 ? " is-odd" : ""}`}>
      <div className="sia-harris-column-title">{node.label}</div>
    </div>
  );
});

const nodeTypes = { harrisUnit: UnitNode, harrisBox: BoxNode, harrisColumn: ColumnNode };

interface RouteData extends Record<string, unknown> {
  points: Point[];
  hops?: Hop[];
  // A synchrony: two parallel lines, as a Harris matrix draws it.
  double?: boolean;
}

// A line through the points at right angles, moved aside by offset (across each stretch), with a bridge at each hop.
export function routePath(points: Point[], hops: Hop[] = [], offset = 0): string {
  const normal = (p: Point, q: Point) => {
    const length = Math.hypot(q.x - p.x, q.y - p.y) || 1;
    return { x: -(q.y - p.y) / length, y: (q.x - p.x) / length };
  };
  const moved = points.map((p, i) => {
    const before = i > 0 ? normal(points[i - 1], p) : { x: 0, y: 0 };
    const after = i < points.length - 1 ? normal(p, points[i + 1]) : { x: 0, y: 0 };
    return { x: p.x + (before.x + after.x) * offset, y: p.y + (before.y + after.y) * offset };
  });
  let d = `M ${moved[0].x} ${moved[0].y}`;
  for (let i = 1; i < moved.length; i++) {
    const [p, q] = [moved[i - 1], moved[i]];
    const dir = Math.sign(q.x - p.x);
    const xs = hops.filter((h) => h.segment === i - 1).map((h) => h.x).sort((a, b) => (a - b) * dir);
    for (const x of xs) {
      // Over the crossed line, whichever way the stretch runs.
      d += ` L ${x - dir * HOP_RADIUS} ${p.y} A ${HOP_RADIUS} ${HOP_RADIUS} 0 0 ${dir > 0 ? 1 : 0} ${x + dir * HOP_RADIUS} ${p.y}`;
    }
    d += ` L ${q.x} ${q.y}`;
  }
  return d;
}

// A link, drawn along the route the layout gave it.
export function RouteEdge({ id, data, label, markerEnd }: Readonly<EdgeProps>) {
  const { points, hops, double } = data as RouteData;
  if (points.length < 2) return null;
  // The label on the longest stretch.
  let at = { x: points[0].x, y: points[0].y };
  let longest = -1;
  for (let i = 1; i < points.length; i++) {
    const length = Math.abs(points[i].x - points[i - 1].x) + Math.abs(points[i].y - points[i - 1].y);
    if (length > longest) {
      longest = length;
      at = { x: (points[i].x + points[i - 1].x) / 2, y: (points[i].y + points[i - 1].y) / 2 };
    }
  }
  return (
    <>
      {double ? (
        <>
          <path id={id} className="react-flow__edge-path" d={routePath(points, hops, 2.5)} fill="none" />
          <path className="react-flow__edge-path" d={routePath(points, hops, -2.5)} fill="none" />
        </>
      ) : (
        <path id={id} className="react-flow__edge-path" d={routePath(points, hops)} fill="none" markerEnd={markerEnd} />
      )}
      {label && (
        <EdgeLabelRenderer>
          <div className="sia-harris-edge-label" style={{ transform: `translate(-50%, -50%) translate(${at.x}px, ${at.y}px)` }}>
            {label}
          </div>
        </EdgeLabelRenderer>
      )}
    </>
  );
}

const edgeTypes = { route: RouteEdge };

const NODE_TYPE: Record<HarrisNode["kind"], string> = { column: "harrisColumn", box: "harrisBox", unit: "harrisUnit", folded: "harrisUnit" };
// The tiles above every link, lit or not: a link over a tile would take the pointer off it.
const NODE_Z: Record<HarrisNode["kind"], number> = { column: -2, box: -1, unit: 3, folded: 3 };

// A tile under the pointer, linked to the one under it, or neither (dimmed) while one is; nothing for the others.
function focusData(n: HarrisNode, hovered: string | null, near: ReadonlySet<string>): Pick<HarrisData, "focus" | "dim"> {
  if (!hovered || (n.kind !== "unit" && n.kind !== "folded")) return {};
  if (n.id === hovered) return { focus: "self" };
  if (near.has(n.id)) return { focus: "near" };
  return { dim: true };
}

function edgeClass(e: HarrisEdge, lit: boolean, hovered: string | null): string {
  let state: string | false = false;
  if (lit) state = "is-lit";
  else if (hovered) state = "is-dim";
  return classes("sia-harris-edge", `is-${e.kind}`, e.uncertain && "is-uncertain", state);
}

// The box a box or a folded tile stands for.
function boxIdOf(n: HarrisNode): string[] {
  if (n.kind === "box") return [n.id];
  if (n.kind === "folded") return [n.id.slice("folded:".length)];
  return [];
}

// The nodes and links React Flow draws for a layout, the hovered tile's links lit.
export function toHarrisFlow(
  layout: HarrisLayout,
  hovered: string | null,
  open: (unitId: string, label: string) => void,
  toggle: (boxId: string) => void,
): { nodes: Node<HarrisData>[]; edges: Edge[] } {
  const touches = (e: HarrisEdge) => e.source === hovered || e.target === hovered;
  const near = new Set<string>();
  for (const e of layout.edges) {
    if (e.source === hovered) near.add(e.target);
    if (e.target === hovered) near.add(e.source);
  }
  const nodes: Node<HarrisData>[] = layout.nodes.map((n) => ({
    id: n.id,
    type: NODE_TYPE[n.kind],
    position: { x: n.x, y: n.y },
    style: { width: n.width, height: n.height },
    zIndex: NODE_Z[n.kind],
    selectable: false,
    draggable: false,
    data: { node: n, open, toggle, ...focusData(n, hovered, near) },
  }));
  // Each link along its route; the layout drew it, the handles only anchor it.
  // The links another path already says only with the hovered tile's own; the bridges over the links shown.
  const shown = layout.edges.filter((e) => !e.redundant || touches(e));
  const hopsOf = bridges(shown);
  const edges: Edge[] = shown.map((e) => {
    const lit = hovered != null && touches(e);
    return {
      id: e.id, source: e.source, target: e.target, type: "route", className: edgeClass(e, lit, hovered), zIndex: lit ? 2 : 0,
      interactionWidth: 0, focusable: false,
      data: { points: e.points, hops: hopsOf.get(e.id), double: e.kind === "synchronous" } satisfies RouteData,
      label: lit ? e.label : undefined,
      ...(e.kind === "stratigraphy" ? { markerEnd: { type: MarkerType.ArrowClosed, width: 14, height: 14 } } : {}),
    };
  });
  return { nodes, edges };
}

// The project's Harris matrix: every unit joined by a stratigraphic relation, the more recent above, the synchronous
// side by side, in foldable boxes by a type of containing unit (the gear's settings).
export function StratigraphyTab({ projectId, helpers }: Readonly<Props>) {
  const query = useQuery({
    queryKey: queryKeys.projectStratigraphy(projectId),
    queryFn: () => getProjectStratigraphy(projectId),
    staleTime: 30_000,
  });
  const [groupTypes, setGroupTypes] = usePersistedPaneState<string[]>("stratigraphyGroups", [], {
    isValid: (v) => Array.isArray(v) && v.every((id) => typeof id === "string"),
  });
  const [collapsed, setCollapsed] = useState<ReadonlySet<string>>(new Set());
  const [hovered, setHovered] = useState<string | null>(null);
  const gear = useRef<OverlayPanel>(null);
  // The pointer lights a tile's links once it rests there, and leaves them lit while it crosses to another tile: the
  // graph does not dim and undim at each tile it passes.
  const hoverTimer = useRef<ReturnType<typeof setTimeout>>();
  const hoverLater = useCallback((id: string | null, delay: number) => {
    clearTimeout(hoverTimer.current);
    hoverTimer.current = setTimeout(() => setHovered(id), delay);
  }, []);
  useEffect(() => () => clearTimeout(hoverTimer.current), []);

  const { onOpenOverview, onNavigate } = helpers;
  const open = useCallback(
    (unitId: string, label: string) => (onOpenOverview ?? onNavigate)?.("recordingUnit", unitId, { label, tab: "graph" }),
    [onNavigate, onOpenOverview],
  );
  const toggle = useCallback((boxId: string) => setCollapsed((current) => {
    const next = new Set(current);
    if (!next.delete(boxId)) next.add(boxId);
    return next;
  }), []);

  const layout = useMemo(
    () => (query.data ? layoutHarris(query.data, LABELS, { groupTypes, collapsed }) : null),
    [query.data, groupTypes, collapsed],
  );
  // A type no longer offered (another project, removed units) counts as none.
  const shownGroups = groupTypes.filter((id) => layout?.groupTypes.some((g) => g.id === id));

  const flow = useMemo(() => layout && toHarrisFlow(layout, hovered, open, toggle), [layout, hovered, open, toggle]);

  const boxIds = useMemo(() => layout?.nodes.flatMap(boxIdOf) ?? [], [layout]);
  const linkedCount = query.data?.units.filter((u) => u.linked).length ?? 0;

  const toolbar = (
    <Toolbar
      className="entity-list-panel-toolbar"
      start={(
        <>
          <Button icon="bi bi-gear" text rounded size="large" aria-label={t("recordingUnit.graph.settings")} aria-haspopup
            tooltip={t("recordingUnit.graph.settings")} className="entity-list-panel-gear-button" onClick={(e) => gear.current?.toggle(e)} />
          <OverlayPanel ref={gear} className="entity-list-panel-settings-overlay entity-list-panel-gear-panel sia-harris-settings">
            <label className="sia-harris-setting" htmlFor="harris-groups">
              <span>{t("project.stratigraphy.groupBy")}</span>
              <MultiSelect
                inputId="harris-groups"
                value={shownGroups}
                options={layout?.groupTypes ?? []}
                optionLabel="label"
                optionValue="id"
                placeholder={t("project.stratigraphy.groupByNone")}
                display="chip"
                showClear
                onChange={(e) => {
                  setGroupTypes((e.value as string[] | null) ?? []);
                  setCollapsed(new Set());
                }}
              />
            </label>
          </OverlayPanel>
          {shownGroups.length > 0 && boxIds.length > 0 && (
            <>
              <Button type="button" text size="small" icon="bi bi-arrows-angle-contract" label={t("project.stratigraphy.foldAll")}
                onClick={() => setCollapsed(new Set(boxIds))} />
              <Button type="button" text size="small" icon="bi bi-arrows-angle-expand" label={t("project.stratigraphy.unfoldAll")}
                onClick={() => setCollapsed(new Set())} />
            </>
          )}
        </>
      )}
      end={query.data && (
        <span className="sia-harris-summary">
          {t("project.stratigraphy.summary", { units: linkedCount, links: query.data.links.length })}
        </span>
      )}
    />
  );

  let body;
  if (query.isLoading) body = <p className="sia-relation-graph-message">{t("project.stratigraphy.loading")}</p>;
  else if (query.isError || !flow) body = <p className="sia-relation-graph-message">{t("project.stratigraphy.error")}</p>;
  else if (flow.nodes.length === 0) body = <p className="sia-relation-graph-message">{t("project.stratigraphy.empty")}</p>;
  else body = (
    <div className="sia-relation-graph-canvas">
      <ReactFlow
        // Remounted with the project and the grouping, so the view fits (centered) each.
        key={`${projectId}|${shownGroups.join(",")}`}
        nodes={flow.nodes}
        edges={flow.edges}
        nodeTypes={nodeTypes}
        edgeTypes={edgeTypes}
        elevateNodesOnSelect={false}
        fitView
        minZoom={0.05}
        fitViewOptions={{ padding: 0.08 }}
        onInit={(instance) => requestAnimationFrame(() => void instance.fitView({ padding: 0.08 }))}
        nodesDraggable={false}
        nodesConnectable={false}
        elementsSelectable={false}
        onlyRenderVisibleElements
        // A tile's links light up while the pointer is on it (setting these also keeps the tiles clickable).
        onNodeMouseEnter={(_e, n) => n.type === "harrisUnit" && hoverLater(n.id, 120)}
        onNodeMouseLeave={(_e, n) => n.type === "harrisUnit" && hoverLater(null, 200)}
        proOptions={{ hideAttribution: true }}
      >
        <Background />
        <Controls showInteractive={false} />
      </ReactFlow>
    </div>
  );

  return (
    <div className="sia-relation-graph sia-harris" style={entityChipStyle("recordingUnit")}>
      {toolbar}
      {body}
    </div>
  );
}
