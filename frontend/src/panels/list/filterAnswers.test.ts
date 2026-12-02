import {describe, expect, it} from "vitest";
import {filterAnswers, statusFilterHidesNewEntity} from "./filterAnswers";
import type {FieldResource} from "../../fields/types";

const field = (id: string, answerType: string, valueBinding?: string): FieldResource =>
  ({ id, answerType, valueBinding, resourceType: "field", label: id, isSystemField: false }) as FieldResource;

const fields = [field("1", "SELECT_ONE_CONCEPT"), field("2", "SELECT_MULTIPLE_CONCEPT"), field("3", "TEXT"), field("4", "INTEGER"), field("5", "SELECT_ONE_CONCEPT", "type")];

describe("filterAnswers", () => {
  it("takes the one value an equality filter pins", () => {
    const answers = filterAnswers(
      {
        "1": { op: "in", v: ["10"] },
        "2": { op: "in", v: ["20"] },
        "3": { op: "contains", v: "abc", operator: "is" },
        "4": { op: "range", from: "7", to: "7", operator: "eq" },
      },
      fields,
    );
    expect(answers).toEqual({ "1": { value: "10" }, "2": { values: ["20"] }, "3": { value: "abc" }, "4": { value: "7" } });
  });

  it("ignores filters that pin nothing, unknown fields and the type", () => {
    expect(
      filterAnswers(
        {
          "1": { op: "in", v: ["1", "2"] },
          "2": { op: "in", v: ["20"], operator: "notIn" },
          "3": { op: "contains", v: "abc" },
          "4": { op: "range", from: "1", to: "9", operator: "between" },
          "5": { op: "in", v: ["3"] },
          "99": { op: "in", v: ["3"] },
        },
        fields,
      ),
    ).toEqual({});
    expect(filterAnswers(undefined, fields)).toEqual({});
  });
});

describe("filters that carry no value", () => {
  it("pin nothing: a presence test says nothing the new entity could take", () => {
    expect(filterAnswers({ "1": { op: "empty" }, "3": { op: "notEmpty" } }, fields)).toEqual({});
  });
});

describe("validation status", () => {
  it("is never set from a filter: a new entity is always « en cours »", () => {
    const status = field("-901", "SELECT_ONE_CONCEPT");
    expect(filterAnswers({ "-901": { op: "in", v: ["VALIDATED"] } }, [status, ...fields])).toEqual({});
    expect(filterAnswers({ "6": { op: "in", v: ["VALIDATED"] } }, [field("6", "SELECT_ONE_CONCEPT", "validationStatus")])).toEqual({});
  });

  it("tells when the status filter will hide the new entity", () => {
    expect(statusFilterHidesNewEntity({ "-901": { op: "in", v: ["VALIDATED"] } })).toBe(true);
    expect(statusFilterHidesNewEntity({ "-901": { op: "in", v: ["INCOMPLETE", "COMPLETE"] } })).toBe(false);
    expect(statusFilterHidesNewEntity({ "-901": { op: "in", v: ["INCOMPLETE"], operator: "notIn" } })).toBe(true);
    expect(statusFilterHidesNewEntity({ "-901": { op: "in", v: ["CANCELLED"], operator: "notIn" } })).toBe(false);
    expect(statusFilterHidesNewEntity(undefined)).toBe(false);
  });
});
