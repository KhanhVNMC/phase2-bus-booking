import { services } from './preflight.mjs';

export function toMiB(input) {
  const m = /^([\d.]+)\s*(B|KiB|MiB|GiB|TiB)$/.exec(input.trim());
  if (!m || !Number.isFinite(Number(m[1]))) throw new Error('Unexpected Docker memory unit');
  const scale = {B:1/1048576, KiB:1/1024, MiB:1, GiB:1024, TiB:1048576};
  return Number((Number(m[1]) * scale[m[2]]).toFixed(3));
}

export function parseStats(output, project) {
  const rows = output.trim().split(/\r?\n/).map(line => {
    const {Name, CPUPerc, MemUsage, PIDs} = JSON.parse(line);
    const service = services.find(key => Name === project + '-' + key + '-1');
    if (!service || !/^\d+(\.\d+)?%$/.test(CPUPerc) || !/^\d+$/.test(PIDs)) {
      throw new Error('Unexpected Docker statistics');
    }
    const [used, limit] = MemUsage.split('/');
    return {
      service,
      cpuPercent: Number(CPUPerc.slice(0,-1)),
      usedMiB: toMiB(used),
      limitMiB: toMiB(limit),
      pids: Number(PIDs)
    };
  });
  if (new Set(rows.map(r => r.service)).size !== services.length || rows.length !== services.length) {
    throw new Error('Missing or duplicate service in Docker stats');
  }
  return rows.sort((a,b) => a.service.localeCompare(b.service));
}

export function snapshot(stage, command, compose, project) {
  const containers = compose('ps', '--status', 'running', '-q').split(/\s+/);
  if (containers.length !== services.length || !containers.every(id => /^[a-f0-9]{12,64}$/.test(id))) {
    throw new Error('Expected five running containers');
  }
  const started = new Date().toISOString();
  const output = command('docker',['stats','--no-stream','--format','{{json .}}', ...containers]);
  return {stage, started, services:parseStats(output, project)};
}

export function resourceFiles(samples) {
  const csv = ['stage,started,service,cpuPercent,usedMiB,limitMiB,pids'];
  const md = [
    '# Tài nguyên của từng container', '',
    '| Giai đoạn | Dịch vụ | CPU (%) | RAM (MiB) | PID |',
    '|---|---|---:|---:|---:|'
  ];
  for (const {stage,started,services} of samples) {
    for (const {service,cpuPercent,usedMiB,limitMiB,pids} of services) {
      csv.push([stage,started,service,cpuPercent,usedMiB,limitMiB,pids].join(','));
      md.push('| ' + [stage,service,cpuPercent,usedMiB,pids].join(' | ') + ' |');
    }
  }
  md.push('', 'Mỗi giai đoạn lấy một mẫu bằng Docker stats. CPU có thể vượt 100% khi dùng nhiều lõi. Giới hạn RAM của các container có thể cùng trỏ tới bộ nhớ máy ảo, không cộng các giới hạn này.');
  return {'resources.csv':csv.join('\n'), 'resources.md':md.join('\n')};
}
