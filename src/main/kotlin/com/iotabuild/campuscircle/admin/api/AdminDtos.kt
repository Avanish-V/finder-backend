package com.iotabuild.campuscircle.admin.api

import java.time.Instant
import java.util.UUID

data class AdminMeResponse(
    val adminId: UUID,
    val supabaseUserId: UUID,
    val email: String,
    val role: String,
    val aal: String,
    val permissions: List<String>
)

data class PagedResponse<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int
)

data class MetricDefinition(
    val key: String,
    val label: String,
    val value: Long,
    val definition: String,
    val window: String,
    val source: String
)

data class StatusCount(
    val status: String,
    val count: Long
)

data class DashboardOverviewResponse(
    val timezone: String,
    val generatedAt: Instant,
    val windowDays: Int,
    val metrics: List<MetricDefinition>,
    val projectStatusBreakdown: List<StatusCount>,
    val applicationStatusBreakdown: List<StatusCount>
)

data class TrendPoint(
    val date: String,
    val newUsers: Long,
    val projectsCreated: Long,
    val applicationsSubmitted: Long,
    val activeUsers: Long
)

data class DashboardTrendsResponse(
    val timezone: String,
    val interval: String,
    val from: String,
    val to: String,
    val points: List<TrendPoint>
)

data class AdminUserSummary(
    val uid: String,
    val name: String,
    val email: String,
    val tagline: String,
    val isVerified: Boolean,
    val githubUsername: String?,
    val auraPoints: Int,
    val college: String?,
    val course: String?,
    val projectsCount: Long,
    val applicationsCount: Long,
    val createdAt: Instant?,
    val lastActiveAt: Instant?,
    val appStatus: String
)

data class AdminEducationDto(
    val college: String?,
    val specialization: String?,
    val course: String?,
    val courseStart: String?,
    val courseEnd: String?,
    val cgpa: String?
)

data class AdminUserDetail(
    val uid: String,
    val name: String,
    val email: String,
    val image: String?,
    val tagline: String,
    val summary: String,
    val lookingFor: String,
    val gender: String,
    val isVerified: Boolean,
    val githubUsername: String?,
    val auraPoints: Int,
    val skills: List<String>,
    val education: AdminEducationDto?,
    val projectsCount: Long,
    val applicationsCount: Long,
    val createdAt: Instant?,
    val lastActiveAt: Instant?,
    val appStatus: String
)

data class UserActivityItem(
    val id: String,
    val userId: String,
    val userName: String?,
    val eventType: String,
    val entityType: String?,
    val entityId: String?,
    val summary: String,
    val createdAt: Instant
)

data class AdminProjectItem(
    val id: UUID,
    val title: String,
    val collabType: String,
    val status: String,
    val participantsNeeded: Int,
    val authorId: String,
    val authorName: String?,
    val rolesCount: Long,
    val applicationsCount: Long,
    val createdAt: Instant
)

data class AdminOpportunityItem(
    val id: UUID,
    val collabId: UUID,
    val collabTitle: String?,
    val roleTitle: String,
    val roleDescription: String,
    val requiredSkills: List<String>,
    val isActive: Boolean,
    val applicationsCount: Long,
    val createdAt: Instant
)

data class AdminApplicationItem(
    val id: UUID,
    val collabId: UUID,
    val collabTitle: String?,
    val roleId: String?,
    val senderId: String,
    val senderName: String?,
    val senderEmail: String?,
    val status: String,
    val createdAt: Instant
)

data class EventTypeCount(
    val eventType: String,
    val count: Long
)

data class EngagementAnalyticsResponse(
    val timezone: String,
    val windowDays: Int,
    val dau: Long,
    val mau: Long,
    val dauMauRatio: Double,
    val activityByType: List<EventTypeCount>,
    val definition: String
)

data class RetentionCohortRow(
    val cohortWeek: String,
    val cohortSize: Long,
    val returned7d: Long,
    val returned7dRate: Double
)

data class RetentionAnalyticsResponse(
    val timezone: String,
    val definition: String,
    val cohorts: List<RetentionCohortRow>
)

data class AdminAuditLogItem(
    val id: UUID,
    val adminUserId: UUID,
    val adminEmail: String?,
    val action: String,
    val resourceType: String,
    val resourceId: String?,
    val correlationId: String?,
    val createdAt: Instant
)

data class AdminNotificationOverviewResponse(
    val timezone: String,
    val windowDays: Int,
    val totalDeliveries: Long,
    val sentCount: Long,
    val failedCount: Long,
    val suppressedCount: Long,
    val pendingOutboxCount: Long,
    val failedOutboxCount: Long,
    val activeDevicesCount: Long,
    val deliveryStatusBreakdown: List<StatusCount>
)

data class AdminPushDeliveryItem(
    val id: UUID,
    val eventId: UUID,
    val eventType: String?,
    val recipientUserId: String,
    val recipientName: String?,
    val recipientEmail: String?,
    val channel: String,
    val status: String,
    val attemptCount: Int,
    val providerMessageId: String?,
    val lastError: String?,
    val createdAt: Instant,
    val updatedAt: Instant
)

data class AdminPushOutboxItem(
    val id: UUID,
    val eventType: String,
    val aggregateType: String,
    val aggregateId: String,
    val recipientUserId: String,
    val recipientName: String?,
    val status: String,
    val attemptCount: Int,
    val nextAttemptAt: Instant,
    val publishedAt: Instant?,
    val lastError: String?,
    val createdAt: Instant
)

data class AdminDeviceTokenItem(
    val id: Long,
    val userId: String,
    val userName: String?,
    val userEmail: String?,
    val tokenPreview: String,
    val deviceId: String?,
    val appVersion: String?,
    val isActive: Boolean,
    val lastSeenAt: Instant,
    val createdAt: Instant
)
