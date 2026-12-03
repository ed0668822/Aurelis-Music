import {test} from 'node:test';
import assert from 'node:assert/strict';
import {metricsAuthStatus as status} from './admin-metrics.mjs';
const token='A'.repeat(43), authorization='Bearer '+token;
test('new admin route fails closed if secret is missing or weak',()=>{for(const secret of [undefined,'PENDING_CONFIGURATION','short']) assert.equal(status({path:'/admin/metrics',token:secret,authorization}),503)});
test('rejects absent, incorrect and malformed credentials',()=>{for(const value of [undefined,'Bearer '+'B'.repeat(43),'Basic '+token,authorization+' extra']) assert.equal(status({path:'/admin/metrics',token,authorization:value}),401)});
test('accepts only correct bearer',()=>assert.equal(status({path:'/admin/metrics',token,authorization}),200));
test('legacy migration preserves old metrics only until enforcement enabled',()=>{assert.equal(status({path:'/metrics'}),200);assert.equal(status({path:'/metrics',requireLegacy:true,token}),401);assert.equal(status({path:'/metrics',requireLegacy:true,token,authorization}),200);assert.equal(status({path:'/metrics',requireLegacy:true}),503)});
test('health and capacity remain independent of metrics credential',()=>{for(const path of ['/healthz','/capacity'])assert.equal(status({path,requireLegacy:true}),200)});
