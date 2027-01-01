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
| Write the result to an `OutputStream`, a `Writer` or a `SAXResult` when nobody needs the tree | `XsltExecutable.transform (request, OutputStream\|Writer)` and the SAX path write the result while it is built, where the stylesheet allows it (no `xsl:result-document`, not schema-aware, an explicit output method, no `indent`; with the html and xhtml methods only the `head` element waits for its end when `include-content-type` applies) |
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
(the SAX parser of ph-xml-parser, kept per thread, so a new `XdmParser` per document costs nothing worth saving). How the document
reaches it makes a difference:

| You have | Native (`XdmParser`) | JAXP |
| -------- | ------ | ---- |
| a `byte []` | `parse (aBytes, sSystemID)` | `new StreamSource (new ByteArrayInputStream (aBytes), sSystemID)` |
| an `InputStream` | `parse (aIS, sSystemID)` (reads the stream completely, does not close it) | `new StreamSource (aIS, sSystemID)` |
| a `File` or `Path` | `parse (aPath)`, or `parse (aPath, sSystemID)` to keep a system ID of your own | `new StreamSource (aFile)` |
| a `String` | `parse (sXml, sSystemID)` | `new StreamSource (new StringReader (sXml), sSystemID)` |
| a parsed `IXdmNode` | `XsltTransformRequest.setGlobalContextItem (aDoc)` | `new XdmSource (aDoc)` |
| a W3C DOM | avoid if you can: `DomToXdm.convert` | `DOMSource`, converted per transformation |

The byte, stream and file forms decode a document in UTF-8 with the decoder of the JDK and parse the text, which is
faster than the decoder of the SAX parser. Whether a document is in UTF-8 is decided from its start as the parser
would decide it (a UTF-8 byte order mark or none, an XML declaration naming UTF-8 or no encoding, or none); any other
document, and one with a malformed UTF-8 sequence, is decoded by the parser as before, with the same result and the
same errors. A file is read completely first (one larger than 512 MB is left to the parser). The JAXP adapter does the
same for a `StreamSource` with a byte stream or with only a `file:` system ID; the system ID stays the document URI as
given.

If you know that the bytes are in UTF-8, `parseUtf8 (aBytes, sSystemID)` skips the look at the start of the document:
it skips a UTF-8 byte order mark and decodes the rest as UTF-8 whatever the XML declaration says (a malformed sequence
is refused by the parser, decoding as UTF-8). The look at the start costs a few microseconds at most, so this only
matters for many small documents; for a document of unknown encoding use `parse`, which can never decode it wrongly.

Measured with JDK 21 on macOS (0.6.1, file in the page cache, mean time per parse):

| Way of reading | UTF-8 invoice, 12 KB | UTF-8 invoice, 913 KB |
| -------------- | -------------------: | --------------------: |
| `parse (aBytes, sSystemID)` | 80 µs | 668 µs |
| the same bytes as the byte stream of an `InputSource` (the parser decodes) | 83 µs | 827 µs |
| `parse (aPath)` | 101 µs | 731 µs |
| the system ID as an `InputSource` (the parser opens the file, `parse (Path)` before 0.6.1) | 102 µs | 1013 µs |

- **Small documents**: the differences are within the cost of opening the file; use what is at hand.
- **Large documents**: give bytes, a stream or a path rather than an `InputSource`; do not decode the bytes yourself.
  A string or a `Reader` ignores the encoding in the XML declaration (a document in ISO-8859-1 decoded as UTF-8 is
  read without error and with wrong characters), and a byte order mark left at the start of a string fails with
  "Content is not allowed in prolog". The file measured is mostly ASCII; text with many non-ASCII characters may gain
  less.
- **Set the system ID** whenever the document has an external DTD, external entities or is the base for `doc()`
  with relative URIs; `parse (Path)` and `new StreamSource (File)` set it themselves.
- **No `NonBlocking*` streams or extra buffers needed**: ph-commons' `NonBlockingByteArrayInputStream`,
  `NonBlockingStringWriter` and `NonBlockingByteArrayOutputStream` measured the same as their JDK counterparts (the
  parser reads and the serializer writes in large chunks, so the locks of the JDK classes cost nothing measurable);
  `NonBlockingStringReader` copies the string into a new array and parsed the 913 KB invoice about 20 % slower than
  `StringReader`. A `BufferedInputStream` or `NonBlockingBufferedInputStream` around a file stream did not help
  either, the parser buffers its input itself.
