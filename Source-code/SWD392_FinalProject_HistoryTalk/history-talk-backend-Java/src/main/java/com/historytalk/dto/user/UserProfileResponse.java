package com.historytalk.dto.user;

import com.historytalk.entity.enums.Gender;
import com.historytalk.entity.enums.UserRole;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class UserProfileResponse {
    private String uid;
    private String userName;
    private String email;
    private UserRole role;
    private String fullName;
    private LocalDate dob;
    private Gender gender;
    private String phoneNumber;
    private String address;
    private String avatarUrl;
    private String tierId;
    private String tierTitle;
    private LocalDateTime subscriptionEndTime;
    private Integer token;
    private LocalDateTime lastActiveDate;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime deletedAt;
    private String schoolId;
    private String schoolName;
    private String schoolCode;
    private Boolean mustChangePassword;
    /** Feature codes of the current tier, in FeatureCode order. */
    private List<String> features;
}
