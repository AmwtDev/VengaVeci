# Store Configuration Service

The service provides a REST API for an authenticated store owner to create, retrieve, update, and activate their store. The store is scoped by the authenticated token's `tenant_id`; clients cannot choose or change it in the request body. The authenticated Keycloak subject (`sub`) is retained as the creator/audit identifier.

All business endpoints require a valid access token with the `vengaveci-api` audience and the realm role `OWNER`. A tenant can have one store. Store lookups and updates are scoped by both the store ID and the authenticated tenant, so another tenant's store is returned as not found without disclosing whether it exists. Tokens without a non-empty `tenant_id` are forbidden.

## Endpoints

| Method | Path | Success |
| --- | --- | --- |
| `POST` | `/api/v1/stores` | `201 Created` |
| `GET` | `/api/v1/stores/{storeId}` | `200 OK` |
| `PUT` | `/api/v1/stores/{storeId}` | `200 OK` |
| `POST` | `/api/v1/stores/{storeId}/activate` | `200 OK` |

Create and update requests use the following shape:

```json
{
  "commercialName": "Veci Market",
  "city": "Bogotá",
  "neighborhood": "Chapinero",
  "openingHours": [
    {
      "dayOfWeek": "MONDAY",
      "opensAt": "09:00:00",
      "closesAt": "17:00:00"
    }
  ],
  "pickupEnabled": true
}
```

New stores start in `DRAFT`. Activation currently allows only `DRAFT` to transition to `ACTIVE`. Opening-hour intervals must have a positive duration and cannot overlap on the same day.

## Local profile

Run with the `local` Spring profile and the local PostgreSQL database configured by the repository's local Compose stack. The profile listens on port `8082`; database credentials are read from `STORE_DB_USER` and `STORE_DB_PASSWORD`. Flyway creates the store and opening-hours tables at startup.
