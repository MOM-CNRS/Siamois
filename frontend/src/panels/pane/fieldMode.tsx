import {createContext, type ReactNode, useContext} from "react";

/**
 * Whether the app is in "field" (terrain) mode rather than "office" (bureau) mode —
 * FlowBean.isFieldMode, driven by the switch next to the read/write one in pages/shared/topbar.xhtml.
 *
 * <p>In field mode a form shows only the fields flagged "fieldwork" in their form configuration (the
 * mobile app's view of the form), plus the mandatory ones so that a record can still be completed.
 * Office mode shows every field. Nothing is removed from the data either way: it only decides what is
 * displayed.</p>
 *
 * <p>A context for the same reason as {@link WriteModeProvider}: it never changes within a mount's
 * lifetime — the switch's p:ajax updates "flow", which replaces the mount container, so a toggle
 * remounts React with the new value.</p>
 */
const FieldModeContext = createContext(false);

export function FieldModeProvider({ value, children }: Readonly<{ value: boolean; children: ReactNode }>) {
  return <FieldModeContext.Provider value={value}>{children}</FieldModeContext.Provider>;
}

export function useFieldMode(): boolean {
  return useContext(FieldModeContext);
}
