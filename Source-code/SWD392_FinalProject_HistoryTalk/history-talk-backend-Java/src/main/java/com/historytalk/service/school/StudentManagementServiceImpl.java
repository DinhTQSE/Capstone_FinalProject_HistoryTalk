package com.historytalk.service.school;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.school.CreateStudentRequest;
import com.historytalk.dto.school.ResetPasswordResponse;
import com.historytalk.dto.school.StudentResponse;
import com.historytalk.dto.school.UpdateStudentRequest;
import com.historytalk.entity.classroom.ClassStudent;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AccountStatus;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.school.SchoolRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class StudentManagementServiceImpl implements StudentManagementService {

    private final UserRepository userRepository;
    private final SchoolRepository schoolRepository;
    private final PasswordEncoder passwordEncoder;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.classroom.ClassStudentRepository classStudentRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.classroom.ClassroomRepository classroomRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.assignment.AssignmentSubmissionRepository assignmentSubmissionRepository;

    private static final String CHAR_POOL = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$";
    private final SecureRandom secureRandom = new SecureRandom();

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<StudentResponse> getStudents(UUID schoolId, String search, Boolean active, Pageable pageable) {
        return getStudents(schoolId, search, active, null, null, null, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<StudentResponse> getStudents(
            UUID schoolId,
            String search,
            Boolean active,
            UUID classroomId,
            Boolean unassigned,
            String deactivatedReason,
            Pageable pageable) {
        if (!schoolRepository.existsById(schoolId)) {
            throw new ResourceNotFoundException("Không tìm thấy trường học với ID: " + schoolId);
        }

        String keyword = (search != null) ? search.trim() : "";
        boolean hasAdvancedFilter = classroomId != null
                || unassigned != null
                || (deactivatedReason != null && !deactivatedReason.isBlank());

        Page<User> studentPage = hasAdvancedFilter
                ? userRepository.searchSchoolStudentsAdvanced(
                        schoolId, active, keyword, classroomId, unassigned,
                        deactivatedReason != null ? deactivatedReason.trim() : null, pageable)
                : userRepository.searchSchoolUsersWithFilter(
                        schoolId, UserRole.SCHOOL_STUDENT, active, keyword, pageable);

        List<User> students = studentPage.getContent();
        java.util.Map<UUID, ClassStudent> activeClassByStudent = java.util.Collections.emptyMap();
        if (classStudentRepository != null && !students.isEmpty()) {
            List<UUID> studentUids = students.stream().map(User::getUid).toList();
            List<ClassStudent> enrollments = classStudentRepository.findActiveByStudentUids(studentUids);
            if (enrollments != null) {
                activeClassByStudent = new java.util.HashMap<>();
                for (ClassStudent cs : enrollments) {
                    if (cs.getStudent() != null && cs.getStudent().getUid() != null) {
                        activeClassByStudent.putIfAbsent(cs.getStudent().getUid(), cs);
                    }
                }
            }
        }
        final java.util.Map<UUID, ClassStudent> classMap = activeClassByStudent;
        List<StudentResponse> content = students.stream()
                .map(u -> mapToStudentResponse(u, classMap.get(u.getUid())))
                .toList();

        return PaginatedResponse.<StudentResponse>builder()
                .content(content)
                .totalElements(studentPage.getTotalElements())
                .totalPages(studentPage.getTotalPages())
                .currentPage(studentPage.getNumber() + 1)
                .pageSize(studentPage.getSize())
                .hasNext(studentPage.hasNext())
                .hasPrevious(studentPage.hasPrevious())
                .build();
    }

    @Override
    @Transactional
    public StudentResponse createStudent(UUID schoolId, CreateStudentRequest request) {
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy trường học với ID: " + schoolId));

        if (school.getMaxStudents() != null && school.getMaxStudents() > 0) {
            long currentStudents = userRepository.countBySchoolIdAndRole(schoolId, UserRole.SCHOOL_STUDENT);
            if (currentStudents >= school.getMaxStudents()) {
                throw new InvalidRequestException(
                        "Trường đã đạt giới hạn tối đa " + school.getMaxStudents() + " học sinh theo gói hiện tại.");
            }
        }

        if (request.getDob() != null) {
            java.time.LocalDate todayUtc = java.time.LocalDate.now(ZoneOffset.UTC);
            if (request.getDob().isBefore(java.time.LocalDate.of(1900, 1, 1))
                    || request.getDob().isAfter(todayUtc.minusYears(5))) {
                throw new InvalidRequestException("Ngày sinh học sinh không hợp lệ (phải từ 01/01/1900 và đủ ít nhất 5 tuổi)");
            }
        }

        Classroom targetClass = null;
        if (request.getClassroomId() != null && classroomRepository != null) {
            targetClass = classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(request.getClassroomId(), schoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lớp học với ID: " + request.getClassroomId()));
            if (!"ACTIVE".equalsIgnoreCase(targetClass.getStatus())) {
                throw new InvalidRequestException("Chỉ có thể xếp học sinh vào lớp học đang hoạt động (ACTIVE)");
            }
        }

        int year = java.time.Year.now(ZoneOffset.UTC).getValue();
        int shortYear = year % 100;
        String schoolPrefix = (school.getSchoolCode() != null ? school.getSchoolCode() : "SCHOOL")
                .trim().toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (schoolPrefix.isEmpty()) {
            schoolPrefix = "HS";
        }

        String studentCode = request.getStudentCode() != null && !request.getStudentCode().isBlank()
                ? request.getStudentCode().trim().toUpperCase(java.util.Locale.ROOT)
                : null;
        if (studentCode != null && userRepository.existsBySchoolIdAndStudentCodeIgnoreCase(schoolId, studentCode)) {
            throw new DataConflictException("Mã học sinh '" + studentCode + "' đã tồn tại trong trường");
        }
        if (studentCode == null) {
            long seq = userRepository.countBySchoolIdAndRole(schoolId, UserRole.SCHOOL_STUDENT) + 1;
            do {
                studentCode = String.format("%s_HS%02d%05d", schoolPrefix, shortYear, seq++);
            } while (userRepository.existsBySchoolIdAndStudentCodeIgnoreCase(schoolId, studentCode));
        }

        String codeSanitized = studentCode.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "_");
        String baseUserName = schoolPrefix.toLowerCase(java.util.Locale.ROOT) + "_hs_" + codeSanitized;
        String userName = baseUserName;
        int suffix = 1;
        while (userRepository.existsByUserNameIgnoreCase(userName)) {
            userName = baseUserName + "_" + (suffix++);
        }

        String email;
        if (request.getEmail() != null && !request.getEmail().isBlank()) {
            email = request.getEmail().trim().toLowerCase(java.util.Locale.ROOT);
            if (userRepository.existsByEmailIgnoreCase(email)) {
                throw new DataConflictException("Email '" + email + "' đã được sử dụng");
            }
        } else {
            email = userName + "@saas.historytalk.vn";
            int emailSuffix = 1;
            while (userRepository.existsByEmailIgnoreCase(email)) {
                email = userName + "_" + (emailSuffix++) + "@saas.historytalk.vn";
            }
        }

        String rawPassword = (request.getPassword() != null && !request.getPassword().isBlank())
                ? request.getPassword().trim()
                : studentCode + "@" + year;

        int dailyBaseLimit = (school.getDefaultDailyStudentQuota() != null && school.getDefaultDailyStudentQuota() > 0)
                ? school.getDefaultDailyStudentQuota()
                : 1000;
        int schoolPool = school.getUnallocatedTokenQuota() != null ? Math.max(0, school.getUnallocatedTokenQuota()) : 0;

        User student = User.builder()
                .userName(userName)
                .email(email)
                .password(passwordEncoder.encode(rawPassword))
                .fullName(request.getFullName().trim())
                .dob(request.getDob())
                .gender(request.getGender())
                .phoneNumber(request.getPhoneNumber() != null ? request.getPhoneNumber().trim() : null)
                .studentCode(studentCode)
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .accountStatus(AccountStatus.ACTIVE)
                .token(Math.min(dailyBaseLimit, schoolPool))
                .dailyTokensUsed(0)
                .dailyBonusTokens(0)
                .lastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC))
                .mustChangePassword(true)
                .build();

        User saved = userRepository.save(student);
        ClassStudent enrolled = null;
        if (targetClass != null && classStudentRepository != null) {
            enrolled = classStudentRepository.save(ClassStudent.builder()
                    .classroom(targetClass)
                    .student(saved)
                    .status("ACTIVE")
                    .build());
        }

        log.info("Created student {} ({}) for school {}", saved.getFullName(), saved.getStudentCode(), school.getSchoolCode());
        StudentResponse response = mapToStudentResponse(saved, enrolled);
        response.setInitialPassword(rawPassword);
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public StudentResponse getStudentById(UUID studentId, UUID schoolId) {
        User student = findStudentInSchool(studentId, schoolId);
        return mapToStudentResponse(student);
    }

    @Override
    @Transactional
    public StudentResponse updateStudent(UUID studentId, UUID schoolId, UpdateStudentRequest request) {
        User student = findStudentInSchool(studentId, schoolId);

        if (request.getEmail() != null && !request.getEmail().trim().isEmpty()) {
            String newEmail = request.getEmail().trim().toLowerCase();
            if (!newEmail.equalsIgnoreCase(student.getEmail()) && userRepository.existsByEmailIgnoreCaseAndUidNot(newEmail, studentId)) {
                throw new DataConflictException("Email " + newEmail + " đã được sử dụng bởi một tài khoản khác");
            }
            student.setEmail(newEmail);
        }

        student.setFullName(request.getFullName().trim());
        if (request.getDob() != null) {
            student.setDob(request.getDob());
        }
        if (request.getGender() != null) {
            student.setGender(request.getGender());
        }
        student.setPhoneNumber(request.getPhoneNumber() != null ? request.getPhoneNumber().trim() : null);

        User saved = userRepository.save(student);
        log.info("Updated student profile for {}: {}", saved.getUserName(), saved.getFullName());
        return mapToStudentResponse(saved);
    }

    @Override
    @Transactional
    public StudentResponse updateStudentStatus(UUID studentId, UUID schoolId, boolean active) {
        User student = findStudentInSchool(studentId, schoolId);

        if (active) {
            student.setDeletedAt(null);
            student.setAccountStatus(AccountStatus.ACTIVE);
            student.setDeactivatedReason(null);
        } else {
            deactivateStudentEnrollmentsAndRecord(student, "ADMIN_LOCKED");
        }

        User saved = userRepository.save(student);
        log.info("Updated student status for {}: active={}", saved.getUserName(), active);
        return mapToStudentResponse(saved);
    }

    @Override
    @Transactional
    public void deleteStudent(UUID studentId, UUID schoolId) {
        User student = findStudentInSchool(studentId, schoolId);
        deactivateStudentEnrollmentsAndRecord(student, "ADMIN_DELETED");
        userRepository.save(student);
        log.info("Soft-deleted student: {}", student.getUserName());
    }

    private void deactivateStudentEnrollmentsAndRecord(User student, String defaultReason) {
        student.setToken(0);
        student.setDailyTokensUsed(0);
        student.setDailyBonusTokens(0);
        student.setAccountStatus(AccountStatus.DEACTIVATED);
        if (student.getDeactivatedReason() == null || student.getDeactivatedReason().isBlank()) {
            student.setDeactivatedReason(defaultReason);
        }
        student.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));

        if (classStudentRepository != null) {
            List<ClassStudent> activeEnrollments = classStudentRepository.findByStudentUidAndStatus(student.getUid(), "ACTIVE")
                    .stream()
                    .filter(cs -> cs.getClassroom() != null && !"ARCHIVED".equalsIgnoreCase(cs.getClassroom().getStatus()))
                    .toList();
            for (ClassStudent cs : activeEnrollments) {
                cs.setStatus("INACTIVE");
                if (assignmentSubmissionRepository != null && cs.getClassroom() != null) {
                    assignmentSubmissionRepository.exemptUnsubmittedByStudentAndClassroom(
                            student.getUid(),
                            cs.getClassroom().getId(),
                            List.of(SubmissionStatus.NOT_STARTED, SubmissionStatus.IN_PROGRESS));
                }
            }
            if (!activeEnrollments.isEmpty()) {
                classStudentRepository.saveAll(activeEnrollments);
            }
        }
    }

    @Override
    @Transactional
    public ResetPasswordResponse resetStudentPassword(UUID studentId, UUID schoolId) {
        User student = findStudentInSchool(studentId, schoolId);

        int year = java.time.Year.now(ZoneOffset.UTC).getValue();
        String rawPassword;
        if (student.getStudentCode() != null && !student.getStudentCode().trim().isEmpty()) {
            rawPassword = student.getStudentCode().trim() + "@" + year;
        } else {
            rawPassword = generateRandomPassword(10);
        }

        student.setPassword(passwordEncoder.encode(rawPassword));
        student.setMustChangePassword(true);
        student.setPasswordChangedAt(LocalDateTime.now(ZoneOffset.UTC));
        userRepository.save(student);

        log.info("Reset password for student: {}", student.getUserName());
        return ResetPasswordResponse.builder()
                .uid(student.getUid())
                .userName(student.getUserName())
                .fullName(student.getFullName())
                .email(student.getEmail())
                .initialPassword(rawPassword)
                .message("Đặt lại mật khẩu học sinh thành công. Mật khẩu mặc định có dạng {studentCode}@" + year + ".")
                .build();
    }

    private User findStudentInSchool(UUID studentId, UUID schoolId) {
        User student = userRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy học sinh với ID: " + studentId));

        if (student.getSchool() == null || !student.getSchool().getId().equals(schoolId)) {
            throw new ResourceNotFoundException("Học sinh không thuộc trường của bạn");
        }

        if (student.getRole() != UserRole.SCHOOL_STUDENT) {
            throw new ResourceNotFoundException("Tài khoản không phải là học sinh");
        }

        return student;
    }

    private StudentResponse mapToStudentResponse(User user) {
        ClassStudent activeClass = null;
        if (classStudentRepository != null && user.getUid() != null) {
            List<ClassStudent> enrollments = classStudentRepository.findActiveByStudentUids(List.of(user.getUid()));
            if (enrollments != null && !enrollments.isEmpty()) {
                activeClass = enrollments.get(0);
            }
        }
        return mapToStudentResponse(user, activeClass);
    }

    private StudentResponse mapToStudentResponse(User user, ClassStudent activeEnrollment) {
        Classroom c = activeEnrollment != null ? activeEnrollment.getClassroom() : null;
        return StudentResponse.builder()
                .uid(user.getUid())
                .studentCode(user.getStudentCode())
                .userName(user.getUserName())
                .fullName(user.getFullName())
                .email(user.getEmail())
                .dob(user.getDob())
                .gender(user.getGender())
                .phoneNumber(user.getPhoneNumber())
                .token(user.getToken())
                .active(user.getDeletedAt() == null && user.getAccountStatus() != AccountStatus.DEACTIVATED)
                .deactivatedReason(user.getDeactivatedReason())
                .currentClassroomId(c != null ? c.getId() : null)
                .currentClassName(c != null ? c.getClassName() : null)
                .schoolId(user.getSchool() != null ? user.getSchool().getId() : null)
                .schoolName(user.getSchool() != null ? user.getSchool().getName() : null)
                .createdAt(user.getCreatedAt() != null ? user.getCreatedAt() : LocalDateTime.now(ZoneOffset.UTC))
                .updatedAt(user.getUpdatedAt())
                .build();
    }

    private String generateRandomPassword(int length) {
        StringBuilder sb = new StringBuilder("Ht@");
        for (int i = 3; i < length; i++) {
            sb.append(CHAR_POOL.charAt(secureRandom.nextInt(CHAR_POOL.length())));
        }
        return sb.toString();
    }
}
