// Block 2: fixed, aggregate-only operational sources. No private payloads, secrets or logs.
const CF='https://api.cloudflare.com/client/v4/graphql';
const PRESENCE='https://aurelis-presence.ed0668822.workers.dev/v2/stats';
const ROOMS='https://rooms.aurelis-together.workers.dev/metrics';
const CAPACITY='https://rooms.aurelis-together.workers.dev/capacity';
const query='query AurelisWorkers($accountTag: string, $datetimeStart: string, $datetimeEnd: string, $scriptName: string) { viewer { accounts(filter: {accountTag: $accountTag}) { workersInvocationsAdaptive(limit: 1, filter: {scriptName: $scriptName, datetime_geq: $datetimeStart, datetime_leq: $datetimeEnd}) { sum { requests errors subrequests } quantiles { cpuTimeP50 cpuTimeP99 } } } } }';
const n=x=>typeof x==='number'&&Number.isFinite(x)&&x>=0?x:null;
const integer=x=>Number.isSafeInteger(x)&&x>=0?x:null;
const date=x=>typeof x==='string'&&Number.isFinite(Date.parse(x))?new Date(x).toISOString():null;
const id=x=>typeof x==='string'&&/^[a-f0-9]{32}$/i.test(x);
const fields=(x,keys,fn=integer)=>Object.fromEntries(keys.map(k=>[k,fn(x?.[k])]));
const componentNames=['inference','automix','autoplay','recommendations','lyrics','learning','model_load'];
export function projectIntelligenceReport(raw,now=Date.now()){
  if(raw?.schemaVersion!==1||!Number.isSafeInteger(raw.windowStart)||raw.windowStart%900000!==0||raw.windowEnd!==raw.windowStart+900000||raw.windowEnd>now||now-raw.windowEnd>3600000)return null;
  const devices=fields(raw.devices,['reporting','enabled','used','modelReady']);
  const integrity=fields(raw.integrity,['checked','passed','failed']);
  if(Object.values(devices).includes(null)||Object.values(integrity).includes(null)||devices.enabled>devices.reporting||devices.used>devices.enabled||devices.modelReady>devices.enabled||integrity.passed+integrity.failed>integrity.checked)return null;
  const components={};
  for(const k of componentNames){
    if(!raw.components?.[k])continue;
    const c=fields(raw.components[k],['attempted','success','failed','fallback','cancelled']);
    if(Object.values(c).includes(null)||c.success+c.failed+c.fallback+c.cancelled!==c.attempted)return null;
    components[k]=c;
  }
  return {windowStart:raw.windowStart,windowEnd:raw.windowEnd,devices,integrity,components};
}
function presence(x){
  if(x?.schemaVersion!==2||!date(x.asOf))throw Error('schema');
  const data=fields(x,['activeSessions','activeInstallations','activeSignedInInstallations','activeUniqueAccounts','activeIdentitiesEstimate','unidentifiedSessions','historicalInstallationsEstimate','apkDownloads']);
  data.asOf=date(x.asOf);data.historicalInstallationsComplete=x.historicalInstallationsComplete===true;
  data.historicalInstallationsRelativeError=n(x.historicalInstallationsRelativeError);
  data.apkDownloadsAsOf=date(x.apkDownloadsAsOf);data.apkDownloadsStale=x.apkDownloadsStale!==false;
  if(data.activeSessions===null)throw Error('schema');return data;
}
function rooms(x){const d=fields(x,['activeRooms','connectedMembers']);if(Object.values(d).includes(null))throw Error('schema');return d;}
function capacity(x){if(x?.schemaVersion!==1||x.provider!=='cloudflare'||typeof x.acceptingNewRooms!=='boolean')throw Error('schema');const d=fields(x,['allocatedRooms','roomLimit','observedAtMs']);if(Object.values(d).includes(null))throw Error('schema');return {...d,acceptingNewRooms:x.acceptingNewRooms};}
function analytics(x){
  if(x?.errors?.length)throw Error('graphql');
  const a=x?.data?.viewer?.accounts;
  if(!Array.isArray(a)||a.length!==1||!Array.isArray(a[0].workersInvocationsAdaptive))throw Error('schema');
  const rows=a[0].workersInvocationsAdaptive;if(rows.length===0)return {samples:0};
  if(rows.length!==1)throw Error('schema');
  const d={...fields(rows[0].sum,['requests','errors','subrequests'],n),...fields(rows[0].quantiles,['cpuTimeP50','cpuTimeP99'],n),samples:1};
  if(d.requests===null||d.errors===null)throw Error('schema');return d;
}
export async function collectAdditional({env=process.env,fetcher=globalThis.fetch,now=Date.now(),readIntelligenceReport,readRenderRoomSnapshot}={}){
  const observedAt=new Date(now).toISOString(), start=new Date(now-300000).toISOString();
  const confirmed=new Set(String(env.OPERATIONS_READ_ONLY_CONFIRMED||'').split(',').map(x=>x.trim()));
  const row=(name,state,data=null,http=null,detail=null)=>({name,state,data,http,detail,observedAt});
  async function request(name,url,project,options={}){
    try{
      const r=await fetcher(url,{method:'GET',redirect:'error',cache:'no-store',signal:AbortSignal.timeout(4500),headers:{Accept:'application/json'},...options});
      if(!r.ok)return row(name,({401:'unauthorized',403:'permission_denied',404:'resource_unverified',429:'rate_limited'})[r.status]||'provider_error',null,r.status);
      const raw=await r.json();
      if(raw?.errors?.length&&url===CF)return row(name,'query_rejected',null,r.status,'Revisar Account Analytics Read y disponibilidad del conjunto de métricas');
      const data=project(raw);return row(name,data.samples===0?'no_data':'available',data,r.status);
    }catch{return row(name,'unavailable',null,null,'Red, timeout o esquema no válido');}
  }
  async function cf(label,account,token,script){
    const name='cloudflare_'+label+'.analytics';
    if(!id(account)||env.CLOUDFLARE_PRIMARY_ACCOUNT_ID===env.CLOUDFLARE_ROOMS_ACCOUNT_ID)return row(name,'configuration_missing');
    if(!token)return row(name,'credential_missing');
    if(!confirmed.has('cloudflare_'+label))return row(name,'scope_unverified');
    // POST is the documented GraphQL transport; fixed query, no mutation or user-supplied query.
    return request(name,CF,analytics,{method:'POST',headers:{Authorization:'Bearer '+token,Accept:'application/json','Content-Type':'application/json'},body:JSON.stringify({query,variables:{accountTag:account,datetimeStart:start,datetimeEnd:observedAt,scriptName:script}})});
  }
  async function cached(name,read,project){
    if(typeof read!=='function')return row(name,'connection_incomplete',null,null,'Falta conectar el lector de agregados existente del panel');
    try{const raw=await read();if(raw==null)return row(name,'no_data');const data=project(raw);return data?row(name,'available',data):row(name,'stale_or_invalid');}catch{return row(name,'unavailable');}
  }
  const results=await Promise.all([
    cf('primary',env.CLOUDFLARE_PRIMARY_ACCOUNT_ID,env.CLOUDFLARE_PRIMARY_API_TOKEN,'aurelis-presence'),
    cf('rooms',env.CLOUDFLARE_ROOMS_ACCOUNT_ID,env.CLOUDFLARE_ROOMS_API_TOKEN,'rooms'),
    request('presence.aggregate',PRESENCE,presence),
    request('rooms.cloudflare',ROOMS,rooms),
    request('rooms.capacity',CAPACITY,capacity),
    cached('music.intelligence',readIntelligenceReport,x=>projectIntelligenceReport(x,now)),
    cached('rooms.render',readRenderRoomSnapshot,x=>{if(!date(x?.observedAt)||Date.parse(x.observedAt)>now||now-Date.parse(x.observedAt)>600000)return null;return {...rooms(x),observedAt:date(x.observedAt)};})
  ]);
  // Do not poll the free Render app directly. Use an existing snapshot to avoid waking it.
  const a=results.find(r=>r.name==='rooms.cloudflare'),b=results.find(r=>r.name==='rooms.render');
  const present=[a,b].filter(r=>r.state==='available');
  const roomTotals={complete:present.length===2,providers:present.length,activeRooms:present.length?present.reduce((s,r)=>s+r.data.activeRooms,0):null,connectedMembers:present.length?present.reduce((s,r)=>s+r.data.connectedMembers,0):null};
  return {schemaVersion:1,windowStart:start,observedAt,results,roomTotals};
}
