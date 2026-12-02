import {useEffect, useMemo, useRef, useState} from "react";
import {useMutation, useQuery} from "@tanstack/react-query";
import {Dropdown} from "primereact/dropdown";
import {InputText} from "primereact/inputtext";
import {CreateFormField, CreateFormShell} from "../../components/create/CreateFormShell";
import {CreateLinkField} from "../../components/create/CreateLinkField";
import {SelectManyRefRenderer, SelectOneConceptRenderer, SelectOneSpatialUnitRenderer} from "../../fields/renderers";
import type {FieldResource} from "../../fields/types";
import {placeContextOf as placeContextFrom} from "../../rules";
import type {CreateFormContext} from "../shared/types";
import {createProject, getNextProjectIdentifier, listProjectTemplates, patchProject} from "./api";
import {referenceTargetOf} from "../../fields/optionSources";
import {useFilterCreation} from "../../components/create/useFilterCreation";
import {filterAnswers} from "../../panels/list/filterAnswers";
import {getProjectTypes} from "./projectTypes";
import {queryKeys} from "../../api/queryKeys";
import {messageForError} from "../../api/errors";
import {t} from "../../i18n";

// The list toolbar's "Créer" overlay (migration plan follow-up — see entities/shared/types.ts's own
// CreateFormContext doc for why this is an overlay, not a JSF-style modal dialog). Deliberately
// simpler than newUnitDialog.xhtml's own project form: name, identifier and type, plus the places
// (main location, spatial context) — no begin/end date. The dates are still editable right after
// creation, on the fiche this overlay navigates straight into, the same way every other field
// there is (click-to-edit) — this form's only job is to get a valid project INTO existence, not to
// front-load the whole fiche into a dialog the way JSF does. The place pickers suggest the places of
// the organization and, as the JSF ones did, the external sources the fields are configured with.
//
// The concept picker shape is {resourceId, resourceType, label} (fields/renderers.tsx's own
// ResourceRefLike) — not entities/project/types.ts's ResolvedConcept ({id, resolvedLabel}) — a
// value never resolved off the wire here, so this keeps the SHAPE ResourceRefRenderer's own
// onChange emits rather than round-tripping it through the other one just to satisfy a type this
// form never actually needs.
interface ConceptPick {
  resourceId: string;
  resourceType: string;
  label?: string | null;
}

// The fields the form asks for itself (or whose value does not go through `answers`): not read from the list's filters.
const FORM_BINDINGS = new Set(["name", "identifier", "fullIdentifier", "type", "mainLocation"]);
const skipFilterField = (field: FieldResource) =>
  FORM_BINDINGS.has(field.valueBinding ?? "") || field.answerType === "SELECT_MULTIPLE_SPATIAL_UNIT_TREE";

