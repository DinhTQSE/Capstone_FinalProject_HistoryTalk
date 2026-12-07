package com.historytalk.dto.school;

import com.historytalk.entity.enums.EnterprisePackage;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The System Admin creates a school without the policy flag: the School Admin accepts it on first sign-in. */
class CreateSchoolRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    void schoolWithoutThePolicyFlagIsValid() {
        CreateSchoolRequest request = CreateSchoolRequest.builder()
                .name("Trường THPT Chu Văn An")
                .contactEmail("contact@cva.edu.vn")
                .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                .build();

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void packageIsStillRequired() {
        CreateSchoolRequest request = CreateSchoolRequest.builder()
                .name("Trường THPT Chu Văn An")
                .contactEmail("contact@cva.edu.vn")
                .build();

        assertThat(validator.validate(request))
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactly("packageType");
    }
}
