/**
 * Thêm danh mục địa danh có sẵn (firebase/seed/landmarks.json) vào collection `landmarks`.
 * Firebase Admin bỏ qua Security Rules và hạn mức 5 địa danh/ngày, nên script tự kiểm tra
 * dữ liệu theo đúng `validLandmark` trong firestore.rules trước khi ghi.
 *
 * Chạy từ firebase/functions. Mặc định chỉ in kế hoạch (dry-run), thêm --apply để ghi.
 *   Máy giả lập: FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 node scripts/seed-landmarks.js --project demo-lokap --apply
 *   Dự án thật:  GOOGLE_APPLICATION_CREDENTIALS=/đường/dẫn/khoá.json \
 *                node scripts/seed-landmarks.js --project lokap-1933c --live --apply
 * Chạy lại an toàn: địa danh đã có (cùng id, hoặc cùng tên trong bán kính 150 m) được bỏ qua,
 * không ghi đè địa danh nào.
 */
import { createHash } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { parseArgs } from 'node:util';
import { fileURLToPath, pathToFileURL } from 'node:url';

const USAGE = 'node scripts/seed-landmarks.js --project PROJECT_ID [--live] [--dry-run | --apply] [--file PATH]';
const DEFAULT_FILE = fileURLToPath(new URL('../../seed/landmarks.json', import.meta.url));

/** Người tạo của địa danh seed: không phải tài khoản thật, nên không ai "báo cáo địa danh của chính mình". */
export const SEED_CREATOR = 'lokap-seed';
export const DUPLICATE_RADIUS_M = 150;
const METERS_PER_DEGREE = 111_320;

/** Khớp ProvinceCatalog.kt (34 tỉnh, thành từ 01/07/2025); test kiểm tra hai bên không lệch. */
export const PROVINCES = {
  'ha-noi': 'Hà Nội', hue: 'Huế', 'hai-phong': 'Hải Phòng', 'da-nang': 'Đà Nẵng',
  'tp-ho-chi-minh': 'Thành phố Hồ Chí Minh', 'can-tho': 'Cần Thơ', 'lai-chau': 'Lai Châu',
  'dien-bien': 'Điện Biên', 'son-la': 'Sơn La', 'lang-son': 'Lạng Sơn', 'quang-ninh': 'Quảng Ninh',
  'thanh-hoa': 'Thanh Hóa', 'nghe-an': 'Nghệ An', 'ha-tinh': 'Hà Tĩnh', 'cao-bang': 'Cao Bằng',
  'tuyen-quang': 'Tuyên Quang', 'lao-cai': 'Lào Cai', 'thai-nguyen': 'Thái Nguyên', 'phu-tho': 'Phú Thọ',
  'bac-ninh': 'Bắc Ninh', 'hung-yen': 'Hưng Yên', 'ninh-binh': 'Ninh Bình', 'quang-tri': 'Quảng Trị',
  'quang-ngai': 'Quảng Ngãi', 'gia-lai': 'Gia Lai', 'khanh-hoa': 'Khánh Hòa', 'lam-dong': 'Lâm Đồng',
  'dak-lak': 'Đắk Lắk', 'dong-nai': 'Đồng Nai', 'tay-ninh': 'Tây Ninh', 'vinh-long': 'Vĩnh Long',
  'dong-thap': 'Đồng Tháp', 'ca-mau': 'Cà Mau', 'an-giang': 'An Giang'
};

export function parseOptions(args, env) {
  const { values } = parseArgs({
    args,
    options: {
      project: { type: 'string', multiple: true },
      live: { type: 'boolean' },
      'dry-run': { type: 'boolean' },
      apply: { type: 'boolean' },
      file: { type: 'string' }
    }
  });
  const projectId = values.project?.[0];
  if (values.project?.length !== 1 || !/^[a-z][a-z0-9-]{4,28}[a-z0-9]$/.test(projectId)) {
    throw new Error('Cần chỉ định đúng một mã dự án.');
  }
  if (values.apply && values['dry-run']) throw new Error('Chỉ chọn một chế độ chạy.');
  const host = env.FIRESTORE_EMULATOR_HOST;
  if (host !== undefined) {
    const port = /^(?:localhost|127\.0\.0\.1|\[::1\]):([1-9]\d{0,4})$/.exec(host)?.[1];
    if (values.live || !port || Number(port) > 65535) throw new Error('Máy giả lập không hợp lệ.');
  } else if (!values.live || projectId.startsWith('demo-')) {
    throw new Error('Thiếu FIRESTORE_EMULATOR_HOST hoặc --live.');
  }
  return {
    projectId,
    target: host ? 'emulator' : 'live',
    apply: values.apply === true,
    file: values.file ?? DEFAULT_FILE
  };
}

