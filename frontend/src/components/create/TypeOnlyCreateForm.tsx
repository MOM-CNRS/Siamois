import {type ReactNode, useEffect, useMemo, useRef, useState} from "react";
import {useMutation, useQuery} from "@tanstack/react-query";
import {queryKeys} from "../../api/queryKeys";
import {getEffectiveForm} from "../../entities/shared/typeCatalog";
import type {CreatableKind, CreateFormContext} from "../../entities/shared/types";
import {SelectOneConceptRenderer} from "../../fields/renderers";
import {referenceTargetOf} from "../../fields/optionSources";
import {useDeclaredTypesState} from "../../entities/shared/useDeclaredTypes";
import {NoTypeHint} from "./NoTypeHint";
import type {FieldResource} from "../../fields/types";
import {CreateFormField, CreateFormShell} from "./CreateFormShell";
import {useCreateProject} from "./useCreateProject";
import {useSuggestedIdentifier} from "./useSuggestedIdentifier";
import {readLastSubmitted, writeLastSubmitted} from "./lastSubmitted";
import {useCreateFields} from "./useCreateFields";
import {applyFilterAnswers} from "./applyFilterAnswers";
import {statusFilterHidesNewEntity} from "../../panels/list/filterAnswers";
import type {AnswerInputBody} from "../../fields/types";
import {messageForError} from "../../api/errors";
import {t} from "../../i18n";
import {useNotify, useToastOnChange} from "../../notify/NotifyProvider";

interface ConceptPick {
  resourceId: string;
  resourceType: string;
  label?: string | null;
}

const NO_BINDINGS: readonly string[] = [];

export interface TypeOnlyCreateFormProps extends CreateFormContext {
  entityType: CreatableKind;
  title: string;
  // The project catalog whose untyped form carries the type field (valueBinding "type").
  typesSegment: string;
  // `identifier` is set only when the user replaced the suggested one: otherwise the server generates it.
  create: (body: { projectId: string; typeId: string; identifier?: string; answers?: Record<string, AnswerInputBody> }) => Promise<{ id: string | number }>;
  // Optional fields offered under the identifier, by valueBinding, pre-filled with the last submission.
  extraFieldBindings?: readonly string[];
  // Those of the extra fields that are dates starting at now rather than at the last submission.
  nowFieldBindings?: readonly string[];
  // How the entity takes answers once created: what the list's filters pin down is patched in right after the creation.
  patchAnswers?: (id: string | number, answers: Record<string, AnswerInputBody>) => Promise<unknown>;
  // Read-only lines under the type: what the creation is linked to (a prefilled parent…).
  children?: ReactNode;
  // The recording unit the new one is created under: the suggested identifier renders its tokens.
  parentRecordingUnitId?: string | number | null;
}

/**
 * The creation overlay of an entity created in a project with nothing but its type (phase,
 * container, study, document, recording unit): the server generates the identifier — shown as a
 * modifiable suggestion — and every other field is edited afterwards on the fiche the overlay opens.
 * The project is the list's own, or picked first in the form on an organization-wide list.
 */
