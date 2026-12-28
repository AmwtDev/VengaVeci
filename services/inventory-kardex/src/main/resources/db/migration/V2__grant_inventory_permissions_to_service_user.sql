-- Receipts, lots, and movements are append-only for the service user (a movement is immutable).
-- The balance projection and the outbox can change. Run as the migration user.
GRANT USAGE ON SCHEMA public TO "${service_db_user}";

REVOKE ALL PRIVILEGES ON stock_receipt, inventory_lot, inventory_movement, inventory_balance, inventory_outbox
    FROM PUBLIC;
REVOKE ALL PRIVILEGES ON stock_receipt, inventory_lot, inventory_movement, inventory_balance, inventory_outbox
    FROM "${service_db_user}";

GRANT SELECT, INSERT ON stock_receipt, inventory_lot, inventory_movement TO "${service_db_user}";
GRANT SELECT, INSERT, UPDATE ON inventory_balance, inventory_outbox TO "${service_db_user}";
