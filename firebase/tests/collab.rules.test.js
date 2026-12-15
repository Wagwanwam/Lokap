import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, test } from 'node:test';
import { assertFails as deny, assertSucceeds as ok, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { doc, collection, getDoc, getDocs, query, where, setDoc, updateDoc, deleteDoc,
  serverTimestamp as now, Timestamp, writeBatch, runTransaction, orderBy, limit } from 'firebase/firestore';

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
test('D01 kiểm lại hạn 24h, thu hồi và chặn cả lúc duyệt',async()=>{
  await setup();
  const a=as('an'), b=as('binh');
  await atTrip({[join]:pending});
  for(const invalid of [ticket('',Timestamp.fromMillis(Date.now()-86401000)),{...ticket(),revoked:true}]){
    await seed({[inv]:invalid});
    await deny(admit(a));
    await deny(setDoc(R(as('dung'),'joinRequests/dung'),{...pending,requestedAt:now()}));
  }
  await seed({[inv]:ticket(),'blocks/binh_an':{}});
  await deny(admit(a));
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
test('D02 ảnh cũ chỉ tác giả cấp đích danh, thu hồi, chỉ truy vấn có mốc',async()=>{
  await group();
  const d=as('dung'), b=as('binh'), a=as('an');
  await deny(getDoc(R(d,photo)));
  await deny(getDocs(collection(d,root+'/'+photos)));
  await deny(getDocs(query(collection(d,root+'/'+photos),where('state','==','active'))));
  await ok(getDocs(query(collection(d,root+'/'+photos),where('state','==','active'),
    where('submittedAt','>=',recent),orderBy('submittedAt','desc'),limit(60))));
  await deny(setDoc(R(a,grant),access));
  await deny(setDoc(R(b,grant),{...access,purpose:'PRINT'}));
  await ok(setDoc(R(b,grant),access));
  await ok(getDocs(collection(d,root+'/tenures/'+k+'/grants')));
  await ok(getDoc(R(d,photo)));
  await ok(deleteDoc(R(b,grant)));
  await deny(getDoc(R(d,photo)));
  await atTrip({[photo]:{...picture,submittedAt:Timestamp.now()}});
  await ok(getDoc(R(d,photo)));
  await seed({'blocks/dung_binh':{}});
  await deny(getDoc(R(d,photo)));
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
test('D04 góp đúng lần vào, chữ ký, chặng, UID và phiên nhận. Rút không thể tạo lại',async()=>{
  await group();
  const b=as('binh'), a=as('an'), path=photos+'/'+k;
  const data={...picture,mediaId:k,publicId:picture.publicId.replace(id,k),
    previewUrl:picture.previewUrl.replace(id,k),submittedAt:now()};
  await deny(submit(b,path,data));
  await atTrip({['uploads/'+k]:{uid:'binh',joinId:j,intakeId:t,stageId:stage}});
  await deny(submit(b,path,{...data,authorId:'chi'}));
  await deny(submit(b,path,{...data,intakeId:j}));
  await deny(submit(b,path,{...data,submittedAt:old}));
  await deny(submit(b,path,{...data,stageId:t}));
  await deny(submit(b,path,{...data,lat:16}));
  await deny(submit(b,path,{...data,previewUrl:'https://example.org/photo.jpg'}));
  await deny(setDoc(R(a,path),data));
  await ok(submit(b,path,data));
  await deny(deleteDoc(R(a,path)));
  await deny(updateDoc(R(a,path),{state:'withdrawn',previewUrl:''}));
  await ok(updateDoc(R(b,path),{state:'withdrawn',previewUrl:''}));
  await deny(submit(b,path,data));
  await ok(updateDoc(R(b,member),{active:false,endedAt:now()}));
  await deny(submit(b,path,data));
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
  await deny(getDoc(R(as('dung'),photo)));
  await deny(updateDoc(R(as('an'),path),{recipient:'chi'}));
  await ok(deleteDoc(R(as('binh'),path)));
});
test('D02 rời rồi vào lại cần mã mới, quyền cũ và dữ liệu chặng cũ không theo sang',async()=>{
  await group();
  const d=as('dung'), b=as('binh'), a=as('an'), other='66666666-6666-4666-8666-666666666666';
  await atTrip({['stages/'+stage+'/details/place']:{place:'Huế',createdAt:old}});
  await deny(getDoc(R(d,'stages/'+stage+'/details/place')));
  await ok(setDoc(R(b,grant),access));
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
  await deny(getDoc(R(d,photo)));
  await deny(getDocs(collection(d,root+'/tenures/'+k+'/grants')));
  await ok(setDoc(R(b,'tenures/'+other+'/grants/'+id),access));
  await ok(getDoc(R(d,photo)));
  await seed({'blocks/binh_dung':{}});
  await deny(getDoc(R(d,photo)));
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
  await deny(submit(b,path,data));
  await seed({[root]:album});
  await env.withSecurityRulesDisabled(ctx=>deleteDoc(doc(ctx.firestore(),'users/binh')));
  await deny(submit(b,path,data));
  await seed({'users/binh':{displayName:'Bình'}});
  await ok(updateDoc(R(as('an'),member),{active:false,endedAt:now()}));
  await deny(submit(b,path,data));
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
test('D02 đọc từ mốc thật và rút ảnh cũ đã cấp thì không đọc lại qua link',async()=>{
  await group();
  const d=as('dung'), b=as('binh');
  const allowed=query(collection(d,root+'/'+photos),where('state','==','active'),
    where('submittedAt','>=',recent),orderBy('submittedAt','desc'),limit(61));
  const first=await ok(getDocs(allowed));
  if(first.size!==0) throw Error('old photo in query');
  await ok(setDoc(R(b,grant),access));
  await ok(getDoc(R(d,photo)));
  await ok(updateDoc(R(b,photo),{state:'withdrawn',previewUrl:''}));
  await deny(getDoc(R(d,photo)));
  await atTrip({[photos+'/'+t]:{...picture,mediaId:t,submittedAt:recent}});
  const visible=await ok(getDocs(allowed));
  if(visible.size!==1 || visible.docs[0].id!==t) throw Error('approval boundary');
});

function lock(db, intake=t, version=1) {
  const batch=writeBatch(db);
  batch.update(doc(db,root),{state:'LOCKED',lockedAt:now()});
  batch.set(R(db,'revisions/'+intake),{lockedAt:now(),revision:version});
  return batch.commit();
}
function reopen(db, intake, revision=2) {
  return updateDoc(doc(db,root),{state:'OPEN',lockedAt:null,intakeId:intake,revision});
}
test('D07 chỉ chủ khoá nguyên tử, không dùng lại đợt cũ, giữ quyền đọc',async()=>{
  await group();
  const a=as('an'), b=as('binh'), d=as('dung');
  await ok(setDoc(R(b,grant),access));
  await deny(lock(as('chi')));
  await deny(updateDoc(doc(a,root),{state:'LOCKED',lockedAt:now()}));
  await deny(setDoc(R(a,'revisions/'+t),{lockedAt:now(),revision:1}));
  await deny(lock(a,t,2));
  await ok(lock(a));
  await ok(getDoc(R(a,'revisions/'+t)));
  await deny(getDoc(R(b,'revisions/'+t)));
  await ok(getDoc(R(d,photo)));
  await deny(updateDoc(R(a,'stages/'+stage),{name:'Khác'}));
  await deny(reopen(b,k));
  await deny(reopen(a,t));
  await deny(reopen(a,k,3));
  await ok(reopen(a,k));
  await ok(lock(a,k,2));
  await deny(reopen(a,t,3));
  await ok(reopen(a,j,3));
  await deny(deleteDoc(R(a,'revisions/'+t)));
});
test('D07 tải xong rồi khoá, mở lại vẫn từ chối ghi muộn',async()=>{
  await group();
  const a=as('an'), b=as('binh');
  const data={...picture,mediaId:t,publicId:picture.publicId.replace(id,t),
    previewUrl:picture.previewUrl.replace(id,t),submittedAt:now()};
  await atTrip({['uploads/'+t]:{uid:'binh',joinId:j,intakeId:t,stageId:stage}});
  await ok(lock(a));
  await deny(submit(b,photos+'/'+t,data));
  await ok(reopen(a,k));
  await deny(submit(b,photos+'/'+t,data));
  await deny(submit(b,photos+'/'+t,{...data,intakeId:k}));
  await atTrip({['uploads/'+t]:{uid:'binh',joinId:j,intakeId:k,stageId:stage}});
  await ok(submit(b,photos+'/'+t,{...data,intakeId:k}));
});
test('B1 B2 chủ thấy yêu cầu, chỉ tác giả tra quyền đã cấp theo lần vào',async()=>{
  await group();
  const a=as('an'), b=as('binh'), c=as('chi');
  const path='tenures/'+j+'/historyRequests/'+k+'_'+stage;
  await ok(setDoc(R(a,path),{recipient:'dung',recipientJoin:k,stageId:stage,createdAt:now()}));
  await ok(getDoc(R(a,path)));
  await ok(getDocs(collection(a,root+'/tenures/'+j+'/historyRequests')));
  await deny(deleteDoc(R(a,path)));
  await deny(getDoc(R(c,path)));
  await ok(setDoc(R(b,grant),access));
  const sent=db=>query(collection(db,root+'/tenures/'+k+'/grants'),where('authorJoin','==',j));
  await ok(getDocs(sent(b)));
  await deny(getDocs(sent(c)));
  await deny(getDocs(collection(b,root+'/tenures/'+k+'/grants')));
  await deny(getDoc(R(a,grant)));
  await ok(deleteDoc(R(b,grant)));
});
function accept(db,role='contributor',user='binh',stamp=now()) {
  const batch=writeBatch(db);
  batch.set(R(db,'joinRequests/'+user),{...pending,status:'approved',requestedAt:now(),decidedAt:now()});
  batch.set(R(db,'members/'+user),seat(j,role,stamp));
  batch.set(R(db,'tenures/'+j),{uid:user,approvedAt:stamp});
  batch.set(doc(db,'tripUsers/'+user+'/trips/'+t),{tripId:t});
  return batch.commit();
}
test('C1 có lời mời còn hạn là vào, đích danh hay QR đều được, không tự chọn vai trò',async()=>{
  await setup();
  const b=as('binh');
  for (const bad of [ticket('chi'),ticket('binh',Timestamp.fromMillis(Date.now()-86401000)),
    {...ticket('binh'),revoked:true}]) {
    await seed({[inv]:bad});
    await deny(accept(b));
  }
  await seed({[inv]:ticket('binh')});
  await deny(accept(b,'editor'));
  await deny(accept(b,'contributor','binh',old));
  await deny(accept(as('chi'),'contributor','chi'));
  await ok(accept(b));
  await ok(getDoc(doc(b,root)));
  await deny(accept(b));
});
test('C2 rời nhóm chỉ được xem và rút ảnh chính mình cho giữ',async()=>{
  await group();
  const a=as('an'), b=as('binh'), idx='tripUsers/binh/kept/'+id;
  const batch=writeBatch(b);
  batch.update(R(b,photo),{keepOnLeave:true});
  batch.set(doc(b,idx),{tripId:t,joinId:j});
  await ok(batch.commit());
  await deny(setDoc(doc(a,'tripUsers/an/kept/'+id),{tripId:t,joinId:j}));
  await ok(updateDoc(R(a,member),{active:false,endedAt:now()}));
  await ok(getDocs(collection(b,'tripUsers/binh/kept')));
  await deny(getDoc(doc(a,idx)));
  await ok(getDoc(R(b,photo)));
  await deny(getDocs(collection(b,root+'/'+photos)));
  await deny(getDoc(doc(b,root)));
  await deny(updateDoc(R(b,photo),{keepOnLeave:false}));
  await deny(updateDoc(R(a,photo),{state:'withdrawn',previewUrl:''}));
  const withdraw=writeBatch(b);
  withdraw.update(R(b,photo),{state:'withdrawn',previewUrl:''});
  withdraw.delete(doc(b,idx));
  await ok(withdraw.commit());
  await deny(getDoc(R(a,photo)));
  await deny(getDoc(R(b,photo)));
});

test('D03 thứ tự lô bất biến, người góp kiểm tra được biên nhận',async()=>{
  await group();
  const b=as('binh'), path=photos+'/'+t;
  const data={...picture,mediaId:t,publicId:picture.publicId.replace(id,t),
    previewUrl:picture.previewUrl.replace(id,t),submittedAt:now(),batchId:j,position:1};
  await atTrip({['uploads/'+t]:{uid:'binh',joinId:j,intakeId:t,stageId:stage}});
  await deny(submit(b,path,{...data,position:-1}));
  await deny(submit(b,path,{...data,batchId:'x'}));
  await ok(submit(b,path,data));
  await deny(updateDoc(R(b,path),{position:2}));
  await ok(getDoc(R(b,path)));
});

function submit(db,path,item,uid='binh',joinId=j) {
  const batch=writeBatch(db);
  batch.set(R(db,path),item);
  batch.set(doc(db,'tripUsers/'+uid+'/receipts/'+item.mediaId),
    {tripId:t,joinId,intakeId:item.intakeId,stageId:item.stageId,submittedAt:now()});
  return batch.commit();
}

test('D03 biên nhận riêng theo mã ảnh chỉ ghi kèm ảnh, vẫn đối soát sau khi rút',async()=>{
  await group();
  const b=as('binh'), path=photos+'/'+t, receipt='tripUsers/binh/receipts/'+t;
  const data={...picture,mediaId:t,publicId:picture.publicId.replace(id,t),
    previewUrl:picture.previewUrl.replace(id,t),submittedAt:now(),batchId:j,position:0};
  const proof={tripId:t,joinId:j,intakeId:t,stageId:stage,submittedAt:now()};
  await atTrip({['uploads/'+t]:{uid:'binh',joinId:j,intakeId:t,stageId:stage}});
  await deny(setDoc(doc(b,receipt),proof));
  await deny(setDoc(R(b,path),data));
  const send=(item)=>{
    const batch=writeBatch(b);
    batch.set(R(b,path),data);
    batch.set(doc(b,receipt),item);
    return batch.commit();
  };
  await deny(send({...proof,stageId:k}));
  await ok(send(proof));
  await deny(getDoc(doc(as('an'),receipt)));
  await deny(updateDoc(doc(b,receipt),{stageId:k}));
  await ok(updateDoc(R(b,path),{state:'withdrawn',previewUrl:''}));
  await ok(getDoc(doc(b,receipt)));
  await deny(deleteDoc(doc(b,receipt)));
});

test('C1 lời mời đích danh còn hạn dùng được khi đã quét QR sau lúc được mời',async()=>{
  await setup();
  const b=as('binh'), qr='f'.repeat(64);
  await seed({[inv]:ticket('binh'),['tripInvites/'+qr]:ticket()});
  await ok(setDoc(R(b,join),{...pending,inviteId:qr,joinId:k,requestedAt:now()}));
  await deny(getDoc(doc(b,root)));
  await deny(accept(b,'editor'));
  await ok(accept(b));
  const seatDoc=await ok(getDoc(R(b,member)));
  if(seatDoc.data().role!=='contributor' || seatDoc.data().joinId!==j) throw Error('sai lần vào');
  await deny(accept(b));
});
test('C1 vẫn chặn lời mời cũ sau khi chủ từ chối QR hoặc thu hồi trước khi đồng ý',async()=>{
  await setup();
  const b=as('binh'), a=as('an'), qr='f'.repeat(64);
  await seed({[inv]:ticket('binh'),['tripInvites/'+qr]:ticket()});
  await ok(setDoc(R(b,join),{...pending,inviteId:qr,joinId:k,requestedAt:now()}));
  await seed({[inv]:{...ticket('binh'),revoked:true}});
  await deny(accept(b));
  await seed({[inv]:ticket('binh')});
  await ok(updateDoc(R(a,join),{status:'rejected',decidedAt:now()}));
  await deny(accept(b));
});

// An đề nghị Chi (đang là chủ biên) nhận album.
const offer='transfers/an';
const proposal={toUid:'chi',toJoin:stage,status:'pending',createdAt:now()};
function takeOver(db,{to='chi',from='an',role='editor',mark=true,roles=true}={}) {
  const batch=writeBatch(db);
  batch.update(doc(db,root),{ownerId:to});
  if(mark) batch.update(R(db,'transfers/'+from),{status:'accepted',decidedAt:now()});
  if(roles) {
    batch.update(R(db,'members/'+from),{role});
    batch.update(R(db,'members/'+to),{role:'owner'});
  }
  return batch.commit();
}
function close(db) { return updateDoc(doc(db,root),{state:'CLOSED',closedAt:now()}); }

test('D08 chủ đề nghị đích danh một thành viên, chỉ hai bên thấy',async()=>{
  await group();
  const a=as('an'), b=as('binh'), c=as('chi');
  await deny(setDoc(R(b,'transfers/binh'),proposal));
  await deny(setDoc(R(b,offer),proposal));
  await deny(setDoc(R(a,offer),{...proposal,toUid:'an',toJoin:t}));
  await deny(setDoc(R(a,offer),{...proposal,toJoin:k}));
  await deny(setDoc(R(a,offer),{...proposal,status:'accepted'}));
  await deny(setDoc(R(a,offer),{...proposal,createdAt:old}));
  await deny(setDoc(R(a,offer),{...proposal,note:'x'}));
  await ok(setDoc(R(a,offer),proposal));
  await ok(getDoc(R(a,offer)));
  const mine=(db,uid)=>getDocs(query(collection(db,root+'/transfers'),where('toUid','==',uid),where('status','==','pending')));
  await ok(mine(c,'chi'));
  await ok(mine(b,'binh'));
  await deny(mine(b,'chi'));
  await deny(getDoc(R(b,offer)));
  await deny(getDocs(collection(c,root+'/transfers')));
});
test('D08 chờ hay từ chối thì An vẫn là chủ, không ai tự phong',async()=>{
  await group();
  const a=as('an'), b=as('binh'), c=as('chi');
  await deny(takeOver(c));
  await deny(takeOver(c,{mark:false}));
  await ok(setDoc(R(a,offer),proposal));
  await deny(takeOver(b,{to:'binh'}));
  await deny(takeOver(a));
  await deny(takeOver(c,{mark:false}));
  await deny(takeOver(c,{roles:false}));
  await deny(takeOver(c,{role:'owner'}));
  await deny(updateDoc(R(c,offer),{status:'accepted',decidedAt:now()}));
  await deny(updateDoc(R(c,'members/chi'),{role:'owner'}));
  await deny(updateDoc(R(a,'members/an'),{active:false,endedAt:now()}));
  await deny(updateDoc(R(b,offer),{status:'declined',decidedAt:now()}));
  await ok(updateDoc(R(c,offer),{status:'declined',decidedAt:now()}));
  await deny(takeOver(c));
  await ok(updateDoc(doc(a,root),{title:'An vẫn là chủ'}));
});
test('D08 nhận xong mới chuyển, An mất quyền chủ và rời được',async()=>{
  await group();
  const a=as('an'), c=as('chi');
  await ok(setDoc(R(a,offer),proposal));
  await ok(takeOver(c));
  await deny(takeOver(c));
  const members=await ok(getDocs(collection(c,root+'/members')));
  const role=uid=>members.docs.find(d=>d.id===uid).data().role;
  if(role('chi')!=='owner' || role('an')!=='editor') throw Error('sai vai trò');
  await deny(updateDoc(doc(a,root),{title:'Cũ'}));
  await deny(setDoc(R(a,offer),proposal));
  await ok(updateDoc(doc(c,root),{title:'Mới'}));
  await ok(getDoc(R(c,'transfers/chi')));
  await ok(updateDoc(R(a,'members/an'),{active:false,endedAt:now()}));
  await deny(getDoc(doc(a,root)));
  await deny(updateDoc(R(c,'members/chi'),{active:false,endedAt:now()}));
});
test('D08 đề nghị hết hiệu lực khi huỷ, khi người nhận rời hoặc vào lại',async()=>{
  await group();
  const a=as('an'), c=as('chi');
  await ok(setDoc(R(a,offer),proposal));
  await ok(updateDoc(R(a,offer),{status:'cancelled',decidedAt:now()}));
  await deny(takeOver(c));
  await deny(updateDoc(R(c,offer),{status:'declined',decidedAt:now()}));
  await ok(setDoc(R(a,offer),proposal));
  await atTrip({'members/chi':{...seat(stage,'editor'),active:false,endedAt:old}});
  await deny(takeOver(c));
  await atTrip({'members/chi':seat(id,'contributor')});
  await deny(takeOver(c));
  await ok(setDoc(R(a,offer),{...proposal,toJoin:id}));
  await seed({'blocks/chi_an':{}});
  await deny(takeOver(c));
});
test('D08 lời mời của chủ cũ hết hiệu lực sau khi chuyển',async()=>{
  await group();
  await seed({'users/hoa':{displayName:'Hoa'}});
  const qr='tripInvites/'+'9'.repeat(64);
  await seed({[qr]:ticket()});
  const a=as('an'), c=as('chi'), h=as('hoa');
  await ok(setDoc(R(a,offer),proposal));
  await ok(takeOver(c));
  const ask=inviteId=>setDoc(R(h,'joinRequests/hoa'),{...pending,inviteId,joinId:id,requestedAt:now()});
  await deny(ask('9'.repeat(64)));
  await ok(setDoc(doc(c,'tripInvites/'+'8'.repeat(64)),{...ticket('',now()),ownerId:'chi'}));
  await ok(ask('8'.repeat(64)));
});
test('D08 đang khoá vẫn chuyển được, đã đóng thì không',async()=>{
  await group();
  const a=as('an'), c=as('chi');
  await ok(lock(a));
  await ok(setDoc(R(a,offer),proposal));
  await ok(takeOver(c));
  await ok(setDoc(R(c,'transfers/chi'),{...proposal,toUid:'an',toJoin:t}));
  await ok(close(c));
  await deny(takeOver(a,{to:'an',from:'chi'}));
  await deny(setDoc(R(c,'transfers/chi'),{...proposal,toUid:'an',toJoin:t}));
});
test('D08 chỉ chủ đóng, đóng là vĩnh viễn và khoá mọi ghi nhóm',async()=>{
  await group();
  const a=as('an'), b=as('binh'), c=as('chi'), d=as('dung');
  await deny(close(b));
  await deny(close(c));
  await deny(updateDoc(doc(a,root),{state:'CLOSED'}));
  await deny(updateDoc(doc(a,root),{state:'CLOSED',closedAt:now(),title:'x'}));
  await ok(setDoc(R(b,grant),access));
  await ok(close(a));
  await deny(close(a));
  await deny(reopen(a,k));
  await deny(lock(a));
  await deny(updateDoc(doc(a,root),{title:'x'}));
  await deny(setDoc(R(a,'stages/'+k),{...leg,createdAt:now()}));
  await deny(updateDoc(R(a,member),{role:'editor'}));
  await deny(setDoc(doc(a,'tripInvites/'+'7'.repeat(64)),ticket('',now())));
  await deny(setDoc(R(a,'tenures/'+j+'/historyRequests/'+k+'_'+stage),
    {recipient:'dung',recipientJoin:k,stageId:stage,createdAt:now()}));
  await atTrip({['uploads/'+t]:{uid:'binh',joinId:j,intakeId:t,stageId:stage}});
  await deny(submit(b,photos+'/'+t,{...picture,mediaId:t,publicId:picture.publicId.replace(id,t),
    previewUrl:picture.previewUrl.replace(id,t),submittedAt:now()}));
  // Vẫn xem được, tác giả vẫn rút quyền, rút ảnh và rời được.
  await ok(getDoc(R(d,photo)));
  await ok(deleteDoc(R(b,grant)));
  await deny(setDoc(R(b,grant),access));
  await ok(updateDoc(R(b,photo),{state:'withdrawn',previewUrl:''}));
  await ok(updateDoc(R(b,member),{active:false,endedAt:now()}));
});
test('D08 chỉ chủ tự tìm được album mình đang giữ để xử lý trước khi xoá tài khoản',async()=>{
  await group();
  const owned=(db,uid)=>getDocs(query(collection(db,'trips'),where('ownerId','==',uid)));
  const found=await ok(owned(as('an'),'an'));
  if(found.size!==1) throw Error('thiếu album');
  await ok(owned(as('binh'),'binh'));
  await deny(owned(as('binh'),'an'));
  await deny(getDocs(collection(as('an'),'trips')));
});

// ---------- 2c-2: bìa có phiên bản, bình chọn, quyền in ----------
const fresh = {...picture, submittedAt:Timestamp.fromMillis(Date.now()-30000)};
const print = n => 'covers/'+n+'/consents/PRINT';
const asked = {ownerId:'binh',mediaId:id,state:'PENDING',updatedAt:now()};
const vote = {mediaId:id,authorJoin:j,createdAt:now()};
const coverOf = uid => ({mediaId:id,authorJoin:j,authorId:'binh',by:uid,createdAt:old});
function choose(uid,n,change={}){
  const db=as(uid), b=writeBatch(db);
  b.update(doc(db,root),{cover:n});
  b.set(R(db,'covers/'+n),{...coverOf(uid),createdAt:now(),...change});
  return b.commit();
}
/** An chủ, Chi chủ biên, Bình góp tấm ảnh, Dũng người xem vào sau. Ai cũng xem được ảnh. */
async function choosing(cover=0){
  await group();
  await atTrip({[photo]:fresh});
  if(cover) await seed({[root]:{...album,cover},[root+'/covers/'+cover]:coverOf('an')});
}
test('D05 hai người cùng sửa bản 4: một người thành bản 5, người sau bị từ chối',async()=>{
  await choosing(4);
  await ok(choose('an',5));
  await deny(choose('chi',5));
  await ok(choose('chi',6));
  await ok(getDoc(R(as('an'),'covers/5')));
  await deny(updateDoc(R(as('an'),'covers/6'),{by:'an'}));
  await deny(deleteDoc(R(as('an'),'covers/6')));
});
test('D05 bìa và số bản phải ghi cùng lúc, không nhảy bản, không trỏ bừa',async()=>{
  await choosing();
  const c=as('chi');
  await deny(setDoc(R(c,'covers/1'),{...coverOf('chi'),createdAt:now()}));
  await deny(updateDoc(doc(c,root),{cover:1}));
  await deny(choose('chi',2));
  await deny(choose('chi',1,{authorId:'chi'}));
  await deny(choose('chi',1,{by:'an'}));
  await deny(choose('chi',1,{mediaId:k}));
  await deny(choose('chi',1,{previewUrl:'https://x'}));
  await deny(choose('binh',1));
  await deny(choose('dung',1));
  await ok(choose('chi',1));
  await deny(updateDoc(doc(c,root),{cover:0}));
});
test('D02 bìa và phiếu theo quyền xem ảnh: vào sau thì không thấy, được cấp thì thấy, rút là hết',async()=>{
  await choosing(1);
  await atTrip({[photo]:picture,['ballots/'+j]:{...vote,createdAt:old}});
  const d=as('dung');
  for(const path of ['covers/1','ballots/'+j,'covers/9']) await deny(getDoc(R(d,path)));
  for(const path of ['covers','ballots']) await deny(getDocs(collection(d,root+'/'+path)));
  await atTrip({[grant]:{...access,updatedAt:old}});
  for(const path of ['covers/1','ballots/'+j]) await ok(getDoc(R(d,path)));
  await seed({'blocks/binh_dung':{blockerId:'binh',blockedId:'dung'}});
  await deny(getDoc(R(d,'covers/1')));
  await ok(getDoc(R(as('chi'),'covers/1')));
  await atTrip({[photo]:{...picture,state:'withdrawn',previewUrl:''}});
  for(const uid of ['an','chi','binh']) await deny(getDoc(R(as(uid),'covers/1')));
});
test('D02 tác giả rời nhóm: bìa chỉ còn khi ảnh được chọn giữ',async()=>{
  await choosing(1);
  await atTrip({[member]:{...seat(j,'contributor'),active:false,endedAt:recent}});
  await deny(getDoc(R(as('an'),'covers/1')));
  await deny(getDoc(R(as('binh'),'covers/1')));
  await atTrip({[photo]:{...fresh,keepOnLeave:true}});
  await ok(getDoc(R(as('an'),'covers/1')));
});
test('D06 chủ biên vào sau vẫn chọn được ảnh cũ đã được cấp làm bìa',async()=>{
  await choosing(5);
  await atTrip({[photo]:picture,'members/chi':seat(stage,'editor',recent)});
  await deny(choose('chi',6));
  await deny(setDoc(R(as('chi'),'ballots/'+stage),vote));
  await atTrip({['tenures/'+stage+'/grants/'+id]:{...access,recipientId:'chi',updatedAt:old}});
  await ok(setDoc(R(as('chi'),'ballots/'+stage),vote));
  await ok(choose('chi',6));
});
test('D06 mỗi người một phiếu của mình, không bầu hộ, có phiếu không thành quyền in',async()=>{
  await choosing(1);
  const b=as('binh'), c=as('chi');
  await ok(setDoc(R(b,'ballots/'+j),vote));
  await ok(setDoc(R(c,'ballots/'+stage),vote));
  await ok(setDoc(R(c,'ballots/'+stage),vote));
  await ok(getDoc(R(as('an'),'ballots/'+stage)));
  await deny(setDoc(R(c,'ballots/'+j),vote));
  await deny(deleteDoc(R(c,'ballots/'+j)));
  await ok(setDoc(R(as('dung'),'ballots/'+k),vote));
  await deny(setDoc(R(b,'ballots/'+j),{...vote,mediaId:k}));
  await deny(setDoc(R(b,'ballots/'+j),{...vote,createdAt:old}));
  assert.equal((await getDoc(R(c,print(1)))).exists(),false);
  await ok(deleteDoc(R(b,'ballots/'+j)));
});
test('D06 chỉ chủ ảnh trả lời việc in, đúng bản bìa và đúng mục đích',async()=>{
  await choosing(1);
  const a=as('an'), b=as('binh'), c=as('chi'), d=as('dung');
  await deny(setDoc(R(c,print(1)),{...asked,state:'GRANTED'}));
  await deny(setDoc(R(c,print(1)),{...asked,ownerId:'chi'}));
  await deny(setDoc(R(c,'covers/1/consents/PUBLISH'),asked));
  await deny(setDoc(R(c,print(2)),asked));
  await deny(setDoc(R(d,print(1)),asked));
  assert.equal((await getDoc(R(b,print(1)))).exists(),false);
  await deny(getDoc(R(d,print(1))));
  await ok(setDoc(R(c,print(1)),asked));
  const reply=(db,state)=>updateDoc(R(db,print(1)),{state,updatedAt:now()});
  await deny(reply(a,'GRANTED'));
  await deny(reply(c,'GRANTED'));
  await deny(reply(b,'PENDING'));
  await deny(updateDoc(R(b,print(1)),{mediaId:k,updatedAt:now()}));
  await ok(reply(b,'DECLINED'));
  await deny(setDoc(R(c,print(1)),asked));
  await ok(reply(b,'GRANTED'));
  await ok(getDoc(R(a,print(1))));
  await ok(getDoc(R(b,print(1))));
  await deny(getDoc(R(d,print(1))));
  // Đổi bìa: đồng ý cho bản 1 không theo sang bản 2, và không xin lại được cho bản cũ.
  await ok(choose('chi',2));
  assert.equal((await getDoc(R(a,print(2)))).exists(),false);
  await ok(setDoc(R(c,print(2)),asked));
});
test('D08 đã đóng thì không chọn bìa, bầu hay xin in, chủ ảnh vẫn rút được kể cả khi đã rời',async()=>{
  await choosing(1);
  await atTrip({[print(1)]:{...asked,state:'GRANTED',updatedAt:old}});
  await seed({[root]:{...album,cover:1,state:'LOCKED'}});
  await ok(setDoc(R(as('binh'),'ballots/'+j),vote));
  await ok(choose('chi',2));
  await seed({[root]:{...album,cover:2,state:'CLOSED'}});
  await deny(choose('chi',3));
  await deny(setDoc(R(as('binh'),'ballots/'+j),vote));
  await deny(setDoc(R(as('chi'),print(2)),asked));
  await ok(getDoc(R(as('dung'),'covers/2')));
  await atTrip({[member]:{...seat(j,'contributor'),active:false,endedAt:recent}});
  const reply=state=>updateDoc(R(as('binh'),print(1)),{state,updatedAt:now()});
  await ok(reply('REVOKED'));
  await deny(reply('GRANTED'));
});

// ---------- Đợt 3: sách của nhóm ----------
const B = '66666666-6666-4666-8666-666666666666';
const book = 'books/'+B, ver = n => book+'/versions/'+n;
const head = {title:'Huế',template:3,templateVersion:1,version:1,final:0,recipients:[],createdAt:old,updatedAt:old};
const bookPage = uid => ({content:'{"title":"Huế"}',by:uid,at:old});
const wish = {bookId:B,title:'Huế',number:2,kind:'PHOTO',item:id,join:j,ownerId:'binh',purpose:'PRINT',
  page:'{"id":"p"}',paper:'SQUARE',recipients:[t,j,stage],state:'PENDING',updatedAt:now()};
const R1='printRequests/'+'a'.repeat(64), R2='printRequests/'+'b'.repeat(64);
function bind(uid,change={},first={}){
  const db=as(uid), b=writeBatch(db);
  b.set(R(db,book),{...head,createdAt:now(),updatedAt:now(),...change});
  b.set(R(db,ver(1)),{...bookPage(uid),at:now(),...first});
  return b.commit();
}
function edit(uid,n,change={},next={}){
  const db=as(uid), b=writeBatch(db);
  b.update(R(db,book),{version:n,updatedAt:now(),...change});
  b.set(R(db,ver(n)),{...bookPage(uid),at:now(),...next});
  return b.commit();
}
async function studio(version=1,change={}){
  await choosing();
  await atTrip({[book]:{...head,version,...change},[ver(1)]:bookPage('chi'),[ver(version)]:bookPage('chi')});
}
test('D05 sách: chỉ chủ và chủ biên tạo, hai người cùng sửa bản 4 thì người sau bị từ chối',async()=>{
  await choosing();
  await deny(bind('binh'));
  await deny(bind('dung'));
  await deny(bind('chi',{recipients:[j]}));
  await deny(bind('chi',{final:1}));
  await deny(bind('chi',{version:2}));
  await deny(bind('chi',{},{content:'x'.repeat(300001)}));
  await deny(setDoc(R(as('chi'),book),{...head,createdAt:now(),updatedAt:now()}));
  await ok(bind('chi'));
  await studio(4);
  await ok(edit('an',5,{title:'Huế 2'}));
  await deny(edit('chi',5));
  await deny(edit('chi',7));
  await deny(edit('binh',6));
  await ok(edit('chi',6));
  const c=as('chi');
  await deny(setDoc(R(c,ver(9)),{...bookPage('chi'),at:now()}));
  await deny(updateDoc(R(c,book),{version:7,updatedAt:now()}));
  await deny(updateDoc(R(c,ver(6)),{content:'khác'}));
  await deny(deleteDoc(R(c,ver(6))));
  await deny(edit('chi',7,{},{by:'an'}));
  await ok(getDocs(collection(c,root+'/books')));
});
test('B08 bản nháp chỉ người biên tập thấy, bản chốt chỉ người nhận thấy, người ngoài không thấy gì',async()=>{
  await studio(2);
  const b=as('binh'), c=as('chi'), d=as('dung'), x=as('nguoi-la');
  await seed({'users/nguoi-la':{displayName:'x'}});
  for(const db of [b,d,x]) for(const path of [book,ver(1),ver(2)]) await deny(getDoc(R(db,path)));
  await deny(updateDoc(R(c,book),{final:1,recipients:[t,j],updatedAt:now()}));
  await deny(updateDoc(R(b,book),{final:2,recipients:[j],updatedAt:now()}));
  await ok(updateDoc(R(c,book),{final:2,recipients:[t,j,stage],updatedAt:now()}));
  await ok(getDoc(R(b,book)));
  await ok(getDoc(R(b,ver(2))));
  await deny(getDoc(R(b,ver(1))));
  await ok(getDocs(query(collection(b,root+'/books'),where('recipients','array-contains',j))));
  await deny(getDocs(collection(b,root+'/books')));
  await deny(getDocs(query(collection(d,root+'/books'),where('recipients','array-contains',j))));
  for(const db of [d,x]) for(const path of [book,ver(2)]) await deny(getDoc(R(db,path)));
  await deny(getDocs(collection(x,root+'/printRequests')));
  // Rời nhóm là mất sách ngay, vào lại bằng lần vào khác cũng không tự có lại.
  await atTrip({[member]:{...seat(j,'contributor'),active:false,endedAt:recent}});
  await deny(getDoc(R(b,book)));
  await atTrip({[member]:seat(k,'contributor')});
  await deny(getDoc(R(b,ver(2))));
});
test('B05 chỉ tác giả trả lời, đúng ảnh của mình, chủ biên không trả lời thay',async()=>{
  await studio(2);
  const a=as('an'), b=as('binh'), c=as('chi'), d=as('dung');
  for(const bad of [{state:'GRANTED'},{ownerId:'chi'},{purpose:'PUBLISH'},{purpose:'EXTERNAL_SERVICE'},{item:k},
    {kind:'VOICE'},{updatedAt:old},{page:'x'.repeat(60001)},{extra:1}]) await deny(setDoc(R(c,R1),{...wish,...bad}));
  await deny(setDoc(R(b,R1),wish));
  await deny(setDoc(R(d,R1),wish));
  await ok(setDoc(R(c,R1),wish));
  await deny(setDoc(R(c,R1),wish));
  const reply=(db,state,more={})=>updateDoc(R(db,R1),{state,updatedAt:now(),...more});
  for(const db of [a,c,d]) await deny(reply(db,'GRANTED'));
  await deny(reply(b,'GRANTED',{page:'{"id":"khac"}'}));
  await deny(reply(b,'PENDING'));
  await ok(reply(b,'DECLINED'));
  await ok(reply(b,'GRANTED'));
  await ok(getDocs(query(collection(b,root+'/printRequests'),where('ownerId','==','binh'))));
  await deny(getDocs(query(collection(d,root+'/printRequests'),where('ownerId','==','binh'))));
  await deny(getDocs(query(collection(b,root+'/printRequests'),where('bookId','==',B))));
  await ok(getDocs(query(collection(a,root+'/printRequests'),where('bookId','==',B))));
  await deny(getDoc(R(d,R1)));
  await deny(deleteDoc(R(b,R1)));
});
test('B05 ảnh của chính người gửi được tính là đồng ý, ảnh đã rút thì không xin được',async()=>{
  await studio(2);
  const mine={...fresh,authorId:'chi',mediaId:k};
  await atTrip({['tenures/'+stage]:{uid:'chi',approvedAt:old},['tenures/'+stage+'/photos/'+k]:mine});
  const c=as('chi');
  await ok(setDoc(R(c,R1),{...wish,item:k,join:stage,ownerId:'chi',state:'GRANTED'}));
  await atTrip({[photo]:{...fresh,state:'withdrawn',previewUrl:''}});
  await deny(setDoc(R(c,R2),wish));
});
test('D06 câu kể: mỗi người một câu của mình, rời hoặc chặn nhau thì không đọc được',async()=>{
  await studio(2);
  const b=as('binh'), c=as('chi'), d=as('dung');
  const say={authorId:'binh',text:'Mưa cả ngày mà vui',updatedAt:now()};
  await deny(setDoc(R(b,'words/'+j),{...say,text:'x'.repeat(281)}));
  await deny(setDoc(R(b,'words/'+j),{...say,text:''}));
  await deny(setDoc(R(c,'words/'+j),say));
  await deny(setDoc(R(d,'words/'+j),{...say,authorId:'dung'}));
  await ok(setDoc(R(b,'words/'+j),say));
  await ok(setDoc(R(b,'words/'+j),{...say,text:'Mưa'}));
  await ok(getDoc(R(c,'words/'+j)));
  await ok(getDoc(R(d,'words/'+j)));
  await ok(setDoc(R(c,R1),{...wish,kind:'WORD',item:j}));
  await deny(setDoc(R(c,R2),{...wish,kind:'WORD',item:j,ownerId:'an'}));
  await seed({'blocks/binh_dung':{blockerId:'binh',blockedId:'dung'}});
  await deny(getDoc(R(d,'words/'+j)));
  await deny(deleteDoc(R(c,'words/'+j)));
  await ok(deleteDoc(R(b,'words/'+j)));
  await atTrip({['words/'+j]:{...say,updatedAt:old},[member]:{...seat(j,'contributor'),active:false,endedAt:recent}});
  await deny(getDoc(R(c,'words/'+j)));
});
test('D08 đã đóng: vẫn xem sách, không sửa, không xin; tác giả vẫn từ chối và rút, kể cả khi đã rời',async()=>{
  await studio(2,{final:2,recipients:[t,j,stage]});
  await atTrip({[R1]:{...wish,state:'GRANTED',updatedAt:old}});
  await seed({[root]:{...album,state:'CLOSED'}});
  const b=as('binh'), c=as('chi');
  await ok(getDoc(R(b,ver(2))));
  await deny(edit('chi',3));
  await deny(bind('an'));
  await deny(updateDoc(R(c,book),{final:2,recipients:[j],updatedAt:now()}));
  await deny(setDoc(R(c,R2),wish));
  await deny(setDoc(R(b,'words/'+j),{authorId:'binh',text:'x',updatedAt:now()}));
  await atTrip({[member]:{...seat(j,'contributor'),active:false,endedAt:recent}});
  await ok(updateDoc(R(b,R1),{state:'REVOKED',updatedAt:now()}));
  await deny(updateDoc(R(b,R1),{state:'GRANTED',updatedAt:now()}));
});
test('B05 đúng giao dịch app gửi: đọc yêu cầu chưa có rồi mới tạo, đọc số bản rồi mới lưu',async()=>{
  await studio(2);
  const c=as('chi');
  const send=()=>runTransaction(c,async tx=>{ if(!(await tx.get(R(c,R1))).exists()) tx.set(R(c,R1),wish); });
  await ok(send());
  await ok(send());
  await ok(runTransaction(c,async tx=>{
    const n=(await tx.get(R(c,book))).data().version+1;
    tx.update(R(c,book),{title:'Huế',template:3,templateVersion:1,version:n,updatedAt:now()});
    tx.set(R(c,ver(n)),{...bookPage('chi'),at:now()});
  }));
  await ok(getDocs(query(collection(c,root+'/printRequests'),where('bookId','==',B))));
});

// ----- Album chung 16/12: hạn lời mời và lựa chọn ảnh cũ -----
const key='a'.repeat(64), day=86400000;
const later=ms=>Timestamp.fromMillis(Date.now()+ms);
test('D01 mã có hạn: chủ chọn tối đa 30 ngày, không đặt hạn quá khứ, không sửa hạn',async()=>{
  await setup();
  const a=as('an');
  let n=0;
  const make=extra=>{ const ref=doc(a,'tripInvites/'+(++n).toString(16).padStart(64,'0'));
    return [ref,setDoc(ref,{...ticket('',now()),...extra})]; };
  await deny(make({expiresAt:later(-1000)})[1]);
  await deny(make({expiresAt:later(31*day)})[1]);
  await deny(make({expiresAt:'mãi mãi'})[1]);
  await deny(make({expiresAt:null})[1]);
  await ok(make({})[1]);
  await ok(make({expiresAt:later(day)})[1]);
  const [ref,write]=make({expiresAt:later(30*day-60000)});
  await ok(write);
  await deny(updateDoc(ref,{expiresAt:later(2*day)}));
  await deny(updateDoc(ref,{revoked:true,expiresAt:later(2*day)}));
  await deny(updateDoc(doc(as('binh'),ref.path),{revoked:true}));
  await ok(updateDoc(ref,{revoked:true}));
});
test('D01 vào thẳng chỉ khi mã còn hạn và chưa thu hồi, mã cũ không có hạn tính 24 giờ',async()=>{
  await setup();
  const b=as('binh'), past=later(-3*day);
  for(const bad of [ticket('',later(-day-1000)),{...ticket('',past),expiresAt:later(-1000)},
    {...ticket('',past),expiresAt:later(day),revoked:true}]) {
    await seed({[inv]:bad});
    await deny(enter(b,'binh',key,j));
    await deny(setDoc(R(b,join),{...pending,requestedAt:now()}));
  }
  await seed({[inv]:{...ticket('',past),expiresAt:later(day)}});
  await ok(enter(b,'binh',key,j));
});
test('D01 bị chủ xoá rồi thì mã cũ còn hạn cũng không vào lại được',async()=>{
  await setup();
  const b=as('binh'), other='66666666-6666-4666-8666-666666666666';
  await seed({[inv]:{...ticket(),expiresAt:later(7*day)}});
  await ok(enter(b,'binh',key,j));
  await ok(updateDoc(R(as('an'),member),{active:false,endedAt:now()}));
  await deny(enter(b,'binh',key,other));
});
function create(db,extra={}) {
  const b=writeBatch(db);
  b.set(doc(db,root),{...album,createdAt:now(),...extra});
  b.set(R(db,'members/an'),seat(t,'owner',now()));
  b.set(R(db,'tenures/'+t),{uid:'an',approvedAt:now()});
  b.set(doc(db,'tripUsers/an/trips/'+t),{tripId:t});
  return b.commit();
}
test('D02 lựa chọn ảnh cũ chỉ đặt lúc tạo album, không đổi được',async()=>{
  const a=as('an');
  await deny(create(a,{openHistory:'có'}));
  await ok(create(a,{openHistory:false}));
  await deny(updateDoc(doc(a,root),{openHistory:true}));
  await deny(updateDoc(doc(a,root),{title:'Huế 2',openHistory:true}));
  await env.clearFirestore();
  await seed({'users/an':{displayName:'an'}});
  await ok(create(a,{openHistory:true}));
  await deny(updateDoc(doc(a,root),{openHistory:false}));
});
test('D02 album mở ảnh cũ: người vào sau thấy ảnh, địa điểm và bìa cũ, vẫn tôn trọng chặn và rút',async()=>{
  await group();
  await seed({[root]:{...album,openHistory:true,cover:1}});
  await atTrip({['stages/'+stage+'/details/place']:{place:'Huế',createdAt:old},
    'covers/1':{mediaId:id,authorJoin:j,authorId:'binh',by:'an',createdAt:old},
    ['ballots/'+j]:{mediaId:id,authorJoin:j,createdAt:old}});
  const d=as('dung');
  const list=()=>getDocs(query(collection(d,root+'/'+photos),where('state','==','active'),
    orderBy('submittedAt','desc'),limit(61)));
  await ok(getDoc(R(d,photo)));
  assert.equal((await ok(list())).size,1);
  await ok(getDoc(R(d,'stages/'+stage+'/details/place')));
  await ok(getDoc(R(d,'covers/1')));
  await ok(getDoc(R(d,'ballots/'+j)));
  await seed({'blocks/dung_binh':{}});
  await deny(getDoc(R(d,photo)));
  await deny(getDoc(R(d,'covers/1')));
  await env.withSecurityRulesDisabled(ctx=>deleteDoc(doc(ctx.firestore(),'blocks/dung_binh')));
  await atTrip({[photo]:{...picture,state:'withdrawn',previewUrl:''}});
  await deny(getDoc(R(d,photo)));
  await deny(getDoc(R(d,'covers/1')));
});
test('D02 album không mở ảnh cũ, kể cả album cũ chưa có cờ, giữ mốc vào nhóm',async()=>{
  await group();
  await atTrip({['stages/'+stage+'/details/place']:{place:'Huế',createdAt:old},
    'covers/1':{mediaId:id,authorJoin:j,authorId:'binh',by:'an',createdAt:old}});
  const d=as('dung');
  for(const trip of [{...album,cover:1},{...album,cover:1,openHistory:false}]) {
    await seed({[root]:trip});
    await deny(getDoc(R(d,photo)));
    await deny(getDocs(query(collection(d,root+'/'+photos),where('state','==','active'))));
    await deny(getDoc(R(d,'stages/'+stage+'/details/place')));
    await deny(getDoc(R(d,'covers/1')));
  }
});
test('D04 người còn mang vai trò Người xem cũ vẫn góp ảnh, bầu bìa và viết câu kể',async()=>{
  await group();
  const d=as('dung'), path='tenures/'+k+'/photos/'+t;
  await atTrip({['uploads/'+t]:{uid:'dung',joinId:k,intakeId:t,stageId:stage}});
  await ok(submit(d,path,{...picture,authorId:'dung',mediaId:t,publicId:picture.publicId.replace(id,t),
    previewUrl:picture.previewUrl.replace(id,t),submittedAt:now()},'dung',k));
  await ok(setDoc(R(d,'ballots/'+k),{mediaId:t,authorJoin:k,createdAt:now()}));
  await ok(setDoc(R(d,'words/'+k),{authorId:'dung',text:'Vui',updatedAt:now()}));
});
