import {afterEach, beforeEach, describe, expect, it, vi} from "vitest";
import {act} from "react";
import {createRoot, type Root} from "react-dom/client";
import {FieldLabel, truncateDefinition, TOOLTIP_DEFINITION_MAX_CHARS} from "./FieldLabel";
import {FieldConfigProvider} from "./fieldConfigContext";
import type {FieldResource} from "./types";

function field(overrides: Partial<FieldResource> = {}): FieldResource {
  return { id: "34", resourceType: "fields", label: "État sanitaire", answerType: "TEXT", isSystemField: false, ...overrides };
}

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
  document.body.querySelectorAll(".p-menu").forEach((menu) => menu.remove());
});

async function openMenu() {
  await act(async () => {
    container.querySelector("button")!.dispatchEvent(new MouseEvent("click", { bubbles: true }));
  });
}

function menuLabels(): string[] {
  return [...document.body.querySelectorAll(".p-menuitem-text")].map((item) => item.textContent ?? "");
}

describe("FieldLabel menu", () => {
  it("offers nothing to open on a field with no thesaurus entry, for a viewer who may not configure", () => {
    act(() => root.render(<FieldLabel field={field()} required={false} />));

    expect(container.querySelector("button")!.getAttribute("aria-haspopup")).toBeNull();
    expect(document.body.querySelector(".p-menu")).toBeNull();
  });

  it("offers the thesaurus entry of a vocabulary field", async () => {
    act(() => root.render(<FieldLabel field={field({ conceptUri: "https://thesaurus.example.org/?idc=1" })} required={false} />));
    await openMenu();

    expect(container.querySelector("button")!.getAttribute("aria-haspopup")).toBe("menu");
    expect(menuLabels()).toHaveLength(1);
  });

  it("offers to configure the field, before the thesaurus entry, to whoever may configure the project", async () => {
    const configure = vi.fn();
    const label = field({ conceptUri: "https://thesaurus.example.org/?idc=1" });
    act(() =>
      root.render(
        <FieldConfigProvider value={{ configure }}>
          <FieldLabel field={label} required />
        </FieldConfigProvider>,
      ),
    );
    await openMenu();

    expect(menuLabels()).toHaveLength(2);
    await act(async () => {
      (document.body.querySelector(".p-menuitem-link") as HTMLElement).click();
    });
    expect(configure).toHaveBeenCalledWith(label);
  });

  it("offers to hide the field in field mode only when the context provides the action", async () => {
    const hideOnFieldwork = vi.fn();
    const label = field();
    act(() =>
      root.render(
        <FieldConfigProvider value={{ configure: vi.fn(), hideOnFieldwork }}>
          <FieldLabel field={label} required={false} />
        </FieldConfigProvider>,
      ),
    );
    await openMenu();

    expect(menuLabels()).toHaveLength(2);
    await act(async () => {
      (document.body.querySelectorAll(".p-menuitem-link")[1] as HTMLElement).click();
    });
    expect(hideOnFieldwork).toHaveBeenCalledWith(label);
  });

  it("offers only the configuration on a field with no thesaurus entry", async () => {
    act(() =>
      root.render(
        <FieldConfigProvider value={{ configure: vi.fn() }}>
          <FieldLabel field={field()} required={false} />
        </FieldConfigProvider>,
      ),
    );
    await openMenu();

    expect(menuLabels()).toHaveLength(1);
  });

  it("offers to remove a measure added to this record alone", async () => {
    const onRemove = vi.fn();
    act(() => root.render(<FieldLabel field={field()} required={false} onRemove={onRemove} />));
    await openMenu();

    expect(menuLabels()).toEqual(["Retirer cette mesure"]);
    await act(async () => {
      (document.body.querySelector(".p-menuitem-link") as HTMLElement).click();
    });
    expect(onRemove).toHaveBeenCalled();
  });
});

describe("truncateDefinition", () => {
  it("keeps a short definition as is", () => {
    expect(truncateDefinition("Texte court.")).toBe("Texte court.");
  });

  it("cuts a long definition and ends it with an ellipsis", () => {
    const cut = truncateDefinition("a".repeat(TOOLTIP_DEFINITION_MAX_CHARS + 50));
    expect(cut).toHaveLength(TOOLTIP_DEFINITION_MAX_CHARS + 1);
    expect(cut.endsWith("…")).toBe(true);
  });
});
