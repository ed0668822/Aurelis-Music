import { randomBytes, randomUUID } from 'node:crypto';

export function check(condition, message, status = 400) {
  if (!condition) throw Object.assign(new Error(message), {status});
}
const integer = (n, min, max) => Number.isSafeInteger(n) && n >= min && n <= max;
function track(t) {
  check(t && typeof t.videoId === 'string' && t.videoId.length > 0 && t.videoId.length <= 256, 'invalid_track');
  for (const field of ['title', 'artist']) check(t[field] == null || typeof t[field] === 'string' && t[field].length <= 512, 'invalid_track');
  check(t.durationMs == null || integer(t.durationMs, 0, Number.MAX_SAFE_INTEGER), 'invalid_duration');
  return {videoId:t.videoId, title:t.title ?? '', artist:t.artist ?? '', durationMs:t.durationMs ?? null,
    fromAutoplay:t.fromAutoplay === true};
}
const avatarOrigin = 'https://aurelis-listen-together.onrender.com';

function decodeAvatar(encoded) {
  if (typeof encoded !== 'string' || encoded.length > 13_656 || !/^[A-Za-z0-9+/]+={0,2}$/.test(encoded)) return null;
  const bytes = Buffer.from(encoded, 'base64');
  if (bytes.length < 5 || bytes.length > 10_240 || bytes.toString('base64') !== encoded) return null;
  const jpeg = bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff
    && bytes.at(-2) === 0xff && bytes.at(-1) === 0xd9;
  return jpeg ? bytes : null;
}

