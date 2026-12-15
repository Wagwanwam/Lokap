import { AVATAR_PUBLIC_ID, POST_PUBLIC_ID } from './sign-upload.js';

/** Emojis Security Rules accept in posts.reactions (reactionUpdate in firestore.rules). */
export const REACTION_EMOJIS = Object.freeze(['😍', '😂', '🔥', '😮', '😢', '❤️']);
/** Documents read and written per page (one batch stays well under Firestore's 500 writes). */
export const PAGE_SIZE = 200;
/** Posts deleted in parallel per page; each one lists and deletes its own subcollections. */
export const POST_PAGE_SIZE = 20;
/** Bounded parallelism for independent per-conversation, per-trip, and per-friendship cleanups. */
const CLEANUP_CONCURRENCY = 8;

async function runPool(items, concurrency, worker) {
  if (!items.length) return [];
  const results = new Array(items.length);
  let next = 0;
  async function loop() {
    while (next < items.length) {
      const idx = next++;
      results[idx] = await worker(items[idx], idx);
    }
  }
  await Promise.all(Array.from({ length: Math.min(concurrency, items.length) }, loop));
  return results;
}
/** Report ballots stay under a deleted post by policy (same as the app's deletePostTree). */
export const KEPT_POST_COLLECTIONS = Object.freeze(['reports']);

/**
 * Cloudinary folders that only ever hold this user's uploads (see CloudinaryUploader and api/sign-upload):
 * posts, avatar, city history copies (Đợt 4a) and reshoot replies (Đợt 4c). Friends' reshoot replies stay in
 * their own folders, as when a request is withdrawn.
 */
export const userImagePrefixes = (uid) => [
  `lokap/posts/${uid}/`, `lokap/avatars/${uid}/`, `lokap/history/${uid}/`, `lokap/reshoot/${uid}/`
];

// Only signed user layouts and legacy flat post ids belong to account cleanup.
// A post's imagePublicId alone never establishes ownership of shared trip media.
export function ownedPublicId(uid, publicId) {
  if (typeof uid !== 'string' || !uid || typeof publicId !== 'string') return false;
  const parts = publicId.split('/');
  if (parts[0] !== 'lokap') return false;
  if (parts.length === 2) return POST_PUBLIC_ID.test(parts[1]) && !parts[1].startsWith('avatar_');
  if (parts.length !== 4 || parts[2] !== uid) return false;
  return (parts[1] === 'posts' && POST_PUBLIC_ID.test(parts[3]))
    || (parts[1] === 'avatars' && AVATAR_PUBLIC_ID.test(parts[3]));
}

/** Error codes only: SDK messages can contain document paths, and paths contain uids. */
const reason = (error) => error?.code ?? error?.message ?? String(error);

export class AccountDeletionError extends Error {
  constructor(step, cause) {
    super(`Account deletion stopped at ${step}`, { cause });
    this.name = 'AccountDeletionError';
    this.step = step;
    this.code = cause?.code;
  }
}

/**
 * Deletes one account's data with the Admin SDK (Security Rules do not apply). Every step only removes
 * what is still there, so running it again after a timeout or a failed step finishes the job.
 *
 * Order: verify no unclosed owned trips → Cloudinary (needs the posts' imagePublicId) → own posts → comments, reposts, sent messages,
 * caused notifications and reactions elsewhere → friendships (accepted: the friend's friendCount − 1 in the
 * same transaction) → TwinShot (open pairs ended, own shots, twinActive and twinClock) → blocks, feedExclusions,
 * friendChanges → trip data → city data (history copies with the
 * reports filed on them, reports the user filed, reshoot requests either way with their replies, cityQuota)
 * → users/{uid} subcollections → one transaction
 * deleting usernames + users/{uid} and writing the deletedAccounts tombstone → Firebase Auth user.
 *
 * Kept on purpose: landmarks the user created (other people's photos hang on them) and report ballots
 * (posts/*\/reports, landmarks/*\/reports), including those under the user's own deleted posts.
 *
 * `FieldPath` and `FieldValue` come from firebase-admin/firestore (injected so tests need no SDK).
 * `cloudinary` is createCloudinaryAdmin(...) or null when not configured. A Cloudinary failure is
 * reported and never stops the Firestore deletion. Any other failure throws AccountDeletionError.
 */