- **Reuse a parsed tree**: a tree from `XdmParser` is numbered and may be read by several threads at the same time
  once it was handed over safely (see `IXdmNode`); its name indexes are built on first use and then serve every later
  run against the same tree.
- **Keep the documents the stylesheet reads itself**: a stylesheet that reads a fixed file with `document()` or
  `doc()` in every run (a localisation file, a code list) parses it again per run, which may cost more than the input.
  Wrap the resolver of the request in a `CachingResourceResolver` (`phoxtrot-xpath`, package `context`) and give the
  same instance to every run: it keeps the documents and texts by absolute URI (up to a maximum, 64 each by default),
  numbered and with their name indexes, and shares them between concurrent runs. Only for files that do not change
  while it is in use (`clear ()` drops them); stylesheet modules, streamed documents and collections are not kept.
  Suggestion S93 has the effect on the HL7 CDA stylesheet (a 572 KB localisation file per run).

## Template rules and match patterns

phoxtrot finds the rule for a node through an index (`Mode.sortRules`, modes with at least 2 rules): by the exact
element or attribute name the pattern ends in, by the exact name of the parent (`a/b/*`, `a/@*`), and for every other
rule by the node kinds it can match. A pattern that fits none of these is tested against every node of a matching
kind.
Within the rules of one element name (and within the rules for elements without a final name), the rules whose last
step compares one attribute or child element with string literals (`ram:Tax[ram:CategoryCode = 'S']`,
`*[@schemeID = 'VA']`, `a[@type = ('x', 'y')]`) are also selected by that value: if at least 2 of them compare the
same attribute or child, an element is only tested against those whose literal equals its value (and against all other
rules of its name).

Do:

- **End patterns in an exact name**: `cbc:ID`, `cac:Party/cbc:Name`, `@currencyID`. These rules are only tested
  against nodes of that name.
- **Tell rules for one name apart by a literal value**: `cac:TaxCategory[cbc:ID = 'S']`, `cbc:ID[@schemeID = '0088']`
  or `*[@class = 'x']`, with `=` or `eq` against one string literal or a sequence of them, written in the
  predicates of the last step (also inside an `and`).
  The element is then only tested against the rules of its value.
  This needs the codepoint collation (the default), no XPath 1.0 compatibility mode (`version="1.0"`) and untyped
  input; an element with several children of the compared name, or a typed one, is tested against all rules.
  A comparison inside an `or`, `not(...)`, `normalize-space(...)` or with a number (`[cbc:ID = 1]`) is not used.
- **For wildcards, name the parent**: `cac:TaxTotal/*` or `cac:Party/@*` is only tested against the children or
  attributes of `cac:TaxTotal` or `cac:Party`. A bare `*`, `node()`, `@*` or `text()` rule (also a union of
  them, such as the identity template `@*|node()`) is not tested at all: the kind of the node decides it.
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
  sibling list.
  A single such predicate on a child step is cheap for parents with many children (the list is built once per parent
  and run); several predicates on the step, or another axis, build the list for every node tested.
- **Many rules without a final name or a named parent** in one mode: each of them is tested against every node of
  the kinds it can match.
  An exception: a rule whose steps before the last name elements the document does not contain (`x//*[@y]`,
  `x/*`) is skipped for the whole document once a mode has at least four such rules.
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
  `use="@a"` and `use="c"` (one exact name) are read from untyped nodes without evaluating the expression, and a
  lookup by one untyped node (`key('k', $line/sku)`) takes its string value directly.
- **Write code list checks as `some $c in $list satisfies $c = @code`** (or simply `@code = $list`): with one binding
  without `as`, a general comparison and an operand that does not reference the variable, phoxtrot evaluates it as
  one comparison instead of a loop over the list. A list of 64 or more items that is the same value each time (a
  global variable, a variable outside the loop) gets a hash index on its second comparison in a run: with `=`, one
  typed atomic value, or strings, untyped values and untyped nodes against a list of only `xs:string` and untyped
  values, is then one lookup per value. A list built anew for each comparison (a path in the predicate) is compared
  item by item, unless both sides have 64 or more items (then one of them is hashed for this comparison); so is any
  other combination of types.
  A candidate predicate (`//item[@n = $vals]`) with 16 or more strings to compare looks each candidate up in a hash
  set.
