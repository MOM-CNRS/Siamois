import {describe, expect, it} from "vitest";
import {projectEntityConfig} from "./config";
import type {ProjectDetail} from "./types";

describe("projectEntityConfig detail tabs", () => {
  it("declares the fiche tab first, then documents, recording-units, finds, stratigraphy, phases, studies, containers and places", () => {
    const keys = projectEntityConfig.detail.tabs.map((t) => t.key);
    expect(keys).toEqual(["fiche", "documents", "recording-units", "finds", "stratigraphy", "phases", "studies", "containers", "places"]);
  });

  it("the studies tab reads its badge count from the project's study count", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "studies")!;
    expect(tab.badge?.({ _counts: { studies: 4 } } as unknown as ProjectDetail)).toBe(4);
    expect(tab.badge?.({} as unknown as ProjectDetail)).toBe(0);
  });

  it("the places tab reads its badge count from spatialContext's own length", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "places")!;
    const entity = { spatialContext: [{ resourceType: "places", id: "1" }] } as unknown as ProjectDetail;
    expect(tab.badge?.(entity)).toBe(1);
  });

  it("the places tab badge falls back to 0 when spatialContext is absent", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "places")!;
    const entity = {} as unknown as ProjectDetail;
    expect(tab.badge?.(entity)).toBe(0);
  });

  it("the recording-units tab reads its badge count from _counts.recordingUnits", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "recording-units")!;
    const entity = { _counts: { recordingUnits: 7 } } as unknown as ProjectDetail;
    expect(tab.badge?.(entity)).toBe(7);
  });

  it("the finds tab reads its badge count from _counts.finds", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "finds")!;
    const entity = { _counts: { finds: 4 } } as unknown as ProjectDetail;
    expect(tab.badge?.(entity)).toBe(4);
  });

  it("the phases tab reads its badge count from _counts.phases", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "phases")!;
    const entity = { _counts: { phases: 2 } } as unknown as ProjectDetail;
    expect(tab.badge?.(entity)).toBe(2);
  });

  it("the containers tab reads its badge count from _counts.containers", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "containers")!;
    const entity = { _counts: { containers: 3 } } as unknown as ProjectDetail;
    expect(tab.badge?.(entity)).toBe(3);
  });

  it("the recording-units tab badge falls back to 0 when _counts is absent", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "recording-units")!;
    const entity = {} as unknown as ProjectDetail;
    expect(tab.badge?.(entity)).toBe(0);
  });

  it("declares an overlay-hosted create form for the list toolbar's own Créer button", () => {
    expect(projectEntityConfig.list.createForm).toBeDefined();
  });

  it("renders the project's Harris matrix on the stratigraphy tab", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "stratigraphy")!;
    const rendered = tab.render({ id: "9" } as ProjectDetail, { refetch: () => {} }) as { props?: { projectId?: unknown } };
    expect(rendered.props?.projectId).toBe("9");
  });

  it("renders Import massif on the project's documents tab", () => {
    const tab = projectEntityConfig.detail.tabs.find((t) => t.key === "documents")!;
    const rendered = tab.render({ id: "9" } as ProjectDetail, {
      organizationId: 1,
      refetch: () => {},
      onNavigate: () => {},
    } as never) as { props?: { toolbarExtra?: unknown } };
    expect(rendered.props?.toolbarExtra).toBeTruthy();
  });
});
