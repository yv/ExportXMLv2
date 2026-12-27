package exml.io.msgpack;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads the subset of the MessagePack format that the EXML binary format
 *  uses (the counterpart of {@link MsgPacker}).
 *
 *  All MessagePack encodings of the used types are accepted (fixint/uint/int,
 *  fixstr/str8/str16/str32, fixarray/array16/array32, fixmap/map16/map32), so
 *  files written by msgpack-core or any other implementation stay readable.
 */
public class MsgUnpacker implements Closeable {
    private final InputStream in;
    private final byte[] buf = new byte[8192];
    private int pos = 0;
    private int limit = 0;

    MsgUnpacker(InputStream in) {
        this.in = in;
    }

    private boolean fill() throws IOException {
        if (pos < limit) {
            return true;
        }
        int n = in.read(buf, 0, buf.length);
        if (n <= 0) {
            return false;
        }
        pos = 0;
        limit = n;
        return true;
    }

    private int peekByte() throws IOException {
        if (!fill()) {
            throw new IOException("Unexpected end of MessagePack stream");
        }
        return buf[pos] & 0xff;
    }

    private int readByte() throws IOException {
        int b = peekByte();
        pos++;
        return b;
    }

    private int readShort() throws IOException {
        return (readByte() << 8) | readByte();
    }

    private int readInt32() throws IOException {
        return (readByte() << 24) | (readByte() << 16) | (readByte() << 8) | readByte();
    }

    private long readInt64() throws IOException {
        return ((long) readInt32() << 32) | (readInt32() & 0xffffffffL);
    }

    private byte[] readBytes(int len) throws IOException {
        byte[] result = new byte[len];
        int done = 0;
        while (done < len) {
            if (pos < limit) {
                int n = Math.min(len - done, limit - pos);
                System.arraycopy(buf, pos, result, done, n);
                pos += n;
                done += n;
            } else if (!fill()) {
                throw new IOException("Unexpected end of MessagePack stream");
            }
        }
        return result;
    }

    private void skipBytes(int len) throws IOException {
        int left = len;
        while (left > 0) {
            if (pos < limit) {
                int n = Math.min(left, limit - pos);
                pos += n;
                left -= n;
            } else if (!fill()) {
                throw new IOException("Unexpected end of MessagePack stream");
            }
        }
    }

    /** the type of the next value in the stream */
    public MsgType nextType() throws IOException {
        int b = peekByte();
        if (b <= 0x7f || b >= 0xe0 || b == 0xcc || b == 0xcd || b == 0xce || b == 0xcf
                || b == 0xd0 || b == 0xd1 || b == 0xd2 || b == 0xd3) {
            return MsgType.INTEGER;
        }
        if (b == 0xc0) {
            return MsgType.NIL;
        }
        if (b == 0xc2 || b == 0xc3) {
            return MsgType.BOOLEAN;
        }
        if (b == 0xca || b == 0xcb) {
            return MsgType.FLOAT;
        }
        if ((b & 0xe0) == 0xa0 || b == 0xd9 || b == 0xda || b == 0xdb) {
            return MsgType.STRING;
        }
        if (b == 0xc4 || b == 0xc5 || b == 0xc6) {
            return MsgType.BINARY;
        }
        if ((b & 0xf0) == 0x90 || b == 0xdc || b == 0xdd) {
            return MsgType.ARRAY;
        }
        if ((b & 0xf0) == 0x80 || b == 0xde || b == 0xdf) {
            return MsgType.MAP;
        }
        if (b == 0xc7 || b == 0xc8 || b == 0xc9 || b == 0xd4 || b == 0xd5 || b == 0xd6
                || b == 0xd7 || b == 0xd8) {
            return MsgType.EXTENSION;
        }
        throw new IOException(String.format("Invalid MessagePack type byte 0x%02x", b));
    }

    public int unpackArrayHeader() throws IOException {
        int b = readByte();
        if ((b & 0xf0) == 0x90) {
            return b & 0x0f;
        } else if (b == 0xdc) {
            return readShort();
        } else if (b == 0xdd) {
            return readInt32();
        }
        throw new IOException(String.format("Expected an array, got 0x%02x", b));
    }

    public int unpackMapHeader() throws IOException {
        int b = readByte();
        if ((b & 0xf0) == 0x80) {
            return b & 0x0f;
        } else if (b == 0xde) {
            return readShort();
        } else if (b == 0xdf) {
            return readInt32();
        }
        throw new IOException(String.format("Expected a map, got 0x%02x", b));
    }

    public void unpackNil() throws IOException {
        int b = readByte();
        if (b != 0xc0) {
            throw new IOException(String.format("Expected nil, got 0x%02x", b));
        }
    }

