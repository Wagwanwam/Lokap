export const RATE_WINDOW_MS = 60_000;
export const RATE_MAX_REQUESTS = 30;
export const RATE_MAX_ITEMS = 200;

/**
 * Sliding-window limit per uid, kept in this instance's memory (Vercel Hobby has no free KV).
 * Vercel can run several instances at once and recycles idle ones, so this only slows down one
 * abusive account hitting one instance; Security Rules (who may write a notification) stay the main
 * barrier. Only accepted requests are recorded, so a rejected caller does not push its own window out.
 *
 * `now` is injectable for tests. Expired uids are swept once per window, so the map holds at most
 * the accounts seen during the last two windows.
 */
export function createRateLimiter({
  windowMs = RATE_WINDOW_MS, maxRequests = RATE_MAX_REQUESTS, maxItems = RATE_MAX_ITEMS, now = Date.now
} = {}) {
  const history = new Map(); // uid → [{ at, items }], oldest first
  let lastSweep = now();

  function sweep(cutoff) {
    for (const [uid, entries] of history) {
      if (entries.length === 0 || entries[entries.length - 1].at <= cutoff) history.delete(uid);
    }
  }

  return {
    /** Records the request and returns true, or returns false when it would exceed a limit. */
    take(uid, items) {
      const at = now();
      const cutoff = at - windowMs;
      if (at - lastSweep >= windowMs) {
        sweep(cutoff);
        lastSweep = at;
      }
      const entries = history.get(uid) ?? [];
      while (entries.length && entries[0].at <= cutoff) entries.shift();
      const used = entries.reduce((sum, entry) => sum + entry.items, 0);
      if (entries.length >= maxRequests || used + items > maxItems) {
        if (entries.length === 0) history.delete(uid);
        return false;
      }
      entries.push({ at, items });
      history.set(uid, entries);
      return true;
    },
    /** Number of uids currently tracked (for tests and memory checks). */
    get size() {
      return history.size;
    }
  };
}
