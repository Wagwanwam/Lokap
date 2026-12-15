// Test Security Rules bằng 3 tài khoản: alice (tác giả), bob (bạn của alice), carol (người lạ).
// Chạy: cd firebase && npm install && npm test   (cần Java 21+ cho Firestore Emulator)
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, test } from 'node:test';
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment
} from '@firebase/rules-unit-testing';
import {
  Timestamp,
  arrayRemove,
  collection,
  collectionGroup,
  deleteDoc,
  deleteField,
  doc,
  getDoc,
  getDocs,
  increment,
  limit,
  orderBy,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
  writeBatch
} from 'firebase/firestore';
import { landmarkDoc, landmarkIdFor, seedRef } from '../functions/scripts/seed-landmarks.js';

const DAY = 24 * 60 * 60 * 1000;
const ago = (ms) => Timestamp.fromMillis(Date.now() - ms);
const later = (ms) => Timestamp.fromMillis(Date.now() + ms);

let env;

/** Đã xác nhận email (rules yêu cầu khi ghi). */
const as = (uid, verified = true) => env.authenticatedContext(uid, { email_verified: verified }).firestore();

const profile = (username, createdAt = ago(30 * DAY)) => ({
  username,
  displayName: username.toUpperCase(),
  searchName: username,
  avatarUrl: null,
  bio: '',
  friendCount: 0,
  createdAt
});

const post = (over = {}) => ({
  authorId: 'alice',
  author: { username: 'alice', displayName: 'ALICE', avatarUrl: null },
  imageUrl: 'https://res.cloudinary.com/demo/image/upload/lokap/posts/alice/x.jpg',
  imagePublicId: 'lokap/posts/alice/x',
  caption: null,
  audience: 'friends',
  viewerIds: ['alice', 'bob'],
  recipientId: null,
  locationLevel: 'province',
  provinceCode: 'da-nang',
  provinceName: 'Đà Nẵng',
  wardCode: null,
  wardName: null,
  placeId: null,
  placeName: null,
  landmarkId: null,
  displayLat: 16.0544,
  displayLng: 108.2022,
  delayDays: 0,
  publicVisibleAt: null,
  takenAt: ago(60_000),
  createdAt: ago(60_000),
  status: 'active',
  reactions: {},
  reportCount: 0,
  ...over
});

/** Ảnh Cloudinary của bài: public_id kết thúc bằng id bài (rules bắt khớp). */
const imageFor = (id, authorId = 'alice') => ({
  imageUrl: `https://res.cloudinary.com/demo/image/upload/v1763360000/lokap/posts/${authorId}/${id}.jpg`,
  imagePublicId: `lokap/posts/${authorId}/${id}`
});
/** Đổi ảnh mặc định của post() thành ảnh đúng của bài `id` (test nào tự đặt ảnh thì giữ nguyên). */
const bindImage = (id, data) =>
  data.imagePublicId === 'lokap/posts/alice/x' ? { ...data, ...imageFor(id, data.authorId) } : data;

/** Tạo địa danh kèm bộ đếm hạn mức (rules bắt buộc cùng lệnh ghi). */
const createLandmarkWithQuota = (db, uid, id, data, quota = {}) => {
  const batch = writeBatch(db);
  batch.set(doc(db, `landmarks/${id}`), { ...data, createdAt: serverTimestamp() });
  batch.set(doc(db, `users/${uid}/quota/landmarks`), {
    windowStart: serverTimestamp(), count: 1, lastLandmarkId: id, updatedAt: serverTimestamp(), ...quota
  });
  return batch.commit();
};

/** Báo cáo bài: phiếu + đếm (+ trạng thái, + thông báo ẩn cho tác giả alice). */
const reportPost = (db, uid, postId, count, status, notice) => {
  const batch = writeBatch(db);
  batch.set(doc(db, `posts/${postId}/reports/${uid}`), { reason: 'spam', createdAt: serverTimestamp() });
  batch.update(doc(db, `posts/${postId}`), status ? { reportCount: count, status } : { reportCount: count });
  if (notice) batch.set(doc(db, `users/alice/notifications/hidden_${postId}_${count}`), notice);
  return batch.commit();
};
const hiddenNotice = (type, sourceId, over = {}) => ({
  type, actorId: null, postId: type === 'POST_HIDDEN' ? sourceId : null, conversationId: null,
  sourceId, createdAt: serverTimestamp(), isRead: false, ...over
});

/** id địa danh như app: "vm_" + 20 ký tự hex đầu của SHA-256(vietmapRef). */
const lmId = (ref) => 'vm_' + createHash('sha256').update(ref, 'utf8').digest('hex').slice(0, 20);

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-lokap',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') }
  });
});

after(async () => env?.cleanup());

beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'users/alice'), { ...profile('alice'), friendCount: 1 });
    await setDoc(doc(db, 'users/bob'), { ...profile('bob'), friendCount: 1 });
    await setDoc(doc(db, 'users/carol'), profile('carol'));
    // Người lạ "đáng tin" để báo cáo: tài khoản 30 ngày, có 1 bạn (không phải bạn của alice)
    await setDoc(doc(db, 'users/erin'), { ...profile('erin'), friendCount: 1 });
    await setDoc(doc(db, 'users/newbie'), profile('newbie', ago(60_000)));
    await setDoc(doc(db, 'friendships/alice_bob'), {
      users: ['alice', 'bob'], requesterId: 'alice', addresseeId: 'bob', status: 'accepted', createdAt: ago(DAY)
    });
    await setDoc(doc(db, 'posts/friends'), post());
    await setDoc(doc(db, 'posts/friends/private/location'), { lat: 16.06781, lng: 108.22083, accuracyM: 12 });
    await setDoc(doc(db, 'posts/publicNow'), post({ audience: 'public', publicVisibleAt: ago(DAY) }));
    await setDoc(doc(db, 'posts/publicLater'), post({ audience: 'public', delayDays: 3, publicVisibleAt: later(2 * DAY) }));
    await setDoc(doc(db, 'posts/hidden'), post({ status: 'hidden', reportCount: 3 }));
    await setDoc(doc(db, 'posts/direct'), post({ audience: 'direct', recipientId: 'bob' }));
  });
});

const friendFeed = (db, uid) =>
  getDocs(query(collection(db, 'posts'), where('authorId', '==', 'alice'), where('viewerIds', 'array-contains', uid), where('status', '==', 'active'), orderBy('createdAt', 'desc')));

const discover = (db, before = Date.now() - 2 * 60_000) =>
  getDocs(query(
    collection(db, 'posts'), where('authorId', '==', 'alice'),
    where('audience', '==', 'public'),
    where('status', '==', 'active'),
    where('publicVisibleAt', '<=', Timestamp.fromMillis(before)),
    orderBy('publicVisibleAt', 'desc')
  ));

describe('Bài đã lưu (users/{uid}/saved)', () => {
  const saved = (extra = {}) => ({ createdAt: serverTimestamp(), ...extra });
  test('chủ tài khoản lưu, liệt kê theo thời gian và bỏ lưu bài', async () => {
    const ref = doc(as('bob'), 'users/bob/saved/publicNow');
    await assertSucceeds(setDoc(ref, saved()));
    await assertSucceeds(getDocs(query(collection(as('bob'), 'users/bob/saved'), orderBy('createdAt', 'desc'), limit(100))));
    await assertSucceeds(deleteDoc(ref));
  });
  test('người khác và khách không đọc, ghi hay xoá danh sách đã lưu', async () => {
    await setDoc(doc(as('bob'), 'users/bob/saved/publicNow'), saved());
    for (const db of [as('alice'), env.unauthenticatedContext().firestore()]) {
      await assertFails(getDoc(doc(db, 'users/bob/saved/publicNow')));
      await assertFails(getDocs(collection(db, 'users/bob/saved')));
      await assertFails(setDoc(doc(db, 'users/bob/saved/friends'), saved()));
      await assertFails(deleteDoc(doc(db, 'users/bob/saved/publicNow')));
    }
  });
  test('chỉ lưu bài đang có, đúng schema, giờ server, đã xác nhận email', async () => {
    await assertFails(setDoc(doc(as('bob'), 'users/bob/saved/khong-co-bai'), saved()));
    await assertFails(setDoc(doc(as('bob'), 'users/bob/saved/publicNow'), saved({ createdAt: ago(DAY) })));
    await assertFails(setDoc(doc(as('bob'), 'users/bob/saved/publicNow'), saved({ note: 'x' })));
    await assertFails(setDoc(doc(as('bob', false), 'users/bob/saved/publicNow'), saved()));
    await setDoc(doc(as('bob'), 'users/bob/saved/publicNow'), saved());
    await assertSucceeds(setDoc(doc(as('bob'), 'users/bob/saved/publicNow'), saved()));
    await assertFails(updateDoc(doc(as('bob'), 'users/bob/saved/publicNow'), { createdAt: ago(DAY) }));
  });
});

describe('Đăng ký nhận push theo tài khoản', () => {
  const registration = (extra = {}) => ({
    token: 'fcm-token-alice', platform: 'android', enabled: true, updatedAt: serverTimestamp(), ...extra
  });
  test('chủ tài khoản đã xác nhận email có thể tạo, làm mới, tắt và xoá thiết bị', async () => {
    const ref = doc(as('alice'), 'users/alice/devices/install-1');
    await assertSucceeds(setDoc(ref, registration()));
    await assertSucceeds(setDoc(ref, registration({ token: 'refreshed-token' })));
    await assertSucceeds(updateDoc(ref, { enabled: false, updatedAt: serverTimestamp() }));
    assert.equal((await assertSucceeds(getDoc(ref))).data().enabled, false);
    await assertSucceeds(getDocs(collection(as('alice'), 'users/alice/devices')));
    await assertSucceeds(deleteDoc(ref));
  });
  test('người khác và khách không thể đọc, ghi hoặc xoá token của tài khoản', async () => {
    await setDoc(doc(as('alice'), 'users/alice/devices/install-1'), registration());
    for (const db of [as('bob'), env.unauthenticatedContext().firestore()]) {
      const ref = doc(db, 'users/alice/devices/install-1');
      await assertFails(getDoc(ref));
      await assertFails(getDocs(collection(db, 'users/alice/devices')));
      await assertFails(setDoc(ref, registration({ token: 'hijacked-token' })));
      await assertFails(deleteDoc(ref));
    }
  });
  test('không cho đăng ký trước khi xác nhận email hoặc hoàn thành hồ sơ', async () => {
    await assertFails(setDoc(doc(as('alice', false), 'users/alice/devices/install-1'), registration()));
    await assertFails(setDoc(doc(as('no-profile'), 'users/no-profile/devices/install-1'), registration()));
  });
  test('giới hạn schema, kiểu dữ liệu và thời gian server của registration', async () => {
    const ref = doc(as('alice'), 'users/alice/devices/install-1');
    for (const extra of [
      { token: '' }, { token: 123 }, { token: 'x'.repeat(4097) },
      { platform: 'ios' }, { enabled: 'true' }, { updatedAt: ago(DAY) }, { admin: true }
    ]) await assertFails(setDoc(ref, registration(extra)));
    await assertFails(setDoc(ref, { token: 'token', platform: 'android', updatedAt: serverTimestamp() }));
    await assertFails(setDoc(doc(as('alice'), 'users/alice/devices/bad id'), registration()));
  });
  test('client không được đọc hay tạo checkpoint của server', async () => {
    const ref = doc(as('alice'), 'pushDeliveries/receipt');
    await assertFails(getDoc(ref));
    await assertFails(setDoc(ref, { status: 'complete' }));
    await assertFails(deleteDoc(ref));
  });
});

describe('Đọc bài theo luật hiển thị', () => {
  test('bạn thấy bài bạn bè, bài gửi riêng và cả bài public đang hẹn giờ', async () => {
    const snap = await assertSucceeds(friendFeed(as('bob'), 'bob'));
    const ids = snap.docs.map((d) => d.id).sort();
    assert.deepEqual(ids, ['direct', 'friends', 'publicLater', 'publicNow']);
  });

  test('người lạ không truy vấn được feed của người khác', async () => {
    await assertFails(friendFeed(as('carol'), 'bob'));
  });

  test('Khám phá chỉ có bài public đã tới giờ', async () => {
    const snap = await assertSucceeds(discover(as('carol')));
    assert.deepEqual(snap.docs.map((d) => d.id), ['publicNow']);
  });

  test('truy vấn Khám phá thiếu mốc giờ bị từ chối', async () => {
    const db = as('carol');
    await assertFails(getDocs(query(collection(db, 'posts'), where('audience', '==', 'public'), where('status', '==', 'active'))));
  });

  test('người lạ không mở được bài bạn bè / bài hẹn giờ, mở được bài public đã hiện', async () => {
    const db = as('carol');
    await assertFails(getDoc(doc(db, 'posts/friends')));
    await assertFails(getDoc(doc(db, 'posts/publicLater')));
    await assertFails(getDoc(doc(db, 'posts/direct')));
    await assertSucceeds(getDoc(doc(db, 'posts/publicNow')));
  });

  test('bài bị ẩn: chỉ tác giả còn thấy', async () => {
    await assertFails(getDoc(doc(as('bob'), 'posts/hidden')));
    await assertSucceeds(getDoc(doc(as('alice'), 'posts/hidden')));
  });

  test('toạ độ gốc chỉ tác giả đọc được', async () => {
    await assertSucceeds(getDoc(doc(as('alice'), 'posts/friends/private/location')));
    await assertFails(getDoc(doc(as('bob'), 'posts/friends/private/location')));
  });
});

