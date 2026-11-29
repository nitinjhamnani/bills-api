-- A cashback row is an earning. Taking money out is a separate redeem request.

CREATE TABLE cashback_redeem_requests (
    id                    uuid PRIMARY KEY,
    owner_type            varchar(16) NOT NULL,
    corporate_id          varchar(8),
    agent_user_id         varchar(6) REFERENCES app_user (user_id),
    amount                numeric(14, 2) NOT NULL,
    request_type          varchar(24) NOT NULL,
    status                varchar(16) NOT NULL,
    requested_by_id       varchar(6),
    requested_at          timestamptz NOT NULL,
    decided_by_id         varchar(6),
    decided_at            timestamptz,
    payment_mode          varchar(40),
    payment_reference_id  varchar(120),
    payment_made_on       timestamptz,
    CONSTRAINT cashback_redeem_amount_check CHECK (amount > 0),
    CONSTRAINT cashback_redeem_owner_check CHECK (
        (owner_type = 'CORPORATE' AND corporate_id IS NOT NULL AND agent_user_id IS NULL)
        OR (owner_type = 'AGENT' AND agent_user_id IS NOT NULL AND corporate_id IS NULL)
    ),
    CONSTRAINT cashback_redeem_type_check CHECK (
        (owner_type = 'CORPORATE' AND request_type IN ('ADD_TO_WALLET', 'BANK_SETTLEMENT'))
        OR (owner_type = 'AGENT' AND request_type = 'BANK_SETTLEMENT')
    ),
    CONSTRAINT cashback_redeem_status_check CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'))
);

CREATE INDEX cashback_redeem_corporate_idx ON cashback_redeem_requests (corporate_id);
CREATE INDEX cashback_redeem_agent_idx ON cashback_redeem_requests (agent_user_id);
CREATE INDEX cashback_redeem_status_idx ON cashback_redeem_requests (status);
