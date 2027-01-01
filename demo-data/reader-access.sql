-- The second lock. Even if the gateway had a bug, this database user can only read,
-- and only these tables and columns. It can't see employees or personal details.
-- The user itself (querymind_reader) is created first, by load.py.

REVOKE ALL ON SCHEMA public FROM PUBLIC;
REVOKE TEMPORARY ON DATABASE store FROM PUBLIC;

GRANT USAGE ON SCHEMA store TO querymind_reader;
GRANT SELECT ON
    store.products, store.orders, store.order_items, store.refunds,
    store.inventory_daily, store.marketing_spend, store.product_reviews
TO querymind_reader;
GRANT SELECT (company_id, customer_id, region, signup_date) ON store.customers TO querymind_reader;

ALTER ROLE querymind_reader SET default_transaction_read_only = on;
ALTER ROLE querymind_reader SET statement_timeout = '35s';
ALTER ROLE querymind_reader SET temp_file_limit = '512MB';
ALTER ROLE querymind_reader CONNECTION LIMIT 6;
