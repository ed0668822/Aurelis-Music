import http from 'node:http';
import {randomInt} from 'node:crypto';
import {pathToFileURL} from 'node:url';
import {WebSocketServer} from 'ws';
import {Party, check, identity, send} from './party.mjs';
import {metricsAuthStatus} from './admin-metrics.mjs';

const ROOM_LIMIT = 50;
const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
async function readBody(request) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    check(size <= 16384, 'body_too_large', 413);
    chunks.push(chunk);
  }
  try { return JSON.parse(Buffer.concat(chunks)); } catch { throw new Error('invalid_json'); }
}
export function createService() {
  const rooms = new Map();
  const createAttempts = new Map();
  const sockets = new WebSocketServer({noServer:true, maxPayload:131072});
  const server = http.createServer(async (req,res) => {
    const json = (status,body) => {
      res.writeHead(status,{'Content-Type':'application/json','Cache-Control':'no-store'});
      res.end(JSON.stringify(body));
    };
    try {
      if (req.method === 'GET' && req.url === '/healthz') return json(200,{ok:true,provider:'render',healthSchema:1,release:/^[a-f0-9]{40}$/i.test(process.env.RENDER_GIT_COMMIT||'')?process.env.RENDER_GIT_COMMIT:null});
      if (req.method === 'GET' && req.url === '/capacity') return json(200,{schemaVersion:1,provider:'render',acceptingNewRooms:rooms.size<ROOM_LIMIT,allocatedRooms:rooms.size,roomLimit:ROOM_LIMIT,observedAtMs:Date.now()});
      if (req.method === 'GET' && (req.url === '/metrics' || req.url === '/admin/metrics')) {
        const auth=metricsAuthStatus({path:req.url,authorization:req.headers.authorization,token:process.env.ROOMS_METRICS_TOKEN,requireLegacy:process.env.REQUIRE_ROOMS_METRICS_AUTH==='true'});
        if(auth!==200) return json(auth,{error:auth===401?'unauthorized':'metrics_unconfigured'});
        const active = [...rooms.values()].map(p => p.members().filter(m => m.connected).length).filter(n => n > 0);
        return json(200,{activeRooms:active.length,connectedMembers:active.reduce((a,b)=>a+b,0)});
      }
      const invite = /^\/invite\/([A-Z0-9]{6})$/i.exec(req.url);
      if (req.method === 'GET' && invite) {
        const code = invite[1].toUpperCase();
        check(rooms.has(code),'no_such_party',404);
        res.writeHead(200,{
          'Content-Type':'text/html; charset=utf-8',
          'Cache-Control':'no-store',
          'Content-Security-Policy':"default-src 'none'; base-uri 'none'; frame-ancestors 'none'",
          'Referrer-Policy':'no-referrer',
        });
        return res.end(`<!doctype html><html lang="es"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Escuchar juntos · Aurelis Music</title>
<main><h1>Escuchar juntos</h1><p>Código de sala: <strong>${code}</strong></p>
<p><a href="aurelis://party/${code}">Abrir en Aurelis Music</a></p>
<p>También puedes abrir Escuchar juntos en Aurelis e introducir el código.</p></main></html>`);
      }
      if (req.method === 'POST' && req.url === '/api/parties') {
        const body = await readBody(req);
        const person = identity(body);
        const ip = req.headers['x-forwarded-for']?.split(',').at(-1)?.trim() || req.socket.remoteAddress;
        const now = Date.now();
        const attempt = createAttempts.get(ip);
        if (rooms.size >= ROOM_LIMIT) return json(503,{code:'server_full',error:'server_full',message:'Room capacity reached',created:false});
        check(attempt || createAttempts.size < 10000,'server_full',503);
        check(!attempt || attempt.until <= now || attempt.count < 5,'create_rate_limited',429);
        let code;
        do { code = Array.from({length:6},() => alphabet[randomInt(alphabet.length)]).join(''); } while (rooms.has(code));
        const party = new Party(code,body);
        const response = party.join(person,body.deviceId);
        rooms.set(code,party);
        createAttempts.set(ip, attempt?.until > now
          ? {until:attempt.until,count:attempt.count+1}
          : {until:now+60000,count:1});
        return json(201,response);
      }
      const avatar = /^\/api\/parties\/([A-Z0-9]{6})\/avatars\/([0-9a-f-]{36})$/.exec(req.url);
      if (req.method === 'GET' && avatar) {
        const photo = rooms.get(avatar[1])?.avatarFor(avatar[2]);
        check(photo, 'avatar_not_found', 404);
        res.writeHead(200,{
          'Content-Type':'image/jpeg',
          'Content-Length':photo.length,
          'Cache-Control':'private, no-store',
          'X-Content-Type-Options':'nosniff',
        });
        return res.end(photo);
      }
      const route = /^\/api\/parties\/([A-Z0-9]{6})\/(join|leave|preview)$/.exec(req.url);
      const party = route && rooms.get(route[1]);
      check(party,'no_such_party',404);
      if (req.method === 'GET' && route[2] === 'preview') {
        const members = party.members().map(({displayName,isHost}) => ({displayName,isHost}));
        return json(200,{code:party.code, hostName:members.find(m => m.isHost)?.displayName, members,
          memberCount:members.length, maxMembers:party.capacity, isFull:members.length >= party.capacity});
      }
      check(req.method === 'POST','method_not_allowed',405);
      if (route[2] === 'join') {
        const body = await readBody(req);
        check(rooms.get(party.code) === party,'no_such_party',404);
        return json(200,party.join(identity(body),body.deviceId,bearer(req)));
      }
      check(route[2] === 'leave','method_not_allowed',405);
      const slot = party.slots.get(bearer(req));
      check(slot,'bad_token',401);
      party.remove(slot,'left');
      if (!party.slots.size) rooms.delete(party.code);
      json(200,{ok:true});
    } catch(error) { json(error.status ?? 400,{error:error.message,message:error.message}); }
  });
  server.on('upgrade',(req,stream,head) => {
    const route = /^\/ws\/parties\/([A-Z0-9]{6})$/.exec(req.url);
    if (!route || req.headers.origin) return stream.destroy();
    const party = rooms.get(route[1]);
    const slot = party?.slots.get(bearer(req));
    sockets.handleUpgrade(req,stream,head,ws => {
      if (!slot) {
        send(ws,{type:'error',error:party ? 'bad_token' : 'no_such_party',message:'La sesión de sala ha terminado.'});
        return ws.close(4401);
      }
      slot.ws?.close();
      slot.ws = ws;
      slot.you.connected = true;
      slot.you.lastSeenMs = Date.now();
      send(ws,{type:'welcome',you:slot.you,party:party.snapshot()});
      party.membersChanged();
      let second = 0, count = 0;
      ws.on('error',() => ws.terminate());
      ws.on('message',data => {
        if (slot.ws !== ws || !party.slots.has(slot.token)) return;
        try {
          const now = Date.now();
          if (Math.floor(now/1000) !== second) { second = Math.floor(now/1000); count = 0; }
          if (++count > 60) return ws.close(1008);
          slot.you.lastSeenMs = now;
          const frame = JSON.parse(data);
          switch(frame.type) {
            case 'ping': return send(ws,{type:'pong',clientMs:frame.clientMs,serverMs:now});
            case 'report': return;
            case 'syncQueue': return send(ws,{type:'queue',queue:party.queue});
            case 'control': return party.control(slot,frame);
            default: throw new Error('unknown_frame');
          }
        } catch(error) { send(ws,{type:'error',error:error.message,message:error.message}); }
      });
      ws.on('close',() => {
        if (slot.ws !== ws || !party.slots.has(slot.token)) return;
        slot.ws = null;
        slot.you.connected = false;
        slot.you.lastSeenMs = Date.now();
        party.membersChanged();
      });
    });
  });
  const sweep = setInterval(() => {
    const now = Date.now();
    for (const [ip, attempt] of createAttempts) if (attempt.until <= now) createAttempts.delete(ip);
    for (const party of rooms.values()) {
      for (const [device,until] of party.blocked) if (until <= now) party.blocked.delete(device);
      for (const slot of party.slots.values()) {
        if (now-slot.you.lastSeenMs > (slot.ws ? 120000 : 60000)) party.remove(slot,'expired');
      }
      if (!party.slots.size) rooms.delete(party.code);
      else {
        party.finishLastTrack();
        party.broadcast({type:'state',playback:party.state()});
      }
    }
  },5000).unref();
  server.on('close',() => { clearInterval(sweep); sockets.close(); });
  return server;
}
function bearer(request) {
  return /^Bearer ([\w-]+)$/.exec(request.headers.authorization ?? '')?.[1];
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  createService().listen(Number(process.env.PORT ?? 3000),'0.0.0.0');
}
