import { DurableObject } from 'cloudflare:workers';
import { Buffer } from 'node:buffer';
import { Party, check, identity, send } from './party.mjs';
import {metricsAuthStatus} from './admin-metrics.mjs';

const origin = 'https://rooms.aurelis-together.workers.dev';
// Conservative admission threshold, not a Cloudflare platform quota.
const ROOM_LIMIT = 40;
const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const json = (body, status=200) => Response.json(body,{status,headers:{'Cache-Control':'no-store'}});
const bearer = req => /^Bearer ([\w-]+)$/.exec(req.headers.get('Authorization') || '')?.[1];
const to64 = bytes => Buffer.from(bytes).toString('base64');
const from64 = s => Buffer.from(s,'base64');
function code() {
  const bytes = crypto.getRandomValues(new Uint8Array(5));
  return '0'+Array.from(bytes,b=>alphabet[b & 31]).join('');
}
async function body(req) {
  const reader=req.body?.getReader(); check(reader,'invalid_body');
  let size=0, chunks=[];
  try { while(true) { const {done,value}=await reader.read(); if(done)break;
    size+=value.length; check(size<=16384,'body_too_large',413); chunks.push(value); }
  } finally { await reader.cancel().catch(()=>{}); }
  return JSON.parse(Buffer.concat(chunks));
}
export default {
  async fetch(req, env) {
    const url=new URL(req.url);
    if(url.pathname==='/healthz') return env.ROOMS.get(env.ROOMS.idFromName('rooms-v1')).fetch(req);
    return env.ROOMS.get(env.ROOMS.idFromName('rooms-v1')).fetch(req);
  }
};
export class RoomCoordinator extends DurableObject {
  constructor(ctx,env) {
    super(ctx,env); this.ctx=ctx; this.env=env; this.rooms=new Map(); this.tail=Promise.resolve(); this.sockets=new Map();
    this.ready=ctx.blockConcurrencyWhile(async()=>{
      this.key=await crypto.subtle.importKey('raw',from64(env.ROOM_STORAGE_KEY),'AES-GCM',false,['encrypt','decrypt']);
      for(const [key,value] of await ctx.storage.list({prefix:'room:'})) {
        const data=JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({name:'AES-GCM',iv:from64(value.iv),additionalData:new TextEncoder().encode(key)},this.key,from64(value.data))));
        const p=new Party(data.code,{maxMembers:data.capacity},origin);
        Object.assign(p,{createdAtMs:data.createdAtMs,hostOnlyControl:data.hostOnlyControl,queue:data.queue,playback:data.playback,blocked:new Map(data.blocked)});
        for(const s of data.slots) { s.avatar=s.avatar?from64(s.avatar):null; s.ws=null; s.you.connected=false; p.slots.set(s.token,s); }
        this.rooms.set(p.code,p);
      }
      for(const ws of ctx.getWebSockets()) {
        const a=ws.deserializeAttachment(); const p=this.rooms.get(a?.code), s=p?.slots.get(a?.token);
        if(!s) { ws.close(4401,'expired'); continue; }
        if(s.ws) { ws.close(1008,'duplicate'); continue; }
        s.you.connected=true; s.you.lastSeenMs=Math.max(s.you.lastSeenMs,a.lastSeenMs||0);
        s.ws=this.adapter(ws); this.sockets.set(ws,s.ws);
      }
    });
  }
  adapter(ws) {
    return {raw:ws,get readyState(){return ws.readyState},bufferedAmount:0,send:x=>ws.send(x),close:()=>ws.close(1000,'closed'),terminate:()=>ws.close(1011,'closed')};
  }
  serial(fn) { const next=this.tail.then(()=>this.ready).then(fn); this.tail=next.catch(()=>{}); return next; }
  async save(p) {
    const key='room:'+p.code;
    if(!p.slots.size) { this.rooms.delete(p.code); await this.ctx.storage.delete(key); return; }
    const data={code:p.code,capacity:p.capacity,createdAtMs:p.createdAtMs,hostOnlyControl:p.hostOnlyControl,queue:p.queue,playback:p.playback,blocked:[...p.blocked],slots:[...p.slots.values()].map(({ws,avatar,...s})=>({...s,avatar:avatar?to64(avatar):null}))};
    const iv=crypto.getRandomValues(new Uint8Array(12));
    const encrypted=await crypto.subtle.encrypt({name:'AES-GCM',iv,additionalData:new TextEncoder().encode(key)},this.key,new TextEncoder().encode(JSON.stringify(data)));
    await this.ctx.storage.put(key,{iv:to64(iv),data:to64(encrypted)});
  }
  async schedule() { if(this.rooms.size && await this.ctx.storage.getAlarm()===null) await this.ctx.storage.setAlarm(Date.now()+30000); }
  async sweep() {
    const now=Date.now();
    for(const p of this.rooms.values()) {
      let changed=false;
      for(const [d,t] of p.blocked)if(t<=now){p.blocked.delete(d);changed=true;}
      for(const s of [...p.slots.values()])if(now-s.you.lastSeenMs>(s.ws?120000:60000)){p.remove(s,'expired');changed=true;}
      const seq=p.playback.seq; p.finishLastTrack();
      if(seq!==p.playback.seq){changed=true;p.broadcast({type:'state',playback:p.state()});}
      if(changed)await this.save(p);
    }
  }
  async alarm() { return this.serial(async()=>{await this.sweep();if(this.rooms.size)await this.ctx.storage.setAlarm(Date.now()+30000);}); }
  fetch(req) { return this.serial(async()=>{try{
    const url=new URL(req.url), path=url.pathname;
    if(req.method==='GET' && path==='/healthz') return json({ok:true,provider:'cloudflare',healthSchema:1,release:/^[a-f0-9]{40}$/i.test(this.env.AURELIS_RELEASE_SHA||'')?this.env.AURELIS_RELEASE_SHA:null});
    if(req.method==='GET' && path==='/capacity') {
      await this.sweep();
      return json({schemaVersion:1,provider:'cloudflare',acceptingNewRooms:this.rooms.size<ROOM_LIMIT,allocatedRooms:this.rooms.size,roomLimit:ROOM_LIMIT,observedAtMs:Date.now()});
    }
    if(req.method==='GET' && (path==='/metrics' || path==='/admin/metrics')) {
      const auth=metricsAuthStatus({path,authorization:req.headers.get('Authorization'),token:this.env.ROOMS_METRICS_TOKEN,requireLegacy:this.env.REQUIRE_ROOMS_METRICS_AUTH==='true'});
      if(auth!==200) return json({error:auth===401?'unauthorized':'metrics_unconfigured'},auth);
      await this.sweep();
      const rooms=[...this.rooms.values()];
      const active=rooms.filter(p=>p.members().some(m=>m.connected));
      return json({activeRooms:active.length,connectedMembers:active.reduce((n,p)=>n+p.members().filter(m=>m.connected).length,0)});
    }
    if(req.method==='POST' && path==='/api/parties'){
      await this.sweep();
      const b=await body(req), person=identity(b);
      if(this.rooms.size>=ROOM_LIMIT) return json({code:'server_full',error:'server_full',message:'Room capacity reached',created:false},503);
      const ip=req.headers.get('CF-Connecting-IP')||'unknown';
      const digest=to64(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(ip+Math.floor(Date.now()/60000))));
      const minute=Math.floor(Date.now()/60000);
      const bucket=await this.ctx.storage.get('rate')||{minute,counts:{}};
      if(bucket.minute!==minute){bucket.minute=minute;bucket.counts={};}
      const count=bucket.counts[digest]||0;
      check(count<5&&Object.keys(bucket.counts).length<1000,'create_rate_limited',429);
      bucket.counts[digest]=count+1;await this.ctx.storage.put('rate',bucket);
      let c; do{c=code()}while(this.rooms.has(c));
      const p=new Party(c,b,origin), response=p.join(person,b.deviceId);
      this.rooms.set(c,p); await this.save(p); await this.schedule();
      return json(response,201);
    }
    const match=/^\/(?:api\/parties|ws\/parties|invite)\/(0[A-Z2-9]{5})(?:\/(join|leave|preview|avatars\/[0-9a-f-]{36}))?$/.exec(path);
    check(match,'not_found',404);
    const p=this.rooms.get(match[1]); check(p,'no_such_party',404);
    if(path.startsWith('/invite/')&&req.method==='GET')return new Response('<!doctype html><meta charset="utf-8"><title>Aurelis Music</title><h1>Escuchar juntos</h1><p><a href="aurelis://party/'+p.code+'">Abrir Aurelis Music</a></p>',{headers:{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store','Content-Security-Policy':"default-src 'none'; base-uri 'none'; frame-ancestors 'none'"}});
    if(path.startsWith('/ws/')){
      check(req.headers.get('Upgrade')?.toLowerCase()==='websocket'&&!req.headers.has('Origin'),'invalid_upgrade',400);
      const s=p.slots.get(bearer(req)); const [client,server]=Object.values(new WebSocketPair());
      this.ctx.acceptWebSocket(server);
      if(!s){send(this.adapter(server),{type:'error',error:'bad_token',message:'bad_token'});server.close(4401,'invalid token');return new Response(null,{status:101,webSocket:client});}
      s.ws?.close(); s.ws=this.adapter(server); this.sockets.set(server,s.ws);
      s.you.connected=true;s.you.lastSeenMs=Date.now();
      server.serializeAttachment({code:p.code,token:s.token,lastSeenMs:s.you.lastSeenMs});
      await this.save(p); send(s.ws,{type:'welcome',you:s.you,party:p.snapshot()});p.membersChanged();await this.schedule();
      return new Response(null,{status:101,webSocket:client});
    }
    const action=match[2];
    if(req.method==='GET'&&action==='preview'){
      const members=p.members().map(({displayName,isHost})=>({displayName,isHost}));
      return json({code:p.code,hostName:members.find(m=>m.isHost)?.displayName,members,memberCount:members.length,maxMembers:p.capacity,isFull:members.length>=p.capacity});
    }
    if(req.method==='GET'&&action?.startsWith('avatars/')){
      const photo=p.avatarFor(action.slice(8));check(photo,'avatar_not_found',404);
      return new Response(photo,{headers:{'Content-Type':'image/jpeg','Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff'}});
    }
    check(req.method==='POST','method_not_allowed',405);
    if(action==='join'){const b=await body(req),r=p.join(identity(b),b.deviceId,bearer(req));await this.save(p);return json(r);}
    if(action==='leave'){const s=p.slots.get(bearer(req));check(s,'bad_token',401);p.remove(s,'left');await this.save(p);return json({ok:true});}
    return json({error:'not_found'},404);
  }catch(e){const status=e.status??400;return json({error:status>=500?'server_error':(e.status?e.message:'invalid_request')},status);}});}
  webSocketMessage(ws,message){return this.serial(async()=>{
    const a=ws.deserializeAttachment(),p=this.rooms.get(a?.code),s=p?.slots.get(a?.token);
    if(!s||s.ws?.raw!==ws)return;
    try{
      check(typeof message==='string'&&message.length<=131072,'invalid_frame');
      const now=Date.now(),second=Math.floor(now/1000),count=a.second===second?(a.count||0)+1:1;
      if(count>60){ws.close(1008,'rate limit');return;}
      s.you.lastSeenMs=now;ws.serializeAttachment({...a,lastSeenMs:now,second,count});
      const f=JSON.parse(message);
      switch(f.type){
        case 'ping':p.finishLastTrack();send(s.ws,{type:'pong',clientMs:f.clientMs,serverMs:now});send(s.ws,{type:'state',playback:p.state()});break;
        case 'report':break;
        case 'syncQueue':send(s.ws,{type:'queue',queue:p.queue});break;
        case 'control':p.control(s,f);await this.save(p);break;
        default:check(false,'unknown_frame');
      }
    }catch(e){send(s.ws,{type:'error',error:e.status?e.message:'invalid_frame'});}
  });}
  webSocketClose(ws){return this.serial(async()=>{
    const a=ws.deserializeAttachment(),p=this.rooms.get(a?.code),s=p?.slots.get(a?.token);
    this.sockets.delete(ws);
    if(s?.ws?.raw!==ws)return;
    s.ws=null;s.you.connected=false;s.you.lastSeenMs=Date.now();p.membersChanged();await this.save(p);
  });}
  webSocketError(ws){return this.webSocketClose(ws);}
}
