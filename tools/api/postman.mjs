import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';

process.chdir(fileURLToPath(new URL('../../', import.meta.url)));
const spec = JSON.parse(readFileSync('docs/openapi.json'));
const file = 'requests/phase2.postman_collection.json';
const variables = new Map([
  ['baseUrl', 'http://localhost:8086'], ['email', 'rider@example.com'],
  ['password',''], ['code',''], ['token',''], ['adminToken',''], ['superAdminToken',''],
  ['gatewaySignature',''], ['txnId',''], ['departureTime','2030-06-15T08:00:00'],
  ['arrivalTime','2030-06-15T11:00:00']
]);
const query = {q:'Hà Nội', departureDate:'2030-06-15', page:'0', size:'10', instantly:'true'};
const groups = new Map();
const ids = new Set();
const ref = key => {
  if (!variables.has(key)) variables.set(key,'');
  return '{{' + key + '}}';
};
function sample(media, name) {
  const data = structuredClone(media.example);
  const schema = spec.components.schemas[media.schema.$ref.split('/').pop()];
  assert(data, name + ' needs an example');
  for (const k of schema.required) assert(k in data, name + ' missing ' + k);
  for (const k of Object.keys(data)) {
    assert(schema.properties[k], name + ' unknown ' + k);
    if (k.endsWith('Id') || ['password','code','departureTime','arrivalTime'].includes(k)
        || (k === 'email' && !name.endsWith('Operator'))) data[k] = ref(k);
  }
  return {mode:'raw', raw:JSON.stringify(data,null,2), options:{raw:{language:'json'}}};
}
for (const [path, methods] of Object.entries(spec.paths)) {
  for (const [method, op] of Object.entries(methods)) {
    const name = op.operationId;
    assert(!ids.has(name), name);
    ids.add(name);
    const group = op.tags[0];
    if (!groups.has(group)) groups.set(group, []);
    const header = [];
    const url = {
      host:['{{baseUrl}}'],
      path:path.slice(1).split('/').map(s => s.replace(/^\{(\w+)\}$/, (_,k) => ref(k))),
      query:[]
    };
    for (const p of op.parameters ?? []) {
      if (p.in === 'query') {
        const key = p.name;
        url.query.push({key, value:query[key] ?? ref(key), disabled:!p.required,
          description:p.description ?? p.schema.enum?.join(', ') ?? key});
      }
      if (p.in === 'header') header.push({key:p.name,value:ref('gatewaySignature')});
    }
    url.raw = '{{baseUrl}}/' + url.path.join('/');
    const request = {method:method.toUpperCase(), header, url,
      description:[op.summary,op.description].filter(Boolean).join('\n\n')};
    if (op.security?.some(s => s.bearerAuth)) {
      const key = name === 'changeUserRole' ? 'superAdminToken' :
        path.startsWith('/api/admin/') ? 'adminToken' : 'token';
      request.auth = {type:'bearer',bearer:[{key:'token',value:ref(key),type:'string'}]};
    }
    if (op.requestBody) {
      header.push({key:'Content-Type', value:'application/json'});
      request.body = sample(op.requestBody.content['application/json'], name);
    }
    const expected = Object.keys(op.responses).filter(k => k.startsWith('2')).map(Number);
    assert(expected.length);
    const exec = [
      'pm.test("Expected success", () => pm.expect(pm.response.code).to.be.oneOf(' +
      JSON.stringify(expected) + '));'
    ];
    if (!expected.includes(204)) {
      exec.push('pm.test("JSON response", () => pm.response.to.be.json);');
    }
    if (name === 'login') exec.push(
      'pm.test("Bearer token", () => pm.expect(pm.response.json().token).to.be.a("string").and.not.empty);');
    if (name === 'holdBooking') exec.push(
      'pm.test("Booking ID", () => pm.expect(pm.response.json().id).to.be.a("string"));');
    groups.get(group).push({name, request, event:[{listen:'test', script:{type:'text/javascript',exec}}]});
  }
}
const collection = {
  info:{
    name:'Bus Booking Phase 2',
    description:'Chọn từng request trên dữ liệu thử. Có lệnh hủy vé, hủy chuyến và đổi quyền. Không chạy toàn bộ collection.',
    schema:'https://schema.getpostman.com/json/collection/v2.1.0/collection.json'
  },
  variable:Array.from(variables, ([key,value]) => ({key,value})),
  item:Array.from(groups, ([name,item]) => ({name,item}))
};
if (process.argv.includes('--check')) {
  assert.deepEqual(JSON.parse(readFileSync(file)),collection,'Regenerate the Postman collection');
} else {
  writeFileSync(file,JSON.stringify(collection,null,2) + '\n');
}
console.log(ids.size + ' operations in ' + groups.size + ' folders');
