# VengaVeci Web (AM-16, AM-72)

React + TypeScript + Vite frontend with a Node BFF. The BFF serves the built frontend in a container and proxies the Identity and Stores APIs. Authentication uses Keycloak Authorization Code + PKCE. OAuth tokens stay server-side; the browser receives only an `HttpOnly; SameSite=Strict` session cookie (`Secure` is enabled in production). The Spring APIs keep validating the access token, role, audience, and tenant.

## Start the local app

Run these from the repository root. Keep the web BFF and Vite in separate PowerShell terminals.

1. Start Keycloak and base dependencies; this also syncs local self-registration, the `CUSTOMER` role, and email/profile scopes:

   ```powershell
   .\scripts\local-up.ps1
   ```

2. Build and start both microservices as separate Docker containers. If ports `8081/8082` are already occupied, use `8181/8182`:

   ```powershell
   $env:IDENTITY_SERVICE_PORT = '8181'
   $env:STORE_SERVICE_PORT = '8182'
   .\scripts\local-up-microservices.ps1
   ```

3. In terminal one, start the BFF with its upstream URLs. Add the n8n webhook setting when running the notification flow:

   ```powershell
   $env:IDENTITY_SERVICE_URL = 'http://127.0.0.1:8181'
   $env:STORE_SERVICE_URL = 'http://127.0.0.1:8182'
   $env:N8N_EVENTS_WEBHOOK_URL = 'http://127.0.0.1:5678/webhook/account-events'
   npm run dev:bff --workspace apps/web
   ```

4. In terminal two:

   ```powershell
   npm run dev --workspace apps/web
   ```

Open <http://localhost:5173>. Existing accounts use <http://localhost:5173/auth/login>; customer or owner account creation begins at <http://localhost:5173/auth/register?persona=customer> or `?persona=owner`.

### If Keycloak blocks signup on email verification

Local development does not have a valid SMTP sender configured for Keycloak. In the **vengaveci** realm, keep **User registration** enabled and **Verify email** disabled (`Realm settings → Login`). Then retry the registration URL above in a private browser window. The local setup script applies those values when it can authenticate with the Keycloak admin credentials in `.env.local`:

```powershell
.\scripts\local-enable-self-registration.ps1
```

If the script reports `Invalid user credentials`, the Keycloak admin password saved in `.env.local` differs from the active Keycloak admin password. Update the local file without sharing the password, then rerun the script. The Keycloak logs showed a failed verification message from the **master** realm for the admin account. If the console still prompts to verify that admin email, switch to the `master` realm and turn **Verify email** off under `Realm settings → Login` for local development. For application signup, separately verify the `vengaveci` realm has **User registration** on and **Verify email** off. Neither realm has a working Keycloak SMTP sender configured right now.

The business signup page currently creates only a **browser-local demo request** after Keycloak creates the account. Identity has no public business-application / approval endpoint yet. A real tenant and `OWNER` membership are created only by the protected `ADMIN_SAAS` endpoints; therefore the owner-registration flow is not ready for QA deployment. A customer account can register and log in now, while the existing local OWNER test account is needed to exercise real Identity and Stores calls.

## Screens (AM-72)

Shop owners and cashiers work on the real services through the BFF. Each page shows skeleton placeholders on its first load, then an empty state, an error with a retry, or the data.

| Path | Who | What it uses |
| --- | --- | --- |
| `/` | OWNER | Dashboard: today's sales, this month's expenses, products running low, latest sales |
| `/caja` | OWNER, CASHIER | Cash register: published products with stock, note of sale, cash received and change, stock check before charging, `Idempotency-Key` per attempt, price refresh on `PRICE_MISMATCH` |
| `/ventas` | OWNER, CASHIER | Sales history with line details, paged by cursor |
| `/catalogo` | OWNER | Products from templates or from scratch, price and unit edits, publish and withdraw |
| `/bodega` | OWNER, CASHIER | Stock on hand joined with the catalog; the owner records receipts and reads each product's stock ledger |
| `/mermas` | OWNER, CASHIER | Waste records and evidence photos (presigned upload, confirmation, 5-minute download links) |
| `/gastos` | OWNER | Expenses by date range with totals by category |
| `/mi-tienda` | OWNER | Identity membership and the Stores profile (the AM-16 slice) |

Customers and the platform admin still see clearly labelled demo views on the front page; they call no protected operation.

### Code layout

Following *01 Style Guide and Engineering Principles* (MVVM, feature folders):

```text
src/
  app/                  routing, session, navigation by role, app shell
  shared/
    api/                one fetch client: correlation id, Idempotency-Key, DEC-37 errors in Spanish
    lib/                money in integer cents, quantities in thousandths, dates in America/Guayaquil
    theme/              colour tokens and the WCAG contrast check
    ui/                 skeletons, states, modal, toasts, icons
    view-model/         useAsync (keeps the last data while reloading)
  features/<feature>/
    models/             contract types and pure rules
    repository/         calls to one service's API
    use-cases/          pure business steps (the cash register's note of sale)
    view-model/         React hooks that hold page state
    ui/                 pages and components
```

### Look and feel

The design is a neighbourhood shop in Ecuador: a striped awning at the top of the navigation, price tags like the ones on a shop shelf, a paper note of sale with a torn edge, and words people use at the counter (*caja*, *percha*, *bodega*, *mermas*, *vuelto*). Prices are US dollars formatted for `es-EC`; days and times use `America/Guayaquil`.

