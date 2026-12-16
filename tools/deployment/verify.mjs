import { checkEntrypoint, checkPorts, validateConfig } from './preflight.mjs';
import { snapshot, resourceFiles } from './metrics.mjs';
import { recoveryTests } from './recovery.mjs';
import { spawnSync } from 'node:child_process';
import { randomBytes, createHash } from 'node:crypto';
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { isDeepStrictEqual } from 'node:util';
import { setTimeout as sleep } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';

process.chdir(fileURLToPath(new URL('../../', import.meta.url)));
const random = () => randomBytes(32).toString('hex');
const project = 'bbcheck-' + random().slice(0, 10);
const base = 'http://127.0.0.1:28086';
const inbox = 'http://127.0.0.1:28026/api/v1';
const spec = readFileSync('docs/openapi.json');
const env = {
  ...process.env, COMPOSE_PROFILES: '', COMPOSE_REMOVE_ORPHANS: '0',
  BACKEND_PORT: '28086', POSTGRES_PORT: '25435', MAILPIT_PORT: '28026',
  JWT_SECRET: random(), DB_PASSWORD: random(), EMAIL_OTP_SECRET: random(),
  PSP_WEBHOOK_SECRET: random(), SMTP_ENABLED: 'true', SMTP_FROM: 'test@example.com',
  PSP_STUB_ENABLED: 'true'
};
import { instrumentNginx, pullImage, releaseImage, verifyRelease } from './release.mjs';
const arg = process.argv.indexOf('--release');
const tag = arg < 0 ? null : releaseImage(process.argv[arg + 1] ?? '');
const overrides = tag ? {nginx:instrumentNginx(project), redis:{image:'redis:8.4'}} : {};
let image = 'busbooking-verify:local';
const report = {
  started: new Date().toISOString(), node: process.version, project,
  specSHA256: createHash('sha256').update(spec).digest('hex'), checks: []
};

