// Test rules khu TWINSHOT, đợt 1 (5a): khoá một liên kết, cặp, lịch hẹn, "Chỉ lần này", thông báo TWINSHOT_*.
// Đợt 2 (5b/5c, cuối file): phòng hẹn, Sẵn sàng, mốc chung, lượt chụp, nhật ký, rút ảnh, đồng ý in, twinClock.
// Bạn A giữ file này. Chạy: cd firebase && npm test   (chạy mọi file tests/*.test.js, lần lượt từng file)
// Vai: an và binh là một cặp bạn (an_binh), chi là bạn của cả hai, dung là người ngoài.
// Mỗi ca từ chối là một biến thể một trường của ca chấp nhận ngay cạnh nó (kiểm cả giới hạn biểu thức).
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, test } from 'node:test';
import { assertFails as expectDenied, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  Timestamp, collection, deleteDoc, deleteField, doc, getDoc, getDocs, increment, query, runTransaction,
  serverTimestamp, setDoc, updateDoc, where, writeBatch
} from 'firebase/firestore';

// F5. PERMISSION_DENIED do hết ngân sách biểu thức cũng làm assertFails thành công.
async function assertFails(request) {
  const error = await expectDenied(request);
  assert.doesNotMatch(error.message, /1000 expressions/i);
  return error;
}

let env;
const as = (uid, verified = true) => env.authenticatedContext(uid, { email_verified: verified }).firestore();
const MIN = 60 * 1000;
const HOUR = 60 * MIN;
const DAY = 24 * HOUR;
const ago = (ms) => Timestamp.fromMillis(Date.now() - ms);

const P = 'an_binh';
const FRIEND_SINCE = ago(DAY);                 // = friendships/an_binh.acceptedAt
const S1 = 'a'.repeat(32);                     // scheduleId: UUID bỏ gạch
const S2 = 'b'.repeat(32);
const ZONE = 'Asia/Ho_Chi_Minh';               // UTC+7

/** Ngày yyyy-MM-dd (UTC) cách hôm nay n ngày. */
const dayKey = (n) => new Date(Date.now() + n * DAY).toISOString().slice(0, 10);
/** Mốc UTC của giờ địa phương `day`T`hh:mm` ở UTC+7. */
const at = (day, hh = 19, mm = 0) => {
  const [y, m, d] = day.split('-').map(Number);
  return Timestamp.fromMillis(Date.UTC(y, m - 1, d, hh - 7, mm));
};
const D0 = dayKey(3);                          // ngày đầu của lịch (tương lai)

const pairPath = (p = P) => `twinPairs/${p}`;
const lockPath = (uid) => `twinActive/${uid}`;
const schedulePath = (s = S1, p = P) => `${pairPath(p)}/schedules/${s}`;
const overridePath = (day, s = S1, p = P) => `${schedulePath(s, p)}/overrides/${day}`;
const sessionPath = (s, day, p = P) => `${pairPath(p)}/sessions/${s}_${day}`;
const inbox = (uid, id) => `users/${uid}/notifications/${id}`;
const otherOf = (p, uid) => p.split('_').find((x) => x !== uid);

const profile = (username, friendCount = 0) => ({
  username, displayName: username.toUpperCase(), searchName: username, avatarUrl: null, bio: '',
  friendCount, createdAt: ago(30 * DAY)
});
const friendship = (a, b, acceptedAt = FRIEND_SINCE) => ({
  users: [a, b], requesterId: a, addresseeId: b, status: 'accepted', createdAt: ago(2 * DAY), acceptedAt
});
const notice = (type, actorId, sourceId, extra = {}) => ({
  type, actorId, sourceId, postId: null, conversationId: null, createdAt: serverTimestamp(), isRead: false, ...extra
});

/** Cặp như app ghi lúc mời (trước serverTimestamp). */
const pairDoc = (p = P, over = {}) => ({
  members: p.split('_'), inviterId: p.split('_')[0], status: 'invited', generation: 1, friendSince: FRIEND_SINCE,
  scopeVersion: 1, invitedAt: serverTimestamp(), acceptedAt: null, endedAt: null, endedBy: null, endReason: null, ...over
});
/** Cặp đã có sẵn (seed, không qua rules). */
const pairSeed = (p = P, over = {}) => pairDoc(p, {
  status: 'active', invitedAt: ago(HOUR), acceptedAt: ago(HOUR), ...over
});

const seed = (data) => env.withSecurityRulesDisabled(async (ctx) => {
  const db = ctx.firestore();
  for (const [path, value] of Object.entries(data)) await setDoc(doc(db, path), value);
});
const unseed = (...paths) => env.withSecurityRulesDisabled(async (ctx) => {
  for (const path of paths) await deleteDoc(doc(ctx.firestore(), path));
});
/** Cặp active + khoá của cả hai (dùng cho lịch và các ca ngừng). */
const seedActive = (p = P, gen = 1, over = {}) => seed({
  [pairPath(p)]: pairSeed(p, { generation: gen, ...over }),
  [lockPath(p.split('_')[0])]: { pairId: p, generation: gen },
  [lockPath(p.split('_')[1])]: { pairId: p, generation: gen }
});

// ---------------------------------------------------------------- thao tác như app (một lệnh ghi)

/** pair.invite: tạo cặp (hoặc mời lại) + khoá của mình + thông báo cho bạn. */
function invite(uid, p = P, { over = {}, gen = 1, reinvite = false, lock = true, note = true, noteId, noteTo } = {}) {
  const db = as(uid);
  const other = otherOf(p, uid);
  const b = writeBatch(db);
  if (reinvite) {
    b.update(doc(db, pairPath(p)), {
      inviterId: uid, status: 'invited', generation: gen, friendSince: FRIEND_SINCE, scopeVersion: 1,
      invitedAt: serverTimestamp(), acceptedAt: null, endedAt: null, endedBy: null, endReason: null, ...over
    });
  } else {
    b.set(doc(db, pairPath(p)), pairDoc(p, { inviterId: uid, generation: gen, ...over }));
  }
  if (lock) b.set(doc(db, lockPath(uid)), { pairId: p, generation: gen });
  if (note) {
    b.set(doc(db, inbox(noteTo ?? other, noteId ?? `twin_invite_${p}_${gen}`)), notice('TWINSHOT_INVITE', uid, p));
  }
  return b.commit();
}
/** pair.accept: active + khoá của mình. */
function accept(uid, p = P, { gen = 1, lock = true, over = {} } = {}) {
  const db = as(uid);
  const b = writeBatch(db).update(doc(db, pairPath(p)), { status: 'active', acceptedAt: serverTimestamp(), ...over });
  if (lock) b.set(doc(db, lockPath(uid)), { pairId: p, generation: gen });
  return b.commit();
}
/** Kết thúc cặp (declined / revoked / stopped / unfriended) và xoá các khoá được liệt kê. */
function end(uid, reason, unlock = [], p = P) {
  const db = as(uid);
  const b = writeBatch(db).update(doc(db, pairPath(p)),
    { status: 'ended', endedAt: serverTimestamp(), endedBy: uid, endReason: reason });
  for (const u of unlock) b.delete(doc(db, lockPath(u)));
  return b.commit();
}

// Huỷ bạn / chặn / kết bạn lại qua rules thật (chép từ rules.test.js). Cần friendCount đúng.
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
  batch.set(doc(db, 'blocks', me + '_' + other), { blockerId: me, blockedId: other, createdAt: serverTimestamp() });
  return batch.commit();
}
const unfriend = () => changeFriendship(as('binh'), 'binh', 'an', false).commit();
const refriend = async () => {
  await setDoc(doc(as('binh'), `friendships/${P}`), {
    users: ['an', 'binh'], requesterId: 'binh', addresseeId: 'an', status: 'pending', createdAt: serverTimestamp()
  });
  await changeFriendship(as('an'), 'an', 'binh', true).commit();
  let since;
  await env.withSecurityRulesDisabled(async (ctx) => {
    since = (await getDoc(doc(ctx.firestore(), `friendships/${P}`))).data().acceptedAt;
  });
  return since;
};

// ---------------------------------------------------------------- lịch

const terms = (over = {}) => ({
  activity: 'dinner', title: 'Ăn tối cùng nhau', prompt: 'Món tối nay', mode: 'simultaneous',
  startLocal: `${D0}T19:00`, zoneId: ZONE, startAt: at(D0), durationMin: 30, relayHours: 24, repeat: 'weekly', ...over
});
/** Lịch như app ghi khi đề xuất (trước serverTimestamp). */
const scheduleDoc = (uid = 'an', over = {}) => ({
  generation: 1, ...terms(), version: 1, proposedBy: uid, awaiting: otherOf(P, uid), acceptedVersion: null,
  status: 'proposed', replaces: null, fromDay: null, endDay: null, replacedBy: null,
  createdAt: serverTimestamp(), updatedAt: serverTimestamp(), updatedBy: uid, ...over
});
/** Lịch có sẵn (seed). Mặc định: an đề xuất, binh đã đồng ý v1. */
const scheduleSeed = (over = {}) => scheduleDoc('an', {
  status: 'agreed', acceptedVersion: 1, createdAt: ago(HOUR), updatedAt: ago(HOUR), updatedBy: 'binh', ...over
});
/** schedule.propose: lịch + thông báo twin_sched_<s>_1 cho người được chờ. */
function propose(uid, s = S1, over = {}, { note = true, noteTo, noteId } = {}) {
  const db = as(uid);
  const other = otherOf(P, uid);
  const b = writeBatch(db).set(doc(db, schedulePath(s)), scheduleDoc(uid, over));
  if (note) b.set(doc(db, inbox(noteTo ?? other, noteId ?? `twin_sched_${s}_1`)), notice('TWINSHOT_SCHEDULE', uid, s));
  return b.commit();
}
/** Cập nhật lịch (đóng dấu updatedAt/updatedBy) + tuỳ chọn thông báo. */
function schedUpdate(uid, s, fields, { note, noteTo, extra } = {}) {
  const db = as(uid);
  const b = writeBatch(db).update(doc(db, schedulePath(s)),
    { ...fields, updatedAt: serverTimestamp(), updatedBy: uid });
  if (extra) extra(b, db);
  if (note) b.set(doc(db, inbox(noteTo ?? otherOf(P, uid), note)), notice('TWINSHOT_SCHEDULE', uid, s));
  return b.commit();
}

// ---------------------------------------------------------------- ngoại lệ một lần

const ovDoc = (uid, over = {}) => ({
  startLocal: `${dayKey(10)}T20:00`, startAt: at(dayKey(10), 20), cancelled: false, version: 1,
  proposedBy: uid, awaiting: otherOf(P, uid), acceptedVersion: null, status: 'proposed',
  updatedAt: serverTimestamp(), updatedBy: uid, ...over
});
const cancelDoc = (uid, v = 1) => ovDoc(uid, {
  startLocal: null, startAt: null, cancelled: true, version: v, acceptedVersion: v, status: 'agreed'
});
function writeOverride(uid, day, data, { note = true, noteTo, noteId, s = S1, update = false } = {}) {
  const db = as(uid);
  const ref = doc(db, overridePath(day, s));
  const b = writeBatch(db);
  if (update) b.update(ref, data); else b.set(ref, data);
  if (note) {
    b.set(doc(db, inbox(noteTo ?? otherOf(P, uid), noteId ?? `twin_over_${s}_${day}_${data.version ?? 1}`)),
      notice('TWINSHOT_SCHEDULE', uid, `${s}_${day}`));
  }
  return b.commit();
}

// ---------------------------------------------------------------- môi trường

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-lokap',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') }
  });
});

after(async () => env?.cleanup());

beforeEach(async () => {
  await env.clearFirestore();
  await seed({
    'users/an': profile('an', 2), 'users/binh': profile('binh', 2), 'users/chi': profile('chi', 2), 'users/dung': profile('dung'),
    [`friendships/${P}`]: friendship('an', 'binh'),
    'friendships/an_chi': friendship('an', 'chi'),
    'friendships/binh_chi': friendship('binh', 'chi')
  });
});

describe('TwinShot 5a · mặc định từ chối', () => {
  test('người ngoài không đọc, không ghi cặp và khoá', async () => {
    await assertSucceeds(invite('an'));
    await assertFails(getDoc(doc(as('dung'), pairPath())));
    await assertFails(getDoc(doc(as('dung'), lockPath('an'))));
    await assertFails(setDoc(doc(as('dung'), lockPath('an')), { pairId: P, generation: 1 }));
    await assertFails(updateDoc(doc(as('dung'), pairPath()), { status: 'active', acceptedAt: serverTimestamp() }));
    await assertFails(getDoc(doc(env.unauthenticatedContext().firestore(), pairPath())));
  });

  test('không có trường vị trí ở cặp, khoá, lịch, ngoại lệ (R55)', async () => {
    for (const key of ['lat', 'lng', 'geo', 'location', 'address']) {
      await assertFails(invite('an', P, { over: { [key]: 1 } }));
      const db = as('an');
      await assertFails(writeBatch(db).set(doc(db, pairPath()), pairDoc())
        .set(doc(db, lockPath('an')), { pairId: P, generation: 1, [key]: 1 }).commit());
    }
    await assertSucceeds(invite('an'));
    await accept('binh');
    for (const key of ['lat', 'lng', 'geo', 'location', 'address']) {
      await assertFails(propose('an', S1, { [key]: 16.06 }));
    }
    await assertSucceeds(propose('an', S1));
    await seed({ [schedulePath(S2)]: scheduleSeed() });
    for (const key of ['lat', 'lng', 'geo', 'location', 'address']) {
      await assertFails(writeOverride('an', dayKey(10), ovDoc('an', { [key]: 1 }), { s: S2 }));
    }
    await assertSucceeds(writeOverride('an', dayKey(10), ovDoc('an'), { s: S2 }));
  });
});

