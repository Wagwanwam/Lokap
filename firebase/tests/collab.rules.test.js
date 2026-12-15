// Test rules khu COLLAB (Chuyến đi, Studio, TwinShot). ChatGPT (Codex) giữ file này sau Bước 0.
// Chạy: cd firebase && npm test   (chạy mọi file tests/*.test.js, lần lượt từng file)
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, test } from 'node:test';
import { assertFails, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { doc, setDoc } from 'firebase/firestore';

let env;
const as = (uid) => env.authenticatedContext(uid, { email_verified: true }).firestore();

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-lokap',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') }
  });
});

after(async () => env?.cleanup());

beforeEach(async () => {
  await env.clearFirestore();
});

describe('Khu COLLAB: mặc định từ chối', () => {
  test('chưa có rules cho trips thì không ai ghi được', async () => {
    await assertFails(setDoc(doc(as('alice'), 'trips/t1'), { ownerId: 'alice' }));
  });
});
