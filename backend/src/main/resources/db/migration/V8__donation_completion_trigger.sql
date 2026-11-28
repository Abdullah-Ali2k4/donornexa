-- Prevent double-crediting a completed match and maintain donors.last_donation_date
-- via an H2 Java trigger running inside the caller's transaction (issue #29).
ALTER TABLE donations ADD CONSTRAINT uq_donations_match_id UNIQUE (match_id);

CREATE TRIGGER trg_donations_after_insert
    AFTER INSERT ON donations
    FOR EACH ROW
    CALL 'org.donornexa.backend.trigger.DonationCompletionTrigger';
