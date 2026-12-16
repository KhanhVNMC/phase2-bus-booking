import { createServer } from 'node:net';
import { readFileSync } from 'node:fs';

export const services = ['backend', 'mailpit', 'nginx', 'postgres', 'redis'];
const published = {
  nginx: ['BACKEND_PORT', 80],
  mailpit: ['MAILPIT_PORT', 8025],
  postgres: ['POSTGRES_PORT', 5432]
};

function expect(ok, message) {
  // Never include the resolved Compose document or values from the environment.
  if (!ok) throw new Error(message);
}

export function validateConfig(config, project, env) {
  expect(/^bbcheck-[a-f0-9]{10}$/.test(project) && config.name === project,
    'Unexpected Compose project');
  const stack = config.services;
  expect(Object.keys(stack).sort().join() === services.join(), 'Unexpected services');
  const ports = new Set();
  for (const name of services) {
    const service = stack[name];
    expect(!service.container_name && !service.network_mode, name + ': needs project isolation');
    expect(service.restart === 'unless-stopped', name + ': unexpected restart policy');
    if (['postgres','mailpit','redis'].includes(name)) {
      expect(service.healthcheck?.test?.length && !service.healthcheck.disable,
        name + ': health check missing');
    }
    const bindings = service.ports ?? [];
    if (!published[name]) {
      expect(!bindings.length, name + ': must remain internal');
      continue;
    }
    const [key, target] = published[name];
    const port = Number(env[key]);
    expect(Number.isInteger(port) && port > 1023 && port <= 65535 && !ports.has(port),
      key + ': invalid or duplicate port');
    ports.add(port);
    const [binding] = bindings;
    expect(bindings.length === 1 && binding.host_ip === '127.0.0.1' &&
      Number(binding.published) === port && binding.target === target && binding.protocol === 'tcp',
      name + ': unexpected host binding');
  }

  const volume = config.volumes?.phase2_data;
  expect(volume?.name === project + '_phase2_data' && !volume.external,
    'PostgreSQL needs a private volume');
  expect(stack.postgres.volumes?.some(m => m.type === 'volume' &&
    m.source === 'phase2_data' && m.target === '/var/lib/postgresql/data'),
    'PostgreSQL data directory not mounted');
  expect(config.networks?.default?.name === project + '_default' && !config.networks.default.external,
    'Unexpected network');

  const backend = stack.backend.environment;
  const postgres = stack.postgres.environment;
  const secrets = ['JWT_SECRET', 'EMAIL_OTP_SECRET', 'PSP_WEBHOOK_SECRET', 'DB_PASSWORD'];
  for (const key of secrets) {
    const property = key === 'DB_PASSWORD' ? 'DATABASE_PASSWORD' : key;
    expect(env[key]?.length === 64 && backend[property] === env[key],
      key + ': generated test value missing or different');
  }
  expect(new Set(secrets.map(key => env[key])).size === secrets.length, 'Reused test secret');
  expect(postgres.POSTGRES_PASSWORD === backend.DATABASE_PASSWORD &&
    postgres.POSTGRES_DB === backend.DATABASE_NAME &&
    postgres.POSTGRES_USER === backend.DATABASE_USERNAME &&
    backend.DATABASE_URL === 'jdbc:postgresql://postgres:5432', 'Database wiring mismatch');
  expect(backend.REDIS_HOST === 'redis', 'Redis host mismatch');
  expect(backend.SMTP_HOST === 'mailpit' && backend.SMTP_PORT === '1025' &&
    backend.SMTP_ENABLED === 'true', 'Expected local Mailpit');
  expect(backend.PSP_STUB_ENABLED === 'true', 'Expected local payment stub');
  return [...ports];
}

export async function checkPorts(ports) {
  for (const port of ports) {
    const socket = createServer();
    await new Promise((resolve, reject) => {
      socket.once('error', e => reject(new Error('Port ' + port + ': ' + e.code)));
      socket.listen({port, host:'127.0.0.1', exclusive:true}, () => socket.close(resolve));
    });
  }
}

export function checkEntrypoint() {
  const script = readFileSync('entrypoint.sh', 'utf8');
  expect(script.startsWith('#!/bin/sh\n') && !script.includes('\r'),
    'Expected LF and a /bin/sh shebang in entrypoint.sh');
}
