package exml.io;

import exml.tueba.TuebaDocument;
import exml.tueba.TuebaSentenceMarkable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Tests document loading
 */
public class TestReader {
    private TuebaDocument simple;

    @BeforeEach
    public void setUp() {
        simple = TestUtils.readExmlResource(getClass(), "simple.exml.xml");
    }

    @Test
    public void testBasic() {
        assertEquals(17, simple.size(),
                "length should be number of words");
        assertEquals(3, simple.sentences.getMarkables().size(),
                "three sentence markables");
        assertEquals(1, simple.texts.getMarkables().size(),
                "one text markable");
        assertEquals(2, simple.topics.getMarkables().size(),
                "two topic markables");
    }

    @Test
    public void testMarkableOffsets() {
        assertEquals("Ümläüts", simple.getTerminal(11).getWord(),
                "should import words with non-ascii characters");
        TuebaSentenceMarkable sent =
                new ArrayList<>(simple.sentences.getMarkables()).get(1);
        assertEquals(5, sent.getStart(),
                "correct start offset");
        assertEquals(11, sent.getEnd(),
                "correct end offset");
        assertEquals(null, sent.getHoles(),
                "no holes");
    }

    @Test
    public void testMarkableQueries() {
        // getMarkablesinRange returns all markables where the
        // start point overlaps
        List<TuebaSentenceMarkable> sentences_region1 =
                simple.sentences.getMarkablesInRange(0, 7);
        assertEquals(2, sentences_region1.size(),
                "should return two sentences");
        TuebaSentenceMarkable sent1 = sentences_region1.get(0);
        assertEquals(0, sent1.getStart(),
                "correct start offset 1");
        assertEquals(5, sent1.getEnd(),
                "correct end offset 1");
        TuebaSentenceMarkable sent2 = sentences_region1.get(1);
        assertEquals(5, sent2.getStart(),
                "correct start offset 2");
        assertEquals(11, sent2.getEnd(),
                "correct end offset 2");
    }
}
