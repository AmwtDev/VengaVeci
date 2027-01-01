import { randomBytes, createHash } from 'node:crypto';
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const port = Number(process.env.BFF_PORT || 5174);
const host = process.env.BFF_HOST || '127.0.0.1';
const origin = process.env.WEB_ORIGIN || 'http://localhost:5173';
const issuer = process.env.KEYCLOAK_ISSUER_URI || 'http://127.0.0.1:8080/realms/vengaveci';
const backchannelIssuer = process.env.KEYCLOAK_BACKCHANNEL_ISSUER_URI || issuer;
const clientId = process.env.KEYCLOAK_WEB_CLIENT_ID || 'web';
const clientSecret = process.env.KEYCLOAK_WEB_CLIENT_SECRET || '';
const sessionCookie = 'vengaveci_session';
const sessionLifetimeSeconds = 8 * 60 * 60;
const secureCookie = process.env.NODE_ENV === 'production';
const n8nWebhook = process.env.N8N_EVENTS_WEBHOOK_URL || '';
// Origin of the private evidence bucket (AM-68): browsers upload to and show photos from its presigned URLs.
const evidenceOrigin = safeOrigin(process.env.EVIDENCE_BUCKET_ORIGIN || '');
const staticRoot = resolve(fileURLToPath(new URL('./dist/', import.meta.url)));
const sessions = new Map();
const pendingLogins = new Map();
const services = {
  '/api/identity/': process.env.IDENTITY_SERVICE_URL || 'http://127.0.0.1:8081',
  '/api/stores/': process.env.STORE_SERVICE_URL || 'http://127.0.0.1:8082',
  '/api/catalog/': process.env.CATALOG_SERVICE_URL || 'http://127.0.0.1:8083',
  '/api/inventory/': process.env.INVENTORY_SERVICE_URL || 'http://127.0.0.1:8084',
  '/api/sales/': process.env.SALES_SERVICE_URL || 'http://127.0.0.1:8085',
  '/api/waste/': process.env.WASTE_SERVICE_URL || 'http://127.0.0.1:8086',
  '/api/promotions/': process.env.PROMOTIONS_SERVICE_URL || 'http://127.0.0.1:8087',
  '/api/storefront/': process.env.STOREFRONT_SERVICE_URL || 'http://127.0.0.1:8088',
  '/api/analytics/': process.env.ANALYTICS_SERVICE_URL || 'http://127.0.0.1:8089',
  '/api/assistant/': process.env.ASSISTANT_SERVICE_URL || 'http://127.0.0.1:8090',
};

function safeOrigin(value) {
  if (!value) return '';
  try {
    const url = new URL(value);
    return ['https:', 'http:'].includes(url.protocol) ? url.origin : '';
  } catch {
    console.warn('EVIDENCE_BUCKET_ORIGIN is not a URL; photos stay blocked by the CSP.');
    return '';
  }
}

// Headers the services read and the browser may set: retries stay idempotent and logs share one correlation id.
const forwardedRequestHeaders = ['content-type', 'idempotency-key', 'x-correlation-id'];
const forwardedResponseHeaders = ['idempotent-replayed', 'x-correlation-id'];

function randomToken(bytes = 32) {
  return randomBytes(bytes).toString('base64url');
}

function cookieValue(request, name) {
  const entry = (request.headers.cookie || '').split(';').map((part) => part.trim())
    .find((part) => part.startsWith(`${name}=`));
  return entry ? decodeURIComponent(entry.slice(name.length + 1)) : null;
}

function sendJson(response, statusCode, value, extraHeaders = {}) {
  response.writeHead(statusCode, {
    'content-type': 'application/json; charset=utf-8',
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff',
    ...extraHeaders,
  });
  response.end(JSON.stringify(value));
}

function cookieHeader(value, maxAge) {
  const secure = secureCookie ? '; Secure' : '';
  return `${sessionCookie}=${encodeURIComponent(value)}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${maxAge}${secure}`;
}

function decodeJwtClaims(token) {
  const payload = token.split('.')[1];
  if (!payload) return {};
  return JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
}

