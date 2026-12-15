import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  AccountDeletionError, PAGE_SIZE, POST_PAGE_SIZE, REACTION_EMOJIS, createAccountDeleter, ownedPublicId
} from '../src/account-deletion.js';
import { FieldPath, FieldValue, createFakeFirestore } from './fake-firestore.js';

// alice deletes her account. bob is an accepted friend, carol a pending request, dave an accepted friend
// whose counter is already 0, eve/frank are block relations. Everything else belongs to other people.
const seed = () => ({
  'users/alice': { username: 'alice', friendCount: 2, avatarUrl: 'https://res.cloudinary.com/demo/image/upload/lokap/avatars/alice/avatar_1.jpg' },
  'users/alice/private/profile': { email: 'alice@example.com' },
  'users/alice/devices/phone': { token: 'fcm-alice', platform: 'android', enabled: true },
  'users/alice/notifications/reaction_a1_bob': { actorId: 'bob', type: 'REACTION' },
  'users/alice/chatPreferences/alice_bob': { presetId: 'default' },
  'usernames/alice': { uid: 'alice' },
  'usernames/old_alice': { uid: 'alice' }, // stale lock left by an interrupted rename
  'users/bob': { username: 'bob', friendCount: 1 },
  'usernames/bob': { uid: 'bob' },
  'users/carol': { username: 'carol', friendCount: 1 },
  'users/dave': { username: 'dave', friendCount: 0 },
  'friendships/alice_bob': { users: ['alice', 'bob'], status: 'accepted' },
  'friendships/alice_carol': { users: ['alice', 'carol'], status: 'pending' },
  'friendships/alice_dave': { users: ['alice', 'dave'], status: 'accepted' },
  'friendships/bob_carol': { users: ['bob', 'carol'], status: 'accepted' },
  'blocks/alice_eve': { blockerId: 'alice', blockedId: 'eve' },
  'blocks/frank_alice': { blockerId: 'frank', blockedId: 'alice' },
  'blocks/bob_eve': { blockerId: 'bob', blockedId: 'eve' },
  'feedExclusions/alice_eve': { users: ['alice', 'eve'] },
  'feedExclusions/alice_frank': { users: ['alice', 'frank'] },
  'feedExclusions/bob_eve': { users: ['bob', 'eve'] },
  'friendChanges/alice': { pairId: 'alice_bob' },
  'friendChanges/bob': { pairId: 'alice_bob' },
  // alice's own posts, with everything other people attached to them
  'posts/a1': { authorId: 'alice', imagePublicId: 'lokap/posts/alice/a1', reactions: { bob: '😍' } },
  'posts/a1/private/location': { lat: 16.05, lng: 108.2 },
  'posts/a1/comments/c1': { authorId: 'bob' },
  'posts/a1/reposts/carol': { uid: 'carol', createdAt: 5 },
  'posts/a1/reports/bob': { reason: 'spam' },
  'posts/a1/notificationReceipts/bob': { createdAt: 1 },
  'posts/a2': { authorId: 'alice', imagePublicId: 'lokap/a2' }, // older flat layout
  'posts/avatar_123': { authorId: 'alice', imagePublicId: 'lokap/avatars/bob/avatar_123' }, // names bob's avatar
  // other people's posts alice interacted with
  'posts/b1': { authorId: 'bob', imagePublicId: 'lokap/posts/bob/b1', reactions: { alice: '🔥', carol: '😂' } },
  'posts/b1/comments/c2': { authorId: 'alice' },
  'posts/b1/comments/c3': { authorId: 'carol' },
  'posts/b1/reposts/alice': { uid: 'alice', createdAt: 7 },
  'posts/b1/reports/alice': { reason: 'nsfw' },
  'posts/b2': { authorId: 'bob', reactions: { alice: '❤️' } },
  'conversations/alice_bob': { members: ['alice', 'bob'] },
  'conversations/alice_bob/messages/m1': { senderId: 'alice' },
  'conversations/alice_bob/messages/m2': { senderId: 'bob' },
  'conversations/bob_carol': { members: ['bob', 'carol'] },
  'conversations/bob_carol/messages/m3': { senderId: 'carol' },
  'users/bob/notifications/message_m1': { actorId: 'alice', type: 'NEW_MESSAGE' },
  'users/bob/notifications/reaction_b1_alice': { actorId: 'alice', type: 'REACTION' },
  'users/bob/notifications/comment_c3': { actorId: 'carol', type: 'COMMENT' },
  'landmarks/vm_1': { createdBy: 'alice', status: 'active' },
  'landmarks/vm_1/reports/alice': { reason: 'duplicate' }
});