describe('Tạo bài', () => {
  const create = (db, id, data, withLocation = true) => {
    const batch = writeBatch(db);
    batch.set(doc(db, `posts/${id}`), { ...bindImage(id, data), createdAt: serverTimestamp() });
    if (withLocation) batch.set(doc(db, `posts/${id}/private/location`), { lat: 16.07, lng: 108.22, accuracyM: 20 });
    return batch.commit();
  };

  test('bài bạn bè hợp lệ', async () => {
    await assertSucceeds(create(as('alice'), 'n1', post({ createdAt: null })));
  });

  test('email chưa xác nhận thì không đăng được', async () => {
    await assertFails(create(as('alice', false), 'n2', post({ createdAt: null })));
  });

  test('không đăng bài thay người khác', async () => {
    await assertFails(create(as('carol'), 'n3', post({ createdAt: null })));
  });

  test('hẹn giờ 7 ngày nhưng giờ hiện quá sớm bị từ chối', async () => {
    const data = post({ createdAt: null, audience: 'public', delayDays: 7, publicVisibleAt: later(DAY) });
    await assertFails(create(as('alice'), 'n4', data));
  });

  test('hẹn giờ 1 ngày đúng giờ server', async () => {
    const data = post({ createdAt: null, audience: 'public', delayDays: 1, publicVisibleAt: later(DAY) });
    await assertSucceeds(create(as('alice'), 'n5', data));
  });

  test('mức "Việt Nam" không được kèm toạ độ', async () => {
    const data = post({ createdAt: null, locationLevel: 'country', provinceCode: null, provinceName: null });
    await assertFails(create(as('alice'), 'n6', data, false));
  });

  test('gửi riêng chỉ cho bạn bè', async () => {
    await assertSucceeds(create(as('alice'), 'n7', post({ createdAt: null, audience: 'direct', recipientId: 'bob', viewerIds: ['alice', 'bob'] })));
    await assertFails(create(as('alice'), 'n8', post({ createdAt: null, audience: 'direct', recipientId: 'carol', viewerIds: ['alice', 'carol'] })));
  });

  // Voice kèm ảnh: cùng folder + public_id với ảnh nhưng ở video/upload, ≤ 30 giây, không sửa sau khi đăng.
  const audioFor = (id, authorId = 'alice', type = 'video') =>
    `https://res.cloudinary.com/demo/${type}/upload/v1765700000/lokap/posts/${authorId}/${id}.m4a`;

  test('bài kèm voice hợp lệ', async () => {
    await assertSucceeds(create(as('alice'), 'v1', post({ createdAt: null, audioUrl: audioFor('v1'), audioDurationMs: 12000 })));
    await assertSucceeds(create(as('alice'), 'v2', post({ createdAt: null, audioUrl: audioFor('v2'), audioDurationMs: 30000 })));
  });

  test('voice phải là file của chính bài, ở video/upload', async () => {
    await assertFails(create(as('alice'), 'v3', post({ createdAt: null, audioUrl: audioFor('v3', 'alice', 'image'), audioDurationMs: 5000 })));
    await assertFails(create(as('alice'), 'v4', post({ createdAt: null, audioUrl: audioFor('other'), audioDurationMs: 5000 })));
    await assertFails(create(as('alice'), 'v5', post({ createdAt: null, audioUrl: audioFor('v5', 'bob'), audioDurationMs: 5000 })));
    await assertFails(create(as('alice'), 'v6', post({ createdAt: null, audioUrl: 'https://evil.example/x.m4a', audioDurationMs: 5000 })));
  });

  test('độ dài voice 1..30000 ms và luôn đi cùng URL', async () => {
    await assertFails(create(as('alice'), 'v7', post({ createdAt: null, audioUrl: audioFor('v7'), audioDurationMs: 0 })));
    await assertFails(create(as('alice'), 'v8', post({ createdAt: null, audioUrl: audioFor('v8'), audioDurationMs: 30001 })));
    await assertFails(create(as('alice'), 'v9', post({ createdAt: null, audioUrl: audioFor('v9') })));
    await assertFails(create(as('alice'), 'v10', post({ createdAt: null, audioDurationMs: 5000 })));
    await assertFails(create(as('alice'), 'v11', post({ createdAt: null, audioUrl: audioFor('v11'), audioDurationMs: 1.5 })));
  });

  test('không thêm hay đổi voice sau khi đăng', async () => {
    await create(as('alice'), 'v12', post({ createdAt: null }));
    await assertFails(updateDoc(doc(as('alice'), 'posts/v12'), { audioUrl: audioFor('v12'), audioDurationMs: 5000 }));
    await create(as('alice'), 'v13', post({ createdAt: null, audioUrl: audioFor('v13'), audioDurationMs: 5000 }));
    await assertFails(updateDoc(doc(as('alice'), 'posts/v13'), { audioDurationMs: 6000 }));
    await assertSucceeds(updateDoc(doc(as('alice'), 'posts/v13'), { caption: 'vẫn sửa được chú thích' }));
  });
});

describe('Cảm xúc, rời danh sách xem, báo cáo', () => {
  test('người xem chỉ sửa được cảm xúc của chính mình', async () => {
    const db = as('bob');
    await assertSucceeds(updateDoc(doc(db, 'posts/friends'), { 'reactions.bob': '❤️' }));
    await assertSucceeds(updateDoc(doc(db, 'posts/friends'), { 'reactions.bob': deleteField() }));
    await assertFails(updateDoc(doc(db, 'posts/friends'), { 'reactions.alice': '❤️' }));
    await assertFails(updateDoc(doc(as('carol'), 'posts/friends'), { 'reactions.carol': '❤️' }));
  });

  test('người xem chỉ tự rút tên mình khỏi viewerIds', async () => {
    await assertFails(updateDoc(doc(as('bob'), 'posts/friends'), { viewerIds: ['bob'] }));
    await assertSucceeds(updateDoc(doc(as('bob'), 'posts/friends'), { viewerIds: arrayRemove('bob') }));
  });

  test('báo cáo tăng đúng 1 và kèm phiếu', async () => {
    await assertFails(reportPost(as('erin'), 'erin', 'publicNow', 2));
    await assertSucceeds(reportPost(as('erin'), 'erin', 'publicNow', 1));
    // Báo cáo lần 2 cùng người bị chặn
    await assertFails(reportPost(as('erin'), 'erin', 'publicNow', 2));
  });

  test('phiếu chỉ tính từ tài khoản từ 7 ngày và có ít nhất 1 bạn', async () => {
    await assertFails(reportPost(as('newbie'), 'newbie', 'publicNow', 1));
    await assertFails(reportPost(as('carol'), 'carol', 'publicNow', 1)); // 30 ngày nhưng chưa có bạn
    await env.withSecurityRulesDisabled((ctx) => updateDoc(doc(ctx.firestore(), 'users/erin'), { createdAt: ago(6 * DAY) }));
    await assertFails(reportPost(as('erin'), 'erin', 'publicNow', 1));
  });

  test('phiếu thứ 3 phải ẩn bài và báo tác giả, không lộ người báo cáo', async () => {
    await env.withSecurityRulesDisabled((ctx) => updateDoc(doc(ctx.firestore(), 'posts/publicNow'), { reportCount: 2 }));
    await assertFails(reportPost(as('erin'), 'erin', 'publicNow', 3));
    await assertFails(reportPost(as('erin'), 'erin', 'publicNow', 3, 'hidden'));
    await assertFails(reportPost(as('erin'), 'erin', 'publicNow', 3, 'hidden',
      hiddenNotice('POST_HIDDEN', 'publicNow', { actorId: 'erin' })));
    await assertSucceeds(reportPost(as('erin'), 'erin', 'publicNow', 3, 'hidden', hiddenNotice('POST_HIDDEN', 'publicNow')));
    const notice = await assertSucceeds(getDoc(doc(as('alice'), 'users/alice/notifications/hidden_publicNow_3')));
    assert.equal(notice.data().actorId, null);
  });
});

function changeFriendship(db, actor, peer, accept) {
  const pairId = [actor, peer].sort().join('_');
  const batch = writeBatch(db);
  const ref = doc(db, 'friendships', pairId);
  if (accept) batch.update(ref, { status: 'accepted', acceptedAt: serverTimestamp() });
  else batch.delete(ref);
  batch.set(doc(db, 'friendChanges', actor), { pairId, changedAt: serverTimestamp() });
  for (const id of [actor, peer]) batch.update(doc(db, 'users', id), { friendCount: increment(accept ? 1 : -1) });
  return batch;
}

function blockPair(db, me, other, friends = false) {
  const users = [me, other].sort();
  const batch = friends ? changeFriendship(db, me, other, false) : writeBatch(db);
  batch.set(doc(db, 'feedExclusions', users.join('_')), { users });
  batch.set(doc(db, 'blocks', me + '_' + other),
    { blockerId: me, blockedId: other, createdAt: serverTimestamp() });
  return batch.commit();
}

function unblockPair(db, me, other) {
  return writeBatch(db).delete(doc(db, 'blocks', me + '_' + other))
    .delete(doc(db, 'feedExclusions', [me, other].sort().join('_'))).commit();
}

describe('Bạn bè và chặn', () => {
  const request = (db, from, to) => setDoc(doc(db, `friendships/${[from, to].sort().join('_')}`), {
    users: [from, to].sort(), requesterId: from, addresseeId: to, status: 'pending', createdAt: serverTimestamp()
  });

  test('mời kết bạn rồi người được mời chấp nhận', async () => {
    await assertSucceeds(request(as('carol'), 'carol', 'bob'));
    await assertFails(updateDoc(doc(as('carol'), 'friendships/bob_carol'), { status: 'accepted', acceptedAt: serverTimestamp() }));
    const bob = as('bob');
    await assertFails(updateDoc(doc(bob, 'friendships/bob_carol'), { status: 'accepted', acceptedAt: serverTimestamp() }));
    await assertSucceeds(changeFriendship(bob, 'bob', 'carol', true).commit());
    assert.equal((await getDoc(doc(bob, 'users/bob'))).data().friendCount, 2);
    assert.equal((await getDoc(doc(bob, 'users/carol'))).data().friendCount, 1);
  });

  test('bị chặn thì không mời được', async () => {
    await assertSucceeds(blockPair(as('bob'), 'bob', 'carol'));
    await assertFails(request(as('carol'), 'carol', 'bob'));
  });

  test('chỉ người chặn đọc được danh sách chặn của mình', async () => {
    await assertSucceeds(blockPair(as('bob'), 'bob', 'carol'));
    await assertFails(getDoc(doc(as('carol'), 'blocks/bob_carol')));
    await assertSucceeds(getDocs(query(collection(as('bob'), 'blocks'), where('blockerId', '==', 'bob'))));
  });

  // Lỗi "Bạn không có quyền…" khi bấm ✓ ở thông báo cũ: lời mời đã bị thu hồi thì ghi chấp nhận bị từ chối.
  // App đọc lại lời mời trong transaction trước khi ghi (đọc document chưa có vẫn được) để báo đúng câu.
  test('lời mời đã thu hồi thì không chấp nhận được nhưng vẫn đọc lại được', async () => {
    await assertSucceeds(request(as('carol'), 'carol', 'bob'));
    await assertSucceeds(deleteDoc(doc(as('carol'), 'friendships/bob_carol')));
    await assertSucceeds(getDoc(doc(as('bob'), 'friendships/bob_carol')));
    const bob = as('bob');
    const accept = writeBatch(bob);
    accept.update(doc(bob, 'friendships/bob_carol'), { status: 'accepted', acceptedAt: serverTimestamp() });
    accept.set(doc(bob, 'users/carol/notifications/acceptOld'), {
      type: 'FRIEND_ACCEPTED', actorId: 'bob', sourceId: 'bob_carol', postId: null, conversationId: null,
      createdAt: serverTimestamp(), isRead: false
    });
    await assertFails(accept.commit());
  });

  test('người ngoài không xoá được quan hệ của người khác', async () => {
    await assertFails(deleteDoc(doc(as('carol'), 'friendships/alice_bob')));
    const bob = as('bob');
    await assertFails(deleteDoc(doc(bob, 'friendships/alice_bob')));
    await assertSucceeds(changeFriendship(bob, 'bob', 'alice', false).commit());
    assert.equal((await getDoc(doc(bob, 'users/alice'))).data().friendCount, 0);
    assert.equal((await getDoc(doc(bob, 'users/bob'))).data().friendCount, 0);
  });
});

