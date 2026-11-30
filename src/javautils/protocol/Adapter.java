package javautils.protocol;

import javautils.parser.Serializer;

import java.util.function.Function;

public interface Adapter<A, B> {
    Function<A, B> getSerializer();
    Function<B, A> getDeserializer();
}
