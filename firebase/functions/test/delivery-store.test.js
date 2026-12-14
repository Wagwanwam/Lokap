import assert from 'node:assert/strict';
import { test } from 'node:test';
import { createDeliveryStore } from '../src/delivery-store.js';

function database() {
  const documents = new Map();
  const db = {
    runTransaction: async (body) => body({
      get: async (ref) => ({ data: () => documents.get(ref.path) }),
      set: (ref, data) => {
        const previous = documents.get(ref.path) ?? {};
        documents.set(ref.path, { ...previous, ...data,
          ...(data.completed ? { completed: { ...previous.completed, ...data.completed } } : {}) });
      },
      update: (ref, data) => documents.set(ref.path, { ...documents.get(ref.path), ...data }),
      delete: (ref) => documents.delete(ref.path)
    })
  };
  return { db, documents };
}

test('duplicate invocations lease one delivery and resume accumulated checkpoints after failure', async () => {
  const { db } = database();
  const ref = { path: 'pushDeliveries/event' };
  const first = createDeliveryStore(db, ref);
  const second = createDeliveryStore(db, ref);
  assert.deepEqual(await first.claim(), {});
  await assert.rejects(second.claim(), /already leased/);
  await first.checkpoint({ token1: 'sent' });
  await first.checkpoint({ token2: 'invalid' });
  await first.finish(false);
  assert.deepEqual(await second.claim(), { token1: 'sent', token2: 'invalid' });
  await assert.rejects(first.checkpoint({ token3: 'sent' }), /lease changed/);
  await second.finish(true);
  assert.equal(await createDeliveryStore(db, ref).claim(), null);
});

test('invalid token cleanup preserves a concurrent token refresh', async () => {
  const { db, documents } = database();
  const ref = { path: 'users/alice/devices/installation' };
  documents.set(ref.path, { token: 'new-token' });
  const store = createDeliveryStore(db, { path: 'pushDeliveries/event' });
  await store.removeInvalid({ ref, token: 'old-token' });
  assert.equal(documents.get(ref.path).token, 'new-token');
  await store.removeInvalid({ ref, token: 'new-token' });
  assert.equal(documents.has(ref.path), false);
});
