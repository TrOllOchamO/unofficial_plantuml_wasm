# jdk-charsets: OpenJDK charsetmapping tool + mapping data (vendored)

> The tree under `src/` is not committed. It is materialized on demand by
> the sha256-pinned `fetch-jdk-charsets.sh` and verified on every build
> against the committed `PROVENANCE.sha256` (ProvenanceGate VendorCheck).

Origin: `openjdk/jdk25u@jdk-25.0.2-ga` (the same pinned tree as
third-party/libjpeg and third-party/zlib).

- `src/tool/` = `make/jdk/src/classes/build/tools/charsetmapping/*.java`:
  the JDK's own charset-table generator (SBCS/DBCS/EBCDIC/EUC_TW modes).
- `src/data/` = subset of `make/data/charsetmapping/`: the `charsets`
  index, the SingleByte/DoubleByte class templates, and the .map/.c2b/.nr
  mapping data for every table needed by the ported stateful decoders
  (JIS X 0201/0208/0212 + MS variants, EUC-CN/KR/TW, SJIS, IBM EBCDIC
  930/933/935/937/939/1364).
- `src/ext/` = the two `.java.template` charset sources (EUC_JP, EUC_TW)
  processed by the tool's SRC/template mode.

Consumed by `build-tools/CharsetPortGenerator.java`, which runs the
verbatim tool at our build to generate the same table classes the JDK
generates at its build (parity by construction). The handwritten decoder
classes (ISO2022*, JISAutoDetect, UTF-32 family, DoubleByte/SingleByte
infrastructure) come from `patches/upstream/openjdk-jdk25u-jdk-25.0.2-ga`.

License: GPLv2 with Classpath Exception (same as the other OpenJDK-derived
parts of the distribution; see [THIRD-PARTY.md](../../THIRD-PARTY.md)).
