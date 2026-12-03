import {afterEach, beforeEach, describe, expect, it, type Mock, vi} from "vitest";
import {act} from "react";
import {createRoot, type Root} from "react-dom/client";
import {registerDefaultFieldRenderers} from "../../fields/registerDefaultRenderers";
import {registerFieldRenderer} from "../../fields/registry";
import {ApiError} from "../../api/client";
import {CellEditOverlay, type CellEditOverlayProps, type CellEditTarget} from "./CellEditOverlay";
import type {FieldResource} from "../../fields/types";
import {registerEntityType} from "../../entities/registry";
import type {EntityTypeConfig} from "../../entities/shared/types";
import {EntityNavigationProvider} from "../../panels/pane/entityNavigation";
import {QueryClient, QueryClientProvider} from "@tanstack/react-query";
import {notifySpy} from "../../test/notifySpy";


const { fetchAllValues } = vi.hoisted(() => ({ fetchAllValues: vi.fn() }));
vi.mock("../../fields/multiValues", () => ({ fetchAllValues }));

registerDefaultFieldRenderers();

// Stand-ins for the two "commits immediately" shapes, so a value change can be triggered directly
// instead of by driving PrimeReact's AutoComplete through a real suggestion click. They keep the
// SELECT_ONE_/SELECT_MULTIPLE_ prefixes the overlay branches on.
function picker(pickedValue: unknown) {
  return function PickerRenderer({ onChange }: { onChange: (value: unknown) => void }) {
    return (
      <button type="button" className="test-pick" onClick={() => onChange(pickedValue)}>
        pick
      </button>
    );
  };
}
registerFieldRenderer("SELECT_ONE_TEST", picker("picked"));
// A SELECT_MULTIPLE renderer's onChange carries the whole selection, not the one item picked.
registerFieldRenderer("SELECT_MULTIPLE_TEST", picker(["picked"]));

interface Row {
  id: string;
  oaCode?: string;
  answers?: Record<string, unknown>;
}

const singleSelectField: FieldResource = {
  id: "-118",
  resourceType: "fields",
  label: "Statut",
  answerType: "SELECT_ONE_TEST",
  isSystemField: false,
};

const multiSelectField: FieldResource = {
  id: "-120",
  resourceType: "fields",
  label: "Périodes",
  answerType: "SELECT_MULTIPLE_TEST",
  isSystemField: false,
};

const textField: FieldResource = {
  id: "-109",
  resourceType: "fields",
  label: "Code OA",
  answerType: "TEXT",
  isSystemField: true,
  valueBinding: "oaCode",
};

// jsdom gives every element a zero rect; the exact numbers don't matter to any assertion here,
// only that the overlay is positioned from one.
const ANCHOR = { top: 120, left: 40, width: 200, height: 24 } as DOMRect;

let container: HTMLDivElement;
let root: Root;