describe('Hồ sơ và username', () => {
  const createProfile = (db, uid, username, privateFields = { birthYear: 2000 }) => {
    const batch = writeBatch(db);
    batch.set(doc(db, `usernames/${username}`), { uid });
    batch.set(doc(db, `users/${uid}`), { ...profile(username), createdAt: serverTimestamp() });
    if (privateFields) batch.set(doc(db, `users/${uid}/private/profile`), privateFields);
    return batch.commit();
  };

  test('không tách riêng năm sinh khỏi hồ sơ mới, kể cả xóa sau khi đã tạo', async () => {
    const d = as('dave');
    await assertFails(createProfile(d, 'dave', 'dave', null));
    await assertFails(createProfile(d, 'dave', 'dave', { notifyMessages: false }));
    await assertFails(setDoc(doc(d, 'users/dave/private/profile'), { defaultLocationLevel: 'COUNTRY' }));
    await assertFails(setDoc(doc(d, 'users/dave/private/profile'), { birthYear: 2000 }));
    const year = new Date(Date.now() + 7 * 3600000).getUTCFullYear() - 13;
    await assertFails(createProfile(d, 'dave', 'dave', { birthYear: year }));
    await assertFails(createProfile(d, 'dave', 'dave', { birthYear: year + 1, turnedThirteen: true }));
    await assertSucceeds(createProfile(d, 'dave', 'dave', { birthYear: year, turnedThirteen: true }));
    await assertFails(deleteDoc(doc(d, 'users/dave/private/profile')));
    await assertFails(updateDoc(doc(d, 'users/dave/private/profile'), { turnedThirteen: false }));
    const remove = writeBatch(d);
    remove.delete(doc(d, 'users/dave/private/profile'));
    remove.delete(doc(d, 'users/dave'));
    remove.delete(doc(d, 'usernames/dave'));
    remove.set(doc(d, 'deletedAccounts/dave'), { deletedAt: serverTimestamp() });
    await assertSucceeds(remove.commit());
  });

  test('tài khoản cũ thiếu hẳn hồ sơ riêng lưu được mức vị trí và thông báo', async () => {
    const ref = doc(as('alice'), 'users/alice/private/profile');
    await assertFails(setDoc(doc(as('bob'), 'users/alice/private/profile'), { showOnline: false }));
    await assertFails(setDoc(ref, { notifyMessages: 'no' }));
    await assertSucceeds(setDoc(ref, { defaultLocationLevel: 'COUNTRY' }, { merge: true }));
    await assertSucceeds(setDoc(ref, { notifyMessages: false, showOnline: false }, { merge: true }));
    assert.deepEqual((await getDoc(ref)).data(), { defaultLocationLevel: 'COUNTRY', notifyMessages: false, showOnline: false });
  });

  test('tạo hồ sơ giữ username', async () => {
    await assertSucceeds(createProfile(as('dave'), 'dave', 'dave.nguyen'));
  });

  test('không lấy được username của người khác', async () => {
    await env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), 'usernames/taken'), { uid: 'carol' }));
    await assertFails(createProfile(as('dave'), 'dave', 'taken'));
  });

  test('thông tin riêng chỉ chủ đọc được, dưới 13 tuổi bị từ chối', async () => {
    const year = new Date().getFullYear();
    await assertSucceeds(setDoc(doc(as('alice'), 'users/alice/private/profile'), { birthYear: year - 20 }));
    await assertFails(setDoc(doc(as('alice'), 'users/alice/private/profile'), { birthYear: year - 5 }));
    await assertFails(getDoc(doc(as('bob'), 'users/alice/private/profile')));
  });
});


describe('Đúng các truy vấn app đang dùng', () => {
  test('đọc cặp bạn chưa tồn tại (transaction mời kết bạn), người ngoài thì không', async () => {
    await assertSucceeds(getDoc(doc(as('carol'), 'friendships/bob_carol')));
    await assertFails(getDoc(doc(as('alice'), 'friendships/bob_carol')));
  });

  test('danh sách bạn và danh sách chặn của mình', async () => {
    await assertSucceeds(getDocs(query(collection(as('bob'), 'friendships'), where('users', 'array-contains', 'bob'))));
    await assertFails(getDocs(query(collection(as('carol'), 'friendships'), where('users', 'array-contains', 'bob'))));
  });

  test('trang hồ sơ: bạn xem bài có tên mình, người lạ chỉ xem bài public đã hiện', async () => {
    const asBob = await assertSucceeds(getDocs(query(
      collection(as('bob'), 'posts'),
      where('authorId', '==', 'alice'),
      where('viewerIds', 'array-contains', 'bob'),
      where('status', '==', 'active'),
      orderBy('createdAt', 'desc')
    )));
    assert.equal(asBob.size, 4);
    const asCarol = await assertSucceeds(getDocs(query(
      collection(as('carol'), 'posts'),
      where('authorId', '==', 'alice'),
      where('audience', '==', 'public'),
      where('status', '==', 'active'),
      where('publicVisibleAt', '<=', Timestamp.fromMillis(Date.now() - 120_000)),
      orderBy('publicVisibleAt', 'desc')
    )));
    assert.deepEqual(asCarol.docs.map((d) => d.id), ['publicNow']);
    await assertFails(getDocs(query(collection(as('carol'), 'posts'), where('authorId', '==', 'alice'))));
  });

  test('tác giả đọc hết bài của mình (kể cả bài bị ẩn) để cập nhật viewerIds', async () => {
    const mine = await assertSucceeds(getDocs(query(collection(as('alice'), 'posts'), where('authorId', '==', 'alice'))));
    assert.equal(mine.size, 5);
    await assertFails(updateDoc(doc(as('alice'), 'posts/friends'), { viewerIds: ['alice', 'bob', 'carol'] }));
    await assertFails(updateDoc(doc(as('alice'), 'posts/direct'), { viewerIds: ['alice', 'carol'] }));
    await assertSucceeds(updateDoc(doc(as('alice'), 'posts/friends'), { viewerIds: ['alice'] }));
    await assertFails(updateDoc(doc(as('alice'), 'posts/friends'), { viewerIds: ['bob'] }));
  });

  test('hỏi bài không tồn tại trả về "không có" thay vì lỗi quyền', async () => {
    const snap = await assertSucceeds(getDoc(doc(as('carol'), 'posts/khong-co')));
    assert.equal(snap.exists(), false);
  });

  test('tìm người theo tiền tố username', async () => {
    const found = await assertSucceeds(getDocs(query(
      collection(as('carol'), 'users'), orderBy('username'), where('username', '>=', 'al'), where('username', '<=', 'al\uf8ff'), limit(20)
    )));
    assert.deepEqual(found.docs.map((d) => d.id), ['alice']);
  });
});

const chat = () => ({members:['alice','bob'],createdAt:serverTimestamp(),readAt:{}});
const msg = () => ({senderId:'alice',body:'hello',createdAt:serverTimestamp(),updatedAt:serverTimestamp()});
const comment = () => ({authorId:'bob',content:'hello',parentId:null,createdAt:serverTimestamp(),updatedAt:serverTimestamp(),votes:{}});
const notice = (type,actorId,sourceId,extra={}) => ({type,actorId,sourceId,postId:null,conversationId:null,createdAt:serverTimestamp(),isRead:false,...extra});
async function sendMessage(a) {const b=writeBatch(a);b.set(doc(a,'conversations/alice_bob/messages/m1'),msg());b.set(doc(a,'users/bob/notifications/message_m1'),notice('NEW_MESSAGE','alice','m1',{conversationId:'alice_bob'}));await b.commit();}
describe('Live social content',()=>{
 test('chat CRUD, outsider denial and read receipt ownership',async()=>{
  const a=as('alice'),b=as('bob');await assertSucceeds(setDoc(doc(a,'conversations/alice_bob'),chat()));await assertFails(getDoc(doc(as('carol'),'conversations/alice_bob')));await assertSucceeds(getDocs(query(collection(a,'conversations'),where('members','array-contains','alice'))));
  await assertFails(setDoc(doc(as('alice',false),'conversations/alice_bob/messages/no'),msg()));await assertSucceeds(sendMessage(a));await assertSucceeds(getDocs(query(collection(b,'conversations/alice_bob/messages'),orderBy('createdAt'))));
  await assertFails(updateDoc(doc(b,'conversations/alice_bob/messages/m1'),{body:'forged',updatedAt:serverTimestamp()}));await assertSucceeds(updateDoc(doc(a,'conversations/alice_bob/messages/m1'),{body:'edited',updatedAt:serverTimestamp()}));await assertFails(updateDoc(doc(b,'conversations/alice_bob'),{'readAt.alice':serverTimestamp()}));await assertSucceeds(updateDoc(doc(b,'conversations/alice_bob'),{'readAt.bob':serverTimestamp()}));await assertFails(deleteDoc(doc(b,'conversations/alice_bob/messages/m1')));await assertSucceeds(deleteDoc(doc(a,'conversations/alice_bob/messages/m1')));
 });
 test('tin nhắn trả lời ảnh chỉ lưu tham chiếu tới bài đang được phép đọc',async()=>{
  const a=as('alice'),b=as('bob');await setDoc(doc(a,'conversations/alice_bob'),chat());
  const reply=(over={})=>({...msg(),senderId:'bob',replyTo:{postId:'friends',authorId:'alice',...over}});
  await assertSucceeds(setDoc(doc(b,'conversations/alice_bob/messages/r1'),reply()));
  await assertSucceeds(setDoc(doc(b,'conversations/alice_bob/messages/r2'),reply({postId:'direct'})));
  // Không lưu lại ảnh, chú thích hay thời gian chụp, kể cả đúng dữ liệu gốc
  await assertFails(setDoc(doc(b,'conversations/alice_bob/messages/r10'),reply({caption:'alice nói điều chưa từng nói'})));
  await assertFails(setDoc(doc(b,'conversations/alice_bob/messages/r11'),reply({takenAt:ago(DAY)})));
  // Ảnh công khai của bạn bè (đã hiện hoặc đang hẹn giờ) cũng nhắn kèm được
  await assertSucceeds(setDoc(doc(b,'conversations/alice_bob/messages/r8'),reply({postId:'publicNow'})));
  await assertSucceeds(setDoc(doc(b,'conversations/alice_bob/messages/r9'),reply({postId:'publicLater'})));
  await assertFails(setDoc(doc(b,'conversations/alice_bob/messages/r3'),reply({imageUrl:'https://evil.example/x.jpg'})));
  await assertFails(setDoc(doc(b,'conversations/alice_bob/messages/r4'),reply({authorId:'carol'})));
  await assertFails(setDoc(doc(b,'conversations/alice_bob/messages/r5'),reply({postId:'hidden'})));
  await assertFails(setDoc(doc(b,'conversations/alice_bob/messages/r6'),reply({postId:'khong-co'})));
  await assertFails(setDoc(doc(b,'conversations/alice_bob/messages/r7'),reply({extra:true})));
  await assertFails(updateDoc(doc(b,'conversations/alice_bob/messages/r1'),{'replyTo.postId':'direct',updatedAt:serverTimestamp()}));
 });
 test('blocked and unfriended accounts cannot send or edit',async()=>{
  const a=as('alice');await setDoc(doc(a,'conversations/alice_bob'),chat());await sendMessage(a);await blockPair(as('bob'), 'bob', 'alice', true);await assertFails(setDoc(doc(a,'conversations/alice_bob/messages/m2'),msg()));await assertFails(updateDoc(doc(a,'conversations/alice_bob/messages/m1'),{body:'bad',updatedAt:serverTimestamp()}));await unblockPair(as('bob'), 'bob', 'alice');await assertFails(setDoc(doc(a,'conversations/alice_bob/messages/m2'),msg()));
 });
 test('comment CRUD, replies and votes check author and parent access',async()=>{
  const b=as('bob'),batch=writeBatch(b);batch.set(doc(b,'posts/friends/comments/c1'),comment());batch.set(doc(b,'users/alice/notifications/comment_c1'),notice('COMMENT','bob','c1',{postId:'friends'}));await assertSucceeds(batch.commit());await assertSucceeds(getDocs(query(collection(b,'posts/friends/comments'),orderBy('createdAt'))));await assertFails(getDocs(collection(as('carol'),'posts/friends/comments')));await assertFails(setDoc(doc(b,'posts/friends/comments/fake'),{...comment(),authorId:'alice'}));await assertFails(setDoc(doc(b,'posts/friends/comments/bad'),{...comment(),parentId:'missing'}));await assertSucceeds(setDoc(doc(b,'posts/friends/comments/reply'),{...comment(),parentId:'c1'}));await assertSucceeds(updateDoc(doc(b,'posts/friends/comments/c1'),{content:'edited',updatedAt:serverTimestamp()}));await assertFails(updateDoc(doc(as('alice'),'posts/friends/comments/c1'),{content:'forged',updatedAt:serverTimestamp()}));await assertSucceeds(updateDoc(doc(as('alice'),'posts/friends/comments/c1'),{'votes.alice':1}));await assertFails(updateDoc(doc(as('alice'),'posts/friends/comments/c1'),{'votes.bob':1}));await assertFails(updateDoc(doc(as('alice'),'posts/friends/comments/c1'),{'votes.alice':100}));await assertSucceeds(deleteDoc(doc(b,'posts/friends/comments/c1')));await assertSucceeds(deleteDoc(doc(b,'posts/friends/comments/reply')));
 });
 test('notifications reject forged sources, outsider reads and source replay',async()=>{
  const a=as('alice'),b=as('bob');await setDoc(doc(a,'conversations/alice_bob'),chat());await assertFails(setDoc(doc(a,'users/bob/notifications/message_fake'),notice('NEW_MESSAGE','alice','fake',{conversationId:'alice_bob'})));await sendMessage(a);const ref=doc(b,'users/bob/notifications/message_m1');await assertFails(getDoc(doc(a,'users/bob/notifications/message_m1')));await assertFails(updateDoc(ref,{actorId:'carol'}));await assertSucceeds(updateDoc(ref,{isRead:true}));await assertSucceeds(updateDoc(ref,{isRead:false}));await assertSucceeds(deleteDoc(ref));await assertFails(setDoc(doc(a,'users/bob/notifications/message_m1'),notice('NEW_MESSAGE','alice','m1',{conversationId:'alice_bob'})));
 });
 test('real friendship transitions create notices atomically',async()=>{
  const a=as('alice'),c=as('carol'),b=writeBatch(a);b.set(doc(a,'friendships/alice_carol'),{users:['alice','carol'],requesterId:'alice',addresseeId:'carol',status:'pending',createdAt:serverTimestamp()});b.set(doc(a,'users/carol/notifications/friendreq_alice_carol'),notice('FRIEND_REQUEST','alice','alice_carol'));await assertSucceeds(b.commit());const accepted=changeFriendship(c,'carol','alice',true);accepted.set(doc(c,'users/alice/notifications/accept1'),notice('FRIEND_ACCEPTED','carol','alice_carol'));await assertSucceeds(accepted.commit());
 });
 test('reaction notice requires a real change and respects blocks',async()=>{
  const b=as('bob'),batch=writeBatch(b);batch.update(doc(b,'posts/friends'),{'reactions.bob':'❤️'});batch.set(doc(b,'users/alice/notifications/reaction_friends_bob'),notice('REACTION','bob','bob',{postId:'friends'}));await assertSucceeds(batch.commit());await assertFails(setDoc(doc(b,'users/alice/notifications/fake'),notice('REACTION','bob','bob',{postId:'friends'})));await deleteDoc(doc(as('alice'),'users/alice/notifications/reaction_friends_bob'));await blockPair(as('alice'), 'alice', 'bob', true);const blocked=writeBatch(b);blocked.update(doc(b,'posts/friends'),{'reactions.bob':'🔥'});blocked.set(doc(b,'users/alice/notifications/reaction_friends_bob'),notice('REACTION','bob','bob',{postId:'friends'}));await assertFails(blocked.commit());
 });
});

