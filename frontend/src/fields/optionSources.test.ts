import {beforeEach, describe, expect, it, vi} from "vitest";
import {apiFetch} from "../api/client";
import {
    createPersonAwaitingAccount,
    createPlaceFromSuggestion,
    fetchFieldConceptOptions,
    fetchPlaceOptions,
    fetchPlaceSuggestions,
    optionSourceFor,
    personNameFromQuery,
    referenceTargetOf,
} from "./optionSources";
import type {FieldResource} from "./types";

vi.mock("../api/client", () => ({ apiFetch: vi.fn() }));
const mockedApiFetch = vi.mocked(apiFetch);

beforeEach(() => {
  mockedApiFetch.mockClear();
});

function field(overrides: Partial<FieldResource>): FieldResource {
  return {
    id: "-118",
    resourceType: "fields",
    label: "Statut",
    answerType: "SELECT_ONE",
    isSystemField: true,
    ...overrides,
  };
}

describe("fetchFieldConceptOptions", () => {
  it("calls the org-scoped concepts endpoint by field id and maps resolvedLabel to label", async () => {
    mockedApiFetch.mockResolvedValueOnce({
      data: [{ id: "7", resolvedLabel: "En cours" }, { id: "8", resolvedLabel: null, externalUrl: "1234" }],
    });

    const options = await fetchFieldConceptOptions(100, "-118", undefined, "cour");

    expect(mockedApiFetch).toHaveBeenCalledWith(
      expect.stringMatching(/^\/api\/v1\/organizations\/100\/concepts\?/),
    );
    const [path] = mockedApiFetch.mock.calls[0];
    expect(path).toContain("fieldId=-118");
    expect(path).toContain("q=cour");
    expect(options).toEqual([
      { id: "7", label: "En cours" },
      { id: "8", label: "1234" },
    ]);
  });

  it("omits q when absent", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [] });
    await fetchFieldConceptOptions(100, "-118");
    const [path] = mockedApiFetch.mock.calls[0];
    expect(path).not.toContain("q=");
  });
});

describe("fetchPlaceOptions", () => {
  it("calls the places autocomplete endpoint and maps name to label", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [{ id: 42, name: "Lyon" }] });

    const options = await fetchPlaceOptions(100, "lyo");

    const [path] = mockedApiFetch.mock.calls[0];
    expect(path).toContain("/api/v1/places/autocomplete?");
    expect(path).toContain("organizationId=100");
    expect(path).toContain("q=lyo");
    expect(options).toEqual([{ id: "42", label: "Lyon" }]);
  });
});

describe("optionSourceFor", () => {
  it("reads a vocabulary field's values by its field id, whatever its list comes from", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [] });
    const loader = optionSourceFor(field({ id: "-80", fieldCode: "SIARU.STATUS" }), 100, "5");
    expect(loader).not.toBeNull();
    await loader?.("q");
    const url = String(mockedApiFetch.mock.calls[0][0]);
    expect(url).toContain("fieldId=-80");
    expect(url).not.toContain("fieldCode");
  });

  it("returns a place loader for SELECT_ONE_SPATIAL_UNIT", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [] });
    const loader = optionSourceFor(field({ answerType: "SELECT_ONE_SPATIAL_UNIT" }), 100);
    expect(loader).not.toBeNull();
    await loader?.("lyo");
    expect(mockedApiFetch.mock.calls[0][0]).toContain("/places/autocomplete?");
  });

  it("lets an empty spatial-unit query through — the endpoint returns the first places by name", async () => {
    mockedApiFetch.mockResolvedValue({ data: [] });
    const loader = optionSourceFor(field({ answerType: "SELECT_ONE_SPATIAL_UNIT" }), 100);
    await loader?.("");
    expect(mockedApiFetch).toHaveBeenCalledTimes(1);
    expect(mockedApiFetch.mock.calls[0][0]).not.toContain("q=");
  });

  it("lets an empty concept query through — the endpoint returns the whole vocabulary for it", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [] });
    const loader = optionSourceFor(field({ fieldCode: "SIARU.STATUS" }), 100);
    await loader?.("");
    expect(mockedApiFetch).toHaveBeenCalledTimes(1);
    expect(mockedApiFetch.mock.calls[0][0]).not.toContain("q=");
  });

  it("returns the same place loader for the spatial-unit TREE field (SPATIAL_CONTEXT)", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [] });
    const loader = optionSourceFor(field({ answerType: "SELECT_MULTIPLE_SPATIAL_UNIT_TREE" }), 100);
    expect(loader).not.toBeNull();
    await loader?.("lyo");
    expect(mockedApiFetch.mock.calls[0][0]).toContain("/places/autocomplete?");
  });

  it("returns null for an answerType with no option source (e.g. TEXT, DECIMAL)", () => {
    expect(optionSourceFor(field({ answerType: "TEXT" }), 100)).toBeNull();
    expect(optionSourceFor(field({ answerType: "DECIMAL" }), 100)).toBeNull();
  });
});

