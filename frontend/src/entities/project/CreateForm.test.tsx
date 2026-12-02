import {afterEach, beforeEach, describe, expect, it, vi} from "vitest";
import {act} from "react";
import {createRoot, type Root} from "react-dom/client";
import {QueryClient, QueryClientProvider} from "@tanstack/react-query";
import type {FieldResource} from "../../fields/types";
import type {FieldRendererProps} from "../../fields/registry";
import {ProjectCreateForm} from "./CreateForm";
import {getProjectTypes} from "./projectTypes";
import {createProject, getNextProjectIdentifier, listProjectTemplates, patchProject} from "./api";
import type {CreatePrefill} from "../shared/types";
import {notifySpy} from "../../test/notifySpy";


vi.mock("./projectTypes", () => ({ getProjectTypes: vi.fn() }));
vi.mock("./api", () => ({ createProject: vi.fn(), getNextProjectIdentifier: vi.fn(), listProjectTemplates: vi.fn(), patchProject: vi.fn() }));

// The concept autocomplete (AutoComplete + its async option source) is exercised by
// fields/renderers.test.tsx already — mocked here to a plain, directly-clickable stand-in so this
// file stays a test of CreateForm's own validation/submit/error logic, not of AutoComplete.
vi.mock("../../fields/renderers", () => ({
  SelectOneConceptRenderer: ({ onChange }: FieldRendererProps) => (
    <button type="button" data-testid="pick-type" onClick={() => onChange({ resourceId: "9", resourceType: "concepts", label: "Sondage" })}>
      Choisir un type
    </button>
  ),
  SelectOneSpatialUnitRenderer: ({ onChange, placeContext }: FieldRendererProps) => (
    <button type="button" data-testid="pick-main-location" data-place-context={JSON.stringify(placeContext ?? null)} onClick={() => onChange({ resourceId: "31", resourceType: "places", label: "Lyon" })}>
      Choisir le lieu principal
    </button>
  ),
  SelectManyRefRenderer: ({ onChange, placeContext }: FieldRendererProps) => (
    <button
      type="button"
      data-testid="pick-spatial-context"
      data-place-context={JSON.stringify(placeContext ?? null)}
      onClick={() =>
        onChange([
          { resourceId: "32", resourceType: "places", label: "Rhône" },
          { resourceId: "33", resourceType: "places", label: "Ain" },
        ])
      }
    >
      Choisir le contexte
    </button>
  ),
}));

const mockedGetProjectTypes = vi.mocked(getProjectTypes);
const mockedCreateProject = vi.mocked(createProject);
const mockedNextIdentifier = vi.mocked(getNextProjectIdentifier);
const mockedTemplates = vi.mocked(listProjectTemplates);

const typeField: FieldResource = {
  id: "-101",
  resourceType: "fields",
  label: "Type",
  answerType: "SELECT_ONE",
  isSystemField: true,
  valueBinding: "type",
  fieldCode: "SIAACTIONUNIT.TYPE",
};

let container: HTMLDivElement;
let root: Root;

function render(onCreated = vi.fn(), onCancel = vi.fn(), organizationId: number | undefined = 7, prefill?: CreatePrefill) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  act(() => {
    root.render(
      <QueryClientProvider client={queryClient}>
        <ProjectCreateForm organizationId={organizationId} prefill={prefill} onCreated={onCreated} onCancel={onCancel} />
      </QueryClientProvider>,
    );
  });
  return { onCreated, onCancel };
}

