package exml;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Tests for the self-contained span representation. */
public class TestSpan {

    private static Span span(int... offsets) {
        Span result = new Span();
        result.addAll(offsets);
        return result;
    }

    @Test
    public void testContiguousSpan() {
        Span s = span(3, 7);
        assertEquals(2, s.size());
        assertEquals(3, s.getStart());
        assertEquals(7, s.getEnd());
        assertArrayEquals(new int[0], s.getHoles());
        assertEquals(4, s.spanLength());
        assertEquals(2, s.toArray().length);
    }

    @Test
    public void testDiscontinuousSpan() {
        Span s = span(1, 4, 6, 9);
        assertEquals(1, s.getStart());
        assertEquals(9, s.getEnd());
        assertArrayEquals(new int[]{4, 6}, s.getHoles());
        assertEquals(6, s.spanLength());
    }

    @Test
    public void testEmptySpan() {
        Span s = new Span();
        assertTrue(s.isEmpty());
        assertEquals(0, s.size());
        assertArrayEquals(new int[0], s.getHoles());
        assertEquals(0, s.spanLength());
    }

    @Test
    public void testAddAndAddAll() {
        Span s = new Span();
        s.add(1).add(2);
        s.addAll(new int[]{5, 8});
        assertArrayEquals(new int[]{1, 2, 5, 8}, s.toArray());
        s.addAll(span(10, 11));
        assertEquals(11, s.getEnd());
    }

    @Test
    public void testUnion() {
        Span one = span(0, 5);
        Span other = span(3, 8);
        assertArrayEquals(new int[]{0, 8}, one.union(other).toArray());
        assertArrayEquals(new int[]{0, 5}, one.union(span(2, 3)).toArray());
    }

    @Test
    public void testValueSemantics() {
        Span a = span(2, 5, 7, 9);
        Span b = span(2, 5, 7, 9);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, span(2, 5));
        assertEquals("Span[2, 5, 7, 9]", a.toString());
        int[] seen = new int[a.size()];
        int i = 0;
        for (int offset : a) {
            seen[i++] = offset;
        }
        assertArrayEquals(new int[]{2, 5, 7, 9}, seen);
    }

    @Test
    public void testOutOfRangeAccess() {
        Span s = span(1, 2);
        assertThrows(IndexOutOfBoundsException.class, () -> s.get(2));
        assertThrows(IndexOutOfBoundsException.class, () -> s.get(-1));
    }
}
