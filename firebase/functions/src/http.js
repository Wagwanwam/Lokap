/**
 * Small helpers shared by the Vercel endpoints in api/. Each endpoint's logic returns
 * { status, body? } so it can be tested without HTTP; api/*.js only adapts Vercel's request/response.
 */

/** The ID token from "Authorization: Bearer <token>", or null. */
export function bearerToken(authorization) {
  return /^Bearer (\S+)$/.exec(authorization ?? '')?.[1] ?? null;
}

/** Decoded Firebase ID token of the caller, or null when the header is missing or the token is invalid/expired. */
export async function verifiedCaller(verifyIdToken, authorization) {
  const token = bearerToken(authorization);
  if (!token) return null;
  try {
    return (await verifyIdToken(token)) ?? null;
  } catch {
    return null;
  }
}

export const jsonError = (status, error) => ({ status, body: { error } });

/** Vercel parses JSON bodies lazily; malformed JSON throws on access and is treated as no body. */
export function readBody(request) {
  try {
    return request.body ?? null;
  } catch {
    return null;
  }
}

/** Writes a { status, body } result. Answers are per-user and short-lived, so nothing is cached by default. */
export function sendResult(response, { status, body, cacheControl = 'no-store' }) {
  response.setHeader('Cache-Control', cacheControl);
  if (body === undefined) {
    response.status(status).end();
  } else {
    response.status(status).json(body);
  }
}
