-- Optional donor-supplied reason when declining a blood request offer (issue #11).
-- Nullable so declines without a reason and non-declined rows remain NULL.
ALTER TABLE request_matches ADD decline_reason VARCHAR(500);
