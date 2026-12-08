package etalii.lark;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * Runs the conformance suite the other ports share (conformance/cases): the same grammars give the same trees, tokens
 * and errors as Python Lark. The Java port has only the LALR(1) parser, so the cases for Earley and CYK are not run.
 */
class ConformanceTest {

    static Path conformanceFolder() {
        String configured = System.getProperty("etalii.lark.conformance");
        if (configured != null) {
            return Path.of(configured);
        }
        Path here = Path.of("").toAbsolutePath();
        for (Path p = here; p != null; p = p.getParent()) {
            if (Files.isDirectory(p.resolve("conformance/cases"))) {
                return p.resolve("conformance");
            }
        }
        throw new IllegalStateException("conformance/cases not found above " + here);
    }

    static Set<String> knownFailures() throws IOException {
        Path file = conformanceFolder().resolve("known-failures/java.txt");
        Set<String> result = new HashSet<>();
        if (!Files.exists(file)) {
            return result;
        }
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String text = line.split("#", 2)[0].trim();
            if (!text.isEmpty()) {
                result.add(text.split(" ", 2)[0]);
            }
        }
        return result;
    }

    static List<JsonObject> cases() throws IOException {
        List<JsonObject> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(conformanceFolder().resolve("cases"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                for (JsonElement c : root.getAsJsonArray("cases")) {
                    result.add(c.getAsJsonObject());
                }
            }
        }
        return result;
    }

    /** Whether the case is for the LALR(1) parser, the only one ported. */
    static boolean isLalr(JsonObject c) {
        JsonObject options = c.getAsJsonObject("options");
        return options.has("parser") && options.get("parser").getAsString().equals("lalr");
    }

    @TestFactory
    Stream<DynamicTest> conformance() throws IOException {
        Set<String> known = knownFailures();
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonObject c : cases()) {
            if (!isLalr(c)) {
                continue;
            }
            String id = c.get("id").getAsString();
            tests.add(DynamicTest.dynamicTest(id, () -> {
                List<String> failures = run(c);
                if (known.contains(id)) {
                    assertTrue(!failures.isEmpty(), "Case " + id + " passes now; remove it from conformance/known-failures/java.txt.");
                } else {
                    assertTrue(failures.isEmpty(), String.join("\n\n", failures));
                }
            }));
        }
        return tests.stream();
    }

    static List<String> run(JsonObject c) {
        List<String> failures = new ArrayList<>();
        String grammar = c.get("grammar").getAsString();
        boolean expectsError = c.has("grammar_error") && !c.get("grammar_error").isJsonNull();
        Lark parser;
        try {
            parser = new Lark(grammar, options(c.getAsJsonObject("options")));
        } catch (RuntimeException | StackOverflowError e) {
            if (expectsError) {
                String expected = c.get("grammar_error").getAsString();
                if (!expected.equals(errorName(e))) {
                    failures.add("Expected grammar error " + expected + ", got " + e.getClass().getSimpleName() + ": " + e.getMessage());
                }
            } else {
                failures.add("The grammar failed to load: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
            return failures;
        }
        if (expectsError) {
            failures.add("Expected grammar error " + c.get("grammar_error").getAsString() + ", but the grammar loaded.");
            return failures;
        }
        for (JsonElement node : c.getAsJsonArray("tests")) {
            JsonObject test = node.getAsJsonObject();
            JsonObject expect = test.getAsJsonObject("expect");
            boolean isLex = test.has("lex");
            String text = (isLex ? test.get("lex") : test.get("input")).getAsString();
            Positions positions = new Positions(text);
            JsonObject actual;
            try {
                if (isLex) {
                    boolean dontIgnore = test.has("dont_ignore") && test.get("dont_ignore").getAsBoolean();
                    JsonArray tokens = new JsonArray();
                    Iterator<Token> it = parser.lex(TextSlice.of(text), dontIgnore);
                    while (it.hasNext()) {
                        tokens.add(tokenJson(it.next(), positions));
                    }
                    actual = new JsonObject();
                    actual.add("tokens", tokens);
                } else {
                    String start = test.has("start") && !test.get("start").isJsonNull() ? test.get("start").getAsString() : null;
                    Object tree = parser.parseObject(TextSlice.of(text), start, null);
                    actual = new JsonObject();
                    actual.add("tree", treeJson(tree, positions));
                }
            } catch (RuntimeException | StackOverflowError e) {
                actual = errorJson(e, positions);
            }
            if (!expect.equals(actual)) {
                failures.add("Input " + show(text) + ":\n  expected " + expect + "\n  actual   " + actual);
            }
        }
        return failures;
    }

    static LarkOptions options(JsonObject options) {
        LarkOptions result = new LarkOptions();
        result.propagatePositions = true;
        for (Map.Entry<String, JsonElement> e : options.entrySet()) {
            JsonElement value = e.getValue();
            switch (e.getKey()) {
                case "parser" -> {
                }
                case "lexer" -> result.lexer = value.getAsString().equals("basic") ? LarkOptions.LexerKind.BASIC : LarkOptions.LexerKind.CONTEXTUAL;
                case "start" -> {
                    List<String> start = new ArrayList<>();
                    if (value.isJsonArray()) {
                        value.getAsJsonArray().forEach(s -> start.add(s.getAsString()));
                    } else {
                        start.add(value.getAsString());
                    }
                    result.start = start;
                }
                case "ambiguity" -> {
                }
                case "priority" -> result.priority = value.isJsonNull() ? LarkOptions.PriorityMode.NONE
                        : value.getAsString().equals("invert") ? LarkOptions.PriorityMode.INVERT : LarkOptions.PriorityMode.NORMAL;
                case "maybe_placeholders" -> result.maybePlaceholders = value.getAsBoolean();
                case "keep_all_tokens" -> result.keepAllTokens = value.getAsBoolean();
                case "strict" -> result.strict = value.getAsBoolean();
                case "regex_flags" -> result.regexFlags = PyRegex.flags(value.getAsString());
                case "postlex" -> {
                    if (!value.getAsString().equals("python_indenter")) {
                        throw new UnsupportedOperationException("Unknown post-lexer " + value);
                    }
                    result.postLex = new Indenter.Python();
                }
                default -> throw new UnsupportedOperationException("Unknown conformance option " + e.getKey());
            }
        }
        return result;
    }

    static String errorName(Throwable e) {
        if (e instanceof LarkException l) {
            return switch (l.larkName()) {
                case "UnexpectedCharacters", "UnexpectedToken", "UnexpectedEOF", "GrammarError", "ConfigurationError", "ParseError", "LexError" -> l.larkName();
                default -> null;
            };
        }
        return null;
    }

    static JsonObject errorJson(Throwable e, Positions positions) {
        JsonObject result = new JsonObject();
        String name = errorName(e);
        result.addProperty("error", name != null ? name : "Exception:" + e.getClass().getSimpleName() + ": " + e.getMessage());
        if (e instanceof UnexpectedInput u) {
            result.addProperty("line", u.line);
            result.addProperty("column", u.line > 0 && u.posInStream != null ? positions.column(u.posInStream, u.column) : u.column);
        }
        if (e instanceof UnexpectedToken ut) {
            JsonObject token = new JsonObject();
            token.addProperty("type", ut.token.type);
            token.addProperty("value", ut.token.value);
            result.add("token", token);
            result.add("expected", sorted(ut.expected));
        } else if (e instanceof UnexpectedEOF ue) {
            result.add("expected", sorted(ue.expected));
        } else if (e instanceof UnexpectedCharacters uc) {
            result.addProperty("char", uc.character);
            if (uc.allowed != null) {
                result.add("expected", sorted(uc.allowed));
            }
        }
        return result;
    }

    static JsonArray sorted(Iterable<String> values) {
        TreeSet<String> set = new TreeSet<>(Utils::compareStrings);
        values.forEach(set::add);
        JsonArray array = new JsonArray();
        set.forEach(array::add);
        return array;
    }

    static JsonElement treeJson(Object node, Positions positions) {
        if (node instanceof Tree tree) {
            JsonObject result = new JsonObject();
            result.addProperty("data", tree.data);
            JsonArray children = new JsonArray();
            for (Object child : tree.children) {
                children.add(treeJson(child, positions));
            }
            result.add("children", children);
            Meta meta = tree.meta();
            if (!meta.empty) {
                result.add("meta", position(meta.startPos, meta.endPos, meta.line, meta.column, meta.endLine, meta.endColumn, positions));
            }
            return result;
        }
        if (node instanceof Token token) {
            return tokenJson(token, positions);
        }
        if (node == null) {
            return JsonNull.INSTANCE;
        }
        return new JsonPrimitive("<" + node.getClass().getSimpleName() + ">");
    }

    static JsonObject tokenJson(Token token, Positions positions) {
        JsonObject result = new JsonObject();
        result.addProperty("type", token.type);
        result.addProperty("value", token.value);
        result.add("pos", position(token.startPos, token.endPos, token.line, token.column, token.endLine, token.endColumn, positions));
        return result;
    }

    static JsonArray position(Integer start, Integer end, Integer line, Integer column, Integer endLine, Integer endColumn, Positions positions) {
        JsonArray array = new JsonArray();
        array.add(number(positions.offset(start)));
        array.add(number(positions.offset(end)));
        array.add(number(line));
        array.add(number(start != null && column != null ? Integer.valueOf(positions.column(start, column)) : column));
        array.add(number(endLine));
        array.add(number(end != null && endColumn != null ? Integer.valueOf(positions.column(end, endColumn)) : endColumn));
        return array;
    }

    static JsonElement number(Integer value) {
        return value == null ? JsonNull.INSTANCE : new JsonPrimitive(value);
    }

    /** Converts UTF-16 offsets and columns into code points, as Python counts them. */
    static final class Positions {
        private final int[] codePoints;

        Positions(String text) {
            codePoints = new int[text.length() + 1];
            int count = 0;
            for (int i = 0; i < text.length(); i++) {
                codePoints[i] = count;
                if (!(Character.isHighSurrogate(text.charAt(i)) && i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1)))) {
                    count++;
                }
            }
            codePoints[text.length()] = count;
        }

        Integer offset(Integer offset) {
            return offset != null && offset >= 0 && offset < codePoints.length ? Integer.valueOf(codePoints[offset]) : offset;
        }

        int column(int offset, int column) {
            int lineStart = offset - (column - 1);
            if (offset < 0 || offset >= codePoints.length || lineStart < 0) {
                return column;
            }
            return codePoints[offset] - codePoints[lineStart] + 1;
        }
    }


    static String show(String text) {
        String shown = text.length() > 200 ? text.substring(0, 200) + "..." : text;
        return new JsonPrimitive(shown).toString();
    }
}