describe('Đăng lại', () => {
  const repost = (uid, over = {}) => ({ uid, createdAt: serverTimestamp(), ...over });

  test('ai cũng đăng lại được ảnh public đã hiện của người khác, mỗi người 1 lần', async () => {
    await assertSucceeds(setDoc(doc(as('bob'), 'posts/publicNow/reposts/bob'), repost('bob')));
    await assertSucceeds(setDoc(doc(as('carol'), 'posts/publicNow/reposts/carol'), repost('carol')));
    // Đã có thì không ghi lại (createdAt mới = update, rules không cho)
    await assertFails(setDoc(doc(as('bob'), 'posts/publicNow/reposts/bob'), repost('bob')));
  });

  test('không đăng lại ảnh bạn bè, ảnh đang hẹn giờ, bài bị ẩn, bài của mình', async () => {
    const b = as('bob');
    await assertFails(setDoc(doc(b, 'posts/friends/reposts/bob'), repost('bob')));
    await assertFails(setDoc(doc(b, 'posts/direct/reposts/bob'), repost('bob')));
    await assertFails(setDoc(doc(b, 'posts/publicLater/reposts/bob'), repost('bob')));
    await assertFails(setDoc(doc(b, 'posts/hidden/reposts/bob'), repost('bob')));
    await assertFails(setDoc(doc(b, 'posts/khong-co/reposts/bob'), repost('bob')));
    await assertFails(setDoc(doc(as('alice'), 'posts/publicNow/reposts/alice'), repost('alice')));
  });

  test('không đăng lại thay người khác, sai dữ liệu, chưa xác nhận email, bị chặn', async () => {
    const b = as('bob');
    await assertFails(setDoc(doc(b, 'posts/publicNow/reposts/carol'), repost('carol')));
    await assertFails(setDoc(doc(b, 'posts/publicNow/reposts/bob'), repost('carol')));
    await assertFails(setDoc(doc(b, 'posts/publicNow/reposts/bob'), repost('bob', { extra: 1 })));
    await assertFails(setDoc(doc(b, 'posts/publicNow/reposts/bob'), repost('bob', { createdAt: ago(DAY) })));
    await assertFails(setDoc(doc(as('bob', false), 'posts/publicNow/reposts/bob'), repost('bob')));
    await blockPair(as('alice'), 'alice', 'carol');
    await assertFails(setDoc(doc(as('carol'), 'posts/publicNow/reposts/carol'), repost('carol')));
  });

  test('đếm lượt và truy vấn nhóm theo người đăng lại; chưa đăng nhập thì không', async () => {
    await setDoc(doc(as('bob'), 'posts/publicNow/reposts/bob'), repost('bob'));
    const counted = await assertSucceeds(getDocs(collection(as('carol'), 'posts/publicNow/reposts')));
    assert.equal(counted.size, 1);
    const feed = await assertSucceeds(getDocs(query(
      collectionGroup(as('alice'), 'reposts'), where('uid', 'in', ['bob', 'carol']), orderBy('createdAt', 'desc')
    )));
    assert.deepEqual(feed.docs.map((d) => d.ref.parent.parent.id), ['publicNow']);
    await assertSucceeds(getDocs(query(collectionGroup(as('carol'), 'reposts'), where('uid', '==', 'bob'), orderBy('createdAt', 'desc'))));
    await assertFails(getDocs(collection(env.unauthenticatedContext().firestore(), 'posts/publicNow/reposts')));
  });

  test('bỏ đăng lại: chính mình hoặc tác giả bài (khi xoá bài); người khác thì không', async () => {
    await setDoc(doc(as('bob'), 'posts/publicNow/reposts/bob'), repost('bob'));
    await setDoc(doc(as('carol'), 'posts/publicNow/reposts/carol'), repost('carol'));
    await assertFails(deleteDoc(doc(as('carol'), 'posts/publicNow/reposts/bob')));
    await assertSucceeds(deleteDoc(doc(as('bob'), 'posts/publicNow/reposts/bob')));
    await assertSucceeds(deleteDoc(doc(as('alice'), 'posts/publicNow/reposts/carol')));
  });
});

test('new post notice uses one-time receipt; deletion cannot cause replay, blocks are retained',async()=>{
 const a=as('alice'),b=as('bob');const batch=writeBatch(a);batch.set(doc(a,'posts/friends/notificationReceipts/bob'),{createdAt:serverTimestamp()});batch.set(doc(a,'users/bob/notifications/post_friends'),notice('NEW_POST','alice','friends',{postId:'friends'}));await assertSucceeds(batch.commit());await assertFails(deleteDoc(doc(a,'posts/friends/notificationReceipts/bob')));await deleteDoc(doc(b,'users/bob/notifications/post_friends'));await assertFails(setDoc(doc(a,'users/bob/notifications/post_friends'),notice('NEW_POST','alice','friends',{postId:'friends'})));
 await blockPair(b, 'bob', 'alice', true);const blocked=writeBatch(a);blocked.set(doc(a,'posts/direct/notificationReceipts/bob'),{createdAt:serverTimestamp()});blocked.set(doc(a,'users/bob/notifications/post_direct'),notice('NEW_POST','alice','direct',{postId:'direct'}));await assertFails(blocked.commit());
});

// ------------------------------------------------------------------ địa danh

const landmark = (over = {}) => ({
  name: 'Cầu Rồng',
  searchName: 'cau rong',
  address: 'Nguyễn Văn Linh, Hải Châu, Đà Nẵng',
  description: null,
  provinceCode: 'da-nang',
  provinceName: 'Đà Nẵng',
  wardCode: null,
  wardName: null,
  lat: 16.0611,
  lng: 108.2275,
  vietmapRef: 'vm:cau-rong',
  createdBy: 'carol',
  createdAt: ago(DAY),
  status: 'active',
  reportCount: 0,
  ...over
});

/** Vị trí của bài khi gắn vào địa danh vm_caurong: điểm công khai của địa danh. */
const atLandmark = (id = 'vm_caurong') => ({
  landmarkId: id,
  locationLevel: 'place',
  provinceCode: 'da-nang',
  provinceName: 'Đà Nẵng',
  wardCode: null,
  wardName: null,
  placeId: null,
  placeName: 'Cầu Rồng',
  displayLat: 16.0611,
  displayLng: 108.2275
});

describe('Địa danh', () => {
  beforeEach(async () => {
    await env.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      await setDoc(doc(db, 'landmarks/vm_caurong'), landmark());
      await setDoc(doc(db, 'landmarks/vm_hidden'), landmark({ name: 'Rác', status: 'hidden', reportCount: 3 }));
      await setDoc(doc(db, 'posts/lmPublic'), post({
        authorId: 'carol', author: { username: 'carol', displayName: 'CAROL', avatarUrl: null }, viewerIds: ['carol'],
        audience: 'public', publicVisibleAt: ago(DAY), reactions: { alice: '❤️', bob: '🔥' }, ...atLandmark()
      }));
      await setDoc(doc(db, 'posts/lmLater'), post({
        authorId: 'carol', author: { username: 'carol', displayName: 'CAROL', avatarUrl: null }, viewerIds: ['carol'],
        audience: 'public', delayDays: 3, publicVisibleAt: later(2 * DAY), ...atLandmark()
      }));
    });
  });

  const createLandmark = (db, id, data, uid = 'alice') => createLandmarkWithQuota(db, uid, id, data);

  test('người đã xác nhận email thêm được địa danh của chính mình', async () => {
    await assertSucceeds(createLandmark(as('alice'), lmId('vm:cho-han'),
      landmark({ createdBy: 'alice', name: 'Chợ Hàn', vietmapRef: 'vm:cho-han' })));
  });

  test('thêm địa danh sai dữ liệu bị từ chối', async () => {
    await assertFails(createLandmark(as('alice', false), 'vm_a1', landmark({ createdBy: 'alice' })));
    await assertFails(createLandmark(as('alice'), 'vm_a2', landmark({ createdBy: 'bob' })));
    await assertFails(createLandmark(as('alice'), 'vm a3', landmark({ createdBy: 'alice' })));
    await assertFails(createLandmark(as('alice'), 'vm_a4', landmark({ createdBy: 'alice', lat: 35.68, lng: 139.76 })));
    await assertFails(createLandmark(as('alice'), 'vm_a5', landmark({ createdBy: 'alice', name: 'A' })));
    await assertFails(createLandmark(as('alice'), 'vm_a6', landmark({ createdBy: 'alice', status: 'hidden' })));
    await assertFails(createLandmark(as('alice'), 'vm_a7', landmark({ createdBy: 'alice', reportCount: 0, coverUrl: 'x' })));
  });

  test('không ghi đè, sửa hay xoá địa danh đã có', async () => {
    await assertFails(createLandmark(as('alice'), 'vm_caurong', landmark({ createdBy: 'alice' })));
    await assertFails(updateDoc(doc(as('carol'), 'landmarks/vm_caurong'), { name: 'Cầu Rồng mới' }));
    await assertFails(deleteDoc(doc(as('carol'), 'landmarks/vm_caurong')));
  });

  test('ai đăng nhập cũng xem được địa danh đang hoạt động; bị ẩn thì chỉ người tạo thấy', async () => {
    const list = await assertSucceeds(getDocs(query(collection(as('bob'), 'landmarks'), where('status', '==', 'active'))));
    assert.deepEqual(list.docs.map((d) => d.id), ['vm_caurong']);
    await assertFails(getDocs(collection(as('bob'), 'landmarks')));
    await assertFails(getDoc(doc(as('bob'), 'landmarks/vm_hidden')));
    await assertSucceeds(getDoc(doc(as('carol'), 'landmarks/vm_hidden')));
    const missing = await assertSucceeds(getDoc(doc(as('bob'), 'landmarks/vm_khong_co')));
    assert.equal(missing.exists(), false);
    await assertFails(getDoc(doc(env.unauthenticatedContext().firestore(), 'landmarks/vm_caurong')));
  });

  const reportLandmark = (db, uid, count, status, notice) => {
    const batch = writeBatch(db);
    batch.set(doc(db, `landmarks/vm_caurong/reports/${uid}`), { reason: 'Spam', createdAt: serverTimestamp() });
    batch.update(doc(db, 'landmarks/vm_caurong'), status ? { reportCount: count, status } : { reportCount: count });
    if (notice) batch.set(doc(db, `users/carol/notifications/lmhidden_vm_caurong_${count}`), notice);
    return batch.commit();
  };

  test('báo cáo địa danh: đúng +1 kèm phiếu, người tạo không tự báo cáo, phiếu thứ 3 phải ẩn', async () => {
    await assertFails(reportLandmark(as('carol'), 'carol', 1));
    await assertFails(reportLandmark(as('alice'), 'alice', 2));
    await assertSucceeds(reportLandmark(as('alice'), 'alice', 1));
    await assertFails(reportLandmark(as('alice'), 'alice', 2));
    await assertFails(reportLandmark(as('newbie'), 'newbie', 2));
    await env.withSecurityRulesDisabled((ctx) => updateDoc(doc(ctx.firestore(), 'landmarks/vm_caurong'), { reportCount: 2 }));
    await assertFails(reportLandmark(as('bob'), 'bob', 3));
    await assertFails(reportLandmark(as('bob'), 'bob', 3, 'hidden'));
    await assertSucceeds(reportLandmark(as('bob'), 'bob', 3, 'hidden', hiddenNotice('LANDMARK_HIDDEN', 'vm_caurong')));
  });

  const createPost = (db, id, data) => setDoc(doc(db, `posts/${id}`), { ...bindImage(id, data), createdAt: serverTimestamp() });
  const publicNow = (over = {}) => post({ createdAt: null, audience: 'public', publicVisibleAt: Timestamp.now(), ...over });

  test('đăng ảnh lên địa danh: bài public, đúng điểm và tỉnh của địa danh', async () => {
    await assertSucceeds(createPost(as('alice'), 'lm1', publicNow(atLandmark())));
    await assertFails(createPost(as('alice'), 'lm2', post({ createdAt: null, ...atLandmark() })));
    await assertFails(createPost(as('alice'), 'lm3', publicNow({ ...atLandmark(), displayLat: 16.0612 })));
    await assertFails(createPost(as('alice'), 'lm4', publicNow({ ...atLandmark(), provinceCode: 'hue' })));
    await assertFails(createPost(as('alice'), 'lm5', publicNow({ ...atLandmark(), locationLevel: 'province' })));
    await assertFails(createPost(as('alice'), 'lm6', publicNow(atLandmark('vm_khong_co'))));
    await assertFails(createPost(as('alice'), 'lm7', publicNow({ ...atLandmark('vm_hidden') })));
  });

  test('địa danh seed (Admin SDK) hiện trong danh mục, nhận ảnh gắn vào, ẩn được khi đủ báo cáo', async () => {
    const seed = JSON.parse(readFileSync(new URL('../seed/landmarks.json', import.meta.url), 'utf8'));
    const entry = seed.find((e) => e.slug === 'ho-hoan-kiem');
    const id = landmarkIdFor(seedRef(entry.slug));
    await env.withSecurityRulesDisabled((ctx) =>
      setDoc(doc(ctx.firestore(), `landmarks/${id}`), landmarkDoc(entry, ago(DAY))));
    const list = await assertSucceeds(getDocs(query(collection(as('bob'), 'landmarks'), where('status', '==', 'active'))));
    assert.ok(list.docs.some((d) => d.id === id));
    // Dấu mộc: bài public đúng điểm và tỉnh của địa danh seed
    await assertSucceeds(createPost(as('alice'), 'lmSeed', publicNow({
      ...atLandmark(id), provinceCode: entry.provinceCode, provinceName: 'Hà Nội', placeName: entry.name,
      displayLat: entry.lat, displayLng: entry.lng
    })));
    // Người dùng thêm đúng chỗ đó từ máy không ghi đè được
    await assertFails(createLandmark(as('alice'), id, landmark({ createdBy: 'alice', vietmapRef: seedRef(entry.slug) })));
    // Phiếu thứ 3 ẩn địa danh, thông báo gửi về người tạo "lokap-seed" (không có hồ sơ)
    await env.withSecurityRulesDisabled((ctx) => updateDoc(doc(ctx.firestore(), `landmarks/${id}`), { reportCount: 2 }));
    const bob = as('bob');
    const batch = writeBatch(bob);
    batch.set(doc(bob, `landmarks/${id}/reports/bob`), { reason: 'Spam', createdAt: serverTimestamp() });
    batch.update(doc(bob, `landmarks/${id}`), { reportCount: 3, status: 'hidden' });
    batch.set(doc(bob, `users/lokap-seed/notifications/lmhidden_${id}_3`), hiddenNotice('LANDMARK_HIDDEN', id));
    await assertSucceeds(batch.commit());
  });

  test('tác giả gắn bài public đã đăng vào địa danh và gỡ ra; người khác thì không', async () => {
    await assertFails(updateDoc(doc(as('bob'), 'posts/publicNow'), atLandmark()));
    await assertFails(updateDoc(doc(as('alice'), 'posts/friends'), atLandmark()));
    await assertFails(updateDoc(doc(as('alice'), 'posts/publicNow'), { ...atLandmark(), displayLat: 10.0 }));
    await assertFails(updateDoc(doc(as('alice'), 'posts/publicNow'), { ...atLandmark(), caption: 'đổi cùng lúc' }));
    await assertSucceeds(updateDoc(doc(as('alice'), 'posts/publicNow'), atLandmark()));
    await assertFails(updateDoc(doc(as('alice'), 'posts/publicNow'), { landmarkId: null, displayLat: 1 }));
    // Gỡ địa danh mà giữ toạ độ địa danh: không được (bài vẫn "ở" địa danh trên bản đồ)
    await assertFails(updateDoc(doc(as('alice'), 'posts/publicNow'), { landmarkId: null }));
    await assertFails(updateDoc(doc(as('alice'), 'posts/publicNow'), {
      landmarkId: null, locationLevel: 'province', placeId: null, placeName: null, wardCode: null, wardName: null
    }));
    await assertSucceeds(updateDoc(doc(as('alice'), 'posts/publicNow'), {
      landmarkId: null, locationLevel: 'province', placeId: null, placeName: null, wardCode: null, wardName: null,
      displayLat: 16.0544, displayLng: 108.2022
    }));
    // Bài ở tỉnh khác không gắn được vào địa danh Đà Nẵng (không "có thêm tỉnh" bằng cách gắn địa danh)
    await env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), 'posts/publicHue'),
      post({ audience: 'public', publicVisibleAt: ago(DAY), provinceCode: 'hue', provinceName: 'Huế' })));
    await assertFails(updateDoc(doc(as('alice'), 'posts/publicHue'), atLandmark()));
  });

  test('lưới ảnh địa danh: ai cũng truy vấn được bài public đã tới giờ, kèm cảm xúc để chọn ảnh bìa', async () => {
    const snap = await assertSucceeds(getDocs(query(
      collection(as('bob'), 'posts'),
      where('authorId', 'in', ['alice', 'carol']), where('landmarkId', '==', 'vm_caurong'),
      where('audience', '==', 'public'),
      where('status', '==', 'active'),
      where('publicVisibleAt', '<=', Timestamp.fromMillis(Date.now() - 120_000)),
      orderBy('publicVisibleAt', 'desc')
    )));
    assert.deepEqual(snap.docs.map((d) => d.id), ['lmPublic']);
    assert.equal(Object.keys(snap.docs[0].data().reactions).length, 2);
    await assertFails(getDocs(query(collection(as('bob'), 'posts'), where('landmarkId', '==', 'vm_caurong'))));
  });
});

