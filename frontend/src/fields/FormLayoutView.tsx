import {useEffect, useMemo, useRef, useState} from "react";
import {OverlayPanel} from "primereact/overlaypanel";
import {usePersistedPaneState} from "../panels/pane/persistedPaneState";
import {useFieldMode} from "../panels/pane/fieldMode";
import {Button} from "primereact/button";
import {Panel} from "primereact/panel";
import {evaluateForm, type FieldState} from "../rules";
import {type FormLayoutCol, type FormLayoutPanel, panelLabel, toGridClass} from "./layout";
import {FieldEditCell} from "./FieldEditCell";
import {FieldLabel} from "./FieldLabel";
import {isTypeField} from "./typeField";
import {type AnswerInputBody, type FieldResource, resolveValueBinding} from "./types";
import {valueOfField} from "./values";
import {editContextOf} from "./editContext";
import {t, tn} from "../i18n";
import {VisibilityChooser} from "../components/table/VisibilityChooser";
import {useFieldConfigActions} from "./fieldConfigContext";
import {useNotify} from "../notify/NotifyProvider";
import {messageForError} from "../api/errors";

/**
 * The fiche's form, for every entity type: panels → rows → columns of FieldLabel + FieldEditCell,
 * with the layout's conditional rules applied (rules/evaluate.ts). The rules are evaluated once per
 * render of the whole form against the entity as served — each field saves itself and the fiche
 * refetches, so the states follow the saved values without any form state of their own.
 *
 * <p>Each entity's FicheTab keeps what is really its own: how it loads its form (effective form per
 * type, or bundled in the detail), how it saves (its PATCH, Project's flat aliases), and which
 * fields it doesn't show (`isFieldShown`).</p>
 */
export interface FormLayoutViewProps<TEntity extends { id?: string | number }> {
  entity: TEntity;
  entityType: string;
  fields: Record<string, FieldResource>;
  panels: FormLayoutPanel[];
  canEdit: boolean;
  organizationId?: number;
  onSave: (id: string | number, answers: Record<string, AnswerInputBody>, value?: unknown) => Promise<unknown>;
  onSaved: () => void;
  /** Extra per-entity filter on top of `hidden` columns; `stored` is the answer as served. */
  isFieldShown?: (field: FieldResource, stored: unknown) => boolean;
  /** « Ajouter une mesure » in every section (the record can hold fields of its own); `panelName` is the section's. */
  onAddMeasure?: (panelName: string, anchor: HTMLElement) => void;
  /** The fields added to this record alone, which can be taken off again with `onRemoveField`. */
  onTheFlyIds?: ReadonlySet<string>;
  onRemoveField?: (fieldId: string) => void;
}

// A section is told apart by its name (the form bundle's own code); position only when it has none.
const sectionKey = (name: string | undefined, index: number) => (name ? name : `#${index}`);

const isFoldedSections = (saved: unknown): boolean =>
  saved != null &&
  typeof saved === "object" &&
  !Array.isArray(saved) &&
  Object.values(saved).every((v) => typeof v === "boolean");

