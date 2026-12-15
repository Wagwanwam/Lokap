import { createHash } from 'node:crypto';

export const PUSH_TTL_MS = 24 * 60 * 60 * 1000;
/** The app rewrites its device document (updatedAt) on every sign-in and app resume. */
export const DEVICE_STALE_MS = 60 * 24 * 60 * 60 * 1000;
const preferenceKeys = {
  NEW_POST: 'notifyNewPhotos',
  REACTION: 'notifyReactions',
  COMMENT: 'notifyReactions',
  NEW_MESSAGE: 'notifyMessages',
  FRIEND_REQUEST: 'notifyFriendRequests',
  FRIEND_ACCEPTED: 'notifyFriendRequests',
  POST_HIDDEN: null,
  TWINSHOT_INVITE: 'notifyMessages',
  TWINSHOT_SCHEDULE: 'notifyMessages',
  TWINSHOT_READY: 'notifyMessages'
};
const copy = {
  NEW_POST: ['Ảnh mới', 'đã chia sẻ một ảnh mới.'],
  REACTION: ['Cảm xúc mới', 'đã thả cảm xúc vào ảnh của bạn.'],
  COMMENT: ['Bình luận mới', 'đã bình luận về ảnh của bạn.'],
  NEW_MESSAGE: ['Tin nhắn mới', 'đã gửi bạn một tin nhắn.'],
  FRIEND_REQUEST: ['Lời mời kết bạn', 'đã gửi bạn lời mời kết bạn.'],
  FRIEND_ACCEPTED: ['Đã kết bạn', 'đã chấp nhận lời mời kết bạn của bạn.'],
  POST_HIDDEN: ['Thông báo Lokap', 'Một bài viết của bạn đã bị ẩn.'],
  TWINSHOT_INVITE: ['TwinShot', 'Bạn có lời mời TwinShot'],
  TWINSHOT_SCHEDULE: ['TwinShot', 'Lịch TwinShot vừa đổi'],
  TWINSHOT_READY: ['TwinShot', 'Bạn cùng hẹn đã sẵn sàng']
};
/** Fixed body, no actor name: POST_HIDDEN and TwinShot (no activity, mode, message or image, plan 3.8). */
const FIXED_BODY = new Set(['POST_HIDDEN', 'TWINSHOT_INVITE', 'TWINSHOT_SCHEDULE', 'TWINSHOT_READY']);

export const tokenKey = (token) => createHash('sha256').update(token).digest('hex');

export function notificationEnabled(type, preferences = {}) {
  if (!Object.hasOwn(preferenceKeys, type)) return false;
  const key = preferenceKeys[type];
  return key === null || preferences[key] !== false;
}

function id(value) {
  return typeof value === 'string' && value.length > 0 && value.length <= 150 && !value.includes('/')
    ? value : null;
}

export function buildPushData({ recipientId, notificationId, notification, actorName }) {
  if (!id(recipientId) || !id(notificationId) || !Object.hasOwn(copy, notification.type)) return null;
  const { type } = notification;
  const postId = id(notification.postId);
  const conversationId = id(notification.conversationId);
  if (type === 'NEW_MESSAGE' && !conversationId) return null;
  if (['NEW_POST', 'REACTION', 'COMMENT', 'POST_HIDDEN'].includes(type) && !postId) return null;
  const actor = (typeof actorName === 'string' ? actorName : '')
    .replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]/g, '').trim().slice(0, 30) || 'Một người dùng';
  const [title, text] = copy[type];
  return {
    recipientId, notificationId, type, title,
    body: FIXED_BODY.has(type) ? text : `${actor} ${text}`,
    ...(postId ? { postId } : {}),
    ...(conversationId ? { conversationId } : {})
  };
}

export function isInvalidToken(error) {
  return ['messaging/registration-token-not-registered', 'messaging/invalid-registration-token']
    .includes(error?.code);
}

/**
 * A device not refreshed for over 60 days is skipped (its token is most likely dead), but its document
 * is kept: opening the app refreshes updatedAt and pushes resume. A missing updatedAt (rules require it,
 * so only legacy data) is not treated as stale.
 */
export function isStaleDevice(device, now = Date.now()) {
  const updated = device.updatedAt?.toMillis?.();
  return typeof updated === 'number' && now - updated > DEVICE_STALE_MS;
}

/** Store checkpoints after every FCM batch. A retry sends only unfinished tokens. */
export async function deliverPush({
  data, devices, completed = {}, send, checkpoint, removeInvalid, ttl = PUSH_TTL_MS, now = Date.now()
}) {
  const unique = new Map();
  for (const device of devices) {
    if (device.enabled !== true || device.platform !== 'android' || isStaleDevice(device, now) ||
        typeof device.token !== 'string' || !device.token || completed[tokenKey(device.token)]) continue;
    const existing = unique.get(device.token) ?? [];
    existing.push(device);
    unique.set(device.token, existing);
  }
  const tokens = [...unique.keys()];
  let retry = false;
  for (let offset = 0; offset < tokens.length; offset += 500) {
    const chunk = tokens.slice(offset, offset + 500);
    // No notification payload: the app validates the active account before showing anything.
    const response = await send({ tokens: chunk, data, android: { priority: 'high', ttl } });
    if (response.responses.length !== chunk.length) throw new Error('Incomplete FCM response');
    const finished = {};
    const invalid = [];
    for (let index = 0; index < chunk.length; index++) {
      const token = chunk[index];
      const outcome = response.responses[index];
      if (outcome.success) finished[tokenKey(token)] = 'sent';
      else if (isInvalidToken(outcome.error)) {
        invalid.push(token);
      } else retry = true;
    }
    if (Object.keys(finished).length) await checkpoint(finished);
    // Persist successes first, so a failed cleanup does not resend those recipients.
    for (const token of invalid) {
      // Compare tokens at deletion time: a concurrent refresh must not be removed.
      for (const device of unique.get(token)) await removeInvalid(device);
      await checkpoint({ [tokenKey(token)]: 'invalid' });
    }
  }
  if (retry) throw new Error('FCM has retryable recipients');
  return tokens.length;
}