// alice contributes to t1 (after leaving once and coming back), left t2, waits in t3 and owns the closed t4.
const trips = () => ({
  ...Object.fromEntries(['t1', 't2', 't3', 't4'].map((t) => ['tripUsers/alice/trips/' + t, { tripId: t }])),
  'tripUsers/alice/receipts/p1': { tripId: 't1' },
  'tripUsers/alice/kept/p3': { tripId: 't2', joinId: 'a2' },
  'tripUsers/bob/trips/t1': { tripId: 't1' },
  'tripInvites/i1': { ownerId: 'bob', targetUid: 'alice', tripId: 't9' },
  'tripInvites/i2': { ownerId: 'alice', targetUid: '', tripId: 't4' },
  'tripInvites/i3': { ownerId: 'bob', targetUid: 'carol', tripId: 't1' },
  'trips/t1': { ownerId: 'bob', state: 'OPEN' },
  'trips/t1/stages/s': { authorId: 'alice', name: 'Huế' },
  'trips/t1/covers/1': { authorId: 'alice', authorJoin: 'a1', mediaId: 'p1', by: 'bob' },
  'trips/t1/covers/1/consents/PRINT': { ownerId: 'alice', state: 'GRANTED' },
  'trips/t1/covers/2': { authorId: 'bob', authorJoin: 't1', mediaId: 'p2', by: 'alice' },
  'trips/t1/covers/2/consents/PRINT': { ownerId: 'bob', state: 'PENDING' },
  'trips/t1/words/a0': { authorId: 'alice', text: 'cũ' },
  'trips/t1/words/a1': { authorId: 'alice', text: 'mới' },
  'trips/t1/words/t1': { authorId: 'bob', text: 'của Bob' },
  'trips/t1/books/b1': { title: 'Huế', version: 1, recipients: ['a1', 't1'] },
  'trips/t1/books/b1/versions/1': { content: '{}', by: 'alice' },
  'trips/t1/printRequests/r1': { ownerId: 'alice', bookId: 'b1', state: 'GRANTED' },
  'trips/t1/printRequests/r2': { ownerId: 'bob', bookId: 'b1', state: 'PENDING' },
  'trips/t1/ballots/a0': { mediaId: 'p2' },
  'trips/t1/ballots/a1': { mediaId: 'p2' },
  'trips/t1/ballots/t1': { mediaId: 'p2' },
  'trips/t1/members/alice': { joinId: 'a1', active: true },
  'trips/t1/members/bob': { joinId: 't1', active: true },
  'trips/t1/joinRequests/alice': { joinId: 'a1', status: 'approved' },
  'trips/t1/transfers/bob': { toUid: 'alice', toJoin: 'a1', status: 'pending' },
  'trips/t1/uploads/p1': { uid: 'alice', joinId: 'a1' },
  'trips/t1/uploads/p0': { uid: 'alice', joinId: 'a0' },
  'trips/t1/uploads/p2': { uid: 'bob', joinId: 't1' },
  'trips/t1/tenures/a0': { uid: 'alice' },
  'trips/t1/tenures/a0/photos/p0': { authorId: 'alice' },
  'trips/t1/tenures/a1': { uid: 'alice' },
  'trips/t1/tenures/a1/photos/p1': { authorId: 'alice' },
  'trips/t1/tenures/a1/grants/p2': { authorJoin: 't1', recipientId: 'alice' },
  'trips/t1/tenures/a1/historyRequests/c_s': { recipient: 'carol' },
  'trips/t1/tenures/t1': { uid: 'bob' },
  'trips/t1/tenures/t1/photos/p2': { authorId: 'bob' },
  'trips/t1/tenures/t1/historyRequests/a1_s': { recipient: 'alice', recipientJoin: 'a1' },
  'trips/t1/tenures/t1/historyRequests/c_s': { recipient: 'carol', recipientJoin: 'c' },
  'trips/t1/tenures/c': { uid: 'carol' },
  'trips/t1/tenures/c/grants/p0': { authorJoin: 'a0', recipientId: 'carol' },
  'trips/t1/tenures/c/grants/p1': { authorJoin: 'a1', recipientId: 'carol' },
  'trips/t1/tenures/c/grants/p2': { authorJoin: 't1', recipientId: 'carol' },
  'trips/t2': { ownerId: 'bob', state: 'LOCKED' },
  'trips/t2/members/alice': { joinId: 'a2', active: false },
  'trips/t2/transfers/alice': { toUid: 'bob', status: 'accepted' }, // she used to own it
  'trips/t2/uploads/p3': { uid: 'alice', joinId: 'a2' },
  'trips/t2/tenures/a2': { uid: 'alice' },
  'trips/t2/tenures/a2/photos/p3': { authorId: 'alice', keepOnLeave: true },
  'trips/t3': { ownerId: 'bob', state: 'OPEN' },
  'trips/t3/joinRequests/alice': { joinId: 'a3', status: 'pending' },
  'trips/t3/joinRequests/carol': { joinId: 'c3', status: 'pending' },
  'trips/t4': { ownerId: 'alice', state: 'CLOSED' },
  'trips/t4/members/alice': { joinId: 't4', active: true, role: 'owner' },
  'trips/t4/members/bob': { joinId: 'b4', active: true },
  'trips/t4/tenures/t4': { uid: 'alice' },
  'trips/t4/tenures/b4': { uid: 'bob' },
  'trips/t4/tenures/b4/photos/p4': { authorId: 'bob' },
  'trips/t4/uploads/p4': { uid: 'bob', joinId: 'b4' }
});

const KEPT_TRIPS = [
  'trips/t1/covers/2', 'trips/t1/covers/2/consents/PRINT', 'trips/t1/ballots/t1',
  'trips/t1/words/t1', 'trips/t1/books/b1', 'trips/t1/books/b1/versions/1', 'trips/t1/printRequests/r2',
  'tripUsers/bob/trips/t1', 'tripInvites/i3', 'trips/t1', 'trips/t1/stages/s', 'trips/t1/members/bob',
  'trips/t1/uploads/p2', 'trips/t1/tenures/t1', 'trips/t1/tenures/t1/photos/p2',
  'trips/t1/tenures/t1/historyRequests/c_s', 'trips/t1/tenures/c', 'trips/t1/tenures/c/grants/p2',
  'trips/t2', 'trips/t3', 'trips/t3/joinRequests/carol', 'trips/t4', 'trips/t4/members/bob',
  'trips/t4/tenures/b4', 'trips/t4/tenures/b4/photos/p4', 'trips/t4/uploads/p4'
];

