import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { setTimeout as sleep } from 'node:timers/promises';

const registry = 'ghcr.io/khanhvnmc/phase2-bus-booking';

function expect(ok, message) {
  if (!ok) throw new Error(message);
}

export function releaseImage(sha) {
  expect(/^[a-f0-9]{40}$/.test(sha), 'Use a full main commit SHA after --release');
  return registry + ':sha-' + sha;
}

export function pullImage(command, tag) {
  command('docker', ['pull', tag]);
  const raw = command('docker', ['image', 'inspect', tag, '--format', '{{json .RepoDigests}}']);
  const ref = JSON.parse(raw).find(value => value.startsWith(registry + '@sha256:'));
  expect(ref && /^[a-f0-9]{64}$/.test(ref.split(':').at(-1)), 'Missing registry digest');
  return ref;
}

export function instrumentNginx(project) {
  // Only the disposable stack exposes these diagnostics.
  const dir = 'target/deployment/' + project;
  mkdirSync(dir, {recursive:true});
  const source = resolve(dir, 'nginx.conf');
  const original = readFileSync('nginx.conf','utf8');
  const marker = 'listen 80;';
  expect(original.split(marker).length === 2, 'Unexpected nginx listen config');
  writeFileSync(source, original.replace(marker, [
    marker,
    '        add_header X-Test-Upstream $upstream_addr always;',
    '        add_header X-Test-Limit $limit_req_status always;'
  ].join('\n')));
  return {volumes:[{type:'bind', source, target:'/etc/nginx/nginx.conf', read_only:true}]};
}

export async function verifyRelease({base, command, compose, check, poll, project, report}) {
  const get = async (path, options={}) => fetch(base + path, {
    ...options, redirect:'error', signal:AbortSignal.timeout(5000)
  });
  const health = async () => {
    const response = await get('/api/health');
    expect(response.status === 200 && (await response.json()).status === 'UP', 'Backend unavailable');
    const addr = response.headers.get('x-test-upstream')?.split(', ').at(-1);
    expect(addr && addr.endsWith(':8080'), 'No nginx upstream');
    return addr;
  };
  const instances = new Map();
  await check('GHCR digest deployed on two replicas', () => {
    const ids = compose('ps','-q','backend').split(/\s+/);
    expect(ids.length === 2,'Expected two backends');
    for (const id of ids) {
      const data = command('docker',['inspect','--format',
        '{{.Image}} {{.Name}} {{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}',id]);
      const [image,name,ip] = data.split(' ');
      expect(image === report.image && name.startsWith('/' + project + '-backend-'),
        'Unexpected backend container');
      instances.set(ip + ':8080',name.split('-').at(-1));
    }
    expect(instances.size === 2,'Expected distinct upstreams');
  });
  await check('nginx routes traffic to both replicas', async () => {
    // Both processes must finish Flyway startup before measuring their distribution.
    for (const n of instances.values()) {
      await poll(() => {
        const logs = compose('logs','--no-color','--index',n,'backend');
        expect(/Javalin started|Listening on/i.test(logs),'Waiting for Javalin');
      }, 30);
    }
    const counts = {};
    for (let i=0; i<24; i++) {
      const replica = instances.get(await health());
      expect(replica, 'Unknown upstream');
      counts[replica] = (counts[replica] ?? 0) + 1;
    }
    report.healthRequests = counts;
    expect(Object.keys(counts).length === 2, 'Only one replica answered');
  });
  await check('Public trip query on published image', async () => {
    const response = await get('/api/trips?page=0&size=1');
    expect(response.status === 200 && Array.isArray(await response.json()), 'Trip query failed');
  });

  report.limits = [];
  // Invalid JSON fails before authentication, email, or database writes.
  // Distinguish nginx rejection from application-level 429 using the test header.
  const post = async path => {
    const response = await get('/api/auth/' + path, {
      method:'POST',headers:{'Content-Type':'application/json'},body:'{'
    });
    await response.text();
    return {
      status:response.status, limit:response.headers.get('x-test-limit'),
      upstream:response.headers.has('x-test-upstream')
    };
  };
  for (const [path,capacity] of [
    ['register',5], ['login',10], ['verify-email',20], ['resend-verification',5]
  ]) {
    await check('nginx burst ' + path, async () => {
      const start = performance.now();
      const results = [];
      for (let i=0; i<=capacity; i++) results.push(await post(path));
      const passed = results.filter(r => r.status===400 && r.limit==='PASSED' && r.upstream);
      const last = results.at(-1);
      const ms = Math.round(performance.now() - start);
      report.limits.push({path,capacity,ms,passed:passed.length,last});
      expect(ms < 60000/capacity, 'Burst lasted longer than the refill interval');
      expect(passed.length === capacity && last.status === 429 &&
        last.limit === 'REJECTED' && !last.upstream, 'Unexpected nginx burst result');
    });
  }
  await check('Health remains available after auth bursts',health);
  await check('Login quota refills after 6 seconds', async () => {
    await sleep(6200);
    const r = await post('login');
    expect(r.limit==='PASSED' && r.status===400 && r.upstream,'Login still limited');
  });
}