export function ProjectCreateForm({ organizationId, prefill, onCreated, onCancel }: CreateFormContext) {
  const [name, setName] = useState("");
  const [identifier, setIdentifier] = useState("");
  const [identifierEdited, setIdentifierEdited] = useState(false);
  const [templateId, setTemplateId] = useState("default");
  const [type, setType] = useState<ConceptPick | null>(null);
  const [mainLocation, setMainLocation] = useState<ConceptPick | null>(null);
  const [spatialContext, setSpatialContext] = useState<ConceptPick[]>([]);
  const [error, setError] = useState<string | null>(null);
  const finishFilterCreation = useFilterCreation(prefill);
  // The other fields the filters pin down are written once the project exists, form field or not.
  const pinned = useMemo(() => filterAnswers(prefill?.filters, prefill?.filterFields ?? [], skipFilterField), [prefill]);
  const labelOf = (id: string) => prefill?.filterFields?.find((f) => f.id === id)?.label ?? id;

  const templatesQuery = useQuery({
    queryKey: queryKeys.projectTemplates(organizationId),
    queryFn: () => listProjectTemplates(organizationId as number),
    enabled: organizationId != null,
  });
  const templateOptions = (templatesQuery.data ?? [{ id: "default", label: "", kind: "default" as const }]).map((tpl) => ({
    value: tpl.id,
    label: templateLabel(tpl),
  }));

  // The identifier the server would give the project: shown pre-filled, kept as is unless the user types
  // another one, in which case it is sent. A never-edited value is not sent, so the server allocates it.
  const nextIdentifierQuery = useQuery({
    queryKey: queryKeys.nextProjectIdentifier(organizationId),
    queryFn: () => getNextProjectIdentifier(organizationId as number),
    enabled: organizationId != null,
    staleTime: 0,
    gcTime: 0,
  });
  const nextIdentifier = nextIdentifierQuery.data ?? "";
  const shownIdentifier = identifierEdited ? identifier : nextIdentifier;

  const typesQuery = useQuery({
    queryKey: queryKeys.projectTypes(organizationId),
    queryFn: () => getProjectTypes(organizationId as number),
    enabled: organizationId != null,
  });

  // ActionUnitForm.ACTION_UNIT_TYPE_FIELD, located by its valueBinding like every other place
  // this app resolves the project type field (DetailHeader.tsx's own TypeChip) — never
  // hardcoded, so a renumbering of the system-field catalog doesn't silently break this.
  const typeField = useMemo<FieldResource | undefined>(
    () => Object.values(typesQuery.data?.fields ?? {}).find((f) => f.valueBinding === "type"),
    [typesQuery.data],
  );

  // The type the list is filtered on is picked as soon as the type field is known (still changeable).
  const appliedFilterType = useRef(false);
  useEffect(() => {
    if (appliedFilterType.current || prefill?.typeId == null || !typeField) return;
    appliedFilterType.current = true;
    setType({ resourceId: prefill.typeId, resourceType: referenceTargetOf(typeField).resourceType, label: prefill.typeLabel ?? null });
  }, [prefill, typeField]);

  // The two place fields, located like the type one (by binding / answerType, never by id).
  const mainLocationField = useMemo<FieldResource | undefined>(
    () => Object.values(typesQuery.data?.fields ?? {}).find((f) => f.valueBinding === "mainLocation"),
    [typesQuery.data],
  );
  const spatialContextField = useMemo<FieldResource | undefined>(
    () => Object.values(typesQuery.data?.fields ?? {}).find((f) => f.answerType === "SELECT_MULTIPLE_SPATIAL_UNIT_TREE"),
    [typesQuery.data],
  );
  const pickerContext = useMemo(() => ({ organizationId }), [organizationId]);
  // What each place picker suggests from, and the place picked in the field its sources depend on
  // (the addresses of the commune chosen above): the form's rules, evaluated against what is picked so far.
  const pickedByField: Record<string, unknown> = {};
  if (mainLocationField) pickedByField[mainLocationField.id] = mainLocation;
  if (spatialContextField) pickedByField[spatialContextField.id] = spatialContext;
  const fieldLabelOf = (id: string) => typesQuery.data?.fields[id]?.label ?? id;
  const placeContextForField = (field: FieldResource) => placeContextFrom(field.rules?.placeSources, (id) => pickedByField[id]);

  const mutation = useMutation({
    mutationFn: () =>
      createProject({
        organizationId: String(organizationId),
        name: name.trim(),
        identifier: identifierEdited && identifier.trim() !== "" ? identifier.trim() : undefined,
        templateId,
        typeId: type!.resourceId,
        mainLocationId: mainLocation?.resourceId,
        spatialContextSpatialUnitIds: spatialContextIds(prefill?.spatialContext?.id, spatialContext),
      }).then(async (created) => {
        await finishFilterCreation({
          id: created.id,
          patch: (id, answers) => patchProject(id, { answers }),
          answers: pinned,
          labelOf,
          typeId: type!.resourceId,
        });
        return created;
      }),
    onSuccess: (created) => onCreated(created.id),
    onError: (err: unknown) => {
      setError(messageForError(err, t("create.failed")));
    },
  });

  const canSubmit =
    organizationId != null &&
    name.trim() !== "" &&
    // an organization that can't number its projects still needs one typed
    (shownIdentifier.trim() !== "" || nextIdentifierQuery.isPending) &&
    type != null &&
    !mutation.isPending;

  return (
    <CreateFormShell
      entityType="project"
      title={t("create.newProject")}
      canSubmit={canSubmit}
      pending={mutation.isPending}
      error={error}
      onSubmit={() => mutation.mutate()}
      onCancel={onCancel}
    >
      {prefill?.spatialContext && <CreateLinkField label={t("common.place")} entityType="place" value={prefill.spatialContext} />}

      <CreateFormField label={t("common.name")} required>
        <InputText value={name} onChange={(e) => setName(e.target.value)} required />
      </CreateFormField>

      <CreateFormField label={t("common.identifier")}>
        <InputText
          value={shownIdentifier}
          placeholder={t("create.identifier.auto")}
          onChange={(e) => {
            setIdentifier(e.target.value);
            setIdentifierEdited(true);
          }}
        />
      </CreateFormField>

      {templateOptions.length > 1 && (
        <CreateFormField label={t("create.projectTemplate")}>
          <Dropdown
            value={templateId}
            options={templateOptions}
            onChange={(e) => setTemplateId(e.value as string)}
            filter={templateOptions.length > 8}
          />
        </CreateFormField>
      )}

      <CreateFormField label={t("common.type")} required>
        {typeField ? (
          <SelectOneConceptRenderer
            field={typeField}
            value={type}
            readOnly={false}
            required
            organizationId={organizationId}
            onChange={(v) => setType(v as ConceptPick | null)}
          />
        ) : (
          <span>{t("common.loading")}</span>
        )}
        {prefill?.typeFromFilter && type != null && type.resourceId === prefill.typeId && (
          <span className="sia-create-form-hint">{t("create.typeFromFilter")}</span>
        )}
      </CreateFormField>

      {mainLocationField && (
        <CreateFormField label={mainLocationField.label}>
          <SelectOneSpatialUnitRenderer
            field={mainLocationField}
            value={mainLocation}
            readOnly={false}
            required={false}
            organizationId={organizationId}
            context={pickerContext}
            placeContext={placeContextForField(mainLocationField)}
            fieldLabelOf={fieldLabelOf}
            onChange={(v) => setMainLocation(v as ConceptPick | null)}
          />
        </CreateFormField>
      )}

      {spatialContextField && (
        <CreateFormField label={spatialContextField.label}>
          <SelectManyRefRenderer
            field={spatialContextField}
            value={spatialContext}
            readOnly={false}
            required={false}
            organizationId={organizationId}
            context={pickerContext}
            placeContext={placeContextForField(spatialContextField)}
            fieldLabelOf={fieldLabelOf}
            onChange={(v) => setSpatialContext((v as ConceptPick[] | null) ?? [])}
          />
        </CreateFormField>
      )}
    </CreateFormShell>
  );
}

// The default and empty templates carry no name of their own: the client words them.
function templateLabel(template: { label: string; kind: "default" | "empty" | "project" }): string {
  if (template.kind === "default") return t("create.projectTemplate.default");
  if (template.kind === "empty") return t("create.projectTemplate.empty");
  return template.label;
}

// The places the project is attached to: the one it is created from (a place's "new project" action),
// then the picked ones, each once. Undefined when there is none, so the request stays as it was.
function spatialContextIds(fromPlace: string | number | undefined, picked: ConceptPick[]): string[] | undefined {
  const ids = new Set<string>();
  if (fromPlace != null) ids.add(String(fromPlace));
  for (const place of picked) ids.add(place.resourceId);
  return ids.size > 0 ? [...ids] : undefined;
}
