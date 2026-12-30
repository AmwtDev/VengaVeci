# End-to-end tests (Playwright)

AM-93. A real browser signs in through Keycloak and walks a store day through the web BFF and the microservices:

1. The owner adds a product with its price and puts it on sale (Catálogo).
2. She receives 10 units (Bodega).
3. She sells 2 in Caja, paying with $5 and getting $2.50 back, and the sale shows in Ventas.
4. The sale event lowers the stock to 8 in Bodega.
5. The cashier signs in, lands on Caja, sees only Caja, Ventas, Bodega and Mermas, and sees the 8 left.

Each run creates its own owner and cashier, of a new tenant, through the Keycloak admin API, with random passwords
kept only in `e2e/.auth/` (ignored by git). Runs never share data.

## Run locally

Start Keycloak and the services the flows use, then the web app, as in the main README
(`scripts/local-up.ps1`, then `npm run dev --workspace apps/web` with the BFF). Then:

```powershell
$env:KEYCLOAK_ADMIN = '...'; $env:KEYCLOAK_ADMIN_PASSWORD = '...'   # the values in .env.local
npx playwright install chromium   # once
npm run e2e --workspace apps/web
```

`E2E_BASE_URL` changes the app address (default `http://localhost:5173`, the Vite dev server) and `KEYCLOAK_URL`
the Keycloak one (default `http://localhost:8080`). The setup adds the app address to the `web` client's redirect URIs
in the local realm if it is missing.

## In CI

The `End-to-end tests (Playwright)` job in `ci.yml` builds and starts Keycloak, Identity, Stores, Catalog, Inventory
and Sales with Compose and throwaway passwords, serves the built web app from the BFF on port 5174, and runs the tests
in the `mcr.microsoft.com/playwright:v1.63.0-noble` image, the same version as `@playwright/test`. On a failure it
keeps the report, the traces, and the BFF and Compose logs as the `playwright-report` artifact.

## Not yet

Waste with a photo, expenses, promotions, storefront orders and recommendations, as their screens and QA deploys land.
