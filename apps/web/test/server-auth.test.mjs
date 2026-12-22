import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { startBff } from '../test-support/bff-server.mjs';

let bff;

before(async () => {
  bff = await startBff();
});

after(async () => {
  await bff?.stop();
});

test('anonymous sessions are explicit and private APIs reject missing credentials', async () => {
  const sessionResponse = await fetch(`${bff.origin}/auth/session`);
  assert.equal(sessionResponse.status, 200);
  assert.deepEqual(await sessionResponse.json(), { authenticated: false, user: null });
  assert.equal(sessionResponse.headers.get('cache-control'), 'no-store');

  const apiResponse = await fetch(`${bff.origin}/api/identity/api/v1/auth/me`);
  assert.equal(apiResponse.status, 401);
  assert.equal((await apiResponse.json()).code, 'SESSION_REQUIRED');
});

test('owner registration starts a PKCE flow without exposing its verifier', async () => {
  const response = await fetch(`${bff.origin}/auth/register?persona=owner`, { redirect: 'manual' });
  assert.equal(response.status, 302);

  const authorize = new URL(response.headers.get('location'));
  assert.equal(authorize.pathname, '/realms/vengaveci/protocol/openid-connect/registrations');
  assert.equal(authorize.searchParams.get('client_id'), 'web');
  assert.equal(authorize.searchParams.get('redirect_uri'), 'http://localhost:5173/auth/callback');
  assert.equal(authorize.searchParams.get('response_type'), 'code');
  assert.equal(authorize.searchParams.get('scope'), 'openid profile email');

  const state = authorize.searchParams.get('state');
  const challenge = authorize.searchParams.get('code_challenge');
  assert.match(state, /^[A-Za-z0-9_-]{32}$/);
  assert.match(challenge, /^[A-Za-z0-9_-]{43}$/);
  assert.equal(authorize.searchParams.get('code_challenge_method'), 'S256');
  assert.equal(authorize.searchParams.has('code_verifier'), false);
});