// ---------- 100 test case bổ sung (đợt 3, 29/11/2026): 8 ca quyền xem chạy trên Firestore Emulator ----------
// Dòng "TC | Mã | Loại | Dữ liệu vào | Kết quả mong đợi" dùng để xuất bảng test case.
describe('Test case bổ sung · quyền xem', () => {
  // TC | QX3 | Sai | Người lạ mở bài gửi riêng cho bạn | Server từ chối
  test('QX3 người lạ không mở được bài gửi riêng', async () => {
    await assertFails(getDoc(doc(as('carol'), 'posts/direct')));
  });

  // TC | QX4 | Đúng | Người nhận mở bài gửi riêng | Đọc được
  test('QX4 người nhận mở được bài gửi riêng', async () => {
    await assertSucceeds(getDoc(doc(as('bob'), 'posts/direct')));
  });

  // TC | QX5 | Sai | Chưa đăng nhập, mở bài công khai | Server từ chối
  test('QX5 chưa đăng nhập thì không đọc được bài nào', async () => {
    await assertFails(getDoc(doc(env.unauthenticatedContext().firestore(), 'posts/publicNow')));
  });

  // TC | QX6 | Sai | Bạn bè xoá bài của tác giả | Server từ chối
  test('QX6 bạn bè không xoá được bài của người khác', async () => {
    await assertFails(deleteDoc(doc(as('bob'), 'posts/friends')));
  });

  // TC | QX7 | Sai | Bạn bè đọc toạ độ GPS gốc | Server từ chối
  test('QX7 bạn bè cũng không đọc được toạ độ gốc', async () => {
    await assertFails(getDoc(doc(as('bob'), 'posts/friends/private/location')));
  });

  // TC | QX8 | Sai | Người lạ đọc email, năm sinh của người khác | Server từ chối
  test('QX8 người lạ không đọc được thông tin riêng', async () => {
    await env.withSecurityRulesDisabled((ctx) =>
      setDoc(doc(ctx.firestore(), 'users/alice/private/profile'), { email: 'alice@lokap.vn', birthYear: 2000 }));
    await assertFails(getDoc(doc(as('carol'), 'users/alice/private/profile')));
  });

  // TC | QX9 | Biên | Tin nhắn 1000 ký tự / 1001 ký tự | 1000 gửi được, 1001 bị từ chối
  test('QX9 tin nhắn tối đa 1000 ký tự', async () => {
    const b = as('bob');
    await setDoc(doc(as('alice'), 'conversations/alice_bob'), chat());
    const body = (n) => ({ ...msg(), senderId: 'bob', body: 'a'.repeat(n) });
    await assertSucceeds(setDoc(doc(b, 'conversations/alice_bob/messages/dai1000'), body(1000)));
    await assertFails(setDoc(doc(b, 'conversations/alice_bob/messages/dai1001'), body(1001)));
  });

  // TC | QX10 | Sai | Người lạ mở cuộc trò chuyện khi chưa kết bạn | Server từ chối
  test('QX10 chưa kết bạn thì không tạo được cuộc trò chuyện', async () => {
    await assertFails(setDoc(doc(as('carol'), 'conversations/alice_carol'),
      { members: ['alice', 'carol'], createdAt: serverTimestamp(), readAt: {} }));
  });
});

describe('Hồi quy 14/12 · quyền riêng tư, kết bạn và đồng bộ', () => {
  test('19 bạn và 3 lời mời đồng thời chỉ thêm được 1 bạn, vẫn đăng được bài', async () => {
    const targets = ['t01', 't02', 't03'];
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore(), batch = writeBatch(db);
      for (let i = 1; i <= 18; i++) {
        const uid = 'u' + String(i).padStart(2, '0');
        batch.set(doc(db, 'users', uid), {...profile(uid), friendCount: 1});
        batch.set(doc(db, 'friendships', 'alice_' + uid), {
          users: ['alice', uid], requesterId: uid, addresseeId: 'alice', status: 'accepted', createdAt: ago(DAY)
        });
      }
      for (const uid of targets) batch.set(doc(db, 'users', uid), profile(uid));
      batch.update(doc(db, 'users/alice'), {friendCount: 19});
      await batch.commit();
    });
    const a = as('alice');
    for (const uid of targets) {
      await setDoc(doc(a, 'friendships', 'alice_' + uid), {
        users: ['alice', uid], requesterId: 'alice', addresseeId: uid, status: 'pending', createdAt: serverTimestamp()
      });
    }
    const attempts = await Promise.allSettled(targets.map(uid => changeFriendship(as(uid), uid, 'alice', true).commit()));
    assert.equal(attempts.filter(r => r.status === 'fulfilled').length, 1);
    for (const r of attempts) if (r.status === 'rejected') assert.equal(r.reason.code, 'permission-denied');
    const relationships = await getDocs(query(collection(a, 'friendships'), where('users', 'array-contains', 'alice')));
    const friends = relationships.docs.filter(d => d.data().status === 'accepted').map(d => d.data().users[1]);
    assert.equal(friends.length, 20);
    assert.equal((await getDoc(doc(a, 'users/alice'))).data().friendCount, 20);
    for (const audience of ['public', 'friends']) {
      await assertSucceeds(setDoc(doc(a, 'posts', 'full-' + audience), bindImage('full-' + audience, post({
        audience, viewerIds: ['alice', ...friends], createdAt: serverTimestamp(),
        publicVisibleAt: audience === 'public' ? ago(1000) : null
      }))));
    }
  });

  test('tài khoản cũ có 21 bạn vẫn đăng được, không nhận thêm và hủy bạn được', async () => {
    const oldFriends = Array.from({ length: 20 }, (_, i) => 'u' + String(i).padStart(2, '0'));
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore(), batch = writeBatch(db);
      batch.update(doc(db, 'users/alice'), {friendCount: 21});
      for (const uid of oldFriends) {
        batch.set(doc(db, 'users', uid), {...profile(uid), friendCount: 1});
        batch.set(doc(db, 'friendships', 'alice_' + uid), {
          users: ['alice', uid], requesterId: uid, addresseeId: 'alice',
          status: 'accepted', createdAt: ago(DAY), acceptedAt: ago(10000)
        });
      }
      batch.set(doc(db, 'friendships/alice_carol'), {
        users: ['alice', 'carol'], requesterId: 'carol', addresseeId: 'alice',
        status: 'pending', createdAt: ago(DAY)
      });
      await batch.commit();
    });
    const a = as('alice');
    const viewerIds = ['alice', 'bob', ...oldFriends];
    for (const audience of ['friends', 'public']) {
      await assertSucceeds(setDoc(doc(a, 'posts', 'older-' + audience), bindImage('older-' + audience, post({
        viewerIds, audience, createdAt: serverTimestamp(), publicVisibleAt: audience === 'public' ? ago(1000) : null
      }))));
    }
    await assertFails(changeFriendship(a, 'alice', 'carol', true).commit());
    await assertSucceeds(changeFriendship(a, 'alice', 'bob', false).commit());
    assert.equal((await getDoc(doc(a, 'users/alice'))).data().friendCount, 20);
    assert.equal((await getDoc(doc(a, 'users/bob'))).data().friendCount, 0);
    await assertFails(changeFriendship(a, 'alice', 'carol', true).commit());
  });

  test('không sửa riêng bộ đếm hay dùng thay đổi của cặp khác', async () => {
    const a = as('alice');
    await assertFails(updateDoc(doc(a, 'users/alice'), {friendCount: 0}));
    await assertFails(updateDoc(doc(a, 'users/bob'), {friendCount: 2}));
    const batch = changeFriendship(a, 'alice', 'bob', false);
    batch.update(doc(a, 'users/carol'), {friendCount: 1});
    await assertFails(batch.commit());
    await assertFails(getDoc(doc(as('carol'), 'friendChanges/alice')));
  });

  test('cho phép mốc đọc đã hiển thị, không lùi hoặc ghi mốc trong tương lai', async () => {
    const a = as('alice'), b = as('bob');
    await setDoc(doc(a, 'conversations/alice_bob'), chat());
    await sendMessage(a);
    const cursor = (await getDoc(doc(b, 'conversations/alice_bob/messages/m1'))).data().createdAt;
    const convo = doc(b, 'conversations/alice_bob');
    await assertSucceeds(updateDoc(convo, {'readAt.bob': cursor}));
    await assertFails(updateDoc(convo, {'readAt.bob': ago(DAY)}));
    await assertFails(updateDoc(convo, {'readAt.bob': later(DAY)}));
    await assertFails(updateDoc(convo, {'readAt.alice': cursor}));
  });

  test('thiết lập online thuộc hồ sơ riêng tư, kiểu boolean', async () => {
    const profile = doc(as('alice'), 'users/alice/private/profile');
    await assertSucceeds(setDoc(profile, {birthYear: 2000, showOnline: false}));
    await assertFails(updateDoc(profile, {showOnline: 'true'}));
    await assertFails(getDoc(doc(as('bob'), 'users/alice/private/profile')));
  });

  test('bài đang xoá không nhận tương tác mới và tác giả dọn được 20 biên nhận', async () => {
    const a = as('alice'), b = as('bob');
    const ref = doc(a, 'posts/publicNow');
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore(), batch = writeBatch(db);
      for (let i = 0; i < 20; i++) {
        batch.set(doc(db, 'posts/publicNow/notificationReceipts/demo' + i), {createdAt: ago(DAY)});
      }
      await batch.commit();
    });
    await assertFails(updateDoc(doc(b, 'posts/publicNow'), {status: 'deleting'}));
    await assertSucceeds(updateDoc(ref, {status: 'deleting'}));
    await assertFails(getDoc(doc(b, 'posts/publicNow')));
    await assertFails(setDoc(doc(b, 'posts/publicNow/comments/fresh'), comment()));
    await assertFails(setDoc(doc(b, 'posts/publicNow/reposts/bob'), {uid: 'bob', createdAt: serverTimestamp()}));
    await assertFails(setDoc(doc(a, 'posts/publicNow/comments/owner'), {...comment(), authorId: 'alice'}));
    await assertSucceeds(getDocs(collection(ref, 'comments')));
    const batch = writeBatch(a);
    for (const receipt of (await getDocs(collection(ref, 'notificationReceipts'))).docs) batch.delete(receipt.ref);
    batch.delete(doc(a, 'posts/publicNow/private/location'));
    batch.delete(ref);
    await assertSucceeds(batch.commit());
    await assertSucceeds(updateDoc(doc(a, 'posts/hidden'), {status: 'deleting'}));
  });
});

