import {afterEach, beforeEach, describe, expect, it, vi} from "vitest";
import {act} from "react";
import {createRoot, type Root} from "react-dom/client";
import {QueryClient, QueryClientProvider} from "@tanstack/react-query";
import type {FieldResource} from "../../fields/types";
import type {FieldRendererProps} from "../../fields/registry";
import {FindCreateForm} from "./CreateForm";
import {fetchTypesCatalog, getEffectiveForm} from "../shared/typeCatalog";
import {createFind, patchFindAnswers} from "./api";
import type {CreatePrefill} from "../shared/types";
import {fetchList} from "../shared/listApi";


vi.mock("../shared/typeCatalog", () => ({ getEffectiveForm: vi.fn(), fetchTypesCatalog: vi.fn() }));
const notify = vi.hoisted(() => ({ warn: vi.fn(), info: vi.fn(), error: vi.fn(), success: vi.fn() }));
vi.mock("../../notify/NotifyProvider", () => ({ useNotify: () => notify, useToastOnChange: () => {} }));
vi.mock("./api", () => ({ createFind: vi.fn(), patchFindAnswers: vi.fn() }));
vi.mock("../shared/listApi", () => ({ fetchList: vi.fn() }));
// The project picker (useCreateProject) searches on focus when the list has no project of its own.
vi.mock("../shared/creatableProjects", () => ({ searchCreatableProjects: vi.fn().mockResolvedValue({ data: [] }) }));

// Same reduction as the other CreateForm test files: the concept picker is exercised elsewhere.
vi.mock("../../fields/renderers", () => ({
  SelectOneConceptRenderer: ({ onChange, value }: FieldRendererProps) => (
    <button type="button" data-testid="pick-type" onClick={() => onChange({ resourceId: "12", resourceType: "concepts", label: "Lot" })}>
      {value ? `Type : ${(value as { label?: string }).label}` : "Choisir une catégorie"}
    </button>
  ),
}));

// PrimeReact's AutoComplete (dropdown, keyboard nav, portalled suggestion list) is exercised
// nowhere else in this codebase's own tests either — mocked here to a plain clickable stand-in so
// this file stays a test of CreateForm's own logic (which UE/type actually get submitted),
// not of AutoComplete's internals.
vi.mock("primereact/autocomplete", async () => ({
  // forwardRef: CreateFormField hands the picker a ref, like the real AutoComplete takes.
  AutoComplete: (await import("react")).forwardRef(({ onChange }: { onChange: (e: { value: unknown }) => void }, _ref) => (
    <button
      type="button"
      data-testid="pick-recording-unit"
      onClick={() => onChange({ value: { resourceType: "recording-units", id: "42", fullIdentifier: "INST-PROJ-UE42" } })}
    >
      Choisir une UE
    </button>
  )),
}));

const mockedGetFindEffectiveForm = vi.mocked(getEffectiveForm);
const mockedCreateFind = vi.mocked(createFind);
const mockedListRecordingUnits = vi.mocked(fetchList);

const typeField: FieldResource = {
  id: "-201",
  resourceType: "fields",
  label: "Catégorie",
  answerType: "SELECT_ONE",
  isSystemField: true,
  valueBinding: "type",
  fieldCode: "SIAS.CAT",
};

let container: HTMLDivElement;
let root: Root;

