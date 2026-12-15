import test from 'node:test';
import assert from 'node:assert/strict';
import { createTripSigner, reserveTripUpload } from '../src/sign-trip-upload.js';
import { signParams } from '../src/cloudinary.js';

const tripId='11111111-1111-4111-8111-111111111111', mediaId='22222222-2222-4222-8222-222222222222';
const body={uid:'an',tripId,joinId:tripId,stageId:tripId,intakeId:tripId,mediaId};
const cfg={cloudName:'demo',apiKey:'key',apiSecret:'fixture'};
function run(options={},payload=body){
  const reserve=async (request,allowed)=>allowed({profile:true,blocked:false,stage:true,
    trip:{state:'OPEN',intakeId:tripId},member:{joinId:tripId,role:'editor',active:true},...options});
  return createTripSigner({verifyIdToken:async()=>({uid:'an',email_verified:true}),cloudinary:cfg,reserve,now:()=>100000})(
    {authorization:'Bearer demo',method:'POST',body:payload});
}
test('D04 signed folder fixed, no overwrite or secret', async()=>{
  const r=await run();
  assert.equal(r.status,200);
  assert.equal(r.body.signature,signParams({folder:'lokap/trips/'+tripId,public_id:mediaId,overwrite:'false',timestamp:100},cfg.apiSecret));
  assert.equal(r.body.apiSecret,undefined);
});
test('D04 every active member signs, old viewer role included',async()=>{
  for(const role of ['owner','editor','contributor','viewer'])
    assert.equal((await run({member:{active:true,role,joinId:tripId}})).status,200);
});
test('D04 stale membership, reservation, missing stage or locked intake',async()=>{
  for(const state of [{profile:false},{blocked:true},{stage:false},{member:{...body,active:false,role:'editor'}},
    {member:{active:true,role:'editor',joinId:mediaId}},
    {trip:{state:'OPEN',intakeId:mediaId}},{trip:{state:'CLOSED',intakeId:tripId}},
    {existing:{uid:'other'}},{used:true}]) assert.equal((await run(state)).status,403);
});
test('D04 caller and path validated',async()=>{
  assert.equal((await run({}, {...body,uid:'chi'})).status,403);
  assert.equal((await run({}, {...body,tripId:'bad'})).status,400);
  const sign=createTripSigner({cloudinary:cfg,verifyIdToken:async()=>null});
  assert.equal((await sign({method:'POST',body})).status,401);
});

test('D04 transaction reserves only once, checks both blocks and refuses a used photo', async () => {
  const t = 'trips/' + tripId;
  const documents = new Map([
    [t, { ownerId: 'owner', state: 'OPEN', intakeId: tripId }],
    ['users/an', {}], [t + '/members/an', { active: true, role: 'contributor', joinId: tripId }],
    [t + '/stages/' + tripId, {}]
  ]);
  function doc(path) {
    return { path, collection: name => ({ doc: key => doc(path + '/' + name + '/' + key) }) };
  }
  const get = ref => ({ exists: documents.has(ref.path), data: () => documents.get(ref.path) });
  const db = { doc, runTransaction: run => run({
    get, getAll: (...refs) => refs.map(get),
    create(ref, data) {
      assert.equal(documents.has(ref.path), false);
      documents.set(ref.path, data);
    }
  }) };
  const sign = createTripSigner({
    verifyIdToken: async () => ({ uid: 'an', email_verified: true }), cloudinary: cfg,
    reserve: (request, allowed) => reserveTripUpload(db, request, allowed)
  });
  const attempt = async () => (await sign({ authorization: 'Bearer test', method: 'POST', body })).status;
  assert.equal(await attempt(), 200);
  assert.deepEqual(documents.get(t + '/uploads/' + mediaId),
    { uid: 'an', intakeId: tripId, stageId: tripId, joinId: tripId });
  assert.equal(await attempt(), 200);
  for (const block of ['blocks/an_owner', 'blocks/owner_an']) {
    documents.set(block, {});
    assert.equal(await attempt(), 403);
    documents.delete(block);
  }
  documents.set(t + '/tenures/' + tripId + '/photos/' + mediaId, { state: 'withdrawn' });
  assert.equal(await attempt(), 403);
});
