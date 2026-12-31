# phoxtrot-xslt-benchmark

JMH benchmarks and profiling workloads of the phoxtrot engines: parsing, XPath, XSLT, XSD validation, streaming and
compilation. The module is standalone like `phoxtrot-xdm-memory-benchmark`: its own POM, not part of the reactor build, never
installed or deployed. It uses the engine jars `0.1.0-SNAPSHOT` from the local Maven repository, or the jars of a given
commit (see [Comparing two commits](#comparing-two-commits)).

All input is generated in code from a fixed seed (`BenchData`): an indented invoice-like document with a given number of
lines and ten elements per line (`line`, `item`, `sku`, `qty`, `price`, `tax`, `note`, `period`, `start`, `end`), so
1,000 lines are about 10,000 elements and 300 KB. Nothing large is committed; the stylesheets and
schemas are small resources in `src/main/resources/com/helger/phoxtrot/xpath/bench/`.

Every workload is run once in the preparation and its result is compared with a result computed in Java from the
generated lines (counts, sums, the expected output text or its length), so that a later change cannot silently make
it do less. `MainProfile verify` runs these checks for every case.

## Workloads

| Group (JMH class) | Case | Sizes (lines) | What is measured |
|---|---|---|---|
| `parse` (`ParseBenchmark`) | `parse` | 1,000, 10,000 | `XdmParser` from UTF-8 bytes in memory: SAX, tree builder, numbering while building |
| | `unlocated` | | the same without node locations (`setRecordLocations (false)`, by reflection: an engine without the option parses like `parse`) |
| `xpath` (`XPathBenchmark`) | `child` | 1,000, 10,000 | `count(/invoice/lines/line/item)` |
| | `descendant` | | `count(//price) + count(//line//start)` |
| | `positional` | | 200 numeric predicates `/invoice/lines/line[k]`, `position() mod 10`, `last()` |
| | `predicate` | | two chained value predicates, one with a cast |
| | `exists` | | `exists`/`empty`/`not`/`boolean` on early hits, missing names (name index) and a full scan |
| | `strings` | | `concat`, `upper-case`, `substring`, `normalize-space` per line |
| | `regex` | | `matches` and `replace` per line |
| | `tokenize` | | `tokenize` on a plain-character pattern per line, `string-join` |
| | `format-date` | | `format-date` with plain digit pictures (`[D01]`, `[Y0001]`) per line |
| | `arithmetic` | | decimal, integer and double arithmetic and comparisons per line |
| | `flwor` | | `for`, `let`, `some`/`every`, `distinct-values`, `sort`, date subtraction |
| | `maps` | | `map:merge` with combine, `array:join`, `fold-left` and `array:fold-left` with inline functions |
| | `rules` | | Schematron-like: select the lines, then 10 assertions per line as effective boolean value |
| | `rules-absolute` | | `rules` plus two assertions per line with an absolute path over all lines (stops at the first match) |
| `xslt` (`XsltBenchmark`) | `identity` | 1,000, 10,000 | `on-no-match="shallow-copy"`, serialised as XML (the output equals the input) |
| | `dispatch` | | `apply-templates` over four modes, value and structure predicates, priorities |
| | `keys` | | three `xsl:key`s, `key()` per category, per line and through a parent step |
| | `muenchian` | | XSLT 1.0 Muenchian grouping: the first line per key, by comparing two `generate-id` calls
| | `grouping` | | `xsl:for-each-group` with `group-by` (sorted), `group-adjacent` and a computed key |
| | `sort` | | `xsl:sort` of all lines by a decimal key descending, then a string key |
| | `iterate` | | `xsl:iterate` with an `array(xs:decimal)` parameter that grows by one member per line |
| | `recursion` | | divide-and-conquer `xsl:function` over all prices, recursive named template per line |
| | `serialize-xml` | | result tree with AVTs and `concat`, `method="xml"` |
| | `serialize-html` | | HTML 5 table, `method="html"` |
| | `serialize-json` | | array of maps, `method="json"` |
| `xslt` (`XsltNumberBenchmark`) | `number` | 500, 1,000, 2,000 | `xsl:number` with `level="single"`, `"multiple"` and `"any"` per line; smaller sizes because the time grows with the square of the lines |
| `xsd` (`XsdBenchmark`) | `1.0`, `1.1` | 1,000, 10,000 | `XsdSchema.validateText` (parse plus assessment) against the invoice schema; 1.1 adds an assertion per line, an assertion facet per price and a type alternative per tax element. The preparation also checks the error count for a document with faults |
| `streaming` (`StreamingBenchmark`) | `streamed`, `buffered` | 10,000, 100,000 | `xsl:source-document` with `xsl:iterate` over all lines from bytes in memory; streamed with the streaming claim and enforced streamability (checked: one streamed run), buffered without |
| `compile` (`CompileBenchmark`) | `xslt`, `xpath` | - | compiling the 13 stylesheets of the XSLT and streaming workloads; compiling the 23 expressions of the XPath workloads and the rule set |
| `small` (`SmallTransformBenchmark`) | `new-thread`, `pool`, `calling` | 3 (about 1 KB) | one `identity` transformation per call, from one thread (`single`) and from 8 threads at once (`parallel`, µs per call); the case is the threading mode of the request (`EXsltThreading`, set by reflection: an engine without the option always uses a new thread) |
| `rounding` (`RoundingBenchmark`) | `functions-3.0`, `templates-1.0`, `templates-1.0-as-3.0`, `templates-1.0-jdk` | 1,000 | every price rounded in the seven `RoundingMode` modes other than `UNNECESSARY` at the scales 1, 0 and -1 (21 roundings per line) with the rounding stylesheets of `phoxtrot-xslt/src/test/resources/rounding` (the POM puts them into the resources): the XSLT 3.0 functions, the XSLT 1.0 templates with 1.0 and with 3.0 behaviour, and the templates on the XSLT 1.0 processor of the JDK as a reference (byte code, parses the document in every run) |
| `filter` (`PredicateFilterBenchmark`) | `attr-var`, `attr-substring`, `attr-substring-tree`, `string-attr-var`, `attr-literal`, `count-attr`, `param-unread`, `param-read`, `variable-unread` | 457 | the parameter lookup of SchXslt's `expand.xsl` (suggestion S57): a document of n `<p name="param{i}" value="v{i}"/>`, all of them in `$all` (a key lookup), and an XSLT 1.0 stylesheet that filters `$all` once per element for the first 40 elements (40 x n filters over n nodes) with `[@name = $s]`, `[@name = substring($param, 2)]` (`$param` a string, or a temporary tree), `[string(@name) = $s]`, `[@name = $last]` (a global variable) and `count($all[@name])`; and the filter `$all[@name = $s]/@value` in a variable passed with `xsl:with-param` to a named template that reads it under a condition that is never or always true, or read in the same template under a condition that is never true (suggestion S59) |
| `recursion` (`RecursionBenchmark`) | `function`, `sort`, `replace`, `position`, `tail`, `subsequence`, `index` | 457 | SchXslt's recursive `schxslt:replace-params` (suggestion S58): a document of n `<p name="param{i}" value="v{i}"/>` and an XSLT 2.0 function over `element(p)*` that calls itself with the rest of the list, n levels per call, called for the first 40 elements; per level the whole function (sort by name length, two regex replacements, `[position() > 1]`), only the sort, only the replacements, or only the recursion with `$params[position() > 1]`, `tail($params)` or `subsequence($params, 2)`; `index` recurses over an index instead, as ph-schematron's `iae:multi-macro-expand` (`count($params)` and `$params[$index]` per level, suggestion S59) |
| `expr` (`ExpressionBenchmark`) | `call`, `call-constant`, `call-inline`, `preceding-contains`, `preceding-exists`, `preceding-any`, `call-literal`, `call-literal-inline`, `template-literal`, `template-map`, `template-map-as` | 250 | single tests of the XSLT that SchXslt2 creates from the BII rules (suggestion S60), each for every element of a document of n elements (a `cbc:CustomizationID`, then empty elements), 40 times: `f:ns(string(@name)) ge 0` with SchXslt2's `schxslt:numeric-severity` as `f:ns`, with a body of only `4`, or written inline; `contains(preceding::cbc:CustomizationID, 'urn')`, `exists(preceding::cbc:CustomizationID)` and `exists(preceding::*)`; `f:ns('info') ge 0 and $i gt 0` (the same for the whole filter) and its inline form, and a template applied to every element that tests `f:ns('info') ge 5` or builds a 20-entry map as SchXslt2 does (suggestion S61), without or with the declared types SchXslt2 writes (`as="xs:string"` on the severity, `map(xs:string, xs:integer)`) |
| `schematron` (`SchematronBenchmark`) | `skeleton`, `codelist`, `parent`, `descendant`, `samepath`, `scope-rules`, `scope-paths`, `scope-names`, `values` | 200 | stylesheets of the shape of the ISO Schematron skeleton (suggestion S62) over the invoice document with faults: one mode per pattern applied to the document node, rule templates with falling priorities that test an assertion with `xsl:choose` and apply the mode to `@*\|*\|comment()\|processing-instruction()`, `text()` at priority -1 and `@*\|node()` at priority -2 per mode; failed assertions write a letter and the line ID. `skeleton`: eight patterns with rules on exact names, `/` and an absolute path; `codelist`: `some $c in $list satisfies $c = @a` (and `E = $c`) against lists of about 150 codes; `parent`: `p/*` and `p/@*` rules, 60 each for parents the document does not contain; `descendant`: `p//*[q]` rules, 60 for names the document does not contain; `samepath`: 20 rules each with the same steps as the rule that matches and a predicate the document never fulfils (`/invoice/lines/line/tax[normalize-space(@rate) = 'R1']`, `/invoice/lines/line[@cat = 'K1'][qty]`, suggestion S69); `scope-rules`, `scope-paths`, `scope-names`: a scope check (whitelist) of 68 allowed element paths under 30 names that reports every `note` (suggestion S76), as one empty rule per path and a last rule `//*`, as one rule `*[not((self::C and parent::B[parent::A[not(parent::*)]]) or ...)]` in path order, and as that rule with the operands grouped by the element name; `values` (`SchematronValueWorkload`, go-xslt `b6e6b1c`, suggestion S82): the lines as a trade document with deep names in namespaces of long URIs and one mode of 103 rules, most of them for a few names and told apart by the value of a child element (`//ram:LineSettlement/ram:Tax[ram:CategoryCode = 'E']`) or attribute (`ram:ID[@schemeID = 'VA']`, `ram:*[@schemeID = 'X1']`), with long tests that begin with `//`; failed assertions write their ID and the line ID |
| `compare` (`CompareXsltBenchmark`, `CompareSchematronBenchmark`) | `xslt` and `schematron` cases through `jaxp` and `native` (`api:case` in `MainProfile`) | 1,000, 10,000; 200 | the same stylesheets and documents run by phoxtrot, Saxon-HE 12, Saxon-HE 13 or Dagný (`-p m_sProcessor=`), see [Comparing XSLT processors](#comparing-xslt-processors) |

Not measured: generating and parsing the input (except in `parse`, `xsd` and `streaming`), compiling (except in
`compile`). The XPath and XSLT workloads parse their document once per trial, so the name indexes a document builds on
first use are reused by later runs; key indexes are built per transformation.

## Build

JDK 21, offline, without touching the reactor:

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
mvn -o -q clean package -f phoxtrot-xslt-benchmark/pom.xml
```

Always build with `clean`: an incremental compile can drop the JMH-generated `META-INF/BenchmarkList` (JMH then finds
no benchmarks). The build writes the class path to `target/classpath.txt`. To benchmark changes of the engine, install
the engine first (`mvn install -DskipTests` in the root), or use `compare.sh`, which does not install anything.

## Run

From `phoxtrot-xslt-benchmark` (JMH prints with the default locale; `-Duser.language=en` gives decimal points):

```bash
CP=target/classes:$(cat target/classpath.txt)
J="$JAVA_HOME/bin/java -Duser.language=en -Duser.country=US -cp $CP"

# All benchmarks (about 9 minutes), with the allocation per operation, results as JSON
$J org.openjdk.jmh.Main -prof gc -rf json -rff target/result.json

# One group, or one case and size
$J org.openjdk.jmh.Main XsltBenchmark
$J org.openjdk.jmh.Main -p m_sCase=keys,grouping -p m_nSize=10000 XsltBenchmark

# Shorter runs for a quick look
$J org.openjdk.jmh.Main -wi 1 -i 3 -r 500ms XPathBenchmark

# List the benchmarks
$J org.openjdk.jmh.Main -l
```

The defaults are 3 warm-up and 5 measurement iterations of 1 second in one fork with `-Xmx3g -Xss8m`. With `-prof gc`
the line `gc.alloc.rate.norm` is the allocation per operation in bytes (for `parse`: per parsed document); no JOL
agent is needed. For the retained heap of a tree see `phoxtrot-xdm-memory-benchmark`.

Check all workloads (or the workloads of one group) without timing (default 1,000 lines):

```bash
$J com.helger.phoxtrot.xpath.bench.MainProfile verify
$J com.helger.phoxtrot.xpath.bench.MainProfile verify 10000
$J com.helger.phoxtrot.xpath.bench.MainProfile verify 1000 xslt
```

## Profile

`MainProfile <group> <case> [lines] [seconds]` runs one workload repeatedly (default 10,000 lines for 20 seconds; the
first fifth is a warm-up) and prints the mean time per run. With Java Flight Recorder:

```bash
$JAVA_HOME/bin/java -Xmx3g -Xss8m -cp $CP \
  -XX:StartFlightRecording=filename=target/xslt-keys.jfr,settings=profile \
  -XX:FlightRecorderOptions:stackdepth=256 -XX:+UnlockDiagnosticVMOptions -XX:+DebugNonSafepoints \
  com.helger.phoxtrot.xpath.bench.MainProfile xslt keys 10000 20

jfr view hot-methods target/xslt-keys.jfr
jfr view allocation-by-class target/xslt-keys.jfr
jfr print --events jdk.ExecutionSample --stack-depth 256 target/xslt-keys.jfr > target/xslt-keys.txt
```

`hot-methods` gives the self time (top frame); for inclusive shares aggregate the stacks of `jfr print`. Stylesheets are
compiled on a thread `phoxtrot-compile` and transformations run on a thread `phoxtrot-transform` (a new one per
transformation, the default `EThreading.NEW_THREAD`; `phoxtrot-pool-<n>` in the `pool` case of `small`), not on
`main`: include these threads when filtering samples. In the baseline JFR took almost no
samples of the streamed transformation (71 in 12 seconds); the cause was not analysed.

## Scaling probe

`MainScaling` looks for super-linear and exponential growth, not for absolute speed.
It runs every case of `ScalingCatalogue` at doubling sizes and reports the exponent `e` of `t ~ n^e` between the last sizes.
The about 270 cases cover the sections of XPath 3.1 and F&O 3.1 (each case names its section): axes and node functions on a flat document of `n` items and on a document nested `n` levels deep, sequences, operators, maps, arrays, higher-order functions, strings, regular expressions, JSON and serialisation with `n` items or characters, and expressions of size `n` for the parser and the compiler (`EScalingInput`).
The about 100 cases of `XsltScalingCatalogue` (IDs `xslt-...`) do the same for the sections of XSLT 3.0: template rules, patterns, modes and built-in rules, `xsl:iterate`, sorting, grouping, merging, variables, templates and functions with recursion and tunnel parameters, regular expressions, accumulators, keys, node construction, numbering, maps, `xsl:try`, messages, `xsl:evaluate`, the output methods, `xsl:result-document`, and stylesheets of size `n` (template rules, modes, keys, functions, variables, attribute sets, character maps).
A stylesheet writes text, its document inputs are the source of the transformation, and the other inputs start `xsl:initial-template` with the stylesheet parameters `$n`, `$s` and `$as`.
Every case has an expected exponent (1 for linear and n log n work, 2 where the work itself is quadratic) and an expected result computed in Java, checked once per size.

Each case runs in a JVM of its own, so that a hang or an `OutOfMemoryError` stays with the case.
The child JVMs get `-Xms10g -Xmx10g -Xmn7g -XX:+UseParallelGC` (`-Dscaling.jvmArgs=...` on the driver gives others): with a small young generation, every collection copies the live sequences again, and linear work measures as super-linear.
The exponent is taken over two doublings (n/4 to n).
Per size the fastest of at least three evaluations counts; the sizes stop doubling after an evaluation of more than 0.5 s or at the maximum of the case.
An evaluation of more than 10 s is interrupted (`TIMEOUT`), a child without output for 90 s is killed.

```bash
mvn -o -q clean package -f phoxtrot-xslt-benchmark/pom.xml
cd phoxtrot-xslt-benchmark
java -Xmx8g -cp "target/classes:$(cat target/classpath.txt)" com.helger.phoxtrot.xpath.bench.MainScaling [--out DIR] [--list] [filter...]
```

A filter selects the cases whose ID contains it (`path/`, `regex`, `xslt-` for all XSLT cases).
The report goes to `DIR/scaling.md` (sorted by verdict) and `DIR/scaling.csv` (all sizes and times), default `target/scaling`, and is rewritten after every case.
Verdicts: `WRONG` (result differs from the expected one), `TIMEOUT`, `ERROR`, `SUPERLINEAR` (the smaller of the last two exponents at least 0.6 above the expected one), `CHECK` (0.3 above, or only one size), `LIMIT` (an error at a larger size only, e.g. the nesting limit), `OK`, `FAST` (too fast to measure even at the largest size).
The XPath cases take about an hour, the XSLT cases about another; run them on a quiet machine.
A new case needs its expected result as a function of `n`.

## Comparing two commits

```bash
./compare.sh <base-commit> <new-commit> [JMH arguments...]
./compare.sh main bench -p m_nSize=10000 'XPathBenchmark|XsltBenchmark'
```

For each commit the script creates a detached `git worktree` in a temporary directory, builds the engine modules there
with `mvn -o -q package -DskipTests` and runs JMH with those jars in place of the `0.1.0-SNAPSHOT` jars of `~/.m2`;
nothing is installed. It prints the scores side by side with the ratio new/base and removes the worktrees at the end
(`BENCH_KEEP=1` keeps them, `BENCH_WORK_DIR=<dir>` sets the directory and reuses worktrees found there). The benchmark
classes are compiled once from the current checkout, so both commits need the engine API they use; commits from before
the package rename to `com.helger.phoxtrot` are rejected. Run both commits in the same session: absolute times depend on the machine
and its load, compare ratios.

`-jvmArgsAppend -Dphoxtrot.bench.explain=true` makes every workload call `explain ()` (0.6.0 and later) on its compiled
stylesheet or expression before the measured runs (`BenchExplain`, by reflection: an older engine ignores it), to
check that an explained stylesheet runs as fast as one that was never explained.

## Comparing XSLT processors

`CompareXsltBenchmark` (the cases of `XsltBenchmark` except `number`, 1,000 and 10,000 lines) and `CompareSchematronBenchmark` (the cases of `SchematronBenchmark`, 200 lines) run the same stylesheets and documents with phoxtrot, Saxon-HE 12.10, Saxon-HE 13.1 or Dagný 1.0.0, each through two APIs (`m_sApi`):

* `jaxp`: the processor's `TransformerFactory`, created by its class name (never by the JAXP service lookup); the stylesheet is compiled once into `Templates`, and every run creates a transformer, parses the document from bytes in memory and serialises the result into a string.
  phoxtrot gets `ATTR_MAX_STEPS` = `Long.MAX_VALUE`, as the others have no step limit.
* `native`: the processor's own API, the document parsed once; every run transforms and serialises into a string (phoxtrot `XsltExecutable`, Saxon s9api `Xslt30Transformer.applyTemplates`, Dagný's direct pipeline with the output properties of the stylesheet).

Saxon-HE 12 and 13 cannot share a class path, so each processor is a Maven profile (`saxon12`, `saxon13`, `dagny`) that adds the processor and the adapter of its native API (`src/saxon/java`, `src/dagny/java`); phoxtrot is always on the class path.
Dagný needs Java 25, so the comparison runs on Java 25 (the `dagny` profile compiles for release 25).
Every case checks its result once in the setup, as the phoxtrot workloads do, after `CompareWorkload.getNormalizedOutput` has replaced the serialisation variants in which the processors differ and which the specifications allow (an empty element with an end tag, the case of `<!DOCTYPE html>` and a line break after it, `<meta charset>` instead of the `http-equiv` form).

```bash
# All four processors one after the other (about an hour), report in the output directory
./compare-processors.sh /tmp/compare

# Only some processors or cases
BENCH_PROCESSORS="phoxtrot dagny" ./compare-processors.sh /tmp/compare -p m_sCase=keys,sort -p m_nSize=10000

# Check the results of one processor without timing
mvn -o -q clean package -Pdagny
java -Dphoxtrot.bench.processor=dagny -cp target/classes:$(cat target/classpath.txt) com.helger.phoxtrot.xpath.bench.MainProfile verify 10000 compare
```

The script writes the JMH results (`<processor>.json`, with `-prof gc`), `versions.txt`, `results.csv` and `report.md` (`compare-report.py`: milliseconds and allocation per transformation, the factor to phoxtrot and its geometric mean).

## Reports

Absolute times depend on the machine and vary between runs; compare ratios measured in the same session.

| Report | Content |
|---|---|
| [2026-11-06-baseline.md](../docs/benchmarks/2026-11-06-baseline.md) | Baseline of `main` (`6b8e1c2`) with the hot spots per workload |
| [2026-11-08-batch-1.md](../docs/benchmarks/2026-11-08-batch-1.md) | Batch 1: XSD 1.1 assertions, linear xsl:number, collation, shared function library, pattern last step, durations, type derivation |
| [2026-11-08-batch-2.md](../docs/benchmarks/2026-11-08-batch-2.md) | Batch 2: focus-independent predicates, long integer arithmetic, argument conversion, XSD identity paths and assertion trees |
| [2026-11-08-batch-3.md](../docs/benchmarks/2026-11-08-batch-3.md) | Batch 3: single-item sequences, converted literals, child array, tree builder, declared namespaces without copy |
| [2026-12-30-processor-comparison.md](../docs/benchmarks/2026-12-30-processor-comparison.md) | phoxtrot against Saxon-HE 12.10, Saxon-HE 13.1 and Dagný 1.0.0 through JAXP and their own APIs, Java 25 |
