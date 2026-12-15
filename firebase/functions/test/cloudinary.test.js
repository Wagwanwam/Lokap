import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  DELETE_BATCH, MAX_QUERY_CHARS, cloudinaryFromEnv, createCloudinaryAdmin, deleteBatches, signParams
} from '../src/cloudinary.js';

const CONFIG = { cloudName: 'demo-cloud', apiKey: '1234', apiSecret: 'test-secret' };

test('signature matches the example in Cloudinary\'s documentation', () => {
  const params = { timestamp: 1315060510, public_id: 'sample_image', eager: 'w_400,h_300,c_pad|w_260,h_200,c_crop' };
  assert.equal(signParams(params, 'abcd'), 'bfd09f95f331f558cbd1320e67aa8d488770583e');
});

test('settings need cloud name, API key and secret; the preset is optional', () => {
  const full = { CLOUDINARY_CLOUD_NAME: 'demo-cloud', CLOUDINARY_API_KEY: '1234', CLOUDINARY_API_SECRET: 'test-secret' };
  assert.deepEqual(cloudinaryFromEnv(full), { ...CONFIG, uploadPreset: null });
  assert.equal(cloudinaryFromEnv({ ...full, CLOUDINARY_UPLOAD_PRESET: ' lokap ' }).uploadPreset, 'lokap');
  for (const missing of Object.keys(full)) {
    assert.equal(cloudinaryFromEnv({ ...full, [missing]: '' }), null);
    assert.equal(cloudinaryFromEnv({ ...full, [missing]: undefined }), null);
  }
  assert.equal(cloudinaryFromEnv({}), null);
});

test('public ids are sent in batches of at most 100 and a bounded URL', () => {
  const short = Array.from({ length: 250 }, (_, index) => `lokap/p${index}`);
  assert.deepEqual(deleteBatches(short).map((batch) => batch.length), [100, 100, 50]);
  const long = Array.from({ length: 100 }, (_, index) => `lokap/posts/${'u'.repeat(28)}/${index}-${'x'.repeat(36)}`);
  const batches = deleteBatches(long);
  assert.ok(batches.length > 1);
  assert.deepEqual(batches.flat(), long);
  for (const batch of batches) {
    assert.ok(batch.length <= DELETE_BATCH);
    const query = new URLSearchParams(batch.map((id) => ['public_ids[]', id])).toString();
    assert.ok(query.length <= MAX_QUERY_CHARS, `query of ${query.length} chars`);
  }
  assert.deepEqual(deleteBatches([]), []);
});

function fakeFetch(answers) {
  const calls = [];
  const fetch = async (url, init) => {
    calls.push({ url: new URL(url), init });
    const answer = answers.shift() ?? { status: 200, body: { deleted: {} } };
    return { ok: answer.status < 300, status: answer.status, json: async () => answer.body };
  };
  return { calls, fetch };
}

test('deletes by public ids with basic auth and counts only real deletions', async () => {
  const { calls, fetch } = fakeFetch([{ status: 200, body: { deleted: { 'lokap/a': 'deleted', 'lokap/b': 'not_found' } } }]);
  const admin = createCloudinaryAdmin(CONFIG, { fetch });
  assert.equal(await admin.deleteByPublicIds(['lokap/a', 'lokap/b', 'lokap/a']), 1);
  assert.equal(calls.length, 1);
  const [{ url, init }] = calls;
  assert.equal(init.method, 'DELETE');
  assert.equal(init.headers.authorization, `Basic ${Buffer.from('1234:test-secret').toString('base64')}`);
  assert.equal(`${url.origin}${url.pathname}`, 'https://api.cloudinary.com/v1_1/demo-cloud/resources/image/upload');
  assert.deepEqual(url.searchParams.getAll('public_ids[]'), ['lokap/a', 'lokap/b']);
  assert.equal(url.searchParams.get('invalidate'), 'true');
  assert.ok(!url.href.includes('test-secret'), 'the secret never goes into the URL');
  assert.equal(await admin.deleteByPublicIds([]), 0);
  assert.equal(calls.length, 1, 'nothing to delete, no call');
});