describe('Hồi quy 14/12 · chống giả danh tác giả và thông báo cho người lạ', () => {
  const carolPost = (id, over = {}) => post({
    authorId: 'carol', author: { username: 'carol', displayName: 'CAROL', avatarUrl: null },
    audience: 'public', viewerIds: ['carol'], publicVisibleAt: Timestamp.now(), createdAt: serverTimestamp(),
    ...imageFor(id, 'carol'), ...over
  });

  test('tạo bài: author phải khớp hồ sơ của chính người đăng', async () => {
    const db = as('carol');
    await assertSucceeds(setDoc(doc(db, 'posts/c1'), carolPost('c1')));
    await assertFails(setDoc(doc(db, 'posts/c2'), carolPost('c2', { author: { username: 'alice', displayName: 'ALICE', avatarUrl: null } })));
    await assertFails(setDoc(doc(db, 'posts/c3'), carolPost('c3', { author: { username: 'carol', displayName: 'Lokap Admin', avatarUrl: null } })));
    await assertFails(setDoc(doc(db, 'posts/c4'), carolPost('c4', { author: { username: 'carol', displayName: 'CAROL', avatarUrl: 'https://res.cloudinary.com/x/alice.jpg' } })));
  });

  test('sửa bài: chỉ đổi author sang đúng hồ sơ hiện tại', async () => {
    const db = as('carol');
    await assertSucceeds(setDoc(doc(db, 'posts/c5'), carolPost('c5')));
    await assertFails(updateDoc(doc(db, 'posts/c5'), { author: { username: 'lokap.admin', displayName: 'Lokap Admin', avatarUrl: null } }));
    // Đổi tên hồ sơ rồi cập nhật bản chụp trên bài cũ: hợp lệ
    await env.withSecurityRulesDisabled((ctx) => updateDoc(doc(ctx.firestore(), 'users/carol'), { displayName: 'Carol Mới' }));
    await assertSucceeds(updateDoc(doc(db, 'posts/c5'), { author: { username: 'carol', displayName: 'Carol Mới', avatarUrl: null } }));
    // Sửa caption mà giữ author cũ: vẫn được
    await assertSucceeds(updateDoc(doc(db, 'posts/c5'), { caption: 'xin chào' }));
  });

  test('người lạ tự thêm mình vào viewerIds vẫn KHÔNG gửi được thông báo bài mới', async () => {
    const c = as('carol');
    await assertSucceeds(setDoc(doc(c, 'posts/c6'), carolPost('c6', { audience: 'friends', publicVisibleAt: null, viewerIds: ['carol', 'alice'] })));
    const batch = writeBatch(c);
    batch.set(doc(c, 'posts/c6/notificationReceipts/alice'), { createdAt: serverTimestamp() });
    batch.set(doc(c, 'users/alice/notifications/post_c6'), {
      type: 'NEW_POST', actorId: 'carol', postId: 'c6', conversationId: null, sourceId: 'c6', createdAt: serverTimestamp(), isRead: false
    });
    await assertFails(batch.commit());
  });
});

describe('Album vùng · truy vấn ảnh công khai theo tỉnh / phường', () => {
  const region = (db, field, code) => getDocs(query(
    collection(db, 'posts'), where('authorId', '==', 'alice'), where(field, '==', code), where('audience', '==', 'public'), where('status', '==', 'active'),
    where('publicVisibleAt', '<=', Timestamp.fromMillis(Date.now() - 2 * 60_000)), orderBy('publicVisibleAt', 'desc')
  ));
  test('người lạ hỏi theo provinceCode chỉ nhận bài public đã tới giờ', async () => {
    const snap = await assertSucceeds(region(as('carol'), 'provinceCode', 'da-nang'));
    assert.deepEqual(snap.docs.map((d) => d.id), ['publicNow']);
    await assertSucceeds(region(as('carol'), 'wardCode', 'hai-chau'));
  });
  test('bỏ điều kiện publicVisibleAt thì bị từ chối (rules không lọc hộ)', async () => {
    await assertFails(getDocs(query(collection(as('carol'), 'posts'), where('provinceCode', '==', 'da-nang'), where('audience', '==', 'public'), where('status', '==', 'active'))));
  });
});

describe('Hủy bạn, chặn hai chiều và gỡ chặn', () => {
  test('chặn phải đồng thời ẩn bảng tin, gỡ bạn và cập nhật cả hai bộ đếm', async () => {
    const a = as('alice'), b = as('bob');
    await assertFails(blockPair(a, 'alice', 'bob'));
    await assertFails(setDoc(doc(a, 'blocks/alice_carol'),
      {blockerId: 'alice', blockedId: 'carol', createdAt: serverTimestamp()}));
    await assertSucceeds(blockPair(a, 'alice', 'bob', true));
    assert.equal((await getDoc(doc(b, 'friendships/alice_bob'))).exists(), false);
    for (const user of ['alice', 'bob']) {
      assert.equal((await getDoc(doc(a, 'users', user))).data().friendCount, 0);
    }
    await assertFails(getDoc(doc(b, 'posts/publicNow')));
    await assertFails(getDoc(doc(b, 'posts/friends')));
    await assertFails(getDoc(doc(b, 'posts/direct')));
    await assertFails(updateDoc(doc(b, 'posts/publicNow'), {'reactions.bob': '❤️'}));
    await assertSucceeds(getDoc(doc(as('carol'), 'posts/publicNow')));
  });

  test('danh sách chặn vẫn riêng tư, chỉ hai bên đọc cặp ẩn không có hướng và thời gian', async () => {
    const a = as('alice'), b = as('bob'), c = as('carol');
    await assertSucceeds(blockPair(b, 'bob', 'alice', true));
    await assertFails(getDoc(doc(a, 'blocks/bob_alice')));
    for (const [uid, db] of [['alice', a], ['bob', b]]) {
      const pairs = await getDocs(query(collection(db, 'feedExclusions'), where('users', 'array-contains', uid)));
      assert.deepEqual(pairs.docs.map(x => x.data()), [{users: ['alice', 'bob']}]);
    }
    await assertFails(getDoc(doc(c, 'feedExclusions/alice_bob')));
    await assertFails(getDocs(collection(a, 'feedExclusions')));
    await assertFails(setDoc(doc(a, 'feedExclusions/alice_carol'), {users: ['alice', 'carol']}));
    await assertFails(deleteDoc(doc(a, 'feedExclusions/alice_bob')));
    await assertFails(deleteDoc(doc(b, 'blocks/bob_alice')));
  });

  test('chặn qua lại vẫn giữ cặp ẩn cho đến khi cả hai gỡ, không tự kết bạn lại', async () => {
    const a = as('alice'), b = as('bob');
    await setDoc(doc(a, 'conversations/alice_bob'), chat());
    await blockPair(a, 'alice', 'bob', true);
    await blockPair(b, 'bob', 'alice');
    await assertFails(unblockPair(a, 'alice', 'bob'));
    await assertSucceeds(deleteDoc(doc(a, 'blocks/alice_bob')));
    await assertFails(getDoc(doc(b, 'posts/publicNow')));
    for (const [uid, db] of [['alice', a], ['bob', b]]) {
      await assertFails(setDoc(doc(db, 'conversations/alice_bob/messages', uid), {...msg(), senderId: uid}));
    }
    await assertSucceeds(unblockPair(b, 'bob', 'alice'));
    await assertSucceeds(getDoc(doc(b, 'posts/publicNow')));
    await assertFails(getDoc(doc(b, 'posts/friends')));
    await assertFails(setDoc(doc(a, 'conversations/alice_bob/messages/post_unblock'), msg()));
    assert.equal((await getDoc(doc(b, 'friendships/alice_bob'))).exists(), false);
  });

  test('hủy bạn ngăn mở ảnh riêng, ảnh bạn bè và ảnh hẹn giờ ngay cả khi chưa dọn viewerIds', async () => {
    const a = as('alice'), b = as('bob');
    await changeFriendship(b, 'bob', 'alice', false).commit();
    for (const id of ['friends', 'direct', 'publicLater']) await assertFails(getDoc(doc(b, 'posts', id)));
    await assertSucceeds(getDoc(doc(b, 'posts/publicNow')));
    await assertSucceeds(updateDoc(doc(b, 'posts/direct'), {viewerIds: arrayRemove('bob')}));
    await assertFails(getDocs(collection(b, 'posts/friends/comments')));
    await assertFails(setDoc(doc(b, 'conversations/alice_bob'), chat()));
  });

  test('chặn khi đang chờ kết bạn phải xóa lời mời trong cùng lô', async () => {
    const b = as('bob'), c = as('carol');
    const pending = { users: ['bob', 'carol'], requesterId: 'bob', addresseeId: 'carol',
      status: 'pending', createdAt: serverTimestamp() };
    await setDoc(doc(b, 'friendships/bob_carol'), pending);
    await assertFails(blockPair(c, 'carol', 'bob'));
    const batch = writeBatch(c);
    batch.delete(doc(c, 'friendships/bob_carol'));
    batch.set(doc(c, 'feedExclusions/bob_carol'), {users: ['bob', 'carol']});
    batch.set(doc(c, 'blocks/carol_bob'), {blockerId: 'carol', blockedId: 'bob', createdAt: serverTimestamp()});
    await assertSucceeds(batch.commit());
    await assertFails(setDoc(doc(b, 'friendships/bob_carol'), pending));
  });
});

