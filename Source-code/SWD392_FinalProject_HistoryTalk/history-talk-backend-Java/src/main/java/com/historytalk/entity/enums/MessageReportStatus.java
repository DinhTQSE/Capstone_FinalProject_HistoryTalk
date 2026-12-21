package com.historytalk.entity.enums;

public enum MessageReportStatus {
    /** Waiting for the reporter's school admin. */
    PENDING_SCHOOL,
    /** Waiting for a system admin: a customer's report, or one a school admin escalated. */
    PENDING_SYSTEM,
    RESOLVED,
    REJECTED
}