/** Như FirestoreLandmarkRepository.landmarkIdFor: "vm_" + 20 ký tự đầu SHA-256(vietmapRef). */
export function landmarkIdFor(vietmapRef) {
  return 'vm_' + createHash('sha256').update(vietmapRef, 'utf8').digest('hex').slice(0, 20);
}

/** Như Fs.searchKey: chữ thường, bỏ dấu, đ → d. */
export function searchKey(text) {
  return text.trim().toLowerCase().normalize('NFD').replace(/\p{Mn}+/gu, '').replace(/đ/g, 'd');
}

export function seedRef(slug) {
  return `lokap-seed:${slug}`;
}

export function distanceM(aLat, aLng, bLat, bLng) {
  const dLat = (aLat - bLat) * METERS_PER_DEGREE;
  const dLng = (aLng - bLng) * METERS_PER_DEGREE * Math.cos((bLat * Math.PI) / 180);
  return Math.sqrt(dLat * dLat + dLng * dLng);
}

/** Lỗi của một dòng dữ liệu theo validLandmark (firestore.rules); mảng rỗng = hợp lệ. */
export function entryErrors(entry) {
  const errors = [];
  const { slug, name, provinceCode, lat, lng, address, description } = entry ?? {};
  if (typeof slug !== 'string' || !/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(slug)) errors.push('slug');
  if (typeof name !== 'string' || name.trim() !== name || name.length < 2 || name.length > 60) errors.push('name');
  if (!Object.hasOwn(PROVINCES, provinceCode)) errors.push('provinceCode');
  if (typeof lat !== 'number' || !Number.isFinite(lat) || lat < 8 || lat > 24) errors.push('lat');
  if (typeof lng !== 'number' || !Number.isFinite(lng) || lng < 102 || lng > 118) errors.push('lng');
  if (typeof address !== 'string' || address.length > 200) errors.push('address');
  if (description != null && (typeof description !== 'string' || description.length > 150)) errors.push('description');
  return errors;
}

/** Kiểm tra cả danh sách: từng dòng hợp lệ, slug không trùng, không có hai địa danh cùng tên sát nhau. */
export function validateSeed(entries) {
  if (!Array.isArray(entries) || entries.length === 0) throw new Error('Danh sách địa danh rỗng.');
  const slugs = new Set();
  entries.forEach((entry, i) => {
    const errors = entryErrors(entry);
    if (errors.length) throw new Error(`Dòng ${i + 1} (${entry?.slug}) sai: ${errors.join(', ')}`);
    if (slugs.has(entry.slug)) throw new Error(`Trùng slug ${entry.slug}`);
    slugs.add(entry.slug);
  });
  for (let i = 0; i < entries.length; i++) {
    for (let j = i + 1; j < entries.length; j++) {
      const a = entries[i], b = entries[j];
      if (searchKey(a.name) === searchKey(b.name) && distanceM(a.lat, a.lng, b.lat, b.lng) <= DUPLICATE_RADIUS_M) {
        throw new Error(`${a.slug} và ${b.slug} trùng nhau`);
      }
    }
  }
  return entries;
}

/** Document sẽ ghi, đủ đúng các trường validLandmark cho phép. */
export function landmarkDoc(entry, createdAt) {
  return {
    name: entry.name,
    searchName: searchKey(entry.name).slice(0, 120),
    address: entry.address,
    description: entry.description ?? null,
    provinceCode: entry.provinceCode,
    provinceName: PROVINCES[entry.provinceCode],
    wardCode: null,
    wardName: null,
    lat: entry.lat,
    lng: entry.lng,
    vietmapRef: seedRef(entry.slug),
    createdBy: SEED_CREATOR,
    createdAt,
    status: 'active',
    reportCount: 0
  };
}

/**
 * Chia danh sách thành thêm mới / bỏ qua. [existing] là địa danh đang có trên Firestore:
 * { id, name, lat, lng, status }. Địa danh bị ẩn vẫn chặn id trùng nhưng không chặn tên.
 */
export function planSeed(entries, existing) {
  const ids = new Set(existing.map(e => e.id));
  const active = existing.filter(e => e.status === 'active' && typeof e.name === 'string');
  const add = [], skip = [];
  for (const entry of entries) {
    const id = landmarkIdFor(seedRef(entry.slug));
    if (ids.has(id)) {
      skip.push({ slug: entry.slug, id, reason: 'đã có' });
      continue;
    }
    const key = searchKey(entry.name);
    const twin = active.find(e => searchKey(e.name) === key && distanceM(e.lat, e.lng, entry.lat, entry.lng) <= DUPLICATE_RADIUS_M);
    if (twin) {
      skip.push({ slug: entry.slug, id, reason: `trùng ${twin.id}` });
      continue;
    }
    add.push({ id, entry });
  }
  return { add, skip };
}

