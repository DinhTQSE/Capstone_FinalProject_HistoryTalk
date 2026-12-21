package com.historytalk.service.historicalContext;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Removing only the battle map of a global context. */
@ExtendWith(MockitoExtension.class)
class HistoricalContextBattleMapDeleteTest {

    private static final String MAP = "{\"version\":1,\"mode\":\"custom\",\"imageUrl\":\"https://cdn/map.png\"}";

    @Mock
    private HistoricalContextRepository contextRepository;
    @Mock
    private AssignmentRepository assignmentRepository;
    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();
    @InjectMocks
    private HistoricalContextServiceImpl service;

    private HistoricalContext context;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "assignmentRepository", assignmentRepository);
        context = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .name("Trận Bạch Đằng")
                .isPublished(true)
                .battleMap(MAP)
                .createdBy(User.builder().uid(UUID.randomUUID()).userName("staff").build())
                .build();
        lenient().when(contextRepository.findById(context.getContextId())).thenReturn(Optional.of(context));
        lenient().when(contextRepository.save(any(HistoricalContext.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void contentAdminClearsTheMapAndKeepsTheContext() {
        var response = service.deleteBattleMap(context.getContextId().toString(), "CONTENT_ADMIN");

        assertThat(context.getBattleMap()).isNull();
        assertThat(response.getBattleMap()).isNull();
        assertThat(response.getName()).isEqualTo("Trận Bạch Đằng");
    }

    @Test
    void refusedWhileAnUncancelledAssignmentUsesTheMap() {
        when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                AssignmentType.BATTLE_MAP_MEMORY, context.getContextId(), AssignmentStatus.CANCELLED)).thenReturn(true);

        assertThatThrownBy(() -> service.deleteBattleMap(context.getContextId().toString(), "CONTENT_ADMIN"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("bài tập");
        assertThat(context.getBattleMap()).isEqualTo(MAP);
        verify(contextRepository, never()).save(any());
    }

    @Test
    void refusedForOtherRolesAndForSchoolContexts() {
        assertThatThrownBy(() -> service.deleteBattleMap(context.getContextId().toString(), "TEACHER"))
                .isInstanceOf(InvalidRequestException.class);

        context.setSchool(School.builder().id(UUID.randomUUID()).build());
        assertThatThrownBy(() -> service.deleteBattleMap(context.getContextId().toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);
        assertThat(context.getBattleMap()).isEqualTo(MAP);
    }
}
