import {afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi} from "vitest";
import {act, useState} from "react";
import {createRoot, type Root} from "react-dom/client";
import {ReactFlowProvider} from "@xyflow/react";
import {RouteEdge, StratigraphyTab, toHarrisFlow} from "./StratigraphyTab";
import {layoutHarris} from "./harrisLayout";
import type {ProjectStratigraphy, StratigraphyLink, StratigraphyUnit} from "./types";

const STRUCTURE = { id: "st", label: "Structure" };
const unit = (id: string, extra: Partial<StratigraphyUnit> = {}): StratigraphyUnit =>
  ({ id, label: `US ${id}`, type: null, placeId: null, parentIds: [], linked: true, ...extra });
const link = (from: string, to: string, kind: StratigraphyLink["kind"] = "stratigraphy"): StratigraphyLink =>
  ({ from, to, kind, type: { id: "c", label: "couvre" }, uncertain: from === "3" });

// 1 over 2 over 3, 1 over 3 too (redundant), 2 synchronous with 4; 2 and 3 in the structure 9.
const stratigraphy: ProjectStratigraphy = {
  units: [
    unit("1"), unit("2", { parentIds: ["9"] }), unit("3", { parentIds: ["9"] }), unit("4"),
    unit("9", { label: "ST 9", type: STRUCTURE, linked: false }),
  ],
  places: [],
  links: [link("1", "2"), link("2", "3"), link("1", "3"), link("2", "4", "synchronous")],
};

const state: { query: { data?: ProjectStratigraphy; isLoading: boolean; isError: boolean }; groups: string[] } = {
  query: { data: stratigraphy, isLoading: false, isError: false },
  groups: [],
};

vi.mock("@tanstack/react-query", () => ({ useQuery: () => state.query }));
vi.mock("../../../panels/pane/persistedPaneState", () => ({
  usePersistedPaneState: <T,>(name: string, initial: T) => useState<T>(name === "stratigraphyGroups" ? (state.groups as T) : initial),
}));

let container: HTMLDivElement;
let root: Root;
const sizes: PropertyDescriptor[] = [];

beforeAll(() => {
  // React Flow measures its canvas (it draws only what is in view) and its nodes.
  globalThis.ResizeObserver ??= class {
    observe() {}
    unobserve() {}
    disconnect() {}
  } as unknown as typeof ResizeObserver;
  for (const prop of ["offsetWidth", "offsetHeight"] as const) {
    sizes.push(Object.getOwnPropertyDescriptor(HTMLElement.prototype, prop)!);
    Object.defineProperty(HTMLElement.prototype, prop, { configurable: true, get: () => 2000 });
  }
});

afterAll(() => {
  for (const [i, prop] of (["offsetWidth", "offsetHeight"] as const).entries()) Object.defineProperty(HTMLElement.prototype, prop, sizes[i]);
});

beforeEach(() => {
  container = document.createElement("div");
  document.body.appendChild(container);
  root = createRoot(container);
  state.query = { data: stratigraphy, isLoading: false, isError: false };
  state.groups = [];
});

afterEach(() => {
  act(() => root.unmount());
  container.remove();
  vi.useRealTimers();
});

function render(onOpenOverview = vi.fn()) {
  act(() => root.render(<StratigraphyTab projectId="7" helpers={{ refetch: () => {}, onOpenOverview }} />));
  return onOpenOverview;
}

const unitTiles = () => [...container.querySelectorAll<HTMLElement>(".sia-harris-unit")];
const button = (selector: string) => container.querySelector<HTMLButtonElement>(selector)!;

