package org.donornexa.backend;

import org.flywaydb.core.Flyway;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchemaMigrationTest {
    private HikariDataSource dataSource;
    private Connection connection;

    @BeforeEach
    void openDatabase() throws SQLException {
        dataSource = new HikariDataSource();
        dataSource.setJdbcUrl("jdbc:h2:mem:schema-" + UUID.randomUUID());
        dataSource.setUsername("sa");
        dataSource.setPassword("");
        dataSource.setMaximumPoolSize(3);
        connection = dataSource.getConnection();
    }

    @AfterEach
    void closeDatabase() throws SQLException {
        connection.close();
        dataSource.close();
    }

    private void migrate(String target) {
        Flyway.configure().dataSource(dataSource).target(target).load().migrate();
    }

    private void execute(String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String scalar(String sql) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    private void rejects(String sql) {
        SQLException error = assertThrows(SQLException.class, () -> execute(sql));
        assertTrue(error.getSQLState().startsWith("23"), error.getMessage());
    }

    @Test
    void createsCompleteSchemaAndSkipsAppliedMigrations() throws SQLException {
        migrate("5");
        assertEquals("12", scalar("SELECT COUNT(*) FROM information_schema.tables "
                + "WHERE table_schema = 'PUBLIC' AND table_type = 'BASE TABLE'"));
        for (String table : new String[]{"USERS", "DONORS", "HOSPITALS", "CITIES", "BLOOD_REQUESTS",
                "REQUEST_MATCHES", "DONATIONS", "BLOOD_INVENTORY", "NOTIFICATIONS", "AUDIT_LOGS",
                "BLOOD_COMPATIBILITY"}) {
            assertEquals("1", scalar("SELECT COUNT(*) FROM information_schema.tables "
                    + "WHERE table_schema = 'PUBLIC' AND table_name = '" + table + "'"));
        }
        assertEquals("5", scalar("SELECT COUNT(*) FROM \"flyway_schema_history\" "
                + "WHERE \"version\" IS NOT NULL AND \"success\" = TRUE"));
        assertEquals("27", scalar("SELECT COUNT(*) FROM blood_compatibility"));
        assertEquals("0", scalar("SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_name IN ('DONORS','HOSPITALS') AND column_name = 'CITY'"));
        assertEquals("0", scalar("SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'AUDIT_LOG'"));
        assertEquals("3", scalar("SELECT COUNT(*) FROM information_schema.columns WHERE table_name = 'AUDIT_LOGS' "
                + "AND column_name IN ('ENTITY', 'ENTITY_ID', 'IP_ADDRESS')"));
        migrate("5");
        assertEquals("27", scalar("SELECT COUNT(*) FROM blood_compatibility"));
    }

    @Test
    void upgradesExistingRowsWithoutLosingCityOrAuditHistory() throws SQLException {
        migrate("2");
        insertUsers();
        execute("INSERT INTO donors(id,user_id,blood_group,city,weight_kg,date_of_birth,available) "
                + "VALUES(201,101,'A+',' lahore ',70,DATE '2000-01-01',FALSE)");
        execute("INSERT INTO donors(id,user_id,blood_group,city,weight_kg,date_of_birth) "
                + "VALUES(203,104,'O-','Unseeded Town',60,DATE '1990-01-01')");
        execute("INSERT INTO hospitals(id,user_id,name,city,phone) VALUES(202,102,'Test Hospital','UNSEEDED TOWN','000')");
        insertRequest();
        execute("INSERT INTO audit_log(id,actor_user_id,blood_request_id,action,new_value) "
                + "VALUES(501,102,301,'CREATE','OPEN')");
        migrate("5");
        assertEquals("Lahore", scalar("SELECT c.name FROM donors d JOIN cities c ON c.id=d.city_id WHERE d.id=201"));
        assertEquals("UNSEEDED TOWN", scalar("SELECT c.name FROM donors d JOIN cities c ON c.id=d.city_id WHERE d.id=203"));
        assertEquals("1", scalar("SELECT COUNT(*) FROM donors d JOIN hospitals h ON h.city_id=d.city_id WHERE d.id=203"));
        assertEquals("1", scalar("SELECT COUNT(*) FROM cities WHERE name='UNSEEDED TOWN' AND province IS NULL"));
        assertEquals("70.00", scalar("SELECT weight_kg FROM donors WHERE id=201"));
        assertFalse(Boolean.parseBoolean(scalar("SELECT available FROM donors WHERE id=201")));
        assertEquals("BLOOD_REQUEST", scalar("SELECT entity FROM audit_logs WHERE id=501"));
        assertEquals("301", scalar("SELECT entity_id FROM audit_logs WHERE id=501"));
        assertEquals("OPEN", scalar("SELECT new_value FROM audit_logs WHERE id=501"));
        assertEquals("PENDING", scalar("SELECT verification_status FROM hospitals WHERE id=202"));
    }

    private void insertUsers() throws SQLException {
        execute("INSERT INTO users(id,email,password_hash,user_role) VALUES "
                + "(101,'donor@example.test','hash','DONOR'),(102,'hospital@example.test','hash','HOSPITAL'),"
                + "(103,'admin@example.test','hash','ADMIN'),(104,'other@example.test','hash','DONOR')");
    }

    private void insertRequest() throws SQLException {
        execute("INSERT INTO blood_requests(id,hospital_id,blood_group,units_needed,urgency,expires_at) "
                + "VALUES(301,202,'A+',2,'NORMAL',TIMESTAMP WITH TIME ZONE '2030-01-01 00:00:00+00')");
    }

    private void insertWorkflow() throws SQLException {
        insertUsers();
        execute("INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth) "
                + "SELECT 201,101,'A+',id,70,DATE '2000-01-01' FROM cities WHERE name='Lahore'");
        execute("INSERT INTO hospitals(id,user_id,name,city_id,phone) "
                + "SELECT 202,102,'Test Hospital',id,'000' FROM cities WHERE name='Lahore'");
        insertRequest();
        execute("INSERT INTO request_matches(id,request_id,donor_id,score) VALUES(401,301,201,72.5000)");
    }

    @Test
    void enforcesWorkflowConstraintsAndDeletionPolicies() throws SQLException {
        migrate("5");
        insertWorkflow();
        rejects("INSERT INTO request_matches(request_id,donor_id,score) VALUES(301,201,70)");
        rejects("INSERT INTO request_matches(request_id,donor_id,score) VALUES(999,201,70)");
        rejects("UPDATE request_matches SET score=101 WHERE id=401");
        rejects("UPDATE request_matches SET status='UNKNOWN' WHERE id=401");
        rejects("UPDATE hospitals SET verification_status='UNKNOWN' WHERE id=202");
        rejects("UPDATE hospitals SET trust_score=-1 WHERE id=202");
        rejects("UPDATE donors SET city_id=999 WHERE id=201");
        rejects("DELETE FROM cities WHERE name='Lahore'");
        rejects("DELETE FROM hospitals WHERE id=202");
        rejects("DELETE FROM users WHERE id=102");
        rejects("DELETE FROM donors WHERE id=201");
        execute("INSERT INTO blood_inventory(hospital_id,blood_group) VALUES(202,'A+')");
        rejects("UPDATE blood_inventory SET units_available=-1 WHERE hospital_id=202");
        rejects("INSERT INTO blood_inventory(hospital_id,blood_group) VALUES(202,'Z+')");
        rejects("INSERT INTO donations(match_id,units,donated_on,verified_by) VALUES(401,0,CURRENT_DATE,103)");
        rejects("INSERT INTO donations(match_id,units,donated_on,verified_by) VALUES(401,1,CURRENT_DATE,999)");
        execute("INSERT INTO donations(match_id,units,donated_on,verified_by) VALUES(401,1,CURRENT_DATE,103)");
        rejects("DELETE FROM request_matches WHERE id=401");
        rejects("DELETE FROM blood_requests WHERE id=301");
        rejects("DELETE FROM users WHERE id=103");
        assertEquals("1", scalar("SELECT COUNT(*) FROM donations"));
        assertEquals("1", scalar("SELECT COUNT(*) FROM request_matches"));
        assertEquals("1", scalar("SELECT COUNT(*) FROM blood_requests"));
    }

    @Test
    void cascadesDisposableProfilesAndOffersButRetainsAuditRecords() throws SQLException {
        migrate("5");
        insertWorkflow();
        execute("INSERT INTO audit_logs(actor_user_id,blood_request_id,action,entity,entity_id) "
                + "VALUES(101,301,'CREATE','BLOOD_REQUEST',301)");
        execute("INSERT INTO notifications(user_id,message) VALUES(101,'Test message')");
        execute("DELETE FROM blood_requests WHERE id=301");
        assertEquals("0", scalar("SELECT COUNT(*) FROM request_matches"));
        assertEquals("1", scalar("SELECT COUNT(*) FROM audit_logs WHERE blood_request_id IS NULL AND entity_id=301"));
        execute("DELETE FROM users WHERE id=101");
        assertEquals("0", scalar("SELECT COUNT(*) FROM donors WHERE id=201"));
        assertEquals("0", scalar("SELECT COUNT(*) FROM notifications"));
        assertEquals("1", scalar("SELECT COUNT(*) FROM audit_logs WHERE actor_user_id IS NULL"));
        execute("INSERT INTO blood_inventory(hospital_id,blood_group) VALUES(202,'A+')");
        execute("DELETE FROM users WHERE id=102");
        assertEquals("0", scalar("SELECT COUNT(*) FROM hospitals"));
        assertEquals("0", scalar("SELECT COUNT(*) FROM blood_inventory"));
    }

    @Test
    void addsUniqueCanonicalCnicColumnInV6() throws SQLException {
        migrate("6");
        insertUsers();
        execute("INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,cnic) "
                + "SELECT 201,101,'A+',id,70,DATE '2000-01-01','3520212345671' FROM cities WHERE name='Lahore'");
        rejects("INSERT INTO donors(id,user_id,blood_group,city_id,weight_kg,date_of_birth,cnic) "
                + "SELECT 203,104,'O-',id,65,DATE '1998-01-01','3520212345671' FROM cities WHERE name='Lahore'");
    }

    @Test
    void addsNullableDeclineReasonColumnInV7() throws SQLException {
        migrate("7");
        assertEquals("1", scalar("SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_name = 'REQUEST_MATCHES' AND column_name = 'DECLINE_REASON'"));
        insertWorkflow();
        assertEquals(null, scalar("SELECT decline_reason FROM request_matches WHERE id=401"));
        execute("UPDATE request_matches SET status='DECLINED', decline_reason='Out of city' WHERE id=401");
        assertEquals("Out of city", scalar("SELECT decline_reason FROM request_matches WHERE id=401"));
        execute("UPDATE request_matches SET decline_reason=NULL WHERE id=401");
        assertEquals(null, scalar("SELECT decline_reason FROM request_matches WHERE id=401"));
        migrate("7");
    }

    @Test
    void enforcesUniqueMatchAndFiresDonationTriggerInV8() throws SQLException {
        migrate("8");
        assertEquals("1", scalar("SELECT COUNT(*) FROM information_schema.triggers "
                + "WHERE trigger_name = 'TRG_DONATIONS_AFTER_INSERT'"));
        insertWorkflow();
        execute("INSERT INTO donations(match_id,units,donated_on,verified_by) "
                + "VALUES(401,1,DATE '2026-06-15',103)");
        assertEquals("2026-06-15", scalar("SELECT last_donation_date FROM donors WHERE id=201"));
        rejects("INSERT INTO donations(match_id,units,donated_on,verified_by) "
                + "VALUES(401,1,DATE '2026-06-16',103)");
        migrate("8");
    }
}