/** [createdAt] = FieldValue.serverTimestamp() khi chạy thật (truyền vào để test rules dùng lại không cần Admin SDK). */
export async function seedLandmarks(db, entries, { apply = false, createdAt } = {}) {
  validateSeed(entries);
  const snap = await db.collection('landmarks').select('name', 'lat', 'lng', 'status').get();
  const existing = snap.docs.map(d => ({ id: d.id, ...d.data() }));
  const { add, skip } = planSeed(entries, existing);
  if (apply === true) {
    for (let i = 0; i < add.length; i += 400) {
      const chunk = add.slice(i, i + 400).map(({ id, entry }) => ({ ref: db.collection('landmarks').doc(id), entry }));
      const batch = db.batch();
      // create() thất bại nếu document đã tồn tại: không bao giờ ghi đè địa danh của người dùng
      for (const { ref, entry } of chunk) batch.create(ref, landmarkDoc(entry, createdAt));
      try {
        await batch.commit();
      } catch (e) {
        // SDK tự gửi lại khi mạng chập chờn: lần đầu đã ghi xong thì lần gửi lại báo ALREADY_EXISTS (mã 6).
        // Batch ghi trọn hoặc không ghi gì, nên đủ cả chunk = lần đầu đã thành công.
        if (e?.code !== 6) throw e;
        const snaps = await db.getAll(...chunk.map(c => c.ref));
        if (!snaps.every(snap => snap.exists && snap.get('createdBy') === SEED_CREATOR)) throw e;
      }
    }
  }
  return {
    total: entries.length,
    existing: existing.length,
    toAdd: add.length,
    added: apply === true ? add.length : 0,
    skipped: skip
  };
}

/** Lý do không chạy được lên dự án thật vì khoá service account; null = ổn (hoặc đang dùng emulator). */
export function credentialProblem(target, env, exists = existsSync) {
  if (target !== 'live') return null;
  const keyPath = env.GOOGLE_APPLICATION_CREDENTIALS?.trim();
  if (!keyPath) return 'Thiếu GOOGLE_APPLICATION_CREDENTIALS: đặt bằng đường dẫn tới file khoá service account (.json).';
  if (!exists(keyPath)) {
    return 'Không thấy file khoá ở GOOGLE_APPLICATION_CREDENTIALS. Thay đường dẫn mẫu bằng đường dẫn thật tới file .json.';
  }
  return null;
}

/** Thông báo lỗi an toàn để in: không chép nguyên lỗi SDK (có thể chứa email tài khoản dịch vụ). */
export function failureMessage(error) {
  const text = String(error?.message ?? '');
  if (/^(Dòng|Trùng|Danh sách)|trùng nhau$/.test(text)) return text;
  if (/PERMISSION_DENIED|permission/i.test(text) || error?.code === 7) {
    return 'Khoá không có quyền đọc/ghi Firestore của dự án này. Kiểm tra đúng file khoá của lokap-1933c.';
  }
  if (/credential|invalid_grant|private key|ENOENT|JSON/i.test(text)) {
    return 'Không đăng nhập được bằng file khoá này (sai file, hỏng, hoặc khoá đã bị xoá).';
  }
  return 'Chưa seed xong. Kiểm tra kết nối và quyền rồi chạy lại (địa danh đã thêm sẽ được bỏ qua).';
}

async function main() {
  let options;
  try {
    options = parseOptions(process.argv.slice(2), process.env);
  } catch {
    console.error(USAGE);
    console.error('Dùng FIRESTORE_EMULATOR_HOST=127.0.0.1:PORT để chạy cục bộ. Dự án thật cần --live.');
    process.exitCode = 2;
    return;
  }
  const { projectId, target, apply, file } = options;
  const problem = credentialProblem(target, process.env);
  if (problem) {
    console.error(problem);
    process.exitCode = 2;
    return;
  }
  const entries = JSON.parse(readFileSync(file, 'utf8'));
  console.log(JSON.stringify({ projectId, target, mode: apply ? 'apply' : 'dry-run', entries: entries.length }));
  // Nạp Admin SDK lúc chạy: test (kể cả test rules) chỉ dùng các hàm thuần ở trên
  const { deleteApp, initializeApp } = await import('firebase-admin/app');
  const { FieldValue, getFirestore } = await import('firebase-admin/firestore');
  const app = initializeApp({ projectId });
  try {
    const summary = await seedLandmarks(getFirestore(app), entries, { apply, createdAt: FieldValue.serverTimestamp() });
    console.log(JSON.stringify(summary, null, 1));
  } finally {
    await deleteApp(app);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch(e => {
    console.error(failureMessage(e));
    process.exitCode = 1;
  });
}
