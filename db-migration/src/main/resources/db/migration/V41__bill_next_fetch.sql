ALTER TABLE bills
    ADD COLUMN next_fetch_on date;

CREATE INDEX bills_auto_fetch_due_idx
    ON bills (next_fetch_on)
    WHERE auto_fetch_enabled;
