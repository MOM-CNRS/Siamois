import {afterEach, beforeEach, describe, expect, it, vi} from "vitest";
import {act} from "react";
import {createRoot, type Root} from "react-dom/client";
import {
    SelectManyConceptRenderer,
    SelectManyRefRenderer,
    SelectOneConceptRenderer,
    SelectOneRefRenderer,
    SelectOneSpatialUnitRenderer
} from "./renderers";
import {registerEntityType} from "../entities/registry";
import {EntityNavigationProvider} from "../panels/pane/entityNavigation";
import type {FieldRendererProps} from "./registry";
import type {FieldResource} from "./types";
import {createPersonAwaitingAccount, createPlaceFromSuggestion, type FilterOption, optionSourceFor} from "./optionSources";


vi.mock("./optionSources", async (importOriginal) => {
  const actual = await importOriginal<typeof import("./optionSources")>();
  return {
    ...actual,
    optionSourceFor: vi.fn(),
    createPlaceFromSuggestion: vi.fn(),
    createPersonAwaitingAccount: vi.fn(),
  };
});
const mockedOptionSourceFor = vi.mocked(optionSourceFor);
const mockedCreatePlace = vi.mocked(createPlaceFromSuggestion);
const mockedCreatePerson = vi.mocked(createPersonAwaitingAccount);

function conceptField(overrides: Partial<FieldResource> = {}): FieldResource {
  return {
    id: "-118",
    resourceType: "fields",
    label: "Statut",
    answerType: "SELECT_ONE",
    isSystemField: true,
    fieldCode: "SIARU.STATUS",
    ...overrides,
  };
}

let container: HTMLDivElement;
let root: Root;

beforeEach(() => {
  mockedOptionSourceFor.mockReset();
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

describe("SelectOneConceptRenderer", () => {
  it("shows a ResourceRef value (from an answers-map list row) as its label", async () => {
    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={{ resourceId: "7", resourceType: "concepts", label: "En cours" }}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });
    const input = container.querySelector("input") as HTMLInputElement;
    expect(input.value).toBe("En cours");
  });

  it("shows a ResolvedConceptResource value (a flat entity property) as its label too", async () => {
    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={{ resourceType: "concepts", id: "9", resolvedLabel: "Sondage" }}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });
    const input = container.querySelector("input") as HTMLInputElement;
    expect(input.value).toBe("Sondage");
  });

  it("shows nothing selected for a null value", async () => {
    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={null}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });
    const input = container.querySelector("input") as HTMLInputElement;
    expect(input.value).toBe("");
  });

  it("disables the input when readOnly", async () => {
    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={null}
          readOnly
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });
    const input = container.querySelector("input") as HTMLInputElement;
    expect(input.disabled).toBe(true);
  });

  it("builds its option loader from the field and organizationId via optionSourceFor", async () => {
    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={null}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });
    expect(mockedOptionSourceFor).toHaveBeenCalledWith(conceptField(), 100, undefined, { valueConceptId: undefined, optionsContext: undefined });
  });

  it("builds no loader when organizationId is absent", async () => {
    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={null}
          readOnly={false}
          required={false}
          onChange={() => {}}
        />,
      );
    });
    expect(mockedOptionSourceFor).not.toHaveBeenCalled();
  });

  // PrimeReact fires onChange with the typed text (a string) on every keystroke — committing it
  // would send { resourceId: undefined, … } and the server would refuse it ("Identifiant numérique
  // attendu pour concept"). Only a real pick (an object) is committed from typed text; an empty
  // string means the input was cleared and commits null.
  it("ignores typed text: onChange fires with a non-empty string but the renderer's onChange is not called", async () => {
    mockedOptionSourceFor.mockImplementation(() => async () => []);
    const onChange = vi.fn();
    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={null}
          readOnly={false}
          required={false}
          onChange={onChange}
          organizationId={100}
        />,
      );
    });
    const input = container.querySelector("input") as HTMLInputElement;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!.call(input, "argile");
      input.dispatchEvent(new Event("input", { bubbles: true }));
    });
    expect(onChange).not.toHaveBeenCalled();
  });

  it("commits null when the input is cleared (empty string)", async () => {
    mockedOptionSourceFor.mockImplementation(() => async () => []);
    const onChange = vi.fn();
    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={{ resourceId: "7", resourceType: "concepts", label: "En cours" }}
          readOnly={false}
          required={false}
          onChange={onChange}
          organizationId={100}
        />,
      );
    });
    const input = container.querySelector("input") as HTMLInputElement;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!.call(input, "");
      input.dispatchEvent(new Event("input", { bubbles: true }));
    });
    expect(onChange).toHaveBeenLastCalledWith(null);
  });

  // The typed text must survive the re-render triggered when search results arrive — the
  // controlled `value` prop alone would reset the input to the (empty) selected label.
  it("keeps the typed text in the input after the search results arrive", async () => {
    let resolveSearch: (options: FilterOption[]) => void = () => {};
    mockedOptionSourceFor.mockImplementation(
      () => () =>
        new Promise<FilterOption[]>((resolve) => {
          resolveSearch = resolve;
        }),
    );
    const onChange = vi.fn();
    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={null}
          readOnly={false}
          required={false}
          onChange={onChange}
          organizationId={100}
        />,
      );
    });
    const input = container.querySelector("input") as HTMLInputElement;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!.call(input, "argile");
      input.dispatchEvent(new Event("input", { bubbles: true }));
    });
    // The search is in flight (suggestions not yet resolved) — a re-render happens when it lands.
    await act(async () => {
      resolveSearch([{ id: "7", label: "Argile" }]);
    });
    expect(input.value).toBe("argile");
    expect(onChange).not.toHaveBeenCalled();
  });
});

