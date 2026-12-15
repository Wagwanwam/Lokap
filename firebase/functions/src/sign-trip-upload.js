import { signParams } from './cloudinary.js';
import { jsonError, verifiedCaller } from './http.js';
import { createRateLimiter } from './rate-limit.js';

const uuid = /^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/;
export function createTripSigner({verifyIdToken, cloudinary, reserve, limiter=createRateLimiter(), now=Date.now}) {
  return async ({method, authorization, body}) => {
    if (method !== 'POST') return jsonError(405,'method_not_allowed');
    const caller = await verifiedCaller(verifyIdToken, authorization);
    if (!caller) return jsonError(401,'unauthenticated');
    if (!caller.email_verified || caller.uid !== body?.uid) return jsonError(403,'forbidden');
    if (!cloudinary) return jsonError(503,'not_configured');
    const {uid, tripId, joinId, intakeId, stageId, mediaId} = body;
    if (![tripId,joinId,intakeId,stageId,mediaId].every(v=>typeof v === 'string' && uuid.test(v))) {
      return jsonError(400,'invalid_request');
    }
    if (!limiter.take(uid,1)) return jsonError(429,'rate_limited');
    const binding = {uid,joinId,intakeId,stageId};
    try {
      const permitted = await reserve({tripId,mediaId,binding}, ({trip,member,profile,blocked,stage,existing,used}) =>
        profile && !blocked && stage && !used && trip?.state === 'OPEN' && trip.intakeId === intakeId &&
        // 15/12: bỏ vai trò Người xem, mọi thành viên còn trong nhóm đều góp ảnh (khớp firestore.rules).
        member?.active === true && member.joinId === joinId &&
        (!existing || Object.keys(binding).every(k=>binding[k] === existing[k])));
      if (!permitted) return jsonError(403,'forbidden');
    } catch {
      return jsonError(503,'unavailable');
    }
    const folder = 'lokap/trips/'+tripId, timestamp = Math.floor(now()/1000);
    const {cloudName,apiKey,apiSecret,uploadPreset} = cloudinary;
    const params = {folder, overwrite:'false', public_id:mediaId, timestamp};
    if (uploadPreset) params.upload_preset = uploadPreset;
    return {status:200,body:{cloudName,apiKey,folder,timestamp,publicId:mediaId,overwrite:false,
      uploadPreset:uploadPreset ?? null,signature:signParams(params,apiSecret)}};
  };
}

// The reservation pins this media ID to one user, membership, stage and intake, even on retry.
export function reserveTripUpload(db, {tripId,mediaId,binding}, allowed) {
  return db.runTransaction(async tx => {
    const t = db.doc('trips/'+tripId), uid=binding.uid;
    const trip = (await tx.get(t)).data();
    if (!trip) return false;
    const reservation = t.collection('uploads').doc(mediaId);
    const [profile,member,stage,existing,photo,first,second] = await tx.getAll(
      db.doc('users/'+uid), t.collection('members').doc(uid), t.collection('stages').doc(binding.stageId),
      reservation, t.collection('tenures').doc(binding.joinId).collection('photos').doc(mediaId),
      db.doc('blocks/'+uid+'_'+trip.ownerId), db.doc('blocks/'+trip.ownerId+'_'+uid));
    if (!allowed({trip,profile:profile.exists,member:member.data(),stage:stage.exists,
      blocked:first.exists || second.exists,existing:existing.data(),used:photo.exists})) return false;
    if (!existing.exists) tx.create(reservation,binding);
    return true;
  });
}
