import {apiFetch} from "../api/client";
import type {OptionsContext, PlaceContext} from "../rules";
import type {FieldResource} from "./types";
import type {EntityKey} from "../entities/keys";

/**
 * Where a filter widget's option list comes from, for {@code answerType}s that reference another
 * resource (concepts, spatial units). Deliberately narrower than {@code fields/renderers.tsx}'s
 * edit-mode widgets (phase 4): a filter only ever needs an id + a label to build an "in" query
 * param, never the full write path.
 */
export interface FilterOption {
  id: string;
  label: string;
  // Extra info a concept suggestion shows (the JSF concept item): absent for every other source.
  concept?: ConceptItemInfo;
  // A place suggestion (GET /places/suggestions): what the picker shows, and — for one from an
  // external source — what creating the place needs.
  place?: PlaceItemInfo;
  // A person created from their name only, who still awaits the creation of their account.
  accountPending?: boolean;
}

/** The options of a search, and the sources searched without a filter (the field their parameter reads is empty). */
export type OptionList = FilterOption[] & { unnarrowedSources?: string[] };

export interface PlaceItemInfo {
  source: string;
  code?: string;
  category?: string;
  /** Only for a suggestion that is not a place of the organization yet. */
  external?: { name: string; code?: string; address?: PlaceAddress };
}

export interface PlaceAddress {
  label?: string | null;
  street?: string | null;
  postcode?: string | null;
  city?: string | null;
  lon?: number | null;
  lat?: number | null;
}

export interface ConceptItemInfo {
  thesaurusUrl?: string;
  /** The preferred label, only when `label` is an alternative one. */
  prefLabel?: string;
  /** All the alternative labels of the concept, shown under the preferred one. */
  altLabels?: string[];
  definition?: string;
  parents?: string;
}

interface ConceptsResponseBody {
  data: ConceptResponseItem[];
}

/** What the API says of a concept beyond its id and label: what a concept suggestion shows. */
export interface ConceptDescriptionBody {
  definition?: string | null;
  thesaurusUrl?: string | null;
  prefLabel?: string | null;
  altLabels?: string[] | null;
  parents?: string | null;
}

interface ConceptResponseItem extends ConceptDescriptionBody {
  id: string;
  resolvedLabel?: string | null;
  externalUrl?: string | null;
}

/** The extra info a concept suggestion shows, from what the API says of the concept; undefined when it says nothing more. */
export function toConceptItemInfo(c: ConceptDescriptionBody): ConceptItemInfo | undefined {
  const concept: ConceptItemInfo = {
    thesaurusUrl: c.thesaurusUrl ?? undefined,
    prefLabel: c.prefLabel ?? undefined,
    altLabels: c.altLabels && c.altLabels.length > 0 ? c.altLabels : undefined,
    definition: c.definition ?? undefined,
    parents: c.parents ?? undefined,
  };
  return Object.values(concept).some(Boolean) ? concept : undefined;
}

function toConceptOption(c: ConceptResponseItem): FilterOption {
  const option: FilterOption = { id: c.id, label: c.resolvedLabel ?? c.externalUrl ?? c.id };
  const concept = toConceptItemInfo(c);
  if (concept) option.concept = concept;
  return option;
}

interface PlaceAutocompleteResponseBody {
  data: { id: string; name: string; code?: string | null }[];
}

/**
 * GET /api/v1/places/autocomplete — mainLocation's option source. An empty query is the first page
 * of the organization's places by name: what a picker shows as soon as it opens.
 */
export async function fetchPlaceOptions(organizationId: number, q?: string): Promise<FilterOption[]> {
  const query = new URLSearchParams({ organizationId: String(organizationId) });
  if (q) query.set("q", q);
  const body = await apiFetch<PlaceAutocompleteResponseBody>(`/api/v1/places/autocomplete?${query.toString()}`);
  return body.data.map((p) => ({ id: String(p.id), label: p.name }));
}

