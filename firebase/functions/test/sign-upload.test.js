import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { test } from 'node:test';
import { createRateLimiter } from '../src/rate-limit.js';
import { createUploadSigner } from '../src/sign-upload.js';

const NOW = 1_765_700_000_123; // ms; the signed timestamp is in whole seconds
const CLOUDINARY = { cloudName: 'demo-cloud', apiKey: '1234', apiSecret: 'test-secret', uploadPreset: null };
const claims = {
  'alice-token': { uid: 'alice', email_verified: true },
  'unverified-token': { uid: 'alice', email_verified: false },
  'no-claim-token': { uid: 'alice' }
};
const verifyIdToken = async (token) => {
  if (!claims[token]) throw new Error('invalid token');
  return claims[token];
};

function harness({ cloudinary = CLOUDINARY, limiter } = {}) {
  const verified = [];
  const sign = createUploadSigner({
    cloudinary, now: () => NOW, ...(limiter ? { limiter } : {}),
    verifyIdToken: async (token) => {
      verified.push(token);
      return verifyIdToken(token);
    }
  });
  const call = (body = { kind: 'post', publicId: 'post-1' }, token = 'alice-token') =>
    sign({ method: 'POST', authorization: `Bearer ${token}`, body });
  return { sign, call, verified };
}

// Computed here from Cloudinary's documented rule, independently of src/cloudinary.js.
const expectedSignature = (pairs, secret) =>
  createHash('sha1').update(pairs.map(([key, value]) => `${key}=${value}`).join('&') + secret).digest('hex');

test('signs a post upload for the caller\'s own folder', async () => {
  const { call } = harness();
  const result = await call({ kind: 'post', publicId: '3f2b9c1e-7a4d-4e8b-9f00-1234567890ab' });
  assert.equal(result.status, 200);
  assert.deepEqual(result.body, {
    cloudName: 'demo-cloud', apiKey: '1234', timestamp: 1_765_700_000,
    signature: expectedSignature([
      ['folder', 'lokap/posts/alice'], ['overwrite', 'false'],
      ['public_id', '3f2b9c1e-7a4d-4e8b-9f00-1234567890ab'], ['timestamp', '1765700000']
    ], 'test-secret'),
    folder: 'lokap/posts/alice', publicId: '3f2b9c1e-7a4d-4e8b-9f00-1234567890ab', overwrite: false, uploadPreset: null
  });
  assert.equal(Object.keys(result.body).length, 8);
  assert.ok(!JSON.stringify(result.body).includes('test-secret'), 'the secret never leaves the server');
});

test('signs an avatar upload and includes the preset when one is configured', async () => {
  const { call } = harness({ cloudinary: { ...CLOUDINARY, uploadPreset: 'lokap_signed' } });
  const result = await call({ kind: 'avatar', publicId: 'avatar_1765700000123' });
  assert.equal(result.status, 200);
  assert.equal(result.body.folder, 'lokap/avatars/alice');
  assert.equal(result.body.uploadPreset, 'lokap_signed');
  assert.equal(result.body.signature, expectedSignature([
    ['folder', 'lokap/avatars/alice'], ['overwrite', 'false'], ['public_id', 'avatar_1765700000123'],
    ['timestamp', '1765700000'], ['upload_preset', 'lokap_signed']
  ], 'test-secret'));
});

test('a folder or overwrite flag in the body is ignored', async () => {
  const { call } = harness();
  const result = await call({ kind: 'post', publicId: 'p1', folder: 'lokap/posts/bob', overwrite: true });
  assert.equal(result.body.folder, 'lokap/posts/alice');
  assert.equal(result.body.overwrite, false);
});

test('without Cloudinary settings the answer is 503 not_configured', async () => {
  const { call, verified } = harness({ cloudinary: null });
  assert.deepEqual(await call(), { status: 503, body: { error: 'not_configured' } });
  assert.deepEqual(verified, [], 'nothing to sign, so no token check either');
});

