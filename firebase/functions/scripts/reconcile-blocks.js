/**
 * Sau khi cập nhật Rules, từ firebase/functions chạy xem trước trên emulator
 * FIRESTORE_EMULATOR_HOST=127.0.0.1:18080 node scripts/reconcile-blocks.js --project demo-lokap-social
 * Thêm --apply để ghi, rồi kiểm tra lại ở chế độ chỉ đọc. Cuối cùng đối soát
 * với scripts/reconcile-friend-counts.js cùng đích để sửa các bộ đếm lệch từ trước.
 * Dự án thật cần --live, --project và thông tin xác thực mặc định của Firebase Admin.
 */
import { pathToFileURL } from 'node:url';
import { deleteApp, initializeApp } from 'firebase-admin/app';
import { FieldPath, getFirestore } from 'firebase-admin/firestore';
import { parseOptions } from './reconcile-friend-counts.js';

function isBlock(doc, from, to) {
  return doc.exists && doc.get('blockerId') === from && doc.get('blockedId') === to;
}

function validUid(uid) {
  return typeof uid === 'string' && uid.length > 0 && !uid.includes('/') && uid !== '.' && uid !== '..';
}

function samePair(users, a, b) {
  return Array.isArray(users) && users.length === 2 && users.includes(a) && users.includes(b);
}

function reconcilePair(db, a, b, apply) {
  const key = a + '_' + b;
  const forward = db.collection('blocks').doc(key);
  const reverse = db.collection('blocks').doc(b + '_' + a);
  const exclusion = db.collection('feedExclusions').doc(key);
  const friendship = db.collection('friendships').doc(key);
  return db.runTransaction(async tx => {
    // Không dùng kết quả quét ban đầu để quyết định ghi. Nếu hai bên vừa bỏ
    // chặn, phải giữ nguyên cả quan hệ mới lẫn trạng thái hiển thị của họ.
    const [ab, ba, record, link] = await tx.getAll(forward, reverse, exclusion, friendship);
    if (!isBlock(ab, a, b) && !isBlock(ba, b, a)) return { gone: true };

    const users = record.get('users');
    const needsExclusion = !samePair(users, a, b) || users[0] !== a || Object.keys(record.data()).length !== 1;
    const status = link.get('status');
    const hasLink = link.exists && samePair(link.get('users'), a, b)
      && (status === 'accepted' || status === 'pending');
    // An toàn với UID chứa dấu gạch dưới nếu dữ liệu cũ bị trùng khóa cặp.
    if ((link.exists && !hasLink) ||
        (Array.isArray(users) && users.length === 2 && !samePair(users, a, b))) {
      return { invalid: true };
    }
    if (apply) {
      if (hasLink && status === 'accepted') {
        const profiles = await tx.getAll(db.collection('users').doc(a), db.collection('users').doc(b),
          { fieldMask: ['friendCount'] });
        for (const profile of profiles) {
          const count = profile.get('friendCount');
          if (Number.isSafeInteger(count) && count > 0) tx.update(profile.ref, { friendCount: count - 1 });
        }
      }
      if (hasLink) tx.delete(friendship);
      if (needsExclusion) tx.set(exclusion, { users: [a, b] });
    }
    return { needsExclusion, status };
  });
}

export async function reconcileBlocks(db, { apply = false, pageSize = 200 } = {}) {
  const summary = {
    scanned: 0, pairs: 0, mismatches: 0, exclusionsToFix: 0, accepted: 0, pending: 0,
    updated: 0, skippedUnblocked: 0, invalid: 0
  };
  const blocks = db.collection('blocks').orderBy(FieldPath.documentId())
    .select('blockerId', 'blockedId').limit(pageSize);
  // Hai chiều có thể cách nhau nhiều trang, vẫn chỉ xử lý và thống kê một lần.
  const seen = new Set();
  let cursor;
  while (true) {
    const page = await (cursor ? blocks.startAfter(cursor) : blocks).get();
    for (const block of page.docs) {
      summary.scanned++;
      const { blockerId: from, blockedId: to } = block.data();
      if (!validUid(from) || !validUid(to) || from === to || block.id !== from + '_' + to) {
        summary.invalid++;
        continue;
      }
      const [a, b] = [from, to].sort();
      const key = JSON.stringify([a, b]);
      if (seen.has(key)) continue;
      seen.add(key);
      const result = await reconcilePair(db, a, b, apply === true);
      // Chỉ đếm kết quả cuối khi Firestore phải chạy lại transaction.
      if (result.gone) { summary.skippedUnblocked++; continue; }
      if (result.invalid) { summary.invalid++; continue; }
      summary.pairs++;
      if (result.needsExclusion) summary.exclusionsToFix++;
      if (result.status === 'accepted') summary.accepted++;
      if (result.status === 'pending') summary.pending++;
      if (result.needsExclusion || result.status) {
        summary.mismatches++;
        if (apply === true) summary.updated++;
      }
    }
    if (page.docs.length < pageSize) return summary;
    cursor = page.docs.at(-1).id;
  }
}

async function main() {
  let options;
  try {
    options = parseOptions(process.argv.slice(2), process.env);
  } catch {
    console.error('node scripts/reconcile-blocks.js --project PROJECT_ID [--live] [--dry-run | --apply]');
    console.error('Dùng FIRESTORE_EMULATOR_HOST=127.0.0.1:PORT để chạy cục bộ. Dự án thật cần --live.');
    process.exitCode = 2;
    return;
  }
  const { projectId, target, apply } = options;
  console.log(JSON.stringify({ projectId, target, mode: apply ? 'apply' : 'dry-run' }));
  const app = initializeApp({ projectId });
  try {
    const summary = await reconcileBlocks(getFirestore(app), { apply });
    console.log(JSON.stringify(summary));
    if (summary.invalid) {
      console.error('Có dữ liệu cặp không hợp lệ cần kiểm tra riêng.');
      process.exitCode = 1;
    }
  } finally {
    await deleteApp(app);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch(() => {
    // Không in lỗi SDK vì có thể chứa mã hoặc đường dẫn của tài khoản.
    console.error('Đối soát chặn chưa hoàn tất. Kiểm tra kết nối và quyền rồi chạy lại.');
    process.exitCode = 1;
  });
}
