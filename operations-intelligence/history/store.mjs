import {validateWindow} from './features.mjs';
const enc=new TextEncoder(),dec=new TextDecoder('utf-8',{fatal:true});
const b64=bytes=>btoa(String.fromCharCode(...bytes)).replaceAll('+','-').replaceAll('/','_').replace(/=+$/,'');
const un64=s=>{if(typeof s!=='string'||!/^[A-Za-z0-9_-]+$/.test(s))throw Error('Invalid encoding');return Uint8Array.from(atob(s.replaceAll('-','+').replaceAll('_','/').padEnd(Math.ceil(s.length/4)*4,'=')),c=>c.charCodeAt(0));};
const aad=w=>enc.encode(JSON.stringify([w.windowStart,w.observedAt,w.schemaVersion,w.featureCount,w.keyId]));
async function key(raw){const bytes=un64(raw);if(bytes.length!==32)throw Error('AES-256 key required');return crypto.subtle.importKey('raw',bytes,'AES-GCM',false,['encrypt','decrypt']);}
export async function sealWindow(w,{keyMaterial,keyId}){
  validateWindow(w);if(!/^[A-Za-z0-9_-]{1,64}$/.test(keyId||''))throw Error('Invalid key ID');
  const meta={windowStart:w.windowStart,observedAt:w.observedAt,schemaVersion:1,featureCount:w.featureCount,keyId};
  const nonce=crypto.getRandomValues(new Uint8Array(12));
  const cipher=await crypto.subtle.encrypt({name:'AES-GCM',iv:nonce,additionalData:aad(meta),tagLength:128},await key(keyMaterial),enc.encode(JSON.stringify({values:w.values,mask:w.mask})));
  return {...meta,nonce:b64(nonce),ciphertext:b64(new Uint8Array(cipher))};
}
export async function openWindow(r,keyMaterial){
  const meta={windowStart:r.window_start_ms,observedAt:r.observed_at_ms,schemaVersion:r.schema_version,featureCount:r.feature_count,keyId:r.key_id};
  const nonce=un64(r.nonce);if(nonce.length!==12)throw Error('Invalid nonce');
  const plain=await crypto.subtle.decrypt({name:'AES-GCM',iv:nonce,additionalData:aad(meta),tagLength:128},await key(keyMaterial),un64(r.ciphertext));
  const p=JSON.parse(dec.decode(plain));return validateWindow({...meta,values:p.values,mask:p.mask});
}
// D1 binding only: never use the read-only platform API token to write.
export async function insertWindow(db,w,keys){
  if(!db?.prepare)throw Error('D1 binding unavailable');
  const r=await sealWindow(w,keys);
  const result=await db.prepare('INSERT OR IGNORE INTO operations_windows_v1(window_start_ms,observed_at_ms,schema_version,feature_count,key_id,nonce,ciphertext) VALUES(?,?,?,?,?,?,?)').bind(r.windowStart,r.observedAt,r.schemaVersion,r.featureCount,r.keyId,r.nonce,r.ciphertext).run();
  if(!result.success)throw Error('D1 insert failed');
  return {inserted:result.meta?.changes===1,windowStart:r.windowStart};
}
export async function readWindows(db,{after=0,before=Date.now(),limit=288,resolveKey}={}){
  if(!Number.isSafeInteger(after)||!Number.isSafeInteger(before)||after<0||before<=after||!Number.isInteger(limit)||limit<1||limit>288||typeof resolveKey!=='function')throw Error('Invalid read bounds');
  const r=await db.prepare('SELECT * FROM operations_windows_v1 WHERE window_start_ms >= ? AND window_start_ms < ? ORDER BY window_start_ms ASC LIMIT ?').bind(after,before,limit).all();
  if(!r.success||!Array.isArray(r.results))throw Error('D1 read failed');
  return Promise.all(r.results.map(async row=>openWindow(row,await resolveKey(row.key_id))));
}
