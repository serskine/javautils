package javautils.dbase;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseQueryTest {
    @TempDir
    Path directory;

    record Person(int id, Integer age, String name) {}

    private static class People extends Database<Person> {
        int reads;

        People(RandomAccessFile file) {
            super(48, file, Comparator.comparingInt(Person::id));
        }

        @Override
        protected Person fromBytes(byte[] bytes) {
            reads++;
            ByteBuffer input = ByteBuffer.wrap(bytes);
            int id = input.getInt();
            int age = input.getInt();
            int length = input.getInt();
            byte[] name = new byte[Math.max(0, length)];
            input.get(name);
            return new Person(id, age < 0 ? null : age,
                length < 0 ? null : new String(name, StandardCharsets.UTF_8));
        }

        @Override
        protected int toBytes(byte[] bytes, int offset, Person person) {
            ByteBuffer output = ByteBuffer.wrap(bytes);
            output.position(offset);
            byte[] name = person.name() == null ? null : person.name().getBytes(StandardCharsets.UTF_8);
            output.putInt(person.id()).putInt(person.age() == null ? -1 : person.age())
                .putInt(name == null ? -1 : name.length);
            if (name != null) {
                output.put(name);
            }
            return output.position() - offset;
        }

        @Override
        protected String queryTableName() {
            return "people";
        }

        @Override
        protected Map<String, QueryField<Person, ?>> queryFields() {
            return Map.of(
                "id", new QueryField<>(Person::id, Integer::valueOf),
                "age", new QueryField<>(Person::age, Integer::valueOf),
                "name", new QueryField<>(Person::name, value -> value),
                "adult", new QueryField<>(person -> person.age() == null ? null : person.age() >= 30,
                    text -> {
                        if ("true".equalsIgnoreCase(text)) return true;
                        if ("false".equalsIgnoreCase(text)) return false;
                        throw new IllegalArgumentException("Invalid boolean: " + text);
                    }),
                "date", new QueryField<>(person -> LocalDate.of(2020, 1, person.id()), LocalDate::parse)
            );
        }
    }

    private static <T> List<T> collect(Iterator<T> iterator) {
        List<T> result = new ArrayList<>();
        iterator.forEachRemaining(result::add);
        return result;
    }

    private void populate(People db) throws IOException {
        db.insert(new Person(3, null, "O'Brien"));
        db.insert(new Person(1, 21, "Alice"));
        db.insert(new Person(4, 42, null));
        db.insert(new Person(2, 30, "Bob"));
    }

    @Test
    void selectsWithComparisonsBooleanLogicAndSqlNullSemantics() throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(directory.resolve("people").toFile(), "rw")) {
            People db = new People(file);
            populate(db);
            assertEquals(List.of(1, 2, 3, 4), collect(db.query("SELECT * FROM PEOPLE"))
                .stream().map(Person::id).toList());
            assertEquals(List.of(2, 4), collect(db.query(
                "select * from people where (age >= 30 AND name <> 'Alice') OR id = 4;"))
                .stream().map(Person::id).toList());
            assertEquals(List.of(1), collect(db.query(
                "SELECT * FROM people WHERE NOT (age >= 30)")).stream().map(Person::id).toList());
            assertEquals(List.of(3), collect(db.query(
                "SELECT * FROM people WHERE age IS NULL")).stream().map(Person::id).toList());
            assertEquals(List.of(1, 2, 4), collect(db.query(
                "SELECT * FROM people WHERE age IS NOT NULL")).stream().map(Person::id).toList());
            assertTrue(collect(db.query("SELECT * FROM people WHERE age = NULL")).isEmpty());
            assertEquals(List.of(3), collect(db.query(
                "SELECT * FROM people WHERE name = 'O''Brien'")).stream().map(Person::id).toList());
            assertEquals(List.of(2, 3, 4), collect(db.query(
                "SELECT * FROM people WHERE date >= '2020-01-02'")).stream().map(Person::id).toList());
            assertEquals(List.of(2, 4), collect(db.query(
                "SELECT * FROM people WHERE adult = TRUE")).stream().map(Person::id).toList());
            assertEquals(List.of(1), collect(db.query(
                "SELECT * FROM people WHERE id = 1 OR id = 2 AND id = 3"))
                .stream().map(Person::id).toList());
            assertEquals(List.of(1, 2), collect(db.query(
                "SELECT * FROM people WHERE id <= 2 AND id != 3"))
                .stream().map(Person::id).toList());
            assertEquals(List.of(4), collect(db.query(
                "SELECT * FROM people WHERE age > 30 OR age = NULL"))
                .stream().map(Person::id).toList());
        }
    }

    @Test
    void rejectsUnsupportedOrMalformedQueriesAndUnknownFields() throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(directory.resolve("invalid").toFile(), "rw")) {
            People db = new People(file);
            for (String sql : List.of(
                    "", "SELECT id FROM people", "SELECT * FROM other",
                    "SELECT * FROM people WHERE missing = 1",
                    "SELECT * FROM people WHERE age = 'not a number'",
                    "SELECT * FROM people WHERE name = 'unterminated",
                    "SELECT * FROM people WHERE age = 1 AND",
                    "SELECT * FROM people WHERE age ! 1",
                    "SELECT * FROM people ORDER BY id",
                    "SELECT * FROM people; DELETE FROM people")) {
                assertThrows(IllegalArgumentException.class, () -> db.query(sql), sql);
            }
        }
    }

    @Test
    void iterationIsLazyOrderedAndFailsFastAfterMutations() throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(directory.resolve("lazy").toFile(), "rw")) {
            People db = new People(file);
            populate(db);
            db.reads = 0;
            Iterator<Person> iterator = db.query("SELECT * FROM people WHERE id > 1");
            assertEquals(0, db.reads);
            assertTrue(iterator.hasNext());
            assertEquals(2, iterator.next().id());
            assertTrue(iterator.hasNext());
            assertTrue(db.insert(new Person(5, 50, "Eve")));
            assertThrows(ConcurrentModificationException.class, iterator::hasNext);
            assertThrows(ConcurrentModificationException.class, iterator::next);

            Iterator<Person> second = db.query("SELECT * FROM people");
            assertFalse(db.insert(new Person(5, 50, "Eve")));
            assertFalse(db.delete(new Person(99, null, null)));
            assertTrue(second.hasNext());
            assertTrue(db.delete(new Person(1, null, null)));
            assertThrows(ConcurrentModificationException.class, second::next);
        }
    }

    @Test
    void handlesEmptyResultsReopenedFilesAndReadErrors() throws IOException {
        Path path = directory.resolve("reopen");
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            People db = new People(file);
            Iterator<Person> empty = db.query("SELECT * FROM people");
            assertFalse(empty.hasNext());
            assertThrows(NoSuchElementException.class, empty::next);
            populate(db);
        }
        RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw");
        People db = new People(file);
        assertEquals(List.of(4), collect(db.query("SELECT * FROM people WHERE id > 3"))
            .stream().map(Person::id).toList());
        Iterator<Person> iterator = db.query("SELECT * FROM people");
        file.close();
        assertThrows(UncheckedIOException.class, iterator::hasNext);
    }
}