function requireThat(ok, reason) {
  if (!ok) throw new Error(reason);
}
function command(bin, args, input) {
  const result = spawnSync(bin, args, { input, env, encoding: 'utf8', timeout: 900000 });
  // Docker diagnostics may contain interpolated settings. Don't copy them to artifacts.
  requireThat(result.status === 0, bin + ' ' + args[0] + ' failed (' + result.status + ')');
  return result.stdout.trim();
}
function compose(...args) {
  return command('docker', ['compose', '-p', project, '-f', 'compose.yaml', '-f', '-', ...args],
    JSON.stringify({services: {...overrides, backend: {image}}}));
}
async function check(name, fn) {
  const start = performance.now();
  const row = { name, result: 'FAIL' };
  try {
    await fn();
    row.result = 'PASS';
  } catch (e) {
    console.error(name, e.message.slice(0, 140));
    throw e;
  } finally {
    row.ms = Math.round(performance.now() - start);
    report.checks.push(row);
    console.log(row.result, name, row.ms + ' ms');
  }
}
async function poll(fn, attempts) {
  let last;
  for (let i = 0; i < attempts; i++) {
    try { return await fn(); } catch (e) { last = e; }
    await sleep(1000);
  }
  throw last;
}
async function http(path, status, {body, token, method, root = base, text = false} = {}) {
  const res = await fetch(root + path, {
    method: method ?? (body ? 'POST' : 'GET'),
    headers: {
      ...(token && {Authorization: 'Bearer ' + token}),
      ...(body && {'Content-Type': 'application/json'})
    },
    body: body && JSON.stringify(body), signal: AbortSignal.timeout(3000),
    redirect: 'error'
  });
  if (res.status !== status) {
    await res.body?.cancel();
    throw Object.assign(new Error(path + ' expected ' + status + ', got ' + res.status),
      {status: res.status});
  }
  if (status === 204) return;
  if (text) return res.text();
  requireThat(res.headers.get('content-type')?.includes('application/json'), 'Expected JSON');
  return res.json();
}
async function gatewayError() {
  // Allow nginx to finish its upstream connection timeout before the client gives up.
  const res = await fetch(base + '/api/health', {
    signal: AbortSignal.timeout(70000), redirect: 'error'
  });
  await res.body?.cancel();
  requireThat([502,504].includes(res.status), 'Unexpected gateway status ' + res.status);
  return res.status;
}
async function ready() {
  await poll(async () => requireThat((await http('/api/health', 200)).status === 'UP', 'Not UP'), 25);
}
// Replay public requests only. Do not execute scripts or follow URLs from the collection.
async function publicExamples() {
  const collection = JSON.parse(readFileSync('requests/phase2.postman_collection.json'));
  const all = collection.item.flatMap(folder => folder.item);
  for (const [name, path] of [['health','/api/health'], ['listPublicLocations','/api/locations'],
      ['searchPublicTrips','/api/trips']]) {
    const req = all.find(item => item.name === name)?.request;
    requireThat(req?.method === 'GET' && req.url.raw === '{{baseUrl}}' + path &&
      !req.url.query.some(p => !p.disabled), 'Unexpected request ' + name);
    const data = await http('/' + req.url.path.join('/'), 200);
    requireThat(name === 'health' ? data.status === 'UP' : Array.isArray(data), name);
  }
}
const extended = process.argv.includes('--recovery');
async function sample(stage) {
  await check('Docker stats ' + stage, () => {
    report.samples.push(snapshot(stage, command, compose, project));
  });
}
async function readOtp(email) {
  let code;
  await poll(async () => {
    const list = await http('/messages', 200, {root:inbox});
    const msg = list.messages.find(m => m.To.some(t => t.Address === email));
    requireThat(msg, 'No matching message');
    const mail = await http('/message/' + msg.ID, 200, {root:inbox});
    code = mail.Text.match(/\b\d{6}\b/)?.[0];
    requireThat(code, 'Missing OTP');
  }, 20);
  return code;
}
async function exercise() {
  await check('nginx to Javalin readiness', ready);
  report.startupMs = Math.round(performance.now() - stackStart);
  if (extended) await sample('ready');
  await check('Five running services', () => {
    const services = compose('ps', '--status', 'running', '--services').split(/\s+/);
    for (const service of ['backend','postgres','redis','mailpit','nginx']) {
      requireThat(services.includes(service), service + ' unavailable');
    }
  });
  await check('Redis PING', () => requireThat(
    compose('exec','-T','redis','redis-cli','ping') === 'PONG', 'Redis unavailable'));
  await check('PostgreSQL migrations', () => {
    const count = compose('exec','-T','postgres','psql','-U','busbooking_user','-d','busbooking',
      '-Atc','SELECT count(*) FROM flyway_schema_history WHERE success');
    requireThat(Number(count) > 0, 'No migrations');
    report.migrations = Number(count);
  });
  for (const path of ['/v3/api-docs','/openapi.json']) {
    await check('Spec parity ' + path, async () => {
      requireThat(isDeepStrictEqual(await http(path, 200), JSON.parse(spec)), 'Stale OpenAPI');
    });
  }
  await check('Swagger HTML and assets', async () => {
    for (const [file, needle] of [['index.html','/v3/api-docs'],['swagger-ui.css','.swagger-ui'],
      ['swagger-ui-bundle.js','SwaggerUIBundle']]) {
      const data = await http('/swagger-ui/' + file, 200, {text:true});
      requireThat(data.includes(needle), 'Unexpected ' + file);
    }
  });
  await check('Three public Postman requests', publicExamples);
  await check('Anonymous profile denied', () => http('/api/users/me', 401));
  await check('Malformed registration', () => http('/api/auth/register', 400, {body:{}}));
  const email = project + '@example.com';
  const login = {email, password:random()};
  const body = {...login, fullName:'Nguyễn An', phone:'0912345678'};
  let id, token, code;
  await check('Register USER', async () => {
    const user = await http('/api/auth/register', 201, {body});
    requireThat(typeof user.id === 'string' && user.role === 'USER' && user.emailVerified === false,
      'Registration response');
    id = user.id;
  });
  await check('Duplicate email', () => http('/api/auth/register', 409, {body}));
  await check('Mailpit receives OTP', async () => { code = await readOtp(email); });
  await check('Verify OTP', () => http('/api/auth/verify-email', 204, {body:{email,code}}));
  await check('Login verified account', async () => {
    const result = await http('/api/auth/login', 200, {body:login});
    requireThat(result.token && result.user.id === id && result.user.emailVerified, 'Login response');
    token = result.token;
  });
  await check('Profile after login', async () => {
    const me = await http('/api/users/me', 200, {token});
    requireThat(me.id === id && me.email === email, 'Wrong profile');
  });
  await check('USER cannot list admin trips', () => http('/api/admin/trips', 403, {token}));
  await check('Empty booking history', async () => {
    const history = await http('/api/users/me/bookings?page=0&size=5', 200, {token});
    requireThat(Array.isArray(history) && !history.length, 'Unexpected bookings');
  });
  await check('Invalid trip pagination', () => http('/api/trips?page=0&size=0', 400));
  await check('Public trip search', async () => {
    requireThat(Array.isArray(await http('/api/trips?page=0&size=5', 200)), 'Expected array');
  });
  await check('Reject unsigned payment', () => http('/api/payments/callback', 401,
    {body:{txnId:'demo',outcome:'APPROVED'}}));
  if (extended) {
    await sample('after-requests');
    await recoveryTests({compose, check, poll, http, ready, token, id, login, sample, report, readOtp, gatewayError});
  }
  await check('Backend restart and repeat login', async () => {
    compose('restart','backend');
    await ready();
    const again = await http('/api/auth/login', 200, {body: login});
    requireThat(again.user.id === id, 'Account changed');
  });
}

