package com.historytalk.service.school.token;

import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AccountStatus;
import com.historytalk.entity.enums.SchoolStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.school.SchoolRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class DailyTokenAllowanceServiceImpl implements DailyTokenAllowanceService {

    private final SchoolRepository schoolRepository;
    private final UserRepository userRepository;
    private final ClassStudentRepository classStudentRepository;

    @Override
    @Transactional
    public int verifyAndPrepareDailyAllowance(User user) {
        User managedUser = (user != null && user.getUid() != null)
                ? userRepository.findByIdForUpdate(user.getUid()).orElse(user)
                : user;
        if (managedUser == null || managedUser.getDeletedAt() != null || managedUser.getAccountStatus() == AccountStatus.DEACTIVATED) {
            throw new AccessDeniedException("ACCOUNT_DEACTIVATED: Tài khoản đã bị vô hiệu hóa do đã ra trường hoặc chuyển trường.");
        }

        School school = managedUser.getSchool();
        if (school == null) {
            throw new AccessDeniedException("Tài khoản không thuộc trường học nào.");
        }

        verifySchoolSubscriptionActive(school);

        int effectiveAvailableToday = refreshDailyAllowance(managedUser);
        mirrorAllowanceFields(managedUser, user);

        if (effectiveAvailableToday <= 0) {
            if (managedUser.getRole() == UserRole.TEACHER) {
                throw new AccessDeniedException(
                        "AI_QUOTA_EXCEEDED: Bạn đã sử dụng hết hạn mức Token trong ngày của Giáo viên (đã bao gồm phần cấp cho học sinh). " +
                        "Bạn có thể tạo Ticket gửi Quản trị viên Trường (School Admin) để được cấp thêm hạn mức.");
            }
            throw new AccessDeniedException(
                    "AI_QUOTA_EXCEEDED: Bạn đã hết hạn mức Token AI trong ngày (hoặc Quỹ Token chung của trường đã hết). " +
                    "Các tính năng làm bài Quiz, đọc tài liệu và nộp bài tập vẫn sử dụng bình thường. " +
                    "Bạn có thể bấm 'Xin thêm Token' để giáo viên phụ trách lớp cấp thêm từ quỹ giáo viên.");
        }

        return effectiveAvailableToday;
    }

    @Override
    @Transactional
    public int refreshDailyAllowance(User user) {
        School school = user.getSchool();
        if (school == null) {
            return 0;
        }

        boolean needsDailyReset = TokenDay.isNewDay(user.getLastTokenResetAt());
        if (needsDailyReset) {
            // Pure Shared Pool: All school tokens remain in school.unallocatedTokenQuota until spent.
            // On a new day, simply reset the user's daily usage counter and daily bonus allowance to 0.
            user.setDailyTokensUsed(0);
            user.setDailyBonusTokens(0);
            user.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));
        }

        int baseDailyLimit = resolveUserDailyLimit(user, school);
        int bonusToday = user.getDailyBonusTokens() != null ? Math.max(0, user.getDailyBonusTokens()) : 0;
        int usedToday = user.getDailyTokensUsed() != null ? Math.max(0, user.getDailyTokensUsed()) : 0;
        int effectiveDailyLimit = baseDailyLimit + bonusToday;

        int remainingDailyLimit = Math.max(0, effectiveDailyLimit - usedToday);
        int schoolPool = school.getUnallocatedTokenQuota() != null ? Math.max(0, school.getUnallocatedTokenQuota()) : 0;
        int effectiveAvailableToday = Math.min(remainingDailyLimit, schoolPool);

        // Sync user.token with effectiveAvailableToday for UI display convenience without dirty-flushing unchanged reads
        if (needsDailyReset || !Objects.equals(user.getToken(), effectiveAvailableToday)) {
            user.setToken(effectiveAvailableToday);
        }
        if (needsDailyReset) {
            userRepository.save(user);
        }
        return effectiveAvailableToday;
    }

    @Override
    @Transactional
    public int recordStudentTokenUsage(User user, int tokensUsed) {
        if (tokensUsed <= 0 || user == null) {
            return user != null && user.getToken() != null ? user.getToken() : 0;
        }

        // Strict lock order: User -> School prevents deadlocks across concurrent charges and allocations
        User managedUser = user.getUid() != null
                ? userRepository.findByIdForUpdate(user.getUid()).orElse(user)
                : user;
        UUID schoolId = managedUser.getUid() != null
                ? userRepository.findSchoolIdByUid(managedUser.getUid()).orElse(null)
                : null;
        if (schoolId == null && managedUser.getSchool() != null) {
            schoolId = managedUser.getSchool().getId();
        }
        School managedSchool = schoolId != null
                ? schoolRepository.findByIdForUpdate(schoolId).orElse(managedUser.getSchool())
                : managedUser.getSchool();
        if (managedSchool == null) {
            return managedUser.getToken() != null ? managedUser.getToken() : 0;
        }

        if (TokenDay.isNewDay(managedUser.getLastTokenResetAt())) {
            managedUser.setDailyTokensUsed(0);
            managedUser.setDailyBonusTokens(0);
            managedUser.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));
        }

        int currentPool = managedSchool.getUnallocatedTokenQuota() != null ? Math.max(0, managedSchool.getUnallocatedTokenQuota()) : 0;
        int updatedPool = Math.max(0, currentPool - tokensUsed);
        managedSchool.setUnallocatedTokenQuota(updatedPool);

        int baseDailyLimit = resolveUserDailyLimit(managedUser, managedSchool);
        int bonusToday = managedUser.getDailyBonusTokens() != null ? Math.max(0, managedUser.getDailyBonusTokens()) : 0;
        int effectiveDailyLimit = baseDailyLimit + bonusToday;

        int usedToday = managedUser.getDailyTokensUsed() != null ? Math.max(0, managedUser.getDailyTokensUsed()) : 0;
        int updatedUsedToday = Math.min(effectiveDailyLimit, usedToday + tokensUsed);
        managedUser.setDailyTokensUsed(updatedUsedToday);

        int remainingDailyLimit = Math.max(0, effectiveDailyLimit - updatedUsedToday);
        int effectiveRemaining = Math.min(remainingDailyLimit, updatedPool);

        managedUser.setToken(effectiveRemaining);
        if (managedUser.getLastTokenResetAt() == null) {
            managedUser.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));
        }

        schoolRepository.save(managedSchool);
        userRepository.save(managedUser);

        mirrorAllowanceFields(managedUser, user);
        if (user.getSchool() != null && user.getSchool() != managedSchool) {
            user.getSchool().setUnallocatedTokenQuota(updatedPool);
        }

        log.info("Recorded {} tokens used by {} ({}) directly from school {} pool. UsedToday={}/{}, RemainingPool={}",
                tokensUsed, managedUser.getUserName(), managedUser.getRole(), managedSchool.getSchoolCode(),
                updatedUsedToday, effectiveDailyLimit, updatedPool);

        return effectiveRemaining;
    }

    @Override
    @Transactional
    public void verifySchoolSubscriptionForStaff(User staffUser) {
        if (staffUser.getDeletedAt() != null || staffUser.getAccountStatus() == AccountStatus.DEACTIVATED) {
            throw new AccessDeniedException("ACCOUNT_DEACTIVATED: Tài khoản đã bị vô hiệu hóa.");
        }
        School school = staffUser.getSchool();
        if (school != null) {
            verifySchoolSubscriptionActive(school);
        }
    }

    public void verifySchoolSubscriptionActive(School school) {
        if (school.getStatus() == SchoolStatus.EXPIRED
                || school.getStatus() == SchoolStatus.SUSPENDED
                || school.getStatus() == SchoolStatus.INACTIVE) {
            throw new AccessDeniedException(
                    "SCHOOL_SUBSCRIPTION_EXPIRED: Gói đăng ký của trường hiện đang bị khóa hoặc đã hết hạn. " +
                    "Toàn bộ nền tảng trường học tạm ngưng cho đến khi gia hạn năm học mới.");
        }

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (school.getSubscriptionEndDate() != null && today.isAfter(school.getSubscriptionEndDate())) {
            school.setStatus(SchoolStatus.EXPIRED);
            schoolRepository.save(school);
            throw new AccessDeniedException(
                    "SCHOOL_SUBSCRIPTION_EXPIRED: Gói năm học của trường đã hết hạn vào ngày "
                            + school.getSubscriptionEndDate() + ". Vui lòng gia hạn để tiếp tục sử dụng nền tảng.");
        }

        if (school.getSubscriptionStartDate() != null && today.isBefore(school.getSubscriptionStartDate())) {
            throw new AccessDeniedException(
                    "SCHOOL_SUBSCRIPTION_NOT_STARTED: Gói năm học của trường sẽ bắt đầu kích hoạt từ ngày "
                            + school.getSubscriptionStartDate() + " (01/09).");
        }
    }

    private void mirrorAllowanceFields(User source, User target) {
        if (source == null || target == null || source == target) {
            return;
        }
        target.setDailyTokensUsed(source.getDailyTokensUsed());
        target.setDailyBonusTokens(source.getDailyBonusTokens());
        target.setToken(source.getToken());
        target.setLastTokenResetAt(source.getLastTokenResetAt());
    }

    private int resolveUserDailyLimit(User user, School school) {
        if (user.getRole() == UserRole.TEACHER) {
            return DailyTokenPolicy.resolveTeacherBaseDailyLimit(school);
        }
        List<Classroom> activeClassrooms = user.getUid() != null
                ? classStudentRepository.findActiveClassroomsByStudentUid(user.getUid())
                : List.of();
        return DailyTokenPolicy.resolveStudentBaseDailyLimit(school, activeClassrooms);
    }
}