describe('Hồi quy 14/12 đợt 2 · spam thông báo, giữ tên, ảnh lạ, xoá tạo lại hồ sơ', () => {
  const pendingAliceCarol = () => ({
    users: ['alice', 'carol'], requesterId: 'alice', addresseeId: 'carol', status: 'pending', createdAt: serverTimestamp()
  });
  const requestCarol = (noticeId) => {
    const a = as('alice');
    const batch = writeBatch(a);
    batch.set(doc(a, 'friendships/alice_carol'), pendingAliceCarol());
    if (noticeId) batch.set(doc(a, `users/carol/notifications/${noticeId}`), notice('FRIEND_REQUEST', 'alice', 'alice_carol'));
    return batch.commit();
  };
  const react = (emoji, noticeId) => {
    const b = as('bob');
    const batch = writeBatch(b);
    batch.update(doc(b, 'posts/friends'), { 'reactions.bob': emoji });
    if (noticeId) batch.set(doc(b, `users/alice/notifications/${noticeId}`), notice('REACTION', 'bob', 'bob', { postId: 'friends' }));
    return batch.commit();
  };

  test('mời rồi thu hồi liên tục chỉ tạo được 1 thông báo kết bạn', async () => {
    await assertFails(requestCarol('request-ngau-nhien'));
    await assertSucceeds(requestCarol('friendreq_alice_carol'));
    const ref = doc(as('carol'), 'users/carol/notifications/friendreq_alice_carol');
    await assertSucceeds(updateDoc(ref, { isRead: true }));
    const old = (await getDoc(ref)).data();
    const senderRef = doc(as('alice'), 'users/carol/notifications/friendreq_alice_carol');
    await assertFails(updateDoc(senderRef, { createdAt: serverTimestamp(), isRead: false }));
    await assertSucceeds(deleteDoc(doc(as('alice'), 'friendships/alice_carol')));
    await assertFails(updateDoc(senderRef, { createdAt: serverTimestamp(), isRead: false }));
    await assertSucceeds(requestCarol('friendreq_alice_carol'));
    const renewed = (await getDoc(ref)).data();
    assert.equal(renewed.isRead, false);
    assert.ok(renewed.createdAt.toMillis() > old.createdAt.toMillis());
    assert.ok(renewed.createdAt.isEqual((await getDoc(doc(as('carol'), 'friendships/alice_carol'))).data().createdAt));
    assert.equal((await getDocs(collection(as('carol'), 'users/carol/notifications'))).size, 1);
  });

  test('đổi cảm xúc liên tục chỉ tạo được 1 thông báo, chỉ nhận emoji của app', async () => {
    await assertFails(react('😍', 'reaction-ngau-nhien'));
    await assertSucceeds(react('😍', 'reaction_friends_bob'));
    await assertSucceeds(updateDoc(doc(as('bob'), 'posts/friends'), { 'reactions.bob': deleteField() }));
    await assertFails(react('🔥', 'reaction_friends_bob'));
    await assertSucceeds(react('🔥', null));
    await assertFails(updateDoc(doc(as('bob'), 'posts/friends'), { 'reactions.bob': 'SPAM' }));
    await assertFails(updateDoc(doc(as('bob'), 'posts/friends'), { 'reactions.bob': '🤡' }));
    // Người nhận xoá thông báo thì lần thả sau lại được báo
    await assertSucceeds(deleteDoc(doc(as('alice'), 'users/alice/notifications/reaction_friends_bob')));
    await assertSucceeds(react('😮', 'reaction_friends_bob'));
  });

  test('đổi username phải nhả tên cũ trong cùng lệnh ghi', async () => {
    await env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), 'usernames/carol'), { uid: 'carol' }));
    const c = as('carol');
    const hoard = writeBatch(c);
    hoard.set(doc(c, 'usernames/carol2'), { uid: 'carol' });
    hoard.update(doc(c, 'users/carol'), { username: 'carol2' });
    await assertFails(hoard.commit());
    const rename = writeBatch(c);
    rename.set(doc(c, 'usernames/carol2'), { uid: 'carol' });
    rename.delete(doc(c, 'usernames/carol'));
    rename.update(doc(c, 'users/carol'), { username: 'carol2' });
    await assertSucceeds(rename.commit());
  });

  test('ảnh đại diện chỉ là ảnh Cloudinary; ảnh cũ ngoài Cloudinary vẫn sửa được hồ sơ', async () => {
    const c = as('carol');
    await assertFails(updateDoc(doc(c, 'users/carol'), { avatarUrl: 'https://evil.example/pixel.gif' }));
    await assertFails(updateDoc(doc(c, 'users/carol'), { avatarUrl: 'http://res.cloudinary.com/demo/image/upload/a.jpg' }));
    await assertSucceeds(updateDoc(doc(c, 'users/carol'), {
      avatarUrl: 'https://res.cloudinary.com/demo/image/upload/v1/lokap/avatars/carol/avatar_1.jpg'
    }));
    await env.withSecurityRulesDisabled((ctx) => updateDoc(doc(ctx.firestore(), 'users/carol'), { avatarUrl: 'https://old.example/a.jpg' }));
    await assertSucceeds(updateDoc(doc(c, 'users/carol'), { bio: 'giữ ảnh cũ' }));
  });

  // LK-36 (kiểm thử 1.0.3): app đếm tiểu sử theo code point (emoji = 1 ký tự, tối đa 60);
  // rules size() đếm UTF-16 nên nhận tới 120 đơn vị để 60 emoji không bị từ chối.
  test('tiểu sử 60 emoji được nhận, quá 120 đơn vị UTF-16 bị từ chối', async () => {
    const c = as('carol');
    await assertSucceeds(updateDoc(doc(c, 'users/carol'), { bio: '😀'.repeat(31) }));
    await assertSucceeds(updateDoc(doc(c, 'users/carol'), { bio: '😀'.repeat(60) }));
    await assertFails(updateDoc(doc(c, 'users/carol'), { bio: '😀'.repeat(61) }));
    await assertFails(updateDoc(doc(c, 'users/carol'), { bio: 'a'.repeat(121) }));
  });

  test('không lấy URL ảnh của bài khác (kể cả ảnh riêng của bạn) đăng thành bài của mình', async () => {
    const c = as('carol');
    const carolPublic = (id, image) => ({
      ...post({
        authorId: 'carol', author: { username: 'carol', displayName: 'CAROL', avatarUrl: null },
        audience: 'public', viewerIds: ['carol'], publicVisibleAt: Timestamp.now(), createdAt: serverTimestamp()
      }),
      ...image
    });
    await assertFails(setDoc(doc(c, 'posts/g1'), carolPublic('g1', imageFor('friends', 'alice'))));
    await assertFails(setDoc(doc(c, 'posts/g2'), carolPublic('g2', {
      imageUrl: imageFor('friends', 'alice').imageUrl, imagePublicId: imageFor('g2', 'carol').imagePublicId
    })));
    await assertFails(setDoc(doc(c, 'posts/g3'), carolPublic('g3', {
      imageUrl: 'https://evil.example/lokap/posts/carol/g3.jpg', imagePublicId: 'lokap/posts/carol/g3'
    })));
    await assertSucceeds(setDoc(doc(c, 'posts/g4'), carolPublic('g4', imageFor('g4', 'carol'))));
    // Cloudinary chế độ thư mục động: public_id chỉ là id bài
    await assertSucceeds(setDoc(doc(c, 'posts/g5'), carolPublic('g5', {
      imageUrl: 'https://res.cloudinary.com/demo/image/upload/v17/g5.jpg', imagePublicId: 'g5'
    })));
  });

  test('xoá hồ sơ phải để lại bia mộ; không tạo lại hồ sơ để đưa số bạn về 0', async () => {
    const c = as('carol');
    await assertFails(deleteDoc(doc(c, 'users/carol')));
    const remove = writeBatch(c);
    remove.delete(doc(c, 'users/carol'));
    remove.set(doc(c, 'deletedAccounts/carol'), { deletedAt: serverTimestamp() });
    await assertSucceeds(remove.commit());
    await assertFails(getDoc(doc(c, 'deletedAccounts/carol')));
    await assertFails(setDoc(doc(as('alice'), 'deletedAccounts/alice'), { deletedAt: serverTimestamp() }));
    const recreate = writeBatch(c);
    recreate.set(doc(c, 'usernames/carol'), { uid: 'carol' });
    recreate.set(doc(c, 'users/carol'), { ...profile('carol'), createdAt: serverTimestamp() });
    await assertFails(recreate.commit());
  });

  test('liệt kê hồ sơ: phải xác nhận email và tối đa 30 hồ sơ mỗi lần', async () => {
    const byName = (db, n) => getDocs(query(collection(db, 'users'), orderBy('username'), limit(n)));
    await assertFails(byName(as('carol', false), 20));
    await assertFails(getDocs(query(collection(as('carol'), 'users'), orderBy('username'))));
    await assertFails(byName(as('carol'), 31));
    await assertSucceeds(byName(as('carol'), 30));
    await assertSucceeds(getDoc(doc(as('carol', false), 'users/alice')));
  });

  test('id địa danh phải là băm của mã VietMap: không tạo trùng một địa điểm dưới id khác', async () => {
    const a = as('alice');
    const choHan = landmark({ createdBy: 'alice', name: 'Chợ Hàn', vietmapRef: 'vm:cho-han', createdAt: serverTimestamp() });
    await assertFails(createLandmarkWithQuota(a, 'alice', 'vm_tu_dat_ten', choHan));
    await assertFails(createLandmarkWithQuota(a, 'alice', lmId('vm:cau-rong'), choHan));
    await assertSucceeds(createLandmarkWithQuota(a, 'alice', lmId('vm:cho-han'), choHan));
  });

  test('toạ độ gốc: phải xác nhận email và nằm trong phạm vi hợp lệ', async () => {
    const create = (db, id, location) => {
      const batch = writeBatch(db);
      batch.set(doc(db, `posts/${id}`), { ...bindImage(id, post()), createdAt: serverTimestamp() });
      batch.set(doc(db, `posts/${id}/private/location`), location);
      return batch.commit();
    };
    await assertFails(create(as('alice'), 'loc1', { lat: 200, lng: 108.2, accuracyM: 10 }));
    await assertFails(create(as('alice'), 'loc2', { lat: 16.1, lng: 108.2, accuracyM: -1 }));
    await assertSucceeds(create(as('alice'), 'loc3', { lat: 16.1, lng: 108.2, accuracyM: 10 }));
  });

  test('xoá tin nhắn xoá luôn thông báo của người nhận; không xoá thông báo khi tin còn', async () => {
    const a = as('alice');
    await setDoc(doc(a, 'conversations/alice_bob'), chat());
    await sendMessage(a);
    await assertFails(deleteDoc(doc(a, 'users/bob/notifications/message_m1')));
    const both = writeBatch(a);
    both.delete(doc(a, 'conversations/alice_bob/messages/m1'));
    both.delete(doc(a, 'users/bob/notifications/message_m1'));
    await assertSucceeds(both.commit());
    // Người nhận đã tự xoá thông báo trước đó: lệnh xoá kèm vẫn qua
    await sendMessage(a);
    await deleteDoc(doc(as('bob'), 'users/bob/notifications/message_m1'));
    const again = writeBatch(a);
    again.delete(doc(a, 'conversations/alice_bob/messages/m1'));
    again.delete(doc(a, 'users/bob/notifications/message_m1'));
    await assertSucceeds(again.commit());
    // Thông báo không phải tin nhắn thì người gửi không xoá được
    await assertSucceeds(react('😍', 'reaction_friends_bob').catch(() => null));
    await assertFails(deleteDoc(doc(as('bob'), 'users/alice/notifications/reaction_friends_bob')));
  });
});

describe('Hồi quy 14/12 đợt 3 · báo cáo, địa danh, tuổi, chú thích, xoá tài khoản', () => {
  test('người lạ có tên trong viewerIds và người bị chặn không báo cáo được', async () => {
    await env.withSecurityRulesDisabled((ctx) =>
      setDoc(doc(ctx.firestore(), 'posts/stranger'), post({ viewerIds: ['alice', 'erin'] })));
    await assertFails(reportPost(as('erin'), 'erin', 'stranger', 1));
    await assertFails(getDoc(doc(as('erin'), 'posts/stranger')));
    await assertFails(friendFeed(as('erin'), 'erin'));
    await blockPair(as('alice'), 'alice', 'erin');
    await assertFails(reportPost(as('erin'), 'erin', 'publicNow', 1));
  });

  test('không tự tạo thông báo "bài bị ẩn" khi bài không bị ẩn trong cùng lệnh ghi', async () => {
    await assertFails(setDoc(doc(as('erin'), 'users/alice/notifications/hidden_publicNow_1'),
      hiddenNotice('POST_HIDDEN', 'publicNow')));
    await assertFails(setDoc(doc(as('bob'), 'users/carol/notifications/lmhidden_x_1'),
      hiddenNotice('LANDMARK_HIDDEN', 'x')));
  });

  test('tối đa 5 địa danh trong 24 giờ; không tự xoá bộ đếm để đặt lại', async () => {
    const a = as('alice');
    const mk = (i) => landmark({ createdBy: 'alice', name: `Điểm ${i}`, vietmapRef: `vm:q${i}` });
    await assertSucceeds(createLandmarkWithQuota(a, 'alice', lmId('vm:q1'), mk(1)));
    // Thiếu bộ đếm đi kèm
    await assertFails(setDoc(doc(a, `landmarks/${lmId('vm:q2')}`), { ...mk(2), createdAt: serverTimestamp() }));
    const { windowStart } = (await getDoc(doc(a, 'users/alice/quota/landmarks'))).data();
    for (let i = 2; i <= 5; i++) {
      await assertSucceeds(createLandmarkWithQuota(a, 'alice', lmId(`vm:q${i}`), mk(i), { windowStart, count: i }));
    }
    await assertFails(createLandmarkWithQuota(a, 'alice', lmId('vm:q6'), mk(6), { windowStart, count: 6 }));
    // Đợt cũ chưa hết 24 giờ thì không mở đợt mới
    await assertFails(createLandmarkWithQuota(a, 'alice', lmId('vm:q6'), mk(6)));
    await assertFails(deleteDoc(doc(a, 'users/alice/quota/landmarks')));
    // Bộ đếm không tăng nếu không có địa danh mới của chính mình
    await assertFails(setDoc(doc(a, 'users/alice/quota/landmarks'),
      { windowStart, count: 5, lastLandmarkId: 'vm_caurong', updatedAt: serverTimestamp() }));
    await env.withSecurityRulesDisabled((ctx) =>
      updateDoc(doc(ctx.firestore(), 'users/alice/quota/landmarks'), { windowStart: ago(2 * DAY) }));
    await assertSucceeds(createLandmarkWithQuota(a, 'alice', lmId('vm:q6'), mk(6)));
    await assertFails(getDoc(doc(as('bob'), 'users/alice/quota/landmarks')));
  });

  test('năm sinh bắt buộc khi tạo hồ sơ riêng, không xoá về null; tài khoản cũ vẫn sửa cài đặt', async () => {
    const ref = doc(as('alice'), 'users/alice/private/profile');
    await assertFails(setDoc(ref, { email: 'a@lokap.vn' }));
    await assertFails(setDoc(ref, { email: 'a@lokap.vn', birthYear: null }));
    await assertFails(setDoc(ref, { email: 'a@lokap.vn', birthYear: new Date().getFullYear() - 12 }));
    await assertSucceeds(setDoc(ref, { email: 'a@lokap.vn', birthYear: 2000 }));
    await assertFails(updateDoc(ref, { birthYear: null }));
    await assertFails(updateDoc(ref, { birthYear: deleteField() }));
    await assertSucceeds(updateDoc(ref, { showOnline: true }));
    await env.withSecurityRulesDisabled((ctx) =>
      setDoc(doc(ctx.firestore(), 'users/bob/private/profile'), { email: 'b@lokap.vn', birthYear: null }));
    await assertSucceeds(updateDoc(doc(as('bob'), 'users/bob/private/profile'), { notifyMessages: false }));
  });

  test('chú thích tối đa 45 ký tự khi đăng và khi sửa', async () => {
    const mk = (id, caption) =>
      setDoc(doc(as('alice'), `posts/${id}`), { ...bindImage(id, post({ caption })), createdAt: serverTimestamp() });
    await assertSucceeds(mk('cap45', 'a'.repeat(45)));
    await assertSucceeds(mk('emoji43', 'a'.repeat(43) + '😀'));
    await assertFails(mk('emoji44', 'a'.repeat(44) + '😀'));
    await assertFails(mk('cap46', 'a'.repeat(46)));
    await assertFails(updateDoc(doc(as('alice'), 'posts/cap45'), { caption: 'b'.repeat(46) }));
    await assertSucceeds(updateDoc(doc(as('alice'), 'posts/cap45'), { caption: 'b'.repeat(45) }));
    // Bài cũ chú thích 60 ký tự: không đổi chú thích thì vẫn rút người xem / đổi tên tác giả được
    await env.withSecurityRulesDisabled((ctx) => updateDoc(doc(ctx.firestore(), 'posts/friends'), { caption: 'c'.repeat(60) }));
    await assertSucceeds(updateDoc(doc(as('alice'), 'posts/friends'), { viewerIds: ['alice'] }));
    await assertFails(updateDoc(doc(as('alice'), 'posts/friends'), { caption: 'd'.repeat(60) }));
  });

  test('xoá tài khoản: tìm và xoá được bình luận của chính mình qua truy vấn nhóm', async () => {
    const comment = (authorId) => ({
      authorId, content: 'hi', parentId: null, createdAt: ago(1000), updatedAt: ago(1000), votes: {}
    });
    await env.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), 'posts/friends/comments/c1'), comment('bob'));
      await setDoc(doc(ctx.firestore(), 'posts/publicNow/comments/c2'), comment('carol'));
    });
    const mine = await assertSucceeds(getDocs(query(collectionGroup(as('bob'), 'comments'), where('authorId', '==', 'bob'))));
    assert.deepEqual(mine.docs.map((d) => d.id), ['c1']);
    await assertFails(getDocs(query(collectionGroup(as('bob'), 'comments'), where('authorId', '==', 'carol'))));
    await assertSucceeds(deleteDoc(doc(as('bob'), 'posts/friends/comments/c1')));
  });
});

