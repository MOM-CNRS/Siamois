import type {KeyboardEvent} from "react";

/**
 * Keyboard twin of an `onClick` on a non-native element (`role="button"` span, `role="option"`
 * row): Enter or Space runs the same handler, so the control is not mouse-only.
 */
export function activateOnKey<E extends HTMLElement>(
  handler: (event: KeyboardEvent<E>) => void,
): (event: KeyboardEvent<E>) => void {
  return (event) => {
    // A key pressed on a descendant (an input inside the cell) is not an activation of this element.
    if (event.target !== event.currentTarget) return;
    if (event.key !== "Enter" && event.key !== " ") return;
    // Stops here so the table's grid navigation (which also clicks on Enter/Space) doesn't fire twice.
    event.preventDefault();
    event.stopPropagation();
    handler(event);
  };
}
