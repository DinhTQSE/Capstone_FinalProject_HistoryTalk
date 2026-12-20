package com.historytalk.service.classroom;

import com.historytalk.dto.school.ImportedStudentAccountDto;
import com.historytalk.dto.school.StudentImportContext;
import com.historytalk.dto.school.StudentImportResultDto;
import com.historytalk.dto.school.StudentImportRowDto;
import com.historytalk.entity.classroom.ClassStudent;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.Gender;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.service.school.student.AbstractStudentImportProcessor;
import com.historytalk.entity.enums.ImportScope;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.Year;
import java.time.ZoneOffset;
import java.util.*;

@Slf4j
@Service
public class ClassroomImportProcessor extends AbstractStudentImportProcessor {

    private final ClassroomRepository classroomRepository;
    private final ClassStudentRepository classStudentRepository;

    @Override
    public ImportScope getScope() {
        return ImportScope.CLASSROOM;
    }

    public ClassroomImportProcessor(
            UserRepository userRepository,
            SchoolRepository schoolRepository,
            PasswordEncoder passwordEncoder,
            ClassroomRepository classroomRepository,
            ClassStudentRepository classStudentRepository) {
        super(userRepository, schoolRepository, passwordEncoder);
        this.classroomRepository = classroomRepository;
        this.classStudentRepository = classStudentRepository;
    }

