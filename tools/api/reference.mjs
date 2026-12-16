import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';

process.chdir(fileURLToPath(new URL('../../', import.meta.url)));
const spec = JSON.parse(readFileSync('docs/openapi.json'));
const groups = new Map();
function schemaName(schema) {
  if (!schema) return 'Không có body';
  if (schema.$ref) return schema.$ref.split('/').pop();
  if (schema.type === 'array') return schemaName(schema.items) + '[]';
  return [schema.type, schema.format].filter(Boolean).join(' ');
}
function permissions(path, op) {
  if (op.operationId === 'paymentCallback') return 'Chữ ký cổng thanh toán';
  if (!op.security?.length) return 'Công khai';
  if (op.operationId === 'changeUserRole') return 'SUPER_ADMIN';
  if (path.startsWith('/api/admin/')) return 'ADMIN hoặc SUPER_ADMIN';
  if (['holdBooking','createBooking','myBookingHistory'].includes(op.operationId)) return 'USER';
  if (path.startsWith('/api/bookings/')) return 'Chủ vé hoặc quản trị viên';
  return 'Đã đăng nhập';
}
for (const [path,methods] of Object.entries(spec.paths)) {
  for (const [method,op] of Object.entries(methods)) {
    const tag = op.tags[0];
    if (!groups.has(tag)) groups.set(tag,[]);
    groups.get(tag).push({path,method:method.toUpperCase(),op});
  }
}
const lines = [
  '# Tra cứu API Bus Booking', '',
  'Bản đọc trực tiếp trên GitHub của [OpenAPI](openapi.json). Mở từng mục để xem tham số, JSON mẫu và mã phản hồi. Dùng [Postman](../requests/README.md) hoặc [Swagger UI](../README.md#6-rest-api) để gửi yêu cầu đến backend đang chạy.',
  '',
  'Các ID trong ví dụ là chuỗi minh họa. Thay bằng ID trong cơ sở dữ liệu của bạn. Thời gian dùng múi giờ Việt Nam. Các tham số có dấu * là bắt buộc.',
  '', '| Nhóm | Thao tác |', '|---|---|'
];
for (const [group,items] of groups) {
  lines.push('| '+group+' | '+items.map(({op})=>'['+op.operationId+'](#'+op.operationId.toLowerCase()+')').join(', ')+' |');
}
for (const [group, items] of groups) {
  lines.push('', '## '+group);
  for (const {path,method,op} of items) {
    lines.push('', '### '+op.operationId,'', '`'+method+' '+path+'` · '+permissions(path,op),'',
      '<details>', '<summary>'+op.summary+'</summary>','');
    if (op.description) lines.push(op.description,'');
    if (op.parameters?.length) {
      lines.push('| Tham số | Vị trí | Kiểu | Ghi chú |','|---|---|---|---|');
      for (const p of op.parameters) {
        const note = p.description ?? p.schema.enum?.join(', ') ?? '';
        lines.push('| `'+p.name+'`'+(p.required?' **\\***':'')+' | '+p.in+' | '+schemaName(p.schema)+' | '+note.replaceAll('|','\\|')+' |');
      }
      lines.push('');
    }
    const media = op.requestBody?.content['application/json'];
    if (media) {
      const schema = spec.components.schemas[schemaName(media.schema)];
      lines.push('Trường bắt buộc trong body gồm '+schema.required.map(k=>'`'+k+'`').join(', ')+'.','',
        '```json',JSON.stringify(media.example,null,2),'```','');
    }
    for (const [code,res] of Object.entries(op.responses)) {
      if (!code.startsWith('2')) continue;
      lines.push('- HTTP '+code+' · '+schemaName(res.content?.['application/json']?.schema)+' · '+res.description);
    }
    const errors = Object.keys(op.responses).filter(code=>!code.startsWith('2'));
    if (errors.length) lines.push('- Mã lỗi trong đặc tả gồm '+errors.join(', ')+'.');
    lines.push('','</details>');
  }
}
const file = 'docs/api-reference.md';
const markdown = lines.join('\n')+'\n';
if (process.argv.includes('--check')) {
  assert(readFileSync(file,'utf8').replaceAll('\r\n','\n') === markdown, 'Refresh '+file);
} else writeFileSync(file,markdown);
