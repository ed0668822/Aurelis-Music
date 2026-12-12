// Vercel server-side operations inference. Reject unapproved or unsigned artifacts.
import {createPublicKey,verify,createHash} from 'node:crypto';
import {createFP64Model,PARAMETER_COUNT} from './model.mjs';
import {FEATURE_NAMES,validateWindow,makeWindow} from '../history/features.mjs';
const TARGETS=[0,7,8,17,23,24],SEQ=12,SLOT=300000;
const finite=x=>typeof x==='number'&&Number.isFinite(x);
const same=(a,b)=>Array.isArray(a)&&a.length===b.length&&a.every((v,i)=>v===b[i]);
const array=(a,n,fn=finite)=>Array.isArray(a)&&a.length===n&&a.every(fn);
function pass(e){
  return e&&finite(e.meanBaselineMSE)&&e.meanBaselineMSE>0&&finite(e.persistenceMeanMAE)&&e.persistenceMeanMAE>0
    &&finite(e.reconstructionMSE)&&e.reconstructionMSE>=0&&e.reconstructionMSE<=.95*e.meanBaselineMSE
    &&finite(e.forecastMeanMAE)&&e.forecastMeanMAE>=0&&e.forecastMeanMAE<=.95*e.persistenceMeanMAE
    &&array(e.forecastMAE,6,x=>finite(x)&&x>=0)&&array(e.persistenceMAE,6,x=>finite(x)&&x>=0)
    &&Math.abs(e.forecastMeanMAE-e.forecastMAE.reduce((s,x)=>s+x,0)/6)<1e-9
    &&Math.abs(e.persistenceMeanMAE-e.persistenceMAE.reduce((s,x)=>s+x,0)/6)<1e-9
    &&array(e.targetSamples,6,x=>Number.isSafeInteger(x)&&x>=100)
    &&e.forecastMAE.every((x,i)=>x<=1.1*e.persistenceMAE[i]+1e-12);
}
export function loadApprovedModel({manifestBytes,signature,publicKey}){
  if(!(typeof manifestBytes==='string'||Buffer.isBuffer(manifestBytes))||Buffer.byteLength(manifestBytes)>2_000_000)throw Error('Invalid model size');
  if(typeof signature!=='string'||!/^[A-Za-z0-9_-]{86}$/.test(signature)||typeof publicKey!=='string')throw Error('Missing model authentication');
  const key=createPublicKey(publicKey);
  if(key.asymmetricKeyType!=='ed25519'||!verify(null,Buffer.from(manifestBytes),key,Buffer.from(signature,'base64url')))throw Error('Unverified model signature');
  const m=JSON.parse(manifestBytes),e=m.evaluation;
  if(m.kind!=='real_candidate'||m.approved!==true||m.evaluationPassed!==true||m.precision!=='FP64'||m.parameterCount!==PARAMETER_COUNT
     ||!same(m.featureNames,FEATURE_NAMES)||!same(m.targetIndices,TARGETS)||m.sequenceLength!==SEQ
     ||!array(m.normalization?.mean,40)||!array(m.normalization?.scale,40,x=>finite(x)&&x>=1e-6)
     ||!finite(m.anomalyThreshold)||m.anomalyThreshold<=0
     ||!e||!Number.isSafeInteger(e.windows)||e.windows<6912||!Number.isSafeInteger(e.spanSlots)||e.spanSlots<8640||e.windows/e.spanSlots<.8
     ||!finite(e.coverage)||e.coverage<.75||e.coverage>1||!pass(e.validation)||!pass(e.test))
    throw Error('Model approval gate not met');
  return {network:createFP64Model(m),manifest:m,sha256:createHash('sha256').update(manifestBytes).digest('hex')};
}
const fallback=(reason,report)=>({mode:'statistical',validated:false,parameters:PARAMETER_COUNT,precision:'FP64',reason,
  anomalies:[],predictions:[],observations:[...(report?.failures||[]),...(report?.alerts||[])].slice(0,40),
  explanation:'Resumen basado en observaciones y reglas. No se generan predicciones neuronales sin un modelo aprobado y datos suficientes.'});
