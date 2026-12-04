// Fixed public aggregate source. The existing API wrapper enforces administrator session.
const SOURCE='https://aurelis-presence.ed0668822.workers.dev/v2/stats';
const numeric=['activeSessions','activeInstallations','activeSignedInInstallations','activeUniqueAccounts','signedInInstallationsWithoutAccountIN','activeIdentitiesEstimate','unidentifiedSessions','historicalInstallationsEstimate','historicalInstallationsRelativeError','apkDownloads'];
const count=v=>Number.isSafeInteger(v)&&v>=0?v:null;
const date=v=>typeof v==='string'&&Number.isFinite(Date.parse(v))?new Date(v).toISOString():null;
export function sanitizePresence(d){
 if(d?.schemaVersion!==2||!date(d.asOf))return null;
 const out={schemaVersion:2,asOf:date(d.asOf)};
 for(const key of numeric)out[key]=typeof d[key]==='number'&&Number.isFinite(d[key])&&d[key]>=0?d[key]:null;
 for(const key of ['historicalInstallationsComplete','apkDownloadsStale'])out[key]=typeof d[key]==='boolean'?d[key]:null;
 out.apkDownloadsAsOf=date(d.apkDownloadsAsOf);
 const since=date(d.historicalAccountsSince),estimate=count(d.historicalAccountsEstimate);
 const valid=d.historicalAccountsScope==='observed_opt_in'&&since!==null&&Date.parse(since)<=Date.parse(out.asOf)&&estimate!==null;
 out.historicalAccountsEstimate=valid?estimate:null;
 out.historicalAccountsSince=valid?since:null;
 out.historicalAccountsScope=valid?'observed_opt_in':'unavailable';
 out.historicalAccountsRelativeError=valid&&typeof d.historicalAccountsRelativeError==='number'&&d.historicalAccountsRelativeError>=0&&d.historicalAccountsRelativeError<=1?d.historicalAccountsRelativeError:null;
 return out;
}
export default async function handler(req,res){
 res.setHeader('X-Content-Type-Options','nosniff');res.setHeader('Cache-Control','private, no-store');
 if(req.method!=='GET'){res.setHeader('Allow','GET');return res.status(405).json({error:'Método no permitido'});}
 try{const r=await fetch(SOURCE,{signal:AbortSignal.timeout(5000),redirect:'error',headers:{Accept:'application/json'}});if(!r.ok)throw Error('upstream');const d=sanitizePresence(await r.json());if(!d)throw Error('schema');return res.status(200).json(d);}
 catch{return res.status(502).json({error:'Presencia no disponible'});}
}
