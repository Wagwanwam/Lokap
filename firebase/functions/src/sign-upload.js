import { signParams } from './cloudinary.js';
import { jsonError, verifiedCaller } from './http.js';
import { createRateLimiter } from './rate-limit.js';

/** Post images use public_id = postId (Security Rules: imagePublicId ends with the post's id). */
export const POST_PUBLIC_ID = /^[A-Za-z0-9_-]{1,64}$/;
/** Avatars use public_id = "avatar_" + epoch millis, as CloudinaryUploader.uploadAvatar does. */
export const AVATAR_PUBLIC_ID = /^avatar_[0-9]{1,20}$/;
/**
 * City history copies and reshoot replies use public_id = document id: a UUID without dashes (Security Rules).
 * TwinShot shots use a random UUID without dashes too (not the shot id, which is the uid).
 */
export const CITY_PUBLIC_ID = /^[0-9a-f]{32}$/;
/** Same folders the app uploads to today; the server picks them from the verified uid, never from the body. */
export const UPLOAD_FOLDERS = Object.freeze({
  post: 'lokap/posts', avatar: 'lokap/avatars', history: 'lokap/history', reshoot: 'lokap/reshoot',
  twinshot: 'lokap/twinshot'
});
const PUBLIC_ID_RULES = {
  post: POST_PUBLIC_ID, avatar: AVATAR_PUBLIC_ID, history: CITY_PUBLIC_ID, reshoot: CITY_PUBLIC_ID, twinshot: CITY_PUBLIC_ID
};
// Firebase uids are 28 alphanumeric characters; anything else could break the unescaped "k=v&k=v" string.
const SAFE_UID = /^[A-Za-z0-9_-]{1,128}$/;

/**
 * POST /api/sign-upload: signs one Cloudinary upload for the caller's own folder, so the upload preset
 * can be switched to Signed and nobody can upload into another user's folder or overwrite an image.
 *
 * Signed parameters: folder, overwrite=false, public_id, timestamp and upload_preset (only when
 * CLOUDINARY_UPLOAD_PRESET is set). The app must send exactly these values with api_key and signature;
 * Cloudinary rejects a signature older than one hour.
 *
 * 405 not POST · 503 {error:not_configured} Cloudinary env missing (the app falls back to unsigned upload)
 * · 401 no/invalid token · 403 email not verified · 400 bad kind/publicId · 429 rate limit · 200 signature.
 */
export function createUploadSigner({ verifyIdToken, cloudinary, limiter = createRateLimiter(), now = Date.now }) {
  return async function signUpload({ method, authorization, body }) {
    if (method !== 'POST') return jsonError(405, 'method_not_allowed');
    if (!cloudinary) return jsonError(503, 'not_configured');
    const caller = await verifiedCaller(verifyIdToken, authorization);
    if (!caller) return jsonError(401, 'unauthenticated');
    // Same bar as Security Rules for writing posts and profiles.
    if (caller.email_verified !== true) return jsonError(403, 'email_not_verified');
    const kind = body?.kind;
    const publicId = body?.publicId;
    const rule = Object.hasOwn(PUBLIC_ID_RULES, kind) ? PUBLIC_ID_RULES[kind] : null;
    if (!rule || typeof publicId !== 'string' || !rule.test(publicId) || !SAFE_UID.test(caller.uid ?? '')) {
      return jsonError(400, 'invalid_request');
    }
    if (!limiter.take(caller.uid, 1)) return jsonError(429, 'rate_limited');

    const folder = `${UPLOAD_FOLDERS[kind]}/${caller.uid}`;
    const timestamp = Math.floor(now() / 1000);
    const { cloudName, apiKey, apiSecret, uploadPreset } = cloudinary;
    const params = { folder, overwrite: 'false', public_id: publicId, timestamp };
    if (uploadPreset) params.upload_preset = uploadPreset;
    return {
      status: 200,
      body: {
        cloudName, apiKey, timestamp, signature: signParams(params, apiSecret),
        folder, publicId, overwrite: false, uploadPreset: uploadPreset ?? null
      }
    };
  };
}
