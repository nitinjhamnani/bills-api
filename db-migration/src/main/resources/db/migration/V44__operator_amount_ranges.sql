ALTER TABLE range
    ADD COLUMN category_id uuid REFERENCES bbps_category (id),
    ADD COLUMN operator_id varchar(80),
    ADD COLUMN operator_name varchar(300);

INSERT INTO range (range_id, min, max, is_active, category_id, operator_id, operator_name)
SELECT gen_random_uuid(),
       band.min_range,
       band.max_range,
       band.is_active,
       band.category_id,
       band.operator_id,
       band.operator_name
FROM (
    SELECT c.category_id,
           c.operator_id,
           c.min_range,
           c.max_range,
           bool_or(c.is_active) AS is_active,
           max(c.operator_name) AS operator_name
    FROM commissions c
    GROUP BY c.category_id, c.operator_id, c.min_range, c.max_range
) band;

ALTER TABLE commissions
    ADD COLUMN range_id uuid REFERENCES range (range_id);

UPDATE commissions c
   SET range_id = r.range_id
  FROM range r
 WHERE r.category_id = c.category_id
   AND r.operator_id = c.operator_id
   AND r.min = c.min_range
   AND r.max IS NOT DISTINCT FROM c.max_range;

ALTER TABLE commissions
    ALTER COLUMN range_id SET NOT NULL;

DELETE FROM range
 WHERE category_id IS NULL;

ALTER TABLE range
    ALTER COLUMN category_id SET NOT NULL,
    ALTER COLUMN operator_id SET NOT NULL,
    ALTER COLUMN operator_name SET NOT NULL;

DROP INDEX IF EXISTS commissions_match_idx;

ALTER TABLE commissions
    DROP COLUMN min_range,
    DROP COLUMN max_range,
    DROP COLUMN category_id,
    DROP COLUMN operator_id,
    DROP COLUMN operator_name;

CREATE UNIQUE INDEX range_operator_band_key
    ON range (category_id, operator_id, min, max) NULLS NOT DISTINCT;

CREATE INDEX range_operator_active_idx
    ON range (category_id, operator_id)
    WHERE is_active;

CREATE INDEX commissions_range_idx
    ON commissions (range_id);

CREATE UNIQUE INDEX commissions_active_vendor_range_key
    ON commissions (vendor_id, range_id)
    WHERE is_active;
