import { newUsers, saveUsers, type TestUser } from './users.ts';

/**
 * Creates an owner and a cashier of a new tenant in Keycloak through its admin API, before the tests run.
 * Needs KEYCLOAK_ADMIN and KEYCLOAK_ADMIN_PASSWORD (the same as .env.local); KEYCLOAK_URL defaults to the local one.
 */
export default async function globalSetup(): Promise<void> {
  const keycloak = process.env.KEYCLOAK_URL ?? 'http://localhost:8080';
  const admin = process.env.KEYCLOAK_ADMIN;
  const adminPassword = process.env.KEYCLOAK_ADMIN_PASSWORD;
  if (!admin || !adminPassword) {
    throw new Error('Set KEYCLOAK_ADMIN and KEYCLOAK_ADMIN_PASSWORD to create the end-to-end users.');
  }
  const token = await adminToken(keycloak, admin, adminPassword);
  await allowAppOrigin(keycloak, token, new URL(process.env.E2E_BASE_URL ?? 'http://localhost:5173').origin);
  const users = newUsers();
  for (const user of [users.owner, users.cashier]) await createUser(keycloak, token, users.tenantId, user);
  saveUsers(users);
}

async function adminToken(keycloak: string, username: string, password: string): Promise<string> {
  const response = await fetch(`${keycloak}/realms/master/protocol/openid-connect/token`, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ client_id: 'admin-cli', grant_type: 'password', username, password }),
  });
  if (!response.ok) throw new Error(`Keycloak admin sign-in failed with ${response.status}.`);
  return ((await response.json()) as { access_token: string }).access_token;
}

async function createUser(keycloak: string, token: string, tenantId: string, user: TestUser): Promise<void> {
  const realm = `${keycloak}/admin/realms/vengaveci`;
  const headers = { authorization: `Bearer ${token}`, 'content-type': 'application/json' };
  const created = await fetch(`${realm}/users`, {
    method: 'POST',
    headers,
    body: JSON.stringify({
      username: user.username,
      enabled: true,
      emailVerified: true,
      email: `${user.username}@example.test`,
      firstName: user.role === 'OWNER' ? 'Dueña' : 'Cajero',
      lastName: 'E2E',
      attributes: { tenant_id: [tenantId] },
      credentials: [{ type: 'password', value: user.password, temporary: false }],
    }),
  });
  if (created.status !== 201) throw new Error(`Creating ${user.username} failed with ${created.status}.`);
  const id = (created.headers.get('location') ?? '').split('/').pop();
  const role = await fetch(`${realm}/roles/${user.role}`, { headers });
  if (!role.ok) throw new Error(`Realm role ${user.role} not found (${role.status}).`);
  const mapped = await fetch(`${realm}/users/${id}/role-mappings/realm`, {
    method: 'POST',
    headers,
    body: JSON.stringify([await role.json()]),
  });
  if (!mapped.ok) throw new Error(`Assigning ${user.role} failed with ${mapped.status}.`);
}

/** The realm export only allows http://localhost; the app under test may run on another origin, as in CI. */
async function allowAppOrigin(keycloak: string, token: string, origin: string): Promise<void> {
  const realm = `${keycloak}/admin/realms/vengaveci`;
  const headers = { authorization: `Bearer ${token}`, 'content-type': 'application/json' };
  const clients = (await (await fetch(`${realm}/clients?clientId=web`, { headers })).json()) as Array<Record<string, unknown>>;
  const web = clients.find((client) => client.clientId === 'web');
  if (!web) throw new Error('The web client is missing from the vengaveci realm.');
  const redirects = (web.redirectUris as string[] | undefined) ?? [];
  const origins = (web.webOrigins as string[] | undefined) ?? [];
  if (redirects.includes(`${origin}/*`) && origins.includes(origin)) return;
  const updated = await fetch(`${realm}/clients/${String(web.id)}`, {
    method: 'PUT',
    headers,
    body: JSON.stringify({
      ...web,
      redirectUris: [...new Set([...redirects, `${origin}/*`])],
      webOrigins: [...new Set([...origins, origin])],
    }),
  });
  if (!updated.ok) throw new Error(`Allowing ${origin} on the web client failed with ${updated.status}.`);
}
