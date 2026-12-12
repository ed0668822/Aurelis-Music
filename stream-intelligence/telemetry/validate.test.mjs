import test from "node:test";
import assert from "node:assert/strict";
import { validateStreamReport } from "./validate.mjs";
const report = {schemaVersion:1,engineVersion:"1.0",modelVersion:"asi-1.0-fp32",providerId:"newpipe",
 attempts:2,successful:1,p50Ms:100,p95Ms:500,errorCounts:{E007:1}};
test("valid aggregates",()=>assert.equal(validateStreamReport(report),true));
test("no personal fields",()=>assert.equal(validateStreamReport({...report,trackId:"fixture"}),false));
test("reject invalid counts",()=>{
 for(const change of [{attempts:0},{successful:3},{p95Ms:10},{errorCounts:{E018:1}},{errorCounts:{E007:2}},{providerId:"unknown"}])
   assert.equal(validateStreamReport({...report,...change}),false);
});
