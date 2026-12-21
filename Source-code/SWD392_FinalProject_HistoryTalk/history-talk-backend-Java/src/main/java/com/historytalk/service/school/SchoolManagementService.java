package com.historytalk.service.school;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.school.CreateSchoolAdminRequest;
import com.historytalk.dto.school.CreateSchoolRequest;
import com.historytalk.dto.school.ResetPasswordResponse;
import com.historytalk.dto.school.SchoolAdminResponse;
import com.historytalk.dto.school.SchoolResponse;
import com.historytalk.dto.school.SchoolTokenQuotaResponse;
import com.historytalk.dto.school.UpdateSchoolAdminRequest;
import com.historytalk.dto.school.UpdateSchoolRequest;
import com.historytalk.entity.enums.SchoolStatus;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface SchoolManagementService {

    SchoolResponse createSchool(CreateSchoolRequest request);

    SchoolResponse getSchoolById(UUID schoolId);

    SchoolResponse updateSchool(UUID schoolId, UpdateSchoolRequest request);

    SchoolResponse updateSchoolStatus(UUID schoolId, SchoolStatus status);

    /**
     * A School Admin accepts the local-history content policy for their school (asked on first sign-in).
     * Until then, teachers cannot create local contexts or characters. Accepting again keeps the first record.
     */
    SchoolResponse acceptLocalHistoryPolicy(UUID schoolId, UUID schoolAdminUid);

    PaginatedResponse<SchoolResponse> getSchools(String search, Pageable pageable);

    SchoolAdminResponse createSchoolAdmin(CreateSchoolAdminRequest request);

    PaginatedResponse<SchoolAdminResponse> getSchoolAdmins(UUID schoolId, String search, Boolean active, Pageable pageable);

    SchoolAdminResponse updateSchoolAdmin(UUID adminId, UpdateSchoolAdminRequest request);

    SchoolAdminResponse updateSchoolAdminStatus(UUID adminId, boolean active);

    void deleteSchoolAdmin(UUID adminId);

    ResetPasswordResponse resetSchoolAdminPassword(UUID adminId);

    SchoolTokenQuotaResponse getSchoolTokenQuota(UUID schoolId);
}