test('method, token and verified email are checked first', async () => {
  const { sign, call } = harness();
  assert.equal((await sign({ method: 'GET', body: {} })).status, 405);
  assert.deepEqual(await sign({ method: 'POST', body: {} }), { status: 401, body: { error: 'unauthenticated' } });
  assert.equal((await sign({ method: 'POST', authorization: 'Basic alice-token', body: {} })).status, 401);
  assert.equal((await call(undefined, 'forged-token')).status, 401);
  assert.deepEqual(await call(undefined, 'unverified-token'), { status: 403, body: { error: 'email_not_verified' } });
  assert.equal((await call(undefined, 'no-claim-token')).status, 403);
});

test('kind and publicId must match what the app uploads', async () => {
  const { call } = harness();
  const bad = [
    null, {}, { kind: 'post' }, { kind: 'banner', publicId: 'x' }, { kind: 'toString', publicId: 'x' },
    { kind: 'post', publicId: '' }, { kind: 'post', publicId: 'a'.repeat(65) }, { kind: 'post', publicId: '../bob/x' },
    { kind: 'post', publicId: 'a/b' }, { kind: 'post', publicId: 'a&folder=x' }, { kind: 'post', publicId: 42 },
    { kind: 'avatar', publicId: 'avatar_' }, { kind: 'avatar', publicId: 'avatar_abc' },
    { kind: 'avatar', publicId: `avatar_${'1'.repeat(21)}` }, { kind: 'avatar', publicId: 'p1' }
  ];
  for (const body of bad) assert.deepEqual(await call(body), { status: 400, body: { error: 'invalid_request' } }, JSON.stringify(body));
  assert.equal((await call({ kind: 'post', publicId: 'a'.repeat(64) })).status, 200);
  assert.equal((await call({ kind: 'post', publicId: 'avatar_1' })).status, 200);
});

test('past 30 signatures a minute the caller gets 429', async () => {
  const clock = { now: 0 };
  const { call } = harness({ limiter: createRateLimiter({ now: () => clock.now }) });
  for (let index = 0; index < 30; index++) assert.equal((await call()).status, 200);
  assert.deepEqual(await call(), { status: 429, body: { error: 'rate_limited' } });
  clock.now = 60_000;
  assert.equal((await call()).status, 200);
});

test('signs city history and reshoot uploads into the caller\'s own folders', async () => {
  const { call } = harness();
  const id = '0123456789abcdef0123456789abcdef';
  for (const [kind, folder] of [['history', 'lokap/history/alice'], ['reshoot', 'lokap/reshoot/alice']]) {
    const result = await call({ kind, publicId: id });
    assert.equal(result.status, 200);
    assert.equal(result.body.folder, folder);
    assert.equal(result.body.publicId, id);
  }
  for (const publicId of ['post-1', id.toUpperCase(), id + '0', '../bob/' + id, 'avatar_1765700000123']) {
    assert.equal((await call({ kind: 'history', publicId })).status, 400, publicId);
    assert.equal((await call({ kind: 'reshoot', publicId })).status, 400, publicId);
  }
});

test('signs TwinShot uploads into the caller\'s own folder', async () => {
  const { call } = harness();
  const id = '0123456789abcdef0123456789abcdef';
  const result = await call({ kind: 'twinshot', publicId: id });
  assert.equal(result.status, 200);
  assert.equal(result.body.folder, 'lokap/twinshot/alice');
  assert.equal(result.body.publicId, id);
  assert.equal(result.body.overwrite, false);
  assert.equal(result.body.signature, expectedSignature([
    ['folder', 'lokap/twinshot/alice'], ['overwrite', 'false'], ['public_id', id], ['timestamp', '1765700000']
  ], 'test-secret'));
  for (const publicId of ['post-1', id.toUpperCase(), id + '0', '01234567-89ab-cdef-0123-456789abcdef',
    '../bob/' + id, 'avatar_1765700000123']) {
    assert.equal((await call({ kind: 'twinshot', publicId })).status, 400, publicId);
  }
});
