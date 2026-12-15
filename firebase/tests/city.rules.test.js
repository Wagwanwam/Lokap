// Test rules khu THÀNH PHỐ (tư liệu địa danh, người duyệt, báo sai, hạn mức). Claude giữ file này.
// Chạy: cd firebase && npm test   (chạy mọi file tests/*.test.js, lần lượt từng file)
// Vai trong docx mục 01: alice góp tư liệu, bob và carol là người duyệt, dung là người ngoài.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, test } from 'node:test';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  Timestamp, collection, collectionGroup, deleteDoc, doc, getDoc, getDocs, query, serverTimestamp, setDoc,
  updateDoc, where, writeBatch
} from 'firebase/firestore';

let env;
const as = (uid, verified = true) => env.authenticatedContext(uid, { email_verified: verified }).firestore();
const DAY = 24 * 60 * 60 * 1000;
const ago = (ms) => Timestamp.fromMillis(Date.now() - ms);

const LM = 'vm_0123456789abcdef0123';
const H1 = 'a'.repeat(32);
const H2 = 'b'.repeat(32);
const path = (id, lm = LM) => `landmarks/${lm}/history/${id}`;

const profile = (username) => ({
  username, displayName: username.toUpperCase(), searchName: username, avatarUrl: null, bio: '',
  friendCount: 0, createdAt: ago(30 * DAY)
});

/** Tư liệu hợp lệ của [uid] như app gửi (trước serverTimestamp). */
const history = (uid, id, over = {}) => ({
  landmarkId: LM,
  authorId: uid,
  author: { username: uid, displayName: uid.toUpperCase(), avatarUrl: null },
  imageUrl: `https://res.cloudinary.com/demo/image/upload/v1765700000/lokap/history/${uid}/${id}.jpg`,
  imagePublicId: `lokap/history/${uid}/${id}`,
  yearKind: 'range', yearFrom: 1995, yearTo: 1998,
  angle: 'Bờ Đông', story: 'Ảnh giấy của ba', originalAuthor: null, source: 'Album gia đình',
  edition: 'original', allowReshoot: true, placeNote: null,
  status: 'pending', version: 1,
  reviewedVersion: null, reviewNote: null, reviewedBy: null, reviewedAt: null,
  withdrawnBy: null, withdrawReason: null,
  submittedAt: serverTimestamp(), updatedAt: serverTimestamp(),
  ...over
});

/** Gửi duyệt như app: tư liệu + tăng hạn mức trong cùng lệnh ghi. */
const submit = async (uid, id, over = {}, quota = null, lm = LM) => {
  const db = as(uid);
  // Như app: còn trong đợt 24 giờ thì giữ mốc và tăng 1, hết đợt thì mở đợt mới
  const old = (await getDoc(doc(db, `cityQuota/${uid}`))).data();
  const live = old && old.windowStart.toMillis() > Date.now() - DAY;
  const q = quota ?? (live ? { windowStart: old.windowStart, count: old.count + 1 } : { windowStart: serverTimestamp(), count: 1 });
  const batch = writeBatch(db);
  batch.set(doc(db, path(id, lm)), history(uid, id, over));
  batch.set(doc(db, `cityQuota/${uid}`), { ...q, lastLandmarkId: lm, lastHistoryId: id, updatedAt: serverTimestamp() });
  return batch.commit();
};

const decide = (uid, id, status, version = 1, note = null) => updateDoc(doc(as(uid), path(id)), {
  status, reviewedVersion: version, reviewNote: note, reviewedBy: uid,
  reviewedAt: serverTimestamp(), updatedAt: serverTimestamp()
});

const withdraw = (uid, id, reason = null) => updateDoc(doc(as(uid), path(id)), {
  status: 'withdrawn', withdrawnBy: uid, withdrawReason: reason, updatedAt: serverTimestamp()
});

const resubmit = (uid, id, version, over = {}) => updateDoc(doc(as(uid), path(id)), {
  source: 'Album gia đình, ảnh có ghi năm sau lưng', status: 'pending', version,
  submittedAt: serverTimestamp(), updatedAt: serverTimestamp(), ...over
});

const approvedOf = (db) => getDocs(query(collection(db, `landmarks/${LM}/history`), where('status', '==', 'approved')));
const queue = (db) => getDocs(query(collectionGroup(db, 'history'), where('status', '==', 'pending')));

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
    for (const u of ['alice', 'bob', 'carol', 'dung']) await setDoc(doc(db, `users/${u}`), profile(u));
    for (const r of ['bob', 'carol']) await setDoc(doc(db, `reviewers/${r}`), { addedAt: ago(DAY) });
    await setDoc(doc(db, `landmarks/${LM}`), { name: 'Cầu Rồng', status: 'active', createdBy: 'dung' });
    await setDoc(doc(db, 'landmarks/vm_hidden0000000000000'), { name: 'Đã ẩn', status: 'hidden', createdBy: 'dung' });
  });
});

