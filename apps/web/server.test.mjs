import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { createServer, request as httpRequest } from 'node:http';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';

// Runs the real BFF between a stub of the configured service and another local server.
const serviceRequests = [];
const otherRequests = [];
let service;
let other;
let bff;
let bffUrl;

function listen(requests) {
  return new Promise((done) => {
    const server = createServer((request, response) => {
      requests.push(request.url);
      response.writeHead(200, { 'content-type': 'application/json' });
      response.end('{"status":"UP"}');
    });
    server.listen(0, '127.0.0.1', () => done(server));
  });
}

/** Sends the path and headers exactly as given; fetch would normalize them. */
function rawStatus(method, path, headers = {}) {
  return new Promise((done, fail) => {
    const { hostname, port } = new URL(bffUrl);
    httpRequest({ hostname, port, method, path, headers }, (response) => {
      response.resume();
      done(response.statusCode);
    }).on('error', fail).end();
  });
}

async function freePort() {
  const server = await listen([]);
  const { port } = server.address();
  await new Promise((done) => server.close(done));
  return port;
}

before(async () => {
  service = await listen(serviceRequests);
  other = await listen(otherRequests);
  const port = await freePort();
  bffUrl = `http://127.0.0.1:${port}`;
  bff = spawn(process.execPath, [fileURLToPath(new URL('./server.mjs', import.meta.url))], {
    env: {
      ...process.env,
      BFF_HOST: '127.0.0.1',
      BFF_PORT: String(port),
      WEB_ORIGIN: bffUrl,
      IDENTITY_SERVICE_URL: `http://127.0.0.1:${service.address().port}`,
    },
    stdio: 'ignore',
  });
  for (let attempt = 0; attempt < 50; attempt += 1) {
    try {
      if ((await fetch(`${bffUrl}/healthz`)).ok) return;
    } catch {
      await new Promise((done) => setTimeout(done, 100));
    }
  }
  throw new Error('The BFF did not start.');
});

after(() => {
  bff?.kill();
  service?.close();
  other?.close();
});

beforeEach(() => {
  serviceRequests.length = 0;
  otherRequests.length = 0;
});

test('health checks reach the configured service without a session', async () => {
  for (const path of ['/actuator/health', '/actuator/health/readiness', '/actuator/health/liveness']) {
    const response = await fetch(`${bffUrl}/api/identity${path}`);
    assert.equal(response.status, 200);
  }
  assert.deepEqual(serviceRequests, ['/actuator/health', '/actuator/health/readiness', '/actuator/health/liveness']);
});

test('a path with an empty segment is rejected and proxied nowhere', async () => {
  const host = `127.0.0.1:${other.address().port}`;
  for (const path of [`//${host}/actuator/health`, `/\\${host}/actuator/health`, '/api/v1//tenants']) {
    const response = await fetch(`${bffUrl}/api/identity${path}`);
    assert.equal(response.status, 400);
  }
  assert.deepEqual(otherRequests, []);
  assert.deepEqual(serviceRequests, []);
});

test('only the exact health paths skip the session check', async () => {
  for (const path of ['/api/v1/tenants', '/api/v1/tenants/actuator/health', '/actuator/health/db', '/actuator/env']) {
    const response = await fetch(`${bffUrl}/api/identity${path}`);
    assert.equal(response.status, 401);
  }
  assert.deepEqual(serviceRequests, []);
});

test('a malformed request gets an error and the BFF keeps running', async () => {
  assert.equal(await rawStatus('GET', '//'), 400);
  assert.equal(await rawStatus('POST', '/auth/logout', { origin: bffUrl, cookie: 'vengaveci_session=%' }), 500);
  assert.equal((await fetch(`${bffUrl}/healthz`)).status, 200);
});
