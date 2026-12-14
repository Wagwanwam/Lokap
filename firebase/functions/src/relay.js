import { dispatchNotification } from './dispatch.js';
import { createRateLimiter } from './rate-limit.js';

/** Must match PushTrigger.MAX_ITEMS in the Android app (a post reaches at most 20 friends). */
export const MAX_RELAY_ITEMS = 50;
const validId = (value) => typeof value === 'string' && /^[A-Za-z0-9_-]{1,150}$/.test(value);

/**
 * HTTP relay for the Spark plan, which has no Firestore triggers. Right after a notification write commits,
 * the app posts { items: [{ recipientId, notificationId }] } with the writer's Firebase ID token.
 * Security Rules already proved who wrote each notification, so only that writer may trigger its push,
 * and everything shown to the recipient is read from Firestore here, never taken from the request.
 *
 * Every item costs Firestore reads (Spark: 50,000 a day), so callers are checked before the first read:
 * unverified email → 403, over the per-uid rate limit (src/rate-limit.js, per instance only) → 429.
 *
 * Returns the HTTP status: 204 sent or skipped, 503 retry later, 429 too many calls, other 4xx retrying cannot help.
 */
export function createPushRelay({ db, verifyIdToken, send, limiter = createRateLimiter(), warn = console.warn }) {
  async function pushOne(actorId, uid, notificationId) {
    // Firestore reads are strongly consistent: a committed write is visible, so a miss means it was deleted.
    const snapshot = await db.doc(`users/${uid}/notifications/${notificationId}`).get();
    if (!snapshot.exists || snapshot.data().actorId !== actorId) return;
    await dispatchNotification({
      db, uid, notificationId, notification: snapshot.data(), createTime: snapshot.createTime, send
    });
  }

  return async function relay({ method, authorization, body }) {
    if (method !== 'POST') return 405;
    const token = /^Bearer (\S+)$/.exec(authorization ?? '')?.[1];
    if (!token) return 401;
    let caller;
    try {
      caller = await verifyIdToken(token);
    } catch {
      return 401;
    }
    // Same bar as the app's device registration and the Security Rules: throwaway accounts stop here.
    if (caller?.email_verified !== true) return 403;
    const items = body?.items;
    if (!Array.isArray(items) || items.length === 0 || items.length > MAX_RELAY_ITEMS) return 400;
    if (!limiter.take(caller.uid, items.length)) return 429;
    // Malformed, self-addressed and repeated items are dropped before any read.
    const unique = new Map();
    for (const item of items) {
      const { recipientId, notificationId } = item ?? {};
      if (validId(recipientId) && validId(notificationId) && recipientId !== caller.uid) {
        unique.set(`${recipientId}/${notificationId}`, [recipientId, notificationId]);
      }
    }
    const results = await Promise.allSettled(
      [...unique.values()].map(([uid, notificationId]) => pushOne(caller.uid, uid, notificationId)));
    const failures = results.filter((result) => result.status === 'rejected');
    // Only error messages are logged: never ID tokens, FCM tokens or notification contents.
    for (const failure of failures) warn('Push relay will be retried:', failure.reason?.message ?? failure.reason);
    return failures.length ? 503 : 204;
  };
}
