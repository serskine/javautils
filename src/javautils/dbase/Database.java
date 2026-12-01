package javautils.dbase;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Fixed-size records indexed by an on-disk AVL tree. The comparator and record
 * serialization must remain consistent when a file is reopened. This class
 * uses its own file format and does not read raw fixed-size record files.
 *
 * <p>Operations are synchronized per database instance, but do not coordinate
 * with other instances or processes. Writes are not crash-atomic. The caller
 * owns and closes the supplied file.</p>
 */
public abstract class Database<T> {
    private static final int MAGIC = 0x4A445231;
    private static final int VERSION = 1;
    private static final long HEADER_SIZE = 40;
    private static final long NODE_HEADER_SIZE = 20;
    private static final long NONE = -1;

    protected final int recordSize;
    protected final RandomAccessFile file;
    protected final Comparator<T> cmp;

    private boolean initialized;
    private long root;
    private long free;
    private long count;
    private long slots;
    private long modifications;

    public Database(final int recordSize, final RandomAccessFile file, final Comparator<T> cmp) {
        if (recordSize <= 0) {
            throw new IllegalArgumentException("recordSize must be positive");
        }
        this.recordSize = recordSize;
        this.file = Objects.requireNonNull(file, "file");
        this.cmp = Objects.requireNonNull(cmp, "comparator");
    }

    /** Decodes exactly one fixed-size record. */
    protected abstract T fromBytes(byte[] recordBytes);

    /**
     * Writes a record and returns the number of bytes written. Any unused bytes
     * in the fixed-size record are zero-filled.
     */
    protected abstract int toBytes(byte[] recordBytes, int offset, T record);

    /** SQL table name for this database; subclasses may override it. */
    protected String queryTableName() {
        return "records";
    }

    /** Maps SQL column names to accessors and literal converters. */
    protected Map<String, QueryField<T, ?>> queryFields() {
        return Map.of();
    }

    /**
     * Executes {@code SELECT * FROM table [WHERE expression]} lazily in
     * comparator order. Expressions support comparisons, AND, OR, NOT,
     * parentheses, and IS [NOT] NULL. Literals are strings (single quoted,
     * with doubled quotes for escaping), numbers, TRUE, FALSE, or NULL. SQL
     * null comparisons evaluate to unknown and do not match. Subclasses expose
     * named fields using {@link #queryFields()} and may choose the table name
     * using {@link #queryTableName()}. Unsupported SQL is rejected.
     * Iterators fail fast if a mutation begins through this instance and wrap
     * read errors in {@link UncheckedIOException}; the backing file must remain
     * open. Changes through another instance or process are not detected.
     */
    public synchronized Iterator<T> query(String sql) throws IOException {
        Function<T, Boolean> filter = SelectQuery.parse(sql, queryTableName(), queryFields());
        initialize();
        return new QueryIterator(root, modifications, filter);
    }

    /** Inserts a record, returning false if an equal key already exists. */
    public synchronized boolean insert(T record) throws IOException {
        Objects.requireNonNull(record, "record");
        initialize();
        if (findNode(record) != NONE) {
            return false;
        }
        byte[] bytes = serialize(record);
        modifications++;
        root = insert(root, record, bytes);
        count++;
        writeHeader();
        return true;
    }

    /** Finds the stored record whose comparator key equals the supplied key. */
    public synchronized Optional<T> find(T key) throws IOException {
        Objects.requireNonNull(key, "key");
        initialize();
        long index = findNode(key);
        return index == NONE ? Optional.empty() : Optional.of(readNode(index).record);
    }

    /** Deletes the record equal to the supplied key, returning whether it existed. */
    public synchronized boolean delete(T key) throws IOException {
        Objects.requireNonNull(key, "key");
        initialize();
        if (findNode(key) == NONE) {
            return false;
        }
        modifications++;
        root = delete(root, key);
        count--;
        writeHeader();
        return true;
    }

    /** Returns all records in comparator order. */
    public synchronized List<T> records() throws IOException {
        initialize();
        List<T> records = new ArrayList<>();
        collect(root, records);
        return records;
    }

    public synchronized long size() throws IOException {
        initialize();
        return count;
    }

