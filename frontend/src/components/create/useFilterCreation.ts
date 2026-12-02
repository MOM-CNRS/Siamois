import {useCallback} from "react";
import type {AnswerInputBody} from "../../fields/types";
import type {CreatePrefill} from "../../entities/shared/types";
import {useNotify} from "../../notify/NotifyProvider";
import {t} from "../../i18n";
import {statusFilterHidesNewEntity} from "../../panels/list/filterAnswers";
import {applyFilterAnswers} from "./applyFilterAnswers";

export interface FinishFilterCreation {
  id: string | number;
  // How the entity takes answers once created; absent: it takes none.
  patch?: (id: string | number, answers: Record<string, AnswerInputBody>) => Promise<unknown>;
  // What the list's filters pinned (already checked against the rules), and the ones the rules already dropped.
  answers: Record<string, AnswerInputBody>;
  ruleRefused?: readonly string[];
  labelOf: (fieldId: string) => string;
  // The type the entity was created with: another than the filtered one leaves it out of the list.
  typeId?: string | null;
}

/**
 * What follows a creation started from a filtered list: the values the filters pinned are written in (a refusal
 * never undoes the creation: the refused ones are named in a toast), and the user is told when the new entity falls
 * outside the list's filters. Shared by every create form, so none of them words it on its own.
 */
export function useFilterCreation(prefill: CreatePrefill | undefined) {
  const notify = useNotify();
  return useCallback(
    async ({ id, patch, answers, ruleRefused = [], labelOf, typeId }: FinishFilterCreation) => {
      const refused = [...ruleRefused, ...(patch ? await applyFilterAnswers(patch, id, answers) : [])];
      if (refused.length > 0) notify.warn(t("create.filterAnswersIgnored", { fields: refused.map(labelOf).join(", ") }));
      const otherType = prefill?.typeFromFilter === true && typeId != null && prefill.typeId !== typeId;
      if (otherType || statusFilterHidesNewEntity(prefill?.filters)) notify.info(t("create.outsideFilter"));
    },
    [notify, prefill],
  );
}
