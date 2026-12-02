import {describe, expect, it} from "vitest";
import {emptyPromptFor} from "./emptyPrompt";
import type {FieldResource} from "./types";

const field = (answerType: string): FieldResource => ({ id: "f", resourceType: "x", label: "L", answerType, isSystemField: false });

describe("emptyPromptFor", () => {
  it.each([
    ["TEXT", "Écrire ici"],
    ["SELECT_ONE_RECORDING_UNIT", "Lier une UE"],
    ["SELECT_MULTIPLE_STRATIGRAPHY", "Lier une UE"],
    ["SELECT_MULTIPLE_SPECIMEN", "Lier du mobilier"],
    ["RELATION", "Lier une fiche"],
    ["FILE", "Ajouter un fichier"],
  ])("%s → %s", (type, expected) => expect(emptyPromptFor(field(type))).toBe(expected));

  it("has none for a type without invitation", () => expect(emptyPromptFor(field("BOOLEAN"))).toBeNull());
});
