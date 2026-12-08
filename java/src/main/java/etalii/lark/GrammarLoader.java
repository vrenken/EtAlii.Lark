package etalii.lark;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads the grammars of {@code %import} statements. Implement it to load grammars from places of your own (Lark's
 * import loader callables).
 */
public interface GrammarLoader {

    /** A loaded grammar: its full path (used for relative imports inside it) and its text. */
    record Loaded(String fullPath, String text) {
    }

    /**
     * Loads {@code grammarPath} (such as {@code common.lark} or {@code sub/grammar.lark}), or gives null.
     *
     * @param basePath null for library imports ({@code %import common.X}); for relative imports ({@code %import .x.Y}) the
     *     folder of the importing grammar
     */
    Loaded tryLoad(String basePath, String grammarPath);

    /** A loader of the grammars in a folder of the file system. */
    static GrammarLoader folder(Path directory) {
        return new GrammarLoader() {
            @Override
            public Loaded tryLoad(String basePath, String grammarPath) {
                Path full = directory.resolve(grammarPath);
                if (!Files.isRegularFile(full)) {
                    return null;
                }
                try {
                    return new Loaded(full.toString(), Files.readString(full, StandardCharsets.UTF_8));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }

            @Override
            public String toString() {
                return "FileSystemGrammarLoader(" + directory + ")";
            }
        };
    }

    /** The loader of the grammars that come with Lark ({@code common.lark}, {@code unicode.lark}, {@code python.lark}, {@code lark.lark}). */
    GrammarLoader STANDARD_LIBRARY = new GrammarLoader() {
        private static final String PREFIX = "resource://etalii.lark/";

        @Override
        public Loaded tryLoad(String basePath, String grammarPath) {
            String dir;
            if (basePath == null) {
                dir = "";
            } else if (basePath.startsWith(PREFIX)) {
                dir = basePath.substring(PREFIX.length());
            } else {
                return null;
            }
            String path = normalize(dir.isEmpty() ? grammarPath : dir + "/" + grammarPath);
            try (InputStream stream = GrammarLoader.class.getResourceAsStream("/etalii/lark/grammars/" + path)) {
                if (stream == null) {
                    return null;
                }
                return new Loaded(PREFIX + path, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private static String normalize(String path) {
            List<String> parts = new ArrayList<>();
            for (String p : path.replace('\\', '/').split("/")) {
                if (p.isEmpty() || p.equals(".")) {
                    continue;
                }
                if (p.equals("..") && !parts.isEmpty()) {
                    parts.remove(parts.size() - 1);
                } else {
                    parts.add(p);
                }
            }
            return String.join("/", parts);
        }

        @Override
        public String toString() {
            return "StandardLibraryGrammarLoader";
        }
    };

    /** The folder of a full path, as the importing grammar's base path for its relative imports. */
    static String directoryOf(String path) {
        int schemeEnd = path.indexOf("://");
        if (schemeEnd >= 0) {
            int slash = path.lastIndexOf('/');
            return slash > schemeEnd + 2 ? path.substring(0, slash) : path;
        }
        Path parent = Path.of(path).getParent();
        return parent == null ? "" : parent.toString();
    }
}