Colours live only in `src/shared/theme/tokens.ts`. `main.tsx` turns them into CSS custom properties, and `styles.css` uses `var(--token)` only. `contrast.test.ts` checks every text-and-background pair the screens use against WCAG 2.2 AA (4.5:1 for text, 3:1 for borders and focus rings), so a palette change that hurts legibility fails CI. Focus rings are visible, the layout works from 320 px, and animations stop for people who prefer reduced motion.

### Tests

```powershell
npm run test --workspace apps/web
```

compiles the plain TypeScript modules (no JSX) to `.test-build/` and runs them with Node's built-in test runner: money and quantity parsing, the note-of-sale rules, navigation by role, photo limits, store-zone dates, and colour contrast. The only new dependency is `@types/node` for the test types.

## Account and role behavior

- Keycloak owns password capture, login, and self-registration. The web form never handles passwords.
- Public self-registration does not assign privileged roles. An account without `OWNER`, `CASHIER`, or `ADMIN_SAAS` sees the customer storefront mock.
- Owner registration creates an authenticated account and a local demo business application. It does not create a tenant or grant `OWNER`; Identity must create the tenant membership before Store APIs allow management.
- Employee invitations, offers, AI suggestions, the customer storefront, and the superadmin approval screen are still demo views. The demo picker does not alter the token or grant API access.
- The real owner view reads `/api/v1/auth/me` through Identity and can create, read, update, and activate the tenant's store through Stores.

The login flow and store form are the AM-16 vertical slice. Broader role-specific mobile and desktop access is planned separately; the web mock screens are for an early product walkthrough, not implemented business services.

## Local email notifications

See [`automation/n8n/README.md`](../../automation/n8n/README.md) to start n8n and the Mailpit test inbox, import the workflow, configure its local SMTP credential, and activate it. The BFF sends login, completed self-registration, owner-request, and employee-invitation events without tokens or passwords.

## Environment

| Variable | Default | Purpose |
| --- | --- | --- |
| `BFF_PORT` | `5174` | Local BFF port |
| `BFF_HOST` | `127.0.0.1` | BFF bind address; use `0.0.0.0` inside a container |
| `WEB_ORIGIN` | `http://localhost:5173` | OAuth callback and allowed write origin |
| `KEYCLOAK_ISSUER_URI` | `http://127.0.0.1:8080/realms/vengaveci` | Local OIDC issuer |
| `KEYCLOAK_WEB_CLIENT_ID` | `web` | Public Keycloak client ID |
| `KEYCLOAK_WEB_CLIENT_SECRET` | empty | Confidential QA BFF client secret; empty for the local public client |
| `KEYCLOAK_BACKCHANNEL_ISSUER_URI` | same as issuer | Internal Keycloak URL for token and refresh exchanges |
| `IDENTITY_SERVICE_URL` | `http://127.0.0.1:8081` | Identity service base URL |
| `STORE_SERVICE_URL` | `http://127.0.0.1:8082` | Stores service base URL |
| `CATALOG_SERVICE_URL` | `http://127.0.0.1:8083` | Visual Catalog base URL, proxied under `/api/catalog/` |
| `INVENTORY_SERVICE_URL` | `http://127.0.0.1:8084` | Inventory and Stock Ledger base URL, proxied under `/api/inventory/` |
| `SALES_SERVICE_URL` | `http://127.0.0.1:8085` | POS Sales base URL, proxied under `/api/sales/` |
| `WASTE_SERVICE_URL` | `http://127.0.0.1:8086` | Expenses and Waste base URL, proxied under `/api/waste/` (for example `/api/waste/api/v1/expenses`) |
| `PROMOTIONS_SERVICE_URL` | `http://127.0.0.1:8087` | Promotion Rules base URL, proxied under `/api/promotions/` (for example `/api/promotions/api/v1/promotions`) |
| `STOREFRONT_SERVICE_URL` | `http://127.0.0.1:8088` | Storefront and Orders base URL, proxied under `/api/storefront/` (for example `/api/storefront/api/v1/orders`) |
| `ANALYTICS_SERVICE_URL` | `http://127.0.0.1:8089` | Analytics and Audit base URL, proxied under `/api/analytics/` (for example `/api/analytics/api/v1/analytics/daily`) |
| `ASSISTANT_SERVICE_URL` | `http://127.0.0.1:8090` | AI Assistant base URL, proxied under `/api/assistant/` (for example `/api/assistant/api/v1/recommendations`) |
| `N8N_EVENTS_WEBHOOK_URL` | empty | Optional local n8n webhook |
| `EVIDENCE_BUCKET_ORIGIN` | empty | Origin of the evidence bucket's presigned URLs (for example `http://127.0.0.1:9090` locally, the S3 bucket's origin in QA). The BFF adds it to the CSP `img-src` and `connect-src` so the browser can upload and show waste photos. Vite's dev server sets no CSP. |

The BFF forwards `Idempotency-Key` and `X-Correlation-Id` to the services and passes back `Idempotent-Replayed`.

The local Compose profile gives the two services separate PostgreSQL volumes and preserves the existing local database volumes. The BFF proxy is local development wiring, not the production API gateway.
