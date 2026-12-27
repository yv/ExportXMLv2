package exml.io;

import exml.io.msgpack.MsgBufferPacker;
import exml.io.msgpack.MsgPack;
import exml.io.msgpack.MsgType;
import exml.io.msgpack.MsgUnpacker;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Tests for the built-in MessagePack codec (exml.io.msgpack).
 *
 * The byte-level expectations are the encodings of the MessagePack
 * specification; they are the ones msgpack-core wrote, so the binary format
 * stays compatible.
 */
public class TestMsgPack {

    private static byte[] packInt(int v) throws IOException {
        return MsgPack.encode(p -> p.packInt(v));
    }

    @Test
    public void testIntegerEncodings() throws IOException {
        assertArrayEquals(new byte[]{0x00}, packInt(0));
        assertArrayEquals(new byte[]{0x7f}, packInt(127));
        assertArrayEquals(new byte[]{(byte)0xcc, (byte)0x80}, packInt(128));
        assertArrayEquals(new byte[]{(byte)0xcd, 0x01, 0x2c}, packInt(300));
        assertArrayEquals(new byte[]{(byte)0xce, 0x00, 0x01, 0x00, 0x00}, packInt(65536));
        assertArrayEquals(new byte[]{(byte)0xff}, packInt(-1));
        assertArrayEquals(new byte[]{(byte)0xe0}, packInt(-32));
        assertArrayEquals(new byte[]{(byte)0xd0, (byte)0xdf}, packInt(-33));
        assertArrayEquals(new byte[]{(byte)0xd1, (byte)0xff, (byte)0x00}, packInt(-256));
    }

    @Test
    public void testStringEncodings() throws IOException {
        assertArrayEquals(new byte[]{(byte)0xa1, 0x61}, MsgPack.encode(p -> p.packString("a")));
        byte[] umlauts = MsgPack.encode(p -> p.packString("Ümläüts"));
        // 8 characters, 10 bytes in UTF-8 -> fixstr
        assertEquals((byte)0xaa, umlauts[0]);
        assertEquals(11, umlauts.length);
        StringBuilder longString = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longString.append('x');
        }
        byte[] longEncoded = MsgPack.encode(p -> p.packString(longString.toString()));
        assertEquals((byte)0xda, longEncoded[0]); // str16
        assertEquals(0x01, longEncoded[1]);
        assertEquals(0x2c, longEncoded[2]);
    }

    @Test
    public void testHeaderEncodings() throws IOException {
        assertArrayEquals(new byte[]{(byte)0x93}, MsgPack.encode(p -> p.packArrayHeader(3)));
        assertArrayEquals(new byte[]{(byte)0x82}, MsgPack.encode(p -> p.packMapHeader(2)));
        assertArrayEquals(new byte[]{(byte)0xdc, 0x00, 0x10},
                MsgPack.encode(p -> p.packArrayHeader(16)));
        assertArrayEquals(new byte[]{(byte)0xde, 0x00, 0x10},
                MsgPack.encode(p -> p.packMapHeader(16)));
        assertArrayEquals(new byte[]{(byte)0xc0}, MsgPack.encode(p -> p.packNil()));
    }

    @Test
    public void testRoundTripOfValue() throws IOException {
        MsgBufferPacker packer = MsgPack.newBufferPacker();
        packer.packArrayHeader(2);
        packer.packString("exml1");
        packer.packMapHeader(1);
        packer.packString("word");
        packer.packArrayHeader(2);
        packer.packInt(7);
        packer.packNil();
        byte[] data = packer.toByteArray();

        MsgUnpacker unpacker = MsgPack.newUnpacker(data);
        assertEquals(2, unpacker.unpackArrayHeader());
        assertEquals("exml1", unpacker.unpackString());
        assertEquals(1, unpacker.unpackMapHeader());
        assertEquals("word", unpacker.unpackString());
        assertEquals(2, unpacker.unpackArrayHeader());
        assertEquals(MsgType.INTEGER, unpacker.nextType());
        assertEquals(7, unpacker.unpackInt());
        assertEquals(MsgType.NIL, unpacker.nextType());
        unpacker.unpackNil();

        // and the same data decoded generically
        Object value = MsgPack.newUnpacker(data).unpackValue();
        assertInstanceOf(List.class, value);
        List<?> list = (List<?>) value;
        assertEquals("exml1", list.get(0));
        Map<?, ?> map = (Map<?, ?>) list.get(1);
        assertEquals(java.util.Arrays.asList(7L, null), map.get("word"));
    }

    /** other MessagePack implementations may use a longer encoding than
     *  necessary; the reader has to accept those too */
    @Test
    public void testNonCanonicalInput() throws IOException {
        byte[] data = new byte[]{
                (byte)0xdc, 0x00, 0x02,             // array16 with 2 elements
                (byte)0xd9, 0x01, 0x61,             // str8 "a"
                (byte)0xd2, 0x00, 0x00, 0x00, 0x05, // int32 5
        };
        MsgUnpacker unpacker = MsgPack.newUnpacker(data);
        assertEquals(2, unpacker.unpackArrayHeader());
        assertEquals("a", unpacker.unpackString());
        assertEquals(5, unpacker.unpackInt());
    }

    @Test
    public void testTruncatedInputFails() throws IOException {
        byte[] data = MsgPack.encode(p -> p.packString("hello"));
        MsgUnpacker unpacker = MsgPack.newUnpacker(java.util.Arrays.copyOf(data, 3));
        assertThrows(IOException.class, unpacker::unpackString);
    }
}
