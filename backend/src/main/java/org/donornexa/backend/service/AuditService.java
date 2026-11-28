package org.donornexa.backend.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.time.Clock;
import java.time.OffsetDateTime;

@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AuditService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Workflow services supply canonical statuses read from persisted state, never
     * client-supplied old statuses or contact details. A null actor denotes SYSTEM;
     * system events must have no IP. HTTP callers supply the authenticated user ID
     * and server-observed remote address, not an untrusted forwarded header.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String entityType, Long entityId, String action,
                       String oldStatus, String newStatus, Long actorUserId, String ipAddress) {
        Assert.hasText(entityType, "Audit entity type is required");
        Assert.isTrue(entityId != null && entityId > 0, "Audit entity ID must be positive");
        Assert.hasText(action, "Audit action is required");
        Assert.isTrue(actorUserId == null || actorUserId > 0, "Audit actor ID must be positive");
        Assert.isTrue(actorUserId != null || ipAddress == null, "SYSTEM events must not have an IP address");

        Long requestId = "BLOOD_REQUEST".equals(entityType) ? entityId : null;
        jdbc.update("""
                INSERT INTO audit_logs
                    (entity, entity_id, action, old_value, new_value, actor_user_id,
                     ip_address, occurred_at, blood_request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, entityType, entityId, action, oldStatus, newStatus, actorUserId,
                ipAddress, OffsetDateTime.now(clock), requestId);
    }
}
