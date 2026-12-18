# JavaScript (Node) example

Pure-Node host of `plantuml.wasm`, no dependency. Requires a
multi-memory-capable engine (Node >= 22).

```sh
node examples/js/demo.mjs        # writes demo.svg and demo.png next to it
```

`plantuml.mjs` exports the `PlantUml` class:

```js
// from the repository root
import { PlantUml } from "./examples/js/plantuml.mjs";
const p = await PlantUml.load("dist/full-redistributable/plantuml.wasm"); // path relative to the working directory
const src = "@startuml\nAlice -> Bob\n@enduml";
const svg = p.render(src);                                        // Uint8Array
const png = p.render(src, { format: "png", date: "2002-02-08" });
```

All optional arguments of the ABI ([../ABI.md](../ABI.md)) are exposed as `opts`:
`format`, `date`, `locale`, `resources`, `fonts`, `randomSeeds`, `cli`,
`env`. Keep one instance and reuse it: the first render pays one-time costs (the
engine prepares the code it reaches, the embedded data is decompressed on
first use); see [../../docs/performance.md](../../docs/performance.md).
