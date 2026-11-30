-- Idempotent default accounts (one ADMIN, one DONOR, one VERIFIED HOSPITAL).
-- Password for all three seeded accounts: DemoPass123!
-- Hash generated via Spring Security BCryptPasswordEncoder (cost 10).

INSERT INTO users (email, name, password_hash, user_role, active)
SELECT 'admin@donornexa.pk', 'DonorNexa Admin', '$2a$10$GDqS6hs4BUnExxW163aXnOkO3d.j8e82aZYkHkW0zfEwyPSvA13IG', 'ADMIN', TRUE
WHERE NOT EXISTS (SELECT 1 FROM users WHERE LOWER(email) = 'admin@donornexa.pk');

INSERT INTO users (email, name, password_hash, user_role, active)
SELECT 'donor@donornexa.pk', 'Ayesha Khan', '$2a$10$GDqS6hs4BUnExxW163aXnOkO3d.j8e82aZYkHkW0zfEwyPSvA13IG', 'DONOR', TRUE
WHERE NOT EXISTS (SELECT 1 FROM users WHERE LOWER(email) = 'donor@donornexa.pk');

INSERT INTO donors (user_id, blood_group, city_id, cnic, phone, weight_kg, date_of_birth, available)
SELECT u.id, 'O-', c.id, '3520200000001', '03001112233', 70.00, DATE '1996-05-15', TRUE
FROM users u
JOIN cities c ON c.name = 'Lahore'
WHERE LOWER(u.email) = 'donor@donornexa.pk'
  AND u.user_role = 'DONOR'
  AND NOT EXISTS (SELECT 1 FROM donors d WHERE d.user_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM donors d WHERE d.cnic = '3520200000001');

INSERT INTO users (email, name, password_hash, user_role, active)
SELECT 'hospital@donornexa.pk', 'DonorNexa General Hospital', '$2a$10$GDqS6hs4BUnExxW163aXnOkO3d.j8e82aZYkHkW0zfEwyPSvA13IG', 'HOSPITAL', TRUE
WHERE NOT EXISTS (SELECT 1 FROM users WHERE LOWER(email) = 'hospital@donornexa.pk');

INSERT INTO hospitals (user_id, name, city_id, phone, verification_status, licence_no, trust_score)
SELECT u.id, 'DonorNexa General Hospital', c.id, '03002223344', 'VERIFIED', 'PHC-SEED-0001', 100
FROM users u
JOIN cities c ON c.name = 'Lahore'
WHERE LOWER(u.email) = 'hospital@donornexa.pk'
  AND u.user_role = 'HOSPITAL'
  AND NOT EXISTS (SELECT 1 FROM hospitals h WHERE h.user_id = u.id);
