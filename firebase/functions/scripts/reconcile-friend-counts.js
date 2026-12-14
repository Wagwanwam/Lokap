/**
 * Chạy từ firebase/functions sau khi bật quy tắc cập nhật đồng thời hai hồ sơ.
 * Kiểm tra trên máy cục bộ (thêm --apply để ghi):
 * FIRESTORE_EMULATOR_HOST=127.0.0.1:18080 node scripts/reconcile-friend-counts.js --project demo-lokap-social
 * Với dự án thật, bỏ biến emulator và chỉ định cả --live và --project. Dùng thông tin
 * xác thực mặc định của Firebase Admin. Chạy lại sau khi ghi để kiểm tra mismatches = 0.
 */
import { parseArgs } from 'node:util';
import { pathToFileURL } from 'node:url';
import { deleteApp, initializeApp } from 'firebase-admin/app';
import { FieldPath, getFirestore } from 'firebase-admin/firestore';

const USAGE = 'node scripts/reconcile-friend-counts.js --project PROJECT_ID [--live] [--dry-run | --apply]';

export function parseOptions(args, env) {
  const { values } = parseArgs({
    args,
    options: {
      project: { type: 'string', multiple: true },
      live: { type: 'boolean' },
      'dry-run': { type: 'boolean' },
      apply: { type: 'boolean' }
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
  return { projectId, target: host ? 'emulator' : 'live', apply: values.apply === true };
}

// Đọc lại cả bộ đếm và quan hệ trong từng lần thử của transaction. Phiên chấp nhận
// hoặc huỷ kết bạn cũng ghi vào chính hồ sơ này nên hai lần cập nhật không đè nhau.
function reconcileProfile(db, ref, apply) {
  return db.runTransaction(async tx => {
    const [profile] = await tx.getAll(ref, { fieldMask: ['friendCount'] });
    if (!profile.exists) return null;
    const links = await tx.get(db.collection('friendships')
      .where('users', 'array-contains', ref.id).select('users', 'status'));
    const friends = new Set();
    for (const link of links.docs) {
      const { users, status } = link.data();
      if (status !== 'accepted' || !Array.isArray(users) || users.length !== 2) continue;
      const peer = users.find(id => id !== ref.id);
      if (typeof peer === 'string' && peer) friends.add(peer);
    }
    // Giữ số thật, kể cả tài khoản cũ vượt 20. Không sửa hoặc xoá quan hệ.
    const mismatch = profile.get('friendCount') !== friends.size;
    if (mismatch && apply) tx.update(ref, { friendCount: friends.size });
    return { mismatch, overLimit: friends.size > 20 };
  });
}

export async function reconcileFriendCounts(db, { apply = false, pageSize = 200 } = {}) {
  const summary = { scanned: 0, mismatches: 0, updated: 0, overLimit: 0, skippedDeleted: 0 };
  const users = db.collection('users').orderBy(FieldPath.documentId()).select().limit(pageSize);
  let cursor;
  while (true) {
    const page = await (cursor ? users.startAfter(cursor) : users).get();
    for (const { ref } of page.docs) {
      const result = await reconcileProfile(db, ref, apply === true);
      // Chỉ ghi nhận sau khi transaction hoàn thành, tránh đếm lặp khi có tranh chấp.
      summary.scanned++;
      if (!result) {
        summary.skippedDeleted++;
        continue;
      }
      if (result.overLimit) summary.overLimit++;
      if (result.mismatch) {
        summary.mismatches++;
        if (apply === true) summary.updated++;
      }
    }
    if (page.docs.length < pageSize) return summary;
    cursor = page.docs.at(-1).ref.id;
  }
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
  const { projectId, target, apply } = options;
  console.log(JSON.stringify({ projectId, target, mode: apply ? 'apply' : 'dry-run' }));
  const app = initializeApp({ projectId });
  try {
    const summary = await reconcileFriendCounts(getFirestore(app), { apply });
    console.log(JSON.stringify(summary));
  } finally {
    await deleteApp(app);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch(() => {
    // Thông báo gốc của SDK có thể chứa tên tài liệu hoặc thông tin tài khoản.
    console.error('Chưa hoàn tất đối soát. Kiểm tra kết nối và quyền rồi chạy lại để tiếp tục.');
    process.exitCode = 1;
  });
}
