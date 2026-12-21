package com.historytalk.service.classroom;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.classroom.BatchEnrollResultResponse;
import com.historytalk.dto.classroom.ClassroomResponse;
import com.historytalk.dto.classroom.CreateClassroomRequest;
import com.historytalk.dto.classroom.PromoteClassroomRequest;
import com.historytalk.dto.classroom.PromoteClassroomResponse;
import com.historytalk.dto.classroom.TeacherSummaryDto;
import com.historytalk.dto.classroom.UpdateClassroomRequest;
import com.historytalk.entity.assignment.Assignment;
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
import com.historytalk.exception.UnauthorizedException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.security.UserPrincipal;
import com.historytalk.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClassroomServiceImpl implements ClassroomService {

    private static final int MIN_GRADE_LEVEL = 1;
    private static final int MAX_GRADE_LEVEL = 12;
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern LEADING_GRADE_PATTERN = Pattern.compile("^(?:(?:LOP|CLASS|KHOI)\\s*)?(1[0-2]|[1-9])(?!\\d)");

    private final ClassroomRepository classroomRepository;
    private final ClassStudentRepository classStudentRepository;
    private final SchoolRepository schoolRepository;
    private final UserRepository userRepository;
    private final SmartClassCodeGenerator smartClassCodeGenerator;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.service.common.CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AssignmentRepository assignmentRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AssignmentSubmissionRepository assignmentSubmissionRepository;

    @Override
    @Transactional
    public ClassroomResponse createClassroom(CreateClassroomRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        if (schoolId == null) {
            throw new AccessDeniedException("Người dùng không thuộc trường học nào");
        }

        Classroom saved = createAndSaveClassroom(
                schoolId,
                userPrincipal,
                request.getClassName(),
                request.getGradeLevel(),
                request.getAcademicYear(),
                request.getTeacherId(),
                request.getDescription(),
                request.getDailyTokenQuota());

        return mapToResponse(saved, 0L);
    }

    @Override
    @Transactional
    public PromoteClassroomResponse promoteClassroom(
            UUID sourceClassroomId, PromoteClassroomRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        if (schoolId == null) {
            throw new AccessDeniedException("Người dùng không thuộc trường học nào");
        }
        if (userPrincipal.getRole() != UserRole.SCHOOL_ADMIN) {
            throw new AccessDeniedException("Chỉ School Admin mới có quyền lên lớp / tạo lớp mới từ lớp cũ!");
        }

        Classroom sourceClass = findClassroomInTenant(sourceClassroomId, schoolId);
        if (!"ARCHIVED".equals(sourceClass.getStatus())) {
            throw new InvalidRequestException("Chỉ có thể lên lớp từ lớp đã lưu trữ (ARCHIVED)");
        }
        if (request.getAcademicYear() == null
                || (sourceClass.getAcademicYear() != null && request.getAcademicYear() <= sourceClass.getAcademicYear())) {
            throw new InvalidRequestException(
                    "Năm học của lớp mới phải lớn hơn năm học của lớp nguồn (" + sourceClass.getAcademicYear() + ")");
        }
        if (request.getGradeLevel() == null
                || (sourceClass.getGradeLevel() != null && request.getGradeLevel() < sourceClass.getGradeLevel())) {
            throw new InvalidRequestException(
                    "Khối lớp mới không được thấp hơn khối lớp nguồn (Khối " + sourceClass.getGradeLevel() + ")");
        }

        Classroom saved = createAndSaveClassroom(
                schoolId,
                userPrincipal,
                request.getClassName(),
                request.getGradeLevel(),
                request.getAcademicYear(),
                request.getTeacherId(),
                request.getDescription(),
                request.getDailyTokenQuota());

        BatchEnrollResultResponse enrollmentResult = enrollPromotedStudents(
                sourceClass, saved, schoolId, request.getStudentIds());

        log.info("Promoted classroom {} ({}) -> {} ({}): requested={}, enrolled={}, skipped={}",
                sourceClass.getClassCode(), sourceClass.getId(), saved.getClassCode(), saved.getId(),
                enrollmentResult.getTotalRequested(), enrollmentResult.getSuccessCount(),
                enrollmentResult.getAlreadyEnrolledCount());

        return PromoteClassroomResponse.builder()
                .sourceClassroomId(sourceClass.getId())
                .sourceClassName(sourceClass.getClassName())
                .classroom(mapToResponse(saved, enrollmentResult.getCurrentStudentCount()))
                .enrollmentResult(enrollmentResult)
                .build();
    }

    private Classroom createAndSaveClassroom(
            UUID schoolId,
            UserPrincipal userPrincipal,
            String rawClassName,
            Integer gradeLevel,
            Integer academicYear,
            UUID requestedTeacherId,
            String description,
            Integer dailyTokenQuota) {
        String trimmedClassName = rawClassName != null ? rawClassName.trim() : "";
        if (trimmedClassName.isEmpty()) {
            throw new InvalidRequestException("Tên lớp không được để trống");
        }
        validateClassNameAndGradeLevel(trimmedClassName, gradeLevel);

        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy trường học với ID: " + schoolId));

        if (classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndDeletedAtIsNull(
                schoolId, trimmedClassName, academicYear)) {
            throw new DataConflictException(String.format(
                    "Lớp học \"%s\" đã tồn tại trong năm học %d của trường",
                    trimmedClassName, academicYear));
        }

        User teacher = null;
        if (userPrincipal.getRole() == UserRole.TEACHER) {
            teacher = userRepository.findById(UUID.fromString(userPrincipal.getUid()))
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giáo viên"));
        } else if (userPrincipal.getRole() == UserRole.SCHOOL_ADMIN && requestedTeacherId != null) {
            teacher = validateAndGetTeacher(requestedTeacherId, schoolId);
        }

        String classCode = smartClassCodeGenerator.generateClassCode(
                school.getSchoolCode(), trimmedClassName, academicYear);

        Classroom classroom = Classroom.builder()
                .school(school)
                .teacher(teacher)
                .className(trimmedClassName)
                .classCode(classCode)
                .gradeLevel(gradeLevel)
                .academicYear(academicYear)
                .description(description != null ? description.trim() : null)
                .dailyTokenQuota(dailyTokenQuota)
                .status("ACTIVE")
                .build();

        Classroom saved = classroomRepository.save(classroom);
        log.info("Created classroom: {} with code: {} in school: {}", saved.getClassName(), saved.getClassCode(), school.getSchoolCode());
        return saved;
    }

    private BatchEnrollResultResponse enrollPromotedStudents(
            Classroom sourceClass, Classroom targetClass, UUID schoolId, List<UUID> studentIds) {
        Set<UUID> requestedIds = studentIds == null
                ? Set.of()
                : studentIds.stream()
                        .filter(Objects::nonNull)
                        .collect(Collectors.toCollection(LinkedHashSet::new));

        int successCount = 0;
        int alreadyEnrolledCount = 0;
        List<String> notes = new ArrayList<>();

        if (!requestedIds.isEmpty()) {
            Map<UUID, User> sourceStudentMap = classStudentRepository
                    .findActiveRosterWithStudents(sourceClass.getId(), schoolId)
                    .stream()
                    .map(ClassStudent::getStudent)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toMap(User::getUid, Function.identity(), (a, b) -> a));

            Map<UUID, Classroom> activeClassMap = classStudentRepository
                    .findActiveEnrollmentsByStudentUids(requestedIds)
                    .stream()
                    .filter(cs -> cs.getStudent() != null && cs.getClassroom() != null
                            && !targetClass.getId().equals(cs.getClassroom().getId()))
                    .collect(Collectors.toMap(
                            cs -> cs.getStudent().getUid(),
                            ClassStudent::getClassroom,
                            (a, b) -> a));

            List<ClassStudent> toSave = new ArrayList<>();
            for (UUID studentId : requestedIds) {
                User student = sourceStudentMap.get(studentId);
                if (student == null) {
                    notes.add(String.format("Học sinh ID %s không thuộc danh sách lớp cũ %s", studentId, sourceClass.getClassName()));
                    continue;
                }
                if (student.getDeletedAt() != null || student.getAccountStatus() == AccountStatus.DEACTIVATED) {
                    notes.add(String.format("Học sinh %s (%s) đã bị khóa hoặc ngừng hoạt động",
                            student.getFullName(), student.getStudentCode()));
                    continue;
                }
                if (student.getSchool() == null || !schoolId.equals(student.getSchool().getId())
                        || student.getRole() != UserRole.SCHOOL_STUDENT) {
                    notes.add(String.format("Học sinh %s không hợp lệ cho trường của lớp học này", student.getFullName()));
                    continue;
                }

                Classroom activeOther = activeClassMap.get(studentId);
                if (activeOther != null) {
                    alreadyEnrolledCount++;
                    notes.add(String.format(
                            "Học sinh %s (%s) đang học ở lớp %s (mỗi học sinh chỉ được ở 1 lớp đang hoạt động)",
                            student.getFullName(), student.getStudentCode(), activeOther.getClassName()));
                    continue;
                }

                toSave.add(ClassStudent.builder()
                        .classroom(targetClass)
                        .student(student)
                        .status("ACTIVE")
                        .build());
                successCount++;
            }

            if (!toSave.isEmpty()) {
                classStudentRepository.saveAll(toSave);
            }
        }

        return BatchEnrollResultResponse.builder()
                .classroomId(targetClass.getId())
                .className(targetClass.getClassName())
                .totalRequested(requestedIds.size())
                .successCount(successCount)
                .alreadyEnrolledCount(alreadyEnrolledCount)
                .currentStudentCount((long) successCount)
                .notes(notes)
                .build();
    }

    @Override
    @Transactional
    public ClassroomResponse updateClassroom(UUID id, UpdateClassroomRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        if (schoolId == null) {
            throw new AccessDeniedException("Người dùng không thuộc trường học nào");
        }
        Classroom classroom = findClassroomInTenant(id, schoolId);

        // Kiểm tra quyền hạn
        if (userPrincipal.getRole() == UserRole.TEACHER) {
            UUID currentTeacherUid = UUID.fromString(userPrincipal.getUid());
            if (classroom.getTeacher() == null || !classroom.getTeacher().getUid().equals(currentTeacherUid)) {
                throw new AccessDeniedException("Bạn không được phân công phụ trách lớp học này!");
            }
            if ((request.getTeacherId() != null && !request.getTeacherId().equals(currentTeacherUid))
                    || Boolean.TRUE.equals(request.getClearTeacher())) {
                throw new AccessDeniedException("Giáo viên không có quyền thay đổi giáo viên phụ trách lớp!");
            }
            if (request.getStatus() != null
                    || request.getDailyTokenQuota() != null
                    || request.getGradeLevel() != null
                    || request.getAcademicYear() != null) {
                throw new AccessDeniedException("Giáo viên chỉ được phép cập nhật tên lớp và mô tả; không có quyền đổi khối, năm học, hạn mức token hoặc trạng thái lớp.");
            }
        }

        // Cập nhật tên lớp / năm học nếu có
        String newClassName = request.getClassName() != null ? request.getClassName().trim() : classroom.getClassName();
        if (request.getClassName() != null && newClassName.isEmpty()) {
            throw new InvalidRequestException("Tên lớp không được để trống");
        }
        Integer newAcademicYear = request.getAcademicYear() != null ? request.getAcademicYear() : classroom.getAcademicYear();
        Integer newGradeLevel = request.getGradeLevel() != null ? request.getGradeLevel() : classroom.getGradeLevel();

        if (request.getClassName() != null || request.getGradeLevel() != null) {
            validateClassNameAndGradeLevel(newClassName, newGradeLevel);
        }

        if (!newClassName.equalsIgnoreCase(classroom.getClassName()) || !newAcademicYear.equals(classroom.getAcademicYear())) {
            if (classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndIdNotAndDeletedAtIsNull(
                    schoolId, newClassName, newAcademicYear, id)) {
                throw new DataConflictException(String.format(
                        "Lớp học \"%s\" đã tồn tại trong năm học %d của trường",
                        newClassName, newAcademicYear));
            }
            classroom.setClassName(newClassName);
            classroom.setAcademicYear(newAcademicYear);
        }

        if (request.getGradeLevel() != null) {
            classroom.setGradeLevel(request.getGradeLevel());
        }

        if (request.getDescription() != null) {
            classroom.setDescription(request.getDescription().trim());
        }

        if (request.getDailyTokenQuota() != null) {
            classroom.setDailyTokenQuota(request.getDailyTokenQuota());
        }

        boolean newlyArchived = false;
        if (request.getStatus() != null) {
            String requestedStatus = request.getStatus().trim().toUpperCase(Locale.ROOT);
            if ("ACTIVE".equals(requestedStatus) && !"ACTIVE".equalsIgnoreCase(classroom.getStatus())) {
                validateNoActiveEnrollmentConflictsOnReactivate(id, schoolId);
            }
            newlyArchived = "ARCHIVED".equals(requestedStatus) && !"ARCHIVED".equalsIgnoreCase(classroom.getStatus());
            classroom.setStatus(requestedStatus);
        }

        // Cập nhật giáo viên (chỉ School Admin mới được đổi hoặc bỏ gán)
        if (userPrincipal.getRole() == UserRole.SCHOOL_ADMIN) {
            if (Boolean.TRUE.equals(request.getClearTeacher())) {
                classroom.setTeacher(null);
            } else if (request.getTeacherId() != null) {
                User teacher = validateAndGetTeacher(request.getTeacherId(), schoolId);
                classroom.setTeacher(teacher);
            }
        }

        Classroom updated = classroomRepository.save(classroom);
        if (newlyArchived) {
            archiveClassroomAssignmentsAndFinalizeSubmissions(id);
        }
        long studentCount = classStudentRepository.countByClassroomIdAndStatus(id, "ACTIVE");

        return mapToResponse(updated, studentCount);
    }

    private void archiveClassroomAssignmentsAndFinalizeSubmissions(UUID classroomId) {
        if (assignmentRepository != null) {
            List<Assignment> activeAssignments = assignmentRepository
                    .findByClassroomIdInAndStatusAndDeletedAtIsNull(List.of(classroomId), AssignmentStatus.ACTIVE);
            if (!activeAssignments.isEmpty()) {
                for (Assignment assignment : activeAssignments) {
                    assignment.setStatus(AssignmentStatus.ARCHIVED);
                }
                assignmentRepository.saveAll(activeAssignments);
            }
        }
        if (assignmentSubmissionRepository != null) {
            int missedCount = assignmentSubmissionRepository.finalizeUnsubmittedByClassroomIds(
                    List.of(classroomId),
                    List.of(SubmissionStatus.NOT_STARTED, SubmissionStatus.IN_PROGRESS),
                    AssignmentStatus.CANCELLED,
                    SubmissionStatus.MISSED,
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            log.info("Archived classroom {}: finalized {} unsubmitted submissions as MISSED (0.00)",
                    classroomId, missedCount);
        }
    }

    /**
     * Ngăn mở lại lớp ARCHIVED nếu học sinh cũ của lớp đã chuyển sang một lớp ACTIVE khác,
     * bảo toàn quy tắc mỗi học sinh chỉ thuộc tối đa một lớp đang hoạt động tại một thời điểm.
     */
    private void validateNoActiveEnrollmentConflictsOnReactivate(UUID classroomId, UUID schoolId) {
        List<ClassStudent> roster = classStudentRepository.findActiveRosterWithStudents(classroomId, schoolId);
        if (roster == null || roster.isEmpty()) {
            return;
        }
        Set<UUID> studentUids = roster.stream()
                .map(ClassStudent::getStudent)
                .filter(Objects::nonNull)
                .map(User::getUid)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (studentUids.isEmpty()) {
            return;
        }
        List<ClassStudent> conflicts = classStudentRepository.findActiveEnrollmentsByStudentUids(studentUids)
                .stream()
                .filter(cs -> cs.getStudent() != null
                        && cs.getClassroom() != null
                        && !classroomId.equals(cs.getClassroom().getId()))
                .toList();
        if (conflicts.isEmpty()) {
            return;
        }
        String sample = conflicts.stream()
                .limit(3)
                .map(cs -> {
                    User st = cs.getStudent();
                    String code = st.getStudentCode() != null && !st.getStudentCode().isBlank()
                            ? " (" + st.getStudentCode() + ")"
                            : "";
                    return st.getFullName() + code + " đang ở lớp " + cs.getClassroom().getClassName();
                })
                .collect(Collectors.joining(", "));
        String extra = conflicts.size() > 3 ? " và " + (conflicts.size() - 3) + " học sinh khác" : "";
        throw new DataConflictException(
                "Không thể kích hoạt lại lớp vì " + conflicts.size()
                        + " học sinh đã chuyển sang lớp đang hoạt động khác: " + sample + extra + ".");
    }

    @Override
    @Transactional(readOnly = true)
    public ClassroomResponse getClassroomById(UUID id, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        if (schoolId == null) {
            throw new AccessDeniedException("Người dùng không thuộc trường học nào");
        }
        Classroom classroom = findClassroomInTenant(id, schoolId);

        // Kiểm tra phân quyền truy cập chi tiết lớp
        if (userPrincipal.getRole() == UserRole.TEACHER) {
            UUID currentTeacherUid = UUID.fromString(userPrincipal.getUid());
            if (classroom.getTeacher() == null || !classroom.getTeacher().getUid().equals(currentTeacherUid)) {
                throw new AccessDeniedException("Bạn không được phân công phụ trách lớp học này!");
            }
        } else if (userPrincipal.getRole() == UserRole.SCHOOL_STUDENT) {
            UUID currentStudentUid = UUID.fromString(userPrincipal.getUid());
            if (!classStudentRepository.existsByClassroomIdAndStudentUid(id, currentStudentUid)) {
                throw new AccessDeniedException("Bạn không phải là thành viên của lớp học này!");
            }
        }

        long studentCount = classStudentRepository.countByClassroomIdAndStatus(id, "ACTIVE");
        return mapToResponse(classroom, studentCount);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<ClassroomResponse> getSchoolClassrooms(
            String search, Integer gradeLevel, Integer academicYear, String status, Pageable pageable, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        if (schoolId == null) {
            throw new AccessDeniedException("Người dùng không thuộc trường học nào");
        }
        String trimmedSearch = (search != null && !search.trim().isEmpty()) ? search.trim() : null;
        String normalizedStatus = normalizeClassroomStatusFilter(status);

        Page<Classroom> page = classroomRepository.searchSchoolClassrooms(
                schoolId, trimmedSearch, gradeLevel, academicYear, normalizedStatus, pageable);

        List<ClassroomResponse> content = mapClassroomsBatch(page.getContent());

        return PaginatedResponse.<ClassroomResponse>builder()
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
    public PaginatedResponse<ClassroomResponse> getTeacherClassrooms(
            Integer academicYear, String status, Pageable pageable, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        if (schoolId == null) {
            throw new AccessDeniedException("Người dùng không thuộc trường học nào");
        }
        UUID teacherUid = UUID.fromString(userPrincipal.getUid());
        String normalizedStatus = normalizeClassroomStatusFilter(status);

        Page<Classroom> page = classroomRepository.searchTeacherClassrooms(
                schoolId, teacherUid, academicYear, normalizedStatus, pageable);

        List<ClassroomResponse> content = mapClassroomsBatch(page.getContent());

        return PaginatedResponse.<ClassroomResponse>builder()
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
    public List<ClassroomResponse> getStudentClassrooms(UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());
        List<Classroom> classrooms = classStudentRepository.findClassroomsByStudentUid(studentUid);

        return mapClassroomsBatch(classrooms);
    }

    private List<ClassroomResponse> mapClassroomsBatch(List<Classroom> classrooms) {
        if (classrooms.isEmpty()) {
            return List.of();
        }
        List<UUID> classroomIds = classrooms.stream().map(Classroom::getId).toList();
        java.util.Map<UUID, Long> countMap = classStudentRepository
                .countByClassroomIdsAndStatus(classroomIds, "ACTIVE")
                .stream()
                .collect(Collectors.toMap(
                        row -> (UUID) row[0],
                        row -> ((Number) row[1]).longValue()));
        return classrooms.stream()
                .map(c -> mapToResponse(c, countMap.getOrDefault(c.getId(), 0L)))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void deleteClassroom(UUID id, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        if (schoolId == null) {
            throw new AccessDeniedException("Người dùng không thuộc trường học nào");
        }
        Classroom classroom = findClassroomInTenant(id, schoolId);

        // Chỉ School Admin mới được xóa lớp học
        if (userPrincipal.getRole() != UserRole.SCHOOL_ADMIN) {
            throw new AccessDeniedException("Chỉ School Admin mới có quyền xóa lớp học!");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        classroom.setDeletedAt(now);
        classroom.setStatus("DELETED");
        classroomRepository.save(classroom);
        if (cascadeSoftDeleteHelper != null) {
            cascadeSoftDeleteHelper.softDeleteAssignmentsByClassroom(classroom.getId(), now);
        }
        log.info("Soft-deleted classroom {} by School Admin {}", classroom.getClassCode(), userPrincipal.getUid());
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

    private Classroom findClassroomInTenant(UUID id, UUID schoolId) {
        return classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lớp học với ID: " + id));
    }

    private User validateAndGetTeacher(UUID teacherId, UUID schoolId) {
        User teacher = userRepository.findById(teacherId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giáo viên với ID: " + teacherId));

        if (teacher.getRole() != UserRole.TEACHER) {
            throw new InvalidRequestException("Người dùng " + teacher.getUserName() + " không phải là giáo viên");
        }

        if (teacher.getSchool() == null || !schoolId.equals(teacher.getSchool().getId())) {
            throw new InvalidRequestException("Giáo viên không thuộc trường học này");
        }

        if (teacher.getDeletedAt() != null || teacher.getAccountStatus() == AccountStatus.DEACTIVATED) {
            throw new InvalidRequestException("Tài khoản giáo viên đã bị vô hiệu hóa hoặc đã bị xóa");
        }

        return teacher;
    }

    private ClassroomResponse mapToResponse(Classroom classroom, Long studentCount) {
        TeacherSummaryDto teacherSummary = null;
        if (classroom.getTeacher() != null) {
            User t = classroom.getTeacher();
            teacherSummary = TeacherSummaryDto.builder()
                    .uid(t.getUid())
                    .fullName(t.getFullName())
                    .email(t.getEmail())
                    .phoneNumber(t.getPhoneNumber())
                    .build();
        }

        Integer dailyTokenQuota = classroom.getDailyTokenQuota();
        if (dailyTokenQuota == null && classroom.getSchool() != null) {
            dailyTokenQuota = classroom.getSchool().getDefaultDailyStudentQuota();
        }

        return ClassroomResponse.builder()
                .id(classroom.getId())
                .schoolId(classroom.getSchool() != null ? classroom.getSchool().getId() : null)
                .schoolName(classroom.getSchool() != null ? classroom.getSchool().getName() : null)
                .schoolCode(classroom.getSchool() != null ? classroom.getSchool().getSchoolCode() : null)
                .className(classroom.getClassName())
                .classCode(classroom.getClassCode())
                .gradeLevel(classroom.getGradeLevel())
                .academicYear(classroom.getAcademicYear())
                .description(classroom.getDescription())
                .dailyTokenQuota(dailyTokenQuota)
                .status(classroom.getStatus())
                .teacher(teacherSummary)
                .studentCount(studentCount != null ? studentCount : 0L)
                .createdAt(classroom.getCreatedAt())
                .updatedAt(classroom.getUpdatedAt())
                .build();
    }

    /**
     * Validates grade level bounds (1..12) and rejects class names whose explicit grade prefix
     * conflicts with the selected grade level (e.g., "10A3" assigned to grade 12).
     */
    private void validateClassNameAndGradeLevel(String className, Integer gradeLevel) {
        if (gradeLevel == null) {
            return;
        }
        if (gradeLevel < MIN_GRADE_LEVEL || gradeLevel > MAX_GRADE_LEVEL) {
            throw new InvalidRequestException("Khối lớp phải nằm trong khoảng từ 1 đến 12");
        }
        Integer detectedGrade = extractGradeFromClassName(className);
        if (detectedGrade != null && !detectedGrade.equals(gradeLevel)) {
            throw new InvalidRequestException(String.format(
                    "Tên lớp \"%s\" thuộc khối %d, không khớp với khối %d đã chọn",
                    className, detectedGrade, gradeLevel));
        }
    }

    private Integer extractGradeFromClassName(String className) {
        if (className == null || className.isBlank()) {
            return null;
        }
        String normalized = Normalizer.normalize(className.trim(), Normalizer.Form.NFD);
        String noAccent = COMBINING_MARKS.matcher(normalized)
                .replaceAll("")
                .replace("đ", "d")
                .replace("Đ", "D")
                .toUpperCase(Locale.ROOT);
        Matcher matcher = LEADING_GRADE_PATTERN.matcher(noAccent);
        if (matcher.find()) {
            return Integer.parseInt(matcher.group(1));
        }
        return null;
    }

    private String normalizeClassroomStatusFilter(String status) {
        if (status == null || status.trim().isEmpty()) {
            return null;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("ACTIVE", "INACTIVE", "ARCHIVED").contains(normalized)) {
            throw new InvalidRequestException("Trạng thái lớp học không hợp lệ: " + status);
        }
        return normalized;
    }
}