- **Keep code lists and other constants in global variables or in variables with a literal `select`**: a variable
  bound to a literal is the same object on every binding, and invariant local variables are computed once per run.
- **Keep repeated sub-expressions in a variable outside the loop**, or rely on the memo of loop-invariant calls and
  filters: `count($all[@name])` inside an `xsl:for-each` is computed once while `$all` keeps its binding. The memo
  gives up on an expression that misses several times in a row.
- **Use plain search strings with `fn:matches`, `fn:replace` and `fn:tokenize`** where a regular expression is not
  needed (no metacharacters, or the flag `q`): they are answered by a string search.
- **Compare with string literals as strings**: `normalize-space(cbc:ID) = 'S'`, `@unitCode = ('C62', 'EA')` and
  `upper-case(.) != 'X'` compare the strings directly when the other side gives strings or untyped nodes; a number,
  an `xs:anyURI` or a schema-typed node on the other side takes the generic comparison. With `=` and 64 or more
  literals (a code list written inline) the literals are a hash set built at compile time.
- **Compare a candidate with a value of the same type**: `[@name = $s]`, `[local-name() = 'ID']` and
  `[string(@a) = current()/@b]` with string or untyped values are compared as strings without the generic comparison
  machinery; `[@a]` and `[a]` look at the attributes or children directly.
- **Use `position()` comparisons with a focus-independent operand** (`[position() > 1]`, `[position() = 2 to 5]`):
  the matching range of positions is computed once.
- **Test the element and its ancestors with `self::` and `parent::` steps**: `self::cbc:ID` and
  `parent::cac:Party[parent::ubl:Invoice[not(parent::*)]]` in a condition or predicate test the one node they can
  select directly, without building a sequence. A long `and` or `or` is evaluated as one loop over its operands.
- **Start the operands of a long `or` with the name test** when it lists allowed elements (a Schematron scope check
  in one rule): `*[not((self::cbc:ID and parent::cac:Party[...]) or (self::cbc:Name and ...) or ...)]`. From four
  operands that begin with `self::N` or `parent::N` (exact names, also as the first operand of an `and`) on, only the
  operands of the names of the context node and its parent are evaluated. Grouping the operands by the element name
  (`self::cbc:ID and (parent::A[...] or parent::B[...])`) is no longer needed for speed.
- **Ask for the nearest node with a literal position**: `following-sibling::x[1]`, `preceding-sibling::*[1]`,
  `ancestor::x[1]` and `preceding::x[2]` walk the axis only to that node (named `preceding::`/`following::` steps
  through the name index), so per node they cost the distance, not the length of the axis.
  The same holds for existence checks of sibling, ancestor, preceding and following steps whose predicates do not read
  `position()` or `last()` (`exists(following-sibling::x[@a])`, `[preceding::x[@id = $id]]`): they stop at the first
  node that passes.
  `$nodes/preceding::x` and `$nodes/following::x` walk the axis once, from the node that starts last (ends first).
- **Accumulate with `fold-left` and `fold-right` in the form `function ($a, $x) { ($a, E) }`** (or `(E, $a)`), where
  `E` does not reference `$a` and neither `$a` nor the function declares a type: the parts are collected once instead
  of the accumulator being copied at every step, so the fold takes linear time.
  `map:merge` with `duplicates: 'combine'` is linear too.
- **Recurse over the rest of a sequence from the front**: `tail($s)`, `subsequence($s, 2)`, `remove($s, 1)` and
  `$s[position() > 1]` share the items of `$s` as long as they keep at least half of them, so the recursion is linear.
  Cutting from the end (`subsequence($s, 1, count($s) - 1)`) still copies.
- **Aggregate untyped nodes directly**: `sum(//line/qty)`, `avg`, `min` and `max` over untyped nodes read the numbers
  from the strings; a cast per item (`sum(//line/xs:decimal(qty))`) takes the general path.
