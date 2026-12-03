import {
    type KeyboardEvent as ReactKeyboardEvent,
    useCallback,
    useEffect,
    useLayoutEffect,
    useRef,
    useState
} from "react";
import {createPortal} from "react-dom";
import {KeptInViewportContext} from "../layout/viewportPlacement";
import {Button} from "primereact/button";
import {ZIndexUtils} from "primereact/utils";
import {commitsImmediately, sameValue, staysOpenAfterSave} from "../../fields/commit";
import {renderAnswerCell} from "../../fields/display";
import {editContextOf} from "../../fields/editContext";
import {isEmptyValue} from "../../fields/FieldLabel";
import {getFieldRenderer} from "../../fields/registry";
import {fetchAllValues} from "../../fields/multiValues";
import {isRelationField, stratigraphyPositionOf} from "../../fields/stratigraphy";
import {RelationFieldEditor} from "../relationLinks/RelationFieldEditor";
import {
    type AnswerInputBody,
    type FieldResource,
    isMultipleAnswerType,
    readMultiValue,
    resolveValueBinding,
    toAnswerInput,
} from "../../fields/types";
import {type Bound, type FieldState, numberOf} from "../../rules";
import {StratigraphyEditor} from "../relationLinks/StratigraphyEditor";
import {messageForError} from "../../api/errors";
import {t} from "../../i18n";
import {useIsMobile} from "../../viewport";
import {BottomSheet} from "../layout/BottomSheet";
import {useToastOnChange} from "../../notify/NotifyProvider";
import {useRestoreFocus} from "../../panels/pane/useRestoreFocus";

/**
 * One shared edit surface for every editable cell in the list — rendered ON TOP of the clicked
 * cell (same position, same width), showing the field's edit widget and nothing else: no label, no
 * Save/Cancel buttons. Saving happens when the value changes, Notion-style.
 *
 * <p>"On value change" is not "on every keystroke": a SELECT_ or DATETIME widget produces one
 * discrete value per interaction, so it saves and closes immediately; a text/number widget saves
 * once the edit is finished — Enter, or focus leaving the overlay. Saving per keystroke would mean
 * one PATCH and one list refetch per character.</p>
 *
 * <p>Escape cancels without saving. A save that fails keeps the overlay open with the server's own
 * message (in particular the 409 on a duplicate identifier), rather than silently discarding the
 * edit. A click elsewhere on the value the server just refused closes the editor and drops the edit
 * (rather than sending the same refusal again); changing the value first saves it as usual.</p>
 *
 * <p>Positioned by the anchor cell's own client rect rather than by PrimeReact's OverlayPanel:
 * OverlayPanel always drops BELOW its target (with an arrow), which is a popover, not an in-place
 * editor.</p>
 */
export interface CellEditTarget<TRow> {
  row: TRow;
  field: FieldResource;
  // The clicked cell's bounding rect, captured at click time (viewport coordinates — the overlay
  // is position: fixed).
  anchor: DOMRect;
  // A layout-level property (FormLayoutCol.isRequired, not on FieldResource itself), so it travels
  // with the target rather than the field — the fiche's own click-to-edit fields set it; a table
  // column, which has no per-cell required flag today, leaves it unset (same as before this
  // existed: no required guard at all).
  required?: boolean;
  // Show the value rather than an editor: a read-only field, a type with no editor, or a row the
  // user can't edit. The overlay opens all the same — a cell's first click always does — and its
  // chips are the links that open the referenced fiches.
  readOnly?: boolean;
  // The field's state under the form's rules, when edited inside a form that has them: its bounds
  // are checked before saving, its options context reaches the picker.
  fieldState?: FieldState;
  // Why the stored value no longer fits the rules, in words (fields/incoherence.ts) — shown above
  // the editor, with the one way out: « Vider ».
  incoherences?: string[];
  // The field could be edited but for the rules (disabled): clearing it is still allowed.
  canClear?: boolean;
  // Names the other field a bound comes from in the error message.
  fieldLabelOf?: (fieldId: string) => string;
}

