import autocannon from 'autocannon';
import { startBff } from '../test-support/bff-server.mjs';

const bff = await startBff();

try {
  const session = await fetch(`${bff.origin}/auth/session`);
  if (!session.ok || (await session.json()).authenticated !== false) {
    throw new Error('The anonymous session endpoint did not return the expected response.');
  }

  const result = await new Promise((resolve, reject) => {
    const run = autocannon({
      url: `${bff.origin}/auth/session`,
      title: 'VengaVeci BFF anonymous session',
      connections: 5,
      duration: 5,
    }, (error, stats) => error ? reject(error) : resolve(stats));
    run.once('error', reject);
  });

  console.log(`Requests: ${result.requests.total}; throughput: ${result.requests.average}/s; p99: ${result.latency.p99} ms; errors: ${result.errors}; non-2xx: ${result.non2xx}`);
  if (result.errors !== 0 || result.non2xx !== 0 || result.latency.p99 > 1000) {
    throw new Error('The BFF load smoke test exceeded its error or latency threshold.');
  }
} finally {
  await bff.stop();
}
