package exml.io.msgpack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** A {@link MsgPacker} that collects its output in memory, for building
 *  column payloads that are then appended to another packer.
 */
public class MsgBufferPacker extends MsgPacker {
    private final ByteArrayOutputStream buffer;

    private MsgBufferPacker(ByteArrayOutputStream buffer) {
        super(buffer);
        this.buffer = buffer;
    }

    public static MsgBufferPacker create() {
        return new MsgBufferPacker(new ByteArrayOutputStream(1024));
    }

    public int size() {
        return buffer.size();
    }

    /** the bytes packed so far; the packer stays usable afterwards */
    public byte[] toByteArray() {
        try {
            flushBuffer();
        } catch (IOException ex) {
            throw new IllegalStateException("ByteArrayOutputStream cannot fail", ex);
        }
        return buffer.toByteArray();
    }

    @Override
    public void close() {
        // nothing to release: the buffer is in memory
    }
}
