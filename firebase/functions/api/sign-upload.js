import { cert, getApps, initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { cloudinaryFromEnv } from '../src/cloudinary.js';
import { readBody, sendResult } from '../src/http.js';
import { createUploadSigner } from '../src/sign-upload.js';

// Vercel entry point: POST https://<project>.vercel.app/api/sign-upload
// Env: FIREBASE_SERVICE_ACCOUNT (whole JSON), CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY, CLOUDINARY_API_SECRET,
// optional CLOUDINARY_UPLOAD_PRESET. The API secret only signs here; it is never sent to the app.
const serviceAccount = process.env.FIREBASE_SERVICE_ACCOUNT;
if (!serviceAccount) throw new Error('FIREBASE_SERVICE_ACCOUNT is not set');

const app = getApps()[0] ?? initializeApp({ credential: cert(JSON.parse(serviceAccount)) });

const signUpload = createUploadSigner({
  verifyIdToken: (token) => getAuth(app).verifyIdToken(token),
  cloudinary: cloudinaryFromEnv(process.env)
});

export default async function handler(request, response) {
  const result = await signUpload({
    method: request.method, authorization: request.headers.authorization, body: readBody(request)
  });
  sendResult(response, result);
}