describe('Khu THÀNH PHỐ: mặc định từ chối', () => {
  test('history ngoài địa danh không ghi được; đọc tư liệu không tồn tại bị từ chối', async () => {
    await assertFails(setDoc(doc(as('alice'), 'posts/p1/history/h1'), { authorId: 'alice' }));
    await assertFails(setDoc(doc(as('alice'), 'users/alice/history/h1'), { authorId: 'alice' }));
    await assertFails(getDoc(doc(as('alice'), path(H1))));
    await assertFails(setDoc(doc(as('alice'), `cityQuota/bob`), { count: 1 }));
  });
});

describe('Người duyệt', () => {
  test('mỗi người chỉ đọc được document người duyệt của chính mình, không ai tự thêm', async () => {
    await assertSucceeds(getDoc(doc(as('bob'), 'reviewers/bob')));
    await assertFails(getDoc(doc(as('alice'), 'reviewers/bob')));
    await assertFails(getDocs(collection(as('bob'), 'reviewers')));
    await assertFails(setDoc(doc(as('alice'), 'reviewers/alice'), { addedAt: serverTimestamp() }));
  });
});

describe('4a · Gửi tư liệu', () => {
  test('tác giả gửi bản sao riêng kèm hạn mức', async () => {
    await assertSucceeds(submit('alice', H1));
    const snap = await getDoc(doc(as('alice'), path(H1)));
    assert.equal(snap.data().status, 'pending');
  });

  test('thiếu hạn mức, sai thư mục ảnh, ảnh của bài khác hoặc gửi thẳng trạng thái đã duyệt bị từ chối', async () => {
    const a = as('alice');
    await assertFails(setDoc(doc(a, path(H1)), history('alice', H1)));
    await assertFails(submit('alice', H1, { imagePublicId: `lokap/posts/alice/${H1}`,
      imageUrl: `https://res.cloudinary.com/demo/image/upload/lokap/posts/alice/${H1}.jpg` }));
    await assertFails(submit('alice', H1, { imagePublicId: `lokap/history/alice/${H2}`,
      imageUrl: `https://res.cloudinary.com/demo/image/upload/lokap/history/alice/${H2}.jpg` }));
    await assertFails(submit('alice', H1, { imagePublicId: `lokap/history/bob/${H1}`,
      imageUrl: `https://res.cloudinary.com/demo/image/upload/lokap/history/bob/${H1}.jpg` }));
    await assertFails(submit('alice', H1, { status: 'approved' }));
    await assertFails(submit('alice', H1, { version: 2 }));
    await assertFails(submit('alice', 'not-a-uuid'));
  });

  test('không có trường vị trí, không giả danh, không gửi lên địa danh đã ẩn', async () => {
    await assertFails(submit('alice', H1, { lat: 16.06, lng: 108.22 }));
    await assertFails(submit('alice', H1, { sourcePostId: 'p1' }));
    await assertFails(submit('alice', H1, { author: { username: 'bob', displayName: 'BOB', avatarUrl: null } }));
    await assertFails(submit('alice', H1, {}, null, 'vm_hidden0000000000000'));
    await assertFails(submit('alice', H1, {}, null, 'vm_missing000000000000'));
  });

  test('năm: chưa rõ không kèm năm, khoảng tối đa 50 năm, không có năm tương lai', async () => {
    const next = new Date().getFullYear() + 1;
    await assertFails(submit('alice', H1, { yearKind: 'unknown', yearFrom: 1990, yearTo: 1990 }));
    await assertFails(submit('alice', H1, { yearKind: 'range', yearFrom: 1900, yearTo: 1990 }));
    await assertFails(submit('alice', H1, { yearKind: 'range', yearFrom: 1998, yearTo: 1995 }));
    await assertFails(submit('alice', H1, { yearKind: 'exact', yearFrom: next, yearTo: next }));
    await assertFails(submit('alice', H1, { yearKind: 'approx', yearFrom: 1997, yearTo: 1998 }));
    await assertFails(submit('alice', H1, { source: '' }));
    await assertSucceeds(submit('alice', H1, { yearKind: 'unknown', yearFrom: null, yearTo: null }));
    await assertSucceeds(submit('alice', H2, { yearKind: 'approx', yearFrom: 1997, yearTo: 1997 }));
  });

  test('hạn mức 10 tư liệu mỗi 24 giờ, không tự đặt lại bộ đếm', async () => {
    await env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), 'cityQuota/alice'),
      { windowStart: ago(60 * 60_000), count: 10, lastLandmarkId: LM, lastHistoryId: H2, updatedAt: ago(60_000) }));
    await assertFails(submit('alice', H1, {}, { windowStart: ago(60 * 60_000), count: 11 }));
    await assertFails(submit('alice', H1, {}, { windowStart: serverTimestamp(), count: 1 }));
    await assertFails(deleteDoc(doc(as('alice'), 'cityQuota/alice')));
  });
});

