-- Order items, the status history, and processed events are append-only for the service user. Orders, the
-- projection, and the outbox change state, so they can be updated. Nothing can be deleted. Run as the migration user.
GRANT USAGE ON SCHEMA public TO "${service_db_user}";

REVOKE ALL PRIVILEGES ON published_promotion, processed_event, pickup_order, pickup_order_item,
    pickup_order_status_change, storefront_outbox FROM PUBLIC;
REVOKE ALL PRIVILEGES ON published_promotion, processed_event, pickup_order, pickup_order_item,
    pickup_order_status_change, storefront_outbox FROM "${service_db_user}";

GRANT SELECT, INSERT ON processed_event, pickup_order_item, pickup_order_status_change TO "${service_db_user}";
GRANT SELECT, INSERT, UPDATE ON published_promotion, pickup_order, storefront_outbox TO "${service_db_user}";
