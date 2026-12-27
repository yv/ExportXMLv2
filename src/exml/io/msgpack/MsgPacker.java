package exml.io.msgpack;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Writes the subset of the MessagePack format that the EXML binary
 *  format uses (see {@link exml.io.MessagePackWriter}).
 *
 *  The bytes produced are the canonical (shortest) MessagePack encoding,
 *  i.e. the same bytes that msgpack-core's default packer writes, so files
 *  written here can be read by any MessagePack implementation and existing
 *  <code>.exml.bin</code> files stay readable.
 */
public class MsgPacker implements Closeable {
    private final OutputStream out;
    private final byte[] buf = new byte[8192];
    private int pos = 0;

    MsgPacker(OutputStream out) {
        this.out = out;
    }

    /** the stream this packer writes to; used by {@link MsgBufferPacker} */
    OutputStream stream() {
        return out;
    }

    protected void writeByte(int b) throws IOException {
        if (pos == buf.length) {
            flushBuffer();
        }
        buf[pos++] = (byte) b;
    }

    protected void writeBytes(byte[] data, int off, int len) throws IOException {
        if (len <= buf.length - pos) {
            System.arraycopy(data, off, buf, pos, len);
            pos += len;
        } else {
            flushBuffer();
            out.write(data, off, len);
        }
    }

    protected final void flushBuffer() throws IOException {
        if (pos > 0) {
            out.write(buf, 0, pos);
            pos = 0;
        }
    }

    private void writeShort(int v) throws IOException {
        writeByte(v >>> 8);
        writeByte(v);
    }

    private void writeInt32(int v) throws IOException {
        writeByte(v >>> 24);
        writeByte(v >>> 16);
        writeByte(v >>> 8);
        writeByte(v);
    }

    /** appends raw, already encoded MessagePack data */
    public MsgPacker addPayload(byte[] payload) throws IOException {
        writeBytes(payload, 0, payload.length);
        return this;
    }

    public MsgPacker packNil() throws IOException {
        writeByte(0xc0);
        return this;
    }

    public MsgPacker packBoolean(boolean value) throws IOException {
        writeByte(value ? 0xc3 : 0xc2);
        return this;
    }

    /** packs an integer in the shortest representation that fits */
    public MsgPacker packInt(int value) throws IOException {
        if (value < 0) {
            if (value >= -32) {
                // negative fixint
                writeByte(value);
            } else if (value >= Byte.MIN_VALUE) {
                writeByte(0xd0);
                writeByte(value);
            } else if (value >= Short.MIN_VALUE) {
                writeByte(0xd1);
                writeShort(value);
            } else {
                writeByte(0xd2);
                writeInt32(value);
            }
        } else if (value < 0x80) {
            // positive fixint
            writeByte(value);
        } else if (value < 0x100) {
            writeByte(0xcc);
            writeByte(value);
        } else if (value < 0x10000) {
            writeByte(0xcd);
            writeShort(value);
        } else {
            writeByte(0xce);
            writeInt32(value);
        }
        return this;
    }

    public MsgPacker packLong(long value) throws IOException {
        if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
            return packInt((int) value);
        }
        writeByte(0xd3);
        writeByte((int) (value >>> 56));
        writeByte((int) (value >>> 48));
        writeByte((int) (value >>> 40));
        writeByte((int) (value >>> 32));
        writeByte((int) (value >>> 24));
        writeByte((int) (value >>> 16));
        writeByte((int) (value >>> 8));
        writeByte((int) value);
        return this;
    }

    public MsgPacker packArrayHeader(int size) throws IOException {
        if (size < 0) {
            throw new IllegalArgumentException("Array size must not be negative: " + size);
        }
        if (size < 16) {
            writeByte(0x90 | size);
        } else if (size < 0x10000) {
            writeByte(0xdc);
            writeShort(size);
        } else {
            writeByte(0xdd);
            writeInt32(size);
        }
        return this;
    }

    public MsgPacker packMapHeader(int size) throws IOException {
        if (size < 0) {
            throw new IllegalArgumentException("Map size must not be negative: " + size);
        }
        if (size < 16) {
            writeByte(0x80 | size);
        } else if (size < 0x10000) {
            writeByte(0xde);
            writeShort(size);
        } else {
            writeByte(0xdf);
            writeInt32(size);
        }
        return this;
    }

    public MsgPacker packString(String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        packRawHeader(bytes.length);
        writeBytes(bytes, 0, bytes.length);
        return this;
    }

    public MsgPacker packBinary(byte[] value) throws IOException {
        int len = value.length;
        if (len < 0x100) {
            writeByte(0xc4);
            writeByte(len);
        } else if (len < 0x10000) {
            writeByte(0xc5);
            writeShort(len);
        } else {
            writeByte(0xc6);
            writeInt32(len);
        }
        writeBytes(value, 0, len);
        return this;
    }

    /** the header for a string (or binary) of the given byte length */
    private void packRawHeader(int len) throws IOException {
        if (len < 32) {
            writeByte(0xa0 | len);
        } else if (len < 0x100) {
            writeByte(0xd9);
            writeByte(len);
        } else if (len < 0x10000) {
            writeByte(0xda);
            writeShort(len);
        } else {
            writeByte(0xdb);
            writeInt32(len);
        }
    }

    public MsgPacker flush() throws IOException {
        flushBuffer();
        out.flush();
        return this;
    }

    @Override
    public void close() throws IOException {
        flush();
        out.close();
    }
}