- **Compare with one string**: `@type = $t` and `@id = current()/@ref` compare strings when one side is a single string or
  untyped value and the other only strings and untyped nodes (codepoint collation); for `=` against 64 or more items the
  equality index answers.

Avoid:

- **`//` at the start of expressions that run per node** (`//cac:TaxTotal` inside a rule that fires for every line):
  it is a search from the document root on every evaluation. Navigate relative to the context, or bind the result once
  in a global variable or a key.
  A call or filter whose only access to the focus is through absolute paths (`count(//cac:TaxTotal)`,
  `(//item)[last()]`) is kept per document for the run; a bare path (`[@id = //cbc:ID]`) is not.
- **`preceding::*` and `following::*` without a name**: they walk the axis node by node, which visits most of the document. With an exact
  name, `preceding::` and `following::` use the name index.
  A literal position (`[1]`) or an existence check stops the walk early.
- **`array:put` and `array:insert-before` in a loop over a large array**: each copies the array (only `array:append`
  shares its members), so building an array that way takes quadratic time; build a sequence and convert it once
  (`array { $seq }`).
- **Nested quantifiers in regular expressions** (`(a+)+b`): `fn:matches` and friends use backtracking, which can take
  exponential time on input that almost matches.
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
- **Plain literal attributes**: a literal result element with several unprefixed attributes and no
  `xsl:use-attribute-sets` gets its attributes added at once.
- **Write the items of `xsl:iterate` from its body**, not into a parameter: `<xsl:sequence select="."/>` in the body
  is linear, while `<xsl:with-param name="acc" select="($acc, .)"/>` copies the whole sequence on every iteration
  (quadratic; 32,000 items take seconds).
  The same holds for a recursive template or function that passes a growing sequence on.
- **Keep `xsl:result-document` out of stylesheets whose principal result should be streamed**: its presence switches
  off writing the result while it is built.

## Output, JSON and schema validation

- **Serialize with the xml method without per-element options**: start tags, attributes, text and end tags are written
  straight into the output buffer when no character map, no `normalization-form`, no `cdata-section-elements`, no
  `suppress-indentation` and no `indent` apply. Elements and attributes whose prefixes are declared in the tree take
  this path; a name whose prefix the serializer must declare or choose itself falls back to the general path for that
  start tag. Without a character map and normalisation, text and attribute values of every method are escaped without
  the character map step.
- **JSON**: strings without backslash escapes and without characters that are no XML characters (with
  `escape=true()` also without U+007F to U+009F) are taken from the input as they are. Objects with many members become
  maps built in one pass. JSON output writes strings in runs of characters that need no escaping, and
  `allow-duplicate-names` skips the duplicate check.
- **XSD**: restrictions of `xs:string`, `xs:normalizedString` and `xs:token` without facets other than whiteSpace and
  without assertions (at every step) are accepted without any work per value. `xs:date` and `xs:dateTime` values with
  a four-digit year (optional fraction and timezone) are checked without building a value.

## Measuring

To see which of these rules a given expression or stylesheet gets, ask phoxtrot: `CompiledXPath.explain ()` and
`XsltExecutable.explain ()` (or the CLI commands `xpath explain` and `xslt explain`) list per part of an expression the
fast path it takes (`exists`, `evaluation` of predicates, `memo`, `kept`, `name-index`) and per template rule where the
rule index keeps it (`index="every node"` marks a rule tested against every node; `index-value` and `index-values`
name the attribute or child and the values a rule is selected by) and how its pattern is matched
(`matcher="direct"` or a search). Compile with `XsltCompileOptions.setExplainBodies (true)` (the CLI always does) to
see the expressions of each template body as well.

`phoxtrot-xslt-benchmark` (JMH) has workloads for most of these rules, e.g. the groups `schematron` (rule index,
rules told apart by values, pattern shapes, code lists), `filter` (candidate predicates), `recursion` (position predicates), `expr` (function
calls, the preceding axis), `json` (the JSON functions) and `small` (threading modes). To find what dominates a real stylesheet, profile it with
Java Flight Recorder as described in the benchmark's README; template rules, functions and instructions show up as
`Engine._invokeRule`, `UserFunction._invoke` and the nested node classes of `XPathEvaluator`.
