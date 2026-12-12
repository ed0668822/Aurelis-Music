const providers = new Set(["innertubex","newpipe","ytdlpdroid","yt-dlp-android","rustypipe","youtube-js","youtube-explode","kmep"]);
const keys = ["schemaVersion","engineVersion","modelVersion","providerId","attempts","successful","p50Ms","p95Ms","errorCounts"];
export function validateStreamReport(value) {
  if (!value || typeof value !== "object" || Array.isArray(value) ||
      Object.keys(value).length !== keys.length || !keys.every(k => Object.hasOwn(value,k))) return false;
  if (value.schemaVersion !== 1 || value.engineVersion !== "1.0" ||
      value.modelVersion !== "asi-1.0-fp32" || !providers.has(value.providerId)) return false;
  const integer = (n,lo,hi) => Number.isSafeInteger(n) && n >= lo && n <= hi;
  if (!integer(value.attempts,1,10000) || !integer(value.successful,0,value.attempts) ||
      !integer(value.p50Ms,0,60000) || !integer(value.p95Ms,value.p50Ms,60000)) return false;
  const errors = value.errorCounts;
  if (!errors || typeof errors !== "object" || Array.isArray(errors)) return false;
  let total = 0;
  for (const [code,count] of Object.entries(errors)) {
    if (!/^E0(?:0[1-9]|1[0-9]|2[0-2])$/.test(code) || ["E017","E018"].includes(code) ||
        !integer(count,1,value.attempts)) return false;
    total += count;
  }
  return total <= value.attempts-value.successful;
}