describe("optionSourceFor — reference fields", () => {
  it("searches the organization's members for a person field, labelled by full name", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [{ id: "3", username: "jdoe", name: "Jane", lastname: "Doe" }] });

    const options = await optionSourceFor(field({ answerType: "SELECT_MULTIPLE_PERSON" }), 100)!("doe");

    expect(mockedApiFetch).toHaveBeenCalledWith("/api/v1/users?organizationId=100&limit=20&search=doe");
    expect(options).toEqual([{ id: "3", label: "Jane Doe" }]);
  });

  it("flags a person awaiting the creation of their account", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [{ id: "4", name: "Jean", lastname: "Dupont", accountPending: true }] });

    const options = await optionSourceFor(field({ answerType: "SELECT_ONE_PERSON" }), 100)!();

    expect(options).toEqual([{ id: "4", label: "Jean Dupont", accountPending: true }]);
  });

  it("searches the edited entity's project for a phase field", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [{ id: 8, identifier: "P1", title: "Phase 1" }] });

    const options = await optionSourceFor(field({ answerType: "RELATION", relation: { targetTypes: ["phases"], qualified: false, configurable: false } }), 100, "5")!("ph");

    expect(mockedApiFetch).toHaveBeenCalledWith("/api/v1/projects/5/phases?offset=0&limit=20&search=ph&searchMode=prefix");
    expect(options).toEqual([{ id: "8", label: "Phase 1" }]);
  });

  it("falls back to the organization-wide list without a project (finds live at /finds under a project, /finds at the top)", async () => {
    mockedApiFetch.mockResolvedValue({ data: [{ id: 2, fullIdentifier: "M-2" }] });

    await optionSourceFor(field({ answerType: "RELATION", relation: { targetTypes: ["finds"], qualified: false, configurable: false } }), 100)!();
    expect(mockedApiFetch).toHaveBeenLastCalledWith("/api/v1/finds?offset=0&limit=20&organizationId=100");

    await optionSourceFor(field({ answerType: "RELATION", relation: { targetTypes: ["finds"], qualified: false, configurable: false } }), 100, "5")!();
    expect(mockedApiFetch).toHaveBeenLastCalledWith("/api/v1/projects/5/finds?offset=0&limit=20");
  });

  it("asks a legacy vocabulary field's own suggestions by field id, in the project", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: [{ id: "11", resolvedLabel: "Argile" }] });

    const options = await optionSourceFor(field({ id: "42", answerType: "SELECT_ONE", fieldCode: null }), 100, "5")!("ar");

    expect(mockedApiFetch).toHaveBeenCalledWith("/api/v1/organizations/100/concepts?fieldId=42&projectId=5&q=ar");
    expect(options).toEqual([{ id: "11", label: "Argile" }]);
  });

  it("has no source for the read-only kind", () => {
    expect(optionSourceFor(field({ answerType: "SELECT_ADDRESS" }), 100)).toBeNull();
  });
});

