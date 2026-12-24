package com.tallyjob.reporting.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read-only owner-scoped native PostgreSQL 17 queries for career indicators. */
@Repository
public class ReportingQueryRepository {
    private static final String ADVANCED_STATUSES_SQL =
            "('SCREENING', 'ASSESSMENT', 'INTERVIEW', 'OFFER', 'HIRED')";

    public record ResumeMetadataRow(String externalRef, String label, String resumeType) {}
    public record ApplicationCountRow(String key, long totalCount, long advancedCount) {}
    public record SkillGapRow(String skillName, String requirementType, long totalGapCount,
                              long notDemonstratedCount, long partialCount) {}

    private final NamedParameterJdbcTemplate jdbc;

    public ReportingQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long countJobs(UUID userId, LocalDate from, LocalDate to) {
        MapSqlParameterSource params = baseParams(userId);
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM jobs WHERE user_id = :userId");
        appendDateRange(sql, params, "COALESCE(posted_on, (created_at AT TIME ZONE 'UTC')::date)", from, to);
        Long count = jdbc.queryForObject(sql.toString(), params, Long.class);
        return count == null ? 0L : count;
    }

    public Map<String, Long> countApplicationsByStatus(UUID userId, LocalDate from, LocalDate to) {
        MapSqlParameterSource params = baseParams(userId);
        StringBuilder sql = new StringBuilder(
                "SELECT status, COUNT(*) AS cnt FROM applications WHERE user_id = :userId AND simulated = FALSE");
        appendDateRange(sql, params, "applied_on", from, to);
        sql.append(" GROUP BY status");
        Map<String, Long> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getString("status"), rs.getLong("cnt"));
        });
        return result;
    }

    public long countPendingReviewItems(UUID userId) {
        String sql = """
                SELECT COUNT(*)
                FROM import_items ii
                JOIN import_batches ib ON ib.user_id = ii.user_id AND ib.id = ii.batch_id
                WHERE ii.user_id = :userId AND ii.status = 'REVIEW'
                """;
        Long count = jdbc.queryForObject(sql, baseParams(userId), Long.class);
        return count == null ? 0L : count;
    }

    public Map<String, ResumeMetadataRow> findResumeMetadata(UUID userId) {
        String sql = """
                SELECT external_ref, label, resume_type
                FROM resumes
                WHERE user_id = :userId AND external_ref IS NOT NULL
                """;
        Map<String, ResumeMetadataRow> result = new LinkedHashMap<>();
        jdbc.query(sql, baseParams(userId), rs -> {
            String ref = rs.getString("external_ref");
            result.put(ref, new ResumeMetadataRow(ref, rs.getString("label"), rs.getString("resume_type")));
        });
        return result;
    }

    public Map<String, Long> countRecommendedByResume(UUID userId, LocalDate from, LocalDate to) {
        MapSqlParameterSource params = baseParams(userId);
        StringBuilder sql = new StringBuilder("""
                SELECT recommended_resume_external_ref AS ref, COUNT(*) AS cnt
                FROM job_analyses
                WHERE user_id = :userId AND recommended_resume_external_ref IS NOT NULL
                """);
        appendDateRange(sql, params,
                "COALESCE((analyzed_at AT TIME ZONE 'UTC')::date, (created_at AT TIME ZONE 'UTC')::date)", from, to);
        sql.append(" GROUP BY recommended_resume_external_ref");
        Map<String, Long> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getString("ref"), rs.getLong("cnt"));
        });
        return result;
    }

    public Map<String, BigDecimal> averageScoreByResume(UUID userId, LocalDate from, LocalDate to) {
        MapSqlParameterSource params = baseParams(userId);
        StringBuilder sql = new StringBuilder("""
                SELECT elem ->> 'resumeId' AS ref, AVG((elem ->> 'score')::numeric) AS avg_score
                FROM job_analyses ja
                CROSS JOIN LATERAL jsonb_array_elements(
                    CASE WHEN jsonb_typeof(ja.details -> 'resumeScores') = 'array'
                         THEN ja.details -> 'resumeScores'
                         ELSE '[]'::jsonb
                    END
                ) AS elem
                WHERE ja.user_id = :userId
                  AND elem ->> 'resumeId' IS NOT NULL
                  AND jsonb_typeof(elem -> 'score') = 'number'
                """);
        appendDateRange(sql, params,
                "COALESCE((ja.analyzed_at AT TIME ZONE 'UTC')::date, (ja.created_at AT TIME ZONE 'UTC')::date)", from, to);
        sql.append(" GROUP BY elem ->> 'resumeId'");
        Map<String, BigDecimal> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            BigDecimal avg = rs.getBigDecimal("avg_score");
            if (avg != null) {
                result.put(rs.getString("ref"), avg);
            }
        });
        return result;
    }

    public Map<String, ApplicationCountRow> countApplicationsByResume(UUID userId, LocalDate from, LocalDate to) {
        MapSqlParameterSource params = baseParams(userId);
        StringBuilder sql = new StringBuilder("""
                SELECT used_resume_external_ref AS ref,
                       COUNT(*) AS total_cnt,
                       COUNT(*) FILTER (WHERE status IN %s) AS adv_cnt
                FROM applications
                WHERE user_id = :userId
                  AND simulated = FALSE
                  AND used_resume_external_ref IS NOT NULL
                """.formatted(ADVANCED_STATUSES_SQL));
        appendDateRange(sql, params, "applied_on", from, to);
        sql.append(" GROUP BY used_resume_external_ref");
        Map<String, ApplicationCountRow> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            String ref = rs.getString("ref");
            result.put(ref, new ApplicationCountRow(ref, rs.getLong("total_cnt"), rs.getLong("adv_cnt")));
        });
        return result;
    }

    public Map<String, Long> countJobsByPlatform(UUID userId, LocalDate from, LocalDate to) {
        MapSqlParameterSource params = baseParams(userId);
        StringBuilder sql = new StringBuilder("""
                SELECT source_platform AS platform, COUNT(*) AS cnt
                FROM jobs
                WHERE user_id = :userId
                """);
        appendDateRange(sql, params, "COALESCE(posted_on, (created_at AT TIME ZONE 'UTC')::date)", from, to);
        sql.append(" GROUP BY source_platform");
        Map<String, Long> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getString("platform"), rs.getLong("cnt"));
        });
        return result;
    }

    public Map<String, ApplicationCountRow> countApplicationsByPlatform(UUID userId, LocalDate from, LocalDate to) {
        MapSqlParameterSource params = baseParams(userId);
        StringBuilder sql = new StringBuilder("""
                SELECT application_platform AS platform,
                       COUNT(*) AS total_cnt,
                       COUNT(*) FILTER (WHERE status IN %s) AS adv_cnt
                FROM applications
                WHERE user_id = :userId
                  AND simulated = FALSE
                """.formatted(ADVANCED_STATUSES_SQL));
        appendDateRange(sql, params, "applied_on", from, to);
        sql.append(" GROUP BY application_platform");
        Map<String, ApplicationCountRow> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            String platform = rs.getString("platform");
            result.put(platform, new ApplicationCountRow(platform, rs.getLong("total_cnt"), rs.getLong("adv_cnt")));
        });
        return result;
    }

    public List<SkillGapRow> findSkillGaps(
            UUID userId,
            String requirementType,
            LocalDate from,
            LocalDate to,
            int limit
    ) {
        MapSqlParameterSource params = baseParams(userId);
        params.addValue("limit", limit);
        StringBuilder sql = new StringBuilder("""
                SELECT MIN(BTRIM(elem ->> 'name')) AS skill_name,
                       elem ->> 'requirementType' AS requirement_type,
                       COUNT(*) AS total_gap_count,
                       COUNT(*) FILTER (WHERE elem ->> 'status' = 'NOT_DEMONSTRATED') AS not_demonstrated_count,
                       COUNT(*) FILTER (WHERE elem ->> 'status' = 'PARTIAL') AS partial_count
                FROM job_analyses ja
                CROSS JOIN LATERAL jsonb_array_elements(
                    CASE WHEN jsonb_typeof(ja.details -> 'skills') = 'array'
                         THEN ja.details -> 'skills'
                         ELSE '[]'::jsonb
                    END
                ) AS elem
                WHERE ja.user_id = :userId
                  AND elem ->> 'status' IN ('NOT_DEMONSTRATED', 'PARTIAL')
                  AND BTRIM(COALESCE(elem ->> 'name', '')) <> ''
                  AND elem ->> 'requirementType' IS NOT NULL
                """);
        if (requirementType != null) {
            sql.append(" AND elem ->> 'requirementType' = :requirementType");
            params.addValue("requirementType", requirementType);
        }
        appendDateRange(sql, params,
                "COALESCE((ja.analyzed_at AT TIME ZONE 'UTC')::date, (ja.created_at AT TIME ZONE 'UTC')::date)", from, to);
        sql.append("""
                 GROUP BY LOWER(BTRIM(elem ->> 'name')), elem ->> 'requirementType'
                 ORDER BY total_gap_count DESC, not_demonstrated_count DESC, skill_name ASC
                 LIMIT :limit
                """);
        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new SkillGapRow(
                rs.getString("skill_name"),
                rs.getString("requirement_type"),
                rs.getLong("total_gap_count"),
                rs.getLong("not_demonstrated_count"),
                rs.getLong("partial_count")
        ));
    }

    private static MapSqlParameterSource baseParams(UUID userId) {
        return new MapSqlParameterSource("userId", userId);
    }

    private static void appendDateRange(
            StringBuilder sql,
            MapSqlParameterSource params,
            String dateExpression,
            LocalDate from,
            LocalDate to
    ) {
        if (from != null) {
            sql.append(" AND ").append(dateExpression).append(" >= :fromDate");
            params.addValue("fromDate", from);
        }
        if (to != null) {
            sql.append(" AND ").append(dateExpression).append(" <= :toDate");
            params.addValue("toDate", to);
        }
    }
}
