package fr.siamois.infrastructure.database.initializer.seeder;

import java.util.List;

public record ImportSpecs(List<InstitutionSeeder.InstitutionSpec> institutions, List<PersonSeeder.PersonSpec> persons,
                          List<SpatialUnitSeeder.SpatialUnitSpecs> spatialUnits,
                          List<ActionUnitSeeder.ActionUnitSpecs> actionUnits,
                          List<RecordingUnitSeeder.RecordingUnitSpecs> recordingUnits,
                          List<SpecimenSeeder.SpecimenSpecs> specimenSpecs,
                          List<PhaseSeeder.PhaseSpecs> phaseSpecs,
                          List<RecordingUnitRelSeeder.RecordingUnitRelDTO> recordingUnitRelSpecs,
                          List<RecordingUnitStratiRelSeeder.RecordingUnitStratiRelDTO> recordingUnitStratiRelSpecs,
                          List<SpatialUnitRelSeeder.SpatialUnitRelDTO> spatialUnitRelSpecs,
                          List<ContainerSeeder.ContainerSpecs> containerSpecs,
                          List<DocumentSeeder.DocumentSpecs> documentSpecs,
                          List<StudySeeder.StudySpecs> studySpecs,
                          List<ProjectFieldValues> fieldValues) {

    /** Specs without containers, documents nor studies. */
    public ImportSpecs(List<InstitutionSeeder.InstitutionSpec> institutions, List<PersonSeeder.PersonSpec> persons,
                       List<SpatialUnitSeeder.SpatialUnitSpecs> spatialUnits,
                       List<ActionUnitSeeder.ActionUnitSpecs> actionUnits,
                       List<RecordingUnitSeeder.RecordingUnitSpecs> recordingUnits,
                       List<SpecimenSeeder.SpecimenSpecs> specimenSpecs,
                       List<PhaseSeeder.PhaseSpecs> phaseSpecs,
                       List<RecordingUnitRelSeeder.RecordingUnitRelDTO> recordingUnitRelSpecs,
                       List<RecordingUnitStratiRelSeeder.RecordingUnitStratiRelDTO> recordingUnitStratiRelSpecs,
                       List<SpatialUnitRelSeeder.SpatialUnitRelDTO> spatialUnitRelSpecs) {
        this(institutions, persons, spatialUnits, actionUnits, recordingUnits, specimenSpecs, phaseSpecs,
                recordingUnitRelSpecs, recordingUnitStratiRelSpecs, spatialUnitRelSpecs, List.of(), List.of(), List.of(), List.of());
    }

}