describe('4a · Chưa duyệt thì chỉ tác giả và người duyệt thấy (A03)', () => {
  beforeEach(async () => { await submit('alice', H1); });

  test('người ngoài không đọc được bản chờ duyệt, danh sách đã duyệt không có nó', async () => {
    const d = as('dung');
    await assertFails(getDoc(doc(d, path(H1))));
    await assertFails(getDocs(collection(d, `landmarks/${LM}/history`)));
    assert.equal((await assertSucceeds(approvedOf(d))).size, 0);
    await assertSucceeds(getDoc(doc(as('alice'), path(H1))));
    await assertSucceeds(getDoc(doc(as('bob'), path(H1))));
  });

  test('người thường không liệt kê được hàng chờ, người duyệt thì được', async () => {
    await assertFails(queue(as('dung')));
    await assertFails(queue(as('alice')));
    const q = await assertSucceeds(queue(as('bob')));
    assert.deepEqual(q.docs.map((x) => x.id), [H1]);
  });

  test('"Tư liệu của tôi" theo nhóm chỉ đọc được của chính mình', async () => {
    const mine = await assertSucceeds(getDocs(query(collectionGroup(as('alice'), 'history'), where('authorId', '==', 'alice'))));
    assert.deepEqual(mine.docs.map((x) => x.id), [H1]);
    await assertFails(getDocs(query(collectionGroup(as('dung'), 'history'), where('authorId', '==', 'alice'))));
  });
});

describe('4a · Duyệt đúng phiên bản đã xem', () => {
  beforeEach(async () => { await submit('alice', H1); });

  test('tác giả không tự duyệt, kể cả khi là người duyệt', async () => {
    await assertFails(decide('alice', H1, 'approved'));
    await env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), 'reviewers/alice'), { addedAt: ago(DAY) }));
    await assertFails(decide('alice', H1, 'approved'));
    await assertFails(decide('dung', H1, 'approved'));
  });

  test('duyệt xong người ngoài thấy, kể cả qua danh sách đã duyệt', async () => {
    await assertSucceeds(decide('bob', H1, 'approved'));
    await assertSucceeds(getDoc(doc(as('dung'), path(H1))));
    assert.deepEqual((await approvedOf(as('dung'))).docs.map((x) => x.id), [H1]);
  });

  test('duyệt bằng bản cũ bị từ chối sau khi tác giả gửi lại bản mới', async () => {
    await assertSucceeds(decide('carol', H1, 'needs_info', 1, 'Thiếu nguồn ảnh'));
    await assertSucceeds(resubmit('alice', H1, 2));
    // bob vẫn đang mở bản 1
    await assertFails(decide('bob', H1, 'approved', 1));
    await assertSucceeds(decide('bob', H1, 'approved', 2));
  });

  test('cần bổ sung phải có lý do; không duyệt lại tư liệu đã quyết định', async () => {
    await assertFails(decide('bob', H1, 'needs_info', 1, ''));
    await assertFails(decide('bob', H1, 'withdrawn'));
    await assertSucceeds(decide('bob', H1, 'approved'));
    await assertFails(decide('carol', H1, 'needs_info', 1, 'Đổi ý'));
  });

  test('gửi lại phải tăng phiên bản, không đổi ảnh, chỉ khi đang cần bổ sung', async () => {
    await assertFails(resubmit('alice', H1, 2));
    await assertSucceeds(decide('bob', H1, 'needs_info', 1, 'Thiếu nguồn'));
    await assertFails(resubmit('alice', H1, 3));
    await assertFails(resubmit('alice', H1, 2, { imageUrl: 'https://res.cloudinary.com/demo/image/upload/x.jpg' }));
    await assertFails(resubmit('dung', H1, 2));
    await assertSucceeds(resubmit('alice', H1, 2));
  });

  test('đã duyệt thì tác giả không sửa được ảnh hay nội dung', async () => {
    await assertSucceeds(decide('bob', H1, 'approved'));
    const a = as('alice');
    await assertFails(updateDoc(doc(a, path(H1)), { story: 'Sửa sau duyệt', updatedAt: serverTimestamp() }));
    await assertFails(updateDoc(doc(a, path(H1)), { imageUrl: 'https://res.cloudinary.com/demo/image/upload/y.jpg' }));
    await assertFails(resubmit('alice', H1, 2));
  });
});

