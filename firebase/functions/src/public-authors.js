import { jsonError, verifiedCaller } from './http.js';
import { createRateLimiter } from './rate-limit.js';

const FILTERS = new Set(['provinceCode', 'wardCode', 'landmarkId']);
const KEYS = new Set(['field', 'value', 'limit', 'cutoff']);
const valid = body => body && typeof body === 'object' && !Array.isArray(body)
  && Object.keys(body).every(k => KEYS.has(k))
  && Number.isSafeInteger(body.cutoff) && body.cutoff >= 0
  && Number.isInteger(body.limit) && body.limit >= 1 && body.limit <= 2000
  && ((body.field == null && body.value == null) || (FILTERS.has(body.field)
    && typeof body.value === 'string' && body.value.trim().length > 0 && body.value.length <= 150));

async function exclusions(db, uid) {
  // Include legacy blocks before the pair index has been reconciled.
  const [pairs, sent, received] = await Promise.all([
    db.collection('feedExclusions').where('users', 'array-contains', uid).select('users').get(),
    db.collection('blocks').where('blockerId', '==', uid).select('blockedId').get(),
    db.collection('blocks').where('blockedId', '==', uid).select('blockerId').get()
  ]);
  const hidden = new Set();
  for (const pair of pairs.docs) {
    for (const id of pair.get('users')) if (id !== uid) hidden.add(id);
  }
  for (const block of sent.docs) hidden.add(block.get('blockedId'));
  for (const block of received.docs) hidden.add(block.get('blockerId'));
  return hidden;
}

export function createPublicAuthorsHandler({
  db, verifyIdToken, now = Date.now,
  limiter = createRateLimiter({ maxRequests: 30, maxItems: 10_000 }),
  maxScanSize = 4000
}) {
  return async ({ method, authorization, body }) => {
    if (method !== 'POST') return jsonError(405, 'method_not_allowed');
    const user = await verifiedCaller(verifyIdToken, authorization);
    if (!user?.uid) return jsonError(401, 'unauthenticated');
    if (user.email_verified !== true) return jsonError(403, 'email_not_verified');
    if (!valid(body)) return jsonError(400, 'invalid_request');
    if (!limiter.take(user.uid, body.limit)) return jsonError(429, 'rate_limited');
    try {
      const hidden = await exclusions(db, user.uid);
      let posts = db.collection('posts').where('audience', '==', 'public').where('status', '==', 'active')
        .where('publicVisibleAt', '<=', new Date(Math.min(now(), body.cutoff)));
      if (body.field) posts = posts.where(body.field, '==', body.value);
      posts = posts.orderBy('publicVisibleAt', 'desc').select('authorId');
      // The projection excludes publicVisibleAt, so it cannot be used as a cursor.
      // Expand only when exclusions consumed part of the page. Each pass is one
      // consistent snapshot and reads at most the requested window of author IDs.
      for (let size = body.limit; ; size = Math.min(size * 2, maxScanSize)) {
        const page = await posts.limit(size).get();
        const authors = new Set();
        // Same posts, newest first: the app reads each one by id (Rules check it again), so it does not
        // have to query every author's newest `limit` posts to find the global newest page.
        const postIds = [];
        for (const post of page.docs) {
          const id = post.get('authorId');
          if (typeof id !== 'string' || !id || hidden.has(id)) continue;
          authors.add(id);
          postIds.push(post.id);
          if (postIds.length === body.limit) break;
        }
        if (postIds.length === body.limit || page.size < size || size >= maxScanSize) {
          return { status: 200, body: { authors: [...authors], postIds } };
        }
      }
    } catch {
      // Never return an unfiltered or partial result on a failed exclusion lookup.
      return jsonError(503, 'query_failed');
    }
  };
}
