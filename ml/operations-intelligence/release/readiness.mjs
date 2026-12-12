// No secret values are exposed. Presence of a credential is not a scope verification.
const tokens={cloudflare_primary:'CLOUDFLARE_PRIMARY_API_TOKEN',cloudflare_rooms:'CLOUDFLARE_ROOMS_API_TOKEN',render:'RENDER_API_KEY',github:'GITHUB_TOKEN',vercel:'VERCEL_TOKEN'};
const present=(env,k)=>typeof env[k]==='string'&&env[k].trim().length>0;
export function releaseReadiness({env=process.env,report=null,history=null,panelIntegrated=false,authenticatedSmokePassed=false}={}){
 const confirmed=new Set(String(env.OPERATIONS_READ_ONLY_CONFIRMED||'').split(',').map(s=>s.trim()));
 const connections=Object.entries(tokens).map(([platform,variable])=>{
   const c=report?.connections?.find(x=>x.platform===platform);
   const verified=!!c&&c.total>0&&c.available===c.total;
   return {platform,variable,configured:present(env,variable),scopeAttested:confirmed.has(platform),verified};
 });
 const blockers=[];
 if(connections.some(c=>!c.configured||!c.scopeAttested||!c.verified))blockers.push('runtime_connections_unverified');
 if(!present(env,'OPERATIONS_D1_DATABASE_ID'))blockers.push('history_database_not_configured');
 if(history?.writerVerified!==true)blockers.push('history_writer_not_verified');
 if(!panelIntegrated)blockers.push('original_panel_not_integrated');
 if(!authenticatedSmokePassed)blockers.push('authenticated_smoke_test_pending');
 const neuralReady=report?.intelligence?.validated===true&&report.intelligence.mode==='neural'&&!report.stale;
 return {betaReady:blockers.length===0,neuralReady,connections,blockers,mode:neuralReady?'neural':'statistical'};
}
