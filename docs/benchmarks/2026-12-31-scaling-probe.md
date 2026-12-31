# Scaling probe of XPath 3.1 and XSLT 3.0 (2026-12-31)

The scaling probe of the benchmark module (`MainScaling`, README of `phoxtrot-xslt-benchmark`, "Scaling probe") runs 371 cases at doubling sizes and reports the growth exponent `e` of `t ~ n^e`.
It looks for growth that is faster than the work itself needs, not for absolute speed.
268 cases cover XPath 3.1 and F&O 3.1 (`ScalingCatalogue`), 103 cases XSLT 3.0 (`XsltScalingCatalogue`); every case names its section, an expected exponent and an expected result computed in Java.
Raw data of the final run: `2026-12-31-scaling-probe.csv` (all sizes and times).

## Setup

* Apple M5 (10 cores), 24 GB, macOS; Temurin 21.0.13.1.
* Each case in a JVM of its own with `-Xms10g -Xmx10g -Xmn7g -XX:+UseParallelGC`; per size the fastest of at least three evaluations; the exponent over two doublings (n/4 to n).
* Inputs: a flat document of `n` items (at most 32,000: above that, cache effects made linear cases look super-linear), a document nested `n` levels deep, `n` numbers, a string of `n` characters, and expressions or stylesheets of size `n`.
* First runs on the state before the fixes (XPath at `73dbbb25`, XSLT at `e5c366a0`), the final run of all cases at `836ffe4c` with the `predicate-node-order` fix measured once more afterwards; the machine was quiet.

## Result

| Verdict | First runs | Final run |
|---|---:|---:|
| OK or FAST (linear, or too fast to measure) | 297 | 335 |
| SUPERLINEAR or CHECK | 42 | 7 |
| LIMIT (a nesting or step limit at a larger size) | 26 | 29 |
| WRONG (the expected result of the case was wrong) | 6 | 0 |

Three more cases reach a limit in the final run: the faster nested calls and arrow chains now reach the nesting limit of the parser, and the quadratic calibration case the XSLT step budget.
The 6 WRONG cases were wrong expectations in the catalogues (for example `xml-to-json` writes `1.0E6`, and the html output method indents by default), the engine was right.
Some first-run verdicts of XPath path cases (`path/union`, `path/attribute`, `path/following-sibling`, `path/instance-of`) were cache effects at 64,000 to 256,000 items and disappeared with the smaller maximum, not by a change of the engine.

## Fixed (now linear)

| Case | Section | First run | Final run | Change |
|---|---|---|---|---|
| `hof/fold-left-append`, `-prepend`, `fold-right-append` | F&O 16.2.3/4 | 3.0 to 3.3 | 1.0 to 1.1 | an accumulating inline function (`($a, E)`) concatenates once |
| `map/merge-combine` | F&O 17.1.1 | 2.24 | 1.00 | one builder per combined key |
| `compare/general-string-sequences` | XP 3.7.2 | 2.12 | 1.11 | two long sequences compared through an index |
| `path/first-preceding-per-node`, `last-`/`next-`/`previous-sibling-per-node`, `following-named-per-node` | XP 3.3.2 | 1.95 to 2.50 | 0.93 to 1.01 | a step with a literal position walks the axis only to that node |
| `deep/nearest-ancestor-per-node`, `deep/preceding-per-node`, `deep/following-per-node`, `deep/descendant-of-descendant` | XP 3.3.2 | 1.92 to 2.26 | fast | O(1) `getRoot` of numbered trees, one walk for all context nodes |
| `path/predicate-node-order` (`//item[. << (//item)[last()]]`) | XP 3.7.3 | 2.14 | 1.11 | a filter with `last()` over an absolute path is kept per document |
| `parser/nested-calls`, `parser/arrow-chain`, let/for nesting | XP 3.1.5, 3.17 | 2.09 to 2.25 | 0.7 | the compiler counts bound names, large calls are not analysed for the memo |
| `xslt-rules/last-pattern`, `xslt-rules/position-pattern` | XSLT 5.5 | 2.35 to 2.47 | 0.96 to 1.03 | the candidates of a positional child step are kept per parent and run |
| `xslt-rules/key-pattern` | XSLT 5.5 | 2.37 | 0.97 | the nodes of `key()` in a pattern are kept per key sequence |
| `xslt-rules/many-rules` (n rules `item[@n = 'i']`) | XSLT 6.4 | 2.09 | 1.00 | the value index keeps the accepting rules per value only; no array copy per rule |
| `xslt-create/copy-of-deep`, `xslt-output/xml-deep` | XSLT 11.9.2, 25 | 2.01 to 2.03 | 0.83 to 0.94 | the namespace fixup looks up the ancestors' bindings once per prefix |
| `xslt-rules/shallow-copy-deep`, `copy-template-deep` | XSLT 6.7.3, 11.9.1 | 2.04 to 2.18 | 1.0 (up to the nesting limit) | the declaring ancestor of a copied element is found without walking up |

Every fix has a differential test against a form that defeats it, and each test was checked by breaking the fix on purpose.

## Not fixed

| Case | Section | Exponent | Reason |
|---|---|---:|---|
| `array/put-fold`, `array/insert-front-fold` | F&O 17.3 | 2.2 | a changed array is a copy; `PERFORMANCE-GUIDELINES` recommends building arrays with `array:append` or from a sequence |
| `regex/nested-quantifier` | F&O 5.6.1 | 2.1 | backtracking of `java.util.regex` for nested quantifiers |
| `xslt-iterate/accumulate` (`($acc, .)` as parameter) | XSLT 7.2 | 2.4 | a sequence keeps no spare room (24 bytes per instance); the guidelines recommend writing the items from the body |
| `xslt-variable/local-chain`, `xslt-template/many-params` | XSLT 9.4, 10.1 | 2.4 to 2.5 | compile time: every expression declares the locals in scope; 8,000 in one template take 2 s |
| `xslt-create/attributes` (n names on one element) | XSLT 11.3 | 2.1 | each new attribute name is checked against the existing ones; 32,000 take 1.1 s |

The LIMIT cases stop at the deliberate guards, not by time: XPath expressions nested more than 5,000 levels (chains of 4,096 `or`/`and` operands), function calls nested too deep for the stack, templates and functions nested more than 10,000 levels, stylesheets nested more than 1,000 levels, and the XSLT step budget (the quadratic calibration case at 8,000).
