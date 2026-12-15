# Keycloak realm

`realm-export.json` defines the `vengaveci` realm for Keycloak 24+.

- The web, Android, and desktop clients use Authorization Code with PKCE (S256). For local tests, their only redirect URI and web origin is `http://localhost`. Replace neither with external origins in this export.
- `identity-tenant` is the only confidential service-account client. It is intended for the Keycloak administrative API used to invite the first owner. Its client credential is deliberately omitted; generate and store it in the deployment secret manager before use. Do not create a `store-config` client.
- The dedicated `vengaveci-api` client scope adds the `vengaveci-api` audience to access tokens for web, Android, and desktop only. It is not assigned to `identity-tenant`.
- The `roles` client scope adds realm and client roles to access tokens. The `tenant_id` client scope maps the managed, single-valued Keycloak user attribute `tenant_id` to access tokens, ID tokens, and UserInfo; only administrators can view or edit the attribute in Keycloak. The MVP supports exactly one tenant per user. Populate the attribute only from a verified membership, never from untrusted client input.
- Access tokens expire after five minutes. Refresh-token reuse is disabled so refresh tokens rotate.

Multi-tenant memberships per user are unsupported in the MVP and are recorded as technical debt in ADR-007. Supporting them requires an explicit active-membership selection and a corresponding claim-mapping change.

Do not add client secrets, passwords, private keys, or other credentials to this export.