describe('TwinShot 5a · mời (R01, R20)', () => {
  test('mời bạn: cặp + khoá của mình + thông báo trong một lệnh', async () => {
    await assertSucceeds(invite('an'));
    const pair = (await getDoc(doc(as('binh'), pairPath()))).data();
    assert.equal(pair.status, 'invited');
    assert.equal(pair.generation, 1);
    assert.deepEqual((await getDoc(doc(as('an'), lockPath('an')))).data(), { pairId: P, generation: 1 });
    const note = (await getDoc(doc(as('binh'), inbox('binh', `twin_invite_${P}_1`)))).data();
    assert.equal(note.type, 'TWINSHOT_INVITE');
    assert.equal(note.sourceId, P);
  });

  test('chỉ mời được bạn bè: chưa là bạn / đang chờ / chưa xác minh email bị từ chối', async () => {
    await seed({ 'users/em': profile('em') });
    await assertFails(invite('an', 'an_dung'));
    await seed({ 'friendships/an_em': { ...friendship('an', 'em'), status: 'pending', acceptedAt: null } });
    await assertFails(invite('an', 'an_em', { over: { friendSince: null } }));
    const db = as('an', false);
    await assertFails(writeBatch(db).set(doc(db, pairPath()), pairDoc())
      .set(doc(db, lockPath('an')), { pairId: P, generation: 1 }).commit());
    await assertSucceeds(invite('an'));
  });

  test('bị chặn một chiều nào cũng không mời được', async () => {
    await seed({ 'blocks/binh_an': { blockerId: 'binh', blockedId: 'an', createdAt: ago(MIN) } });
    await assertFails(invite('an', P, { note: false }));
    await unseed('blocks/binh_an');
    await seed({ 'blocks/an_binh': { blockerId: 'an', blockedId: 'binh', createdAt: ago(MIN) } });
    await assertFails(invite('an', P, { note: false }));
    await unseed('blocks/an_binh');
    await assertSucceeds(invite('an'));
  });

  test('friendSince phải đúng acceptedAt; bạn cũ không có acceptedAt thì null', async () => {
    await assertFails(invite('an', P, { over: { friendSince: ago(2 * DAY) } }));
    await assertFails(invite('an', P, { over: { friendSince: null } }));
    const legacy = friendship('an', 'chi');
    delete legacy.acceptedAt;
    await seed({ 'friendships/an_chi': legacy });
    await assertSucceeds(invite('an', 'an_chi', { over: { friendSince: null } }));
  });

  test('cặp phải có khoá đi kèm; khoá phải có cặp vừa mời', async () => {
    await assertFails(invite('an', P, { lock: false }));
    await assertFails(setDoc(doc(as('an'), lockPath('an')), { pairId: P, generation: 1 }));
    await assertFails(invite('an', P, { over: { generation: 2 } }));          // khoá gen 1, cặp gen 2
    await assertFails(invite('an', P, { over: { inviterId: 'binh' } }));
    await assertFails(invite('an', P, { over: { status: 'active' } }));
    await assertFails(invite('an', P, { over: { scopeVersion: 2 } }));
    await assertFails(invite('an', P, { over: { invitedAt: ago(MIN) } }));
    await assertFails(invite('an', P, { over: { members: ['binh', 'an'] } }));
    await assertSucceeds(invite('an'));
  });

  test('id cặp phải là id friendships đã sắp xếp', async () => {
    const db = as('an');
    await assertFails(writeBatch(db).set(doc(db, 'twinPairs/binh_an'), pairDoc('an_binh'))
      .set(doc(db, lockPath('an')), { pairId: 'binh_an', generation: 1 }).commit());
  });

  test('thông báo mời: chỉ cùng lệnh mời, đúng id generation, đúng khoá', async () => {
    await assertFails(invite('an', P, { noteId: `twin_invite_${P}_2` }));
    await assertFails(invite('an', P, { noteTo: 'chi' }));
    const db = as('an');
    const base = () => writeBatch(db).set(doc(db, pairPath()), pairDoc())
      .set(doc(db, lockPath('an')), { pairId: P, generation: 1 });
    await assertFails(base().set(doc(db, inbox('binh', `twin_invite_${P}_1`)),
      notice('TWINSHOT_INVITE', 'an', P, { postId: 'x' })).commit());
    await assertFails(base().set(doc(db, inbox('binh', `twin_invite_${P}_1`)),
      notice('TWINSHOT_INVITE', 'an', P, { message: 'chào' })).commit());
    await assertFails(base().set(doc(db, inbox('binh', `twin_invite_${P}_1`)),
      notice('TWINSHOT_INVITE', 'an', 'an_chi')).commit());
    await assertSucceeds(invite('an', P, { note: false }));
    // gửi riêng về sau (không cùng lệnh mời) bị từ chối
    await assertFails(setDoc(doc(db, inbox('binh', `twin_invite_${P}_1`)), notice('TWINSHOT_INVITE', 'an', P)));
    // người nhận đọc được, người gửi thì không
    await assertFails(getDoc(doc(db, inbox('binh', `twin_invite_${P}_1`))));
  });
});

describe('TwinShot 5a · lời mời trùng, đọc cặp (R02, R11)', () => {
  test('mời trùng bị từ chối; người mời đọc lại được lời mời cũ', async () => {
    await assertSucceeds(invite('an'));
    await assertFails(invite('an', P, { note: false }));                     // set lên doc có sẵn = update
    await assertFails(invite('binh', P, { note: false }));                   // bên kia mời ngược cũng không
    const pair = await assertSucceeds(getDoc(doc(as('an'), pairPath())));
    assert.equal(pair.data().inviterId, 'an');
  });

  test('thành viên get được cặp chưa có (giao dịch mời đọc trước); người ngoài thì không', async () => {
    const got = await assertSucceeds(getDoc(doc(as('binh'), pairPath())));
    assert.equal(got.exists(), false);
    await assertFails(getDoc(doc(as('dung'), pairPath())));
    await assertFails(getDoc(doc(as('an'), 'twinPairs/binh_an')));
    // giao dịch như app: đọc cặp, khoá, quan hệ bạn rồi mới ghi
    const db = as('an');
    await assertSucceeds(runTransaction(db, async (tx) => {
      const pr = await tx.get(doc(db, pairPath()));
      const lk = await tx.get(doc(db, lockPath('an')));
      const fr = await tx.get(doc(db, `friendships/${P}`));
      assert.equal(pr.exists() || lk.exists(), false);
      tx.set(doc(db, pairPath()), pairDoc(P, { friendSince: fr.data().acceptedAt }));
      tx.set(doc(db, lockPath('an')), { pairId: P, generation: 1 });
      tx.set(doc(db, inbox('binh', `twin_invite_${P}_1`)), notice('TWINSHOT_INVITE', 'an', P));
    }));
  });

  test('list cặp chỉ với members array-contains chính mình', async () => {
    await assertSucceeds(invite('an'));
    const db = as('binh');
    const res = await assertSucceeds(getDocs(query(collection(db, 'twinPairs'), where('members', 'array-contains', 'binh'))));
    assert.equal(res.size, 1);
    await assertFails(getDocs(collection(db, 'twinPairs')));
    await assertFails(getDocs(query(collection(db, 'twinPairs'), where('members', 'array-contains', 'an'))));
  });
});

describe('TwinShot 5a · một liên kết mỗi người (C01, R03)', () => {
  test('đang có liên kết thì không mời người khác, không nhận lời người khác', async () => {
    await seedActive();
    await assertFails(invite('an', 'an_chi'));
    // chi mời an được (khoá của chi), nhưng an không nhận được khi khoá còn sống
    await assertSucceeds(invite('chi', 'an_chi'));
    await assertFails(accept('an', 'an_chi'));
    // binh cũng đang giữ khoá an_binh
    await seed({ 'users/em': profile('em', 1), 'friendships/binh_em': friendship('binh', 'em') });
    await assertSucceeds(invite('em', 'binh_em'));
    await assertFails(accept('binh', 'binh_em'));
  });

  test('đang chờ trả lời một lời mời thì cũng không mời người khác', async () => {
    await assertSucceeds(invite('an'));
    await assertFails(invite('an', 'an_chi'));
  });

  test('khoá cũ (cặp ended / khác generation / không còn) được ghi đè khi mời', async () => {
    await seed({ [pairPath()]: pairSeed(P, { status: 'ended', endedAt: ago(MIN), endedBy: 'an', endReason: 'stopped' }),
      [lockPath('an')]: { pairId: P, generation: 1 } });
    await assertSucceeds(invite('an', 'an_chi'));

    await env.clearFirestore();
    await seed({ 'users/an': profile('an', 2), 'users/chi': profile('chi', 2), 'friendships/an_chi': friendship('an', 'chi'),
      [pairPath()]: pairSeed(P, { generation: 2 }), [lockPath('an')]: { pairId: P, generation: 1 } });
    await assertSucceeds(invite('an', 'an_chi'));

    await env.clearFirestore();
    await seed({ 'users/an': profile('an', 2), 'users/chi': profile('chi', 2), 'friendships/an_chi': friendship('an', 'chi'),
      [lockPath('an')]: { pairId: P, generation: 1 } });
    await assertSucceeds(invite('an', 'an_chi'));
  });

  test('chưa nhận lời thì chưa có lịch chung', async () => {
    await assertSucceeds(invite('an'));
    await assertFails(propose('an'));
    await assertFails(propose('binh'));
  });
});

describe('TwinShot 5a · nhận lời (R04)', () => {
  test('người được mời nhận: active + khoá của mình', async () => {
    await invite('an');
    await assertSucceeds(accept('binh'));
    assert.equal((await getDoc(doc(as('an'), pairPath()))).data().status, 'active');
    assert.deepEqual((await getDoc(doc(as('binh'), lockPath('binh')))).data(), { pairId: P, generation: 1 });
  });

  test('người mời, người ngoài, thiếu khoá, sai generation, đổi trường khác bị từ chối', async () => {
    await invite('an');
    await assertFails(accept('an'));
    await assertFails(accept('dung'));
    await assertFails(accept('binh', P, { lock: false }));
    await assertFails(accept('binh', P, { gen: 2 }));
    await assertFails(accept('binh', P, { over: { scopeVersion: 2 } }));
    await assertFails(accept('binh', P, { over: { acceptedAt: ago(MIN) } }));
    await assertFails(accept('binh', P, { over: { generation: 2 }, gen: 2 }));
    await assertSucceeds(accept('binh'));
  });

  test('hết là bạn hoặc bị chặn thì không nhận được', async () => {
    await invite('an');
    await seed({ 'blocks/an_binh': { blockerId: 'an', blockedId: 'binh', createdAt: ago(MIN) } });
    await assertFails(accept('binh'));
    await unseed('blocks/an_binh');
    await unfriend();
    await assertFails(accept('binh'));
    const since = await refriend();
    assert.notDeepEqual(since, FRIEND_SINCE);
    await assertFails(accept('binh'));                                       // kết bạn lại: acceptedAt mới ≠ friendSince
  });

  test('nhận lời khi khoá cũ của mình đã stale thì ghi đè được', async () => {
    await invite('an');
    await seed({ 'twinPairs/binh_chi': pairSeed('binh_chi', { status: 'ended', endedAt: ago(MIN), endedBy: 'chi', endReason: 'stopped' }),
      [lockPath('binh')]: { pairId: 'binh_chi', generation: 1 } });
    await assertSucceeds(accept('binh'));
  });
});

describe('TwinShot 5a · từ chối, thu hồi mở khoá người mời (R05, R06)', () => {
  test('từ chối: ended/declined và xoá khoá người mời cùng lệnh; người mời mời được người khác', async () => {
    await invite('an');
    await assertFails(end('binh', 'declined'));                              // để lại khoá của an
    await assertFails(end('an', 'declined', ['an']));                        // người mời không "từ chối"
    await assertFails(end('binh', 'revoked', ['an']));
    await assertSucceeds(end('binh', 'declined', ['an']));
    const pair = (await getDoc(doc(as('an'), pairPath()))).data();
    assert.equal(pair.endReason, 'declined');
    assert.equal(pair.endedBy, 'binh');
    assert.equal((await getDoc(doc(as('an'), lockPath('an')))).exists(), false);
    await assertSucceeds(invite('an', 'an_chi'));
  });

  test('không thể đổi trạng thái tuỳ ý hoặc dùng lý do của một giai đoạn khác', async () => {
    await invite('an');
    await assertFails(end('binh', 'stopped', ['an']));
    await assertFails(end('an', 'unfriended', ['an']));
    await assertFails(accept('binh', P, { over: { status: 'other' } }));
    await assertSucceeds(accept('binh'));
    await assertFails(end('binh', 'declined', ['an', 'binh']));
    await assertFails(end('an', 'revoked', ['an', 'binh']));
    await assertSucceeds(end('an', 'stopped', ['an', 'binh']));
  });

  test('từ chối với giờ máy hoặc endedBy người khác bị từ chối', async () => {
    await invite('an');
    const db = as('binh');
    await assertFails(writeBatch(db).update(doc(db, pairPath()),
      { status: 'ended', endedAt: ago(0), endedBy: 'binh', endReason: 'declined' }).delete(doc(db, lockPath('an'))).commit());
    await assertFails(writeBatch(db).update(doc(db, pairPath()),
      { status: 'ended', endedAt: serverTimestamp(), endedBy: 'an', endReason: 'declined' }).delete(doc(db, lockPath('an'))).commit());
  });

  test('thu hồi: chỉ người mời, chỉ khi còn invited, nhả khoá của mình', async () => {
    await invite('an');
    await assertFails(end('an', 'revoked'));                                 // giữ khoá
    await assertFails(end('binh', 'revoked', ['an']));
    await assertSucceeds(end('an', 'revoked', ['an']));
    await assertSucceeds(invite('an', 'an_chi'));

    await env.clearFirestore();
    await seed({ 'users/an': profile('an', 2), 'users/binh': profile('binh', 2), [`friendships/${P}`]: friendship('an', 'binh') });
    await seedActive();
    await assertFails(end('an', 'revoked', ['an']));                         // đã active thì là "ngừng"
  });
});

