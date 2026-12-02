import {TypeOnlyCreateForm} from "../../components/create/TypeOnlyCreateForm";
import type {CreateFormContext} from "../shared/types";
import {createContainer, patchContainerAnswers} from "./api";
import {t} from "../../i18n";

// ContainerNewUnitForm only requires a type; spatial unit, dimensions and weight are edited
// afterwards on the fiche.
export function ContainerCreateForm(ctx: CreateFormContext) {
  return (
    <TypeOnlyCreateForm
      {...ctx}
      entityType="container"
      title={t("create.newContainer")}
      typesSegment="container-types"
      create={createContainer}
      patchAnswers={patchContainerAnswers}
    />
  );
}
