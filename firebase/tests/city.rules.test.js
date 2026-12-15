// Test rules khu THÀNH PHỐ (tư liệu địa danh, người duyệt). Claude giữ file này.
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

describe('Khu THÀNH PHỐ: mặc định từ chối', () => {
  test('chưa có rules cho tư liệu địa danh thì không ai ghi được', async () => {
    await assertFails(setDoc(doc(as('alice'), 'landmarks/l1/history/h1'), { authorId: 'alice' }));
  });
});
