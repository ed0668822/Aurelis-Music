// Stable feature ordering for the 40-input FP64 model. Null is missing, never zero.
export const FEATURE_NAMES=Object.freeze([
 'active_sessions','active_installations','signed_in_installations','active_accounts','active_identities_estimate','historical_installations_estimate','apk_downloads',
 'cf_primary_requests','cf_primary_errors','cf_primary_subrequests','cf_primary_cpu_p50','cf_primary_cpu_p99',
 'cf_rooms_requests','cf_rooms_errors','cf_rooms_subrequests','cf_rooms_cpu_p50','cf_rooms_cpu_p99',
 'cf_active_rooms','cf_room_members','cf_allocated_rooms','cf_room_limit','render_active_rooms','render_room_members',
 'render_cpu','render_memory','render_http_requests','render_http_latency','render_bandwidth','render_failed_deploys',
 'github_music_success','github_music_failed','github_music_pending','github_models_success','github_models_failed','github_models_pending',
 'vercel_ready','vercel_failed','music_reporting','music_enabled','music_model_ready'
]);
const valid=x=>typeof x==='number'&&Number.isFinite(x)&&x>=0?x:null;
const date=x=>typeof x==='string'?Date.parse(x):NaN;
const recent=(time,now,age)=>Number.isFinite(time)&&time<=now+60000&&now-time<=age;
const get=(rows,name)=>Array.isArray(rows)?rows.find(r=>r?.name===name&&r.state==='available')?.data:null;
export function makeWindow(report,now=Date.now()){
  const observed=date(report?.operational?.observedAt||report?.observedAt);
  if(!recent(observed,now,300000)||observed>now)throw Error('Stale or invalid report');
  const core=report.results,extra=report.operational?.results;
  const p=get(extra,'presence.aggregate'), presence=recent(date(p?.asOf),now,600000)?p:null;
  const cf1=get(extra,'cloudflare_primary.analytics'),cf2=get(extra,'cloudflare_rooms.analytics');
  const rooms=get(extra,'rooms.cloudflare'),cap=get(extra,'rooms.capacity'),rr=get(extra,'rooms.render');
  const roomCap=recent(cap?.observedAtMs,now,600000)?cap:null;
  const renderRooms=recent(date(rr?.observedAt),now,600000)?rr:null;
  const music=get(extra,'music.intelligence'),m=recent(music?.windowEnd,now,3600000)?music.devices:null;
  const metric=name=>{const d=get(core,name);return recent(date(d?.observedAt),now,900000)?d.value:null;};
  const gh1=get(core,'ed0668822/Aurelis-Music.actions'),gh2=get(core,'ed0668822/Aurelis-Models.actions'),v=get(core,'deployments');
  const vd=report.results?.find(r=>r.platform==='vercel'&&r.name==='deployments'&&r.state==='available')?.data;
  const rd=report.results?.find(r=>r.platform==='render'&&r.name==='deploys'&&r.state==='available')?.data;
  const cf=x=>[x?.requests,x?.errors,x?.subrequests,x?.cpuTimeP50,x?.cpuTimeP99];
  const gh=x=>[x?.successful,x?.failed,x?.pending];
  const values=[
    presence?.activeSessions,presence?.activeInstallations,presence?.activeSignedInInstallations,presence?.activeUniqueAccounts,presence?.activeIdentitiesEstimate,
    presence?.historicalInstallationsComplete===true?presence.historicalInstallationsEstimate:null,
    presence?.apkDownloadsStale===false&&recent(date(presence.apkDownloadsAsOf),now,1800000)?presence.apkDownloads:null,
    ...cf(cf1),...cf(cf2),rooms?.activeRooms,rooms?.connectedMembers,roomCap?.allocatedRooms,roomCap?.roomLimit,
    renderRooms?.activeRooms,renderRooms?.connectedMembers,metric('cpu'),metric('memory'),metric('http-requests'),metric('http-latency'),metric('bandwidth'),rd?.failed,
    ...gh(gh1),...gh(gh2),vd?.ready,vd?.failed,m?.reporting,m?.enabled,m?.modelReady
  ].map(valid);
  const mask=values.map(x=>x!==null?1:0),featureCount=mask.reduce((a,b)=>a+b,0);
  if(values.length!==40)throw Error('Feature ordering mismatch');
  // Slot of the latest completed five-minute interval. Values are observations collected afterwards;
  // some provider counters have longer source windows. observedAt must be used to avoid temporal leakage.
  return {schemaVersion:1,windowStart:Math.floor(observed/300000)*300000-300000,observedAt:observed,values,mask,featureCount};
}
export function validateWindow(w){
  if(w?.schemaVersion!==1||!Number.isSafeInteger(w.windowStart)||w.windowStart<0||w.windowStart%300000!==0||
  !Number.isSafeInteger(w.observedAt)||w.observedAt<w.windowStart+300000||w.observedAt>=w.windowStart+600000||
  !Array.isArray(w.values)||w.values.length!==40||!Array.isArray(w.mask)||w.mask.length!==40||
  !w.values.every((x,i)=>x===null?w.mask[i]===0:valid(x)!==null&&w.mask[i]===1)||
  w.featureCount!==w.mask.reduce((a,b)=>a+b,0)||w.featureCount<1)throw Error('Invalid window');
  return w;
}