describe('4a · Rút tư liệu (A06)', () => {
  beforeEach(async () => {
    await submit('alice', H1);
    await decide('bob', H1, 'approved');
  });

  test('tác giả rút: người ngoài bị từ chối ngay, danh sách đã duyệt không còn', async () => {
    await assertSucceeds(withdraw('alice', H1));
    await assertFails(getDoc(doc(as('dung'), path(H1))));
    assert.equal((await approvedOf(as('dung'))).size, 0);
    await assertSucceeds(getDoc(doc(as('alice'), path(H1))));
    await assertFails(updateDoc(doc(as('alice'), path(H1)), { status: 'approved', updatedAt: serverTimestamp() }));
  });

  test('người duyệt ẩn phải ghi lý do; người ngoài không rút thay', async () => {
    await assertFails(withdraw('dung', H1));
    await assertFails(withdraw('bob', H1));
    await assertSucceeds(withdraw('bob', H1, 'Chưa rõ quyền công bố'));
  });

  test('chỉ tác giả xoá hẳn (xoá tài khoản)', async () => {
    await assertFails(deleteDoc(doc(as('bob'), path(H1))));
    await assertSucceeds(deleteDoc(doc(as('alice'), path(H1))));
  });

  test('người bị chặn không mở được tư liệu đã duyệt', async () => {
    await env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), 'blocks/alice_dung'),
      { blockerId: 'alice', blockedId: 'dung', createdAt: ago(1000) }));
    await assertFails(getDoc(doc(as('dung'), path(H1))));
  });
});

describe('4a · Báo sai', () => {
  const report = (uid, id = H1, reason = 'Sai năm chụp', over = {}) =>
    setDoc(doc(as(uid), `${path(id)}/historyReports/${uid}`),
      { landmarkId: LM, historyId: id, reporterId: uid, reason, createdAt: serverTimestamp(), ...over });
  const mine = (uid, who = uid) =>
    getDocs(query(collectionGroup(as(uid), 'historyReports'), where('reporterId', '==', who)));

  beforeEach(async () => {
    await submit('alice', H1);
    await submit('alice', H2);
    await decide('bob', H1, 'approved');
  });

  test('mỗi người một phiếu trên tư liệu đã duyệt, không tự báo, không báo bản chờ duyệt', async () => {
    await assertSucceeds(report('dung'));
    await assertFails(report('dung', H1, 'Lần hai'));
    await assertFails(report('alice'));
    await assertFails(report('dung', H2));
    await assertFails(report('carol', H1, ''));
  });

  test('phiếu phải ghi đúng người báo', async () => {
    const db = as('dung');
    const ref = doc(db, `${path(H1)}/historyReports/dung`);
    await assertFails(setDoc(ref, { landmarkId: LM, historyId: H1, reason: 'Thiếu', createdAt: serverTimestamp() }));
    await assertFails(report('dung', H1, 'Giả danh', { reporterId: 'carol' }));
    await assertSucceeds(report('dung'));
  });

  test('người báo tìm và rút phiếu của chính mình (xoá tài khoản), không đụng phiếu người khác', async () => {
    await report('dung');
    await env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), 'users/erin'), profile('erin')));
    await report('erin');
    const own = await assertSucceeds(mine('dung'));
    assert.deepEqual(own.docs.map((d) => d.id), ['dung']);
    await assertFails(mine('dung', 'erin'));
    await assertFails(mine('alice', 'dung'));
    await assertFails(deleteDoc(doc(as('dung'), `${path(H1)}/historyReports/erin`)));
    await assertFails(deleteDoc(doc(as('alice'), `${path(H1)}/historyReports/dung`)));
    await assertSucceeds(deleteDoc(doc(as('dung'), `${path(H1)}/historyReports/dung`)));
    assert.equal((await assertSucceeds(mine('dung'))).size, 0);
  });

  test('người duyệt đọc và xử lý phiếu, người thường không thấy phiếu của người khác', async () => {
    await report('dung');
    await assertFails(getDocs(collectionGroup(as('alice'), 'historyReports')));
    await assertFails(getDoc(doc(as('alice'), `${path(H1)}/historyReports/dung`)));
    await assertSucceeds(getDoc(doc(as('dung'), `${path(H1)}/historyReports/dung`)));
    const all = await assertSucceeds(getDocs(collectionGroup(as('bob'), 'historyReports')));
    assert.equal(all.size, 1);
    // Phiếu không tự ẩn tư liệu
    await assertSucceeds(getDoc(doc(as('carol'), path(H1))));
    await assertSucceeds(deleteDoc(doc(as('bob'), `${path(H1)}/historyReports/dung`)));
  });
});

