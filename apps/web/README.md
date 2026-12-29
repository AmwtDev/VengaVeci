# VengaVeci Web (AM-16)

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

## Account and role behavior

- Keycloak owns password capture, login, and self-registration. The web form never handles passwords.
- Public self-registration does not assign privileged roles. An account without `OWNER`, `CASHIER`, or `ADMIN_SAAS` sees the customer storefront mock.
- Owner registration creates an authenticated account and a local demo business application. It does not create a tenant or grant `OWNER`; Identity must create the tenant membership before Store APIs allow management.
- Employee invitations, product/catalog, POS sales, offers, IA suggestions, and the superadmin approval screen are explicitly mock views. The mock role selector does not alter the token or grant API access.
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
| `N8N_EVENTS_WEBHOOK_URL` | empty | Optional local n8n webhook |

The local Compose profile gives the two services separate PostgreSQL volumes and preserves the existing local database volumes. The BFF proxy is local development wiring, not the production API gateway.
