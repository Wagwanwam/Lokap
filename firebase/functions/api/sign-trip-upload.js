import { cert, getApps, initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore } from 'firebase-admin/firestore';
import { cloudinaryFromEnv } from '../src/cloudinary.js';
import { readBody, sendResult } from '../src/http.js';
import { createTripSigner, reserveTripUpload } from '../src/sign-trip-upload.js';

const app = getApps()[0] ?? initializeApp({credential:cert(JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT))});
const sign = createTripSigner({
  verifyIdToken: token => getAuth(app).verifyIdToken(token),
  cloudinary: cloudinaryFromEnv(process.env),
  reserve: (request, allowed) => reserveTripUpload(getFirestore(app),request,allowed)
});

export default async function handler(request,response) {
  sendResult(response,await sign({
    method:request.method, authorization:request.headers.authorization,body:readBody(request)
  }));
}
