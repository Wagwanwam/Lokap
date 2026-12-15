import assert from 'node:assert/strict';
import { test } from 'node:test';
import { AccountDeletionError } from '../src/account-deletion.js';
import { RECENT_LOGIN_SECONDS, createDeleteAccountHandler } from '../src/delete-account.js';
import { createRateLimiter } from '../src/rate-limit.js';

const NOW_SECONDS = 1_765_700_000;
const claims = {
  fresh: { uid: 'alice', auth_time: NOW_SECONDS - 60 },
  edge: { uid: 'alice', auth_time: NOW_SECONDS - RECENT_LOGIN_SECONDS },
  stale: { uid: 'alice', auth_time: NOW_SECONDS - RECENT_LOGIN_SECONDS - 1 },
  'no-auth-time': { uid: 'alice' },
  unverified: { uid: 'carol', email_verified: false, auth_time: NOW_SECONDS }
};

function harness({ deleteAccount, limiter } = {}) {
  const deleted = [];
  const warnings = [];
  const handle = createDeleteAccountHandler({
    now: () => NOW_SECONDS * 1000,
    warn: (...args) => warnings.push(args.join(' ')),
    ...(limiter ? { limiter } : {}),
    verifyIdToken: async (token) => {
      if (!claims[token]) throw new Error('invalid token');
      return claims[token];
    },
    deleteAccount: deleteAccount ?? (async (uid) => {
      deleted.push(uid);
      return { cloudinary: 'deleted', images: 2, posts: 1 };
    })
  });
  const call = (token) => handle({ method: 'POST', authorization: `Bearer ${token}` });
  return { handle, call, deleted, warnings };
}

test('a fresh sign-in deletes the account and reports what was removed', async () => {
  const { call, deleted } = harness();
  assert.deepEqual(await call('fresh'), { status: 200, body: { ok: true, cloudinary: 'deleted', images: 2, posts: 1 } });
  assert.deepEqual(await call('edge'), { status: 200, body: { ok: true, cloudinary: 'deleted', images: 2, posts: 1 } });
  assert.deepEqual(deleted, ['alice', 'alice']);
});

test('an unverified email may still delete its own account', async () => {
  const { call, deleted } = harness();
  assert.equal((await call('unverified')).status, 200);
  assert.deepEqual(deleted, ['carol']);
});

test('POST and a valid ID token are required', async () => {
  const { handle, call, deleted } = harness();
  assert.equal((await handle({ method: 'GET', authorization: 'Bearer fresh' })).status, 405);
  assert.deepEqual(await handle({ method: 'POST' }), { status: 401, body: { error: 'unauthenticated' } });
  assert.deepEqual(await call('forged'), { status: 401, body: { error: 'unauthenticated' } });
  assert.deepEqual(deleted, []);
});

test('a sign-in older than 10 minutes must sign in again', async () => {
  const { call, deleted } = harness();
  for (const token of ['stale', 'no-auth-time']) {
    assert.deepEqual(await call(token), { status: 401, body: { error: 'requires_recent_login' } });
  }
  assert.deepEqual(deleted, []);
});

test('more than 5 calls a minute get 429 before any deletion', async () => {
  const clock = { now: 0 };
  const { call, deleted } = harness({
    limiter: createRateLimiter({ now: () => clock.now, maxRequests: 5, maxItems: 5 })
  });
  for (let index = 0; index < 5; index++) assert.equal((await call('fresh')).status, 200);
  assert.deepEqual(await call('fresh'), { status: 429, body: { error: 'rate_limited' } });
  assert.equal(deleted.length, 5);
});

test('the default limiter allows 5 calls a minute', async () => {
  const { call } = harness();
  for (let index = 0; index < 5; index++) assert.equal((await call('fresh')).status, 200);
  assert.equal((await call('fresh')).status, 429);
});

test('a failed step answers 503 incomplete and logs no uid', async () => {
  const { call, warnings } = harness({
    deleteAccount: async () => {
      throw new AccountDeletionError('friendships', Object.assign(new Error('users/alice not found'), { code: 5 }));
    }
  });
  assert.deepEqual(await call('fresh'), { status: 503, body: { error: 'incomplete' } });
  assert.equal(warnings.length, 1);
  assert.match(warnings[0], /friendships 5$/);
  assert.ok(!warnings[0].includes('alice'));
});

test('owns_trips returns 409 without logging a failed deletion or exposing trip data', async () => {
  const { call, warnings } = harness({
    deleteAccount: async () => { throw new AccountDeletionError('trips', { code: 'owns_trips' }); }
  });
  assert.deepEqual(await call('fresh'), { status: 409, body: { error: 'owns_trips' } });
  assert.deepEqual(warnings, []);
});
