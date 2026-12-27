package exml.io.msgpack;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Entry point for the EXML MessagePack codec.
 *
 *  This is a self-contained implementation of the part of the MessagePack
 *  specification that the EXML binary format needs.  It replaces
 *  <code>org.msgpack:msgpack-core</code>, which is tied to Java 8 and uses
 *  <code>sun.misc.Unsafe</code> for its buffers.
 */
public final class MsgPack {
    private MsgPack() {
    }

    public static MsgPacker newPacker(OutputStream out) {
        return new MsgPacker(new BufferedOutputStream(out, 8192));
    }

    public static MsgBufferPacker newBufferPacker() {
        return MsgBufferPacker.create();
    }

    public static MsgUnpacker newUnpacker(InputStream in) {
        return new MsgUnpacker(new BufferedInputStream(in, 8192));
    }

    public static MsgUnpacker newUnpacker(byte[] data) {
        return new MsgUnpacker(new ByteArrayInputStream(data));
    }

    /** a block of packing operations; the packer methods throw IOException */
    public interface PackerAction {
        void pack(MsgPacker packer) throws IOException;
    }

    /** helper: the MessagePack encoding of a single value */
    public static byte[] encode(PackerAction writer) throws IOException {
        MsgBufferPacker packer = newBufferPacker();
        writer.pack(packer);
        return packer.toByteArray();
    }
}