export function FormLayoutView<TEntity extends { id?: string | number }>({
  entity,
  entityType,
  fields,
  panels,
  canEdit,
  organizationId,
  onSave,
  onSaved,
  isFieldShown,
  onAddMeasure,
  onTheFlyIds,
  onRemoveField,
}: FormLayoutViewProps<TEntity>) {
  const states = useMemo(() => {
    const columns = panels.flatMap((p) => p.rows.flatMap((r) => r.columns));
    const typeConceptId = editContextOf(entity, entityType, organizationId).typeConceptId;
    return evaluateForm(columns, (id) => valueOfField(entity, fields, id), { typeConceptId });
  }, [panels, fields, entity, entityType, organizationId]);

  // Field mode: a column flagged not-fieldwork is left out, unless it is mandatory (the record could not be
  // completed otherwise). The rules above still see every column — a visible field may depend on a hidden one.
  const fieldMode = useFieldMode();
  const shownPanels = useMemo(() => (fieldMode ? withoutOfficeOnlyColumns(panels, states) : panels), [fieldMode, panels, states]);

  // Which sections are folded: remembered, so a fiche moving between panes (focus) keeps them, and kept for
  // the user, per type of fiche.
  // Keyed by the section's name, not its position: a form that gains, loses or reorders sections since
  // must not fold another one. A saved name the form no longer has is simply never read.
  const [folded, setFolded] = usePersistedPaneState<Record<string, boolean>>("foldedSections", {}, {
    isValid: isFoldedSections,
  });

  return (
    <>
      {shownPanels.map((panel, panelIndex) => (
        <Panel
          key={panelIndex}
          header={panelLabel(panel.name)}
          toggleable
          collapsed={folded[sectionKey(panel.name, panelIndex)] === true}
          onToggle={(e) => setFolded((prev) => ({ ...prev, [sectionKey(panel.name, panelIndex)]: e.value }))}
          className={`sia-form-panel ${panel.className ?? ""}`.trim()}
        >
          {panel.rows.map((row, rowIndex) => (
            <div key={rowIndex} className="project-fiche-tab-row sia-grid">
              {row.columns.map((col, colIndex) => (
                <FormLayoutField
                  key={colIndex}
                  col={col}
                  fields={fields}
                  state={col.fieldId != null ? states.get(String(col.fieldId)) : undefined}
                  entity={entity}
                  entityType={entityType}
                  canEdit={canEdit}
                  organizationId={organizationId}
                  isFieldShown={isFieldShown}
                  onSave={onSave}
                  onSaved={onSaved}
                  onRemove={
                    canEdit && onRemoveField && col.fieldId != null && onTheFlyIds?.has(String(col.fieldId))
                      ? () => onRemoveField(String(col.fieldId))
                      : undefined
                  }
                />
              ))}
            </div>
          ))}
          {panels[panelIndex].rows.length === 0 && <i>{t("field.noField")}</i>}
          {fieldMode && <HiddenFieldsLink panel={panels[panelIndex]} fields={fields} states={states} />}
          {canEdit && onAddMeasure && panel.canUserAddFields !== false && (
            <div className="sia-form-panel-actions">
              <Button
                type="button"
                text
                size="small"
                icon="pi pi-plus"
                label={t("onTheFly.add")}
                onClick={(e) => onAddMeasure(panel.name, e.currentTarget)}
              />
            </div>
          )}
        </Panel>
      ))}
    </>
  );
}

function FormLayoutField<TEntity extends { id?: string | number }>({
  col,
  fields,
  state,
  entity,
  entityType,
  canEdit,
  organizationId,
  isFieldShown,
  onSave,
  onSaved,
  onRemove,
}: {
  col: FormLayoutCol;
  fields: Record<string, FieldResource>;
  state?: FieldState;
  entity: TEntity;
  entityType: string;
  canEdit: boolean;
  organizationId?: number;
  isFieldShown?: (field: FieldResource, stored: unknown) => boolean;
  onSave: (id: string | number, answers: Record<string, AnswerInputBody>, value?: unknown) => Promise<unknown>;
  onSaved: () => void;
  onRemove?: () => void;
}) {
  // Hidden columns (the RU's project and identifier) are edited — or merely shown — outside this
  // grid, in the panel header.
  if (col.fieldId == null || col.hidden) return null;

  const fieldId = String(col.fieldId);
  const catalogField = fields[fieldId];
  if (!catalogField) return null;
  const field = withColumnUnits(catalogField, col.units);
  // The type is edited from the fiche's header, not as one of the form's fields.
  if (isTypeField(field)) return null;

  const stored = resolveValueBinding(field).readRaw(entity);
  if (isFieldShown && !isFieldShown(field, stored)) return null;

  const required = state?.required ?? col.isRequired;
  return (
    <div
      className={`project-fiche-tab-col ${toGridClass(col.width)}${state?.enabled === false ? " sia-field--disabled" : ""}`}
      data-field-id={fieldId}
    >
      <div className="field-value-group">
        <FieldLabel field={field} required={required} onRemove={onRemove} />
        <FieldEditCell
          entityType={entityType}
          key={JSON.stringify(stored ?? null)}
          field={field}
          row={entity}
          stored={stored}
          readOnly={!canEdit || col.isReadOnly}
          required={required}
          fieldState={state}
          fieldLabelOf={(id) => fields[id]?.label ?? id}
          organizationId={organizationId}
          onSave={onSave}
          onSaved={onSaved}
        />
      </div>
    </div>
  );
}

/**
 * A measurement field as this form configuration offers it: the column's units, when it sets some,
 * replace the units the field's own definition carries (the default one and the list to pick from).
 */
export function withColumnUnits(field: FieldResource, units: FormLayoutCol["units"]): FieldResource {
  if (!units || units.symbols.length === 0 || field.answerType !== "MEASUREMENT") return field;
  return {
    ...field,
    constraints: { ...field.constraints, unit: units.default, units: units.symbols.length > 1 ? units.symbols : null },
  };
}

