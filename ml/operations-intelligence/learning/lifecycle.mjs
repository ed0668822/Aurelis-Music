// Continuous learning policy: planning only, no automatic publishing or paid jobs.
import {createHash} from 'node:crypto';
import {loadApprovedModel} from '../neural/inference.mjs';
const SLOT=300000,DAY=86400000;
const validCount=x=>Number.isSafeInteger(x)&&x>=0;
export function planLearning({windows,spanSlots,coverage,newWindows,lastAttemptAt,lastApprovedAt,trainingEnabled=false,now=Date.now()}={}){
  const base={windows:validCount(windows)?windows:null,requiredWindows:6912,shouldTrain:false};
  if(!validCount(windows)||!validCount(spanSlots)||!Number.isFinite(coverage)||coverage<0||coverage>1)return {...base,state:'unavailable',reason:'No existe historial verificable'};
  if(windows<6912||spanSlots<8640||windows/spanSlots<.8||coverage<.75)return {...base,state:'collecting',reason:'Historial o cobertura insuficiente'};
  if(!trainingEnabled)return {...base,state:'ready_for_review',reason:'Entrenamiento real pendiente de autorización'};
  if(!validCount(newWindows))return {...base,state:'unavailable',reason:'No se conoce el historial nuevo'};
  if(lastAttemptAt!=null&&(!Number.isSafeInteger(lastAttemptAt)||lastAttemptAt>now))return {...base,state:'unavailable',reason:'Fecha de entrenamiento inválida'};
  if(lastApprovedAt!=null&&(!Number.isSafeInteger(lastApprovedAt)||lastApprovedAt>now))return {...base,state:'unavailable',reason:'Fecha de aprobación inválida'};
  if(lastAttemptAt!=null&&now-lastAttemptAt<7*DAY)return {...base,state:'cooldown',reason:'Una evaluación como máximo cada siete días'};
  if(lastApprovedAt!=null&&newWindows<2016)return {...base,state:'collecting',reason:'Se requieren 2.016 ventanas nuevas para reevaluar'};
  return {...base,state:'eligible',shouldTrain:true,reason:'Historial suficiente; requiere ejecución privada y presupuesto disponible'};
}
const hash=x=>createHash('sha256').update(x).digest('hex');
const digest=x=>typeof x==='string'&&/^[a-f0-9]{64}$/.test(x);
export function assessReplacement({candidate,incumbent,comparison}={}){
  if(!candidate||candidate.kind!=='real_candidate'||candidate.approved!==false||candidate.evaluationPassed!==true)return {eligible:false,reason:'candidate_not_validated'};
  if(!incumbent)return {eligible:true,reason:'first_candidate_requires_independent_review'};
  // Both versions must be evaluated by a trusted evaluator on precisely the same fresh holdout.
  if(!comparison||!digest(comparison.holdoutSha256)||!digest(comparison.candidateSha256)||!digest(comparison.incumbentSha256)||comparison.candidateSha256===comparison.incumbentSha256||!Number.isSafeInteger(comparison.samples)||comparison.samples<144)return {eligible:false,reason:'common_holdout_required'};
  const a=comparison.candidate,b=comparison.incumbent;
  if(!a||!b||![a.reconstructionMSE,a.forecastMeanMAE,b.reconstructionMSE,b.forecastMeanMAE].every(x=>Number.isFinite(x)&&x>=0)||b.reconstructionMSE<=0||b.forecastMeanMAE<=0)return {eligible:false,reason:'invalid_comparison'};
  if(!Array.isArray(a.forecastMAE)||!Array.isArray(b.forecastMAE)||a.forecastMAE.length!==6||b.forecastMAE.length!==6||!a.forecastMAE.every((x,i)=>Number.isFinite(x)&&x>=0&&Number.isFinite(b.forecastMAE[i])&&b.forecastMAE[i]>=0&&x<=1.1*b.forecastMAE[i]+1e-12))return {eligible:false,reason:'target_regression'};
  const nonregression=a.reconstructionMSE<=b.reconstructionMSE&&a.forecastMeanMAE<=b.forecastMeanMAE;
  const improvement=a.reconstructionMSE<=.95*b.reconstructionMSE||a.forecastMeanMAE<=.95*b.forecastMeanMAE;
  return {eligible:nonregression&&improvement,reason:nonregression&&improvement?'independent_review_required':'incumbent_not_improved'};
}
// Registry adapter must implement an atomic compare-and-swap and immutable artifact storage.
// Only an authenticated release operator invokes promotion/rollback. No public write route.
export async function promoteModel({registry,artifact,publicKey,expectedActive,review,authorize}={}){
  if(typeof authorize!=='function'||await authorize()!==true)throw Error('Release authorization required');
  if(!registry||typeof registry.getActive!=='function'||typeof registry.putImmutable!=='function'||typeof registry.compareAndSwap!=='function')throw Error('Atomic registry required');
  const approved=loadApprovedModel({manifestBytes:artifact?.manifestBytes,signature:artifact?.signature,publicKey});
  if(!review||review.approved!==true||review.modelSha256!==approved.sha256||typeof review.reviewId!=='string'||!review.reviewId.trim())throw Error('Independent review required');
  const active=await registry.getActive();
  if((active?.sha256??null)!==(expectedActive??null))throw Error('Active model changed');
  if(active?.sha256===approved.sha256)return {changed:false,sha256:approved.sha256};
  if(active&&(!review.comparison||review.comparison.candidateSha256!==approved.sha256||review.comparison.incumbentSha256!==active.sha256||!assessReplacement({candidate:{...approved.manifest,approved:false},incumbent:active,comparison:review.comparison}).eligible))throw Error('Replacement comparison required');
  await registry.putImmutable(approved.sha256,{manifestBytes:artifact.manifestBytes,signature:artifact.signature});
  const next={sha256:approved.sha256,previousSha256:active?.sha256??null,reviewId:review.reviewId,activatedAt:Date.now()};
  if(await registry.compareAndSwap(expectedActive??null,next)!==true)throw Error('Concurrent release; previous active model retained');
  return {changed:true,sha256:next.sha256};
}
export async function rollbackModel({registry,publicKey,expectedActive,authorize}={}){
  if(typeof authorize!=='function'||await authorize()!==true)throw Error('Release authorization required');
  const active=await registry.getActive();
  if(!active||active.sha256!==expectedActive||!digest(active.previousSha256))throw Error('No matching rollback version');
  const previous=await registry.getImmutable(active.previousSha256);
  const approved=loadApprovedModel({manifestBytes:previous?.manifestBytes,signature:previous?.signature,publicKey});
  if(approved.sha256!==active.previousSha256)throw Error('Rollback artifact mismatch');
  const next={sha256:approved.sha256,previousSha256:active.sha256,reviewId:'rollback',activatedAt:Date.now()};
  if(await registry.compareAndSwap(expectedActive,next)!==true)throw Error('Concurrent release; retry review');
  return {changed:true,sha256:next.sha256};
}