export function identity(body) {
  for (const key of ['userId','deviceId','displayName']) {
    check(typeof body?.[key] === 'string' && body[key].trim() && body[key].length <= 128, 'invalid_identity');
  }
  return {
    userId: body.userId,
    displayName: body.displayName.trim(),
    avatar: decodeAvatar(body.avatarJpeg),
  };
}
export function send(ws, payload) {
  if (ws?.readyState !== 1) return;
  if (ws.bufferedAmount > 512000) return ws.terminate();
  ws.send(JSON.stringify(payload));
}
export class Party {
  constructor(code, options, origin = avatarOrigin) {
    this.avatarOrigin = origin;
    this.code = code;
    this.createdAtMs = Date.now();
    this.capacity = options.maxMembers ?? 5;
    check(integer(this.capacity, 2, 10), 'invalid_capacity');
    this.hostOnlyControl = false;
    this.slots = new Map();
    this.blocked = new Map();
    this.queue = {seq:0, index:-1, items:[]};
    this.playback = {seq:0, track:null, positionMs:0, anchorMs:Date.now(), isPlaying:false, autoplayEnabled:options.autoplayEnabled === true};
  }
  join(person, deviceId, rejoinToken) {
    check(!(this.blocked.get(deviceId) > Date.now()), 'recently_kicked', 403);
    const existing = Array.from(this.slots.values()).find(slot => slot.deviceId === deviceId);
    if (existing) {
      check(this.slots.get(rejoinToken) === existing, 'rejoin_denied', 401);
      existing.you.lastSeenMs = Date.now();
      return {code:this.code, you:existing.you, token:existing.token, party:this.snapshot(), serverMs:Date.now()};
    }
    check(this.slots.size < this.capacity, 'party_full', 409);
    const {avatar, ...profile} = person;
    const memberId = randomUUID();
    const you = {
      ...profile,
      memberId,
      avatarUrl: avatar ? `${this.avatarOrigin}/api/parties/${this.code}/avatars/${memberId}` : null,
      isHost: !this.slots.size,
      connected: false,
      joinedAtMs: Date.now(),
      lastSeenMs: Date.now(),
    };
    const token = randomBytes(32).toString('base64url');
    this.slots.set(token, {you, deviceId, token, avatar});
    this.membersChanged();
    return {code:this.code, you, token, party:this.snapshot(), serverMs:Date.now()};
  }
  avatarFor(memberId) {
    return Array.from(this.slots.values()).find(slot => slot.you.memberId === memberId)?.avatar;
  }
  members() { return Array.from(this.slots.values(), slot => slot.you); }
  position() {
    const p = this.playback;
    const position = p.positionMs + (p.isPlaying ? Math.max(0, Date.now()-p.anchorMs) : 0);
    return p.track?.durationMs > 0 ? Math.min(position,p.track.durationMs) : position;
  }
  finishLastTrack() {
    const p = this.playback;
    const duration = p.track?.durationMs;
    if (!p.isPlaying || !(duration > 0) || this.queue.index < this.queue.items.length-1 || this.position() < duration) return;
    p.isPlaying = false;
    p.positionMs = duration;
    p.anchorMs = p.updatedAtMs = Date.now();
    p.seq++;
  }
  state() {
    return {...this.playback, effectivePositionMs:this.position(), queueLength:this.queue.items.length,
      queueSeq:this.queue.seq, queueIndex:this.queue.index};
  }
  snapshot() {
    return {code:this.code, createdAtMs:this.createdAtMs, maxMembers:this.capacity, hostOnlyControl:this.hostOnlyControl,
      members:this.members(), playback:this.state(), queue:this.queue, serverMs:Date.now()};
  }
  broadcast(frame) { for (const slot of this.slots.values()) send(slot.ws, frame); }
  membersChanged() {
    this.broadcast({type:'members', members:this.members(), maxMembers:this.capacity, hostOnlyControl:this.hostOnlyControl});
  }
  remove(slot, reason) {
    this.slots.delete(slot.token);
    if (reason === 'kicked') this.blocked.set(slot.deviceId, Date.now()+60000);
    send(slot.ws, {type:'bye',reason});
    slot.ws?.close();
    if (slot.you.isHost && this.slots.size) this.slots.values().next().value.you.isHost = true;
    this.membersChanged();
  }
  control(slot, f) {
    const hostAction = ['kick','setHostOnlyControl','setMaxMembers'].includes(f.action);
    check(slot.you.isHost || !(this.hostOnlyControl || hostAction), 'host_only', 403);
    const q = this.queue, p = this.playback;
    const current = q.items[q.index];
    const before = q.seq;
    const select = (i, playing = p.isPlaying) => {
      q.index = i;
      p.track = q.items[i] ?? null;
      p.positionMs = 0;
      p.anchorMs = Date.now()+300;
      p.isPlaying = !!p.track && playing;
      p.startedBy = slot.you.memberId;
      p.startedByName = slot.you.displayName;
    };
    const time = f.positionMs ?? this.position();
    check(integer(time, 0, Number.MAX_SAFE_INTEGER), 'invalid_position');
    switch(f.action) {
      case 'kick': {
        const other = Array.from(this.slots.values()).find(s => s.you.memberId === f.memberId);
        check(other && other !== slot, 'invalid_member');
        return this.remove(other,'kicked');
      }
      case 'setMaxMembers':
        check(integer(f.maxMembers, Math.max(2,this.slots.size), 10),'invalid_capacity');
        this.capacity = f.maxMembers; return this.membersChanged();
      case 'setHostOnlyControl':
        check(typeof f.enabled === 'boolean','invalid_setting');
        this.hostOnlyControl = f.enabled; return this.membersChanged();
      case 'setAutoplay':
        check(typeof f.enabled === 'boolean','invalid_setting'); p.autoplayEnabled = f.enabled; break;
      case 'play': case 'pause': case 'seek':
        p.positionMs = time; p.anchorMs = Date.now() + 300;
        if (f.action !== 'seek') p.isPlaying = f.action === 'play' && !!p.track;
        break;
      case 'setTrack': {
        const song = track(f.track);
        const matches = q.items.flatMap((item,index) => item.videoId === song.videoId ? [index] : []);
        const i = matches.reduce((best,index) => best === -1 || Math.abs(index-q.index) < Math.abs(best-q.index) ? index : best,-1);
        select(i,f.isPlaying !== false);
        p.track = song;
        p.isPlaying = f.isPlaying !== false;
        p.positionMs = f.positionMs ?? 0;
        q.seq++;
        break;
      }
      case 'setQueue': {
        check(Array.isArray(f.queue) && f.queue.length <= 100 && integer(f.queueIndex,-1,f.queue.length-1), 'invalid_queue');
        const items = f.queue.map(track);
        q.items = items;
        q.index = f.queueIndex;
        if (p.track && items[q.index]?.videoId !== p.track.videoId) {
          q.index = items.findIndex(item => item.videoId === p.track.videoId);
        }
        q.seq++; break;
      }
      case 'queueAdd': {
        check(Array.isArray(f.tracks) && q.items.length + f.tracks.length <= 100,'invalid_queue');
        const items = f.tracks.map(track);
        q.items.splice(f.playNext ? q.index+1 : q.items.length, 0, ...items);
        if (q.index < 0 && q.items.length) select(0,true);
        q.seq++; break;
      }
      case 'queueMove':
        check([f.fromIndex,f.toIndex].every(i => integer(i,0,q.items.length-1)) &&
          (!f.videoId || q.items[f.fromIndex].videoId === f.videoId),'invalid_index');
        q.items.splice(f.toIndex,0,q.items.splice(f.fromIndex,1)[0]);
        q.index = q.items.indexOf(current); q.seq++; break;
      case 'queueClear':
        q.items.splice(q.index+1);
        q.seq++; break;
      case 'queueRemove': {
        const i = q.items.findIndex((song,index) => index > q.index && song.videoId === f.videoId);
        check(i >= 0,'invalid_track');
        q.items.splice(i,1);
        q.seq++; break;
      }
      case 'next': case 'previous': {
        const i = q.index + (f.action === 'next' ? 1 : -1);
        check(integer(i,0,q.items.length-1),f.action === 'next' ? 'end_of_queue' : 'start_of_queue');
        select(i,true); q.seq++;
        break;
      }
      default: check(false,'unknown_action');
    }
    p.seq++; p.updatedAtMs = Date.now(); p.updatedBy = slot.you.memberId;
    if (before !== q.seq) this.broadcast({type:'queue',queue:q});
    this.broadcast({type:'state',playback:this.state()});
    this.broadcast({type:'activity',action:f.action,by:slot.you.displayName,atMs:Date.now()});
  }
}