function removeExpiredState() {
  const now = Date.now();
  for (const [state, login] of pendingLogins) if (login.expiresAt <= now) pendingLogins.delete(state);
  for (const [id, session] of sessions) if (session.sessionExpiresAt <= now) sessions.delete(id);
}

async function createLogin(response, requestUrl) {
  const verifier = randomToken(48);
  const state = randomToken(24);
  const challenge = createHash('sha256').update(verifier).digest('base64url');
  const flow = requestUrl.searchParams.get('flow') === 'register' ? 'registration' : 'login';
  const persona = ['customer', 'owner'].includes(requestUrl.searchParams.get('persona'))
    ? requestUrl.searchParams.get('persona')
    : 'customer';
  pendingLogins.set(state, { verifier, flow, persona, expiresAt: Date.now() + 5 * 60 * 1000 });
  const authorizeEndpoint = flow === 'registration' ? 'registrations' : 'auth';
  const authorize = new URL(`${issuer}/protocol/openid-connect/${authorizeEndpoint}`);
  authorize.search = new URLSearchParams({
    client_id: clientId,
    redirect_uri: `${origin}/auth/callback`,
    response_type: 'code',
    scope: 'openid profile email',
    code_challenge: challenge,
    code_challenge_method: 'S256',
    state,
  }).toString();
  response.writeHead(302, { location: authorize.toString(), 'cache-control': 'no-store' });
  response.end();
}

async function finishLogin(requestUrl, response) {
  const returnedState = requestUrl.searchParams.get('state');
  const code = requestUrl.searchParams.get('code');
  const oauthError = requestUrl.searchParams.get('error');
  const login = returnedState ? pendingLogins.get(returnedState) : null;
  if (oauthError || !code || !login || login.expiresAt <= Date.now()) {
    if (returnedState) pendingLogins.delete(returnedState);
    response.writeHead(303, { location: `/?loginError=${encodeURIComponent(oauthError || 'invalid_callback')}`, 'cache-control': 'no-store' });
    response.end();
    return;
  }
  pendingLogins.delete(returnedState);
  const tokenResponse = await fetch(`${backchannelIssuer}/protocol/openid-connect/token`, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'authorization_code',
      client_id: clientId,
      ...(clientSecret ? { client_secret: clientSecret } : {}),
      code,
      redirect_uri: `${origin}/auth/callback`,
      code_verifier: login.verifier,
    }),
  });
  if (!tokenResponse.ok) {
    response.writeHead(303, { location: '/?loginError=token_exchange', 'cache-control': 'no-store' });
    response.end();
    return;
  }
  const tokens = await tokenResponse.json();
  const id = randomToken();
  const user = userFromSession({ accessToken: tokens.access_token });
  sessions.set(id, {
    accessToken: tokens.access_token,
    refreshToken: tokens.refresh_token,
    idToken: tokens.id_token,
    accessExpiresAt: Date.now() + Number(tokens.expires_in || 300) * 1000,
    sessionExpiresAt: Date.now() + sessionLifetimeSeconds * 1000,
  });
  response.writeHead(303, {
    location: login.flow === 'registration'
      ? `/?flow=registration&persona=${encodeURIComponent(login.persona)}`
      : '/',
    'cache-control': 'no-store',
    'set-cookie': cookieHeader(id, sessionLifetimeSeconds),
  });
  response.end();
  void notifyAccountEvent(login.flow === 'registration' ? 'account.registration' : 'account.login', user);
}

async function getSession(request) {
  const id = cookieValue(request, sessionCookie);
  const session = id ? sessions.get(id) : null;
  if (!session || session.sessionExpiresAt <= Date.now()) {
    if (id) sessions.delete(id);
    return null;
  }
  if (session.accessExpiresAt > Date.now() + 15_000) return { id, session };
  if (!session.refreshToken) {
    sessions.delete(id);
    return null;
  }
  const refreshed = await fetch(`${backchannelIssuer}/protocol/openid-connect/token`, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'refresh_token',
      client_id: clientId,
      ...(clientSecret ? { client_secret: clientSecret } : {}),
      refresh_token: session.refreshToken,
    }),
  });
  if (!refreshed.ok) {
    sessions.delete(id);
    return null;
  }
  const tokens = await refreshed.json();
  session.accessToken = tokens.access_token;
  session.refreshToken = tokens.refresh_token;
  session.idToken = tokens.id_token || session.idToken;
  session.accessExpiresAt = Date.now() + Number(tokens.expires_in || 300) * 1000;
  return { id, session };
}

