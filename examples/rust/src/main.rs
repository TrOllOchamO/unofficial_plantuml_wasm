// PROVENANCE: our own code (embedding example). Category: GLUE (examples).
// MINIMAL Rust host for plantuml.wasm on the wasmtime crate, everything
// hardcoded: it shows the exact wiring and nothing else. Source, date,
// locale and format are raw strings; the other five ABI blobs are empty
// (empty = default). Full contract: examples/ABI.md; full-featured hosts:
// examples/js and examples/typst.
//
// Run from this directory: cargo run --release   (writes demo.svg)

use wasmtime::{Caller, Config, Engine, Linker, Module, Store};

const WASM_PATH: &str = "../../dist/full-redistributable/plantuml.wasm";
const SOURCE: &str = "@startuml\nAlice -> Bob : hello from Rust\n@enduml\n";
const DATE: &str = "1970-01-01";
const LOCALE: &str = "en-US";
const FORMAT: &str = "svg";
const OUT: &str = "demo.svg";

/// (concatenated args of the in-flight render, result sent back)
type HostState = (Vec<u8>, Option<Vec<u8>>);

fn mem(caller: &mut Caller<'_, HostState>) -> wasmtime::Memory {
    caller.get_export("memory").unwrap().into_memory().unwrap()
}

fn main() -> wasmtime::Result<()> {
    let mut config = Config::new();
    config.wasm_multi_memory(true);
    let engine = Engine::new(&config)?;
    let module = Module::from_file(&engine, WASM_PATH)?;
    let mut store: Store<HostState> = Store::new(&engine, (Vec::new(), None));

    let mut linker: Linker<HostState> = Linker::new(&engine);
    linker.func_wrap("typst_env", "wasm_minimal_protocol_write_args_to_buffer",
        |mut c: Caller<'_, HostState>, ptr: i32| {
            let args = std::mem::take(&mut c.data_mut().0);
            mem(&mut c).write(&mut c, ptr as usize, &args).unwrap();
        })?;
    linker.func_wrap("typst_env", "wasm_minimal_protocol_send_result_to_host",
        |mut c: Caller<'_, HostState>, ptr: i32, len: i32| {
            let mut buf = vec![0u8; len as usize];
            mem(&mut c).read(&c, ptr as usize, &mut buf).unwrap();
            c.data_mut().1 = Some(buf);
        })?;

    let instance = linker.instantiate(&mut store, &module)?;
    let render = instance
        .get_typed_func::<(i32, i32, i32, i32, i32, i32, i32, i32, i32), i32>(&mut store, "render")?;

    // 9 blobs: source, date, resources, fonts, seeds, locale, format, cli,
    // env; the raw-string ones concatenated, the rest empty (= defaults).
    store.data_mut().0 = [SOURCE, DATE, LOCALE, FORMAT].concat().into_bytes();
    let rc = render.call(&mut store, (
        SOURCE.len() as i32, DATE.len() as i32, 0, 0, 0,
        LOCALE.len() as i32, FORMAT.len() as i32, 0, 0,
    ))?;
    let result = store.data_mut().1.take().unwrap_or_default();
    if rc != 0 {
        eprintln!("plantuml.wasm: {}", String::from_utf8_lossy(&result));
        std::process::exit(1);
    }
    std::fs::write(OUT, &result)?;
    println!("wrote {OUT} ({} bytes)", result.len());
    Ok(())
}
