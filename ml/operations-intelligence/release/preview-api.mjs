// Isolated, protected preview only. Do not replace the existing production login.
import {timingSafeEqual,createHash} from 'node:crypto';
import {createOperationsHandler} from '../panel-handler.mjs';
const digest=v=>createHash('sha256').update(v).digest();
export function previewAuthorize(req,env=process.env){
 const token=env.ADMIN_TOKEN;
 const header=req.headers?.authorization;
 return env.VERCEL_ENV==='preview'&&typeof token==='string'&&token.length>0&&typeof header==='string'&&header.startsWith('Bearer ')&&header.length<=4096&&timingSafeEqual(digest(header.slice(7)),digest(token));
}
export default createOperationsHandler({authorize:previewAuthorize});
