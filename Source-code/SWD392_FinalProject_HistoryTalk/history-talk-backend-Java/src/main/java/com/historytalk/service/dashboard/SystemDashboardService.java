package com.historytalk.service.dashboard;

import com.historytalk.dto.dashboard.DashboardChatActivityResponse;
import com.historytalk.dto.dashboard.DashboardContentSummaryResponse;
import com.historytalk.dto.dashboard.DashboardOverviewResponse;
import com.historytalk.dto.dashboard.DashboardPaymentResponse;
import com.historytalk.dto.dashboard.DashboardQuizAnalyticsResponse;
import com.historytalk.dto.dashboard.DashboardRevenueResponse;
import com.historytalk.dto.dashboard.DashboardSystemHealthResponse;
import com.historytalk.dto.dashboard.DashboardTierAnalyticsResponse;
import com.historytalk.dto.dashboard.DashboardTokenUsageResponse;
import com.historytalk.dto.dashboard.DashboardUserAnalyticsResponse;

import java.time.LocalDate;
import java.util.UUID;

public interface SystemDashboardService {

    default DashboardOverviewResponse getOverview() {
        return getOverview("ALL");
    }

    default DashboardOverviewResponse getOverview(String scope) {
        return getOverview(scope, null);
    }

    DashboardOverviewResponse getOverview(String scope, UUID schoolId);

    default DashboardUserAnalyticsResponse getUserAnalytics(LocalDate from, LocalDate to, String granularity) {
        return getUserAnalytics(from, to, granularity, "ALL");
    }

    default DashboardUserAnalyticsResponse getUserAnalytics(LocalDate from, LocalDate to, String granularity, String scope) {
        return getUserAnalytics(from, to, granularity, scope, null);
    }

    DashboardUserAnalyticsResponse getUserAnalytics(LocalDate from, LocalDate to, String granularity, String scope, UUID schoolId);

    default DashboardContentSummaryResponse getContentSummary() {
        return getContentSummary("ALL");
    }

    default DashboardContentSummaryResponse getContentSummary(String scope) {
        return getContentSummary(scope, null);
    }

    DashboardContentSummaryResponse getContentSummary(String scope, UUID schoolId);

    default DashboardChatActivityResponse getChatActivity(LocalDate from, LocalDate to, String granularity) {
        return getChatActivity(from, to, granularity, "ALL");
    }

    default DashboardChatActivityResponse getChatActivity(LocalDate from, LocalDate to, String granularity, String scope) {
        return getChatActivity(from, to, granularity, scope, null);
    }

    DashboardChatActivityResponse getChatActivity(LocalDate from, LocalDate to, String granularity, String scope, UUID schoolId);

    DashboardSystemHealthResponse getSystemHealth();

    default DashboardRevenueResponse getRevenue(LocalDate from, LocalDate to, String granularity) {
        return getRevenue(from, to, granularity, "ALL");
    }

    default DashboardRevenueResponse getRevenue(LocalDate from, LocalDate to, String granularity, String scope) {
        return getRevenue(from, to, granularity, scope, null);
    }

    DashboardRevenueResponse getRevenue(LocalDate from, LocalDate to, String granularity, String scope, UUID schoolId);

    default DashboardPaymentResponse getPayments(LocalDate from, LocalDate to, String granularity) {
        return getPayments(from, to, granularity, "ALL");
    }

    default DashboardPaymentResponse getPayments(LocalDate from, LocalDate to, String granularity, String scope) {
        return getPayments(from, to, granularity, scope, null);
    }

    DashboardPaymentResponse getPayments(LocalDate from, LocalDate to, String granularity, String scope, UUID schoolId);

    DashboardTierAnalyticsResponse getTiers(LocalDate from, LocalDate to, String granularity);

    default DashboardQuizAnalyticsResponse getQuiz(LocalDate from, LocalDate to, String granularity) {
        return getQuiz(from, to, granularity, "ALL");
    }

    default DashboardQuizAnalyticsResponse getQuiz(LocalDate from, LocalDate to, String granularity, String scope) {
        return getQuiz(from, to, granularity, scope, null);
    }

    DashboardQuizAnalyticsResponse getQuiz(LocalDate from, LocalDate to, String granularity, String scope, UUID schoolId);

    default DashboardTokenUsageResponse getTokens(LocalDate from, LocalDate to, String granularity) {
        return getTokens(from, to, granularity, "ALL");
    }

    default DashboardTokenUsageResponse getTokens(LocalDate from, LocalDate to, String granularity, String scope) {
        return getTokens(from, to, granularity, scope, null);
    }

    DashboardTokenUsageResponse getTokens(LocalDate from, LocalDate to, String granularity, String scope, UUID schoolId);
}
