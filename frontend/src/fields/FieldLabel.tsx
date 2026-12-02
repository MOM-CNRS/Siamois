import {useRef} from "react";
import {Button} from "primereact/button";
import {Menu} from "primereact/menu";
import {Tooltip} from "primereact/tooltip";
import type {FieldResource} from "./types";
import {t} from "../i18n";
import {useFieldConfigActions} from "./fieldConfigContext";

/** The definition shown in the tooltip is cut here (with an ellipsis): the thesaurus' can run to paragraphs. */
export const TOOLTIP_DEFINITION_MAX_CHARS = 300;

/** Hover time before the label's tooltip opens. */
const TOOLTIP_SHOW_DELAY_MS = 600;

export function truncateDefinition(text: string, max: number = TOOLTIP_DEFINITION_MAX_CHARS): string {
  const trimmed = text.trim();
  if (trimmed.length <= max) return trimmed;
  return `${trimmed.slice(0, max).trimEnd()}…`;
}

/**
 * panelField.xhtml's header-toggle-container: the flat label button — the field's own icon
 * (CustomField.getIcon(), per type: "bi bi-alphabet" for TEXT, "bi bi-calendar" for DATETIME,
 * "bi bi-geo-alt" for a place, "sia-icon-opentheso" for a vocabulary field) plus the title,
 * ellipsised and marked with a "*" when required — with a tooltip carrying the full title, and an
 * overlay menu whose one applicable item links to the field's concept in the thesaurus.
 *
 * <p>Two things here are less obvious than they look:</p>
 * <ul>
 *   <li><strong>p-button-text, not p-button-flat.</strong> "flat" is PrimeFaces' name for this
 *   variant (.ui-button-flat); PrimeReact calls it .p-button-text and has no .p-button-flat at all.
 *   Using the wrong one left the button with lara's solid blue fill under a grey label — an
 *   unreadable field header. The SIAMOIS flat look is then restyled on top, in main-panel.css.</li>
 *   <li><strong>appendTo={document.body}</strong> pins where the popup lands. It is also
 *   PrimeReact's default (Portal falls back to document.body when appendTo is unset), but that
 *   default is overridable app-wide through PrimeReact.appendTo, and this menu must not end up
 *   inside the fiche: the fiche sits in the panel's own overflow:auto box, which would clip it.
 *   JSF's own p:menu is overlay="true" for the same reason, and CellEditOverlay portals to the
 *   body for the same reason again.</li>
 * </ul>
 *
 * <p>NOTE on "the menu does not open": if that is what you see in the running app, check the API
 * before this component. The menu exists only when FieldResource carries a conceptUri, and both
 * that property and `icon` were added to FieldResource recently — a server build predating them
 * serves neither, which shows up as a label with no icon AND a click that does nothing. Verify
 * with GET /api/v1/organizations/{id}/project-types (or the recording-unit-types equivalent).</p>
 *
 * <p>The menu is rendered only when it has an item: the link to the thesaurus (the field HAS a conceptUri) and,
 * for whoever may configure the project, "Configurer" (opens the field in the project's configuration). A menu
 * without any would open onto nothing: the button then presents itself as non-interactive (no aria-haspopup,
 * default cursor) rather than inviting a click that does nothing.</p>
 */
export function FieldLabel({
  field,
  required,
  onRemove,
}: {
  field: FieldResource;
  required: boolean;
  /** For a measure added to this record alone: takes it off the fiche (« Retirer cette mesure »). */
  onRemove?: () => void;
}) {
  const menuRef = useRef<Menu>(null);
  const buttonId = `sia-field-label-${field.id}`;
  const hasThesaurusEntry = Boolean(field.conceptUri);
  const configActions = useFieldConfigActions();
  const items = [
    ...(configActions
      ? [{ label: t("field.configure"), icon: "bi bi-gear", command: () => configActions.configure(field) }]
      : []),
    ...(configActions?.hideOnFieldwork
      ? [{ label: t("field.hideOnFieldwork"), icon: "bi bi-eye-slash", command: () => configActions.hideOnFieldwork?.(field) }]
      : []),
    ...(onRemove ? [{ label: t("onTheFly.remove"), icon: "bi bi-trash", command: onRemove }] : []),
    ...(hasThesaurusEntry
      ? [{ label: t("field.thesaurus"), icon: "bi bi-info-circle", url: field.conceptUri as string, target: "_blank" }]
      : []),
  ];
  const hasMenu = items.length > 0;

  return (
    <div className="header-toggle-container">
      {/* Delayed so that sweeping the cursor across a form does not flash a definition on every label. */}
      <Tooltip target={`#${buttonId}`} position="left" showDelay={TOOLTIP_SHOW_DELAY_MS}>
        <div className="field-label-tooltip">
          <strong>{field.label}</strong>
          {field.hint && <div className="field-label-tooltip-definition">{truncateDefinition(field.hint)}</div>}
        </div>
      </Tooltip>
      <Button
        id={buttonId}
        type="button"
        className={`p-button-text ellipsis-btn${required ? " required-btn" : ""}${
          hasThesaurusEntry ? " has-thesaurus-entry" : ""
        }`}
        icon={field.icon ?? undefined}
        label={field.label}
        onClick={(e) => menuRef.current?.toggle(e)}
        aria-haspopup={hasMenu ? "menu" : undefined}
      />
      {hasMenu && <Menu ref={menuRef} popup appendTo={document.body} model={items} />}
    </div>
  );
}

export function isEmptyValue(value: unknown): boolean {
  if (value == null) return true;
  if (Array.isArray(value)) return value.length === 0;
  if (typeof value === "string") return value.trim().length === 0;
  return false;
}
