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
 * Admin API client for deleting image/upload and video/upload (voice) assets (basic auth key:secret). Only the HTTP status is
 * kept from a failed call: Cloudinary error bodies can echo public ids, which contain uids.
 */
export function createCloudinaryAdmin({ cloudName, apiKey, apiSecret }, { fetch = globalThis.fetch } = {}) {
  const base = `https://api.cloudinary.com/v1_1/${encodeURIComponent(cloudName)}/resources`;
  // Ảnh ở "image"; voice kèm ảnh ở "video" (Cloudinary xếp audio vào loại video).
  const endpointFor = (resourceType) => {
    if (resourceType !== 'image' && resourceType !== 'video') throw new Error('Unsupported Cloudinary resource type');
    return `${base}/${resourceType}/upload`;
  };
  const authorization = `Basic ${Buffer.from(`${apiKey}:${apiSecret}`).toString('base64')}`;

  async function remove(params, resourceType) {
    const endpoint = endpointFor(resourceType);
    // invalidate=true also purges CDN copies, so a deleted account's photos stop loading soon after.
    params.set('invalidate', 'true');
    const response = await fetch(`${endpoint}?${params}`, { method: 'DELETE', headers: { authorization } });
    if (!response.ok) throw new Error(`Cloudinary delete answered HTTP ${response.status}`);
    let result;
    try {
      result = await response.json();
    } catch {
      throw new Error('Invalid Cloudinary delete response');
    }
    // A 2xx response alone does not confirm deletion. Keep asset identifiers out of errors.
    const states = result?.deleted;
    if (result?.error || !states || typeof states !== 'object' || Array.isArray(states) ||
        Object.values(states).some((state) => state !== 'deleted' && state !== 'not_found') ||
        (result.partial !== undefined && typeof result.partial !== 'boolean')) {
      throw new Error('Invalid Cloudinary delete response');
    }
    return result;
  }

  const deletedIn = (result) => Object.values(result.deleted).filter((state) => state === 'deleted').length;

  return {
    /** Deletes the given public ids; returns how many Cloudinary reports as deleted (missing ones are fine). */
    async deleteByPublicIds(publicIds, resourceType = 'image') {
      endpointFor(resourceType);
      let deleted = 0;
      for (const batch of deleteBatches([...new Set(publicIds)])) {
        const params = new URLSearchParams();
        for (const id of batch) params.append('public_ids[]', id);
        const result = await remove(params, resourceType);
        if (result.partial || result.next_cursor || batch.some((id) => !Object.hasOwn(result.deleted, id))) {
          throw new Error('Incomplete Cloudinary delete response');
        }
        deleted += deletedIn(result);
      }
      return deleted;
    },

    /** Deletes every asset of `resourceType` whose public id starts with `prefix`, following next_cursor while partial. */
    async deleteByPrefix(prefix, resourceType = 'image') {
      endpointFor(resourceType);
      let deleted = 0;
      let cursor = null;
      for (let page = 0; page < MAX_PREFIX_PAGES; page++) {
        const params = new URLSearchParams({ prefix });
        if (cursor) params.set('next_cursor', cursor);
        const result = await remove(params, resourceType);
        deleted += deletedIn(result);
        cursor = result.next_cursor;
        if (!result.partial && !cursor) return deleted;
        if (!result.partial || typeof cursor !== 'string' || !cursor.trim()) {
          throw new Error('Incomplete Cloudinary prefix delete response');
        }
      }
      throw new Error('Cloudinary prefix delete did not finish');
    }
  };
}
