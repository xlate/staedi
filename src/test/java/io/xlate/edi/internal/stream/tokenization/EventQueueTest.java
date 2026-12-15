package io.xlate.edi.internal.stream.tokenization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Random;

import org.junit.jupiter.api.Test;

class EventQueueTest {

    private static StreamEvent event() {
        return new StreamEvent();
    }

    @Test
    void emptyQueue() {
        EventQueue queue = new EventQueue();
        assertTrue(queue.isEmpty());
        assertEquals(0, queue.size());
        assertNull(queue.peekFirst());
        assertNull(queue.peekLast());
        assertThrows(NoSuchElementException.class, queue::getFirst);
        assertThrows(NoSuchElementException.class, queue::getLast);
        assertThrows(NoSuchElementException.class, queue::removeFirst);
    }

    @Test
    void fifoOrder() {
        EventQueue queue = new EventQueue();
        StreamEvent a = event();
        StreamEvent b = event();
        StreamEvent c = event();
        queue.add(a);
        queue.add(b);
        queue.add(c);

        assertSame(a, queue.peekFirst());
        assertSame(c, queue.peekLast());
        assertSame(a, queue.removeFirst());
        assertSame(b, queue.removeFirst());
        assertSame(c, queue.removeFirst());
        assertTrue(queue.isEmpty());
    }

    @Test
    void insertAtHeadMiddleAndTail() {
        EventQueue queue = new EventQueue();
        StreamEvent a = event();
        StreamEvent b = event();
        StreamEvent c = event();
        StreamEvent d = event();
        queue.add(b);
        queue.add(d);
        queue.add(0, a);
        queue.add(2, c);

        assertEquals(Arrays.asList(a, b, c, d), new ArrayList<>(queue));
    }

    @Test
    void indexOfUsesIdentityForEvents() {
        EventQueue queue = new EventQueue();
        StreamEvent a = event();
        StreamEvent b = event();
        queue.add(a);
        queue.add(b);

        assertEquals(0, queue.indexOf(a));
        assertEquals(1, queue.indexOf(b));
        assertEquals(-1, queue.indexOf(event()));
        assertEquals(-1, queue.indexOf(null));
    }

    @Test
    void clearResetsQueue() {
        EventQueue queue = new EventQueue();
        for (int i = 0; i < 40; i++) {
            queue.add(event());
        }
        queue.clear();

        assertTrue(queue.isEmpty());
        assertNull(queue.peekFirst());
        StreamEvent after = event();
        queue.add(after);
        assertSame(after, queue.getFirst());
        assertEquals(1, queue.size());
    }

    @Test
    void wraparoundAndGrowthPreserveOrder() {
        EventQueue queue = new EventQueue();
        List<StreamEvent> expected = new ArrayList<>();

        // Advance head around the ring, then grow past the initial capacity
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 12; i++) {
                StreamEvent e = event();
                queue.add(e);
                expected.add(e);
            }
            for (int i = 0; i < 10; i++) {
                assertSame(expected.remove(0), queue.removeFirst());
            }
        }
        for (int i = 0; i < 50; i++) {
            StreamEvent e = event();
            queue.add(e);
            expected.add(e);
        }

        assertEquals(expected, new ArrayList<>(queue));
    }

    @Test
    void matchesLinkedListUnderRandomOperations() {
        // LinkedList is the reference behavior this queue replaces
        Random random = new Random(42);
        EventQueue queue = new EventQueue();
        LinkedList<StreamEvent> reference = new LinkedList<>();

        for (int step = 0; step < 20_000; step++) {
            int op = random.nextInt(100);
            if (op < 40) {
                StreamEvent e = event();
                queue.add(e);
                reference.add(e);
            } else if (op < 55) {
                StreamEvent e = event();
                int index = reference.isEmpty() ? 0 : random.nextInt(reference.size() + 1);
                queue.add(index, e);
                reference.add(index, e);
            } else if (op < 85) {
                if (!reference.isEmpty()) {
                    assertSame(reference.removeFirst(), queue.removeFirst());
                }
            } else if (op < 97) {
                if (!reference.isEmpty()) {
                    int index = random.nextInt(reference.size());
                    assertSame(reference.remove(index), queue.remove(index));
                }
            } else if (step % 7 == 0) {
                queue.clear();
                reference.clear();
            }

            assertEquals(reference.size(), queue.size());
            assertEquals(reference.isEmpty(), queue.isEmpty());
            if (!reference.isEmpty()) {
                assertSame(reference.getFirst(), queue.peekFirst());
                assertSame(reference.getLast(), queue.peekLast());
                StreamEvent probe = reference.get(random.nextInt(reference.size()));
                assertEquals(reference.indexOf(probe), queue.indexOf(probe));
            }
        }

        assertEquals(new ArrayList<>(reference), new ArrayList<>(queue));
    }

    @Test
    void indexOutOfBoundsIsReported() {
        EventQueue queue = new EventQueue();
        queue.add(event());

        assertThrows(IndexOutOfBoundsException.class, () -> queue.get(1));
        assertThrows(IndexOutOfBoundsException.class, () -> queue.get(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> queue.add(2, event()));
        assertThrows(IndexOutOfBoundsException.class, () -> queue.add(-1, event()));
        assertThrows(IndexOutOfBoundsException.class, () -> queue.remove(1));
    }
}
