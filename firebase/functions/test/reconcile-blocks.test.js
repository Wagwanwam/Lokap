import assert from 'node:assert/strict';
import { test } from 'node:test';
import { reconcileBlocks } from '../scripts/reconcile-blocks.js';

// Không khởi tạo Firebase. Từng giao dịch chỉ ghi khi callback cuối cùng hoàn tất.
function fixture(records, conflict) {
  const writes = [];
  const doc = path => ({ path, id: path.split('/')[1] });
  const snapshot = ref => ({
    ref, id: ref.id, exists: Object.hasOwn(records, ref.path),
    data: () => records[ref.path], get: field => records[ref.path]?.[field]
  });
  const db = {
    collection(name) {
      return {
        doc: id => doc(name + '/' + id),
        orderBy() { assert.equal(name, 'blocks'); return this; },
        select(...fields) { assert.deepEqual(fields, ['blockerId', 'blockedId']); return this; },
        limit(size) {
          const page = cursor => ({
            get: async () => ({
              docs: Object.keys(records).filter(path => path.startsWith('blocks/')).sort()
                .map(doc).filter(ref => !cursor || ref.id > cursor).slice(0, size).map(snapshot)
            }),
            startAfter: page
          });
          return page();
        }
      };
    },
    async runTransaction(callback) {
      const pending = [];
      const tx = {
        getAll: async (...refs) => {
          assert.equal(pending.length, 0, 'Firestore requires all reads before writes');
          if (refs.at(-1).fieldMask) assert.deepEqual(refs.pop().fieldMask, ['friendCount']);
          return refs.map(snapshot);
        },
        set: (ref, value) => pending.push(() => { records[ref.path] = value; writes.push(ref.path); }),
        delete: ref => pending.push(() => { delete records[ref.path]; writes.push(ref.path); }),
        update: (ref, value) => pending.push(() => {
          assert.deepEqual(Object.keys(value), ['friendCount']);
          Object.assign(records[ref.path], value);
          writes.push(ref.path);
        })
      };
      if (conflict) {
        await callback(tx);
        pending.length = 0;
        conflict();
        conflict = null;
      }
      const result = await callback(tx);
      for (const commit of pending) commit();
      return result;
    }
  };
  return { db, writes };
}

const block = (blockerId, blockedId) => ({ blockerId, blockedId });
const link = (a, b, status) => ({ users: [a, b], status });

test('block preview paginates, counts mutual blocks once and never modifies records', async () => {
  const records = {
    'blocks/alice_bob': block('alice', 'bob'),
    'blocks/alice_carol': block('alice', 'carol'),
    'blocks/bob_alice': block('bob', 'alice'),
    'friendships/alice_bob': link('alice', 'bob', 'accepted'),
    'friendships/alice_carol': link('alice', 'carol', 'pending'),
    'feedExclusions/alice_carol': { users: ['alice', 'carol'] }
  };
  const original = structuredClone(records);
  const { db, writes } = fixture(records);
  assert.deepEqual(await reconcileBlocks(db, { pageSize: 1 }), {
    scanned: 3, pairs: 2, mismatches: 2, exclusionsToFix: 1, accepted: 1, pending: 1,
    updated: 0, skippedUnblocked: 0, invalid: 0
  });
  assert.deepEqual(writes, []);
  assert.deepEqual(records, original);
});

test('mutual blocks create one directionless exclusion and remove an accepted friendship once', async () => {
  const records = {
    'blocks/alice_bob': block('alice', 'bob'),
    'blocks/bob_alice': block('bob', 'alice'),
    'friendships/alice_bob': link('alice', 'bob', 'accepted'),
    'users/alice': { friendCount: 5, bio: 'keep' },
    'users/bob': { friendCount: 1 }
  };
  const { db, writes } = fixture(records);
  const summary = await reconcileBlocks(db, { apply: true, pageSize: 1 });
  assert.equal(summary.updated, 1);
  assert.equal(summary.accepted, 1);
  assert.deepEqual(records, {
    'blocks/alice_bob': block('alice', 'bob'),
    'blocks/bob_alice': block('bob', 'alice'),
    'feedExclusions/alice_bob': { users: ['alice', 'bob'] },
    'users/alice': { friendCount: 4, bio: 'keep' },
    'users/bob': { friendCount: 0 }
  });
  assert.equal((await reconcileBlocks(db, { apply: true })).mismatches, 0);
  assert.equal(writes.length, 4);
});

test('reverse block replaces any direction metadata and removes only the pending invitation', async () => {
  const records = {
    'blocks/z_a_1': block('z', 'a_1'),
    'feedExclusions/a_1_z': { users: ['z', 'a_1'], blockerId: 'z' },
    'friendships/a_1_z': link('a_1', 'z', 'pending'),
    'users/z': { friendCount: 3 }
  };
  const { db, writes } = fixture(records);
  assert.equal((await reconcileBlocks(db, { apply: true })).pending, 1);
  assert.deepEqual(records['feedExclusions/a_1_z'], { users: ['a_1', 'z'] });
  assert.deepEqual(writes.sort(), ['feedExclusions/a_1_z', 'friendships/a_1_z']);
});

test('a concurrent unblock preserves the new friendship and skips stale work', async () => {
  const records = { 'blocks/b_a': block('b', 'a') };
  const { db, writes } = fixture(records, () => {
    delete records['blocks/b_a'];
    records['friendships/a_b'] = link('a', 'b', 'accepted');
  });
  const summary = await reconcileBlocks(db, { apply: true });
  assert.equal(summary.skippedUnblocked, 1);
  assert.equal(summary.updated, 0);
  assert.deepEqual(writes, []);
  assert.deepEqual(records['friendships/a_b'], link('a', 'b', 'accepted'));
});

test('transaction retry uses the remaining opposite block and the current relationship only', async () => {
  const records = {
    'blocks/a_b': block('a', 'b'),
    'friendships/a_b': link('a', 'b', 'pending'),
    'users/b': { friendCount: 0 }
  };
  const { db, writes } = fixture(records, () => {
    delete records['blocks/a_b'];
    records['blocks/b_a'] = block('b', 'a');
    records['friendships/a_b'] = link('a', 'b', 'accepted');
  });
  const summary = await reconcileBlocks(db, { apply: true });
  assert.equal(summary.accepted, 1);
  assert.equal(summary.pending, 0);
  assert.equal(summary.updated, 1);
  assert.deepEqual(writes.sort(), ['feedExclusions/a_b', 'friendships/a_b']);
  assert.equal(records['users/b'].friendCount, 0);
  assert.equal(records['users/a'], undefined);
});

test('invalid blocks and unrelated relationships are left intact', async () => {
  const records = {
    'blocks/a_a': block('a', 'a'),
    'blocks/b_c': block('c', 'b'),
    'blocks/missing': {},
    'blocks/a_b_c': block('a', 'b_c'),
    'friendships/a_b_c': link('a_b', 'c', 'accepted')
  };
  const { db, writes } = fixture(records);
  assert.equal((await reconcileBlocks(db, { apply: true })).invalid, 4);
  assert.deepEqual(writes, []);
});
