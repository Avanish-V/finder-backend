package com.iotabuild.campuscircle.admin.repository

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.admin.api.AdminApplicationItem
import com.iotabuild.campuscircle.admin.api.AdminDeviceTokenItem
import com.iotabuild.campuscircle.admin.api.AdminEducationDto
import com.iotabuild.campuscircle.admin.api.AdminNotificationOverviewResponse
import com.iotabuild.campuscircle.admin.api.AdminOpportunityItem
import com.iotabuild.campuscircle.admin.api.AdminProjectItem
import com.iotabuild.campuscircle.admin.api.AdminPushDeliveryItem
import com.iotabuild.campuscircle.admin.api.AdminPushOutboxItem
import com.iotabuild.campuscircle.admin.api.AdminUserDetail
import com.iotabuild.campuscircle.admin.api.AdminUserSummary
import com.iotabuild.campuscircle.admin.api.DashboardOverviewResponse
import com.iotabuild.campuscircle.admin.api.DashboardTrendsResponse
import com.iotabuild.campuscircle.admin.api.EngagementAnalyticsResponse
import com.iotabuild.campuscircle.admin.api.EventTypeCount
import com.iotabuild.campuscircle.admin.api.MetricDefinition
import com.iotabuild.campuscircle.admin.api.PagedResponse
import com.iotabuild.campuscircle.admin.api.RetentionAnalyticsResponse
import com.iotabuild.campuscircle.admin.api.RetentionCohortRow
import com.iotabuild.campuscircle.admin.api.StatusCount
import com.iotabuild.campuscircle.admin.api.TrendPoint
import com.iotabuild.campuscircle.admin.api.UserActivityItem
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.math.ceil

