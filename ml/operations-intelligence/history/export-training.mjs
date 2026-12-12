// Internal export only: use inside a trusted Worker/runner with the isolated D1 binding.
// The caller supplies an authenticated private sink. No HTTP route, public artifact or logging.
import {readWindows} from './store.mjs';
export async function exportTrainingWindows(db,{after,before,resolveKey,write,maxRows=30000}={}){
  if(!Number.isSafeInteger(after)||!Number.isSafeInteger(before)||after<0||before<=after||
     before-after>100*86400000||typeof write!=='function'||typeof resolveKey!=='function'||
     !Number.isInteger(maxRows)||maxRows<1||maxRows>30000)throw Error('Invalid private export bounds');
  let cursor=after,count=0;
  while(cursor<before&&count<maxRows){
    const limit=Math.min(288,maxRows-count);
    const rows=await readWindows(db,{after:cursor,before,limit,resolveKey});
    if(!rows.length)break;
    for(const w of rows){
      if(w.windowStart<cursor||w.windowStart>=before)throw Error('Unexpected exported window');
      await write(JSON.stringify({schemaVersion:w.schemaVersion,windowStart:w.windowStart,observedAt:w.observedAt,values:w.values,mask:w.mask,featureCount:w.featureCount})+'\n');
      count++;cursor=w.windowStart+300000;
    }
    if(rows.length<limit)break;
  }
  return {count,after,before,truncated:count===maxRows&&cursor<before};
}
