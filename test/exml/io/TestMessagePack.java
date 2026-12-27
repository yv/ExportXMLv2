package exml.io;

import exml.io.msgpack.MsgBufferPacker;
import exml.io.msgpack.MsgPack;
import exml.io.msgpack.MsgUnpacker;
import exml.tueba.TuebaDocument;
import exml.tueba.TuebaSentenceMarkable;
import exml.tueba.TuebaTerminal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.ArrayList;

/** Basic tests for serialization and deserialization to msgpack
 */
public class TestMessagePack {
    private TuebaDocument simple;

    @BeforeEach
    public void setUp() {
        simple = TestUtils.readExmlResource(getClass(), "simple.exml.xml");
    }

    @Test
    public void testSerialization() throws IOException {
        MsgBufferPacker packer = MsgPack.newBufferPacker();
        MessagePackWriter<TuebaTerminal> wr = new MessagePackWriter<>(packer);
        wr.writeDocument(simple);
        packer.flush();
        byte[] data = packer.toByteArray();
        assertEquals((byte)0x93, data[0], "must start with a list header");
        TuebaDocument result = new TuebaDocument();
        MsgUnpacker unpacker = MsgPack.newUnpacker(data);
        MessagePackReader<TuebaTerminal> rd = new MessagePackReader<>(unpacker);
        rd.readDocument(result);
        assertEquals(17, simple.size(),
                "length should be number of words");
        assertEquals("Ümläüts", simple.getTerminal(11).getWord(),
                "should import words with non-ascii characters");
        TuebaSentenceMarkable sent =
                new ArrayList<>(simple.sentences.getMarkables()).get(1);
        assertEquals(5, sent.getStart(),
                "correct start offset");
        assertEquals(11, sent.getEnd(),
                "correct end offset");
        assertEquals(3, simple.sentences.getMarkables().size(),
                "three sentence markables");
        assertEquals(1, simple.texts.getMarkables().size(),
                "one text markable");
    }

    /** a document where only some objects have an xml:id must survive the
     *  round trip: the empty slots are packed as nil and must be consumed */
    @Test
    public void testPartialIds() throws IOException {
        for (int i = 0; i < simple.size(); i += 2) {
            simple.getTerminal(i).setXMLId("even_" + i);
        }
        MsgBufferPacker packer = MsgPack.newBufferPacker();
        new MessagePackWriter<TuebaTerminal>(packer).writeDocument(simple);
        byte[] data = packer.toByteArray();
        TuebaDocument result = new TuebaDocument();
        new MessagePackReader<TuebaTerminal>(MsgPack.newUnpacker(data)).readDocument(result);
        assertEquals(17, result.size(), "all words must be read");
        assertEquals("even_0", result.getTerminal(0).getXMLId());
        assertNull(result.getTerminal(1).getXMLId());
        assertEquals("even_2", result.getTerminal(2).getXMLId());
        assertEquals("This", result.getTerminal(0).getWord());
        assertEquals("is", result.getTerminal(1).getWord());
        assertEquals("Ümläüts", result.getTerminal(11).getWord());
    }
}
