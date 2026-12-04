package javautils.binary.compression;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

public class RunLengthEncoderTest {

    @TestFactory
    public Stream<DynamicTest> roundTripsByteArrays() {
        byte[] allByteValues = new byte[256];
        for (int i = 0; i < allByteValues.length; i++) {
            allByteValues[i] = (byte) i;
        }

        List<TestCase> cases = List.of(
            new TestCase("empty", new byte[0]),
            new TestCase("single byte", new byte[]{42}),
            new TestCase("two different bytes", new byte[]{1, 2}),
            new TestCase("repeated bytes", new byte[]{7, 7, 7, 7}),
            new TestCase("alternating bytes", new byte[]{1, 2, 1, 2, 1, 2}),
            new TestCase("mixed runs and signed values",
                new byte[]{0, 0, -1, -1, -1, Byte.MIN_VALUE, Byte.MAX_VALUE, Byte.MAX_VALUE}),
            new TestCase("all byte values", allByteValues),
            new TestCase("run of 127", repeatedBytes(127)),
            new TestCase("run of 128", repeatedBytes(128)),
            new TestCase("run of 255", repeatedBytes(255)),
            new TestCase("run of 256", repeatedBytes(256))
        );

        return cases.stream().map(testCase -> dynamicTest(testCase.name(), () -> {
            byte[] expected = testCase.bytes().clone();
            RunLengthEncoder encoder = new RunLengthEncoder();
            byte[] compressed = encoder.compress(testCase.bytes());
            byte[] actual = encoder.uncompress(compressed);
            assertArrayEquals(expected, actual);
        }));
    }

    private static byte[] repeatedBytes(int length) {
        byte[] bytes = new byte[length];
        Arrays.fill(bytes, (byte) 0xA5);
        return bytes;
    }

    private record TestCase(String name, byte[] bytes) {
    }
}
