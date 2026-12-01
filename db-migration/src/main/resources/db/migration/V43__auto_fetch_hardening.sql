ALTER TABLE bills
    ADD COLUMN IF NOT EXISTS auto_pay_enabled_by varchar(6);

DROP INDEX IF EXISTS bills_auto_fetch_due_idx;

CREATE INDEX bills_auto_fetch_due_idx
    ON bills (next_fetch_on ASC NULLS FIRST, bill_id ASC)
    WHERE auto_fetch_enabled;

CREATE INDEX IF NOT EXISTS bill_generation_day_lookup_idx
    ON bill_generation_day (category_id, operator_id);
