import {createHash,timingSafeEqual} from 'node:crypto';

// Independent per-provider credentials. No authentication data is returned or logged.
const valid = token => typeof token === 'string' && /^[A-Za-z0-9_-]{43,128}$/.test(token);
const digest = token => createHash('sha256').update(token,'utf8').digest();
export function metricsAuthStatus({path,authorization,token,requireLegacy=false}) {
  if (path !== '/admin/metrics' && !(path === '/metrics' && requireLegacy)) return 200;
  if (!valid(token)) return 503; // fail closed, including missing configuration
  const provided = typeof authorization === 'string' && /^Bearer ([A-Za-z0-9_-]{43,128})$/.exec(authorization)?.[1];
  return valid(provided) && timingSafeEqual(digest(provided),digest(token)) ? 200 : 401;
}
