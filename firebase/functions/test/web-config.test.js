import assert from 'node:assert/strict';
import { test } from 'node:test';
import { webConfigFromEnv, webConfigResponse } from '../src/web-config.js';

// A stand-in service account: only project_id is read; no key material is needed for this test.
const SERVICE_ACCOUNT = JSON.stringify({ type: 'service_account', project_id: 'demo-lokap' });
const env = { FIREBASE_WEB_API_KEY: 'web-api-key', FIREBASE_SERVICE_ACCOUNT: SERVICE_ACCOUNT };

test('returns exactly apiKey, authDomain and projectId', () => {
  const result = webConfigResponse({ method: 'GET', env });
  assert.equal(result.status, 200);
  assert.deepEqual(result.body, { apiKey: 'web-api-key', authDomain: 'demo-lokap.firebaseapp.com', projectId: 'demo-lokap' });
  assert.equal(result.cacheControl, 'public, max-age=300');
});

test('FIREBASE_AUTH_DOMAIN overrides the default domain', () => {
  assert.equal(webConfigFromEnv({ ...env, FIREBASE_AUTH_DOMAIN: 'auth.lokap.example' }).authDomain, 'auth.lokap.example');
  assert.equal(webConfigFromEnv({ ...env, FIREBASE_AUTH_DOMAIN: ' ' }).authDomain, 'demo-lokap.firebaseapp.com');
});

test('a missing API key or project id answers 503', () => {
  const notConfigured = { status: 503, body: { error: 'not_configured' } };
  assert.deepEqual(webConfigResponse({ method: 'GET', env: { ...env, FIREBASE_WEB_API_KEY: '' } }), notConfigured);
  assert.deepEqual(webConfigResponse({ method: 'GET', env: { FIREBASE_WEB_API_KEY: 'k' } }), notConfigured);
  assert.deepEqual(webConfigResponse({ method: 'GET', env: { ...env, FIREBASE_SERVICE_ACCOUNT: '{not json' } }), notConfigured);
});

test('only GET and HEAD are allowed', () => {
  assert.equal(webConfigResponse({ method: 'POST', env }).status, 405);
  assert.equal(webConfigResponse({ method: 'HEAD', env }).status, 200);
});
