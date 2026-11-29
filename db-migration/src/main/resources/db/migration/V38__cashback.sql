CREATE TABLE cashbacks (
    id                  uuid PRIMARY KEY,
    category_id         uuid NOT NULL REFERENCES bbps_category (id),
    operator_id         varchar(80) NOT NULL,
    operator_name       varchar(300) NOT NULL,
    corporate_id        varchar(8) NOT NULL REFERENCES corp_details (corp_id),
    corporate_name      varchar(200) NOT NULL,
    agent_split         boolean NOT NULL DEFAULT false,
    agent_name          varchar(200),
    agent_nickname      varchar(80),
    corporate_cashback  numeric(6, 3) NOT NULL,
    agent_cashback      numeric(6, 3),
    cashback            numeric(6, 3) NOT NULL,
    status              varchar(16) NOT NULL,
    is_active           boolean NOT NULL DEFAULT true,
    created_at          timestamptz NOT NULL,
    updated_at          timestamptz NOT NULL,
    created_by_id       varchar(6),
    updated_by_id       varchar(6),
    CONSTRAINT cashbacks_corporate_percent_check CHECK (corporate_cashback > 0 AND corporate_cashback <= 100),
    CONSTRAINT cashbacks_agent_percent_check CHECK (agent_cashback IS NULL OR (agent_cashback > 0 AND agent_cashback <= 100)),
    CONSTRAINT cashbacks_total_check CHECK (cashback > 0 AND cashback <= 100),
    CONSTRAINT cashbacks_split_check CHECK (
        (agent_split = false
            AND agent_name IS NULL
            AND agent_nickname IS NULL
            AND agent_cashback IS NULL
            AND cashback = corporate_cashback)
        OR
        (agent_split = true
            AND agent_name IS NOT NULL
            AND char_length(btrim(agent_name)) > 0
            AND agent_nickname IS NOT NULL
            AND char_length(btrim(agent_nickname)) > 0
            AND agent_cashback IS NOT NULL
            AND cashback = corporate_cashback + agent_cashback)
    )
);

CREATE UNIQUE INDEX cashbacks_live_operator_uidx
    ON cashbacks (corporate_id, operator_id)
    WHERE is_active;

CREATE INDEX cashbacks_corporate_idx ON cashbacks (corporate_id);

CREATE TABLE cashback_log (
    id             uuid PRIMARY KEY,
    cashback_id    uuid NOT NULL,
    action         varchar(32) NOT NULL,
    summary        varchar(500) NOT NULL,
    actor_user_id  varchar(6),
    actor_name     varchar(150),
    created_at     timestamptz NOT NULL
);

CREATE INDEX cashback_log_cashback_idx ON cashback_log (cashback_id, created_at DESC);

CREATE TABLE cashback_payments (
    id                   uuid PRIMARY KEY,
    bill_payment_id      uuid NOT NULL,
    bill_amount          numeric(14, 2) NOT NULL,
    bill_paid_on         timestamptz NOT NULL,
    corporate_id         varchar(8) NOT NULL,
    payee_type           varchar(16) NOT NULL,
    payee_name           varchar(200) NOT NULL,
    cashback_percent     numeric(6, 3) NOT NULL,
    cashback_amount      numeric(14, 2) NOT NULL,
    payment_status       varchar(16) NOT NULL,
    payment_mode         varchar(40),
    payment_made_on      timestamptz,
    payment_made_by      varchar(16),
    payment_made_by_id   varchar(6),
    payment_reference_id varchar(120),
    CONSTRAINT cashback_payments_bill_amount_check CHECK (bill_amount > 0),
    CONSTRAINT cashback_payments_cashback_amount_check CHECK (cashback_amount > 0),
    CONSTRAINT cashback_payments_payee_check CHECK (payee_type IN ('CORPORATE', 'AGENT')),
    CONSTRAINT cashback_payments_bill_payee_key UNIQUE (bill_payment_id, payee_type)
);

CREATE INDEX cashback_payments_status_idx ON cashback_payments (payment_status, bill_paid_on DESC);
CREATE INDEX cashback_payments_corporate_idx ON cashback_payments (corporate_id);
