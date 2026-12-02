import {describe, expect, it} from "vitest";
import {withoutOfficeOnlyColumns} from "./FormLayoutView";
import type {FormLayoutCol, FormLayoutPanel} from "./layout";

const col = (fieldId: number, extra: Partial<FormLayoutCol> = {}): FormLayoutCol => ({
  width: { span: 12 },
  isRequired: false,
  isReadOnly: false,
  fieldId,
  ...extra,
});

const panel = (name: string, ...columns: FormLayoutCol[]): FormLayoutPanel =>
  ({ name, rows: [{ columns }] }) as FormLayoutPanel;

const ids = (panels: FormLayoutPanel[]) => panels.flatMap((p) => p.rows.flatMap((r) => r.columns.map((c) => c.fieldId)));

describe("withoutOfficeOnlyColumns", () => {
  it("drops the columns flagged not fieldwork and keeps those without a flag", () => {
    const out = withoutOfficeOnlyColumns([panel("a", col(1), col(2, { fieldwork: false }), col(3, { fieldwork: true }))], new Map());
    expect(ids(out)).toEqual([1, 3]);
  });

  it("keeps a mandatory column even when it is not fieldwork", () => {
    const out = withoutOfficeOnlyColumns([panel("a", col(1, { fieldwork: false, isRequired: true }))], new Map());
    expect(ids(out)).toEqual([1]);
  });

  it("keeps a section whose columns were all dropped, for its hidden-fields link", () => {
    const out = withoutOfficeOnlyColumns([panel("a", col(1)), panel("b", col(2, { fieldwork: false }))], new Map());
    expect(out.map((p) => p.name)).toEqual(["a", "b"]);
    expect(ids([out[1]])).toEqual([]);
  });
});
