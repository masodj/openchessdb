package cz.technecium.openchessdb.source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads JSON text into maps, lists, strings, numbers (as Double), booleans and nulls. Just what the
 * answers of the servers need; the application has no JSON library. It is a little more tolerant
 * than JSON with the spelling of numbers ("+1", ".5").
 */
final class Json {
    /** Deeper than any answer of the servers; what is nested deeper is not taken for JSON. */
    private static final int DEPTH = 64;
    private final String text;
    private int at;
    private int depth;

    private Json(String text) {
        this.text = text;
    }

    /** @throws IllegalArgumentException if the text is not JSON */
    static Object parse(String text) {
        Json json = new Json(text);
        Object value = json.value();
        json.space();
        if (json.at != text.length()) {
            throw json.wrong();
        }
        return value;
    }

    /** The member of the object, or null if the value is no object or has no such member. */
    static Object get(Object object, String name) {
        return object instanceof Map<?, ?> map ? map.get(name) : null;
    }

    static String text(Object object, String name) {
        return get(object, name) instanceof String s ? s : "";
    }

    static long number(Object object, String name) {
        return get(object, name) instanceof Double d ? Math.round(d) : 0;
    }

    static List<?> list(Object object, String name) {
        return get(object, name) instanceof List<?> list ? list : List.of();
    }

    private IllegalArgumentException wrong() {
        return new IllegalArgumentException("Not JSON at character " + at);
    }

    private void space() {
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
    }

    private char next() {
        if (at >= text.length()) {
            throw wrong();
        }
        return text.charAt(at++);
    }

    private Object value() {
        if (++depth > DEPTH) {
            throw wrong();
        }
        try {
            return valueInside();
        } finally {
            depth--;
        }
    }

    private Object valueInside() {
        space();
        char c = next();
        switch (c) {
            case '{' -> {
                Map<String, Object> map = new LinkedHashMap<>();
                space();
                if (at < text.length() && text.charAt(at) == '}') {
                    at++;
                    return map;
                }
                do {
                    space();
                    if (next() != '"') {
                        throw wrong();
                    }
                    String name = string();
                    space();
                    if (next() != ':') {
                        throw wrong();
                    }
                    map.put(name, value());
                    space();
                    c = next();
                } while (c == ',');
                if (c != '}') {
                    throw wrong();
                }
                return map;
            }
            case '[' -> {
                List<Object> list = new ArrayList<>();
                space();
                if (at < text.length() && text.charAt(at) == ']') {
                    at++;
                    return list;
                }
                do {
                    list.add(value());
                    space();
                    c = next();
                } while (c == ',');
                if (c != ']') {
                    throw wrong();
                }
                return list;
            }
            case '"' -> {
                return string();
            }
            default -> {
                at--;
                for (String word : new String[] {"true", "false", "null"}) {
                    if (text.startsWith(word, at)) {
                        at += word.length();
                        return word.equals("null") ? null : Boolean.valueOf(word);
                    }
                }
                int start = at;
                while (at < text.length() && "+-0123456789.eE".indexOf(text.charAt(at)) >= 0) {
                    at++;
                }
                try {
                    return Double.valueOf(text.substring(start, at));
                } catch (NumberFormatException e) {
                    throw wrong();
                }
            }
        }
    }

    /** The rest of a string whose opening quote was read. */
    private String string() {
        StringBuilder sb = new StringBuilder();
        while (true) {
            char c = next();
            if (c == '"') {
                return sb.toString();
            }
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            c = next();
            switch (c) {
                case 'n' -> sb.append('\n');
                case 't' -> sb.append('\t');
                case 'r' -> sb.append('\r');
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case 'u' -> {
                    if (at + 4 > text.length()) {
                        throw wrong();
                    }
                    try {
                        sb.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                    } catch (NumberFormatException e) {
                        throw wrong();
                    }
                    at += 4;
                }
                case '"', '\\', '/' -> sb.append(c);
                default -> throw wrong();
            }
        }
    }
}
