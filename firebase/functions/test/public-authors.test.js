import assert from 'node:assert/strict';
import { test } from 'node:test';
import { createFakeFirestore } from './fake-firestore.js';
import { createPublicAuthorsHandler } from '../src/public-authors.js';

const post = (authorId, publicVisibleAt, extra = {}) => ({
  authorId, publicVisibleAt, status: 'active', audience: 'public', ...extra
});
const body = { cutoff: 2000, limit: 3 };

function fixture() {
  const { db, queries, hooks } = createFakeFirestore({
    'feedExclusions/user_x': { users: ['user','x'] },
    'blocks/user_y': { blockerId: 'user', blockedId: 'y' },
    'blocks/z_user': { blockerId: 'z', blockedId: 'user' },
    'posts/1': post('x', 998),
    'posts/2': post('y', 997),
    'posts/3': post('z', 996),
    'posts/4': post('a', 995, {provinceCode:'dn'}),
    'posts/5': post('b', 994, {wardCode:'ward'}),
    'posts/6': post('a', 993),
    'posts/7': post('user', 992, {landmarkId:'vm_1'}),
    'posts/8': post('future', 1001),
    'posts/9': post('hidden', 999, {status:'hidden'}),
    'posts/10': post('friend', 999, {audience:'friends'}),
    'posts/11': post('direct', 999, {audience:'direct'})
  });
  const handle = createPublicAuthorsHandler({
    db, now: () => 1000,
    verifyIdToken: async uid => ({uid, email_verified: uid !== 'unverified'})
  });
  const call = (data = body, extra = {}) => handle({method:'POST',authorization:'Bearer user',body:data,...extra});
  return {db, queries, hooks, call};
}

test('verified users only; unknown keys, partial filters, nonintegral limit or cutoff rejected before reads', async () => {
  const {call, queries} = fixture();
  assert.equal((await call(body,{method:'GET'})).status,405);
  assert.equal((await call(body,{authorization:null})).status,401);
  assert.equal((await call(body,{authorization:'Bearer unverified'})).status,403);
  for (const fields of [{authorId:'x'}, {field:'authorId',value:'x'}, {field:'wardCode'}, {value:'dn'},
    {limit:0},{limit:2001},{limit:2.5},{cutoff:-1},{cutoff:2.2}]) {
    assert.equal((await call({...body,...fields})).status,400);
  }
  assert.equal(queries.length,0);
});

test('counts posts after all block checks, clamps future cutoff, deduplicates authors in order, sends no content', async () => {
  const {call, queries, hooks} = fixture();
  const projections=[];
  hooks.queryRead = (scope, fields, size) => {
    if (scope === 'collection:posts') projections.push({fields,size});
  };
  assert.deepEqual(await call(), {status:200,body:{authors:['a','b'],postIds:['4','5','6']}});
  assert.deepEqual(projections,[{fields:['authorId'],size:3},{fields:['authorId'],size:6}]);
  assert.ok(!queries.some(q => q.scope==='collection:users'));
});

test('supports each region filter, past cutoffs and empty results', async () => {
  const {call} = fixture();
  for (const [field,value,author,id] of [['provinceCode','dn','a','4'],['wardCode','ward','b','5'],['landmarkId','vm_1','user','7']]) {
    assert.deepEqual((await call({...body,field,value})).body,{authors:[author],postIds:[id]});
  }
  assert.deepEqual((await call({...body,cutoff:994})).body,{authors:['b','a','user'],postIds:['5','6','7']});
  assert.deepEqual((await call({...body,cutoff:991})).body,{authors:[],postIds:[]});
});

test('rate limits requested posts independently of actual result size', async () => {
  const {call} = fixture();
  for(let i=0;i<5;i++) assert.equal((await call({...body,limit:2000})).status,200);
  assert.equal((await call()).status,429);
});

test('fails closed on an inaccessible block list', async () => {
  const {call,db} = fixture();
  const collection = db.collection;
  db.collection = key => {
    if (key==='blocks') throw Error('read failed');
    return collection(key);
  };
  assert.deepEqual(await call(), {status:503,body:{error:'query_failed'}});
});

test('post ids follow the same newest-first window as the authors and skip excluded authors', async () => {
  const {call} = fixture();
  // Future cutoff is clamped to the relay clock (1000): post 8 (1001) stays hidden even if the phone is ahead.
  const result = await call({cutoff: 5000, limit: 4});
  assert.deepEqual(result.body, {authors:['a','b','user'], postIds:['4','5','6','7']});
});

test('stops expanding once the scan reaches maxScanSize even if exclusions consumed the page', async () => {
  const { db, hooks } = createFakeFirestore({
    'blocks/user_x': { blockerId: 'user', blockedId: 'x' },
    'posts/1': post('x', 998),
    'posts/2': post('x', 997),
    'posts/3': post('x', 996),
    'posts/4': post('x', 995),
    'posts/5': post('a', 994)
  });
  const sizes = [];
  hooks.queryRead = (scope, _fields, size) => {
    if (scope === 'collection:posts') sizes.push(size);
  };
  const handle = createPublicAuthorsHandler({
    db, now: () => 1000, maxScanSize: 4,
    verifyIdToken: async uid => ({ uid, email_verified: true })
  });
  const res = await handle({ method: 'POST', authorization: 'Bearer user', body: { cutoff: 2000, limit: 2 } });
  assert.deepEqual(res, { status: 200, body: { authors: [], postIds: [] } });
  assert.deepEqual(sizes, [2, 4]);
});
