// Khám phá tải thêm bài cũ hơn (mục 13): truy vấn `publicVisibleAt < mốc bài cũ nhất đang có`.
// Chạy: cd firebase && npm test   (chạy mọi file tests/*.test.js, lần lượt từng file)
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, test } from 'node:test';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { Timestamp, collection, doc, getDocs, limit, orderBy, query, setDoc, where } from 'firebase/firestore';

const HOUR = 60 * 60 * 1000;
const at = (ms) => Timestamp.fromMillis(ms);

let env;
/** Mốc hiện công khai của bài mới nhất đang có trong feed (app lấy MIN(publicVisibleAt) trong Room). */
let newestShownAt;
const as = (uid) => env.authenticatedContext(uid, { email_verified: true }).firestore();

const publicPost = (id, visibleAt) => ({
  authorId: 'alice',
  author: { username: 'alice', displayName: 'ALICE', avatarUrl: null },
  imageUrl: `https://res.cloudinary.com/demo/image/upload/lokap/posts/alice/${id}.jpg`,
  imagePublicId: `lokap/posts/alice/${id}`,
  caption: null,
  audience: 'public',
  viewerIds: ['alice', 'bob'],
  recipientId: null,
  locationLevel: 'province',
  provinceCode: 'da-nang',
  provinceName: 'Đà Nẵng',
  wardCode: null, wardName: null, placeId: null, placeName: null, landmarkId: null,
  displayLat: 16.0544, displayLng: 108.2022,
  delayDays: 0,
  publicVisibleAt: visibleAt,
  takenAt: at(Date.now() - 72 * HOUR),
  createdAt: at(Date.now() - 72 * HOUR),
  status: 'active',
  reactions: {},
  reportCount: 0
});

/**
 * Đúng truy vấn của FirestorePostRepository.loadOlderPublicPosts: từ 14/12 rules không nhận truy vấn bài
 * public bỏ điều kiện tác giả, nên app hỏi theo từng nhóm tác giả (relay public-authors gợi ý) như trang đầu.
 */
const older = (db, beforeMs) => getDocs(query(
  collection(db, 'posts'),
  where('authorId', 'in', ['alice']),
  where('audience', '==', 'public'),
  where('status', '==', 'active'),
  where('publicVisibleAt', '<', at(beforeMs)),
  orderBy('publicVisibleAt', 'desc'),
  limit(50)
));

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-lokap',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') }
  });
});

after(async () => env?.cleanup());

beforeEach(async () => {
  await env.clearFirestore();
  newestShownAt = Date.now() - 1 * HOUR;
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'posts/new'), publicPost('new', at(newestShownAt)));
    await setDoc(doc(db, 'posts/old'), publicPost('old', at(Date.now() - 30 * HOUR)));
    await setDoc(doc(db, 'posts/scheduled'), publicPost('scheduled', at(Date.now() + 48 * HOUR)));
  });
});

describe('Khám phá: tải trang cũ hơn', () => {
  test('người lạ lấy được bài cũ hơn mốc bài cũ nhất đang có', async () => {
    // Feed đang có bài 'new': trang sau chỉ có bài cũ hơn nó, không lặp lại 'new'
    const page = await assertSucceeds(older(as('carol'), newestShownAt));
    assert.deepEqual(page.docs.map((d) => d.id), ['old']);
  });

  test('mốc ở tương lai bị từ chối: không lộ bài đang hẹn giờ', async () => {
    await assertFails(older(as('carol'), Date.now() + 72 * HOUR));
  });
});
