import {afterEach, beforeEach, describe, expect, it, vi} from "vitest";
import {act} from "react";
import {createRoot, type Root} from "react-dom/client";
import {QueryClient, QueryClientProvider} from "@tanstack/react-query";
import type {FieldRendererProps} from "../../fields/registry";
import {PlaceCreateForm} from "./CreateForm";
import type {CreatePrefill} from "../shared/types";
import {createPlace, patchPlaceAnswers} from "./api";
import type {FieldResource} from "../../fields/types";


const notify = vi.hoisted(() => ({ warn: vi.fn(), info: vi.fn(), error: vi.fn(), success: vi.fn() }));
vi.mock("../../notify/NotifyProvider", () => ({ useNotify: () => notify, useToastOnChange: () => {} }));

vi.mock("./api", () => ({ createPlace: vi.fn(), patchPlaceAnswers: vi.fn(), isPlaceFieldPatchable: vi.fn().mockReturnValue(true) }));

// Stand-in for the concept picker: records the field it was given, and picks a type on click.
const pickerField = vi.fn();
vi.mock("../../fields/renderers", () => ({
  SelectOneConceptRenderer: ({ field, onChange, value }: FieldRendererProps) => {
    pickerField(field);
    return (
      <button type="button" data-testid="pick-type" onClick={() => onChange({ resourceId: "9", resourceType: "concepts", label: "Grotte" })}>
        {value ? `Type : ${(value as { label?: string }).label}` : "Choisir un type"}
      </button>
    );
  },
}));

const mockedCreatePlace = vi.mocked(createPlace);
const mockedPatchAnswers = vi.mocked(patchPlaceAnswers);

let container: HTMLDivElement;
let root: Root;

function render(onCreated = vi.fn(), onCancel = vi.fn(), prefill?: CreatePrefill) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  act(() => {
    root.render(
      <QueryClientProvider client={queryClient}>
        <PlaceCreateForm organizationId={7} prefill={prefill} onCreated={onCreated} onCancel={onCancel} />
      </QueryClientProvider>,
    );
  });
  return { onCreated, onCancel };
}

function button(label: string): HTMLButtonElement {
  return Array.from(container.querySelectorAll("button")).find((b) => b.textContent === label) as HTMLButtonElement;
}

function typeName(value: string) {
  const input = container.querySelector("input")!;
  const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value")!.set!;
  act(() => {
    setter.call(input, value);
    input.dispatchEvent(new Event("input", { bubbles: true }));
  });
}

beforeEach(() => {
  mockedCreatePlace.mockReset();
  mockedPatchAnswers.mockReset();
  mockedPatchAnswers.mockResolvedValue({} as never);
  Object.values(notify).forEach((fn) => fn.mockReset());
  pickerField.mockReset();
  container = document.createElement("div");
  document.body.appendChild(container);
  root = createRoot(container);
});

afterEach(() => {
  act(() => root.unmount());
  container.remove();
});

describe("PlaceCreateForm", () => {
  it("queries place types through the type field, by its id", () => {
    render();

    expect(pickerField).toHaveBeenCalledWith(expect.objectContaining({ id: "-201", answerType: "SELECT_ONE" }));
  });

  it("disables submit until both a name and a type are given", () => {
    render();
    expect(button("Créer").disabled).toBe(true);

    typeName("Cave A");
    expect(button("Créer").disabled).toBe(true);

    act(() => container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click());
    expect(button("Créer").disabled).toBe(false);
  });

  it("creates the place in the list's organization and hands its id to onCreated", async () => {
    mockedCreatePlace.mockResolvedValue({ id: "42" });
    const { onCreated } = render();

    typeName("  Cave A  ");
    act(() => container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click());
    await act(async () => {
      button("Créer").dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });

    expect(mockedCreatePlace).toHaveBeenCalledWith({ organizationId: 7, name: "Cave A", typeConceptId: "9" });
    expect(onCreated).toHaveBeenCalledWith("42");
  });

  it("links the new place as the child of a row action's parent", async () => {
    mockedCreatePlace.mockResolvedValue({ id: "43" });
    render(vi.fn(), vi.fn(), { parent: { id: "8", label: "Site B" } });

    expect(container.textContent).toContain("Contenu dans");
    typeName("Cave C");
    act(() => container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click());
    await act(async () => {
      button("Créer").dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
    });

    expect(mockedCreatePlace).toHaveBeenCalledWith({
      organizationId: 7, name: "Cave C", typeConceptId: "9", parentPlaceId: "8", childPlaceId: undefined,
    });
  });

    it("calls onCancel from the cancel button", () => {
    const { onCancel } = render();

    act(() => button("Annuler").click());

    expect(onCancel).toHaveBeenCalledTimes(1);
  });

  describe("created from a filtered list", () => {
    const commentField = { id: "-208", resourceType: "fields", label: "Commentaires", answerType: "TEXT", isSystemField: true } as FieldResource;
    const prefill: CreatePrefill = {
      typeId: "9",
      typeLabel: "Grotte",
      typeFromFilter: true,
      filters: { "-208": { op: "contains", v: "à revoir", operator: "is" }, "-201": { op: "in", v: ["9"] } },
      filterFields: [commentField, { ...commentField, id: "-201", label: "Type", answerType: "SELECT_ONE", valueBinding: "type" }],
    };

    async function submit() {
      typeName("Cave D");
      await act(async () => {
        button("Créer").dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
      });
    }

    it("picks the type of the filter, says so, and writes the other values the filters pin once the place exists", async () => {
      mockedCreatePlace.mockResolvedValue({ id: "50" });
      const { onCreated } = render(vi.fn(), vi.fn(), prefill);

      expect(container.textContent).toContain("Type : Grotte");
      expect(container.textContent).toContain("Type pré-rempli depuis le filtre");
      await submit();

      expect(mockedCreatePlace).toHaveBeenCalledWith(expect.objectContaining({ typeConceptId: "9" }));
      // The type goes through the form, not the answers.
      expect(mockedPatchAnswers).toHaveBeenCalledWith("50", { "-208": { value: "à revoir" } });
      expect(onCreated).toHaveBeenCalledWith("50");
    });

    it("creates the place and names the value its PATCH refuses", async () => {
      mockedCreatePlace.mockResolvedValue({ id: "51" });
      mockedPatchAnswers.mockRejectedValue(new Error("400"));
      const { onCreated } = render(vi.fn(), vi.fn(), prefill);
      await submit();

      expect(onCreated).toHaveBeenCalledWith("51");
      expect(notify.warn).toHaveBeenCalledWith(expect.stringContaining("Commentaires"));
    });

    it("tells when the place falls outside the filters", async () => {
      mockedCreatePlace.mockResolvedValue({ id: "52" });
      render(vi.fn(), vi.fn(), { ...prefill, typeId: "3", typeLabel: "Site" });
      act(() => container.querySelector<HTMLButtonElement>('[data-testid="pick-type"]')!.click());
      await submit();

      expect(notify.info).toHaveBeenCalledTimes(1);
    });
  });
});
