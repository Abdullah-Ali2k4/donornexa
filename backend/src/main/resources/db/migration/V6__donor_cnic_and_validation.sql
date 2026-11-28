-- Canonical donor CNIC storage: 13 digits without hyphens (^[0-9]{13}$).
-- Nullable so existing legacy donor rows remain valid; unique across all non-null CNICs.
ALTER TABLE donors ADD cnic VARCHAR(13);
ALTER TABLE donors ADD CONSTRAINT uq_donors_cnic UNIQUE (cnic);
