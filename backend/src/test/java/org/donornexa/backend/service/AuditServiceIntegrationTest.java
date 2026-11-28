package org.donornexa.backend.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:audit-tests;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@Import(AuditServiceIntegrationTest.Config.class)
class AuditServiceIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00Z");

    @Autowired private AuditService audit;
    @Autowired private WorkflowFixture workflow;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager manager;

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        Clock auditTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        WorkflowFixture workflow(JdbcTemplate jdbc, AuditService audit) {
            return new WorkflowFixture(jdbc, audit);
        }
    }

    // Fixture workflows model the service call sites owned by later feature issues.
    // There is deliberately no outer rollback transaction on these tests.
    static class WorkflowFixture {
        private final JdbcTemplate jdbc;
        private final AuditService audit;

        WorkflowFixture(JdbcTemplate jdbc, AuditService audit) {
            this.jdbc = jdbc;
            this.audit = audit;
        }

        record Change(String oldStatus, String newStatus) {
        }

        @Transactional
        public void cancel(Change input, boolean failAfterInsert, boolean invalidAudit, boolean catchFailure) {
            // input.oldStatus is untrusted. Read the actual saved value instead.
            String old = jdbc.queryForObject("SELECT status FROM blood_requests WHERE id=301", String.class);
            jdbc.update("UPDATE blood_requests SET status=? WHERE id=301", input.newStatus());
            try {
                audit.record("BLOOD_REQUEST", 301L, invalidAudit ? "X".repeat(101) : "CANCEL",
                        old, input.newStatus(), 102L, "2001:db8::1");
            } catch (DataAccessException failure) {
                if (!catchFailure) {
                    throw failure;
                }
            }
            if (failAfterInsert) {
                if (jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class) != 1L) {
                    throw new AssertionError("Expected an actual audit insert before forcing rollback");
                }
                throw new IllegalStateException("Forced failure after database insert");
            }
        }

        @Transactional
        public void transition(String entity, long id, String action, String next) {
            String old;
            switch (entity) {
                case "BLOOD_REQUEST" -> {
                    old = jdbc.queryForObject("SELECT status FROM blood_requests WHERE id=?", String.class, id);
                    jdbc.update("UPDATE blood_requests SET status=? WHERE id=?", next, id);
                }
                case "REQUEST_MATCH" -> {
                    old = jdbc.queryForObject("SELECT status FROM request_matches WHERE id=?", String.class, id);
                    jdbc.update("UPDATE request_matches SET status=? WHERE id=?", next, id);
                }
                case "DONATION" -> {
                    old = null;
                    jdbc.update("INSERT INTO donations(id,match_id,units,donated_on,verified_by) "
                            + "VALUES(?,401,1,DATE '2026-11-28',103)", id);
                }
                case "VERIFICATION" -> {
                    old = jdbc.queryForObject("SELECT verification_status FROM hospitals WHERE id=?", String.class, id);
                    jdbc.update("UPDATE hospitals SET verification_status=? WHERE id=?", next, id);
                }
                default -> throw new IllegalArgumentException("Unknown test entity");
            }
            audit.record(entity, id, action, old, next, 103L, "192.0.2.1");
        }

        @Transactional
        public void expire() {
            String old = jdbc.queryForObject("SELECT status FROM blood_requests WHERE id=301", String.class);
            jdbc.update("UPDATE blood_requests SET status='EXPIRED' WHERE id=301");
            audit.record("BLOOD_REQUEST", 301L, "EXPIRE", old, "EXPIRED", null, null);
        }
    }

    @BeforeEach
    void fixtures() {
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM donations");
        jdbc.update("DELETE FROM request_matches");
        jdbc.update("DELETE FROM blood_requests");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users(id,email,password_hash,user_role) VALUES "
                + "(101,'donor@example.test','test-hash','DONOR'),"
                + "(102,'hospital@example.test','test-hash','HOSPITAL'),"
                + "(103,'admin@example.test','test-hash','ADMIN')");
        jdbc.update("INSERT INTO donors(id,user_id,city_id,blood_group,weight_kg,date_of_birth) "
                + "SELECT 201,101,id,'A+',70,DATE '2000-01-01' FROM cities WHERE name='Lahore'");
        jdbc.update("INSERT INTO hospitals(id,user_id,city_id,name,phone) "
                + "SELECT 202,102,id,'Test Hospital','000' FROM cities WHERE name='Lahore'");
        jdbc.update("INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,expires_at) "
                + "VALUES(301,202,'A+',2,'NORMAL',TIMESTAMP WITH TIME ZONE '2030-01-01 00:00:00+00')");
        jdbc.update("INSERT INTO request_matches(id,request_id,donor_id,score) VALUES(401,301,201,70)");
    }

    private Map<String, Object> event() {
        // A separate committed read after the workflow's transaction has ended.
        return new TransactionTemplate(manager).execute(status -> jdbc.queryForMap("SELECT * FROM audit_logs"));
    }

    private void assertRolledBack() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            assertEquals("OPEN", jdbc.queryForObject("SELECT status FROM blood_requests WHERE id=301", String.class));
            assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
        });
    }

    @Test
    void recordsPersistedOldStatusRatherThanMisleadingInput() {
        workflow.cancel(new WorkflowFixture.Change("FULFILLED", "CANCELLED"), false, false, false);
        var row = event();
        assertEquals("OPEN", row.get("OLD_VALUE"));
        assertEquals("CANCELLED", row.get("NEW_VALUE"));
        assertEquals("BLOOD_REQUEST", row.get("ENTITY"));
        assertEquals(301L, row.get("ENTITY_ID"));
        assertEquals(301L, row.get("BLOOD_REQUEST_ID"));
        assertEquals("CANCEL", row.get("ACTION"));
        assertEquals(102L, row.get("ACTOR_USER_ID"));
        assertEquals("2001:db8::1", row.get("IP_ADDRESS"));
        assertEquals(NOW, ((OffsetDateTime) row.get("OCCURRED_AT")).toInstant());
    }

    @Test
    void failureAfterPhysicalAuditInsertRollsBackBothWrites() {
        assertThrows(IllegalStateException.class, () -> workflow.cancel(
                new WorkflowFixture.Change("OPEN", "CANCELLED"), true, false, false));
        assertRolledBack();
    }

    @Test
    void failedAuditInsertPreventsStatusCommit() {
        assertThrows(DataAccessException.class, () -> workflow.cancel(
                new WorkflowFixture.Change("OPEN", "CANCELLED"), false, true, false));
        assertRolledBack();
    }

    @Test
    void caughtAuditFailureStillMarksCallerTransactionForRollback() {
        assertThrows(UnexpectedRollbackException.class, () -> workflow.cancel(
                new WorkflowFixture.Change("OPEN", "CANCELLED"), false, true, true));
        assertRolledBack();
    }

    @ParameterizedTest
    @CsvSource({"BLOOD_REQUEST,301,EXPIRE,OPEN,EXPIRED", "REQUEST_MATCH,401,ACCEPT,PENDING,ACCEPTED",
            "DONATION,501,COMPLETE,,COMPLETED", "VERIFICATION,202,VERIFY,PENDING,VERIFIED"})
    void supportsAllFourEntityTypes(String entity, long id, String action, String old, String next) {
        workflow.transition(entity, id, action, next);
        var row = event();
        assertEquals(entity, row.get("ENTITY"));
        assertEquals(id, row.get("ENTITY_ID"));
        assertEquals(action, row.get("ACTION"));
        assertEquals(old, row.get("OLD_VALUE"));
        assertEquals(next, row.get("NEW_VALUE"));
        assertEquals(103L, row.get("ACTOR_USER_ID"));
        assertEquals(NOW, ((OffsetDateTime) row.get("OCCURRED_AT")).toInstant());
        if (!entity.equals("BLOOD_REQUEST")) {
            assertNull(row.get("BLOOD_REQUEST_ID"));
        }
    }

    @Test
    void systemExpiryHasNoUserOrIpAndRemainsVisibleInActorLookup() {
        workflow.expire();
        var row = event();
        assertNull(row.get("ACTOR_USER_ID"));
        assertNull(row.get("IP_ADDRESS"));
        assertEquals("EXPIRE", row.get("ACTION"));
        var read = jdbc.queryForMap("""
                SELECT a.id, COALESCE(u.name, u.email, 'SYSTEM') AS actor
                FROM audit_logs a LEFT JOIN users u ON u.id=a.actor_user_id
                """);
        assertEquals("SYSTEM", read.get("ACTOR"));
        assertEquals(row.get("ID"), read.get("ID"));
    }

    @Test
    void creationAllowsNullOldStatus() {
        new TransactionTemplate(manager).executeWithoutResult(status ->
                audit.record("BLOOD_REQUEST", 301L, "CREATE", null, "OPEN", 102L, "192.0.2.1"));
        assertNull(event().get("OLD_VALUE"));
    }

    @Test
    void refusesStandaloneAuditWrites() {
        assertThrows(IllegalTransactionStateException.class, () ->
                audit.record("BLOOD_REQUEST", 301L, "CANCEL", "OPEN", "CANCELLED", 102L, null));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Long.class));
    }

    @Test
    void refusesFabricatedSystemIp() {
        assertThrows(IllegalArgumentException.class, () -> new TransactionTemplate(manager)
                .executeWithoutResult(status -> audit.record(
                        "BLOOD_REQUEST", 301L, "EXPIRE", "OPEN", "EXPIRED", null, "192.0.2.1")));
        assertTrue(jdbc.queryForList("SELECT id FROM audit_logs").isEmpty());
    }
}
