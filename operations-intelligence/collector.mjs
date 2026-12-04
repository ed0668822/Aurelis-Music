// Aurelis Operations Intelligence - read-only operational collector.
// No credentials, raw provider payloads, personal data or mutations leave this module.
const origins = Object.freeze({cloudflare_primary:'https://api.cloudflare.com/client/v4',cloudflare_rooms:'https://api.cloudflare.com/client/v4',render:'https://api.render.com/v1',github:'https://api.github.com',vercel:'https://api.vercel.com'});
const aliases = Object.freeze({cloudflare_primary:['CLOUDFLARE_PRIMARY_API_TOKEN'],cloudflare_rooms:['CLOUDFLARE_ROOMS_API_TOKEN'],render:['RENDER_API_KEY'],github:['GITHUB_TOKEN'],vercel:['VERCEL_TOKEN']});
const validId = (s) => typeof s === 'string' && /^[A-Za-z0-9_-]{1,128}$/.test(s);
const validRepo = (s) => typeof s === 'string' && /^ed0668822\/(Aurelis-Music|Aurelis-Models|Aurelis-Operations)$/.test(s);
const finite = n => typeof n === 'number' && Number.isFinite(n) ? n : null;
const safeEnum = (s, allowed) => allowed.includes(s) ? s : 'unknown';
const list = x => Array.isArray(x) ? x : null;
const status = (name, platform, state, detail, http=null, data=null) => ({name,platform,state,detail,http,data});
const count = (x, f) => x.filter(f).length;
const summarizeRuns = (a) => {
  if(!Array.isArray(a)) throw new Error('schema');
  return {sample:a.length,successful:count(a,x=>x.conclusion==='success'),failed:count(a,x=>x.conclusion==='failure'),pending:count(a,x=>['queued','in_progress','pending','waiting','requested'].includes(x.status))};
};
function latestMetric(a) {
  if(!Array.isArray(a)) throw new Error('schema');
  const points=a.flatMap(s=>Array.isArray(s.values)?s.values:[]).filter(p=>finite(p.value)!==null&&Number.isFinite(Date.parse(p.timestamp)));
  points.sort((a,b)=>Date.parse(b.timestamp)-Date.parse(a.timestamp));
  return {value:points[0]?.value??null,observedAt:points[0]?new Date(points[0].timestamp).toISOString():null,samples:points.length};
}
export async function collectOperations({env=process.env,fetcher=globalThis.fetch,now=Date.now()}={}) {
  const observedAt=new Date(now).toISOString();
  // An operator must verify the actual credential policy in the provider dashboard.
  // Successful GET calls prove access, never the absence of write scopes.
  const confirmed=new Set(String(env.OPERATIONS_READ_ONLY_CONFIRMED||'').split(',').map(x=>x.trim()));
  const credentials=Object.fromEntries(Object.entries(aliases).map(([p,names])=>[p,names.map(n=>env[n]).find(v=>typeof v==='string'&&v.trim())]));
  const probes=[];
  const add=(platform,name,permission,path,project)=>probes.push({platform,name,permission,path,project});
  const cfIds=[['primary',env.CLOUDFLARE_PRIMARY_ACCOUNT_ID],['rooms',env.CLOUDFLARE_ROOMS_ACCOUNT_ID]];
  for(const [label,id] of cfIds){
    const platform='cloudflare_'+label;
    const scopedId=validId(id)&&cfIds[0][1]!==cfIds[1][1]?id:null;
    add(platform,label+'.workers','Workers Metadata Read-Only',scopedId?'/accounts/'+scopedId+'/workers/scripts':null,x=>{const a=list(x.result);if(!a)throw new Error('schema');return {visible:a.length,aurelis:count(a,w=>['aurelis-presence','rooms'].includes(w.id||w.name))};});
    add(platform,label+'.d1','D1 Metadata Read',scopedId?'/accounts/'+scopedId+'/d1/database':null,x=>{const a=list(x.result);if(!a)throw new Error('schema');return {visible:a.length,aurelis:count(a,d=>['aurelis-usage','aurelis-operations'].includes(d.name))};});
  }
  const repo=env.GITHUB_REPO||'ed0668822/Aurelis-Music';
  for(const r of [...new Set([repo,'ed0668822/Aurelis-Models'])]){
    add('github',r+'.actions','Actions Read',validRepo(r)?'/repos/'+r+'/actions/runs?per_page=20&branch=main':null,x=>summarizeRuns(x.workflow_runs));
    add('github',r+'.releases','Contents Read',validRepo(r)?'/repos/'+r+'/releases?per_page=10':null,x=>{if(!Array.isArray(x))throw new Error('schema');return {visible:x.length,published:count(x,r=>!r.draft)};});
  }
  const render=env.RENDER_SERVICE_ID;
  add('render','service','Services Read',validId(render)?'/services/'+render:null,x=>({suspension:safeEnum(x.suspended,['suspended','not_suspended']),plan:safeEnum(x.serviceDetails?.plan,['free','starter','standard','pro','pro_plus'])}));
  add('render','deploys','Deploys Read',validId(render)?'/services/'+render+'/deploys?limit=10':null,x=>{if(!Array.isArray(x))throw new Error('schema');return {visible:x.length,live:count(x,r=>(r.deploy||r).status==='live'),failed:count(x,r=>['build_failed','update_failed','pre_deploy_failed'].includes((r.deploy||r).status))};});
  for(const metric of ['cpu','memory','http-requests','http-latency','bandwidth']){
    const q=new URLSearchParams({resource:render||'',startTime:new Date(now-3600000).toISOString(),endTime:observedAt,resolutionSeconds:'300'});
    add('render',metric,'Metrics Read',validId(render)?'/metrics/'+metric+'?'+q:null,latestMetric);
  }
  const team=env.VERCEL_TEAM_ID, project=env.OPERATIONS_VERCEL_PROJECT_ID||'aurelis-control-center';
  const vq=new URLSearchParams({projectId:project,limit:'10',target:'production'});if(validId(team))vq.set('teamId',team);
  add('vercel','deployments','Deployments Read',validId(project)?'/v6/deployments?'+vq:null,x=>{const a=list(x.deployments);if(!a)throw new Error('schema');return {visible:a.length,ready:count(a,d=>(d.readyState||d.state)==='READY'),failed:count(a,d=>(d.readyState||d.state)==='ERROR')};});
  async function run(p){
    const {name,platform,permission,path,project}=p;
    const out=(state,detail,http=null,data=null)=>status(name,platform,state,detail,http,data);
    if(!path)return out('configuration_missing','Falta identificador de recurso');
    if(!credentials[platform])return out('credential_missing','Falta token de lectura');
    if(!confirmed.has(platform))return out('scope_unverified','Confirme que el token solo concede lectura');
    try{
      const r=await fetcher(origins[platform]+path,{method:'GET',redirect:'error',cache:'no-store',headers:{Authorization:'Bearer '+credentials[platform],Accept:'application/json',...(platform==='github'?{'X-GitHub-Api-Version':'2022-11-28'}:{})},signal:AbortSignal.timeout(4500)});
      if(r.status===401)return out('unauthorized','Credencial inválida o vencida',401);
      if(r.status===403)return out('permission_denied','Revisar '+permission+' o alcance del recurso',403);
      if(r.status===404)return out('resource_unverified','Recurso no localizado o fuera del alcance',404);
      if(r.status===429)return out('rate_limited','Límite de solicitudes; no reintentar ahora',429);
      if(!r.ok)return out('provider_error','Respuesta no satisfactoria del proveedor',r.status);
      const raw=await r.json();
      if(platform.startsWith('cloudflare_')&&raw.success!==true)return out('provider_error','Cloudflare no confirmó éxito',r.status);
      const data=project(raw);
      if(Object.hasOwn(data,'samples')&&data.samples===0)return out('no_data','Sin muestras en la ventana',r.status,data);
      return out('available','Lectura confirmada; no certifica permisos exclusivos de lectura',r.status,data);
    }catch{return out('unavailable','Tiempo agotado, red o esquema no válido');}
  }
  const results=[];
  // Fixed budget, no retries, max four parallel calls.
  for(let i=0;i<probes.length;i+=4)results.push(...await Promise.all(probes.slice(i,i+4).map(run)));
  const accessible=results.filter(r=>r.state==='available');
  const alerts=results.filter(r=>!['available','no_data'].includes(r.state)).map(r=>({source:r.platform,resource:r.name,state:r.state,evidence:r.detail,observedAt}));
  const failures=accessible.filter(r=>(r.data?.failed??0)>0).map(r=>({source:r.platform,resource:r.name,evidence:r.data.failed+' fallos en la muestra consultada',observedAt}));
  const summary=accessible.length===0?'No hay datos operativos verificados. Revisa las conexiones.':accessible.length+' de '+results.length+' consultas devolvieron datos verificables. '+alerts.length+' requieren revisión. '+(failures.length?failures.length+' fuentes muestran fallos en sus muestras.':'No se identificaron fallos en las muestras consultadas; esto no demuestra salud global.');
  return {schemaVersion:1,observedAt,connections:Object.entries(aliases).map(([platform,names])=>({platform,variable:names[0],configured:!!credentials[platform],readOnlyConfirmed:confirmed.has(platform),available:results.filter(r=>r.platform===platform&&r.state==='available').length,total:results.filter(r=>r.platform===platform).length})),model:{status:'collecting_data',parameters:19778,precision:'FP64',validated:false},summary,coverage:{available:accessible.length,total:results.length},alerts,failures,results};
}