describe("SelectManyConceptRenderer", () => {
  it("shows each item of a ResourceRef[] value as a chip label", async () => {
    act(() => {
      root.render(
        <SelectManyConceptRenderer
          field={conceptField({ id: "-115", answerType: "SELECT_MULTIPLE" })}
          value={[
            { resourceId: "1", resourceType: "concepts", label: "Néolithique" },
            { resourceId: "2", resourceType: "concepts", label: "Antiquité" },
          ]}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });
    expect(container.textContent).toContain("Néolithique");
    expect(container.textContent).toContain("Antiquité");
  });

  it("shows nothing selected for an empty/absent value", async () => {
    act(() => {
      root.render(
        <SelectManyConceptRenderer
          field={conceptField({ id: "-115", answerType: "SELECT_MULTIPLE" })}
          value={undefined}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });
    expect(container.querySelector(".p-autocomplete-token")).toBeFalsy();
  });
});

describe("SelectOneSpatialUnitRenderer", () => {
  it("shows a PlaceLightResource value (mainLocation's flat shape, id+name) as its label", async () => {
    act(() => {
      root.render(
        <SelectOneSpatialUnitRenderer
          field={{ id: "-108", resourceType: "fields", label: "Commune", answerType: "SELECT_ONE_SPATIAL_UNIT", isSystemField: true }}
          value={{ resourceType: "places", id: "42", name: "Lyon" }}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });
    const input = container.querySelector("input") as HTMLInputElement;
    expect(input.value).toBe("Lyon");
  });
});

describe("picker opening (search on focus)", () => {
  async function flush() {
    await act(async () => {
      for (let i = 0; i < 3; i++) await new Promise((r) => setTimeout(r, 0));
    });
  }

  it("runs an empty-query search as soon as a concept picker gets focus, and shows the options", async () => {
    const loader = vi.fn().mockResolvedValue([
      { id: "7", label: "En cours" },
      { id: "8", label: "Terminé" },
    ]);
    mockedOptionSourceFor.mockReturnValue(loader);

    act(() => {
      root.render(
        <SelectOneConceptRenderer
          field={conceptField()}
          value={null}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });

    const input = container.querySelector("input") as HTMLInputElement;
    await act(async () => {
      input.focus();
    });
    await flush();

    expect(loader).toHaveBeenCalledWith("");
    // PrimeReact's AutoComplete overlay portals into document.body.
    expect(document.body.textContent).toContain("En cours");
  });

  it("searches with an empty query on focus for every picker — a spatial-unit one too", async () => {
    const loader = vi.fn().mockResolvedValue([]);
    mockedOptionSourceFor.mockReturnValue(loader);

    act(() => {
      root.render(
        <SelectOneSpatialUnitRenderer
          field={conceptField({ answerType: "SELECT_ONE_SPATIAL_UNIT", fieldCode: null })}
          value={null}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });

    const input = container.querySelector("input") as HTMLInputElement;
    await act(async () => {
      input.focus();
    });
    await flush();

    expect(loader).toHaveBeenCalledWith("");
  });

  // The input shows the picked person's name; searching with it would list only that person.
  it("searches with an empty query when a single picker's input only shows its current value", async () => {
    const loader = vi.fn().mockResolvedValue([]);
    mockedOptionSourceFor.mockReturnValue(loader);

    act(() => {
      root.render(
        <SelectOneRefRenderer
          field={conceptField({ answerType: "SELECT_ONE_PERSON", fieldCode: null })}
          value={{ resourceId: "3", resourceType: "persons", label: "Jane Doe" }}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
        />,
      );
    });

    const input = container.querySelector("input") as HTMLInputElement;
    expect(input.value).toBe("Jane Doe");
    await act(async () => {
      input.focus();
    });
    await flush();

    expect(loader).toHaveBeenCalledWith("");
  });
});

describe("« Nouveau » footer", () => {
  function phaseField(): FieldResource {
    return { id: "12", resourceType: "fields", label: "Phases", answerType: "RELATION", relation: { targetTypes: ["phases"], qualified: false, configurable: false }, isSystemField: false };
  }

  registerEntityType({
    key: "phase",
    labels: { singular: "Phase", plural: "Phases" },
    collectionPath: "phases",
    icon: "bi bi-clock",
    api: { list: vi.fn(), get: vi.fn() },
    list: { columns: [], searchable: true, createForm: () => <div className="fake-phase-form" />, createProjectKind: "phase" },
    detail: { tabs: [] },
    routes: { list: "/phases", detail: (id) => `/phases/${id}` },
  });

  async function openPicker(context?: FieldRendererProps["context"]) {
    mockedOptionSourceFor.mockImplementation(() => async () => []);
    act(() => {
      root.render(
        <SelectManyRefRenderer
          field={phaseField()}
          value={[]}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
          context={context}
        />,
      );
    });
    await act(async () => {
      container.querySelector("input")!.focus();
      await new Promise((r) => setTimeout(r, 400));
    });
  }

  function newButton(): HTMLElement | undefined {
    return Array.from(document.body.querySelectorAll("button")).find((b) => b.textContent?.includes("Nouveau"));
  }

  it("offers to create the target in the edited entity's project, even when nothing matches", async () => {
    await openPicker({ organizationId: 100, projectId: "5", entityType: "recordingUnit", entityId: 4 });

    expect(mockedOptionSourceFor).toHaveBeenCalledWith(phaseField(), 100, "5", { valueConceptId: undefined, optionsContext: undefined });
    expect(newButton()?.textContent).toContain("Nouveau : phase");
  });

  it("opens the creation form in an overlay next to the picker, not in a modal", async () => {
    await openPicker({ organizationId: 100, projectId: "5", entityType: "recordingUnit", entityId: 4 });

    await act(async () => {
      newButton()!.click();
      await new Promise((r) => setTimeout(r, 50));
    });

    expect(document.body.querySelector(".p-overlaypanel .fake-phase-form")).toBeTruthy();
    expect(document.body.querySelector(".p-dialog")).toBeNull();
  });

  it("offers nothing when the edited entity has no project to create it in", async () => {
    await openPicker({ organizationId: 100 });

    expect(newButton()).toBeUndefined();
  });
});

describe("« Nouvelle personne » footer", () => {
  function personField(): FieldResource {
    return { id: "-112", resourceType: "fields", label: "Responsable scientifique", answerType: "SELECT_ONE_PERSON", isSystemField: true };
  }

  async function openPicker(context: FieldRendererProps["context"], onChange: (v: unknown) => void = () => {}, typed = "") {
    mockedOptionSourceFor.mockImplementation(() => async () => []);
    act(() => {
      root.render(
        <SelectOneRefRenderer
          field={personField()}
          value={null}
          readOnly={false}
          required={false}
          onChange={onChange}
          organizationId={100}
          context={context}
        />,
      );
    });
    const input = container.querySelector("input") as HTMLInputElement;
    await act(async () => {
      input.focus();
      if (typed) {
        const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!;
        setter.call(input, typed);
        input.dispatchEvent(new Event("input", { bubbles: true }));
      }
      await new Promise((r) => setTimeout(r, 400));
    });
  }

  function newPersonButton(): HTMLElement | undefined {
    return Array.from(document.body.querySelectorAll("button")).find((b) => b.textContent?.includes("Nouvelle personne"));
  }

  it("offers to create a person inside the edited entity's project", async () => {
    await openPicker({ organizationId: 100, projectId: "5", entityType: "project", entityId: 5 });

    expect(newPersonButton()).toBeTruthy();
  });

  it("offers nothing outside a project", async () => {
    await openPicker({ organizationId: 100 });

    expect(newPersonButton()).toBeUndefined();
  });

  it("creates the person from the typed name and picks them", async () => {
    mockedCreatePerson.mockResolvedValueOnce({ id: "42", label: "Marie Curie", accountPending: true });
    const onChange = vi.fn();
    await openPicker({ organizationId: 100, projectId: "5", entityType: "project", entityId: 5 }, onChange, "Marie Curie");

    await act(async () => {
      newPersonButton()!.click();
      await new Promise((r) => setTimeout(r, 50));
    });
    const inputs = Array.from(document.body.querySelectorAll(".sia-create-form input")) as HTMLInputElement[];
    expect(inputs.map((i) => i.value)).toEqual(["Marie", "Curie"]);

    await act(async () => {
      (document.body.querySelector(".sia-create-form") as HTMLFormElement).requestSubmit();
      await new Promise((r) => setTimeout(r, 50));
    });

    expect(mockedCreatePerson).toHaveBeenCalledWith("5", { name: "Marie", lastname: "Curie" });
    expect(onChange).toHaveBeenLastCalledWith({ resourceId: "42", resourceType: "persons", label: "Marie Curie" });
  });
});

// "phase" is registered by the « Nouveau » footer suite above.
describe("picked entity chips", () => {
  function render(field: FieldResource, openEntity?: (entityType: string, id: string | number) => void) {
    act(() => {
      root.render(
        <EntityNavigationProvider value={openEntity}>
          <SelectManyRefRenderer
            field={field}
            value={[{ resourceId: "31", resourceType: "phases", label: "Phase 1" }]}
            readOnly={false}
            required={false}
            onChange={() => {}}
            organizationId={100}
          />
        </EntityNavigationProvider>,
      );
    });
  }

  const phaseField: FieldResource = { id: "12", resourceType: "fields", label: "Phases", answerType: "RELATION", relation: { targetTypes: ["phases"], qualified: false, configurable: false }, isSystemField: false };

  it("opens the picked entity's fiche when its chip is clicked", async () => {
    const openEntity = vi.fn();
    render(phaseField, openEntity);

    const link = container.querySelector(".resource-ref-token-link") as HTMLElement;
    expect(link.textContent).toBe("Phase 1");
    await act(async () => {
      link.click();
    });

    expect(openEntity).toHaveBeenCalledWith("phase", "31");
  });

  it("leaves a concept chip as plain text: a concept has no fiche", () => {
    act(() => {
      root.render(
        <EntityNavigationProvider value={vi.fn()}>
          <SelectManyConceptRenderer
            field={conceptField({ answerType: "SELECT_MULTIPLE" })}
            value={[{ resourceId: "7", resourceType: "concepts", label: "En cours" }]}
            readOnly={false}
            required={false}
            onChange={() => {}}
            organizationId={100}
          />
        </EntityNavigationProvider>,
      );
    });

    expect(container.textContent).toContain("En cours");
    expect(container.querySelector(".resource-ref-token-link")).toBeNull();
  });

  // A single reference to an entity with a fiche is a token too — the input's text couldn't be a
  // link — and a new pick replaces it rather than adding to it.
  it("shows a single linked reference as a token that opens its fiche, and clears it with its ×", async () => {
    registerEntityType({
      key: "recordingUnit",
      labels: { singular: "UE", plural: "UE" },
      collectionPath: "recording-units",
      icon: "bi bi-pencil-square",
      api: { list: vi.fn(), get: vi.fn() },
      list: { columns: [], searchable: true },
      detail: { tabs: [] },
      routes: { list: "/recording-units", detail: (id) => `/recording-units/${id}` },
    });
    const openEntity = vi.fn();
    const onChange = vi.fn();
    act(() => {
      root.render(
        <EntityNavigationProvider value={openEntity}>
          <SelectOneRefRenderer
            field={{ id: "14", resourceType: "fields", label: "UE", answerType: "SELECT_ONE_RECORDING_UNIT", isSystemField: false }}
            value={{ resourceId: "42", resourceType: "recording-units", label: "US 42" }}
            readOnly={false}
            required={false}
            onChange={onChange}
            organizationId={100}
          />
        </EntityNavigationProvider>,
      );
    });

    const link = container.querySelector(".resource-ref-token-link") as HTMLElement;
    expect(link.textContent).toBe("US 42");
    await act(async () => {
      link.click();
    });
    expect(openEntity).toHaveBeenCalledWith("recordingUnit", "42");

    const remove = container.querySelector(".p-autocomplete-token-icon") as Element;
    await act(async () => {
      remove.dispatchEvent(new MouseEvent("click", { bubbles: true }));
    });
    expect(onChange).toHaveBeenLastCalledWith(null);
  });
});

describe("an external place suggestion", () => {
  const spatialField: FieldResource = {
    id: "-108",
    resourceType: "fields",
    label: "Lieu principal",
    answerType: "SELECT_ONE_SPATIAL_UNIT",
    isSystemField: true,
  };
  const lyon: FilterOption = {
    id: "external:INSEE:69123",
    label: "Lyon",
    place: { source: "INSEE", code: "69123", external: { name: "Lyon", code: "69123" } },
  };

  async function pickFirstSuggestion(onChange: (v: unknown) => void) {
    mockedOptionSourceFor.mockImplementation(() => async () => [lyon]);
    act(() => {
      root.render(
        <SelectOneSpatialUnitRenderer
          field={spatialField}
          value={null}
          readOnly={false}
          required={false}
          onChange={onChange}
          organizationId={100}
          context={{ organizationId: 100, projectId: "3" }}
        />,
      );
    });
    await act(async () => {
      container.querySelector("input")!.focus();
      await new Promise((r) => setTimeout(r, 400));
    });
    const item = document.body.querySelector("li.p-autocomplete-item") as HTMLElement;
    expect(item.textContent).toContain("Lyon");
    expect(item.querySelector(".bi-globe2")).not.toBeNull();
    await act(async () => {
      item.click();
    });
  }

  it("is created before it is picked, and the created place is the value", async () => {
    mockedCreatePlace.mockResolvedValueOnce({ id: "77", label: "Lyon" });
    const onChange = vi.fn();

    await pickFirstSuggestion(onChange);

    expect(mockedCreatePlace).toHaveBeenCalledWith(100, lyon, "3");
    expect(onChange).toHaveBeenLastCalledWith({ resourceId: "77", resourceType: "places", label: "Lyon" });
  });

  it("is not picked when its creation fails", async () => {
    mockedCreatePlace.mockRejectedValueOnce(new Error("403"));
    const onChange = vi.fn();

    await pickFirstSuggestion(onChange);

    expect(onChange).not.toHaveBeenCalled();
  });
});

describe("a place field whose source waits for another field", () => {
  it("invites to fill the field a source depends on, while still listing what it found", async () => {
    mockedOptionSourceFor.mockImplementation(
      () => async () => Object.assign([{ id: "5", label: "Rue de la Paix" }], { unnarrowedSources: ["GEOPLAT"] }),
    );
    act(() => {
      root.render(
        <SelectOneSpatialUnitRenderer
          field={{ id: "-104", resourceType: "fields", label: "Précis", answerType: "SELECT_ONE_SPATIAL_UNIT", isSystemField: true }}
          value={null}
          readOnly={false}
          required={false}
          onChange={() => {}}
          organizationId={100}
          placeContext={{ deps: { "-108": null } }}
          fieldLabelOf={(id) => (id === "-108" ? "Commune" : id)}
        />,
      );
    });
    await act(async () => {
      container.querySelector("input")!.focus();
      await new Promise((r) => setTimeout(r, 400));
    });

    expect(document.body.querySelector("li.p-autocomplete-item")?.textContent).toContain("Rue de la Paix");
    expect(document.body.querySelector(".resource-ref-narrow-hint")?.textContent).toBe("Remplir le champ « Commune » pour affiner la recherche");
    expect(mockedOptionSourceFor).toHaveBeenCalledWith(expect.anything(), 100, undefined, expect.objectContaining({ placeContext: { deps: { "-108": null } } }));
  });
});