function userFromSession(session) {
  const claims = decodeJwtClaims(session.accessToken);
  const roles = claims.realm_access?.roles || [];
  return {
    username: claims.preferred_username || claims.email || 'Usuario autenticado',
    email: claims.email || null,
    givenName: claims.given_name || null,
    familyName: claims.family_name || null,
    tenantId: claims.tenant_id || null,
    roles: roles.filter((role) => !role.startsWith('default-')),
  };
}

async function notifyN8n(payload) {
  if (!n8nWebhook) return false;
  try {
    const response = await fetch(n8nWebhook, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(2500),
    });
    if (!response.ok) console.warn(`n8n account event rejected: HTTP ${response.status}`);
    return response.ok;
  } catch (error) {
    console.warn(`n8n account event unavailable: ${error.message}`);
    return false;
  }
}

function notifyAccountEvent(event, user) {
  return notifyN8n({
    event,
    email: user.email,
    username: user.username,
    occurredAt: new Date().toISOString(),
  });
}

async function readJsonBody(request) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > 16_384) throw new Error('Request body too large.');
    chunks.push(chunk);
  }
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
}

async function handleLocalMockEvent(request, response) {
  if (request.headers.origin !== origin) return sendJson(response, 403, { message: 'Origen de solicitud no permitido.' });
  let current;
  try { current = await getSession(request); }
  catch { return sendJson(response, 503, { message: 'No se pudo validar la sesión.' }); }
  if (!current) return sendJson(response, 401, { message: 'Inicia sesión para continuar.' });

  let body;
  try { body = await readJsonBody(request); }
  catch { return sendJson(response, 400, { message: 'El cuerpo JSON no es válido.' }); }
  const user = userFromSession(current.session);
  const event = body.event;
  if (event === 'employee.invitation' && !user.roles.includes('OWNER')) {
    return sendJson(response, 403, { message: 'Solo un propietario puede invitar empleados.' });
  }
  if (!['owner.registration_request', 'employee.invitation'].includes(event)) {
    return sendJson(response, 400, { message: 'Evento local no reconocido.' });
  }

  const recipientEmail = event === 'employee.invitation' ? String(body.recipientEmail || '') : user.email;
  if (!recipientEmail || recipientEmail.length > 255 || !recipientEmail.includes('@')) {
    return sendJson(response, 400, { message: 'Se requiere un correo válido para la notificación.' });
  }
  const accepted = await notifyN8n({
    event,
    email: recipientEmail,
    username: user.username,
    storeName: typeof body.storeName === 'string' ? body.storeName.slice(0, 120) : '',
    invitationUrl: event === 'employee.invitation' && typeof body.invitationUrl === 'string'
      ? body.invitationUrl.slice(0, 500)
      : '',
    occurredAt: new Date().toISOString(),
  });
  return sendJson(response, 202, { accepted: true, notificationSentToN8n: accepted });
}

// The configured service decides the host; the request only supplies the path and the query.
function upstreamUrlFor(upstreamPath, search, prefix) {
  const url = new URL(services[prefix]);
  url.pathname = upstreamPath;
  url.search = search;
  return url;
}

