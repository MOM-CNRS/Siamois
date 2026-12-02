import {createContext, useContext} from "react";
import type {FieldResource} from "./types";

/**
 * What a field's label menu can ask of the fiche it is in: to open that field in the project's configuration.
 * Absent when the user may not configure the project, or off a fiche of a configurable type.
 */
export interface FieldConfigActions {
  configure: (field: FieldResource) => void;
  /**
   * Hides the field on site, in the form of this fiche's type ("Masquer sur le terrain"). Present only in field
   * mode, where it is about the very fields on screen: office mode shows every field, hidden or not.
   */
  hideOnFieldwork?: (field: FieldResource) => void;
  /**
   * Shows or hides a field on site, from the list at the end of a section ("N champs masqués"). Present, like
   * `hideOnFieldwork`, in field mode only; the promise settles once the change is saved.
   */
  setFieldwork?: (field: FieldResource, fieldwork: boolean) => Promise<void>;
}

const FieldConfigContext = createContext<FieldConfigActions | undefined>(undefined);

export const FieldConfigProvider = FieldConfigContext.Provider;

export function useFieldConfigActions(): FieldConfigActions | undefined {
  return useContext(FieldConfigContext);
}