const KEPT = [
  'users/bob', 'usernames/bob', 'users/carol', 'users/dave', 'friendships/bob_carol', 'blocks/bob_eve',
  'feedExclusions/bob_eve', 'friendChanges/bob', 'posts/a1/reports/bob', 'posts/b1', 'posts/b1/comments/c3',
  'posts/b1/reports/alice', 'posts/b2', 'conversations/alice_bob', 'conversations/alice_bob/messages/m2',
  'conversations/bob_carol', 'conversations/bob_carol/messages/m3', 'users/bob/notifications/comment_c3',
  'landmarks/vm_1', 'landmarks/vm_1/reports/alice', 'deletedAccounts/alice'
];

// Đợt 4 (Thành phố): alice góp tư liệu h1 (bob báo sai), báo sai h2 của bob và h3 (phiếu cũ chưa có reporterId),
// nhờ bob chụp tiếp (r1, cả hai trả lời) và được bob nhờ (r2). r3, h2, h3 và phiếu của carol là của người khác.
const city = () => ({
  'landmarks/vm_1/history/h1': { authorId: 'alice', status: 'approved' },
  'landmarks/vm_1/history/h1/historyReports/bob': { reporterId: 'bob', reason: 'Sai năm' },
  'landmarks/vm_1/history/h2': { authorId: 'bob', status: 'approved' },
  'landmarks/vm_1/history/h2/historyReports/alice': { reporterId: 'alice', reason: 'Sai góc' },
  'landmarks/vm_1/history/h2/historyReports/carol': { reporterId: 'carol', reason: 'Sai tên' },
  'landmarks/vm_2/history/h3': { authorId: 'bob', status: 'approved' },
  'landmarks/vm_2/history/h3/historyReports/alice': { reason: 'Phiếu cũ, chưa có reporterId' },
  'cityQuota/alice': { count: 2 },
  'cityQuota/bob': { count: 1 },
  'reshootRequests/r1': { fromId: 'alice', toId: 'bob' },
  'reshootRequests/r1/replies/bob': { authorId: 'bob', imagePublicId: 'lokap/reshoot/bob/r1' },
  'reshootRequests/r1/replies/alice': { authorId: 'alice', imagePublicId: 'lokap/reshoot/alice/r1' },
  'reshootRequests/r2': { fromId: 'bob', toId: 'alice' },
  'reshootRequests/r2/replies/alice': { authorId: 'alice', imagePublicId: 'lokap/reshoot/alice/r2' },
  'reshootRequests/r3': { fromId: 'bob', toId: 'carol' },
  'reshootRequests/r3/replies/carol': { authorId: 'carol', imagePublicId: 'lokap/reshoot/carol/r3' },
  'placeProfiles/vm_1': { updatedBy: 'alice', status: 'open' }
});

const KEPT_CITY = [
  'landmarks/vm_1/history/h2', 'landmarks/vm_1/history/h2/historyReports/carol', 'landmarks/vm_2/history/h3',
  'cityQuota/bob', 'reshootRequests/r3', 'reshootRequests/r3/replies/carol', 'placeProfiles/vm_1'
];

function fakeCloudinary({ fail = false } = {}) {
  const calls = [];
  return {
    calls,
    deleteByPublicIds: async (ids) => {
      calls.push(['ids', ids]);
      if (fail) throw new Error('Cloudinary delete answered HTTP 500');
      return ids.length;
    },
    deleteByPrefix: async (prefix, resourceType) => {
      calls.push(resourceType ? ['prefix', prefix, resourceType] : ['prefix', prefix]);
      return 1;
    }
  };
}

function fakeAuth() {
  const users = new Set(['alice', 'bob']);
  const deleted = [];
  return {
    deleted, users,
    deleteUser: async (uid) => {
      if (!users.delete(uid)) throw Object.assign(new Error('no user'), { code: 'auth/user-not-found' });
      deleted.push(uid);
    }
  };
}

function harness({ documents = seed(), cloudinary = fakeCloudinary() } = {}) {
  const firestore = createFakeFirestore(documents);
  const auth = fakeAuth();
  const warnings = [];
  const deleteAccount = createAccountDeleter({
    db: firestore.db, auth, cloudinary, FieldPath, FieldValue, warn: (...args) => warnings.push(args.join(' '))
  });
  return { ...firestore, auth, cloudinary, warnings, deleteAccount };
}

test('deletes everything the account owns or caused, keeps landmarks and reports', async () => {
  const { deleteAccount, documents, auth, cloudinary } = harness();
  const result = await deleteAccount('alice');

  assert.deepEqual(result, {
    cloudinary: 'deleted', images: 7, imagesSkipped: 1, audio: 1, posts: 3, comments: 1, reposts: 1, messages: 1,
    notifications: 2, reactions: 2, friendships: 3, blocks: 2, feedExclusions: 2, trips: 0, twinPairs: 0, twinShots: 0,
    history: 0, historyReports: 0, reshoots: 0
  });
  assert.deepEqual([...documents.keys()].sort(), [...KEPT].sort());
  assert.deepEqual(documents.get('users/bob'), { username: 'bob', friendCount: 0 }, 'accepted friend: count − 1');
  assert.equal(documents.get('users/carol').friendCount, 1, 'a pending request does not change counts');
  assert.equal(documents.get('users/dave').friendCount, 0, 'never below 0');
  assert.deepEqual(documents.get('posts/b1').reactions, { carol: '😂' });
  assert.deepEqual(documents.get('posts/b2').reactions, {});
  assert.deepEqual(documents.get('deletedAccounts/alice'), { deletedAt: 'server-time' });
  assert.deepEqual(auth.deleted, ['alice']);
  // bob's avatar named by alice's crafted post id is not deleted; her own folders go by prefix.
  assert.deepEqual(cloudinary.calls, [
    ['ids', ['lokap/posts/alice/a1', 'lokap/a2']],
    ['prefix', 'lokap/posts/alice/'],
    ['prefix', 'lokap/avatars/alice/'],
    ['prefix', 'lokap/history/alice/'],
    ['prefix', 'lokap/reshoot/alice/'],
    // Voice kèm ảnh nằm cùng folder bài nhưng ở loại video của Cloudinary
    ['prefix', 'lokap/posts/alice/', 'video'],
    ['prefix', 'lokap/twinshot/alice/']
  ]);
});