describe("referenceTargetOf", () => {
  it.each([
    ["SELECT_ONE_SPATIAL_UNIT", "places", "place", "place"],
    ["SELECT_ONE_DOCUMENT", "documents", "document", undefined],
    ["SELECT_ONE_PERSON", "persons", undefined, undefined],
    ["SELECT_ONE_ACTION_UNIT", "projects", "project", undefined],
    ["SELECT_ONE", "concepts", undefined, undefined],
  ])("%s references %s, opened as %s, created as %s", (answerType, resourceType, entityType, createEntityType) => {
    const expected: Record<string, string> = { resourceType };
    if (entityType) expected.entityType = entityType;
    if (createEntityType) expected.createEntityType = createEntityType;
    expect(referenceTargetOf(field({ answerType }))).toEqual(expected);
  });

  it.each([
    ["recording-units", "recordingUnit"],
    ["finds", "find"],
    ["containers", "container"],
    ["phases", "phase"],
  ])("a relation to %s is opened and created as %s", (kind, entityType) => {
    const relation = { targetTypes: [kind], qualified: false, configurable: false };
    expect(referenceTargetOf(field({ answerType: "RELATION", relation }))).toEqual({
      resourceType: kind,
      entityType,
      createEntityType: entityType,
    });
  });
});

describe("optionSourceFor with an option scope", () => {
  it("asks for the concepts related to the parent answer", async () => {
    mockedApiFetch.mockResolvedValue({ data: [] });
    const loader = optionSourceFor(field({ id: "-311" }), 100, "5", {
      optionsContext: { kind: "RELATED_CONCEPTS", parentFieldId: "-310", relatedTo: "77" },
    });

    await loader!("ch");

    const url = String(mockedApiFetch.mock.calls[0][0]);
    expect(url).toContain("fieldId=-311");
    expect(url).toContain("relatedToConceptId=77");
    expect(url).toContain("projectId=5");
  });

  it("offers nothing while the parent is empty, without a request", async () => {
    const loader = optionSourceFor(field({ fieldCode: "SIARU.INTERPRETATION" }), 100, "5", {
      optionsContext: { kind: "RELATED_CONCEPTS", parentFieldId: "-310", relatedTo: null },
    });

    expect(await loader!("ch")).toEqual([]);
    expect(mockedApiFetch).not.toHaveBeenCalled();
  });

  it("sends the entity's type for a vocabulary field resolved by id", async () => {
    mockedApiFetch.mockResolvedValue({ data: [] });
    const loader = optionSourceFor(field({ answerType: "SELECT_ONE", fieldCode: null, id: "12" }), 100, "5", {
      valueConceptId: "33",
    });

    await loader!();

    expect(String(mockedApiFetch.mock.calls[0][0])).toContain("valueConceptId=33");
  });

  it("filters reference candidates on their own field for REF_MATCH", async () => {
    mockedApiFetch.mockResolvedValue({ data: [] });
    const loader = optionSourceFor(field({ answerType: "RELATION", relation: { targetTypes: ["recording-units"], qualified: false, configurable: false }, id: "-319" }), 100, "5", {
      optionsContext: { kind: "REF_MATCH", parentFieldId: "-304", candidateFieldId: "-304", value: "8" },
    });

    await loader!();

    const url = String(mockedApiFetch.mock.calls[0][0]);
    expect(url).toContain("/api/v1/projects/5/recording-units?");
    expect(url).toContain("f.-304=8");
  });
});

