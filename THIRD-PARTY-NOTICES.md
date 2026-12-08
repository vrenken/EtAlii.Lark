# Third-party notices

The EtAlii.Lark packages are ports of [Lark](https://github.com/lark-parser/lark) to .NET, Rust, TypeScript and Java. They contain code translated from Lark,
the grammars `common.lark`, `lark.lark`, `python.lark` and `unicode.lark`, and tests and test grammars ported from
Lark's test suite. Lark is distributed under the MIT license:

```
Copyright © 2017 Erez Shinan

Permission is hereby granted, free of charge, to any person obtaining a copy of
this software and associated documentation files (the "Software"), to deal in
the Software without restriction, including without limitation the rights to
use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
the Software, and to permit persons to whom the Software is furnished to do so,
subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.  IN NO EVENT SHALL THE AUTHORS OR
COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER
IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
```

## ADP grammars

The conformance suite's test grammars in `conformance/grammars/adp/` are copies of grammars of
[etalii-adp/etalii.adp](https://github.com/etalii-adp/etalii.adp), and the inputs of `conformance/sources/adp.json` are
fixture bodies and examples of the same repository. They are distributed under the Apache License 2.0, Copyright ©
Peter Vrenken 2026, and are used here as test data only; no package contains them.