function render(onCreated = vi.fn(), onCancel = vi.fn(), scope: { entityType: string; id: string | number } | null = { entityType: "project", id: 5 }) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  act(() => {
    root.render(
      <QueryClientProvider client={queryClient}>
        <FindCreateForm organizationId={7} scope={scope ?? undefined} onCreated={onCreated} onCancel={onCancel} />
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

beforeEach(() => {
  localStorage.clear();
  vi.mocked(fetchTypesCatalog).mockResolvedValue({ data: [{ id: "12", concept: { resolvedLabel: "Lot" } }] } as never);
  vi.mocked(patchFindAnswers).mockReset();
  vi.mocked(patchFindAnswers).mockResolvedValue({} as never);
  Object.values(notify).forEach((fn) => fn.mockReset());
  mockedGetFindEffectiveForm.mockReset();
  mockedGetFindEffectiveForm.mockResolvedValue({ layoutJson: "[]", fields: { "-201": typeField } });
  mockedCreateFind.mockReset();
  mockedListRecordingUnits.mockReset();
  mockedListRecordingUnits.mockResolvedValue({ data: [], totalCount: 0, limit: 20, offset: 0 });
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

describe("FindCreateForm", () => {
  it("resolves the project's own _default type field (valueBinding 'type')", async () => {
    render();
    await flush();

    expect(mockedGetFindEffectiveForm).toHaveBeenCalledWith("find-types", "5", null);
  });

  it("disables submit until both a recording unit and a type are picked", async () => {
    render();
    await flush();

    expect(submitButton().disabled).toBe(true);

    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-recording-unit"]')!.click();
    });
    expect(submitButton().disabled).toBe(true);

    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
    });
    expect(submitButton().disabled).toBe(false);
  });

  it("submits the picked recording unit's id and the picked type's id, and hands the created mobilier's id to onCreated", async () => {
    mockedCreateFind.mockResolvedValue({ resourceType: "finds", id: "88", fullIdentifier: "INST-PROJ-M1" } as never);
    const { onCreated } = render();
    await flush();

    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-recording-unit"]')!.click();
    });
    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
    });
    await act(async () => {
      submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });
    await flush();

    expect(mockedCreateFind).toHaveBeenCalledWith({ recordingUnitId: "42", typeId: "12" });
    expect(onCreated).toHaveBeenCalledWith("88");
  });

  it("uses a prefilled recording unit instead of the picker (created from that UE)", async () => {
    mockedCreateFind.mockResolvedValue({ resourceType: "finds", id: "89", fullIdentifier: "INST-PROJ-M2" } as never);
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    act(() => {
      root.render(
        <QueryClientProvider client={queryClient}>
          <FindCreateForm
            organizationId={7}
            scope={{ entityType: "project", id: 5 }}
            prefill={{ recordingUnit: { id: "31", label: "INST-PROJ-UE31" } }}
            onCreated={vi.fn()}
            onCancel={vi.fn()}
          />
        </QueryClientProvider>,
      );
    });
    await flush();

    expect(container.querySelector('[data-testid="pick-recording-unit"]')).toBeNull();
    expect(container.textContent).toContain("INST-PROJ-UE31");
    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
    });
    await act(async () => {
      submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });
    await flush();

    expect(mockedCreateFind).toHaveBeenCalledWith({ recordingUnitId: "31", typeId: "12" });
  });

  it("asks for the project first (no type catalog yet) when the list has no project of its own", async () => {
    render(vi.fn(), vi.fn(), null);
    await flush();

    expect(container.textContent).toContain("Projet");
    expect(container.textContent).toContain("Choisissez d'abord un projet");
    expect(container.textContent).not.toContain("Projet inconnu");
    expect(mockedGetFindEffectiveForm).not.toHaveBeenCalled();
  });

  it("calls onCancel when the cancel button is clicked", async () => {
    const { onCancel } = render();
    await flush();

    const cancelButton = Array.from(container.querySelectorAll("button")).find((b) => b.textContent === "Annuler")!;
    await act(async () => cancelButton.click());

    expect(onCancel).toHaveBeenCalledTimes(1);
  });

  describe("created from a filtered list", () => {
    const materialField: FieldResource = { id: "-310", resourceType: "fields", label: "Matériau", answerType: "SELECT_ONE", isSystemField: false };
    const prefill: CreatePrefill = {
      typeId: "12",
      typeFromFilter: true,
      filters: { "-310": { op: "in", v: ["4"] } },
      recordingUnit: { id: "31", label: "INST-PROJ-UE31" },
    };

    async function createWith(prefillValue: CreatePrefill) {
      mockedCreateFind.mockResolvedValue({ resourceType: "finds", id: "90" } as never);
      mockedGetFindEffectiveForm.mockResolvedValue({ layoutJson: "[]", fields: { "-201": typeField, "-310": materialField } });
      const onCreated = vi.fn();
      act(() => {
        root.render(
          <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
            <FindCreateForm organizationId={7} scope={{ entityType: "project", id: 5 }} prefill={prefillValue} onCreated={onCreated} onCancel={vi.fn()} />
          </QueryClientProvider>,
        );
      });
      await flush();
      await flush();
      await act(async () => {
        submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
      });
      await flush();
      return onCreated;
    }

    it("picks the filter's type, says so, and writes the values the filters pin once the mobilier exists", async () => {
      const onCreated = await createWith(prefill);

      expect(container.textContent).toContain("Type pré-rempli depuis le filtre");
      expect(mockedCreateFind).toHaveBeenCalledWith({ recordingUnitId: "31", typeId: "12" });
      expect(vi.mocked(patchFindAnswers)).toHaveBeenCalledWith("90", { "-310": { value: "4" } });
      expect(onCreated).toHaveBeenCalledWith("90");
    });

    it("names the value the server refuses, and the creation holds", async () => {
      vi.mocked(patchFindAnswers).mockRejectedValue(new Error("400"));
      const onCreated = await createWith(prefill);

      expect(onCreated).toHaveBeenCalledWith("90");
      expect(notify.warn).toHaveBeenCalledWith(expect.stringContaining("Matériau"));
    });
  });
});
