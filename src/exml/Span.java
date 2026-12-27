package exml;

import java.util.Arrays;
import java.util.Iterator;
import java.util.NoSuchElementException;

/**
 * A span of terminals, stored as a flat list of start/end offsets:
 * <code>[start0, end0, start1, end1, ...]</code>. More than one pair means a
 * discontinuous span, the offsets in between are its holes.
 *
 * <p>This used to extend Eclipse Collections' <code>IntArrayList</code>. It is
 * now self-contained (backed by an <code>int[]</code>) so that the library does
 * not drag a collections framework into its public API.
 */
public class Span implements Iterable<Integer> {
    private static final int[] EMPTY = new int[0];

    private int[] elems;
    private int size;

    public Span() {
        this.elems = EMPTY;
    }

    public Span(int initialCapacity) {
        this.elems = initialCapacity <= 0 ? EMPTY : new int[initialCapacity];
    }

    public Span(int[] offsets) {
        this.elems = offsets.clone();
        this.size = offsets.length;
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public int get(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("index " + index + " for span of size " + size);
        }
        return elems[index];
    }

    public Span add(int offset) {
        if (size == elems.length) {
            elems = Arrays.copyOf(elems, Math.max(4, size * 2));
        }
        elems[size++] = offset;
        return this;
    }

    public Span addAll(int[] offsets) {
        if (offsets == null) {
            return this;
        }
        if (size + offsets.length > elems.length) {
            elems = Arrays.copyOf(elems, Math.max(size + offsets.length, Math.max(4, size * 2)));
        }
        System.arraycopy(offsets, 0, elems, size, offsets.length);
        size += offsets.length;
        return this;
    }

    public Span addAll(Span other) {
        if (size + other.size > elems.length) {
            elems = Arrays.copyOf(elems, Math.max(size + other.size, Math.max(4, size * 2)));
        }
        System.arraycopy(other.elems, 0, elems, size, other.size);
        size += other.size;
        return this;
    }

    /** a copy of the offsets */
    public int[] toArray() {
        return Arrays.copyOf(elems, size);
    }

    public int getStart() {
        return get(0);
    }

    public int getEnd() {
        return get(size() - 1);
    }

    /** the offsets strictly between the first and the last one */
    public int[] getHoles() {
        if (size <= 2) {
            return EMPTY;
        }
        return Arrays.copyOfRange(elems, 1, size - 1);
    }

    public int spanLength() {
        int result = 0;
        for (int i = 0; i < size; i += 2) {
            result += get(i + 1) - get(i);
        }
        return result;
    }

    public static Span setOrUnion(Span one, Span other, int threshold,
                                  int other_w) {
        Span result = new Span();
        int posn1 = 0, posn2 = 0;
        int w = 0;
        while (posn1 < one.size() && posn2 < other.size()) {
            int old_w = w;
            int diff = one.get(posn1) - other.get(posn2);
            if (diff <= 0) {
                if ((posn1 % 2) == 0) {
                    w += 1;
                } else {
                    w -= 1;
                }
            }
            if (diff >= 0) {
                if ((posn2 % 2) == 0) {
                    w += other_w;
                } else {
                    w -= other_w;
                }
            }
            if (old_w < threshold && w >= threshold) {
                result.add(one.get(posn1));
            } else if (old_w >= threshold && w < threshold) {
                result.add(one.get(posn1));
            }
            if (diff <= 0)
                posn1++;
            if (diff >= 0)
                posn2++;
        }
        if (threshold <= 1) {
            while (posn1 < one.size()) {
                result.add(one.get(posn1));
                posn1++;
            }
        }
        if (threshold <= other_w) {
            while (posn2 < other.size()) {
                result.add(other.get(posn2));
                posn2++;
            }
        }
        return result;
    }

    public Span union(Span other) {
        return setOrUnion(this, other, 1, 1);
    }

    public Span intersection(Span other) {
        return setOrUnion(this, other, 2, 1);
    }

    public Span setDiff(Span other) {
        return setOrUnion(this, other, 1, -1);
    }

    @Override
    public Iterator<Integer> iterator() {
        return new Iterator<>() {
            private int idx = 0;

            @Override
            public boolean hasNext() {
                return idx < size;
            }

            @Override
            public Integer next() {
                if (idx >= size) {
                    throw new NoSuchElementException();
                }
                return elems[idx++];
            }
        };
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Span)) {
            return false;
        }
        Span that = (Span) other;
        return size == that.size
                && Arrays.equals(Arrays.copyOf(elems, size), Arrays.copyOf(that.elems, that.size));
    }

    @Override
    public int hashCode() {
        int result = 1;
        for (int i = 0; i < size; i++) {
            result = 31 * result + elems[i];
        }
        return result;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Span[");
        for (int i = 0; i < size; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(elems[i]);
        }
        return sb.append(']').toString();
    }
}
