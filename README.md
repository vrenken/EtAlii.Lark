# EtAlii.Lark

Ports of the [Lark](https://github.com/lark-parser/lark) parsing toolkit (version 1.3.1) to .NET, Rust,
TypeScript and Java. Each package (the Java one only on the LALR(1) side) covers Lark's grammar language, its Earley, LALR(1) and CYK parsers, its lexers, tree
building, and transformers and visitors, with an API that is idiomatic for its language and a code generator that
turns a grammar into a type-safe parser.

| Language | Package | Folder |
|----------|---------|--------|
| C# / .NET | [`EtAlii.Lark`](https://www.nuget.org/packages/EtAlii.Lark) on NuGet | [`dotnet/`](dotnet/README.md) |
| Rust | [`etalii-lark`](https://crates.io/crates/etalii-lark) and [`etalii-lark-derive`](https://crates.io/crates/etalii-lark-derive) on crates.io | [`rust/`](rust/etalii-lark/README.md) |
| TypeScript | [`@etalii/lark`](https://www.npmjs.com/package/@etalii/lark) on npm | [`typescript/`](typescript/README.md) |
| Java | `etalii-lark`, LALR(1) only (not yet published) | [`java/`](java/README.md) |

## One interpretation of a grammar

A grammar must mean the same thing in every package: the same trees, the same token types and positions, the same
errors. The [conformance suite](conformance/README.md) makes sure of that. It holds grammars, inputs and the results
Python Lark gives for them, as language-neutral data: the cases of Lark's own test suite, extracted automatically, and
cases for Lark's example grammars and its Python and Lark grammars. Every package runs all of them in CI (the Java one its LALR cases), and CI checks
that the expected results are exactly what Lark 1.3.1 produces.

The code generators share that interpretation too. The typed nodes and visitor parameters they generate come from the
*shapes* of the trees, which the suite defines on Lark's compiled grammar and checks against the trees Lark builds.

## License

MIT; see [LICENSE](LICENSE). The packages contain code, grammars and tests ported from Lark (MIT, © Erez Shinan); see
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
