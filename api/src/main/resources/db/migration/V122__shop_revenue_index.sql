CREATE INDEX ix_course_orders_revenue ON course_orders (center_id, paid_at)
    WHERE status = 'PAID' AND amount_minor > 0;
