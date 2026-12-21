package com.historytalk.dto.school;

import com.historytalk.entity.enums.EnterprisePackage;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSchoolRequest {

    @NotBlank(message = "Tên trường không được để trống")
    @Size(max = 255, message = "Tên trường không được vượt quá 255 ký tự")
    private String name;

    @Size(max = 50, message = "Mã trường không được vượt quá 50 ký tự")
    private String schoolCode;

    @Size(max = 500, message = "Địa chỉ không được vượt quá 500 ký tự")
    private String address;

    @NotBlank(message = "Email liên hệ không được để trống")
    @Email(message = "Email liên hệ không hợp lệ")
    private String contactEmail;

    @Size(max = 20, message = "Số điện thoại liên hệ không được vượt quá 20 ký tự")
    private String contactPhone;

    @NotNull(message = "Loại gói không được để trống")
    private EnterprisePackage packageType;

    /**
     * Ignored: the school's own School Admin accepts the local-history content policy on first sign-in.
     * Kept optional so older clients that still send it are not rejected.
     */
    private Boolean localHistoryPolicyAccepted;

    private LocalDate subscriptionStartDate;

    private LocalDate subscriptionEndDate;

    @Min(value = 1, message = "Quỹ token tùy chỉnh phải lớn hơn 0")
    private Integer customTokenQuota;

    @Min(value = 1, message = "Số học sinh tối đa phải lớn hơn 0")
    @Max(value = 50000, message = "Số học sinh tối đa không vượt quá 50.000")
    private Integer maxStudents;

    @Min(value = 1, message = "Số giáo viên tối đa phải lớn hơn 0")
    @Max(value = 5000, message = "Số giáo viên tối đa không vượt quá 5.000")
    private Integer maxTeachers;

    @Min(value = 100, message = "Hạn mức ngày học sinh tối thiểu 100 token")
    @Max(value = 1000000, message = "Hạn mức ngày học sinh tối đa 1.000.000 token")
    private Integer defaultDailyStudentQuota;

    @Min(value = 100, message = "Hạn mức ngày giáo viên tối thiểu 100 token")
    @Max(value = 1000000, message = "Hạn mức ngày giáo viên tối đa 1.000.000 token")
    private Integer defaultDailyTeacherQuota;
}
