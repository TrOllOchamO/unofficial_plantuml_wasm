// PROVENANCE: our own code (test host). Category: GLUE (tests).
//
// Host of plantuml.wasm on Node's WebAssembly (V8), same interface as
// host-wasm-c-api.c (driven by tests/RuntimeCases.java):
//
//   node host.mjs <plantuml.wasm> <request> <output> [<request> <output> ...]

import { readFileSync, writeFileSync } from "node:fs";

const [wasmPath, ...pairs] = process.argv.slice(2);
console.log(`version ${process.versions.node} (V8 ${process.versions.v8})`);
let memory, args, result;
const { instance } = await WebAssembly.instantiate(readFileSync(wasmPath), {
  typst_env: {
    wasm_minimal_protocol_write_args_to_buffer: (ptr) => new Uint8Array(memory.buffer).set(args, ptr),
    wasm_minimal_protocol_send_result_to_host: (ptr, len) => {
      result = new Uint8Array(memory.buffer, ptr, len).slice();
    },
  },
});
memory = instance.exports.memory;
for (let i = 0; i < pairs.length; i += 2) {
  const req = readFileSync(pairs[i]);
  const view = new DataView(req.buffer, req.byteOffset, req.byteLength);
  const lens = Array.from({ length: 9 }, (_, k) => view.getUint32(4 * k, true));
  args = req.subarray(36);
  if (lens.reduce((a, b) => a + b, 0) !== args.length) throw new Error(`${pairs[i]}: request lengths do not add up`);
  result = new Uint8Array(0);
  let rc;
  try {
    rc = instance.exports.render(...lens);
  } catch {
    console.log(`trap ${pairs[i + 1]}`);
    process.exit(3);
  }
  writeFileSync(pairs[i + 1], result);
  console.log(`rc ${rc} ${pairs[i + 1]}`);
}