async function flush() {
  await act(async () => {
    for (let i = 0; i < 5; i++) {
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
  });
}

function submitButton(): HTMLButtonElement {
  return Array.from(container.querySelectorAll("button")).find((b) => b.textContent === "Créer") as HTMLButtonElement;
}

function setInputValue(input: HTMLInputElement, value: string) {
  const nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value")!.set!;
  nativeSetter.call(input, value);
  input.dispatchEvent(new Event("input", { bubbles: true }));
}

beforeEach(() => {
  mockedGetProjectTypes.mockReset();
  mockedGetProjectTypes.mockResolvedValue({
    layoutJson: "[]",
    fieldConfigs: [],
    tableColumns: [],
    fields: { "-101": typeField },
  });
  mockedCreateProject.mockReset();
  // by default an organization that cannot number its projects, offering only the default template
  mockedNextIdentifier.mockReset();
  mockedNextIdentifier.mockResolvedValue(null);
  mockedTemplates.mockReset();
  mockedTemplates.mockResolvedValue([{ id: "default", label: "", kind: "default" }]);
  container = document.createElement("div");
  document.body.appendChild(container);
  root = createRoot(container);
});

afterEach(() => {
  act(() => {
    root.unmount();
  });
  container.remove();
});

describe("ProjectCreateForm", () => {
  it("disables submit until name, identifier and type are all filled", async () => {
    render();
    await flush();

    expect(submitButton().disabled).toBe(true);

    const inputs = Array.from(container.querySelectorAll("input")) as HTMLInputElement[];
    await act(async () => setInputValue(inputs[0], "Fouille 2026"));
    expect(submitButton().disabled).toBe(true);

    await act(async () => setInputValue(inputs[1], "F2026"));
    expect(submitButton().disabled).toBe(true);

    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
    });
    expect(submitButton().disabled).toBe(false);
  });

  it("submits the trio and hands the created project's id to onCreated", async () => {
    mockedCreateProject.mockResolvedValue({ resourceType: "projects", id: "55", name: "Fouille 2026" } as never);
    const { onCreated } = render();
    await flush();

    const inputs = Array.from(container.querySelectorAll("input")) as HTMLInputElement[];
    await act(async () => setInputValue(inputs[0], "Fouille 2026"));
    await act(async () => setInputValue(inputs[1], "F2026"));
    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
    });
    await act(async () => {
      submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });
    await flush();

    expect(mockedCreateProject).toHaveBeenCalledWith({
      organizationId: "7",
      name: "Fouille 2026",
      identifier: "F2026",
      templateId: "default",
      typeId: "9",
    });
    expect(onCreated).toHaveBeenCalledWith("55");
  });

  it("offers the place fields of the catalog and submits the picked places", async () => {
    mockedGetProjectTypes.mockResolvedValue({
      layoutJson: "[]",
      fieldConfigs: [],
      tableColumns: [],
      fields: {
        "-101": typeField,
        "-108": { id: "-108", resourceType: "fields", label: "Localisation principale", answerType: "SELECT_ONE_SPATIAL_UNIT", isSystemField: true, valueBinding: "mainLocation", rules: { placeSources: [{ source: "INSEE" }] } },
        "-104": { id: "-104", resourceType: "fields", label: "Contexte spatial", answerType: "SELECT_MULTIPLE_SPATIAL_UNIT_TREE", isSystemField: true, valueBinding: "spatialContext", rules: { placeSources: [{ source: "GEOPLAT", params: { citycode: { fromField: -108, attribute: "CODE" } } }] } },
      },
    });
    mockedCreateProject.mockResolvedValue({ resourceType: "projects", id: "56", name: "Fouille" } as never);
    render();
    await flush();

    expect(container.textContent).toContain("Localisation principale");
    expect(container.textContent).toContain("Contexte spatial");
    const inputs = Array.from(container.querySelectorAll("input")) as HTMLInputElement[];
    await act(async () => setInputValue(inputs[0], "Fouille"));
    await act(async () => setInputValue(inputs[1], "F1"));
    const contextOf = (testId: string) =>
      JSON.parse(container.querySelector<HTMLButtonElement>(`[data-testid="${testId}"]`)!.dataset.placeContext as string);
    // Nothing picked yet: the precise places wait for the commune.
    expect(contextOf("pick-main-location")).toEqual({ deps: {} });
    expect(contextOf("pick-spatial-context")).toEqual({ deps: { "-108": null } });
    for (const id of ["pick-type", "pick-main-location", "pick-spatial-context"]) {
      await act(async () => {
        container.querySelector<HTMLButtonElement>(`[data-testid="${id}"]`)!.click();
      });
    }
    await act(async () => {
      submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });
    await flush();

    // Once the commune is picked, the precise places search inside it.
    expect(contextOf("pick-spatial-context")).toEqual({ deps: { "-108": "31" } });
    expect(mockedCreateProject).toHaveBeenCalledWith({
      organizationId: "7",
      name: "Fouille",
      identifier: "F1",
      templateId: "default",
      typeId: "9",
      mainLocationId: "31",
      spatialContextSpatialUnitIds: ["32", "33"],
    });
  });

  it("prefills the next identifier and leaves its allocation to the server unless edited", async () => {
    mockedNextIdentifier.mockResolvedValue("PROJ4");
    mockedCreateProject.mockResolvedValue({ resourceType: "projects", id: "57", name: "Auto" } as never);
    render();
    await flush();

    const inputs = Array.from(container.querySelectorAll("input")) as HTMLInputElement[];
    expect(inputs[1].value).toBe("PROJ4");
    await act(async () => setInputValue(inputs[0], "Auto"));
    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
    });
    await act(async () => {
      submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });
    await flush();

    expect(mockedCreateProject).toHaveBeenCalledWith({
      organizationId: "7",
      name: "Auto",
      identifier: undefined,
      templateId: "default",
      typeId: "9",
    });
  });

  it("offers the existing projects as templates only when there are some", async () => {
    render();
    await flush();
    expect(container.textContent).not.toContain("Modèle");
  });

  it("preselects the default project, ahead of the empty one and of the projects that can be copied", async () => {
    mockedTemplates.mockResolvedValue([
      { id: "default", label: "", kind: "default" },
      { id: "empty", label: "", kind: "empty" },
      { id: "project:5", label: "Fouille A", kind: "project" },
    ]);
    render();
    await flush();

    expect(container.textContent).toContain("Modèle");
    expect(container.textContent).toContain("Projet par défaut");
  });

  it("shows the server's error message instead of calling onCreated on failure", async () => {
    const { ApiError } = await import("../../api/client");
    mockedCreateProject.mockRejectedValue(new ApiError(409, "Identifiant déjà utilisé"));
    const { onCreated } = render();
    await flush();

    const inputs = Array.from(container.querySelectorAll("input")) as HTMLInputElement[];
    await act(async () => setInputValue(inputs[0], "Fouille 2026"));
    await act(async () => setInputValue(inputs[1], "F2026"));
    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
    });
    await act(async () => {
      submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });
    await flush();

    expect(notifySpy.error).toHaveBeenCalledWith(expect.stringContaining("Identifiant déjà utilisé"));
    expect(onCreated).not.toHaveBeenCalled();
  });

  it("calls onCancel when the cancel button is clicked", async () => {
    const { onCancel } = render();
    await flush();

    const cancelButton = Array.from(container.querySelectorAll("button")).find((b) => b.textContent === "Annuler")!;
    await act(async () => cancelButton.click());

    expect(onCancel).toHaveBeenCalledTimes(1);
  });
});

