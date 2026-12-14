import { initializeApp } from 'firebase-admin/app';
import { getFirestore } from 'firebase-admin/firestore';
import { getMessaging } from 'firebase-admin/messaging';
import { onDocumentCreated } from 'firebase-functions/v2/firestore';
import { info } from 'firebase-functions/logger';
import { dispatchNotification } from './dispatch.js';

initializeApp();

// Needs the Blaze plan. On Spark the same dispatch runs behind the free HTTP relay (api/push.js on Vercel).
export const sendNotificationPush = onDocumentCreated({
  document: 'users/{uid}/notifications/{notificationId}',
  region: 'asia-southeast1',
  retry: true,
  timeoutSeconds: 60,
  memory: '256MiB',
  maxInstances: 3
}, async (event) => {
  // Emulators can otherwise call production FCM using the developer's credentials.
  if (process.env.FUNCTIONS_EMULATOR === 'true' || process.env.FIRESTORE_EMULATOR_HOST ||
      (process.env.GCLOUD_PROJECT ?? '').startsWith('demo-')) {
    info('Push skipped in emulator');
    return;
  }
  if (!event.data) return;
  const { uid, notificationId } = event.params;
  await dispatchNotification({
    db: getFirestore(), uid, notificationId,
    notification: event.data.data(), createTime: event.data.createTime,
    send: (message) => getMessaging().sendEachForMulticast(message)
  });
});