test('queries only need the indexes listed in the README', async () => {
  const { deleteAccount, queries } = harness({ documents: { ...seed(), ...trips() } });
  await deleteAccount('alice');
  const shapes = [...new Set(queries.map((shape) => JSON.stringify(shape)))].map((shape) => JSON.parse(shape));
  const expected = [
    // Automatic single-field indexes (collection scope, map subfields included):
    { scope: 'collection:trips', filters: ['ownerId =='], orders: [] },
    { scope: 'collection:posts', filters: ['authorId =='], orders: [] },
    { scope: 'collection:posts', filters: ['reactions.<uid> in'], orders: [] },
    { scope: 'collection:conversations', filters: ['members array-contains'], orders: [] },
    { scope: 'collection:conversations/messages', filters: ['senderId =='], orders: [] },
    { scope: 'collection:conversations/messages', filters: ['replyTo.authorId =='], orders: [] },
    { scope: 'collection:friendships', filters: ['users array-contains'], orders: [] },
    { scope: 'collection:twinPairs', filters: ['members array-contains'], orders: [] },
    { scope: 'collection:blocks', filters: ['blockerId =='], orders: [] },
    { scope: 'collection:blocks', filters: ['blockedId =='], orders: [] },
    { scope: 'collection:feedExclusions', filters: ['users array-contains'], orders: [] },
    { scope: 'collection:usernames', filters: ['uid =='], orders: [] },
    { scope: 'collection:tripUsers/trips', filters: [], orders: [] },
    { scope: 'collection:trips/covers', filters: ['authorId =='], orders: [] },
    { scope: 'collection:trips/printRequests', filters: ['ownerId =='], orders: [] },
    { scope: 'collection:trips/uploads', filters: ['uid =='], orders: [] },
    { scope: 'collection:trips/tenures', filters: [], orders: [] },
    { scope: 'collection:trips/tenures/grants', filters: ['authorJoin =='], orders: [] },
    { scope: 'collection:trips/tenures/historyRequests', filters: ['recipient =='], orders: [] },
    { scope: 'collection:trips/transfers', filters: ['toUid =='], orders: [] },
    { scope: 'collection:tripInvites', filters: ['ownerId =='], orders: [] },
    { scope: 'collection:tripInvites', filters: ['targetUid =='], orders: [] },
    { scope: 'collection:reshootRequests', filters: ['fromId =='], orders: [] },
    { scope: 'collection:reshootRequests', filters: ['toId =='], orders: [] },
    // Reports written before reporterId existed: one pass over the group by document name (no index).
    { scope: 'group:historyReports', filters: [], orders: [] },
    // Collection-group scope: need single-field overrides (comments.authorId, notifications.actorId)…
    { scope: 'group:comments', filters: ['authorId =='], orders: [] },
    { scope: 'group:notifications', filters: ['actorId =='], orders: [] },
    { scope: 'group:history', filters: ['authorId =='], orders: [] },
    { scope: 'group:historyReports', filters: ['reporterId =='], orders: [] },
    // …or the existing composite index reposts (uid ASC, createdAt DESC).
    { scope: 'group:reposts', filters: ['uid =='], orders: ['createdAt desc'] }
  ];
  const key = (shape) => JSON.stringify(shape);
  assert.deepEqual(shapes.map(key).sort(), expected.map(key).sort());
  assert.equal(REACTION_EMOJIS.length, 6);
});

test('a failed step throws, and running again finishes the job', async () => {
  const { deleteAccount, documents, auth, hooks } = harness();
  let failures = 1;
  hooks.beforeWrite = (op) => {
    if (op.type === 'delete' && op.ref.path.startsWith('users/bob/notifications/') && failures-- > 0) {
      throw Object.assign(new Error('deadline exceeded at users/bob/notifications/message_m1'), { code: 4 });
    }
  };
  await assert.rejects(deleteAccount('alice'), (error) =>
    error instanceof AccountDeletionError && error.step === 'notifications' && error.code === 4);
  assert.ok(!documents.has('posts/a1'), 'steps before the failure are done');
  assert.ok(documents.has('friendships/alice_bob'), 'steps after it are not');
  assert.ok(documents.has('users/alice'));
  assert.deepEqual(auth.deleted, []);

  const second = await deleteAccount('alice');
  assert.equal(second.posts, 0);
  assert.equal(second.comments, 0);
  assert.equal(second.notifications, 2);
  assert.equal(second.friendships, 3);
  assert.deepEqual([...documents.keys()].sort(), [...KEPT].sort());
  assert.equal(documents.get('users/bob').friendCount, 0);
  assert.deepEqual(auth.deleted, ['alice']);

  // A third call (e.g. the answer was lost) changes nothing, even though the Auth user is gone.
  const third = await deleteAccount('alice');
  assert.deepEqual({ ...third, images: 0, audio: 0 }, {
    cloudinary: 'deleted', images: 0, imagesSkipped: 0, audio: 0, posts: 0, comments: 0, reposts: 0, messages: 0,
    notifications: 0, reactions: 0, friendships: 0, blocks: 0, feedExclusions: 0, trips: 0, twinPairs: 0, twinShots: 0,
    history: 0, historyReports: 0, reshoots: 0
  });
  assert.equal(documents.get('users/bob').friendCount, 0, 'the friend is not decremented twice');
});