export interface CellEditOverlayProps<TRow extends { id?: string | number }> {
  target: CellEditTarget<TRow> | null;
  organizationId?: number;
  // Registry key of the edited rows' entity type — with the row, what tells a relation picker
  // which project to search and what a « Nouveau » from it is linked to (fields/editContext.ts).
  entityType?: string;
  // `value` is the field's whole new value, for a caller that can't write an add/remove difference
  // (the Project fiche's spatial context, written through its flat alias).
  onSave: (id: string | number, answers: Record<string, AnswerInputBody>, value?: unknown) => Promise<unknown>;
  // Called after a successful save so the caller can invalidate/refetch (the overlay itself
  // doesn't know about React Query).
  onSaved: () => void;
  onClose: () => void;
}

// Matches p-connected-overlay-enter / -enter-active / -enter-done / -exit…: the CSSTransition
// class names every PrimeReact connected popup (AutoComplete, Calendar, Dropdown, MultiSelect, …)
// puts on its portalled root.
// A reference picker's « Nouveau » opens the creation form in a PrimeReact OverlayPanel (portalled
// too): the creation happens inside the edit, not after it.
// The bottom sheets (a picker's, a creation form's) and their mask are part of the edit too, on a phone.
// Edited in place on a phone too: a keyboard-driven widget needs no drawer.
const STANDARD_TYPES = new Set(["TEXT", "INTEGER", "DECIMAL", "DATETIME", "BOOLEAN"]);

const PRIMEREACT_POPUP_SELECTOR = '[class*="p-connected-overlay"], .p-overlaypanel, .p-dialog-mask, .bottom-sheet, .p-sidebar-mask';

const WINDOW_MARGIN = 12;

/** Puts the box on its cell, pulled back inside the window when its height or its width would run off an edge. */
function keepBoxInWindow(box: HTMLElement, anchor: { top: number; left: number }) {
  box.style.top = `${anchor.top}px`;
  box.style.left = `${anchor.left}px`;
  const rect = box.getBoundingClientRect();
  const overflowBottom = rect.bottom - (window.innerHeight - WINDOW_MARGIN);
  if (overflowBottom > 0) box.style.top = `${Math.max(WINDOW_MARGIN, anchor.top - overflowBottom)}px`;
  const overflowRight = rect.right - (window.innerWidth - WINDOW_MARGIN);
  if (overflowRight > 0) box.style.left = `${Math.max(WINDOW_MARGIN, anchor.left - overflowRight)}px`;
}

