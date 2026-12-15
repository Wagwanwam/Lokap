import { cert, getApps, initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore, initializeFirestore } from 'firebase-admin/firestore';
import { readBody, sendResult } from '../src/http.js';
import { createPublicAuthorsHandler } from '../src/public-authors.js';

const existing = getApps()[0];
const app = existing ?? initializeApp({ credential: cert(JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT)) });
const list = createPublicAuthorsHandler({
  db: existing ? getFirestore(app) : initializeFirestore(app, { preferRest: true }),
  verifyIdToken: token => getAuth(app).verifyIdToken(token)
});

export default async function handler(request, response) {
  sendResult(response, await list({
    method: request.method, authorization: request.headers.authorization, body: readBody(request)
  }));
}