interface PlaceSuggestionsResponseBody {
  unnarrowedSources?: string[];
  data: {
    id: string | null;
    name: string;
    code?: string | null;
    source: string;
    concept?: { resolvedLabel?: string | null } | null;
    address?: PlaceAddress | null;
  }[];
}

const EXTERNAL_ID_PREFIX = "external:";

/** What the server needs to know which sources a place field has and what feeds them. */
export interface PlaceSuggestionScope {
  /** The place field: the server reads its sources from its configuration, the client never names them. */
  fieldId: string;
  projectId?: string;
  typeId?: string;
  /** The place picked in each field a source parameter reads (null while empty). */
  deps: Record<string, string | null>;
}

/**
 * GET /api/v1/places/suggestions — a place field configured with external sources: the organization's
 * places first, then the sources' suggestions, each narrowed by the places picked in the fields its
 * parameters read (`dep.<fieldId>=<placeId>`). A suggestion that is not a place yet gets a synthetic
 * id and is created when picked (createPlaceFromSuggestion).
 */
export async function fetchPlaceSuggestions(organizationId: number, scope: PlaceSuggestionScope, q?: string): Promise<OptionList> {
  const query = new URLSearchParams({ organizationId: String(organizationId), fieldId: scope.fieldId });
  if (scope.projectId) query.set("projectId", scope.projectId);
  if (scope.typeId) query.set("typeId", scope.typeId);
  for (const [fromField, placeId] of Object.entries(scope.deps)) {
    if (placeId != null) query.set(`dep.${fromField}`, placeId);
  }
  if (q) query.set("q", q);
  const body = await apiFetch<PlaceSuggestionsResponseBody>(`/api/v1/places/suggestions?${query.toString()}`);
  const options: OptionList = body.data.map((p) => {
    const place: PlaceItemInfo = {
      source: p.source,
      code: p.code ?? undefined,
      category: p.concept?.resolvedLabel ?? undefined,
    };
    if (p.id != null) return { id: String(p.id), label: p.name, place };
    place.external = { name: p.name, code: p.code ?? undefined, address: p.address ?? undefined };
    return { id: `${EXTERNAL_ID_PREFIX}${p.source}:${p.code ?? p.name}`, label: p.name, place };
  });
  options.unnarrowedSources = body.unnarrowedSources ?? [];
  return options;
}

/**
 * POST /api/v1/places/from-suggestion — the place an external suggestion stands for, created once
 * per organization (the server answers the existing one when there is one). `projectId` is the project
 * being edited: its write right is what allows the creation.
 */
export async function createPlaceFromSuggestion(
  organizationId: number,
  option: FilterOption,
  projectId?: string,
): Promise<FilterOption> {
  const place = option.place;
  if (!place?.external) return option;
  const body = await apiFetch<{ data: { id: string; name: string } }>("/api/v1/places/from-suggestion", {
    method: "POST",
    body: {
      organizationId,
      projectId,
      source: place.source,
      name: place.external.name,
      code: place.external.code,
      address: place.external.address,
    },
  });
  return { id: String(body.data.id), label: body.data.name };
}

/** Whether an option is a suggestion still to be turned into a place. */
export function isExternalSuggestion(option: FilterOption): boolean {
  return option.place?.external != null;
}

/**
 * What a reference field points at: the {@code resourceType} its ResourceRefs carry (the same one
 * FieldAnswerWireService emits server side, so a picked value and a loaded one compare equal), and
 * the registry key of the entity type a « Nouveau » in its picker creates — absent for targets
 * that are not created from a field (concepts, persons, projects: decision of 2026-09-24, "tout
 * sauf le projet").
 */
export interface ReferenceTarget {
  resourceType: string;
  // The registry entity type a picked value is — what its chip opens. Absent for targets with no
  // fiche of their own (concepts, persons).
  entityType?: EntityKey;
  createEntityType?: EntityKey;
}

