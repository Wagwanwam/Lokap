import { cert, getApps, initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { FieldPath, FieldValue, getFirestore, initializeFirestore } from 'firebase-admin/firestore';
import { createAccountDeleter } from '../src/account-deletion.js';
import { cloudinaryFromEnv, createCloudinaryAdmin } from '../src/cloudinary.js';
import { createDeleteAccountHandler } from '../src/delete-account.js';
import { sendResult } from '../src/http.js';

// Vercel entry point: POST https://<project>.vercel.app/api/delete-account (maxDuration 60 s in vercel.json).
// Used by the web page /xoa-tai-khoan. Env: FIREBASE_SERVICE_ACCOUNT, and the three CLOUDINARY_* values to
// delete images too (without them images are skipped and the answer says "skipped_not_configured").
const serviceAccount = process.env.FIREBASE_SERVICE_ACCOUNT;
if (!serviceAccount) throw new Error('FIREBASE_SERVICE_ACCOUNT is not set');

const existing = getApps()[0];
const app = existing ?? initializeApp({ credential: cert(JSON.parse(serviceAccount)) });
// REST instead of gRPC keeps cold starts short (same as api/push.js).
const db = existing ? getFirestore(app) : initializeFirestore(app, { preferRest: true });
const auth = getAuth(app);
const cloudinaryConfig = cloudinaryFromEnv(process.env);

const deleteAccountRequest = createDeleteAccountHandler({
  verifyIdToken: (token) => auth.verifyIdToken(token),
  deleteAccount: createAccountDeleter({
    db, auth, FieldPath, FieldValue,
    cloudinary: cloudinaryConfig ? createCloudinaryAdmin(cloudinaryConfig) : null
  })
});

export default async function handler(request, response) {
  const result = await deleteAccountRequest({ method: request.method, authorization: request.headers.authorization });
  sendResult(response, result);
}