@Repository
class AdminMonitoringRepository(
    private val jdbcTemplate: JdbcTemplate,
    private val objectMapper: ObjectMapper
) {

    fun getOverview(windowDays: Int): DashboardOverviewResponse {
        val safeWindow = windowDays.coerceIn(1, 365)
        val now = Instant.now()
        val windowStart = Timestamp.from(now.minusSeconds(safeWindow.toLong() * 86_400L))
        val dayStart = Timestamp.from(LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant())
        val thirtyDaysAgo = Timestamp.from(now.minusSeconds(30L * 86_400L))

        val totalUsers = queryCount("SELECT COUNT(*) FROM public.users")
        val newUsers = queryCount(
            "SELECT COUNT(*) FROM public.users WHERE created_at IS NOT NULL AND created_at >= ?",
            windowStart
        )
        val totalProjects = queryCount("SELECT COUNT(*) FROM public.collabs")
        val projectsInWindow = queryCount(
            "SELECT COUNT(*) FROM public.collabs WHERE created_at >= ?",
            windowStart
        )
        val activeOpportunities = queryCount(
            "SELECT COUNT(*) FROM public.recruitment_roles WHERE is_active = TRUE"
        )
        val totalApplications = queryCount("SELECT COUNT(*) FROM public.collab_connect_requests")
        val dau = queryDistinctActiveUsers(dayStart, Timestamp.from(now))
        val mau = queryDistinctActiveUsers(thirtyDaysAgo, Timestamp.from(now))

        val projectStatuses = jdbcTemplate.query(
            "SELECT status, COUNT(*) AS cnt FROM public.collabs GROUP BY status ORDER BY cnt DESC"
        ) { rs, _ -> StatusCount(rs.getString("status"), rs.getLong("cnt")) }

        val applicationStatuses = jdbcTemplate.query(
            "SELECT status, COUNT(*) AS cnt FROM public.collab_connect_requests GROUP BY status ORDER BY cnt DESC"
        ) { rs, _ -> StatusCount(rs.getString("status"), rs.getLong("cnt")) }

        val metrics = listOf(
            MetricDefinition(
                key = "total_users",
                label = "Total registered users",
                value = totalUsers,
                definition = "All rows currently in public.users.",
                window = "All-time",
                source = "public.users"
            ),
            MetricDefinition(
                key = "new_users_period",
                label = "New users (${safeWindow}d)",
                value = newUsers,
                definition = "Users with recorded created_at >= now - ${safeWindow}d (UTC). Legacy users without created_at are excluded.",
                window = "Last $safeWindow days (UTC)",
                source = "public.users"
            ),
            MetricDefinition(
                key = "dau",
                label = "Daily active users (DAU)",
                value = dau,
                definition = "Distinct users with at least one qualifying activity event (project, application, post, aura, or activity event) since 00:00 UTC today.",
                window = "Today (UTC)",
                source = "collabs, collab_connect_requests, feed_post, aura_transactions, private.user_activity_events"
            ),
            MetricDefinition(
                key = "mau",
                label = "Monthly active users (MAU)",
                value = mau,
                definition = "Distinct users with at least one qualifying activity event in the preceding 30 days (UTC).",
                window = "Last 30 days (UTC)",
                source = "collabs, collab_connect_requests, feed_post, aura_transactions, private.user_activity_events"
            ),
            MetricDefinition(
                key = "total_projects",
                label = "Total collab projects",
                value = totalProjects,
                definition = "All collab projects in public.collabs.",
                window = "All-time",
                source = "public.collabs"
            ),
            MetricDefinition(
                key = "projects_period",
                label = "Projects created (${safeWindow}d)",
                value = projectsInWindow,
                definition = "Projects created in the last $safeWindow days (UTC).",
                window = "Last $safeWindow days (UTC)",
                source = "public.collabs"
            ),
            MetricDefinition(
                key = "active_opportunities",
                label = "Active opportunities",
                value = activeOpportunities,
                definition = "Open recruitment roles across collab projects where is_active = true.",
                window = "Current snapshot",
                source = "public.recruitment_roles"
            ),
            MetricDefinition(
                key = "total_applications",
                label = "Total applications",
                value = totalApplications,
                definition = "All collab role/connect applications in public.collab_connect_requests.",
                window = "All-time",
                source = "public.collab_connect_requests"
            )
        )

        return DashboardOverviewResponse(
            timezone = "UTC",
            generatedAt = now,
            windowDays = safeWindow,
            metrics = metrics,
            projectStatusBreakdown = projectStatuses,
            applicationStatusBreakdown = applicationStatuses
        )
    }

    fun getTrends(fromDate: LocalDate, toDate: LocalDate, interval: String): DashboardTrendsResponse {
        val safeInterval = when (interval.lowercase()) {
            "week" -> "week"
            "month" -> "month"
            else -> "day"
        }
        val effectiveFrom = if (fromDate.isAfter(toDate)) toDate.minusDays(30) else fromDate
        val fromTs = Timestamp.from(effectiveFrom.atStartOfDay(ZoneOffset.UTC).toInstant())
        val toExclusiveTs = Timestamp.from(toDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant())

        val sql = """
            WITH buckets AS (
                SELECT generate_series(
                    DATE_TRUNC(?, CAST(? AS timestamptz) AT TIME ZONE 'UTC'),
                    DATE_TRUNC(?, CAST(? AS timestamptz) AT TIME ZONE 'UTC'),
                    CAST(? AS interval)
                ) AS bucket
            ),
            new_u AS (
                SELECT DATE_TRUNC(?, created_at AT TIME ZONE 'UTC') AS bucket, COUNT(*) AS cnt
                FROM public.users
                WHERE created_at IS NOT NULL AND created_at >= ? AND created_at < ?
                GROUP BY 1
            ),
            new_p AS (
                SELECT DATE_TRUNC(?, created_at::timestamptz AT TIME ZONE 'UTC') AS bucket, COUNT(*) AS cnt
                FROM public.collabs
                WHERE created_at >= ? AND created_at < ?
                GROUP BY 1
            ),
            new_a AS (
                SELECT DATE_TRUNC(?, created_at::timestamptz AT TIME ZONE 'UTC') AS bucket, COUNT(*) AS cnt
                FROM public.collab_connect_requests
                WHERE created_at >= ? AND created_at < ?
                GROUP BY 1
            ),
            act AS (
                SELECT DATE_TRUNC(?, ts AT TIME ZONE 'UTC') AS bucket, COUNT(DISTINCT user_id) AS cnt
                FROM (
                    SELECT author_id AS user_id, created_at::timestamptz AS ts FROM public.collabs WHERE created_at >= ? AND created_at < ?
                    UNION ALL
                    SELECT sender_id AS user_id, created_at::timestamptz AS ts FROM public.collab_connect_requests WHERE created_at >= ? AND created_at < ?
                    UNION ALL
                    SELECT user_id, created_at AS ts FROM public.aura_transactions WHERE created_at >= ? AND created_at < ?
                    UNION ALL
                    SELECT user_id, created_at AS ts FROM private.user_activity_events WHERE created_at >= ? AND created_at < ?
                ) combined
                GROUP BY 1
            )
            SELECT to_char(b.bucket, 'YYYY-MM-DD') AS bucket_date,
                   COALESCE(u.cnt, 0) AS new_users,
                   COALESCE(p.cnt, 0) AS projects_created,
                   COALESCE(a.cnt, 0) AS applications_submitted,
                   COALESCE(act.cnt, 0) AS active_users
            FROM buckets b
            LEFT JOIN new_u u ON u.bucket = b.bucket
            LEFT JOIN new_p p ON p.bucket = b.bucket
            LEFT JOIN new_a a ON a.bucket = b.bucket
            LEFT JOIN act ON act.bucket = b.bucket
            ORDER BY b.bucket ASC
        """.trimIndent()

        val step = "1 $safeInterval"
        val points = jdbcTemplate.query(
            sql,
            { rs, _ ->
                TrendPoint(
                    date = rs.getString("bucket_date"),
                    newUsers = rs.getLong("new_users"),
                    projectsCreated = rs.getLong("projects_created"),
                    applicationsSubmitted = rs.getLong("applications_submitted"),
                    activeUsers = rs.getLong("active_users")
                )
            },
            safeInterval, fromTs, safeInterval, Timestamp.from(toDate.atStartOfDay(ZoneOffset.UTC).toInstant()), step,
            safeInterval, fromTs, toExclusiveTs,
            safeInterval, fromTs, toExclusiveTs,
            safeInterval, fromTs, toExclusiveTs,
            safeInterval, fromTs, toExclusiveTs, fromTs, toExclusiveTs, fromTs, toExclusiveTs, fromTs, toExclusiveTs
        )

        return DashboardTrendsResponse(
            timezone = "UTC",
            interval = safeInterval,
            from = effectiveFrom.toString(),
            to = toDate.toString(),
            points = points
        )
    }

    fun listUsers(
        page: Int,
        size: Int,
        search: String?,
        verified: Boolean?,
        status: String?,
        sort: String,
        dir: String
    ): PagedResponse<AdminUserSummary> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        val offset = safePage * safeSize
        val cleanSearch = search?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        val cleanStatus = status?.trim()?.uppercase()?.takeIf { it in setOf("ACTIVE", "INACTIVE", "UNINSTALLED") }

        val effectiveStatusExpr = """
            CASE
                WHEN u.app_status = 'UNINSTALLED' THEN 'UNINSTALLED'
                WHEN u.app_status = 'INACTIVE' OR (u.app_status = 'ACTIVE' AND u.last_active_at IS NOT NULL AND u.last_active_at < CURRENT_TIMESTAMP - INTERVAL '14 days') THEN 'INACTIVE'
                ELSE 'ACTIVE'
            END
        """.trimIndent()

        val conditions = mutableListOf<String>()
        val params = mutableListOf<Any>()

        if (cleanSearch != null) {
            conditions.add("(LOWER(u.name) LIKE ? OR LOWER(u.email) LIKE ? OR LOWER(COALESCE(u.github_username, '')) LIKE ?)")
            val pattern = "%${cleanSearch.lowercase()}%"
            params.add(pattern)
            params.add(pattern)
            params.add(pattern)
        }
        if (verified != null) {
            conditions.add("COALESCE(u.is_verified, FALSE) = ?")
            params.add(verified)
        }
        if (cleanStatus != null) {
            conditions.add("($effectiveStatusExpr) = ?")
            params.add(cleanStatus)
        }

        val whereClause = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        val sortExpr = when (sort.lowercase()) {
            "name" -> "LOWER(COALESCE(u.name, ''))"
            "email" -> "LOWER(COALESCE(u.email, ''))"
            "aura", "aurapoints", "aura_points" -> "u.aura_points"
            "createdat", "created_at" -> "u.created_at"
            "lastactiveat", "last_active_at" -> "u.last_active_at"
            else -> "u.aura_points"
        }
        val sortDir = if (dir.equals("asc", ignoreCase = true)) "ASC" else "DESC"

        val total = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM public.users u $whereClause",
            Long::class.java,
            *params.toTypedArray()
        ) ?: 0L

        val listSql = """
            SELECT u.id, u.name, u.email, u.tagline, COALESCE(u.is_verified, FALSE) AS is_verified,
                   u.github_username, u.aura_points, u.created_at, u.last_active_at,
                   ($effectiveStatusExpr) AS effective_status,
                   e.college, e.course,
                   (SELECT COUNT(*) FROM public.collabs c WHERE c.author_id = u.id) AS projects_count,
                   (SELECT COUNT(*) FROM public.collab_connect_requests r WHERE r.sender_id = u.id) AS applications_count
            FROM public.users u
            LEFT JOIN public.education e ON e.user_uid = u.id
            $whereClause
            ORDER BY $sortExpr $sortDir NULLS LAST, u.id ASC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val listParams = params.toMutableList().apply {
            add(safeSize)
            add(offset)
        }

        val items = jdbcTemplate.query(listSql, { rs: ResultSet, _: Int ->
            AdminUserSummary(
                uid = rs.getString("id"),
                name = rs.getString("name") ?: "",
                email = rs.getString("email") ?: "",
                tagline = rs.getString("tagline") ?: "",
                isVerified = rs.getBoolean("is_verified"),
                githubUsername = rs.getString("github_username"),
                auraPoints = rs.getInt("aura_points"),
                college = rs.getString("college"),
                course = rs.getString("course"),
                projectsCount = rs.getLong("projects_count"),
                applicationsCount = rs.getLong("applications_count"),
                createdAt = rs.getTimestamp("created_at")?.toInstant(),
                lastActiveAt = rs.getTimestamp("last_active_at")?.toInstant(),
                appStatus = rs.getString("effective_status") ?: "ACTIVE"
            )
        }, *listParams.toTypedArray())

        return toPagedResponse(items, safePage, safeSize, total)
    }

    fun getUserDetail(userId: String): AdminUserDetail? {
        val sql = """
            SELECT u.id, u.name, u.email, u.image, u.tagline, u.summary, u.looking_for, u.gender,
                   COALESCE(u.is_verified, FALSE) AS is_verified, u.github_username, u.aura_points,
                   u.skills::text AS skills_json, u.created_at, u.last_active_at,
                   CASE
                       WHEN u.app_status = 'UNINSTALLED' THEN 'UNINSTALLED'
                       WHEN u.app_status = 'INACTIVE' OR (u.app_status = 'ACTIVE' AND u.last_active_at IS NOT NULL AND u.last_active_at < CURRENT_TIMESTAMP - INTERVAL '14 days') THEN 'INACTIVE'
                       ELSE 'ACTIVE'
                   END AS effective_status,
                   e.college, e.specialization, e.course, e.course_start, e.course_end, e.cgpa,
                   (SELECT COUNT(*) FROM public.collabs c WHERE c.author_id = u.id) AS projects_count,
                   (SELECT COUNT(*) FROM public.collab_connect_requests r WHERE r.sender_id = u.id) AS applications_count
            FROM public.users u
            LEFT JOIN public.education e ON e.user_uid = u.id
            WHERE u.id = ?
            LIMIT 1
        """.trimIndent()

        return jdbcTemplate.query(sql, { rs: ResultSet, _: Int ->
            val education = if (rs.getString("college") != null || rs.getString("course") != null) {
                AdminEducationDto(
                    college = rs.getString("college"),
                    specialization = rs.getString("specialization"),
                    course = rs.getString("course"),
                    courseStart = rs.getString("course_start"),
                    courseEnd = rs.getString("course_end"),
                    cgpa = rs.getString("cgpa")
                )
            } else null

            AdminUserDetail(
                uid = rs.getString("id"),
                name = rs.getString("name") ?: "",
                email = rs.getString("email") ?: "",
                image = rs.getString("image"),
                tagline = rs.getString("tagline") ?: "",
                summary = rs.getString("summary") ?: "",
                lookingFor = rs.getString("looking_for") ?: "",
                gender = rs.getString("gender") ?: "UNSPECIFIED",
                isVerified = rs.getBoolean("is_verified"),
                githubUsername = rs.getString("github_username"),
                auraPoints = rs.getInt("aura_points"),
                skills = parseSkillNames(rs.getString("skills_json")),
                education = education,
                projectsCount = rs.getLong("projects_count"),
                applicationsCount = rs.getLong("applications_count"),
                createdAt = rs.getTimestamp("created_at")?.toInstant(),
                lastActiveAt = rs.getTimestamp("last_active_at")?.toInstant(),
                appStatus = rs.getString("effective_status") ?: "ACTIVE"
            )
        }, userId).firstOrNull()
    }

    fun listActivity(
        page: Int,
        size: Int,
        eventType: String?,
        userId: String?,
        from: Instant?,
        to: Instant?
    ): PagedResponse<UserActivityItem> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        val offset = safePage * safeSize

        val conditions = mutableListOf<String>()
        val params = mutableListOf<Any>()

        val cleanEventType = eventType?.trim()?.take(64)?.takeIf { it.isNotEmpty() }
        if (cleanEventType != null) {
            conditions.add("a.event_type = ?")
            params.add(cleanEventType)
        }
        val cleanUserId = userId?.trim()?.take(255)?.takeIf { it.isNotEmpty() }
        if (cleanUserId != null) {
            conditions.add("a.user_id = ?")
            params.add(cleanUserId)
        }
        if (from != null) {
            conditions.add("a.created_at >= ?")
            params.add(Timestamp.from(from))
        }
        if (to != null) {
            conditions.add("a.created_at <= ?")
            params.add(Timestamp.from(to))
        }

        val whereClause = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        val baseCte = """
            WITH unified_activity AS (
                SELECT e.id::text AS id, e.user_id, e.event_type, e.entity_type, e.entity_id,
                       COALESCE(e.metadata->>'summary', e.event_type) AS summary, e.created_at
                FROM private.user_activity_events e
                UNION ALL
                SELECT ('collab-' || c.id::text) AS id, c.author_id AS user_id, 'PROJECT_CREATED' AS event_type,
                       'COLLAB' AS entity_type, c.id::text AS entity_id,
                       ('Created project: ' || LEFT(c.title, 80)) AS summary, c.created_at::timestamptz AS created_at
                FROM public.collabs c
                UNION ALL
                SELECT ('app-' || r.id::text) AS id, r.sender_id AS user_id, 'APPLICATION_SUBMITTED' AS event_type,
                       'APPLICATION' AS entity_type, r.id::text AS entity_id,
                       ('Applied to collab (' || r.status || ')') AS summary, r.created_at::timestamptz AS created_at
                FROM public.collab_connect_requests r
                UNION ALL
                SELECT ('aura-' || t.id::text) AS id, t.user_id, ('AURA_' || t.rule_code) AS event_type,
                       'AURA' AS entity_type, t.id::text AS entity_id,
                       (t.amount || ' pts: ' || LEFT(COALESCE(t.description, t.rule_code), 80)) AS summary, t.created_at AS created_at
                FROM public.aura_transactions t
            )
        """.trimIndent()

        val total = jdbcTemplate.queryForObject(
            "$baseCte SELECT COUNT(*) FROM unified_activity a $whereClause",
            Long::class.java,
            *params.toTypedArray()
        ) ?: 0L

        val listSql = """
            $baseCte
            SELECT a.id, a.user_id, u.name AS user_name, a.event_type, a.entity_type, a.entity_id, a.summary, a.created_at
            FROM unified_activity a
            LEFT JOIN public.users u ON u.id = a.user_id
            $whereClause
            ORDER BY a.created_at DESC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val listParams = params.toMutableList().apply {
            add(safeSize)
            add(offset)
        }

        val items = jdbcTemplate.query(listSql, { rs: ResultSet, _: Int ->
            UserActivityItem(
                id = rs.getString("id"),
                userId = rs.getString("user_id"),
                userName = rs.getString("user_name"),
                eventType = rs.getString("event_type"),
                entityType = rs.getString("entity_type"),
                entityId = rs.getString("entity_id"),
                summary = rs.getString("summary") ?: "",
                createdAt = rs.getTimestamp("created_at").toInstant()
            )
        }, *listParams.toTypedArray())

        return toPagedResponse(items, safePage, safeSize, total)
    }

    fun listProjects(page: Int, size: Int, status: String?, search: String?): PagedResponse<AdminProjectItem> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        val offset = safePage * safeSize

        val conditions = mutableListOf<String>()
        val params = mutableListOf<Any>()

        val cleanStatus = status?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (cleanStatus != null) {
            conditions.add("c.status = ?")
            params.add(cleanStatus)
        }
        val cleanSearch = search?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        if (cleanSearch != null) {
            conditions.add("(LOWER(c.title) LIKE ? OR LOWER(c.collab_type) LIKE ?)")
            val pattern = "%${cleanSearch.lowercase()}%"
            params.add(pattern)
            params.add(pattern)
        }

        val whereClause = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        val total = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM public.collabs c $whereClause",
            Long::class.java,
            *params.toTypedArray()
        ) ?: 0L

        val listSql = """
            SELECT c.id, c.title, c.collab_type, c.status, COALESCE(c.participants_needed, 1) AS participants_needed,
                   c.author_id, u.name AS author_name, c.created_at,
                   (SELECT COUNT(*) FROM public.recruitment_roles rr WHERE rr.collab_id = c.id) AS roles_count,
                   (SELECT COUNT(*) FROM public.collab_connect_requests cr WHERE cr.collab_id = c.id) AS applications_count
            FROM public.collabs c
            LEFT JOIN public.users u ON u.id = c.author_id
            $whereClause
            ORDER BY c.created_at DESC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val listParams = params.toMutableList().apply {
            add(safeSize)
            add(offset)
        }

        val items = jdbcTemplate.query(listSql, { rs: ResultSet, _: Int ->
            AdminProjectItem(
                id = UUID.fromString(rs.getString("id")),
                title = rs.getString("title"),
                collabType = rs.getString("collab_type"),
                status = rs.getString("status"),
                participantsNeeded = rs.getInt("participants_needed"),
                authorId = rs.getString("author_id"),
                authorName = rs.getString("author_name"),
                rolesCount = rs.getLong("roles_count"),
                applicationsCount = rs.getLong("applications_count"),
                createdAt = rs.getTimestamp("created_at").toInstant()
            )
        }, *listParams.toTypedArray())

        return toPagedResponse(items, safePage, safeSize, total)
    }

    fun listOpportunities(page: Int, size: Int, active: Boolean?, search: String?): PagedResponse<AdminOpportunityItem> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        val offset = safePage * safeSize

        val conditions = mutableListOf<String>()
        val params = mutableListOf<Any>()

        if (active != null) {
            conditions.add("rr.is_active = ?")
            params.add(active)
        }
        val cleanSearch = search?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        if (cleanSearch != null) {
            conditions.add("(LOWER(rr.role_title) LIKE ? OR LOWER(COALESCE(c.title, '')) LIKE ?)")
            val pattern = "%${cleanSearch.lowercase()}%"
            params.add(pattern)
            params.add(pattern)
        }

        val whereClause = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        val total = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM public.recruitment_roles rr LEFT JOIN public.collabs c ON c.id = rr.collab_id $whereClause",
            Long::class.java,
            *params.toTypedArray()
        ) ?: 0L

        val listSql = """
            SELECT rr.id, rr.collab_id, c.title AS collab_title, rr.role_title, rr.role_description,
                   rr.required_skills::text AS required_skills_json, rr.is_active, rr.created_at,
                   (SELECT COUNT(*) FROM public.collab_connect_requests cr WHERE cr.role_id = rr.id::text) AS applications_count
            FROM public.recruitment_roles rr
            LEFT JOIN public.collabs c ON c.id = rr.collab_id
            $whereClause
            ORDER BY rr.created_at DESC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val listParams = params.toMutableList().apply {
            add(safeSize)
            add(offset)
        }

        val items = jdbcTemplate.query(listSql, { rs: ResultSet, _: Int ->
            AdminOpportunityItem(
                id = UUID.fromString(rs.getString("id")),
                collabId = UUID.fromString(rs.getString("collab_id")),
                collabTitle = rs.getString("collab_title"),
                roleTitle = rs.getString("role_title"),
                roleDescription = rs.getString("role_description"),
                requiredSkills = parseStringList(rs.getString("required_skills_json")),
                isActive = rs.getBoolean("is_active"),
                applicationsCount = rs.getLong("applications_count"),
                createdAt = rs.getTimestamp("created_at").toInstant()
            )
        }, *listParams.toTypedArray())

        return toPagedResponse(items, safePage, safeSize, total)
    }

    fun listApplications(page: Int, size: Int, status: String?, search: String?): PagedResponse<AdminApplicationItem> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        val offset = safePage * safeSize

        val conditions = mutableListOf<String>()
        val params = mutableListOf<Any>()

        val cleanStatus = status?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (cleanStatus != null) {
            conditions.add("cr.status = ?")
            params.add(cleanStatus)
        }
        val cleanSearch = search?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        if (cleanSearch != null) {
            conditions.add("(LOWER(COALESCE(c.title, '')) LIKE ? OR LOWER(COALESCE(u.name, '')) LIKE ? OR LOWER(COALESCE(u.email, '')) LIKE ?)")
            val pattern = "%${cleanSearch.lowercase()}%"
            params.add(pattern)
            params.add(pattern)
            params.add(pattern)
        }

        val whereClause = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        val total = jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*) FROM public.collab_connect_requests cr
            LEFT JOIN public.collabs c ON c.id = cr.collab_id
            LEFT JOIN public.users u ON u.id = cr.sender_id
            $whereClause
            """.trimIndent(),
            Long::class.java,
            *params.toTypedArray()
        ) ?: 0L

        val listSql = """
            SELECT cr.id, cr.collab_id, c.title AS collab_title, cr.role_id, cr.sender_id,
                   u.name AS sender_name, u.email AS sender_email, cr.status, cr.created_at
            FROM public.collab_connect_requests cr
            LEFT JOIN public.collabs c ON c.id = cr.collab_id
            LEFT JOIN public.users u ON u.id = cr.sender_id
            $whereClause
            ORDER BY cr.created_at DESC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val listParams = params.toMutableList().apply {
            add(safeSize)
            add(offset)
        }

        val items = jdbcTemplate.query(listSql, { rs: ResultSet, _: Int ->
            AdminApplicationItem(
                id = UUID.fromString(rs.getString("id")),
                collabId = UUID.fromString(rs.getString("collab_id")),
                collabTitle = rs.getString("collab_title"),
                roleId = rs.getString("role_id"),
                senderId = rs.getString("sender_id"),
                senderName = rs.getString("sender_name"),
                senderEmail = rs.getString("sender_email"),
                status = rs.getString("status"),
                createdAt = rs.getTimestamp("created_at").toInstant()
            )
        }, *listParams.toTypedArray())

        return toPagedResponse(items, safePage, safeSize, total)
    }

    fun getEngagementAnalytics(windowDays: Int): EngagementAnalyticsResponse {
        val safeWindow = windowDays.coerceIn(1, 365)
        val now = Instant.now()
        val dayStart = Timestamp.from(LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant())
        val thirtyDaysAgo = Timestamp.from(now.minusSeconds(30L * 86_400L))
        val windowStart = Timestamp.from(now.minusSeconds(safeWindow.toLong() * 86_400L))

        val dau = queryDistinctActiveUsers(dayStart, Timestamp.from(now))
        val mau = queryDistinctActiveUsers(thirtyDaysAgo, Timestamp.from(now))
        val ratio = if (mau == 0L) 0.0 else Math.round((dau.toDouble() / mau.toDouble()) * 1000.0) / 1000.0

        val breakdownSql = """
            SELECT event_type, COUNT(*) AS cnt
            FROM (
                SELECT event_type, created_at FROM private.user_activity_events WHERE created_at >= ?
                UNION ALL
                SELECT 'PROJECT_CREATED' AS event_type, created_at::timestamptz FROM public.collabs WHERE created_at >= ?
                UNION ALL
                SELECT 'APPLICATION_SUBMITTED' AS event_type, created_at::timestamptz FROM public.collab_connect_requests WHERE created_at >= ?
                UNION ALL
                SELECT ('AURA_' || rule_code) AS event_type, created_at FROM public.aura_transactions WHERE created_at >= ?
            ) e
            GROUP BY event_type
            ORDER BY cnt DESC
        """.trimIndent()

        val activityByType = jdbcTemplate.query(
            breakdownSql,
            { rs, _ -> EventTypeCount(rs.getString("event_type"), rs.getLong("cnt")) },
            windowStart, windowStart, windowStart, windowStart
        )

        return EngagementAnalyticsResponse(
            timezone = "UTC",
            windowDays = safeWindow,
            dau = dau,
            mau = mau,
            dauMauRatio = ratio,
            activityByType = activityByType,
            definition = "DAU = distinct users active since 00:00 UTC today; MAU = distinct users active in preceding 30 days (UTC)."
        )
    }

    fun getRetentionAnalytics(): RetentionAnalyticsResponse {
        val sql = """
            WITH cohorts AS (
                SELECT id AS user_id,
                       DATE_TRUNC('week', created_at AT TIME ZONE 'UTC') AS cohort_week,
                       created_at
                FROM public.users
                WHERE created_at IS NOT NULL
                  AND created_at >= NOW() - INTERVAL '12 weeks'
            ),
            activity AS (
                SELECT author_id AS user_id, created_at::timestamptz AS ts FROM public.collabs
                UNION ALL
                SELECT sender_id AS user_id, created_at::timestamptz AS ts FROM public.collab_connect_requests
                UNION ALL
                SELECT user_id, created_at AS ts FROM public.aura_transactions
                UNION ALL
                SELECT user_id, created_at AS ts FROM private.user_activity_events
            )
            SELECT to_char(c.cohort_week, 'YYYY-MM-DD') AS cohort_week,
                   COUNT(DISTINCT c.user_id) AS cohort_size,
                   COUNT(DISTINCT CASE
                       WHEN a.ts >= c.created_at + INTERVAL '1 day'
                        AND a.ts <= c.created_at + INTERVAL '7 days'
                       THEN c.user_id END) AS returned_7d
            FROM cohorts c
            LEFT JOIN activity a ON a.user_id = c.user_id
            GROUP BY c.cohort_week
            ORDER BY c.cohort_week DESC
        """.trimIndent()

        val rows = jdbcTemplate.query(sql) { rs, _ ->
            val size = rs.getLong("cohort_size")
            val returned = rs.getLong("returned_7d")
            val rate = if (size == 0L) 0.0 else Math.round((returned.toDouble() / size.toDouble()) * 1000.0) / 10.0
            RetentionCohortRow(
                cohortWeek = rs.getString("cohort_week"),
                cohortSize = size,
                returned7d = returned,
                returned7dRate = rate
            )
        }

        return RetentionAnalyticsResponse(
            timezone = "UTC",
            definition = "Weekly registration cohorts (users with recorded created_at) and % returning with qualifying activity between +1d and +7d.",
            cohorts = rows
        )
    }

    fun getNotificationOverview(windowDays: Int): AdminNotificationOverviewResponse {
        val safeWindow = windowDays.coerceIn(1, 365)
        val windowStart = Timestamp.from(Instant.now().minusSeconds(safeWindow.toLong() * 86_400L))

        val totalDeliveries = queryCount(
            "SELECT COUNT(*) FROM public.push_deliveries WHERE created_at >= ?",
            windowStart
        )
        val sentCount = queryCount(
            "SELECT COUNT(*) FROM public.push_deliveries WHERE created_at >= ? AND status = 'SENT'",
            windowStart
        )
        val failedCount = queryCount(
            "SELECT COUNT(*) FROM public.push_deliveries WHERE created_at >= ? AND status IN ('RETRYABLE_FAILURE', 'PERMANENT_FAILURE')",
            windowStart
        )
        val suppressedCount = queryCount(
            "SELECT COUNT(*) FROM public.push_deliveries WHERE created_at >= ? AND status = 'SUPPRESSED'",
            windowStart
        )
        val pendingOutboxCount = queryCount(
            "SELECT COUNT(*) FROM public.push_outbox_events WHERE status IN ('PENDING', 'PROCESSING')"
        )
        val failedOutboxCount = queryCount(
            "SELECT COUNT(*) FROM public.push_outbox_events WHERE status = 'FAILED'"
        )
        val activeDevicesCount = queryCount(
            "SELECT COUNT(*) FROM public.device_tokens WHERE is_active = TRUE"
        )

        val breakdown = jdbcTemplate.query(
            "SELECT status, COUNT(*) AS cnt FROM public.push_deliveries WHERE created_at >= ? GROUP BY status ORDER BY cnt DESC",
            { rs, _ -> StatusCount(rs.getString("status"), rs.getLong("cnt")) },
            windowStart
        )

        return AdminNotificationOverviewResponse(
            timezone = "UTC",
            windowDays = safeWindow,
            totalDeliveries = totalDeliveries,
            sentCount = sentCount,
            failedCount = failedCount,
            suppressedCount = suppressedCount,
            pendingOutboxCount = pendingOutboxCount,
            failedOutboxCount = failedOutboxCount,
            activeDevicesCount = activeDevicesCount,
            deliveryStatusBreakdown = breakdown
        )
    }

    fun listPushDeliveries(
        page: Int,
        size: Int,
        status: String?,
        eventType: String?,
        search: String?
    ): PagedResponse<AdminPushDeliveryItem> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        val offset = safePage * safeSize

        val conditions = mutableListOf<String>()
        val params = mutableListOf<Any>()

        val cleanStatus = status?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (cleanStatus == "FAILED") {
            conditions.add("d.status IN ('RETRYABLE_FAILURE', 'PERMANENT_FAILURE')")
        } else if (cleanStatus != null) {
            conditions.add("d.status = ?")
            params.add(cleanStatus)
        }

        val cleanEventType = eventType?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        if (cleanEventType != null) {
            conditions.add("o.event_type = ?")
            params.add(cleanEventType)
        }

        val cleanSearch = search?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        if (cleanSearch != null) {
            conditions.add("(LOWER(COALESCE(u.name, '')) LIKE ? OR LOWER(COALESCE(u.email, '')) LIKE ? OR LOWER(COALESCE(d.last_error, '')) LIKE ?)")
            val pattern = "%${cleanSearch.lowercase()}%"
            params.add(pattern)
            params.add(pattern)
            params.add(pattern)
        }

        val whereClause = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        val total = jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*) FROM public.push_deliveries d
            LEFT JOIN public.push_outbox_events o ON o.id = d.event_id
            LEFT JOIN public.users u ON u.id = d.recipient_user_id
            $whereClause
            """.trimIndent(),
            Long::class.java,
            *params.toTypedArray()
        ) ?: 0L

        val listSql = """
            SELECT d.id, d.event_id, o.event_type, d.recipient_user_id, u.name AS recipient_name, u.email AS recipient_email,
                   d.channel, d.status, d.attempt_count, d.provider_message_id, d.last_error, d.created_at, d.updated_at
            FROM public.push_deliveries d
            LEFT JOIN public.push_outbox_events o ON o.id = d.event_id
            LEFT JOIN public.users u ON u.id = d.recipient_user_id
            $whereClause
            ORDER BY d.created_at DESC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val listParams = params.toMutableList().apply {
            add(safeSize)
            add(offset)
        }

        val items = jdbcTemplate.query(listSql, { rs: ResultSet, _: Int ->
            AdminPushDeliveryItem(
                id = UUID.fromString(rs.getString("id")),
                eventId = UUID.fromString(rs.getString("event_id")),
                eventType = rs.getString("event_type"),
                recipientUserId = rs.getString("recipient_user_id"),
                recipientName = rs.getString("recipient_name"),
                recipientEmail = rs.getString("recipient_email"),
                channel = rs.getString("channel"),
                status = rs.getString("status"),
                attemptCount = rs.getInt("attempt_count"),
                providerMessageId = rs.getString("provider_message_id"),
                lastError = rs.getString("last_error"),
                createdAt = rs.getTimestamp("created_at").toInstant(),
                updatedAt = rs.getTimestamp("updated_at").toInstant()
            )
        }, *listParams.toTypedArray())

        return toPagedResponse(items, safePage, safeSize, total)
    }

    fun listPushOutbox(page: Int, size: Int, status: String?): PagedResponse<AdminPushOutboxItem> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        val offset = safePage * safeSize

        val cleanStatus = status?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val whereClause = if (cleanStatus != null) "WHERE o.status = ?" else ""
        val countParams = if (cleanStatus != null) arrayOf<Any>(cleanStatus) else emptyArray()

        val total = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM public.push_outbox_events o $whereClause",
            Long::class.java,
            *countParams
        ) ?: 0L

        val listSql = """
            SELECT o.id, o.event_type, o.aggregate_type, o.aggregate_id, o.recipient_user_id,
                   u.name AS recipient_name, o.status, o.attempt_count, o.next_attempt_at,
                   o.published_at, o.last_error, o.created_at
            FROM public.push_outbox_events o
            LEFT JOIN public.users u ON u.id = o.recipient_user_id
            $whereClause
            ORDER BY o.created_at DESC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val listParams = if (cleanStatus != null) {
            arrayOf<Any>(cleanStatus, safeSize, offset)
        } else {
            arrayOf<Any>(safeSize, offset)
        }

        val items = jdbcTemplate.query(listSql, { rs: ResultSet, _: Int ->
            AdminPushOutboxItem(
                id = UUID.fromString(rs.getString("id")),
                eventType = rs.getString("event_type"),
                aggregateType = rs.getString("aggregate_type"),
                aggregateId = rs.getString("aggregate_id"),
                recipientUserId = rs.getString("recipient_user_id"),
                recipientName = rs.getString("recipient_name"),
                status = rs.getString("status"),
                attemptCount = rs.getInt("attempt_count"),
                nextAttemptAt = rs.getTimestamp("next_attempt_at").toInstant(),
                publishedAt = rs.getTimestamp("published_at")?.toInstant(),
                lastError = rs.getString("last_error"),
                createdAt = rs.getTimestamp("created_at").toInstant()
            )
        }, *listParams)

        return toPagedResponse(items, safePage, safeSize, total)
    }

    fun listDeviceTokens(
        page: Int,
        size: Int,
        active: Boolean?,
        search: String?
    ): PagedResponse<AdminDeviceTokenItem> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        val offset = safePage * safeSize

        val conditions = mutableListOf<String>()
        val params = mutableListOf<Any>()

        if (active != null) {
            conditions.add("dt.is_active = ?")
            params.add(active)
        }
        val cleanSearch = search?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        if (cleanSearch != null) {
            conditions.add("(LOWER(COALESCE(u.name, '')) LIKE ? OR LOWER(COALESCE(u.email, '')) LIKE ? OR LOWER(COALESCE(dt.app_version, '')) LIKE ?)")
            val pattern = "%${cleanSearch.lowercase()}%"
            params.add(pattern)
            params.add(pattern)
            params.add(pattern)
        }

        val whereClause = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        val total = jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*) FROM public.device_tokens dt
            LEFT JOIN public.users u ON u.id = dt.user_id
            $whereClause
            """.trimIndent(),
            Long::class.java,
            *params.toTypedArray()
        ) ?: 0L

        val listSql = """
            SELECT dt.id, dt.user_id, u.name AS user_name, u.email AS user_email,
                   LEFT(dt.fcm_token, 8) || '...' AS token_preview,
                   dt.device_id, dt.app_version, dt.is_active, dt.last_seen_at, dt.created_at
            FROM public.device_tokens dt
            LEFT JOIN public.users u ON u.id = dt.user_id
            $whereClause
            ORDER BY dt.last_seen_at DESC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val listParams = params.toMutableList().apply {
            add(safeSize)
            add(offset)
        }

        val items = jdbcTemplate.query(listSql, { rs: ResultSet, _: Int ->
            AdminDeviceTokenItem(
                id = rs.getLong("id"),
                userId = rs.getString("user_id"),
                userName = rs.getString("user_name"),
                userEmail = rs.getString("user_email"),
                tokenPreview = rs.getString("token_preview") ?: "...",
                deviceId = rs.getString("device_id"),
                appVersion = rs.getString("app_version"),
                isActive = rs.getBoolean("is_active"),
                lastSeenAt = rs.getTimestamp("last_seen_at").toInstant(),
                createdAt = rs.getTimestamp("created_at").toInstant()
            )
        }, *listParams.toTypedArray())

        return toPagedResponse(items, safePage, safeSize, total)
    }

    private fun queryCount(sql: String, vararg args: Any): Long =
        jdbcTemplate.queryForObject(sql, Long::class.java, *args) ?: 0L

    private fun queryDistinctActiveUsers(from: Timestamp, to: Timestamp): Long {
        val sql = """
            SELECT COUNT(DISTINCT user_id) FROM (
                SELECT author_id AS user_id FROM public.collabs WHERE created_at >= ? AND created_at <= ?
                UNION
                SELECT sender_id AS user_id FROM public.collab_connect_requests WHERE created_at >= ? AND created_at <= ?
                UNION
                SELECT author_id AS user_id FROM public.feed_post WHERE created_at >= ? AND created_at <= ?
                UNION
                SELECT user_id FROM public.aura_transactions WHERE created_at >= ? AND created_at <= ?
                UNION
                SELECT user_id FROM private.user_activity_events WHERE created_at >= ? AND created_at <= ?
            ) active
        """.trimIndent()
        return jdbcTemplate.queryForObject(
            sql,
            Long::class.java,
            from, to, from, to, from, to, from, to, from, to
        ) ?: 0L
    }

    private fun parseStringList(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            objectMapper.readValue(json, List::class.java).mapNotNull { it?.toString() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseSkillNames(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val parsed = objectMapper.readValue(json, List::class.java)
            parsed.mapNotNull { item ->
                when (item) {
                    is Map<*, *> -> item["name"]?.toString() ?: item["skill"]?.toString()
                    else -> item?.toString()
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun <T> toPagedResponse(items: List<T>, page: Int, size: Int, total: Long): PagedResponse<T> {
        val totalPages = if (total == 0L) 0 else ceil(total.toDouble() / size).toInt()
        return PagedResponse(
            items = items,
            page = page,
            size = size,
            totalElements = total,
            totalPages = totalPages
        )
    }
}
