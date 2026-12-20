package com.historytalk.service.school.student;

import com.historytalk.dto.school.ImportedStudentAccountDto;
import com.historytalk.dto.school.StudentImportContext;
import com.historytalk.dto.school.StudentImportResultDto;
import com.historytalk.dto.school.StudentImportRowDto;
import com.historytalk.entity.enums.Gender;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.school.SchoolRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.format.DateTimeParseException;
import java.time.ZoneOffset;
import java.util.*;
import java.util.regex.Pattern;

@Slf4j
@RequiredArgsConstructor
public abstract class AbstractStudentImportProcessor implements StudentImportProcessor {

    protected final UserRepository userRepository;
    protected final SchoolRepository schoolRepository;
    protected final PasswordEncoder passwordEncoder;

    @Value("${historytalk.saas.student.shadow-email-domain:saas.historytalk.vn}")
    protected String shadowEmailDomain = "saas.historytalk.vn";

    private static final Pattern STUDENT_CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{2,30}$");
    private static final String CHAR_POOL = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private final SecureRandom secureRandom = new SecureRandom();

    @Override
    @Transactional
    public StudentImportResultDto processImport(MultipartFile file, StudentImportContext context) {
        if (file == null || file.isEmpty()) {
            throw new InvalidRequestException("Tệp tải lên không được để trống");
        }

        School school = schoolRepository.findById(context.getSchoolId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy trường học với ID: " + context.getSchoolId()));

        StudentImportResultDto resultDto = StudentImportResultDto.builder()
                .errors(new ArrayList<>())
                .successfulAccounts(new ArrayList<>())
                .build();

        // Step 1: Parse Records from file
        List<StudentImportRowDto> rawRows = parseRecords(file);
        resultDto.setTotalRows(rawRows.size());

        if (rawRows.isEmpty()) {
            throw new InvalidRequestException("Tệp không có dòng dữ liệu nào");
        }

        // Step 2: Validate each row
        List<StudentImportRowDto> validRows = validateRows(rawRows, context, resultDto);

        // Step 3: Polymorphic - Verify & deduct Token Quota (Shared Pool: 0 upfront deduction)
        verifyAndDeductQuota(validRows, context, school);

        // Step 4: Persist Accounts & Generate Passwords
        persistAccounts(validRows, context, school, resultDto);

        resultDto.setSuccessCount(resultDto.getSuccessfulAccounts().size());
        resultDto.setFailureCount(resultDto.getErrors().size());
        resultDto.setTotalTokensAllocated(0);
        resultDto.setRemainingSchoolTokens(school.getUnallocatedTokenQuota() != null ? school.getUnallocatedTokenQuota() : 0);

        log.info("Finished student import for school {}: {} succeeded, {} failed (Pure Shared Pool - 0 upfront tokens deducted)",
                school.getSchoolCode(), resultDto.getSuccessCount(), resultDto.getFailureCount());

        return resultDto;
    }

    protected List<StudentImportRowDto> parseRecords(MultipartFile file) {
        String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";
        if (!originalName.endsWith(".csv")) {
            throw new InvalidRequestException("Định dạng tệp không được hỗ trợ. Vui lòng tải lên tệp .csv hợp lệ");
        }

        List<StudentImportRowDto> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            stripUtf8Bom(reader);
            try (CSVParser parser = CSVFormat.DEFAULT
                    .builder()
                    .setHeader()
                    .setSkipHeaderRecord(true)
                    .setIgnoreHeaderCase(true)
                    .setTrim(true)
                    .build()
                    .parse(reader)) {

                int rowNumber = 1;
                for (CSVRecord record : parser) {
                    rowNumber++;
                    String studentCode = getRecordValue(record, "student_code");
                    String fullName = getRecordValue(record, "full_name");
                    String email = getRecordValue(record, "email");
                    String dobStr = getRecordValue(record, "dob");
                    String gender = getRecordValue(record, "gender");
                    String phoneNumber = getRecordValue(record, "phone_number");
                    String password = getRecordValue(record, "password");
                    String additionalTokenStr = getRecordValue(record, "additional_token");
                    String classCode = getRecordValue(record, "class_code");

                    LocalDate dob = null;
                    if (dobStr != null && !dobStr.isEmpty()) {
                        try {
                            dob = LocalDate.parse(dobStr);
                        } catch (DateTimeParseException ignored) {
                            // Sẽ validate ở bước sau
                        }
                    }

                    Integer additionalToken = 0;
                    if (additionalTokenStr != null && !additionalTokenStr.isEmpty()) {
                        try {
                            additionalToken = Integer.parseInt(additionalTokenStr);
                        } catch (NumberFormatException ignored) {}
                    }

                    rows.add(StudentImportRowDto.builder()
                            .rowNumber(rowNumber)
                            .studentCode(studentCode)
                            .fullName(fullName)
                            .email(email)
                            .dob(dob)
                            .gender(gender)
                            .phoneNumber(phoneNumber)
                            .password(password)
                            .additionalToken(additionalToken)
                            .classCode(classCode)
                            .build());
                }
            }
        } catch (Exception e) {
            log.error("Error reading CSV file: {}", e.getMessage(), e);
            throw new InvalidRequestException("Không thể đọc tệp CSV. Vui lòng kiểm tra mã hóa UTF-8 và định dạng tệp");
        }

        return rows;
    }

