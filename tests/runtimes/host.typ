// PROVENANCE: our own code (test host). Category: GLUE (tests).
//
// Host of plantuml.wasm on Typst (wasmi), driven by tests/RuntimeCases.java:
//
//   typst eval --root . --input wasm=/<wasm> --input reqs=/<req>,/<req>...
//         --in tests/runtimes/host.typ 'query(<result>).map(it => it.value)'
//
// prints one JSON byte array per request. A request file is the 9 argument
// lengths (u32 little-endian) followed by the 9 blobs (examples/ABI.md).

#let p = plugin(sys.inputs.wasm)
#for path in sys.inputs.reqs.split(",") {
  let req = read(path, encoding: none)
  let lens = range(9).map(i => int.from-bytes(req.slice(4 * i, 4 * i + 4), endian: "little", signed: false))
  let blobs = ()
  let at = 36
  for n in lens {
    blobs.push(req.slice(at, at + n))
    at += n
  }
  [#metadata(array(p.render(..blobs))) <result>]
}