describe('4b · Hồ sơ nơi (tên cũ, đóng cửa, nơi kế tiếp)', () => {
  const NEXT = 'vm_next000000000000000';
  const C1 = 'c'.repeat(32);
  const C2 = 'd'.repeat(32);
  const profile = (over = {}) => ({
    names: [{ name: 'Quán Gió', searchName: 'quan gio', fromYear: 1998, toYear: 2019 }],
    status: 'closed', closedFrom: 2019, closedTo: null,
    successorId: NEXT, predecessorId: null, source: 'Người dân xác nhận', radiusM: 150,
    lastChangeId: C1, updatedBy: 'bob', updatedAt: serverTimestamp(), ...over
  });
  const save = (uid, data, change = data.lastChangeId, lm = LM) => {
    const db = as(uid);
    const batch = writeBatch(db);
    batch.set(doc(db, `placeProfiles/${lm}`), { ...data, updatedBy: uid });
    batch.set(doc(db, `placeProfiles/${lm}/changes/${change}`),
      { by: uid, at: serverTimestamp(), status: data.status, note: 'Đóng cửa năm 2019' });
    return batch.commit();
  };

  test('người duyệt tạo và sửa hồ sơ kèm lịch sử; ai đăng nhập cũng đọc', async () => {
    await assertSucceeds(save('bob', profile()));
    await assertSucceeds(getDoc(doc(as('dung'), `placeProfiles/${LM}`)));
    await assertSucceeds(getDocs(collection(as('dung'), 'placeProfiles')));
    await assertSucceeds(save('carol', profile({ lastChangeId: C2, closedTo: 2020 })));
    await assertSucceeds(getDocs(collection(as('carol'), `placeProfiles/${LM}/changes`)));
    await assertFails(getDocs(collection(as('dung'), `placeProfiles/${LM}/changes`)));
  });

  test('người thường không sửa được, kể cả người tạo địa danh', async () => {
    await assertFails(save('dung', profile()));
    await assertFails(save('alice', profile()));
  });

  test('thiếu bản ghi lịch sử, dùng lại mã lịch sử cũ hoặc dữ liệu sai bị từ chối', async () => {
    await assertFails(setDoc(doc(as('bob'), `placeProfiles/${LM}`), profile()));
    await assertSucceeds(save('bob', profile()));
    await assertFails(save('bob', profile({ closedTo: 2021 })));
    await assertFails(save('bob', profile({ lastChangeId: C2, status: 'gone' })));
    await assertFails(save('bob', profile({ lastChangeId: C2, radiusM: 5 })));
    await assertFails(save('bob', profile({ lastChangeId: C2, status: 'open' })));
    await assertFails(save('bob', profile({ lastChangeId: C2, successorId: LM })));
    await assertFails(save('bob', profile({ lastChangeId: C2, closedFrom: 2019, closedTo: 2010 })));
    await assertFails(save('bob', profile({ lastChangeId: C2 }), C2, 'vm_missing000000000000'));
    await assertSucceeds(save('bob', profile({ lastChangeId: C2, status: 'open', closedFrom: null, successorId: null })));
  });

  test('người góp ghi chú "đổi tên / đóng cửa" kèm tư liệu, không quá 200 ký tự', async () => {
    await assertSucceeds(submit('alice', H1, { placeNote: 'Quán đóng năm 2019, nay là tiệm sách' }));
    await assertFails(submit('alice', H2, { placeNote: 'x'.repeat(201) }));
  });
});