describe('Hồi quy xóa dữ liệu và đếm tin đến', () => {
  test('gỡ ảnh trong tin cũ sau khi hủy bạn, không sửa lời nhắn của người khác', async () => {
    const a = as('alice'), b = as('bob'), path = 'conversations/alice_bob/messages/old';
    await setDoc(doc(a, 'conversations/alice_bob'), chat());
    const legacy = { ...msg(), senderId: 'bob', replyTo: {
      postId: 'friends', authorId: 'alice', imageUrl: post().imageUrl, caption: null, takenAt: post().takenAt
    } };
    await assertFails(setDoc(doc(b, path), legacy));
    await env.withSecurityRulesDisabled(ctx => setDoc(doc(ctx.firestore(), path), legacy));
    await changeFriendship(a, 'alice', 'bob', false).commit();
    await assertFails(updateDoc(doc(as('carol'), path), { replyTo: deleteField() }));
    await assertFails(updateDoc(doc(a, path), { replyTo: deleteField(), body: 'khác' }));
    await assertSucceeds(updateDoc(doc(a, path), { replyTo: deleteField() }));
    const saved = (await getDoc(doc(b, path))).data();
    assert.equal(saved.body, 'hello');
    assert.equal(saved.replyTo, undefined);
  });

  test('chỉ xóa thông báo bài mới khi xóa bài gốc, đúng người đăng', async () => {
    const a = as('alice'), b = as('bob');
    const path = 'users/bob/notifications/post_friends';
    const receipt = doc(a, 'posts/friends/notificationReceipts/bob');
    const send = writeBatch(a);
    send.set(receipt, { createdAt: serverTimestamp() });
    send.set(doc(a, path), notice('NEW_POST','alice','friends',{ postId:'friends' }));
    await send.commit();
    await assertFails(deleteDoc(doc(a, path)));
    await assertFails(deleteDoc(doc(as('carol'), path)));
    const remove = writeBatch(a);
    remove.delete(receipt).delete(doc(a, path)).delete(doc(a, 'posts/friends/private/location')).delete(doc(a, 'posts/friends'));
    await assertSucceeds(remove.commit());
    assert.equal((await getDoc(doc(b, path))).exists(), false);
  });

  test('chỉ dọn thông báo do mình tạo sau khi xóa hồ sơ kèm bia mộ', async () => {
    const a = as('alice'), c = as('carol'), path = 'users/alice/notifications/comment_c';
    const own = query(collectionGroup(c, 'notifications'), where('actorId', '==', 'carol'), limit(20));
    const create = writeBatch(c);
    create.set(doc(c, 'posts/publicNow/comments/c'), { ...comment(), authorId:'carol' });
    create.set(doc(c, path), notice('COMMENT','carol','c',{ postId:'publicNow' }));
    await create.commit();
    await deleteDoc(doc(c, 'posts/publicNow/comments/c'));
    await assertFails(getDocs(own));
    await assertFails(deleteDoc(doc(c, path)));
    const del = writeBatch(c);
    del.delete(doc(c, 'users/carol')).set(doc(c, 'deletedAccounts/carol'), { deletedAt: serverTimestamp() });
    await del.commit();
    await assertFails(getDocs(query(collectionGroup(c, 'notifications'), where('actorId', '==', 'bob'))));
    const list = await assertSucceeds(getDocs(own));
    assert.equal(list.size, 1);
    await assertSucceeds(deleteDoc(list.docs[0].ref));
    assert.equal((await getDoc(doc(a, path))).exists(), false);
  });

  test('100 tin đi không che tin đến thứ 101 trong hộp thư', async () => {
    await env.withSecurityRulesDisabled(async ctx=>{
      const db = ctx.firestore(), seed = writeBatch(db);
      seed.set(doc(db,'conversations/alice_bob'),chat());
      for(let i=0;i<101;i++) seed.set(doc(db,'conversations/alice_bob/messages/m'+i),
        {...msg(),senderId:i===100?'bob':'alice',createdAt:ago((102-i)*1000)});
      await seed.commit();
    });
    const received=await getDocs(query(collection(as('alice'),'conversations/alice_bob/messages'),
      where('senderId','==','bob'),where('createdAt','>',ago(DAY)),orderBy('createdAt','desc'),limit(100)));
    assert.deepEqual(received.docs.map(d=>d.id),['m100']);
  });
});

describe('Quyền đọc danh sách sau chặn và kết bạn lại', () => {
  test('không chấp nhận truy vấn bỏ tác giả, không lộ dữ liệu khi viewerIds chưa dọn', async () => {
    const a = as('alice'), b = as('bob'), c = as('carol');
    const broad = (db, ...terms) => getDocs(query(collection(db,'posts'), where('status','==','active'), ...terms));
    const due = [where('audience','==','public'), where('publicVisibleAt','<=', ago(120000))];
    const grouped = (db) => broad(db, where('authorId','in',['alice','bob','carol','erin']), ...due);
    await assertSucceeds(grouped(c));
    await assertFails(broad(b, where('viewerIds','array-contains','bob')));
    await assertFails(broad(b, ...due));
    await assertSucceeds(friendFeed(b,'bob'));
    await assertSucceeds(blockPair(a,'alice','bob',true));
    await assertFails(friendFeed(b,'bob'));
    await assertFails(discover(b));
    await assertFails(grouped(b));
    await assertFails(broad(b, ...due));
    await assertFails(broad(b, where('viewerIds','array-contains','bob')));
    await assertSucceeds(discover(c));
  });
  test('kết bạn lại không cấp quyền cũ khi viewerIds chưa dọn', async () => {
    const b = as('bob');
    const acceptedAt = ago(100);
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await updateDoc(doc(db,'friendships/alice_bob'), {acceptedAt});
      await setDoc(doc(db,'posts/new'), post({createdAt:ago(10)}));
    });
    await assertFails(getDoc(doc(b,'posts/direct')));
    await assertFails(friendFeed(b,'bob'));
    const fresh = await assertSucceeds(getDocs(query(collection(b,'posts'),
      where('authorId','==','alice'),where('viewerIds','array-contains','bob'),where('status','==','active'),
      where('createdAt','>=',acceptedAt),orderBy('createdAt','desc'))));
    assert.deepEqual(fresh.docs.map(d => d.id), ['new']);
  });
});

test('đăng công khai ngay dùng hai mốc server bằng nhau, không bỏ qua hẹn giờ hay chặn', async () => {
  const a=as('alice'), c=as('carol');
  await assertFails(getDoc(doc(c,'posts/friends')));
  await assertSucceeds(setDoc(doc(a,'posts/instant'), bindImage('instant', post({
    audience: 'public', publicVisibleAt:serverTimestamp(), createdAt:serverTimestamp()
  }))));
  const now = await assertSucceeds(getDoc(doc(c,'posts/instant')));
  assert.ok(now.get('publicVisibleAt').isEqual(now.get('createdAt')));
  await assertFails(getDoc(doc(c,'posts/publicLater')));
  const fakeTime=later(300000);
  await assertFails(setDoc(doc(a,'posts/fakeTime'), bindImage('fakeTime', post({
    audience:'public', createdAt:fakeTime, publicVisibleAt:fakeTime
  }))));
  await assertSucceeds(blockPair(a,'alice','bob',true));
  await assertFails(getDoc(doc(as('bob'),'posts/instant')));
});

// Docx mục 24, ca A08 (P0): hủy bạn, chặn rồi kết bạn lại. Quyền ảnh riêng cũ không tự khôi phục,
// khi bị chặn không đọc được bài trong app. Các test dưới cố ý KHÔNG dọn viewerIds (app dọn sau,
// có thể hỏng khi mất mạng) để kiểm phần rules tự chặn được.
describe('Hồi quy A08 · hủy bạn, chặn, kết bạn lại', () => {
  const refriend = async () => {
    await setDoc(doc(as('bob'), 'friendships/alice_bob'), {
      users: ['alice', 'bob'], requesterId: 'bob', addresseeId: 'alice', status: 'pending', createdAt: serverTimestamp()
    });
    await changeFriendship(as('alice'), 'alice', 'bob', true).commit();
  };
  const oldPrivate = ['friends', 'direct', 'publicLater'];

  test('hủy bạn rồi kết bạn lại: bài riêng cũ chưa dọn viewerIds không mở lại', async () => {
    const b = as('bob');
    await changeFriendship(b, 'bob', 'alice', false).commit();
    await refriend();
    for (const id of oldPrivate) await assertFails(getDoc(doc(b, 'posts', id)));
    await assertSucceeds(getDoc(doc(b, 'posts/publicNow')));
  });

  test('bài gửi sau khi kết bạn lại thì bạn đọc được', async () => {
    await changeFriendship(as('bob'), 'bob', 'alice', false).commit();
    await refriend();
    await env.withSecurityRulesDisabled((ctx) =>
      setDoc(doc(ctx.firestore(), 'posts/afterRefriend'), post({ createdAt: later(60_000), takenAt: later(60_000) })));
    await assertSucceeds(getDoc(doc(as('bob'), 'posts/afterRefriend')));
  });

  test('đang bị chặn: không đọc, không thả cảm xúc, không bình luận bài nào của người chặn', async () => {
    const b = as('bob');
    await blockPair(as('alice'), 'alice', 'bob', true);
    for (const id of [...oldPrivate, 'publicNow']) await assertFails(getDoc(doc(b, 'posts', id)));
    await assertFails(updateDoc(doc(b, 'posts/publicNow'), { 'reactions.bob': '❤️' }));
    await assertFails(getDocs(collection(b, 'posts/publicNow/comments')));
  });

  test('chặn, gỡ chặn rồi kết bạn lại: bài riêng cũ vẫn đóng', async () => {
    const a = as('alice'), b = as('bob');
    await blockPair(a, 'alice', 'bob', true);
    await unblockPair(a, 'alice', 'bob');
    await refriend();
    for (const id of oldPrivate) await assertFails(getDoc(doc(b, 'posts', id)));
  });

  test('dọn viewerIds xong, bảng tin của bạn sau khi kết bạn lại chỉ còn bài mới', async () => {
    const a = as('alice'), b = as('bob');
    await changeFriendship(b, 'bob', 'alice', false).commit();
    // Như detachViewers của app: rút bob khỏi mọi bài đang có tên, kể cả bài public
    for (const id of [...oldPrivate, 'publicNow']) await updateDoc(doc(a, 'posts', id), { viewerIds: arrayRemove('bob') });
    await refriend();
    await env.withSecurityRulesDisabled((ctx) =>
      setDoc(doc(ctx.firestore(), 'posts/afterRefriend'), post({ createdAt: later(60_000), takenAt: later(60_000) })));
    // App đọc bảng tin bạn từ mốc kết bạn hiện tại (viewerPosts since = acceptedAt), rules ép điều kiện này
    const since = (await getDoc(doc(b, 'friendships/alice_bob'))).get('acceptedAt');
    const feed = await assertSucceeds(getDocs(query(collection(b, 'posts'), where('authorId', '==', 'alice'),
      where('viewerIds', 'array-contains', 'bob'), where('status', '==', 'active'),
      where('createdAt', '>=', since), orderBy('createdAt', 'desc'))));
    assert.deepEqual(feed.docs.map((d) => d.id), ['afterRefriend']);
  });
});

// Docx mục 24, ca A01 (P0): mức "Việt Nam" không lưu tỉnh, GPS hay tài liệu vị trí riêng.
describe('Hồi quy A01 · mức Việt Nam không lưu vị trí', () => {
  const country = post({ locationLevel: 'country', provinceCode: null, provinceName: null, displayLat: null, displayLng: null });
  const write = (db, id, data, location) => {
    const batch = writeBatch(db);
    batch.set(doc(db, `posts/${id}`), { ...bindImage(id, data), createdAt: serverTimestamp() });
    if (location) batch.set(doc(db, `posts/${id}/private/location`), { lat: 16.07, lng: 108.22, accuracyM: 20 });
    return batch.commit();
  };

  test('bài mức Việt Nam không tỉnh, không toạ độ thì gửi được', async () => {
    await assertSucceeds(write(as('alice'), 'vn1', country));
  });

  test('bài mức Việt Nam kèm tỉnh hoặc phường bị từ chối', async () => {
    await assertFails(write(as('alice'), 'vn2', { ...country, provinceCode: 'da-nang', provinceName: 'Đà Nẵng' }));
    await assertFails(write(as('alice'), 'vn3', { ...country, wardCode: 'hai-chau', wardName: 'Hải Châu' }));
  });

  test('bài mức Việt Nam không được kèm toạ độ gốc trong private/location', async () => {
    await assertFails(write(as('alice'), 'vn4', country, true));
  });

  test('không thêm toạ độ gốc vào bài mức Việt Nam đã gửi', async () => {
    const a = as('alice');
    await write(a, 'vn5', country);
    await assertFails(setDoc(doc(a, 'posts/vn5/private/location'), { lat: 16.07, lng: 108.22, accuracyM: 20 }));
  });
});