    public String unpackString() throws IOException {
        int b = readByte();
        int len;
        if ((b & 0xe0) == 0xa0) {
            len = b & 0x1f;
        } else if (b == 0xd9 || b == 0xc4) {
            len = readByte();
        } else if (b == 0xda || b == 0xc5) {
            len = readShort();
        } else if (b == 0xdb || b == 0xc6) {
            len = readInt32();
        } else {
            throw new IOException(String.format("Expected a string, got 0x%02x", b));
        }
        return new String(readBytes(len), StandardCharsets.UTF_8);
    }

    public byte[] unpackBinary() throws IOException {
        int b = readByte();
        int len;
        if (b == 0xc4) {
            len = readByte();
        } else if (b == 0xc5) {
            len = readShort();
        } else if (b == 0xc6) {
            len = readInt32();
        } else if ((b & 0xe0) == 0xa0) {
            len = b & 0x1f;
        } else if (b == 0xd9) {
            len = readByte();
        } else if (b == 0xda) {
            len = readShort();
        } else if (b == 0xdb) {
            len = readInt32();
        } else {
            throw new IOException(String.format("Expected binary data, got 0x%02x", b));
        }
        return readBytes(len);
    }

    public boolean unpackBoolean() throws IOException {
        int b = readByte();
        if (b == 0xc2) {
            return false;
        } else if (b == 0xc3) {
            return true;
        }
        throw new IOException(String.format("Expected a boolean, got 0x%02x", b));
    }

    public int unpackInt() throws IOException {
        long value = unpackLong();
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IOException("Integer value out of range: " + value);
        }
        return (int) value;
    }

    public long unpackLong() throws IOException {
        int b = readByte();
        if (b <= 0x7f) {
            // positive fixint
            return b;
        }
        if (b >= 0xe0) {
            // negative fixint
            return (byte) b;
        }
        switch (b) {
            case 0xcc:
                return readByte();
            case 0xcd:
                return readShort();
            case 0xce:
                return readInt32() & 0xffffffffL;
            case 0xcf:
                return readInt64();
            case 0xd0:
                return (byte) readByte();
            case 0xd1:
                return (short) readShort();
            case 0xd2:
                return readInt32();
            case 0xd3:
                return readInt64();
            default:
                throw new IOException(String.format("Expected an integer, got 0x%02x", b));
        }
    }

    public double unpackDouble() throws IOException {
        int b = readByte();
        if (b == 0xca) {
            return Float.intBitsToFloat(readInt32());
        } else if (b == 0xcb) {
            return Double.longBitsToDouble(readInt64());
        }
        throw new IOException(String.format("Expected a float, got 0x%02x", b));
    }

    /** decodes the next value into a plain Java object
     *  (null, Boolean, Long, Double, String, byte[], List, Map), for
     *  diagnostics and tests. */
    public Object unpackValue() throws IOException {
        MsgType type = nextType();
        switch (type) {
            case NIL:
                unpackNil();
                return null;
            case BOOLEAN:
                return unpackBoolean();
            case INTEGER:
                return unpackLong();
            case FLOAT:
                return unpackDouble();
            case STRING:
                return unpackString();
            case BINARY:
                return unpackBinary();
            case ARRAY: {
                int n = unpackArrayHeader();
                List<Object> result = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    result.add(unpackValue());
                }
                return result;
            }
            case MAP: {
                int n = unpackMapHeader();
                Map<Object, Object> result = new LinkedHashMap<>(n);
                for (int i = 0; i < n; i++) {
                    Object key = unpackValue();
                    result.put(key, unpackValue());
                }
                return result;
            }
            default:
                throw new IOException("Cannot decode a " + type + " value");
        }
    }

    /** skips over the next value, whatever its type */
    public void skipValue() throws IOException {
        MsgType type = nextType();
        switch (type) {
            case NIL:
                unpackNil();
                break;
            case BOOLEAN:
                unpackBoolean();
                break;
            case INTEGER:
                unpackLong();
                break;
            case FLOAT:
                unpackDouble();
                break;
            case STRING:
            case BINARY: {
                int b = readByte();
                int len;
                if ((b & 0xe0) == 0xa0) {
                    len = b & 0x1f;
                } else if (b == 0xd9 || b == 0xc4) {
                    len = readByte();
                } else if (b == 0xda || b == 0xc5) {
                    len = readShort();
                } else if (b == 0xdb || b == 0xc6) {
                    len = readInt32();
                } else {
                    throw new IOException(String.format("Not a string or binary, got 0x%02x", b));
                }
                skipBytes(len);
                break;
            }
            case ARRAY: {
                int n = unpackArrayHeader();
                for (int i = 0; i < n; i++) {
                    skipValue();
                }
                break;
            }
            case MAP: {
                int n = unpackMapHeader();
                for (int i = 0; i < 2 * n; i++) {
                    skipValue();
                }
                break;
            }
            default:
                throw new IOException("Cannot skip a " + type + " value");
        }
    }

    @Override
    public void close() throws IOException {
        in.close();
    }
}
