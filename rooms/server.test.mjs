import test from 'node:test';
import assert from 'node:assert/strict';
import {once} from 'node:events';
import {randomUUID} from 'node:crypto';
import {WebSocket} from 'ws';
import {createService} from './server.mjs';

test('dos clientes crean, sincronizan, reconectan y abandonan una sala', {timeout:90000}, async t => {
  let base = process.env.PARTY_TEST_ORIGIN;
  if (!base) {
    const server = createService().listen(0,'127.0.0.1');
    await once(server,'listening');
    base = 'http://127.0.0.1:'+server.address().port;
    t.after(() => server.close());
  }
  const identity = name => ({userId:randomUUID(),deviceId:randomUUID(),displayName:name});
  async function post(path,body,token) {
    return fetch(base+path,{method:'POST',headers:{'Content-Type':'application/json',...(token && {Authorization:'Bearer '+token})},body:JSON.stringify(body)});
  }
  assert.equal((await (await fetch(base+'/healthz')).json()).ok,true);
  const created = await post('/api/parties',identity('Prueba A'));
  assert.equal(created.status,201);
  const host = await created.json();
  const path = '/api/parties/'+host.code;
  assert.match(await (await fetch(base+'/invite/'+host.code)).text(),new RegExp("aurelis://party/"+host.code));
  assert.equal((await (await fetch(base+path+'/preview')).json()).memberCount,1);
  const guest = await (await post(path+'/join',{...identity('Prueba B'),avatarUrl:'https://example.com/avatar'})).json();
  assert.equal(guest.you.avatarUrl,undefined);
  const open = token => {
    const ws = new WebSocket(base.replace(/^http/,'ws')+'/ws/parties/'+host.code,{headers:{Authorization:'Bearer '+token}});
    t.after(() => ws.terminate());
    return ws;
  };
  function frame(ws,match) {
    return new Promise((resolve,reject) => {
      const timer = setTimeout(() => {ws.off('message',receive); reject(Error('Timeout waiting for room frame'));},10000);
      function receive(raw) {
        const msg = JSON.parse(raw);
        if (!match(msg)) return;
        clearTimeout(timer); ws.off('message',receive); resolve(msg);
      }
      ws.on('message',receive);
    });
  }
  const a = open(host.token), b = open(guest.token);
  await Promise.all([a,b].map(ws => frame(ws,m => m.type === 'welcome')));
  async function control(sender,receiver,action,data,predicate) {
    const result = frame(receiver,predicate);
    sender.send(JSON.stringify({type:'control',action,...data}));
    return result;
  }
  const fake = open('invalid');
  await frame(fake,m => m.error === 'bad_token');
  await control(a,b,'setHostOnlyControl',{enabled:true},m => m.type === 'members' && m.hostOnlyControl);
  await control(b,b,'play',{},m => m.error === 'host_only');
  const queue = [{videoId:'demo-a',thumbnailUrl:'https://example.com/cover'},{videoId:'demo-b'}];
  const receivedQueue = await control(a,b,'setQueue',{queue,queueIndex:0},m => m.queue?.items.length === 2);
  assert.equal(receivedQueue.queue.items[0].thumbnailUrl,undefined);
  await control(a,b,'setTrack',{track:queue[0],isPlaying:false},m => m.playback?.track?.videoId === 'demo-a');
  await control(a,b,'play',{},m => m.type === 'state' && m.playback.isPlaying);
  await control(a,b,'pause',{},m => m.type === 'state' && !m.playback.isPlaying);
  await control(a,b,'seek',{positionMs:4000},m => m.playback?.positionMs === 4000);
  await control(a,b,'next',{},m => m.playback?.track?.videoId === 'demo-b');
  b.close(); await once(b,'close');
  const back = open(guest.token);
  await frame(back,m => m.type === 'welcome' && m.party.queue.index === 1);
  assert.equal((await post(path+'/leave',undefined,guest.token)).status,200);
  assert.equal((await post(path+'/leave',undefined,host.token)).status,200);
  assert.equal((await fetch(base+path+'/preview')).status,404);
});