export function createAccountDeleter({ db, auth, cloudinary = null, FieldPath, FieldValue, warn = console.warn }) {
  /** Deletes everything a query matches, page by page; deleted documents drop out of the next page. */
  async function deleteMatching(query) {
    const page = query.select().limit(PAGE_SIZE);
    let count = 0;
    for (;;) {
      const { docs } = await page.get();
      if (docs.length) {
        const batch = db.batch();
        for (const doc of docs) batch.delete(doc.ref);
        await batch.commit();
      }
      count += docs.length;
      if (docs.length < PAGE_SIZE) return count;
    }
  }

  // Filtering state locally also blocks documents with no state and needs only the ownerId index.
  async function ownsUnclosedTrips(uid) {
    const query = db.collection('trips').where('ownerId', '==', uid).select('state').limit(PAGE_SIZE);
    let last = null;
    for (;;) {
      const { docs } = await (last ? query.startAfter(last) : query).get();
      if (docs.some((trip) => trip.get('state') !== 'CLOSED')) return true;
      if (docs.length < PAGE_SIZE) return false;
      last = docs.at(-1);
    }
  }

  async function collectImageIds(uid) {
    const query = db.collection('posts').where('authorId', '==', uid).select('imagePublicId').limit(PAGE_SIZE);
    const ids = [];
    let last = null;
    for (;;) {
      const { docs } = await (last ? query.startAfter(last) : query).get();
      for (const doc of docs) {
        const id = doc.get('imagePublicId');
        if (typeof id === 'string' && id) ids.push(id);
      }
      if (docs.length < PAGE_SIZE) return ids;
      last = docs.at(-1);
    }
  }

  /** Every trip the user created, joined or asked to join; left trips stay in this index. */
  const tripIndex = (uid) => db.collection('tripUsers').doc(uid).collection('trips');

  // Reservations are written by the relay only, so their uid proves who uploaded. The folder is shared:
  // never delete trip images by prefix.
  async function collectTripImageIds(uid) {
    const trips = (await tripIndex(uid).select().get()).docs;
    const perTrip = await runPool(trips, CLEANUP_CONCURRENCY, async (trip) => {
      const uploads = await db.collection('trips').doc(trip.id).collection('uploads')
        .where('uid', '==', uid).select().get();
      return uploads.docs.map((upload) => `lokap/trips/${trip.id}/${upload.id}`);
    });
    return perTrip.flat();
  }

  async function deleteCloudinaryImages(uid, counts) {
    if (!cloudinary) return 'skipped_not_configured';
    try {
      const [ids, tripIds] = await Promise.all([collectImageIds(uid), collectTripImageIds(uid)]);
      const owned = ids.filter((id) => ownedPublicId(uid, id));
      counts.imagesSkipped = ids.length - owned.length;
      const [byIds, prefixCounts, audioCount, twinShotCount] = await Promise.all([
        cloudinary.deleteByPublicIds([...owned, ...tripIds]),
        Promise.all(userImagePrefixes(uid).map((prefix) => cloudinary.deleteByPrefix(prefix))),
        // Voice kèm ảnh: cùng folder bài, loại "video" của Cloudinary.
        cloudinary.deleteByPrefix(`lokap/posts/${uid}/`, 'video'),
        // TwinShot (Đợt 5): this folder only ever holds the user's own shots (sign-upload kind "twinshot").
        cloudinary.deleteByPrefix(`lokap/twinshot/${uid}/`)
      ]);
      counts.images += byIds + prefixCounts.reduce((sum, n) => sum + n, 0) + twinShotCount;
      counts.audio = audioCount;
      return 'deleted';
    } catch (error) {
      warn('Cloudinary cleanup failed, Firestore deletion continues:', reason(error));
      return 'failed';
    }
  }

  // Subcollections first and the document last, so an interrupted run still finds it by its owner field.
  async function deleteTree(ref, kept = []) {
    for (const collection of await ref.listCollections()) {
      if (!kept.includes(collection.id)) await db.recursiveDelete(collection);
    }
    await ref.delete();
  }

  async function deletePosts(uid) {
    const page = db.collection('posts').where('authorId', '==', uid).select().limit(POST_PAGE_SIZE);
    let count = 0;
    for (;;) {
      const { docs } = await page.get();
      await Promise.all(docs.map((doc) => deleteTree(doc.ref, KEPT_POST_COLLECTIONS)));
      count += docs.length;
      if (docs.length < POST_PAGE_SIZE) return count;
    }
  }

  async function deleteFieldMatching(query, field) {
    const page = query.select().limit(PAGE_SIZE);
    let count = 0;
    for (;;) {
      const { docs } = await page.get();
      if (docs.length) {
        const batch = db.batch();
        for (const doc of docs) batch.update(doc.ref, field, FieldValue.delete());
        await batch.commit();
      }
      count += docs.length;
      if (docs.length < PAGE_SIZE) return count;
    }
  }

  async function deleteSentMessages(uid) {
    const conversations = await db.collection('conversations').where('members', 'array-contains', uid).select().get();
    const counts = await runPool(conversations.docs, CLEANUP_CONCURRENCY, async (conversation) => {
      const messages = conversation.ref.collection('messages');
      const deletedCount = await deleteMatching(messages.where('senderId', '==', uid));
      // Run after deleteMatching so self-replies are already deleted and never hit NOT_FOUND on update.
      await deleteFieldMatching(messages.where('replyTo.authorId', '==', uid), 'replyTo');
      return deletedCount;
    });
    return counts.reduce((sum, n) => sum + n, 0);
  }

  async function removeReactions(uid) {
    const field = new FieldPath('reactions', uid);
    return deleteFieldMatching(db.collection('posts').where(field, 'in', [...REACTION_EMOJIS]), field);
  }

  // Re-read inside the transaction: the friend may unfriend or accept concurrently.
  async function deleteFriendships(uid) {
    const links = await db.collection('friendships').where('users', 'array-contains', uid).select().get();
    const results = await runPool(links.docs, CLEANUP_CONCURRENCY, (link) =>
      db.runTransaction(async (tx) => {
        const pair = await tx.get(link.ref);
        if (!pair.exists) return false;
        const users = pair.get('users');
        const other = Array.isArray(users) ? users.find((id) => typeof id === 'string' && id && id !== uid) : null;
        if (pair.get('status') === 'accepted' && other) {
          const profileRef = db.collection('users').doc(other);
          const profile = await tx.get(profileRef);
          const friendCount = profile.exists ? profile.get('friendCount') : null;
          if (Number.isInteger(friendCount) && friendCount > 0) tx.update(profileRef, { friendCount: friendCount - 1 });
        }
        tx.delete(pair.ref);
        return true;
      })
    );
    return results.filter(Boolean).length;
  }

  /**
   * TwinShot (Đợt 5), run after the friendships are gone and before blocks. A shot lives at
   * twinPairs/{p}/sessions/{s}/shots/{uid} with no owner field, so shots are found through the user's pairs
   * (members array-contains: automatic index). Every session gets a blind delete of shots/{uid} (also catching a
   * shot written after the read); only the ones that existed are counted. A pair still invited or active is ended
   * like an unfriend, and the partner's twinActive lock goes only while it still points at this pair and
   * generation (the rules' condition). Journal entries stay (references only, closed with the pair). Pairs stay
   * findable by members, so a retry redoes only what is left. Cloudinary lokap/twinshot/<uid>/ goes in
   * deleteCloudinaryImages.
   */
  async function deleteTwinShotData(uid) {
    const result = { twinPairs: 0, twinShots: 0 };
    const pairs = await db.collection('twinPairs').where('members', 'array-contains', uid).select().get();
    for (const pair of pairs.docs) {
      const sessions = pair.ref.collection('sessions').select().limit(PAGE_SIZE);
      let last = null;
      for (;;) {
        const { docs } = await (last ? sessions.startAfter(last) : sessions).get();
        if (docs.length) {
          const shots = docs.map((session) => session.ref.collection('shots').doc(uid));
          const found = typeof db.getAll === 'function'
            ? await db.getAll(...shots)
            : await Promise.all(shots.map((shot) => shot.get()));
          const batch = db.batch();
          for (const shot of shots) batch.delete(shot);
          await batch.commit();
          result.twinShots += found.filter((shot) => shot.exists).length;
        }
        if (docs.length < PAGE_SIZE) break;
        last = docs.at(-1);
      }
      const ended = await db.runTransaction(async (tx) => {
        const current = await tx.get(pair.ref); // re-read: select() returned no fields
        if (!current.exists || !['invited', 'active'].includes(current.get('status'))) return false;
        const generation = current.get('generation');
        const members = Array.isArray(current.get('members')) ? current.get('members') : [];
        const other = members.find((id) => typeof id === 'string' && id && id !== uid);
        if (other) {
          const lockRef = db.collection('twinActive').doc(other);
          const lock = await tx.get(lockRef); // every read before the first write
          if (lock.exists && lock.get('pairId') === pair.id && lock.get('generation') === generation) {
            tx.delete(lockRef);
          }
        }
        tx.update(pair.ref, {
          status: 'ended', endedAt: FieldValue.serverTimestamp(), endedBy: uid, endReason: 'unfriended'
        });
        return true;
      });
      if (ended) result.twinPairs++;
    }
    const batch = db.batch();
    batch.delete(db.collection('twinActive').doc(uid));
    batch.delete(db.collection('twinClock').doc(uid)); // clock probes, keyed by uid
    await batch.commit();
    return result;
  }

  // The trip itself, its stages and everything other members added stay.
  async function leaveTrip(uid, trip) {
    const tenures = (await trip.collection('tenures').select('uid').get()).docs;
    const mine = tenures.filter((tenure) => tenure.get('uid') === uid);
    for (const { ref } of tenures.filter((tenure) => !mine.includes(tenure))) {
      for (const { id } of mine) await deleteMatching(ref.collection('grants').where('authorJoin', '==', id));
      await deleteMatching(ref.collection('historyRequests').where('recipient', '==', uid));
    }
    const covers = await trip.collection('covers').where('authorId', '==', uid).select().get();
    for (const cover of covers.docs) await deleteTree(cover.ref); // with the print consent
    for (const { id } of mine) {
      await trip.collection('ballots').doc(id).delete();
      await trip.collection('words').doc(id).delete();
    }
    // Books stay: they hold photo ids and the editors' own text, never the author's words or image URLs.
    await deleteMatching(trip.collection('printRequests').where('ownerId', '==', uid));
    for (const { ref } of mine) await deleteTree(ref); // last: ballots and grants are found by these ids
    await deleteMatching(trip.collection('uploads').where('uid', '==', uid));
    await deleteMatching(trip.collection('transfers').where('toUid', '==', uid));
    const batch = db.batch();
    for (const name of ['transfers', 'joinRequests', 'members']) batch.delete(trip.collection(name).doc(uid));
    await batch.commit();
  }

  // The index goes last, one entry per finished trip, so a retry knows which trips are left.
  async function deleteTripData(uid) {
    await deleteMatching(db.collection('tripInvites').where('ownerId', '==', uid));
    await deleteMatching(db.collection('tripInvites').where('targetUid', '==', uid));
    for (const collection of await db.collection('tripUsers').doc(uid).listCollections()) {
      if (collection.id !== 'trips') await db.recursiveDelete(collection);
    }
    const { docs } = await tripIndex(uid).select().get();
    for (const entry of docs) {
      await leaveTrip(uid, db.collection('trips').doc(entry.id));
      await entry.ref.delete();
    }
    return docs.length;
  }

  /**
   * Đợt 4 (Thành phố). History copies go with the reports others filed on them (reviewers would otherwise see
   * reports for a copy that no longer exists). Reports the user filed are found by reporterId; ones written before
   * that field existed are found by their id (= reporter uid) with one pass over the group.
   * Reshoot requests the user sent or received are unreadable once the friendship is gone, so the whole request
   * goes, with both replies. Landmarks and place profiles stay (other people's photos and history hang on them).
   */
  async function deleteCityData(uid) {
    const counts = { history: 0, historyReports: 0, reshoots: 0 };
    const history = db.collectionGroup('history').where('authorId', '==', uid).select().limit(POST_PAGE_SIZE);
    for (;;) {
      const { docs } = await history.get();
      await Promise.all(docs.map((doc) => deleteTree(doc.ref)));
      counts.history += docs.length;
      if (docs.length < POST_PAGE_SIZE) break;
    }
    counts.historyReports = await deleteMatching(db.collectionGroup('historyReports').where('reporterId', '==', uid));
    const legacy = db.collectionGroup('historyReports').select('reporterId').limit(PAGE_SIZE);
    let last = null;
    for (;;) {
      const { docs } = await (last ? legacy.startAfter(last) : legacy).get();
      const mine = docs.filter((doc) => doc.id === uid);
      if (mine.length) {
        const batch = db.batch();
        for (const doc of mine) batch.delete(doc.ref);
        await batch.commit();
        counts.historyReports += mine.length;
      }
      if (docs.length < PAGE_SIZE) break;
      last = docs.at(-1);
    }
    for (const field of ['fromId', 'toId']) {
      const requests = db.collection('reshootRequests').where(field, '==', uid).select().limit(POST_PAGE_SIZE);
      for (;;) {
        const { docs } = await requests.get();
        await Promise.all(docs.map((doc) => deleteTree(doc.ref)));
        counts.reshoots += docs.length;
        if (docs.length < POST_PAGE_SIZE) break;
      }
    }
    await db.collection('cityQuota').doc(uid).delete();
    return counts;
  }

  async function deleteProfile(uid) {
    const userRef = db.collection('users').doc(uid);
    // private, devices, notifications, chatPreferences… (whatever exists, nested included)
    for (const collection of await userRef.listCollections()) await db.recursiveDelete(collection);
    // Same shape as the app: the username lock, the profile and the tombstone change together.
    await db.runTransaction(async (tx) => {
      const names = await tx.get(db.collection('usernames').where('uid', '==', uid));
      for (const name of names.docs) tx.delete(name.ref);
      tx.delete(userRef);
      tx.set(db.collection('deletedAccounts').doc(uid), { deletedAt: FieldValue.serverTimestamp() });
    });
  }

  return async function deleteAccount(uid) {
    if (typeof uid !== 'string' || !uid) throw new TypeError('uid is required');
    const counts = {
      images: 0, imagesSkipped: 0, audio: 0, posts: 0, comments: 0, reposts: 0, messages: 0, notifications: 0,
      reactions: 0, friendships: 0, blocks: 0, feedExclusions: 0, trips: 0, history: 0, historyReports: 0, reshoots: 0
    };
    let step = 'trips';
    let cloudinaryState;
    try {
      if (await ownsUnclosedTrips(uid)) {
        throw Object.assign(new Error('Transfer or close owned trips first'), { code: 'owns_trips' });
      }
      step = 'cloudinary';
      cloudinaryState = await deleteCloudinaryImages(uid, counts);
      step = 'posts';
      counts.posts = await deletePosts(uid);
      step = 'comments';
      counts.comments = await deleteMatching(db.collectionGroup('comments').where('authorId', '==', uid));
      step = 'reposts';
      // Matches the existing collection-group index reposts (uid ASC, createdAt DESC).
      counts.reposts = await deleteMatching(
        db.collectionGroup('reposts').where('uid', '==', uid).orderBy('createdAt', 'desc'));
      step = 'messages';
      counts.messages = await deleteSentMessages(uid);
      step = 'notifications';
      counts.notifications = await deleteMatching(db.collectionGroup('notifications').where('actorId', '==', uid));
      step = 'reactions';
      counts.reactions = await removeReactions(uid);
      step = 'friendships';
      counts.friendships = await deleteFriendships(uid);
      step = 'twinShot';
      Object.assign(counts, await deleteTwinShotData(uid));
      step = 'blocks';
      counts.blocks = await deleteMatching(db.collection('blocks').where('blockerId', '==', uid))
        + await deleteMatching(db.collection('blocks').where('blockedId', '==', uid));
      step = 'feedExclusions';
      counts.feedExclusions = await deleteMatching(db.collection('feedExclusions').where('users', 'array-contains', uid));
      step = 'friendChanges';
      await db.collection('friendChanges').doc(uid).delete();
      step = 'tripData';
      counts.trips = await deleteTripData(uid);
      step = 'city';
      Object.assign(counts, await deleteCityData(uid));
      step = 'profile';
      await deleteProfile(uid);
      step = 'auth';
      try {
        await auth.deleteUser(uid);
      } catch (error) {
        if (error?.code !== 'auth/user-not-found') throw error; // an earlier run already got this far
      }
    } catch (error) {
      throw new AccountDeletionError(step, error);
    }
    return { cloudinary: cloudinaryState, ...counts };
  };
}
