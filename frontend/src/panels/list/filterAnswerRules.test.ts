import {describe, expect, it} from "vitest";
import {withoutRuleViolations} from "./filterAnswerRules";
import type {RuledColumn} from "../../rules";

const NATURE = "10";
const FORM = "11";
const OPEN = "20";
const CLOSE = "21";

const columns: RuledColumn[] = [
  { fieldId: NATURE },
  { fieldId: OPEN },
  { fieldId: CLOSE, rules: { constraints: [{ op: "GTE", fieldId: OPEN }] } },
];
const enabledWhenNature: RuledColumn = {
  fieldId: FORM,
  rules: { enabledWhen: { fieldId: NATURE, op: "EQ", values: [{ conceptId: "1216" }] } as never },
};

describe("withoutRuleViolations", () => {
  it("keeps what the rules allow", () => {
    const answers = { [NATURE]: { value: "1216" }, [FORM]: { value: "5" } };
    const result = withoutRuleViolations(answers, {}, [{ fieldId: NATURE }, enabledWhenNature], "1");
    expect(result.refused).toEqual([]);
    expect(Object.keys(result.kept)).toEqual([NATURE, FORM]);
  });

  it("drops a value in a field a rule disables", () => {
    const answers = { [NATURE]: { value: "999" }, [FORM]: { value: "5" } };
    const result = withoutRuleViolations(answers, {}, [{ fieldId: NATURE }, enabledWhenNature], "1");
    expect(result.refused).toEqual([FORM]);
    expect(result.kept).toEqual({ [NATURE]: { value: "999" } });
  });

  it("drops one of two values that break an ordering constraint, not both", () => {
    const answers = { [OPEN]: { value: "2026-05-02" }, [CLOSE]: { value: "2026-05-01" } };
    const result = withoutRuleViolations(answers, {}, columns.slice(2), "1");
    expect(result.refused).toHaveLength(1);
    expect(Object.keys(result.kept)).toHaveLength(1);
  });
});
