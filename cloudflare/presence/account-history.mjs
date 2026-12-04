// Cardinality sketch: only aggregate registers and observation start are persisted.
const KEY='account-history-v1';
const SIZE=4096;
const TAG=/^[a-f0-9]{64}$/;
export function addAccount(registers,tag){
 if(!(registers instanceof Uint8Array)||registers.length!==SIZE||typeof tag!=='string'||!TAG.test(tag))return false;
 const d=Uint8Array.from(tag.match(/../g),x=>parseInt(x,16));
 const index=d[0]*16+(d[1]>>>4);
 let rank=1;for(let i=12;i<256;i++,rank++){if(d[i>>>3]&(128>>>(i&7)))break;}
 if(registers[index]>=rank)return false;
 registers[index]=rank;return true;
}
export function estimateAccounts(registers){
 let sum=0,empty=0;for(const rank of registers){sum+=2**-rank;if(!rank)empty++;}
 const raw=(.7213/(1+1.079/SIZE))*SIZE*SIZE/sum;
 return Math.round(empty&&raw<=2.5*SIZE?SIZE*Math.log(SIZE/empty):raw);
}
export async function observeAccountHistory(storage,tags,now=Date.now()){
 try{
  return await storage.transaction(async txn=>{
   const old=await txn.get(KEY);
   if(old&&(!(old.registers instanceof Uint8Array)||old.registers.length!==SIZE||!Number.isSafeInteger(old.startedAt)))throw Error('Invalid account sketch');
   const state=old?{registers:new Uint8Array(old.registers),startedAt:old.startedAt}:{registers:new Uint8Array(SIZE),startedAt:now};
   let changed=!old;
   for(const tag of tags)if(addAccount(state.registers,tag))changed=true;
   if(changed)await txn.put(KEY,state);
   return {historicalAccountsEstimate:estimateAccounts(state.registers),historicalAccountsSince:new Date(state.startedAt).toISOString(),historicalAccountsRelativeError:1.04/Math.sqrt(SIZE),historicalAccountsScope:'observed_opt_in'};
  });
 }catch{return {historicalAccountsEstimate:null,historicalAccountsSince:null,historicalAccountsRelativeError:null,historicalAccountsScope:'unavailable'};}
}
