import {readFileSync, writeFileSync, existsSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import assert from 'node:assert/strict';

process.chdir(fileURLToPath(new URL('../../',import.meta.url)));
const read = path => readFileSync(path,'utf8').replaceAll('\r\n','\n');
const titles = new Map([...read('docs/01-overview-and-requirements.md')
  .matchAll(/^\*\*(FR-\d+) - (.*?)\.\*\*/gm)].map(m => [m[1],m[2]]));
const paths = JSON.parse(read('docs/openapi.json')).paths;
const routes = new Map();
for (const [path,methods] of Object.entries(paths)) {
  for (const [verb,op] of Object.entries(methods)) {
    routes.set(op.operationId,verb.toUpperCase() + ' ' + path);
  }
}
const rows = read('tools/api/traceability.tsv').trim().split('\n').slice(1);
const covered = new Set(), mapped = new Set();
const result = [
  '# Đối chiếu yêu cầu với API và kiểm thử','',
  'Mã FR lấy từ [mục 1.4](01-overview-and-requirements.md). Tên thao tác trùng với tên request trong [Postman](../requests/phase2.postman_collection.json).',
  '',
  'Mỗi dòng dẫn đến một tình huống tiêu biểu. Một test cập nhật dữ liệu không chứng minh cả chức năng tạo và liệt kê đều đúng. Các test có đuôi IT cần hạ tầng riêng. Xem [báo cáo triển khai](deployment/README.md) để biết những bước đã chạy qua nginx.',
  '',
  'Sửa [bảng nguồn](../tools/api/traceability.tsv) rồi chạy `node tools/api/traceability.mjs`. Dùng tùy chọn `--check` để phát hiện liên kết bị lệch sau khi đổi tên phương thức.',
  ''
];
function link(ref,test) {
  const [name,method] = ref.split('.');
  const root = 'src/' + (test?'test':'main') + '/java/dev/busbooking/';
  const file = ['impl/services/','integration/','api/'].map(d=>root+d+name+'.java').find(existsSync);
  assert(file,'Missing class ' + name);
  const java = read(file);
  const at = java.search(new RegExp('^\\s*(?:public\\s+[^\\n{;]+|void)\\s+'+method+'\\s*\\(','m'));
  assert(at >= 0,'Missing method ' + ref);
  return '[' + ref + '](../' + file + ')';
}
for (const line of rows) {
  const [fr,ops,services,test,note] = line.split('\t');
  assert(titles.has(fr) && note, line);
  if (!covered.has(fr)) {
    result.push('## '+fr+' · '+titles.get(fr),'');
    covered.add(fr);
  }
  if (ops === '-') result.push('Tác vụ định kỳ.','');
  else for (const id of ops.split(' ')) {
    assert(routes.has(id),id);
    mapped.add(id);
    result.push('- '+id+' · '+routes.get(id));
  }
  result.push('', 'Xử lý tại '+services.split(' ').map(r=>link(r,false)).join(', ')+'.','',
    note+' '+(test==='-'?'Chưa gắn test cho tình huống này.':link(test,true)), '');
}
assert.deepEqual(covered,new Set(titles.keys()));
assert.deepEqual(mapped,new Set([...routes.keys()].filter(id=>id!=='health')));
const file = 'docs/07-traceability.md';
const text = result.join('\n').replace(/\n{3,}/g,'\n\n');
if (process.argv.includes('--check')) assert(read(file)===text, 'Refresh '+file);
else writeFileSync(file,text);
console.log(covered.size+' requirements, '+mapped.size+' operations (health excluded), '+rows.length+' scenarios');
