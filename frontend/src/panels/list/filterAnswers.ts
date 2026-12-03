import type {FilterValue} from "../../entities/shared/types";
import {type AnswerInputBody, type FieldResource, isMultipleAnswerType} from "../../fields/types";
import {VALIDATION_STATUS_COLUMN_KEY} from "../../entities/shared/listOnlyColumns";

// What every entity starts with, whatever the list is filtered on: a filter on the status never sets it.
const NEW_ENTITY_STATUS = "INCOMPLETE";

/**
 * Whether the list's status filter leaves out a new entity (always « en cours »): it will not show in that list.
 */
export function statusFilterHidesNewEntity(filters: Record<string, FilterValue> | undefined): boolean {
  const filter = filters?.[VALIDATION_STATUS_COLUMN_KEY];
  if (filter?.op !== "in") return false;
  return filter.operator === "notIn" ? filter.v.includes(NEW_ENTITY_STATUS) : !filter.v.includes(NEW_ENTITY_STATUS);
}

// The value a filter pins down for a field, when it names exactly one: « est » (one option, one text, one number or
// date). Several values, a range, a negation, « contient » or a presence test say nothing the new entity could take.
function pinnedValue(filter: FilterValue, field: FieldResource): unknown {
  if (filter.op === "in") {
    if (filter.operator === "notIn" || filter.v.length !== 1) return undefined;
    return filter.v[0];
  }
  if (filter.op === "range") {
    const equals = filter.from != null && filter.from === filter.to;
    return equals && filter.operator !== "gte" && filter.operator !== "lte" ? filter.from : undefined;
  }
  if (filter.op === "contains") {
    return filter.operator === "is" && !field.answerType.startsWith("SELECT_") && field.answerType !== "RELATION" ? filter.v : undefined;
  }
  return undefined;
}

/**
 * What the filters of a list give the entity created from it: the answers of the fields they pin to one value,
 * by field id. Only fields of the new entity's own form count (a filter on a column the type does not have says
 * nothing about it), and the type field is the creation's own business.
 */
export function filterAnswers(
  filters: Record<string, FilterValue> | undefined,
  formFields: readonly FieldResource[],
  // Fields the creation form asks for itself (name, place pickers…): what the user types there is not overwritten.
  skip?: (field: FieldResource) => boolean,
): Record<string, AnswerInputBody> {
  const answers: Record<string, AnswerInputBody> = {};
  if (!filters) return answers;
  for (const field of formFields) {
    // The type is the creation's own business, the validation status is always « en cours ».
    if (field.id === VALIDATION_STATUS_COLUMN_KEY || field.valueBinding === "type" || field.valueBinding === "validationStatus") continue;
    const filter = filters[field.id];
    if (!filter || skip?.(field)) continue;
    const value = pinnedValue(filter, field);
    if (value == null || value === "") continue;
    answers[field.id] = isMultipleAnswerType(field.answerType) ? { values: [value] } : { value };
  }
  return answers;
}