export function CellEditOverlay<TRow extends { id?: string | number }>({
  target,
  organizationId,
  entityType,
  onSave,
  onSaved,
  onClose,
}: CellEditOverlayProps<TRow>) {
  const [draft, setDraft] = useState<unknown>(undefined);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  useToastOnChange(error);
  useRestoreFocus(target != null);
  // A multi-valued answer that was only a preview (MultiValueAnswer.complete false) is fetched
  // whole before it can be edited: the picker must show every value to let one be removed.
  const [loadingValues, setLoadingValues] = useState(false);
  const loadingRef = useRef(false);
  loadingRef.current = loadingValues;
  const boxRef = useRef<HTMLDivElement>(null);
  // Phone width: a picker, a measurement or a stratigraphic editor is a drawer from the bottom; the standard widgets
  // (text, numbers, date, yes/no) stay in the box laid over the cell.
  const phone = useIsMobile();
  const mobile = phone && target != null && !STANDARD_TYPES.has(target.field.answerType);

  // The value the cell held when the overlay opened — the baseline every "did it actually change?"
  // check compares against, so closing an untouched overlay issues no PATCH at all.
  const initialRef = useRef<unknown>(undefined);
  // Escape only: the one path that must discard the edit instead of committing it.
  const cancelledRef = useRef(false);
  // Guards against two saves overlapping (e.g. a value change and an outside click landing on the
  // same tick). Deliberately a ref, not the `saving` state: it has to be readable synchronously.
  const savingRef = useRef(false);
  // The value the last save was refused with. Leaving the editor on that very value (a click
  // elsewhere) discards the edit instead of sending the same refusal again; any other value saves.
  const failedRef = useRef<{ value: unknown } | null>(null);

  // Seeded during render rather than in an effect (React's "adjust state when a prop changes"
  // pattern): an effect would seed the draft only after the first commit, so the focus effect
  // below would select an input that is still empty, and the value would land in it afterwards
  // with the caret at the end.
  const [seededTarget, setSeededTarget] = useState<CellEditTarget<TRow> | null>(null);
  if (target !== seededTarget) {
    const current = target ? resolveValueBinding(target.field).read(target.row) : undefined;
    initialRef.current = current;
    cancelledRef.current = false;
    failedRef.current = null;
    setSeededTarget(target);
    setDraft(current);
    setError(null);
    setLoadingValues(target != null && partialAnswerOf(target) != null);
  }

  useEffect(() => {
    const partial = seededTarget ? partialAnswerOf(seededTarget) : null;
    if (!partial) return;
    let cancelled = false;
    fetchAllValues(partial)
      .then((all) => {
        if (cancelled) return;
        initialRef.current = all;
        setDraft(all);
      })
      .catch((e) => {
        if (!cancelled) setError(messageForError(e, t("cell.loadFailed")));
      })
      .finally(() => {
        if (!cancelled) setLoadingValues(false);
      });
    return () => {
      cancelled = true;
    };
  }, [seededTarget]);

  const save = useCallback(
    async (value: unknown): Promise<boolean> => {
      if (!target || target.row.id == null) return false;
      // Nothing to save before the whole value is known — and nothing was edited either. Nor
      // ever from a read-only overlay.
      if (loadingRef.current || target.readOnly) return true;
      if (sameValue(value, initialRef.current)) return true;
      if (savingRef.current) return false;
      // p:outputLabel indicateRequired + required="#{col.required}" is what stops this in JSF, on
      // the ajax submit that leaves the field. Clearing a required field has no valid target
      // value, so it is refused here rather than sent for the server to reject.
      if (target.required && isEmptyValue(value)) {
        setError(t("cell.required"));
        return false;
      }
      const outOfBounds = boundViolation(value, target.fieldState, target.fieldLabelOf);
      if (outOfBounds) {
        setError(outOfBounds);
        return false;
      }
      savingRef.current = true;
      setSaving(true);
      setError(null);
      try {
        // A multi-valued field is written as what changed since the editor opened (add/remove),
        // never as a whole list: other clients may have added values since, and the server keeps them.
        // An answer the row didn't carry at all counts as empty: only what was picked is added.
        if (isMultipleAnswerType(target.field.answerType)) {
          const input = toAnswerInput(target.field, value, initialRef.current ?? []);
          await onSave(target.row.id, { [target.field.id]: input }, value);
        } else {
          await onSave(target.row.id, { [target.field.id]: toAnswerInput(target.field, value) });
        }
        initialRef.current = value;
        failedRef.current = null;
        onSaved();
        return true;
      } catch (e) {
        failedRef.current = { value };
        // Surfaces ProjectApiService's own message inline — in particular the 409 from a duplicate
        // identifier (ActionUnitAlreadyExistsException), matching JSF's handleLinkEdit validation.
        setError(messageForError(e, t("cell.saveFailed")));
        return false;
      } finally {
        savingRef.current = false;
        setSaving(false);
      }
    },
    [target, onSave, onSaved],
  );

  const saveAndClose = useCallback(
    async (value: unknown) => {
      if (cancelledRef.current) return;
      if (await save(value)) onClose();
    },
    [save, onClose],
  );

  // Leaving the editor by a click elsewhere: the value is saved, unless it is the one the server just
  // refused — then the edit is dropped, so the user is never stuck resubmitting it.
  const leave = useCallback(
    (value: unknown) => {
      if (failedRef.current && sameValue(value, failedRef.current.value)) {
        cancelledRef.current = true;
        onClose();
        return;
      }
      void saveAndClose(value);
    },
    [saveAndClose, onClose],
  );

  // « Vider »: the one edit an incoherent value always allows — even on a field the rules disabled.
  const clear = useCallback(async () => {
    if (!target || target.row.id == null || savingRef.current) return;
    if (target.required) {
      setError(t("cell.required"));
      return;
    }
    const multiple = isMultipleAnswerType(target.field.answerType);
    savingRef.current = true;
    setSaving(true);
    setError(null);
    try {
      await onSave(target.row.id, { [target.field.id]: multiple ? { values: [] } : { value: null } }, multiple ? [] : null);
      onSaved();
      onClose();
    } catch (e) {
      setError(messageForError(e, t("cell.saveFailed")));
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  }, [target, onSave, onSaved, onClose]);

  // The editor opens on a click, so the user's hands are already on the mouse and their intent is
  // already "change this value" — landing them on a box they still have to click into is a wasted
  // step. Focusing the widget's own control also starts an autocomplete picker's initial search
  // (fields/renderers.tsx searches on focus), so the options are on screen before anything is
  // typed. Text is selected so typing replaces the current value, matching what JSF's own
  // identifier edit does (entityDataTable.xhtml: .trigger('focus').trigger('select')).
  //
  // Deliberately done by reaching into the DOM rather than by passing an `autoFocus` prop through
  // FieldRendererProps: renderers are a registry any module can add to, and this way a renderer
  // written later gets the behaviour without knowing about it.
  //
  // Not before a preview's whole list has loaded: the widget isn't there yet, so the focus (and
  // with it the picker's first search) waits for it.
  useEffect(() => {
    // A stratigraphic field's search opens its list on focus: it is left to a click.
    if (!target || loadingValues || stratigraphyPositionOf(target.field) || isRelationField(target.field)) return;
    const focusControl = () => {
      const control = boxRef.current?.querySelector<HTMLElement>("input, textarea, select");
      if (!control) return;
      control.focus();
      if (control instanceof HTMLInputElement && control.type !== "checkbox" && control.type !== "radio") {
        control.select();
      } else if (control instanceof HTMLTextAreaElement) {
        control.select();
      }
    };
    // A drawer mounts its content a moment after it opens.
    if (!mobile) return focusControl();
    const handle = setTimeout(focusControl, 300);
    return () => clearTimeout(handle);
  }, [target, loadingValues, mobile]);

  // Joins PrimeReact's own z-index stack (at 1200 or above, as its CSS used to fix it) rather than
  // sitting at a fixed value: every popup opened from inside the edit afterwards — the picker's
  // suggestions, a « Nouveau » creation overlay and that form's own dropdowns — then stacks above
  // it, in the order it was opened.
  const hasTarget = target != null;
  useLayoutEffect(() => {
    const box = boxRef.current;
    if (!hasTarget || !box || mobile) return;
    ZIndexUtils.set("overlay", box, true, 1200);
    return () => ZIndexUtils.clear(box);
  }, [hasTarget, mobile]);

  // The overlay opens on its cell, but a cell near the bottom (or the right edge) of the window would
  // leave it cut off: after every render, shift it back inside the window, with a margin. What the editor holds
  // grows without this component rendering again (a picker's list unfolding), so the box is also watched.
  useLayoutEffect(() => {
    const box = boxRef.current;
    if (!box || !target || mobile) return;
    keepBoxInWindow(box, target.anchor);
  });
  useEffect(() => {
    const box = boxRef.current;
    if (!box || !target || mobile) return undefined;
    const place = () => keepBoxInWindow(box, target.anchor);
    window.addEventListener("resize", place);
    const observer = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(place);
    observer?.observe(box);
    return () => {
      window.removeEventListener("resize", place);
      observer?.disconnect();
    };
  }, [target, mobile]);

  // Focus leaving the overlay (a click elsewhere, Tab) is what "the edit is finished" means for a
  // text/number widget. Mousedown rather than click: a click on another cell would otherwise open
  // that cell's editor before this one had a chance to commit.
  const draftRef = useRef<unknown>(undefined);
  draftRef.current = draft;
  useEffect(() => {
    if (!target) return;
    function onPointerDown(e: globalThis.MouseEvent) {
      const box = boxRef.current;
      const clicked = e.target instanceof Element ? e.target : null;
      if (!box || !clicked || box.contains(clicked)) return;
      // A widget's own popup (the autocomplete suggestion list, the date picker) is portalled to
      // document.body, so it is "outside" this box by DOM containment while being very much part
      // of the edit in progress. Without this, picking a suggestion is an outside mousedown: the
      // editor closes before the click reaches the item, and nothing is ever saved. Every
      // PrimeReact popup shares the p-connected-overlay transition classes, so one check covers
      // them all — including widgets from renderers added to the registry later.
      if (clicked.closest(PRIMEREACT_POPUP_SELECTOR)) return;
      leave(draftRef.current);
    }
    document.addEventListener("mousedown", onPointerDown, true);
    return () => document.removeEventListener("mousedown", onPointerDown, true);
  }, [target, leave]);

  if (!target) return null;

  const { field, anchor } = target;
  const Renderer = getFieldRenderer(field.answerType);
  // The relationships of a unit are not answers: their editor writes through the unit's own endpoints.
  const stratigraphyPosition = stratigraphyPositionOf(field);
  // So are a configurable relation's links: its editor writes them through /relation-links.
  const relationLinks = isRelationField(field);
  const context = editContextOf(target.row, entityType, organizationId);

  // fields/commit.ts owns both rules, shared with the Project fiche's own autosave: save on change
  // for a widget whose one interaction yields one final value, and for a multi-valued one keep the
  // editor open afterwards so the next pick doesn't need a reopen.
  const immediate = commitsImmediately(field);
  const keepOpen = staysOpenAfterSave(field);

  function onValueChange(value: unknown) {
    setDraft(value);
    if (!immediate) return;
    if (keepOpen) void save(value);
    else void saveAndClose(value);
  }

  function onKeyDown(e: ReactKeyboardEvent) {
    if (e.key === "Escape") {
      e.stopPropagation();
      cancelledRef.current = true;
      onClose();
    } else if (e.key === "Enter" && !immediate) {
      e.preventDefault();
      void saveAndClose(draft);
    }
  }

  const className = `cell-edit-overlay p-fluid${saving ? " cell-edit-overlay-saving" : ""}${mobile ? " cell-edit-overlay-sheet" : ""}`;
  const width = `${Math.max(anchor.width, (stratigraphyPosition || relationLinks ? 22 : 12) * 16)}px`;
  const boxStyle = mobile
    ? undefined
    : {
        position: "fixed" as const,
        top: `${anchor.top}px`,
        left: `${anchor.left}px`,
        minWidth: width,
        // What a widget that would otherwise grow with its content (a reference picker's tokens) is held to.
        "--cell-edit-width": width,
        // A yes/no is a small box and its label: it needs room around it, and enough height to hide the cell below.
        ...(field.answerType === "BOOLEAN" ? { padding: "0.5rem 1rem", minHeight: "2.75rem", display: "flex", alignItems: "center" } : {}),
        // A measurement is a small form: room around its fields.
        ...(field.answerType === "MEASUREMENT" ? { padding: "0.75rem 1rem" } : {}),
      };

  const box = (
    <div
      ref={boxRef}
      // p-fluid is PrimeReact's own "inputs fill their container" class: it covers every widget,
      // including ones a renderer added to the registry later would use, which a hand-written list
      // of width rules per component would not.
      className={className}
      style={boxStyle}
      // Not interactive itself: it only catches the keys of the editor inside (Enter, Escape).
      role="presentation"
      onKeyDown={onKeyDown}
    >
      {target.incoherences && target.incoherences.length > 0 && (
        <div className="cell-edit-overlay-incoherent" role="alert">
          <i className="bi bi-exclamation-triangle-fill" aria-hidden />
          <div className="cell-edit-overlay-incoherent-text">
            {target.incoherences.map((text) => (
              <div key={text}>{text}</div>
            ))}
          </div>
          {target.canClear && !isEmptyValue(draft) && (
            <button type="button" className="cell-edit-overlay-clear" disabled={saving} onClick={() => void clear()}>
              {t("cell.clear")}
            </button>
          )}
        </div>
      )}
      {loadingValues ? (
        <div className="cell-edit-overlay-loading">{t("common.loadingValues")}</div>
      ) : target.readOnly ? (
        <div className="cell-edit-overlay-readonly">
          {/* A chip opens its fiche in the overview; the overlay's job is done then. */}
          {renderAnswerCell(field, draft, { all: true, onOpenLink: onClose }) || (
            <span className="cell-edit-overlay-empty">Aucune valeur</span>
          )}
        </div>
      ) : relationLinks && target.row.id != null ? (
        <RelationFieldEditor
          fieldId={field.id}
          entityType={entityType}
          recordId={target.row.id}
          projectId={context.projectId}
          organizationId={organizationId}
          typeConceptId={context.typeConceptId}
          onChanged={onSaved}
          onClose={onClose}
        />
      ) : stratigraphyPosition && target.row.id != null ? (
        <StratigraphyEditor
          fieldId={field.id}
          unitId={target.row.id}
          projectId={context.projectId}
          organizationId={organizationId}
          typeConceptId={context.typeConceptId}
          onChanged={onSaved}
          onClose={onClose}
        />
      ) : (
        <Renderer
          field={field}
          value={draft}
          readOnly={saving}
          required={target.required ?? false}
          organizationId={organizationId}
          context={context}
          bounds={target.fieldState?.bounds}
          optionsContext={target.fieldState?.optionsContext}
          placeContext={target.fieldState?.placeContext}
          fieldLabelOf={target.fieldLabelOf}
          onChange={onValueChange}
        />
      )}
      {mobile && !immediate && !target.readOnly && !stratigraphyPosition && !relationLinks && (
        <div className="cell-edit-overlay-actions">
          <Button type="button" size="small" label={t("field.pickerDone")} disabled={saving} onClick={() => void saveAndClose(draft)} />
        </div>
      )}
    </div>
  );

  // Dismissing the drawer (a tap outside, a drag down) ends the edit like a click elsewhere does: it saves.
  return mobile ? (
    <BottomSheet visible onHide={() => leave(draftRef.current)} ariaLabel={field.label ?? ""} className="cell-edit-sheet">
      {box}
    </BottomSheet>
  ) : (
    createPortal(<KeptInViewportContext.Provider value>{box}</KeptInViewportContext.Provider>, document.body)
  );
}

/** The target's answer when it is a multi-valued one the row only carries a preview of. */
function partialAnswerOf<TRow>(target: CellEditTarget<TRow>) {
  // A stratigraphic field's editor loads its own values (they are no draft to write back).
  if (!isMultipleAnswerType(target.field.answerType) || stratigraphyPositionOf(target.field)) return null;
  const answer = readMultiValue(resolveValueBinding(target.field).readRaw(target.row));
  return answer && !answer.complete && answer._links?.values ? answer : null;
}

const BOUND_KEYS = {
  min: ["cell.boundMinIncl", "cell.boundMinExcl"],
  max: ["cell.boundMaxIncl", "cell.boundMaxExcl"],
} as const;

/** The message for a value outside the bounds the rules put on it, or null when it fits (or is empty). */
function boundViolation(
  value: unknown,
  state: FieldState | undefined,
  labelOf: (fieldId: string) => string = (id) => id,
): string | null {
  const bounds = state?.bounds;
  const n = numberOf(value);
  if (!bounds || n == null) return null;
  const check = (side: "min" | "max", bound: Bound | undefined) => {
    if (!bound) return null;
    const ok =
      side === "min"
        ? bound.exclusive ? n > bound.value : n >= bound.value
        : bound.exclusive ? n < bound.value : n <= bound.value;
    return ok ? null : t(BOUND_KEYS[side][bound.exclusive ? 1 : 0], { label: labelOf(bound.fieldId) });
  };
  return check("min", bounds.min) ?? check("max", bounds.max);
}
