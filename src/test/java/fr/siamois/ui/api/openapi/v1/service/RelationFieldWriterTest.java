package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.form.customfield.CustomFieldRelation;
import fr.siamois.domain.models.relation.RelationDefinition;
import fr.siamois.domain.models.relation.RelationEndKind;
import fr.siamois.domain.models.relation.RelationKind;
import fr.siamois.domain.models.relation.RelationLink;
import fr.siamois.domain.models.relation.RelationSide;
import fr.siamois.domain.services.relation.RelationLinkService;
import fr.siamois.domain.services.relation.RelationRuleService;
import fr.siamois.domain.services.relation.RelationRuleSet;
import fr.siamois.dto.entity.PersonDTO;
import fr.siamois.dto.entity.RecordingUnitDTO;
import fr.siamois.infrastructure.database.repositories.relation.RelationDefinitionRepository;
import fr.siamois.infrastructure.database.repositories.relation.RelationLinkRepository;
import fr.siamois.ui.api.openapi.v1.resource.form.AnswerInput;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RelationFieldWriterTest {

    private static final long FIELD = 500L;
    private static final long PROJECT = 7L;
    private static final long DEFINITION = 10L;

    private final RelationDefinitionRepository definitions = mock(RelationDefinitionRepository.class);
    private final RelationLinkRepository links = mock(RelationLinkRepository.class);
    private final RelationLinkService linkService = mock(RelationLinkService.class);
    private final RelationRuleService ruleService = mock(RelationRuleService.class);
    private final ProjectApiService projectApiService = mock(ProjectApiService.class);

    private final RelationFieldWriter writer = new RelationFieldWriter(definitions, links, linkService, ruleService,
            projectApiService);

    private CustomFieldRelation field;
    private RelationDefinition definition;
    private RecordingUnitDTO owner;
    private final PersonDTO person = new PersonDTO();

    @BeforeEach
    void setUp() {
        field = new CustomFieldRelation();
        field.setId(FIELD);
        definition = new RelationDefinition();
        definition.setId(DEFINITION);
        definition.setKind(RelationKind.COMPLEX);
        definition.setSourceField(field);
        definition.setTargetField(new CustomFieldRelation());
        when(definitions.findByField(FIELD)).thenReturn(Optional.of(definition));
        owner = new RecordingUnitDTO();
        owner.setId(12L);
        when(ruleService.rulesFor(DEFINITION, PROJECT)).thenReturn(RelationRuleSet.none(definition));
        when(projectApiService.requireCaller()).thenReturn(new ProjectApiCaller(person, Set.of(3L), List.of()));
        when(linkService.apply(any(), eq(person), any())).thenReturn(List.of());
    }

    @Test
    void anItemWithoutATypeNeedsTheFieldToAcceptOneKind() {
        AnswerInput input = new AnswerInput(null, null, List.of(57), null);
        assertThatThrownBy(() -> writer.write(field, owner, input, PROJECT))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("resourceType");
    }

    @Test
    void addsALinkFromAValueAsItWasRead() {
        Map<String, Object> value = Map.of("resourceType", "recording-units", "resourceId", "60", "label", "US 60",
                "link", Map.of("qualifier", 812, "uncertain", true));

        writer.write(field, owner, new AnswerInput(null, null, List.of(value), null), PROJECT);

        RelationLinkService.Changes changes = applied();
        assertThat(changes.side()).isEqualTo(RelationSide.SOURCE);
        assertThat(changes.owner()).isEqualTo(new RelationLinkService.End(RelationEndKind.RECORDING_UNIT, 12L));
        assertThat(changes.add()).singleElement().satisfies(a -> {
            assertThat(a.other()).isEqualTo(new RelationLinkService.End(RelationEndKind.RECORDING_UNIT, 60L));
            assertThat(a.qualifier()).isEqualTo(812L);
            assertThat(a.uncertain()).isTrue();
        });
    }

    @Test
    void removesByLinkIdAndByTargetAndUpdatesInPlace() {
        when(links.findAllOfRecord(RelationEndKind.RECORDING_UNIT, 12L)).thenReturn(List.of(
                link(9003L, 12L, 31L)));
        Map<String, Object> byLink = Map.of("link", Map.of("id", 9002));
        Map<String, Object> update = Map.of("link", Map.of("id", 9001, "qualifier", 815));

        writer.write(field, owner, new AnswerInput(null, null, null, List.of(byLink, Map.of("resourceType",
                "recording-units", "resourceId", 31)), List.of(update)), PROJECT);

        RelationLinkService.Changes changes = applied();
        assertThat(changes.removeLinkIds()).containsExactlyInAnyOrder(9002L, 9003L);
        assertThat(changes.update()).singleElement().satisfies(m -> {
            assertThat(m.linkId()).isEqualTo(9001L);
            assertThat(m.qualifierGiven()).isTrue();
            assertThat(m.qualifier()).isEqualTo(815L);
            assertThat(m.uncertain()).isNull();
        });
    }

    @Test
    void anUpdateNeedsTheLinkItModifies() {
        AnswerInput input = new AnswerInput(null, null, null, null, List.of(Map.of("resourceId", 5)));
        assertThatThrownBy(() -> writer.write(field, owner, input, PROJECT))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("link.id");
    }

    @Test
    void theWholeValueKeepsTheLinksItNamesAndRemovesTheOthers() {
        when(links.findAllOfRecord(RelationEndKind.RECORDING_UNIT, 12L)).thenReturn(List.of(
                link(9001L, 12L, 31L), link(9002L, 12L, 32L), link(9003L, 12L, 33L)));
        List<Object> values = List.of(
                Map.of("resourceType", "recording-units", "resourceId", "31", "link", Map.of("id", 9001)),
                Map.of("resourceType", "recording-units", "resourceId", "33"),
                Map.of("resourceType", "recording-units", "resourceId", "40"));

        writer.write(field, owner, new AnswerInput(null, values), PROJECT);

        RelationLinkService.Changes changes = applied();
        assertThat(changes.removeLinkIds()).containsExactly(9002L);
        assertThat(changes.update()).isEmpty();
        assertThat(changes.add()).singleElement().satisfies(a ->
                assertThat(a.other().id()).isEqualTo(40L));
    }

    @Test
    void aSimpleRelationIgnoresAnAdditionItAlreadyHolds() {
        definition.setKind(RelationKind.SIMPLE);
        when(links.findAllOfRecord(RelationEndKind.RECORDING_UNIT, 12L)).thenReturn(List.of(link(9001L, 12L, 31L)));

        writer.write(field, owner, new AnswerInput(null, null, List.of(Map.of("resourceType", "recording-units",
                "resourceId", 31)), null), PROJECT);

        assertThat(applied().add()).isEmpty();
    }

    @Test
    void aRecordNotYetCreatedHasNoRelationToWrite() {
        owner.setId(null);

        AnswerInput input = new AnswerInput(null, null, List.of(57), null);
        assertThatThrownBy(() -> writer.write(field, owner, input, PROJECT))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("déjà créée");
    }

    private RelationLinkService.Changes applied() {
        ArgumentCaptor<RelationLinkService.Changes> captor = ArgumentCaptor.forClass(RelationLinkService.Changes.class);
        verify(linkService).apply(captor.capture(), eq(person), any());
        return captor.getValue();
    }

    private RelationLink link(long id, long sourceId, long targetId) {
        RelationLink link = new RelationLink();
        link.setId(id);
        link.setDefinition(definition);
        link.setSourceKind(RelationEndKind.RECORDING_UNIT);
        link.setSourceId(sourceId);
        link.setTargetKind(RelationEndKind.RECORDING_UNIT);
        link.setTargetId(targetId);
        return link;
    }
}
