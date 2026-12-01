import {afterEach, beforeAll, beforeEach, describe, expect, it, vi} from "vitest";
import {act, useState} from "react";
import {createRoot, type Root} from "react-dom/client";
import {RelationGraphTab} from "./RelationGraphTab";
import type {GraphUnitRef, GraphZone, RelationGraph} from "./types";

const ref = (id: string): GraphUnitRef => ({ resourceId: id, resourceType: "recording-units", label: `US ${id}` });
const zone = (...ids: string[]): GraphZone => ({ values: ids.map(ref), total: ids.length, complete: true });

const graph: RelationGraph = {
  center: ref("42"),
  parents: { values: [ref("1"), ref("5")], total: 3, complete: false },
  children: zone("2"),
  anterior: zone("3"),
  synchronous: zone(),
  posterior: zone("4"),
  others: zone(),
  fields: { anterior: "-328", synchronous: "-330", posterior: "-329" },
  links: [{ from: "1", to: "4", kind: "hierarchy" }],
};

const state = { mode: "boxes", canEdit: true, graph: graph as RelationGraph | undefined };
const add = vi.fn();
const parentUnitsQuery = vi.fn();

vi.mock("./useRelationGraph", () => ({ useRelationGraph: () => ({ data: state.graph, isLoading: false, isError: false }) }));
vi.mock("./useRelationList", () => ({ useRelationList: () => ({ error: null }) }));
vi.mock("./RelationsList", () => ({
  RelationsList: () => <div id="relations-list" />,
  RelationsListControls: () => null,
  RelationsListEnd: () => null,
}));
vi.mock("./useRelationLinkEditor", async (actual) => ({
  ...(await actual<typeof import("./useRelationLinkEditor")>()),
  useRelationLinkEditor: () => ({ add, edit: vi.fn(), remove: vi.fn(), link: vi.fn(), failure: null, overlays: null }),
}));
vi.mock("./hoverRelations", async (actual) => ({
  ...(await actual<typeof import("./hoverRelations")>()),
  useHoverRelations: () => ({ data: undefined }),
}));
vi.mock("@tanstack/react-query", () => ({
  useQuery: (options: { queryKey: unknown[]; enabled?: boolean }) => {
    parentUnitsQuery(options.queryKey, options.enabled);
    return { data: undefined };
  },
}));
vi.mock("../../../panels/pane/persistedPaneState", () => ({
  usePersistedPaneState: <T,>(name: string, initial: T) => useState<T>(name === "relationsMode" ? (state.mode as T) : initial),
}));
vi.mock("../../../panels/pane/writeMode", () => ({ useCanEdit: () => state.canEdit }));
vi.mock("../../../notify/NotifyProvider", () => ({ useToastOnChange: () => undefined }));

let container: HTMLDivElement;
let root: Root;

beforeAll(() => {
  // React Flow measures its canvas and its nodes.
  globalThis.ResizeObserver ??= class {
    observe() {}
    unobserve() {}
    disconnect() {}
  } as unknown as typeof ResizeObserver;
});

beforeEach(() => {
  container = document.createElement("div");
  document.body.appendChild(container);
  root = createRoot(container);
  Object.assign(state, { mode: "boxes", canEdit: true, graph });
  add.mockReset();
  parentUnitsQuery.mockReset();
});

afterEach(() => {
  act(() => root.unmount());
  container.remove();
});

function render(onOpenOverview = vi.fn()) {
  act(() => root.render(<RelationGraphTab entity={{ id: "42", projectId: "7" }} onOpenOverview={onOpenOverview} />));
  return onOpenOverview;
}

const tabs = () => [...container.querySelectorAll<HTMLButtonElement>(".sia-graph-parent-tab")];