async function proxyApi(request, response, requestUrl, prefix) {
  const upstreamPath = requestUrl.pathname.slice(prefix.length - 1);
  if (upstreamPath.includes('//')) {
    return sendJson(response, 400, { code: 'INVALID_PATH', message: 'La ruta no es válida.' });
  }
  const healthPath = /^\/actuator\/health(?:\/(?:liveness|readiness))?$/.test(upstreamPath);
  let authenticated = null;
  try {
    authenticated = healthPath ? null : await getSession(request);
  } catch {
    return sendJson(response, 503, { code: 'IDENTITY_PROVIDER_UNAVAILABLE', message: 'No se pudo validar o renovar la sesión con Keycloak.' });
  }
  if (!healthPath && !authenticated) {
    return sendJson(response, 401, { code: 'SESSION_REQUIRED', message: 'Inicia sesión para continuar.' });
  }
  if (!['GET', 'HEAD'].includes(request.method) && request.headers.origin !== origin) {
    return sendJson(response, 403, { code: 'ORIGIN_REJECTED', message: 'Origen de solicitud no permitido.' });
  }
  const upstreamUrl = upstreamUrlFor(upstreamPath, requestUrl.search, prefix);
  try {
    const upstream = await fetch(upstreamUrl, {
      method: request.method,
      headers: {
        ...(authenticated ? { authorization: `Bearer ${authenticated.session.accessToken}` } : {}),
        ...Object.fromEntries(forwardedRequestHeaders
          .filter((name) => typeof request.headers[name] === 'string' && request.headers[name].length <= 200)
          .map((name) => [name, request.headers[name]])),
        accept: request.headers.accept || 'application/json',
      },
      body: ['GET', 'HEAD'].includes(request.method) ? undefined : request,
      duplex: ['GET', 'HEAD'].includes(request.method) ? undefined : 'half',
      redirect: 'manual',
    });
    response.writeHead(upstream.status, {
      ...Object.fromEntries(forwardedResponseHeaders
        .filter((name) => upstream.headers.has(name))
        .map((name) => [name, upstream.headers.get(name)])),
      'content-type': upstream.headers.get('content-type') || 'application/json; charset=utf-8',
      'cache-control': 'no-store',
      'x-content-type-options': 'nosniff',
    });
    response.end(Buffer.from(await upstream.arrayBuffer()));
  } catch {
    sendJson(response, 502, { code: 'UPSTREAM_UNAVAILABLE', message: 'No se pudo conectar con el microservicio local.' });
  }
}

async function serveFrontend(request, response, requestUrl) {
  let pathname;
  try {
    pathname = decodeURIComponent(requestUrl.pathname);
  } catch {
    return sendJson(response, 400, { message: 'La ruta no es válida.' });
  }

  const relativePath = pathname === '/' ? 'index.html' : pathname.slice(1);
  const candidate = resolve(staticRoot, relativePath);
  if (candidate !== staticRoot && !candidate.startsWith(`${staticRoot}${sep}`)) {
    return sendJson(response, 400, { message: 'La ruta no es válida.' });
  }

  let filePath = candidate;
  let body;
  try {
    body = await readFile(filePath);
  } catch {
    if (extname(pathname)) return sendJson(response, 404, { message: 'Recurso no encontrado.' });
    filePath = resolve(staticRoot, 'index.html');
    try {
      body = await readFile(filePath);
    } catch {
      return sendJson(response, 404, { message: 'Frontend no disponible.' });
    }
  }

  const contentTypes = {
    '.css': 'text/css; charset=utf-8',
    '.html': 'text/html; charset=utf-8',
    '.ico': 'image/x-icon',
    '.js': 'text/javascript; charset=utf-8',
    '.json': 'application/json; charset=utf-8',
    '.png': 'image/png',
    '.svg': 'image/svg+xml',
    '.txt': 'text/plain; charset=utf-8',
    '.webp': 'image/webp',
    '.woff': 'font/woff',
    '.woff2': 'font/woff2',
  };
  const isIndex = filePath === resolve(staticRoot, 'index.html');
  response.writeHead(200, {
    'content-type': contentTypes[extname(filePath)] || 'application/octet-stream',
    'cache-control': isIndex ? 'no-cache' : 'public, max-age=31536000, immutable',
    'x-content-type-options': 'nosniff',
    'x-frame-options': 'DENY',
    'referrer-policy': 'strict-origin-when-cross-origin',
    'content-security-policy': contentSecurityPolicy,
  });
  response.end(request.method === 'HEAD' ? undefined : body);
}

async function logout(request, response) {
  const id = cookieValue(request, sessionCookie);
  const session = id ? sessions.get(id) : null;
  if (id) sessions.delete(id);
  const endSession = new URL(`${issuer}/protocol/openid-connect/logout`);
  endSession.search = new URLSearchParams({
    client_id: clientId,
    post_logout_redirect_uri: origin,
    ...(session?.idToken ? { id_token_hint: session.idToken } : {}),
  }).toString();
  sendJson(response, 200, { logoutUrl: endSession.toString() }, { 'set-cookie': cookieHeader('', 0) });
}

