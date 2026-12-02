import {afterEach, beforeEach, describe, expect, it, vi} from "vitest";
import {act} from "react";
import {createRoot, type Root} from "react-dom/client";
import {QueryClient, QueryClientProvider} from "@tanstack/react-query";
import type {FieldResource} from "../../fields/types";
import type {FieldRendererProps} from "../../fields/registry";
import {ContainerCreateForm} from "./CreateForm";
import {fetchTypesCatalog, getEffectiveForm} from "../shared/typeCatalog";
import {createContainer, patchContainerAnswers} from "./api";
import type {CreatePrefill} from "../shared/types";


vi.mock("../shared/typeCatalog", () => ({ getEffectiveForm: vi.fn(), fetchTypesCatalog: vi.fn() }));
vi.mock("./api", () => ({ createContainer: vi.fn(), patchContainerAnswers: vi.fn() }));
// The project picker (useCreateProject) searches on focus when the list has no project of its own.
vi.mock("../shared/creatableProjects", () => ({ searchCreatableProjects: vi.fn().mockResolvedValue({ data: [] }) }));

const notify = vi.hoisted(() => ({ warn: vi.fn(), info: vi.fn(), error: vi.fn(), success: vi.fn() }));
vi.mock("../../notify/NotifyProvider", () => ({ useNotify: () => notify, useToastOnChange: () => {} }));

vi.mock("../../fields/renderers", () => ({
  SelectOneConceptRenderer: ({ onChange, value }: FieldRendererProps) => (
    <button type="button" data-testid="pick-type" onClick={() => onChange({ resourceId: "9", resourceType: "concepts", label: "Caisse" })}>
      {value ? `Type : ${(value as { label?: string }).label}` : "Choisir un type"}
    </button>
  ),
}));

const mockedGetContainerEffectiveForm = vi.mocked(getEffectiveForm);
const mockedCreateContainer = vi.mocked(createContainer);
const mockedPatchAnswers = vi.mocked(patchContainerAnswers);

const typeField: FieldResource = {
  id: "-602",
  resourceType: "fields",
  label: "Type",
  answerType: "SELECT_ONE",
  isSystemField: true,
  valueBinding: "type",
  fieldCode: "SIACONTAINER.TYPE",
};

let container: HTMLDivElement;
let root: Root;

