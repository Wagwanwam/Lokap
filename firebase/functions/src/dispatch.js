import { buildPushData, deliverPush, notificationEnabled, PUSH_TTL_MS, tokenKey } from './push.js';
import { createDeliveryStore } from './delivery-store.js';

/**
 * Sends users/{uid}/notifications/{notificationId} to the recipient's enabled Android devices.
 * Shared by the Firestore trigger (index.js, Blaze) and the HTTP relay (relay.js, Spark + Vercel).
 * Both paths use the same delivery receipt, so running both never pushes one notification twice.
 * Returns false when nothing may be sent (read, expired, blocked, disabled or already delivered).
 */
export async function dispatchNotification({ db, uid, notificationId, notification, createTime, send, now = Date.now() }) {
  const age = now - (notification.createdAt?.toMillis() ?? 0);
  if (age < -60_000 || age >= PUSH_TTL_MS || notification.isRead === true) return false;
  const recipient = db.doc(`users/${uid}`);
  const [profile, preferences, current, devices] = await Promise.all([
    recipient.get(), recipient.collection('private').doc('profile').get(),
    recipient.collection('notifications').doc(notificationId).get(), recipient.collection('devices').get()
  ]);
  // Do not replay deleted/recreated or already-read notifications, or deleted accounts.
  if (!profile.exists || !current.exists || current.data().isRead === true ||
      !current.createTime.isEqual(createTime) ||
      !notificationEnabled(notification.type, preferences.data())) return false;
  let actorName;
  if (typeof notification.actorId === 'string' && notification.actorId && !notification.actorId.includes('/')) {
    if (notification.actorId === uid && notification.type !== 'POST_HIDDEN') return false;
    const [actor, blocked, blockedBy] = await Promise.all([
      db.doc(`users/${notification.actorId}`).get(),
      db.doc(`blocks/${uid}_${notification.actorId}`).get(),
      db.doc(`blocks/${notification.actorId}_${uid}`).get()
    ]);
    if (blocked.exists || blockedBy.exists) return false;
    actorName = actor.data()?.displayName;
  }
  const data = buildPushData({ recipientId: uid, notificationId, notification, actorName });
  if (!data) return false;
  const receipt = tokenKey(`${uid}/${notificationId}/${createTime.toMillis()}`);
  const store = createDeliveryStore(db, db.doc(`pushDeliveries/${receipt}`));
  const completed = await store.claim();
  if (completed === null) return false;
  try {
    await deliverPush({
      data,
      devices: devices.docs.map((document) => ({ ...document.data(), ref: document.ref })),
      completed,
      ttl: Math.max(0, PUSH_TTL_MS - age),
      now,
      send,
      checkpoint: store.checkpoint,
      removeInvalid: store.removeInvalid
    });
    await store.finish(true);
  } catch (error) {
    await store.finish(false);
    throw error;
  }
  return true;
}