describe('4c · Chụp tiếp góc này: nhờ bạn chụp, chỉ gửi cho người nhờ (A09)', () => {
  const R1 = 'e'.repeat(32);
  const R2 = 'f'.repeat(32);
  const H3 = '3'.repeat(32);
  const reqPath = (id = R1) => `reshootRequests/${id}`;
  const request = (over = {}) => ({
    fromId: 'an', toId: 'binh', pairId: 'an_binh', fromName: 'AN',
    landmarkId: LM, landmarkName: 'Cầu Rồng', historyId: H1, message: 'Cây bên bờ sông còn không?',
    status: 'pending', createdAt: serverTimestamp(), respondedAt: null, ...over
  });
  const reply = (uid, id = R1, over = {}) => ({
    authorId: uid,
    imageUrl: `https://res.cloudinary.com/demo/image/upload/v1765700000/lokap/reshoot/${uid}/${id}.jpg`,
    imagePublicId: `lokap/reshoot/${uid}/${id}`,
    angle: 'other', note: 'Góc cũ bị rào', createdAt: serverTimestamp(), ...over
  });
  /** Như app: nhận lời nhờ và gửi ảnh trong cùng một lệnh ghi. */
  const answer = (uid = 'binh', over = {}, accept = true) => {
    const db = as(uid);
    const batch = writeBatch(db);
    if (accept) batch.update(doc(db, reqPath()), { status: 'accepted', respondedAt: serverTimestamp() });
    batch.set(doc(db, `${reqPath()}/replies/${uid}`), reply(uid, R1, over));
    return batch.commit();
  };
  const inbox = (uid, pairs = ['an_binh']) =>
    getDocs(query(collection(as(uid), 'reshootRequests'), where('pairId', 'in', pairs)));

  beforeEach(async () => {
    await env.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      for (const u of ['an', 'binh']) await setDoc(doc(db, `users/${u}`), profile(u));
      await setDoc(doc(db, 'friendships/an_binh'), {
        users: ['an', 'binh'], requesterId: 'an', addresseeId: 'binh', status: 'accepted',
        createdAt: ago(DAY), acceptedAt: ago(DAY)
      });
      const approved = { status: 'approved', version: 1, reviewedVersion: 1, submittedAt: ago(DAY), updatedAt: ago(DAY) };
      await setDoc(doc(db, path(H1)), history('alice', H1, approved));
      await setDoc(doc(db, path(H2)), history('alice', H2, { ...approved, allowReshoot: false }));
      await setDoc(doc(db, path(H3)), history('alice', H3));
    });
  });

  test('An nhờ Bình; chỉ hai người đọc, lọc theo cặp bạn', async () => {
    await assertSucceeds(setDoc(doc(as('an'), reqPath()), request()));
    await assertSucceeds(getDoc(doc(as('binh'), reqPath())));
    await assertSucceeds(getDoc(doc(as('an'), reqPath())));
    await assertFails(getDoc(doc(as('dung'), reqPath())));
    assert.equal((await inbox('binh')).size, 1);
    await assertFails(inbox('dung'));
    await assertFails(getDocs(query(collection(as('binh'), 'reshootRequests'), where('toId', '==', 'binh'))));
  });

  test('không phải bạn, có trường vị trí, sai tên, ảnh không cho chụp tiếp hoặc chưa duyệt bị từ chối', async () => {
    await assertFails(setDoc(doc(as('an'), reqPath()), request({ toId: 'dung', pairId: 'an_dung' })));
    await assertFails(setDoc(doc(as('an'), reqPath()), request({ lat: 16.06, lng: 108.22 })));
    await assertFails(setDoc(doc(as('an'), reqPath()), request({ fromName: 'Người khác' })));
    await assertFails(setDoc(doc(as('an'), reqPath()), request({ historyId: H2 })));
    await assertFails(setDoc(doc(as('an'), reqPath()), request({ historyId: H3 })));
    await assertFails(setDoc(doc(as('an'), reqPath()), request({ status: 'accepted' })));
    await assertFails(setDoc(doc(as('an'), reqPath()), request({ pairId: 'binh_an' })));
    await assertFails(setDoc(doc(as('an'), reqPath()), request({ createdAt: ago(DAY) })));
    await assertFails(setDoc(doc(as('an'), reqPath()), request({ message: 'x'.repeat(121) })));
    await assertFails(setDoc(doc(as('an'), 'reshootRequests/not-hex'), request()));
    await assertFails(setDoc(doc(as('binh'), reqPath()), request()));
  });

  test('Bình để sau rồi nhận hoặc từ chối; An không tự đổi trạng thái; đã từ chối thì thôi', async () => {
    await assertSucceeds(setDoc(doc(as('an'), reqPath()), request()));
    const respond = (uid, status, over = {}) =>
      updateDoc(doc(as(uid), reqPath()), { status, respondedAt: serverTimestamp(), ...over });
    await assertFails(respond('an', 'accepted'));
    await assertFails(respond('binh', 'accepted', { message: 'sửa lời nhờ' }));
    await assertSucceeds(respond('binh', 'later'));
    await assertSucceeds(respond('binh', 'declined'));
    await assertFails(respond('binh', 'accepted'));
    await assertFails(answer('binh'));
  });

  test('A09: Bình chọn Góc khác, chỉ gửi cho An; không tạo tư liệu công khai; An nối ảnh thứ ba', async () => {
    await assertSucceeds(setDoc(doc(as('an'), reqPath()), request()));
    await assertFails(answer('an', {}, false));
    await assertFails(answer('binh', {}, false));
    await assertFails(answer('binh', { lat: 16.06 }));
    await assertFails(answer('binh', { imagePublicId: `lokap/history/binh/${R1}` }));
    await assertFails(answer('binh', { status: 'approved' }));
    await assertSucceeds(answer('binh', { angle: 'other' }));
    const replies = await getDocs(collection(as('an'), `${reqPath()}/replies`));
    assert.deepEqual(replies.docs.map((d) => [d.id, d.data().angle]), [['binh', 'other']]);
    await assertFails(getDocs(collection(as('dung'), `${reqPath()}/replies`)));
    await assertFails(getDoc(doc(as('dung'), `${reqPath()}/replies/binh`)));
    // Không có tư liệu mới: vẫn chỉ hai tư liệu đã duyệt ban đầu
    assert.equal((await approvedOf(as('dung'))).size, 2);
    // Ảnh thứ ba của An sau khi đã có ảnh trả lời
    await assertSucceeds(answer('an', { angle: 'same', note: '' }, false));
    await assertFails(setDoc(doc(as('an'), `${reqPath()}/replies/binh`), reply('binh')));
  });

  test('hết hạn 7 ngày theo giờ server: không nhận, không trả lời được, vẫn đọc được', async () => {
    await env.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), reqPath(R2)), request({ createdAt: ago(8 * DAY) }));
    });
    await assertFails(updateDoc(doc(as('binh'), reqPath(R2)), { status: 'accepted', respondedAt: serverTimestamp() }));
    await assertFails(setDoc(doc(as('binh'), `${reqPath(R2)}/replies/binh`), reply('binh', R2)));
    await assertSucceeds(getDoc(doc(as('binh'), reqPath(R2))));
  });

  test('huỷ bạn hoặc chặn: không đọc tiếp lời nhờ và ảnh trả lời; An rút lời nhờ', async () => {
    await assertSucceeds(setDoc(doc(as('an'), reqPath()), request()));
    await assertSucceeds(answer('binh'));
    await env.withSecurityRulesDisabled(async (ctx) => {
      await deleteDoc(doc(ctx.firestore(), 'friendships/an_binh'));
    });
    await assertFails(getDoc(doc(as('binh'), reqPath())));
    await assertFails(inbox('binh'));
    await assertFails(getDocs(collection(as('an'), `${reqPath()}/replies`)));
    // Còn quan hệ bạn mà có chặn (dữ liệu lệch): mở từng lời nhờ vẫn bị từ chối
    await env.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      await setDoc(doc(db, 'friendships/an_binh'), { users: ['an', 'binh'], status: 'accepted' });
      await setDoc(doc(db, 'blocks/binh_an'), { blockerId: 'binh', blockedId: 'an', createdAt: ago(1000) });
    });
    await assertFails(getDoc(doc(as('an'), reqPath())));
    await assertFails(getDoc(doc(as('an'), `${reqPath()}/replies/binh`)));
    await assertFails(deleteDoc(doc(as('binh'), reqPath())));
    await assertSucceeds(deleteDoc(doc(as('an'), reqPath())));
  });

  test('hộp thư lọc được 10 cặp bạn mỗi truy vấn', async () => {
    const friends = Array.from({ length: 10 }, (_, i) => `f${i}`);
    await env.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      for (const [i, f] of friends.entries()) {
        await setDoc(doc(db, `friendships/an_${f}`), { users: ['an', f], status: 'accepted' });
        await setDoc(doc(db, `reshootRequests/${String(i).repeat(32)}`),
          request({ toId: f, pairId: `an_${f}`, createdAt: ago(1000) }));
      }
    });
    assert.equal((await inbox('an', friends.map((f) => `an_${f}`))).size, 10);
  });
});

