import {describe, expect, it} from "vitest";
import {emptyPromptFor} from "./emptyPrompt";
import type {FieldResource} from "./types";

const field = (answerType: string, relation?: FieldResource["relation"]): FieldResource => ({ id: "f", resourceType: "x", label: "L", answerType, isSystemField: false, relation });

describe("emptyPromptFor", () => {
  it.each([
    ["TEXT", "Écrire ici"],
    ["SELECT_ONE_RECORDING_UNIT", "Lier une UE"],
    ["FILE", "Ajouter un fichier"],
  ])("%s → %s", (type, expected) => expect(emptyPromptFor(field(type))).toBe(expected));

  it("invites to link what a relation targets", () => {
    expect(emptyPromptFor(field("RELATION", { targetTypes: ["recording-units"], qualified: true, configurable: false }))).toBe("Lier une UE");
    expect(emptyPromptFor(field("RELATION", { targetTypes: ["finds"], qualified: false, configurable: false }))).toBe("Lier du mobilier");
    expect(emptyPromptFor(field("RELATION", { targetTypes: [], qualified: false, configurable: true }))).toBe("Lier une fiche");
  });

  it("has none for a type without invitation", () => expect(emptyPromptFor(field("BOOLEAN"))).toBeNull());
});
