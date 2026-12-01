import assert from 'node:assert/strict';
import test from 'node:test';
import {Party} from './party.mjs';

test('a returning member retains its slot in a full room', () => {
  const room = new Party('ABCDEF', {maxMembers:2});
  const host = {userId:'owner', displayName:'Owner'};
  const first = room.join(host, 'device-one');
  const second = room.join({userId:'guest', displayName:'Guest'}, 'device-two');
  const again = room.join(host, 'device-one', first.token);
  assert.equal(again.you.memberId, first.you.memberId);
  assert.equal(again.token, first.token);
  assert.equal(room.members().length, 2);
  for (const invalid of [undefined, second.token]) {
    assert.throws(() => room.join(host, 'device-one', invalid), {message:'rejoin_denied'});
  }
});
