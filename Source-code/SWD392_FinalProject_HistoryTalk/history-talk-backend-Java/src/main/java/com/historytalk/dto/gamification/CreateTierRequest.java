package com.historytalk.dto.gamification;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.historytalk.entity.enums.FeatureCode;
import lombok.*;

import java.util.Set;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CreateTierRequest {

    @NotBlank(message = "Mã gói không được để trống")
    @Size(max = 50, message = "Mã gói tối đa 50 ký tự")
    private String code;

    @NotBlank(message = "Title không được để trống")
    private String title;

    @NotNull(message = "level không được để trống")
    @Min(value = 0, message = "level phải >= 0")
    private Integer level;

    @NotNull(message = "dailyToken không được để trống")
    @Min(value = 1, message = "dailyToken phải >= 1")
    private Integer dailyToken;

    private Boolean isActive = true;

    /** Optional. Null means "no features" on create and "leave unchanged" on update. */
    private Set<FeatureCode> featureCodes;

    public CreateTierRequest(String code, String title, Integer level, Integer dailyToken, Boolean isActive) {
        this.code = code;
        this.title = title;
        this.level = level;
        this.dailyToken = dailyToken;
        this.isActive = isActive;
    }
}
