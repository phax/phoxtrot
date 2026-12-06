# Writing XPath and XSLT that phoxtrot runs fast

These guidelines describe what lets phoxtrot compile and run XPath 3.1 and XSLT 3.0 efficiently, and which patterns
defeat its optimisations. Each rule names the engine mechanism behind it, so that it can be checked against the code.
All of them are optimisations of a correct result: a stylesheet that ignores them gives the same output, only slower.

The rules come from profiling real rule sets (Schematron XSLTs of phive-rules, SchXslt and SchXslt2, ph-schematron)
and from the workloads of `phoxtrot-xslt-benchmark`. They describe phoxtrot as of version 0.6.1; other processors
optimise differently.

## API usage

| Do | Why |
| -- | --- |
| Compile once, run many times: keep the `XsltExecutable` (JAXP: `Templates`) or the `CompiledXPath` and share it between threads | Compiled artefacts are immutable and thread-safe. Values that are the same for every run (results of pure functions with atomic arguments, invariant variables that reference no global variable or parameter) are kept by the compiled stylesheet across runs |
| For many small transformations, use `EThreading.THREAD_POOL` (`XsltTransformRequest.setThreading`, `XsltCompileOptions.setThreading`, JAXP `PhoxtrotTransformerFactory.ATTR_THREADING`), or `CALLING_THREAD` if the calling thread has a large enough stack | The default `NEW_THREAD` starts a thread with a 2 GB stack (system property `phoxtrot.stack.size`) per call, which costs as much as a tiny transformation (benchmark group `small`) |
| Give the engine bytes or an `IXdmNode` (`XdmParser`), not a W3C DOM | A DOM source is converted to XDM first (`DomToXdm`), and a DOM result is converted back (`XdmToDom`). On the EN 16931 CII rules this conversion was about 11 % of the run |
| Write the result to an `OutputStream`, a `Writer` or a `SAXResult` when nobody needs the tree | `XsltExecutable.transform (request, OutputStream\|Writer)` and the SAX path write the result while it is built, where the stylesheet allows it (no `xsl:result-document`, not schema-aware, an explicit output method) |
| Leave node locations, tracing and streaming off unless they are needed | Every reader parses without line and column numbers by default (`XdmParser.setRecordLocations`); a trace listener and the streaming claim are off by default and add work on the hot paths when switched on |
| Bind only the variables an expression uses (`CompiledXPath.getFreeVariables ()`) | Unused bindings are wasted work per evaluation |
| Parse a document once when several stylesheets or expressions run against it (native: one `IXdmNode`; JAXP: `XdmSource`) | Each `StreamSource` or DOM source is parsed or converted again per transformation, and the name indexes the first run builds on the document stay with the tree. See [Reading input documents](#reading-input-documents) |

## Reading input documents

Stylesheets are compiled once, so how they are read hardly matters. Keep their locations on (error messages with line
numbers), as `XsltCompiler.compile (String, options)` and the JAXP factory do:

```java
// Native: from a file (the URI of the file becomes the base URI for xsl:include/xsl:import)
IXdmNode aXsl = new XdmParser ().setRecordLocations (true).parse (aXslPath);
XsltExecutable aExec = XsltCompiler.compile (aXsl, new XsltCompileOptions ());
// Native: from a string (set the base URI if the stylesheet includes or imports modules)
XsltExecutable aExec2 = XsltCompiler.compile (sXsl, new XsltCompileOptions ().setBaseUri (sXslUri));
// JAXP
Templates aTemplates = new PhoxtrotTransformerFactory ().newTemplates (new StreamSource (aXslFile));
```

The source documents are read for every transformation, so their reading counts. Every reader ends in `XdmParser`
(the JDK SAX parser, kept per thread, so a new `XdmParser` per document costs nothing worth saving). How the document
reaches it makes a difference:

| You have | Native | JAXP |
| -------- | ------ | ---- |
| a `byte []` | `parse (new InputSource (new ByteArrayInputStream (aBytes)))`, with `setSystemId` if the document has relative references | `new StreamSource (new ByteArrayInputStream (aBytes), sSystemID)` |
| a `byte []` known to be UTF-8 without a byte order mark | `parse (new String (aBytes, StandardCharsets.UTF_8), sSystemID)` | `new StreamSource (new StringReader (sXml), sSystemID)` |
| an `InputStream` | `parse (new InputSource (aIS))`, no `BufferedInputStream` needed | `new StreamSource (aIS, sSystemID)` |
| a `File` or `Path` | `Files.readAllBytes (aPath)` and parse the bytes as above, or `Files.readString (aPath)` if it is UTF-8 without a byte order mark; `parse (aPath)` is the simplest form | read the bytes as for native, or `new StreamSource (aFile)` |
| a parsed `IXdmNode` | `XsltTransformRequest.setGlobalContextItem (aDoc)` | `new XdmSource (aDoc)` |
| a W3C DOM | avoid if you can: `DomToXdm.convert` | `DOMSource`, converted per transformation |

Measured with JDK 21 on macOS (`XdmParser` of 0.6.1, file in the page cache, mean time per parse):

| Way of reading | UTF-8 invoice, 12 KB | UTF-8 invoice, 913 KB |
| -------------- | -------------------: | --------------------: |
| `byte []` already in memory, as byte stream | 70 µs | 701 µs |
| `byte []` already in memory, decoded to a `String` first (decoding included) | 68 µs | 604 µs |
| file: `Files.readString` + `parse (String)` | 85 µs | 628 µs |
| file: `Files.readAllBytes` + byte stream | 85 µs | 755 µs |
| file: `Files.newInputStream` as byte stream | 88 µs | 813 µs |
| file: the same in a `BufferedInputStream` | 85 µs | 892 µs |
| file: `parse (Path)` (system ID only, the JDK parser opens the URL) | 91 µs | 943 µs |

- **Small documents**: the differences are within the cost of opening the file; use what is at hand.
- **Large documents**: decoding the bytes with `new String` and parsing the string was about 14 % faster than letting
  the parser decode the byte stream (the JDK's decoder is faster than the SAX parser's own), and reading the whole
  file first beat both the stream and the system ID. The file measured is mostly ASCII; text with many non-ASCII
  characters may gain less.
- **Decode yourself only when you know the encoding**: a string or a `Reader` ignores the encoding in the XML
  declaration (a document in ISO-8859-1 decoded as UTF-8 is read without error and with wrong characters), and a byte
  order mark left at the start of a string fails with "Content is not allowed in prolog". For documents from outside,
  give the bytes and let the parser detect the encoding.
- **Set the system ID** whenever the document has an external DTD, external entities or is the base for `doc()`
  with relative URIs; `parse (Path)` and `new StreamSource (File)` set it themselves.
- **No `NonBlocking*` streams or extra buffers needed**: ph-commons' `NonBlockingByteArrayInputStream`,
  `NonBlockingStringWriter` and `NonBlockingByteArrayOutputStream` measured the same as their JDK counterparts (the
  parser reads and the serializer writes in large chunks, so the locks of the JDK classes cost nothing measurable);
  `NonBlockingStringReader` copies the string into a new array and parsed the 913 KB invoice about 20 % slower than
  `StringReader`. A `BufferedInputStream` or `NonBlockingBufferedInputStream` around a file stream did not help
  either, the JDK parser buffers its input itself.
- **Reuse a parsed tree**: a tree from `XdmParser` is numbered and may be read by several threads at the same time
  once it was handed over safely (see `IXdmNode`); its name indexes are built on first use and then serve every later
  run against the same tree.

## Template rules and match patterns

phoxtrot finds the rule for a node through an index (`Mode.sortRules`, modes with at least 2 rules): by the exact
element or attribute name the pattern ends in, by the exact name of the parent (`a/b/*`, `a/@*`), and for every other
rule by the node kinds it can match. A pattern that fits none of these is tested against every node of a matching
kind.

Do:

- **End patterns in an exact name**: `cbc:ID`, `cac:Party/cbc:Name`, `@currencyID`. These rules are only tested
  against nodes of that name.
- **For wildcards, name the parent**: `cac:TaxTotal/*` or `cac:Party/@*` is only tested against the children or
  attributes of `cac:TaxTotal` or `cac:Party`. A bare `*`, `node()` or `@*` rule is tested against every node of that
  kind.
- **Use child and attribute steps** (`/ubl:Invoice/cac:AccountingSupplierParty/cac:Party`). They are matched bottom
  up with one candidate per step (`PatternMatcher.DirectPath`), including the pattern `/`.
- **Keep predicates in patterns positional-free and focus-free**: `cac:TaxSubtotal[cbc:Percent = 0]` is fine; the
  predicates of the last step are tested before anything else. Predicates that can only be a boolean or nodes
  (comparisons, `[b]`, `not(...)`) stop at the first decisive item; one that may return a number (`[$n]`, a function
  of unknown type) is evaluated completely and, if it is a number, hands the path to the general search.

Avoid:

- **`//` and other descendant steps in patterns where a child path is known**: `cac:InvoiceLine//cbc:Amount` needs a
  search over the ancestors (`PathSearch`) for every candidate; `cac:InvoiceLine/cac:Price/cbc:Amount` does not. If
  `//` is needed, a predicate on the last step (`cac:InvoiceLine//*[cbc:Amount]`) at least rejects most candidates
  before the search.
- **Positional predicates in patterns** (`cac:InvoiceLine[1]`, `*[last()]`, `[position() = 2]`): they need the
  sibling list and hand the path back to the search.
- **Many rules without a final name or a named parent** in one mode: each of them is tested against every node of
  the kinds it can match.
- **`xsl:apply-templates` over the whole tree once per rule group** when one walk would do (the ISO Schematron
  skeleton walks the tree once per pattern). Fewer Schematron patterns with more rules each are cheaper than many
  patterns with one rule.

## XPath expressions

Do:

- **Ask for existence, not for counts**: `exists(cac:TaxTotal)`, `empty(...)`, `boolean(...)`, `not(...)`, and
  predicates stop at the first item; `count(...) > 0` evaluates the whole sequence.
- **Use name tests and child or attribute steps**: a path whose last child or descendant step names an element that
  does not occur in the document is empty without evaluation (the document's name index); `//cbc:ID` and named
  `preceding::`/`following::` steps use the name index too.
- **Use keys for repeated lookups**: `key('k', $v)` builds the index once per transformation (from the name index if
  the `match` ends in exact names) and returns the nodes of a value without copying.
- **Write code list checks as `some $c in $list satisfies $c = @code`** (or simply `@code = $list`): with one binding
  without `as`, a general comparison and an operand that does not reference the variable, phoxtrot evaluates it as
  one comparison instead of a loop over the list.
- **Keep code lists and other constants in global variables or in variables with a literal `select`**: a variable
  bound to a literal is the same object on every binding, and invariant local variables are computed once per run.
- **Keep repeated sub-expressions in a variable outside the loop**, or rely on the memo of loop-invariant calls and
  filters: `count($all[@name])` inside an `xsl:for-each` is computed once while `$all` keeps its binding. The memo
  gives up on an expression that misses several times in a row.
- **Use plain search strings with `fn:matches`, `fn:replace` and `fn:tokenize`** where a regular expression is not
  needed (no metacharacters, or the flag `q`): they are answered by a string search.
- **Compare with string literals as strings**: `normalize-space(cbc:ID) = 'S'`, `@unitCode = ('C62', 'EA')` and
  `upper-case(.) != 'X'` compare the strings directly when the other side gives strings or untyped nodes; a number,
  an `xs:anyURI` or a schema-typed node on the other side takes the generic comparison.
- **Compare a candidate with a value of the same type**: `[@name = $s]`, `[local-name() = 'ID']` and
  `[string(@a) = current()/@b]` with string or untyped values are compared as strings without the generic comparison
  machinery; `[@a]` and `[a]` look at the attributes or children directly.
- **Use `position()` comparisons with a focus-independent operand** (`[position() > 1]`, `[position() = 2 to 5]`):
  the matching range of positions is computed once.

Avoid:

- **`//` at the start of expressions that run per node** (`//cac:TaxTotal` inside a rule that fires for every line):
  it is a search from the document root on every evaluation. Navigate relative to the context, or bind the result once
  in a global variable or a key.
- **`preceding::*` and `following::*` without a name**: they walk the axis node by node, which visits most of the document. With an exact
  name, `preceding::` and `following::` use the name index.
- **`count(preceding-sibling::x) + 1` for positions**: use `position()` where the context allows it, or `xsl:number`,
  which counts from the document's name index for patterns of exact names (`level="any"`, and `single`/`multiple`
  for parents with many children).
- **Values typed differently from the comparison**: a candidate predicate that compares a number with a string, or a
  typed node, falls back to the generic comparison.

## Stylesheets

- **Declare `version="2.0"` or `"3.0"`**: an element with an effective version below 2.0 runs with XPath 1.0
  compatibility mode under the backwards compatibility claim, which disables some fast paths (quantified comparisons,
  position ranges with `to`) and converts values according to the XPath 1.0 rules.
- **Write functions without side effects and with literal or atomic arguments**: a stylesheet function whose body has
  only `xsl:sequence`, `xsl:variable` with `select`, `xsl:choose`/`xsl:if` and calls of listed built-ins or other such
  functions is pure (`FunctionPurity`): its calls are kept by their arguments for the run, and across runs if it reads
  no global variable or parameter and gets only atomic arguments.
- **Declare exact `as` types** on parameters and variables: a node sequence that passed a kind test once carries the
  item type, so a recursion over `$params[position() > 1]` checks its parameter once.
- **Sort a sequence with `xsl:for-each` + `xsl:sort` + `<xsl:sequence select="."/>`** and nothing else in the body:
  this shape is recognised and appends the sorted items at once.
- **Keep `xsl:result-document` out of stylesheets whose principal result should be streamed**: its presence switches
  off writing the result while it is built.

## Measuring

To see which of these rules a given expression or stylesheet gets, ask phoxtrot: `CompiledXPath.explain ()` and
`XsltExecutable.explain ()` (or the CLI commands `xpath explain` and `xslt explain`) list per part of an expression the
fast path it takes (`exists`, `evaluation` of predicates, `memo`, `kept`, `name-index`) and per template rule where the
rule index keeps it (`index="every node"` marks a rule tested against every node) and how its pattern is matched
(`matcher="direct"` or a search). Compile with `XsltCompileOptions.setExplainBodies (true)` (the CLI always does) to
see the expressions of each template body as well.

`phoxtrot-xslt-benchmark` (JMH) has workloads for most of these rules, e.g. the groups `schematron` (rule index,
pattern shapes, code lists), `filter` (candidate predicates), `recursion` (position predicates), `expr` (function
calls, the preceding axis) and `small` (threading modes). To find what dominates a real stylesheet, profile it with
Java Flight Recorder as described in the benchmark's README; template rules, functions and instructions show up as
`Engine._invokeRule`, `UserFunction._invoke` and the nested node classes of `XPathEvaluator`.