test('a Cloudinary failure is reported and does not stop the Firestore deletion', async () => {
  const { deleteAccount, documents, auth, warnings } = harness({ cloudinary: fakeCloudinary({ fail: true }) });
  const result = await deleteAccount('alice');
  assert.equal(result.cloudinary, 'failed');
  assert.deepEqual([...documents.keys()].sort(), [...KEPT].sort());
  assert.deepEqual(auth.deleted, ['alice']);
  assert.equal(warnings.length, 1);
  assert.ok(!warnings[0].includes('alice'), 'no uid or public id in logs');
});

test('without Cloudinary settings images are skipped and reported', async () => {
  const { deleteAccount, documents } = harness({ cloudinary: null });
  const result = await deleteAccount('alice');
  assert.equal(result.cloudinary, 'skipped_not_configured');
  assert.equal(result.images, 0);
  assert.deepEqual([...documents.keys()].sort(), [...KEPT].sort());
});

test('large accounts are processed page by page', async () => {
  const documents = { 'users/alice': { username: 'alice', friendCount: 0 }, 'usernames/alice': { uid: 'alice' },
    'posts/b1': { authorId: 'bob', reactions: {} } };
  const posts = PAGE_SIZE + POST_PAGE_SIZE + 3;
  for (let index = 0; index < posts; index++) {
    const id = `p${String(index).padStart(4, '0')}`;
    documents[`posts/${id}`] = { authorId: 'alice', imagePublicId: `lokap/posts/alice/${id}` };
    documents[`posts/${id}/comments/c`] = { authorId: 'bob' };
  }
  for (let index = 0; index < PAGE_SIZE + 5; index++) documents[`posts/b1/comments/c${index}`] = { authorId: 'alice' };
  const { deleteAccount, documents: stored, cloudinary } = harness({ documents });
  const result = await deleteAccount('alice');
  assert.equal(result.posts, posts);
  assert.equal(result.comments, PAGE_SIZE + 5);
  assert.equal(cloudinary.calls[0][1].length, posts, 'every imagePublicId was collected across pages');
  assert.deepEqual([...stored.keys()], ['posts/b1', 'deletedAccounts/alice']);
});

test('only images in the user\'s own folders or the old flat layout count as theirs', () => {
  assert.equal(ownedPublicId('alice', 'lokap/posts/alice/p1'), true);
  assert.equal(ownedPublicId('alice', 'lokap/avatars/alice/avatar_1'), true);
  assert.equal(ownedPublicId('alice', 'lokap/p1'), true);
  assert.equal(ownedPublicId('alice', 'lokap/posts/bob/p1'), false);
  assert.equal(ownedPublicId('alice', 'lokap/avatars/bob/avatar_1'), false);
  assert.equal(ownedPublicId('alice', 'lokap/avatar_1'), false);
  assert.equal(ownedPublicId('alice', 'lokap/posts/alicex/p1'), false);
  assert.equal(ownedPublicId('alice', 'samples/landscape'), false);
  assert.equal(ownedPublicId('alice', null), false);
});

// TwinShot (Đợt 5). alice is paired with bob (active, generation 2) and was paired with carol (ended).
// bob and carol are paired with each other in a pair alice is not part of.
const twin = () => ({
  'twinPairs/alice_bob': { members: ['alice', 'bob'], inviterId: 'alice', status: 'active', generation: 2,
    endedAt: null, endedBy: null, endReason: null },
  'twinPairs/alice_bob/sessions/s1_2026-12-19': { status: 'done', submitted: { alice: true, bob: true } },
  'twinPairs/alice_bob/sessions/s1_2026-12-19/shots/alice': { imagePublicId: `lokap/twinshot/alice/${'a'.repeat(32)}` },
  'twinPairs/alice_bob/sessions/s1_2026-12-19/shots/bob': { imagePublicId: `lokap/twinshot/bob/${'b'.repeat(32)}` },
  'twinPairs/alice_bob/sessions/s1_2026-12-20': { status: 'armed', submitted: { bob: true } },
  'twinPairs/alice_bob/sessions/s1_2026-12-20/shots/bob': { imagePublicId: `lokap/twinshot/bob/${'c'.repeat(32)}` },
  'twinPairs/alice_bob/journal/s1_2026-12-19': { members: ['alice', 'bob'], generation: 2, exportConsent: {} },
  'twinPairs/alice_carol': { members: ['alice', 'carol'], status: 'ended', generation: 1, endReason: 'stopped',
    endedBy: 'carol', endedAt: 1 },
  'twinPairs/alice_carol/sessions/s2_2026-11-01': { status: 'done', submitted: { alice: true } },
  'twinPairs/alice_carol/sessions/s2_2026-11-01/shots/alice': { imagePublicId: `lokap/twinshot/alice/${'d'.repeat(32)}` },
  'twinPairs/bob_carol': { members: ['bob', 'carol'], status: 'active', generation: 1 },
  'twinPairs/bob_carol/sessions/s3_2026-12-01': { status: 'waiting', submitted: { bob: true } },
  'twinPairs/bob_carol/sessions/s3_2026-12-01/shots/bob': { imagePublicId: `lokap/twinshot/bob/${'e'.repeat(32)}` },
  'twinActive/alice': { pairId: 'alice_bob', generation: 2 },
  'twinActive/bob': { pairId: 'alice_bob', generation: 2 },
  'twinActive/carol': { pairId: 'bob_carol', generation: 1 },
  'twinClock/alice': { at: 1 },
  'twinClock/bob': { at: 2 }
});

