import assert from 'node:assert/strict';
import { test } from 'node:test';
import { createRateLimiter, RATE_MAX_ITEMS, RATE_MAX_REQUESTS, RATE_WINDOW_MS } from '../src/rate-limit.js';

function limiterAt(start = 0, options = {}) {
  const clock = { now: start };
  const limiter = createRateLimiter({ now: () => clock.now, ...options });
  return { limiter, clock };
}

test('defaults allow 30 requests and 200 items per uid in a 60-second window', () => {
  assert.equal(RATE_WINDOW_MS, 60_000);
  assert.equal(RATE_MAX_REQUESTS, 30);
  assert.equal(RATE_MAX_ITEMS, 200);
  const { limiter } = limiterAt();
  for (let index = 0; index < 30; index++) assert.equal(limiter.take('alice', 1), true);
  assert.equal(limiter.take('alice', 1), false);
  assert.equal(limiter.take('bob', 1), true, 'other accounts keep their own budget');
});

test('the item budget is shared across requests and a rejected request records nothing', () => {
  const { limiter, clock } = limiterAt();
  for (let index = 0; index < 4; index++) assert.equal(limiter.take('alice', 50), true);
  assert.equal(limiter.take('alice', 1), false);
  clock.now = 59_999;
  assert.equal(limiter.take('alice', 1), false);
  clock.now = 60_000; // all four requests at t=0 have left the window; the rejections never counted
  assert.equal(limiter.take('alice', 50), true);
});

test('the window slides: only requests older than 60 seconds are released', () => {
  const { limiter, clock } = limiterAt();
  for (let index = 0; index < 15; index++) assert.equal(limiter.take('alice', 1), true);
  clock.now = 30_000;
  for (let index = 0; index < 15; index++) assert.equal(limiter.take('alice', 1), true);
  assert.equal(limiter.take('alice', 1), false);
  clock.now = 60_000; // the 15 requests from t=0 expire, the 15 from t=30s still count
  for (let index = 0; index < 15; index++) assert.equal(limiter.take('alice', 1), true);
  assert.equal(limiter.take('alice', 1), false);
  clock.now = 90_000;
  assert.equal(limiter.take('alice', 1), true);
});

test('a single request larger than the item budget is refused without tracking the uid', () => {
  const { limiter } = limiterAt(0, { maxItems: 10 });
  assert.equal(limiter.take('alice', 11), false);
  assert.equal(limiter.size, 0);
});

test('expired uids are swept so the map does not grow without bound', () => {
  const { limiter, clock } = limiterAt();
  for (let index = 0; index < 1_000; index++) limiter.take(`user-${index}`, 1);
  assert.equal(limiter.size, 1_000);
  clock.now = 30_000;
  limiter.take('late', 1);
  assert.equal(limiter.size, 1_001, 'nothing has expired yet');
  clock.now = 60_000;
  limiter.take('fresh', 1);
  assert.equal(limiter.size, 2, 'only uids with a request inside the window remain');
  clock.now = 200_000;
  limiter.take('fresh', 1);
  assert.equal(limiter.size, 1);
});
