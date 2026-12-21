package com.historytalk.dto.school;

import com.historytalk.entity.enums.SchoolStatus;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateSchoolStatusRequest {

    @NotNull(message = "Trạng thái trường không được để trống")
    private SchoolStatus status;
}
