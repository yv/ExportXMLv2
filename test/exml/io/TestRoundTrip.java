package exml.io;

import exml.GenericMarkable;
import exml.MarkableLevel;
import exml.MissingObjectException;
import exml.objects.Attribute;
import exml.tueba.TuebaDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.xml.stream.XMLStreamException;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** End-to-end tests for the XML and the binary (msgpack) format.
 *
 * These exercise the reflection-based bean accessors
 * (exml.objects.BeanAccessors) and all compression codecs, i.e. the parts
 * that are most sensitive to the Java runtime version.
 */
public class TestRoundTrip {
    @TempDir
    Path tmp;

    @Test
    public void testBeanAccessors() throws XMLStreamException, IOException, MissingObjectException {
        TuebaDocument doc = TestUtils.readExmlResource(getClass(), "simple.exml.xml");
        // the writer requires every terminal to have an xml:id
        for (int i = 0; i < doc.size(); i++) {
            doc.getTerminal(i).setXMLId("w" + i);
        }
        MarkableLevel<BeanMarkable> level =
                doc.markableLevelForClass(BeanMarkable.class, "test");
        BeanMarkable markable = level.addMarkable(0, 2);
        markable.setXMLId("m0");

        // the bean accessors read and write the public field
        @SuppressWarnings("rawtypes")
        Attribute label_attr = level.schema.attrs.get("label");
        label_attr.putString(markable, "foo", doc);
        assertEquals("foo", markable.label,
                "generated accessor should set the bean property");
        assertEquals("foo", label_attr.getString(markable, doc),
                "generated accessor should read the bean property");

        // ... and the writer uses them to serialize the markable
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DocumentWriter.writeDocument(doc, out);
        String xml = out.toString(StandardCharsets.UTF_8);
        assertTrue(xml.contains("<test xml:id=\"m0\" label=\"foo\">"),
                "markable should be written with its bean attribute:\n" + xml);
    }

    @Test
    public void testBinaryRoundTrip() throws IOException {
        TuebaDocument doc = TestUtils.readExmlResource(getClass(), "simple.exml.xml");
        String[] extensions = {".exml.bin", ".exml.bin.gz", ".exml.snp", ".exml.lz4"};
        for (String ext: extensions) {
            File f = tmp.resolve("simple" + ext).toFile();
            MessagePackWriter.writeBinary(doc, f.getPath());
            TuebaDocument result = new TuebaDocument();
            MessagePackReader.readBinary(result, f.getPath());
            assertEquals(17, result.size(), ext + ": number of words");
            assertEquals("Ümläüts", result.getTerminal(11).getWord(),
                    ext + ": non-ascii word");
            assertEquals(3, result.sentences.getMarkables().size(),
                    ext + ": sentence markables");
        }
    }
}
