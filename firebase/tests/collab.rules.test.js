import { readFileSync } from 'node:fs';
import { after, before, beforeEach, test } from 'node:test';
import { assertFails as deny, assertSucceeds as ok, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { doc, collection, getDoc, getDocs, query, where, setDoc, updateDoc, deleteDoc,
  serverTimestamp as now, Timestamp, writeBatch, orderBy, limit } from 'firebase/firestore';

let env;
const as = uid => env.authenticatedContext(uid, { email_verified: true }).firestore();
const t = '11111111-1111-4111-8111-111111111111';
const j = '22222222-2222-4222-8222-222222222222';
const k = '33333333-3333-4333-8333-333333333333';
const id = '44444444-4444-4444-8444-444444444444';
const stage = '55555555-5555-4555-8555-555555555555';
const root = 'trips/'+t, inv = 'tripInvites/'+'a'.repeat(64);
const R = (db,path) => doc(db,root+'/'+path);
const join = 'joinRequests/binh', member = 'members/binh', photos = 'tenures/'+j+'/photos';
const photo = photos+'/'+id;
const old = Timestamp.fromMillis(Date.now()-3600000);
const recent = Timestamp.fromMillis(Date.now()-60000);
const album = {ownerId:'an', title:'Huế', state:'OPEN', intakeId:t, startDate:'2026-12-15',
  endDate:'2026-12-18', zoneId:'Asia/Ho_Chi_Minh', createdAt:old};
const leg = {name:'Ngày 1', day:'2026-12-15',  position:0, authorId:'an', createdAt:old};
const seat = (joinId, role, approvedAt=old) => ({joinId,role,approvedAt,active:true});
const ticket = (targetUid='', createdAt=old) => ({tripId:t,ownerId:'an',targetUid,createdAt,revoked:false});
const pending = {inviteId:'a'.repeat(64), joinId:j, status:'pending', requestedAt:old};
const picture = {authorId:'binh',stageId:stage,mediaId:id,intakeId:t,submittedAt:old,takenAt:null,
  state:'active',keepOnLeave:false,mediaVersion:1,publicId:'lokap/trips/'+t+'/'+id,
  previewUrl:'https://res.cloudinary.com/demo/image/upload/v123/lokap/trips/'+t+'/'+id+'.jpg'};
const grant = 'tenures/'+k+'/grants/'+id;
const access = {authorJoin:j, recipientId:'dung',purpose:'VIEW_GROUP',mediaVersion:1,updatedAt:now()};
const seed = async data => env.withSecurityRulesDisabled(async ctx => {
  const db = ctx.firestore(), b=writeBatch(db);
  for(const [path,value] of Object.entries(data)) b.set(doc(db,path),value);
  await b.commit();
});
const atTrip = data => seed(Object.fromEntries(Object.entries(data).map(([path,v])=>[root+'/'+path,v])));
before(async()=>{ env=await initializeTestEnvironment({projectId:'demo-lokap',firestore:{
  rules:readFileSync(new URL('../firestore.rules',import.meta.url),'utf8')}}); });
after(async()=>env?.cleanup());
beforeEach(async()=>{
  await env.clearFirestore();
  await seed(Object.fromEntries(['an','binh','chi','dung'].map(uid=>['users/'+uid,{displayName:uid}])));
});
async function setup(){
  await seed({[root]:album,[inv]:ticket()});
  await atTrip({'members/an':seat(t,'owner'),['tenures/'+t]:{uid:'an',approvedAt:old}});
}
async function group(){
  await setup();
  await atTrip({[member]:seat(j,'contributor'),['tenures/'+j]:{uid:'binh',approvedAt:old},
    'members/dung':seat(k,'viewer',recent),['tenures/'+k]:{uid:'dung',approvedAt:recent},
    'members/chi':seat(stage,'editor'),['stages/'+stage]:leg,[photo]:picture});
}
function enter(db,uid,inviteId,joinId,role='contributor'){
  const b=writeBatch(db);
  b.set(R(db,'joinRequests/'+uid),{inviteId,joinId,status:'approved',requestedAt:now(),decidedAt:now()});
  b.set(R(db,'members/'+uid),seat(joinId,role,now()));
  b.set(R(db,'tenures/'+joinId),{uid,approvedAt:now()});
  b.set(doc(db,'tripUsers/'+uid+'/trips/'+t),{tripId:t});
  return b.commit();
}
function admit(db,role='contributor',time=now()){
  const b=writeBatch(db);
  b.update(R(db,join),{status:'approved',decidedAt:now()});
  b.set(R(db,member),seat(j,role,time));
  b.set(R(db,'tenures/'+j),{uid:'binh',approvedAt:time});
  return b.commit();
}
test('D01 album thiếu trường bị từ chối, tạo đủ chủ và chỉ mục cùng lúc',async()=>{
  const db=as('an'), b=writeBatch(db);
  await deny(setDoc(doc(db,root),{ownerId:'an'}));
  await deny(setDoc(doc(db,root),{...album,createdAt:now()}));
  b.set(doc(db,root),{...album,createdAt:now()});
  b.set(R(db,'members/an'),seat(t,'owner',now()));
  b.set(R(db,'tenures/'+t),{uid:'an',approvedAt:now()});
  b.set(doc(db,'tripUsers/an/trips/'+t),{tripId:t});
  await ok(b.commit());
  await ok(getDocs(collection(db,'tripUsers/an/trips')));
  await deny(getDocs(collection(as('binh'),'tripUsers/an/trips')));
  await ok(updateDoc(doc(db,root),{title:'Huế 2'}));
  await deny(updateDoc(doc(db,root),{ownerId:'binh'}));
});
test('D01 QR chỉ cho xin vào, phê duyệt nguyên tử và không lùi mốc',async()=>{
  await setup();
  const b=as('binh'), a=as('an');
  const hash='b'.repeat(64), link=doc(a,'tripInvites/'+hash);
  await ok(setDoc(link,ticket('',now())));
  await ok(getDoc(doc(b,inv)));
  await deny(getDocs(collection(b,'tripInvites')));
  await ok(getDocs(query(collection(a,'tripInvites'),where('ownerId','==','an'))));
  const batch=writeBatch(b);
  batch.set(R(b,join),{...pending,requestedAt:now()});
  batch.set(doc(b,'tripUsers/binh/trips/'+t),{tripId:t});
  await ok(batch.commit());
  await ok(getDoc(R(b,join)));
  await ok(getDocs(collection(a,root+'/joinRequests')));
  await deny(getDoc(doc(b,root)));
  for(const path of ['members','stages','tenures','pages','tenures/'+t+'/photos']){
    await deny(getDocs(collection(b,root+'/'+path)));
    await deny(getDoc(R(b,path+'/an')));
  }
  await deny(admit(b));
  await deny(admit(a,'owner'));
  await deny(admit(a,'viewer',old));
  await deny(updateDoc(R(a,join),{status:'approved',decidedAt:now()}));
  await ok(admit(a));
  await deny(admit(a));
  await ok(getDoc(doc(b,root)));
  await ok(getDocs(collection(b,root+'/members')));
  await ok(getDocs(collection(b,root+'/tenures')));
  await ok(updateDoc(link,{revoked:true}));
  await deny(updateDoc(link,{revoked:false}));
});
test('D01 lời mời đích danh, từ chối và quét lại',async()=>{
  await setup();
  const a=as('an'), b=as('binh'), c=as('chi'), hash='c'.repeat(64);
  await ok(setDoc(doc(a,'tripInvites/'+hash),ticket('binh',now())));
  await ok(getDocs(query(collection(b,'tripInvites'),where('targetUid','==','binh'))));
  await deny(getDoc(doc(c,'tripInvites/'+hash)));
  const req={...pending,inviteId:hash,requestedAt:now()};
  await deny(setDoc(R(c,'joinRequests/chi'),req));
  await ok(setDoc(R(b,join),req));
  await ok(updateDoc(R(a,join),{status:'rejected',decidedAt:now()}));
  await deny(setDoc(R(b,join),req));
  await deny(admit(a));
});
test('D01 lời mời không hết hạn, lời mời cũ đã thu hồi vẫn chặn, chặn cả lúc duyệt',async()=>{
  await setup();
  const a=as('an');
  await atTrip({[join]:pending});
  await seed({[inv]:{...ticket(),revoked:true}});
  await deny(admit(a));
  await deny(setDoc(R(as('dung'),'joinRequests/dung'),{...pending,requestedAt:now()}));
  await seed({[inv]:ticket(),'blocks/binh_an':{}});
  await deny(admit(a));
  await env.withSecurityRulesDisabled(ctx=>deleteDoc(doc(ctx.firestore(),'blocks/binh_an')));
  await seed({[inv]:ticket('',Timestamp.fromMillis(Date.now()-30*86400000))});
  await ok(admit(a));
});
test('D01 có lời mời thì vào thẳng làm Người góp, không chờ duyệt',async()=>{
  await setup();
  const b=as('binh'), c=as('chi'), d=as('dung'), key='a'.repeat(64);
  await deny(getDoc(doc(b,root)));
  await deny(enter(b,'binh',key,j,'editor'));
  await deny(enter(b,'binh',key,j,'owner'));
  await deny(enter(b,'binh','f'.repeat(64),j));
  const only=writeBatch(b);
  only.set(R(b,join),{inviteId:key,joinId:j,status:'approved',requestedAt:now(),decidedAt:now()});
  await deny(only.commit());
  await deny(setDoc(R(b,member),seat(j,'contributor',now())));
  await ok(enter(b,'binh',key,j));
  await ok(getDoc(doc(b,root)));
  await ok(getDocs(collection(b,root+'/members')));
  await deny(enter(b,'binh',key,k));
  const named='c'.repeat(64);
  await ok(setDoc(doc(as('an'),'tripInvites/'+named),ticket('chi',now())));
  await deny(enter(d,'dung',named,k));
  await ok(enter(c,'chi',named,k));
  await seed({'blocks/an_dung':{}});
  await deny(enter(d,'dung',key,stage));
  await seed({[root]:{...album,state:'CLOSED'}});
  await env.withSecurityRulesDisabled(ctx=>deleteDoc(doc(ctx.firestore(),'blocks/an_dung')));
  await deny(enter(d,'dung',key,stage));
});
test('D01 rời rồi vào thẳng lại cần mã tạo sau lúc rời',async()=>{
  await setup();
  const b=as('binh'), a=as('an'), key='a'.repeat(64), other='66666666-6666-4666-8666-666666666666';
  await ok(enter(b,'binh',key,j));
  await ok(updateDoc(R(b,member),{active:false,endedAt:now()}));
  await deny(getDoc(doc(b,root)));
  await deny(enter(b,'binh',key,other));
  const fresh='d'.repeat(64);
  await ok(setDoc(doc(a,'tripInvites/'+fresh),ticket('',now())));
  await ok(enter(b,'binh',fresh,other));
  await ok(getDoc(doc(b,root)));
});
test('D01 yêu cầu cũ đang chờ cũng vào thẳng được bằng chính lời mời đó',async()=>{
  await setup();
  await atTrip({[join]:pending});
  await ok(enter(as('binh'),'binh','a'.repeat(64),j));
});
test('D01 vai trò, chỉ chủ duyệt, không còn Người xem, chủ biên tạo chặng, ai cũng tạo chặng Chung',async()=>{
  await setup();
  await atTrip({[join]:pending,'members/chi':seat(k,'editor')});
  await deny(admit(as('chi')));
  await deny(admit(as('an'),'viewer'));
  await ok(admit(as('an')));
  const b=as('binh'), a=as('an'), c=as('chi');
  await deny(updateDoc(R(a,member),{role:'viewer'}));
  await deny(setDoc(R(b,'stages/'+stage),{...leg,authorId:'binh',createdAt:now()}));
  const common={name:'Chung',day:album.startDate,position:0,authorId:'binh',createdAt:now()};
  await deny(setDoc(R(b,'stages/'+stage),common));
  await deny(setDoc(R(b,'stages/'+t),{...common,name:'Riêng'}));
  await deny(setDoc(R(b,'stages/'+t),{...common,day:album.endDate}));
  await deny(setDoc(R(as('dung'),'stages/'+t),{...common,authorId:'dung'}));
  await ok(setDoc(R(b,'stages/'+t),common));
  await deny(setDoc(R(b,'stages/'+t),common));
  await deny(updateDoc(R(b,'stages/'+t),{name:'Đổi'}));
  await ok(updateDoc(R(a,'stages/'+t),{name:'Đổi'}));
  const legs=writeBatch(c);
  legs.set(R(c,'stages/'+stage),{...leg,authorId:'chi',createdAt:now()});
  legs.set(R(c,'stages/'+stage+'/details/place'),{place:'Huế',createdAt:now()});
  await ok(legs.commit());
  await ok(getDoc(R(b,'stages/'+stage+'/details/place')));
  await ok(updateDoc(R(a,'stages/'+stage),{position:2}));
  await deny(updateDoc(R(b,member),{role:'editor'}));
  await ok(updateDoc(R(a,member),{role:'editor'}));
  await deny(updateDoc(R(a,'members/an'),{active:false,endedAt:now()}));
});
test('D02 người vào sau thấy cả ảnh cũ, truy vấn phải lọc state, chặn thì không thấy',async()=>{
  await group();
  const d=as('dung'), c=as('chi');
  await ok(getDoc(R(d,photo)));
  await deny(getDocs(collection(d,root+'/'+photos)));
  const all=await ok(getDocs(query(collection(d,root+'/'+photos),where('state','==','active'),
    orderBy('submittedAt','desc'),limit(61))));
  if(all.size!==1) throw Error('late joiner should see old photo');
  await ok(getDoc(R(d,'stages/'+stage)));
  await atTrip({['stages/'+stage+'/details/place']:{place:'Huế',createdAt:old}});
  await ok(getDoc(R(d,'stages/'+stage+'/details/place')));
  await deny(getDoc(R(as('binh'),photos+'/'+k)));
  await seed({'blocks/dung_binh':{}});
  await deny(getDoc(R(d,photo)));
  await ok(getDoc(R(c,photo)));
  await atTrip({[photo]:{...picture,state:'withdrawn',previewUrl:''}});
  await deny(getDoc(R(c,photo)));
});
test('D04 sau khi rời, chỉ giữ ảnh đã tự cho phép, không tái dùng quyền',async()=>{
  await group();
  const a=as('an'), b=as('binh');
  await deny(updateDoc(R(a,photo),{keepOnLeave:true}));
  await ok(updateDoc(R(b,photo),{keepOnLeave:true}));
  await ok(updateDoc(R(a,member),{active:false,endedAt:now()}));
  await deny(getDoc(doc(b,root)));
  await deny(setDoc(R(b,grant),access));
  await deny(updateDoc(R(b,photo),{keepOnLeave:false}));
  await deny(setDoc(R(b,join),{...pending,requestedAt:now()}));
  await ok(getDoc(R(a,photo)));
  await deny(getDocs(query(collection(a,root+'/'+photos),where('state','==','active'),where('submittedAt','>=',old))));
  await ok(getDocs(query(collection(a,root+'/'+photos),where('state','==','active'),
    where('keepOnLeave','==',true),where('submittedAt','>=',old))));
  await atTrip({[photo]:picture});
  await deny(getDoc(R(a,photo)));
});
// 15/12 (gộp main #12): gửi ảnh như app, ảnh và biên nhận tripUsers/{uid}/receipts/{ảnh} trong cùng một lần ghi.
function submit(db,uid,join,path,item) {
  const batch=writeBatch(db);
  batch.set(R(db,path),item);
  batch.set(doc(db,'tripUsers/'+uid+'/receipts/'+item.mediaId),
    {tripId:t,joinId:join,intakeId:item.intakeId,stageId:item.stageId,submittedAt:now()});
  return batch.commit();
}
test('D04 ảnh không kèm biên nhận bị từ chối',async()=>{
  await group();
  const b=as('binh'), path=photos+'/'+k;
  const data={...picture,mediaId:k,publicId:picture.publicId.replace(id,k),
    previewUrl:picture.previewUrl.replace(id,k),submittedAt:now()};
  await atTrip({['uploads/'+k]:{uid:'binh',joinId:j,intakeId:t,stageId:stage}});
  await deny(setDoc(R(b,path),data));
  await ok(submit(b,'binh',j,path,data));
});
test('D04 góp đúng lần vào, chữ ký, chặng, UID và phiên nhận. Rút không thể tạo lại',async()=>{
  await group();
  const b=as('binh'), a=as('an'), path=photos+'/'+k;
  const data={...picture,mediaId:k,publicId:picture.publicId.replace(id,k),
    previewUrl:picture.previewUrl.replace(id,k),submittedAt:now()};
  await deny(submit(b,'binh',j,path,data));
  await atTrip({['uploads/'+k]:{uid:'binh',joinId:j,intakeId:t,stageId:stage}});
  await deny(submit(b,'binh',j,path,{...data,authorId:'chi'}));
  await deny(submit(b,'binh',j,path,{...data,intakeId:j}));
  await deny(submit(b,'binh',j,path,{...data,submittedAt:old}));
  await deny(submit(b,'binh',j,path,{...data,stageId:t}));
  await deny(submit(b,'binh',j,path,{...data,lat:16}));
  await deny(submit(b,'binh',j,path,{...data,previewUrl:'https://example.org/photo.jpg'}));
  await deny(submit(a,'an',j,path,data));
  await ok(submit(b,'binh',j,path,data));
  await deny(deleteDoc(R(a,path)));
  await deny(updateDoc(R(a,path),{state:'withdrawn',previewUrl:''}));
  await ok(updateDoc(R(b,path),{state:'withdrawn',previewUrl:''}));
  await deny(submit(b,'binh',j,path,data));
  await ok(updateDoc(R(b,member),{active:false,endedAt:now()}));
  await deny(submit(b,'binh',j,path,data));
});

test('D04 hỏi lại ảnh vừa gửi: đã ghi thì tác giả đọc được, chưa ghi thì bị từ chối',async()=>{
  await group();
  const db=as('binh');
  await ok(getDoc(R(db,photo)));
  await deny(getDoc(R(db,photos+'/'+k)));
});
test('D02 chủ xin ảnh cũ theo chặng, riêng tác giả đọc yêu cầu. Không tự mở ảnh',async()=>{
  await group();
  const path = 'tenures/'+j+'/historyRequests/'+k+'_'+stage;
  const request = {recipient:'dung',recipientJoin:k,stageId:stage,createdAt:now()};
  await deny(setDoc(R(as('chi'),path),request));
  await ok(setDoc(R(as('an'),path),request));
  await ok(getDocs(collection(as('binh'),root+'/tenures/'+j+'/historyRequests')));
  await deny(getDocs(collection(as('dung'),root+'/tenures/'+j+'/historyRequests')));
  await deny(updateDoc(R(as('an'),path),{recipient:'chi'}));
  await ok(deleteDoc(R(as('binh'),path)));
});
test('D02 bị xoá thì mất quyền xem, vào lại cần mã mới rồi thấy lại ảnh nhóm',async()=>{
  await group();
  const d=as('dung'), a=as('an'), other='66666666-6666-4666-8666-666666666666';
  await ok(getDoc(R(d,photo)));
  await ok(updateDoc(R(a,'members/dung'),{active:false,endedAt:now()}));
  await deny(getDoc(R(d,photo)));
  await deny(setDoc(R(d,'joinRequests/dung'),{...pending,joinId:other,requestedAt:now()}));
  const hash='d'.repeat(64);
  await ok(setDoc(doc(a,'tripInvites/'+hash),ticket('dung',now())));
  await ok(setDoc(R(d,'joinRequests/dung'),{...pending,inviteId:hash,joinId:other,requestedAt:now()}));
  const batch=writeBatch(a);
  batch.update(R(a,'joinRequests/dung'),{status:'approved',decidedAt:now()});
  batch.set(R(a,'members/dung'),seat(other,'contributor',now()));
  batch.set(R(a,'tenures/'+other),{uid:'dung',approvedAt:now()});
  await ok(batch.commit());
  await ok(getDoc(R(d,photo)));
  await deny(getDocs(collection(d,root+'/tenures/'+k+'/grants')));
  await seed({'blocks/binh_dung':{}});
  await deny(getDoc(R(d,photo)));
});
test('D04 thành viên vai trò viewer cũ vẫn góp được ảnh',async()=>{
  await group();
  const d=as('dung'), media='77777777-7777-4777-8777-777777777777';
  await atTrip({['uploads/'+media]:{uid:'dung',joinId:k,intakeId:t,stageId:stage}});
  await ok(submit(d,'dung',k,'tenures/'+k+'/photos/'+media,{...picture,authorId:'dung',mediaId:media,
    publicId:'lokap/trips/'+t+'/'+media,
    previewUrl:'https://res.cloudinary.com/demo/image/upload/v1/lokap/trips/'+t+'/'+media+'.jpg',submittedAt:now()}));
});
test('D04 không được ghi mới khi mất hồ sơ, bị xoá hoặc sai phiên nhận',async()=>{
  await group();
  const b=as('binh'), path=photos+'/'+t;
  const data={...picture,mediaId:t,publicId:'lokap/trips/'+t+'/'+t,
    previewUrl:'https://res.cloudinary.com/demo/image/upload/v1/lokap/trips/'+t+'/'+t+'.jpg',submittedAt:now()};
  const reservation = {uid:'binh',joinId:j,intakeId:t,stageId:stage};
  await deny(setDoc(R(b,'uploads/'+t),reservation));
  await atTrip({['uploads/'+t]:reservation});
  await seed({[root]:{...album,intakeId:k}});
  await deny(setDoc(R(b,path),data));
  await seed({[root]:album});
  await env.withSecurityRulesDisabled(ctx=>deleteDoc(doc(ctx.firestore(),'users/binh')));
  await deny(setDoc(R(b,path),data));
  await seed({'users/binh':{displayName:'Bình'}});
  await ok(updateDoc(R(as('an'),member),{active:false,endedAt:now()}));
  await deny(setDoc(R(b,path),data));
  await deny(setDoc(R(b,'stages/'+id),{...leg,authorId:'binh',createdAt:now()}));
  await deny(setDoc(R(b,photo+'/votes/binh'),{uid:'binh'}));
  await deny(setDoc(R(b,grant),access));
});

test('D01 phiên không xác minh, tài khoản chặn và QR giả đều bị từ chối',async()=>{
  await setup();
  const m=env.authenticatedContext('binh',{email_verified:false}).firestore();
  await deny(getDoc(doc(m,inv)));
  await deny(getDoc(doc(env.unauthenticatedContext().firestore(),inv)));
  await deny(setDoc(doc(as('an'),'tripInvites/raw-token'),ticket('',now())));
  await deny(setDoc(doc(as('an'),'tripInvites/'+'e'.repeat(64)),{...ticket('',now()),token:'extra'}));
  await seed({'blocks/an_binh':{}});
  await deny(setDoc(R(as('binh'),join),{...pending,requestedAt:now()}));
});
test('D02 rút ảnh thì không đọc lại qua link, truy vấn không mốc trả cả ảnh cũ lẫn mới',async()=>{
  await group();
  const d=as('dung'), b=as('binh');
  const allowed=query(collection(d,root+'/'+photos),where('state','==','active'),
    orderBy('submittedAt','desc'),limit(61));
  await atTrip({[photos+'/'+t]:{...picture,mediaId:t,submittedAt:recent}});
  const both=await ok(getDocs(allowed));
  if(both.size!==2 || both.docs[0].id!==t) throw Error('expected new then old');
  await ok(updateDoc(R(b,photo),{state:'withdrawn',previewUrl:''}));
  await deny(getDoc(R(d,photo)));
  const left=await ok(getDocs(allowed));
  if(left.size!==1 || left.docs[0].id!==t) throw Error('withdrawn photo still listed');
});