    private final class QueryIterator implements Iterator<T> {
        private final Deque<Long> stack = new ArrayDeque<>();
        private final long expectedModifications;
        private final Function<T, Boolean> filter;
        private long current;
        private T next;
        private boolean ready;

        QueryIterator(long root, long expectedModifications, Function<T, Boolean> filter) {
            this.current = root;
            this.expectedModifications = expectedModifications;
            this.filter = filter;
        }

        @Override
        public boolean hasNext() {
            synchronized (Database.this) {
                checkModification();
                if (ready) {
                    return true;
                }
                try {
                    while (current != NONE || !stack.isEmpty()) {
                        while (current != NONE) {
                            Node node = readNode(current);
                            stack.push(current);
                            current = node.left;
                        }
                        Node node = readNode(stack.peek());
                        stack.pop();
                        current = node.right;
                        if (filter.apply(node.record)) {
                            next = node.record;
                            ready = true;
                            return true;
                        }
                    }
                    return false;
                } catch (IOException e) {
                    throw new UncheckedIOException("Failed to read query results", e);
                }
            }
        }

        @Override
        public T next() {
            synchronized (Database.this) {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                T result = next;
                next = null;
                ready = false;
                return result;
            }
        }

        private void checkModification() {
            if (modifications != expectedModifications) {
                throw new ConcurrentModificationException("Database changed during query");
            }
        }
    }

    private final class Node {
        long index;
        long left;
        long right;
        int height;
        T record;
        byte[] bytes;

        Node(long index, long left, long right, int height, T record, byte[] bytes) {
            this.index = index;
            this.left = left;
            this.right = right;
            this.height = height;
            this.record = record;
            this.bytes = bytes;
        }
    }

    private void initialize() throws IOException {
        if (initialized) {
            return;
        }
        long length = file.length();
        if (length == 0) {
            root = NONE;
            free = NONE;
            count = 0;
            slots = 0;
            writeHeader();
        } else {
            if (length < HEADER_SIZE) {
                throw new IOException("Incomplete repository header");
            }
            file.seek(0);
            int magic = file.readInt();
            int version = file.readInt();
            int storedRecordSize = file.readInt();
            int reserved = file.readInt();
            long storedRoot = file.readLong();
            long storedFree = file.readLong();
            long storedCount = file.readLong();
            long nodeSize = NODE_HEADER_SIZE + recordSize;
            if (magic != MAGIC || version != VERSION || storedRecordSize != recordSize || reserved != 0
                    || (length - HEADER_SIZE) % nodeSize != 0) {
                throw new IOException("Invalid or incompatible repository file");
            }
            long storedSlots = (length - HEADER_SIZE) / nodeSize;
            if (!validIndex(storedRoot, storedSlots) || !validIndex(storedFree, storedSlots)
                    || storedCount < 0 || storedCount > storedSlots
                    || (storedCount == 0) != (storedRoot == NONE)) {
                throw new IOException("Invalid repository header");
            }
            root = storedRoot;
            free = storedFree;
            count = storedCount;
            slots = storedSlots;
        }
        initialized = true;
    }

    private static boolean validIndex(long index, long slots) {
        return index == NONE || (index >= 0 && index < slots);
    }

    private void writeHeader() throws IOException {
        file.seek(0);
        file.writeInt(MAGIC);
        file.writeInt(VERSION);
        file.writeInt(recordSize);
        file.writeInt(0);
        file.writeLong(root);
        file.writeLong(free);
        file.writeLong(count);
    }

    private long offset(long index) throws IOException {
        if (index < 0 || index >= slots) {
            throw new IOException("Invalid repository node index: " + index);
        }
        try {
            return Math.addExact(HEADER_SIZE, Math.multiplyExact(index, NODE_HEADER_SIZE + recordSize));
        } catch (ArithmeticException e) {
            throw new IOException("Repository offset overflow", e);
        }
    }

    private byte[] serialize(T record) {
        byte[] bytes = new byte[recordSize];
        int written = toBytes(bytes, 0, record);
        if (written < 0 || written > recordSize) {
            throw new IllegalArgumentException("Serializer returned an invalid record length: " + written);
        }
        return bytes;
    }

