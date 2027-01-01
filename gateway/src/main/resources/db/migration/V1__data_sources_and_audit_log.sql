-- The gateway's own database. company_id is on every table from the first day (constraint C9).

CREATE TABLE data_source (
    id                 text PRIMARY KEY,
    company_id         text NOT NULL,
    url                text NOT NULL,
    username           text NOT NULL,
    password_encrypted bytea NOT NULL,
    created_at         timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE audit_event (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    at               timestamptz NOT NULL DEFAULT now(),
    query_id         uuid NOT NULL,
    event            text NOT NULL CHECK (event IN ('ALLOWED', 'REFUSED', 'FINISHED', 'FAILED')),
    company_id       text NOT NULL,
    user_id          text NOT NULL,
    role             text NOT NULL,
    data_source_id   text NOT NULL,
    investigation_id text,
    sql_received     text NOT NULL,
    sql_run          text,
    reason           text,
    message          text,
    row_count        integer,
    duration_ms      bigint
);
CREATE INDEX audit_event_by_company ON audit_event (company_id, at);
CREATE INDEX audit_event_by_query ON audit_event (query_id);

-- The running gateway signs in as gateway_app. It can add audit rows but never change them.
GRANT SELECT, INSERT, UPDATE ON data_source TO gateway_app;
GRANT SELECT, INSERT ON audit_event TO gateway_app;
