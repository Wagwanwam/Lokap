import { cert, getApps, initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore, initializeFirestore } from 'firebase-admin/firestore';
import { getMessaging } from 'firebase-admin/messaging';
import { createPushRelay } from '../src/relay.js';

// Vercel entry point (Hobby plan, free): POST https://<project>.vercel.app/api/push
// FIREBASE_SERVICE_ACCOUNT holds the whole service-account JSON as a Vercel environment variable.
// The key never belongs in the Android app, in git or in this folder (.vercelignore skips it).
const serviceAccount = process.env.FIREBASE_SERVICE_ACCOUNT;
if (!serviceAccount) throw new Error('FIREBASE_SERVICE_ACCOUNT is not set');

const existing = getApps()[0];
const app = existing ?? initializeApp({ credential: cert(JSON.parse(serviceAccount)) });
// REST instead of gRPC keeps cold starts short.
const db = existing ? getFirestore(app) : initializeFirestore(app, { preferRest: true });

const relay = createPushRelay({
  db,
  verifyIdToken: (token) => getAuth(app).verifyIdToken(token),
  send: (message) => getMessaging(app).sendEachForMulticast(message)
});

export default async function handler(request, response) {
  let body = null;
  try {
    body = request.body; // Vercel parses JSON; malformed JSON throws here
  } catch {
    // Answered as 400 by the relay.
  }
  const status = await relay({ method: request.method, authorization: request.headers.authorization, body });
  response.status(status).end();
}
