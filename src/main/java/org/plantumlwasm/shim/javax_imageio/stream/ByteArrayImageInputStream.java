// PROVENANCE: home-grown shim. Category: GLUE. Implements the REAL
// javax.imageio.stream.ImageInputStream interface at javac (no cross-world
// cast: the checkcast of a shim type from another world is NOT remapped by
// TeaVM -> CCE, documented pitfall lived here). At link, the interface is
// resolved onto the 5+1-method shim (mapPackageHierarchy): only seek /
// readUnsignedByte / getStreamPosition / length / flush / close are actually
// called (surface measured via javap on webp/*); the rest = loud stubs never
// translated (TeaVM reachability).
// Semantics = MemoryCacheImageInputStream for the consumed surface:
// sequential in-memory reading, backward seek allowed.
package org.plantumlwasm.shim.javax_imageio.stream;

public final class ByteArrayImageInputStream implements javax.imageio.stream.ImageInputStream {

    private final byte[] data;
    private int pos;

    public ByteArrayImageInputStream(byte[] data) {
        this.data = data;
    }

    public void seek(long p) { this.pos = (int) p; }

    public int readUnsignedByte() throws java.io.IOException {
        if (pos >= data.length) throw new java.io.EOFException();
        return data[pos++] & 0xFF;
    }

    public long getStreamPosition() { return pos; }

    public long length() { return data.length; }

    public void flush() { }

    public void close() { }

    // ---- stubs (never called; not translated thanks to reachability) ----
    public boolean isCached() { throw new UnsupportedOperationException("isCached"); }
    public boolean isCachedFile() { throw new UnsupportedOperationException("isCachedFile"); }
    public boolean isCachedMemory() { throw new UnsupportedOperationException("isCachedMemory"); }
    public boolean readBoolean() throws java.io.IOException { throw new UnsupportedOperationException("readBoolean"); }
    public byte readByte() throws java.io.IOException { throw new UnsupportedOperationException("readByte"); }
    public char readChar() throws java.io.IOException { throw new UnsupportedOperationException("readChar"); }
    public double readDouble() throws java.io.IOException { throw new UnsupportedOperationException("readDouble"); }
    public float readFloat() throws java.io.IOException { throw new UnsupportedOperationException("readFloat"); }
    public int getBitOffset() throws java.io.IOException { throw new UnsupportedOperationException("getBitOffset"); }
    public int read() throws java.io.IOException { throw new UnsupportedOperationException("read"); }
    public int read(byte[] a8) throws java.io.IOException { throw new UnsupportedOperationException("read"); }
    public int read(byte[] a8, int a16, int a25) throws java.io.IOException { throw new UnsupportedOperationException("read"); }
    public int readBit() throws java.io.IOException { throw new UnsupportedOperationException("readBit"); }
    public int readInt() throws java.io.IOException { throw new UnsupportedOperationException("readInt"); }
    public int readUnsignedShort() throws java.io.IOException { throw new UnsupportedOperationException("readUnsignedShort"); }
    public int skipBytes(int a5) throws java.io.IOException { throw new UnsupportedOperationException("skipBytes"); }
    public java.lang.String readLine() throws java.io.IOException { throw new UnsupportedOperationException("readLine"); }
    public java.lang.String readUTF() throws java.io.IOException { throw new UnsupportedOperationException("readUTF"); }
    public java.nio.ByteOrder getByteOrder() { throw new UnsupportedOperationException("getByteOrder"); }
    public long getFlushedPosition() { throw new UnsupportedOperationException("getFlushedPosition"); }
    public long readBits(int a5) throws java.io.IOException { throw new UnsupportedOperationException("readBits"); }
    public long readLong() throws java.io.IOException { throw new UnsupportedOperationException("readLong"); }
    public long readUnsignedInt() throws java.io.IOException { throw new UnsupportedOperationException("readUnsignedInt"); }
    public long skipBytes(long a6) throws java.io.IOException { throw new UnsupportedOperationException("skipBytes"); }
    public short readShort() throws java.io.IOException { throw new UnsupportedOperationException("readShort"); }
    public void flushBefore(long a6) throws java.io.IOException { throw new UnsupportedOperationException("flushBefore"); }
    public void mark() { throw new UnsupportedOperationException("mark"); }
    public void readBytes(javax.imageio.stream.IIOByteBuffer a36, int a45) throws java.io.IOException { throw new UnsupportedOperationException("readBytes"); }
    public void readFully(byte[] a8) throws java.io.IOException { throw new UnsupportedOperationException("readFully"); }
    public void readFully(byte[] a8, int a16, int a25) throws java.io.IOException { throw new UnsupportedOperationException("readFully"); }
    public void readFully(char[] a8, int a16, int a25) throws java.io.IOException { throw new UnsupportedOperationException("readFully"); }
    public void readFully(double[] a10, int a19, int a28) throws java.io.IOException { throw new UnsupportedOperationException("readFully"); }
    public void readFully(float[] a9, int a17, int a26) throws java.io.IOException { throw new UnsupportedOperationException("readFully"); }
    public void readFully(int[] a7, int a15, int a24) throws java.io.IOException { throw new UnsupportedOperationException("readFully"); }
    public void readFully(long[] a8, int a16, int a25) throws java.io.IOException { throw new UnsupportedOperationException("readFully"); }
    public void readFully(short[] a9, int a17, int a26) throws java.io.IOException { throw new UnsupportedOperationException("readFully"); }
    public void setBitOffset(int a5) throws java.io.IOException { throw new UnsupportedOperationException("setBitOffset"); }
    public void setByteOrder(java.nio.ByteOrder a20) { throw new UnsupportedOperationException("setByteOrder"); }
public void reset() throws java.io.IOException { throw new UnsupportedOperationException("reset"); }
}