function save() {
  const dir = 'target/deployment/' + project;
  mkdirSync(dir, {recursive:true});
  report.finished = new Date().toISOString();
  const rows = report.checks;
  const success = !process.exitCode && rows.every(r => r.result === 'PASS');
  report.result = success && rows.length > 0 ? 'PASS' : 'FAIL';
  const csv = ['name,result,ms', ...rows.map(r => [r.name,r.result,r.ms].join(','))];
  const md = [
    '# Kiểm tra triển khai ' + report.result, '',
    'Bắt đầu lúc ' + report.started + '. Commit gốc `' + report.baseCommit + '`.',
    'Bản chạy dùng mã nguồn local. SHA-256 của đặc tả và ID image nằm trong report.json.', '',
    '| Bước | Kết quả | Thời gian (ms) |','|---|---|---:|',
    ...rows.map(r => '| ' + r.name + ' | ' + r.result + ' | ' + r.ms + ' |'),
    '', 'Thời gian bao gồm cả chờ dịch vụ và thử lại nếu có. Mỗi bước chạy một lần.'
  ];
  if (!success) process.exitCode = 1;
  if (report.tag) md.push('', 'Image: `' + report.tag + '`', '', 'Digest: `' + report.digest + '`');
  if (report.limits) {
    md.push('', '| Endpoint | Qua nginx | Mã cuối | Thời gian (ms) |','|---|---:|---:|---:|');
    for (const row of report.limits) md.push('| ' + [row.path,row.passed,row.last.status,row.ms].join(' | ') + ' |');
  }
  if (report.gatewayStatus) md.push('', 'Khi backend dừng, nginx trả HTTP ' + report.gatewayStatus + '.');
  if (report.redisProbe) {
    md.push('', 'Đăng ký sau Redis PONG trả HTTP ' + report.redisProbe.status +
      '. Số tài khoản chưa xác minh ghi vào PostgreSQL cho email thử là ' + report.redisProbe.stored + '.');
  }
  if (report.startupMs) md.push('', 'Từ lúc gọi Compose up đến khi API trả UP mất ' + report.startupMs + ' ms.');
  if (report.recovery?.length) {
    md.push('', '## Thời gian phục hồi', '',
      '| Dịch vụ | Lần kiểm tra | Thời gian từ lệnh start (ms) |','|---|---:|---:|');
    for (const row of report.recovery) md.push('| ' + [row.service,row.attempts,row.ms].join(' | ') + ' |');
    md.push('', '[Số liệu CPU và RAM](resources.md)');
  }
  for (const [file, content] of Object.entries({
    ...(report.samples?.length ? resourceFiles(report.samples) : {}),
    'report.json': JSON.stringify(report,null,2), 'checks.csv': csv.join('\n'), 'summary.md': md.join('\n')
  })) writeFileSync(dir + '/' + file, content + '\n');
  console.log(dir);
}
let started = false;
let stackStart;
try {
  report.baseCommit = command('git',['rev-parse','HEAD']);
  report.collectionSHA256 = createHash('sha256')
    .update(readFileSync('requests/phase2.postman_collection.json')).digest('hex');
  await check('Docker and Compose', () => {
    report.engine = command('docker',['version','--format','{{.Server.Version}}']);
    report.compose = compose('version','--short');
    compose('config','--quiet');
  });
  if (tag && extended) throw new Error('Use --release separately from --recovery');
  if (extended || tag) {
    report.samples = [];
    await check('Linux entrypoint format', checkEntrypoint);
    await check('Validate Compose settings and host ports', async () => {
      const config = JSON.parse(compose('config','--format','json'));
      await checkPorts(validateConfig(config, project, env));
    });
  }
  if (tag) {
    await check('Pull SHA tag from GHCR', () => {
      report.tag = tag;
      image = pullImage(command, tag);
      report.digest = image;
    });
  } else if (!process.argv.includes('--no-build')) {
    await check('Build local image', () => command('docker',['build','-q','-t',image,'.']));
  }
  await check('Start isolated stack', () => {
    report.image = command('docker',['image','inspect',image,'--format','{{.Id}}']);
    stackStart = performance.now();
    started = true;
    compose('up','-d','--no-build', ...(tag ? ['--scale','backend=2'] : []));
  });
  if (tag) {
    await verifyRelease({base, command, compose, check, poll, project, report});
  } else await exercise();
} catch {
  process.exitCode = 1;
} finally {
  try {
    if (started) await check('Remove test stack', () => compose('down','--volumes','--timeout','5'));
  } catch { process.exitCode = 1; }
  save();
}