    private void stripUtf8Bom(BufferedReader reader) throws java.io.IOException {
        reader.mark(1);
        int firstChar = reader.read();
        if (firstChar != '\uFEFF' && firstChar != -1) {
            reader.reset();
        }
    }

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final int MAX_CSV_ADDITIONAL_TOKEN = 50_000;

    protected List<StudentImportRowDto> validateRows(
            List<StudentImportRowDto> rows,
            StudentImportContext context,
            StudentImportResultDto resultDto) {

        List<StudentImportRowDto> validRows = new ArrayList<>();
        Set<String> seenStudentCodes = new HashSet<>();
        Set<String> seenEmails = new HashSet<>();
        LocalDate minDob = LocalDate.of(1900, 1, 1);
        LocalDate maxDob = LocalDate.now(ZoneOffset.UTC).minusYears(5);

        for (StudentImportRowDto row : rows) {
            boolean hasError = false;

            if (row.getFullName() == null || row.getFullName().trim().isEmpty()) {
                addError(resultDto, row.getRowNumber(), row.getStudentCode(), "full_name", "Họ tên không được để trống");
                hasError = true;
            }

            if (row.getDob() == null) {
                addError(resultDto, row.getRowNumber(), row.getStudentCode(), "dob", "Ngày sinh sai định dạng (yêu cầu YYYY-MM-DD)");
                hasError = true;
            } else if (row.getDob().isBefore(minDob) || row.getDob().isAfter(maxDob)) {
                addError(resultDto, row.getRowNumber(), row.getStudentCode(), "dob", "Ngày sinh không hợp lệ (từ 1900-01-01 và học sinh tối thiểu 5 tuổi)");
                hasError = true;
            }

            if (row.getAdditionalToken() != null && (row.getAdditionalToken() < 0 || row.getAdditionalToken() > MAX_CSV_ADDITIONAL_TOKEN)) {
                addError(resultDto, row.getRowNumber(), row.getStudentCode(), "additional_token",
                        "additional_token phải nằm trong khoảng 0 đến " + MAX_CSV_ADDITIONAL_TOKEN);
                hasError = true;
            }

            if (row.getStudentCode() != null && !row.getStudentCode().trim().isEmpty()) {
                String code = row.getStudentCode().trim();
                if (!STUDENT_CODE_PATTERN.matcher(code).matches()) {
                    addError(resultDto, row.getRowNumber(), code, "student_code", "Mã học sinh chỉ được chứa chữ cái, chữ số, dấu gạch ngang hoặc gạch dưới (2-30 ký tự)");
                    hasError = true;
                } else if (!seenStudentCodes.add(code.toLowerCase())) {
                    addError(resultDto, row.getRowNumber(), code, "student_code", "Mã học sinh bị trùng trong tệp");
                    hasError = true;
                } else if (userRepository.existsBySchoolIdAndStudentCodeIgnoreCase(context.getSchoolId(), code)) {
                    addError(resultDto, row.getRowNumber(), code, "student_code", "Mã học sinh đã tồn tại trong trường");
                    hasError = true;
                }
            }

            if (row.getEmail() != null && !row.getEmail().trim().isEmpty()) {
                String em = row.getEmail().trim().toLowerCase();
                if (!EMAIL_PATTERN.matcher(em).matches()) {
                    addError(resultDto, row.getRowNumber(), row.getStudentCode(), "email", "Email không đúng định dạng");
                    hasError = true;
                } else if (!seenEmails.add(em)) {
                    addError(resultDto, row.getRowNumber(), row.getStudentCode(), "email", "Email bị trùng trong tệp");
                    hasError = true;
                } else if (userRepository.existsByEmailIgnoreCase(em)) {
                    addError(resultDto, row.getRowNumber(), row.getStudentCode(), "email", "Email đã được sử dụng trong hệ thống");
                    hasError = true;
                }
            }

            if (!hasError) {
                validRows.add(row);
            }
        }

        return validRows;
    }

