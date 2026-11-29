ALTER TABLE vendor_details
    ADD COLUMN daily_assignment_limit numeric(14, 2);

ALTER TABLE vendor_details
    ADD CONSTRAINT vendor_details_daily_limit_check
        CHECK (daily_assignment_limit IS NULL OR daily_assignment_limit >= 0);

CREATE TABLE vendor_assignment_usage (
    id              uuid PRIMARY KEY,
    vendor_id       varchar(8) NOT NULL REFERENCES vendor_details (vendor_id),
    bill_payment_id uuid NOT NULL,
    amount          numeric(14, 2) NOT NULL,
    assigned_at     timestamptz NOT NULL,
    CONSTRAINT vendor_assignment_usage_amount_check CHECK (amount > 0)
);

CREATE INDEX vendor_assignment_usage_vendor_idx
    ON vendor_assignment_usage (vendor_id, assigned_at);
