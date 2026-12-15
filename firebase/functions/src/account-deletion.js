/** Emojis Security Rules accept in posts.reactions (reactionUpdate in firestore.rules). */
export const REACTION_EMOJIS = Object.freeze(['😍', '😂', '🔥', '😮', '😢', '❤️']);
/** Documents read and written per page (one batch stays well under Firestore's 500 writes). */
export const PAGE_SIZE = 200;
/** Posts deleted in parallel per page; each one lists and deletes its own subcollections. */
export const POST_PAGE_SIZE = 20;
/** Report ballots stay under a deleted post by policy (same as the app's deletePostTree). */
export const KEPT_POST_COLLECTIONS = Object.freeze(['reports']);

/** Cloudinary folders that only ever hold this user's uploads (see CloudinaryUploader and api/sign-upload). */
export const userImagePrefixes = (uid) => [`lokap/posts/${uid}/`, `lokap/avatars/${uid}/`];

/**
 * Whether a post's imagePublicId may be deleted together with its author's account.
 *
 * Security Rules only require imagePublicId to end with the post's own id, so a post could name an image
 * in someone else's folder (for example another user's "avatar_<millis>" by choosing that as its post id).
 * Only ids under the user's own folders, or under an older flat "lokap/…" layout that names no user folder
 * and no avatar, are deleted. Post ids are unique, so such a name can only match this author's image or one
 * whose post no longer exists.
 */
export function ownedPublicId(uid, publicId) {
  if (typeof publicId !== 'string' || !publicId.startsWith('lokap/')) return false;
  if (userImagePrefixes(uid).some((prefix) => publicId.startsWith(prefix))) return true;
  const segments = publicId.split('/');
  return !segments.includes('posts') && !segments.includes('avatars') && !segments.at(-1).startsWith('avatar_');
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
 * Order: Cloudinary (needs the posts' imagePublicId) → own posts → comments, reposts, sent messages,
 * caused notifications and reactions elsewhere → friendships (accepted: the friend's friendCount − 1 in the
 * same transaction) → blocks, feedExclusions, friendChanges → users/{uid} subcollections → one transaction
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

  async function deleteCloudinaryImages(uid, counts) {
    if (!cloudinary) return 'skipped_not_configured';
    try {
      const ids = await collectImageIds(uid);
      const owned = ids.filter((id) => ownedPublicId(uid, id));
      counts.imagesSkipped = ids.length - owned.length;
      counts.images += await cloudinary.deleteByPublicIds(owned);
      for (const prefix of userImagePrefixes(uid)) counts.images += await cloudinary.deleteByPrefix(prefix);
      // Voice kèm ảnh: cùng folder bài, loại "video" của Cloudinary.
      counts.audio = await cloudinary.deleteByPrefix(`lokap/posts/${uid}/`, 'video');
      return 'deleted';
    } catch (error) {
      warn('Cloudinary cleanup failed, Firestore deletion continues:', reason(error));
      return 'failed';
    }
  }

  // Subcollections first and the post last, so an interrupted run still finds the post by authorId.
  async function deletePostTree(ref) {
    for (const collection of await ref.listCollections()) {
      if (!KEPT_POST_COLLECTIONS.includes(collection.id)) await db.recursiveDelete(collection);
    }
    await ref.delete();
  }

  async function deletePosts(uid) {
    const page = db.collection('posts').where('authorId', '==', uid).select().limit(POST_PAGE_SIZE);
    let count = 0;
    for (;;) {
      const { docs } = await page.get();
      await Promise.all(docs.map((doc) => deletePostTree(doc.ref)));
      count += docs.length;
      if (docs.length < POST_PAGE_SIZE) return count;
    }
  }

  async function deleteSentMessages(uid) {
    const conversations = await db.collection('conversations').where('members', 'array-contains', uid).select().get();
    let count = 0;
    for (const conversation of conversations.docs) {
      const messages = conversation.ref.collection('messages');
      count += await deleteMatching(messages.where('senderId', '==', uid));
      // A reply belongs to the other person. Preserve its text and remove the reference
      // including imageUrl/caption snapshots stored by old clients, even for a post already gone.
      const replies = messages.where('replyTo.authorId', '==', uid).select().limit(PAGE_SIZE);
      for (;;) {
        const { docs } = await replies.get();
        if (!docs.length) break;
        const batch = db.batch();
        for (const doc of docs) batch.update(doc.ref, 'replyTo', FieldValue.delete());
        await batch.commit();
        if (docs.length < PAGE_SIZE) break;
      }
    }
    return count;
  }

  async function removeReactions(uid) {
    const field = new FieldPath('reactions', uid);
    const page = db.collection('posts').where(field, 'in', [...REACTION_EMOJIS]).select().limit(PAGE_SIZE);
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

  // Re-read inside the transaction: the friend may unfriend or accept concurrently.
  async function deleteFriendships(uid) {
    const links = await db.collection('friendships').where('users', 'array-contains', uid).select().get();
    let count = 0;
    for (const link of links.docs) {
      const deleted = await db.runTransaction(async (tx) => {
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
      });
      if (deleted) count++;
    }
    return count;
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
      reactions: 0, friendships: 0, blocks: 0, feedExclusions: 0
    };
    const cloudinaryState = await deleteCloudinaryImages(uid, counts);
    let step = 'posts';
    try {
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
      step = 'blocks';
      counts.blocks = await deleteMatching(db.collection('blocks').where('blockerId', '==', uid))
        + await deleteMatching(db.collection('blocks').where('blockedId', '==', uid));
      step = 'feedExclusions';
      counts.feedExclusions = await deleteMatching(db.collection('feedExclusions').where('users', 'array-contains', uid));
      step = 'friendChanges';
      await db.collection('friendChanges').doc(uid).delete();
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
