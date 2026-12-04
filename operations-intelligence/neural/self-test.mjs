import {createFP64Model,PARAMETER_COUNT,WEIGHT_SIZES} from './model.mjs';
// Deterministic arithmetic probe, not a trained model, and never used for forecasts.
export function testRuntime({clock=Date.now}={}){
 const started=performance.now();
 try{
  const weights=Object.fromEntries(Object.entries(WEIGHT_SIZES).map(([name,size])=>[name,new Float64Array(size)]));
  weights['decoder2.bias'][0]=.125;weights['head.bias'][0]=.25;
  const model=createFP64Model({architectureVersion:1,precision:'FP64',parameterCount:PARAMETER_COUNT,weights});
  const x=new Float64Array(40),recon=model.reconstruct(x),{prediction,hidden}=model.predict([x,x]);
  const passed=recon instanceof Float64Array&&prediction instanceof Float64Array&&hidden instanceof Float64Array&&recon.length===40&&prediction.length===6&&hidden.length===46&&recon[0]===.125&&prediction[0]===.25&&Array.from(hidden).every(v=>v===0)&&Array.from(recon).slice(1).every(v=>v===0)&&Array.from(prediction).slice(1).every(v=>v===0);
  return {state:passed?'passed':'failed',checkedAt:new Date(clock()).toISOString(),durationMs:Math.round((performance.now()-started)*1000)/1000,kind:'synthetic_runtime_probe'};
 }catch{return {state:'failed',checkedAt:new Date(clock()).toISOString(),durationMs:null,kind:'synthetic_runtime_probe'};}
}