describe("place suggestions", () => {
  const placeField = () => field({ id: "-104", answerType: "SELECT_MULTIPLE_SPATIAL_UNIT_TREE" });

  it("asks the suggestions endpoint, by field and with the places picked in the fields the sources read", async () => {
    mockedApiFetch.mockResolvedValue({ data: [] });

    await optionSourceFor(placeField(), 100, "3", { valueConceptId: "9", placeContext: { deps: { "-108": "7", "-109": null } } })!("rue");

    const [path] = mockedApiFetch.mock.calls[0];
    expect(path).toMatch(/^\/api\/v1\/places\/suggestions\?/);
    const query = new URLSearchParams((path as string).split("?")[1]);
    expect(query.get("organizationId")).toBe("100");
    expect(query.get("fieldId")).toBe("-104");
    expect(query.get("projectId")).toBe("3");
    expect(query.get("typeId")).toBe("9");
    expect(query.get("q")).toBe("rue");
    expect(query.get("dep.-108")).toBe("7");
    expect(query.has("dep.-109")).toBe(false);
    // The client never says which sources: the server reads them from the field's configuration.
    expect(query.has("sources")).toBe(false);
  });

  it("keeps the plain autocomplete for a field with no place source", async () => {
    mockedApiFetch.mockResolvedValue({ data: [] });

    await optionSourceFor(field({ answerType: "SELECT_ONE_SPATIAL_UNIT" }), 100)!("lyo");

    expect(mockedApiFetch.mock.calls[0][0]).toMatch(/^\/api\/v1\/places\/autocomplete\?/);
  });

  it("maps a place of the organization to its id and a suggestion to a synthetic one", async () => {
    mockedApiFetch.mockResolvedValueOnce({
      unnarrowedSources: ["GEOPLAT"],
      data: [
        { id: 5, name: "Lyon", code: "69123", source: "SIAMOIS", concept: { resolvedLabel: "Commune" } },
        { id: null, name: "Lyonnais", code: "42000", source: "INSEE", concept: null },
      ],
    });

    const options = await fetchPlaceSuggestions(100, { fieldId: "-108", deps: {} }, "lyo");
    const [own, external] = options;

    expect(own).toEqual({ id: "5", label: "Lyon", place: { source: "SIAMOIS", code: "69123", category: "Commune" } });
    expect(external.id).toBe("external:INSEE:42000");
    expect(external.place?.external).toEqual({ name: "Lyonnais", code: "42000", address: undefined });
    expect(options.unnarrowedSources).toEqual(["GEOPLAT"]);
  });

  it("creates the place of an external suggestion and returns its id", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: { id: 77, name: "Lyon" } });

    const created = await createPlaceFromSuggestion(
      100,
      { id: "external:INSEE:69123", label: "Lyon", place: { source: "INSEE", external: { name: "Lyon", code: "69123" } } },
      "3",
    );

    expect(created).toEqual({ id: "77", label: "Lyon" });
    expect(mockedApiFetch).toHaveBeenCalledWith("/api/v1/places/from-suggestion", {
      method: "POST",
      body: { organizationId: 100, projectId: "3", source: "INSEE", name: "Lyon", code: "69123", address: undefined },
    });
  });

  it("leaves a place that already exists alone", async () => {
    const own = { id: "5", label: "Lyon" };
    expect(await createPlaceFromSuggestion(100, own)).toBe(own);
    expect(mockedApiFetch).not.toHaveBeenCalled();
  });
});

describe("persons awaiting their account", () => {
  it("splits a typed text into a first and a last name", () => {
    expect(personNameFromQuery("  Jean  de La Fontaine ")).toEqual({ name: "Jean", lastname: "de La Fontaine" });
  });

  it("takes a single word as the last name", () => {
    expect(personNameFromQuery("Dupont")).toEqual({ name: "", lastname: "Dupont" });
    expect(personNameFromQuery(undefined)).toEqual({ name: "", lastname: "" });
  });

  it("creates the person in the project and gives back a pickable option", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: { id: "42", name: "Marie", lastname: "Curie", accountPending: true } });

    const option = await createPersonAwaitingAccount("5", { name: " Marie ", lastname: "Curie " });

    expect(mockedApiFetch).toHaveBeenCalledWith("/api/v1/projects/5/persons", {
      method: "POST",
      body: { name: "Marie", lastname: "Curie" },
    });
    expect(option).toEqual({ id: "42", label: "Marie Curie", accountPending: true });
  });
});
