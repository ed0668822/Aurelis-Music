import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {observeAccountHistory} from './account-history.mjs';
test('account count deduplicates across sessions and persists only sketch',async()=>{
 let state,writes=0;
 const storage={transaction:async fn=>fn({get:async()=>state,put:async(k,v)=>{assert.equal(k,'account-history-v1');state=structuredClone(v);writes++;}})};
 const tags=Array.from({length:1000},(_,i)=>createHash('sha256').update('synthetic'+i).digest('hex'));
 const now=Date.parse('2026-12-03T00:00:00Z');
 const first=await observeAccountHistory(storage,tags,now);
 assert.ok(Math.abs(first.historicalAccountsEstimate-1000)<45);
 assert.equal(first.historicalAccountsSince,new Date(now).toISOString());
 const second=await observeAccountHistory(storage,[...tags,'invalid'],now+1000);
 assert.equal(second.historicalAccountsEstimate,first.historicalAccountsEstimate);
 assert.equal(writes,1);assert.deepEqual(Object.keys(state).sort(),['registers','startedAt']);assert.equal(state.registers.length,4096);
 assert.equal((await observeAccountHistory({transaction:()=>{throw Error('test');}},tags)).historicalAccountsEstimate,null);
});