describe('TwinShot 5a · xoá khoá twinActive (R07)', () => {
  test('đọc khoá: chủ khoá, thành viên của cặp khoá trỏ tới; không người ngoài, không khi trỏ cặp khác/không có', async () => {
    await seedActive();
    await seed({ [lockPath('chi')]: { pairId: 'binh_chi', generation: 1 } });
    await assertSucceeds(getDoc(doc(as('an'), lockPath('an'))));
    await assertSucceeds(getDoc(doc(as('binh'), lockPath('an'))));
    await assertFails(getDoc(doc(as('dung'), lockPath('an'))));
    await assertFails(getDoc(doc(as('an'), lockPath('chi'))));               // trỏ binh_chi, an không thuộc cặp đó
    await assertFails(getDoc(doc(as('an'), lockPath('dung'))));              // không có thì người khác không đọc
    await assertSucceeds(getDoc(doc(as('dung'), lockPath('dung'))));
  });

  test('chủ khoá tự dọn khoá stale; không xoá khoá đang sống một mình', async () => {
    await seedActive();
    await assertFails(deleteDoc(doc(as('an'), lockPath('an'))));
    await seed({ [pairPath()]: pairSeed(P, { status: 'ended', endedAt: ago(MIN), endedBy: 'binh', endReason: 'stopped' }) });
    await assertSucceeds(deleteDoc(doc(as('an'), lockPath('an'))));
    await seed({ [pairPath()]: pairSeed(P, { generation: 2 }) });            // khoá binh gen 1, cặp gen 2
    await assertSucceeds(deleteDoc(doc(as('binh'), lockPath('binh'))));
    await seed({ [lockPath('chi')]: { pairId: 'an_chi', generation: 1 } });  // cặp không có
    await assertSucceeds(deleteDoc(doc(as('chi'), lockPath('chi'))));
    await assertSucceeds(deleteDoc(doc(as('dung'), lockPath('dung'))));      // không có: không làm gì
  });

  test('người kia chỉ xoá khoá trỏ ĐÚNG cặp + generation vừa kết thúc cùng lệnh', async () => {
    await seedActive(P, 2, { generation: 2 });
    await seed({ [lockPath('binh')]: { pairId: P, generation: 1 } });       // khoá binh sai generation (stale)
    await assertFails(deleteDoc(doc(as('an'), lockPath('binh'))));            // cặp chưa ended
    await assertFails(end('an', 'stopped', ['an', 'binh']));                  // xoá khoá sai generation bị từ chối
    await assertSucceeds(end('an', 'stopped', ['an']));                       // khoá gen 1 không còn giữ cặp gen 2
  });

  test('không xoá được khoá trỏ cặp khác; người ngoài không xoá', async () => {
    await seedActive();
    await seed({ [lockPath('chi')]: { pairId: 'binh_chi', generation: 1 }, 'twinPairs/binh_chi':
      pairSeed('binh_chi', { status: 'ended', endedAt: ago(MIN), endedBy: 'binh', endReason: 'stopped' }) });
    await assertFails(deleteDoc(doc(as('an'), lockPath('chi'))));
    await assertFails(deleteDoc(doc(as('dung'), lockPath('an'))));
    await assertFails(end('an', 'stopped', ['an', 'binh', 'chi']));
    await assertSucceeds(deleteDoc(doc(as('binh'), lockPath('chi'))));       // binh thuộc binh_chi, cặp đã ended
  });

  test('khoá chỉ ghi đè khi stale, sai hình dạng bị từ chối', async () => {
    await seedActive();
    await assertFails(setDoc(doc(as('an'), lockPath('an')), { pairId: P, generation: 1 }));
    await assertFails(setDoc(doc(as('an'), lockPath('binh')), { pairId: P, generation: 1 }));
  });
});

describe('TwinShot 5a · ngừng liên kết, huỷ bạn, chặn (R08, R09, R12)', () => {
  test('ngừng: ended/stopped và xoá cả hai khoá', async () => {
    await seedActive();
    await assertFails(end('an', 'stopped', ['an']));                         // để lại khoá binh
    await assertFails(end('dung', 'stopped', ['an', 'binh']));
    await assertFails(end('an', 'unfriended', ['an', 'binh']));             // còn là bạn
    await assertSucceeds(end('an', 'stopped', ['an', 'binh']));
    await assertSucceeds(invite('binh', 'binh_chi'));
  });

  test('ngừng khi đang invited bị từ chối (dùng thu hồi/từ chối)', async () => {
    await invite('an');
    await assertFails(end('an', 'stopped', ['an']));
  });

  test('huỷ bạn: đóng đọc ngay, máy nào thấy trước đóng cặp unfriended', async () => {
    await seedActive();
    await seed({ [schedulePath()]: scheduleSeed() });
    await assertSucceeds(getDoc(doc(as('binh'), schedulePath())));
    await unfriend();
    await assertFails(getDoc(doc(as('binh'), schedulePath())));
    await assertFails(getDocs(query(collection(as('binh'), `${pairPath()}/schedules`), where('generation', '==', 1))));
    await assertSucceeds(getDoc(doc(as('binh'), pairPath())));               // cặp vẫn đọc được để đóng
    await assertFails(end('binh', 'unfriended', ['binh']));                  // để lại khoá an
    await assertSucceeds(end('binh', 'unfriended', ['an', 'binh']));
    await assertFails(getDoc(doc(as('an'), schedulePath())));
  });

  test('huỷ bạn rồi kết bạn lại: đóng unfriended, nội dung cũ không mở lại', async () => {
    await seedActive();
    await seed({ [schedulePath()]: scheduleSeed() });
    await unfriend();
    const since = await refriend();
    await assertFails(getDoc(doc(as('binh'), schedulePath())));               // acceptedAt mới ≠ friendSince
    await assertFails(end('binh', 'unfriended', ['binh']));                  // để lại khoá an
    await assertSucceeds(end('binh', 'unfriended', ['an', 'binh']));
    // mời lại: generation + 1, friendSince = acceptedAt mới
    await assertFails(invite('an', P, { reinvite: true, gen: 2 }));          // friendSince cũ
    await assertFails(invite('an', P, { reinvite: true, gen: 1, over: { friendSince: since } }));
    await assertSucceeds(invite('an', P, { reinvite: true, gen: 2, over: { friendSince: since } }));
    await assertFails(getDoc(doc(as('binh'), schedulePath())));               // lịch gen 1 không mở lại
  });

  test('chặn: đóng đọc lịch và ngoại lệ, đóng cặp unfriended', async () => {
    await seedActive();
    await seed({ [schedulePath()]: scheduleSeed(), [overridePath(dayKey(10))]: ovDoc('an', { updatedAt: ago(MIN) }) });
    await assertSucceeds(getDoc(doc(as('binh'), overridePath(dayKey(10)))));
    await assertSucceeds(blockPair(as('an'), 'an', 'binh', true));
    await assertFails(getDoc(doc(as('binh'), schedulePath())));
    await assertFails(getDoc(doc(as('binh'), overridePath(dayKey(10)))));
    await assertFails(getDocs(collection(as('binh'), `${schedulePath()}/overrides`)));
    await assertSucceeds(end('binh', 'unfriended', ['an', 'binh']));
  });

  test('đóng unfriended cả khi mới invited', async () => {
    await invite('an');
    await unfriend();
    await assertSucceeds(end('binh', 'unfriended', ['an']));
  });
});

describe('TwinShot 5a · mời lại sau khi kết thúc (R10)', () => {
  const ended = (over = {}) => pairSeed(P, { status: 'ended', endedAt: ago(MIN), endedBy: 'binh', endReason: 'declined', ...over });

  test('mời lại: generation + 1, khoá cũ stale được ghi đè, thông báo id mới', async () => {
    await seed({ [pairPath()]: ended(), [lockPath('an')]: { pairId: P, generation: 1 } });
    await assertFails(invite('an', P, { reinvite: true, gen: 1 }));
    await assertFails(invite('an', P, { reinvite: true, gen: 3 }));
    await assertFails(invite('an', P, { reinvite: true, gen: 2, noteId: `twin_invite_${P}_1` }));
    await assertSucceeds(invite('an', P, { reinvite: true, gen: 2 }));
    assert.equal((await getDoc(doc(as('binh'), pairPath()))).data().generation, 2);
    // bên kia nhận lời đúng generation mới
    await assertFails(accept('binh', P, { gen: 1 }));
    await assertSucceeds(accept('binh', P, { gen: 2 }));
  });

  test('không mời lại cặp đang active / invited', async () => {
    await seedActive();
    await assertFails(invite('an', P, { reinvite: true, gen: 2 }));
    await seed({ [pairPath()]: pairSeed(P, { status: 'invited', acceptedAt: null }) });
    await assertFails(invite('binh', P, { reinvite: true, gen: 2 }));
  });
});

describe('TwinShot 5a · lịch hẹn: đề xuất (R13, R14)', () => {
  beforeEach(() => seedActive());

  test('đề xuất lịch + thông báo cho người kia', async () => {
    await assertSucceeds(propose('an'));
    const note = (await getDoc(doc(as('binh'), inbox('binh', `twin_sched_${S1}_1`)))).data();
    assert.equal(note.type, 'TWINSHOT_SCHEDULE');
    assert.equal(note.sourceId, S1);
    const sc = (await getDoc(doc(as('binh'), schedulePath()))).data();
    assert.equal(sc.awaiting, 'binh');
  });

  test('sai hoạt động / chế độ / giờ / id / phiên bản / trường thừa bị từ chối', async () => {
    const bad = [
      { activity: 'party' }, { mode: 'burst' }, { title: '' }, { title: 'x'.repeat(61) }, { prompt: 'x'.repeat(201) },
      { startLocal: `${D0} 19:00` }, { startAt: at(dayKey(5)) }, { zoneId: 'Asia/Ho Chi Minh' },
      { durationMin: 4 }, { durationMin: 181 }, { relayHours: 0 }, { relayHours: 73 }, { repeat: 'monthly' },
      { durationMin: 30.5 }, { generation: 2 }, { version: 2 }, { proposedBy: 'binh' }, { awaiting: 'an' },
      { acceptedVersion: 1 }, { status: 'agreed' }, { endDay: D0 }, { replacedBy: S2 },
      { createdAt: ago(0) }, { updatedAt: ago(0) }, { updatedBy: 'binh' }, { fromDay: D0 }, { extra: 1 }
    ];
    for (const over of bad) await assertFails(propose('an', S1, over, { note: false }));
    await assertFails(propose('an', 'not-a-hex-id', {}, { note: false }));
    await assertFails(propose('dung', S1, { proposedBy: 'dung' }, { note: false }));
    const db = as('an', false);
    await assertFails(setDoc(doc(db, schedulePath()), scheduleDoc('an')));
    await assertSucceeds(propose('an', S1, {}, { note: false }));
  });

  test('startAt lệch múi giờ hợp lý vẫn nhận (UTC-12..UTC+14)', async () => {
    await assertSucceeds(propose('an', S1, { zoneId: 'Pacific/Kiritimati', startLocal: `${D0}T00:30`, startAt: at(D0, 0 + 7 - 14, 30) }, { note: false }));
    await assertSucceeds(propose('an', S2, { zoneId: 'Etc/GMT+12', startLocal: `${D0}T23:30`, startAt: at(D0, 23 + 7 + 12, 30) }, { note: false }));
  });

  test('đọc lịch: thành viên khi liên kết mở; list cần lọc đúng generation', async () => {
    await propose('an');
    const db = as('binh');
    await assertSucceeds(getDocs(query(collection(db, `${pairPath()}/schedules`), where('generation', '==', 1))));
    await assertFails(getDocs(collection(db, `${pairPath()}/schedules`)));
    await assertFails(getDocs(query(collection(db, `${pairPath()}/schedules`), where('generation', '==', 0))));
    await assertFails(getDoc(doc(as('dung'), schedulePath())));
    await assertFails(getDoc(doc(as('chi'), schedulePath())));
    const missing = await assertSucceeds(getDoc(doc(db, schedulePath(S2))));
    assert.equal(missing.exists(), false);
  });

  test('cặp đã ngừng thì không đọc, không đề xuất', async () => {
    await propose('an');
    await end('an', 'stopped', ['an', 'binh']);
    await assertFails(getDoc(doc(as('binh'), schedulePath())));
    await assertFails(propose('an', S2));
  });

  test('thông báo lịch: chỉ cùng lệnh ghi lịch, đúng người, không gửi lại cùng id', async () => {
    await assertFails(propose('an', S1, {}, { noteTo: 'chi' }));
    await assertFails(propose('an', S1, {}, { noteId: `twin_sched_${S1}_2` }));
    await assertFails(propose('an', S1, {}, { noteId: `twin_over_${S1}_${D0}_1` }));
    await seed({ [inbox('binh', `twin_sched_${S1}_1`)]: { ...notice('TWINSHOT_SCHEDULE', 'an', S1), createdAt: ago(MIN) } });
    await assertFails(propose('an'));                                        // id đã có: set = update, bị từ chối
    await unseed(inbox('binh', `twin_sched_${S1}_1`));
    await assertSucceeds(propose('an', S1, {}, { note: false }));
    await assertFails(setDoc(doc(as('an'), inbox('binh', `twin_sched_${S1}_1`)), notice('TWINSHOT_SCHEDULE', 'an', S1)));
  });
});

describe('TwinShot 5a · lịch hẹn: đề xuất lại, đồng ý, từ chối, huỷ (R15, R16, R17, C02)', () => {
  beforeEach(async () => {
    await seedActive();
    await propose('an');
  });

  test('đề xuất lại: chỉ người đang được chờ, version + 1, thông báo id mới', async () => {
    await assertFails(schedUpdate('an', S1, { title: 'Khác', version: 2, proposedBy: 'an', awaiting: 'binh' }));
    await assertFails(schedUpdate('binh', S1, { title: 'Khác', proposedBy: 'binh', awaiting: 'an' }));
    await assertFails(schedUpdate('binh', S1, { title: 'Khác', version: 3, proposedBy: 'binh', awaiting: 'an' }));
    await assertFails(schedUpdate('binh', S1, { generation: 2, version: 2, proposedBy: 'binh', awaiting: 'an' }));
    await assertFails(schedUpdate('binh', S1, { mode: 'burst', version: 2, proposedBy: 'binh', awaiting: 'an' }));
    await assertSucceeds(schedUpdate('binh', S1,
      { startLocal: `${D0}T20:00`, startAt: at(D0, 20), version: 2, proposedBy: 'binh', awaiting: 'an' },
      { note: `twin_sched_${S1}_2` }));
    assert.equal((await getDoc(doc(as('an'), inbox('an', `twin_sched_${S1}_2`)))).data().sourceId, S1);
  });

  test('đồng ý đúng phiên bản hiện tại; phiên bản cũ không xác nhận được (C02)', async () => {
    await assertFails(schedUpdate('an', S1, { status: 'agreed', acceptedVersion: 1 }));          // người đề xuất
    await assertFails(schedUpdate('binh', S1, { status: 'agreed', acceptedVersion: 2 }));
    await assertFails(schedUpdate('binh', S1, { status: 'agreed', acceptedVersion: 1, title: 'Khác' }));
    // binh đề xuất giờ khác → v2; an đồng ý với v1 đã thấy trước đó bị từ chối
    await schedUpdate('binh', S1, { startLocal: `${D0}T20:00`, startAt: at(D0, 20), version: 2, proposedBy: 'binh', awaiting: 'an' });
    await assertFails(schedUpdate('an', S1, { status: 'agreed', acceptedVersion: 1 }, { note: `twin_sched_${S1}_1` }));
    await assertFails(schedUpdate('binh', S1, { status: 'agreed', acceptedVersion: 2 }));
    await assertSucceeds(schedUpdate('an', S1, { status: 'agreed', acceptedVersion: 2 }, { note: `twin_sched_${S1}_2` }));
    const note = (await getDoc(doc(as('binh'), inbox('binh', `twin_sched_${S1}_2`)))).data();
    assert.equal(note.actorId, 'an');
    // đã hẹn thì không đề xuất lại được (đổi giờ = "Chỉ lần này" hoặc "Từ hôm nay")
    await assertFails(schedUpdate('an', S1, { title: 'Khác', version: 3, proposedBy: 'an', awaiting: 'binh' }));
    await assertFails(schedUpdate('binh', S1, { title: 'Khác', version: 3, proposedBy: 'binh', awaiting: 'an' }));
  });

  test('đồng ý: thông báo về người đề xuất; gửi người khác bị từ chối', async () => {
    await assertFails(schedUpdate('binh', S1, { status: 'agreed', acceptedVersion: 1 }, { note: `twin_sched_${S1}_1`, noteTo: 'chi' }));
    await assertSucceeds(schedUpdate('binh', S1, { status: 'agreed', acceptedVersion: 1 }, { note: `twin_sched_${S1}_1` }));
  });

  test('đóng dấu updatedAt/updatedBy bắt buộc', async () => {
    const db = as('binh');
    await assertFails(updateDoc(doc(db, schedulePath()), { status: 'agreed', acceptedVersion: 1, updatedAt: ago(0), updatedBy: 'binh' }));
    await assertFails(updateDoc(doc(db, schedulePath()), { status: 'agreed', acceptedVersion: 1, updatedAt: serverTimestamp(), updatedBy: 'an' }));
    await assertFails(updateDoc(doc(db, schedulePath()), { status: 'agreed', acceptedVersion: 1 }));
  });

  test('từ chối: người được chờ; thông báo về người đề xuất', async () => {
    await assertFails(schedUpdate('an', S1, { status: 'declined' }));
    await assertFails(schedUpdate('binh', S1, { status: 'declined', acceptedVersion: 1 }));
    await assertSucceeds(schedUpdate('binh', S1, { status: 'declined' }, { note: `twin_sched_${S1}_1` }));
    await assertFails(schedUpdate('binh', S1, { status: 'agreed', acceptedVersion: 1 }));
  });

  test('huỷ: đề xuất của mình hoặc lịch đã hẹn; không huỷ đề xuất của người kia; huỷ không gửi thông báo', async () => {
    await assertFails(schedUpdate('binh', S1, { status: 'cancelled' }));
    await assertSucceeds(schedUpdate('an', S1, { status: 'cancelled' }));
    await assertFails(schedUpdate('binh', S1, { status: 'agreed', acceptedVersion: 1 }));

    await seed({ [schedulePath(S2)]: scheduleSeed() });
    await assertFails(schedUpdate('binh', S2, { status: 'cancelled' }, { note: `twin_sched_${S2}_1` }));
    await assertFails(schedUpdate('binh', S2, { status: 'cancelled', title: 'Khác' }));
    await assertSucceeds(schedUpdate('binh', S2, { status: 'cancelled' }));
  });

  test('người ngoài không ghi lịch', async () => {
    await assertFails(schedUpdate('dung', S1, { status: 'declined' }));
    await assertFails(schedUpdate('chi', S1, { status: 'declined' }));
  });
});