const REFERENCE_TARGETS: [test: (answerType: string) => boolean, target: ReferenceTarget][] = [
  [(t) => t.includes("SPATIAL_UNIT"), { resourceType: "places", entityType: "place", createEntityType: "place" }],
  [(t) => t.endsWith("_PERSON"), { resourceType: "persons" }],
  [(t) => t.endsWith("_ACTION_UNIT"), { resourceType: "projects", entityType: "project" }],
  [(t) => t.endsWith("_RECORDING_UNIT"), { resourceType: "recording-units", entityType: "recordingUnit", createEntityType: "recordingUnit" }],
  [(t) => t.endsWith("_SPECIMEN"), { resourceType: "finds", entityType: "find", createEntityType: "find" }],
  [(t) => t.endsWith("_CONTAINER"), { resourceType: "containers", entityType: "container", createEntityType: "container" }],
  [(t) => t.endsWith("_PHASE"), { resourceType: "phases", entityType: "phase", createEntityType: "phase" }],
  // A document is picked, never created from a field (it needs its file).
  [(t) => t.endsWith("_DOCUMENT"), { resourceType: "documents", entityType: "document" }],
];

export function referenceTargetOf(field: FieldResource): ReferenceTarget {
  const kind = field.relation?.targetTypes?.[0];
  if (field.answerType === "RELATION" && kind) {
    const target = REFERENCE_TARGETS.map(([, t]) => t).find((t) => t.resourceType === kind);
    if (target) return target;
  }
  return REFERENCE_TARGETS.find(([test]) => test(field.answerType))?.[1] ?? { resourceType: "concepts" };
}

/**
 * The values of a vocabulary field — SELECT_ONE / SELECT_MULTIPLE, whatever its list comes from (a field
 * code, a branch, a collection): resolved server side by field id
 * (OrganizationProjectsControllerApi#getConcepts' fieldId mode), scoped to the edited entity's
 * project when there is one.
 */
export async function fetchFieldConceptOptions(
  organizationId: number,
  fieldId: string,
  projectId?: string,
  q?: string,
  scope: OptionScope = {},
): Promise<FilterOption[]> {
  const query = new URLSearchParams({ fieldId });
  if (projectId) query.set("projectId", projectId);
  if (q) query.set("q", q);
  // The edited entity's type narrows the field's own restriction (a type-specific configuration).
  if (scope.valueConceptId) query.set("valueConceptId", scope.valueConceptId);
  const related = relatedConceptOf(scope.optionsContext);
  if (related) query.set("relatedToConceptId", related);
  // A list that follows the record's type: the server reads the relation from the type it was just given.
  if (scope.optionsContext?.kind === "RELATED_TO_TYPE" && scope.valueConceptId) query.set("relatedToType", "true");
  const body = await apiFetch<ConceptsResponseBody>(
    `/api/v1/organizations/${organizationId}/concepts?${query.toString()}`,
  );
  return body.data.map(toConceptOption);
}

interface PersonBody {
  id: string;
  username?: string | null;
  name?: string | null;
  lastname?: string | null;
  accountPending?: boolean;
}

interface UsersResponseBody {
  data: PersonBody[];
}

function toPersonOption(p: PersonBody): FilterOption {
  const fullName = [p.name, p.lastname].filter(Boolean).join(" ");
  const option: FilterOption = { id: String(p.id), label: fullName || p.username || String(p.id) };
  return p.accountPending ? { ...option, accountPending: true } : option;
}

/** GET /api/v1/users — the organization's members (UsersControllerApi), searched by name/e-mail. */
async function fetchPersonOptions(organizationId: number, q?: string): Promise<FilterOption[]> {
  const query = new URLSearchParams({ organizationId: String(organizationId), limit: String(PICKER_PAGE) });
  if (q) query.set("search", q);
  const body = await apiFetch<UsersResponseBody>(`/api/v1/users?${query.toString()}`);
  return body.data.map(toPersonOption);
}

/** A person's first and last name, as typed in the « Nouvelle personne » form. */
export interface PersonNameInput {
  name: string;
  lastname: string;
}

