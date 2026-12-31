/*
 * Copyright 2026 National Bank of Belgium
 *
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved
 * by the European Commission - subsequent versions of the EUPL (the "Licence");
 * You may not use this work except in compliance with the Licence.
 * You may obtain a copy of the Licence at:
 *
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the Licence is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the Licence for the specific language governing permissions and
 * limitations under the Licence.
 */
package jdplus.main.web.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import jdplus.toolkit.base.api.data.DoubleSeq;
import org.jspecify.annotations.Nullable;

/**
 * Minimal JSON support, limited to the needs of the exchanges with the web client.
 * Non-finite numbers are written as null.
 */
@lombok.experimental.UtilityClass
class Json {

    static String write(@Nullable Object value) {
        StringBuilder result = new StringBuilder();
        write(value, result);
        return result.toString();
    }

    private static void write(@Nullable Object value, StringBuilder out) {
        switch (value) {
            case null -> out.append("null");
            case Double d -> writeNumber(d, out);
            case Number n -> out.append(n);
            case Boolean b -> out.append(b);
            case Map<?, ?> map -> {
                out.append('{');
                String sep = "";
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    out.append(sep);
                    writeString(entry.getKey().toString(), out);
                    out.append(':');
                    write(entry.getValue(), out);
                    sep = ",";
                }
                out.append('}');
            }
            case Iterable<?> items -> {
                out.append('[');
                String sep = "";
                for (Object item : items) {
                    out.append(sep);
                    write(item, out);
                    sep = ",";
                }
                out.append(']');
            }
            case Object[] array -> write(java.util.Arrays.asList(array), out);
            case double[] array -> write(DoubleSeq.of(array), out);
            case int[] array -> write(java.util.Arrays.stream(array).boxed().toList(), out);
            case DoubleSeq seq -> {
                out.append('[');
                for (int i = 0; i < seq.length(); i++) {
                    if (i > 0) {
                        out.append(',');
                    }
                    writeNumber(seq.get(i), out);
                }
                out.append(']');
            }
            default -> writeString(value.toString(), out);
        }
    }

    private static void writeNumber(double value, StringBuilder out) {
        if (!Double.isFinite(value)) {
            out.append("null");
        } else if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            out.append((long) value);
        } else {
            out.append(value);
        }
    }

    private static void writeString(String value, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append("\\u00")
                                .append(Character.forDigit(c >> 4, 16))
                                .append(Character.forDigit(c & 15, 16));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> parseObject(String text) {
        return (Map<String, Object>) parse(text);
    }

    static @Nullable Object parse(String text) {
        Reader reader = new Reader(text);
        Object result = reader.readValue();
        reader.skipSpaces();
        if (reader.pos != text.length()) {
            throw reader.error("Unexpected trailing content");
        }
        return result;
    }

    @lombok.RequiredArgsConstructor
    private static final class Reader {

        private final String text;
        private int pos = 0;

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at position " + pos);
        }

        private void skipSpaces() {
            while (pos < text.length() && text.charAt(pos) <= ' ') {
                pos++;
            }
        }

        private char peek() {
            skipSpaces();
            if (pos >= text.length()) {
                throw error("Unexpected end of content");
            }
            return text.charAt(pos);
        }

        private void expect(char c) {
            if (peek() != c) {
                throw error("Expected '" + c + "'");
            }
            pos++;
        }

        private boolean accept(char c) {
            if (peek() == c) {
                pos++;
                return true;
            }
            return false;
        }

        private @Nullable Object readValue() {
            return switch (peek()) {
                case '{' -> readObject();
                case '[' -> readArray();
                case '"' -> readString();
                case 't' -> readLiteral("true", Boolean.TRUE);
                case 'f' -> readLiteral("false", Boolean.FALSE);
                case 'n' -> readLiteral("null", null);
                default -> readNumber();
            };
        }

        private Map<String, Object> readObject() {
            Map<String, Object> result = new LinkedHashMap<>();
            expect('{');
            if (accept('}')) {
                return result;
            }
            do {
                skipSpaces();
                String key = readString();
                expect(':');
                result.put(key, readValue());
            } while (accept(','));
            expect('}');
            return result;
        }

        private List<Object> readArray() {
            List<Object> result = new ArrayList<>();
            expect('[');
            if (accept(']')) {
                return result;
            }
            do {
                result.add(readValue());
            } while (accept(','));
            expect(']');
            return result;
        }

        private @Nullable Object readLiteral(String literal, @Nullable Object value) {
            if (!text.startsWith(literal, pos)) {
                throw error("Invalid literal");
            }
            pos += literal.length();
            return value;
        }

        private Double readNumber() {
            int start = pos;
            while (pos < text.length() && "+-0123456789.eE".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
            if (start == pos) {
                throw error("Invalid value");
            }
            return Double.valueOf(text.substring(start, pos));
        }

        private String readString() {
            expect('"');
            StringBuilder result = new StringBuilder();
            while (true) {
                if (pos >= text.length()) {
                    throw error("Unterminated string");
                }
                char c = text.charAt(pos++);
                if (c == '"') {
                    return result.toString();
                }
                if (c != '\\') {
                    result.append(c);
                    continue;
                }
                char escaped = text.charAt(pos++);
                switch (escaped) {
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'u' -> {
                        result.append((char) Integer.parseInt(text.substring(pos, pos + 4), 16));
                        pos += 4;
                    }
                    default -> result.append(escaped);
                }
            }
        }
    }
}
