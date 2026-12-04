package com.historytalk.dto.classroom;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromoteClassroomRequest {

    @NotBlank(message = "Tên lớp mới không được để trống")
    @Size(max = 100, message = "Tên lớp tối đa 100 ký tự")
    private String className;

    @Min(value = 1, message = "Khối lớp phải từ 1 đến 12")
    @Max(value = 12, message = "Khối lớp phải từ 1 đến 12")
    private Integer gradeLevel;

    @NotNull(message = "Năm học mới không được để trống")
    private Integer academicYear;

    private UUID teacherId;

    @Size(max = 500, message = "Mô tả tối đa 500 ký tự")
    private String description;

    @Min(value = 0, message = "Hạn mức token hàng ngày không được âm")
    private Integer dailyTokenQuota;

    private List<UUID> studentIds;
}