export function TypeOnlyCreateForm({
  entityType,
  title,
  typesSegment,
  create,
  children,
  extraFieldBindings,
  nowFieldBindings,
  parentRecordingUnitId,
  patchAnswers,
  organizationId,
  scope,
  prefill,
  onCreated,
  onCancel,
}: TypeOnlyCreateFormProps) {
  const { projectId, picker: projectPicker, remember: rememberProject } = useCreateProject({ scope, organizationId, kind: entityType });
  const [type, setType] = useState<ConceptPick | null>(null);
  // Types are per project: a pick from the previous project's catalog no longer applies.
  useEffect(() => {
    setType(null);
  }, [projectId]);
  const [error, setError] = useState<string | null>(null);
  const notify = useNotify();
  const [lastType] = useState(() => readLastSubmitted<string>(`${entityType}.type`) ?? undefined);
  const identifier = useSuggestedIdentifier(entityType, projectId, type?.resourceId, parentRecordingUnitId);

  const formQuery = useQuery({
    queryKey: queryKeys.effectiveForm(typesSegment, projectId, null),
    queryFn: () => getEffectiveForm(typesSegment, projectId as string, null),
    enabled: projectId != null,
  });
  const typeField = useMemo<FieldResource | undefined>(
    () => Object.values(formQuery.data?.fields ?? {}).find((f) => f.valueBinding === "type"),
    [formQuery.data],
  );

  const { options: declaredTypes, loaded: typesLoaded } = useDeclaredTypesState(typesSegment, projectId);

  // Created from a list tab filtered on one type: that type is picked already (still changeable).
  // else the type of the last creation of this kind (if the project declares it).
  const prefilledType = prefill?.typeId ?? lastType;
  const appliedPrefill = useRef<string | null>(null);
  useEffect(() => {
    appliedPrefill.current = null;
  }, [projectId]);
  useEffect(() => {
    if (prefilledType == null || appliedPrefill.current === prefilledType || !typeField || !typesLoaded) return;
    const option = declaredTypes.find((o) => o.id === prefilledType);
    appliedPrefill.current = prefilledType;
    if (option) setType({ resourceId: option.id, resourceType: referenceTargetOf(typeField).resourceType, label: option.label });
  }, [prefilledType, typeField, typesLoaded, declaredTypes]);

  const extra = useCreateFields({
    kind: entityType,
    segment: typesSegment,
    bindings: extraFieldBindings ?? NO_BINDINGS,
    nowBindings: nowFieldBindings,
    projectId,
    typeId: type?.resourceId,
    organizationId,
    filters: prefill?.filters,
  });

  const mutation = useMutation({
    mutationFn: () =>
      create({
        projectId: projectId as string,
        typeId: type!.resourceId,
        ...identifier.chosen,
        ...(Object.keys(extra.answers).length > 0 ? { answers: extra.answers } : {}),
      }).then(async (created) => {
        // What the filters pin is written after the creation, never with it: a value the form's rules refuse
        // must not stop the entity from being created. The refused ones are named, the rest is kept.
        if (patchAnswers) {
          const refused = [...extra.ruleRefused, ...(await applyFilterAnswers(patchAnswers, created.id, extra.filterAnswers))];
          if (refused.length > 0) notify.warn(t("create.filterAnswersIgnored", { fields: refused.map(extra.labelOf).join(", ") }));
        }
        return created;
      }),
    onSuccess: (created) => {
      extra.remember();
      rememberProject();
      writeLastSubmitted(`${entityType}.type`, type!.resourceId);
      // Created with another type than the one the list is filtered on: it will not show in that list.
      const otherType = prefill?.typeFromFilter && prefill.typeId !== type!.resourceId;
      if (otherType || statusFilterHidesNewEntity(prefill?.filters)) notify.info(t("create.outsideFilter"));
      onCreated(created.id);
    },
    onError: (err: unknown) => setError(messageForError(err, t("create.failed"))),
  });

  const canSubmit = projectId != null && type != null && !mutation.isPending;

  useToastOnChange(projectId == null && !projectPicker ? t("create.unknownProject") : null, "warn");
  return (
    <CreateFormShell
      entityType={entityType}
      title={title}
      canSubmit={canSubmit}
      pending={mutation.isPending}
      error={error}
      onSubmit={() => mutation.mutate()}
      onCancel={onCancel}
    >
      {projectPicker}

      <CreateFormField label={t("common.type")} required>
        {projectId != null && typesLoaded && declaredTypes.length === 0 ? (
          <NoTypeHint kind={entityType} projectId={projectId} />
        ) : typeField ? (
          <>
          <SelectOneConceptRenderer
            field={typeField}
            value={type}
            readOnly={false}
            required
            organizationId={organizationId}
            declaredOptions={declaredTypes}
            onChange={(v) => setType(v as ConceptPick | null)}
          />
          {prefill?.typeFromFilter && type != null && type.resourceId === prefill.typeId && (
            <span className="sia-create-form-hint">{t("create.typeFromFilter")}</span>
          )}
          </>
        ) : (
          <span className="sia-create-form-hint">{projectId == null ? t("create.chooseProjectFirst") : t("common.loading")}</span>
        )}
      </CreateFormField>

      {identifier.field}

      {extra.fields}

      {children}
    </CreateFormShell>
  );
}
