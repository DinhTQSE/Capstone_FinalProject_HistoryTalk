package com.historytalk.service.school.token;

import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;

import java.util.Collection;

/**
 * Shared daily quota resolution rules so enforcement, boosts, allocations, and dashboards agree
 * on the effective base limit and fallback defaults.
 */
public final class DailyTokenPolicy {

    public static final int DEFAULT_DAILY_STUDENT_QUOTA = 5000;
    public static final int DEFAULT_DAILY_TEACHER_QUOTA = 5000;

    private DailyTokenPolicy() {
    }

    public static int resolveStudentDefaultDailyLimit(School school) {
        if (school != null && school.getDefaultDailyStudentQuota() != null && school.getDefaultDailyStudentQuota() > 0) {
            return school.getDefaultDailyStudentQuota();
        }
        return DEFAULT_DAILY_STUDENT_QUOTA;
    }

    public static int resolveTeacherBaseDailyLimit(School school) {
        if (school != null && school.getDefaultDailyTeacherQuota() != null && school.getDefaultDailyTeacherQuota() > 0) {
            return school.getDefaultDailyTeacherQuota();
        }
        return DEFAULT_DAILY_TEACHER_QUOTA;
    }

    public static int resolveStudentBaseDailyLimit(School school, Collection<Classroom> classrooms) {
        if (classrooms != null) {
            for (Classroom classroom : classrooms) {
                if (classroom != null
                        && (classroom.getStatus() == null || "ACTIVE".equalsIgnoreCase(classroom.getStatus()))
                        && classroom.getDailyTokenQuota() != null
                        && classroom.getDailyTokenQuota() > 0) {
                    return classroom.getDailyTokenQuota();
                }
            }
        }
        return resolveStudentDefaultDailyLimit(school);
    }

    public static int resolveClassroomDailyLimit(School school, Classroom classroom) {
        if (classroom != null && classroom.getDailyTokenQuota() != null && classroom.getDailyTokenQuota() > 0) {
            return classroom.getDailyTokenQuota();
        }
        return resolveStudentDefaultDailyLimit(school);
    }

    public static int resolveUserBaseDailyLimit(User user, School school, Collection<Classroom> activeClassrooms) {
        if (user != null && user.getRole() == UserRole.TEACHER) {
            return resolveTeacherBaseDailyLimit(school);
        }
        return resolveStudentBaseDailyLimit(school, activeClassrooms);
    }
}
