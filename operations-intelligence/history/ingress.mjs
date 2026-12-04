// Internal authenticated ingress for the dedicated Operations D1 binding.
// No public reads; enabled only after operator installs two independent secrets.
import {validateWindow} from './features.mjs';
import {insertWindow} from './store.mjs';
const enc=new TextEncoder();
const PATH='/v1/windows',MAX_BYTES=8192,MAX_AGE=300000;
const b64=bytes=>btoa(String.fromCharCode(...bytes)).replaceAll('+','-').replaceAll('/','_').replace(/=+$/,'');
const un64=s=>{if(typeof s!=='string'||!/^[A-Za-z0-9_-]+$/.test(s))throw Error('Invalid encoding');return Uint8Array.from(atob(s.replaceAll('-','+').replaceAll('_','/').padEnd(Math.ceil(s.length/4)*4,'=')),c=>c.charCodeAt(0));};
async function hmacKey(s){const bytes=un64(s);if(bytes.length!==32)throw Error('32 byte HMAC key required');return crypto.subtle.importKey('raw',bytes,{name:'HMAC',hash:'SHA-256'},false,['sign','verify']);}
function message(timestamp,body){return enc.encode(timestamp+'\nPOST\n'+PATH+'\n'+body);}
export async function signedWindow(w,keyMaterial,now=Date.now()){
  validateWindow(w);
  const body=JSON.stringify({schemaVersion:w.schemaVersion,windowStart:w.windowStart,observedAt:w.observedAt,featureCount:w.featureCount,values:w.values,mask:w.mask});
  const timestamp=String(now);const signature=b64(new Uint8Array(await crypto.subtle.sign('HMAC',await hmacKey(keyMaterial),message(timestamp,body))));
  return {method:'POST',redirect:'error',headers:{'Content-Type':'application/json','X-Operations-Time':timestamp,'X-Operations-Signature':signature},body};
}
async function limitedBody(request){
  const claimed=request.headers.get('Content-Length');
  if(claimed&&(!/^\d+$/.test(claimed)||Number(claimed)>MAX_BYTES))throw Error('size');
  const reader=request.body?.getReader();if(!reader)throw Error('body');
  const parts=[];let length=0;while(true){const {done,value}=await reader.read();if(done)break;length+=value.length;if(length>MAX_BYTES){await reader.cancel();throw Error('size');}parts.push(value);}
  const bytes=new Uint8Array(length);let offset=0;for(const part of parts){bytes.set(part,offset);offset+=part.length;}
  return new TextDecoder('utf-8',{fatal:true}).decode(bytes);
}
const reply=(status,result)=>Response.json(result,{status,headers:{'Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff'}});
export function createHistoryIngress({clock=Date.now,store=insertWindow}={}){
  return async function fetch(request,env){
    if(new URL(request.url).pathname!==PATH)return reply(404,{error:'not_found'});
    if(request.method!=='POST')return reply(405,{error:'method_not_allowed'});
    if(env.OPERATIONS_HISTORY_ENABLED!=='true'||!env.OPERATIONS_DB||!env.OPERATIONS_HISTORY_AES_KEY||!env.OPERATIONS_HISTORY_HMAC_KEY||!env.OPERATIONS_HISTORY_KEY_ID)return reply(503,{error:'not_configured'});
    const timestamp=request.headers.get('X-Operations-Time')||'',signature=request.headers.get('X-Operations-Signature')||'';
    const now=clock();if(!/^\d{13}$/.test(timestamp)||Math.abs(now-Number(timestamp))>MAX_AGE||!/^[A-Za-z0-9_-]{43}$/.test(signature))return reply(401,{error:'unauthorized'});
    let body;try{body=await limitedBody(request);}catch{return reply(400,{error:'invalid_body'});}
    try{if(!await crypto.subtle.verify('HMAC',await hmacKey(env.OPERATIONS_HISTORY_HMAC_KEY),un64(signature),message(timestamp,body)))return reply(401,{error:'unauthorized'});}
    catch{return reply(401,{error:'unauthorized'});}
    let w;try{w=validateWindow(JSON.parse(body));if(w.observedAt>now||now-w.observedAt>MAX_AGE)throw Error('stale');}catch{return reply(400,{error:'invalid_window'});}
    try{const r=await store(env.OPERATIONS_DB,w,{keyMaterial:env.OPERATIONS_HISTORY_AES_KEY,keyId:env.OPERATIONS_HISTORY_KEY_ID});return reply(r.inserted?201:200,{inserted:r.inserted,windowStart:r.windowStart});}
    catch{return reply(503,{error:'storage_unavailable'});}
  };
}
export default {fetch:createHistoryIngress()};
