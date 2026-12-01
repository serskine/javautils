package javautils.dbase;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseTest {
    @TempDir
    Path directory;

    private static final class IntegerRepository extends Database<Integer> {
        IntegerRepository(RandomAccessFile file) {
            super(Integer.BYTES, file, Comparator.naturalOrder());
        }

        @Override
        protected Integer fromBytes(byte[] bytes) {
            return ByteBuffer.wrap(bytes).getInt();
        }

        @Override
        protected int toBytes(byte[] bytes, int offset, Integer record) {
            ByteBuffer.wrap(bytes).putInt(offset, record);
            return Integer.BYTES;
        }
    }

    @Test
    void insertsFindsDeletesAndReopensInSortedOrder() throws IOException {
        Path path = directory.resolve("records.db");
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            IntegerRepository repository = new IntegerRepository(file);
            assertEquals(0, repository.size());
            for (int value : new int[]{5, 2, 8, 1, 3, 7, 9, 6}) {
                assertTrue(repository.insert(value));
            }
            assertFalse(repository.insert(5));
            assertEquals(8, repository.size());
            assertEquals(List.of(1, 2, 3, 5, 6, 7, 8, 9), repository.records());
            assertEquals(7, repository.find(7).orElseThrow());
            assertTrue(repository.find(10).isEmpty());
            assertTrue(repository.delete(5));
            assertTrue(repository.delete(1));
            assertFalse(repository.delete(100));
            assertEquals(List.of(2, 3, 6, 7, 8, 9), repository.records());
        }
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            IntegerRepository repository = new IntegerRepository(file);
            assertEquals(6, repository.size());
            assertTrue(repository.find(5).isEmpty());
            assertEquals(List.of(2, 3, 6, 7, 8, 9), repository.records());
            assertTrue(repository.insert(4));
            assertTrue(repository.delete(8));
            assertEquals(List.of(2, 3, 4, 6, 7, 9), repository.records());
        }
    }

    @Test
    void reusesFreedSlotsAcrossReopen() throws IOException {
        Path path = directory.resolve("reuse.db");
        long length;
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            IntegerRepository repository = new IntegerRepository(file);
            for (int i = 0; i < 10; i++) {
                assertTrue(repository.insert(i));
            }
            length = file.length();
            for (int i = 0; i < 10; i++) {
                assertTrue(repository.delete(i));
            }
            assertTrue(repository.records().isEmpty());
        }
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            IntegerRepository repository = new IntegerRepository(file);
            for (int i = 10; i < 20; i++) {
                assertTrue(repository.insert(i));
            }
            assertEquals(length, file.length());
            assertEquals(10, repository.size());
        }
    }

    @Test
    void matchesTreeSetAcrossMixedOperationsAndReopen() throws IOException {
        Path path = directory.resolve("mixed.db");
        TreeSet<Integer> expected = new TreeSet<>();
        Random random = new Random(12345);
        for (int round = 0; round < 4; round++) {
            try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
                IntegerRepository repository = new IntegerRepository(file);
                for (int i = 0; i < 250; i++) {
                    int value = random.nextInt(150);
                    if (random.nextBoolean()) {
                        assertEquals(expected.add(value), repository.insert(value));
                    } else {
                        assertEquals(expected.remove(value), repository.delete(value));
                    }
                    assertEquals(expected.size(), repository.size());
                    assertEquals(new ArrayList<>(expected), repository.records());
                }
            }
        }
    }

    @Test
    void rotationsPreserveAllRecordsForDifferentInsertionOrders() throws IOException {
        for (int[] values : new int[][]{{3, 2, 1}, {1, 2, 3}, {3, 1, 2}, {1, 3, 2}}) {
            Path path = directory.resolve("rotation" + values[0] + values[1] + values[2]);
            try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
                IntegerRepository repository = new IntegerRepository(file);
                for (int value : values) {
                    assertTrue(repository.insert(value));
                }
                assertEquals(List.of(1, 2, 3), repository.records());
                assertTrue(repository.delete(2));
                assertEquals(List.of(1, 3), repository.records());
            }
        }
    }

    @Test
    void maintainsBalancedTreeForSortedInsertsAndDeletes() throws IOException {
        Path path = directory.resolve("balanced.db");
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            IntegerRepository repository = new IntegerRepository(file);
            for (int i = 0; i < 400; i++) {
                assertTrue(repository.insert(i));
            }
            for (int i = 0; i < 400; i += 3) {
                assertTrue(repository.delete(i));
            }
            file.seek(16);
            long root = file.readLong();
            Set<Long> visited = new HashSet<>();
            assertAvl(file, root, visited);
            assertEquals(repository.size(), visited.size());
        }
    }

    private int assertAvl(RandomAccessFile file, long index, Set<Long> visited) throws IOException {
        if (index == -1) {
            return 0;
        }
        assertTrue(visited.add(index), "node is referenced more than once");
        file.seek(40 + index * 24);
        long left = file.readLong();
        long right = file.readLong();
        int height = file.readInt();
        int leftHeight = assertAvl(file, left, visited);
        int rightHeight = assertAvl(file, right, visited);
        assertTrue(Math.abs(leftHeight - rightHeight) <= 1, "unbalanced node " + index);
        assertEquals(1 + Math.max(leftHeight, rightHeight), height);
        return height;
    }

    @Test
    void rejectsTruncatedAndIncompatibleFiles() throws IOException {
        Path path = directory.resolve("invalid.db");
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            file.writeInt(1);
            assertThrows(IOException.class, () -> new IntegerRepository(file).size());
        }
        Path valid = directory.resolve("valid.db");
        try (RandomAccessFile file = new RandomAccessFile(valid.toFile(), "rw")) {
            IntegerRepository repository = new IntegerRepository(file);
            repository.insert(1);
            file.setLength(file.length() - 1);
            assertThrows(IOException.class, () -> new IntegerRepository(file).size());
        }
    }
}
