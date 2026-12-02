import {evaluateForm, type RuledColumn} from "../../rules";
import type {AnswerInputBody} from "../../fields/types";

export interface RuleCheckedAnswers {
  kept: Record<string, AnswerInputBody>;
  // Field ids whose filter value the form's rules would refuse (disabled field, broken ordering constraint).
  refused: string[];
}

function valueOfAnswer(answer: AnswerInputBody | undefined): unknown {
  if (!answer) return undefined;
  return answer.values ?? answer.value;
}

/**
 * Drops the filter answers the form's rules refuse for the new entity, so the server does not have to: a value in a
 * field a rule disables, or one breaking an ordering constraint. The rules read every value the entity starts with
 * (`known`: its type, what the form already holds, and the filter answers), and dropping one answer can disable
 * another one, so it repeats until nothing more is dropped. A list-of-options rule needs the options themselves,
 * which are only known to the server: those are left to its own check.
 */
export function withoutRuleViolations(
  filterAnswers: Record<string, AnswerInputBody>,
  known: Record<string, AnswerInputBody>,
  columns: readonly RuledColumn[],
  typeConceptId: string | null | undefined,
): RuleCheckedAnswers {
  const kept = { ...filterAnswers };
  const refused: string[] = [];
  for (let pass = 0; pass <= Object.keys(filterAnswers).length; pass++) {
    const states = evaluateForm(columns, (id) => valueOfAnswer(kept[id] ?? known[id]), { typeConceptId });
    const offending = Object.keys(kept).filter((id) => {
      const state = states.get(id);
      return state != null && (!state.enabled || state.incoherent.some((i) => i.kind !== "OUT_OF_OPTIONS"));
    });
    if (offending.length === 0) break;
    // One at a time: of two values breaking a constraint between them, the second still holds once the first is out.
    const [first] = offending;
    delete kept[first];
    refused.push(first);
  }
  return { kept, refused };
}
