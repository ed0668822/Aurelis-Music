import assert from 'node:assert/strict';
import {FEATURE_NAMES,makeWindow,validateWindow} from './features.mjs';
import {sealWindow,openWindow,insertWindow,readWindows} from './store.mjs';
const now=1796313600000,stamp=new Date(now).toISOString();
const report={observedAt:stamp,results:[{name:'cpu',platform:'render',state:'available',data:{value:0,observedAt:stamp}},{name:'deployments',platform:'vercel',state:'available',data:{ready:2,failed:0}}],
 operational:{observedAt:stamp,results:[{name:'presence.aggregate',state:'available',data:{asOf:stamp,activeSessions:3,historicalInstallationsEstimate:100,historicalInstallationsComplete:false,apkDownloadsStale:true,apkDownloads:20}},{name:'rooms.cloudflare',state:'available',data:{activeRooms:0,connectedMembers:0}}]}};
const w=makeWindow(report,now);assert.equal(FEATURE_NAMES.length,40);assert.equal(new Set(FEATURE_NAMES).size,40);assert.equal(w.values.length,40);assert.equal(w.values[0],3);assert.equal(w.values[5],null);assert.equal(w.values[6],null);assert.equal(w.values[17],0);assert.equal(w.values[23],0);assert.equal(w.values[35],2);assert.equal(w.values[36],0);validateWindow(w);
assert.throws(()=>makeWindow(report,now+3600000));assert.throws(()=>validateWindow({...w,mask:w.mask.map(()=>1)}));
const keyMaterial='AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA',keyId='test-v1';
const sealed=await sealWindow(w,{keyMaterial,keyId}),again=await sealWindow(w,{keyMaterial,keyId});assert.notEqual(sealed.nonce,again.nonce);assert.ok(!sealed.ciphertext.includes('activeSessions'));
const row=r=>({window_start_ms:r.windowStart,observed_at_ms:r.observedAt,schema_version:r.schemaVersion,feature_count:r.featureCount,key_id:r.keyId,nonce:r.nonce,ciphertext:r.ciphertext});
const opened=await openWindow(row(sealed),keyMaterial);assert.deepEqual(opened.values,w.values);assert.deepEqual(opened.mask,w.mask);
await assert.rejects(openWindow({...row(sealed),feature_count:w.featureCount+1},keyMaterial));
await assert.rejects(openWindow(row(sealed),'BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB'));
let stored=null;const db={prepare(sql){return {bind(...args){return {async run(){assert.match(sql,/INSERT OR IGNORE/);if(stored)return {success:true,meta:{changes:0}};stored={window_start_ms:args[0],observed_at_ms:args[1],schema_version:args[2],feature_count:args[3],key_id:args[4],nonce:args[5],ciphertext:args[6]};return {success:true,meta:{changes:1}};},async all(){assert.match(sql,/LIMIT/);return {success:true,results:stored?[stored]:[]};}};}};}};
assert.equal((await insertWindow(db,w,{keyMaterial,keyId})).inserted,true);assert.equal((await insertWindow(db,w,{keyMaterial,keyId})).inserted,false);
assert.deepEqual((await readWindows(db,{after:0,before:now,resolveKey:async()=>keyMaterial}))[0].values,w.values);
await assert.rejects(readWindows(db,{limit:289,resolveKey:()=>keyMaterial}));
console.log('40 features, missingness, AES-256-GCM tamper rejection, idempotency and bounded reads passed');