describe('TwinShot 5a · "Từ hôm nay" (R18)', () => {
  const FROM = dayKey(10);
  beforeEach(async () => {
    await seedActive();
    await seed({ [schedulePath(S1)]: scheduleSeed({ repeat: 'daily' }) });
  });
  const replace = (over = {}) => ({
    replaces: S1, fromDay: FROM, startLocal: `${FROM}T21:00`, startAt: at(FROM, 21), repeat: 'daily', ...over
  });
  const agreeNew = (oldFields) => schedUpdate('binh', S2, { status: 'agreed', acceptedVersion: 1 }, {
    note: `twin_sched_${S2}_1`,
    extra: oldFields && ((b, db) => b.update(doc(db, schedulePath(S1)),
      { ...oldFields, updatedAt: serverTimestamp(), updatedBy: 'binh' }))
  });

  test('đề xuất lịch thay thế: lịch cũ phải đang hẹn, ngày đầu không trước fromDay', async () => {
    await assertFails(propose('an', S2, replace({ fromDay: null })));
    await assertFails(propose('an', S2, replace({ replaces: S2 })));
    await assertFails(propose('an', S2, replace({ startLocal: `${D0}T21:00`, startAt: at(D0, 21) })));
    await assertFails(propose('an', S2, replace({ replaces: 'c'.repeat(32) })));
    await assertSucceeds(propose('an', S2, replace()));
  });

  test('đồng ý lịch mới phải kết thúc lịch cũ cùng lệnh, endDay = fromDay', async () => {
    await propose('an', S2, replace());
    await assertFails(agreeNew(null));
    await assertFails(agreeNew({ endDay: dayKey(11), replacedBy: S2 }));
    await assertFails(agreeNew({ endDay: FROM, replacedBy: 'c'.repeat(32) }));
    await assertFails(schedUpdate('binh', S1, { endDay: FROM, replacedBy: S2 }));                    // endDay một mình
    await assertSucceeds(agreeNew({ endDay: FROM, replacedBy: S2 }));
    const old = (await getDoc(doc(as('an'), schedulePath(S1)))).data();
    assert.equal(old.endDay, FROM);
    assert.equal(old.status, 'agreed');
    await assertFails(schedUpdate('an', S1, { endDay: dayKey(12), replacedBy: S2 }));               // chỉ một lần
  });

  test('lịch cũ chưa hẹn thì không thay thế được', async () => {
    await seed({ [schedulePath(S1)]: scheduleSeed({ status: 'proposed', acceptedVersion: null, awaiting: 'binh' }) });
    await assertFails(propose('an', S2, replace()));
  });
});

describe('TwinShot 5a · "Chỉ lần này" / "Huỷ lần này" (R19)', () => {
  const D7 = dayKey(10);                                  // D0 + 7: một lần của lịch hằng tuần
  beforeEach(async () => {
    await seedActive();
    await seed({ [schedulePath()]: scheduleSeed() });     // weekly từ D0
  });

  test('đề xuất giờ khác cho một lần + thông báo; người kia đồng ý + thông báo về', async () => {
    await assertSucceeds(writeOverride('an', D7, ovDoc('an')));
    assert.equal((await getDoc(doc(as('binh'), inbox('binh', `twin_over_${S1}_${D7}_1`)))).data().sourceId, `${S1}_${D7}`);
    const agree = (uid, v) => writeOverride(uid, D7, {
      status: 'agreed', acceptedVersion: v, updatedAt: serverTimestamp(), updatedBy: uid
    }, { update: true, noteId: `twin_over_${S1}_${D7}_${v}` });
    await assertFails(agree('an', 1));                                       // người đề xuất
    await assertFails(agree('binh', 2));
    await assertSucceeds(agree('binh', 1));
    assert.equal((await getDoc(doc(as('an'), inbox('an', `twin_over_${S1}_${D7}_1`)))).data().actorId, 'binh');
    // đã đồng ý: không đề xuất lại giờ khác (chỉ còn huỷ)
    await assertFails(writeOverride('an', D7, ovDoc('an', { version: 2 })));
    await assertFails(writeOverride('binh', D7, ovDoc('binh', { version: 2 })));
    await assertSucceeds(writeOverride('binh', D7, cancelDoc('binh', 2)));
  });

  test('đề xuất ngược khi đang được chờ; người đề xuất không tự ghi đè', async () => {
    await writeOverride('an', D7, ovDoc('an'));
    await assertFails(writeOverride('an', D7, ovDoc('an', { version: 2 })));
    await assertFails(writeOverride('binh', D7, ovDoc('binh', { version: 1 })));
    await assertSucceeds(writeOverride('binh', D7, ovDoc('binh', { version: 2, startLocal: `${D7}T21:00`, startAt: at(D7, 21) })));
    const decline = writeOverride('an', D7, { status: 'declined', acceptedVersion: null, updatedAt: serverTimestamp(), updatedBy: 'an' },
      { update: true, noteId: `twin_over_${S1}_${D7}_2` });
    await assertSucceeds(decline);
    await assertSucceeds(writeOverride('an', D7, ovDoc('an', { version: 3 })));                   // sau khi từ chối: v + 1
  });

  test('ngày không phải một lần của lịch bị từ chối', async () => {
    await assertFails(writeOverride('an', dayKey(6), ovDoc('an')));          // weekly: k % 7 ≠ 0
    await assertFails(writeOverride('an', dayKey(-4), ovDoc('an')));         // trước ngày đầu
    await assertFails(writeOverride('an', '2026-1-05', ovDoc('an')));
    await seed({ [schedulePath()]: scheduleSeed({ endDay: D7 }) });
    await assertFails(writeOverride('an', D7, ovDoc('an')));                 // ≥ endDay
    await assertSucceeds(writeOverride('an', D0, ovDoc('an')));
  });

  test('lịch chưa hẹn hoặc đã có buổi cho ngày đó thì không đổi', async () => {
    await seed({ [sessionPath(S1, D7)]: { generation: 1 } });
    await assertFails(writeOverride('an', D7, ovDoc('an')));
    await assertFails(writeOverride('an', D7, cancelDoc('an')));
    await seed({ [schedulePath(S2)]: scheduleSeed({ status: 'proposed', acceptedVersion: null, awaiting: 'binh' }) });
    await assertFails(writeOverride('an', D7, ovDoc('an'), { s: S2 }));
  });

  test('giờ mới phải ở tương lai, đúng định dạng, đúng người, có đóng dấu', async () => {
    const bad = [
      { startAt: ago(MIN) }, { startLocal: `${D7} 20:00` }, { startAt: null }, { cancelled: true }, { version: 2 },
      { proposedBy: 'binh' }, { awaiting: 'an' }, { acceptedVersion: 1 }, { status: 'agreed' },
      { updatedAt: ago(0) }, { updatedBy: 'binh' }, { note: 'x' }
    ];
    for (const over of bad) await assertFails(writeOverride('an', D7, ovDoc('an', over), { note: false }));
    await assertFails(writeOverride('dung', D7, ovDoc('dung'), { note: false }));
    await assertSucceeds(writeOverride('an', D7, ovDoc('an'), { note: false }));
  });

  test('huỷ một lần: một phía, ghi thẳng agreed + cancelled, có thông báo', async () => {
    await assertFails(writeOverride('an', D7, { ...cancelDoc('an'), acceptedVersion: null }));
    await assertFails(writeOverride('an', D7, { ...cancelDoc('an'), startAt: at(D7, 20) }));
    await assertSucceeds(writeOverride('an', D7, cancelDoc('an')));
    assert.equal((await getDoc(doc(as('binh'), inbox('binh', `twin_over_${S1}_${D7}_1`)))).exists(), true);
  });

  test('thông báo ngoại lệ: đúng phiên bản, không gửi riêng', async () => {
    await assertFails(writeOverride('an', D7, ovDoc('an'), { noteId: `twin_over_${S1}_${D7}_2` }));
    await assertFails(writeOverride('an', D7, ovDoc('an'), { noteTo: 'chi' }));
    await assertSucceeds(writeOverride('an', D7, ovDoc('an'), { note: false }));
    await assertFails(setDoc(doc(as('an'), inbox('binh', `twin_over_${S1}_${D7}_1`)),
      notice('TWINSHOT_SCHEDULE', 'an', `${S1}_${D7}`)));
  });

  test('đọc ngoại lệ: thành viên khi liên kết mở; người ngoài không', async () => {
    await writeOverride('an', D7, ovDoc('an'));
    await assertSucceeds(getDocs(collection(as('binh'), `${schedulePath()}/overrides`)));
    await assertSucceeds(getDoc(doc(as('binh'), overridePath(D7))));
    await assertFails(getDoc(doc(as('dung'), overridePath(D7))));
    await assertFails(getDocs(collection(as('chi'), `${schedulePath()}/overrides`)));
  });
});

// ================================================================ đợt 2 (5b/5c): phòng hẹn, lượt chụp, nhật ký

const SEC = 1000;
const REQ = 'c'.repeat(32);                                  // requestId = public id Cloudinary của lượt
const minute = (ms) => Math.floor(ms / MIN) * MIN;
const localIso = (ms) => new Date(ms + 7 * HOUR).toISOString();   // giờ địa phương UTC+7
const dayOf = (ms) => localIso(ms).slice(0, 10);
const hhmmOf = (ms) => localIso(ms).slice(11, 16);
const ts = (ms) => Timestamp.fromMillis(ms);

/** Lịch đã hẹn có một lần lúc T: lần đầu cách T `daysBefore` ngày (none: 0). */
const roomSchedule = (T, { daysBefore = 7, repeat = 'daily', ...over } = {}) => {
  const first = T - daysBefore * DAY;
  return scheduleSeed({ startLocal: `${dayOf(first)}T${hhmmOf(first)}`, startAt: ts(first), repeat, ...over });
};
const deadlineOf = (d) => ts(d.startAt.toMillis() + (d.mode === 'relay' ? d.relayHours * HOUR : d.durationMin * MIN));
/** Buổi như app ghi lúc mở phòng (trước serverTimestamp); deadline tự tính nếu không truyền. */
const sessionDoc = (T, over = {}) => {
  const d = {
    generation: 1, scheduleVersion: 1, activity: 'dinner', title: 'Ăn tối cùng nhau', mode: 'simultaneous', windowSec: 30,
    startAt: ts(T), durationMin: 30, relayHours: 24, ready: {}, armedAt: null, submitted: {}, withdrawn: {}, switchVotes: {},
    status: 'waiting', createdAt: serverTimestamp(), ...over
  };
  if (!('deadline' in over)) d.deadline = deadlineOf(d);
  return d;
};
const sessionSeed = (T, over = {}) => sessionDoc(T, { createdAt: ago(MIN), ...over });
const sidOf = (day, s = S1) => `${s}_${day}`;
const sessPath = (sid, p = P) => `${pairPath(p)}/sessions/${sid}`;
const shotPath = (sid, u, p = P) => `${sessPath(sid, p)}/shots/${u}`;
const journalPath = (sid, p = P) => `${pairPath(p)}/journal/${sid}`;

const shotDoc = (uid, over = {}, req = REQ) => {
  const id = `lokap/twinshot/${uid}/${req}`;
  return {
    imageUrl: `https://res.cloudinary.com/lokap-demo/image/upload/v1765800000/${id}.jpg`, imagePublicId: id,
    capturedAtDevice: ago(2 * SEC), clockOffsetMs: -350, utcOffsetMin: 420, submittedAt: serverTimestamp(),
    message: 'Bát phở tối nay', cityLabel: 'Đà Nẵng', ...over
  };
};
const shotSeed = (uid, over = {}) => shotDoc(uid, { submittedAt: ago(MIN), ...over });
const journalDoc = (day, over = {}) => ({
  generation: 1, day, activity: 'dinner', title: 'Ăn tối cùng nhau', members: P.split('_'), createdAt: serverTimestamp(),
  exportConsent: {}, ...over
});
const consent = (state = 'GRANTED', over = {}) => ({ state, scopeVersion: 1, updatedAt: serverTimestamp(), ...over });

