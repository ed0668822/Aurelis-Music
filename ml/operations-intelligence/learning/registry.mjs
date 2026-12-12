import {createHash} from 'node:crypto';
const digest=x=>typeof x==='string'&&/^[a-f0-9]{64}$/.test(x);
export function createD1Registry(db){
 if(!db?.prepare)throw Error('Isolated D1 binding required');
 return {
  async getActive(){
   const r=await db.prepare('SELECT sha256,previous_sha256,review_id,activated_at_ms FROM operations_model_active WHERE id=1').first();
   if(!r)throw Error('Registry schema missing');
   return r.sha256?{sha256:r.sha256,previousSha256:r.previous_sha256,reviewId:r.review_id,activatedAt:r.activated_at_ms}:null;
  },
  async putImmutable(sha,artifact){
   if(!digest(sha)||typeof artifact?.manifestBytes!=='string'||Buffer.byteLength(artifact.manifestBytes)>2000000||createHash('sha256').update(artifact.manifestBytes).digest('hex')!==sha||!/^[A-Za-z0-9_-]{86}$/.test(artifact.signature||''))throw Error('Invalid immutable artifact');
   const r=await db.prepare('INSERT OR IGNORE INTO operations_model_artifacts(sha256,manifest,signature,created_at_ms) VALUES(?,?,?,?)').bind(sha,artifact.manifestBytes,artifact.signature,Date.now()).run();
   if(!r.success)throw Error('Artifact storage failed');
   const prior=await this.getImmutable(sha);if(!prior||prior.manifestBytes!==artifact.manifestBytes||prior.signature!==artifact.signature)throw Error('Immutable artifact conflict');
  },
  async getImmutable(sha){
   if(!digest(sha))throw Error('Invalid artifact hash');
   const r=await db.prepare('SELECT manifest,signature FROM operations_model_artifacts WHERE sha256=?').bind(sha).first();
   return r?{manifestBytes:r.manifest,signature:r.signature}:null;
  },
  async compareAndSwap(expected,next){
   if((expected!==null&&!digest(expected))||!digest(next?.sha256)||(next.previousSha256!==null&&!digest(next.previousSha256))||next.previousSha256!==expected||typeof next.reviewId!=='string'||!next.reviewId.trim()||!Number.isSafeInteger(next.activatedAt))throw Error('Invalid activation');
   const r=await db.prepare('UPDATE operations_model_active SET sha256=?,previous_sha256=?,review_id=?,activated_at_ms=? WHERE id=1 AND sha256 IS ? AND EXISTS (SELECT 1 FROM operations_model_artifacts WHERE sha256=?)').bind(next.sha256,next.previousSha256,next.reviewId,next.activatedAt,expected,next.sha256).run();
   if(!r.success)throw Error('Registry update failed');return r.meta?.changes===1;
  }
 };
}
export async function loadActiveArtifact(registry){
 const active=await registry.getActive();if(!active)return null;
 const artifact=await registry.getImmutable(active.sha256);
 if(!artifact||createHash('sha256').update(artifact.manifestBytes).digest('hex')!==active.sha256)throw Error('Active artifact mismatch');
 return artifact;
}
export async function historyReadiness(db,{now=Date.now(),afterApprovedAt=0}={}){
 if(!db?.prepare||!Number.isSafeInteger(now)||!Number.isSafeInteger(afterApprovedAt)||afterApprovedAt<0||afterApprovedAt>now)throw Error('Invalid readiness bounds');
 const after=Math.max(0,Math.floor(now/300000)*300000-8640*300000);
 const r=await db.prepare('SELECT COUNT(*) AS windows, MIN(window_start_ms) AS oldest, MAX(window_start_ms) AS newest, AVG(feature_count)/40.0 AS coverage, SUM(CASE WHEN observed_at_ms>? THEN 1 ELSE 0 END) AS new_windows FROM operations_windows_v1 WHERE window_start_ms>=? AND window_start_ms<?').bind(afterApprovedAt,after,Math.floor(now/300000)*300000).first();
 return {windows:r?.windows??0,spanSlots:r?.windows?Math.floor((r.newest-r.oldest)/300000)+1:0,coverage:r?.coverage??0,newWindows:r?.new_windows??0};
}
