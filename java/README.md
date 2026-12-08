# EtAlii.Lark for Java

A port of the [Lark](https://github.com/lark-parser/lark) parsing toolkit (version 1.3.1) to Java, beside the .NET, Rust and TypeScript packages of this repository. Grammars mean exactly what they mean in Lark: the trees, token types, positions and errors are the same, and the shared [conformance suite](../conformance/README.md) checks it.

It covers Lark's LALR(1) side:

- Lark's EBNF grammar language, with `%import`, `%ignore`, `%declare`, `%override` and `%extend`, templates, and the bundled `common`, `unicode`, `python` and `lark` grammars.
- The LALR(1) parser, with `strict` mode (shift/reduce conflicts and regular expression collisions refused), and several start rules.
- The basic and contextual lexers, lexer callbacks, and post-lexers such as the `Indenter`.
- Tree building: `?rule` and `_rule` inlining, `!rule` token keeping, aliases, `maybePlaceholders` and propagated positions.
- Error handling: `UnexpectedToken`, `UnexpectedCharacters` and `UnexpectedEOF` with their positions and expected terminals, `matchExamples`, the `onError` recovery callback and the interactive parser.

The Earley and CYK parsers, transformers and code generation are not ported. The conformance run takes every LALR case of the suite.

Terminals are written in Python's regular expression syntax, as in Lark, and are translated into `java.util.regex` patterns with the same meaning. Positions are counted in UTF-16 code units, as Java strings are. The library has no dependencies and needs Java 17 or later.

## Quick start

```java
import etalii.lark.*;

var options = new LarkOptions();
options.strict = true;
options.propagatePositions = true;
var parser = new Lark("""
    start: WORD "," WORD "!"
    %import common.WORD
    %ignore " "
    """, options);

Tree tree = parser.parse("Hello, World!");
// Tree('start', [Token('WORD', 'Hello'), Token('WORD', 'World')])
```

## Building

```sh
./gradlew build
```

builds the library and runs the conformance suite (`src/test/java/etalii/lark/ConformanceTest.java`). Cases the port doesn't pass yet would be listed in `../conformance/known-failures/java.txt`; there are none.

## Releasing

`.github/workflows/release-maven.yml` publishes `etalii-lark` to Maven Central on the same `v*.*.*` tags as the other packages, once the repository variable `PUBLISH_MAVEN` is `true`; its header lists the namespace, token and signing key it needs. `./gradlew publishToMavenLocal` builds the same publication without signing it.
