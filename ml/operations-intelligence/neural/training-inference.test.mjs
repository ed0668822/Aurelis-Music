import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {generateKeyPairSync,sign} from 'node:crypto';
import {loadApprovedModel,analyzeOperations,createOperationsAnalyzer} from './inference.mjs';
import {FEATURE_NAMES,makeWindow} from '../history/features.mjs';
const fixture=JSON.parse(readFileSync(process.argv[2],'utf8'));
assert.equal(fixture.kind,'synthetic_training_test');
assert.equal(fixture.approved,false);assert.equal(fixture.evaluationPassed,false);
assert.deepEqual(fixture.featureNames,FEATURE_NAMES);
assert.equal(fixture.parameterCount,19778);
assert.ok(Number.isFinite(fixture.evaluation.test.forecastMeanMAE));
const {privateKey,publicKey}=generateKeyPairSync('ed25519');
const pem=publicKey.export({type:'spki',format:'pem'});
function signed(m){const manifestBytes=JSON.stringify(m);return {manifestBytes,signature:sign(null,Buffer.from(manifestBytes),privateKey).toString('base64url'),publicKey:pem};}
assert.throws(()=>loadApprovedModel(signed(fixture)));
const simulated={...fixture,kind:'real_candidate',approved:true,evaluationPassed:true};
const stats={reconstructionMSE:.5,meanBaselineMSE:1,forecastMeanMAE:.5,persistenceMeanMAE:1,forecastMAE:Array(6).fill(.5),persistenceMAE:Array(6).fill(1),targetSamples:Array(6).fill(150)};
simulated.evaluation={...simulated.evaluation,windows:8640,spanSlots:8640,coverage:1,validation:stats,test:stats};
const artifact=signed(simulated);
const approved=loadApprovedModel(artifact);
assert.throws(()=>loadApprovedModel({...artifact,manifestBytes:artifact.manifestBytes+' '}));
assert.throws(()=>loadApprovedModel(signed({...simulated,evaluation:{...simulated.evaluation,coverage:.1}})));
const now=1796313600000,stamp=new Date(now).toISOString();
const entry=(name,data,platform='')=>({name,state:'available',data,platform});
const p={activeSessions:4,activeInstallations:3,activeSignedInInstallations:2,activeUniqueAccounts:2,activeIdentitiesEstimate:3,historicalInstallationsComplete:true,historicalInstallationsEstimate:5,apkDownloadsStale:false,apkDownloads:4,apkDownloadsAsOf:stamp,asOf:stamp};
const cf={requests:5,errors:0,subrequests:2,cpuTimeP50:1,cpuTimeP99:2};
const report={observedAt:stamp,results:[
 ...['cpu','memory','http-requests','http-latency','bandwidth'].map(n=>entry(n,{value:1,observedAt:stamp},'render')),
 entry('deploys',{failed:0},'render'),entry('deployments',{ready:2,failed:0},'vercel'),
 ...['Aurelis-Music','Aurelis-Models'].map(n=>entry('ed0668822/'+n+'.actions',{successful:3,failed:0,pending:1},'github'))
],operational:{observedAt:stamp,results:[entry('presence.aggregate',p),entry('cloudflare_primary.analytics',cf),entry('cloudflare_rooms.analytics',cf),entry('rooms.cloudflare',{activeRooms:2,connectedMembers:3}),entry('rooms.capacity',{allocatedRooms:2,roomLimit:40,observedAtMs:now}),entry('rooms.render',{activeRooms:0,connectedMembers:0,observedAt:stamp}),entry('music.intelligence',{windowEnd:now,devices:{reporting:4,enabled:3,modelReady:2}})]}};
const current=makeWindow(report,now);
const history=Array.from({length:11},(_,i)=>({...current,windowStart:current.windowStart-(11-i)*300000,observedAt:current.observedAt-(11-i)*300000}));
assert.equal(current.featureCount,40);
assert.equal(analyzeOperations(report,{now}).mode,'statistical');
assert.equal(analyzeOperations(report,{approvedModel:approved,now,history:[]}).reason,'insufficient_history');
const output=analyzeOperations(report,{approvedModel:approved,history,now});
assert.equal(output.mode,'neural');assert.equal(output.predictions.length,6);
assert.ok(output.predictions.every(x=>Number.isFinite(x.value)&&x.horizonMinutes===5));
assert.equal((await createOperationsAnalyzer({enabled:false})(report)).reason,'model_disabled');
assert.equal((await createOperationsAnalyzer({enabled:true,publicKey:pem,loadModel:async()=>signed(fixture),readHistory:async()=>history,clock:()=>now})(report)).mode,'statistical');
assert.equal((await createOperationsAnalyzer({enabled:true,publicKey:pem,loadModel:async()=>artifact,readHistory:async()=>history,clock:()=>now})(report)).mode,'neural');
const untrusted=generateKeyPairSync('ed25519').publicKey.export({type:'spki',format:'pem'});
assert.equal((await createOperationsAnalyzer({enabled:true,publicKey:untrusted,loadModel:async()=>artifact,readHistory:async()=>history,clock:()=>now})(report)).mode,'statistical');
console.log('Synthetic training and signed inference contract passed; no production model approved or published');

const {promoteModel,rollbackModel}=await import('../learning/lifecycle.mjs');
const artifacts=new Map();let active=null;
const registry={getActive:async()=>active,putImmutable:async(sha,a)=>{artifacts.set(sha,a);},getImmutable:async sha=>artifacts.get(sha),compareAndSwap:async(expected,next)=>{if((active?.sha256??null)!==expected)return false;active=next;return true;}};
const auth=()=>true;
await assert.rejects(promoteModel({registry,artifact,publicKey:pem,expectedActive:null,authorize:auth,review:{approved:false}}));
const first=await promoteModel({registry,artifact,publicKey:pem,expectedActive:null,authorize:auth,review:{approved:true,modelSha256:approved.sha256,reviewId:'fixture-review-1'}});
assert.equal(first.changed,true);
const secondArtifact=signed({...simulated,fixtureRevision:2}),second=loadApprovedModel(secondArtifact);
const oldStats={reconstructionMSE:1,forecastMeanMAE:1,forecastMAE:Array(6).fill(1)},newStats={reconstructionMSE:.8,forecastMeanMAE:.8,forecastMAE:Array(6).fill(.8)};
const review={approved:true,modelSha256:second.sha256,reviewId:'fixture-review-2',comparison:{holdoutSha256:'a'.repeat(64),candidateSha256:second.sha256,incumbentSha256:approved.sha256,samples:200,candidate:newStats,incumbent:oldStats}};
await assert.rejects(promoteModel({registry,artifact:secondArtifact,publicKey:pem,expectedActive:null,authorize:auth,review}));
await assert.rejects(promoteModel({registry,artifact:secondArtifact,publicKey:pem,expectedActive:first.sha256,authorize:auth,review:{...review,comparison:null}}));
assert.equal((await promoteModel({registry,artifact:secondArtifact,publicKey:pem,expectedActive:first.sha256,authorize:auth,review})).sha256,second.sha256);
assert.equal((await rollbackModel({registry,publicKey:pem,expectedActive:second.sha256,authorize:auth})).sha256,first.sha256);
console.log('Signed model promotion, common-holdout requirement and rollback contracts passed');