/** Cặp active + lịch S1 (theo mode của buổi) + buổi seed lúc T. */
async function seedRoom(T = minute(Date.now() + 5 * MIN), over = {}, sched = {}) {
  await seedActive();
  const session = sessionSeed(T, over);
  await seed({
    [schedulePath()]: roomSchedule(T, { mode: session.mode, durationMin: session.durationMin, relayHours: session.relayHours, ...sched }),
    [sessPath(sidOf(dayOf(T)))]: session
  });
  return { T, day: dayOf(T), sid: sidOf(dayOf(T)) };
}
const readAs = async (uid, path) => (await getDoc(doc(as(uid), path))).data();
const readRaw = async (path) => {
  let data;
  await env.withSecurityRulesDisabled(async (ctx) => { data = (await getDoc(doc(ctx.firestore(), path))).data(); });
  return data;
};
const countRaw = async (path) => {
  let n;
  await env.withSecurityRulesDisabled(async (ctx) => { n = (await getDocs(collection(ctx.firestore(), path))).size; });
  return n;
};

/** session.create như app (TX: đọc buổi, chưa có thì ghi). */
function createSession(uid, sid, data) {
  const db = as(uid);
  return runTransaction(db, async (tx) => {
    const ref = doc(db, sessPath(sid));
    if ((await tx.get(ref)).exists()) return 'existing';
    tx.set(ref, data);
    return 'created';
  });
}
const sessUpdate = (uid, sid, fields) => updateDoc(doc(as(uid), sessPath(sid)), fields);
const beat = (uid, sid) => sessUpdate(uid, sid, { [`ready.${uid}`]: serverTimestamp() });
const armWrite = (uid, sid, over = {}) =>
  sessUpdate(uid, sid, { [`ready.${uid}`]: serverTimestamp(), armedAt: serverTimestamp(), status: 'armed', ...over });

/** shot.submit như worker: chỉ đọc buổi + lượt của mình (không bao giờ đọc lượt bên kia). */
function submitTx(uid, sid, shot = shotDoc(uid)) {
  const db = as(uid);
  return runTransaction(db, async (tx) => {
    const sRef = doc(db, sessPath(sid));
    const ss = await tx.get(sRef);
    const mine = await tx.get(doc(db, shotPath(sid, uid)));
    if (mine.exists()) return 'AlreadySent';
    const s = ss.data();
    if (!['waiting', 'armed'].includes(s.status)) return `Closed(${s.status})`;
    const otherDone = s.submitted[otherOf(P, uid)] === true;
    tx.set(doc(db, shotPath(sid, uid)), shot);
    tx.update(sRef, {
      [`submitted.${uid}`]: true, [`switchVotes.${uid}`]: deleteField(), ...(otherDone ? { status: 'done' } : {})
    });
    if (otherDone) {
      tx.set(doc(db, journalPath(sid)), {
        generation: s.generation, day: sid.split('_')[1], activity: s.activity, title: s.title,
        members: P.split('_'), createdAt: serverTimestamp(), exportConsent: {}
      });
    }
    return otherDone ? 'Second' : 'First';
  });
}
/** Ghi lượt bằng batch thô để thử từng biến thể. */
function submitBatch(uid, sid, { shot = shotDoc(uid), session = { [`submitted.${uid}`]: true }, journal } = {}) {
  const db = as(uid);
  const b = writeBatch(db);
  if (shot) b.set(doc(db, shotPath(sid, uid)), shot);
  if (session) b.update(doc(db, sessPath(sid)), session);
  if (journal) b.set(doc(db, journalPath(sid)), journal);
  return b.commit();
}
/** shot.withdraw: xoá lượt + withdrawn + xoá nhật ký (tuỳ chọn bỏ từng phần). */
function withdrawBatch(uid, sid, { shot = true, session = true, journal = true, sessionFields } = {}) {
  const db = as(uid);
  const b = writeBatch(db);
  if (shot) b.delete(doc(db, shotPath(sid, uid)));
  if (session) b.update(doc(db, sessPath(sid)), sessionFields ?? { [`withdrawn.${uid}`]: true, status: 'withdrawn' });
  if (journal) b.delete(doc(db, journalPath(sid)));
  return b.commit();
}
/** Buổi Bí mật đã xong: hai lượt + nhật ký (seed). */
async function seedDone(mode = 'secret', journalOver = {}) {
  const room = await seedRoom(minute(Date.now() - 5 * MIN), { mode, status: 'done', submitted: { an: true, binh: true },
    armedAt: mode === 'simultaneous' ? ago(4 * MIN) : null });
  await seed({
    [shotPath(room.sid, 'an')]: shotSeed('an'), [shotPath(room.sid, 'binh')]: shotSeed('binh'),
    [journalPath(room.sid)]: journalDoc(room.day, { createdAt: ago(MIN), ...journalOver })
  });
  return room;
}

describe('TwinShot 5b · mở phòng: buổi phải khớp lịch đã đồng ý (R30, duyệt §6 5b)', () => {
  beforeEach(() => seedActive());
  const T = () => minute(Date.now() + 5 * MIN);
  const setup = async (t, sched = {}, s = S1) => {
    await seed({ [schedulePath(s)]: roomSchedule(t, sched) });
    return sidOf(dayOf(t), s);
  };

  test('tạo buổi đúng lịch; máy thứ hai thấy buổi đã có, ghi đè bị từ chối', async () => {
    const t = T();
    const sid = await setup(t);
    assert.equal(await assertSucceeds(createSession('binh', sid, sessionDoc(t))), 'created');
    assert.equal(await assertSucceeds(createSession('an', sid, sessionDoc(t))), 'existing');
    await assertFails(setDoc(doc(as('an'), sessPath(sid)), sessionDoc(t)));
    const ss = await readAs('an', sessPath(sid));
    assert.equal(ss.status, 'waiting');
    assert.equal(ss.windowSec, 30);
  });

  test('mode, windowSec, deadline, phiên bản, generation, điều khoản khác lịch bị từ chối', async () => {
    const t = T();
    const sid = await setup(t);
    const bad = [
      { mode: 'secret' }, { mode: 'relay' }, { windowSec: 60 }, { deadline: ts(t + 60 * MIN) }, { durationMin: 60 },
      { relayHours: 12 }, { scheduleVersion: 0 }, { generation: 2 }, { activity: 'study' }, { title: 'Khác' },
      { ready: { binh: serverTimestamp() } }, { armedAt: serverTimestamp() }, { submitted: { binh: true } },
      { withdrawn: { binh: true } }, { switchVotes: { binh: 'relay' } }, { status: 'armed' }, { createdAt: ago(0) },
      { startAt: ts(t + 2 * HOUR) }, { extra: 1 }
    ];
    for (const over of bad) await assertFails(createSession('binh', sid, sessionDoc(t, over)));
    const missing = sessionDoc(t);
    delete missing.switchVotes;
    await assertFails(createSession('binh', sid, missing));
    await assertSucceeds(createSession('binh', sid, sessionDoc(t)));
  });

  test('Tiếp nối: deadline = startAt + relayHours, không phải + durationMin', async () => {
    const t = T();
    const sid = await setup(t, { mode: 'relay' });
    await assertFails(createSession('an', sid, sessionDoc(t, { mode: 'relay', deadline: ts(t + 30 * MIN) })));
    await assertSucceeds(createSession('an', sid, sessionDoc(t, { mode: 'relay' })));
    assert.equal((await readAs('an', sessPath(sid))).deadline.toMillis(), t + 24 * HOUR);
  });

  test('lịch chưa hẹn / đã huỷ / id sai / người ngoài / cặp chưa active bị từ chối', async () => {
    const t = T();
    const sid = await setup(t, { status: 'proposed', acceptedVersion: null, awaiting: 'binh' });
    await assertFails(createSession('binh', sid, sessionDoc(t, { scheduleVersion: null })));
    const sid2 = await setup(t, { status: 'cancelled' }, S2);
    await assertFails(createSession('binh', sid2, sessionDoc(t)));
    await seed({ [schedulePath()]: roomSchedule(t) });
    await assertFails(createSession('binh', `${S1}_${dayOf(t).replaceAll('-', '')}`, sessionDoc(t)));
    await assertFails(createSession('chi', sid, sessionDoc(t)));
    await assertFails(setDoc(doc(as('binh', false), sessPath(sid)), sessionDoc(t)));
    await seed({ [pairPath()]: pairSeed(P, { status: 'invited', acceptedAt: null }) });
    await assertFails(createSession('binh', sid, sessionDoc(t)));
  });

  test('giờ mở phòng: từ startAt − 60 phút tới deadline', async () => {
    const early = minute(Date.now() + 65 * MIN);
    await assertFails(createSession('an', await setup(early), sessionDoc(early)));
    const ok = minute(Date.now() + 55 * MIN);
    await assertSucceeds(createSession('an', await setup(ok, {}, S2), sessionDoc(ok)));
    const late = minute(Date.now() - 40 * MIN);                       // deadline = late + 30 phút đã qua
    await seed({ [schedulePath(S1)]: roomSchedule(late) });
    await assertFails(createSession('an', sidOf(dayOf(late)), sessionDoc(late)));
    const running = minute(Date.now() - 20 * MIN);
    await seed({ [schedulePath(S1)]: roomSchedule(running) });
    await assertSucceeds(createSession('an', sidOf(dayOf(running)), sessionDoc(running)));
  });
});

describe('TwinShot 5b · giờ của từng lần lặp, ngoại lệ, endDay (R31)', () => {
  beforeEach(() => seedActive());
  const base = () => minute(Date.now() - 50 * MIN);                  // durationMin 180: còn hạn với lệch ±1–2 giờ

  test('hằng ngày: lệch ±1 giờ (giờ mùa hè) nhận, lệch 2 giờ từ chối', async () => {
    const t = base();
    await seed({ [schedulePath()]: roomSchedule(t, { durationMin: 180 }) });
    const sid = sidOf(dayOf(t));
    await assertFails(createSession('an', sid, sessionDoc(t - 2 * HOUR, { durationMin: 180 })));
    await assertSucceeds(createSession('an', sid, sessionDoc(t - HOUR, { durationMin: 180 })));
  });

  test('hằng tuần: chỉ ngày cách lần đầu bội của 7; một lần: đúng startAt', async () => {
    const t = base();
    await seed({ [schedulePath(S1)]: roomSchedule(t, { repeat: 'weekly', daysBefore: 6, durationMin: 180 }) });
    await assertFails(createSession('an', sidOf(dayOf(t), S1), sessionDoc(t, { durationMin: 180 })));
    await seed({ [schedulePath(S1)]: roomSchedule(t, { repeat: 'weekly', daysBefore: 14, durationMin: 180 }) });
    await assertSucceeds(createSession('an', sidOf(dayOf(t), S1), sessionDoc(t, { durationMin: 180 })));
    await seed({ [schedulePath(S2)]: roomSchedule(t, { repeat: 'none', daysBefore: 0, durationMin: 180 }) });
    await assertFails(createSession('an', sidOf(dayOf(t), S2), sessionDoc(t + MIN, { durationMin: 180 })));
    await assertSucceeds(createSession('an', sidOf(dayOf(t), S2), sessionDoc(t, { durationMin: 180 })));
  });

  test('ngoại lệ đã đồng ý: theo giờ ngoại lệ; đã huỷ: không mở; đang đề xuất: theo lịch', async () => {
    const t = minute(Date.now() - 10 * MIN);
    const day = dayOf(t);
    const moved = t + 30 * MIN;
    await seed({
      [schedulePath()]: roomSchedule(t),
      [overridePath(day)]: ovDoc('an', { startLocal: `${day}T${hhmmOf(moved)}`, startAt: ts(moved), status: 'agreed',
        acceptedVersion: 1, updatedAt: ago(HOUR) })
    });
    await assertFails(createSession('an', sidOf(day), sessionDoc(t)));
    await assertSucceeds(createSession('an', sidOf(day), sessionDoc(moved)));
    await seed({ [schedulePath(S2)]: roomSchedule(t), [overridePath(day, S2)]: { ...cancelDoc('an'), updatedAt: ago(HOUR) } });
    await assertFails(createSession('an', sidOf(day, S2), sessionDoc(t)));
    await assertFails(createSession('an', sidOf(day, S2), sessionDoc(moved)));
    await seed({ [overridePath(day, S2)]: ovDoc('an', { startAt: ts(moved), updatedAt: ago(HOUR) }) });   // proposed
    await assertSucceeds(createSession('an', sidOf(day, S2), sessionDoc(t)));
  });

  test('ngày ≥ endDay (lịch đã được thay "Từ hôm nay") không mở', async () => {
    const t = base();
    await seed({ [schedulePath()]: roomSchedule(t, { endDay: dayOf(t), replacedBy: S2, durationMin: 180 }) });
    await assertFails(createSession('an', sidOf(dayOf(t)), sessionDoc(t, { durationMin: 180 })));
    await seed({ [schedulePath()]: roomSchedule(t, { endDay: dayOf(t + DAY), replacedBy: S2, durationMin: 180 }) });
    await assertSucceeds(createSession('an', sidOf(dayOf(t)), sessionDoc(t, { durationMin: 180 })));
  });
});

describe('TwinShot 5b · điều khoản bị khoá, Sẵn sàng, rời phòng (R32, R33)', () => {
  test('không sửa mode / windowSec / startAt / deadline / generation … khi không có phiếu', async () => {
    const { sid, T } = await seedRoom();
    const bad = [
      { mode: 'secret' }, { mode: 'relay', deadline: ts(T + 24 * HOUR) }, { windowSec: 60 }, { startAt: ts(T + MIN) },
      { deadline: ts(T + HOUR) }, { generation: 2 }, { scheduleVersion: 2 }, { durationMin: 60 }, { relayHours: 1 },
      { title: 'Khác' }, { activity: 'sky' }, { createdAt: ago(0) }, { status: 'done' }, { status: 'withdrawn' },
      { armedAt: serverTimestamp() }, { lat: 16.06 }
    ];
    for (const over of bad) {
      await assertFails(sessUpdate('an', sid, over));
      await assertFails(sessUpdate('an', sid, { ...over, 'ready.an': serverTimestamp() }));
    }
    await assertSucceeds(beat('an', sid));
    assert.equal((await readAs('an', sessPath(sid))).mode, 'simultaneous');
  });

  test('nhịp Sẵn sàng: giờ server, khoá của mình, trong khung giờ', async () => {
    const { sid } = await seedRoom();
    await assertFails(sessUpdate('an', sid, { 'ready.an': Timestamp.now() }));
    await assertFails(sessUpdate('an', sid, { 'ready.binh': serverTimestamp() }));
    await assertFails(sessUpdate('chi', sid, { 'ready.chi': serverTimestamp() }));
    await assertFails(sessUpdate('an', sid, { ready: { an: serverTimestamp(), binh: serverTimestamp() } }));
    await assertSucceeds(beat('an', sid));
    await assertSucceeds(beat('binh', sid));
    await assertSucceeds(beat('an', sid));                                   // nhịp sau ghi đè giờ của mình
  });

  test('Sẵn sàng trước startAt − 10 phút, sau deadline, hoặc buổi đã xong bị từ chối', async () => {
    const early = await seedRoom(minute(Date.now() + 15 * MIN));
    await assertFails(beat('an', early.sid));
    const late = minute(Date.now() - 40 * MIN);
    await seed({ [sessPath(sidOf(dayOf(late), S2))]: sessionSeed(late), [schedulePath(S2)]: roomSchedule(late) });
    await assertFails(beat('an', sidOf(dayOf(late), S2)));
    const now = minute(Date.now() + 5 * MIN);
    const S3 = 'd'.repeat(32);
    await seed({ [sessPath(sidOf(dayOf(now), S3))]: sessionSeed(now, { status: 'done' }) });
    await assertFails(beat('an', sidOf(dayOf(now), S3)));
    const open = minute(Date.now() + 9 * MIN);
    const S4 = 'e'.repeat(32);
    await seed({ [sessPath(sidOf(dayOf(open), S4))]: sessionSeed(open) });
    await assertSucceeds(beat('an', sidOf(dayOf(open), S4)));
  });

  test('rời phòng: bỏ khoá ready của mình, kể cả sau khi liên kết đóng; không bỏ của người kia', async () => {
    const { sid } = await seedRoom();
    await beat('an', sid);
    await beat('binh', sid);
    await assertFails(sessUpdate('an', sid, { 'ready.binh': deleteField() }));
    await assertSucceeds(sessUpdate('an', sid, { 'ready.an': deleteField() }));
    assert.deepEqual(Object.keys((await readAs('binh', sessPath(sid))).ready), ['binh']);
    await end('an', 'stopped', ['an', 'binh']);
    await assertFails(beat('binh', sid));                                    // liên kết đóng: không còn nhịp
    await assertSucceeds(sessUpdate('binh', sid, { 'ready.binh': deleteField() }));
    assert.deepEqual((await readRaw(sessPath(sid))).ready, {});
  });
});