test('Y-D1 TwinShot: deletes the user\'s shots, ends open pairs and frees both locks', async () => {
  const { deleteAccount, documents, queries } = harness({ documents: { ...seed(), ...twin() } });
  const result = await deleteAccount('alice');
  assert.equal(result.twinPairs, 1, 'only alice_bob was still open');
  assert.equal(result.twinShots, 2);
  assert.ok(!documents.has('twinPairs/alice_bob/sessions/s1_2026-12-19/shots/alice'));
  assert.ok(!documents.has('twinPairs/alice_carol/sessions/s2_2026-11-01/shots/alice'), 'ended pairs too');
  for (const kept of ['twinPairs/alice_bob/sessions/s1_2026-12-19/shots/bob', 'twinPairs/alice_bob/sessions/s1_2026-12-20/shots/bob',
    'twinPairs/bob_carol/sessions/s3_2026-12-01/shots/bob', 'twinPairs/alice_bob/journal/s1_2026-12-19',
    'twinPairs/alice_bob/sessions/s1_2026-12-19', 'twinActive/carol', 'twinClock/bob']) {
    assert.ok(documents.has(kept), kept);
  }
  const ended = documents.get('twinPairs/alice_bob');
  assert.equal(ended.status, 'ended');
  assert.equal(ended.endedBy, 'alice');
  assert.equal(ended.endReason, 'unfriended');
  assert.equal(typeof ended.endedAt, 'symbol', 'server timestamp');
  assert.equal(ended.generation, 2);
  assert.equal(ended.inviterId, 'alice');
  assert.ok(!documents.has('twinActive/alice'));
  assert.ok(!documents.has('twinActive/bob'), 'the partner\'s lock pointed at this pair and generation');
  assert.ok(!documents.has('twinClock/alice'));
  assert.deepEqual(documents.get('twinPairs/alice_carol'), twin()['twinPairs/alice_carol'], 'already ended: unchanged');
  assert.deepEqual(documents.get('twinPairs/bob_carol'), twin()['twinPairs/bob_carol']);
  const shapes = new Set(queries.map((shape) => JSON.stringify(shape)));
  assert.ok(shapes.has(JSON.stringify({ scope: 'collection:twinPairs/sessions', filters: [], orders: [] })));
});

test('Y-D2 TwinShot: a partner lock for another pair or generation is kept; invited pairs end too', async () => {
  const documents = {
    ...seed(),
    'twinPairs/alice_bob': { members: ['alice', 'bob'], inviterId: 'bob', status: 'active', generation: 3 },
    'twinPairs/alice_carol': { members: ['alice', 'carol'], inviterId: 'alice', status: 'invited', generation: 1 },
    'twinActive/bob': { pairId: 'alice_bob', generation: 2 }, // stale generation
    'twinActive/carol': { pairId: 'carol_dave', generation: 1 } // another pair
  };
  const { deleteAccount, documents: stored } = harness({ documents });
  const result = await deleteAccount('alice');
  assert.equal(result.twinPairs, 2);
  assert.equal(result.twinShots, 0);
  assert.deepEqual(stored.get('twinActive/bob'), { pairId: 'alice_bob', generation: 2 });
  assert.deepEqual(stored.get('twinActive/carol'), { pairId: 'carol_dave', generation: 1 });
  for (const id of ['alice_bob', 'alice_carol']) {
    assert.equal(stored.get(`twinPairs/${id}`).status, 'ended', id);
    assert.equal(stored.get(`twinPairs/${id}`).endReason, 'unfriended', id);
  }
});

test('Y-D3 TwinShot: a failed shot delete stops at twinShot, and running again finishes', async () => {
  const { deleteAccount, documents, auth, hooks } = harness({ documents: { ...seed(), ...twin() } });
  let failures = 1;
  hooks.beforeWrite = (op) => {
    if (op.type === 'delete' && op.ref.path.endsWith('/shots/alice') && failures-- > 0) {
      throw Object.assign(new Error('deadline exceeded'), { code: 4 });
    }
  };
  await assert.rejects(deleteAccount('alice'), (error) =>
    error instanceof AccountDeletionError && error.step === 'twinShot' && error.code === 4);
  assert.ok(!documents.has('friendships/alice_bob'), 'friendships go first');
  assert.equal(documents.get('twinPairs/alice_bob').status, 'active', 'nothing ended yet');
  assert.ok(documents.has('twinActive/alice'));
  assert.ok(documents.has('blocks/alice_eve'), 'later steps did not run');
  assert.deepEqual(auth.deleted, []);

  const second = await deleteAccount('alice');
  assert.equal(second.twinPairs, 1);
  assert.equal(second.twinShots, 2);
  assert.equal(documents.get('twinPairs/alice_bob').status, 'ended');
  for (const gone of ['twinPairs/alice_bob/sessions/s1_2026-12-19/shots/alice',
    'twinPairs/alice_carol/sessions/s2_2026-11-01/shots/alice', 'twinActive/alice', 'twinActive/bob', 'twinClock/alice']) {
    assert.ok(!documents.has(gone), gone);
  }
  assert.deepEqual(auth.deleted, ['alice']);

  const third = await deleteAccount('alice');
  assert.equal(third.twinPairs, 0, 'an ended pair is not ended again');
  assert.equal(third.twinShots, 0);
});

