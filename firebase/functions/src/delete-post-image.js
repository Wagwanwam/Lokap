import { jsonError, verifiedCaller } from './http.js';
import { createRateLimiter } from './rate-limit.js';
import { POST_PUBLIC_ID } from './sign-upload.js';

// Delete only the authenticated author's image, while its parent is frozen for deletion, or an
// upload in the caller's own folder whose post was never created. The public ID never comes from input.
export function createPostImageDeleter({ verifyIdToken, db, cloudinary, limiter = createRateLimiter() }) {
  return async ({ method, authorization, body }) => {
    if (method !== 'POST') return jsonError(405, 'method_not_allowed');
    const user = await verifiedCaller(verifyIdToken, authorization);
    if (!user?.uid) return jsonError(401, 'unauthenticated');
    if (!user.email_verified) return jsonError(403, 'email_not_verified');
    const id = body?.postId;
    if (typeof id !== 'string' || !POST_PUBLIC_ID.test(id)) return jsonError(400, 'invalid_request');
    if (!cloudinary) return jsonError(503, 'not_configured');
    if (!limiter.take(user.uid, 1)) return jsonError(429, 'rate_limited');
    try {
      const post = await db.collection('posts').doc(id).get();
      if (!post.exists) {
        // Uploaded but never published (the recipient stopped being a friend mid-upload, or a failed
        // draft was deleted): only the caller's own signed folder can be named, so nobody else's file.
        const own = `lokap/posts/${user.uid}/${id}`;
        await cloudinary.deleteByPublicIds([own]);
        await cloudinary.deleteByPublicIds([own], 'video');
        return { status: 200, body: { ok: true } };
      }
      if (post.get('authorId') !== user.uid || post.get('status') !== 'deleting') {
        return jsonError(403, 'not_deleting');
      }
      const publicId = post.get('imagePublicId');
      if (publicId !== `lokap/posts/${user.uid}/${id}` && (publicId !== `lokap/${id}` || id.startsWith('avatar_'))) {
        return jsonError(409, 'image_mismatch');
      }
      await cloudinary.deleteByPublicIds([publicId]); // already absent is also success
      // Voice kèm ảnh dùng cùng public id ở loại "video" (rules bắt audioUrl trỏ đúng id này).
      if (typeof post.get('audioUrl') === 'string') await cloudinary.deleteByPublicIds([publicId], 'video');
      return { status: 200, body: { ok: true } };
    } catch {
      return jsonError(503, 'cleanup_incomplete');
    }
  };
}