    protected void persistAccounts(
            List<StudentImportRowDto> validRows,
            StudentImportContext context,
            School school,
            StudentImportResultDto resultDto) {

        if (!validRows.isEmpty() && school.getMaxStudents() != null && school.getMaxStudents() > 0) {
            long currentStudents = userRepository.countBySchoolIdAndRole(school.getId(), UserRole.SCHOOL_STUDENT);
            if (currentStudents + validRows.size() > school.getMaxStudents()) {
                throw new InvalidRequestException(String.format(
                        "Số lượng học sinh sau khi nhập (%d) vượt quá giới hạn tối đa của trường (%d học sinh).",
                        currentStudents + validRows.size(), school.getMaxStudents()));
            }
        }

        int dailyBaseLimit = (school.getDefaultDailyStudentQuota() != null && school.getDefaultDailyStudentQuota() > 0)
                ? school.getDefaultDailyStudentQuota()
                : 1000;
        int schoolPool = school.getUnallocatedTokenQuota() != null ? Math.max(0, school.getUnallocatedTokenQuota()) : 0;
        int fullYear = Year.now(ZoneOffset.UTC).getValue();
        int currentYear = fullYear % 100;
        long nextSequence = userRepository.countBySchoolIdAndRole(school.getId(), UserRole.SCHOOL_STUDENT);
        Set<String> batchUsedCodes = new HashSet<>();
        Set<String> batchUsedUserNames = new HashSet<>();
        Set<String> batchUsedEmails = new HashSet<>();

        for (StudentImportRowDto row : validRows) {
            GeneratedIdentity identity = generateUniqueStudentIdentity(
                    school, currentYear, row.getStudentCode(), row.getEmail(),
                    nextSequence, batchUsedCodes, batchUsedUserNames, batchUsedEmails);
            nextSequence = identity.nextSequence();
            String studentCode = identity.studentCode();
            String userName = identity.userName();
            String email = identity.email();

            String rawPassword = (row.getPassword() != null && row.getPassword().trim().length() >= 6)
                    ? row.getPassword().trim()
                    : studentCode + "@" + fullYear;

            int extraToken = row.getAdditionalToken() != null ? Math.max(0, row.getAdditionalToken()) : 0;
            int effectiveDailyAvailable = Math.min(dailyBaseLimit + extraToken, schoolPool);

            Gender gender = null;
            if (row.getGender() != null && !row.getGender().trim().isEmpty()) {
                String g = row.getGender().trim().toUpperCase(Locale.ROOT);
                if ("MALE".equals(g) || "M".equals(g) || "NAM".equals(g)) {
                    gender = Gender.MALE;
                } else if ("FEMALE".equals(g) || "F".equals(g) || "NU".equals(g) || "NỮ".equals(g)) {
                    gender = Gender.FEMALE;
                }
            }

            User student = User.builder()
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

            User saved = userRepository.save(student);

            resultDto.getSuccessfulAccounts().add(ImportedStudentAccountDto.builder()
                    .uid(saved.getUid())
                    .studentCode(studentCode)
                    .userName(userName)
                    .fullName(saved.getFullName())
                    .email(email)
                    .allocatedToken(effectiveDailyAvailable)
                    .initialPassword(rawPassword)
                    .build());
        }
    }

