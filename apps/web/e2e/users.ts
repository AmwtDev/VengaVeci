import { randomBytes, randomUUID } from 'node:crypto';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

export type TestUser = { username: string; password: string; role: 'OWNER' | 'CASHIER' };
export type TestUsers = { tenantId: string; owner: TestUser; cashier: TestUser };

const file = join(dirname(fileURLToPath(import.meta.url)), '.auth', 'users.json');

/** Fresh users for one run: a new tenant, so runs never see each other's data. Passwords never leave this machine. */
export function newUsers(): TestUsers {
  const run = randomBytes(4).toString('hex');
  const password = () => `E2e-${randomBytes(12).toString('base64url')}`;
  return {
    tenantId: randomUUID(),
    owner: { username: `e2e-owner-${run}`, password: password(), role: 'OWNER' },
    cashier: { username: `e2e-cashier-${run}`, password: password(), role: 'CASHIER' },
  };
}

export function saveUsers(users: TestUsers): void {
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, JSON.stringify(users), { mode: 0o600 });
}

export function loadUsers(): TestUsers {
  return JSON.parse(readFileSync(file, 'utf8')) as TestUsers;
}