    private Node readNode(long index) throws IOException {
        file.seek(offset(index));
        long left = file.readLong();
        long right = file.readLong();
        int height = file.readInt();
        if (!validIndex(left, slots) || !validIndex(right, slots) || height < 1) {
            throw new IOException("Invalid repository node: " + index);
        }
        byte[] bytes = new byte[recordSize];
        file.readFully(bytes);
        T record = Objects.requireNonNull(fromBytes(bytes.clone()), "deserialized record");
        return new Node(index, left, right, height, record, bytes);
    }

    private void writeNode(Node node) throws IOException {
        file.seek(offset(node.index));
        file.writeLong(node.left);
        file.writeLong(node.right);
        file.writeInt(node.height);
        file.write(node.bytes);
    }

    private long allocate(T record, byte[] bytes) throws IOException {
        long index;
        if (free != NONE) {
            index = free;
            file.seek(offset(index));
            free = file.readLong();
            if (!validIndex(free, slots)) {
                throw new IOException("Invalid free-list index");
            }
        } else {
            index = slots++;
        }
        writeNode(new Node(index, NONE, NONE, 1, record, bytes));
        return index;
    }

    private void release(long index) throws IOException {
        file.seek(offset(index));
        file.writeLong(free);
        file.writeLong(NONE);
        file.writeInt(0);
        free = index;
    }

    private long findNode(T key) throws IOException {
        long index = root;
        while (index != NONE) {
            Node node = readNode(index);
            int comparison = cmp.compare(key, node.record);
            if (comparison == 0) {
                return index;
            }
            index = comparison < 0 ? node.left : node.right;
        }
        return NONE;
    }

    private long insert(long index, T record, byte[] bytes) throws IOException {
        if (index == NONE) {
            return allocate(record, bytes);
        }
        Node node = readNode(index);
        if (cmp.compare(record, node.record) < 0) {
            node.left = insert(node.left, record, bytes);
        } else {
            node.right = insert(node.right, record, bytes);
        }
        return rebalance(node);
    }

    private long delete(long index, T key) throws IOException {
        Node node = readNode(index);
        int comparison = cmp.compare(key, node.record);
        if (comparison < 0) {
            node.left = delete(node.left, key);
        } else if (comparison > 0) {
            node.right = delete(node.right, key);
        } else if (node.left == NONE || node.right == NONE) {
            long child = node.left != NONE ? node.left : node.right;
            release(index);
            return child;
        } else {
            Node successor = readNode(node.right);
            while (successor.left != NONE) {
                successor = readNode(successor.left);
            }
            node.record = successor.record;
            node.bytes = successor.bytes;
            node.right = delete(node.right, successor.record);
        }
        return rebalance(node);
    }

    private int height(long index) throws IOException {
        return index == NONE ? 0 : readNode(index).height;
    }

    private void updateHeight(Node node) throws IOException {
        node.height = 1 + Math.max(height(node.left), height(node.right));
    }

    private long rebalance(Node node) throws IOException {
        updateHeight(node);
        int balance = height(node.left) - height(node.right);
        if (balance > 1) {
            Node left = readNode(node.left);
            if (height(left.left) < height(left.right)) {
                node.left = rotateLeft(left);
            }
            return rotateRight(node);
        }
        if (balance < -1) {
            Node right = readNode(node.right);
            if (height(right.right) < height(right.left)) {
                node.right = rotateRight(right);
            }
            return rotateLeft(node);
        }
        writeNode(node);
        return node.index;
    }

    private long rotateLeft(Node node) throws IOException {
        Node pivot = readNode(node.right);
        node.right = pivot.left;
        pivot.left = node.index;
        updateHeight(node);
        writeNode(node);
        updateHeight(pivot);
        writeNode(pivot);
        return pivot.index;
    }

    private long rotateRight(Node node) throws IOException {
        Node pivot = readNode(node.left);
        node.left = pivot.right;
        pivot.right = node.index;
        updateHeight(node);
        writeNode(node);
        updateHeight(pivot);
        writeNode(pivot);
        return pivot.index;
    }

    private void collect(long index, List<T> records) throws IOException {
        if (index != NONE) {
            Node node = readNode(index);
            collect(node.left, records);
            records.add(node.record);
            collect(node.right, records);
        }
    }
}
