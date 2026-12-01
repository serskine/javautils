package javautils.dbase;

import java.util.Objects;
import java.util.function.Function;

/**
 * A SQL-visible record field, its comparable type, and its literal converter.
 * The converter receives the unquoted SQL literal text.
 */
public final class QueryField<T, V extends Comparable<? super V>> {
    private final Function<? super T, ? extends V> accessor;
    private final Function<String, ? extends V> literalConverter;

    public QueryField(Function<? super T, ? extends V> accessor,
                      Function<String, ? extends V> literalConverter) {
        this.accessor = Objects.requireNonNull(accessor, "accessor");
        this.literalConverter = Objects.requireNonNull(literalConverter, "literalConverter");
    }

    V value(T record) {
        return accessor.apply(record);
    }

    V literal(String text) {
        return Objects.requireNonNull(literalConverter.apply(text), "literal converter result");
    }
}
