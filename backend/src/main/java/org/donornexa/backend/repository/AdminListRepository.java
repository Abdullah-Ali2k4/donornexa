package org.donornexa.backend.repository;

import jakarta.validation.ConstraintViolationException;
import org.donornexa.backend.dto.AdminListDtos.AuditLogListItem;
import org.donornexa.backend.dto.AdminListDtos.BloodRequestListItem;
import org.donornexa.backend.dto.AdminListDtos.DonationListItem;
import org.donornexa.backend.dto.AdminListDtos.DonorListItem;
import org.donornexa.backend.dto.AdminListDtos.HospitalListItem;
import org.donornexa.backend.dto.AdminListDtos.UserListItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Repository
public class AdminListRepository {
    public static final int EXPORT_MAX_ROWS = 10_000;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AdminListRepository(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public enum SortDirection {
        ASC("ASC"),
        DESC("DESC");

        private final String sql;

        SortDirection(String sql) {
            this.sql = sql;
        }

        public String sql() {
            return sql;
        }

        public static SortDirection parse(String value) {
            if (value == null || value.isBlank()) {
                return DESC;
            }
            return switch (value.trim().toUpperCase(Locale.ROOT)) {
                case "ASC" -> ASC;
                case "DESC" -> DESC;
                default -> throw badParam("Invalid sort direction: " + value);
            };
        }
    }

    public enum UserSort {
        ID("id", "u.id", true),
        EMAIL("email", "u.email", false),
        NAME("name", "u.name", false),
        ROLE("role", "u.user_role", false),
        ACTIVE("active", "u.active", false),
        CREATED_AT("createdAt", "u.created_at", false);

        private final String key;
        private final String column;
        private final boolean primaryKey;

        UserSort(String key, String column, boolean primaryKey) {
            this.key = key;
            this.column = column;
            this.primaryKey = primaryKey;
        }

        public String key() {
            return key;
        }

        public String orderBy(SortDirection dir) {
            return AdminListRepository.orderBy(column, primaryKey, "u.id", dir);
        }

        public static UserSort parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return CREATED_AT;
            }
            return Arrays.stream(values())
                    .filter(v -> v.key.equalsIgnoreCase(raw.trim()))
                    .findFirst()
                    .orElseThrow(() -> badParam("Invalid sort field for users: " + raw));
        }
    }

    public enum DonorSort {
        ID("id", "d.id", true),
        NAME("name", "u.name", false),
        BLOOD_GROUP("bloodGroup", "d.blood_group", false),
        CITY("city", "c.name", false),
        AVAILABLE("available", "d.available", false),
        LAST_DONATION_DATE("lastDonationDate", "d.last_donation_date", false);

        private final String key;
        private final String column;
        private final boolean primaryKey;

        DonorSort(String key, String column, boolean primaryKey) {
            this.key = key;
            this.column = column;
            this.primaryKey = primaryKey;
        }

        public String key() {
            return key;
        }

        public String orderBy(SortDirection dir) {
            return AdminListRepository.orderBy(column, primaryKey, "d.id", dir);
        }

        public static DonorSort parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return ID;
            }
            return Arrays.stream(values())
                    .filter(v -> v.key.equalsIgnoreCase(raw.trim()))
                    .findFirst()
                    .orElseThrow(() -> badParam("Invalid sort field for donors: " + raw));
        }
    }

    public enum HospitalSort {
        ID("id", "h.id", true),
        NAME("name", "h.name", false),
        CITY("city", "c.name", false),
        VERIFICATION_STATUS("verificationStatus", "h.verification_status", false),
        TRUST_SCORE("trustScore", "h.trust_score", false),
        CREATED_AT("createdAt", "h.created_at", false);

        private final String key;
        private final String column;
        private final boolean primaryKey;

        HospitalSort(String key, String column, boolean primaryKey) {
            this.key = key;
            this.column = column;
            this.primaryKey = primaryKey;
        }

        public String key() {
            return key;
        }

        public String orderBy(SortDirection dir) {
            return AdminListRepository.orderBy(column, primaryKey, "h.id", dir);
        }

        public static HospitalSort parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return CREATED_AT;
            }
            return Arrays.stream(values())
                    .filter(v -> v.key.equalsIgnoreCase(raw.trim()))
                    .findFirst()
                    .orElseThrow(() -> badParam("Invalid sort field for hospitals: " + raw));
        }
    }

    public enum RequestSort {
        ID("id", "r.id", true),
        BLOOD_GROUP("bloodGroup", "r.blood_group", false),
        URGENCY("urgency", "r.urgency", false),
        STATUS("status", "r.status", false),
        HOSPITAL("hospital", "h.name", false),
        CREATED_AT("createdAt", "r.created_at", false),
        EXPIRES_AT("expiresAt", "r.expires_at", false);

        private final String key;
        private final String column;
        private final boolean primaryKey;

        RequestSort(String key, String column, boolean primaryKey) {
            this.key = key;
            this.column = column;
            this.primaryKey = primaryKey;
        }

        public String key() {
            return key;
        }

        public String orderBy(SortDirection dir) {
            return AdminListRepository.orderBy(column, primaryKey, "r.id", dir);
        }

        public static RequestSort parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return CREATED_AT;
            }
            return Arrays.stream(values())
                    .filter(v -> v.key.equalsIgnoreCase(raw.trim()))
                    .findFirst()
                    .orElseThrow(() -> badParam("Invalid sort field for requests: " + raw));
        }
    }

    public enum DonationSort {
        ID("id", "d.id", true),
        DONOR("donor", "du.name", false),
        HOSPITAL("hospital", "h.name", false),
        DONATED_ON("donatedOn", "d.donated_on", false),
        UNITS("units", "d.units", false);

        private final String key;
        private final String column;
        private final boolean primaryKey;

        DonationSort(String key, String column, boolean primaryKey) {
            this.key = key;
            this.column = column;
            this.primaryKey = primaryKey;
        }

        public String key() {
            return key;
        }

        public String orderBy(SortDirection dir) {
            return AdminListRepository.orderBy(column, primaryKey, "d.id", dir);
        }

        public static DonationSort parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return DONATED_ON;
            }
            return Arrays.stream(values())
                    .filter(v -> v.key.equalsIgnoreCase(raw.trim()))
                    .findFirst()
                    .orElseThrow(() -> badParam("Invalid sort field for donations: " + raw));
        }
    }

    public enum AuditLogSort {
        ID("id", "a.id", true),
        ACTOR("actor", "COALESCE(u.name, u.email, 'SYSTEM')", false),
        ACTION("action", "a.action", false),
        ENTITY("entity", "a.entity", false),
        ENTITY_ID("entityId", "a.entity_id", false),
        OCCURRED_AT("occurredAt", "a.occurred_at", false);

        private final String key;
        private final String column;
        private final boolean primaryKey;

        AuditLogSort(String key, String column, boolean primaryKey) {
            this.key = key;
            this.column = column;
            this.primaryKey = primaryKey;
        }

        public String key() {
            return key;
        }

        public String orderBy(SortDirection dir) {
            return AdminListRepository.orderBy(column, primaryKey, "a.id", dir);
        }

        public static AuditLogSort parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return OCCURRED_AT;
            }
            return Arrays.stream(values())
                    .filter(v -> v.key.equalsIgnoreCase(raw.trim()))
                    .findFirst()
                    .orElseThrow(() -> badParam("Invalid sort field for audit logs: " + raw));
        }
    }

    public QueryResult<UserListItem> findUsers(
            String q, String role, Boolean active, LocalDate from, LocalDate to,
            UserSort sort, SortDirection dir, int limit, int offset) {
        FilterBuilder where = new FilterBuilder();
        if (hasText(q)) {
            String pattern = likePattern(q);
            where.add("(LOWER(u.email) LIKE ? ESCAPE '\\' OR LOWER(COALESCE(u.name, '')) LIKE ? ESCAPE '\\')",
                    pattern, pattern);
        }
        if (hasText(role)) {
            where.add("u.user_role = ?", role.trim().toUpperCase(Locale.ROOT));
        }
        if (active != null) {
            where.add("u.active = ?", active);
        }
        addDateBounds(where, "u.created_at", from, to);

        String baseFrom = "FROM users u " + where.clause();
        long total = count("SELECT COUNT(*) " + baseFrom, where.params());
        List<UserListItem> items = jdbc.query(
                "SELECT u.id, u.email, u.name, u.user_role, u.active, u.created_at "
                        + baseFrom + " ORDER BY " + sort.orderBy(dir)
                        + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, rowNum) -> new UserListItem(
                        rs.getLong("id"),
                        rs.getString("email"),
                        rs.getString("name"),
                        rs.getString("user_role"),
                        rs.getBoolean("active"),
                        toZone(rs.getObject("created_at", OffsetDateTime.class))),
                appendPageParams(where.params(), offset, limit));
        return new QueryResult<>(items, total);
    }

    public QueryResult<DonorListItem> findDonors(
            String q, String bloodGroup, Long cityId, Boolean available,
            DonorSort sort, SortDirection dir, int limit, int offset) {
        FilterBuilder where = new FilterBuilder();
        if (hasText(q)) {
            String pattern = likePattern(q);
            where.add("(LOWER(COALESCE(u.name, '')) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(u.email) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(c.name) LIKE ? ESCAPE '\\')",
                    pattern, pattern, pattern);
        }
        if (hasText(bloodGroup)) {
            where.add("d.blood_group = ?", bloodGroup.trim().toUpperCase(Locale.ROOT));
        }
        if (cityId != null) {
            where.add("d.city_id = ?", cityId);
        }
        if (available != null) {
            where.add("d.available = ?", available);
        }

        String baseFrom = """
                FROM donors d
                JOIN users u ON u.id = d.user_id
                JOIN cities c ON c.id = d.city_id
                """ + where.clause();
        long total = count("SELECT COUNT(*) " + baseFrom, where.params());
        List<DonorListItem> items = jdbc.query(
                "SELECT d.id, d.user_id, u.name, u.email, d.blood_group, d.city_id, c.name AS city_name, "
                        + "d.weight_kg, d.date_of_birth, d.available, d.last_donation_date "
                        + baseFrom + " ORDER BY " + sort.orderBy(dir)
                        + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, rowNum) -> {
                    Date lastDonation = rs.getDate("last_donation_date");
                    return new DonorListItem(
                            rs.getLong("id"),
                            rs.getLong("user_id"),
                            rs.getString("name"),
                            rs.getString("email"),
                            rs.getString("blood_group"),
                            rs.getLong("city_id"),
                            rs.getString("city_name"),
                            rs.getBigDecimal("weight_kg"),
                            rs.getDate("date_of_birth").toLocalDate(),
                            rs.getBoolean("available"),
                            lastDonation == null ? null : lastDonation.toLocalDate());
                },
                appendPageParams(where.params(), offset, limit));
        return new QueryResult<>(items, total);
    }

    public QueryResult<HospitalListItem> findHospitals(
            String q, Long cityId, String verificationStatus,
            HospitalSort sort, SortDirection dir, int limit, int offset) {
        FilterBuilder where = new FilterBuilder();
        if (hasText(q)) {
            String pattern = likePattern(q);
            where.add("(LOWER(h.name) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(u.email) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(c.name) LIKE ? ESCAPE '\\')",
                    pattern, pattern, pattern);
        }
        if (cityId != null) {
            where.add("h.city_id = ?", cityId);
        }
        if (hasText(verificationStatus)) {
            where.add("h.verification_status = ?", verificationStatus.trim().toUpperCase(Locale.ROOT));
        }

        String baseFrom = """
                FROM hospitals h
                JOIN users u ON u.id = h.user_id
                JOIN cities c ON c.id = h.city_id
                """ + where.clause();
        long total = count("SELECT COUNT(*) " + baseFrom, where.params());
        List<HospitalListItem> items = jdbc.query(
                "SELECT h.id, h.user_id, h.name, u.email, h.city_id, c.name AS city_name, "
                        + "h.verification_status, h.trust_score, h.created_at "
                        + baseFrom + " ORDER BY " + sort.orderBy(dir)
                        + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, rowNum) -> new HospitalListItem(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getLong("city_id"),
                        rs.getString("city_name"),
                        rs.getString("verification_status"),
                        rs.getInt("trust_score"),
                        toZone(rs.getObject("created_at", OffsetDateTime.class))),
                appendPageParams(where.params(), offset, limit));
        return new QueryResult<>(items, total);
    }

    public QueryResult<BloodRequestListItem> findRequests(
            String q, String bloodGroup, String urgency, String status, Long hospitalId,
            LocalDate from, LocalDate to,
            RequestSort sort, SortDirection dir, int limit, int offset) {
        FilterBuilder where = new FilterBuilder();
        if (hasText(q)) {
            String pattern = likePattern(q);
            where.add("(LOWER(h.name) LIKE ? ESCAPE '\\' OR LOWER(c.name) LIKE ? ESCAPE '\\')",
                    pattern, pattern);
        }
        if (hasText(bloodGroup)) {
            where.add("r.blood_group = ?", bloodGroup.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(urgency)) {
            where.add("r.urgency = ?", urgency.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(status)) {
            where.add("r.status = ?", status.trim().toUpperCase(Locale.ROOT));
        }
        if (hospitalId != null) {
            where.add("r.hospital_id = ?", hospitalId);
        }
        addDateBounds(where, "r.created_at", from, to);

        String baseFrom = """
                FROM blood_requests r
                JOIN hospitals h ON h.id = r.hospital_id
                JOIN cities c ON c.id = h.city_id
                """ + where.clause();
        long total = count("SELECT COUNT(*) " + baseFrom, where.params());
        List<BloodRequestListItem> items = jdbc.query(
                "SELECT r.id, r.hospital_id, h.name AS hospital_name, c.name AS city_name, "
                        + "r.blood_group, r.units_needed, r.units_fulfilled, r.urgency, r.status, "
                        + "r.created_at, r.expires_at "
                        + baseFrom + " ORDER BY " + sort.orderBy(dir)
                        + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, rowNum) -> new BloodRequestListItem(
                        rs.getLong("id"),
                        rs.getLong("hospital_id"),
                        rs.getString("hospital_name"),
                        rs.getString("city_name"),
                        rs.getString("blood_group"),
                        rs.getInt("units_needed"),
                        rs.getInt("units_fulfilled"),
                        rs.getString("urgency"),
                        rs.getString("status"),
                        toZone(rs.getObject("created_at", OffsetDateTime.class)),
                        toZone(rs.getObject("expires_at", OffsetDateTime.class))),
                appendPageParams(where.params(), offset, limit));
        return new QueryResult<>(items, total);
    }

    public QueryResult<DonationListItem> findDonations(
            String q, String bloodGroup, Long hospitalId, LocalDate from, LocalDate to,
            DonationSort sort, SortDirection dir, int limit, int offset) {
        FilterBuilder where = new FilterBuilder();
        if (hasText(q)) {
            String pattern = likePattern(q);
            where.add("(LOWER(COALESCE(du.name, '')) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(du.email) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(h.name) LIKE ? ESCAPE '\\')",
                    pattern, pattern, pattern);
        }
        if (hasText(bloodGroup)) {
            where.add("r.blood_group = ?", bloodGroup.trim().toUpperCase(Locale.ROOT));
        }
        if (hospitalId != null) {
            where.add("r.hospital_id = ?", hospitalId);
        }
        if (from != null) {
            where.add("d.donated_on >= ?", from);
        }
        if (to != null) {
            where.add("d.donated_on <= ?", to);
        }

        String baseFrom = """
                FROM donations d
                JOIN request_matches m ON m.id = d.match_id
                JOIN blood_requests r ON r.id = m.request_id
                JOIN hospitals h ON h.id = r.hospital_id
                JOIN donors dn ON dn.id = m.donor_id
                JOIN users du ON du.id = dn.user_id
                LEFT JOIN users vu ON vu.id = d.verified_by
                """ + where.clause();
        long total = count("SELECT COUNT(*) " + baseFrom, where.params());
        List<DonationListItem> items = jdbc.query(
                "SELECT d.id, d.match_id, r.id AS request_id, dn.id AS donor_id, "
                        + "COALESCE(du.name, du.email) AS donor_name, "
                        + "h.id AS hospital_id, h.name AS hospital_name, r.blood_group, "
                        + "d.units, d.donated_on, "
                        + "COALESCE(vu.name, vu.email, 'Staff') AS verified_by_display "
                        + baseFrom + " ORDER BY " + sort.orderBy(dir)
                        + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, rowNum) -> new DonationListItem(
                        rs.getLong("id"),
                        rs.getLong("match_id"),
                        rs.getLong("request_id"),
                        rs.getLong("donor_id"),
                        rs.getString("donor_name"),
                        rs.getLong("hospital_id"),
                        rs.getString("hospital_name"),
                        rs.getString("blood_group"),
                        rs.getInt("units"),
                        rs.getDate("donated_on").toLocalDate(),
                        rs.getString("verified_by_display")),
                appendPageParams(where.params(), offset, limit));
        return new QueryResult<>(items, total);
    }

    public QueryResult<AuditLogListItem> findAuditLogs(
            String q, String entity, String action, Long entityId, Long actorUserId,
            LocalDate from, LocalDate to,
            AuditLogSort sort, SortDirection dir, int limit, int offset) {
        FilterBuilder where = new FilterBuilder();
        if (hasText(q)) {
            String pattern = likePattern(q);
            where.add("(LOWER(COALESCE(a.entity, '')) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(a.action) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(COALESCE(a.old_value, '')) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(COALESCE(a.new_value, '')) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(COALESCE(u.name, u.email, 'SYSTEM')) LIKE ? ESCAPE '\\')",
                    pattern, pattern, pattern, pattern, pattern);
        }
        if (hasText(entity)) {
            where.add("UPPER(a.entity) = ?", entity.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(action)) {
            where.add("UPPER(a.action) = ?", action.trim().toUpperCase(Locale.ROOT));
        }
        if (entityId != null) {
            where.add("a.entity_id = ?", entityId);
        }
        if (actorUserId != null) {
            where.add("a.actor_user_id = ?", actorUserId);
        }
        addDateBounds(where, "a.occurred_at", from, to);

        String baseFrom = """
                FROM audit_logs a
                LEFT JOIN users u ON u.id = a.actor_user_id
                """ + where.clause();
        long total = count("SELECT COUNT(*) " + baseFrom, where.params());
        List<AuditLogListItem> items = jdbc.query(
                "SELECT a.id, a.entity, a.entity_id, a.action, a.old_value, a.new_value, "
                        + "a.actor_user_id, COALESCE(u.name, u.email, 'SYSTEM') AS actor_display, "
                        + "u.user_role AS actor_role, a.ip_address, a.occurred_at "
                        + baseFrom + " ORDER BY " + sort.orderBy(dir)
                        + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, rowNum) -> new AuditLogListItem(
                        rs.getLong("id"),
                        rs.getString("entity"),
                        rs.getObject("entity_id", Long.class),
                        rs.getString("action"),
                        rs.getString("old_value"),
                        rs.getString("new_value"),
                        rs.getObject("actor_user_id", Long.class),
                        rs.getString("actor_display"),
                        rs.getString("actor_role"),
                        rs.getString("ip_address"),
                        toZone(rs.getObject("occurred_at", OffsetDateTime.class))),
                appendPageParams(where.params(), offset, limit));
        return new QueryResult<>(items, total);
    }

    private long count(String sql, List<Object> params) {
        Long count = jdbc.queryForObject(sql, Long.class, params.toArray());
        return count == null ? 0L : count;
    }

    private void addDateBounds(FilterBuilder where, String column, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw badParam("from date must not be after to date");
        }
        if (from != null) {
            where.add(column + " >= ?", from.atStartOfDay(clock.getZone()).toOffsetDateTime());
        }
        if (to != null) {
            where.add(column + " < ?", to.plusDays(1).atStartOfDay(clock.getZone()).toOffsetDateTime());
        }
    }

    private OffsetDateTime toZone(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(clock.getZone()).toOffsetDateTime();
    }

    private static Object[] appendPageParams(List<Object> params, int offset, int limit) {
        List<Object> all = new ArrayList<>(params.size() + 2);
        all.addAll(params);
        all.add(offset);
        all.add(limit);
        return all.toArray();
    }

    private static String orderBy(String column, boolean primaryKey, String pkColumn, SortDirection dir) {
        if (primaryKey) {
            return column + " " + dir.sql();
        }
        return column + " " + dir.sql() + ", " + pkColumn + " " + dir.sql();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String likePattern(String raw) {
        String escaped = raw.trim()
                .toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static ConstraintViolationException badParam(String message) {
        return new ConstraintViolationException(message, Set.of());
    }

    public record QueryResult<T>(List<T> items, long totalElements) {
    }

    private static final class FilterBuilder {
        private final List<String> predicates = new ArrayList<>();
        private final List<Object> params = new ArrayList<>();

        void add(String predicate, Object... values) {
            predicates.add(predicate);
            params.addAll(Arrays.asList(values));
        }

        String clause() {
            if (predicates.isEmpty()) {
                return "";
            }
            return " WHERE " + String.join(" AND ", predicates) + " ";
        }

        List<Object> params() {
            return params;
        }
    }
}
