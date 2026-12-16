import test from 'node:test';
import assert from 'node:assert/strict';
import {createServer} from 'node:net';
import {once} from 'node:events';
import {checkPorts, validateConfig, services} from './preflight.mjs';
import {toMiB, parseStats, resourceFiles} from './metrics.mjs';

const project = 'bbcheck-1234567890';
const env = {
  DB_PASSWORD:'a'.repeat(64), JWT_SECRET:'b'.repeat(64),
  PSP_WEBHOOK_SECRET:'c'.repeat(64), EMAIL_OTP_SECRET:'d'.repeat(64),
  BACKEND_PORT:'28086', MAILPIT_PORT:'28026', POSTGRES_PORT:'25435'
};

function fixture() {
  const stack = Object.fromEntries(services.map(name => [name, {
    restart:'unless-stopped', healthcheck:{test:['CMD','true']}
  }]));
  for (const [name, target, published] of [
    ['postgres',5432,env.POSTGRES_PORT],
    ['nginx',80,env.BACKEND_PORT],
    ['mailpit',8025,env.MAILPIT_PORT]
  ]) stack[name].ports = [{target,published,host_ip:'127.0.0.1',protocol:'tcp'}];
  stack.postgres.volumes = [
    {type:'volume',source:'phase2_data',target:'/var/lib/postgresql/data'}
  ];
  stack.postgres.environment = {
    POSTGRES_USER:'user', POSTGRES_DB:'db', POSTGRES_PASSWORD:env.DB_PASSWORD
  };
  stack.backend.environment = {
    DATABASE_USERNAME:'user', DATABASE_NAME:'db', DATABASE_PASSWORD:env.DB_PASSWORD,
    DATABASE_URL:'jdbc:postgresql://postgres:5432', REDIS_HOST:'redis',
    SMTP_HOST:'mailpit', SMTP_PORT:'1025', SMTP_ENABLED:'true', PSP_STUB_ENABLED:'true',
    JWT_SECRET:env.JWT_SECRET, EMAIL_OTP_SECRET:env.EMAIL_OTP_SECRET,
    PSP_WEBHOOK_SECRET:env.PSP_WEBHOOK_SECRET
  };
  return {
    name:project, services:stack,
    volumes:{phase2_data:{name:project + '_phase2_data'}},
    networks:{default:{name:project + '_default'}}
  };
}

test('returns only the ports to probe', () => {
  assert.deepEqual(validateConfig(fixture(),project,env).sort(), [25435,28026,28086]);
});

for (const [scenario, change] of [
  ['unrelated project', c => c.name = 'bus-phase2-local'],
  ['external database volume', c => c.volumes.phase2_data.external = true],
  ['wrong volume name', c => c.volumes.phase2_data.name = 'shared'],
  ['external network', c => c.networks.default.external = true],
  ['host networking', c => c.services.backend.network_mode = 'host'],
  ['published Redis port', c => c.services.redis.ports = [{}]],
  ['public database binding', c => c.services.postgres.ports[0].host_ip = '0.0.0.0'],
  ['missing health check', c => delete c.services.postgres.healthcheck],
  ['different passwords', c => c.services.postgres.environment.POSTGRES_PASSWORD = 'wrong'],
  ['missing JWT secret', c => delete c.services.backend.environment.JWT_SECRET],
  ['external SMTP', c => c.services.backend.environment.SMTP_HOST = 'smtp.example.org'],
  ['payment stub off', c => c.services.backend.environment.PSP_STUB_ENABLED = 'false']
]) {
  test('rejects ' + scenario + ' without printing secrets', () => {
    const cfg = fixture();
    change(cfg);
    assert.throws(() => validateConfig(cfg,project,env), err => {
      assert(!err.message.includes(env.JWT_SECRET));
      assert(!err.message.includes(env.DB_PASSWORD));
      return true;
    });
  });
}

test('port collision fails before startup', async () => {
  const server = createServer();
  server.listen(0,'127.0.0.1');
  await once(server,'listening');
  const port = server.address().port;
  try { await assert.rejects(checkPorts([port]),/EADDRINUSE/); }
  finally { server.close(); }
  await checkPorts([port]);
});

test('Docker units are converted to binary MiB', () => {
  assert.equal(toMiB('1024KiB'), 1);
  assert.equal(toMiB('0.25GiB'), 256);
  assert.equal(toMiB('20.3MiB'), 20.3);
  assert.throws(() => toMiB('n/a'));
});

const stats = services.map(service => JSON.stringify({
  Name:project + '-' + service + '-1', CPUPerc:'104.25%', PIDs:'6',
  MemUsage:'512KiB / 1GiB'
}));
test('reports preserve CPU over one core and CSV column units', () => {
  const rows = parseStats(stats.join('\r\n'),project);
  assert.equal(rows[0].cpuPercent,104.25);
  assert.equal(rows[0].usedMiB,0.5);
  const files = resourceFiles([{stage:'test',started:'t',services:rows}]);
  assert.match(files['resources.csv'],/test,t,backend,104.25,0.5,1024,6/);
});
test('partial, mixed and duplicate samples cannot pass', () => {
  assert.throws(() => parseStats(stats.slice(1).join('\n'),project));
  assert.throws(() => parseStats(stats.join('\n'),'another-project'));
  assert.throws(() => parseStats([...stats,stats[0]].join('\n'),project));
});

test('duplicate ports are refused even when both bindings match the environment', () => {
  const cfg = fixture();
  cfg.services.mailpit.ports[0].published = env.BACKEND_PORT;
  assert.throws(() => validateConfig(cfg,project,{...env, MAILPIT_PORT:env.BACKEND_PORT}),
    /duplicate port/);
});

test('reused test keys are refused even if Compose wiring matches', () => {
  const cfg = fixture();
  cfg.services.backend.environment.EMAIL_OTP_SECRET = env.JWT_SECRET;
  assert.throws(() => validateConfig(cfg,project,{...env, EMAIL_OTP_SECRET:env.JWT_SECRET}),
    /Reused test secret/);
});