describe('TwinShot 5b · mốc chung Đồng thời (R34, C04)', () => {
  test('chốt mốc khi ready bên kia còn mới, cùng lệnh làm mới ready của mình', async () => {
    const { sid } = await seedRoom(undefined, { ready: { binh: ago(10 * SEC) } });
    await assertFails(armWrite('an', sid, { armedAt: Timestamp.now() }));                // giờ máy
    await assertFails(sessUpdate('an', sid, { armedAt: serverTimestamp(), status: 'armed' }));   // thiếu ready của mình
    await assertFails(armWrite('an', sid, { status: 'waiting' }));
    await assertFails(armWrite('an', sid, { 'ready.binh': serverTimestamp() }));
    await assertFails(armWrite('chi', sid));
    await assertSucceeds(armWrite('an', sid));
    const ss = await readAs('binh', sessPath(sid));
    assert.equal(ss.status, 'armed');
    assert.equal(ss.armedAt.toMillis(), ss.ready.an.toMillis());
  });

  test('Sẵn sàng cũ (> 60 giây) không chốt được mốc; bên kia gia hạn thì chốt được', async () => {
    const { sid } = await seedRoom(undefined, { ready: { binh: ago(70 * SEC) } });
    await assertFails(armWrite('an', sid));
    await seed({ [sessPath(sid)]: sessionSeed(minute(Date.now() + 5 * MIN), {}) });
    await assertFails(armWrite('an', sid));                                  // bên kia chưa sẵn sàng
    await assertSucceeds(beat('binh', sid));
    await assertSucceeds(armWrite('an', sid));
  });

  test('armedAt chỉ một lần; hai máy cùng chốt chỉ một lần ghi', async () => {
    const { sid } = await seedRoom(undefined, { ready: { an: ago(5 * SEC), binh: ago(5 * SEC) } });
    const armTx = (uid) => {
      const db = as(uid);
      return runTransaction(db, async (tx) => {
        const ref = doc(db, sessPath(sid));
        const s = (await tx.get(ref)).data();
        if (s.armedAt != null) return 'already';
        tx.update(ref, { [`ready.${uid}`]: serverTimestamp(), armedAt: serverTimestamp(), status: 'armed' });
        return 'armed';
      });
    };
    // Bên thua: SDK thử lại và thấy armedAt, hoặc bị từ chối (app coi là "chưa", nhịp sau thấy đã armed).
    const results = await Promise.allSettled([armTx('an'), armTx('binh')]);
    assert.equal(results.filter((r) => r.status === 'fulfilled' && r.value === 'armed').length, 1);
    for (const [i, r] of results.entries()) {
      if (r.status === 'rejected') assert.equal(await armTx(['an', 'binh'][i]), 'already');
      else if (r.value !== 'armed') assert.equal(r.value, 'already');
    }
    const first = (await readRaw(sessPath(sid))).armedAt.toMillis();
    await assertFails(armWrite('an', sid));
    await assertFails(armWrite('binh', sid, { status: 'armed' }));
    await assertFails(sessUpdate('an', sid, { armedAt: serverTimestamp(), 'ready.an': serverTimestamp() }));
    assert.equal((await readRaw(sessPath(sid))).armedAt.toMillis(), first);
    await assertSucceeds(beat('an', sid));                                   // vẫn đánh nhịp sau khi armed
  });
});

describe('TwinShot 5b · gửi lượt chụp (R35, R37, C07, C09)', () => {
  const armed = () => seedRoom(undefined, { status: 'armed', armedAt: ago(10 * SEC), ready: { an: ago(10 * SEC), binh: ago(10 * SEC) } });

  test('lượt đầu: ảnh + submitted.{mình} cùng lệnh; không đổi trạng thái', async () => {
    const { sid } = await armed();
    assert.equal(await assertSucceeds(submitTx('an', sid)), 'First');
    const ss = await readAs('binh', sessPath(sid));
    assert.deepEqual(ss.submitted, { an: true });
    assert.equal(ss.status, 'armed');
    assert.equal(await countRaw(`${pairPath()}/journal`), 0);
  });

  test('ảnh thiếu submitted, submitted thiếu ảnh, ghi thay người khác bị từ chối', async () => {
    const { sid } = await armed();
    await assertFails(submitBatch('an', sid, { session: null }));
    await assertFails(submitBatch('an', sid, { shot: null }));
    await assertFails(submitBatch('an', sid, { session: { 'submitted.an': false } }));
    await assertFails(submitBatch('an', sid, { session: { 'submitted.an': true, 'submitted.binh': true } }));
    await assertFails(submitBatch('an', sid, { session: { 'submitted.an': true, status: 'done' } }));
    const db = as('an');
    await assertFails(writeBatch(db).set(doc(db, shotPath(sid, 'binh')), shotDoc('binh'))
      .update(doc(db, sessPath(sid)), { 'submitted.binh': true }).commit());
    await assertFails(submitBatch('chi', sid));
    await assertSucceeds(submitBatch('an', sid));
  });

  test('public id, URL, giờ, lời nhắn, thành phố phải đúng dạng; không có trường vị trí', async () => {
    const { sid } = await armed();
    const bad = [
      { imagePublicId: `lokap/twinshot/binh/${REQ}`, imageUrl: `https://res.cloudinary.com/x/image/upload/lokap/twinshot/binh/${REQ}.jpg` },
      { imagePublicId: 'lokap/twinshot/an/cccccccc-cccc-cccc-cccc-cccccccccccc',
        imageUrl: 'https://res.cloudinary.com/x/image/upload/lokap/twinshot/an/cccccccc-cccc-cccc-cccc-cccccccccccc.jpg' },
      { imageUrl: `https://res.cloudinary.com/x/image/upload/lokap/twinshot/an/${'d'.repeat(32)}.jpg` },
      { imageUrl: `http://res.cloudinary.com/x/image/upload/lokap/twinshot/an/${REQ}.jpg` },
      { imageUrl: `https://evil.com/x/image/upload/lokap/twinshot/an/${REQ}.jpg` },
      { capturedAtDevice: Date.now() }, { clockOffsetMs: 1.5 }, { clockOffsetMs: 90000000 }, { utcOffsetMin: 900 },
      { utcOffsetMin: 420.5 }, { submittedAt: Timestamp.now() }, { message: 'x'.repeat(301) }, { cityLabel: '' },
      { cityLabel: 'x'.repeat(41) },
      { lat: 16.06 }, { lng: 108.2 }, { geo: 'x' }, { location: 'x' }, { address: 'x' }, { gps: [16, 108] }
    ];
    for (const over of bad) await assertFails(submitBatch('an', sid, { shot: shotDoc('an', over) }));
    const missing = shotDoc('an');
    delete missing.cityLabel;
    await assertFails(submitBatch('an', sid, { shot: missing }));
    await assertSucceeds(submitBatch('an', sid, { shot: shotDoc('an', { clockOffsetMs: null, cityLabel: null, message: '',
      imageUrl: `https://res.cloudinary.com/lokap-demo/image/upload/lokap/twinshot/an/${REQ}.jpg` }) }));
  });

  test('Đồng thời: chưa chốt mốc không gửi; Bí mật / Tiếp nối không cần mốc', async () => {
    const { sid, T } = await seedRoom();
    await assertFails(submitTx('an', sid));
    await seed({ [sessPath(sid)]: sessionSeed(T, { mode: 'secret' }) });
    await assertSucceeds(submitTx('an', sid));
    await seed({ [sessPath(sid)]: sessionSeed(T, { mode: 'relay' }) });
    await unseed(shotPath(sid, 'an'));
    await assertSucceeds(submitTx('an', sid));
  });

  test('gửi lại sau khi mất ack không tạo gì mới (C07); không sửa được lượt', async () => {
    const { sid } = await armed();
    await assertSucceeds(submitTx('an', sid, shotDoc('an', { message: 'lần 1' })));
    assert.equal(await assertSucceeds(submitTx('an', sid, shotDoc('an', { message: 'lần 2' }))), 'AlreadySent');
    await assertFails(submitBatch('an', sid, { shot: shotDoc('an', { message: 'lần 2' }), session: null }));
    await assertFails(submitBatch('an', sid));
    await assertFails(updateDoc(doc(as('an'), shotPath(sid, 'an')), { message: 'sửa' }));
    assert.equal(await countRaw(`${sessPath(sid)}/shots`), 1);
    assert.equal((await readAs('an', shotPath(sid, 'an'))).message, 'lần 1');
    assert.equal(await countRaw(`${pairPath()}/journal`), 0);
  });

  test('Tiếp nối: gửi được sau durationMin tới startAt + relayHours; quá hạn bị từ chối (C09)', async () => {
    const late = await seedRoom(minute(Date.now() - 25 * HOUR), { mode: 'relay' });
    await assertFails(submitTx('an', late.sid));
    const ok = minute(Date.now() - 23 * HOUR);
    await seed({ [sessPath(sidOf(dayOf(ok), S2))]: sessionSeed(ok, { mode: 'relay' }) });
    await assertSucceeds(submitTx('an', sidOf(dayOf(ok), S2)));
  });

  test('Bí mật quá hạn, trước startAt − 10 phút, buổi done/withdrawn bị từ chối', async () => {
    const late = await seedRoom(minute(Date.now() - 40 * MIN), { mode: 'secret' });
    await assertFails(submitTx('an', late.sid));
    const early = minute(Date.now() + 15 * MIN);
    await seed({ [sessPath(sidOf(dayOf(early), S2))]: sessionSeed(early, { mode: 'secret' }) });
    await assertFails(submitTx('an', sidOf(dayOf(early), S2)));
    const now = minute(Date.now() + 5 * MIN);
    await seed({ [sessPath(sidOf(dayOf(now), S2))]: sessionSeed(now, { mode: 'secret', status: 'withdrawn' }) });
    await assertFails(submitBatch('an', sidOf(dayOf(now), S2)));
    await seed({ [sessPath(sidOf(dayOf(now), S2))]: sessionSeed(now, { mode: 'secret' }) });
    await assertSucceeds(submitTx('an', sidOf(dayOf(now), S2)));
  });
});

describe('TwinShot 5b · lượt thứ hai và nhật ký (R36, R54)', () => {
  const half = async () => {
    const room = await seedRoom(undefined, { mode: 'secret', submitted: { binh: true } });
    await seed({ [shotPath(room.sid, 'binh')]: shotSeed('binh') });
    return room;
  };

  test('lượt thứ hai: done + nhật ký cùng lệnh, không đọc ảnh Bí mật của bên kia', async () => {
    const { sid, day } = await half();
    await assertFails(getDoc(doc(as('an'), shotPath(sid, 'binh'))));        // chưa có lượt của mình: không đọc được
    assert.equal(await assertSucceeds(submitTx('an', sid)), 'Second');
    const ss = await readAs('an', sessPath(sid));
    assert.equal(ss.status, 'done');
    assert.deepEqual(ss.submitted, { an: true, binh: true });
    const j = await readAs('binh', journalPath(sid));
    assert.deepEqual(Object.keys(j).sort(), ['activity', 'createdAt', 'day', 'exportConsent', 'generation', 'members', 'title']);
    assert.equal(j.day, day);
    assert.deepEqual(j.exportConsent, {});
  });

  test('lượt thứ hai thiếu nhật ký hoặc thiếu done bị từ chối', async () => {
    const { sid, day } = await half();
    await assertFails(submitBatch('an', sid, { session: { 'submitted.an': true, status: 'done' } }));
    await assertFails(submitBatch('an', sid, { journal: journalDoc(day) }));
    await assertFails(submitBatch('an', sid, { session: { 'submitted.an': true, status: 'armed' }, journal: journalDoc(day) }));
    await assertSucceeds(submitBatch('an', sid, { session: { 'submitted.an': true, status: 'done' }, journal: journalDoc(day) }));
  });

  test('nhật ký sai (buổi chưa done, thiếu lượt, sai tiêu đề, có ảnh/lời nhắn, đồng ý sẵn) bị từ chối', async () => {
    const { sid, day, T } = await half();
    const second = (journal) => submitBatch('an', sid, { session: { 'submitted.an': true, status: 'done' }, journal });
    const bad = [
      { title: 'Khác' }, { activity: 'sky' }, { day: dayOf(T + DAY) }, { generation: 2 }, { members: ['binh', 'an'] },
      { createdAt: ago(0) }, { exportConsent: { an: { PRINT: consent() } } }, { imageUrl: 'https://res.cloudinary.com/x.jpg' },
      { message: 'hi' }, { lat: 1 }
    ];
    for (const over of bad) await assertFails(second(journalDoc(day, over)));
    await assertFails(setDoc(doc(as('binh'), journalPath(sid)), journalDoc(day)));      // mới một lượt
    await seed({ [sessPath(sid)]: sessionSeed(minute(Date.now() + 5 * MIN), { mode: 'secret', submitted: { an: true, binh: true } }),
      [shotPath(sid, 'an')]: shotSeed('an') });
    await assertFails(setDoc(doc(as('binh'), journalPath(sid)), journalDoc(day)));      // đủ lượt nhưng chưa done
  });

  test('hai người gửi cùng lúc: đúng một nhật ký, buổi done', async () => {
    const { sid } = await seedRoom(undefined, { mode: 'relay' });
    // Bên thua: SDK thử lại (thấy otherDone) hoặc bị từ chối → worker Result.retry() chạy lại giao dịch.
    const results = await Promise.allSettled([submitTx('an', sid), submitTx('binh', sid)]);
    const final = [];
    for (const [i, r] of results.entries()) final.push(r.status === 'fulfilled' ? r.value : await submitTx(['an', 'binh'][i], sid));
    assert.deepEqual(final.sort(), ['First', 'Second']);
    assert.equal((await readRaw(sessPath(sid))).status, 'done');
    assert.equal(await countRaw(`${pairPath()}/journal`), 1);
    assert.equal(await countRaw(`${sessPath(sid)}/shots`), 2);
  });
});

