package org.donornexa.backend.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads a repeatable demo dataset (30 donors, 5 hospitals, 23 blood requests plus
 * matches, donations, notifications and audit rows) when the {@code demo} profile is
 * active. Every date is computed from the injected {@link Clock}, so the age, weight and
 * cool-down boundary donors stay on their boundaries whenever the seeder runs.
 *
 * <p>The seed runs in one transaction and is skipped when the first demo donor already
 * exists, so running it again leaves every table unchanged. Donations are inserted with
 * plain SQL so the real {@code trg_donations_after_insert} trigger sets
 * {@code donors.last_donation_date}.
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    /** BCrypt (cost 10) of DemoPass123!, the same hash the V12 default accounts use. */
    static final String PASSWORD_HASH = "$2a$10$GDqS6hs4BUnExxW163aXnOkO3d.j8e82aZYkHkW0zfEwyPSvA13IG";
    static final String MARKER_EMAIL = "demo-donor-01@donornexa.pk";

    private static final String[] GROUPS = {"O-", "O+", "A-", "A+", "B-", "B+", "AB-", "AB+"};
    private static final String[] CITIES = {"Lahore", "Karachi", "Islamabad", "Rawalpindi", "Faisalabad",
            "Multan", "Peshawar", "Quetta", "Hyderabad", "Jamshoro"};
    private static final String[] DONOR_NAMES = {
            "Ayesha Siddiqui", "Hamza Malik", "Fatima Noor", "Usman Tariq", "Zainab Qureshi",
            "Bilal Hussain", "Maryam Iqbal", "Hassan Raza", "Sana Javed", "Ali Haider",
            "Noor Fatima", "Saad Anwar", "Hira Aslam", "Omar Farooq", "Iqra Shahid",
            "Danish Mehmood", "Laiba Khan", "Faizan Ahmed", "Rabia Bashir", "Talha Saeed",
            "Mehwish Ali", "Junaid Akhtar", "Amna Rauf", "Waqas Butt", "Sidra Naveed",
            "Kamran Yousaf", "Anam Zahid", "Shahzaib Khan", "Komal Rehman", "Rizwan Ullah"};
    private static final String[] HOSPITAL_NAMES = {
            "Lahore General Care Hospital", "Karachi Metro Hospital", "Islamabad Capital Medical Centre",
            "Peshawar Frontier Hospital", "Multan City Clinic"};
    private static final String[] HOSPITAL_CITIES = {"Lahore", "Karachi", "Islamabad", "Peshawar", "Multan"};
    private static final String[] HOSPITAL_STATUS = {"VERIFIED", "VERIFIED", "VERIFIED", "PENDING", "REJECTED"};

    private record Completed(int donorIdx, int daysAgo) {
    }

    private record Spec(int hospital, String group, int units, String urgency, String status,
                        int createdDaysAgo, int openHours, String ward, String notes,
                        List<Completed> completed, List<String> extraMatches) {
    }

    private record Req(long id, Spec spec, OffsetDateTime createdAt) {
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public DemoDataSeeder(JdbcTemplate jdbc, Clock clock, TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.transaction = transaction;
    }

    @Override
    public void run(ApplicationArguments args) {
        transaction.executeWithoutResult(status -> seed());
    }

    private void seed() {
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, MARKER_EMAIL);
        if (existing != null && existing > 0) {
            log.info("Demo data already present; seeding skipped");
            return;
        }
        LocalDate today = LocalDate.now(clock);
        OffsetDateTime now = OffsetDateTime.now(clock);

        long[] donorIds = new long[31];
        long[] donorUserIds = new long[31];
        for (int i = 1; i <= 30; i++) {
            seedDonor(i, today, donorIds, donorUserIds);
        }
        long[] hospitalIds = new long[6];
        long[] hospitalUserIds = new long[6];
        Long adminId = jdbc.query("SELECT id FROM users WHERE user_role = 'ADMIN' ORDER BY id LIMIT 1",
                (rs, n) -> rs.getLong(1)).stream().findFirst().orElse(null);
        for (int h = 1; h <= 5; h++) {
            seedHospital(h, now, hospitalIds, hospitalUserIds, adminId);
        }

        List<Req> requests = new ArrayList<>();
        for (Spec spec : specs()) {
            requests.add(seedRequest(spec, now, hospitalIds, hospitalUserIds));
        }
        int n = 0;
        for (Req req : requests) {
            seedCompleted(req, today, donorIds, donorUserIds, hospitalUserIds);
        }
        for (Req req : requests) {
            seedExtraMatches(req, n++, today, hospitalUserIds);
        }
        log.info("Demo data seeded: 30 donors, 5 hospitals, {} requests", requests.size());
    }

    private void seedDonor(int i, LocalDate today, long[] donorIds, long[] donorUserIds) {
        String email = String.format("demo-donor-%02d@donornexa.pk", i);
        boolean blocked = i == 5;
        long userId = insert("INSERT INTO users(email, name, password_hash, user_role, active) VALUES (?,?,?,?,?)",
                email, DONOR_NAMES[i - 1], PASSWORD_HASH, "DONOR", !blocked);
        LocalDate dob = switch (i) {
            case 1 -> today.minusYears(18);
            case 2 -> today.minusYears(60);
            default -> today.minusYears(20 + (i * 7L) % 35).minusDays((i * 13L) % 200);
        };
        String weight = i == 3 ? "50.00" : (55 + (i * 3) % 30) + ".50";
        boolean available = i != 4;
        long donorId = insert("""
                INSERT INTO donors(user_id, blood_group, city_id, cnic, phone, weight_kg, date_of_birth, available)
                VALUES (?, ?, (SELECT id FROM cities WHERE name = ?), ?, ?, ?, ?, ?)
                """, userId, GROUPS[(i - 1) % 8], CITIES[(i - 1) % CITIES.length],
                String.format("35202100%05d", i), String.format("0300%07d", 5000000 + i),
                new java.math.BigDecimal(weight), dob, available);
        donorIds[i] = donorId;
        donorUserIds[i] = userId;
    }

    private void seedHospital(int h, OffsetDateTime now, long[] hospitalIds, long[] hospitalUserIds, Long adminId) {
        String status = HOSPITAL_STATUS[h - 1];
        long userId = insert("INSERT INTO users(email, name, password_hash, user_role, active) VALUES (?,?,?,?,TRUE)",
                String.format("demo-hosp-%02d@donornexa.pk", h), HOSPITAL_NAMES[h - 1], PASSWORD_HASH, "HOSPITAL");
        String reason = "REJECTED".equals(status)
                ? "Licence document was unreadable. Please resubmit a clear PDF." : null;
        long hospitalId = insert("""
                INSERT INTO hospitals(user_id, name, city_id, phone, verification_status, licence_no, trust_score,
                                      rejection_reason)
                VALUES (?, ?, (SELECT id FROM cities WHERE name = ?), ?, ?, ?, 100, ?)
                """, userId, HOSPITAL_NAMES[h - 1], HOSPITAL_CITIES[h - 1], String.format("0321%07d", 6000000 + h),
                status, String.format("PHC-DEMO-%04d", h), reason);
        hospitalIds[h] = hospitalId;
        hospitalUserIds[h] = userId;
        if ("VERIFIED".equals(status)) {
            for (int g = 0; g < GROUPS.length; g++) {
                jdbc.update("INSERT INTO blood_inventory(hospital_id, blood_group, units_available) VALUES (?,?,?)",
                        hospitalId, GROUPS[g], ((h + g) * 3) % 7);
            }
        }
        if (!"PENDING".equals(status)) {
            audit("HOSPITAL", hospitalId, "VERIFIED".equals(status) ? "VERIFY" : "REJECT", "PENDING", status,
                    adminId, adminId == null ? null : "203.0.113.5", now.minusDays(120 - h));
        }
    }

    private Req seedRequest(Spec s, OffsetDateTime now, long[] hospitalIds, long[] hospitalUserIds) {
        OffsetDateTime createdAt = now.minusDays(s.createdDaysAgo()).minusHours(3);
        OffsetDateTime expiresAt = "OPEN".equals(s.status()) ? now.plusHours(s.openHours()) : createdAt.plusHours(48);
        long id = insert("""
                INSERT INTO blood_requests(hospital_id, blood_group, units_needed, units_fulfilled, urgency, status,
                                           expires_at, created_at, updated_at, ward, notes)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, hospitalIds[s.hospital()], s.group(), s.units(), s.completed().size(), s.urgency(), s.status(),
                expiresAt, createdAt, createdAt, s.ward(), s.notes());
        long actor = hospitalUserIds[s.hospital()];
        audit("BLOOD_REQUEST", id, "CREATE", null, "OPEN", actor, "198.51.100.10", createdAt);
        switch (s.status()) {
            case "EXPIRED" -> audit("BLOOD_REQUEST", id, "EXPIRE", "OPEN", "EXPIRED", null, null, expiresAt);
            case "CANCELLED" -> audit("BLOOD_REQUEST", id, "CANCEL", "OPEN", "CANCELLED", actor,
                    "198.51.100.10", createdAt.plusHours(5));
            case "CLOSED" -> audit("BLOOD_REQUEST", id, "CLOSE", "OPEN", "CLOSED", actor,
                    "198.51.100.10", createdAt.plusHours(30));
            case "FULFILLED" -> audit("BLOOD_REQUEST", id, "FULFIL", "OPEN", "FULFILLED", actor,
                    "198.51.100.10", createdAt.plusHours(20));
            default -> {
            }
        }
        return new Req(id, s, createdAt);
    }

    private void seedCompleted(Req req, LocalDate today, long[] donorIds, long[] donorUserIds, long[] hospitalUserIds) {
        long hospitalUser = hospitalUserIds[req.spec().hospital()];
        int rank = 0;
        for (Completed c : req.spec().completed()) {
            LocalDate donatedOn = today.minusDays(c.daysAgo());
            OffsetDateTime at = donatedOn.atTime(10, 0).atZone(clock.getZone()).toOffsetDateTime();
            long matchId = insert("""
                    INSERT INTO request_matches(request_id, donor_id, score, status, responded_at)
                    VALUES (?,?,?,?,?)
                    """, req.id(), donorIds[c.donorIdx()], score(rank++), "COMPLETED", at.minusHours(6));
            audit("REQUEST_MATCH", matchId, "CREATE", null, "PENDING", hospitalUser, "198.51.100.10",
                    req.createdAt().plusMinutes(1));
            audit("REQUEST_MATCH", matchId, "ACCEPT", "PENDING", "ACCEPTED", donorUserIds[c.donorIdx()],
                    "203.0.113.20", at.minusHours(6));
            // Real insert: the donation trigger advances donors.last_donation_date.
            jdbc.update("INSERT INTO donations(match_id, units, donated_on, verified_by) VALUES (?,?,?,?)",
                    matchId, 1, donatedOn, hospitalUser);
            audit("REQUEST_MATCH", matchId, "COMPLETE", "ACCEPTED", "COMPLETED", hospitalUser, "198.51.100.10", at);
            notify(donorUserIds[c.donorIdx()], "Thank you! Your donation at "
                    + HOSPITAL_NAMES[req.spec().hospital() - 1] + " was recorded.", true, at);
        }
    }

    private void seedExtraMatches(Req req, int index, LocalDate today, long[] hospitalUserIds) {
        Spec s = req.spec();
        List<long[]> donors = jdbc.query("""
                SELECT d.id, d.user_id FROM donors d
                JOIN users u ON u.id = d.user_id
                JOIN blood_compatibility bc ON bc.donor_group = d.blood_group AND bc.recipient_group = ?
                WHERE u.email LIKE 'demo-donor-%' AND u.active AND d.available
                  AND (d.last_donation_date IS NULL OR d.last_donation_date <= ?)
                  AND NOT EXISTS (SELECT 1 FROM request_matches m WHERE m.request_id = ? AND m.donor_id = d.id)
                ORDER BY MOD(d.id * 7 + ?, 31), d.id
                LIMIT ?
                """, (rs, n) -> new long[]{rs.getLong(1), rs.getLong(2)},
                s.group(), today.minusDays(90), req.id(), index, s.extraMatches().size());
        long hospitalUser = hospitalUserIds[s.hospital()];
        String hospital = HOSPITAL_NAMES[s.hospital() - 1];
        for (int k = 0; k < donors.size(); k++) {
            long donorId = donors.get(k)[0];
            long donorUser = donors.get(k)[1];
            String status = s.extraMatches().get(k);
            OffsetDateTime offered = req.createdAt().plusMinutes(1);
            OffsetDateTime responded = "ACCEPTED".equals(status) || "DECLINED".equals(status)
                    ? offered.plusMinutes(40 + k) : null;
            long matchId = insert("""
                    INSERT INTO request_matches(request_id, donor_id, score, status, responded_at, decline_reason)
                    VALUES (?,?,?,?,?,?)
                    """, req.id(), donorId, score(k + 2), status, responded,
                    "DECLINED".equals(status) ? "Travelling this week" : null);
            audit("REQUEST_MATCH", matchId, "CREATE", null, "PENDING", hospitalUser, "198.51.100.10", offered);
            switch (status) {
                case "ACCEPTED" -> audit("REQUEST_MATCH", matchId, "ACCEPT", "PENDING", "ACCEPTED", donorUser,
                        "203.0.113.21", responded);
                case "DECLINED" -> audit("REQUEST_MATCH", matchId, "DECLINE", "PENDING", "DECLINED", donorUser,
                        "203.0.113.22", responded);
                case "NO_RESPONSE" -> audit("REQUEST_MATCH", matchId, "NO_RESPONSE", "PENDING", "NO_RESPONSE",
                        null, null, req.createdAt().plusHours(48));
                case "WITHDRAWN" -> audit("REQUEST_MATCH", matchId, "WITHDRAW", "PENDING", "WITHDRAWN",
                        hospitalUser, "198.51.100.10", req.createdAt().plusHours(5));
                default -> {
                }
            }
            notify(donorUser, String.format("%s needs %s blood (%s urgency).", hospital, s.group(),
                    s.urgency().toLowerCase()), !"PENDING".equals(status), offered);
        }
    }

    private static java.math.BigDecimal score(int rank) {
        return new java.math.BigDecimal("92.5").subtract(new java.math.BigDecimal("7.25").multiply(
                new java.math.BigDecimal(rank)));
    }

    private void notify(long userId, String message, boolean read, OffsetDateTime at) {
        jdbc.update("INSERT INTO notifications(user_id, message, is_read, created_at) VALUES (?,?,?,?)",
                userId, message, read, at);
    }

    private void audit(String entity, long entityId, String action, String oldValue, String newValue,
                       Long actor, String ip, OffsetDateTime at) {
        jdbc.update("""
                INSERT INTO audit_logs(entity, entity_id, action, old_value, new_value, actor_user_id, ip_address,
                                       occurred_at, blood_request_id)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, entity, entityId, action, oldValue, newValue, actor, ip, at,
                "BLOOD_REQUEST".equals(entity) ? entityId : null);
    }

    private long insert(String sql, Object... args) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keys);
        return ((Number) keys.getKeys().get("ID")).longValue();
    }

    private static List<Spec> specs() {
        String pii = "Patient: Bilal Ahmed, attendant 0300-1234567, needs blood before surgery.";
        List<Spec> list = new ArrayList<>();
        // OPEN requests (at most three CRITICAL per hospital).
        list.add(open(1, "O-", 3, "CRITICAL", 6, "Trauma ICU", pii, "ACCEPTED", "PENDING", "PENDING"));
        list.add(open(1, "A+", 2, "CRITICAL", 12, "Surgery", null, "PENDING", "PENDING", "DECLINED"));
        list.add(open(1, "B+", 2, "URGENT", 24, "Oncology", "Patient: Sara Khan, 0345-7654321.", "ACCEPTED", "DECLINED"));
        list.add(open(2, "AB-", 1, "CRITICAL", 8, "Emergency", null, "PENDING"));
        list.add(open(2, "O+", 4, "URGENT", 30, "Cardiac", null, "PENDING", "ACCEPTED", "PENDING"));
        list.add(open(2, "A-", 2, "NORMAL", 72, "Maternity", null, "PENDING", "PENDING"));
        list.add(open(3, "B-", 2, "CRITICAL", 10, "Emergency", pii, "ACCEPTED", "PENDING"));
        list.add(open(3, "O+", 3, "NORMAL", 96, "Haematology", null));
        list.add(open(3, "A+", 1, "URGENT", 20, "Paediatrics", null, "PENDING"));
        list.add(open(2, "B+", 2, "NORMAL", 60, "Dialysis", null, "PENDING", "DECLINED"));
        // FULFILLED (boundary donors 6 and 7 donate exactly 89 and 90 days before today).
        list.add(done(2, "B+", 1, "URGENT", "FULFILLED", 92, "Emergency",
                List.of(new Completed(6, 89)), "DECLINED"));
        list.add(done(3, "AB+", 1, "NORMAL", "FULFILLED", 95, "Surgery", List.of(new Completed(7, 90))));
        list.add(done(1, "O+", 2, "URGENT", "FULFILLED", 28, "Trauma ICU",
                List.of(new Completed(10, 20), new Completed(9, 25)), "DECLINED"));
        list.add(done(2, "A+", 1, "NORMAL", "FULFILLED", 18, "Maternity", List.of(new Completed(12, 15))));
        // CLOSED with partial fulfilment.
        list.add(done(1, "B+", 3, "URGENT", "CLOSED", 50, "Oncology", List.of(new Completed(14, 40)), "DECLINED"));
        list.add(done(3, "O-", 2, "CRITICAL", "CLOSED", 45, "Emergency", List.of(new Completed(17, 35))));
        // EXPIRED: unanswered offers became NO_RESPONSE.
        list.add(done(1, "A-", 2, "NORMAL", "EXPIRED", 14, "Surgery", List.of(),
                "NO_RESPONSE", "NO_RESPONSE", "DECLINED"));
        list.add(done(2, "O-", 1, "CRITICAL", "EXPIRED", 21, "Emergency", List.of(), "NO_RESPONSE", "NO_RESPONSE"));
        list.add(done(3, "B+", 2, "URGENT", "EXPIRED", 35, "Cardiac", List.of(), "NO_RESPONSE"));
        list.add(done(2, "AB+", 1, "NORMAL", "EXPIRED", 42, "Dialysis", List.of(), "NO_RESPONSE", "NO_RESPONSE"));
        // CANCELLED: pending offers were withdrawn.
        list.add(done(1, "O+", 2, "NORMAL", "CANCELLED", 7, "Paediatrics", List.of(), "WITHDRAWN", "WITHDRAWN"));
        list.add(done(2, "A+", 3, "URGENT", "CANCELLED", 18, "Surgery", List.of(), "WITHDRAWN", "WITHDRAWN"));
        list.add(done(3, "B-", 1, "NORMAL", "CANCELLED", 26, "Maternity", List.of(), "WITHDRAWN"));
        return list;
    }

    private static Spec open(int hospital, String group, int units, String urgency, int hours, String ward,
                             String notes, String... matches) {
        return new Spec(hospital, group, units, urgency, "OPEN", 1 + hospital + units, hours, ward, notes,
                List.of(), List.of(matches));
    }

    private static Spec done(int hospital, String group, int units, String urgency, String status, int daysAgo,
                             String ward, List<Completed> completed, String... matches) {
        return new Spec(hospital, group, units, urgency, status, daysAgo, 0, ward, null, completed,
                List.of(matches));
    }
}
