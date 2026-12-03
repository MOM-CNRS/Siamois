import {describe, expect, it} from "vitest";
import {isRelationField, stratigraphyPositionOf} from "./stratigraphy";
import type {FieldResource} from "./types";

const field = (answerType: string, valueBinding?: string, relation?: FieldResource["relation"]) =>
  ({ id: "1", resourceType: "fields", label: "f", answerType, isSystemField: true, valueBinding, relation }) as FieldResource;
const qualified = { targetTypes: ["recording-units"], qualified: true, configurable: false };

describe("stratigraphyPositionOf", () => {
  it.each([
    ["anteriorRelationships", "anterior"],
    ["posteriorRelationships", "posterior"],
    ["synchronousRelationships", "synchronous"],
  ])("reads where the units of %s stand", (binding, position) => {
    expect(stratigraphyPositionOf(field("RELATION", binding, qualified))).toBe(position);
  });

  it("is undefined for any other field, even one bound like a side", () => {
    expect(stratigraphyPositionOf(field("RELATION", "other", qualified))).toBeUndefined();
    expect(stratigraphyPositionOf(field("SELECT_MULTIPLE_PERSON", "anteriorRelationships"))).toBeUndefined();
  });
});

describe("isRelationField", () => {
  it("tells a configurable relation field from any other", () => {
    expect(isRelationField(field("RELATION", undefined, { targetTypes: [], qualified: false, configurable: true }))).toBe(true);
    expect(isRelationField(field("RELATION", "anteriorRelationships", qualified))).toBe(false);
    expect(isRelationField(field("RELATION", "parents", { targetTypes: ["recording-units"], qualified: false, configurable: false }))).toBe(false);
  });
});