describe('TwinShot 5b · đọc lượt chụp, Bí mật (R38, duyệt §6 5b)', () => {
  test('Bí mật: bên kia thấy "đã gửi" nhưng không đọc được ảnh tới khi chính mình gửi', async () => {
    const { sid } = await seedRoom(undefined, { mode: 'secret', submitted: { an: true } });
    await seed({ [shotPath(sid, 'an')]: shotSeed('an') });
    assert.deepEqual((await assertSucceeds(getDoc(doc(as('binh'), sessPath(sid))))).data().submitted, { an: true });
    await assertFails(getDoc(doc(as('binh'), shotPath(sid, 'an'))));
    await assertFails(getDocs(collection(as('binh'), `${sessPath(sid)}/shots`)));
    await assertFails(getDocs(collection(as('an'), `${sessPath(sid)}/shots`)));
    await assertSucceeds(getDoc(doc(as('an'), shotPath(sid, 'an'))));
    await assertFails(getDoc(doc(as('chi'), shotPath(sid, 'an'))));
    await assertSucceeds(submitTx('binh', sid));
    assert.equal((await assertSucceeds(getDoc(doc(as('binh'), shotPath(sid, 'an'))))).data().message, 'Bát phở tối nay');
    await assertSucceeds(getDoc(doc(as('an'), shotPath(sid, 'binh'))));
    await assertFails(getDocs(collection(as('an'), `${sessPath(sid)}/shots`)));          // không bao giờ list
  });

  test('Đồng thời / Tiếp nối: bên kia đọc được ngay', async () => {
    for (const mode of ['simultaneous', 'relay']) {
      const { sid } = await seedRoom(undefined, { mode, submitted: { an: true } });
      await seed({ [shotPath(sid, 'an')]: shotSeed('an') });
      await assertSucceeds(getDoc(doc(as('binh'), shotPath(sid, 'an'))));
      await assertFails(getDoc(doc(as('chi'), shotPath(sid, 'an'))));
    }
  });
});

describe('TwinShot 5b · đổi kiểu chụp (R39, C06)', () => {
  test('bỏ phiếu khoá của mình, rút phiếu; phiếu sai bị từ chối', async () => {
    const { sid } = await seedRoom();
    await assertFails(sessUpdate('an', sid, { 'switchVotes.binh': 'relay' }));
    await assertFails(sessUpdate('an', sid, { 'switchVotes.an': 'simultaneous' }));     // trùng chế độ hiện tại
    await assertFails(sessUpdate('an', sid, { 'switchVotes.an': 'burst' }));
    await assertFails(sessUpdate('chi', sid, { 'switchVotes.chi': 'relay' }));
    await assertSucceeds(sessUpdate('an', sid, { 'switchVotes.an': 'relay' }));
    await assertSucceeds(sessUpdate('an', sid, { 'switchVotes.an': deleteField() }));
  });

  test('áp dụng khi bên kia đã bỏ cùng phiếu: hạn tính lại, phiếu xoá', async () => {
    const { sid, T } = await seedRoom(undefined, { switchVotes: { binh: 'relay' } });
    const apply = (over = {}) => sessUpdate('an', sid, { mode: 'relay', deadline: ts(T + 24 * HOUR), switchVotes: {}, ...over });
    await assertFails(apply({ deadline: ts(T + 30 * MIN) }));
    await assertFails(apply({ switchVotes: { binh: 'relay' } }));
    await assertFails(apply({ mode: 'secret', deadline: ts(T + 30 * MIN) }));             // bên kia bỏ phiếu relay
    await assertFails(sessUpdate('binh', sid, { mode: 'relay', deadline: ts(T + 24 * HOUR), switchVotes: {} }));   // tự phiếu của mình
    await assertSucceeds(apply());
    const ss = await readAs('binh', sessPath(sid));
    assert.equal(ss.mode, 'relay');
    assert.deepEqual(ss.switchVotes, {});
  });

  test('không đổi sang Đồng thời khi đã có người gửi; không đổi khi hạn mới đã qua', async () => {
    const { sid, T } = await seedRoom(undefined, { mode: 'secret', submitted: { an: true }, switchVotes: { binh: 'simultaneous' } });
    await assertFails(sessUpdate('an', sid, { mode: 'simultaneous', deadline: ts(T + 30 * MIN), switchVotes: {} }));
    await seed({ [sessPath(sid)]: sessionSeed(T, { mode: 'secret', switchVotes: { binh: 'simultaneous' } }) });
    await assertSucceeds(sessUpdate('an', sid, { mode: 'simultaneous', deadline: ts(T + 30 * MIN), switchVotes: {} }));
    const old = minute(Date.now() - 2 * HOUR);                                        // Tiếp nối đã chạy 2 giờ
    await seed({ [sessPath(sidOf(dayOf(old), S2))]: sessionSeed(old, { mode: 'relay', switchVotes: { binh: 'secret' } }) });
    await assertFails(sessUpdate('an', sidOf(dayOf(old), S2), { mode: 'secret', deadline: ts(old + 30 * MIN), switchVotes: {} }));
  });

  test('buổi Đồng thời đã xong: chỉ phiếu Tiếp nối (đổi nhãn), không đổi mode (C06)', async () => {
    const { sid, T } = await seedDone('simultaneous');
    await assertFails(sessUpdate('an', sid, { 'switchVotes.an': 'secret' }));
    await assertFails(sessUpdate('an', sid, { 'switchVotes.binh': 'relay' }));
    await assertSucceeds(sessUpdate('an', sid, { 'switchVotes.an': 'relay' }));
    await assertSucceeds(sessUpdate('binh', sid, { 'switchVotes.binh': 'relay' }));
    await assertFails(sessUpdate('binh', sid, { mode: 'relay', deadline: ts(T + 24 * HOUR), switchVotes: {} }));
    const ss = await readAs('an', sessPath(sid));
    assert.equal(ss.mode, 'simultaneous');
    assert.deepEqual(ss.switchVotes, { an: 'relay', binh: 'relay' });
    const secret = await seedDone('secret');
    await assertFails(sessUpdate('an', secret.sid, { 'switchVotes.an': 'relay' }));
  });
});

describe('TwinShot 5c · rút ảnh (R50, R51, duyệt §6 5c)', () => {
  test('rút ảnh: xoá lượt + withdrawn + xoá nhật ký (mất luôn đồng ý in); bên kia giữ ảnh', async () => {
    const { sid } = await seedDone('secret', { exportConsent: { an: { PRINT: { state: 'GRANTED', scopeVersion: 1, updatedAt: ago(MIN) } },
      binh: { EXPORT_FILE: { state: 'GRANTED', scopeVersion: 1, updatedAt: ago(MIN) } } } });
    await assertFails(withdrawBatch('an', sid, { journal: false }));                   // giữ nhật ký
    await assertFails(withdrawBatch('an', sid, { session: false }));                   // xoá lượt + nhật ký, buổi không đổi
    await assertFails(withdrawBatch('an', sid, { shot: false }));                      // không xoá lượt
    await assertFails(withdrawBatch('an', sid, { sessionFields: { 'withdrawn.an': true } }));
    await assertFails(withdrawBatch('an', sid, { sessionFields: { 'withdrawn.binh': true, status: 'withdrawn' } }));
    await assertSucceeds(withdrawBatch('an', sid));
    assert.equal((await getDoc(doc(as('binh'), journalPath(sid)))).exists(), false);
    assert.equal((await getDoc(doc(as('an'), shotPath(sid, 'an')))).exists(), false);
    assert.equal((await assertSucceeds(getDoc(doc(as('binh'), shotPath(sid, 'binh'))))).exists(), true);
    const ss = await readAs('binh', sessPath(sid));
    assert.equal(ss.status, 'withdrawn');
    assert.deepEqual(ss.withdrawn, { an: true });
    await assertSucceeds(withdrawBatch('binh', sid, { journal: false }));               // bên kia rút sau: không còn nhật ký
  });

  test('không xoá lượt một mình, không xoá lượt người kia, không xoá nhật ký khi đủ hai lượt', async () => {
    const { sid } = await seedDone();
    await assertFails(deleteDoc(doc(as('an'), shotPath(sid, 'an'))));
    await assertFails(deleteDoc(doc(as('an'), shotPath(sid, 'binh'))));
    const db = as('an');
    await assertFails(writeBatch(db).delete(doc(db, shotPath(sid, 'binh')))
      .update(doc(db, sessPath(sid)), { 'withdrawn.an': true, status: 'withdrawn' }).delete(doc(db, journalPath(sid))).commit());
    await assertFails(deleteDoc(doc(as('an'), journalPath(sid))));
    await assertFails(deleteDoc(doc(as('chi'), journalPath(sid))));
    await assertSucceeds(withdrawBatch('an', sid));
  });

  test('rút lượt đầu (chưa có nhật ký): buổi withdrawn, bên kia không gửi được nữa', async () => {
    const { sid } = await seedRoom(undefined, { mode: 'secret', submitted: { an: true } });
    await seed({ [shotPath(sid, 'an')]: shotSeed('an') });
    await assertSucceeds(withdrawBatch('an', sid, { journal: false }));
    assert.equal(await assertSucceeds(submitTx('binh', sid)), 'Closed(withdrawn)');
    await assertFails(submitBatch('binh', sid));
    await assertFails(submitBatch('an', sid));
  });
});

describe('TwinShot 5c · đồng ý in / xuất tệp (R52)', () => {
  const put = (uid, sid, path, value) => updateDoc(doc(as(uid), journalPath(sid)), { [`exportConsent.${path}`]: value });

  test('mỗi người ghi nhánh của mình, mỗi lần một mục đích', async () => {
    const { sid } = await seedDone();
    await assertSucceeds(put('an', sid, 'an.PRINT', consent()));
    await assertSucceeds(put('an', sid, 'an.EXPORT_FILE', consent('DECLINED')));
    await assertSucceeds(put('an', sid, 'an.PRINT', consent('DECLINED')));
    await assertSucceeds(put('binh', sid, 'binh.PRINT', consent()));
    const j = await readAs('an', journalPath(sid));
    assert.deepEqual(Object.keys(j.exportConsent.an).sort(), ['EXPORT_FILE', 'PRINT']);
    assert.equal(j.exportConsent.an.PRINT.state, 'DECLINED');
  });

  test('nhánh người khác, hai mục đích, giá trị sai, xoá mục đích bị từ chối', async () => {
    const { sid } = await seedDone();
    await assertFails(put('an', sid, 'binh.PRINT', consent()));
    await assertFails(put('an', sid, 'an', { PRINT: consent(), EXPORT_FILE: consent() }));
    await assertFails(put('an', sid, 'an.PRINT', consent('MAYBE')));
    await assertFails(put('an', sid, 'an.PRINT', consent('GRANTED', { scopeVersion: 2 })));
    await assertFails(put('an', sid, 'an.PRINT', consent('GRANTED', { updatedAt: Timestamp.now() })));
    await assertFails(put('an', sid, 'an.PRINT', consent('GRANTED', { note: 'x' })));
    await assertFails(put('an', sid, 'an.SHARE', consent()));
    await assertFails(put('chi', sid, 'chi.PRINT', consent()));
    await assertFails(updateDoc(doc(as('an'), journalPath(sid)), { title: 'Khác' }));
    await assertSucceeds(put('an', sid, 'an.PRINT', consent()));
    await assertFails(put('an', sid, 'an.PRINT', deleteField()));
  });
});

describe('TwinShot 5b/5c · đóng liên kết, chặn, huỷ bạn (R12, R13, R40, R53)', () => {
  test('list buổi và nhật ký cần lọc đúng generation', async () => {
    const { sid } = await seedDone();
    for (const sub of ['sessions', 'journal']) {
      const col = collection(as('binh'), `${pairPath()}/${sub}`);
      await assertSucceeds(getDocs(query(col, where('generation', '==', 1))));
      await assertFails(getDocs(col));
      await assertFails(getDocs(query(col, where('generation', '==', 2))));
      await assertFails(getDocs(query(collection(as('chi'), `${pairPath()}/${sub}`), where('generation', '==', 1))));
    }
    await assertSucceeds(getDoc(doc(as('binh'), journalPath(sid))));
    await assertFails(getDoc(doc(as('chi'), sessPath(sid))));
  });

  const put2 = (sid) => updateDoc(doc(as('an'), journalPath(sid)), { 'exportConsent.an.PRINT': consent() });

  for (const [name, close] of [
    ['huỷ bạn', () => unfriend()],
    ['chặn', () => blockPair(as('an'), 'an', 'binh', true)]
  ]) {
    test(`${name}: không đọc buổi, nhật ký, ảnh bên kia; tác giả vẫn đọc ảnh mình; không ghi gì mới`, async () => {
      const { sid } = await seedDone('simultaneous');
      const t = minute(Date.now() + 5 * MIN);
      const open = { sid: sidOf(dayOf(t), S2) };
      await seed({ [sessPath(open.sid)]: sessionSeed(t, { mode: 'secret' }) });
      await close();
      await assertFails(getDoc(doc(as('binh'), sessPath(sid))));
      await assertFails(getDocs(query(collection(as('binh'), `${pairPath()}/sessions`), where('generation', '==', 1))));
      await assertFails(getDoc(doc(as('binh'), journalPath(sid))));
      await assertFails(getDocs(query(collection(as('binh'), `${pairPath()}/journal`), where('generation', '==', 1))));
      await assertFails(getDoc(doc(as('binh'), shotPath(sid, 'an'))));
      await assertSucceeds(getDoc(doc(as('binh'), shotPath(sid, 'binh'))));
      await assertFails(beat('binh', open.sid));
      await assertFails(submitBatch('binh', open.sid));
      await assertFails(put2(sid));
      await assertFails(withdrawBatch('an', sid));
    });
  }

  test('kết bạn lại + mời lại (generation 2): nội dung generation 1 không mở lại; tác giả đọc ảnh mình', async () => {
    const { sid } = await seedDone('relay');
    await seed({ [pairPath()]: pairSeed(P, { generation: 2 }), [lockPath('an')]: { pairId: P, generation: 2 },
      [lockPath('binh')]: { pairId: P, generation: 2 } });
    await assertFails(getDoc(doc(as('binh'), sessPath(sid))));
    await assertFails(getDoc(doc(as('binh'), journalPath(sid))));
    await assertFails(getDocs(query(collection(as('binh'), `${pairPath()}/sessions`), where('generation', '==', 1))));
    await assertFails(put2(sid));
    await assertSucceeds(getDoc(doc(as('an'), shotPath(sid, 'an'))));
  });

  test('sau khi ngừng: không đọc nhật ký, không đồng ý in; tác giả đọc và dọn ảnh mình; đang mở thì không dọn một mình', async () => {
    const { sid, T } = await seedDone();
    await assertFails(deleteDoc(doc(as('an'), shotPath(sid, 'an'))));
    await end('an', 'stopped', ['an', 'binh']);
    await assertFails(getDoc(doc(as('an'), journalPath(sid))));
    await assertFails(put2(sid));
    await assertFails(getDoc(doc(as('an'), shotPath(sid, 'binh'))));
    await assertSucceeds(getDoc(doc(as('an'), shotPath(sid, 'an'))));
    await assertFails(createSession('an', sidOf(dayOf(T + DAY)), sessionDoc(T + DAY)));
    await assertFails(deleteDoc(doc(as('an'), shotPath(sid, 'binh'))));
    await assertSucceeds(deleteDoc(doc(as('an'), shotPath(sid, 'an'))));
    await assertSucceeds(deleteDoc(doc(as('binh'), shotPath(sid, 'binh'))));
  });
});

