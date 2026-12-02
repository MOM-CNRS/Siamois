import {afterEach, beforeEach, describe, expect, it, vi} from "vitest";
import {act} from "react";
import {createRoot, type Root} from "react-dom/client";
import {FormLayoutView} from "./FormLayoutView";
import {FieldConfigProvider} from "./fieldConfigContext";
import {FieldModeProvider} from "../panels/pane/fieldMode";
import {PaneStateProvider, PaneStateStore} from "../panels/pane/paneState";
import {registerDefaultFieldRenderers} from "./registerDefaultRenderers";
import type {FormLayoutPanel} from "./layout";
import type {FieldResource} from "./types";

registerDefaultFieldRenderers();

const W = { span: 12 };
const field = (id: string, label: string): FieldResource => ({ id, resourceType: "fields", label, answerType: "TEXT", isSystemField: false });
const fields = { "1": field("1", "Nature"), "2": field("2", "Bureau"), "3": field("3", "Archive") };

const panels: FormLayoutPanel[] = [
  {
    name: "general",
    rows: [
      {
        columns: [
          { width: W, isRequired: false, isReadOnly: false, fieldId: 1 },
          { width: W, isRequired: false, isReadOnly: false, fieldId: 2, fieldwork: false },
          { width: W, isRequired: false, isReadOnly: false, fieldId: 3, fieldwork: false },
        ],
      },
    ],
  },
];

let container: HTMLDivElement;
let root: Root;

beforeEach(() => {
  container = document.createElement("div");
  document.body.appendChild(container);
  root = createRoot(container);
});

afterEach(() => {
  act(() => root.unmount());
  container.remove();
  document.body.innerHTML = "";
});

function render(fieldMode: boolean, setFieldwork?: (f: FieldResource, v: boolean) => Promise<void>) {
  act(() => {
    root.render(
      <PaneStateProvider store={new PaneStateStore()}>
        <FieldModeProvider value={fieldMode}>
          <FieldConfigProvider value={setFieldwork ? { configure: vi.fn(), setFieldwork } : undefined}>
            <FormLayoutView
              entity={{ id: "42", answers: {} }}
              entityType="recordingUnit"
              fields={fields}
              panels={panels}
              canEdit
              onSave={vi.fn()}
              onSaved={vi.fn()}
            />
          </FieldConfigProvider>
        </FieldModeProvider>
      </PaneStateProvider>,
    );
  });
}

const link = () => container.querySelector(".sia-hidden-fields button") as HTMLButtonElement | null;

describe("FormLayoutView in field mode", () => {
  it("shows no link, and every field, in office mode", () => {
    render(false);

    expect(link()).toBeNull();
    expect(container.querySelectorAll("[data-field-id]")).toHaveLength(3);
  });

  it("counts the fields it hides at the end of the section", () => {
    render(true);

    expect(container.querySelectorAll("[data-field-id]")).toHaveLength(1);
    expect(link()?.textContent).toContain("2");
  });

  it("opens the section's fields and shows one through its switch", async () => {
    const setFieldwork = vi.fn().mockResolvedValue(undefined);
    render(true, setFieldwork);

    await act(async () => link()!.click());
    const hidden = document.body.querySelector('[data-section="hidden"]')!;
    expect(hidden.querySelectorAll("li")).toHaveLength(2);
    await act(async () => {
      (hidden.querySelector('li[data-id="2"] input[type="checkbox"], li[data-id="2"] [role="switch"]') as HTMLElement).click();
    });

    expect(setFieldwork).toHaveBeenCalledWith(fields["2"], true);
  });

  it("puts the switch back when the field cannot be shown", async () => {
    const setFieldwork = vi.fn().mockRejectedValue(new Error("boom"));
    render(true, setFieldwork);

    await act(async () => link()!.click());
    const hidden = document.body.querySelector('[data-section="hidden"]')!;
    await act(async () => {
      (hidden.querySelector('li[data-id="2"] input[type="checkbox"], li[data-id="2"] [role="switch"]') as HTMLElement).click();
    });

    expect(setFieldwork).toHaveBeenCalledWith(fields["2"], true);
    expect(link()?.textContent).toContain("2");
  });

  it("leaves the switches off for whoever may not configure the project", async () => {
    render(true);

    await act(async () => link()!.click());

    const inputs = [...document.body.querySelectorAll<HTMLInputElement>("[data-section] input")];
    expect(inputs.length).toBeGreaterThan(0);
    expect(inputs.every((input) => input.disabled)).toBe(true);
  });
});
