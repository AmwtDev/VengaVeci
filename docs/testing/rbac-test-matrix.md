# RBAC Test Matrix (AM-13)

Authorization source: *02 RBAC and Identity*. Role and tenant rules live in `StoreAccessPolicy` and
`TenantAccessPolicy`; anything they do not list is denied.

Test classes: `StoreIntegrationTests` and `IdentityTenantIntegrationTests` use Keycloak and PostgreSQL.
`ExpiredTokenTests` (one per service) uses the real decoder with a locally signed token.

| # | Caller and operation | Expected | Test |
| --- | --- | --- | --- |
| 1 | No role, any protected route | 403 | `everyRoleOtherThanOwnerIsForbiddenFromAllOwnerOperations`, `everyOtherRoleAndAdminWithATenantAreForbiddenAndCreateNoTenant` |
| 2 | `CASHIER` creates a store | 403 | `everyRoleOtherThanOwnerIsForbiddenFromAllOwnerOperations` |
| 3 | `CASHIER` updates or activates a store of its tenant | 403 | `everyRoleOtherThanOwnerIsForbiddenFromAllOwnerOperations` |
| 4 | `CASHIER` reads a store of its tenant | 403 | `everyRoleOtherThanOwnerIsForbiddenFromAllOwnerOperations` |
| 5 | `OWNER` creates a tenant | 403 | `ownerIsForbiddenAndTheRejectedAttemptIsAudited` |
| 6 | `ADMIN_SAAS` without `tenant_id` creates a tenant | 201 | `adminWithoutTenantClaimCreatesTenantAndAuditInOneTransaction` |
| 7 | `ADMIN_SAAS` calls a tenant-scoped route without justification | 403 | `everyRoleOtherThanOwnerIsForbiddenFromAllOwnerOperations` |
| 8 | `OWNER` of tenant A reads, updates, or activates a store of tenant B | 403 | `storeOfTenantA_isNotReachable_withTenantBToken_onAnyStoreRoute` |
| 9 | Expired token | 401 | `expiredTokenIsUnauthorizedAndTheSameTokenIsAcceptedBeforeExpiry` |
| 10 | No `Authorization` header | 401 | `unauthenticatedAndWrongAudienceTokensAreUnauthorizedWithSharedShape`, `unauthenticatedRequestUsesSharedErrorShapeAndIsAudited` |
| 11 | Membership deactivated after the token was issued | 403 | **No test.** Membership deactivation does not exist until AM-34 |
| 12 | `OWNER` creates a store in its own tenant | 201 | `ownerCanCreateReadUpdateAndActivateStore` |

Also covered: `CUSTOMER` on every store route and on tenant creation (403), and `ADMIN_SAAS` with a
`tenant_id` creating a tenant (403).

Identity has no cross-tenant row because its only route, `POST /api/v1/tenants`, does not address an existing
tenant. The routes of AM-34 must add theirs.

`ADMIN_SAAS` is denied on every store route with or without a justification: the support flow is planned after
Sprint 1 (*Acceso por audiencia (QA)*, section 6).
