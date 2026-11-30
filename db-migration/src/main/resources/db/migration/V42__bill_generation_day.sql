CREATE TABLE bill_generation_day (
    id             uuid PRIMARY KEY,
    category_id    uuid NOT NULL,
    category_name  varchar(200) NOT NULL,
    operator_id    varchar(80) NOT NULL,
    operator_name  varchar(300) NOT NULL,
    day_number     smallint NOT NULL,
    day_name       varchar(9) NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT bill_generation_day_number_check CHECK (day_number BETWEEN 1 AND 31),
    CONSTRAINT bill_generation_day_name_check CHECK (day_name IN (
        'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday')),
    CONSTRAINT bill_generation_day_unique UNIQUE (category_id, operator_id, day_number, day_name)
);

INSERT INTO bill_generation_day (
    id, category_id, category_name, operator_id, operator_name, day_number, day_name)
SELECT gen_random_uuid(),
       seen.category_id,
       seen.category_name,
       seen.operator_id,
       seen.operator_name,
       seen.day_number,
       seen.day_name
FROM (
    SELECT DISTINCT ON (
               b.category_id,
               b.operator_id,
               EXTRACT(DAY FROM f.bill_generated_date)::int,
               EXTRACT(ISODOW FROM f.bill_generated_date)::int)
           b.category_id,
           b.category_name,
           b.operator_id,
           b.operator_name,
           EXTRACT(DAY FROM f.bill_generated_date)::int AS day_number,
           CASE EXTRACT(ISODOW FROM f.bill_generated_date)::int
               WHEN 1 THEN 'Monday'
               WHEN 2 THEN 'Tuesday'
               WHEN 3 THEN 'Wednesday'
               WHEN 4 THEN 'Thursday'
               WHEN 5 THEN 'Friday'
               WHEN 6 THEN 'Saturday'
               ELSE 'Sunday'
           END AS day_name
    FROM bill_fetch f
    JOIN bills b ON b.bill_id = f.bill_id
    WHERE f.bill_generated_date IS NOT NULL
      AND b.operator_id IS NOT NULL
      AND btrim(b.operator_id) <> ''
    ORDER BY b.category_id,
             b.operator_id,
             EXTRACT(DAY FROM f.bill_generated_date)::int,
             EXTRACT(ISODOW FROM f.bill_generated_date)::int,
             f.fetched_on DESC
) seen;