function render(
  onCreated = vi.fn(),
  onCancel = vi.fn(),
  scope: { entityType: string; id: string | number } | null = { entityType: "project", id: 5 },
  prefill?: CreatePrefill,
) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  act(() => {
    root.render(
      <QueryClientProvider client={queryClient}>
        <ContainerCreateForm organizationId={7} scope={scope ?? undefined} prefill={prefill} onCreated={onCreated} onCancel={onCancel} />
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
  window.localStorage.clear();
  vi.mocked(fetchTypesCatalog).mockResolvedValue({ data: [{ id: "9", concept: { resolvedLabel: "Caisse" } }] } as never);
  mockedGetContainerEffectiveForm.mockReset();
  mockedGetContainerEffectiveForm.mockResolvedValue({ layoutJson: "[]", fields: { "-602": typeField } });
  mockedCreateContainer.mockReset();
  mockedPatchAnswers.mockReset();
  mockedPatchAnswers.mockResolvedValue({} as never);
  Object.values(notify).forEach((fn) => fn.mockReset());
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

describe("ContainerCreateForm", () => {
  it("resolves the project's own container types catalog from scope.id", async () => {
    render();
    await flush();

    expect(mockedGetContainerEffectiveForm).toHaveBeenCalledWith("container-types", "5", null);
  });

  it("disables submit until a type is picked", async () => {
    render();
    await flush();

    expect(submitButton().disabled).toBe(true);

    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
    });
    expect(submitButton().disabled).toBe(false);
  });

  it("submits projectId (from scope) and the picked typeId, and hands the created container's id to onCreated", async () => {
    mockedCreateContainer.mockResolvedValue({ resourceType: "containers", id: "77", identifier: "C1" } as never);
    const { onCreated } = render();
    await flush();

    await act(async () => {
      container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
    });
    await act(async () => {
      submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });
    await flush();

    expect(mockedCreateContainer).toHaveBeenCalledWith({ projectId: "5", typeId: "9" });
    expect(onCreated).toHaveBeenCalledWith("77");
  });

  it("asks for the project first (no type catalog yet) when the list has no project of its own", async () => {
    render(vi.fn(), vi.fn(), null);
    await flush();

    expect(container.textContent).toContain("Projet");
    expect(container.textContent).toContain("Choisissez d'abord un projet");
    expect(container.textContent).not.toContain("Projet inconnu");
    expect(mockedGetContainerEffectiveForm).not.toHaveBeenCalled();
  });

  it("calls onCancel when the cancel button is clicked", async () => {
    const { onCancel } = render();
    await flush();

    const cancelButton = Array.from(container.querySelectorAll("button")).find((b) => b.textContent === "Annuler")!;
    await act(async () => cancelButton.click());

    expect(onCancel).toHaveBeenCalledTimes(1);
  });
});

describe("ContainerCreateForm created from a filtered list", () => {
  const materialField: FieldResource = { id: "-610", resourceType: "fields", label: "Matériau", answerType: "SELECT_ONE", isSystemField: false };
  const formWith = (layoutJson = "[]") => ({ layoutJson, fields: { "-602": typeField, "-610": materialField } });
  const filters = { "-610": { op: "in" as const, v: ["3"] } };

  async function createFrom(prefill: CreatePrefill, pickType = false) {
    mockedCreateContainer.mockResolvedValue({ resourceType: "containers", id: "77", identifier: "C1" } as never);
    const { onCreated } = render(vi.fn(), vi.fn(), { entityType: "project", id: 5 }, prefill);
    await flush();
    if (pickType) {
      await act(async () => {
        container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click();
      });
    }
    // The form of the picked type is fetched once the type is known.
    await flush();
    await act(async () => {
      submitButton().dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });
    await flush();
    return onCreated;
  }

  it("picks the type of the filter, says so, and writes the values the filters pin once the container exists", async () => {
    mockedGetContainerEffectiveForm.mockResolvedValue(formWith());
    const onCreated = await createFrom({ typeId: "9", typeLabel: "Caisse", typeFromFilter: true, filters });

    expect(container.textContent).toContain("Type pré-rempli depuis le filtre");
    expect(container.textContent).toContain("Type : Caisse");
    // The creation request carries no answer: a refused value must not stop the creation.
    expect(mockedCreateContainer).toHaveBeenCalledWith({ projectId: "5", typeId: "9" });
    expect(mockedPatchAnswers).toHaveBeenCalledWith("77", { "-610": { value: "3" } });
    expect(onCreated).toHaveBeenCalledWith("77");
    expect(notify.warn).not.toHaveBeenCalled();
    expect(notify.info).not.toHaveBeenCalled();
  });

  it("creates the container anyway and names the value the server refuses", async () => {
    mockedGetContainerEffectiveForm.mockResolvedValue(formWith());
    mockedPatchAnswers.mockRejectedValue(new Error("400"));
    const onCreated = await createFrom({ typeId: "9", typeLabel: "Caisse", typeFromFilter: true, filters });

    expect(onCreated).toHaveBeenCalledWith("77");
    expect(notify.warn).toHaveBeenCalledWith(expect.stringContaining("Matériau"));
  });

  it("drops a value the form's rules would refuse, without asking the server", async () => {
    const layout = JSON.stringify([
      {
        name: "common.header.general",
        rows: [
          {
            columns: [
              {
                width: { span: 12 },
                isRequired: false,
                isReadOnly: false,
                fieldId: "-610",
                rules: { enabledWhen: { fieldId: "-611", op: "EQ", values: [{ conceptId: "1" }] } },
              },
            ],
          },
        ],
      },
    ]);
    mockedGetContainerEffectiveForm.mockResolvedValue(formWith(layout));
    const onCreated = await createFrom({ typeId: "9", typeLabel: "Caisse", typeFromFilter: true, filters });

    expect(mockedPatchAnswers).not.toHaveBeenCalled();
    expect(onCreated).toHaveBeenCalledWith("77");
    expect(notify.warn).toHaveBeenCalledWith(expect.stringContaining("Matériau"));
  });

  it("tells when the container falls outside the filters (another type, or a status filter that leaves out « en cours »)", async () => {
    mockedGetContainerEffectiveForm.mockResolvedValue(formWith());
    await createFrom({ typeId: "3", typeFromFilter: true, filters }, true);
    expect(notify.info).toHaveBeenCalledTimes(1);

    notify.info.mockReset();
    await act(async () => root.unmount());
    root = createRoot(container);
    await createFrom({ filters: { "-901": { op: "in", v: ["VALIDATED"] } } }, true);
    expect(notify.info).toHaveBeenCalledTimes(1);
  });

  it("leaves the check to the server when the layout cannot be read", async () => {
    mockedGetContainerEffectiveForm.mockResolvedValue(formWith("not json"));
    const onCreated = await createFrom({ typeId: "9", typeLabel: "Caisse", typeFromFilter: true, filters });

    expect(mockedPatchAnswers).toHaveBeenCalledWith("77", { "-610": { value: "3" } });
    expect(onCreated).toHaveBeenCalledWith("77");
  });
});

