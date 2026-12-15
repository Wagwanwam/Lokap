import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  buildPushData, deliverPush, DEVICE_STALE_MS, isInvalidToken, isStaleDevice, notificationEnabled, PUSH_TTL_MS, tokenKey
} from '../src/push.js';

const notice = { type: 'NEW_MESSAGE', conversationId: 'alice_bob', postId: null };
const data = buildPushData({ recipientId: 'bob', notificationId: 'message_1', notification: notice, actorName: 'Alice' });
const device = (token, extra = {}) => ({ token, enabled: true, platform: 'android', ...extra });
const successful = (tokens) => ({ responses: tokens.map(() => ({ success: true })) });

test('all existing preference toggles suppress the matching notifications', () => {
  for (const [key, types] of Object.entries({
    notifyNewPhotos: ['NEW_POST'], notifyReactions: ['REACTION', 'COMMENT'],
    notifyMessages: ['NEW_MESSAGE', 'TWINSHOT_INVITE', 'TWINSHOT_SCHEDULE', 'TWINSHOT_READY'], notifyFriendRequests: ['FRIEND_REQUEST', 'FRIEND_ACCEPTED']
  })) {
    for (const type of types) {
      assert.equal(notificationEnabled(type), true);
      assert.equal(notificationEnabled(type, { [key]: false }), false);
      assert.equal(notificationEnabled(type, { [key]: true }), true);
    }
  }
  assert.equal(notificationEnabled('POST_HIDDEN'), true);
  assert.equal(notificationEnabled('MALFORMED'), false);
  assert.equal(notificationEnabled('toString'), false);
});

test('payload contains only strings and safe preview copy, never private message contents', () => {
  assert.deepEqual(data, {
    recipientId: 'bob', notificationId: 'message_1', type: 'NEW_MESSAGE',
    title: 'Tin nhắn mới', body: 'Alice đã gửi bạn một tin nhắn.', conversationId: 'alice_bob'
  });
  const payload = buildPushData({ recipientId: 'bob', notificationId: 'message_1',
    notification: { ...notice, body: 'secret password', text: 'untrusted text' }, actorName: '\nAlice\u202e' });
  assert.equal(payload.body, data.body);
  assert.ok(Object.values(payload).every((value) => typeof value === 'string'));
});

test('TwinShot pushes carry fixed copy only: no actor name, activity, mode, message or routing ids', () => {
  const sessionId = '0123456789abcdef0123456789abcdef_2026-12-19';
  for (const [type, notificationId, sourceId, body] of [
    ['TWINSHOT_INVITE', 'twin_invite_alice_bob_1', 'alice_bob', 'Bạn có lời mời TwinShot'],
    ['TWINSHOT_SCHEDULE', 'twin_sched_0123456789abcdef0123456789abcdef_2', '0123456789abcdef0123456789abcdef',
      'Lịch TwinShot vừa đổi'],
    ['TWINSHOT_READY', `twin_ready_${sessionId}`, sessionId, 'Bạn cùng hẹn đã sẵn sàng']
  ]) {
    const payload = buildPushData({ recipientId: 'bob', notificationId, actorName: 'Alice',
      notification: { type, actorId: 'alice', sourceId, postId: null, conversationId: null,
        activity: 'Ngắm hoàng hôn', mode: 'secret', message: 'hẹn nhé' } });
    assert.deepEqual(payload, { recipientId: 'bob', notificationId, type, title: 'TwinShot', body }, type);
    assert.ok(!JSON.stringify(payload).includes('Alice'), type);
  }
});

test('missing routing IDs and unsupported types are rejected before sending', () => {
  for (const notification of [{ type: 'UNKNOWN' }, { type: 'NEW_MESSAGE' }, { type: 'COMMENT', postId: '../invalid' }]) {
    assert.equal(buildPushData({ recipientId: 'bob', notificationId: 'n1', notification }), null);
  }
});

test('only enabled Android devices receive a high-priority, data-only message; duplicate tokens send once', async () => {
  const calls = [];
  const done = {};
  await deliverPush({ data, devices: [device('one'), device('one'), device('two', { enabled: false }), device('ios', { platform: 'ios' })],
    send: async (message) => { calls.push(message); return successful(message.tokens); },
    checkpoint: async (value) => Object.assign(done, value), removeInvalid: async () => assert.fail('must not delete') });
  assert.equal(calls.length, 1);
  assert.deepEqual(calls[0], { tokens: ['one'], data, android: { priority: 'high', ttl: PUSH_TTL_MS } });
  assert.deepEqual(done, { [tokenKey('one')]: 'sent' });
});