test('TwinShot sessions are paged', async () => {
  const documents = { 'users/alice': { username: 'alice', friendCount: 0 }, 'usernames/alice': { uid: 'alice' },
    'twinPairs/alice_bob': { members: ['alice', 'bob'], status: 'ended', generation: 1 } };
  for (let index = 0; index < PAGE_SIZE + 3; index++) {
    const session = `twinPairs/alice_bob/sessions/${'f'.repeat(32)}_${String(index).padStart(4, '0')}`;
    documents[session] = { status: 'done' };
    documents[`${session}/shots/alice`] = {};
    documents[`${session}/shots/bob`] = {};
  }
  const { deleteAccount, documents: stored } = harness({ documents });
  const result = await deleteAccount('alice');
  assert.equal(result.twinShots, PAGE_SIZE + 3);
  assert.equal([...stored.keys()].filter((path) => path.endsWith('/shots/alice')).length, 0);
  assert.equal([...stored.keys()].filter((path) => path.endsWith('/shots/bob')).length, PAGE_SIZE + 3);
});

test('A4 rejects trip media, unknown folders and malformed paths even on an owned post', async () => {
  const ids = ['lokap/trips/t1/photo', 'lokap/future/asset', 'lokap/posts/alice/nested/photo',
    'lokap/avatars/alice/', 'lokap/', 'lokap//photo', 'lokap/..', 'lokap/other%2Fphoto'];
  for (const id of ids) assert.equal(ownedPublicId('alice', id), false, id);

  const documents = seed();
  documents['posts/photo'] = { authorId: 'alice', imagePublicId: ids[0] };
  const { deleteAccount, cloudinary } = harness({ documents });
  const result = await deleteAccount('alice');
  assert.equal(result.imagesSkipped, 2);
  assert.deepEqual(cloudinary.calls[0], ['ids', ['lokap/posts/alice/a1', 'lokap/a2']]);
});

test('owns_trips blocks every non-CLOSED state before images, Firestore writes or Auth deletion', async () => {
  for (const trip of [{ state: 'OPEN' }, { state: 'LOCKED' }, { state: 'UNKNOWN' }, {}]) {
    const initial = { ...seed(), 'trips/t': { ownerId: 'alice', ...trip } };
    const { deleteAccount, documents, cloudinary, auth, hooks } = harness({ documents: initial });
    hooks.beforeWrite = () => assert.fail('unexpected Firestore write');
    await assert.rejects(deleteAccount('alice'), { code: 'owns_trips' });
    assert.deepEqual(cloudinary.calls, []);
    assert.deepEqual(auth.deleted, []);
    assert.deepEqual(Object.fromEntries(documents), initial);
  }
});

test('owns_trips checks beyond a full page and allows retry after transfer or closure', async () => {
  const initial = seed();
  for (let i = 0; i < PAGE_SIZE; i++) initial['trips/a' + i] = { ownerId: 'alice', state: 'CLOSED' };
  initial['trips/z'] = { ownerId: 'alice', state: 'OPEN' };
  const { deleteAccount, documents, auth } = harness({ documents: initial, cloudinary: null });
  await assert.rejects(deleteAccount('alice'), { code: 'owns_trips' });
  assert.deepEqual(auth.deleted, []);
  documents.get('trips/z').ownerId = 'bob';
  await deleteAccount('alice');
  assert.deepEqual(auth.deleted, ['alice']);
  assert.equal(documents.get('trips/z').ownerId, 'bob');
});

test('owns_trips lookup failure stops deletion before any cleanup', async () => {
  const { db, cloudinary, auth, deleteAccount } = harness();
  const collection = db.collection;
  db.collection = (name) => {
    if (name === 'trips') throw Object.assign(new Error('unavailable'), { code: 14 });
    return collection(name);
  };
  await assert.rejects(deleteAccount('alice'), { step: 'trips', code: 14 });
  assert.deepEqual(cloudinary.calls, []);
  assert.deepEqual(auth.deleted, []);
});

test('trip data goes with the account, other members keep theirs', async () => {
  const { deleteAccount, documents, cloudinary } = harness({ documents: { ...seed(), ...trips() } });
  const result = await deleteAccount('alice');
  assert.equal(result.trips, 4);
  assert.deepEqual([...documents.keys()].sort(), [...KEPT, ...KEPT_TRIPS].sort());
  const all = trips();
  for (const path of KEPT_TRIPS) assert.deepEqual(documents.get(path), all[path], path);
  // Only reservations in her name, never the trip folder: it holds everybody's photos.
  assert.deepEqual(cloudinary.calls.filter(([kind]) => kind === 'ids').flatMap(([, ids]) => ids).sort(), [
    'lokap/a2', 'lokap/posts/alice/a1', 'lokap/trips/t1/p0', 'lokap/trips/t1/p1', 'lokap/trips/t2/p3'
  ]);
  assert.ok(cloudinary.calls.every(([kind, value]) => kind === 'ids' || !value.includes('trips')));
});

test('trip cleanup stopped at any write is finished by the next run', async () => {
  const paths = Object.keys(trips()).filter((path) => !KEPT_TRIPS.includes(path));
  assert.ok(paths.length > 20);
  for (const stop of paths) {
    const { deleteAccount, documents, hooks, auth } = harness({ documents: { ...seed(), ...trips() } });
    let failed = false;
    hooks.beforeWrite = (op) => {
      if (op.ref.path !== stop || failed) return;
      failed = true;
      throw Object.assign(new Error('deadline exceeded'), { code: 4 });
    };
    await assert.rejects(deleteAccount('alice'), { step: 'tripData', code: 4 }, stop);
    assert.ok(documents.has('users/alice'), 'the account stays until its trip data is gone');
    assert.deepEqual(auth.deleted, []);
    await deleteAccount('alice');
    assert.deepEqual([...documents.keys()].sort(), [...KEPT, ...KEPT_TRIPS].sort(), stop);
  }
});

