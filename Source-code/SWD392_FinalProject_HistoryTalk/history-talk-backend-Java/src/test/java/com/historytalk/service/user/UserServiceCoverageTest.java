package com.historytalk.service.user;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.user.AdminUpdateUserRequest;
import com.historytalk.dto.user.BulkRestoreUsersResponse;
import com.historytalk.dto.user.ChangePasswordRequest;
import com.historytalk.dto.user.UpdateMyProfileRequest;
import com.historytalk.dto.user.UserDashboardResponse;
import com.historytalk.dto.user.UserProfileResponse;
import com.historytalk.entity.enums.AccountStatus;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.Gender;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.mapper.user.UserMapperImpl;
import com.historytalk.repository.MessageRepository;
import com.historytalk.repository.QuestionRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.dashboard.DashboardTokenSummaryProjection;
import com.historytalk.repository.dashboard.DashboardUserTopCharacterProjection;
import com.historytalk.repository.payment.UserTierRepository;
import com.historytalk.service.authentication.RefreshTokenService;
import com.historytalk.service.payment.FeatureAccessService;
import com.historytalk.service.school.token.DailyTokenAllowanceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UserServiceCoverageTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Spy
    private UserMapperImpl userMapper;

    @Mock
    private UserTierRepository userTierRepository;

    @Mock
    private QuizSessionRepository quizSessionRepository;

    @Mock
    private QuestionRepository questionRepository;

    @Mock
    private MessageRepository messageRepository;

    @Mock
    private DailyTokenAllowanceService dailyTokenAllowanceService;

    @Mock
    private FeatureAccessService featureAccessService;

    @InjectMocks
    private UserServiceImpl userService;

    // ─── getMyProfile additional branches ───────────────────────────────────

    @Test
    void getMyProfile_deactivatedUserFromForUpdate_throwsInvalidRequest() {
        UUID uid = UUID.randomUUID();
        User deactivated = User.builder()
                .uid(uid).userName("u").email("u@e.com").role(UserRole.CUSTOMER)
                .deletedAt(LocalDateTime.now(ZoneOffset.UTC)).build();
        when(userRepository.findByIdForUpdate(uid)).thenReturn(Optional.of(deactivated));

        assertThatThrownBy(() -> userService.getMyProfile(uid.toString()))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void getMyProfile_nullTokenAndNullResetAt_addsTierDailyTokens() {
        UUID uid = UUID.randomUUID();
        User user = User.builder()
                .uid(uid).userName("u").email("u@e.com").role(UserRole.CUSTOMER)
                .token(null).lastTokenResetAt(null).build();
        Tier tier = Tier.builder().tierId(UUID.randomUUID()).title("plus").dailyToken(500).build();
        UserTier sub = UserTier.builder().id(UUID.randomUUID()).user(user).tier(tier).isActive(true).build();

        when(userRepository.findByIdForUpdate(uid)).thenReturn(Optional.of(user));
        when(userTierRepository.findCurrentActiveByUid(eq(uid), any())).thenReturn(Optional.of(sub));
        when(userTierRepository.findPaidChainByUid(eq(uid), any())).thenReturn(List.of());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserProfileResponse resp = userService.getMyProfile(uid.toString());

        assertThat(user.getToken()).isEqualTo(500);
        assertThat(user.getLastTokenResetAt()).isNotNull();
        assertThat(resp.getUserName()).isEqualTo("u");
    }

    @Test
    void getMyProfile_noActiveTierAndNullResetAt_updatesResetTimestampWithoutAddingTokens() {
        UUID uid = UUID.randomUUID();
        User user = User.builder()
                .uid(uid).userName("u").email("u@e.com").role(UserRole.CUSTOMER)
                .token(10).lastTokenResetAt(null).build();

        when(userRepository.findByIdForUpdate(uid)).thenReturn(Optional.of(user));
        when(userTierRepository.findCurrentActiveByUid(eq(uid), any())).thenReturn(Optional.empty());
        when(userTierRepository.findPaidChainByUid(eq(uid), any())).thenReturn(List.of());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        userService.getMyProfile(uid.toString());

        assertThat(user.getToken()).isEqualTo(10);
        assertThat(user.getLastTokenResetAt()).isNotNull();
    }

    @Test
    void getMyProfile_schoolTeacher_delegatesToDailyTokenAllowanceService() {
        UUID uid = UUID.randomUUID();
        User teacher = User.builder()
                .uid(uid).userName("gv").email("gv@school.vn").role(UserRole.TEACHER)
                .school(School.builder().id(UUID.randomUUID()).build()).build();

        when(userRepository.findByIdForUpdate(uid)).thenReturn(Optional.of(teacher));
        when(userTierRepository.findCurrentActiveByUid(eq(uid), any())).thenReturn(Optional.empty());
        when(userTierRepository.findPaidChainByUid(eq(uid), any())).thenReturn(List.of());

        userService.getMyProfile(uid.toString());

        verify(dailyTokenAllowanceService).refreshDailyAllowance(teacher);
    }

    // ─── changeMyPassword ───────────────────────────────────────────────────

    @Test
    void changeMyPassword_wrongCurrentPassword_throwsInvalidRequest() {
        UUID uid = UUID.randomUUID();
        User user = User.builder().uid(uid).userName("u").password("encoded-old").role(UserRole.CUSTOMER).build();
        when(userRepository.findById(uid)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "encoded-old")).thenReturn(false);

        ChangePasswordRequest req = ChangePasswordRequest.builder()
                .currentPassword("wrong").newPassword("newpass1").confirmPassword("newpass1").build();

        assertThatThrownBy(() -> userService.changeMyPassword(uid.toString(), req))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void changeMyPassword_confirmMismatch_throwsInvalidRequest() {
        UUID uid = UUID.randomUUID();
        User user = User.builder().uid(uid).userName("u").password("encoded-old").role(UserRole.CUSTOMER).build();
        when(userRepository.findById(uid)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("oldpass", "encoded-old")).thenReturn(true);

        ChangePasswordRequest req = ChangePasswordRequest.builder()
                .currentPassword("oldpass").newPassword("newpass1").confirmPassword("other").build();

        assertThatThrownBy(() -> userService.changeMyPassword(uid.toString(), req))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void changeMyPassword_success_encodesAndRevokesTokens() {
        UUID uid = UUID.randomUUID();
        User user = User.builder()
                .uid(uid).userName("u").password("encoded-old").role(UserRole.CUSTOMER)
                .mustChangePassword(true).build();
        when(userRepository.findById(uid)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("oldpass", "encoded-old")).thenReturn(true);
        when(passwordEncoder.encode("newpass1")).thenReturn("encoded-new");

        ChangePasswordRequest req = ChangePasswordRequest.builder()
                .currentPassword("oldpass").newPassword("newpass1").confirmPassword("newpass1").build();

        userService.changeMyPassword(uid.toString(), req);

        assertThat(user.getPassword()).isEqualTo("encoded-new");
        assertThat(user.getMustChangePassword()).isFalse();
        assertThat(user.getPasswordChangedAt()).isNotNull();
        verify(refreshTokenService).revokeAllUserTokens(uid);
        verify(userRepository).save(user);
    }

    // ─── listUsers, getUserById, adminUpdateUser ────────────────────────────

    @Test
    void listUsers_nonPositivePageAndSize_clampsToDefaults() {
        when(userRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        PaginatedResponse<UserProfileResponse> resp = userService.listUsers(0, 0);

        assertThat(resp.getContent()).isEmpty();
        assertThat(resp.getCurrentPage()).isEqualTo(1);
    }

    @Test
    void getUserById_foundAndNotFound() {
        UUID uid = UUID.randomUUID();
        User user = User.builder().uid(uid).userName("u1").email("u1@e.com").role(UserRole.CUSTOMER).build();
        when(userRepository.findById(uid)).thenReturn(Optional.of(user));

        UserProfileResponse resp = userService.getUserById(uid.toString());
        assertThat(resp.getUserName()).isEqualTo("u1");

        UUID missing = UUID.randomUUID();
        when(userRepository.findById(missing)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> userService.getUserById(missing.toString()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void adminUpdateUser_successAndDuplicateUsernameConflict() {
        UUID uid = UUID.randomUUID();
        User user = User.builder().uid(uid).userName("old_user").email("u@e.com").role(UserRole.CUSTOMER).build();
        when(userRepository.findById(uid)).thenReturn(Optional.of(user));
        when(userRepository.existsByUserNameIgnoreCase("taken_user")).thenReturn(true);

        AdminUpdateUserRequest conflictReq = AdminUpdateUserRequest.builder().userName("taken_user").build();
        assertThatThrownBy(() -> userService.adminUpdateUser(uid.toString(), conflictReq))
                .isInstanceOf(InvalidRequestException.class);

        AdminUpdateUserRequest okReq = AdminUpdateUserRequest.builder()
                .userName("OLD_USER")
                .fullName("  Full Name ")
                .dob(LocalDate.of(2005, 5, 5))
                .gender(Gender.FEMALE)
                .phoneNumber(" 0909 ")
                .address(" HN ")
                .avatarUrl(" https://img ")
                .build();
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserProfileResponse resp = userService.adminUpdateUser(uid.toString(), okReq);
        assertThat(resp.getFullName()).isEqualTo("Full Name");
        assertThat(resp.getGender()).isEqualTo(Gender.FEMALE);
    }

    // ─── restoreUser, restoreUsersBatch, restoreAllUsers ────────────────────

    @Test
    void restoreUser_activeUser_throwsInvalidRequest() {
        UUID uid = UUID.randomUUID();
        User active = User.builder().uid(uid).userName("u").role(UserRole.CUSTOMER).deletedAt(null).build();
        when(userRepository.findById(uid)).thenReturn(Optional.of(active));

        assertThatThrownBy(() -> userService.restoreUser(uid.toString()))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void restoreUser_deactivatedUser_restoresSuccessfully() {
        UUID uid = UUID.randomUUID();
        User deleted = User.builder()
                .uid(uid).userName("u").email("u@e.com").role(UserRole.CUSTOMER)
                .deletedAt(LocalDateTime.now(ZoneOffset.UTC))
                .accountStatus(AccountStatus.DEACTIVATED)
                .deactivatedReason("Admin locked")
                .build();
        when(userRepository.findById(uid)).thenReturn(Optional.of(deleted));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserProfileResponse resp = userService.restoreUser(uid.toString());

        assertThat(deleted.getDeletedAt()).isNull();
        assertThat(deleted.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(deleted.getDeactivatedReason()).isNull();
        assertThat(resp.getUserName()).isEqualTo("u");
    }

    @Test
    void restoreUsersBatch_restoresOnlyDeactivatedAndReportsFailed() {
        UUID delId = UUID.randomUUID();
        UUID actId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();

        User deleted = User.builder().uid(delId).userName("del").deletedAt(LocalDateTime.now(ZoneOffset.UTC))
                .accountStatus(AccountStatus.DEACTIVATED).deactivatedReason("reason").build();
        User active = User.builder().uid(actId).userName("act").deletedAt(null)
                .accountStatus(AccountStatus.ACTIVE).build();

        when(userRepository.findAllById(List.of(delId, actId, missingId))).thenReturn(List.of(deleted, active));

        BulkRestoreUsersResponse resp = userService.restoreUsersBatch(
                List.of(delId.toString(), actId.toString(), missingId.toString()));

        assertThat(resp.getRestoredCount()).isEqualTo(1);
        assertThat(resp.getRestoredUserIds()).containsExactly(delId.toString());
        assertThat(resp.getFailedUserIds()).containsExactlyInAnyOrder(actId.toString(), missingId.toString());
        assertThat(deleted.getDeletedAt()).isNull();
        assertThat(deleted.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
        verify(userRepository).saveAll(List.of(deleted));
    }

    @Test
    void restoreAllUsers_delegatesToRepository() {
        when(userRepository.restoreAllUsers()).thenReturn(7);
        assertThat(userService.restoreAllUsers()).isEqualTo(7);
    }

    // ─── getUserDashboard ───────────────────────────────────────────────────

    @Test
    void getUserDashboard_withQuizzesTierTokensAndTopCharacters() {
        UUID uid = UUID.randomUUID();
        User user = User.builder()
                .uid(uid).userName("learner").email("l@e.com").role(UserRole.CUSTOMER)
                .token(2500).build();
        when(userRepository.findById(uid)).thenReturn(Optional.of(user));

        UUID quiz1Id = UUID.randomUUID();
        UUID quiz2Id = UUID.randomUUID();
        HistoricalContext ctx1 = HistoricalContext.builder().contextId(UUID.randomUUID()).era(EventEra.MEDIEVAL).build();
        Quiz quiz1 = Quiz.builder().quizId(quiz1Id).title("Chien thang Bach Dang").historicalContext(ctx1).build();
        Quiz quiz2 = Quiz.builder().quizId(quiz2Id).title("Cach mang Thang 8").historicalContext(null).build();

        QuizSession s1 = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(quiz1).score(4.0f)
                .endTime(LocalDateTime.now(ZoneOffset.UTC)).build();
        QuizSession s2 = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(quiz2).score(85.0f)
                .endTime(LocalDateTime.now(ZoneOffset.UTC).minusHours(1)).build();
        QuizSession s3 = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(null).score(null)
                .endTime(LocalDateTime.now(ZoneOffset.UTC).minusHours(2)).build();

        when(quizSessionRepository.findCompletedByUserUid(eq(uid), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(s1, s2, s3)));
        when(questionRepository.countActiveByQuizIds(anyCollection()))
                .thenReturn(List.of(new Object[]{quiz1Id, 5L}, new Object[]{quiz2Id, 0L}));

        Tier proTier = Tier.builder().tierId(UUID.randomUUID()).title("pro").build();
        UserTier sub = UserTier.builder().id(UUID.randomUUID()).user(user).tier(proTier).build();
        when(userTierRepository.findCurrentActiveByUid(eq(uid), any())).thenReturn(Optional.of(sub));

        DashboardTokenSummaryProjection tokenSummary = mock(DashboardTokenSummaryProjection.class);
        when(tokenSummary.getPromptTokens()).thenReturn(120L);
        when(tokenSummary.getCompletionTokens()).thenReturn(380L);
        when(tokenSummary.getTotalTokens()).thenReturn(500L);
        when(messageRepository.sumTokensForUser(uid)).thenReturn(tokenSummary);

        DashboardUserTopCharacterProjection char1 = mock(DashboardUserTopCharacterProjection.class);
        when(char1.getCharacterId()).thenReturn("c1");
        when(char1.getName()).thenReturn("Tran Hung Dao");
        when(char1.getMessageCount()).thenReturn(12L);
        when(char1.getTokenUsed()).thenReturn(300L);

        DashboardUserTopCharacterProjection char2 = mock(DashboardUserTopCharacterProjection.class);
        when(char2.getCharacterId()).thenReturn("c2");
        when(char2.getName()).thenReturn(null);
        when(char2.getMessageCount()).thenReturn(null);
        when(char2.getTokenUsed()).thenReturn(null);

        when(messageRepository.findTopCharactersForUser(uid, 3)).thenReturn(List.of(char1, char2));

        UserDashboardResponse resp = userService.getUserDashboard(uid.toString());

        assertThat(resp.getLearning().getTotalQuizzesAttempted()).isEqualTo(3);
        // s1: 4/5 = 80.0, s2: score 85 > qCount(1) => 85.0, s3: null => 0.0 -> avg = 55.0
        assertThat(resp.getLearning().getAverageScorePercentage()).isEqualTo(55.0);
        assertThat(resp.getLearning().getEraDistribution()).containsEntry("MEDIEVAL", 1L);
        assertThat(resp.getLearning().getRecentQuizzes()).hasSize(3);
        assertThat(resp.getLearning().getRecentQuizzes().get(2).getQuizTitle()).isEqualTo("Unknown");

        assertThat(resp.getAiUsage().getCurrentBalance()).isEqualTo(2500);
        assertThat(resp.getAiUsage().getTier()).isEqualTo("pro");
        assertThat(resp.getAiUsage().getTotalTokensUsed()).isEqualTo(500L);
        assertThat(resp.getAiUsage().getPromptTokens()).isEqualTo(120L);
        assertThat(resp.getAiUsage().getCompletionTokens()).isEqualTo(380L);
        assertThat(resp.getAiUsage().getTopCharacters()).hasSize(2);
        assertThat(resp.getAiUsage().getTopCharacters().get(1).getName()).isEqualTo("Unknown Character");
        assertThat(resp.getAiUsage().getTopCharacters().get(1).getMessageCount()).isEqualTo(0L);
    }

    @Test
    void getUserDashboard_emptySessionsAndNullTokenSummary_defaultsGracefully() {
        UUID uid = UUID.randomUUID();
        User user = User.builder().uid(uid).userName("newbie").role(UserRole.CUSTOMER).token(null).build();
        when(userRepository.findById(uid)).thenReturn(Optional.of(user));
        when(quizSessionRepository.findCompletedByUserUid(eq(uid), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        when(userTierRepository.findCurrentActiveByUid(eq(uid), any())).thenReturn(Optional.empty());
        when(messageRepository.sumTokensForUser(uid)).thenReturn(null);
        when(messageRepository.findTopCharactersForUser(uid, 3)).thenReturn(List.of());

        UserDashboardResponse resp = userService.getUserDashboard(uid.toString());

        assertThat(resp.getLearning().getTotalQuizzesAttempted()).isEqualTo(0);
        assertThat(resp.getLearning().getAverageScorePercentage()).isEqualTo(0.0);
        assertThat(resp.getAiUsage().getCurrentBalance()).isEqualTo(0);
        assertThat(resp.getAiUsage().getTier()).isEqualTo("free");
        assertThat(resp.getAiUsage().getTotalTokensUsed()).isEqualTo(0L);
    }
}