test('partial retry never resends successful tokens and removes only permanently invalid tokens', async () => {
  const done = {};
  const removed = [];
  const devices = ['ok', 'expired', 'retry'].map((token) => device(token));
  await assert.rejects(deliverPush({ data, devices,
    send: async () => ({ responses: [
      { success: true },
      { success: false, error: { code: 'messaging/registration-token-not-registered' } },
      { success: false, error: { code: 'messaging/server-unavailable' } }
    ] }), checkpoint: async (value) => Object.assign(done, value), removeInvalid: async (value) => removed.push(value.token)
  }), /retryable/);
  assert.deepEqual(removed, ['expired']);
  const retryCalls = [];
  await deliverPush({ data, devices, completed: done,
    send: async (message) => { retryCalls.push(message.tokens); return successful(message.tokens); },
    checkpoint: async (value) => Object.assign(done, value), removeInvalid: async () => assert.fail('already removed') });
  assert.deepEqual(retryCalls, [['retry']]);
  assert.equal(done[tokenKey('ok')], 'sent');
});

test('payload/config errors do not delete a potentially valid registration', async () => {
  assert.equal(isInvalidToken({ code: 'messaging/invalid-argument' }), false);
  await assert.rejects(deliverPush({ data, devices: [device('valid')],
    send: async () => ({ responses: [{ success: false, error: { code: 'messaging/invalid-argument' } }] }),
    checkpoint: async () => assert.fail('not finished'), removeInvalid: async () => assert.fail('not invalid token')
  }), /retryable/);
});

test('a failed invalid-token cleanup preserves the successful-recipient checkpoint', async () => {
  const done = {};
  await assert.rejects(deliverPush({ data, devices: [device('ok'), device('expired')],
    send: async () => ({ responses: [{ success: true },
      { success: false, error: { code: 'messaging/registration-token-not-registered' } }] }),
    checkpoint: async (value) => Object.assign(done, value),
    removeInvalid: async () => { throw new Error('cleanup failed'); }
  }), /cleanup failed/);
  assert.deepEqual(done, { [tokenKey('ok')]: 'sent' });
});

test('a batch transport failure remains retryable and does not mark tokens delivered', async () => {
  await assert.rejects(deliverPush({ data, devices: [device('one')],
    send: async () => { throw new Error('network failure'); },
    checkpoint: async () => assert.fail('no response yet'), removeInvalid: async () => assert.fail('no response yet')
  }), /network failure/);
});

test('recipient batches respect the FCM 500 token limit', async () => {
  const counts = [];
  const checkpointSizes = [];
  await deliverPush({ data, devices: Array.from({ length: 501 }, (_, index) => device(`token-${index}`)),
    send: async (message) => { counts.push(message.tokens.length); return successful(message.tokens); },
    checkpoint: async (value) => checkpointSizes.push(Object.keys(value).length), removeInvalid: async () => {} });
  assert.deepEqual(counts, [500, 1]);
  assert.deepEqual(checkpointSizes, [500, 1]);
});

test('devices whose updatedAt is more than 60 days old are skipped, never deleted', async () => {
  const now = 1_000 * DEVICE_STALE_MS;
  const at = (age) => ({ toMillis: () => now - age });
  assert.equal(DEVICE_STALE_MS, 60 * 24 * 60 * 60 * 1000);
  const calls = [];
  const done = {};
  await deliverPush({ data, now, devices: [
    device('stale', { updatedAt: at(DEVICE_STALE_MS + 1) }),
    device('edge', { updatedAt: at(DEVICE_STALE_MS) }),
    device('fresh', { updatedAt: at(0) }),
    device('legacy') // no updatedAt: rules require one, so not treated as stale
  ], send: async (message) => { calls.push(message.tokens); return successful(message.tokens); },
  checkpoint: async (value) => Object.assign(done, value), removeInvalid: async () => assert.fail('stale is not invalid') });
  assert.deepEqual(calls, [['edge', 'fresh', 'legacy']]);
  assert.equal(done[tokenKey('stale')], undefined);
  assert.equal(isStaleDevice(device('x', { updatedAt: at(DEVICE_STALE_MS + 1) }), now), true);
  assert.equal(isStaleDevice(device('x', { updatedAt: 'not a timestamp' }), now), false);
});
