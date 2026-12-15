package com.historytalk.service.school.student;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AbstractStudentImportProcessorCoverageTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private TestStudentImportProcessor processor;
    private School school;
    private StudentImportContext context;

    static class TestStudentImportProcessor extends AbstractStudentImportProcessor {
        TestStudentImportProcessor(UserRepository userRepository,
                                   SchoolRepository schoolRepository,
                                   PasswordEncoder passwordEncoder) {
            super(userRepository, schoolRepository, passwordEncoder);
        }

        @Override
        public com.historytalk.entity.enums.ImportScope getScope() {
            return com.historytalk.entity.enums.ImportScope.SCHOOL_WIDE;
        }

        @Override
        protected void verifyAndDeductQuota(List<StudentImportRowDto> rows, StudentImportContext context, School school) {
            // No-op in base processor coverage tests
        }
    }

    @BeforeEach
    void setUp() {
        processor = new TestStudentImportProcessor(userRepository, schoolRepository, passwordEncoder);
        school = School.builder()
                .id(UUID.randomUUID())
                .name("THPT Chu Van An")
                .schoolCode("CVA")
                .defaultDailyStudentQuota(2000)
                .unallocatedTokenQuota(50000)
                .build();
        context = StudentImportContext.builder()
                .schoolId(school.getId())
                .schoolCode(school.getSchoolCode())
                .operatorId(UUID.randomUUID())
                .operatorRole(UserRole.SCHOOL_ADMIN)
                .build();

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(passwordEncoder.encode(anyString())).thenAnswer(inv -> "ENC:" + inv.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getUid() == null) {
                u.setUid(UUID.randomUUID());
            }
            return u;
        });
    }

    @Test
    void processImport_nullOrEmptyFile_throwsInvalidRequest() {
        assertThatThrownBy(() -> processor.processImport(null, context))
                .isInstanceOf(InvalidRequestException.class);

        MockMultipartFile empty = new MockMultipartFile("file", "empty.csv", "text/csv", new byte[0]);
        assertThatThrownBy(() -> processor.processImport(empty, context))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void processImport_schoolNotFound_throwsResourceNotFound() {
        UUID missingSchoolId = UUID.randomUUID();
        when(schoolRepository.findById(missingSchoolId)).thenReturn(Optional.empty());
        StudentImportContext badCtx = StudentImportContext.builder().schoolId(missingSchoolId).build();
        MockMultipartFile csv = csvFile("students.csv", "student_code,full_name,dob\nHS01,Nguyen A,2010-01-01\n");

        assertThatThrownBy(() -> processor.processImport(csv, badCtx))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void processImport_unsupportedExtensionOrEmptyDataOrIoError_throwsInvalidRequest() throws Exception {
        MockMultipartFile xlsx = new MockMultipartFile("file", "students.xlsx", "application/octet-stream", "data".getBytes());
        assertThatThrownBy(() -> processor.processImport(xlsx, context))
                .isInstanceOf(InvalidRequestException.class);

        MockMultipartFile headerOnly = csvFile("students.csv", "student_code,full_name,dob\n");
        assertThatThrownBy(() -> processor.processImport(headerOnly, context))
                .isInstanceOf(InvalidRequestException.class);

        MultipartFile broken = mock(MultipartFile.class);
        when(broken.isEmpty()).thenReturn(false);
        when(broken.getOriginalFilename()).thenReturn("broken.csv");
        when(broken.getInputStream()).thenThrow(new IOException("read failed"));
        assertThatThrownBy(() -> processor.processImport(broken, context))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void processImport_validRowsWithBomExplicitAndAutoIdentityAndCollisions() {
        String csvContent = "\uFEFFstudent_code,full_name,email,dob,gender,phone_number,password,additional_token,class_code\n"
                + "HS-01,Nguyen Van An,an@example.com,2010-05-15,MALE,0901234567,CustomPass9,500,10A1\n"
                + ",Tran Thi Binh,,2010-06-20,FEMALE,,123,bad_num,10A1\n"
                + "HS-02,Le Van Cuong,,2010-07-21,OTHER,0909999999,,0,10A2\n";

        when(userRepository.countBySchoolIdAndRole(school.getId(), UserRole.SCHOOL_STUDENT)).thenReturn(0L);
        // Simulate username collision for HS-01 so suffix _1 is appended
        when(userRepository.existsByUserNameIgnoreCase("cva_hs_hs_01")).thenReturn(true);
        // Simulate auto-generated code collision on sequence 1 so sequence advances to 2
        when(userRepository.existsBySchoolIdAndStudentCodeIgnoreCase(eq(school.getId()), anyString()))
                .thenAnswer(inv -> {
                    String code = inv.getArgument(1);
                    return code.endsWith("00001");
                });

        StudentImportResultDto result = processor.processImport(csvFile("students.csv", csvContent), context);

        assertThat(result.getTotalRows()).isEqualTo(3);
        assertThat(result.getSuccessCount()).isEqualTo(3);
        assertThat(result.getFailureCount()).isEqualTo(0);
        assertThat(result.getTotalTokensAllocated()).isEqualTo(0);
        assertThat(result.getRemainingSchoolTokens()).isEqualTo(50000);

        // Row 1: explicit code, suffix _1 due to collision, custom password, extra token 500 -> 2500
        assertThat(result.getSuccessfulAccounts().get(0).getUserName()).isEqualTo("cva_hs_hs_01_1");
        assertThat(result.getSuccessfulAccounts().get(0).getEmail()).isEqualTo("an@example.com");
        assertThat(result.getSuccessfulAccounts().get(0).getInitialPassword()).isEqualTo("CustomPass9");
        assertThat(result.getSuccessfulAccounts().get(0).getAllocatedToken()).isEqualTo(2500);

        // Row 2: auto-generated code skipped 00001 -> 00002, shadow email, password < 6 chars -> fallback code@2026
        String autoCode = result.getSuccessfulAccounts().get(1).getStudentCode();
        assertThat(autoCode).endsWith("00002");
        assertThat(result.getSuccessfulAccounts().get(1).getEmail()).endsWith("@saas.historytalk.vn");
        assertThat(result.getSuccessfulAccounts().get(1).getInitialPassword()).isEqualTo(autoCode + "@2026");

        // Verify saved entities' genders
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository, times(3)).save(captor.capture());
        List<User> saved = captor.getAllValues();
        assertThat(saved.get(0).getGender()).isEqualTo(Gender.MALE);
        assertThat(saved.get(1).getGender()).isEqualTo(Gender.FEMALE);
        assertThat(saved.get(2).getGender()).isNull();
    }

    @Test
    void processImport_validationErrorsCollectAllIssuesAndSkipInvalidRows() {
        String csvContent = "student_code,full_name,email,dob\n"
                + "A,Missing Dob And Bad Code,dup@e.com,not-a-date\n"
                + "HS10,Valid First,dup@e.com,2010-01-01\n"
                + "hs10,Duplicate Code And Email,DUP@E.COM,2010-01-02\n"
                + "EXIST_CODE,Existing In Db,exist@e.com,2010-01-03\n"
                + "HS11,,ok@e.com,2010-01-04\n";

        when(userRepository.existsBySchoolIdAndStudentCodeIgnoreCase(school.getId(), "EXIST_CODE")).thenReturn(true);
        when(userRepository.existsByEmailIgnoreCase("exist@e.com")).thenReturn(true);

        // School with null quotas to cover default fallback branches
        school.setDefaultDailyStudentQuota(null);
        school.setUnallocatedTokenQuota(null);

        StudentImportResultDto result = processor.processImport(csvFile("students.csv", csvContent), context);

        assertThat(result.getTotalRows()).isEqualTo(5);
        assertThat(result.getSuccessCount()).isEqualTo(0);
        assertThat(result.getFailureCount()).isGreaterThanOrEqualTo(6);
        assertThat(result.getRemainingSchoolTokens()).isEqualTo(0);

        List<String> errorFields = result.getErrors().stream()
                .map(StudentImportResultDto.ImportErrorDetail::getField)
                .toList();
        assertThat(errorFields).contains("student_code", "dob", "email", "full_name");
    }

    private MockMultipartFile csvFile(String filename, String content) {
        return new MockMultipartFile("file", filename, "text/csv", content.getBytes(StandardCharsets.UTF_8));
    }
}
