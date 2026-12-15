// In-memory stand-in for the Admin Firestore calls the account deletion makes. No SDK, no network.
// Not a *.test.js file, so `npm test` only loads it through the tests that import it.

export const DELETE = Symbol('FieldValue.delete');
export const SERVER_TIME = Symbol('FieldValue.serverTimestamp');

export class FieldPath {
  constructor(...segments) {
    this.segments = segments;
  }
}

export const FieldValue = { delete: () => DELETE, serverTimestamp: () => SERVER_TIME };

const segmentsOf = (field) => (field instanceof FieldPath ? field.segments : field.split('.'));
const fieldName = (field) => segmentsOf(field).join('.');

function readField(data, field) {
  let value = data;
  for (const segment of segmentsOf(field)) {
    if (value == null || typeof value !== 'object') return undefined;
    value = value[segment];
  }
  return value;
}

function writeField(data, field, value) {
  const segments = segmentsOf(field);
  let target = data;
  for (const segment of segments.slice(0, -1)) {
    target[segment] = { ...(target[segment] ?? {}) };
    target = target[segment];
  }
  if (value === DELETE) delete target[segments.at(-1)];
  else target[segments.at(-1)] = value;
}

const matches = (value, op, expected) => {
  if (op === '<=') return typeof value === 'number' && value <= expected.getTime();
  if (op === '==') return value === expected;
  if (op === 'array-contains') return Array.isArray(value) && value.includes(expected);
  if (op === 'in') return expected.includes(value);
  throw new Error(`unsupported operator ${op}`);
};

/**
 * `seed` maps document paths to data. `queries` logs the shape of every query run (for index checks),
 * `beforeWrite(op)` may throw to simulate a failed write; writes are applied only when a commit succeeds.
 */
export function createFakeFirestore(seed = {}) {
  const documents = new Map(Object.entries(seed).map(([path, data]) => [path, structuredClone(data)]));
  const queries = [];
  const hooks = { beforeWrite: null };

  const snapshot = (ref) => {
    const data = documents.get(ref.path);
    return {
      id: ref.id, ref, exists: data !== undefined,
      data: () => (data === undefined ? undefined : structuredClone(data)),
      get: (field) => (data === undefined ? undefined : readField(data, field))
    };
  };

  function apply(ops) {
    for (const op of ops) hooks.beforeWrite?.(op);
    for (const op of ops) {
      if (op.type === 'delete') documents.delete(op.ref.path);
      if (op.type === 'set') {
        const data = {};
        for (const [key, value] of Object.entries(op.data)) data[key] = value === SERVER_TIME ? 'server-time' : value;
        documents.set(op.ref.path, data);
      }
      if (op.type === 'update') {
        const current = documents.get(op.ref.path);
        if (current === undefined) throw Object.assign(new Error('No document to update'), { code: 5 });
        const next = structuredClone(current);
        for (const [field, value] of op.fields) writeField(next, field, value);
        documents.set(op.ref.path, next);
      }
    }
  }

  const updateFields = (args) => {
    if (args.length === 1) return Object.entries(args[0]);
    const pairs = [];
    for (let index = 0; index < args.length; index += 2) pairs.push([args[index], args[index + 1]]);
    return pairs;
  };

  function writer() {
    const ops = [];
    return {
      ops,
      delete(ref) { ops.push({ type: 'delete', ref }); return this; },
      set(ref, data) { ops.push({ type: 'set', ref, data }); return this; },
      update(ref, ...args) { ops.push({ type: 'update', ref, fields: updateFields(args) }); return this; }
    };
  }

  function doc(path) {
    const id = path.split('/').at(-1);
    return {
      id, path,
      collection: (name) => collection(`${path}/${name}`),
      get: async () => snapshot(doc(path)),
      delete: async () => apply([{ type: 'delete', ref: doc(path) }]),
      // Like Firestore: subcollections are listed even when this document itself is gone.
      listCollections: async () => {
        const ids = new Set();
        for (const key of documents.keys()) {
          if (key.startsWith(`${path}/`)) ids.add(key.slice(path.length + 1).split('/')[0]);
        }
        return [...ids].sort().map((name) => collection(`${path}/${name}`));
      }
    };
  }

  function query(scope, state = { filters: [], orders: [], limit: null, after: null, select: null }) {
    const next = (change) => query(scope, { ...state, ...change });
    const inScope = (path) => {
      const segments = path.split('/');
      if (scope.group) return segments.length % 2 === 0 && segments.at(-2) === scope.group;
      return path.startsWith(`${scope.path}/`) && !path.slice(scope.path.length + 1).includes('/');
    };
    return {
      ...(scope.group ? {} : { id: scope.path.split('/').at(-1), path: scope.path, doc: (id) => doc(`${scope.path}/${id}`) }),
      where: (field, op, value) => next({ filters: [...state.filters, { field, op, value }] }),
      orderBy: (field, direction = 'asc') => next({ orders: [...state.orders, { field, direction }] }),
      select: (...fields) => next({ select: fields }),
      limit: (count) => next({ limit: count }),
      startAfter: (last) => next({ after: last.ref.path }),
      shape: () => ({
        scope: scope.group ? `group:${scope.group}` : `collection:${scope.path.split('/').filter((_, i) => i % 2 === 0).join('/')}`,
        filters: state.filters.map(({ field, op }) => `${fieldName(field).replace(/^reactions\..*/, 'reactions.<uid>')} ${op}`),
        orders: state.orders.map(({ field, direction }) => `${fieldName(field)} ${direction}`)
      }),
      async get() {
        queries.push(this.shape());
        hooks.queryRead?.(this.shape().scope, state.select, state.limit);
        let paths = [...documents.keys()].filter(inScope).filter((path) =>
          state.filters.every(({ field, op, value }) => matches(readField(documents.get(path), field), op, value)));
        // Ordered by the requested fields, then by path (Firestore's implicit __name__ order).
        paths.sort((a, b) => {
          for (const { field, direction } of state.orders) {
            const [x, y] = [readField(documents.get(a), field), readField(documents.get(b), field)];
            if (x !== y) return (x < y ? -1 : 1) * (direction === 'desc' ? -1 : 1);
          }
          return a < b ? -1 : a > b ? 1 : 0;
        });
        if (state.after) paths = paths.filter((path) => path > state.after);
        if (state.limit != null) paths = paths.slice(0, state.limit);
        const docs = paths.map((path) => snapshot(doc(path)));
        return { docs, empty: docs.length === 0, size: docs.length };
      }
    };
  }

  const collection = (path) => query({ path });

  const db = {
    doc,
    collection,
    collectionGroup: (group) => query({ group }),
    batch() {
      const batch = writer();
      return { ...batch, commit: async () => apply(batch.ops) };
    },
    async runTransaction(body) {
      const tx = writer();
      // Documents and queries both answer get(); writes apply only when the body resolves.
      const result = await body({ ...tx, get: (target) => target.get() });
      apply(tx.ops);
      return result;
    },
    async getAll(...refs) {
      if (!refs.length) throw new Error('getAll requires at least one document reference');
      return Promise.all(refs.map((ref) => ref.get()));
    },
    async recursiveDelete(ref) {
      const ops = [...documents.keys()]
        .filter((path) => path === ref.path || path.startsWith(`${ref.path}/`))
        .map((path) => ({ type: 'delete', ref: doc(path) }));
      apply(ops);
    }
  };

  return { db, documents, queries, hooks };
}
