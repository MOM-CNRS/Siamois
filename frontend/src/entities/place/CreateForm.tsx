import {useMemo, useState} from "react";
import {useMutation} from "@tanstack/react-query";
import {InputText} from "primereact/inputtext";
import {CreateFormField, CreateFormShell} from "../../components/create/CreateFormShell";
import {CreateLinkField} from "../../components/create/CreateLinkField";
import {SelectOneConceptRenderer} from "../../fields/renderers";
import type {FieldResource} from "../../fields/types";
import type {CreateFormContext} from "../shared/types";
import {createPlace, isPlaceFieldPatchable, patchPlaceAnswers} from "./api";
import {referenceTargetOf} from "../../fields/optionSources";
import {useFilterCreation} from "../../components/create/useFilterCreation";
import {filterAnswers} from "../../panels/list/filterAnswers";
import {messageForError} from "../../api/errors";
import {t} from "../../i18n";

// The list toolbar's "Créer" overlay for places — name and type only (PlaceCreateRequest's
// required pair), like the other create overlays. Unlike them, places belong to the organization,
// not a project, so this is the one organization-wide list whose creation is allowed (JSF's
// SpatialUnitListPanel checks ORGANIZATION_MANAGE_PLACES; the POST enforces it).
//
// No endpoint serves SpatialUnit.DETAILS_FORM's field catalog outside a place's own detail
// (SpatialUnit has no ConfigurableTable entry, hence no types catalog), so the type field is
// described here, mirroring SpatialUnit.SPATIAL_UNIT_TYPE_FIELD — the concept picker only needs
// its id to query GET /organizations/{id}/concepts?fieldId=.
const PLACE_TYPE_FIELD: FieldResource = {
  id: "-201",
  resourceType: "fields",
  label: t("common.type"),
  answerType: "SELECT_ONE",
  isSystemField: true,
  valueBinding: "type",
};

interface ConceptPick {
  resourceId: string;
  resourceType: string;
  label?: string | null;
}

// The fields the form asks for itself, and those a place's PATCH cannot write: not read from the list's filters.
const skipFilterField = (field: FieldResource) => field.id === PLACE_TYPE_FIELD.id || field.valueBinding === "name" || !isPlaceFieldPatchable(field.id);

export function PlaceCreateForm({ organizationId, prefill, onCreated, onCancel }: CreateFormContext) {
  const [name, setName] = useState("");
  // The type the list is filtered on is picked already (still changeable).
  const [type, setType] = useState<ConceptPick | null>(() =>
    prefill?.typeId != null
      ? { resourceId: prefill.typeId, resourceType: referenceTargetOf(PLACE_TYPE_FIELD).resourceType, label: prefill.typeLabel ?? null }
      : null,
  );
  const [error, setError] = useState<string | null>(null);
  const finishFilterCreation = useFilterCreation(prefill);
  // The other fields the filters pin down are written once the place exists, form field or not.
  const pinned = useMemo(() => filterAnswers(prefill?.filters, prefill?.filterFields ?? [], skipFilterField), [prefill]);
  const labelOf = (id: string) => prefill?.filterFields?.find((f) => f.id === id)?.label ?? id;

  const mutation = useMutation({
    mutationFn: () =>
      createPlace({
        organizationId: organizationId as number,
        name: name.trim(),
        typeConceptId: type!.resourceId,
        parentPlaceId: prefill?.parent?.id,
        childPlaceId: prefill?.child?.id,
      }).then(async (created) => {
        await finishFilterCreation({ id: created.id, patch: patchPlaceAnswers, answers: pinned, labelOf, typeId: type!.resourceId });
        return created;
      }),
    onSuccess: (created) => onCreated(created.id),
    onError: (err: unknown) => {
      setError(messageForError(err, t("create.failed")));
    },
  });

  const canSubmit = organizationId != null && name.trim() !== "" && type != null && !mutation.isPending;

  return (
    <CreateFormShell
      entityType="place"
      title={t("create.newPlace")}
      canSubmit={canSubmit}
      pending={mutation.isPending}
      error={error}
      onSubmit={() => mutation.mutate()}
      onCancel={onCancel}
    >
      {prefill?.parent && <CreateLinkField label={t("create.containedIn")} entityType="place" value={prefill.parent} />}
      {prefill?.child && <CreateLinkField label={t("create.contains")} entityType="place" value={prefill.child} />}

      <CreateFormField label={t("common.name")} required>
        <InputText value={name} onChange={(e) => setName(e.target.value)} required />
      </CreateFormField>

      <CreateFormField label={t("common.type")} required>
        <SelectOneConceptRenderer
          field={PLACE_TYPE_FIELD}
          value={type}
          readOnly={false}
          required
          organizationId={organizationId}
          onChange={(v) => setType(v as ConceptPick | null)}
        />
        {prefill?.typeFromFilter && type != null && type.resourceId === prefill.typeId && (
          <span className="sia-create-form-hint">{t("create.typeFromFilter")}</span>
        )}
      </CreateFormField>

    </CreateFormShell>
  );
}