export function analyzeOperations(report,{approvedModel,history=[],now=Date.now()}={}){
  if(!approvedModel)return fallback('model_not_approved',report);
  try{
    const {network,manifest:m,sha256}=approvedModel;
    const current=makeWindow(report,now);validateWindow(current);
    if(current.featureCount<30)return fallback('insufficient_feature_coverage',report);
    const rows=history.filter(w=>w.windowStart<current.windowStart).sort((a,b)=>a.windowStart-b.windowStart).slice(-SEQ+1).concat(current);
    if(rows.length!==SEQ)return fallback('insufficient_history',report);
    for(let i=0;i<rows.length;i++){
      validateWindow(rows[i]);if(rows[i].featureCount<30||rows[i].observedAt>now||(i>0&&rows[i].windowStart-rows[i-1].windowStart!==SLOT))return fallback('history_gap_or_low_coverage',report);
    }
    const normalized=rows.map(w=>w.values.map((x,i)=>w.mask[i]?Math.max(-20,Math.min(20,(x-m.normalization.mean[i])/m.normalization.scale[i])):0));
    const last=normalized.at(-1),recon=network.reconstruct(last);
    const errors=last.map((x,i)=>current.mask[i]?(recon[i]-x)**2:null);
    const score=errors.reduce((s,x)=>s+(x??0),0)/current.featureCount;
    const {prediction}=network.predict(normalized);
    if(!finite(score)||!Array.from(prediction).every(finite))return fallback('non_finite_inference',report);
    const anomaly=score>m.anomalyThreshold;
    const anomalies=anomaly?errors.map((x,i)=>({feature:FEATURE_NAMES[i],error:x,observed:current.values[i]})).filter(x=>x.error!==null).sort((a,b)=>b.error-a.error).slice(0,3):[];
    const predictions=TARGETS.map((i,j)=>({feature:FEATURE_NAMES[i],value:Math.max(0,prediction[j]*m.normalization.scale[i]+m.normalization.mean[i]),horizonMinutes:5,validationMAENormalized:m.evaluation.test.forecastMAE[j]})).filter(x=>finite(x.value));
    if(predictions.length!==6)return fallback('non_finite_prediction',report);
    return {mode:'neural',validated:true,parameters:PARAMETER_COUNT,precision:'FP64',modelSha256:sha256,observedAt:new Date(current.observedAt).toISOString(),
      score,threshold:m.anomalyThreshold,anomaly,anomalies,predictions,
      explanation:anomaly?'Desviación respecto a patrones aprendidos. No identifica por sí sola una causa.':'No se superó el umbral aprendido; no demuestra ausencia de fallos.'};
  }catch{return fallback('inference_or_history_invalid',report);}
}
export function createOperationsAnalyzer({loadModel,readHistory,publicKey,enabled=false,clock=Date.now}={}){
  let verified=null,verifiedAt=0;
  return async report=>{
    if(!enabled)return fallback('model_disabled',report);
    if(typeof loadModel!=='function'||typeof readHistory!=='function'||typeof publicKey!=='string'||!publicKey.trim())return fallback('model_or_history_not_connected',report);
    try{
      if(!verified||clock()-verifiedAt>=300000||clock()<verifiedAt){verified=null;const artifact=await loadModel();if(!artifact)return fallback('model_not_approved',report);verified=loadApprovedModel({manifestBytes:artifact.manifestBytes,signature:artifact.signature,publicKey});verifiedAt=clock();}
      const now=clock();const current=makeWindow(report,now);
      const history=await readHistory({after:current.windowStart-(SEQ-1)*SLOT,before:current.windowStart,limit:SEQ-1});
      if(!Array.isArray(history)||history.length>SEQ-1)return fallback('history_invalid',report);
      return analyzeOperations(report,{approvedModel:verified,history,now});
    }catch{return fallback('model_or_history_unavailable',report);}
  };
}
