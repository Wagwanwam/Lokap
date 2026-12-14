import { jsonError } from './http.js';

/**
 * GET /api/web-config: the Firebase Web config the account-deletion page (public/xoa-tai-khoan.html) needs.
 * These are public client values (they ship in every web/Android client), not secrets. The project id is read
 * from the service-account JSON already in FIREBASE_SERVICE_ACCOUNT; only its project_id is used.
 *
 * FIREBASE_WEB_API_KEY must be the key of a Firebase *Web* app: the Android key is restricted to the app.
 * FIREBASE_AUTH_DOMAIN defaults to <projectId>.firebaseapp.com.
 */
export function webConfigFromEnv(env = process.env) {
  const apiKey = env.FIREBASE_WEB_API_KEY?.trim();
  let projectId = null;
  try {
    projectId = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT ?? 'null')?.project_id ?? null;
  } catch {
    projectId = null;
  }
  if (!apiKey || typeof projectId !== 'string' || !projectId) return null;
  const authDomain = env.FIREBASE_AUTH_DOMAIN?.trim() || `${projectId}.firebaseapp.com`;
  return { apiKey, authDomain, projectId };
}

export function webConfigResponse({ method, env = process.env }) {
  if (method !== 'GET' && method !== 'HEAD') return jsonError(405, 'method_not_allowed');
  const config = webConfigFromEnv(env);
  if (!config) return jsonError(503, 'not_configured');
  // Public and identical for everyone: a short shared cache is fine.
  return { status: 200, body: config, cacheControl: 'public, max-age=300' };
}
