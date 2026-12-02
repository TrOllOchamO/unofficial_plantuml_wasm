// PROVENANCE: linking shim (javax.imageio.stream OpenJDK signatures, minimal
// surface). Category: GLUE. Resolved in place of
// javax.imageio.stream.ImageInputStream by mapPackageHierarchy (teavm.properties).
// Surface = what the jar's WebP decoder actually consumes (measured via javap
// on net/sourceforge/plantuml/webp/* + VP8Frame/VP8Decoder: seek,
// readUnsignedByte, getStreamPosition, length, flush, close - nothing else).
package org.plantumlwasm.shim.javax_imageio.stream;

import java.io.IOException;

public interface ImageInputStream {
    void seek(long pos) throws IOException;
    int readUnsignedByte() throws IOException;
    long getStreamPosition() throws IOException;
    long length() throws IOException;
    void flush() throws IOException;
    void close() throws IOException;
}
