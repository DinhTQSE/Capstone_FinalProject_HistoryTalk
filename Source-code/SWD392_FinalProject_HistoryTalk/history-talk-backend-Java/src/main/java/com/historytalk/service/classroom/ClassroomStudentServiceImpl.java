package com.historytalk.service.classroom;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.classroom.BatchEnrollResultResponse;
import com.historytalk.dto.classroom.BatchEnrollStudentRequest;
import com.historytalk.dto.classroom.ClassroomStudentResponse;
import com.historytalk.dto.classroom.PromotionCandidateResponse;
import com.historytalk.dto.classroom.PromotionCandidateStatus;
import com.historytalk.dto.classroom.PromotionCandidatesResponse;
import com.historytalk.dto.classroom.TransferStudentRequest;
import com.historytalk.dto.school.StudentImportContext;
import com.historytalk.dto.school.StudentImportResultDto;
import com.historytalk.dto.school.StudentResponse;
import com.historytalk.entity.classroom.ClassStudent;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AccountStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.exception.UnauthorizedException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.security.UserPrincipal;
import com.historytalk.service.school.student.StudentImportService;
import com.historytalk.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClassroomStudentServiceImpl implements ClassroomStudentService {

    private final ClassroomRepository classroomRepository;
    private final ClassStudentRepository classStudentRepository;
    private final UserRepository userRepository;
    private final StudentImportService studentImportService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.assignment.AssignmentRepository assignmentRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.assignment.AssignmentSubmissionRepository assignmentSubmissionRepository;

    @Override
    @Transactional
    public BatchEnrollResultResponse enrollStudentsBatch(UUID classroomId, BatchEnrollStudentRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = resolveSchoolId(userPrincipal);
        Classroom classroom = validateAndGetClassroom(classroomId, schoolId, userPrincipal);
        requireActiveClassroom(classroom, "Chỉ có thể thêm học sinh vào lớp đang hoạt động");

        int totalRequested = request.getStudentIds().size();
        int successCount = 0;
        int alreadyEnrolledCount = 0;
        List<String> notes = new ArrayList<>();

        for (UUID studentId : request.getStudentIds()) {
            User student = userRepository.findById(studentId)
                    .orElse(null);

            if (student == null || student.getDeletedAt() != null || student.getAccountStatus() == AccountStatus.DEACTIVATED) {
                notes.add(String.format("Học sinh ID %s không tồn tại hoặc đã bị khóa", studentId));
                continue;
            }

            if (student.getSchool() == null || !schoolId.equals(student.getSchool().getId())) {
                notes.add(String.format("Học sinh %s không thuộc trường của lớp học này", student.getFullName()));
                continue;
            }

            if (student.getRole() != UserRole.SCHOOL_STUDENT) {
                notes.add(String.format("Người dùng %s không phải là Học sinh", student.getFullName()));
                continue;
            }

            Optional<ClassStudent> existingOpt = classStudentRepository.findByClassroomIdAndStudentUid(classroomId, studentId);
            if (existingOpt.isPresent() && "ACTIVE".equals(existingOpt.get().getStatus())) {
                alreadyEnrolledCount++;
                notes.add(String.format("Học sinh %s (%s) đã có trong lớp", student.getFullName(), student.getStudentCode()));
                continue;
            }

            List<Classroom> activeClassrooms = classStudentRepository.findActiveClassroomsByStudentUid(studentId);
            Optional<Classroom> otherActiveClassOpt = activeClassrooms.stream()
                    .filter(c -> !c.getId().equals(classroomId))
                    .findFirst();
            if (otherActiveClassOpt.isPresent()) {
                Classroom otherClass = otherActiveClassOpt.get();
                alreadyEnrolledCount++;
                notes.add(String.format(
                        "Học sinh %s (%s) đang học ở lớp %s (mỗi học sinh chỉ được ở 1 lớp đang hoạt động, vui lòng dùng tính năng Chuyển lớp)",
                        student.getFullName(), student.getStudentCode(), otherClass.getClassName()));
                continue;
            }

            if (existingOpt.isPresent()) {
                ClassStudent existing = existingOpt.get();
                existing.setStatus("ACTIVE");
                classStudentRepository.save(existing);
                seedOpenAssignmentsForStudent(classroom, student);
                successCount++;
                continue;
            }

            ClassStudent classStudent = ClassStudent.builder()
                    .classroom(classroom)
                    .student(student)
                    .status("ACTIVE")
                    .build();

            classStudentRepository.save(classStudent);
            seedOpenAssignmentsForStudent(classroom, student);
            successCount++;
        }

        long currentCount = classStudentRepository.countByClassroomIdAndStatus(classroomId, "ACTIVE");

        log.info("Batch enrolled students to class {}: requested={}, success={}, alreadyEnrolled={}",
                classroom.getClassCode(), totalRequested, successCount, alreadyEnrolledCount);

        return BatchEnrollResultResponse.builder()
                .classroomId(classroom.getId())
                .className(classroom.getClassName())
                .totalRequested(totalRequested)
                .successCount(successCount)
                .alreadyEnrolledCount(alreadyEnrolledCount)
                .currentStudentCount(currentCount)
                .notes(notes)
                .build();
    }

    @Override
    @Transactional
    public void removeStudentFromClass(UUID classroomId, UUID studentId, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = resolveSchoolId(userPrincipal);
        Classroom classroom = validateAndGetClassroom(classroomId, schoolId, userPrincipal);
        requireActiveClassroom(classroom, "Không thể chỉnh sửa danh sách học sinh của lớp không hoạt động");

        ClassStudent classStudent = classStudentRepository.findByClassroomIdAndStudentUid(classroomId, studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Học sinh không có trong lớp học này"));

        classStudent.setStatus("INACTIVE");
        classStudentRepository.save(classStudent);
        exemptUnsubmittedInClassroom(studentId, classroomId);
        log.info("Soft removed student {} from classroom {}", studentId, classroomId);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<ClassroomStudentResponse> getClassroomStudents(
            UUID classroomId, String search, Pageable pageable, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = resolveSchoolId(userPrincipal);
        validateAndGetClassroom(classroomId, schoolId, userPrincipal);

        String trimmedSearch = (search != null && !search.trim().isEmpty()) ? search.trim() : null;

        Page<ClassStudent> page;
        if (trimmedSearch != null) {
            page = classStudentRepository.searchStudentsInClassroom(
                    classroomId, schoolId, trimmedSearch, pageable);
        } else {
            page = classStudentRepository.findStudentsInClassroom(
                    classroomId, schoolId, pageable);
        }

        List<ClassroomStudentResponse> content = page.getContent().stream()
                .map(this::mapToClassroomStudentResponse)
                .toList();

        return PaginatedResponse.<ClassroomStudentResponse>builder()
                .content(content)
                .currentPage(page.getNumber() + 1)
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .hasNext(page.hasNext())
                .hasPrevious(page.hasPrevious())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<StudentResponse> getAvailableStudents(
            UUID classroomId, String search, Pageable pageable, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = resolveSchoolId(userPrincipal);
        validateAndGetClassroom(classroomId, schoolId, userPrincipal);

        String trimmedSearch = (search != null && !search.trim().isEmpty()) ? search.trim() : null;

        Page<User> page;
        if (trimmedSearch != null) {
            page = userRepository.searchAvailableStudentsForClassroom(
                    schoolId, classroomId, trimmedSearch, pageable);
        } else {
            page = userRepository.findAvailableStudentsForClassroom(
                    schoolId, classroomId, pageable);
        }

        List<StudentResponse> content = page.getContent().stream()
                .map(this::mapToStudentResponse)
                .toList();

        return PaginatedResponse.<StudentResponse>builder()
                .content(content)
                .currentPage(page.getNumber() + 1)
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .hasNext(page.hasNext())
                .hasPrevious(page.hasPrevious())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PromotionCandidatesResponse getPromotionCandidates(
            UUID sourceClassroomId, UUID targetClassroomId, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = resolveSchoolId(userPrincipal);
        Classroom sourceClass = validateAndGetClassroom(sourceClassroomId, schoolId, userPrincipal);

        if (!"ARCHIVED".equals(sourceClass.getStatus())) {
            throw new InvalidRequestException("Chỉ có thể lấy danh sách học sinh từ lớp đã lưu trữ (ARCHIVED)");
        }

        if (targetClassroomId != null) {
            if (targetClassroomId.equals(sourceClassroomId)) {
                throw new InvalidRequestException("Lớp học đích không được trùng với lớp cũ");
            }
            Classroom targetClass = validateAndGetClassroom(targetClassroomId, schoolId, userPrincipal);
            requireActiveClassroom(targetClass, "Lớp học đích phải đang hoạt động");
        }

        List<ClassStudent> sourceRoster = classStudentRepository.findActiveRosterWithStudents(sourceClassroomId, schoolId);
        List<UUID> studentUids = sourceRoster.stream()
                .map(ClassStudent::getStudent)
                .filter(Objects::nonNull)
                .map(User::getUid)
                .toList();

        Map<UUID, Classroom> activeClassByStudent = studentUids.isEmpty()
                ? Map.of()
                : classStudentRepository.findActiveEnrollmentsByStudentUids(studentUids).stream()
                        .filter(cs -> cs.getStudent() != null && cs.getClassroom() != null)
                        .collect(Collectors.toMap(
                                cs -> cs.getStudent().getUid(),
                                ClassStudent::getClassroom,
                                (existing, replacement) -> targetClassroomId != null
                                        && targetClassroomId.equals(replacement.getId())
                                                ? replacement
                                                : existing));

        int eligibleCount = 0;
        int alreadyInTargetCount = 0;
        int alreadyInOtherActiveClassCount = 0;
        int deactivatedCount = 0;
        List<PromotionCandidateResponse> candidates = new ArrayList<>(sourceRoster.size());

        for (ClassStudent cs : sourceRoster) {
            User student = cs.getStudent();
            if (student == null) {
                continue;
            }
            Classroom activeClass = activeClassByStudent.get(student.getUid());
            PromotionCandidateStatus status;
            String note = null;

            if (student.getDeletedAt() != null || student.getAccountStatus() == AccountStatus.DEACTIVATED) {
                status = PromotionCandidateStatus.DEACTIVATED;
                note = "Tài khoản học sinh đã bị khóa hoặc ngừng hoạt động";
                deactivatedCount++;
            } else if (activeClass != null && targetClassroomId != null && targetClassroomId.equals(activeClass.getId())) {
                status = PromotionCandidateStatus.ALREADY_IN_TARGET_CLASS;
                note = "Đã có trong lớp này";
                alreadyInTargetCount++;
            } else if (activeClass != null) {
                status = PromotionCandidateStatus.ALREADY_IN_ACTIVE_CLASS;
                note = "Đang học ở lớp " + activeClass.getClassName();
                alreadyInOtherActiveClassCount++;
            } else {
                status = PromotionCandidateStatus.ELIGIBLE;
                eligibleCount++;
            }

            candidates.add(PromotionCandidateResponse.builder()
                    .studentId(student.getUid())
                    .studentCode(student.getStudentCode())
                    .userName(student.getUserName())
                    .fullName(student.getFullName())
                    .email(student.getEmail())
                    .dob(student.getDob())
                    .gender(student.getGender())
                    .phoneNumber(student.getPhoneNumber())
                    .eligibilityStatus(status)
                    .currentActiveClassroomId(activeClass != null ? activeClass.getId() : null)
                    .currentActiveClassroomName(activeClass != null ? activeClass.getClassName() : null)
                    .note(note)
                    .build());
        }

        return PromotionCandidatesResponse.builder()
                .sourceClassroomId(sourceClass.getId())
                .sourceClassName(sourceClass.getClassName())
                .sourceGradeLevel(sourceClass.getGradeLevel())
                .sourceAcademicYear(sourceClass.getAcademicYear())
                .sourceStatus(sourceClass.getStatus())
                .totalStudents(candidates.size())
                .eligibleCount(eligibleCount)
                .alreadyInTargetCount(alreadyInTargetCount)
                .alreadyInOtherActiveClassCount(alreadyInOtherActiveClassCount)
                .deactivatedCount(deactivatedCount)
                .candidates(candidates)
                .build();
    }

    @Override
    @Transactional
    public BatchEnrollResultResponse transferStudents(UUID fromClassroomId, TransferStudentRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = resolveSchoolId(userPrincipal);
        Classroom fromClass = validateAndGetClassroom(fromClassroomId, schoolId, userPrincipal);
        requireActiveClassroom(fromClass, "Không thể chuyển học sinh từ lớp đã lưu trữ. Vui lòng sử dụng tính năng Thêm từ lớp cũ hoặc Lên lớp mới");

        if (fromClassroomId.equals(request.getTargetClassroomId())) {
            throw new InvalidRequestException("Lớp học đích không được trùng với lớp học hiện tại");
        }

        Classroom targetClass = classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(request.getTargetClassroomId(), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lớp học đích với ID: " + request.getTargetClassroomId()));
        requireActiveClassroom(targetClass, "Lớp học đích phải đang hoạt động");

        int successCount = 0;
        List<String> notes = new ArrayList<>();

        for (UUID studentId : request.getStudentIds()) {
            ClassStudent enrollment = classStudentRepository.findByClassroomIdAndStudentUid(fromClassroomId, studentId)
                    .orElse(null);

            if (enrollment == null || !"ACTIVE".equals(enrollment.getStatus())) {
                notes.add(String.format("Học sinh ID %s không có trạng thái đang học trong lớp %s", studentId, fromClass.getClassName()));
                continue;
            }

            // Mark transferred in source class
            enrollment.setStatus("TRANSFERRED");
            classStudentRepository.save(enrollment);
            exemptUnsubmittedInClassroom(studentId, fromClassroomId);

            // Add to target class or reactivate if exists
            Optional<ClassStudent> existingInTarget = classStudentRepository.findByClassroomIdAndStudentUid(targetClass.getId(), studentId);
            if (existingInTarget.isPresent()) {
                ClassStudent csTarget = existingInTarget.get();
                csTarget.setStatus("ACTIVE");
                classStudentRepository.save(csTarget);
            } else {
                classStudentRepository.save(ClassStudent.builder()
                        .classroom(targetClass)
                        .student(enrollment.getStudent())
                        .status("ACTIVE")
                        .build());
            }
            seedOpenAssignmentsForStudent(targetClass, enrollment.getStudent());

            successCount++;
        }

        long targetCount = classStudentRepository.countByClassroomIdAndStatus(targetClass.getId(), "ACTIVE");

        log.info("Transferred {} students from class {} to class {}",
                successCount, fromClass.getClassCode(), targetClass.getClassCode());

        return BatchEnrollResultResponse.builder()
                .classroomId(targetClass.getId())
                .className(targetClass.getClassName())
                .totalRequested(request.getStudentIds().size())
                .successCount(successCount)
                .alreadyEnrolledCount(0)
                .currentStudentCount(targetCount)
                .notes(notes)
                .build();
    }

    @Override
    @Transactional
    public StudentImportResultDto importClassroomStudents(
            UUID classroomId, MultipartFile file, Integer defaultInitialToken, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        return studentImportService.importToClassroom(classroomId, file, defaultInitialToken, userPrincipal);
    }

    private Classroom validateAndGetClassroom(UUID classroomId, UUID schoolId, UserPrincipal principal) {
        Classroom classroom = classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lớp học với ID: " + classroomId));

        if (principal.getRole() == UserRole.TEACHER) {
            UUID currentTeacherUid = UUID.fromString(principal.getUid());
            if (classroom.getTeacher() == null || !classroom.getTeacher().getUid().equals(currentTeacherUid)) {
                throw new AccessDeniedException("Bạn không được phân công phụ trách lớp học này!");
            }
        }

        return classroom;
    }

    private void exemptUnsubmittedInClassroom(UUID studentUid, UUID classroomId) {
        if (assignmentSubmissionRepository == null || studentUid == null || classroomId == null) {
            return;
        }
        assignmentSubmissionRepository.exemptUnsubmittedByStudentAndClassroom(
                studentUid,
                classroomId,
                List.of(com.historytalk.entity.enums.SubmissionStatus.NOT_STARTED,
                        com.historytalk.entity.enums.SubmissionStatus.IN_PROGRESS));
    }

    private void seedOpenAssignmentsForStudent(Classroom classroom, User student) {
        if (assignmentRepository == null || assignmentSubmissionRepository == null || classroom == null || student == null) {
            return;
        }
        java.time.LocalDateTime nowUtc = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC);
        List<com.historytalk.entity.assignment.Assignment> openAssignments = assignmentRepository
                .findByClassroomIdInAndStatusAndDeletedAtIsNull(
                        List.of(classroom.getId()),
                        com.historytalk.entity.enums.AssignmentStatus.ACTIVE);
        if (openAssignments == null || openAssignments.isEmpty()) {
            return;
        }
        List<com.historytalk.entity.assignment.AssignmentSubmission> toSeed = new ArrayList<>();
        for (com.historytalk.entity.assignment.Assignment assignment : openAssignments) {
            if (assignment.getDeadline() != null && assignment.getDeadline().isBefore(nowUtc)) {
                continue;
            }
            if (assignmentSubmissionRepository.existsByAssignmentIdAndStudentUid(assignment.getId(), student.getUid())) {
                continue;
            }
            toSeed.add(com.historytalk.entity.assignment.AssignmentSubmission.builder()
                    .assignment(assignment)
                    .student(student)
                    .status(com.historytalk.entity.enums.SubmissionStatus.NOT_STARTED)
                    .build());
        }
        if (!toSeed.isEmpty()) {
            assignmentSubmissionRepository.saveAll(toSeed);
        }
    }

    private void requireActiveClassroom(Classroom classroom, String message) {
        if (!"ACTIVE".equals(classroom.getStatus())) {
            throw new InvalidRequestException(message);
        }
    }

    private UserPrincipal resolvePrincipal(UserPrincipal principal) {
        if (principal != null) {
            return principal;
        }
        String userId = SecurityUtils.getUserId();
        if (userId == null) {
            throw new UnauthorizedException("Vui lòng đăng nhập để thực hiện thao tác");
        }
        User user = userRepository.findById(UUID.fromString(userId))
                .orElseThrow(() -> new UnauthorizedException("Không tìm thấy thông tin tài khoản người dùng"));
        return new UserPrincipal(user);
    }

    private UUID resolveSchoolId(UserPrincipal principal) {
        if (principal != null && principal.getSchoolId() != null) {
            return principal.getSchoolId();
        }
        throw new AccessDeniedException("Người dùng không thuộc trường học nào");
    }

    private ClassroomStudentResponse mapToClassroomStudentResponse(ClassStudent cs) {
        User u = cs.getStudent();
        return ClassroomStudentResponse.builder()
                .studentId(u.getUid())
                .studentCode(u.getStudentCode())
                .userName(u.getUserName())
                .fullName(u.getFullName())
                .email(u.getEmail())
                .dob(u.getDob())
                .gender(u.getGender())
                .phoneNumber(u.getPhoneNumber())
                .token(u.getToken())
                .joinedAt(cs.getJoinedAt())
                .status(cs.getStatus())
                .build();
    }

    private StudentResponse mapToStudentResponse(User user) {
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
                .active(user.getDeletedAt() == null)
                .schoolId(user.getSchool() != null ? user.getSchool().getId() : null)
                .schoolName(user.getSchool() != null ? user.getSchool().getName() : null)
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .build();
    }
}