    @Override
    @Transactional
    public StudentImportResultDto processImport(MultipartFile file, StudentImportContext context) {
        if (file == null || file.isEmpty()) {
            throw new InvalidRequestException("Tệp tải lên không được để trống");
        }
        if (context.getClassroomId() == null) {
            throw new InvalidRequestException("Cần chỉ định ID lớp học khi nhập dữ liệu vào lớp");
        }

        School school = schoolRepository.findById(context.getSchoolId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy trường học với ID: " + context.getSchoolId()));

        Classroom classroom = classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(context.getClassroomId(), context.getSchoolId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lớp học với ID: " + context.getClassroomId()));
        if (!"ACTIVE".equals(classroom.getStatus())) {
            throw new InvalidRequestException("Chỉ có thể nhập học sinh vào lớp đang hoạt động");
        }

        StudentImportResultDto resultDto = StudentImportResultDto.builder()
                .errors(new ArrayList<>())
                .successfulAccounts(new ArrayList<>())
                .build();

        List<StudentImportRowDto> rawRows = parseRecords(file);
        resultDto.setTotalRows(rawRows.size());
        if (rawRows.isEmpty()) {
            throw new InvalidRequestException("Tệp không có dòng dữ liệu nào");
        }

        List<RowPlan> plans = new ArrayList<>();
        Set<String> seenCodesInFile = new HashSet<>();
        Set<String> seenEmailsInFile = new HashSet<>();
        Set<UUID> seenExistingUidsInFile = new HashSet<>();

        for (StudentImportRowDto row : rawRows) {
            boolean hasError = false;
            String rawCode = row.getStudentCode() != null ? row.getStudentCode().trim() : null;
            String rawEmail = row.getEmail() != null ? row.getEmail().trim().toLowerCase() : null;

            // 1. Check if student already exists in this school
            Optional<User> existingStudentOpt = Optional.empty();
            if (rawCode != null && !rawCode.isEmpty()) {
                existingStudentOpt = userRepository.findBySchoolIdAndStudentCodeIgnoreCase(school.getId(), rawCode);
            }
            if (existingStudentOpt.isEmpty() && rawEmail != null && !rawEmail.isEmpty()) {
                existingStudentOpt = userRepository.findBySchoolIdAndEmailIgnoreCase(school.getId(), rawEmail);
            }

            if (existingStudentOpt.isPresent()) {
                User existingStudent = existingStudentOpt.get();
                if (existingStudent.getDeletedAt() != null
                        || existingStudent.getAccountStatus() == com.historytalk.entity.enums.AccountStatus.DEACTIVATED) {
                    addError(resultDto, row.getRowNumber(), rawCode, "student_code",
                            "Tài khoản học sinh đã bị vô hiệu hóa hoặc đã xóa, không thể thêm lại vào lớp");
                    continue;
                }
                // Prevent duplicate entries for the same existing student within one CSV file
                if (!seenExistingUidsInFile.add(existingStudent.getUid())) {
                    addError(resultDto, row.getRowNumber(), rawCode, "student_code", "Học sinh bị lặp lại trong tệp");
                    continue;
                }
                if (rawCode != null && !rawCode.isEmpty()) {
                    seenCodesInFile.add(rawCode.toLowerCase());
                }
                if (rawEmail != null && !rawEmail.isEmpty()) {
                    seenEmailsInFile.add(rawEmail);
                }
                // CASE 1: Học sinh ĐÃ TỒN TẠI trong trường
                Optional<ClassStudent> existingCs = classStudentRepository.findByClassroomIdAndStudentUid(classroom.getId(), existingStudent.getUid());
                boolean isCurrentlyActive = existingCs.isPresent() && "ACTIVE".equals(existingCs.get().getStatus());
                if (!isCurrentlyActive) {
                    List<Classroom> activeClasses = classStudentRepository.findActiveClassroomsByStudentUid(existingStudent.getUid());
                    Optional<Classroom> otherActiveClass = activeClasses.stream()
                            .filter(c -> !c.getId().equals(classroom.getId()))
                            .findFirst();
                    if (otherActiveClass.isPresent()) {
                        addError(resultDto, row.getRowNumber(), rawCode, "student_code",
                                String.format("Học sinh đã thuộc lớp đang hoạt động %s (mỗi học sinh chỉ được ở 1 lớp)",
                                        otherActiveClass.get().getClassName()));
                        continue;
                    }
                }
                plans.add(new RowPlan(row, existingStudent, true, isCurrentlyActive));
            } else {
                // CASE 2: Học sinh MỚI TINH cần onboarding
                if (row.getFullName() == null || row.getFullName().trim().isEmpty()) {
                    addError(resultDto, row.getRowNumber(), rawCode, "full_name", "Họ tên không được để trống");
                    hasError = true;
                }
                if (row.getDob() == null) {
                    addError(resultDto, row.getRowNumber(), rawCode, "dob", "Ngày sinh sai định dạng (yêu cầu YYYY-MM-DD)");
                    hasError = true;
                }
                if (rawCode != null && !rawCode.isEmpty()) {
                    if (!rawCode.matches("^[A-Za-z0-9_-]{2,30}$")) {
                        addError(resultDto, row.getRowNumber(), rawCode, "student_code", "Mã học sinh chỉ được chứa chữ cái, chữ số, dấu gạch ngang hoặc gạch dưới (2-30 ký tự)");
                        hasError = true;
                    } else if (!seenCodesInFile.add(rawCode.toLowerCase())) {
                        addError(resultDto, row.getRowNumber(), rawCode, "student_code", "Mã học sinh bị trùng trong tệp");
                        hasError = true;
                    }
                }
                if (rawEmail != null && !rawEmail.isEmpty()) {
                    if (!rawEmail.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")) {
                        addError(resultDto, row.getRowNumber(), rawCode, "email", "Email không đúng định dạng");
                        hasError = true;
                    } else if (!seenEmailsInFile.add(rawEmail)) {
                        addError(resultDto, row.getRowNumber(), rawCode, "email", "Email bị trùng trong tệp");
                        hasError = true;
                    } else if (userRepository.existsByEmailIgnoreCase(rawEmail)) {
                        addError(resultDto, row.getRowNumber(), rawCode, "email", "Email đã được sử dụng trong hệ thống");
                        hasError = true;
                    }
                }
                if (row.getDob() != null) {
                    java.time.LocalDate minDob = java.time.LocalDate.of(1900, 1, 1);
                    java.time.LocalDate maxDob = java.time.LocalDate.now(ZoneOffset.UTC).minusYears(5);
                    if (row.getDob().isBefore(minDob) || row.getDob().isAfter(maxDob)) {
                        addError(resultDto, row.getRowNumber(), rawCode, "dob", "Ngày sinh không hợp lệ (từ 1900-01-01 và học sinh tối thiểu 5 tuổi)");
                        hasError = true;
                    }
                }
                if (row.getAdditionalToken() != null && (row.getAdditionalToken() < 0 || row.getAdditionalToken() > 50_000)) {
                    addError(resultDto, row.getRowNumber(), rawCode, "additional_token",
                            "additional_token phải nằm trong khoảng 0 đến 50000");
                    hasError = true;
                }

                if (!hasError) {
                    plans.add(new RowPlan(row, null, false, false));
                }
            }
        }

        if (plans.isEmpty()) {
            resultDto.setSuccessCount(0);
            resultDto.setFailureCount(resultDto.getErrors().size());
            resultDto.setTotalTokensAllocated(0);
            resultDto.setRemainingSchoolTokens(school.getUnallocatedTokenQuota() != null ? Math.max(0, school.getUnallocatedTokenQuota()) : 0);
            return resultDto;
        }

        long newAccountCount = plans.stream().filter(p -> !p.isExisting).count();
        if (newAccountCount > 0 && school.getMaxStudents() != null && school.getMaxStudents() > 0) {
            long currentStudents = userRepository.countBySchoolIdAndRole(school.getId(), UserRole.SCHOOL_STUDENT);
            if (currentStudents + newAccountCount > school.getMaxStudents()) {
                throw new InvalidRequestException(String.format(
                        "Số lượng học sinh sau khi nhập (%d) vượt quá giới hạn tối đa của trường (%d học sinh).",
                        currentStudents + newAccountCount, school.getMaxStudents()));
            }
        }

        // Pure Shared Pool (Pay-As-You-Go):
        // Do NOT deduct upfront tokens from school.unallocatedTokenQuota when importing students.
        // Students draw from school.unallocatedTokenQuota only as they actually chat with AI,
        // bounded by their daily allowance (classroom.dailyTokenQuota or school.defaultDailyStudentQuota).
        int classDailyLimit = (classroom.getDailyTokenQuota() != null && classroom.getDailyTokenQuota() > 0)
                ? classroom.getDailyTokenQuota()
                : ((school.getDefaultDailyStudentQuota() != null && school.getDefaultDailyStudentQuota() > 0)
                        ? school.getDefaultDailyStudentQuota()
                        : 1000);
        int schoolPool = school.getUnallocatedTokenQuota() != null ? Math.max(0, school.getUnallocatedTokenQuota()) : 0;

        // Persist & Enroll
        int currentYear = Year.now(ZoneOffset.UTC).getValue() % 100;
        long nextSequence = userRepository.countBySchoolIdAndRole(school.getId(), UserRole.SCHOOL_STUDENT);
        Set<String> batchUsedCodes = new HashSet<>();
        Set<String> batchUsedUserNames = new HashSet<>();
        Set<String> batchUsedEmails = new HashSet<>();

        for (RowPlan plan : plans) {
            if (plan.isExisting) {
                User student = plan.existingStudent;
                if (!plan.alreadyEnrolled) {
                    Optional<ClassStudent> existingEnrollment = classStudentRepository.findByClassroomIdAndStudentUid(classroom.getId(), student.getUid());
                    if (existingEnrollment.isPresent()) {
                        ClassStudent cs = existingEnrollment.get();
                        cs.setStatus("ACTIVE");
                        classStudentRepository.save(cs);
                    } else {
                        classStudentRepository.save(ClassStudent.builder()
                                .classroom(classroom)
                                .student(student)
                                .status("ACTIVE")
                                .build());
                    }
                    log.info("Enrolled existing student {} ({}) into class {}", student.getFullName(), student.getStudentCode(), classroom.getClassCode());
                }
                resultDto.getSuccessfulAccounts().add(ImportedStudentAccountDto.builder()
                        .uid(student.getUid())
                        .studentCode(student.getStudentCode())
                        .userName(student.getUserName())
                        .fullName(student.getFullName())
                        .email(student.getEmail())
                        .allocatedToken(student.getToken() != null ? student.getToken() : 0)
                        .initialPassword(plan.alreadyEnrolled ? "(Đã có trong lớp từ trước)" : "(Tài khoản hiện có)")
                        .build());
            } else {
                StudentImportRowDto row = plan.row;
                GeneratedIdentity identity = generateUniqueStudentIdentity(
                        school, currentYear, row.getStudentCode(), row.getEmail(),
                        nextSequence, batchUsedCodes, batchUsedUserNames, batchUsedEmails);
                nextSequence = identity.nextSequence();
                String studentCode = identity.studentCode();
                String userName = identity.userName();
                String email = identity.email();

                int fullYear = java.time.Year.now(ZoneOffset.UTC).getValue();
                String rawPassword = (row.getPassword() != null && row.getPassword().trim().length() >= 6)
                        ? row.getPassword().trim()
                        : studentCode + "@" + fullYear;

                int extraToken = row.getAdditionalToken() != null ? Math.max(0, row.getAdditionalToken()) : 0;
                int effectiveDailyAvailable = Math.min(classDailyLimit + extraToken, schoolPool);

                Gender gender = null;
                if (row.getGender() != null && !row.getGender().trim().isEmpty()) {
                    String g = row.getGender().trim().toUpperCase(Locale.ROOT);
                    if ("MALE".equals(g) || "M".equals(g) || "NAM".equals(g)) gender = Gender.MALE;
                    else if ("FEMALE".equals(g) || "F".equals(g) || "NU".equals(g) || "NỮ".equals(g)) gender = Gender.FEMALE;
                }

                User newStudent = User.builder()
                        .userName(userName)
                        .email(email)
                        .password(passwordEncoder.encode(rawPassword))
                        .fullName(row.getFullName().trim())
                        .dob(row.getDob())
                        .gender(gender)
                        .phoneNumber(row.getPhoneNumber() != null ? row.getPhoneNumber().trim() : null)
                        .studentCode(studentCode)
                        .role(UserRole.SCHOOL_STUDENT)
                        .school(school)
                        .token(effectiveDailyAvailable)
                        .dailyTokensUsed(0)
                        .dailyBonusTokens(extraToken)
                        .lastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC))
                        .mustChangePassword(true)
                        .build();

                User savedStudent = userRepository.save(newStudent);

                classStudentRepository.save(ClassStudent.builder()
                        .classroom(classroom)
                        .student(savedStudent)
                        .status("ACTIVE")
                        .build());

                resultDto.getSuccessfulAccounts().add(ImportedStudentAccountDto.builder()
                        .uid(savedStudent.getUid())
                        .studentCode(studentCode)
                        .userName(userName)
                        .fullName(savedStudent.getFullName())
                        .email(email)
                        .allocatedToken(effectiveDailyAvailable)
                        .initialPassword(rawPassword)
                        .build());
            }
        }

        resultDto.setSuccessCount(resultDto.getSuccessfulAccounts().size());
        resultDto.setFailureCount(resultDto.getErrors().size());
        resultDto.setTotalTokensAllocated(0);
        resultDto.setRemainingSchoolTokens(schoolPool);

        return resultDto;
    }

    @Override
    protected void verifyAndDeductQuota(List<StudentImportRowDto> rows, StudentImportContext context, School school) {
        // Pure Shared Pool: Handled in processImport (0 upfront deduction)
    }

    private static class RowPlan {
        StudentImportRowDto row;
        User existingStudent;
        boolean isExisting;
        boolean alreadyEnrolled;

        RowPlan(StudentImportRowDto row, User existingStudent, boolean isExisting, boolean alreadyEnrolled) {
            this.row = row;
            this.existingStudent = existingStudent;
            this.isExisting = isExisting;
            this.alreadyEnrolled = alreadyEnrolled;
        }
    }
}
