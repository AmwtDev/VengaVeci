-- Spoilage risk signals already sent (AM-74): one StockRiskDetected.v1 per lot and store day.
CREATE TABLE stock_risk_signal (
    tenant_id UUID NOT NULL,
    lot_id UUID NOT NULL REFERENCES inventory_lot (id),
    detected_on DATE NOT NULL,
    event_id UUID NOT NULL UNIQUE,
    recorded_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (tenant_id, lot_id, detected_on)
);

-- The detection job looks for lots by expiry date.
CREATE INDEX ix_inventory_lot_expiry ON inventory_lot (expires_on) WHERE expires_on IS NOT NULL;

REVOKE ALL PRIVILEGES ON stock_risk_signal FROM PUBLIC;
REVOKE ALL PRIVILEGES ON stock_risk_signal FROM "${service_db_user}";
GRANT SELECT, INSERT ON stock_risk_signal TO "${service_db_user}";
