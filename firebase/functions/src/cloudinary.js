import { createHash } from 'node:crypto';

/** Cloudinary Admin API accepts at most 100 public ids per delete call. */
export const DELETE_BATCH = 100;
/** Keeps each delete URL well under common 8 KB request-line limits (100 long ids would be ~10 KB). */
export const MAX_QUERY_CHARS = 6_000;
/** A prefix delete removes up to 1000 assets per call; 50 pages is far beyond one Lokap account. */
export const MAX_PREFIX_PAGES = 50;

/**
 * Cloudinary settings from the Vercel environment, or null when CLOUDINARY_CLOUD_NAME,
 * CLOUDINARY_API_KEY or CLOUDINARY_API_SECRET is missing. The secret only ever lives in the
 * Vercel environment: never in the Android app, in git or in a response.
 */
export function cloudinaryFromEnv(env = process.env) {
  const value = (name) => (typeof env[name] === 'string' ? env[name].trim() : '');
  const cloudName = value('CLOUDINARY_CLOUD_NAME');
  const apiKey = value('CLOUDINARY_API_KEY');
  const apiSecret = value('CLOUDINARY_API_SECRET');
  if (!cloudName || !apiKey || !apiSecret) return null;
  return { cloudName, apiKey, apiSecret, uploadPreset: value('CLOUDINARY_UPLOAD_PRESET') || null };
}

/**
 * Cloudinary's documented request signature: every signed parameter sorted by name, joined as
 * "k=v&k=v", the API secret appended, then SHA-1 in hex. Values are used as they are (not URL-encoded).
 */
export function signParams(params, apiSecret) {
  const payload = Object.keys(params).sort().map((key) => `${key}=${params[key]}`).join('&');
  return createHash('sha1').update(payload + apiSecret).digest('hex');
}

/** Splits public ids into delete calls of at most DELETE_BATCH ids and MAX_QUERY_CHARS of query string. */
export function deleteBatches(publicIds) {
  const batches = [];
  let current = [];
  let chars = 0;
  for (const id of publicIds) {
    const size = new URLSearchParams({ 'public_ids[]': id }).toString().length + 1;
    if (current.length && (current.length >= DELETE_BATCH || chars + size > MAX_QUERY_CHARS)) {
      batches.push(current);
      current = [];
      chars = 0;
    }
    current.push(id);
    chars += size;
  }
  if (current.length) batches.push(current);
  return batches;
}

/**
 * Admin API client for deleting image/upload assets (basic auth key:secret). Only the HTTP status is
 * kept from a failed call: Cloudinary error bodies can echo public ids, which contain uids.
 */
export function createCloudinaryAdmin({ cloudName, apiKey, apiSecret }, { fetch = globalThis.fetch } = {}) {
  const endpoint = `https://api.cloudinary.com/v1_1/${encodeURIComponent(cloudName)}/resources/image/upload`;
  const authorization = `Basic ${Buffer.from(`${apiKey}:${apiSecret}`).toString('base64')}`;

  async function remove(params) {
    // invalidate=true also purges CDN copies, so a deleted account's photos stop loading soon after.
    params.set('invalidate', 'true');
    const response = await fetch(`${endpoint}?${params}`, { method: 'DELETE', headers: { authorization } });
    if (!response.ok) throw new Error(`Cloudinary delete answered HTTP ${response.status}`);
    return response.json();
  }

  const deletedIn = (result) => Object.values(result?.deleted ?? {}).filter((state) => state === 'deleted').length;

  return {
    /** Deletes the given public ids; returns how many Cloudinary reports as deleted (missing ones are fine). */
    async deleteByPublicIds(publicIds) {
      let deleted = 0;
      for (const batch of deleteBatches([...new Set(publicIds)])) {
        const params = new URLSearchParams();
        for (const id of batch) params.append('public_ids[]', id);
        deleted += deletedIn(await remove(params));
      }
      return deleted;
    },

    /** Deletes every image whose public id starts with `prefix`, following next_cursor while partial. */
    async deleteByPrefix(prefix) {
      let deleted = 0;
      let cursor = null;
      for (let page = 0; page < MAX_PREFIX_PAGES; page++) {
        const params = new URLSearchParams({ prefix });
        if (cursor) params.set('next_cursor', cursor);
        const result = await remove(params);
        deleted += deletedIn(result);
        cursor = result?.next_cursor ?? null;
        if (!result?.partial || !cursor) return deleted;
      }
      throw new Error('Cloudinary prefix delete did not finish');
    }
  };
}
