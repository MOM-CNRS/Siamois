import {t} from "../i18n";
import {isRelationField, stratigraphyPositionOf} from "./stratigraphy";
import type {FieldResource} from "./types";

// What an empty, editable field of the fiche invites to do, by answer type: write, pick, link… A type
// with no invitation keeps the plain dash.
const LINK_TARGET: Record<string, string> = {
  SELECT_ONE_RECORDING_UNIT: "recordingUnit",
  SELECT_ONE_SPATIAL_UNIT: "spatialUnit",
  SELECT_MULTIPLE_SPATIAL_UNIT: "spatialUnit",
  SELECT_MULTIPLE_SPATIAL_UNIT_TREE: "spatialUnit",
  SELECT_ONE_PERSON: "person",
  SELECT_MULTIPLE_PERSON: "person",
  SELECT_ONE_ACTION_UNIT: "project",
  SELECT_ONE_DOCUMENT: "document",
};

const SIMPLE: Record<string, string> = {
  TEXT: "field.empty.text",
  INTEGER: "field.empty.number",
  DECIMAL: "field.empty.number",
  MEASUREMENT: "field.empty.measurement",
  GEOMETRY: "field.empty.geometry",
  DATETIME: "field.empty.date",
  SELECT_ONE: "field.empty.select",
  SELECT_MULTIPLE: "field.empty.select",
  FILE: "field.empty.file",
};

const RELATION_TARGET: Record<string, string> = {
  "recording-units": "recordingUnit",
  finds: "specimen",
  phases: "phase",
  containers: "container",
};

// A relation field invites to link what it targets; the stratigraphy, whose values are qualified, has its own.
function relationTargetKey(field: FieldResource): string | undefined {
  if (field.relation?.qualified || stratigraphyPositionOf(field)) return "stratigraphy";
  return RELATION_TARGET[field.relation?.targetTypes?.[0] ?? ""];
}

/** The invitation shown in an empty editable field, or null when the type has none. */
export function emptyPromptFor(field: FieldResource): string | null {
  if (isRelationField(field)) return t("field.empty.link.relation");
  const target = field.answerType === "RELATION" ? relationTargetKey(field) : LINK_TARGET[field.answerType];
  if (target) return t(`field.empty.link.${target}` as never);
  const key = SIMPLE[field.answerType];
  return key ? t(key as never) : null;
}
