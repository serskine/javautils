package javautils.protocol;

import javautils.parser.ObjectParser;
import javautils.parser.Parser;
import org.junit.jupiter.api.Test;

import java.net.SocketException;

public class ProtocolTest {

    public static final Parser<String> STRING_PARSER = new Parser<String>() {

        @Override
        public String parse(String input) {
            return input;
        }

        @Override
        public String describe(String element) {
            return element;
        }
    };

    public static

    @Test
    public void sendFromAtoB() throws SocketException {

    }
}
