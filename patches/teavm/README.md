# patches/teavm/

The authoritative TeaVM patch for the WASI target, expressed as a diff
against the pristine `0.13.1` tag (not as copied whole files - that is
the traceability improvement: every modified line is visible).

## Application (rebuild from pristine)

```sh
git clone https://github.com/konsoletyper/teavm.git
cd teavm && git checkout 0.13.1
git apply /path/patches/teavm/teavm-0.13.1-wasi.patch
./gradlew :core:publishToMavenLocal :classlib:publishToMavenLocal -x test
# publishes org.teavm:*:0.13.0-SNAPSHOT into ~/.m2 (consumed by our pom)
```

The toolchain image applies the patch in its stage 1 (`Dockerfile`) and
records its sha256 as the seed id (`.teavm-seed-id`). The image entrypoint
compares that id with the one stored in the cached Maven repository under
`.cache/` and purges the cached `org/teavm` jars when they differ, so an
image rebuilt with an edited patch never runs on stale TeaVM jars.

To regenerate the patch, run `git add -N` on new files before `git diff` so
that it stays self-sufficient (`git apply` on `0.13.1` must compile with no
manual copy).

## Categories (traceability view)

- WASI codegen (essential, type-agnostic) - `core/**`: PhiUpdater,
  CoroutineTransformation, WasmTarget, WasmRuntime(+Intrinsic),
  BaseWasmGenerationVisitor, OptimizingVisitor, GlobalValueNumbering,
  BinaryOperation, StatementGenerator/Renderer, CodeGenerationVisitor,
  Interpreter, BaseTypeInference, ProgramParser, … (SSA/coroutine + wasm
  fixes). Includes `emulatedTry` (WasmGenerationVisitor: the handler id
  goes through a WasmLocal), the `TMath.ulp(double)` exponent mask
  (`0x7FF0`), and `fixEmptyValueReturningFunctions` (WasmTarget: a
  value-returning function whose body the Linker dropped but that is still
  referenced through a devirtualized call gets an explicit `unreachable`,
  otherwise the FULL-optimized module is invalid).
  Reproducible output - `dependency/TypeSet`: a type set's domain of
  `DependencyNode`s (no `hashCode`) was a `HashSet`, iterated in
  identity-hash order; `getTransitions`/`getConsumers` follow that order,
  so the class discovery order, hence the order of the emitted functions,
  varied between two identical builds. A `LinkedHashSet` makes it the
  (deterministic) insertion order.
  `MathIntrinsic` (new, `backend/wasm/intrinsics/`, registered in
  `WasmTarget`): intercepts `java.lang.Math.sqrt(double)` and emits the
  `f64.sqrt` opcode (`0x9F` / C `sqrt()`) instead of TMath's Newton
  iteration - `sqrt` becomes IEEE-754 round-to-nearest, bit-identical to
  the JDK.
- `Double.toString`/`Float.toString` format precision (decimal
  identity) - `impl/text/RyuDouble` (new): pure-Java port of JDK 25's
  Schubfach/"Ryū" algorithm
  (`jdk.internal.math.DoubleToDecimal`+`FloatToDecimal`+`MathUtils`+
  `ToDecimal`, Raffaello Giulietti), trimmed to the LATIN1 `char[]` path
  with `Math.multiplyHigh` inlined (absent from `TMath`).
  `TAbstractStringBuilder.insert(int,double)` / `insert(int,float)` - the
  single funnel of all `double/float → String` (`Double.toString`,
  `String.valueOf(double)`, `makeConcat` concatenation) - delegate to
  `RyuDouble.toChars`. Replaces the `DoubleAnalyzer`/`FloatAnalyzer`
  digit emission (fixed-point `DECIMAL_PRECISION=18`), which differs from
  the JDK on the last digit of some shortest-round-trip doubles.
  `DoubleAnalyzer`/`FloatAnalyzer` remain (used by
  `TBigDecimal`/`TDecimalFormat`/`fastIntLog10`).
  Verified outside WASM: 0 gap vs JDK 25 `Double/Float.toString` on 20 M
  random doubles + 20 M floats + edge cases.
- Math precision (geometry/format identity) - TMath (fdlibm:
  kernelSin/kernelCos/atan + double-double argument reduction
  `__ieee754_rem_pio2`, e_rem_pio2.c, Sun 1993 - sin/cos/tan
  bit-identical to JDK StrictMath, cos(π/2)=6.123233995736766e-17;
  `__ieee754_atan2`, e_atan2.c, Sun 1993 - atan2 bit-identical to JDK
  StrictMath, replaces the naive `atan(y/x)±PI` form; `sqrt` rewired to
  the `f64.sqrt` intrinsic, see MathIntrinsic above), TDouble, TFloat,
  TInteger, TLong.
- Collection order (deterministic iteration) - THashMap (FIFO),
  TLinkedHashMap.
- Format / locale - TFormatter, TDateFormatElement,
  TSimpleDatePatternParser, TCharset, TCharacter,
  unicode/{UnicodeHelper,UnicodeSupport}, currency/CountriesGenerator (a
  locale without a country no longer resolves to a territory with no ISO
  code, whose currency TeaVM does not know).
- Stack-safe regex - regex/{TAbstractCharClass,TCharClass,TPattern}.
- Reflection/resource/network stubs - TClass, TClassLoader, TObject,
  TXHRStreamHandler, TByteBuffer, TResourceRegistry.
- Env determinism (outside the identity scope but needed to compile) -
  TRandom, TDate.
- AWT markers (so the shim type-checks) - awt/{TColor,TStroke,
  TBasicStroke,TPaint,TTransparency,TRectangle,TDimension,TInsets,
  TComponent}, awt/image/TBufferedImage.
