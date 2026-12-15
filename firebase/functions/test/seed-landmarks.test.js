import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import {
  PROVINCES, credentialProblem, entryErrors, failureMessage, landmarkDoc, landmarkIdFor, parseOptions, planSeed, searchKey, seedLandmarks,
  seedRef, validateSeed
} from '../scripts/seed-landmarks.js';

const seed = JSON.parse(readFileSync(new URL('../../seed/landmarks.json', import.meta.url), 'utf8'));
const catalogKt = readFileSync(
  new URL('../../../app/src/main/java/vn/nhom2/lokap/data/location/ProvinceCatalog.kt', import.meta.url), 'utf8');

test('danh sách seed hợp lệ, đủ 34 tỉnh', () => {
  validateSeed(seed);
  assert.ok(seed.length >= 100);
  assert.equal(new Set(seed.map(e => e.provinceCode)).size, 34);
});

test('bảng tỉnh của script khớp ProvinceCatalog.kt', () => {
  const fromKt = Object.fromEntries([...catalogKt.matchAll(/code = "([^"]+)", name = "([^"]+)"/g)].map(m => [m[1], m[2]]));
  assert.deepEqual(fromKt, PROVINCES);
});

test('id giống app và đúng mẫu rules', () => {
  // Cùng công thức với FirestoreLandmarkRepository.landmarkIdFor
  assert.equal(landmarkIdFor('abc'), 'vm_ba7816bf8f01cfea4141');
  for (const e of seed) assert.match(landmarkIdFor(seedRef(e.slug)), /^vm_[0-9a-f]{20}$/);
  assert.equal(new Set(seed.map(e => landmarkIdFor(seedRef(e.slug)))).size, seed.length);
});

test('searchKey bỏ dấu như Fs.searchKey', () => {
  assert.equal(searchKey(' Đồi chè Tân Cương '), 'doi che tan cuong');
  assert.equal(searchKey('Hồ Hoàn Kiếm'), 'ho hoan kiem');
});

test('document chỉ có trường validLandmark cho phép', () => {
  const allowed = ['name', 'searchName', 'address', 'description', 'provinceCode', 'provinceName', 'wardCode',
    'wardName', 'lat', 'lng', 'vietmapRef', 'createdBy', 'createdAt', 'status', 'reportCount'];
  const doc = landmarkDoc(seed[0], 'TS');
  assert.deepEqual(Object.keys(doc).sort(), [...allowed].sort());
  assert.equal(doc.status, 'active');
  assert.equal(doc.reportCount, 0);
  assert.equal(doc.provinceName, PROVINCES[seed[0].provinceCode]);
});

test('bắt dòng sai theo rules', () => {
  const ok = { slug: 'a-b', name: 'Tên', provinceCode: 'hue', lat: 16, lng: 107, address: '', description: null };
  assert.deepEqual(entryErrors(ok), []);
  assert.deepEqual(entryErrors({ ...ok, lat: 25 }), ['lat']);
  assert.deepEqual(entryErrors({ ...ok, provinceCode: 'ha-giang' }), ['provinceCode']);
  assert.deepEqual(entryErrors({ ...ok, name: 'x'.repeat(61) }), ['name']);
  assert.deepEqual(entryErrors({ ...ok, description: 'x'.repeat(151) }), ['description']);
  assert.throws(() => validateSeed([ok, { ...ok, slug: 'c' }]), /trùng nhau/);
});

test('bỏ qua địa danh đã có id hoặc cùng tên trong 150 m', () => {
  const [a, b, c] = seed;
  const existing = [
    { id: landmarkIdFor(seedRef(a.slug)), name: 'khác', lat: 0, lng: 0, status: 'hidden' },
    { id: 'vm_user', name: b.name.toUpperCase(), lat: b.lat + 0.0005, lng: b.lng, status: 'active' },
    { id: 'vm_hidden', name: c.name, lat: c.lat, lng: c.lng, status: 'hidden' }
  ];
  const { add, skip } = planSeed([a, b, c], existing);
  assert.deepEqual(skip.map(s => [s.slug, s.reason]), [[a.slug, 'đã có'], [b.slug, 'trùng vm_user']]);
  assert.deepEqual(add.map(x => x.entry.slug), [c.slug]);
});

