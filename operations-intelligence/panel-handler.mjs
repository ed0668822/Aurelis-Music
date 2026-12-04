import {collectOperations} from './collector.mjs';
import {collectAdditional} from './operational-sources.mjs';
import {createOperationsAnalyzer} from './neural/inference.mjs';
import {testRuntime} from './neural/self-test.mjs';

// Integrate with the existing panel's server-side authentication and private response handling.
// Never mount this route without authorize(req), and never forward credential values.
export function createOperationsHandler({authorize,collect=collectOperations,additional=collectAdditional,readIntelligenceReport,readRenderRoomSnapshot,loadModel,readHistory,modelPublicKey,readLearningStatus,neuralEnabled=false,ttlMs=300000,clock=Date.now}={}){
  if(typeof authorize!=='function')throw new TypeError('Existing administrator authentication is required');
  if(!Number.isFinite(ttlMs)||ttlMs<300000)throw new TypeError('Minimum cache duration: 5 minutes');
  const analyze=createOperationsAnalyzer({loadModel,readHistory,publicKey:modelPublicKey,enabled:neuralEnabled,clock});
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
      if(!inFlight)inFlight=Promise.all([collect(),additional({readIntelligenceReport,readRenderRoomSnapshot})]).then(async ([report,extra])=>{
        const safe={schemaVersion:report.schemaVersion,observedAt:report.observedAt,connections:report.connections,model:report.model,summary:report.summary,coverage:report.coverage,alerts:report.alerts,failures:report.failures,results:report.results};
        safe.operational=extra;
        const incomplete=extra.results.filter(r=>!['available','no_data'].includes(r.state));
        safe.alerts=[...safe.alerts,...incomplete.map(r=>({source:r.name,state:r.state,evidence:r.detail||r.state,observedAt:r.observedAt}))];
        safe.summary+=' Fuentes agregadas: '+extra.results.filter(r=>r.state==='available').length+' de '+extra.results.length+' disponibles.';
        if(!extra.roomTotals.complete)safe.summary+=' El total de salas es parcial o desconocido.';
        const runtime=testRuntime({clock});
        safe.intelligence=runtime.state==='passed'?await analyze(safe):{mode:'statistical',validated:false,reason:'runtime_self_test_failed',predictions:[],anomalies:[],explanation:'La prueba interna FP64 falló; se ha bloqueado la inferencia neuronal.'};
        safe.intelligence.runtime=runtime;
        if(typeof readLearningStatus==='function'){
          try{const l=await readLearningStatus();safe.learning={state:typeof l?.state==='string'?l.state:'unavailable',windows:Number.isSafeInteger(l?.windows)&&l.windows>=0?l.windows:null,requiredWindows:6912,reason:typeof l?.reason==='string'?l.reason:'Historial sin verificar'};}
          catch{safe.learning={state:'unavailable',windows:null,requiredWindows:6912,reason:'No se pudo consultar el historial'};}
        }
        safe.model={...safe.model,status:safe.intelligence.validated?'validated_inference':'statistical_fallback',validated:safe.intelligence.validated};
        cached={cachedAt:clock(),report:safe};return safe;
      }).finally(()=>{inFlight=null;});
      return send(200,await inFlight);
    }catch{
      if(cached)return send(200,{...cached.report,stale:true});
      return send(503,{error:'operational_data_unavailable'});
    }
  };
}
