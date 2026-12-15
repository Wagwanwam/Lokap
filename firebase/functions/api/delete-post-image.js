import { cert, getApps, initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore, initializeFirestore } from 'firebase-admin/firestore';
import { cloudinaryFromEnv, createCloudinaryAdmin } from '../src/cloudinary.js';
import { createPostImageDeleter } from '../src/delete-post-image.js';
import { readBody, sendResult } from '../src/http.js';

const existing = getApps()[0];
const app = existing ?? initializeApp({ credential: cert(JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT)) });
const config = cloudinaryFromEnv();
const remove = createPostImageDeleter({
  db: existing ? getFirestore(app) : initializeFirestore(app, { preferRest: true }),
  verifyIdToken: token => getAuth(app).verifyIdToken(token),
  cloudinary: config ? createCloudinaryAdmin(config) : null
});

export default async function handler(request, response) {
  sendResult(response, await remove({
    method: request.method, authorization: request.headers.authorization, body: readBody(request)
  }));
}