async function flush() {
  await act(async () => {
    for (let i = 0; i < 3; i++) {
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
  });
}

beforeEach(() => {
  container = document.createElement("div");
  document.body.appendChild(container);
  root = createRoot(container);
});

afterEach(() => {
  act(() => {
    root.unmount();
  });
  container.remove();
});

// The editor portals to document.body (it is position: fixed over the cell), so every query goes
// through the body, not through `container`.
function overlayEl(): HTMLElement | null {
  return document.body.querySelector(".cell-edit-overlay");
}

function overlayInput(): HTMLInputElement {
  return document.body.querySelector(".cell-edit-overlay input") as HTMLInputElement;
}

function type(input: HTMLInputElement, value: string) {
  const nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value")!.set!;
  nativeSetter.call(input, value);
  input.dispatchEvent(new Event("input", { bubbles: true }));
}

function renderOverlay(opts: {
  target: CellEditTarget<Row> | null;
  onSave?: Mock<CellEditOverlayProps<Row>["onSave"]>;
  onSaved?: Mock<() => void>;
  onClose?: Mock<() => void>;
}) {
  const onSave = opts.onSave ?? vi.fn<CellEditOverlayProps<Row>["onSave"]>().mockResolvedValue(undefined);
  const onSaved = opts.onSaved ?? vi.fn<() => void>();
  const onClose = opts.onClose ?? vi.fn<() => void>();
  act(() => {
    root.render(
      <CellEditOverlay target={opts.target} onSave={onSave} onSaved={onSaved} onClose={onClose} />,
    );
  });
  return { onSave, onSaved, onClose };
}

describe("CellEditOverlay", () => {
  it("renders nothing when there is no target", async () => {
    renderOverlay({ target: null });
    await flush();
    expect(overlayEl()).toBeNull();
  });

  it("seeds the draft from the target row's current value via the field's binding", async () => {
    renderOverlay({ target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR } });
    await flush();

    expect(overlayInput().value).toBe("OA-2024");
  });

  it("shows only the field widget — no label, no Save/Cancel buttons", async () => {
    renderOverlay({ target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR } });
    await flush();

    expect(overlayEl()!.textContent).not.toContain("Code OA");
    expect(overlayEl()!.querySelectorAll("button")).toHaveLength(0);
  });

  it("positions itself over the anchor cell", async () => {
    renderOverlay({ target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR } });
    await flush();

    const style = overlayEl()!.style;
    expect(style.position).toBe("fixed");
    expect(style.top).toBe("120px");
    expect(style.left).toBe("40px");
  });

  it("focuses the field and selects its text on open, so the user can type straight away", async () => {
    renderOverlay({ target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR } });
    await flush();

    const input = overlayInput();
    expect(document.activeElement).toBe(input);
    expect(input.selectionStart).toBe(0);
    expect(input.selectionEnd).toBe("OA-2024".length);
  });

  it("saves on Enter with the row id and an AnswerInput-shaped map keyed by field id, then closes", async () => {
    const { onSave, onSaved, onClose } = renderOverlay({
      target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR },
    });
    await flush();

    const input = overlayInput();
    await act(async () => {
      type(input, "OA-2025");
    });
    await act(async () => {
      input.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
    });
    await flush();

    expect(onSave).toHaveBeenCalledWith("1", { "-109": { value: "OA-2025" } });
    expect(onSaved).toHaveBeenCalledTimes(1);
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("saves when focus leaves the editor (a click elsewhere finishes the edit)", async () => {
    const { onSave, onClose } = renderOverlay({
      target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR },
    });
    await flush();

    await act(async () => {
      type(overlayInput(), "OA-2025");
    });
    await act(async () => {
      document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
    });
    await flush();

    expect(onSave).toHaveBeenCalledWith("1", { "-109": { value: "OA-2025" } });
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("issues no PATCH at all when the value was never changed", async () => {
    const { onSave, onClose } = renderOverlay({
      target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR },
    });
    await flush();

    await act(async () => {
      document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
    });
    await flush();

    expect(onSave).not.toHaveBeenCalled();
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("does not close on a mousedown inside a widget's own portalled popup", async () => {
    // The AutoComplete suggestion list lives in document.body, not inside the editor: treating it
    // as an outside click closed the editor before the click reached the item, so picking a
    // suggestion saved nothing at all.
    const { onSave, onClose } = renderOverlay({
      target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR },
    });
    await flush();

    const popup = document.createElement("div");
    popup.className = "p-autocomplete-panel p-component p-connected-overlay-enter-done";
    const item = document.createElement("li");
    popup.appendChild(item);
    document.body.appendChild(popup);

    await act(async () => {
      item.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
    });
    await flush();

    expect(onClose).not.toHaveBeenCalled();
    expect(onSave).not.toHaveBeenCalled();
    popup.remove();
  });

  it("saves and closes as soon as a single-valued select changes — no Enter needed", async () => {
    const { onSave, onClose } = renderOverlay({
      target: { row: { id: "1" }, field: singleSelectField, anchor: ANCHOR },
    });
    await flush();

    const pick = document.body.querySelector(".test-pick") as HTMLElement;
    await act(async () => {
      pick.dispatchEvent(new MouseEvent("click", { bubbles: true }));
    });
    await flush();

    expect(onSave).toHaveBeenCalledWith("1", { "-118": { value: "picked" } });
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("saves each pick of a multi-valued field but stays open for the next one", async () => {
    const { onSave, onClose } = renderOverlay({
      target: { row: { id: "1" }, field: multiSelectField, anchor: ANCHOR },
    });
    await flush();

    const pick = document.body.querySelector(".test-pick") as HTMLElement;
    await act(async () => {
      pick.dispatchEvent(new MouseEvent("click", { bubbles: true }));
    });
    await flush();

    // One pick is not the whole answer — closing here would force a reopen per value. And it is
    // written as what changed (add/remove), never as a whole list the row may only preview.
    expect(onSave).toHaveBeenCalledWith("1", { "-120": { add: ["picked"], remove: [] } }, ["picked"]);
    expect(onClose).not.toHaveBeenCalled();
    expect(overlayEl()).not.toBeNull();
  });

  // The row only carried a preview (complete=false): the editor loads the whole list first, then
  // writes only what changed — a whole list built from the preview would drop the unseen values.
  it("loads an incomplete multi-valued answer whole before editing it, then writes add/remove", async () => {
    fetchAllValues.mockResolvedValue([{ resourceId: "1" }, { resourceId: "2" }]);
    const preview = { values: [{ resourceId: "1" }], total: 2, complete: false, _links: { values: "/api/v1/x" } };
    const { onSave } = renderOverlay({
      target: { row: { id: "1", answers: { "-120": preview } }, field: multiSelectField, anchor: ANCHOR },
    });
    expect(document.body.querySelector(".cell-edit-overlay-loading")).not.toBeNull();
    await flush();

    expect(fetchAllValues).toHaveBeenCalledWith(preview);
    const pick = document.body.querySelector(".test-pick") as HTMLElement;
    await act(async () => {
      pick.dispatchEvent(new MouseEvent("click", { bubbles: true }));
    });
    await flush();

    expect(onSave).toHaveBeenCalledWith("1", { "-120": { add: ["picked"], remove: ["1", "2"] } }, ["picked"]);
  });

  // The focus is what starts a picker's first search: it must wait for the widget, which only
  // appears once the whole list has loaded.
  it("focuses an incomplete multi-valued answer's widget once its values have loaded", async () => {
    registerFieldRenderer("SELECT_MULTIPLE_INPUT_TEST", () => <input className="test-multi-input" />);
    fetchAllValues.mockResolvedValue([{ resourceId: "1" }, { resourceId: "2" }]);
    const preview = { values: [{ resourceId: "1" }], total: 2, complete: false, _links: { values: "/api/v1/x" } };
    renderOverlay({
      target: {
        row: { id: "1", answers: { "-120": preview } },
        field: { ...multiSelectField, answerType: "SELECT_MULTIPLE_INPUT_TEST" },
        anchor: ANCHOR,
      },
    });
    await flush();

    expect(document.activeElement).toBe(document.body.querySelector(".test-multi-input"));
  });

  // A field that can't be edited opens all the same, showing its value — the first click is
  // always the overlay — and nothing it does is ever saved.
  it("shows a read-only target's value instead of an editor, and never saves", async () => {
    const { onSave, onClose } = renderOverlay({
      target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR, readOnly: true },
    });
    await flush();

    expect(document.body.querySelector(".cell-edit-overlay-readonly")?.textContent).toBe("OA-2024");
    expect(overlayInput()).toBeNull();

    await act(async () => {
      document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
    });
    await flush();
    expect(onSave).not.toHaveBeenCalled();
    expect(onClose).toHaveBeenCalled();
  });

  // The chip must open its fiche before the overlay closes: closing from a capture handler around
  // it would unmount the chip before its own click handler ran.
  it("opens a read-only reference's fiche from its chip, then closes", async () => {
    registerEntityType({ key: "project" } as EntityTypeConfig<unknown, unknown>);
    const openEntity = vi.fn();
    const onClose = vi.fn();
    const projectField: FieldResource = {
      id: "-5",
      resourceType: "fields",
      label: "Projet",
      answerType: "SELECT_ONE_ACTION_UNIT",
      isSystemField: false,
    };
    const row = { id: "1", answers: { "-5": { resourceId: "7", resourceType: "projects", label: "7894" } } };
    act(() => {
      root.render(
        <EntityNavigationProvider value={openEntity}>
          <CellEditOverlay
            target={{ row, field: projectField, anchor: ANCHOR, readOnly: true }}
            onSave={vi.fn()}
            onSaved={vi.fn()}
            onClose={onClose}
          />
        </EntityNavigationProvider>,
      );
    });
    await flush();

    const chip = document.body.querySelector(".cell-edit-overlay .ref-chip-link") as HTMLElement;
    await act(async () => {
      chip.click();
    });

    expect(openEntity).toHaveBeenCalledWith("project", "7");
    expect(onClose).toHaveBeenCalled();
    expect(openEntity.mock.invocationCallOrder[0]).toBeLessThan(onClose.mock.invocationCallOrder[0]);
  });

  it("cancels on Escape without saving", async () => {
    const { onSave, onClose } = renderOverlay({
      target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR },
    });
    await flush();

    await act(async () => {
      type(overlayInput(), "OA-2025");
    });
    await act(async () => {
      overlayEl()!.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
    });

    expect(onSave).not.toHaveBeenCalled();
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("shows the ApiError message inline and does not close on a failed save (e.g. 409 duplicate identifier)", async () => {
    const onSave = vi.fn().mockRejectedValue(new ApiError(409, "Identifiant déjà utilisé"));
    const { onSaved, onClose } = renderOverlay({
      target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR },
      onSave,
    });
    await flush();

    const input = overlayInput();
    await act(async () => {
      type(input, "OA-2025");
    });
    await act(async () => {
      input.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
    });
    await flush();

    expect(notifySpy.error).toHaveBeenCalledWith(expect.stringContaining("Identifiant déjà utilisé"));
    expect(onSaved).not.toHaveBeenCalled();
    expect(onClose).not.toHaveBeenCalled();
  });

  it("closes without resubmitting when the user clicks outside on a value the server refused", async () => {
    const onSave = vi.fn().mockRejectedValue(new ApiError(409, "Identifiant déjà utilisé"));
    const { onClose } = renderOverlay({
      target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR },
      onSave,
    });
    await flush();

    const input = overlayInput();
    await act(async () => {
      type(input, "OA-2025");
    });
    await act(async () => {
      input.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
    });
    await flush();
    expect(onSave).toHaveBeenCalledTimes(1);

    await act(async () => {
      document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
    });
    await flush();

    expect(onSave).toHaveBeenCalledTimes(1);
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("saves again on a click outside when the value was changed after a refusal", async () => {
    const onSave = vi.fn().mockRejectedValueOnce(new ApiError(409, "Identifiant déjà utilisé")).mockResolvedValue(undefined);
    const { onClose } = renderOverlay({
      target: { row: { id: "1", oaCode: "OA-2024" }, field: textField, anchor: ANCHOR },
      onSave,
    });
    await flush();

    const input = overlayInput();
    await act(async () => {
      type(input, "OA-2025");
    });
    await act(async () => {
      input.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
    });
    await flush();
    await act(async () => {
      type(overlayInput(), "OA-2026");
    });
    await act(async () => {
      document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
    });
    await flush();

    expect(onSave).toHaveBeenCalledTimes(2);
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("re-seeds the draft when the target changes without unmounting (single shared overlay instance)", async () => {
    renderOverlay({ target: { row: { id: "1", oaCode: "A" }, field: textField, anchor: ANCHOR } });
    await flush();
    expect(overlayInput().value).toBe("A");

    act(() => {
      root.render(
        <CellEditOverlay
          target={{ row: { id: "2", oaCode: "B" }, field: textField, anchor: ANCHOR }}
          onSave={vi.fn().mockResolvedValue(undefined)}
          onSaved={vi.fn()}
          onClose={vi.fn()}
        />,
      );
    });
    await flush();
    expect(overlayInput().value).toBe("B");
  });

  // PrimeReact's InputNumber only fires onValueChange on blur — after the overlay has already
  // committed on Enter or on the outside mousedown. The number renderers listen to onChange (every
  // keystroke), so the typed value is what gets saved.
  describe("number and measurement fields", () => {
    const integerField: FieldResource = { id: "-200", resourceType: "fields", label: "Nombre", answerType: "INTEGER", isSystemField: false };
    const measurementField: FieldResource = {
      id: "-201",
      resourceType: "fields",
      label: "Longueur",
      answerType: "MEASUREMENT",
      isSystemField: false,
      constraints: { unit: "cm" },
    };

    // Types into PrimeReact's InputNumber the way a user does: it handles digits itself on keydown/
    // keypress, replacing the current selection (the whole value, selected when the overlay opens).
    async function typeNumber(input: HTMLInputElement, digits: string) {
      input.setSelectionRange(0, input.value.length);
      for (const digit of digits) {
        await act(async () => {
          const init = { key: digit, code: `Digit${digit}`, bubbles: true, cancelable: true };
          const down = new KeyboardEvent("keydown", init);
          input.dispatchEvent(down);
          const press = new KeyboardEvent("keypress", init);
          Object.defineProperty(press, "which", { value: digit.charCodeAt(0) });
          Object.defineProperty(press, "keyCode", { value: digit.charCodeAt(0) });
          input.dispatchEvent(press);
        });
      }
    }

    it("saves the typed integer on Enter", async () => {
      const { onSave } = renderOverlay({ target: { row: { id: "1" }, field: integerField, anchor: ANCHOR } });
      await flush();

      const input = overlayInput();
      await typeNumber(input, "42");
      await act(async () => {
        input.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
      });
      await flush();

      expect(onSave).toHaveBeenCalledWith("1", { "-200": { value: 42 } });
    });

    // PrimeReact takes a "-" typed into an empty input for a decimal separator and shows 0 (#828).
    it("saves a typed negative integer on Enter", async () => {
      const { onSave } = renderOverlay({ target: { row: { id: "1" }, field: integerField, anchor: ANCHOR } });
      await flush();

      const input = overlayInput();
      await typeNumber(input, "-42");
      await act(async () => {
        input.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
      });
      await flush();

      expect(onSave).toHaveBeenCalledWith("1", { "-200": { value: -42 } });
    });

    it("replaces the current integer with a negative one typed over it", async () => {
      const row = { id: "1", answers: { "-200": 5 } } as unknown as Row;
      const { onSave } = renderOverlay({ target: { row, field: integerField, anchor: ANCHOR } });
      await flush();

      const input = overlayInput();
      await typeNumber(input, "-7");
      await act(async () => {
        input.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
      });
      await flush();

      expect(onSave).toHaveBeenCalledWith("1", { "-200": { value: -7 } });
    });

    it("refuses the minus sign on a field that does not take negatives", async () => {
      const countField: FieldResource = { ...integerField, constraints: { min: 0 } };
      const { onSave } = renderOverlay({ target: { row: { id: "1" }, field: countField, anchor: ANCHOR } });
      await flush();

      const input = overlayInput();
      await typeNumber(input, "-3");
      await act(async () => {
        input.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
      });
      await flush();

      expect(onSave).toHaveBeenCalledWith("1", { "-200": { value: 3 } });
    });

    it("saves the typed integer when focus leaves the editor", async () => {
      const { onSave } = renderOverlay({ target: { row: { id: "1" }, field: integerField, anchor: ANCHOR } });
      await flush();

      await typeNumber(overlayInput(), "7");
      await act(async () => {
        document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
      });
      await flush();

      expect(onSave).toHaveBeenCalledWith("1", { "-200": { value: 7 } });
    });

    it("saves a measurement with its unit when focus leaves the editor", async () => {
      const { onSave } = renderOverlay({ target: { row: { id: "1" }, field: measurementField, anchor: ANCHOR } });
      await flush();

      await typeNumber(overlayInput(), "12");
      await act(async () => {
        document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
      });
      await flush();

      expect(onSave).toHaveBeenCalledWith("1", { "-201": { value: { numericValue: 12, symbol: "cm", comment: null } } });
    });

    it("saves a negative measurement", async () => {
      const { onSave } = renderOverlay({ target: { row: { id: "1" }, field: measurementField, anchor: ANCHOR } });
      await flush();

      await typeNumber(overlayInput(), "-12");
      await act(async () => {
        document.body.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
      });
      await flush();

      expect(onSave).toHaveBeenCalledWith("1", { "-201": { value: { numericValue: -12, symbol: "cm", comment: null } } });
    });
  });

  describe("a stratigraphic field", () => {
    const stratigraphyField: FieldResource = {
      id: "-329",
      resourceType: "fields",
      label: "Postérieur",
      answerType: "RELATION", relation: { targetTypes: ["recording-units"], qualified: true, configurable: false },
      isSystemField: true,
      valueBinding: "posteriorRelationships",
      readOnly: true,
    };

    it("opens the relationships editor rather than a picker", async () => {
      act(() => {
        root.render(
          <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
            <CellEditOverlay target={{ row: { id: "42", projectId: "7" } as Row, field: stratigraphyField, anchor: ANCHOR }} onSave={vi.fn()} onSaved={vi.fn()} onClose={vi.fn()} />
          </QueryClientProvider>,
        );
      });
      await flush();

      expect(overlayEl()!.querySelector(".sia-strati-editor")).not.toBeNull();
      // Its search opens on a click, not on focus: nothing is listed until the user asks.
      expect(overlayEl()!.querySelector(".sia-inline-picker-list")).toBeNull();
    });
  });
});
