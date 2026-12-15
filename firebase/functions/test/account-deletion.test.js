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

const KEPT = [
  'users/bob', 'usernames/bob', 'users/carol', 'users/dave', 'friendships/bob_carol', 'blocks/bob_eve',
  'feedExclusions/bob_eve', 'friendChanges/bob', 'posts/a1/reports/bob', 'posts/b1', 'posts/b1/comments/c3',
  'posts/b1/reports/alice', 'posts/b2', 'conversations/alice_bob', 'conversations/alice_bob/messages/m2',
  'conversations/bob_carol', 'conversations/bob_carol/messages/m3', 'users/bob/notifications/comment_c3',
  'landmarks/vm_1', 'landmarks/vm_1/reports/alice', 'deletedAccounts/alice'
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
    cloudinary: 'deleted', images: 4, imagesSkipped: 1, audio: 1, posts: 3, comments: 1, reposts: 1, messages: 1,
    notifications: 2, reactions: 2, friendships: 3, blocks: 2, feedExclusions: 2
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
    // Voice kèm ảnh nằm cùng folder bài nhưng ở loại video của Cloudinary
    ['prefix', 'lokap/posts/alice/', 'video']
  ]);
});

test('queries only need the indexes listed in the README', async () => {
  const { deleteAccount, queries } = harness();
  await deleteAccount('alice');
  const shapes = [...new Set(queries.map((shape) => JSON.stringify(shape)))].map((shape) => JSON.parse(shape));
  const expected = [
    // Automatic single-field indexes (collection scope, map subfields included):
    { scope: 'collection:posts', filters: ['authorId =='], orders: [] },
    { scope: 'collection:posts', filters: ['reactions.<uid> in'], orders: [] },
    { scope: 'collection:conversations', filters: ['members array-contains'], orders: [] },
    { scope: 'collection:conversations/messages', filters: ['senderId =='], orders: [] },
    { scope: 'collection:conversations/messages', filters: ['replyTo.authorId =='], orders: [] },
    { scope: 'collection:friendships', filters: ['users array-contains'], orders: [] },
    { scope: 'collection:blocks', filters: ['blockerId =='], orders: [] },
    { scope: 'collection:blocks', filters: ['blockedId =='], orders: [] },
    { scope: 'collection:feedExclusions', filters: ['users array-contains'], orders: [] },
    { scope: 'collection:usernames', filters: ['uid =='], orders: [] },
    // Collection-group scope: need single-field overrides (comments.authorId, notifications.actorId)…
    { scope: 'group:comments', filters: ['authorId =='], orders: [] },
    { scope: 'group:notifications', filters: ['actorId =='], orders: [] },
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
    notifications: 0, reactions: 0, friendships: 0, blocks: 0, feedExclusions: 0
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