const contentSecurityPolicy = [
  "default-src 'self'",
  "script-src 'self'",
  "style-src 'self' 'unsafe-inline'",
  `img-src 'self' data:${evidenceOrigin ? ` ${evidenceOrigin}` : ''}`,
  "font-src 'self' data:",
  `connect-src 'self'${evidenceOrigin ? ` ${evidenceOrigin}` : ''}`,
  "frame-ancestors 'none'",
  "base-uri 'self'",
  "form-action 'self'",
].join('; ');

async function handleRequest(request, response) {
  removeExpiredState();
  let requestUrl;
  try {
    requestUrl = new URL(request.url || '/', origin);
  } catch {
    return sendJson(response, 400, { message: 'La ruta no es válida.' });
  }
  if (requestUrl.pathname === '/auth/login' && request.method === 'GET') return createLogin(response, requestUrl);
  if (requestUrl.pathname === '/auth/register' && request.method === 'GET') {
    requestUrl.searchParams.set('flow', 'register');
    return createLogin(response, requestUrl);
  }
  if (requestUrl.pathname === '/auth/callback' && request.method === 'GET') {
    try { return await finishLogin(requestUrl, response); }
    catch {
      if (response.headersSent || response.writableEnded) {
        console.error('Keycloak callback failed after the response was sent.');
        return;
      }
      response.writeHead(303, { location: '/?loginError=callback_failed', 'cache-control': 'no-store' });
      response.end();
      return;
    }
  }
  if (requestUrl.pathname === '/auth/session' && request.method === 'GET') {
    try {
      const current = await getSession(request);
      return sendJson(response, 200, { authenticated: Boolean(current), user: current ? userFromSession(current.session) : null });
    } catch {
      return sendJson(response, 200, { authenticated: false, user: null });
    }
  }
  if (requestUrl.pathname === '/auth/logout' && request.method === 'POST') {
    if (request.headers.origin !== origin) return sendJson(response, 403, { message: 'Origen de solicitud no permitido.' });
    return logout(request, response);
  }
  if (requestUrl.pathname === '/auth/events' && request.method === 'POST') {
    return handleLocalMockEvent(request, response);
  }
  if (requestUrl.pathname === '/healthz' && ['GET', 'HEAD'].includes(request.method)) {
    return sendJson(response, 200, { status: 'UP' });
  }
  const prefix = Object.keys(services).find((path) => requestUrl.pathname.startsWith(path));
  if (prefix) return proxyApi(request, response, requestUrl, prefix);
  if (['GET', 'HEAD'].includes(request.method)) return serveFrontend(request, response, requestUrl);
  sendJson(response, 404, { message: 'BFF route not found.' });
}

// One failed request must never stop the process for everyone else.
const server = createServer((request, response) => {
  handleRequest(request, response).catch((error) => {
    console.error(`Request failed: ${error.message}`);
    if (response.headersSent) response.destroy();
    else sendJson(response, 500, { message: 'No se pudo completar la solicitud.' });
  });
});

server.listen(port, host, () => {
  console.log(`VengaVeci BFF en http://${host}:${port}`);
  console.log(`Frontend origin: ${origin}`);
  console.log(`Identity API: ${services['/api/identity/']}`);
  console.log(`Stores API:   ${services['/api/stores/']}`);
  console.log(`Catalog API:  ${services['/api/catalog/']}`);
  console.log(`Inventory API: ${services['/api/inventory/']}`);
  console.log(`Sales API:    ${services['/api/sales/']}`);
  console.log(`Waste API:    ${services['/api/waste/']}`);
  console.log(`Promotions API: ${services['/api/promotions/']}`);
  console.log(`Evidence bucket origin: ${evidenceOrigin || 'not set (photos need EVIDENCE_BUCKET_ORIGIN behind the BFF)'}`);
  console.log(`Cookie HttpOnly/SameSite=Strict${secureCookie ? '/Secure' : ' (Secure se activa en producción HTTPS)'}`);
});
