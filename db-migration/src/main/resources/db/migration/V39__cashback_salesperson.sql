-- The agent is the corporate's salesperson at the moment the bill is paid.
-- A rule only stores the split and the agent's percentage.

ALTER TABLE cashbacks DROP CONSTRAINT cashbacks_split_check;
ALTER TABLE cashbacks ADD CONSTRAINT cashbacks_split_check CHECK (
    (agent_split = false
        AND agent_cashback IS NULL
        AND cashback = corporate_cashback)
    OR
    (agent_split = true
        AND agent_cashback IS NOT NULL
        AND cashback = corporate_cashback + agent_cashback)
);

ALTER TABLE cashback_payments
    ADD COLUMN agent_user_id varchar(6) REFERENCES app_user (user_id);

ALTER TABLE cashback_payments ADD CONSTRAINT cashback_payments_agent_user_check CHECK (
    payee_type = 'AGENT' OR agent_user_id IS NULL
);

CREATE INDEX cashback_payments_agent_idx ON cashback_payments (agent_user_id);

UPDATE cashback_payments AS payment
SET agent_user_id = matched.user_id
FROM (
    SELECT name, min(user_id) AS user_id
    FROM app_user
    WHERE user_type = 'ORG_SALES'
    GROUP BY name
    HAVING count(*) = 1
) AS matched
WHERE payment.payee_type = 'AGENT'
  AND payment.agent_user_id IS NULL
  AND payment.payee_name = matched.name;