test('chỉ ghi khi --apply, bằng create()', async () => {
  const created = [];
  const db = {
    collection: name => {
      assert.equal(name, 'landmarks');
      return { select: () => ({ get: async () => ({ docs: [] }) }), doc: id => ({ id }) };
    },
    batch: () => ({ create: (ref, data) => created.push([ref.id, data]), commit: async () => {} })
  };
  const dry = await seedLandmarks(db, seed.slice(0, 3));
  assert.equal(dry.toAdd, 3);
  assert.equal(dry.added, 0);
  assert.equal(created.length, 0);
  const done = await seedLandmarks(db, seed.slice(0, 3), { apply: true, createdAt: 'TS' });
  assert.equal(done.added, 3);
  assert.equal(created.length, 3);
  assert.equal(created[0][1].createdAt, 'TS');
});

test('tuỳ chọn: dự án thật phải có --live, emulator chỉ localhost', () => {
  assert.equal(parseOptions(['--project', 'demo-lokap'], { FIRESTORE_EMULATOR_HOST: '127.0.0.1:8080' }).target, 'emulator');
  assert.throws(() => parseOptions(['--project', 'lokap-1933c'], {}));
  assert.throws(() => parseOptions(['--project', 'demo-lokap', '--live'], {}));
  assert.throws(() => parseOptions(['--project', 'x', '--live'], { FIRESTORE_EMULATOR_HOST: '10.0.0.1:8080' }));
  const live = parseOptions(['--project', 'lokap-1933c', '--live', '--apply'], {});
  assert.deepEqual([live.target, live.apply], ['live', true]);
});

test('dự án thật: báo rõ khi thiếu hoặc sai đường dẫn file khoá', () => {
  assert.equal(credentialProblem('emulator', {}), null);
  assert.match(credentialProblem('live', {}), /Thiếu GOOGLE_APPLICATION_CREDENTIALS/);
  assert.match(credentialProblem('live', { GOOGLE_APPLICATION_CREDENTIALS: '/đường/dẫn/khoá.json' }, () => false),
    /Không thấy file khoá/);
  assert.equal(credentialProblem('live', { GOOGLE_APPLICATION_CREDENTIALS: '/k.json' }, () => true), null);
});

test('thông báo lỗi không chép nguyên lỗi SDK', () => {
  assert.match(failureMessage(new Error('7 PERMISSION_DENIED: sa@x.iam.gserviceaccount.com')), /không có quyền/);
  assert.doesNotMatch(failureMessage(new Error('7 PERMISSION_DENIED: sa@x.iam.gserviceaccount.com')), /@/);
  assert.match(failureMessage(new Error('Could not load the default credentials')), /Không đăng nhập được/);
  assert.equal(failureMessage(new Error('Trùng slug a')), 'Trùng slug a');
});

test('lần gửi lại báo ALREADY_EXISTS nhưng batch đầu đã ghi đủ thì coi là xong', async () => {
  const stored = new Map();
  const conflict = Object.assign(new Error('6 ALREADY_EXISTS'), { code: 6 });
  const db = {
    collection: () => ({ select: () => ({ get: async () => ({ docs: [] }) }), doc: id => ({ id }) }),
    batch: () => {
      const staged = [];
      return {
        create: (ref, data) => staged.push([ref.id, data]),
        // Ghi xong rồi mới báo lỗi, như khi SDK gửi lại
        commit: async () => { staged.forEach(([id, data]) => stored.set(id, data)); throw conflict; }
      };
    },
    getAll: async (...refs) => refs.map(r => ({
      exists: stored.has(r.id), get: key => stored.get(r.id)?.[key]
    }))
  };
  const done = await seedLandmarks(db, seed.slice(0, 2), { apply: true, createdAt: 'TS' });
  assert.equal(done.added, 2);
  stored.clear();
  db.batch = () => ({ create() {}, commit: async () => { throw conflict; } });
  await assert.rejects(seedLandmarks(db, seed.slice(0, 2), { apply: true, createdAt: 'TS' }), /ALREADY_EXISTS/);
});
