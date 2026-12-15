import assert from 'node:assert/strict';
import { test } from 'node:test';
import { createRateLimiter } from '../src/rate-limit.js';
import { MAX_RELAY_ITEMS, createPushRelay } from '../src/relay.js';

const stamp = (millis) => ({ toMillis: () => millis, isEqual: (other) => other?.toMillis?.() === millis });
const CREATED = stamp(1_000);
const DAY_MS = 24 * 60 * 60 * 1000;

/** In-memory Firestore with the calls the relay, dispatch and delivery store make. `reads` logs every read. */
function firestore(seed) {
  const documents = new Map(Object.entries(seed));
  const reads = [];
  const snapshot = (ref) => {
    reads.push(ref.path);
    return {
      ref, exists: documents.has(ref.path), data: () => documents.get(ref.path),
      createTime: documents.has(ref.path) ? CREATED : undefined
    };
  };
  const doc = (path) => ({ path, get: async () => snapshot(doc(path)), collection: (name) => collection(`${path}/${name}`) });
  const collection = (path) => ({
    doc: (id) => doc(`${path}/${id}`),
    get: async () => {
      reads.push(`${path}/*`); // a query costs a read even when it matches nothing
      return {
        docs: [...documents.keys()]
          .filter((key) => key.startsWith(`${path}/`) && !key.slice(path.length + 1).includes('/'))
          .map((key) => snapshot(doc(key)))
      };
    }
  });
  const db = {
    doc,
    runTransaction: async (body) => body({
      get: async (ref) => snapshot(ref),
      set: (ref, data) => {
        const previous = documents.get(ref.path) ?? {};
        documents.set(ref.path, { ...previous, ...data,
          ...(data.completed ? { completed: { ...previous.completed, ...data.completed } } : {}) });
      },
      update: (ref, data) => documents.set(ref.path, { ...documents.get(ref.path), ...data }),
      delete: (ref) => documents.delete(ref.path)
    })
  };
  return { db, documents, reads };
}

const message = (extra = {}) => ({
  type: 'NEW_MESSAGE', actorId: 'alice', conversationId: 'alice_bob', postId: null,
  sourceId: 'm1', createdAt: stamp(Date.now()), isRead: false, ...extra
});
const seed = (extra = {}) => ({
  'users/alice': { displayName: 'Alice' },
  'users/bob': { displayName: 'Bob' },
  'users/bob/private/profile': {},
  'users/bob/devices/phone': { token: 'bob-phone', platform: 'android', enabled: true },
  'users/bob/notifications/message_m1': message(),
  ...extra
});
const claims = {
  'alice-token': { uid: 'alice', email_verified: true },
  'mallory-token': { uid: 'mallory', email_verified: true },
  'unverified-token': { uid: 'alice', email_verified: false },
  'no-claim-token': { uid: 'alice' }
};
const verifyIdToken = async (token) => {
  if (!claims[token]) throw new Error('invalid token');
  return claims[token];
};

function harness(documents = seed(), outcomes = () => ({ success: true }), limiter = undefined) {
  const { db, documents: stored, reads } = firestore(documents);
  const sent = [];
  const relay = createPushRelay({
    db, verifyIdToken, warn: () => {}, ...(limiter ? { limiter } : {}),
    send: async (fcm) => {
      sent.push(fcm);
      return { responses: fcm.tokens.map((token) => outcomes(token, sent.length)) };
    }
  });
  const call = (token, items = [{ recipientId: 'bob', notificationId: 'message_m1' }]) =>
    relay({ method: 'POST', authorization: `Bearer ${token}`, body: { items } });
  return { relay, call, sent, reads, documents: stored };
}

test('requests need POST, a valid Firebase ID token and a bounded batch', async () => {
  const { relay, call, sent } = harness();
  const body = { items: [{ recipientId: 'bob', notificationId: 'message_m1' }] };
  assert.equal(await relay({ method: 'GET', body }), 405);
  assert.equal(await relay({ method: 'POST', body }), 401);
  assert.equal(await relay({ method: 'POST', authorization: 'Basic alice-token', body }), 401);
  assert.equal(await call('forged-token'), 401);
  assert.equal(await relay({ method: 'POST', authorization: 'Bearer alice-token', body: null }), 400);
  assert.equal(await call('alice-token', []), 400);
  assert.equal(await call('alice-token', Array(MAX_RELAY_ITEMS + 1).fill(body.items[0])), 400);
  assert.equal(sent.length, 0);
});

