package com.historytalk.service.school.token;

import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AccountStatus;
import com.historytalk.entity.enums.EnterprisePackage;
import com.historytalk.entity.enums.SchoolStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.school.SchoolRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DailyTokenAllowanceServiceImplTest {

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ClassStudentRepository classStudentRepository;

    @InjectMocks
    private DailyTokenAllowanceServiceImpl dailyTokenAllowanceService;

    private School activeSchool;
    private User activeStudent;

    @BeforeEach
    void setUp() {
        activeSchool = School.builder()
                .id(UUID.randomUUID())
                .name("THPT Chu Văn An")
                .schoolCode("CVA-HN")
                .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                .totalSchoolTokenQuota(5_000_000)
                .unallocatedTokenQuota(100_000)
                .defaultDailyStudentQuota(1_000)
                .subscriptionStartDate(LocalDate.now(ZoneOffset.UTC).minusMonths(1))
                .subscriptionEndDate(LocalDate.now(ZoneOffset.UTC).plusMonths(5))
                .status(SchoolStatus.ACTIVE)
                .build();

        activeStudent = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_hs_1001")
                .fullName("Trần Quốc Dinh")
                .role(UserRole.SCHOOL_STUDENT)
                .accountStatus(AccountStatus.ACTIVE)
                .school(activeSchool)
                .token(400) // 400 unused tokens from yesterday
                .lastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC).minusDays(1))
                .build();
    }

    @Test
    @DisplayName("US-SP7-15: New day resets daily usage counter without withdrawing tokens upfront from school pool")
    void verifyAndPrepareDailyAllowance_FirstCallToday_ResetsCountersWithoutUpfrontPoolDeduction() {
        activeStudent.setDailyTokensUsed(600);
        activeStudent.setDailyBonusTokens(500);
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(Collections.emptyList());

        int available = dailyTokenAllowanceService.verifyAndPrepareDailyAllowance(activeStudent);

        assertEquals(1_000, available);
        assertEquals(0, activeStudent.getDailyTokensUsed());
        assertEquals(0, activeStudent.getDailyBonusTokens());
        assertEquals(1_000, activeStudent.getToken());
        // Pure Shared Pool: school pool remains 100,000 until student actually chats with AI
        assertEquals(100_000, activeSchool.getUnallocatedTokenQuota());
        assertEquals(LocalDate.now(ZoneOffset.UTC), activeStudent.getLastTokenResetAt().toLocalDate());
        verify(schoolRepository, never()).save(activeSchool);
        verify(userRepository).save(activeStudent);
    }

    @Test
    @DisplayName("US-SP7-15 & US-SP7-16: Classroom daily quota override takes precedence over school default")
    void verifyAndPrepareDailyAllowance_ClassroomOverride() {
        Classroom grade12Class = Classroom.builder()
                .id(UUID.randomUUID())
                .className("12A1")
                .dailyTokenQuota(2_500)
                .status("ACTIVE")
                .build();
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(List.of(grade12Class));

        int available = dailyTokenAllowanceService.verifyAndPrepareDailyAllowance(activeStudent);

        assertEquals(2_500, available);
        assertEquals(100_000, activeSchool.getUnallocatedTokenQuota());
    }

    @Test
    @DisplayName("US-SP7-15: recordStudentTokenUsage deducts directly from school shared pool and increments dailyTokensUsed")
    void recordStudentTokenUsage_DeductsDirectlyFromSchoolPool() {
        activeStudent.setDailyTokensUsed(200);
        activeStudent.setDailyBonusTokens(0);
        activeStudent.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(Collections.emptyList());

        int remainingToday = dailyTokenAllowanceService.recordStudentTokenUsage(activeStudent, 150);

        assertEquals(350, activeStudent.getDailyTokensUsed());
        assertEquals(650, remainingToday);
        assertEquals(650, activeStudent.getToken());
        assertEquals(99_850, activeSchool.getUnallocatedTokenQuota());
        verify(schoolRepository).save(activeSchool);
        verify(userRepository).save(activeStudent);
    }

    @Test
    @DisplayName("US-SP7-15: Second call on same day returns remaining daily limit without resetting")
    void verifyAndPrepareDailyAllowance_SameDay_NoReset() {
        activeStudent.setDailyTokensUsed(350);
        activeStudent.setDailyBonusTokens(0);
        activeStudent.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(Collections.emptyList());

        int available = dailyTokenAllowanceService.verifyAndPrepareDailyAllowance(activeStudent);

        assertEquals(650, available);
        verify(schoolRepository, never()).save(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("US-SP7-14: Out of tokens throws AI_QUOTA_EXCEEDED when daily limit or school pool is exhausted")
    void verifyAndPrepareDailyAllowance_Exhausted_ThrowsAiQuotaExceeded() {
        activeStudent.setDailyTokensUsed(1_000);
        activeStudent.setDailyBonusTokens(0);
        activeStudent.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(Collections.emptyList());

        AccessDeniedException ex = assertThrows(AccessDeniedException.class,
                () -> dailyTokenAllowanceService.verifyAndPrepareDailyAllowance(activeStudent));

        assertTrue(ex.getMessage().contains("AI_QUOTA_EXCEEDED"));
    }

    @Test
    @DisplayName("US-SP7-14: Expired school subscription throws SCHOOL_SUBSCRIPTION_EXPIRED")
    void verifyAndPrepareDailyAllowance_ExpiredSchool_ThrowsSubscriptionExpired() {
        activeSchool.setSubscriptionEndDate(LocalDate.now(ZoneOffset.UTC).minusDays(1));

        AccessDeniedException ex = assertThrows(AccessDeniedException.class,
                () -> dailyTokenAllowanceService.verifyAndPrepareDailyAllowance(activeStudent));

        assertTrue(ex.getMessage().contains("SCHOOL_SUBSCRIPTION_EXPIRED"));
        assertEquals(SchoolStatus.EXPIRED, activeSchool.getStatus());
        verify(schoolRepository).save(activeSchool);
    }

    @Test
    @DisplayName("US-SP7-18: Deactivated student account throws ACCOUNT_DEACTIVATED")
    void verifyAndPrepareDailyAllowance_DeactivatedStudent_ThrowsAccountDeactivated() {
        activeStudent.setAccountStatus(AccountStatus.DEACTIVATED);

        AccessDeniedException ex = assertThrows(AccessDeniedException.class,
                () -> dailyTokenAllowanceService.verifyAndPrepareDailyAllowance(activeStudent));

        assertTrue(ex.getMessage().contains("ACCOUNT_DEACTIVATED"));
    }

    @Test
    @DisplayName("US-SP7-15 & US-SP7-17: Teacher gets larger daily quota (default 10,000) and deducts pay-as-you-go from school pool")
    void verifyAndRecordUsage_TeacherGetsLargerDailyQuota() {
        activeSchool.setDefaultDailyTeacherQuota(10_000);
        User teacher = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_gv_01")
                .fullName("Nguyen Thi Mai")
                .role(UserRole.TEACHER)
                .accountStatus(AccountStatus.ACTIVE)
                .school(activeSchool)
                .token(0)
                .dailyTokensUsed(500)
                .lastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC).minusDays(1))
                .build();

        int available = dailyTokenAllowanceService.verifyAndPrepareDailyAllowance(teacher);
        assertEquals(10_000, available);
        assertEquals(0, teacher.getDailyTokensUsed());
        assertEquals(10_000, teacher.getToken());

        int remainingAfterChat = dailyTokenAllowanceService.recordStudentTokenUsage(teacher, 400);
        assertEquals(9_600, remainingAfterChat);
        assertEquals(400, teacher.getDailyTokensUsed());
        assertEquals(99_600, activeSchool.getUnallocatedTokenQuota());
    }

    @Test
    @DisplayName("refreshDailyAllowance: a new day drops yesterday's usage and approved bonus, without throwing")
    void refreshDailyAllowance_NewDay_DropsYesterdayBonus() {
        activeStudent.setDailyTokensUsed(554);
        activeStudent.setDailyBonusTokens(3_100);
        activeStudent.setToken(3_546);
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(Collections.emptyList());

        int available = dailyTokenAllowanceService.refreshDailyAllowance(activeStudent);

        assertEquals(1_000, available);
        assertEquals(1_000, activeStudent.getToken());
        assertEquals(0, activeStudent.getDailyTokensUsed());
        assertEquals(0, activeStudent.getDailyBonusTokens());
        assertFalse(TokenDay.isNewDay(activeStudent.getLastTokenResetAt()));
        verify(userRepository).save(activeStudent);
    }

    @Test
    @DisplayName("refreshDailyAllowance: same day keeps today's bonus and usage")
    void refreshDailyAllowance_SameDay_KeepsBonus() {
        activeStudent.setDailyTokensUsed(200);
        activeStudent.setDailyBonusTokens(500);
        activeStudent.setLastTokenResetAt(LocalDateTime.now(java.time.ZoneOffset.UTC));
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(Collections.emptyList());

        assertEquals(1_300, dailyTokenAllowanceService.refreshDailyAllowance(activeStudent));
        assertEquals(500, activeStudent.getDailyBonusTokens());
    }

    @Test
    @DisplayName("TokenDay rolls over at 00:00 UTC")
    void tokenDay_RollsOverAtUtcMidnight() {
        java.time.ZonedDateTime utcMidnight = TokenDay.today().atStartOfDay(java.time.ZoneOffset.UTC);
        LocalDateTime justBefore = utcMidnight.minusMinutes(1).toLocalDateTime();
        LocalDateTime justAfter = utcMidnight.plusMinutes(1).toLocalDateTime();

        assertTrue(TokenDay.isNewDay(justBefore));
        assertFalse(TokenDay.isNewDay(justAfter));
        assertTrue(TokenDay.isNewDay(null));
    }

    @Test
    @DisplayName("recordStudentTokenUsage caps dailyTokensUsed at effectiveDailyLimit while deducting actual school pool")
    void recordStudentTokenUsage_CapsDailyTokensUsedAtEffectiveDailyLimit_WhileDeductingActualSchoolPool() {
        activeStudent.setDailyTokensUsed(900);
        activeStudent.setDailyBonusTokens(0);
        activeStudent.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(Collections.emptyList());

        int remainingToday = dailyTokenAllowanceService.recordStudentTokenUsage(activeStudent, 424);

        assertEquals(1_000, activeStudent.getDailyTokensUsed());
        assertEquals(0, remainingToday);
        assertEquals(0, activeStudent.getToken());
        assertEquals(99_576, activeSchool.getUnallocatedTokenQuota());
        verify(schoolRepository).save(activeSchool);
        verify(userRepository).save(activeStudent);
    }

    @Test
    @DisplayName("recordStudentTokenUsage resets stale daily usage and bonus before charging on a new token day")
    void recordStudentTokenUsage_OnNewTokenDay_ResetsBeforeAddingUsage() {
        activeStudent.setDailyTokensUsed(800);
        activeStudent.setDailyBonusTokens(500);
        activeStudent.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC).minusDays(1));
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(Collections.emptyList());

        int remainingToday = dailyTokenAllowanceService.recordStudentTokenUsage(activeStudent, 150);

        assertEquals(150, activeStudent.getDailyTokensUsed());
        assertEquals(0, activeStudent.getDailyBonusTokens());
        assertEquals(850, remainingToday);
        assertEquals(850, activeStudent.getToken());
        assertEquals(LocalDate.now(ZoneOffset.UTC), activeStudent.getLastTokenResetAt().toLocalDate());
        assertEquals(99_850, activeSchool.getUnallocatedTokenQuota());
    }

    @Test
    @DisplayName("recordStudentTokenUsage locks User then School rows when available")
    void recordStudentTokenUsage_UsesLockedUserAndSchoolRows() {
        activeStudent.setDailyTokensUsed(100);
        activeStudent.setDailyBonusTokens(0);
        activeStudent.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));
        when(userRepository.findByIdForUpdate(activeStudent.getUid())).thenReturn(Optional.of(activeStudent));
        when(userRepository.findSchoolIdByUid(activeStudent.getUid())).thenReturn(Optional.of(activeSchool.getId()));
        when(schoolRepository.findByIdForUpdate(activeSchool.getId())).thenReturn(Optional.of(activeSchool));
        when(classStudentRepository.findActiveClassroomsByStudentUid(activeStudent.getUid()))
                .thenReturn(Collections.emptyList());

        int remainingToday = dailyTokenAllowanceService.recordStudentTokenUsage(activeStudent, 250);

        assertEquals(350, activeStudent.getDailyTokensUsed());
        assertEquals(650, remainingToday);
        verify(userRepository).findByIdForUpdate(activeStudent.getUid());
        verify(userRepository).findSchoolIdByUid(activeStudent.getUid());
        verify(schoolRepository).findByIdForUpdate(activeSchool.getId());
    }
}
