ALTER TABLE audit_log RENAME TO audit_logs;
ALTER TABLE audit_logs ADD entity VARCHAR(50);
ALTER TABLE audit_logs ADD entity_id BIGINT;
ALTER TABLE audit_logs ADD ip_address VARCHAR(45);
UPDATE audit_logs SET entity = 'BLOOD_REQUEST', entity_id = blood_request_id
WHERE blood_request_id IS NOT NULL;
CREATE INDEX idx_audit_logs_entity_time ON audit_logs(entity, entity_id, occurred_at);

-- Profiles cannot exist without accounts. Request/history restrictions still
-- prevent deleting an account whose profile is referenced by retained history.
ALTER TABLE donors DROP CONSTRAINT fk_donors_user;
ALTER TABLE donors ADD CONSTRAINT fk_donors_user
    FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE;
ALTER TABLE hospitals DROP CONSTRAINT fk_hospitals_user;
ALTER TABLE hospitals ADD CONSTRAINT fk_hospitals_user
    FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE;
-- Removing hospitals must never remove their request history.
ALTER TABLE blood_requests DROP CONSTRAINT fk_blood_requests_hospital;
ALTER TABLE blood_requests ADD CONSTRAINT fk_blood_requests_hospital
    FOREIGN KEY(hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT;
-- Audit records outlive actors/requests. Generic entity_id is intentionally not
-- an FK because it identifies records across several tables and survives deletion.
ALTER TABLE audit_logs DROP CONSTRAINT fk_audit_log_actor;
ALTER TABLE audit_logs ADD CONSTRAINT fk_audit_logs_actor
    FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE audit_logs DROP CONSTRAINT fk_audit_log_request;
ALTER TABLE audit_logs ADD CONSTRAINT fk_audit_logs_request
    FOREIGN KEY(blood_request_id) REFERENCES blood_requests(id) ON DELETE SET NULL;
