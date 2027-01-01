-- The backend's own database. company_id is on every table from the first day (constraint C9).

CREATE TABLE investigation (
    id             uuid PRIMARY KEY,
    company_id     text NOT NULL,
    user_id        text NOT NULL,
    role           text NOT NULL,
    data_source_id text NOT NULL,
    question       text NOT NULL,
    status         text NOT NULL DEFAULT 'RUNNING'
                   CHECK (status IN ('RUNNING', 'WAITING_FOR_ANSWER', 'DONE')),
    ask_person     text,
    report         jsonb,
    created_at     timestamptz NOT NULL DEFAULT now(),
    finished_at    timestamptz
);
CREATE INDEX investigation_by_company ON investigation (company_id, created_at);

CREATE TABLE investigation_step (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    investigation_id uuid NOT NULL REFERENCES investigation,
    company_id       text NOT NULL,
    at               timestamptz NOT NULL DEFAULT now(),
    message          text NOT NULL
);
CREATE INDEX investigation_step_by_investigation ON investigation_step (investigation_id, id);

GRANT SELECT, INSERT, UPDATE ON investigation TO backend_app;
GRANT SELECT, INSERT ON investigation_step TO backend_app;
