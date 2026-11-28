CREATE VIEW v_request_fulfilment AS
SELECT
    r.id AS request_id,
    r.hospital_id,
    h.name AS hospital_name,
    c.name AS city_name,
    r.blood_group,
    r.urgency,
    r.status,
    r.units_needed,
    r.units_fulfilled,
    COALESCE(SUM(d.units), 0) AS donated_units,
    CASE
        WHEN r.units_needed > COALESCE(SUM(d.units), 0)
        THEN r.units_needed - COALESCE(SUM(d.units), 0)
        ELSE 0
    END AS remaining_units,
    CAST(
        ROUND(
            CASE
                WHEN r.units_needed > 0
                THEN (COALESCE(SUM(d.units), 0) * 100.0) / r.units_needed
                ELSE 0.0
            END,
            2
        ) AS DECIMAL(5, 2)
    ) AS fulfilment_pct,
    COUNT(DISTINCT m.id) AS total_matches,
    COUNT(DISTINCT CASE WHEN m.status = 'ACCEPTED' THEN m.id END) AS accepted_matches,
    COUNT(DISTINCT CASE WHEN m.status = 'COMPLETED' THEN m.id END) AS completed_matches,
    COUNT(d.id) AS donation_count,
    MAX(d.donated_on) AS last_donated_on,
    r.created_at,
    r.expires_at
FROM blood_requests r
JOIN hospitals h ON h.id = r.hospital_id
JOIN cities c ON c.id = h.city_id
LEFT JOIN request_matches m ON m.request_id = r.id
LEFT JOIN donations d ON d.match_id = m.id
GROUP BY
    r.id,
    r.hospital_id,
    h.name,
    c.name,
    r.blood_group,
    r.urgency,
    r.status,
    r.units_needed,
    r.units_fulfilled,
    r.created_at,
    r.expires_at;