describe("StratigraphyTab", () => {
  it("says it is loading, that it failed, or that there is nothing to draw", () => {
    state.query = { isLoading: true, isError: false };
    render();
    expect(container.textContent).toContain("…");

    state.query = { isLoading: false, isError: true };
    render();
    expect(container.querySelector(".sia-relation-graph-message")).not.toBeNull();
    expect(unitTiles()).toHaveLength(0);

    state.query = { data: { units: [], places: [], links: [] }, isLoading: false, isError: false };
    render();
    expect(container.querySelector(".sia-relation-graph-message")).not.toBeNull();
  });

  it("draws each linked unit, counts them with their links, and opens one on its fiche's graph", () => {
    const open = render();

    expect(unitTiles().map((u) => u.textContent)).toEqual(expect.arrayContaining(["US 1", "US 2", "US 3", "US 4"]));
    expect(container.querySelector(".sia-harris-summary")?.textContent).toMatch(/4.*4/);

    act(() => button(".sia-harris-unit-label").click());
    expect(open).toHaveBeenCalledWith("recordingUnit", expect.any(String), expect.objectContaining({ tab: "graph" }));
  });

  it("lights the links of the tile the pointer rests on", () => {
    vi.useFakeTimers();
    render();
    const tile = container.querySelector<HTMLElement>('[data-id="unit:2"]')!;

    act(() => {
      tile.dispatchEvent(new MouseEvent("mouseover", { bubbles: true, relatedTarget: document.body }));
      vi.advanceTimersByTime(150);
    });
    expect(container.querySelector('[data-id="unit:2"] .sia-harris-unit')?.className).toContain("is-self");
    expect(container.querySelector('[data-id="unit:1"] .sia-harris-unit')?.className).toContain("is-near");

    act(() => {
      tile.dispatchEvent(new MouseEvent("mouseout", { bubbles: true, relatedTarget: document.body }));
      vi.advanceTimersByTime(250);
    });
    expect(container.querySelector(".sia-harris-unit.is-self")).toBeNull();
  });

  it("boxes the units of a structure, folds a box into one tile and unfolds it, one by one or all", () => {
    state.groups = ["st"];
    const open = render();

    expect(container.querySelector(".sia-harris-box")).not.toBeNull();
    act(() => button(".sia-harris-box-label").click());
    expect(open).toHaveBeenCalledWith("recordingUnit", "9", { label: "ST 9", tab: "graph" });

    act(() => button(".sia-harris-box .sia-harris-toggle").click());
    expect(container.querySelector(".sia-harris-box")).toBeNull();
    expect(container.querySelector(".sia-harris-unit.is-folded")).not.toBeNull();

    act(() => button(".sia-harris-unit.is-folded .sia-harris-toggle").click());
    expect(container.querySelector(".sia-harris-unit.is-folded")).toBeNull();

    const [foldAll, unfoldAll] = [...container.querySelectorAll<HTMLButtonElement>(".entity-list-panel-toolbar button.p-button-sm")];
    act(() => foldAll.click());
    expect(container.querySelector(".sia-harris-unit.is-folded")).not.toBeNull();
    act(() => unfoldAll.click());
    expect(container.querySelector(".sia-harris-unit.is-folded")).toBeNull();
  });
});

describe("toHarrisFlow", () => {
  const layout = layoutHarris(stratigraphy, { noColumn: (type) => type, folded: (label) => label }, { columnType: null });

  it("dims nothing, and keeps a link another path says hidden, while no tile is hovered", () => {
    const { nodes, edges } = toHarrisFlow(layout, null, vi.fn(), vi.fn());

    expect(nodes.every((n) => !n.data.dim && !n.data.focus)).toBe(true);
    expect(edges.map((e) => e.id)).not.toContain("edge:o:unit:1|unit:3");
    expect(edges.find((e) => e.id === "edge:o:unit:2|unit:3")?.className).toBe("sia-harris-edge is-stratigraphy");
  });

  it("lights the hovered tile's links, its redundant one included, and dims the rest", () => {
    const { nodes, edges } = toHarrisFlow(layout, "unit:3", vi.fn(), vi.fn());

    expect(Object.fromEntries(nodes.map((n) => [n.id, n.data.focus ?? (n.data.dim ? "dim" : "")]))).toEqual({
      "unit:1": "near", "unit:2": "near", "unit:3": "self", "unit:4": "dim",
    });
    const lit = edges.find((e) => e.id === "edge:o:unit:1|unit:3")!;
    expect(lit.className).toContain("is-lit");
    expect(lit.label).toBe("couvre");
    expect(edges.find((e) => e.id === "edge:s:unit:2|unit:4")?.className).toBe("sia-harris-edge is-synchronous is-dim");
    expect(edges.find((e) => e.id === "edge:s:unit:2|unit:4")?.markerEnd).toBeUndefined();
  });
});

describe("RouteEdge", () => {
  const draw = (data: Record<string, unknown>, label?: string) => act(() => root.render(
    <ReactFlowProvider>
      <svg>
        <RouteEdge {...({ id: "e", source: "a", target: "b", data, label, markerEnd: "url(#arrow)" } as unknown as Parameters<typeof RouteEdge>[0])} />
      </svg>
    </ReactFlowProvider>,
  ));
  const paths = () => [...container.querySelectorAll("path")].map((p) => p.getAttribute("d"));

  it("draws an order at right angles, with its arrow, bridging the lines it crosses", () => {
    draw({ points: [{ x: 0, y: 0 }, { x: 0, y: 10 }, { x: 40, y: 10 }, { x: 40, y: 20 }], hops: [{ segment: 1, x: 20 }] }, "couvre");

    expect(paths()).toEqual(["M 0 0 L 0 10 L 16 10 A 4 4 0 0 1 24 10 L 40 10 L 40 20"]);
    expect(container.querySelector("path")?.getAttribute("marker-end")).toBe("url(#arrow)");
  });

  it("draws a synchrony as two parallel lines, and nothing for a route of one point", () => {
    draw({ points: [{ x: 40, y: 5 }, { x: 0, y: 5 }], double: true });
    expect(paths()).toEqual(["M 40 2.5 L 0 2.5", "M 40 7.5 L 0 7.5"]);

    draw({ points: [{ x: 0, y: 0 }] });
    expect(paths()).toEqual([]);
  });
});
