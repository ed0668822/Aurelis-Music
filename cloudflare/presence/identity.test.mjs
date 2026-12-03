import { test } from "node:test";
import assert from "node:assert/strict";
import { Oprf, VOPRFClient, generatePublicKey } from "@cloudflare/voprf-ts";
import { evaluateIdentity } from "./identity.mjs";
const key = "ca5d94c8807817669a51b196c34c1b7f8442fde4334a7121ae4736364312fca6";
const bytes = s => Uint8Array.from(s.match(/../g), x => parseInt(x, 16));
const hex = b => Buffer.from(b).toString("hex");
const env = { ACCOUNT_VOPRF_KEY: key, PRESENCE_LIMIT: {limit: async () => ({success:true})} };
const send = async blinded => {
  const body = JSON.stringify({blinded});
  const res = await evaluateIdentity(new Request("https://example.test/v2/identity", {
    method:"POST", headers: {"Content-Length":String(body.length)}, body
  }), env);
  assert.equal(res.status, 200);
  return res.json();
};
test("RFC 9497 P256 evaluation", async () => {
  const answer = await send("02dd05901038bb31a6fae01828fd8d0e49e35a486b5c5d4b4994013648c01277da");
  assert.equal(answer.publicKey, "03e17e70604bcabe198882c0a1f27a92441e774224ed9c702e51dd17038b102462");
  assert.equal(answer.evaluated, "0209f33cab60cf8fe69239b0afbcfcd261af4c1c5632624f2e9ba29b90ae83e4a2");
  assert.equal(answer.proof.length, 128);
});
test("two distinct blinds produce one account IN", async () => {
  const { Evaluation } = await import("@cloudflare/voprf-ts");
  const suite = Oprf.Suite.P256_SHA256;
  const client = new VOPRFClient(suite, await generatePublicKey(suite,bytes(key)));
  const input = new TextEncoder().encode("example-stable-profile");
  async function derive() {
    const [fin,req] = await client.blind([input]);
    const point = req.blinded[0].serialize(true);
    const answer = await send(hex(point));
    const evaluation = Evaluation.deserialize(suite, Uint8Array.of(0,1,...bytes(answer.evaluated),1,...bytes(answer.proof)));
    const [result] = await client.finalize(fin,evaluation);
    return {point:hex(point),in:hex(result)};
  }
  const a = await derive(), b = await derive();
  assert.notEqual(a.point,b.point);
  assert.equal(a.in,b.in);
});