describe('TwinShot 5b · TWINSHOT_READY, twinClock (R22, R23)', () => {
  const ready = (uid, sid, over = {}, id = `twin_ready_${sid}`, to = otherOf(P, uid)) =>
    setDoc(doc(as(uid), inbox(to, id)), notice('TWINSHOT_READY', uid, sid, over));

  test('thông báo sau nhịp Sẵn sàng còn mới, một lần mỗi buổi', async () => {
    const { sid } = await seedRoom();
    await assertFails(ready('an', sid));                                     // chưa có nhịp
    await beat('an', sid);
    await assertFails(ready('an', sid, {}, `twin_ready_${sid}_2`));
    await assertFails(ready('an', sid, {}, `twin_ready_${sid}`, 'chi'));
    await assertFails(ready('an', sid, { postId: 'x' }));
    await assertFails(ready('an', sid, { message: 'tới giờ rồi' }));
    await assertFails(ready('an', sid, { actorId: 'binh' }));
    await assertSucceeds(ready('an', sid));
    await assertFails(ready('an', sid));                                     // cùng id = update
  });

  test('Sẵn sàng cũ, buổi đã xong, liên kết đóng, bị chặn: không gửi', async () => {
    const { sid, T } = await seedRoom(undefined, { ready: { an: ago(70 * SEC) } });
    await assertFails(ready('an', sid));
    await seed({ [sessPath(sid)]: sessionSeed(T, { ready: { an: ago(5 * SEC) }, status: 'done' }) });
    await assertFails(ready('an', sid));
    await seed({ [sessPath(sid)]: sessionSeed(T, { ready: { an: ago(5 * SEC) } }) });
    await seed({ 'blocks/binh_an': { blockerId: 'binh', blockedId: 'an', createdAt: ago(MIN) } });
    await assertFails(ready('an', sid));
    await unseed('blocks/binh_an');
    await assertFails(ready('binh', sid, {}, `twin_ready_${sid}`, 'an'));   // binh chưa có nhịp
    await assertSucceeds(ready('an', sid));
    await unseed(inbox('binh', `twin_ready_${sid}`));
    await end('an', 'stopped', ['an', 'binh']);
    await assertFails(ready('an', sid));
  });

  test('twinClock: chủ ghi giờ server và đọc lại; giờ máy, người khác, trường thừa bị từ chối', async () => {
    const ref = (uid, who = uid) => doc(as(who), `twinClock/${uid}`);
    await assertFails(setDoc(ref('an'), { at: Timestamp.now() }));
    await assertFails(setDoc(ref('an', 'binh'), { at: serverTimestamp() }));
    await assertFails(setDoc(ref('an'), { at: serverTimestamp(), lat: 16 }));
    await assertFails(setDoc(doc(as('an', false), 'twinClock/an'), { at: serverTimestamp() }));
    await assertSucceeds(setDoc(ref('an'), { at: serverTimestamp() }));
    await assertSucceeds(setDoc(ref('an'), { at: serverTimestamp() }));     // ghi đè mỗi lần đo
    await assertSucceeds(getDoc(ref('an')));
    await assertFails(getDoc(ref('an', 'binh')));
    await assertFails(deleteDoc(ref('an', 'binh')));
    await assertSucceeds(deleteDoc(ref('an')));
  });
});

describe('TwinShot 5b · không có trường vị trí ở buổi, lượt, nhật ký, twinClock (R55)', () => {
  test('mọi lệnh ghi 5b thêm khoá vị trí đều bị từ chối', async () => {
    const keys = ['lat', 'lng', 'geo', 'location', 'address', 'zoneLat'];
    const t = minute(Date.now() + 5 * MIN);
    await seedActive();
    await seed({ [schedulePath()]: roomSchedule(t, { mode: 'relay' }) });
    const sid = sidOf(dayOf(t));
    for (const k of keys) await assertFails(createSession('an', sid, sessionDoc(t, { mode: 'relay', [k]: 1 })));
    await assertSucceeds(createSession('an', sid, sessionDoc(t, { mode: 'relay' })));
    for (const k of keys) {
      await assertFails(sessUpdate('an', sid, { 'ready.an': serverTimestamp(), [k]: 1 }));
      await assertFails(submitBatch('an', sid, { shot: shotDoc('an', { [k]: 1 }) }));
      await assertFails(setDoc(doc(as('an'), 'twinClock/an'), { at: serverTimestamp(), [k]: 1 }));
    }
    await assertSucceeds(submitTx('binh', sid));
    for (const k of keys) {
      await assertFails(submitBatch('an', sid, { session: { 'submitted.an': true, status: 'done' },
        journal: journalDoc(dayOf(t), { [k]: 1 }) }));
    }
    await assertSucceeds(submitTx('an', sid));
    for (const k of keys) await assertFails(updateDoc(doc(as('an'), journalPath(sid)), { [`exportConsent.an.${k}`]: consent() }));
  });
});

describe('TwinShot 5a · ba giao dịch "Chỉ lần này" đọc buổi chưa có (review F1)', () => {
  const D7 = dayKey(10);
  const SID = sidOf(D7);
  beforeEach(async () => {
    await seedActive();
    await seed({ [schedulePath()]: scheduleSeed() });                       // weekly từ D0, D7 là một lần
  });
  /** proposeOverride như Kotlin: đọc lịch, cặp, ngoại lệ, buổi; ghi ngoại lệ + thông báo. */
  const proposeTx = (uid, hh = 20) => {
    const db = as(uid);
    return runTransaction(db, async (t) => {
      const s = await t.get(doc(db, schedulePath()));
      await t.get(doc(db, pairPath()));
      const ov = await t.get(doc(db, overridePath(D7)));
      const session = await t.get(doc(db, sessPath(SID)));
      if (!s.exists() || session.exists()) return 'blocked';
      const v = ov.exists() ? ov.data().version + 1 : 1;
      t.set(doc(db, overridePath(D7)), ovDoc(uid, { startLocal: `${D7}T${hh}:00`, startAt: at(D7, hh), version: v }));
      t.set(doc(db, inbox(otherOf(P, uid), `twin_over_${S1}_${D7}_${v}`)), notice('TWINSHOT_SCHEDULE', uid, `${S1}_${D7}`));
      return v;
    });
  };
  /** answerOverride: đọc ngoại lệ, buổi; cập nhật + thông báo về người đề xuất. */
  const answerTx = (uid, agree) => {
    const db = as(uid);
    return runTransaction(db, async (t) => {
      const ov = (await t.get(doc(db, overridePath(D7)))).data();
      if ((await t.get(doc(db, sessPath(SID)))).exists()) return 'blocked';
      t.update(doc(db, overridePath(D7)), agree
        ? { status: 'agreed', acceptedVersion: ov.version, updatedAt: serverTimestamp(), updatedBy: uid }
        : { status: 'declined', updatedAt: serverTimestamp(), updatedBy: uid });
      t.set(doc(db, inbox(ov.proposedBy, `twin_over_${S1}_${D7}_${ov.version}`)), notice('TWINSHOT_SCHEDULE', uid, `${S1}_${D7}`));
      return 'ok';
    });
  };
  /** cancelOccurrence: đọc lịch, ngoại lệ, buổi; ghi huỷ (agreed + cancelled) + thông báo. */
  const cancelTx = (uid) => {
    const db = as(uid);
    return runTransaction(db, async (t) => {
      await t.get(doc(db, schedulePath()));
      const ov = await t.get(doc(db, overridePath(D7)));
      if ((await t.get(doc(db, sessPath(SID)))).exists()) return 'blocked';
      const v = (ov.exists() ? ov.data().version : 0) + 1;
      t.set(doc(db, overridePath(D7)), cancelDoc(uid, v));
      t.set(doc(db, inbox(otherOf(P, uid), `twin_over_${S1}_${D7}_${v}`)), notice('TWINSHOT_SCHEDULE', uid, `${S1}_${D7}`));
      return v;
    });
  };

  test('thành viên get được buổi chưa có khi liên kết mở; người ngoài và liên kết đóng thì không', async () => {
    for (const uid of ['an', 'binh']) {
      assert.equal((await assertSucceeds(getDoc(doc(as(uid), sessPath(SID))))).exists(), false);
    }
    await assertFails(getDoc(doc(as('chi'), sessPath(SID))));
    await assertFails(getDoc(doc(as('dung'), sessPath(SID))));
    await end('an', 'stopped', ['an', 'binh']);
    await assertFails(getDoc(doc(as('an'), sessPath(SID))));
  });

  test('đề xuất → đồng ý; đề xuất lại → từ chối; huỷ lần này — cả ba giao dịch đọc buổi', async () => {
    assert.equal(await assertSucceeds(proposeTx('an')), 1);
    assert.equal(await assertSucceeds(answerTx('binh', true)), 'ok');
    assert.equal((await readAs('an', overridePath(D7))).status, 'agreed');
    assert.equal(await assertSucceeds(cancelTx('binh')), 2);
    const ov = await readAs('an', overridePath(D7));
    assert.equal(ov.cancelled, true);
    await seed({ [overridePath(D7)]: ovDoc('an', { version: 3, updatedAt: ago(MIN) }) });
    assert.equal(await assertSucceeds(answerTx('binh', false)), 'ok');
    assert.equal(await assertSucceeds(proposeTx('binh', 21)), 4);              // sau khi từ chối: v + 1
  });

  test('đã có buổi cho ngày đó: giao dịch dừng, ghi thẳng bị từ chối', async () => {
    await seed({ [sessPath(SID)]: sessionSeed(at(D7).toMillis()) });
    assert.equal(await assertSucceeds(proposeTx('an')), 'blocked');
    assert.equal(await assertSucceeds(cancelTx('an')), 'blocked');
    await assertFails(writeOverride('an', D7, ovDoc('an')));
  });
});

describe('TwinShot 5b · phiếu đổi kiểu và ảnh cũ (rà 15/12)', () => {
  test('C05 phiếu bỏ trước khi gửi ảnh Bí mật không mở được ảnh đó', async () => {
    const { sid, T } = await seedRoom(undefined, { mode: 'secret' });
    await assertSucceeds(sessUpdate('an', sid, { 'switchVotes.an': 'relay' }));
    await assertFails(submitBatch('an', sid));                                            // giữ phiếu cũ: không gửi được
    assert.equal(await assertSucceeds(submitTx('an', sid)), 'First');
    const apply = () => sessUpdate('binh', sid, { mode: 'relay', deadline: ts(T + 24 * HOUR), switchVotes: {} });
    await assertFails(apply());
    await assertFails(getDoc(doc(as('binh'), shotPath(sid, 'an'))));
    await assertSucceeds(sessUpdate('an', sid, { 'switchVotes.an': 'relay' })); // đồng ý lại sau khi gửi
    await assertSucceeds(apply());
    await assertSucceeds(getDoc(doc(as('binh'), shotPath(sid, 'an'))));
  });
  test('gửi ảnh không đụng phiếu của bên kia', async () => {
    const { sid } = await seedRoom(undefined, { mode: 'secret', switchVotes: { binh: 'relay' } });
    await assertFails(submitBatch('an', sid, { session: { 'submitted.an': true, switchVotes: {} } }));
    await assertSucceeds(submitBatch('an', sid));
  });
  test('lượt thứ hai cũng phải rút phiếu Bí mật của mình khi đóng buổi và ghi nhật ký', async () => {
    const { sid, day } = await seedRoom(undefined, { mode: 'secret', switchVotes: { binh: 'relay' } });
    assert.equal(await assertSucceeds(submitTx('an', sid)), 'First');
    assert.deepEqual((await readAs('binh', sessPath(sid))).switchVotes, { binh: 'relay' });
    await assertFails(submitBatch('binh', sid, {
      session: { 'submitted.binh': true, status: 'done' }, journal: journalDoc(day)
    }));
    assert.equal(await assertSucceeds(submitTx('binh', sid)), 'Second');
    assert.deepEqual((await readAs('an', sessPath(sid))).switchVotes, {});
    assert.ok(await readAs('an', journalPath(sid)));
  });
  test('Tiếp nối: khi nộp ảnh không được thêm hay sửa phiếu để bỏ qua kiểm tra đổi kiểu', async () => {
    const { sid } = await seedRoom(undefined, { mode: 'relay' });
    const submitWithVote = () => submitBatch('an', sid, { session: { 'submitted.an': true, 'switchVotes.an': 'burst' } });
    await assertFails(submitWithVote());
    await assertSucceeds(sessUpdate('an', sid, { 'switchVotes.an': 'secret' }));
    await assertFails(submitWithVote());
    await assertSucceeds(submitBatch('an', sid)); // client cũ vẫn được giữ phiếu ngoài chế độ Bí mật
  });
  test('liên kết lại: tác giả xoá được ảnh của lần trước, bên kia không đọc và không xoá được', async () => {
    const { sid } = await seedDone('secret');
    await seed({ [pairPath()]: pairSeed(P, { generation: 2 }) });
    await assertFails(getDoc(doc(as('binh'), shotPath(sid, 'an'))));
    await assertFails(deleteDoc(doc(as('binh'), shotPath(sid, 'an'))));
    await assertSucceeds(deleteDoc(doc(as('an'), shotPath(sid, 'an'))));
  });
});
