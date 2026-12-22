import { spawn } from 'node:child_process';
import { createServer } from 'node:net';
import { fileURLToPath, pathToFileURL } from 'node:url';

const serverPath = fileURLToPath(new URL('../server.mjs', import.meta.url));

async function reservePort() {
  const server = createServer();
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', resolve);
  });
  const { port } = server.address();
  await new Promise((resolve, reject) => server.close((error) => error ? reject(error) : resolve()));
  return port;
}

const delay = (milliseconds) => new Promise((resolve) => setTimeout(resolve, milliseconds));

export async function startBff() {
  const port = await reservePort();
  const origin = `http://127.0.0.1:${port}`;
  const runner = `process.on('message', (message) => { if (message === 'shutdown') process.exit(0); }); await import(${JSON.stringify(pathToFileURL(serverPath).href)});`;
  const child = spawn(process.execPath, ['--input-type=module', '--eval', runner], {
    env: {
      ...process.env,
      BFF_PORT: String(port),
      WEB_ORIGIN: 'http://localhost:5173',
      KEYCLOAK_ISSUER_URI: 'http://127.0.0.1:8080/realms/vengaveci',
    },
    stdio: ['ignore', 'ignore', 'ignore', 'ipc'],
  });

  try {
    for (let attempt = 0; attempt < 100; attempt++) {
      if (child.exitCode !== null) {
        throw new Error(`BFF exited before becoming ready with code ${child.exitCode}.`);
      }
      try {
        const response = await fetch(`${origin}/auth/session`, { signal: AbortSignal.timeout(500) });
        if (response.ok) {
          return {
            origin,
            async stop() {
              if (child.exitCode !== null) return;
              const exited = new Promise((resolve) => child.once('exit', resolve));
              child.send('shutdown');
              await Promise.race([
                exited,
                delay(3000).then(() => {
                  if (child.exitCode === null) throw new Error('BFF did not stop after the shutdown request.');
                }),
              ]);
            },
          };
        }
      } catch {
        if (child.exitCode !== null) {
          throw new Error(`BFF exited before becoming ready with code ${child.exitCode}.`);
        }
      }
      await delay(50);
    }
    throw new Error('BFF did not become ready within five seconds.');
  } catch (error) {
    child.kill();
    throw error;
  }
}
