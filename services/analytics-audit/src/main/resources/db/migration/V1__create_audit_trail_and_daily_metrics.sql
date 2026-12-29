-- Analytics and Audit (Sprint 4, AM-83): the audit trail of every domain event per tenant, and a daily read model
-- derived from it. The read model can always be rebuilt from the trail.

-- Append-only audit trail (S4-04). envelope is the event as received, without personal fields analytics does not
-- need. business_date is occurred_at's day in America/Guayaquil.
CREATE TABLE audit_event (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    tenant_id UUID NOT NULL,
    event_type VARCHAR(60) NOT NULL,
    schema_version INTEGER NOT NULL CHECK (schema_version >= 1),
    aggregate_type VARCHAR(60) NOT NULL,
    aggregate_id VARCHAR(100) NOT NULL,
    producer VARCHAR(60) NOT NULL,
    correlation_id VARCHAR(200),
    occurred_at TIMESTAMPTZ NOT NULL,
    business_date DATE NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    envelope JSONB NOT NULL
);

CREATE INDEX ix_audit_event_tenant ON audit_event (tenant_id, sequence);
CREATE INDEX ix_audit_event_tenant_type ON audit_event (tenant_id, event_type, sequence);
CREATE INDEX ix_audit_event_tenant_day ON audit_event (tenant_id, business_date);

-- Daily read model (S4-05). Money in cents.
CREATE TABLE daily_metric (
    tenant_id UUID NOT NULL,
    metric_date DATE NOT NULL,
    sales_count BIGINT NOT NULL CHECK (sales_count >= 0),
    sales_total_cents BIGINT NOT NULL CHECK (sales_total_cents >= 0),
    waste_records BIGINT NOT NULL CHECK (waste_records >= 0),
    waste_lines BIGINT NOT NULL CHECK (waste_lines >= 0),
    orders_created BIGINT NOT NULL CHECK (orders_created >= 0),
    orders_picked_up BIGINT NOT NULL CHECK (orders_picked_up >= 0),
    orders_picked_up_cents BIGINT NOT NULL CHECK (orders_picked_up_cents >= 0),
    orders_cancelled BIGINT NOT NULL CHECK (orders_cancelled >= 0),
    promotions_published BIGINT NOT NULL CHECK (promotions_published >= 0),
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (tenant_id, metric_date)
);