/**
 * Splits what was typed in a person picker into a first and a last name, to prefill the
 * « Nouvelle personne » form: the first word is the first name, the rest the last name; a single
 * word is taken as the last name.
 */
export function personNameFromQuery(query: string | undefined): PersonNameInput {
  const words = (query ?? "").trim().split(/\s+/).filter(Boolean);
  if (words.length < 2) return { name: "", lastname: words[0] ?? "" };
  return { name: words[0], lastname: words.slice(1).join(" ") };
}

/**
 * POST /api/v1/projects/{id}/persons — creates someone without an account from their name only
 * (or gives back the person of that name already awaiting theirs in the organization), member of
 * the project, ready to be picked.
 */
export async function createPersonAwaitingAccount(projectId: string, person: PersonNameInput): Promise<FilterOption> {
  const body = await apiFetch<{ data: PersonBody }>(`/api/v1/projects/${encodeURIComponent(projectId)}/persons`, {
    method: "POST",
    body: { name: person.name.trim(), lastname: person.lastname.trim() },
  });
  return toPersonOption(body.data);
}

interface EntityRowsResponseBody {
  data: {
    id: string | number;
    fullIdentifier?: string | null;
    identifier?: string | null;
    title?: string | null;
    name?: string | null;
  }[];
}

// One page is all a picker shows: past that the user narrows by typing.
const PICKER_PAGE = 20;

/** The label an entity row is known by — the same one its own list's identifier column shows. */
export function entityRowLabel(row: EntityRowsResponseBody["data"][number]): string {
  return row.fullIdentifier ?? row.title ?? row.name ?? row.identifier ?? String(row.id);
}

/**
 * A page of entity rows as picker options: the project's own sub-collection when the edited entity
 * has a project (the server refuses a reference to another project's entity anyway —
 * FieldAnswerPatchService#inProject), the organization-wide list otherwise.
 */
async function fetchEntityOptions(
  segments: { projectPath: string; orgPath: string },
  organizationId: number,
  projectId: string | undefined,
  q?: string,
  context?: OptionsContext,
): Promise<FilterOption[]> {
  const query = new URLSearchParams({ offset: "0", limit: String(PICKER_PAGE) });
  if (q) {
    query.set("search", q);
    // A picker matches the start of the identifier (the list's own search box matches anywhere in
    // it); the exact match comes first either way (SearchMode, ExactMatchFirst server side).
    query.set("searchMode", "prefix");
  }
  // Rule options REF_MATCH: only the candidates whose own field holds the parent's value — the
  // list's own reference filter (f.<fieldId>=<id>, FieldQueryService). An empty parent restricts
  // nothing (the server checks the same way).
  if (context?.kind === "REF_MATCH" && context.value != null) {
    query.set(`f.${context.candidateFieldId}`, context.value);
  }
  let path: string;
  if (projectId) {
    path = `/api/v1/projects/${projectId}/${segments.projectPath}`;
  } else {
    query.set("organizationId", String(organizationId));
    path = `/api/v1/${segments.orgPath}`;
  }
  const body = await apiFetch<EntityRowsResponseBody>(`${path}?${query.toString()}`);
  return body.data.map((row) => ({ id: String(row.id), label: entityRowLabel(row) }));
}

const ENTITY_SEGMENTS: Record<string, { projectPath: string; orgPath: string }> = {
  "recording-units": { projectPath: "recording-units", orgPath: "recording-units" },
  finds: { projectPath: "finds", orgPath: "finds" },
  phases: { projectPath: "phases", orgPath: "phases" },
  containers: { projectPath: "containers", orgPath: "containers" },
  documents: { projectPath: "documents", orgPath: "documents" },
};

/**
 * What narrows a field's options beyond the field itself, when it is edited on an entity: the
 * entity's type (a type-specific vocabulary restriction) and the form's rules (a list depending on
 * another field's answer — rules/evaluate.ts's optionsContext).
 */
