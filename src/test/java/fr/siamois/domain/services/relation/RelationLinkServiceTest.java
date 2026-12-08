package fr.siamois.domain.services.relation;

import fr.siamois.domain.models.form.config.ConceptState;
import fr.siamois.domain.models.form.config.VocabularyMode;
import fr.siamois.domain.models.form.customfield.vocabulary.CustomFieldSelectOneFromFieldCode;
import fr.siamois.domain.models.relation.RelationDefinition;
import fr.siamois.domain.models.vocabulary.FieldVocabularyConfig;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationKind;
import fr.siamois.domain.models.relation.RelationLink;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.relation.RelationLinkException.Reason;
import fr.siamois.domain.services.relation.RelationLinkService.CreateRequest;
import fr.siamois.domain.services.relation.RelationLinkService.End;
import fr.siamois.domain.services.relation.RelationLinkService.UpdateRequest;
import fr.siamois.domain.services.vocabulary.FieldConfigurationService;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationLinkQueries;
import fr.siamois.infrastructure.database.repositories.relation.RelationLinkRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationRuleExclusionRepository;
import fr.siamois.infrastructure.database.repositories.vocabulary.ConceptRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RelationLinkServiceTest {

    private static final long PROJECT = 7L;
    private static final long INSTITUTION = 3L;
    private static final Set<Long> REACH = Set.of(INSTITUTION);

    private final RelationDefinitionRepository definitionRepository = mock(RelationDefinitionRepository.class);
    private final RelationLinkRepository linkRepository = mock(RelationLinkRepository.class);
    private final RelationLinkQueries linkQueries = mock(RelationLinkQueries.class);
    private final RelationRuleExclusionRepository exclusionRepository = mock(RelationRuleExclusionRepository.class);
    private final RelationRuleResolver ruleResolver = mock(RelationRuleResolver.class);
    private final RelationEndpointResolver endpointResolver = mock(RelationEndpointResolver.class);
    private final RelationWriteAuthorizer authorizer = mock(RelationWriteAuthorizer.class);
    private final ConceptRepository conceptRepository = mock(ConceptRepository.class);
    private final FieldConfigurationService fieldConfigurationService = mock(FieldConfigurationService.class);

    private final RelationLinkService service = new RelationLinkService(definitionRepository, linkRepository,
            linkQueries, exclusionRepository, ruleResolver, endpointResolver, authorizer, conceptRepository,
            fieldConfigurationService);

    private final PersonDTO caller = new PersonDTO();
    private RelationDefinition order;
    private RelationEndpoint us12;
    private RelationEndpoint us5;

    @BeforeEach
    void setUp() {
        caller.setId(1L);
        order = definition(10L, RelationKind.COMPLEX, false);
        us12 = endpoint(RelationEndKind.RECORDING_UNIT, 12L, PROJECT, 100L);
        us5 = endpoint(RelationEndKind.RECORDING_UNIT, 5L, PROJECT, 100L);
        when(authorizer.canEdit(any(), eq(caller))).thenReturn(true);
        when(linkRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(linkRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(conceptRepository.findById(anyLong())).thenAnswer(i -> Optional.of(concept(i.getArgument(0))));
        when(exclusionRepository.findDefinitionsExcluding(anyLong())).thenReturn(List.of());
        rules(order, RelationRuleSet.none(order));
        when(ruleResolver.rulesForInstitution(order, INSTITUTION)).thenReturn(RelationRuleSet.none(order));
    }

    @Test
    void storesALinkEnteredFromTheSourceField() {
        RelationLinkService.Result result = service.create(new CreateRequest(10L, RelationSide.SOURCE,
                end(us12), end(us5), 201L, false), caller, REACH);

        RelationLink link = result.link();
        assertThat(link.getSourceId()).isEqualTo(12L);
        assertThat(link.getTargetId()).isEqualTo(5L);
        assertThat(link.getProjectId()).isEqualTo(PROJECT);
        assertThat(link.getQualifier().getId()).isEqualTo(201L);
        assertThat(link.isSimple()).isFalse();
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void aLinkEnteredFromTheMirrorFieldIsStoredFromTheSourceWithTheQualifierItMirrors() {
        // US 5, "Antérieur à": "est recouverte par US 12" is stored as US 12 "recouvre" US 5.
        rules(order, rules(order, false, false, false, List.of(), Map.of(201L, 301L), List.of()));

        RelationLink link = service.create(new CreateRequest(10L, RelationSide.TARGET, end(us5), end(us12),
                301L, false), caller, REACH).link();

        assertThat(link.getSourceId()).isEqualTo(12L);
        assertThat(link.getTargetId()).isEqualTo(5L);
        assertThat(link.getQualifier().getId()).isEqualTo(201L);
        verify(authorizer).canEdit(us5, caller);
        verify(authorizer).canEdit(us12, caller);
    }

    @Test
    void aSymmetricPairIsStoredInOneOrder() {
        RelationDefinition synchrony = definition(11L, RelationKind.SIMPLE, true);
        rules(synchrony, RelationRuleSet.none(synchrony));

        RelationLink link = service.create(new CreateRequest(11L, RelationSide.SOURCE, end(us12), end(us5),
                null, false), caller, REACH).link();

        assertThat(link.getSourceId()).isEqualTo(5L);
        assertThat(link.getTargetId()).isEqualTo(12L);
        assertThat(link.isSimple()).isTrue();
    }

    @Test
    void refusesALinkFromARecordToItself() {
        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us12), null, false), Reason.SELF_LINK);
    }

    @Test
    void linksTwoProjectsWhenTheRulesOfTheInstitutionAcceptIt() {
        RelationEndpoint elsewhere = endpoint(RelationEndKind.RECORDING_UNIT, 8L, 99L, 100L);
        when(ruleResolver.rulesForInstitution(order, INSTITUTION)).thenReturn(new RelationRuleSet(order, null, true,
                false, false, List.of(), Map.of(), List.of(), true));

        RelationLink link = service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(elsewhere),
                null, false), caller, REACH).link();

        assertThat(link.getProjectId()).isNull();
        assertThat(link.getInstitutionId()).isEqualTo(INSTITUTION);
        // The cycle check reads links of several projects: one lock for the whole institution.
        verify(linkQueries).lockInstitution(INSTITUTION);
        verify(linkQueries, never()).lockProject(anyLong());
    }

    @Test
    void linksARecordToAPlaceWithoutAnyCrossProjectRule() {
        RelationEndpoint place = new RelationEndpoint(RelationEndKind.SPATIAL_UNIT, 40L, new Object(), null,
                concept(100L), INSTITUTION);
        when(endpointResolver.find(RelationEndKind.SPATIAL_UNIT, 40L)).thenReturn(Optional.of(place));

        RelationLink link = service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(place), null,
                false), caller, REACH).link();

        assertThat(link.getProjectId()).isNull();
        assertThat(link.getInstitutionId()).isEqualTo(INSTITUTION);
        assertThat(link.getTargetKind()).isEqualTo(RelationEndKind.SPATIAL_UNIT);
    }

    @Test
    void refusesTwoRecordsOfDifferentInstitutions() {
        RelationEndpoint other = new RelationEndpoint(RelationEndKind.RECORDING_UNIT, 8L, new Object(), 99L,
                concept(100L), 4L);
        when(endpointResolver.find(RelationEndKind.RECORDING_UNIT, 8L)).thenReturn(Optional.of(other));

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(other), null, false),
                Reason.ENDPOINT_NOT_FOUND);
    }

    @Test
    void refusesTwoRecordsOfDifferentProjects() {
        RelationEndpoint elsewhere = endpoint(RelationEndKind.RECORDING_UNIT, 8L, 99L, 100L);

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(elsewhere), null, false),
                Reason.CROSS_PROJECT);
    }

    @Test
    void refusesARecordOutOfTheCallersReach() {
        assertThatThrownBy(() -> service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5),
                null, false), caller, Set.of(999L)))
                .isInstanceOfSatisfying(RelationLinkException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.ENDPOINT_NOT_FOUND));
    }

    @Test
    void refusesWithoutTheRightToEditTheRecord() {
        when(authorizer.canEdit(us12, caller)).thenReturn(false);

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), null, false), Reason.FORBIDDEN);
    }

    @Test
    void theMirrorFieldNeedsTheRightToEditBothRecords() {
        when(authorizer.canEdit(us12, caller)).thenReturn(false);

        assertRefused(new CreateRequest(10L, RelationSide.TARGET, end(us5), end(us12), null, false), Reason.FORBIDDEN);
    }

    @Test
    void refusesAKindOrATypeTheSideDoesNotAccept() {
        RelationEndpoint find = endpoint(RelationEndKind.SPECIMEN, 40L, PROJECT, 100L);
        rules(order, rules(order, false, false, false, List.of(
                new RelationRuleSet.AcceptedKind(RelationSide.TARGET, RelationEndKind.RECORDING_UNIT, 100L)),
                Map.of(), List.of()));

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(find), null, false),
                Reason.KIND_NOT_ALLOWED);
        RelationEndpoint fact = endpoint(RelationEndKind.RECORDING_UNIT, 6L, PROJECT, 101L);
        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(fact), null, false),
                Reason.TYPE_NOT_ALLOWED);
    }

    @Test
    void aSimpleRelationHasNoQualifier() {
        RelationDefinition inclusion = definition(12L, RelationKind.SIMPLE, false);
        rules(inclusion, RelationRuleSet.none(inclusion));

        assertRefused(new CreateRequest(12L, RelationSide.SOURCE, end(us12), end(us5), 201L, false),
                Reason.INVALID_QUALIFIER);
    }

    @Test
    void theQualifierMustBeOfferedByTheQualifierFieldInTheProject() {
        CustomFieldSelectOneFromFieldCode qualifierField = new CustomFieldSelectOneFromFieldCode();
        qualifierField.setId(-331L);
        order.setQualifierField(qualifierField);
        when(fieldConfigurationService.describeVocabulary(qualifierField, PROJECT, null)).thenReturn(
                new FieldVocabularyConfig(null, null, null, null, VocabularyMode.FROZEN, Map.of(201L, ConceptState.ENABLED)));

        service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), 201L, false), caller, REACH);
        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), 202L, false),
                Reason.INVALID_QUALIFIER);
    }

    @Test
    void refusesAQualifiedLinkStoredAlreadyWithTheSameQualifierOnly() {
        when(linkQueries.linkedAs(10L, RelationEndKind.RECORDING_UNIT, 12L, RelationEndKind.RECORDING_UNIT, 5L,
                201L, null)).thenReturn(true);

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), 201L, false), Reason.DUPLICATE);
        assertThat(service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), 202L, false),
                caller, REACH).link().getQualifier().getId()).isEqualTo(202L);
    }

    @Test
    void refusesASimpleLinkStoredAlready() {
        RelationDefinition inclusion = definition(12L, RelationKind.SIMPLE, false);
        rules(inclusion, RelationRuleSet.none(inclusion));
        when(linkQueries.linked(12L, RelationEndKind.RECORDING_UNIT, 12L, RelationEndKind.RECORDING_UNIT, 5L))
                .thenReturn(true);

        assertRefused(new CreateRequest(12L, RelationSide.SOURCE, end(us12), end(us5), null, false), Reason.DUPLICATE);
    }

    @Test
    void aDuplicateWrittenConcurrentlyIsReportedAsADuplicate() {
        when(linkRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_relation_link_simple"));

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), null, false), Reason.DUPLICATE);
    }

    @Test
    void aSingleChoiceSideRefusesASecondLink() {
        rules(order, rules(order, false, true, false, List.of(), Map.of(), List.of()));
        when(linkQueries.countAt(10L, RelationSide.SOURCE, false, RelationEndKind.RECORDING_UNIT, 12L)).thenReturn(1L);

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), null, false),
                Reason.RULE_VIOLATION);
        verify(linkQueries).lockProject(PROJECT);
    }

    @Test
    void aSideWithAMaximumOfThreeTakesThreeLinksAndRefusesAFourth() {
        RelationRuleSet three = new RelationRuleSet(order, null, false, new RelationRuleSet.Limits(0, 3),
                RelationRuleSet.Limits.NONE, List.of(), Map.of(), List.of(), false);
        rules(order, three);
        when(linkQueries.countAt(10L, RelationSide.SOURCE, false, RelationEndKind.RECORDING_UNIT, 12L)).thenReturn(3L);

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), null, false),
                Reason.RULE_VIOLATION);
    }

    @Test
    void aSideBelowItsMaximumTakesAnotherLink_andTheMinimumIsNeverRefused() {
        RelationRuleSet atLeastTwo = new RelationRuleSet(order, null, false, new RelationRuleSet.Limits(2, 3),
                RelationRuleSet.Limits.NONE, List.of(), Map.of(), List.of(), false);
        rules(order, atLeastTwo);
        when(linkQueries.countAt(10L, RelationSide.SOURCE, false, RelationEndKind.RECORDING_UNIT, 12L)).thenReturn(0L);

        service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), null, false), caller, REACH);

        verify(linkRepository).saveAndFlush(any());
    }

    @Test
    void limitsRefuseWhatCannotBeKept() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new RelationRuleSet.Limits(-1, null))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new RelationRuleSet.Limits(0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new RelationRuleSet.Limits(3, 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new RelationRuleSet.Limits(0, 2).full(2)).isTrue();
        assertThat(new RelationRuleSet.Limits(0, 2).full(1)).isFalse();
        assertThat(RelationRuleSet.Limits.NONE.full(1000)).isFalse();
    }

    @Test
    void refusesAPairAlreadyLinkedByAnExclusiveRelation() {
        rules(order, rules(order, false, false, false, List.of(), Map.of(), List.of(11L)));
        when(linkQueries.linkedEitherWay(Set.of(11L), RelationEndKind.RECORDING_UNIT, 12L,
                RelationEndKind.RECORDING_UNIT, 5L)).thenReturn(true);

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), null, false),
                Reason.RULE_VIOLATION);
    }

    @Test
    void anExclusionDeclaredByTheOtherRelationOnlyStillHolds() {
        RelationDefinition synchrony = definition(11L, RelationKind.SIMPLE, true);
        rules(synchrony, rules(synchrony, false, false, false, List.of(), Map.of(), List.of(10L)));
        when(exclusionRepository.findDefinitionsExcluding(10L)).thenReturn(List.of(11L));
        when(linkQueries.linkedEitherWay(Set.of(11L), RelationEndKind.RECORDING_UNIT, 12L,
                RelationEndKind.RECORDING_UNIT, 5L)).thenReturn(true);

        assertRefused(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), null, false),
                Reason.RULE_VIOLATION);
    }

    @Test
    void refusesACycleOfCertainLinksWithItsPath() {
        rules(order, rules(order, true, false, false, List.of(), Map.of(), List.of()));
        // US 5 already leads to US 12 through link 900.
        when(linkQueries.reaches(10L, RelationEndKind.RECORDING_UNIT, 5L, RelationEndKind.RECORDING_UNIT, 12L, true))
                .thenReturn(true);
        when(linkRepository.findOfInstitution(10L, INSTITUTION)).thenReturn(List.of(
                stored(900L, 5L, 12L, false)));

        assertThatThrownBy(() -> service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5),
                null, false), caller, REACH))
                .isInstanceOfSatisfying(RelationLinkException.class, e -> {
                    assertThat(e.getReason()).isEqualTo(Reason.RULE_VIOLATION);
                    assertThat(e.getViolations()).singleElement().satisfies(v -> {
                        assertThat(v.rule()).isEqualTo(RuleViolation.Rule.NO_CYCLE);
                        assertThat(v.linkIds()).containsExactly(900L);
                    });
                });
    }

    @Test
    void aHierarchyLoopIsCheckedThroughEveryHierarchicalDefinition() {
        RelationDefinition contains = definition(12L, RelationKind.SIMPLE, false);
        contains.setHierarchical(true);
        RelationDefinition madeOf = definition(13L, RelationKind.SIMPLE, false);
        madeOf.setHierarchical(true);
        RelationDefinition notAHierarchy = definition(14L, RelationKind.SIMPLE, false);
        when(definitionRepository.findAll()).thenReturn(List.of(contains, madeOf, notAHierarchy, order));
        rules(contains, rules(contains, false, false, false, List.of(), Map.of(), List.of()));
        // 5 leads to 12 only across both definitions: 5 -> 8 by the first, 8 -> 12 by the second.
        when(linkQueries.reachedFromUpward(eq(Set.of(12L, 13L)), eq(RelationEndKind.RECORDING_UNIT), eq(12L),
                eq(RelationEndKind.RECORDING_UNIT), eq(5L), eq(true))).thenReturn(true);
        when(linkRepository.findOfInstitution(12L, INSTITUTION)).thenReturn(List.of(stored(900L, 5L, 8L, false)));
        when(linkRepository.findOfInstitution(13L, INSTITUTION)).thenReturn(List.of(
                stored(901L, 8L, 12L, false), stored(902L, 8L, 99L, true)));

        assertThatThrownBy(() -> service.create(new CreateRequest(12L, RelationSide.SOURCE, end(us12), end(us5),
                null, false), caller, REACH))
                .isInstanceOfSatisfying(RelationLinkException.class, e -> {
                    assertThat(e.getReason()).isEqualTo(Reason.RULE_VIOLATION);
                    assertThat(e.getViolations()).singleElement().satisfies(v -> {
                        assertThat(v.rule()).isEqualTo(RuleViolation.Rule.NO_CYCLE);
                        assertThat(v.linkIds()).containsExactly(900L, 901L);
                    });
                });
    }

    @Test
    void aHierarchyLoopThroughAnUncertainLinkIsOnlyAWarning() {
        RelationDefinition contains = definition(12L, RelationKind.SIMPLE, false);
        contains.setHierarchical(true);
        when(definitionRepository.findAll()).thenReturn(List.of(contains));
        rules(contains, rules(contains, false, false, false, List.of(), Map.of(), List.of()));
        when(linkQueries.reachedFromUpward(eq(Set.of(12L)), eq(RelationEndKind.RECORDING_UNIT), eq(12L),
                eq(RelationEndKind.RECORDING_UNIT), eq(5L), eq(false))).thenReturn(true);
        when(linkRepository.findOfInstitution(12L, INSTITUTION)).thenReturn(List.of(stored(900L, 5L, 12L, true)));

        RelationLinkService.Result result = service.create(new CreateRequest(12L, RelationSide.SOURCE, end(us12),
                end(us5), null, false), caller, REACH);

        assertThat(result.warnings()).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo(RuleViolation.Rule.NO_CYCLE);
            assertThat(v.blocking()).isFalse();
            assertThat(v.linkIds()).containsExactly(900L);
        });
    }

    @Test
    void aCycleThroughAnUncertainLinkIsOnlyAWarning() {
        rules(order, rules(order, true, false, false, List.of(), Map.of(), List.of()));
        when(linkQueries.reaches(10L, RelationEndKind.RECORDING_UNIT, 5L, RelationEndKind.RECORDING_UNIT, 12L, false))
                .thenReturn(true);
        when(linkRepository.findOfInstitution(10L, INSTITUTION)).thenReturn(List.of(stored(900L, 5L, 12L, true)));

        RelationLinkService.Result result = service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12),
                end(us5), null, false), caller, REACH);

        assertThat(result.warnings()).singleElement().satisfies(v -> {
            assertThat(v.blocking()).isFalse();
            assertThat(v.linkIds()).containsExactly(900L);
        });
    }

    @Test
    void anUncertainNewLinkClosingACycleIsOnlyAWarning() {
        rules(order, rules(order, true, false, false, List.of(), Map.of(), List.of()));
        when(linkQueries.reaches(eq(10L), any(), eq(5L), any(), eq(12L), anyBoolean())).thenReturn(true);

        RelationLinkService.Result result = service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12),
                end(us5), null, true), caller, REACH);

        assertThat(result.warnings()).hasSize(1);
        assertThat(result.link().isUncertain()).isTrue();
    }

    @Test
    void writesWithoutARuleThatReadsOtherLinksTakeNoLock() {
        service.create(new CreateRequest(10L, RelationSide.SOURCE, end(us12), end(us5), null, false), caller, REACH);

        verify(linkQueries, never()).lockProject(anyLong());
    }

    @Test
    void makingAnUncertainLinkCertainRefusesTheCycleItCloses() {
        rules(order, rules(order, true, false, false, List.of(), Map.of(), List.of()));
        RelationLink link = stored(901L, 12L, 5L, true);
        when(linkRepository.findById(901L)).thenReturn(Optional.of(link));
        when(linkQueries.reaches(10L, RelationEndKind.RECORDING_UNIT, 5L, RelationEndKind.RECORDING_UNIT, 12L, true))
                .thenReturn(true);

        assertThatThrownBy(() -> service.update(901L, new UpdateRequest(RelationSide.SOURCE, null, false), caller,
                REACH)).isInstanceOfSatisfying(RelationLinkException.class,
                e -> assertThat(e.getReason()).isEqualTo(Reason.RULE_VIOLATION));
        verify(linkQueries).lockProject(PROJECT);
    }

    @Test
    void updatingTheQualifierFromTheMirrorFieldStoresTheQualifierItMirrors() {
        rules(order, rules(order, false, false, false, List.of(), Map.of(201L, 301L), List.of()));
        RelationLink link = stored(901L, 12L, 5L, false);
        when(linkRepository.findById(901L)).thenReturn(Optional.of(link));

        service.update(901L, new UpdateRequest(RelationSide.TARGET, 301L, false), caller, REACH);

        ArgumentCaptor<RelationLink> saved = ArgumentCaptor.forClass(RelationLink.class);
        verify(linkRepository).save(saved.capture());
        assertThat(saved.getValue().getQualifier().getId()).isEqualTo(201L);
    }

    @Test
    void applyingChangesRemovesThenUpdatesThenAdds() {
        RelationLink toRemove = stored(900L, 12L, 7L, false);
        RelationLink toUpdate = stored(901L, 12L, 5L, true);
        toUpdate.setQualifier(concept(201L));
        when(linkRepository.findById(900L)).thenReturn(Optional.of(toRemove));
        when(linkRepository.findById(901L)).thenReturn(Optional.of(toUpdate));
        endpoint(RelationEndKind.RECORDING_UNIT, 7L, PROJECT, 100L);
        RelationEndpoint us30 = endpoint(RelationEndKind.RECORDING_UNIT, 30L, PROJECT, 100L);

        // The update names neither a qualifier nor an uncertainty: the link keeps both.
        var warnings = service.apply(new RelationLinkService.Changes(10L, RelationSide.SOURCE, end(us12),
                List.of(new RelationLinkService.Addition(end(us30), 202L, false)),
                List.of(new RelationLinkService.Modification(901L, false, null, null)), List.of(900L)), caller, REACH);

        assertThat(warnings).isEmpty();
        verify(linkRepository).delete(toRemove);
        assertThat(toUpdate.getQualifier().getId()).isEqualTo(201L);
        assertThat(toUpdate.isUncertain()).isTrue();
        ArgumentCaptor<RelationLink> created = ArgumentCaptor.forClass(RelationLink.class);
        verify(linkRepository).saveAndFlush(created.capture());
        assertThat(created.getValue().getTargetId()).isEqualTo(30L);
        assertThat(created.getValue().getQualifier().getId()).isEqualTo(202L);
        org.mockito.InOrder writes = org.mockito.Mockito.inOrder(linkRepository);
        writes.verify(linkRepository).delete(toRemove);
        writes.verify(linkRepository).saveAndFlush(any());
    }

    @Test
    void anUpdateReadsAKeptQualifierAsTheEditedSideShowsIt() {
        rules(order, rules(order, false, false, false, List.of(), Map.of(201L, 301L), List.of()));
        RelationLink link = stored(901L, 12L, 5L, false);
        link.setQualifier(concept(201L));
        when(linkRepository.findById(901L)).thenReturn(Optional.of(link));

        // From the target ("Antérieur à"), the stored 201 is read 301: leaving it out must not rewrite it.
        service.apply(new RelationLinkService.Changes(10L, RelationSide.TARGET, end(us5), List.of(),
                List.of(new RelationLinkService.Modification(901L, false, null, true)), List.of()), caller, REACH);

        assertThat(link.getQualifier().getId()).isEqualTo(201L);
        assertThat(link.isUncertain()).isTrue();
    }

    @Test
    void deletingASymmetricLinkTakesTheRightToEditEitherRecord() {
        RelationDefinition synchrony = definition(11L, RelationKind.SIMPLE, true);
        RelationLink link = stored(902L, 5L, 12L, false);
        link.setDefinition(synchrony);
        when(linkRepository.findById(902L)).thenReturn(Optional.of(link));
        when(authorizer.canEdit(us5, caller)).thenReturn(false);

        service.delete(902L, RelationSide.SOURCE, caller, REACH);

        verify(linkRepository).delete(link);
    }

    // ---- helpers ----

    private void assertRefused(CreateRequest request, Reason reason) {
        assertThatThrownBy(() -> service.create(request, caller, REACH))
                .isInstanceOfSatisfying(RelationLinkException.class, e -> assertThat(e.getReason()).isEqualTo(reason));
    }

    private RelationDefinition definition(long id, RelationKind kind, boolean symmetric) {
        RelationDefinition definition = new RelationDefinition();
        definition.setId(id);
        definition.setKind(kind);
        definition.setSymmetric(symmetric);
        when(definitionRepository.findById(id)).thenReturn(Optional.of(definition));
        return definition;
    }

    private void rules(RelationDefinition definition, RelationRuleSet rules) {
        when(ruleResolver.rulesFor(definition, PROJECT)).thenReturn(rules);
    }

    private static RelationRuleSet rules(RelationDefinition definition, boolean noCycle, boolean sourceUnique,
                                         boolean targetUnique, List<RelationRuleSet.AcceptedKind> kinds,
                                         Map<Long, Long> mirrors, List<Long> excluded) {
        return new RelationRuleSet(definition, null, noCycle, sourceUnique, targetUnique, kinds, mirrors, excluded);
    }

    private RelationEndpoint endpoint(RelationEndKind kind, long id, long project, long typeId) {
        RelationEndpoint endpoint = new RelationEndpoint(kind, id, new Object(), project, concept(typeId), INSTITUTION);
        when(endpointResolver.find(kind, id)).thenReturn(Optional.of(endpoint));
        return endpoint;
    }

    private static End end(RelationEndpoint endpoint) {
        return new End(endpoint.kind(), endpoint.id());
    }

    private RelationLink stored(long id, long sourceId, long targetId, boolean uncertain) {
        RelationLink link = new RelationLink();
        link.setId(id);
        link.setDefinition(order);
        link.setProjectId(PROJECT);
        link.setInstitutionId(INSTITUTION);
        link.setSourceKind(RelationEndKind.RECORDING_UNIT);
        link.setSourceId(sourceId);
        link.setTargetKind(RelationEndKind.RECORDING_UNIT);
        link.setTargetId(targetId);
        link.setUncertain(uncertain);
        return link;
    }

    private static Concept concept(long id) {
        Concept concept = new Concept();
        concept.setId(id);
        return concept;
    }
}