test('only the account that wrote the notification can trigger its push, and only once', async () => {
  const { call, sent } = harness();
  assert.equal(await call('mallory-token'), 204);
  assert.equal(sent.length, 0);
  assert.equal(await call('alice-token'), 204);
  assert.equal(sent.length, 1);
  assert.deepEqual(sent[0].tokens, ['bob-phone']);
  assert.equal(sent[0].data.recipientId, 'bob');
  assert.equal(sent[0].data.body, 'Alice đã gửi bạn một tin nhắn.');
  assert.equal(await call('alice-token'), 204); // app retry or duplicate call: the receipt is complete
  assert.equal(sent.length, 1);
});

test('blocked, disabled, read, deleted and malformed notifications are skipped without retries', async () => {
  const cases = [
    seed({ 'blocks/bob_alice': { blockerId: 'bob', blockedId: 'alice' } }),
    seed({ 'users/bob/private/profile': { notifyMessages: false } }),
    seed({ 'users/bob/notifications/message_m1': message({ isRead: true }) }),
    seed({ 'users/bob/notifications/message_m1': message({ createdAt: stamp(Date.now() - 25 * 3_600_000) }) })
  ];
  for (const documents of cases) {
    const { call, sent } = harness(documents);
    assert.equal(await call('alice-token'), 204);
    assert.equal(sent.length, 0);
  }
  const { call, sent } = harness();
  for (const items of [[{ recipientId: 'bob', notificationId: 'message_gone' }], [{ recipientId: 'bob', notificationId: '../x' }],
    [{ recipientId: 'bob/devices', notificationId: 'message_m1' }], [{ recipientId: 'alice', notificationId: 'message_m1' }], [null]]) {
    assert.equal(await call('alice-token', items), 204);
  }
  assert.equal(sent.length, 0);
});

test('a TwinShot ready notice pushes once with fixed copy and follows notifyMessages and blocks', async () => {
  const notificationId = 'twin_ready_0123456789abcdef0123456789abcdef_2026-12-19';
  const ready = { [`users/bob/notifications/${notificationId}`]: {
    type: 'TWINSHOT_READY', actorId: 'alice', sourceId: '0123456789abcdef0123456789abcdef_2026-12-19',
    postId: null, conversationId: null, createdAt: stamp(Date.now()), isRead: false
  } };
  const items = [{ recipientId: 'bob', notificationId }];
  const { call, sent } = harness(seed(ready));
  assert.equal(await call('alice-token', items), 204);
  assert.equal(sent.length, 1);
  assert.deepEqual(sent[0].tokens, ['bob-phone']);
  assert.deepEqual(sent[0].data, { recipientId: 'bob', notificationId, type: 'TWINSHOT_READY',
    title: 'TwinShot', body: 'Bạn cùng hẹn đã sẵn sàng' });
  for (const extra of [{ 'users/bob/private/profile': { notifyMessages: false } },
    { 'blocks/bob_alice': { blockerId: 'bob', blockedId: 'alice' } },
    { 'blocks/alice_bob': { blockerId: 'alice', blockedId: 'bob' } }]) {
    const skipped = harness(seed({ ...ready, ...extra }));
    assert.equal(await skipped.call('alice-token', items), 204);
    assert.equal(skipped.sent.length, 0, JSON.stringify(extra));
  }
});

test('a retryable FCM failure answers 503 and the retry sends only the unfinished device', async () => {
  const documents = seed({ 'users/bob/devices/tablet': { token: 'bob-tablet', platform: 'android', enabled: true } });
  const { call, sent } = harness(documents, (token, attempt) =>
    token === 'bob-tablet' && attempt === 1 ? { success: false, error: { code: 'messaging/internal-error' } } : { success: true });
  assert.equal(await call('alice-token'), 503);
  assert.equal(await call('alice-token'), 204);
  assert.deepEqual(sent.map((fcm) => fcm.tokens), [['bob-phone', 'bob-tablet'], ['bob-tablet']]);
});

