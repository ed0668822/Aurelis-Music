import {collectOperations} from './collector.mjs';

// Integrate with the existing panel's server-side authentication and private response handling.
// Never mount this route without authorize(req), and never forward credential values.
export function createOperationsHandler({authorize,collect=collectOperations,ttlMs=300000,clock=Date.now}={}){
  if(typeof authorize!=='function')throw new TypeError('Existing administrator authentication is required');
  if(!Number.isFinite(ttlMs)||ttlMs<300000)throw new TypeError('Minimum cache duration: 5 minutes');
  let cached=null,inFlight=null;
  return async function operationsSummary(req,res){
    res.setHeader('Cache-Control','private, no-store');
    res.setHeader('X-Content-Type-Options','nosniff');
    res.setHeader('Content-Type','application/json; charset=utf-8');
    const send=(status,body)=>{res.statusCode=status;res.end(JSON.stringify(body));};
    if(req.method!=='GET'){res.setHeader('Allow','GET');return send(405,{error:'method_not_allowed'});}
    try{if(await authorize(req)!==true)return send(401,{error:'unauthorized'});}
    catch{return send(401,{error:'unauthorized'});}
    const now=clock();
    if(cached&&now-cached.cachedAt<ttlMs)return send(200,cached.report);
    try{
      if(!inFlight)inFlight=Promise.resolve().then(()=>collect()).then(report=>{
        const safe={schemaVersion:report.schemaVersion,observedAt:report.observedAt,connections:report.connections,model:report.model,summary:report.summary,coverage:report.coverage,alerts:report.alerts,failures:report.failures,results:report.results};
        cached={cachedAt:clock(),report:safe};return safe;
      }).finally(()=>{inFlight=null;});
      return send(200,await inFlight);
    }catch{
      if(cached)return send(200,{...cached.report,stale:true});
      return send(503,{error:'operational_data_unavailable'});
    }
  };
}
