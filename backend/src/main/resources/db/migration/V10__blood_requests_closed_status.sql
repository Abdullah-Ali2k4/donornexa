ALTER TABLE blood_requests DROP CONSTRAINT chk_blood_requests_status;
ALTER TABLE blood_requests ADD CONSTRAINT chk_blood_requests_status CHECK (
    status IN ('OPEN', 'FULFILLED', 'CLOSED', 'EXPIRED', 'CANCELLED')
);
