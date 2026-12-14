import { sendResult } from '../src/http.js';
import { webConfigResponse } from '../src/web-config.js';

// Vercel entry point: GET https://<project>.vercel.app/api/web-config (public Firebase Web config for the
// account-deletion page). Env: FIREBASE_WEB_API_KEY, optional FIREBASE_AUTH_DOMAIN, and
// FIREBASE_SERVICE_ACCOUNT for the project id. No Firebase Admin needed, so no SDK is loaded here.
export default function handler(request, response) {
  sendResult(response, webConfigResponse({ method: request.method, env: process.env }));
}