describe("RelationGraphTab, boxes view", () => {
  it("draws the first parent's box, with a tab per parent and the parents the graph doesn't carry", () => {
    render();

    expect(container.querySelector(".sia-graph-box")).not.toBeNull();
    expect(tabs().map((t) => [t.textContent, t.getAttribute("aria-selected")])).toEqual([["US 1", "true"], ["US 5", "false"]]);
    expect(container.querySelector(".sia-graph-parent-picker-more")?.textContent).toBeTruthy();
    expect(parentUnitsQuery).toHaveBeenLastCalledWith(["relation-graph-parent-units", "1"], true);
    // The unit of the parent sits in its box.
    expect(container.querySelector('[data-id="posterior:4"] .sia-graph-node-in-parent')).not.toBeNull();
  });

  it("shows another parent's box from its tab, and opens the shown parent from its own", () => {
    const open = render();

    act(() => tabs()[1].click());
    expect(tabs()[1].getAttribute("aria-selected")).toBe("true");
    expect(parentUnitsQuery).toHaveBeenLastCalledWith(["relation-graph-parent-units", "5"], true);

    act(() => tabs()[1].click());
    expect(open).toHaveBeenCalledWith("recordingUnit", "5", { label: "US 5", tab: "graph" });
  });

  it("adds a parent from the box's \"+\"", () => {
    render();

    act(() => container.querySelector<HTMLButtonElement>(".sia-graph-parent-add")!.click());
    expect(add).toHaveBeenCalledWith("parents", expect.any(HTMLElement));
  });

  it("without a parent, puts the picker up in the corner for adding the first one; read-only, has none", () => {
    state.graph = { ...graph, parents: zone(), links: [] };
    render();
    expect(container.querySelector(".sia-graph-box")).toBeNull();
    expect(container.querySelector(".react-flow__panel .sia-graph-parent-picker")).not.toBeNull();
    expect(parentUnitsQuery).toHaveBeenLastCalledWith(["relation-graph-parent-units", ""], false);

    act(() => root.unmount());
    root = createRoot(container);
    state.canEdit = false;
    render();
    expect(container.querySelector(".sia-graph-parent-picker")).toBeNull();
  });

  it("opens a unit on click and on Enter", () => {
    const open = render();
    const unit = container.querySelector<HTMLElement>('[data-id="anterior:3"] .sia-graph-node')!;

    act(() => unit.click());
    act(() => unit.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true })));
    expect(open).toHaveBeenCalledTimes(2);
    expect(open).toHaveBeenCalledWith("recordingUnit", "3", { label: "US 3", tab: "graph" });
  });

  it("marks the units related to the one under the pointer", () => {
    vi.useFakeTimers();
    try {
      render();
      const wrap = container.querySelector<HTMLElement>('[data-id="unit:42"] .sia-graph-node-wrap')!;
      act(() => wrap.dispatchEvent(new MouseEvent("mouseover", { bubbles: true })));
      expect(container.querySelector('[data-id="unit:42"] .sia-graph-node-focus-self')).not.toBeNull();

      act(() => wrap.dispatchEvent(new MouseEvent("mouseout", { bubbles: true })));
      act(() => vi.advanceTimersByTime(300));
      expect(container.querySelector(".sia-graph-node-focus-self")).toBeNull();
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("RelationGraphTab, other views", () => {
  it("the graph view draws the zones and reads no parent's units", () => {
    state.mode = "graph";
    render();

    expect(container.querySelector(".sia-graph-box")).toBeNull();
    expect(container.querySelector('[data-id="zone:anterior"]')).not.toBeNull();
    expect(parentUnitsQuery).toHaveBeenLastCalledWith(["relation-graph-parent-units", "1"], false);
  });

  it("the list view shows the list", () => {
    state.mode = "list";
    render();

    expect(container.querySelector("#relations-list")).not.toBeNull();
  });

  it("says when the graph can't be read", () => {
    state.graph = undefined;
    render();

    expect(container.querySelector(".sia-relation-graph-message")).not.toBeNull();
  });
});
