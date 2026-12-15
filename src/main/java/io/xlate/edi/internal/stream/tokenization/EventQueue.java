package io.xlate.edi.internal.stream.tokenization;

import java.util.AbstractList;
import java.util.NoSuchElementException;
import java.util.RandomAccess;

/**
 * FIFO queue of stream events backed by a power-of-two ring buffer.
 * <p>
 * Events are appended at the tail and consumed from the head, and
 * {@link #add(int, StreamEvent)} inserts at an arbitrary index, which is needed
 * when a completed hierarchical level is placed before its successor. Unlike
 * {@link java.util.LinkedList}, no node is allocated per element; the backing
 * array is reused and grows only when the queue exceeds its capacity.
 * <p>
 * Not thread-safe; instances are owned by a single {@link ProxyEventHandler}.
 */
final class EventQueue extends AbstractList<StreamEvent> implements RandomAccess {

    private static final int INITIAL_CAPACITY = 16;

    private StreamEvent[] elements = new StreamEvent[INITIAL_CAPACITY];
    /** Physical index of the logical first element. */
    private int head;
    private int size;

    /*
     * Equality is element-wise, as for any List. Declared explicitly because this
     * subclass adds state (the ring buffer) that must not change what equals means.
     */
    @Override
    public boolean equals(Object o) {
        return super.equals(o);
    }

    @Override
    public int hashCode() {
        return super.hashCode();
    }

    @Override
    public int size() {
        return size;
    }

    @Override
    public boolean isEmpty() {
        return size == 0;
    }

    @Override
    public StreamEvent get(int index) {
        checkElementIndex(index);
        return elements[physical(index)];
    }

    @Override
    public void add(int index, StreamEvent event) {
        if (index < 0 || index > size) {
            throw new IndexOutOfBoundsException("Index: " + index + ", Size: " + size);
        }

        ensureCapacity(size + 1);

        if (index == 0) {
            head = (head - 1) & mask();
            elements[head] = event;
        } else {
            // Shift the tail portion one slot toward the end; the slot at size is free
            for (int i = size; i > index; i--) {
                elements[physical(i)] = elements[physical(i - 1)];
            }
            elements[physical(index)] = event;
        }

        size++;
        modCount++;
    }

    @Override
    public StreamEvent remove(int index) {
        checkElementIndex(index);
        StreamEvent removed = elements[physical(index)];

        if (index == 0) {
            elements[head] = null;
            head = (head + 1) & mask();
        } else {
            for (int i = index; i < size - 1; i++) {
                elements[physical(i)] = elements[physical(i + 1)];
            }
            elements[physical(size - 1)] = null;
        }

        size--;
        modCount++;
        return removed;
    }

    @Override
    public void clear() {
        // Clear only the occupied slots: the array is reused and may be much larger than size
        for (int i = 0; i < size; i++) {
            elements[physical(i)] = null;
        }
        head = 0;
        size = 0;
        modCount++;
    }

    @Override
    public int indexOf(Object o) {
        for (int i = 0; i < size; i++) {
            StreamEvent e = elements[physical(i)];
            if (o == null ? e == null : o.equals(e)) {
                return i;
            }
        }
        return -1;
    }

    StreamEvent getFirst() {
        if (size == 0) {
            throw new NoSuchElementException();
        }
        return get(0);
    }

    StreamEvent getLast() {
        if (size == 0) {
            throw new NoSuchElementException();
        }
        return get(size - 1);
    }

    /** Returns the first event, or {@code null} if the queue is empty. */
    StreamEvent peekFirst() {
        return size == 0 ? null : get(0);
    }

    /** Returns the last event, or {@code null} if the queue is empty. */
    StreamEvent peekLast() {
        return size == 0 ? null : get(size - 1);
    }

    StreamEvent removeFirst() {
        if (size == 0) {
            throw new NoSuchElementException();
        }
        return remove(0);
    }

    private int mask() {
        return elements.length - 1;
    }

    /** Maps a logical index (0 = first) to its slot in the backing array. */
    private int physical(int logical) {
        return (head + logical) & mask();
    }

    private void checkElementIndex(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("Index: " + index + ", Size: " + size);
        }
    }

    private void ensureCapacity(int required) {
        if (required <= elements.length) {
            return;
        }

        int capacity = elements.length;
        while (capacity < required) {
            capacity <<= 1;
        }

        StreamEvent[] grown = new StreamEvent[capacity];
        for (int i = 0; i < size; i++) {
            grown[i] = elements[physical(i)];
        }
        elements = grown;
        head = 0;
    }
}
