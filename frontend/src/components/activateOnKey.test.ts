import {describe, expect, it, vi} from "vitest";
import type {KeyboardEvent} from "react";
import {activateOnKey} from "./activateOnKey";

function keyEvent(key: string, sameTarget = true) {
  const el = document.createElement("span");
  const child = document.createElement("input");
  return {
    key,
    target: sameTarget ? el : child,
    currentTarget: el,
    preventDefault: vi.fn(),
    stopPropagation: vi.fn(),
  } as unknown as KeyboardEvent<HTMLElement>;
}

describe("activateOnKey", () => {
  it.each(["Enter", " "])("runs the handler on %j and swallows the key", (key) => {
    const handler = vi.fn();
    const e = keyEvent(key);
    activateOnKey(handler)(e);
    expect(handler).toHaveBeenCalledWith(e);
    expect(e.preventDefault).toHaveBeenCalled();
    expect(e.stopPropagation).toHaveBeenCalled();
  });

  it("ignores other keys", () => {
    const handler = vi.fn();
    activateOnKey(handler)(keyEvent("Tab"));
    expect(handler).not.toHaveBeenCalled();
  });

  it("ignores keys pressed on a descendant", () => {
    const handler = vi.fn();
    activateOnKey(handler)(keyEvent("Enter", false));
    expect(handler).not.toHaveBeenCalled();
  });
});
