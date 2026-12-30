# API Contracts

These OpenAPI 3.0.3 files are the contract source of truth for Sprint 1 Identity and Stores operations. Request/response fields and operation error codes follow **Sprint 1 API Schemas and Error Codes (DEC-37)**.

## Files

- `openapi/identity-tenant.yaml` — 8 Identity and Tenants operations.
- `openapi/store-config.yaml` — 4 Stores and Configuration owner operations.
- `openapi/visual-catalog.yaml` — 8 Visual Catalog operations (Sprint 2, AM-39). Only `POST /api/v1/catalog/products` is in the API specification today; the others are proposed and need product owner approval. `services/visual-catalog` checks its code against this file in `CatalogApiContractTests`; the DEC-37 inventory script below covers only the Sprint 1 files.
- `openapi/inventory-kardex.yaml` — 3 Inventory and Stock Ledger operations (Sprint 3, AM-49 and AM-50). `POST /api/v1/inventory/receipts` and `GET /api/v1/inventory/kardex` are in the API specification; `GET /api/v1/inventory/balances` is proposed and needs product owner approval. `services/inventory-kardex` checks its code against this file in `InventoryApiContractTests`.
- `openapi/pos-sales.yaml` — 4 POS Sales operations (Sprint 3, AM-52, AM-53 and AM-51). `POST /api/v1/sales` is in the API specification; `POST /api/v1/sales/availability` was approved by the product owner on 2026-12-28; `GET /api/v1/sales` and `GET /api/v1/sales/{saleId}` are proposed and need product owner approval. `services/pos-sales` checks its code against this file in `SalesApiContractTests`.
- `openapi/expenses-waste.yaml` — 9 Expenses and Waste operations (Sprint 4, AM-65, AM-66 and AM-68). None is in the API specification yet; all are proposed and need product owner approval. `services/expenses-waste` checks its code against this file in `WasteApiContractTests`.
- `openapi/ai-assistant.yaml` — 3 AI Assistant operations (Sprint 6, AM-87): the owner's rescue basket recommendations, one recommendation, and its dismissal. API specification 3.4 names the list; the other two are proposed and need product owner approval. `services/ai-assistant` checks its code against this file in `AssistantApiContractTests`.
- `openapi/analytics-audit.yaml` — 3 Analytics and Audit operations (Sprint 4, AM-83): the owner's daily indicators, the audit trail, and the rebuild of the indicators from the trail. None is in the API specification yet; all are proposed and need product owner approval. `services/analytics-audit` checks its code against this file in `AnalyticsApiContractTests`.
- `openapi/storefront-orders.yaml` — 5 Storefront and Orders operations (Sprint 7, AM-77): the public list of a store's rescue baskets, and place, read, list, and move pickup orders. API 3.3 lists `POST /orders`; the other routes are proposed and need product owner approval. `services/storefront-orders` checks its code against this file in `StorefrontApiContractTests`.
- `openapi/promotion-rules.yaml` — 5 Promotion Rules operations (Sprint 5, AM-75): list and read rescue promotions, approve, reject, and publish. None is in the API specification yet; all are proposed and need product owner approval. `services/promotion-rules` checks its code against this file in `PromotionsApiContractTests`.
- `proto/vengaveci/inventory/v1/stock_availability.proto` — gRPC `StockAvailability` service that Inventory serves and POS Sales calls (Sprint 3, AM-51). Both services generate their Java code from this file at build time with `protobuf-maven-plugin`, so the file is the single source of truth; a field is never renumbered or reused.
- `.spectral.yaml` — Spectral ruleset, extending the OpenAPI rules.
- `../automation/validate_openapi_contracts.py` — route/schema inventory and example validation.
- `../automation/test_validate_openapi_contracts.py` — focused tests for the inventory checks.
- `../automation/requirements-openapi.txt` — pinned Python validation dependencies.

## Operation status

| Service | Method | Path | Status |
| --- | --- | --- | --- |
| Identity and Tenants | POST | `/api/v1/tenants` | Defined |
| Identity and Tenants | POST | `/api/v1/tenants/{tenantId}/invitations` | Pending instructor approval |
| Identity and Tenants | GET | `/api/v1/tenants/{tenantId}/invitations` | Pending instructor approval |
| Identity and Tenants | POST | `/api/v1/tenants/{tenantId}/invitations/{invitationId}/revocation` | Pending instructor approval |
| Identity and Tenants | POST | `/api/v1/invitations/accept` | Pending instructor approval |
| Identity and Tenants | GET | `/api/v1/tenants/{tenantId}/memberships` | Pending instructor approval |
| Identity and Tenants | POST | `/api/v1/tenants/{tenantId}/memberships/{membershipId}/deactivation` | Pending instructor approval |
| Identity and Tenants | GET | `/api/v1/me` | Pending instructor approval |
| Stores and Configuration | POST | `/api/v1/owner/stores` | Approved |
| Stores and Configuration | GET | `/api/v1/owner/stores/{storeId}` | Approved |
| Stores and Configuration | PATCH | `/api/v1/owner/stores/{storeId}` | Approved |
| Stores and Configuration | POST | `/api/v1/owner/stores/{storeId}/activation` | Approved |

Pending instructor approval is non-blocking for publishing these contracts. The `x-status` marker is retained until the approval gate for implementation is resolved.

## Validation

Run these commands from the repository root. Spectral CLI and Python dependencies are pinned:

```powershell
python -m pip install -r automation/requirements-openapi.txt
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/identity-tenant.yaml
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/store-config.yaml
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/visual-catalog.yaml
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/inventory-kardex.yaml
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/pos-sales.yaml
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/expenses-waste.yaml
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/promotion-rules.yaml
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/storefront-orders.yaml
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/analytics-audit.yaml
npx --yes @stoplight/spectral-cli@6.15.0 lint --ruleset contracts/.spectral.yaml contracts/openapi/ai-assistant.yaml
python automation/validate_openapi_contracts.py
python -m unittest automation.test_validate_openapi_contracts
```

The inventory script checks exact routes, request/response shapes and required fields against DEC-37, declared error codes, authentication requirements, approval markers, forbidden login/token-response fields, store route ownership, and every request/response example against its schema.
