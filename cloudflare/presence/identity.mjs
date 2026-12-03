// RFC 9497 verifiable OPRF evaluation. The input is a fresh blinded point.
import { Oprf, EvaluationRequest, VOPRFServer, generatePublicKey } from "@cloudflare/voprf-ts";

const suite = Oprf.Suite.P256_SHA256;
const hex = bytes => Array.from(bytes, x => x.toString(16).padStart(2, "0")).join("");
function decode(value, size) {
  if (typeof value !== "string" || value.length !== size * 2 || !/^[0-9a-f]+$/.test(value)) throw new Error("Invalid encoding");
  return Uint8Array.from(value.match(/../g), x => parseInt(x, 16));
}
const json = (body, status = 200) => Response.json(body, { status, headers: { "Cache-Control": "no-store" } });

export async function evaluateIdentity(request, env) {
  if (request.method !== "POST") return json({ error: "method" }, 405);
  if (!env.ACCOUNT_VOPRF_KEY) return json({ error: "identity_unavailable" }, 503);
  if (request.headers.has("Origin")) return json({ error: "origin" }, 403);
  const address = request.headers.get("CF-Connecting-IP") || "unknown";
  if (!(await env.PRESENCE_LIMIT.limit({ key: "identity:" + address })).success)
    return json({ error: "rate_limit" }, 429);
  const length = Number(request.headers.get("Content-Length"));
  if (!Number.isSafeInteger(length) || length < 1 || length > 256) return json({ error: "size" }, 413);
  try {
    const raw = await request.text();
    if (raw.length > 256) return json({ error: "size" }, 413);
    const { blinded } = JSON.parse(raw);
    const point = decode(blinded, 33);
    if (point[0] !== 2 && point[0] !== 3) throw new Error("Invalid point");
    const key = decode(env.ACCOUNT_VOPRF_KEY, 32);
    const server = new VOPRFServer(suite, key);
    const input = EvaluationRequest.deserialize(suite, Uint8Array.of(0, 1, ...point));
    if (input.blinded.length !== 1 || input.blinded[0].isIdentity()) throw new Error("Invalid input");
    const evaluation = await server.blindEvaluate(input);
    return json({
      publicKey: hex(await generatePublicKey(suite, key)),
      evaluated: hex(evaluation.evaluated[0].serialize(true)),
      proof: hex(evaluation.proof.serialize())
    });
  } catch {
    return json({ error: "invalid_evaluation" }, 400);
  }
}