/**
 * The panels as the field mode shows them: columns flagged `fieldwork: false` removed (unless mandatory,
 * as the rules state it). Every section stays, even emptied: its "N hidden fields" link is how they are reached.
 */
export function withoutOfficeOnlyColumns(panels: FormLayoutPanel[], states: Map<string, FieldState>): FormLayoutPanel[] {
  const keep = (col: FormLayoutCol) =>
    col.fieldwork !== false || col.fieldId == null || (states.get(String(col.fieldId))?.required ?? col.isRequired);
  return panels.map((panel) => ({
    ...panel,
    rows: panel.rows.map((row) => ({ ...row, columns: row.columns.filter(keep) })).filter((row) => row.columns.length > 0),
  }));
}

interface SectionField {
  id: string;
  field: FieldResource;
  required: boolean;
  /** As the form configuration stores it. */
  fieldwork: boolean;
}

/** The fields a section holds, as the field mode may show or put away: not the hidden columns, nor the type. */
function sectionFields(panel: FormLayoutPanel, fields: Record<string, FieldResource>, states: Map<string, FieldState>): SectionField[] {
  return panel.rows.flatMap((row) =>
    row.columns.flatMap((col) => {
      if (col.fieldId == null || col.hidden) return [];
      const id = String(col.fieldId);
      const field = fields[id];
      if (!field || isTypeField(field)) return [];
      return [{ id, field, required: states.get(id)?.required ?? col.isRequired, fieldwork: col.fieldwork !== false }];
    }),
  );
}

/**
 * "N hidden fields", at the end of a section in field mode: opens the section's fields, shown and hidden, each
 * with a switch (as the table's column chooser has). The switches write the form configuration, so they are
 * the project configurers'; for the others the list is only to be read.
 */
function HiddenFieldsLink({
  panel,
  fields,
  states,
}: Readonly<{
  panel: FormLayoutPanel;
  fields: Record<string, FieldResource>;
  states: Map<string, FieldState>;
}>) {
  const actions = useFieldConfigActions();
  const notify = useNotify();
  const overlay = useRef<OverlayPanel>(null);
  const entries = useMemo(() => sectionFields(panel, fields, states), [panel, fields, states]);
  // What was just switched, until the form is served again with it: the switch answers at once.
  const [pending, setPending] = useState<Record<string, boolean>>({});
  const signature = entries.map((e) => `${e.id}:${e.fieldwork}`).join(",");
  useEffect(() => setPending({}), [signature]);

  const isShown = (e: SectionField) => e.required || (pending[e.id] ?? e.fieldwork);
  const hiddenCount = entries.filter((e) => !e.required && !e.fieldwork).length;
  if (hiddenCount === 0) return null;

  const optional = entries.filter((e) => !e.required);
  const locked = entries.filter((e) => e.required).map((e) => ({ id: e.id, label: e.field.label }));
  const shownIds = optional.filter(isShown).map((e) => e.id);
  const setFieldwork = actions?.setFieldwork;

  function change(next: string[]) {
    if (!setFieldwork) return;
    for (const e of optional) {
      const wanted = next.includes(e.id);
      if (wanted === isShown(e)) continue;
      setPending((prev) => ({ ...prev, [e.id]: wanted }));
      setFieldwork(e.field, wanted).catch((err: unknown) => {
        setPending((prev) => {
          const { [e.id]: _undone, ...rest } = prev;
          return rest;
        });
        notify.error(messageForError(err, t("fieldMode.showFailed")));
      });
    }
  }

  return (
    <div className="sia-hidden-fields">
      <Button
        type="button"
        text
        size="small"
        icon="bi bi-eye-slash"
        label={tn("fieldMode.hidden", hiddenCount)}
        onClick={(e) => overlay.current?.toggle(e)}
        aria-haspopup="dialog"
      />
      <OverlayPanel ref={overlay} className="entity-list-panel-settings-overlay" appendTo={document.body}>
        <VisibilityChooser
          className="sia-hidden-fields-chooser"
          items={optional.map((e) => ({ id: e.id, label: e.field.label }))}
          locked={locked}
          visible={shownIds}
          onChange={change}
          visibleTitle={t("fieldMode.shownTitle")}
          hiddenTitle={t("fieldMode.hiddenTitle")}
          reorderable={false}
          disabled={!setFieldwork}
          searchable
        />
        {!setFieldwork && <p className="visibility-chooser-empty">{t("fieldMode.readOnlyHint")}</p>}
      </OverlayPanel>
    </div>
  );
}
