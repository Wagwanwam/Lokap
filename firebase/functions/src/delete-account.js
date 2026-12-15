import { jsonError, verifiedCaller } from './http.js';
import { createRateLimiter } from './rate-limit.js';

/** The ID token's auth_time must be at most this old: deleting needs a fresh sign-in, like Firebase's own rule. */
export const RECENT_LOGIN_SECONDS = 10 * 60;
/** A deletion is heavy; legitimate retries after a timeout need only a few calls a minute. */
export const DELETE_RATE_LIMIT = Object.freeze({ maxRequests: 5, maxItems: 5 });

/**
 * POST /api/delete-account with "Authorization: Bearer <Firebase ID token>" (no body).
 * The email does not have to be verified: unverified accounts may delete themselves too.
 *
 * 405 not POST · 401 {error:unauthenticated} · 401 {error:requires_recent_login} sign-in older than
 * 10 minutes (sign in again) · 409 {error:owns_trips} transfer or close trips first
 * · 429 {error:rate_limited} · 503 {error:incomplete} a step failed, calling
 * again resumes · 200 {ok:true, cloudinary, ...counts}.
 */
export function createDeleteAccountHandler({
  verifyIdToken, deleteAccount, limiter = createRateLimiter(DELETE_RATE_LIMIT), now = Date.now, warn = console.warn
}) {
  return async function deleteAccountRequest({ method, authorization }) {
    if (method !== 'POST') return jsonError(405, 'method_not_allowed');
    const caller = await verifiedCaller(verifyIdToken, authorization);
    if (!caller?.uid) return jsonError(401, 'unauthenticated');
    const authTime = caller.auth_time;
    if (!Number.isFinite(authTime) || now() / 1000 - authTime > RECENT_LOGIN_SECONDS) {
      return jsonError(401, 'requires_recent_login');
    }
    if (!limiter.take(caller.uid, 1)) return jsonError(429, 'rate_limited');
    try {
      const result = await deleteAccount(caller.uid);
      return { status: 200, body: { ok: true, ...result } };
    } catch (error) {
      if (error?.code === 'owns_trips') return jsonError(409, 'owns_trips');
      // Step name and error code only: never tokens, uids or document paths.
      warn('Account deletion incomplete, a retry resumes it:', error?.step ?? 'unknown', error?.code ?? '');
      return jsonError(503, 'incomplete');
    }
  };
}
