import assert from 'node:assert/strict';
import {collectAdditional,projectIntelligenceReport} from './operational-sources.mjs';
import {createOperationsHandler} from './panel-handler.mjs';
const now=1796313600000, start=now-now%900000-900000, stamp=new Date(now).toISOString();
const env={CLOUDFLARE_PRIMARY_ACCOUNT_ID:'a'.repeat(32),CLOUDFLARE_ROOMS_ACCOUNT_ID:'b'.repeat(32),CLOUDFLARE_PRIMARY_API_TOKEN:'primary-test',CLOUDFLARE_ROOMS_API_TOKEN:'rooms-test',OPERATIONS_READ_ONLY_CONFIRMED:'cloudflare_primary,cloudflare_rooms'};
const music={schemaVersion:1,windowStart:start,windowEnd:start+900000,devices:{reporting:4,enabled:3,used:2,modelReady:2,secret:'private'},integrity:{checked:2,passed:2,failed:0},components:{automix:{attempted:6,success:4,failed:1,fallback:1,cancelled:0,errors:{io:1}},unknown:{secret:'private'}}};
const calls=[];
const response=(status,body)=>({status,ok:status===200,json:async()=>body});
const fetcher=async(url,opts)=>{
  calls.push({url,opts});assert.equal(opts.redirect,'error');
  if(url.endsWith('/graphql')){
    assert.equal(opts.method,'POST');
    const b=JSON.parse(opts.body);assert.ok(b.query.startsWith('query '));assert.ok(!b.query.includes('mutation'));
    if(b.variables.scriptName==='rooms'){assert.equal(opts.headers.Authorization,'Bearer rooms-test');return response(403,{});}
    assert.equal(opts.headers.Authorization,'Bearer primary-test');
    return response(200,{data:{viewer:{accounts:[{workersInvocationsAdaptive:[{sum:{requests:10,errors:1,subrequests:2},quantiles:{cpuTimeP50:100,cpuTimeP99:200}}]}]}}});
  }
  assert.equal(opts.method,'GET');assert.equal(opts.headers.Authorization,undefined);
  const {hostname}=new URL(url);
  assert.ok(hostname!=='onrender.com'&&!hostname.endsWith('.onrender.com'));
  if(url.endsWith('/v2/stats'))return response(200,{schemaVersion:2,asOf:stamp,activeSessions:5,activeInstallations:4,activeUniqueAccounts:2,historicalInstallationsEstimate:70,historicalInstallationsComplete:false,private:'private'});
  if(url.endsWith('/capacity'))return response(200,{schemaVersion:1,provider:'cloudflare',allocatedRooms:3,roomLimit:40,observedAtMs:now,acceptingNewRooms:true});
  return response(200,{activeRooms:2,connectedMembers:3});
};
const extra=await collectAdditional({env,fetcher,now,readIntelligenceReport:async()=>music});
assert.equal(calls.length,5);
assert.equal(extra.results.find(x=>x.name==='cloudflare_primary.analytics').data.requests,10);
assert.equal(extra.results.find(x=>x.name==='cloudflare_rooms.analytics').state,'permission_denied');
assert.equal(extra.results.find(x=>x.name==='music.intelligence').data.components.automix.failed,1);
assert.deepEqual(extra.roomTotals,{complete:false,providers:1,activeRooms:2,connectedMembers:3});
assert.ok(!JSON.stringify(extra).includes('private'));assert.ok(!JSON.stringify(extra).includes('primary-test'));
const both=await collectAdditional({env,fetcher,now,readRenderRoomSnapshot:async()=>({activeRooms:1,connectedMembers:2,observedAt:stamp})});
assert.deepEqual(both.roomTotals,{complete:true,providers:2,activeRooms:3,connectedMembers:5});
const blocked=await collectAdditional({env:{...env,OPERATIONS_READ_ONLY_CONFIRMED:'none'},fetcher,now});
assert.ok(blocked.results.filter(x=>x.name.endsWith('.analytics')).every(x=>x.state==='scope_unverified'));
assert.equal(projectIntelligenceReport({...music,windowEnd:now+900000},now),null);
assert.equal(projectIntelligenceReport({...music,devices:{...music.devices,enabled:20}},now),null);
let count=0, auth=false;
const handler=createOperationsHandler({authorize:()=>auth,clock:()=>now,collect:async()=>{count++;return {schemaVersion:1,observedAt:stamp,connections:[],model:{validated:false},summary:'Test',coverage:{},alerts:[],failures:[],results:[]};},additional:async()=>extra});
function call(method){return new Promise(resolve=>{const res={headers:{},setHeader(k,v){this.headers[k]=v;},end(body){resolve({status:this.statusCode,body:JSON.parse(body),headers:this.headers});}};handler({method},res);});}
assert.equal((await call('GET')).status,401);assert.equal(count,0);auth=true;
assert.equal((await call('POST')).status,405);
const [a,b]=await Promise.all([call('GET'),call('GET')]);assert.equal(count,1);assert.equal(a.status,200);assert.equal(b.status,200);assert.equal(a.body.operational.roomTotals.complete,false);assert.equal(a.headers['Cache-Control'],'private, no-store');assert.equal((await call('GET')).status,200);assert.equal(count,1);
console.log('Additional aggregate collection and authenticated adapter contracts passed');
