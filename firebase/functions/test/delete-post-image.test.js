import assert from 'node:assert/strict';
import { test } from 'node:test';
import { createFakeFirestore } from './fake-firestore.js';
import { createPostImageDeleter } from '../src/delete-post-image.js';

const setup = (override = {}) => {
  const { db } = createFakeFirestore({ 'posts/photo': {
    authorId: 'alice', imagePublicId: 'lokap/posts/alice/photo', status: 'deleting', ...override
  } });
  const calls = [];
  const remove = createPostImageDeleter({
    db, verifyIdToken: async uid => ({ uid, email_verified: true }),
    cloudinary: { deleteByPublicIds: async (ids, type) => { calls.push(...ids.map(id => type ? `${type}:${id}` : id)); return 0; } }
  });
  return { calls, call: (user = 'alice') => remove({
    method: 'POST', authorization: 'Bearer ' + user, body: {postId: 'photo', publicId: 'unused'}
  }) };
};

test('delete post image only removes the public id recorded for the author', async () => {
  const { calls, call } = setup();
  assert.equal((await call('bob')).status, 403);
  assert.deepEqual(calls, []);
  assert.equal((await call()).status, 200);
  assert.deepEqual(calls, ['lokap/posts/alice/photo']);
});

test('active posts and mismatched assets cannot be removed', async () => {
  for (const override of [{ status: 'active' }, { imagePublicId: 'lokap/posts/bob/photo' }]) {
    const { calls, call } = setup(override);
    assert.notEqual((await call()).status, 200);
    assert.deepEqual(calls, []);
  }
});

test('a post with a voice also removes the audio (same public id, video type)', async () => {
  const { calls, call } = setup({ audioUrl: 'https://res.cloudinary.com/demo/video/upload/v1/lokap/posts/alice/photo.m4a' });
  assert.equal((await call()).status, 200);
  assert.deepEqual(calls, ['lokap/posts/alice/photo', 'video:lokap/posts/alice/photo']);
});

test('an upload whose post was never created is removed only from the caller folder', async () => {
  const { db } = createFakeFirestore({});
  const calls = [];
  const remove = createPostImageDeleter({
    db, verifyIdToken: async uid => ({ uid, email_verified: true }),
    cloudinary: { deleteByPublicIds: async (ids, type) => { calls.push(...ids.map(id => type ? `${type}:${id}` : id)); return 0; } }
  });
  const result = await remove({ method: 'POST', authorization: 'Bearer alice',
    body: { postId: 'orphan', publicId: 'lokap/posts/bob/orphan' } });
  assert.equal(result.status, 200);
  assert.deepEqual(calls, ['lokap/posts/alice/orphan', 'video:lokap/posts/alice/orphan']);
});

test('an existing post of someone else is never treated as an orphan', async () => {
  const { calls, call } = setup({ authorId: 'bob', imagePublicId: 'lokap/posts/bob/photo', status: 'active' });
  assert.equal((await call()).status, 403);
  assert.deepEqual(calls, []);
});
