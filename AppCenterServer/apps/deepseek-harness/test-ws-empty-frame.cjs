'use strict';
const assert = require('node:assert/strict');
const path = require('node:path');
const Sender = require(path.resolve(process.argv[2], 'lib/sender.js'));
const payloads = [Buffer.alloc(0), Buffer.from('abc')];
let count = 0;
for (const opcode of [1, 2, 8, 9, 10]) {
  for (const mask of [false, true]) {
    for (const payload of payloads) {
      // A Close body is either empty or starts with a valid status code.
      const data = opcode === 8 && payload.length ? Buffer.from([3, 232]) : payload;
      const frames = Sender.frame(data, { fin: true, mask, opcode, readOnly: true,
        rsv1: false, maskBuffer: Buffer.alloc(4), generateMask: b => b.set([1, 2, 3, 4]) });
      const header = Buffer.from([128 | opcode, (mask ? 128 : 0) | data.length]);
      const body = mask ? Buffer.from([...data].map((b, i) => b ^ [1, 2, 3, 4][i % 4])) : data;
      const expected = Buffer.concat(mask ? [header, Buffer.from([1, 2, 3, 4]), body] : [header, body]);
      assert.deepEqual(Buffer.concat(frames), expected);
      // Even empty messages retain their complete protocol header and callback write.
      assert.ok(frames.length >= 1 && frames.every(b => b.length > 0));
      count++;
    }
  }
}
console.log(`WebSocket wire compatibility passed: ${count} cases`);