describe('Xoá tài khoản trong app (relay không trả lời): dọn phần của Thành phố', () => {
  const R1 = 'e'.repeat(32);
  const R2 = 'f'.repeat(32);
  const approved = { status: 'approved', version: 1, reviewedVersion: 1, submittedAt: ago(DAY), updatedAt: ago(DAY) };
  const reply = (uid, id) => ({
    authorId: uid,
    imageUrl: `https://res.cloudinary.com/demo/image/upload/v1765700000/lokap/reshoot/${uid}/${id}.jpg`,
    imagePublicId: `lokap/reshoot/${uid}/${id}`, angle: 'same', note: '', createdAt: ago(1000)
  });
  const ask = (fromId, toId) => ({
    fromId, toId, pairId: [fromId, toId].sort().join('_'), fromName: fromId.toUpperCase(), landmarkId: LM,
    landmarkName: 'Cầu Rồng', historyId: H1, message: '', status: 'accepted', createdAt: ago(1000), respondedAt: ago(500)
  });

  beforeEach(async () => {
    await env.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      for (const u of ['an', 'binh']) await setDoc(doc(db, `users/${u}`), profile(u));
      await setDoc(doc(db, 'friendships/an_binh'), { users: ['an', 'binh'], status: 'accepted' });
      await setDoc(doc(db, path(H1)), history('an', H1, approved));
      await setDoc(doc(db, path(H2)), history('alice', H2, approved));
      await setDoc(doc(db, `${path(H1)}/historyReports/dung`),
        { landmarkId: LM, historyId: H1, reporterId: 'dung', reason: 'Sai', createdAt: ago(1000) });
      await setDoc(doc(db, `${path(H2)}/historyReports/an`),
        { landmarkId: LM, historyId: H2, reporterId: 'an', reason: 'Sai', createdAt: ago(1000) });
      await setDoc(doc(db, 'cityQuota/an'), { windowStart: ago(1000), count: 1, lastLandmarkId: LM, lastHistoryId: H1,
        updatedAt: ago(1000) });
      // R1: An nhờ Bình, cả hai đã gửi ảnh. R2: Bình nhờ An, An đã trả lời.
      await setDoc(doc(db, `reshootRequests/${R1}`), ask('an', 'binh'));
      await setDoc(doc(db, `reshootRequests/${R1}/replies/binh`), reply('binh', R1));
      await setDoc(doc(db, `reshootRequests/${R1}/replies/an`), reply('an', R1));
      await setDoc(doc(db, `reshootRequests/${R2}`), ask('binh', 'an'));
      await setDoc(doc(db, `reshootRequests/${R2}/replies/an`), reply('an', R2));
    });
  });

  test('An xoá tư liệu, phiếu, lời nhờ và ảnh trả lời của mình; xong người khác không đọc được tư liệu', async () => {
    const a = as('an');
    // Lời nhờ chỉ đọc được khi còn là bạn: app dọn trước khi xoá quan hệ bạn
    const pairs = await assertSucceeds(getDocs(query(collection(a, 'reshootRequests'), where('pairId', 'in', ['an_binh']))));
    assert.equal(pairs.size, 2);
    await assertSucceeds(deleteDoc(doc(a, `reshootRequests/${R1}/replies/an`)));
    await assertSucceeds(deleteDoc(doc(a, `reshootRequests/${R2}/replies/an`)));
    await assertFails(deleteDoc(doc(a, `reshootRequests/${R1}/replies/binh`)));
    await assertFails(deleteDoc(doc(a, `reshootRequests/${R2}`)));
    await assertSucceeds(deleteDoc(doc(a, `reshootRequests/${R1}`)));

    const own = await assertSucceeds(getDocs(query(collectionGroup(a, 'history'), where('authorId', '==', 'an'))));
    assert.deepEqual(own.docs.map((d) => d.id), [H1]);
    await assertSucceeds(deleteDoc(own.docs[0].ref));
    const filed = await assertSucceeds(getDocs(query(collectionGroup(a, 'historyReports'), where('reporterId', '==', 'an'))));
    assert.deepEqual(filed.docs.map((d) => d.ref.path), [`${path(H2)}/historyReports/an`]);
    await assertSucceeds(deleteDoc(filed.docs[0].ref));

    // Hạn mức chỉ xoá cùng lệnh xoá hồ sơ (kèm bia mộ), như giao dịch cuối của app
    await assertFails(deleteDoc(doc(a, 'cityQuota/an')));
    const last = writeBatch(a);
    last.delete(doc(a, 'cityQuota/an'));
    last.delete(doc(a, 'users/an'));
    last.set(doc(a, 'deletedAccounts/an'), { deletedAt: serverTimestamp() });
    await assertSucceeds(last.commit());

    for (const viewer of ['binh', 'dung']) await assertFails(getDoc(doc(as(viewer), path(H1))));
    const list = await assertSucceeds(getDocs(query(collectionGroup(as('dung'), 'history'), where('status', '==', 'approved'))));
    assert.deepEqual(list.docs.map((d) => d.id), [H2]);
  });
});