test('prefix deletes follow next_cursor until Cloudinary reports no partial result', async () => {
  const { calls, fetch } = fakeFetch([
    { status: 200, body: { deleted: { a: 'deleted', b: 'deleted' }, partial: true, next_cursor: 'c1' } },
    { status: 200, body: { deleted: { c: 'deleted' }, partial: false } }
  ]);
  const admin = createCloudinaryAdmin(CONFIG, { fetch });
  assert.equal(await admin.deleteByPrefix('lokap/posts/alice/'), 3);
  assert.deepEqual(calls.map(({ url }) => [url.searchParams.get('prefix'), url.searchParams.get('next_cursor')]),
    [['lokap/posts/alice/', null], ['lokap/posts/alice/', 'c1']]);
});

test('audio (Cloudinary resource type video) is deleted through the video/upload endpoint', async () => {
  const { calls, fetch } = fakeFetch([
    { status: 200, body: { deleted: { 'lokap/posts/alice/p1': 'deleted' } } },
    { status: 200, body: { deleted: { a: 'deleted' }, partial: false } }
  ]);
  const admin = createCloudinaryAdmin(CONFIG, { fetch });
  assert.equal(await admin.deleteByPublicIds(['lokap/posts/alice/p1'], 'video'), 1);
  assert.equal(await admin.deleteByPrefix('lokap/posts/alice/', 'video'), 1);
  for (const { url } of calls) {
    assert.equal(`${url.origin}${url.pathname}`, 'https://api.cloudinary.com/v1_1/demo-cloud/resources/video/upload');
  }
  await assert.rejects(admin.deleteByPrefix('lokap/posts/alice/', 'raw'), /resource type/);
});

test('HTTP 200 must acknowledge every requested asset even when deleting voice', async () => {
  const deleted = { a: 'deleted', b: 'not_found' };
  for (const body of [
    { deleted: { a: 'deleted' } }, { deleted: {} }, { deleted, partial: true, next_cursor: 'more' },
    { deleted, next_cursor: 'more' }, { deleted: { a: 'deleted', b: 'error' } }
  ]) {
    const { fetch } = fakeFetch([{ status: 200, body }]);
    await assert.rejects(createCloudinaryAdmin(CONFIG, { fetch }).deleteByPublicIds(['a', 'b'], 'video'),
      /Cloudinary delete response/);
  }
});

test('malformed or failed HTTP 200 deletion never reports success or leaks identifiers', async () => {
  for (const body of [
    null, {}, { deleted: [] }, { deleted: null }, { deleted: {}, error: { message: 'private-id' } },
    { deleted: { 'private-id': 'failed' } }, { deleted: {}, partial: 'false' }
  ]) {
    const { fetch } = fakeFetch([{ status: 200, body }]);
    await assert.rejects(createCloudinaryAdmin(CONFIG, { fetch }).deleteByPrefix('private-id/', 'video'),
      { message: 'Invalid Cloudinary delete response' });
  }
});

test('a partial prefix response needs a usable cursor, but an empty complete page is valid', async () => {
  for (const next_cursor of [undefined, '', '  ', 123]) {
    const { fetch } = fakeFetch([{ status: 200, body: { deleted: {}, partial: true, next_cursor } }]);
    await assert.rejects(createCloudinaryAdmin(CONFIG, { fetch }).deleteByPrefix('lokap/posts/alice/'),
      /Incomplete Cloudinary prefix/);
  }
  const { fetch } = fakeFetch([{ status: 200, body: { deleted: {}, partial: false } }]);
  assert.equal(await createCloudinaryAdmin(CONFIG, { fetch }).deleteByPrefix('lokap/posts/alice/'), 0);
});

test('an HTTP error throws with the status only', async () => {
  const { fetch } = fakeFetch([{ status: 401, body: { error: { message: 'Invalid api_key for lokap/posts/alice/a1' } } }]);
  const admin = createCloudinaryAdmin(CONFIG, { fetch });
  await assert.rejects(admin.deleteByPrefix('lokap/posts/alice/'), (error) =>
    error.message === 'Cloudinary delete answered HTTP 401');
});