export interface OptionScope {
  valueConceptId?: string;
  optionsContext?: OptionsContext;
  /** A place field with sources: the places picked in the fields they read. */
  placeContext?: PlaceContext;
}

function relatedConceptOf(context: OptionsContext | undefined): string | undefined {
  return context?.kind === "RELATED_CONCEPTS" && context.relatedTo != null ? context.relatedTo : undefined;
}

/** A dependent list whose parent field is still empty offers nothing until the parent is answered. */
function waitsForParent(context: OptionsContext | undefined): boolean {
  if (context?.kind === "RELATED_CONCEPTS") return context.relatedTo == null;
  return false;
}

const NOTHING = async (): Promise<FilterOption[]> => [];

/**
 * The async option loader for a reference field, or null when it has none (scalars, and the
 * reference kinds that stay read-only: action codes, addresses). {@code projectId} scopes the
 * project-bound kinds; a filter (organization-wide list, no project) leaves it out.
 */
export function optionSourceFor(
  field: FieldResource,
  organizationId: number,
  projectId?: string,
  scope: OptionScope = {},
): ((q?: string) => Promise<FilterOption[]>) | null {
  if (waitsForParent(scope.optionsContext)) return NOTHING;
  switch (field.answerType) {
    case "SELECT_ONE":
    case "SELECT_MULTIPLE":
      return (q) => fetchFieldConceptOptions(organizationId, field.id, projectId, q, scope);
    case "SELECT_ONE_SPATIAL_UNIT":
    case "SELECT_MULTIPLE_SPATIAL_UNIT_TREE":
    case "SELECT_MULTIPLE_SPATIAL_UNIT":
      return scope.placeContext
        ? (q) =>
            fetchPlaceSuggestions(
              organizationId,
              { fieldId: field.id, projectId, typeId: scope.valueConceptId, deps: scope.placeContext!.deps },
              q,
            )
        : (q) => fetchPlaceOptions(organizationId, q);
    case "SELECT_ONE_PERSON":
    case "SELECT_MULTIPLE_PERSON":
      return (q) => fetchPersonOptions(organizationId, q);
    case "SELECT_ONE_ACTION_UNIT":
      return (q) => fetchEntityOptions({ projectPath: "", orgPath: "projects" }, organizationId, undefined, q);
    case "SELECT_ONE_RECORDING_UNIT":
    case "SELECT_ONE_DOCUMENT":
    case "RELATION": {
      // A configurable relation lists what its rules accept: its own editor, not an option list.
      if (field.answerType === "RELATION" && (field.relation == null || field.relation.configurable)) return null;
      const segments = ENTITY_SEGMENTS[referenceTargetOf(field).resourceType];
      return (q) => fetchEntityOptions(segments, organizationId, projectId, q, scope.optionsContext);
    }
    default:
      return null;
  }
}


/**
 * Which {@code f.<key>} filter widget an answerType needs, mirroring
 * {@code ProjectListFilter}'s {@code Kind} whitelist. {@code null} means the column has no filter
 * (most of the catalog — only the default-visible columns are whitelisted server-side; sending
 * {@code f.<key>} for anything else is a 400, so the UI never offers one for those).
 */
// `presence`: a column only filtered on having a value or not (a geometry) — it has no value widget.
export type FilterKind = "contains" | "concept-one" | "concept-many" | "spatial-one" | "range" | "date-range" | "boolean" | "in" | "presence";

/**
 * The filter widget for a catalog column, from what the server says the column accepts
 * ({@link FieldResource.query}) — keyed {@code f.<fieldId>}, for a system field and an additional
 * one alike. Null when the column has no filter.
 */
export function filterKindForField(field: FieldResource): FilterKind | null {
  switch (field.query?.filterOp) {
    case "contains":
      return "contains";
    case "range":
      return "range";
    case "date-range":
      return "date-range";
    case "equals":
      return "boolean";
    case "in":
      return "in";
    case "presence":
      return "presence";
    default:
      return null;
  }
}