describe("ProjectCreateForm created from a filtered list", () => {
  const openingRate: FieldResource = { id: "-120", resourceType: "fields", label: "Taux d'ouverture", answerType: "TEXT", isSystemField: true };
  const prefill: CreatePrefill = {
    typeId: "9",
    typeLabel: "Sondage",
    typeFromFilter: true,
    filters: { "-120": { op: "contains", v: "50", operator: "is" }, "-101": { op: "in", v: ["9"] } },
    filterFields: [openingRate, typeField],
  };

  async function submitFilled() {
    const inputs = Array.from(container.querySelectorAll("input")) as HTMLInputElement[];
    await act(async () => setInputValue(inputs[0], "Fouille"));
    await act(async () => setInputValue(inputs[1], "F1"));
    await act(async () => {
      submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });
    await flush();
  }

  it("picks the filter's type, says so, and writes the other values the filters pin once the project exists", async () => {
    mockedCreateProject.mockResolvedValue({ resourceType: "projects", id: "60", name: "Fouille" } as never);
    vi.mocked(patchProject).mockResolvedValue({} as never);
    const { onCreated } = render(vi.fn(), vi.fn(), 7, prefill);
    await flush();

    expect(container.textContent).toContain("Type pré-rempli depuis le filtre");
    await submitFilled();

    expect(mockedCreateProject).toHaveBeenCalledWith(expect.objectContaining({ typeId: "9" }));
    // The type is the form's own: only the other fields go through the answers.
    expect(patchProject).toHaveBeenCalledWith("60", { answers: { "-120": { value: "50" } } });
    expect(onCreated).toHaveBeenCalledWith("60");
  });

  it("creates the project anyway and names the value the server refuses", async () => {
    mockedCreateProject.mockResolvedValue({ resourceType: "projects", id: "61", name: "Fouille" } as never);
    vi.mocked(patchProject).mockRejectedValue(new Error("400"));
    const { onCreated } = render(vi.fn(), vi.fn(), 7, prefill);
    await flush();
    await submitFilled();

    expect(onCreated).toHaveBeenCalledWith("61");
    expect(notifySpy.warn).toHaveBeenCalledWith(expect.stringContaining("Taux d'ouverture"));
  });
});
