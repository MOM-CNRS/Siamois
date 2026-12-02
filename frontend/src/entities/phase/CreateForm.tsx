import {TypeOnlyCreateForm} from "../../components/create/TypeOnlyCreateForm";
import type {CreateFormContext} from "../shared/types";
import {createPhase, patchPhaseAnswers} from "./api";
import {t} from "../../i18n";

// PhaseNewUnitForm only requires a type; the title is edited afterwards on the fiche.
export function PhaseCreateForm(ctx: CreateFormContext) {
  return (
    <TypeOnlyCreateForm
      {...ctx}
      entityType="phase"
      title={t("create.newPhase")}
      typesSegment="phase-types"
      create={createPhase}
      patchAnswers={patchPhaseAnswers}
    />
  );
}
