import { randomUUID } from 'node:crypto';
import { FieldValue, Timestamp } from 'firebase-admin/firestore';

const LEASE_MS = 90_000;
const RETENTION_MS = 7 * 24 * 60 * 60 * 1000;

/** Admin-only ledger; no registration tokens or message contents are stored here. */
export function createDeliveryStore(db, ref) {
  const owner = randomUUID();
  return {
    async claim() {
      return db.runTransaction(async (tx) => {
        const snapshot = await tx.get(ref);
        const state = snapshot.data() ?? {};
        if (state.status === 'complete') return null;
        if ((state.leaseUntil?.toMillis() ?? 0) > Date.now()) throw new Error('Push delivery is already leased');
        tx.set(ref, {
          status: 'sending', owner,
          leaseUntil: Timestamp.fromMillis(Date.now() + LEASE_MS),
          expireAt: Timestamp.fromMillis(Date.now() + RETENTION_MS),
          updatedAt: FieldValue.serverTimestamp()
        }, { merge: true });
        return state.completed ?? {};
      });
    },
    async checkpoint(completed) {
      await db.runTransaction(async (tx) => {
        const state = (await tx.get(ref)).data();
        if (state?.owner !== owner) throw new Error('Push lease changed');
        tx.set(ref, { completed, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
      });
    },
    async finish(complete) {
      await db.runTransaction(async (tx) => {
        const state = (await tx.get(ref)).data();
        if (state?.owner !== owner) return;
        tx.update(ref, {
          status: complete ? 'complete' : 'pending',
          leaseUntil: Timestamp.fromMillis(0), updatedAt: FieldValue.serverTimestamp()
        });
      });
    },
    async removeInvalid(device) {
      await db.runTransaction(async (tx) => {
        const snapshot = await tx.get(device.ref);
        if (snapshot.data()?.token === device.token) tx.delete(device.ref);
      });
    }
  };
}
