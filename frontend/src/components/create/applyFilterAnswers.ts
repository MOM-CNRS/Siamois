import type {AnswerInputBody} from "../../fields/types";

type PatchAnswers = (id: string | number, answers: Record<string, AnswerInputBody>) => Promise<unknown>;

/**
 * Writes the answers a list's filters gave to an entity just created. The server refuses a whole request for one
 * value its form rules do not allow, so when the batch is refused each answer is tried on its own: the ones that
 * hold are kept, and the ids of the refused ones are returned (empty when everything was applied). The entity is
 * already created, so nothing here may fail the creation.
 */
export async function applyFilterAnswers(
  patch: PatchAnswers,
  id: string | number,
  answers: Record<string, AnswerInputBody>,
): Promise<string[]> {
  const entries = Object.entries(answers);
  if (entries.length === 0) return [];
  try {
    await patch(id, answers);
    return [];
  } catch {
    if (entries.length === 1) return [entries[0][0]];
  }
  // One after the other, on purpose: the form's rules read what the earlier writes left.
  const refused: string[] = [];
  await entries.reduce(async (previous, [fieldId, answer]) => {
    await previous;
    try {
      await patch(id, { [fieldId]: answer });
    } catch {
      refused.push(fieldId);
    }
  }, Promise.resolve());
  return refused;
}
