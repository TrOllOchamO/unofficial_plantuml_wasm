# libjpeg (OpenJDK libjavajpeg) - source provenance

> The tree is not committed: it is materialized on demand by the
> sha256-pinned fetch (`fetch-jdk-jpeg.sh`) and verified on every build
> against the `PROVENANCE.sha256` manifest (ProvenanceGate/VendorCheck).

## Exact upstream

|         |                                                                         |
| ------- | ----------------------------------------------------------------------- |
| Project | OpenJDK (`openjdk/jdk25u`)                                              |
| Tree    | `src/java.desktop/share/native/libjavajpeg` (IJG jpeg-6b + Sun patches) |
| Tag     | jdk-25.0.2-ga (the same as third-party/zlib)                            |
| License | IJG (Independent JPEG Group) + GPLv2+CE for the Sun patches             |

## Why this tree

The CLI decodes JPEGs (`<img:*.jpg>`, the in-class rose of `rip`) through
javax.imageio, whose native plugin is exactly this code. JPEG decoding is
deterministic for a fixed implementation (integer islow IDCT, fancy
upsampling, YCbCr→RGB tables), but varies by a few levels/channel between
implementations. Compiling the JDK's own tree with ImageIO's settings
makes the decoding bit-identical (same recipe as third-party/zlib for
deflate 1.3.1).

Decode only: the compression TUs (jc*.c) and the JNI glue (imageioJPEG.c,
jpegdecoder.c) are not fetched; our shim-emcc.c replaces them (in-memory
source manager + ImageIO settings + the bridge ABI). Its buffers are
allocated on demand and the module memory is growable.