test('one batch covers every friend who received a new photo', async () => {
  const post = { type: 'NEW_POST', actorId: 'alice', postId: 'p1', conversationId: null, sourceId: 'p1',
    createdAt: stamp(Date.now()), isRead: false };
  const documents = seed({
    'users/carol': { displayName: 'Carol' }, 'users/carol/private/profile': {},
    'users/carol/devices/phone': { token: 'carol-phone', platform: 'android', enabled: true },
    'users/bob/notifications/post_p1': post, 'users/carol/notifications/post_p1': post
  });
  const { call, sent } = harness(documents);
  assert.equal(await call('alice-token', [
    { recipientId: 'bob', notificationId: 'post_p1' }, { recipientId: 'carol', notificationId: 'post_p1' }
  ]), 204);
  assert.deepEqual(sent.map((fcm) => [fcm.tokens[0], fcm.data.type, fcm.data.postId]).sort(),
    [['bob-phone', 'NEW_POST', 'p1'], ['carol-phone', 'NEW_POST', 'p1']]);
});

test('a caller without a verified email gets 403 before any Firestore read', async () => {
  const { call, sent, reads } = harness();
  assert.equal(await call('unverified-token'), 403); // even the notification's real writer
  assert.equal(await call('no-claim-token'), 403);
  assert.equal(await call('unverified-token', Array(MAX_RELAY_ITEMS).fill({ recipientId: 'bob', notificationId: 'x' })), 403);
  assert.deepEqual(reads, []);
  assert.equal(sent.length, 0);
});

test('past 30 requests a minute the relay answers 429 before reading, and serves again once the window passes', async () => {
  const clock = { now: 0 };
  const { call, sent, reads } = harness(seed(), undefined, createRateLimiter({ now: () => clock.now }));
  for (let index = 0; index < 30; index++) assert.equal(await call('alice-token'), 204);
  assert.equal(sent.length, 1); // the other 29 found the receipt complete
  const readsBefore = reads.length;
  clock.now = 59_999;
  assert.equal(await call('alice-token'), 429);
  assert.equal(reads.length, readsBefore);
  assert.equal(await call('mallory-token'), 204, 'the limit is per uid');
  clock.now = 60_000;
  assert.equal(await call('alice-token'), 204);
});

test('past 200 items a minute the relay answers 429 before reading', async () => {
  const clock = { now: 0 };
  const { call, reads } = harness(seed(), undefined, createRateLimiter({ now: () => clock.now }));
  const fake = (batch) => Array.from({ length: MAX_RELAY_ITEMS }, (_, index) =>
    ({ recipientId: 'bob', notificationId: `fake_${batch}_${index}` }));
  for (let batch = 0; batch < 4; batch++) assert.equal(await call('alice-token', fake(batch)), 204);
  assert.equal(reads.length, 4 * MAX_RELAY_ITEMS); // one read per invented id: what the limit caps
  assert.equal(await call('alice-token'), 429);
  assert.equal(reads.length, 4 * MAX_RELAY_ITEMS);
  clock.now = 60_000;
  assert.equal(await call('alice-token'), 204);
});

test('a repeated item is read and pushed once', async () => {
  const { call, sent, reads } = harness();
  assert.equal(await call('alice-token', Array(MAX_RELAY_ITEMS).fill({ recipientId: 'bob', notificationId: 'message_m1' })), 204);
  assert.equal(sent.length, 1);
  assert.equal(reads.filter((path) => path === 'users/bob/notifications/message_m1').length, 2); // relay + dispatch recheck
});

test('a device not refreshed for over 60 days gets no push and keeps its document', async () => {
  const documents = seed({
    'users/bob/devices/phone': { token: 'bob-phone', platform: 'android', enabled: true, updatedAt: stamp(Date.now() - 61 * DAY_MS) },
    'users/bob/devices/tablet': { token: 'bob-tablet', platform: 'android', enabled: true, updatedAt: stamp(Date.now() - 59 * DAY_MS) }
  });
  const { call, sent, documents: stored } = harness(documents);
  assert.equal(await call('alice-token'), 204);
  assert.deepEqual(sent.map((fcm) => fcm.tokens), [['bob-tablet']]);
  assert.ok(stored.has('users/bob/devices/phone'));
});
