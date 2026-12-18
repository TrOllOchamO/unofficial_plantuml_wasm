// PROVENANCE: our own code (embedding example). Category: GLUE (examples).
// Minimal pure-Node host for plantuml.wasm (no dependency). See
// examples/ABI.md for the contract; examples/typst/lib.typ is the encoding reference.
//
// Usage:
//   import { PlantUml } from "./plantuml.mjs";
//   const p = await PlantUml.load("../../dist/full-redistributable/plantuml.wasm");
//   const svg = p.render("@startuml\nAlice -> Bob\n@enduml");   // Uint8Array
//
// Requires a multi-memory-capable engine (Node >= 22). Keep one instance
// and reuse it: the first render pays the engine's lazy compilation.

import { readFile } from "node:fs/promises";

const te = new TextEncoder();
const td = new TextDecoder();

function u32le(n) {
  const b = new Uint8Array(4);
  new DataView(b.buffer).setUint32(0, n, true);
  return b;
}

function i64le(n) {
  const b = new Uint8Array(8);
  new DataView(b.buffer).setBigInt64(0, BigInt(n), true);
  return b;
}

function toBytes(v) {
  return v instanceof Uint8Array ? v : te.encode(String(v));
}

function concat(parts) {
  const total = parts.reduce((n, p) => n + p.length, 0);
  const out = new Uint8Array(total);
  let o = 0;
  for (const p of parts) { out.set(p, o); o += p.length; }
  return out;
}

/** keymap: u32le count, then (u32le klen, key, u32le vlen, value)* */
function encodeKeymap(map) {
  const entries = Object.entries(map ?? {});
  const parts = [u32le(entries.length)];
  for (const [k, v] of entries) {
    const kb = te.encode(k), vb = toBytes(v);
    parts.push(u32le(kb.length), kb, u32le(vb.length), vb);
  }
  return concat(parts);
}

/** list: u32le count, then (u32le len, value)* */
function encodeList(list) {
  const entries = list ?? [];
  const parts = [u32le(entries.length)];
  for (const v of entries) {
    const vb = toBytes(v);
    parts.push(u32le(vb.length), vb);
  }
  return concat(parts);
}

/** seeds: u32le count, then i64le* */
function encodeSeeds(list) {
  return concat([u32le(list.length), ...list.map(i64le)]);
}

const DEFAULT_SEEDS = [42, 420, 69, 7919, 31337, 1729, 8675309, 271828, 314159, 999983];

export class PlantUml {
  /** @param {string|URL} wasmPath path to plantuml.wasm */
  static async load(wasmPath) {
    const bytes = await readFile(wasmPath);
    const module = await WebAssembly.compile(bytes);
    return new PlantUml(module);
  }

  constructor(module) {
    // The wasm-minimal-protocol host state: the concatenated args of the
    // in-flight render, and the result it sends back.
    this._args = new Uint8Array(0);
    this._result = null;
    const instance = new WebAssembly.Instance(module, {
      typst_env: {
        wasm_minimal_protocol_write_args_to_buffer: (ptr) => {
          new Uint8Array(this._memory.buffer, ptr, this._args.length).set(this._args);
        },
        wasm_minimal_protocol_send_result_to_host: (ptr, len) => {
          this._result = new Uint8Array(this._memory.buffer, ptr, len).slice();
        },
      },
    });
    this._render = instance.exports.render;
    this._memory = instance.exports.memory;
  }

  /**
   * Render PlantUML source. Returns the diagram bytes (Uint8Array).
   * @param {string|Uint8Array} source PlantUML source (raw bytes with cli -charset)
   * @param {object} [opts]
   * @param {string} [opts.format="svg"] svg|png|pdf|latex|eps|txt|utxt|...
   * @param {string} [opts.date="1970-01-01"] clock pin (YYYY-MM-DD or ISO instant)
   * @param {string} [opts.locale="en-US"]
   * @param {Object<string,string|Uint8Array>} [opts.resources] includes/themes/images by path
   * @param {Uint8Array[]} [opts.fonts] raw TTF/OTF files
   * @param {number[]} [opts.randomSeeds] %random pins
   * @param {string[]} [opts.cli] CLI args, e.g. ["-charset","shift_jis"]
   * @param {Object<string,string>} [opts.env] environment map (PLANTUML_LIMIT_SIZE...)
   */
  render(source, opts = {}) {
    const blobs = [
      toBytes(source),
      te.encode(opts.date ?? "1970-01-01"),
      encodeKeymap(opts.resources),
      encodeList(opts.fonts ?? []),
      encodeSeeds(opts.randomSeeds ?? DEFAULT_SEEDS),
      te.encode(opts.locale ?? "en-US"),
      te.encode(opts.format ?? "svg"),
      encodeList(opts.cli ?? []),
      encodeKeymap(opts.env),
    ];
    this._args = concat(blobs);
    this._result = null;
    const rc = this._render(...blobs.map((b) => b.length));
    const out = this._result ?? new Uint8Array(0);
    this._args = new Uint8Array(0);
    this._result = null;
    if (rc !== 0) throw new Error("plantuml.wasm: " + td.decode(out));
    return out;
  }
}
