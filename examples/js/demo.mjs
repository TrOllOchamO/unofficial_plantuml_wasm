// Renders a small diagram to SVG and PNG next to this file.
//   node examples/js/demo.mjs
import { writeFile } from "node:fs/promises";
import { PlantUml } from "./plantuml.mjs";

const p = await PlantUml.load(new URL("../../dist/full-redistributable/plantuml.wasm", import.meta.url));
const src = "@startuml\nAlice -> Bob : hello from JavaScript\n@enduml\n";
await writeFile(new URL("demo.svg", import.meta.url), p.render(src));
await writeFile(new URL("demo.png", import.meta.url), p.render(src, { format: "png" }));
console.log("wrote demo.svg and demo.png");
