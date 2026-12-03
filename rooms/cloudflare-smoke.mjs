import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {WebSocket} from 'ws';

const origin='https://rooms.aurelis-together.workers.dev';
const call=async(path,options={})=>{
  const response=await fetch(origin+path,{...options,redirect:'error',signal:AbortSignal.timeout(20000)});
  assert.ok(response.ok, 'Unexpected HTTP '+response.status+' at '+path.split('/').at(-1));
  return response.json();
};
const person=()=>({userId:randomUUID(),deviceId:randomUUID(),displayName:'CI synthetic'});
const post=(path,b,token)=>call(path,{method:'POST',headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},body:JSON.stringify(b)});
const connected=(membership)=>{
  const socket=new WebSocket(origin.replace('https','wss')+'/ws/parties/'+membership.code,{headers:{Authorization:'Bearer '+membership.token}});
  return new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>{socket.terminate();reject(new Error('Welcome timeout'));},10000);
    socket.once('error',err=>{clearTimeout(timer);reject(err);});
    socket.on('message',raw=>{const frame=JSON.parse(raw);if(frame.type==='welcome'){clearTimeout(timer);resolve(socket);}});
  });
};
assert.equal((await call('/healthz')).provider,'cloudflare');
const capacity=await call('/capacity');
assert.equal(capacity.provider,'cloudflare');
assert.equal(capacity.schemaVersion,1);
assert.equal(capacity.roomLimit,40);
assert.equal(capacity.acceptingNewRooms,capacity.allocatedRooms<capacity.roomLimit);
assert.ok(Number.isSafeInteger(capacity.observedAtMs));
const memberships=[], sockets=[];
try {
  const host=await post('/api/parties',{...person(),maxMembers:2}); memberships.push(host);
  assert.match(host.code,/^0[A-Z2-9]{5}$/);
  const guest=await post('/api/parties/'+host.code+'/join',person());memberships.push(guest);
  assert.equal(guest.code,host.code);
  sockets.push(await connected(host),await connected(guest));
  // Explicit opt-in after the private production endpoint is configured.
  // Never send a production secret to a different provider.
  const secret=process.env.CLOUDFLARE_ROOMS_METRICS_TOKEN;
  const metrics=secret?await call('/admin/metrics',{headers:{Authorization:'Bearer '+secret}}):await call('/metrics');
  if(secret){
    const rejected=await fetch(origin+'/admin/metrics',{redirect:'error',signal:AbortSignal.timeout(10000)});
    assert.equal(rejected.status,401);
  }else console.log('Private production metrics authentication not tested: credential not configured for this workflow.');
  assert.deepEqual(Object.keys(metrics).sort(),['activeRooms','connectedMembers']);
  assert.ok(metrics.activeRooms>=1 && metrics.connectedMembers>=2);
  const first=sockets.shift();first.close();
  await new Promise(resolve=>first.once('close',resolve));
  sockets.push(await connected(host));
  const preview=await call('/api/parties/'+host.code+'/preview');
  assert.equal(preview.memberCount,2);
  console.log('Cloudflare room create, join, websocket, rejoin and aggregate metrics verified.');
} finally {
  for(const socket of sockets)socket.close();
  for(const membership of memberships)await post('/api/parties/'+membership.code+'/leave',{},membership.token).catch(()=>{});
}
