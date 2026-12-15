package com.historytalk.service.authentication;

import com.historytalk.dto.authentication.LoginRequest;
import com.historytalk.dto.authentication.LoginResponse;
import com.historytalk.dto.authentication.RefreshTokenResponse;
import com.historytalk.dto.authentication.RegisterRequest;
import com.historytalk.dto.authentication.RegisterResponse;
import com.historytalk.dto.authentication.RegisterStaffRequest;
import com.historytalk.dto.authentication.RegisterStaffResponse;
import com.historytalk.entity.enums.AccountStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.exception.UnauthorizedException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.payment.TierRepository;
import com.historytalk.repository.payment.UserTierRepository;
import com.historytalk.service.notification.EmailVerificationService;
import com.historytalk.service.notification.PasswordResetEmailService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceCoverageTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private TierRepository tierRepository;

    @Mock
    private UserTierRepository userTierRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtService jwtService;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private PasswordResetEmailService passwordResetEmailService;

    @Mock
    private EmailVerificationService emailVerificationService;

    @Mock
    private EntityManager entityManager;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                userRepository,
                tierRepository,
                userTierRepository,
                passwordEncoder,
                authenticationManager,
                jwtService,
                refreshTokenService,
                passwordResetEmailService,
                emailVerificationService
        );
        ReflectionTestUtils.setField(authService, "entityManager", entityManager);
        ReflectionTestUtils.setField(authService, "passwordResetTokenExpirationMinutes", 30L);
        ReflectionTestUtils.setField(authService, "emailVerificationTokenExpirationMinutes", 30L);
        ReflectionTestUtils.setField(authService, "emailVerificationResendCooldownSeconds", 60L);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    // ─── register additional branches ───────────────────────────────────────

    @Test
    void register_passwordMismatch_throwsIllegalArgument() {
        RegisterRequest req = new RegisterRequest("u", "u@e.com", "pass1234", "other123");
        assertThatThrownBy(() -> authService.register(req))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void register_existingVerifiedEmail_throwsInvalidRequest() {
        User existing = buildUser("old", "u@e.com", UserRole.CUSTOMER);
        existing.setEmailVerified(true);
        when(userRepository.findByEmailIgnoreCase("u@e.com")).thenReturn(Optional.of(existing));

        RegisterRequest req = new RegisterRequest("newname", "u@e.com", "pass1234", "pass1234");
        assertThatThrownBy(() -> authService.register(req))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void register_existingUnverifiedEmail_usernameConflict_throwsInvalidRequest() {
        User existing = buildUser("oldname", "u@e.com", UserRole.CUSTOMER);
        existing.setEmailVerified(false);
        when(userRepository.findByEmailIgnoreCase("u@e.com")).thenReturn(Optional.of(existing));
        when(userRepository.existsByUserNameIgnoreCase("takenname")).thenReturn(true);

        RegisterRequest req = new RegisterRequest("takenname", "u@e.com", "pass1234", "pass1234");
        assertThatThrownBy(() -> authService.register(req))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void register_existingUnverifiedEmail_updatesAndResendsVerification() {
        User existing = buildUser("oldname", "u@e.com", UserRole.CUSTOMER);
        existing.setEmailVerified(false);
        when(userRepository.findByEmailIgnoreCase("u@e.com")).thenReturn(Optional.of(existing));
        when(userRepository.existsByUserNameIgnoreCase("freshname")).thenReturn(false);
        when(passwordEncoder.encode("pass1234")).thenReturn("enc");
        when(userRepository.save(existing)).thenReturn(existing);
        doThrow(new RuntimeException("mail down"))
                .when(emailVerificationService).sendVerificationEmail(anyString(), anyString(), anyString());

        RegisterRequest req = new RegisterRequest("freshname", "U@E.COM", "pass1234", "pass1234");
        RegisterResponse resp = authService.register(req);

        assertThat(resp.getUserName()).isEqualTo("freshname");
        assertThat(resp.getEmailVerified()).isFalse();
        verify(userRepository).save(existing);
    }

    @Test
    void register_newEmailWithDuplicateUsername_throwsInvalidRequest() {
        when(userRepository.findByEmailIgnoreCase("new@e.com")).thenReturn(Optional.empty());
        when(userRepository.existsByUserNameIgnoreCase("dup")).thenReturn(true);

        RegisterRequest req = new RegisterRequest("dup", "new@e.com", "pass1234", "pass1234");
        assertThatThrownBy(() -> authService.register(req))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void register_withActiveTransactionSynchronization_sendsEmailAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        when(userRepository.findByEmailIgnoreCase("tx@e.com")).thenReturn(Optional.empty());
        when(userRepository.existsByUserNameIgnoreCase("txuser")).thenReturn(false);
        when(tierRepository.findByCodeAndIsActiveTrueAndDeletedAtIsNull("FREE")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("pass1234")).thenReturn("enc");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setUid(UUID.randomUUID());
            return u;
        });

        authService.register(new RegisterRequest("txuser", "tx@e.com", "pass1234", "pass1234"));
        verify(emailVerificationService, never()).sendVerificationEmail(anyString(), anyString(), anyString());

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        verify(emailVerificationService).sendVerificationEmail(eq("tx@e.com"), eq("txuser"), anyString());
    }

    // ─── login additional branches ──────────────────────────────────────────

    @Test
    void login_success_returnsTokensAndClaims() {
        User user = buildUser("john", "john@e.com", UserRole.CUSTOMER);
        user.setEmailVerified(true);
        user.setMustChangePassword(true);

        when(userRepository.findByEmailIgnoreCase("john@e.com")).thenReturn(Optional.of(user));
        when(jwtService.generateAccessToken(eq("john@e.com"), anyMap())).thenReturn("access-jwt");
        when(jwtService.getAccessTokenExpirationMs()).thenReturn(3600_000L);
        when(refreshTokenService.createRefreshToken(user, null, null)).thenReturn("refresh-tok");
        when(refreshTokenService.getRefreshTokenExpirationMs()).thenReturn(86400_000L);

        LoginResponse resp = authService.login(new LoginRequest("john@e.com", "secret"));

        assertThat(resp.getAccessToken()).isEqualTo("access-jwt");
        assertThat(resp.getRefreshToken()).isEqualTo("refresh-tok");
        assertThat(resp.getTokenType()).isEqualTo("Bearer");
        assertThat(resp.getUid()).isEqualTo(user.getUid().toString());
        assertThat(resp.getRole()).isEqualTo("CUSTOMER");
        assertThat(resp.isMustChangePassword()).isTrue();
    }

    @Test
    void login_badCredentials_throwsUnauthorized() {
        doThrow(new BadCredentialsException("bad")).when(authenticationManager).authenticate(any());
        assertThatThrownBy(() -> authService.login(new LoginRequest("a@e.com", "wrong")))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void login_lockedException_throwsAccountDeactivated() {
        doThrow(new LockedException("locked")).when(authenticationManager).authenticate(any());
        assertThatThrownBy(() -> authService.login(new LoginRequest("a@e.com", "pass")))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("ACCOUNT_DEACTIVATED");
    }

    @Test
    void login_userNotFoundAfterAuth_throwsUnauthorized() {
        when(userRepository.findByEmailIgnoreCase("ghost@e.com")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> authService.login(new LoginRequest("ghost@e.com", "pass")))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void login_deactivatedUserStatus_throwsAccountDeactivated() {
        User user = buildUser("deact", "deact@e.com", UserRole.CUSTOMER);
        user.setEmailVerified(true);
        user.setAccountStatus(AccountStatus.DEACTIVATED);
        when(userRepository.findByEmailIgnoreCase("deact@e.com")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.login(new LoginRequest("deact@e.com", "pass")))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("ACCOUNT_DEACTIVATED");
    }

    // ─── forgotPassword / resetPassword / verifyEmail / resendVerification ──

    @Test
    void forgotPassword_blankEmail_doesNothing() {
        authService.forgotPassword("   ");
        verify(userRepository, never()).findByEmailIgnoreCase(anyString());
    }

    @Test
    void forgotPassword_withActiveTransactionSynchronization_sendsEmailAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        User user = buildUser("u", "u@e.com", UserRole.CUSTOMER);
        when(userRepository.findByEmailIgnoreCase("u@e.com")).thenReturn(Optional.of(user));

        authService.forgotPassword("u@e.com");
        verify(passwordResetEmailService, never()).sendPasswordResetEmail(anyString(), anyString(), anyString());

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        verify(passwordResetEmailService).sendPasswordResetEmail(eq("u@e.com"), eq("u"), anyString());
    }

    @Test
    void resetPassword_blankNewPassword_throwsInvalidRequest() {
        assertThatThrownBy(() -> authService.resetPassword("tok", "   ", "   "))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void verifyEmail_blankOrUnknownOrDeleted_throwsUnauthorized() {
        assertThatThrownBy(() -> authService.verifyEmail("  "))
                .isInstanceOf(UnauthorizedException.class);

        when(userRepository.findByEmailVerificationTokenHash(anyString())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> authService.verifyEmail("unknown"))
                .isInstanceOf(UnauthorizedException.class);

        User deleted = buildUser("u", "u@e.com", UserRole.CUSTOMER);
        deleted.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        when(userRepository.findByEmailVerificationTokenHash(anyString())).thenReturn(Optional.of(deleted));
        assertThatThrownBy(() -> authService.verifyEmail("tok"))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void resendVerificationEmail_allBranches() {
        assertThatThrownBy(() -> authService.resendVerificationEmail("  "))
                .isInstanceOf(InvalidRequestException.class);

        when(userRepository.findByEmailIgnoreCase("missing@e.com")).thenReturn(Optional.empty());
        authService.resendVerificationEmail("missing@e.com");

        User verified = buildUser("v", "v@e.com", UserRole.CUSTOMER);
        verified.setEmailVerified(true);
        when(userRepository.findByEmailIgnoreCase("v@e.com")).thenReturn(Optional.of(verified));
        authService.resendVerificationEmail("v@e.com");
        verify(emailVerificationService, never()).sendVerificationEmail(anyString(), anyString(), anyString());

        User unverified = buildUser("uv", "uv@e.com", UserRole.CUSTOMER);
        unverified.setEmailVerified(false);
        unverified.setEmailVerificationSentAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5));
        when(userRepository.findByEmailIgnoreCase("uv@e.com")).thenReturn(Optional.of(unverified));
        authService.resendVerificationEmail("uv@e.com");
        verify(userRepository).save(unverified);
        verify(emailVerificationService).sendVerificationEmail(eq("uv@e.com"), eq("uv"), anyString());
    }

    // ─── refreshToken, logout, logoutAll ────────────────────────────────────

    @Test
    void refreshToken_delegatesToRefreshTokenService() {
        RefreshTokenResponse expected = RefreshTokenResponse.builder().accessToken("new-access").build();
        when(refreshTokenService.rotateRefreshToken("rt", null, null)).thenReturn(expected);

        assertThat(authService.refreshToken("rt")).isSameAs(expected);
    }

    @Test
    void logout_withAndWithoutRefreshToken() {
        authService.logout("Bearer abc");
        verify(refreshTokenService, never()).revokeToken(anyString());

        authService.logout("Bearer abc", "rt-123");
        verify(refreshTokenService).revokeToken("rt-123");
    }

    @Test
    void logoutAll_userNotFound_throwsResourceNotFound() {
        UUID uid = UUID.randomUUID();
        when(userRepository.findById(uid)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.logoutAll(uid.toString()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ─── registerStaff ──────────────────────────────────────────────────────

    @Test
    void registerStaff_validationErrorsAndSuccessPaths() {
        // Password mismatch
        RegisterStaffRequest mismatch = RegisterStaffRequest.builder()
                .userName("st1").email("st1@e.com").password("Pass1234").confirmPassword("Other123").role("STAFF").build();
        assertThatThrownBy(() -> authService.registerStaff(mismatch))
                .isInstanceOf(InvalidRequestException.class);

        // Email conflict
        when(userRepository.existsByEmailIgnoreCase("dup@e.com")).thenReturn(true);
        RegisterStaffRequest dupEmail = RegisterStaffRequest.builder()
                .userName("st1").email("dup@e.com").password("Pass1234").confirmPassword("Pass1234").role("STAFF").build();
        assertThatThrownBy(() -> authService.registerStaff(dupEmail))
                .isInstanceOf(DataConflictException.class);

        // Username conflict
        when(userRepository.existsByEmailIgnoreCase("ok@e.com")).thenReturn(false);
        when(userRepository.existsByUserNameIgnoreCase("dupuser")).thenReturn(true);
        RegisterStaffRequest dupUser = RegisterStaffRequest.builder()
                .userName("dupuser").email("ok@e.com").password("Pass1234").confirmPassword("Pass1234").role("STAFF").build();
        assertThatThrownBy(() -> authService.registerStaff(dupUser))
                .isInstanceOf(DataConflictException.class);

        // Blank role
        when(userRepository.existsByUserNameIgnoreCase("okuser")).thenReturn(false);
        RegisterStaffRequest blankRole = RegisterStaffRequest.builder()
                .userName("okuser").email("ok@e.com").password("Pass1234").confirmPassword("Pass1234").role("  ").build();
        assertThatThrownBy(() -> authService.registerStaff(blankRole))
                .isInstanceOf(InvalidRequestException.class);

        // Invalid role
        RegisterStaffRequest badRole = RegisterStaffRequest.builder()
                .userName("okuser").email("ok@e.com").password("Pass1234").confirmPassword("Pass1234").role("UNKNOWN_ROLE").build();
        assertThatThrownBy(() -> authService.registerStaff(badRole))
                .isInstanceOf(InvalidRequestException.class);

        // CUSTOMER role disallowed
        RegisterStaffRequest custRole = RegisterStaffRequest.builder()
                .userName("okuser").email("ok@e.com").password("Pass1234").confirmPassword("Pass1234").role("CUSTOMER").build();
        assertThatThrownBy(() -> authService.registerStaff(custRole))
                .isInstanceOf(InvalidRequestException.class);

        // STAFF -> CONTENT_ADMIN & ADMIN -> SYSTEM_ADMIN
        when(passwordEncoder.encode("Pass1234")).thenReturn("enc");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setUid(UUID.randomUUID());
            return u;
        });

        RegisterStaffResponse staffResp = authService.registerStaff(RegisterStaffRequest.builder()
                .userName("okuser").email("OK@E.COM").password("Pass1234").confirmPassword("Pass1234").role("STAFF").build());
        assertThat(staffResp.getRole()).isEqualTo("CONTENT_ADMIN");
        assertThat(staffResp.getEmail()).isEqualTo("ok@e.com");

        RegisterStaffResponse adminResp = authService.registerStaff(RegisterStaffRequest.builder()
                .userName("okuser").email("ok@e.com").password("Pass1234").confirmPassword("Pass1234").role("ADMIN").build());
        assertThat(adminResp.getRole()).isEqualTo("SYSTEM_ADMIN");
    }

    // ─── softDeleteUser ─────────────────────────────────────────────────────

    @Test
    void softDeleteUser_errorAndSuccessWithCascade() {
        UUID staffId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();

        // Requester not found
        when(userRepository.findById(staffId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> authService.softDeleteUser(targetId.toString(), staffId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);

        // Non-admin trying to delete another user
        User regularUser = buildUser("reg", "reg@e.com", UserRole.CUSTOMER);
        regularUser.setUid(staffId);
        when(userRepository.findById(staffId)).thenReturn(Optional.of(regularUser));
        assertThatThrownBy(() -> authService.softDeleteUser(targetId.toString(), staffId.toString()))
                .isInstanceOf(InvalidRequestException.class);

        // Target not found
        User sysAdmin = buildUser("sys", "sys@e.com", UserRole.SYSTEM_ADMIN);
        sysAdmin.setUid(staffId);
        when(userRepository.findById(staffId)).thenReturn(Optional.of(sysAdmin));
        when(userRepository.findById(targetId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> authService.softDeleteUser(targetId.toString(), staffId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);

        // Success with cascade queries
        User target = buildUser("target", "t@e.com", UserRole.CUSTOMER);
        target.setUid(targetId);
        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));

        Query mockQuery = mock(Query.class);
        when(entityManager.createQuery(anyString())).thenReturn(mockQuery);
        when(mockQuery.setParameter(eq("userId"), eq(targetId))).thenReturn(mockQuery);
        when(mockQuery.executeUpdate()).thenReturn(1);

        authService.softDeleteUser(targetId.toString(), staffId.toString());

        assertThat(target.getDeletedAt()).isNotNull();
        assertThat(target.getPasswordChangedAt()).isNotNull();
        verify(userRepository).save(target);
        verify(refreshTokenService).revokeAllUserTokens(targetId);
        verify(entityManager, times(6)).createQuery(anyString());
    }

    private User buildUser(String userName, String email, UserRole role) {
        return User.builder()
                .uid(UUID.randomUUID())
                .userName(userName)
                .email(email)
                .password("encoded-password")
                .role(role)
                .build();
    }
}
