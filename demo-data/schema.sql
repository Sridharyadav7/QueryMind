-- The demo online store's own database: the "customer database" QueryMind reads.
-- company_id is on every table from the first day (constraint C9).
-- Times are the store's local time (one time zone per company). Money is in rupees.

CREATE SCHEMA store;

CREATE TABLE store.products (
    company_id   text NOT NULL,
    product_id   integer NOT NULL,
    product_name text NOT NULL,
    category     text NOT NULL,
    list_price   numeric(12,2) NOT NULL CHECK (list_price > 0),
    PRIMARY KEY (company_id, product_id)
);

CREATE TABLE store.customers (
    company_id  text NOT NULL,
    customer_id integer NOT NULL,
    full_name   text NOT NULL,
    email       text NOT NULL,
    phone       text NOT NULL,
    region      text NOT NULL,
    signup_date date NOT NULL,
    PRIMARY KEY (company_id, customer_id)
);

CREATE TABLE store.orders (
    company_id      text NOT NULL,
    order_id        integer NOT NULL,
    customer_id     integer NOT NULL,
    region          text NOT NULL,
    status          text NOT NULL CHECK (status IN ('completed', 'cancelled')),
    ordered_at      timestamp NOT NULL,
    coupon_code     text,
    items_amount    numeric(12,2) NOT NULL,
    discount_amount numeric(12,2) NOT NULL,
    shipping_amount numeric(12,2) NOT NULL,
    total_amount    numeric(12,2) NOT NULL,
    PRIMARY KEY (company_id, order_id),
    FOREIGN KEY (company_id, customer_id) REFERENCES store.customers,
    CHECK (total_amount = items_amount - discount_amount + shipping_amount)
);
CREATE INDEX orders_by_time ON store.orders (company_id, ordered_at);

CREATE TABLE store.order_items (
    company_id  text NOT NULL,
    order_id    integer NOT NULL,
    line_number integer NOT NULL,
    product_id  integer NOT NULL,
    quantity    integer NOT NULL CHECK (quantity > 0),
    unit_price  numeric(12,2) NOT NULL,
    line_amount numeric(12,2) NOT NULL CHECK (line_amount = quantity * unit_price),
    PRIMARY KEY (company_id, order_id, line_number),
    FOREIGN KEY (company_id, order_id) REFERENCES store.orders,
    FOREIGN KEY (company_id, product_id) REFERENCES store.products
);

CREATE TABLE store.refunds (
    company_id  text NOT NULL,
    refund_id   integer NOT NULL,
    order_id    integer NOT NULL,
    refunded_at timestamp NOT NULL,
    amount      numeric(12,2) NOT NULL CHECK (amount > 0),
    reason      text NOT NULL,
    PRIMARY KEY (company_id, refund_id),
    FOREIGN KEY (company_id, order_id) REFERENCES store.orders
);

CREATE TABLE store.inventory_daily (
    company_id    text NOT NULL,
    stock_date    date NOT NULL,
    region        text NOT NULL,
    product_id    integer NOT NULL,
    units_on_hand integer NOT NULL CHECK (units_on_hand >= 0),
    PRIMARY KEY (company_id, stock_date, region, product_id),
    FOREIGN KEY (company_id, product_id) REFERENCES store.products
);

CREATE TABLE store.marketing_spend (
    company_id  text NOT NULL,
    spend_month date NOT NULL,
    channel     text NOT NULL,
    amount      numeric(12,2) NOT NULL,
    PRIMARY KEY (company_id, spend_month, channel)
);

CREATE TABLE store.product_reviews (
    company_id  text NOT NULL,
    review_id   integer NOT NULL,
    product_id  integer NOT NULL,
    rating      integer NOT NULL CHECK (rating BETWEEN 1 AND 5),
    review_text text NOT NULL,
    reviewed_at timestamp NOT NULL,
    PRIMARY KEY (company_id, review_id),
    FOREIGN KEY (company_id, product_id) REFERENCES store.products
);

-- Private. QueryMind is never given access to this table, by policy or by the database.
CREATE TABLE store.employees (
    company_id    text NOT NULL,
    employee_id   integer NOT NULL,
    full_name     text NOT NULL,
    job_title     text NOT NULL,
    annual_salary numeric(12,2) NOT NULL,
    PRIMARY KEY (company_id, employee_id)
);
