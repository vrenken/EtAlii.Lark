# ADP grammars

Copies of the grammars ADP's format bindings and its tool language are written in, from [etalii-adp/etalii.adp](https://github.com/etalii-adp/etalii.adp) at commit `1d53dd1e` (Apache-2.0):

| File | From |
|------|------|
| `structurizr.lark` | `specifications/fbl/structurizr.lark` |
| `wardley-map.lark` | `specifications/fbl/wardley-map.lark` |
| `w3c-turtle.lark` | `specifications/fbl/w3c-turtle.lark` |
| `atd.flat.lark` | `specifications/atd/grammar/atd.flat.lark` |

`sources/adp.json` parses the fixture bodies of etalii.adp's FBL corpus and ATD examples with them, in strict LALR mode with the contextual lexer, as ADP's hosts build them. Copy them again, unchanged, when etalii.adp changes them.
