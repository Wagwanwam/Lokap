import assert from 'node:assert/strict';
import { test } from 'node:test';
import { parseOptions, reconcileFriendCounts } from '../scripts/reconcile-friend-counts.js';

// Chỉ có bảng dữ liệu trong bộ nhớ. Không khởi tạo Firebase hay truy cập thông tin xác thực.
function fixture(records, links, conflict) {
  const writes = [];
  const users = {
    orderBy() { return this; },
    select(...fields) { assert.deepEqual(fields, []); return this; },
    limit(size) {
      const page = cursor => ({
        get: async () => ({
          docs: Object.keys(records).sort().filter(id => !cursor || id > cursor)
            .slice(0, size).map(id => ({ ref: { id } }))
        }),
        startAfter: page
      });
      return page();
    }
  };
  const friendships = {
    where(field, op, uid) {
      assert.equal(field, 'users');
      assert.equal(op, 'array-contains');
      return { select: () => ({ uid }) };
    }
  };
  const db = {
    collection(name) {
      assert.ok(['users', 'friendships'].includes(name));
      return name === 'users' ? users : friendships;
    },
    async runTransaction(callback) {
      let staged;
      const tx = {
        getAll: async ({ id }, options) => {
          assert.deepEqual(options.fieldMask, ['friendCount']);
          return [{ exists: records[id] != null, get: key => records[id][key] }];
        },
        get: async ({ uid }) => ({
          docs: links.filter(link => link.users.includes(uid)).map(link => ({ data: () => link }))
        }),
        update: ({ id }, patch) => {
          assert.deepEqual(Object.keys(patch), ['friendCount']);
          staged = { id, patch };
        }
      };
      if (conflict) {
        await callback(tx);
        staged = undefined;
        conflict();
        conflict = null;
      }
      const result = await callback(tx);
      if (staged) {
        writes.push(staged);
        Object.assign(records[staged.id], staged.patch);
      }
      return result;
    }
  };
  return { db, writes };
}

const accepted = (a, b) => ({ users: [a, b], status: 'accepted' });

test('requires an explicit project and mode for remote access, dry run by default', () => {
  const local = { FIRESTORE_EMULATOR_HOST: '127.0.0.1:18080' };
  const args = ['--project', 'demo-lokap-social'];
  assert.deepEqual(parseOptions(args, local), { projectId: 'demo-lokap-social', target: 'emulator', apply: false });
  assert.equal(parseOptions([...args, '--apply'], local).apply, true);
  assert.throws(() => parseOptions([], local));
  assert.throws(() => parseOptions([...args, ...args], local));
  assert.throws(() => parseOptions([...args, '--live'], local));
  assert.throws(() => parseOptions([...args, '--apply', '--dry-run'], local));
  assert.throws(() => parseOptions(args, { FIRESTORE_EMULATOR_HOST: 'example.invalid:18080' }));
  assert.throws(() => parseOptions([...args, '--live'], {}));
  assert.throws(() => parseOptions(['--project', 'example-project', '--apply'], {}));
  assert.equal(parseOptions(['--project', 'example-project', '--live'], {}).apply, false);
});

test('dry run paginates, counts only unique accepted peers, and logs no account data', async () => {
  const records = { alice: { friendCount: 8 }, bob: { friendCount: 1 }, carol: {}, removed: null };
  const links = [accepted('alice', 'bob'), accepted('bob', 'alice'), accepted('bob', 'bob'),
    { users: ['alice', 'carol'], status: 'pending' }];
  const { db, writes } = fixture(records, links);
  const summary = await reconcileFriendCounts(db, { pageSize: 2 });
  assert.deepEqual(summary, { scanned: 4, mismatches: 2, updated: 0, overLimit: 0, skippedDeleted: 1 });
  assert.deepEqual(writes, []);
  assert.equal(records.alice.friendCount, 8);
});

test('repairs only mismatched counters including missing values and legacy counts over 20', async () => {
  const records = { alice: { friendCount: 0, bio: 'keep' }, bob: {}, carol: { friendCount: 0 } };
  const links = Array.from({ length: 22 }, (_, i) => accepted('alice', 'peer' + i));
  const original = structuredClone(links);
  const { db, writes } = fixture(records, links);
  assert.deepEqual(await reconcileFriendCounts(db, { apply: true }), {
    scanned: 3, mismatches: 2, updated: 2, overLimit: 1, skippedDeleted: 0
  });
  assert.deepEqual(records.alice, { friendCount: 22, bio: 'keep' });
  assert.equal(records.bob.friendCount, 0);
  assert.deepEqual(links, original);
  assert.equal((await reconcileFriendCounts(db, { apply: true })).updated, 0);
  assert.equal(writes.length, 2);
});

test('transaction retries recompute from current relationships and count committed work once', async () => {
  const records = { alice: { friendCount: 0 } };
  const links = [accepted('alice', 'bob')];
  const { db, writes } = fixture(records, links, () => {
    records.alice.friendCount++;
    links.push(accepted('alice', 'carol'));
  });
  assert.deepEqual(await reconcileFriendCounts(db, { apply: true }), {
    scanned: 1, mismatches: 1, updated: 1, overLimit: 0, skippedDeleted: 0
  });
  assert.deepEqual(writes, [{ id: 'alice', patch: { friendCount: 2 } }]);
});