    protected record GeneratedIdentity(String studentCode, String userName, String email, long nextSequence) {
    }

    /**
     * Generates a collision-free (studentCode, userName, shadowEmail) tuple even when previously
     * imported students were soft-deleted (their user_name/email remain reserved by DB unique keys).
     */
    protected GeneratedIdentity generateUniqueStudentIdentity(
            School school,
            int currentYear,
            String requestedCode,
            String requestedEmail,
            long sequenceCursor,
            Set<String> batchUsedCodes,
            Set<String> batchUsedUserNames,
            Set<String> batchUsedEmails) {

        boolean hasExplicitCode = requestedCode != null && !requestedCode.trim().isEmpty();
        boolean hasExplicitEmail = requestedEmail != null && !requestedEmail.trim().isEmpty();
        String explicitEmail = hasExplicitEmail ? requestedEmail.trim().toLowerCase() : null;
        String schoolPrefix = school.getSchoolCode().toLowerCase();

        long seq = sequenceCursor;
        String studentCode;
        String userName;
        String email;

        if (hasExplicitCode) {
            studentCode = requestedCode.trim();
            String baseUserName = String.format("%s_hs_%s",
                    schoolPrefix, studentCode.toLowerCase().replaceAll("[^a-z0-9]", "_"));
            userName = baseUserName;
            email = hasExplicitEmail ? explicitEmail : String.format("%s@%s", userName, shadowEmailDomain);
            int suffix = 1;
            while (batchUsedUserNames.contains(userName)
                    || userRepository.existsByUserNameIgnoreCase(userName)
                    || (!hasExplicitEmail && (batchUsedEmails.contains(email) || userRepository.existsByEmailIgnoreCase(email)))) {
                userName = baseUserName + "_" + suffix++;
                email = hasExplicitEmail ? explicitEmail : String.format("%s@%s", userName, shadowEmailDomain);
            }
        } else {
            do {
                seq++;
                studentCode = String.format("%s_HS%02d%05d", school.getSchoolCode(), currentYear, seq);
                userName = String.format("%s_hs_%s",
                        schoolPrefix, studentCode.toLowerCase().replaceAll("[^a-z0-9]", "_"));
                email = hasExplicitEmail ? explicitEmail : String.format("%s@%s", userName, shadowEmailDomain);
            } while (batchUsedCodes.contains(studentCode.toLowerCase())
                    || batchUsedUserNames.contains(userName)
                    || (!hasExplicitEmail && batchUsedEmails.contains(email))
                    || userRepository.existsBySchoolIdAndStudentCodeIgnoreCase(school.getId(), studentCode)
                    || userRepository.existsByUserNameIgnoreCase(userName)
                    || (!hasExplicitEmail && userRepository.existsByEmailIgnoreCase(email)));
        }

        batchUsedCodes.add(studentCode.toLowerCase());
        batchUsedUserNames.add(userName);
        batchUsedEmails.add(email);
        return new GeneratedIdentity(studentCode, userName, email, seq);
    }

    protected void addError(StudentImportResultDto resultDto, int rowNumber, String studentCode, String field, String message) {
        resultDto.getErrors().add(StudentImportResultDto.ImportErrorDetail.builder()
                .rowNumber(rowNumber)
                .studentCode(studentCode)
                .field(field)
                .message(message)
                .build());
    }

    private String getRecordValue(CSVRecord record, String header) {
        try {
            return record.isMapped(header) ? record.get(header) : null;
        } catch (Exception e) {
            return null;
        }
    }

    // Các bước ĐA HÌNH
    protected abstract void verifyAndDeductQuota(List<StudentImportRowDto> rows, StudentImportContext context, School school);
}