test('a tenure document outlives its photos, so a partial delete can still be found', async () => {
  const { deleteAccount, documents, db } = harness({ documents: { ...seed(), ...trips() } });
  const removeTree = db.recursiveDelete;
  let failures = 1;
  // The real recursiveDelete writes in no fixed order and may stop half way.
  db.recursiveDelete = async (ref) => {
    if (ref.path === 'trips/t1/tenures/a1' || (ref.path.startsWith('trips/t1/tenures/a1/') && failures-- > 0)) {
      documents.delete('trips/t1/tenures/a1/grants/p2');
      if (ref.path === 'trips/t1/tenures/a1') documents.delete(ref.path);
      throw Object.assign(new Error('unavailable'), { code: 14 });
    }
    return removeTree(ref);
  };
  await assert.rejects(deleteAccount('alice'), { step: 'tripData', code: 14 });
  assert.ok(documents.has('trips/t1/tenures/a1'));
  await deleteAccount('alice');
  assert.ok(!documents.has('trips/t1/tenures/a1/photos/p1'));
});

test('a Cloudinary failure on trip photos still removes the trip data', async () => {
  const { deleteAccount, documents, warnings } = harness({
    documents: { ...seed(), ...trips() }, cloudinary: fakeCloudinary({ fail: true })
  });
  assert.equal((await deleteAccount('alice')).cloudinary, 'failed');
  assert.deepEqual([...documents.keys()].sort(), [...KEPT, ...KEPT_TRIPS].sort());
  assert.ok(!/alice|t1|p1/.test(warnings.join(' ')), 'no ids in logs');
});

test('trip reservations are collected past one page', async () => {
  const documents = { 'users/alice': { username: 'alice' }, 'tripUsers/alice/trips/t': { tripId: 't' }, 'trips/t': { ownerId: 'bob' } };
  for (let i = 0; i < PAGE_SIZE + 3; i++) documents['trips/t/uploads/p' + i] = { uid: 'alice', joinId: 'a' };
  const { deleteAccount, documents: stored, cloudinary } = harness({ documents });
  await deleteAccount('alice');
  assert.equal(cloudinary.calls[0][1].length, PAGE_SIZE + 3);
  assert.deepEqual([...stored.keys()].sort(), ['deletedAccounts/alice', 'trips/t']);
});

test('redacts photo snapshots in earlier replies without deleting the other sender’s text', async () => {
  const data = seed();
  const path = 'conversations/alice_bob/messages/';
  for (let i = 0; i <= PAGE_SIZE; ++i) {
    data[path + 'old' + i] = { senderId: 'bob', body: 'giữ lại',
      replyTo: { authorId: 'alice', postId: 'gone', caption: 'old', imageUrl: 'https://example.invalid/test' } };
  }
  const keep = { senderId: 'bob', body: 'khác', replyTo: { authorId: 'bob', postId: 'b1' } };
  data[path + 'other'] = keep;
  const { deleteAccount, documents } = harness({ documents: data });
  await deleteAccount('alice');
  for (let i = 0; i <= PAGE_SIZE; ++i) {
    assert.deepEqual(documents.get(path + 'old' + i), { senderId: 'bob', body: 'giữ lại' });
  }
  assert.deepEqual(documents.get(path + 'other'), keep);
});

test('Đợt 4: tư liệu, phiếu báo sai, lời nhờ Chụp tiếp và hạn mức đi cùng tài khoản', async () => {
  const { deleteAccount, documents, cloudinary } = harness({ documents: { ...seed(), ...city() } });
  const result = await deleteAccount('alice');
  assert.equal(result.history, 1);
  assert.equal(result.historyReports, 2, 'h2 theo reporterId, h3 là phiếu cũ tìm theo mã');
  assert.equal(result.reshoots, 2, 'nhờ đi và được nhờ, kèm ảnh trả lời của cả hai');
  assert.deepEqual([...documents.keys()].sort(), [...KEPT, ...KEPT_CITY].sort());
  const prefixes = cloudinary.calls.filter(([kind]) => kind === 'prefix').map(([, prefix]) => prefix);
  assert.ok(prefixes.includes('lokap/history/alice/') && prefixes.includes('lokap/reshoot/alice/'));
  assert.ok(!prefixes.some((prefix) => prefix.includes('/bob/')), 'ảnh trả lời của bạn bè nằm ở thư mục của họ');
});

test('Đợt 4: dừng giữa bước city thì lần chạy sau làm nốt', async () => {
  const { deleteAccount, documents, auth, hooks } = harness({ documents: { ...seed(), ...city() } });
  let failures = 1;
  hooks.beforeWrite = (op) => {
    if (op.type === 'delete' && op.ref.path.startsWith('reshootRequests/') && failures-- > 0) {
      throw Object.assign(new Error('unavailable'), { code: 14 });
    }
  };
  await assert.rejects(deleteAccount('alice'), (error) => error instanceof AccountDeletionError && error.step === 'city');
  assert.ok(!documents.has('landmarks/vm_1/history/h1'), 'tư liệu đã xoá trước khi lỗi');
  assert.ok(documents.has('cityQuota/alice') && documents.has('users/alice'));
  assert.deepEqual(auth.deleted, []);
  await deleteAccount('alice');
  assert.deepEqual([...documents.keys()].sort(), [...KEPT, ...KEPT_CITY].sort());
  assert.deepEqual(auth.deleted, ['alice']);
});

test('Đợt 4: phiếu cũ được quét qua nhiều trang', async () => {
  const documents = { ...seed() };
  for (let i = 0; i < PAGE_SIZE + 5; i++) {
    documents[`landmarks/vm_${String(i).padStart(4, '0')}/history/h/historyReports/${i === PAGE_SIZE + 2 ? 'alice' : 'zed'}`] =
      { reason: 'cũ' };
  }
  const { deleteAccount } = harness({ documents });
  assert.equal((await deleteAccount('alice')).historyReports, 1);
});
