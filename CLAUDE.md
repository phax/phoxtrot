# phoxtrot - notes for Claude

Pure Java XPath 3.1 / XSLT 3.0 engine, a port of the Go project at `../../git-thirdparty/go-xslt` (read its `CLAUDE.md`
for the architecture). Roadmap: `docs/PLAN.md`.

- Build: `mvn install` (JDK 21; local runs and gates use JDK 21 only, JDK 25 is left to the CI). Maven parent is
  `ph-parent-pom`, ph-commons is the base library.
- Coverage gate: `mvn install -Pcoverage` (JaCoCo, the `coverage` profile of the parent POM plus a `check` in the root
  POM, as ph-commons) fails a module below `jacoco.check.minimum` instruction coverage (0.80 for `phoxtrot-cli`, 0.90 for
  `phoxtrot-xdm`, `-xpath`, `-xsd` and `-xslt`); the conformance modules set `jacoco.skip`. Only the unit tests count
  (the W3C suites run as `*IT` in their own modules); new code comes with tests that keep every module above the limit.
- The W3C suite runs are integration tests (`*IT`, failsafe) and only run with `-Pconformance`:
  `mvn install -Pconformance` is the full gate; `-Dit.test=<IT class>` picks one. XSLT30 alone takes about 12 minutes.
- Names: the project is `phoxtrot` (always lowercase), groupId `com.helger.phoxtrot`, every module directory equals its
  artifactId (`phoxtrot-xdm`, `phoxtrot-xpath`, `phoxtrot-xslt`, `phoxtrot-xsd`, `phoxtrot-cli`,
  `phoxtrot-*-conformance`, the two benchmarks); packages `com.helger.phoxtrot.xdm` (`phoxtrot-xdm`), `.xpath`
  (`phoxtrot-xpath`, the QT3 harness and the benchmarks), `.xslt`, `.xsd` and `.cli`.
- Benchmarks: `phoxtrot-xslt-benchmark` (JMH, standalone like `phoxtrot-xdm-memory-benchmark`: own POM, not in the
  reactor, never installed). Build with `mvn -o -q clean package -f phoxtrot-xslt-benchmark/pom.xml` (always `clean`: an
  incremental compile can drop `META-INF/BenchmarkList`); it uses the engine jars of `~/.m2`,
  `phoxtrot-xslt-benchmark/compare.sh <base> <new>` builds the engine of two commits in temporary worktrees instead.
  compare.sh only works for commits from the package rename to `com.helger.phoxtrot` on (the benchmark classes of the
  checkout cannot link against older engines); it rejects older commits before building anything. Inputs are
  generated (`BenchData`, fixed seed) and every workload checks its result once against a value computed in Java; a new
  workload needs such a check, and its case ID in both `EWorkloadGroup.getAllCaseIDs` and the `@Param` list of its JMH
  class. Reports: `docs/benchmarks/` (dated reports before the rename use the old module and package names). The group
  `json` (`JsonWorkload`: `parse`, `lookup`, `json-to-xml`, `xml-to-json`) runs the JSON functions on a JSON array of the
  `BenchData` lines; the `xml-to-json` case must give back the generated text, so the generator writes JSON in the form
  `fn:xml-to-json` writes.
- Scaling probe (`MainScaling`, `ScalingCatalogue`, `XsltScalingCatalogue`, `EScalingInput`, `EScalingLanguage` in the
  benchmark module, README "Scaling probe"): on demand only, runs every XPath and XSLT case at doubling sizes in a JVM
  of its own and reports the growth exponent; every case states its XPath/F&O/XSLT section, an expected exponent and an
  expected result as a function of the size (XSLT: the text output).
- Processor comparison (`CompareXsltBenchmark`, `CompareSchematronBenchmark`, `compare-processors.sh`): phoxtrot,
  Saxon-HE 12/13 and Dagny through JAXP and their own APIs, one Maven profile per processor (`saxon12`, `saxon13`,
  `dagny`; adapters in `src/saxon/java`, `src/dagny/java`), Java 25. The cases share their stylesheet, document and
  check with the phoxtrot workloads (`TransformInput`, `XsltWorkload.createInput`, `SchematronWorkload.createInput`); a
  serialisation variant of another processor is accepted only in `CompareWorkload.getNormalizedOutput`. Dagny is
  Apache-2.0: its sources may be read for ideas (Saxon's never).
- Command line client (`phoxtrot-cli`, package `com.helger.phoxtrot.cli`, modelled on `../xmlperm/ph-xmlperm-cli`):
  picocli, shaded executable JAR (not in the BOM), groups `xslt` (`check`, `run`, `explain`), `xpath` (`check`, `streamability`,
  `eval`, `explain`) and `xsd` (`check`, `validate`); exit codes 0/1/2/3 (`PhoxtrotCli.EXIT_*`). Secure by default: every file
  read goes through `CliResourceResolver` (local files only, no external entities, only below the folders of the files
  on the command line and `--resource-dir`, unless `--allow-file-access`); `xsl:result-document` with `href` only with
  `--result-documents DIR` (`setSecondaryResultsAllowed`), its results written by the CLI and confined to `DIR`;
  `xsi:schemaLocation` hints are never followed. Tests run the client in-process (`CliRunner`) and use the files of
  `examples/basic`, whose scripts must keep matching the commands. Docker: `phoxtrot-cli/Dockerfile` (Temurin 25 JRE,
  `-XX:-UseBASE64Intrinsics` as in xmlperm), `docker/build-all.sh [version]` (released versions only, default is a constant in the script - bump it on release; the Dockerfile
  always downloads the shaded JAR from the GitHub release, never from `target/`), image `phelger/phoxtrot`; The image build has a training run for the JDK 25 AOT cache (`-XX:AOTCacheOutput`, used via `-XX:AOTCache` in the `ENTRYPOINT`; its JVM options must stay identical to those of the `ENTRYPOINT`), with `examples/basic/invoice-to-html.xsl`, `functions.xsl` and `invoice.xml` downloaded from the release tag on GitHub - moving or renaming them breaks the image build. README "Command line client" documents every option.
- Version and build time: `CPhoxtrotVersion.BUILD_VERSION`/`BUILD_TIMESTAMP` (`phoxtrot-xdm`), read via ph-commons `BuildVersionInfo` from
  `phoxtrot-version.properties`, which Maven filters (`phoxtrot-xdm/pom.xml` filters only `*.properties` resources).
- Property tests (`*PropertyTest`, ph-commons `ph-unittest-property`, test scope in `phoxtrot-xdm`, `-xpath`, `-xsd`,
  `-xslt`) run in the normal build; `-Dph.property.tries.factor=<n>` runs them longer, `-Dph.property.seed=<n>`
  replays a failure. Shared generators: `XdmDocumentGenerator` (xdm), `XPathPropertyTestHelper` (xpath),
  `XsdPropertyTestHelper` (xsd), `RandomXmlDocument` (xslt). A new fast path gets a differential property against a
  form that defeats it. A property that shows an open engine bug stays as its own method with `@Ignore ("<bug>")`;
  remove the `@Ignore` with the fix.
- W3C suites live outside the repo in `../../git-thirdparty/{qt3tests,xslt30-test,xsdtests}`; never copy them in.
- Copyright header is "Philip Helger" only. Tim Riep appears in `NOTICE` and `README.md` only.
- Never read Saxon sources (MPL); work from the W3C specs and the Go code.
- The official W3C specifications always take precedence over the Go implementation: where go-xslt deviates from a spec,
  follow the spec (and say so), do not port the deviation.
- Traversals over input-controlled structure are iterative or depth-limited, never unbounded recursion.
- Nodes are `IXdmNode` (own model, built from JDK SAX; one implementation class per node kind below the sealed
  `AbstractXdmNode`). Do not switch to DOM or IMicroDom as the model.
- Node locations: element, comment and PI have a nested `Located` subclass with line and column fields, created by
  the tree builders when they record locations (`XdmParser.setRecordLocations`, default off) and by
  `IXdmNode.createElement (name, line, column)`; any other node keeps a set location in its `Details` holder.
  Attribute and text nodes have no location of their own: with a parent they report the parent's (`getLine`/
  `getColumn`), only a parentless one reports what `setLocation` or the `createAttribute`/`createText` factories with
  a location put in its holder. An element copy that must keep its original's location uses `createElement` with the
  location, not `setLocation` (one holder per node); attribute and text copies added to a copy take no location.
  One rule: every reader defaults to no locations (`XdmParser`, `XdmTreeBuilder`, `XdmStreamReader.open` without
  `bRecordLocations`, every `IResourceResolver.resolveDocument`/`openDocumentStream`, `fn:parse-xml`, JAXP sources);
  only stylesheet modules, packages, schema documents and XSD instance validation are parsed with them (error
  locations, `xsl:try`, XSD error lines), and those parse sites set it on explicitly. Stylesheet modules read
  through a resolver (include/import, packages by location, `fn:transform` locations) go through
  `IResourceResolver.resolveStylesheetModule`, never `resolveDocument`: `FileResourceResolver`, `JaxpResourceResolver`
  and the XSLT30/QT3 harness resolvers override it, and its default calls `resolveDocument` inside
  `XdmParser.getWithRecordLocations`, which makes locations the default of every `XdmParser`/`XdmTreeBuilder`
  created on the thread meanwhile (`isRecordLocationsByDefault`; an explicit `setRecordLocations` wins), so a user
  resolver that implements only `resolveDocument` still yields located modules unless it caches or switches them
  off. A wrapping resolver forwards `resolveStylesheetModule`. A new parse site states its setting explicitly.
- `fn:parse-xml` reads the external DTD subset and external entities only through the run's entity resolver
  (`DynamicContext.setParseXmlEntityResolver`, from `XsltTransformRequest`, inherited by nested `fn:transform`; the JAXP
  transformer passes its own only when the factory loads external entities), never by itself (access `""`), and
  nothing without one; `fn:parse-xml-fragment` never uses it.
- Document order: `getOrder ()`/`getEndOrder ()` (end = last node of the subtree, attributes included); a document node
  has lazily built name indexes (elements, attributes, and the kept child elements by name of nodes with many children,
  which come from one pass over the children and never build the element index themselves) used by `AxisNavigator.collectNamedDescendants`/`collectNamedSubtreeAttributes`/`collectNamedChildren`. Every
  structural change to a numbered tree must go through `appendChild`/`removeChild`/`addAttribute`, which drop numbering
  and indexes. `XdmTreeBuilder` and `XdmStreamReader` number nodes as they create them (`internalAppendNumbered`,
  `internalStamp`), with the numbers `assignDocumentOrder` would give; a change from a wrapping handler while building
  drops that numbering and `XdmTreeBuilder.endDocument` numbers the finished tree. The builder also records the
  maximum element depth with its numbering (`XdmDocumentNode.getMaxElementDepth`, -1 once the numbering is gone), which
  `XsdInstanceValidator` uses instead of walking the tree, and the namespaces of the attributes below the document
  element (`getHasDescendantAttributeNamespace`, `UNDEFINED` once the numbering is gone), with which
  `XsdInstanceValidator.checkLateHints` skips its walk. Children are a plain array with a count in
  `AbstractXdmParentNode` (trimmed by the builder at `endElement`); indentation text (a line end and spaces or tabs) is
  one shared string per document.
- `NamespaceFixup.finish` fixes the namespaces of a tree root in the numbering walk
  (`IXdmNode.assignDocumentOrder (Consumer)`, pre-order, an element after its ancestors); only a subtree with a parent
  still takes the separate `fixNamespaces` walk. A visitor of that walk may declare namespaces, never change the
  structure. Both walks look up the bindings of the ancestors through `NamespaceFixup.ScopeLookup` (per walk and
  prefix, by node; an element's own declarations are read before the cache and the element itself is not kept, as its
  fixup may still declare), which relies on the pre-order. `NamespaceFixupPropertyTest` (`phoxtrot-xslt`) compares it
  with the two-walk form and with `fixElement` per element.
- Use `hasDeclaredNamespaces ()`/`getDeclaredNamespaceUri (prefix)` where only a check or a lookup is needed:
  `getDeclaredNamespaces ()` returns a copy, also for an element without declarations. `declareSharedNamespaces`
  lets an element without declarations keep the given map (literal result elements share one per instruction, and
  those with the same declarations in the same order one per compilation, `StylesheetCompiler.getSharedLiteralNamespaces`);
  every change goes through `AbstractXdmNode.internalDeclareNamespace`, which copies a shared map first.
  `NodeCopier.copyNamespaces` gives the element copies below the root of a deep copy the map of a source element
  that already shares it (`IXdmNode.getSharedDeclaredNamespaces`); a map of its own is copied entry by entry, as the
  source (perhaps a compiled stylesheet) is never written to mark it shared.
  `IXdmNode.isSharingDeclaredNamespaces` compares the maps by identity: `XdmToDom` and `XdmSaxWriter` skip the
  declarations of an element that shares those of the last element found all bound under the same enclosing frame
  (`NamespaceScope.isDeclaredNamespacesBound`, frame IDs); this relies on a walk binding prefixes only in the frame it
  just opened, before opening one inside.
- A union of predicate-free single `attribute::`/`child::` steps (`*|comment()`, `@*|node()`) carries its node tests in
  `IExpr.SetExpr.stepUnion ()` (derived by the 3-argument constructor) and is evaluated by
  `XPathEvaluator._evalStepUnion` in one pass per axis (tests that depend on the node kind alone, `*`, `node()`,
  `text()`, `comment()`, `processing-instruction()` without a target, are decided by one kind check per node,
  `SetNode` kind masks); any other set expression evaluates its operands. `NodeTestMatcher.getKind` gives the kind of
  elements, text and attribute nodes by type checks (megamorphic `getKind ()` otherwise); use it in hot loops.
- Threads: `compile` and `transform` run on the thread `EThreading` selects (`XsltCompileOptions.setThreading`,
  `XsltTransformRequest.setThreading`; JAXP: factory attribute `ATTR_THREADING`, `PhoxtrotTransformer.setThreading`),
  through `LargeStackRunner` (both in `phoxtrot-xpath`, package `com.helger.phoxtrot.xpath`, so plain XPath callers
  use them too): by default a new thread with a 2 GB stack per call (`LargeStackRunner.getStackSize ()`, system
  property `phoxtrot.stack.size`; the root POM sets 256 MB for surefire: unwinding an overflow through compiled frames
  takes native memory (NMT "Arena Chunk") of 5 to 6 times the stack size, kept by the JVM, so an overflow test on a
  2 GB worker grew the test JVM to about 13 GB and starved the GitHub runners; the conformance ITs keep 2 GB),
  or a shared pool of such threads (`LargeStackRunner.PoolHolder`, its own hand-off without an executor: an idle
  thread and a waiting caller spin for `POOL_SPIN_NANOS` before they park, because parking and waking cost as much
  as a tiny transformation; idle threads are taken most recent first and end after `POOL_KEEP_ALIVE_SECONDS`), or the
  calling thread (its stack then limits the nesting). A call on one of the
  worker threads (nested `fn:transform`) runs in place; a stack overflow is XPDY0130 in every mode. Plain XPath has
  a run-wide step limit (`DynamicContext.setMaxSteps`, unlimited by default), counted in `checkInterrupt` and
  `enterCall`; XSLT keeps its own (`ExecutionBudget`, `XsltTransformRequest.setMaxSteps`) and leaves this one
  unlimited.
- Public API of `phoxtrot-xpath` (source compatible within 0.x, listed in README "XPath API" and in
  `com.helger.phoxtrot.xpath/package-info.java`): `XPathCompiler`, `CompiledXPath`, `XPathException`, `EThreading`,
  `LargeStackRunner`, `ExplainNode`, `XPathStreamabilityAnalyzer` (with `XPathStreamabilityResult`, `XPathStreamabilityReason`,
  `XPathStreamabilityBinding`, `EStreamabilityVerdict`, `EStreamabilityConstruct`, `EStreamContextMode`),
  `XPathLanguageWarning`, `IXPathLanguageWarningListener`,
  `StaticContext`, `DynamicContext`, `IResourceResolver`, `ResourceUri`, `CachingResourceResolver`, `VariableFrame`, `VariableFrameLayout`,
  `VariableSlot`, `FunctionLibrary`, `IXPathFunction`,
  `SeqType`, `ItemType`, `EOccurrence`, `EPosture`, `ESweep`, `PostureSweep`, `EStreamFunctionCategory`, the `value`
  types and `XPathOperators`. A change to one of them goes into the release notes; keep both lists in sync when the set
  changes.
- Error positions: the parser and lexer set `XPathException.setExpressionPosition` (offset, line, column in the
  expression) on every static error they raise through `_error`/`_syntax`/the lexer's error helper; a new static
  error must go through them. `UserFunction._invoke` attaches the innermost `xsl:function` to errors of its body
  (`XsltException.withFunctionFrame`; a plain `XPathException` is wrapped unlocated, so the caller still locates it,
  and the wrapping constructor copies the frame).
- Static Typing Feature (opt-in, `StaticContext.setStaticTyping`, XPath only, plan in `docs/PLAN.md`): after parsing,
  `XPathStaticAxes` (provably empty steps) and `XPathStaticTyping` (package `parser`) run inside the parser's stack
  guard. The inference keeps alternative item types (`StaticType`), is pessimistic (unknown is `item()*`, the context
  item `item()` unless `setContextItemStaticType`, a variable `item()*` unless `declareVariable (name, SeqType)`) and
  checks call arguments (function coercion for function types) and operands; nothing of it runs without the flag. A
  test that switches the flag on declares the context item type it relies on.
- Hosts that evaluate their own XPath against a stylesheet's declarations (Schematron) use
  `XsltExecutable.createStaticContext`/`createEvaluation`, never `Engine` directly; the start-up of a run lives in
  `XsltTransformer.initGlobalContextItem` and is shared by both. `CompiledXPath.evaluate` uses its own static context.
- Messages: `xsl:message` and failed `xsl:assert` go only through `Engine.addMessage`, which records an `XsltMessage`
  and calls the request's `IXsltMessageListener` at once (on the transform thread); mode warnings
  (`warning-on-no-match`/`-multiple-match`) go only to the listener (`Engine.addWarning`). `XsltTransformer.run`/
  `_runTo` attach the run's messages to the thrown error (`XsltException.getCollectedMessages`, a plain
  `XPathException` is wrapped; outer run before a nested `fn:transform`, which gets the caller's listener unless
  `enable-messages` is false). Compiler warnings go only to `XsltCompileOptions.setCompileWarningListener`
  (`IXsltCompileWarningListener`, `XsltCompileWarning`); the only one so far is the XPath 2.0 language check below.
- XPath 2.0 language check (S72): `StaticContext.setXPath20WarningListener`/`setXPath20Strict` are parse-time fields
  (not in `RunTimeKey`, their setters keep the run-time identity). `XPathParserImpl._checkXPath20` is called where
  each XPath 3.0/3.1 construct and each XSLT 3.0 pattern form is recognised (a new one gets a call), function calls
  by name and arity against `XPath20Functions` (F&O 1.0 second edition and XSLT 2.0, fn namespace; math/map/array
  always); the parser collects the warnings and `XPathParser._parseChecked` hands them to the listener after the
  stack guard, on the calling thread. XSLT: `CompileContext._setXPath20Check` sets the listener on the static contexts
  of elements with effective version 2.0 up to 3.0 when `XsltCompileOptions.isWarnOnNewerLanguage` and a compile
  warning listener are set; static expressions (`StylesheetLoader`), `xsl:evaluate` and nested `fn:transform` are
  not checked. Tests: `XPath20CheckTest`, `WarnOnNewerLanguageTest`.
- Tracing: `XsltTransformRequest.setTraceListener` (`IXsltTraceListener`, also JAXP `ATTR_TRACE_LISTENER`) is called
  only from `Engine._invokeRule`/`callTemplate` (template rules, named templates), `UserFunction._invoke` (function
  bodies), `XsltTransformer._runTraced` (start/end) and, if `isTraceInstructions ()` at engine creation, from
  `SequenceConstructor`/`ConditionalContent` (instructions) and, if `isTraceExpressions ()` at engine creation, from
  `Engine._isPatternMatch` (template rule match attempts), `XPathExpr.evaluate`/`evaluateBoolean` (every stylesheet
  expression; `XPathExpr` knows its attribute name from `CompileContext.compileExpression (el, attr, expr)`/
  `compileAvt (el, attr, text)`, `null` for a text value template) and `Engine._computeGlobal` (global variables).
  Their leave calls carry the steps in between (`Engine.getTraceStepCount`: execution budget plus XPath steps of the
  run). Every leave is in a `finally`. The hot paths test one field (`Engine.m_aTraceListener`,
  `getInstructionTraceListener ()`, `getExpressionTraceListener ()`) that is null by default; keep it that way. Nested
  `fn:transform` passes the listener on.
- JAXP adapter (`phoxtrot-xslt`, package `com.helger.phoxtrot.xslt.jaxp`): `PhoxtrotTransformerFactory`,
  `PhoxtrotTemplates` (wraps an `XsltExecutable`, thread-safe), `PhoxtrotTransformer`. Never register it in
  `META-INF/services/javax.xml.transform.TransformerFactory` (it would replace the JDK transformer of every
  application on the class path). Sources and DOM conversion go through `JaxpSources`, resources (include, import,
  `document()`, `unparsed-text()`) through `JaxpResourceResolver` (URIResolver first, called as JAXP specifies with the
  href as written and the base URI, `""` without one, from the `ResourceUri` every `IResourceResolver` method gets;
  then direct access to the absolute URI as `ACCESS_EXTERNAL_STYLESHEET` allows, a `jar:` URI only if its nested URI is
  allowed too; a refusing URIResolver gives XTSE0165 for modules (`StylesheetLoader`), FODC0002 for documents and
  FOUT1170 for text). Secure processing is on by default (`DEFAULT_SECURE_PROCESSING`, access attributes empty;
  switching it off sets them to `all`; the `-Dxslt30.jaxp=true` rerun switches it off). Secure processing also sets `XsltCompileOptions.setSecondaryResultsAllowed (false)`: an
  `xsl:result-document` with `href` is XTSE0010 in `ResultDocumentExtension._compile` (static, as Saxon); a nested
  `fn:transform` inherits it, also from a static expression (`StylesheetLoader._evaluateStatic` sets the options as
  the host of its dynamic context, which `XsltTransformHandler._getHost` reads). Every `XdmParser` of the adapter is created from `JaxpParserSettings` (external entities,
  `ACCESS_EXTERNAL_DTD` through `XdmParser.setAccessExternalDtd`, the entity resolver of the factory or transformer),
  also for stylesheets and sources; a new parse site in the adapter uses it. JAXP output properties become
  `XsltTransformRequest.outputOverrides ()`, applied by `XsltTransformer._withOverrides` through
  `OutputDefinition.getWithOverrides` to the definition the principal result is serialized with (also for the
  drain decision). `-Dxslt30.jaxp=true` reruns every XSLT30 case of a shape JAXP can express through the adapter
  and fails it with "harness" on any difference. `PhoxtrotTransformer.transform` sets the request's interrupt hook to
  the calling thread's interrupted state (sticky once the call ends interrupted), so a cancelled JAXP run on a worker
  thread stops too; compilation has no interrupt hook.
- W3C DOM bridge (`phoxtrot-xdm`, package `com.helger.phoxtrot.xdm.bridge`): `DomToXdm` feeds the DOM into
  `XdmTreeBuilder` as SAX events (numbered while built, shared names; `convertWithMapping` records the DOM node of
  every XDM node in a `DomNodeMapping`, around the builder events that flush buffered text), `XdmToDom` and
  `XdmToSax` write trees with namespace fixup (`NamespaceScope`). All three walk iteratively. `XdmDomView` is a
  read-only DOM over an XDM tree (`AbstractXdmDomNode` and one class per kind, `XdmDom*`): one DOM node per XDM node,
  kept per view in a map so DOM identity holds (`DomToXdm` relies on `==`); namespace declarations are `xmlns`
  attributes (over parentless namespace nodes); changes throw `NO_MODIFICATION_ALLOWED_ERR`; its walks are iterative
  too. The JDK DOM leaves entity reference nodes empty (`setExpandEntityReferences (false)`); tests that need their
  content use Xerces-J's DOM.
- XML name characters (5th edition): only `XmlNames` (`phoxtrot-xdm`), whose checks delegate to ph-commons
  `XmlNameChars` and which keeps the code point ranges for the regex classes; do not add another copy of the tables.
  XML whitespace (space, tab, CR, LF) checks, trimming and the XSD replace/collapse go through ph-commons
  `XmlWhitespace` (`XsdLexical` delegates to it); do not add private copies.
- `XdmMap` is a persistent hash trie and `XdmArray.append` shares a backing array; both stay immutable from the outside.
  Iterate with `entries ()`/`members ()` (views); `getAllEntries ()`/`getAllMembers ()` copy.
- `XdmMap.Builder.build` creates the trie of a map with at least `ONE_PASS_BUILD_MIN_SIZE` (16) entries in one pass
  (`XdmMap._buildRecursive`, grouped by the hash bits of each level, the shape `_assoc` gives) and inserts the entries
  of a smaller map one by one (the one-pass build allocates more for the small maps of JSON records); a change of the
  trie layout must change both. `JsonParser._string` returns a substring for a string that `_getPlainEnd` accepts (no
  backslash, only XML characters, with the escape option no U+007F to U+009F); a new rule in `_emit` must also be
  reflected there (`JsonParserPropertyTest`).
- `XdmSequence` keeps a single item in a field without an array (an item array has 0 or at least 2 entries).
  `XdmSequence.Builder` hands an exactly full buffer to the built sequence and copies it on the next change;
  `XdmSequence.ListBuilder` is the `List` to pass to code that fills one (axis navigation) instead of an `ArrayList`
  copied afterwards. `IExpr.LiteralExpr.sequence ()` is the sequence of the literal, built once.
  A sequence of zero or at least two items reads `m_aItems` from `m_nOffset` on: `subSequence` hands out a suffix of at
  least two items that keeps at least half of the array as a view on it (S77), anything else is copied; the single item
  and the item type mark share one field (24 bytes per instance). Code in `XdmSequence` that reads `m_aItems` adds the
  offset. `Builder.addAll` into an empty builder keeps the sequence itself (`m_aSharedSeq`) until the next change.
  Test: `XdmSequencePropertyTest`.
- `XdmAtomic` shares the `xs:integer` values -128 to 127 (`integer`, and `of` for `INTEGER` with a `BigInteger`):
  never tell atomic values apart by identity (a test that needs two equal instances uses a larger value).
- XSLT static contexts declare the locals one by one and the globals as one shared set
  (`StaticContext.declareSharedVariables`, `StylesheetCompiler.getGlobalVariableNameSnapshot`, copied again only after
  a global was added; the hidden own global is the excluded name); only a multi-package compilation still copies the
  names per expression. Never change the snapshot in place.
- Static calls: `FunctionCallSite` also keeps the literal arguments converted for the resolved `FunctionDef` (by
  identity) and the XPath 1.0 compatibility mode; a failed conversion is not kept, so its error comes at the call.
- QT3: `mvn verify -Pconformance -pl phoxtrot-xpath-conformance -am` (`-Dqt3.only=<set>` for one test set). Every failing
  case must be named in `phoxtrot-xpath-conformance/docs/accepted-failures/qt3.md` with a reason, or `QT3IT` fails. Compare
  fail lists (`phoxtrot-xpath-conformance/target/qt3-fails.txt`) by name, never by count. Only dependency skips (spec, normalisation
  form, the unclaimed features `fn-load-xquery-module` and `remote_http`, the absence of the claimed features `fn-transform-XSLT`/
  `fn-transform-XSLT30`) are skips; a case the harness cannot set up (missing environment, unreadable test file, no assertion, unknown
  assertion kind, a `param` that does not evaluate or match its `as`) fails as `harness:<reason>`. `error` passes on
  any error as FOTS says; `-Dqt3.strictCode=true` makes a wrong code fail, and the mismatches are listed in
  `target/qt3-code-mismatches.txt` either way.
- All harnesses: `not` passes only if its child was evaluated and is false (an error result, an expression that does
  not evaluate or a skipped child fail it); an accepted-failures file accepts only backticked names in a heading line or
  on a line that is nothing but a list of backticked names, never a name in prose.
- `docs/PERFORMANCE-GUIDELINES.md` (linked from README "Performance") tells users which shapes the fast paths cover;
  a change that adds, widens or removes a fast path updates it in the same change.
- Explain (`CompiledXPath.explain ()`, `XsltExecutable.explain ()`, `ExplainNode`; CLI `xpath explain`, `xslt explain`)
  must cost nothing at run time: every compiled node explains itself in its own virtual method
  (`AbstractCompiledExpr.explainContent`, called only through `ExplainContext.add`, depth-limited), `CompiledXsltPattern.explain`,
  `Mode.explain` (read from the built rule index), `CompiledStylesheet.explain`; no field or flag on an evaluation path
  and no explain data kept per compilation. A decision made at run time is computed again from the static context
  (`XPathEvaluator._getPredicateEvaluation`, `_isPositionRangePredicate`, the memo plan through the plan creator, the
  function through `FunctionLibrary.getFunction`, labelled built-in or by `IXPathFunction.getExplainKind ()`: `host`,
  `stylesheet` for `UserFunction`), never read from or written to a run cache; only the resolution cache
  of a call site may be filled (the memo plan creator does), with the value every evaluation fills it with. A new fast
  path gets its line in the explanation; `ExprPrinter` (package `ast`, internal) prints expressions back as XPath text
  (`XPathEvaluatorPropertyTest.testPrintedExpressionMeansTheSame`), and `testExplainChangesNothing` (xpath, xslt)
  guards the rule. Template bodies are closures without a tree to walk: their expressions are kept only with
  `XsltCompileOptions.setExplainBodies` (default off; `StylesheetCompiler._compileTemplate` and the function compile
  site collect them with the expression collectors, `CompiledStylesheet.addExplainBody`, a map that stays `null`
  otherwise), never read by a run. The streamability verdicts come from `StreamVerdicts` (streaming claim only).
- Keep `README.md` in sync like a wiki page: status figures, the module table and the setup sections are updated in the
  same change that makes them wrong.
- Schema documents are never read from the network. `IXdmSchemaProvider.compile (sources, bReadReferencedFiles)`
  controls the referenced documents (native: `XsdFileAccess.LOCAL_FILES`/`NONE`; JDK: `LocalSchemaResourceResolver`);
  `XsltCompileOptions.setReadLocalSchemaFiles` feeds it, and `SchemaImportCompiler._readLocation` reads a
  `schema-location` through the options' resolver when there is one.
  `XsdValidationOptions.setFollowSchemaLocationHints` is off by default (an untrusted instance must not choose files);
  with it, hints that name only documents of the compiled set (`XsdSchema.m_aLoadedDocs`, `isCompiledDocument`) cause
  no second compile, and a document the compile read is not read again;
  the W3C harnesses (`NativeXsdTestValidator`, `XsdBridgeDifferentialIT`) switch it on.
- Host schemas in validation: strict and lax validation (`ValidationRequest._validate`) take the top-level declaration
  of an element or attribute that the imported schemas lack from the host schema of its namespace
  (`XsltCompileOptions.hostSchemas`, `HostSchemaSets`: compiled per namespace on first use and kept for all runs; one
  that does not compile counts as none), which XSLT 3.0 section 25.4.1.1 allows ("may be located in other ways").
- Schema-awareness has one schema processor, the native validator (`XdmSchemaSupport` loads `XsdSchemaProvider` by
  name if `phoxtrot-xsd` is on the class path; `JdkSchemaProvider` is only used explicitly). Xerces-J is no runtime
  dependency: only the DOM tests of `phoxtrot-xdm` and the xsdtests baseline of `phoxtrot-xsd-conformance` use it.
- XSD, one name in several particles of a content model: they share their type, not {nillable}, the value constraint,
  block or identity constraints, and a child is governed by the declaration of the particle it matched.
  `ChildModel.m_aSplit` (`XsdDeclAttribution.splitNames`) holds the names for which that matters
  (`isInterchangeable`: a new property of `XsdElementDecl` that changes how a child is validated goes in there),
  `null` for nearly every model, where the lookup by name stays the answer. The children of such a name are followed
  through the model's automaton (`XsdDeclAttribution.attributeDecls`, `XsdExplain.buildAttributionNfa`, large
  bounds as loops) by `_validateChildren`, `_assessDeclaredChildren` and `XsdValidationRun.elementDeclOf` (the
  declaration of a node before its parent's content is validated, for identity constraints). A model the automaton
  is not built for (too large to unroll, open content) is decided by `XsdContentMatcher.attributedDecl`: the content
  matcher itself, once per candidate declaration with the child pinned to it, unique match or none; do not add another
  matcher for this. Test: `XsdDeclAttributionTest` (against the model with the particles renamed apart).
- XSD identity constraints (`XsdIdentityValidator`): a key field on an element whose declaration is nillable is
  cvc-identity-constraint.4.2.3 only where the governing declaration is certain (`_isFieldOnNillable`); an element
  field without element or character children takes the default or fixed value of its declaration
  (`XsdElementDecl.m_aValueConstraintScope` reads a QName in it); a nilled field gives no value (1.1: the target
  leaves the qualified node set; 1.0: go-xslt's reading, a value that equals nothing, `ETupleState.NILLED`).
  A nilled element is still checked for an abstract type, its attributes, its 1.1 assertions (empty `$value`) and the
  identity constraints of its declaration; only content and value checks are waived.
  go-xslt's own XSD conformance cases are copied to `phoxtrot-xsd/src/test/resources/go-xslt-local` and run by
  `XsdGoXsltLocalCasesTest` (every case must pass); the rule cases of go-xslt's tables that phoxtrot once got wrong
  are in `go-xslt-rules` (`cases.txt`, `XsdGoXsltRuleCasesTest`).
- XSD value constraints and white space (both versions): white space is character content, so an element with only
  white space takes no default or fixed value, empty content and a nilled element admit none, and a fixed mixed
  value is compared as written (`hasValueConstraintContent`, `_elementHasAnyText`). Which {content type} is empty
  follows the XML mapping (`XsdComponentChecks.isEmptyContentType`, by how the model is written: a reference to an
  empty group, `XsdParticle.m_bGroupRef`, is element-only). The value a constraint supplies goes into `$value` and
  as a text node into the assertion tree (`XsdValidationRun.noteSuppliedText`, recorded and emptied like the
  assertion types); with xsi:type it must be a valid default for that type (cvc-elt.5.1.1, `_isValidDefaultFor`).
- XSD wildcards: `XsdWildcard.admits`/`matches` is the one answer to what a wildcard admits, also for a union of
  parts (attribute wildcards gathered by extension, 1.1 section 3.10.6.3; `##defined` excludes only where every part
  has it). `XsdRestrictionChecker.nsSubset (a, b, version)` decides Wildcard Subset by the namespaces either names plus
  the absent one and an unnamed one (1.0: two `##other` only with the same target namespace).
  `XsdWildcardAlgebraPropertyTest` checks subset, intersection and overlap against the names admitted.
  `XsdSchemaView.getType` resolves the built-ins through `XsdCompiler.builtinSimpleType`, as `resolveType` does
  (lists, xs:anySimpleType, no xs:untypedAtomic, no 1.1-only type in a 1.0 schema).
- XSD attributes: only `xsi:type`, `xsi:nil`, `xsi:schemaLocation` and `xsi:noNamespaceSchemaLocation` need neither
  an attribute use nor a wildcard (`XsdAttributeValidator.isExemptAttribute`, also for simple-typed elements); every
  `xml:*` attribute needs a use or a wildcard, under 1.0 and 1.1.
- XSD: the native validator (`phoxtrot-xsd`) does XSD 1.0 and 1.1; `XsdSchemaProvider` (schema-aware XPath/XSLT) compiles as
  1.1. Every `XsdSimpleTypeValidator` entry point takes the schema's `EXsdVersion`; lexical rules that differ between the
  versions (`+INF`, year 0000) belong in `checkPrimitiveLexical`, so list items, union members and facet values get
  them too. Value equality (enumeration, fixed values) goes through `XsdSimpleTypeValidator._valuesEqualRecursive`
  and `XsdValueCompare.isEqual` (first accepting union member, never lexical except for patterns; date/time with
  and without timezone never equal; QName/NOTATION as expanded names where both sides have a node: the instance node
  and `XsdFacetSet.m_aEnumScope`, the namespaces of each enumeration facet); `compare` is for the ordered facets only.
  Fixed values of declarations against each other (au-props-correct.2, restrictions, redefined attribute groups,
  element restrictions) go through `XsdSimpleTypeValidator.sameFixed` (values of the declared type, collapsed text
  only without one), and a fixed bound may be repeated in another lexical form of the same value. `XsdNativeIT` gates both versions (`phoxtrot-xsd-conformance/target/xsd-native-fails.txt`, `xsd-native11-fails.txt`).
- XSD content models: under 1.1 a child sequence also needs a validation-path (Structures 1.1 section 3.8.4.2,
  `XsdInstanceValidator._hasValidationPath`, models with element and wildcard particles and without open content):
  element edges beat wildcard edges in `XsdExplain.hasValidationPath`. A particle with maxOccurs="0" is no
  component: choices never become emptiable through it (`XsdContentMatcher`, `XsdBigMatch`, `XsdUpa._nullableSeen`,
  `XsdExplain`).
- XSD: `XsdSchema.validateNode`/`assessNode` validate a parsed `IXdmNode` (document: from its document element;
  element: the validation root, error paths and `XsdNodeType` positions from the root of its tree) with the result of
  its text (`XsdSchemaPropertyTest.testValidateNodeMatchesText*`, `XsdValidateNodeTest`); lines only if the tree has
  locations, otherwise 0 and the errors in the order found (the collector sorts by position). They never write to the
  caller's tree: `XsdInstanceValidator._getReadableNode` validates a tree that is not numbered
  (`IXdmNode.isDocumentOrderAssigned`) as a numbered copy (`XsdNodes.copyTreeOf`, which copies every node property the
  validator can read; a new one it reads must be copied there too), because the validation reads document order. The
  hints resolve against the directory of the root's base URI (`file:` only). `-Dxsd.validateNode=true` makes
  `NativeXsdTestValidator` (XsdNativeIT) also validate every instance as a tree and fail a differing case with "harness".
- XSD: `XsdSchema.assessText` exposes the governing types the validator records (`XsdValidationRun.noteNodeType`,
  otherwise only used by `XsdBridge`) as `XsdNodeType` (0-based element-only position path + attribute name + view).
  It is the public API XMLPerm (`../xmlperm`) uses to derive facets per instance node - keep it stable.
  A run claims the version tokens of `XsdSuiteRules.getClaimedTokens` (the version, and for 1.1 the CTA XPath subset of
  the validator: the native one claims `full-xpath-in-CTA`); a queried schema test whose compilation crashes counts as
  queried, not as fail. Identity-constraint selectors and fields are walked on the tree by `XsdIdentityPath` (parsed at
  compile time); the compiled XPath of the constraint is only evaluated for a form it does not parse. A keyref also
  sees the key tables of descendants handed up to its element (1.1 section 3.11.5: recorded by
  `XsdValidationRun.recordKeyTable` only while a keyref of that name is open, `XsdIdentityValidator.checkKeyref`);
  absent attributes with a default or fixed value count in fields (`_absentAttrDefaults`); key values compare by value
  (`_fieldKeyValueRecursive`: union by first accepting member, a list of one item equals the item, 0 = -0).
  `XsdValidationRun.elementTypeOf` applies the 1.1 type alternatives. The types that
  XSD 1.1 assertions read (`XsdValidationRun.annotateAssertType`/`getAssertType`) are emptied whenever no element with
  assertions is open (`enterAssertedElement`/`leaveComplexElement` around `_validateComplexContent` and, for a nilled element, around
  its attribute assessment and assertions in `_assessNilledComplex`): a new reader may
  only read them for the subtree of an open asserted element.
- XSD schema compilation: a chameleon document (included without a target namespace) is rewritten per adopting
  namespace before compiling (`XsdDocumentCollector.adoptNamespace`: `targetNamespace`, a fresh prefix for the QName
  attributes of `CHAMELEON_QNAME_ATTRS`, one copy per namespace), so the compiler has no chameleon special cases.
  xs:redefine is applied right after the original component is built (`XsdCompiler._applyRedefinitionsOf`; the build
  orders include what the redefinitions depend on), so later components and value checks see the redefined one.
  Facet values (enumeration, bounds) are values of the base type with all its facets
  (`XsdSimpleTypeParser._checkFacetLiterals`, through `restrictSimple`, which simple content restrictions use too);
  value constraints of elements whose type is no simple type, and the inline simple types of simple content
  restrictions, are checked once every type is complete (`XsdCompiler._checkElementValues`).
  The parser drops `maxOccurs="0"` particles from model groups (3.9.2), so no matcher, automaton or check needs its own
  guard for them inside a group. A built-in type reference is `XsdSimpleType.isBuiltinReference` (no second copy of
  the test); a union is substitutable by its members only without facets or assertions on it or a union it restricts
  (`hasUnionFacets`). XSD 1.1 allows circular attribute group references: `XsdComponentChecks.checkAttrGroupCycles`
  returns the graph and `closeAttrGroups` gives every group of a circle the uses of all groups it reaches. Fixed and
  default values keep the namespaces in scope where they are written (`m_aValueConstraintScope` of element and
  attribute declarations and attribute uses), so QName/NOTATION values compare as expanded names.
- XSD 1.1 restriction by what the content models match (Content Type Restricts, 3.4.6.4): `XsdContentSubset` (go-xslt
  `modelsubset.go`) reads both models side by side through `XsdExplain.buildSubsetNfa` (the exact position
  automaton, xs:all as an automaton over the member counts, at most `SUBSET_MAX_STATES` states) along the
  validation-path (`XsdExplain.stepValidationPath`, shared with `hasValidationPath`), with open content, over an
  alphabet that stands for all names. YES/NO/UNKNOWN; UNKNOWN (limits: 400 names, 4000 pairs, 60000 steps, 20M state
  visits, an automaton that cannot be built, an open clause 2 binding) falls back to the particle comparison of
  `XsdRestrictionChecker`, as does the particlesK006 exception. Used by `XsdComponentChecks.checkAllRestrictions`
  (1.1, base not xs:anyType; NO names the refused children) and `_checkOpenContentDerivation` (YES is valid).
- XSD simple types carry a `ValidationCache` (primitive, effective whiteSpace, `acceptsEveryString`, `idLike`,
  `primitiveLexical`, the bounding facets cast once as `XsdFacetValidator.BoundValues`), filled by
  `XsdCompiler._createValidationCaches` at the end of `compile` and never written afterwards; a type without one
  (created later, `ABSENT`, `ERROR`) takes the general path. `acceptsEveryString`
  (`XsdSimpleTypeValidator.isEveryStringAccepted`) must mirror `_checkAtomicRecursive`: a new check in that walk that
  can reject a string-family value must also exclude the type there. `validateIn` returns at once for such a type;
  `XsdValidationCachePropertyTest` compares with a compilation whose caches are removed. `checkPrimitiveLexical`
  decides the common `xs:date`/`xs:dateTime` forms with `XsdLexScan.getDateLexFast` (after the 1.0 year-0000 check,
  verdict of the cast; `XsdDateLexFastPropertyTest`). `annotateAssertType` records nothing while no asserted element
  is open. Instance white space (element-only, empty, nilled content) is XML white space only (`XmlWhitespace`).
  Union member loops (`_checkUnionRecursive`, `_firstMember`, `XsdTypeDefinition.acceptingMember`,
  `XsdValidationRun._noteIDValues`) skip a member that `XsdSimpleTypeValidator.isLexicallyRefused` refuses (atomic
  up to its primitive, lexical outside it) without the exception of its validation; it must only answer `true` where
  `_checkAtomicRecursive` refuses (`testUnionMembersMatchGeneralPath`).
- Streaming (plan: `docs/PLAN.md`, "Streaming"): `-Dxslt30.streaming=true` claims it in the XSLT30 harness (out dir
  `phoxtrot-xslt-conformance/target/streaming`, accepted file `xslt30-streaming.md`); with `-Dxslt30.schemaAware=true` as well
  it writes to `target/schema-aware-streaming` and is no gate (`checkAccepted` off by default). The engine switches are
  `XsltCompileOptions.setStreamingClaim` (default off; `system-property('xsl:supports-streaming')`, the analysis runs
  and records `StreamVerdicts`, streamed execution and the run-time streaming rules), `setEnforceStreamability`
  (XTSE3430/XTSE3155 binding: `com.helger.phoxtrot.xslt.stream.XsltStreamability` checks the stylesheet tree at the end of
  compilation, reading the operands from the `StreamabilityIndex` the compiler fills only then) and
  `XsltTransformRequest.setSourceStreamed` (declaration only) / `setStreamedSourceUri` (read the principal source as a
  stream). The default run must keep claiming no streaming. Streamed execution: `com.helger.phoxtrot.xdm.XdmStreamReader`
  (StAX, nodes numbered as created, `drop`/`skipSubtree`; it decodes an encoding with a Java name such as `UTF8`
  itself, with replacement as the SAX parser does, since StAX knows only the IANA names), `IResourceResolver.openDocumentStream`, and in
  `com.helger.phoxtrot.xslt.stream` `StreamPlanner` (shape), `StreamConsumer` (the streamed branch of for-each,
  apply-templates, copy-of, iterate, for-each-group, fork; created with an `IStreamHandlerFactory`), `StreamRecordPath`
  (child steps, motionless boolean predicates), `StreamedRun` (the driver: several paths in one pass, records retained
  by a handler with their ancestors until `release`, `startPull`/`nextRecord` for a streamed `xsl:merge-source`);
  accumulators via `AccumulatorExtension.startStreamed`. A streamed document has `XdmDocumentNode.isStreamed ()`:
  never answer a whole-document question from it. Tests tell streamed from buffered runs with
  `StreamedRun.getStreamedCount (<instruction>)`. The memory test is `StreamedMemoryTest` (forked JVM, `-Xmx32m`,
  `-Dstreamed.memory.records=<n>`, one stylesheet per streamed construct).
- Whitespace stripping per package (XSLT 3.0 section 4.4): `xsl:strip-space`/`xsl:preserve-space` are compiled per
  package unit (`StylesheetCompiler._getSpaceRulesFor`, before the package function scopes are built). A used package
  whose rules strip differently from those of the principal package (`SpaceRules.isSameStripping`) gets a
  `DocumentScope` (its rules and a run cache scope) and its own `fn:doc`, `fn:doc-available`, `fn:collection`
  (`FnResource.registerDocumentFunctions`) and `document()` (`XsltFunctions.registerDocumentScope`) in its package
  function library, so the calls written in it read through `Engine.getDocumentResolver (scope)` and keep their
  documents under their own run cache keys; `xsl:source-document` takes the scope of its package
  (`CompiledStylesheet.getDocumentScope`). A single-package compilation and packages with the same rules register
  nothing and keep the principal path. The nodes of a collection are stripped like documents. `xsl:evaluate`
  (sections 4.4 and 10.4.2) reads with the rules of its package too: `EvaluateExtension` builds a child of its
  dynamic-expression library per `DocumentScope` with `XsltFunctions.registerScopedResourceFunctions` (`fn:doc`, `fn:doc-available`,
  `fn:collection`).
- `xsl:evaluate` static context (section 10.4.1): no XSLT-defined function of appendix G.2 in the fn namespace
  (`EvaluateExtension.EXCLUDED_FUNCTIONS`: `key`, `document`, `current*`, `accumulator-*`, `copy-of`, `snapshot`,
  `stream-available`, `system-property`, ...; a call is XTDE3160, W3C cases evaluate-007/047, system-property-022);
  `collation-key`, `json-to-xml` and `xml-to-json` stay, F&O 3.1 defines them too. A new XSLT function in the fn
  namespace goes into that list unless F&O 3.1 defines it.
- Extension functions: `XsltExtensionRegistry.registerFunctions` contributors registered while the registry is built
  (`XsltFunctions.registerRuntime`, the default extensions) go only into the stylesheet library; later (user)
  contributors also into the library of the static expressions (`contributeUserFunctions`, called by the
  `StylesheetLoader` constructor). A new XSLT function that XSLT 3.0 section 9.7 excludes from static expressions is
  registered from a default extension, never later. Contributors of one compilation
  (`XsltCompileOptions.functionContributors`, JAXP `ATTR_FUNCTION_CONTRIBUTOR`) are called after the global ones at
  the same two places (`StylesheetCompiler`, `StylesheetLoader`) and passed on to a nested `fn:transform`
  (`XsltTransformHandler._createCompileOptions`); a new library of a compilation gets them too.
- EXSLT - Common: the core functions `exsl:node-set` and `exsl:object-type` (`com.helger.phoxtrot.xslt.fn.ExsltCommon`,
  registered with the static XSLT functions, so `function-available` sees them); no other EXSLT module and no
  `exsl:document`.
- Backwards compatibility (XSLT 3.0 sections 3.9 and 27.4, the XSLT 1.0 compatibility feature): the engine switch is
  `XsltCompileOptions.setBackwardsCompatibleClaim` (default on, `DEFAULT_BACKWARDS_COMPATIBLE_CLAIM`; the XSLT30 harness sets it explicitly in both directions; JAXP attribute
  `PhoxtrotTransformerFactory.ATTR_BACKWARDS_COMPATIBLE`; a nested `fn:transform` inherits it;
  `system-property('xsl:supports-backwards-compatibility')` follows it via `XsltFunctions.registerClaims`). An element
  whose effective version (`XslElement.getEffectiveVersion`, the version of xsl:output itself does not count) is below
  2.0 (`XslElement.isXslt10Version`: every value below 2.0 counts as 1.0, 2.0 up to 3.0 as 3.0) is processed with
  XSLT 1.0 behaviour only with the claim (`StylesheetCompiler`/`CompileContext.isXslt10Behaviour`). Without it,
  `CoreInstructions.compileInstruction` compiles such an instruction (its static errors stay static) and replaces it by
  one that raises XTDE0160 when evaluated; the outermost element counts like any other. With it,
  `CompileContext.createStaticContext` turns on XPath 1.0 compatibility mode and binds unknown functions outside the
  `fn` namespace to the fallback error function (`StaticContext.setUnknownFunctionErrorCode ("XTDE1425")`), except for
  text value templates; the XSLT rules are in `Avt` (first item), `NodeInstructions._compileValueOf`,
  `NumberInstruction` (NaN), `SortKeyDef`, `Engine` keys (`KeyDefinition.isXslt10`, string comparison), the XTSE0680
  check, `XsltTransformer._detectMethod` (no default xhtml) and `XsltStreamability._instr` (roaming and free-ranging).
  The XPath 1.0 operator semantics stay in `XPathOperators`/`AtomicComparator`/`SequenceTypeMatcher`. The argument
  conversions of the mode (XPath 3.1 section 3.1.5.2: first item, `fn:string` for `xs:string`/`xs:string?`, `fn:number`
  for `xs:double`/`xs:double?` only, never for `xs:numeric`) apply only to static calls of functions whose
  `IXPathFunction.isXPath10ArgumentConversion` is true (`XPathOperators.isXPath10StaticCall`; stylesheet functions answer
  false, XSLT 3.0 section 10.3.2), never to dynamic calls, partial application, implicit calls (`fn:for-each`) or results
  (`XPathEvaluator.callFunction`); every XSLT conversion to a declared type (variables, parameters, template, function
  and accumulator results) calls `SequenceTypeMatcher.convert (..., false)` (XSLT 3.0 section 5.2). XSLT30 harness:
  `-Dxslt30.backwardsCompatible=true` (out dir `phoxtrot-xslt-conformance/target/backwards`, accepted file
  `xslt30-backwards.md`; together with another claim it writes to `<that dir>-backwards` and is no gate). The default
  run must keep claiming no backwards compatibility. QT3 sets XPath 1.0 compatibility mode per case for
  `feature xpath-1.0-compatibility` (`QT3CaseRunner`); there is no switch for it.
- Output to a stream (streaming plan S5): `XsltExecutable.transform (request, OutputStream|Writer)` writes the principal
  result instead of returning it (same characters as `principalSerialized ()`). Where the unnamed xsl:output allows it
  (`XsltTransformer._createDrain`: not schema-aware, explicit method, no xsl:result-document anywhere, a tree,
  `XdmIncrementalSerializer.isSupported`) the result is written while it is built: `com.helger.phoxtrot.xslt.runtime.ResultDrain`
  tracks the elements under construction (each with its own `ContentOutput`) and writes and detaches what can no longer
  change. An element whose start tag depends on its children (a `head` that gets the Content-Type `meta` element of
  include-content-type, `XdmIncrementalSerializer.isWrittenWhole`, `IResultDrainSink.isWrittenWhole`) is never
  committed: its content stays a plain tree and it is written as a whole with the children of its parent.
  Element constructors must create their content output with `ContentOutput.createFor` (pass `false` when the
  instruction changes the content after adding it, as inherit-namespaces="no" and validation do); a temporary output
  (`BufferedOutput`, variables) is never drained. `ResultDrain.getDrainedRunCount ()` tells tests which path ran;
  `-Dxslt30.writeTo=true` reruns every XSLT30 case through the writer and through SAX and fails it with "harness" on
  any difference. The drain writes through an `IResultDrainSink`: the incremental serializer, or for
  `XsltExecutable.transform (request, ContentHandler, LexicalHandler)` (JAXP `SAXResult`) `SaxResultSink` over
  `XdmSaxWriter` (`phoxtrot-xdm`, the events of `XdmToSax.emit`, which uses it; drain conditions in
  `XsltTransformer._createSaxDrain`: not schema-aware, no xsl:result-document, a tree, method and serialization
  parameters do not matter, no html checks, namespace fixup as for xml). A handler's `SAXException` leaves the engine
  as `SaxResultSink.HandlerException` (no `xsl:try` catches it) and is thrown unwrapped by `XsltTransformer.runTo`;
  the fallback emits the finished tree with `XdmToSax.emit`.
- Serializer (`phoxtrot-xpath`, package `serialize`): `MarkupWriter` decides once per serialization whether it takes the
  plain path (xml method, no character map, normalisation none, no cdata-section-elements, no suppress-indentation, no
  indent; `isPlain`). `_writePlainStartTag` writes the start tags below the top level in place and gives the start tag
  back to `_writeStartTag` (buffer truncated, bindings unwound) whenever the element or an attribute name would need a
  declaration or a chosen prefix; it must keep writing exactly the characters of the general path
  (`XdmSerializerPropertyTest.testPlainPathMatchesGeneral*`, which forces the general path with an unused
  suppress-indentation name). A new parameter or per-element rule that the general path applies must exclude the plain
  path or be applied there too. SERE0006 (Serialization 3.1 section 5.1.1) is decided by `_isXmlChar` (Char of the
  version, every construct) and `_isLiteralXmlChar` (comments, PIs, disable-output-escaping text: with XML 1.1
  every RestrictedChar is SERE0006 there). SERE0008 for a name outside the encoding is `MarkupWriter._checkName`
  (both paths). The checks of the parameters and of the normalised sequence (doctype-public PubidChar SEPM0016,
  SEPM0004 for text or more than one element with standalone or doctype-system) are in `XdmSerializer`
  (`checkParams`, `_checkDocumentEntity`), shared by `fn:serialize` and XSLT; so are the html content checks
  (SERE0015 in `_writeLeaf`, SERE0014 below HTML5 in `_writeText` and attribute values, `_checkHtmlC1`), raised while
  writing on every path, without a walk over the tree; `SerializationChecks` (`phoxtrot-xslt`) keeps only SESU0013. `JsonWriter` writes strings in runs
  (`AS_IS` table, `OutputCharset.canEncodeAll`) and checks duplicate names linearly up to
  `MAX_LINEAR_DUPLICATE_CHECK` members (`JsonWriterPropertyTest` against the per-code-point form).
- Early exit (XPath 3.1 section 2.3.4): where only existence or the effective boolean value matters (`fn:exists`,
  `fn:empty`, `fn:boolean`, `fn:not` resolved to their built-in implementation, `and`/`or`, `if`, `satisfies`,
  predicates, `XPathEvaluator.evaluateEffectiveBooleanValue`), paths ending in an axis step and filter expressions
  stop at the first decisive item; only the last predicate of the last step is short-circuited. A path without start
  expression whose steps after the first take the child, attribute or self axis (no filter step, no unfused
  `descendant-or-self::node()`) is walked depth-first (`PathNode._existsDepthFirst`, iterative): these axes give
  distinct nodes for distinct context nodes, so the walk needs no sort or deduplication; do not admit an axis that can
  give the same node twice (descendant, ancestor, following, ...), the walk would repeat work. Predicates of a step
  that `ExprWalker.isFocusFreeBoolean` accepts are tested on each node the walk visits, others on the whole step
  result per context node. A single step from the context item starts from that node without a sequence, and a
  last attribute or child step without predicates is answered from the attributes or children without collecting
  them (`_selectsFromNode`, as `_isExistencePredicateTrue` for `[@a]`/`[a]`). Any other shape falls
  back to the complete evaluation. `and`/`or` operands stay left to right. A path whose last child/descendant step
  names an element the document's index does not contain is empty without evaluating its prefix
  (`XPathEvaluator._isEmptyByNameIndex`, the name decided once per path in `PathNode`, also in the complete evaluation), but only for prefixes that cannot raise an
  error (axis steps without predicates, unions of such paths, a node as context item in a tree with a document root).
  A last descendant step builds the index (its evaluation would); a last child step only uses it through
  `XdmDocumentNode.getElementsByNameWhenRepeated` (built after node count / 4 calls without it, rent or buy), so a
  single pass never pays for indexing the document. Do not make the child case build the index directly.
- Focus-independent predicates: a predicate that `ExprWalker.isFocusIndependent` accepts (no context item, no path
  other than `$x/a/@b`, no function items, only the listed built-in functions, each resolving to the implementation of
  `FunctionLibrary.getDefault ()`) is evaluated once per step or filter application with two or more candidates
  (`XPathEvaluator._applyPredicate`, `_findPassing`): a number selects that position, anything else all or none.
  The list fails closed; add a function to it only if it reads neither the focus nor anything that changes within a run.
- Loop-invariant calls and filters (`CallMemo`): a static call of a built-in function that
  `ExprWalker.isDeterminedByContextItem` accepts (all calls inside resolving to the default implementation) and that
  has an argument with work, and a filter expression (`FilterNode`) it accepts with a predicate that is no literal, is
  kept per run (`DynamicContext.getRunMemo`, by expression identity) with the static context and the identity tokens
  of the bindings of all variables it references (`DynamicContext.getVariableToken`); one that reads the focus only at
  the focus of the innermost `for`/`some`/`every` (`DynamicContext.get/setLoopFocus`, set by the `for` and quantified
  expression nodes of `XPathEvaluator`). Whether it reads the focus is decided by `ExprWalker.isOuterFocusIndependent`:
  the predicates of a filter (and the steps after a start expression) read the focus of their items, so
  `count($all[@name])` and `$all[@name = $last]` in an XSLT loop are kept once while their variables keep their
  bindings; `position()` and `last()` are allowed only in such predicates (`ExprWalker.isFilterDeterminedByContextItem`,
  `(//item)[last()]` is kept per root), never as an argument of a kept call. Errors are not kept. The plan is kept per function library state in a `MemoPlanHolder` (of the
  `FunctionCallSite`, `getMemoPlan`, like the resolution, or of the `FilterNode`); the variables and their slots are
  resolved when the node is compiled (`CallMemo.Variables`, no lookup by name per evaluation). After
  `CallMemo.MAX_MISSES` evaluations in a row that miss (a hit ends the row), an expression is evaluated without the
  memo for the rest of the run (`isMemoStopped`). A static call of a pure host function
  (`IXPathFunction.isDeterministic`, `CallMemo.isPureHostCall`) is kept too, also with literal arguments only (no
  variables, so a hit on every evaluation after the first), and counts as reading no focus (the `aPureCallFilter` of
  the `ExprWalker` checks); so does a focus-independent predicate with such a call. Stylesheet functions are pure if
  `compile.FunctionPurity` says so (decided once at the end of compilation over the body structure, the expressions
  collected while the body is compiled (`StylesheetCompiler.noteCompiledExpression`) and the calls in them; fails
  closed: only `xsl:sequence`, `xsl:variable` with `select`, `xsl:choose`/`when`/`otherwise`, `xsl:if`, listed
  built-ins or other pure functions, no recursion). Kept calls are not traced and count no steps, as with
  `cache="yes"`. Add a function to the lists of
  `ExprWalker` only if it reads nothing that changes within a run. A test that counts steps or evaluations of a
  filter over unchanged variables must make it ineligible (`position()` in a predicate).
- Candidate predicates: an `and` of `=`/`eq` comparisons of something read from the candidate (`name()`,
  `local-name()`, `namespace-uri()`, `string()`/`string(.)`/`string(@a)`, all built-in; `.`, `@a`, and for `=` only a
  child `a`; exact names, no predicates) with an expression of the same value for every candidate (focus-independent,
  `current()` or a name accessor of it; the XSLT `current()` is recognised by identity, `FnContext.XSLT_CURRENT`, so
  register no other) is tested by `XPathEvaluator._isCandidatePredicateTrue` under the codepoint collation: the value
  is evaluated when the first candidate reaches it, then names or string values are compared as strings; anything else
  (no node, a typed node (schema type or type annotation), for names a value that is no string or untypedAtomic against
  `namespace-uri()`, for the others a value other than exactly xs:string/xs:untypedAtomic, several atoms for `eq`) goes
  through the generic comparison. An existence predicate `[@a]`/`[a]` looks at the attributes or children directly
  (`_isExistencePredicateTrue`). Differential tests: `CandidatePredicateTest`, `NamePredicateTest`,
  `XPathEvaluatorPropertyTest.testStringPredicates`; benchmark group `filter`. `fn:path` keeps the sibling positions
  of parents with at least 16 children in the run cache (`FnAccessor.SiblingPositions`, weak by child, used only while
  the parent has the same child count).
- Position predicates: a comparison of the built-in `fn:position()` (the call found in the `ComparisonNode`
  constructor, the built-in checked at run time) with a focus-independent operand keeps one range of positions
  (`XPathEvaluator._getPositionRange`, used by `_applyPredicate`/`_findPassing`): an ordering operator (general or
  value) with only numeric values, whose result for a growing integer changes at most once (the operand is evaluated
  once with the focus of the first item, the bound found by a binary search with the comparison as written), and a
  general `=` with a range (`position() = $a to $b`, not in XPath 1.0 compatibility mode). Anything else (other value
  types, several values for a value comparison, `eq`, `!=`, an ordering against a range) is evaluated per item.
  Tests: `PositionPredicateTest`, `XPathEvaluatorPropertyTest.testPositionPredicates`; benchmark group `recursion`.
- Item type marks: `XdmSequence.getWithItemTypeMark` gives a sequence with the same items (sharing the array) that
  carries an item type all its items match; `subSequence` keeps it (so do the position predicates, `tail` and
  `subsequence`). `SequenceTypeMatcher` sets it when a node sequence passes a node kind test whose match depends only
  on kind and name (`_isMarkable`) and skips the item check for an equal item type, so a recursion over
  `$params[position() > 1]` checks its parameter once. A converted value is therefore not always the same instance:
  never take identity for "unchanged". Mark only for item types whose match depends on nothing but the item.
- Quantified comparisons: `some $v in S satisfies $v op E` (or `E op $v`) with one untyped binding, a general
  comparison and an E that does not reference `$v` (`ExprWalker.getFreeVariables`) is evaluated by
  `XPathEvaluator.QuantifiedNode` without the loop (not in XPath 1.0 compatibility mode): S first (empty: false, E not
  evaluated), E once, then one general comparison of S with E; for `E op $v` one comparison per item of S, so that the
  pairs of atoms come in the order of the loop and the same pair decides or raises the error; `E = $v` first asks the
  equality index (below), which answers only where no pair can raise an error. Test:
  `QuantifiedComparisonTest` (against the same test with `and true()`).
- Equality index: a general `=` against a sequence of at least `XPathOperators.EQUALITY_INDEX_MIN_SIZE` (64) items
  is answered from a hash set of it (`XPathOperators.getIndexedEquality`, run cache `EqualityIndexes`, by sequence
  identity) for one typed atomic value (numbers, strings) or for strings, untyped values and untyped nodes against only
  xs:string/xs:untypedAtomic items, with the codepoint collation and outside XPath 1.0 compatibility mode. A sequence
  gets its index on its second comparison in a run (a bounded ring remembers those seen once), so a sequence built
  per comparison is never indexed or kept; an atomisation error gives no index. It may only answer where no pair of
  atoms can raise an error. Test: `EqualityIndexTest` (against the same comparison made once per run).
- String comparisons with literals: `ComparisonNode` decides a general `=`/`!=` of which one operand is a literal or
  constant sequence of only xs:string items by comparing strings, when every item of the other operand is exactly
  xs:string, xs:untypedAtomic or an untyped node (its string value), under the codepoint default collation and not in
  XPath 1.0 compatibility mode; any other value (numbers, xs:anyURI, xs:token and other subtypes, typed nodes) is
  compared generically with the operand already evaluated. Test: `XPathEvaluatorPropertyTest.testLiteralStringComparison`
  (against the literal as `(L)[true()]`).
  Since S77 also without a literal: a general `=`/`!=` whose evaluated operands are one xs:string, xs:untypedAtomic or
  untyped node against only such items compares strings (`ComparisonNode._trySingleStringComparison`, same conditions;
  `=` against at least `EQUALITY_INDEX_MIN_SIZE` items is left to the equality index). Test: `SingleStringComparisonTest`.
- Aggregates of untyped values (S77): a static call of the built-in `fn:sum`/`avg`/`min`/`max` of arity 1 (by identity,
  `FnNumeric.SUM`/`AVG`/`MIN`/`MAX`) whose argument is only untyped document, element, attribute and text nodes and
  xs:untypedAtomic values (`FnNumeric.isUntypedAggregateInput`) is answered by `FnNumeric.getUntypedAggregate` from the
  strings (`FunctionCallNode._evalAggregate`, inside `enterCall`), with the general path's order of additions, first of
  equal extremes, NaN and number of interruption checks; a string that is no double falls back to the implementation.
  Dynamic calls take the general path. Test: `UntypedAggregateTest`.
- `generate-id` comparisons: `ComparisonNode` answers `=`, `!=`, `eq` and `ne` of two static calls of the built-in
  `fn:generate-id` (recognised by identity, `FnAccessor.GENERATE_ID`) under the codepoint collation by comparing the
  nodes, with the errors of the calls (left first), and creates no identifier; the identifiers a run gives out
  therefore depend on the calls that are really made (they are implementation-dependent anyway).
- `and`/`or` (S76): a chain of one operator is one `XPathEvaluator.LogicalNode` with all operands (flattened
  iteratively at compile time, `BinaryNode` is arithmetic only), answered by `tryEarlyEbv` without a boolean sequence;
  `FunctionCallNode.tryEarlyEbv` does the same for `not`/`boolean`/`exists`/`empty` where `evaluate` would take
  `_tryExistenceCall`. An `or` with at least `LogicalNode.MIN_DISPATCH_OPERANDS` operands that start with
  `self::N`/`parent::N` (exact element name, predicates allowed, also as the first operand of an `and`,
  `_getNameGuard`) evaluates, for a node as context item, only the operands of the names of the node and its parent
  and the others, in source order (skipped operands are false without error); any other context item takes all
  operands. A last `self::`/`parent::` step of an existence check is tested on its one node directly
  (`_selectsFromNode`, predicates in one focus of position 1 and size 1). Tests:
  `XPathEvaluatorPropertyTest.testNameDispatchedDisjunction`/`testSelfAndParentSteps` (against the steps as filter
  expressions); benchmark cases `schematron`/`scope-*`.
- A preceding or following step with an exact element name takes its nodes from the document's name index
  (`AxisNavigator.collectNamedPrecedingOrFollowing`: the elements whose subtree ends before the node starts, or that
  start after its subtree ends; an attribute as for its element, its following nodes from its own order on; built on
  demand, as walking the axis visits most of the document anyway); a namespace node, a tree that is not numbered or a
  streamed one walk the axis. For the early exit (`exists`, `empty`, predicates) a sibling, ancestor, preceding or
  following step with focus-free predicates (`CompiledStep.m_bFocusFreePredicates`) walks the axis (named
  preceding/following: the index entries from the node on, `AxisNavigator.findNamedOnPrecedingOrFollowing`) only to
  the first node that passes test and predicates (`AxisNavigator.findOnAxis`, `XPathEvaluator._selectsFromNode`).
  A step whose first predicate is a positive integer literal (`CompiledStep.m_nFirstPosition`, axes of
  `AxisNavigator.isFindSupported`, no postfix) takes the k-th node the same way and applies the other predicates to
  it (`_evalAxisStep`); `findOnAxis` must give the nodes in the order `collect` gives them (`testAxisSearch`). A
  preceding (following) step from several context nodes of one numbered tree with focus-free predicates walks once,
  from the node that starts last (whose subtree or attribute ends first, `_getCoveringContextNode`).
  `getRoot ()` is O(1) for a numbered tree (`TreeStamp` keeps the root; the stream reader's tree has none), and
  `AxisNavigator._getChildIndex` searches the children of a numbered parent with at least 16 of them by order.
- Pattern matching keeps per run (`PatternMatcher.RunData` in the run memo): the candidates of a positional child step
  (`a[last()]`, one predicate, parents with at least 16 children of a numbered unstreamed tree, position by binary
  search on the order, `_getCachedChildCandidates`) and the start nodes of a rooted path (`key('k', 'x')`, by the
  identity of the sequence the start expression returned). Test: `PositionalPatternPropertyTest` (against
  `P[true()][q]` and `*[. intersect key(...)]`, on the source and a copy in one run).
- Scaling probe findings (linear instead of quadratic, each with a differential test): `fn:fold-left`/`fold-right`
  with an inline function whose body is `($a, E)` or `(E, $a)` (E without `$a`, no declared type on `$a` or the
  result; `InlineFunctionItem.getAccumulation`, decided at compile time) call it with `()` for `$a` and concatenate
  the parts once (`FoldAccumulationTest`); `map:merge` with `combine` keeps one builder per combined key; general
  `=` of two sequences of at least `EQUALITY_INDEX_MIN_SIZE` items builds an index for that comparison alone; a
  candidate predicate with at least 16 strings looks them up in a hash set; `CallMemo` analyses no call or filter
  with more than `CallMemo.MAX_EXPRESSIONS` expressions (nested calls, arrow chains) and keeps one that reads the focus
  only through absolute paths per root of the context node (`ExprWalker.isOuterFocusRootOnly`, `Plan.isUsesRoot`); the
  `ExprCompiler` counts the bound names (`m_aBoundCounts`) instead of scanning its scope per reference.
- `xsl:map` evaluates its content into a `MapExtension.MapContentOutput`: an `xsl:map-entry` puts its entry into the
  one builder directly (no map per entry), any other map is merged, anything else is XTTE3375, a duplicate key
  XTDE3365, raised when the item arrives.
- `new-each-time="no"`/`cache="yes"`: `UserFunction._getMemoKey` keys atomic values by type and value, nodes by identity,
  maps and arrays by their contents (F&O 3.1 section 1.7.4, depth-limited); a function item gives no key. The
  run-independent values across runs take atomic arguments only.
- `XsltState.forFunctionCall` keeps the state of a stylesheet function body in the calling state (a volatile field,
  computed once): the calls of a loop share it instead of filtering the slots per call. `forTemplateCall` keeps the
  start state of the templates it invokes the same way, `_filterSlots` recognises a list that loses nothing without
  allocating (`_isChangedByFilter`), and `withCurrentRule` returns the state itself for an unchanged rule and mode
  (a rule invoking itself for the children, the built-in rules). The built-in rule's context is derived in one step
  (`XsltContext.forCall` without a frame), and its implicit apply-templates (`Engine._applyToChildren`, no sequence of
  the children) runs the built-in rule of a child with that same context (`_applyTemplatesFromBuiltIn`): the built-in
  rules must never read the focus of their context. The shallow-copy rule and `xsl:copy` set the base URI of an element copy only
  for an output that can leave it parentless (`IXsltOutput.isNodeContent`: content drops it anyway) and appends a
  copied text node as text.
- A single-node named child or descendant step whose result is a complete list of the name index
  (`AxisNavigator.getNamedIndexList`) takes the sequence of that list from the run memo
  (`XPathEvaluator._getIndexListSequence`) instead of copying it.
- xsl:number (`NumberInstruction`) counts from the document's name index where the count and from patterns name the
  elements they can match (`XsltPattern.getFinalNames`; patterns of single exact `child::` name steps and the default
  count pattern of an element are counted by binary search on the document order without testing): level="any" over
  the whole document, single/multiple for parents with more than 32 children (`getChildElementsByName`). Unnumbered,
  streamed and parentless trees and other patterns walk the tree. `NumberInstruction.getNameIndexCountCount ()` tells
  tests which path ran. A count pattern that needs testing and references no variable keeps its match results for the
  run (`CountMemo` in the run memo, per parent with more than 32 children and per name list of the index); this relies
  on a node's match result not changing within a run, so a pattern that can see anything else that changes (a local
  variable) must not use it.
- Regular expressions: the general categories are pinned to Unicode 15.0 (`regex/UnicodeCategories`, corrected
  built-in classes on a JDK with a newer Unicode). A corrected class is very slow in `java.util.regex` (every range one
  more nested predicate), so `XPathRegex` also keeps the translation with the uncorrected built-in classes and
  `getPattern (String)`/`matcher` use it for an input without a changed code point (`containsDifference`). Match
  through those, not `getPattern ()`. On JDK 21 there is no difference and only one pattern. `fn:matches`,
  `fn:replace` and `fn:tokenize` answer a plain pattern (`FnRegex._isPlainPattern`: no flags and no metacharacter, or
  only `q`; no surrogate) with a string search, without `XPathRegex`. The case variants of the `i` flag
  (`regex/CaseVariants`) follow the definition of F&O 3.1 section 5.6.2 (lower-case or upper-case equal), one set per
  character, not a case folding (the relation is not transitive). Back-references: `RegexTranslator` also builds a
  `RegexProgram` (iterative backtracking matcher with a bounded stack, atoms as one-character Java patterns of the
  translation, Java's `Loop` semantics) for every expression with one, and `XPathRegex.matcher` (now an
  `XPathRegexMatcher` with XPath group numbers) runs it only where the Java translation is wrong
  (`RegexProgram.isNeededFor`): a referenced group inside a repetition (Java's `GroupCurly` does not set the groups
  inside it while the rest matches, `^(a)*\1$` matched `a`), and with `i` an input with both characters of a pair
  that Java's case-insensitive back-reference compares differently from the case variants
  (`CaseVariants.isJavaBackReferenceExact`, pairs computed per JDK). Everything else stays on Java;
  `getPattern ()` is the plain translation. `RegexProgramPropertyTest` compares the program with Java where Java is
  exact (no repeated nullable pieces, no `{2,}` on capturing groups, no match starting inside a surrogate pair: Java
  quirks the program does not copy), `RegexProgramTest` checks every case pair against the F&O definition.
- Node test names hold interned strings (`NodeTest` constructor, `XdmQName.getInterned`), like the names the JDK
  parsers report and the tree builders keep, so a matching name test is decided by identity. `NodeTestMatcher.matches`
  decides the principal node kind of a name test by a type check (`XdmElementNode`, `XdmAttributeNode`) for the
  engine's own nodes instead of `getKind ()`/`getName ()` (megamorphic interface calls). A union with facets (its
  own or those of a union it restricts, `IXdmTypeDefinition.hasUnionFacets`) is no pure union type for derives-from
  (`NodeTestMatcher._isPureUnion`).
- `XPathOperators` (`phoxtrot-xpath`, package `eval`) is the one place for the semantics of comparisons, arithmetic,
  cast/castable and the static function call with argument conversion; `XPathEvaluator` calls it. Change these
  operators there, never in a copy (it is the public API for generated code such as ph-sch2java's).
- Evaluation (closure compilation, plan in `docs/PLAN.md`, "Interpreter speed"): `XPathEvaluator.compile` turns an
  `IExpr` into a tree of `AbstractCompiledExpr` nodes (one nested node class per expression kind in `XPathEvaluator`, holding
  its compiled children; shape analyses that depend only on the expression are done in the node constructors, those
  that depend on the static context still at run time). There is no interpreter `switch`. Code that evaluates an
  expression more than once holds its `AbstractCompiledExpr` (`CompiledXPath`, the XSLT `XPathExpr`, `CompiledXsltPattern`
  with an identity map for `PatternMatcher`, `PatternMatcher.DirectPath`, `StreamRecordPath`, `InlineFunctionItem`)
  and evaluates it with `XPathEvaluator.evaluate (AbstractCompiledExpr, ...)`/`evaluateEffectiveBooleanValue`;
  `evaluate (IExpr, ...)` compiles each time and is only for one-off evaluations. Compiled nodes keep no run state;
  the only values they keep are immutable ones fixed by the resolved functions, in volatile fields: the function item
  of a named function reference that is not focus-dependent (`NamedFunctionRefNode`) and a map built only from
  literal keys and literal or function reference values (`MapConstructorNode`), both kept for the definitions (by
  identity) the references resolve to again on every evaluation. A sequence of only literals (also nested,
  `('info', 'warning')`) is built once by its `SequenceNode` and counts as an argument without work for `CallMemo`.
  Early exit is `AbstractCompiledExpr.tryEarlyEbv`/`exists`, overridden by the path, filter and sequence nodes.
- XSLT local variables and parameters are bound by slot (closure compilation C4): `CompileContext.withVariable` gives
  every declaration its own slot in the `VariableFrameLayout` of its body (a new layout where the scope starts empty),
  `createStaticContext` declares the locals with `StaticContext.declareFrameVariable`, and
  `XPathEvaluator.compile (IExpr, StaticContext)` turns a reference to one into a slot read (unless a `for`/`let`/
  quantifier/inline function parameter of the expression binds the name). At run time the binding writes the slot of
  the `VariableFrame` of the dynamic context in place (`XsltContext.withSlotValue`/`withLazySlotValue`; a new frame
  only for the first binding of a body in an activation, `withoutFocusAndVariables` drops it; `xsl:iterate` binds its parameters once before the first item, so all items
  share that frame). A template or function
  call creates the context of its body in one step (`XsltContext.forCall`, `DynamicContext.forHostCall`), with the
  frame already there if the body has parameters (their layout is that of the body). Rules: every name that
  `CompileContext.withVariable` brings into scope must be bound by slot at run time (the seven sites: sequence
  constructor variables, template, function and `xsl:iterate` parameters, `xsl:original`, `err:*`, accumulator
  `$value`), never with `DynamicContext.withVariable` (a slot reference does not see it, and a name lookup does not
  see frames); an expression or pattern that can see locals is compiled with its static context
  (`XPathExpr`, `StreamRecordPath`, `CompiledXsltPattern`/`PatternMatcher`); whatever keeps a context beyond the scope
  of its variables takes `VariableFrame.getSnapshot ()` (`InlineFunctionItem`); a lazy value is evaluated with the
  frame it is read from (`VariableFrame.AbstractLazyValue.compute (holder)`); `CallMemo` takes the tokens of frame
  variables from their slots. `LocalVariableSlotTest` covers shadowing, loops, escaping closures and the memo.
  A local `xsl:variable` whose `select` is a literal (no `as`, no content) is bound to the literal's own sequence
  (`LocalVariable.m_aConstant`), the same object for every binding, so the memo of calls that use it hits. A local
  variable whose value is the same everywhere in a transformation (`FunctionPurity.decideInvariantVariables`, at the
  end of compilation: select without content, or content with `as` of only pure-function instructions, `xsl:map` and
  `xsl:map-entry`; focus-independent expressions with listed built-ins and pure functions; references only to
  global variables, expression-bound variables and local variables bound to a literal) keeps its value in the run
  data of the engine (`LocalVariable.isInvariant`): still lazy, an error is not kept. A literal `select` with an `as`
  the literal matches without conversion (`SequenceTypeMatcher.matches`) counts as bound to the literal too.
  Run-independent values (`FunctionPurity`, second pass: pure functions and invariant variables that reference no
  global variable or parameter, call no `current-dateTime`/`current-date`/`current-time` and only built-ins or other
  run-independent stylesheet functions, no extension function) are kept by the compiled stylesheet for all runs
  (`RunIndependentValue` in `phoxtrot-xpath`, package `eval`: only atomic values, maps and arrays, recorded with the
  implicit timezone and default language of the run that computed them and used only by a run with the same ones;
  errors not kept): the call values of such a function by the memo key of its atomic arguments (`UserFunction`, a
  `ConcurrentHashMap`, at most 256 entries), the value of a call site whose arguments are all literals or sequences
  of literals in a volatile field of the call node (`XPathEvaluator.FunctionCallNode`, for any function whose
  `IXPathFunction.isRunIndependent (DynamicContext)` says so in the evaluation, with the resolved definition and the
  XPath 1.0 compatibility mode; such a call skips `CallMemo`, the conversion of its literals and the call), and the
  value of such a variable in a volatile field of `LocalVariable`, read only when a run evaluates it for the first
  time (reading it on every binding instead of the per-run value measured slower). A run with a trace listener
  neither uses nor keeps them (a trace must not depend on earlier runs; `UserFunction.isRunIndependent` answers
  `false` then); tests count creations with `RunIndependentValue.getCreatedCount ()`. A new run-dependent
  input of the dynamic context (one a request can set) must be recorded in `RunIndependentValue` or make the value
  run-dependent. The expressions of a value and
  of a function body are collected while they compile (`StylesheetCompiler.compileCollecting`, nested).
  Template parameters: a non-tunnel `xsl:with-param` of a template invocation whose `select` is only a reference to a
  local variable that is still a lazy value (`VariableDef.getSelectFrameSlot`) is passed lazily
  (`ParamValue.evaluateForTemplate`, `ParamValue.LazySource`): it is evaluated in the caller's context with a snapshot
  of the caller's frame taken at the call (an inline function in the template may keep it after the caller rebinds
  the slot in place), once for all templates of the invocation, and the template binds it as a lazy value
  (`Engine.LazyParamValue`, converted to the declared type when read). Errors carry the xsl:try scope of the call
  (`LazyVariableException`). `ParamValue.value ()` evaluates a lazy parameter, so other readers need no change.
- XPath-local variables by slot (closure compilation C3): `XPathEvaluator.ExprCompiler` gives every `for`, `let`,
  quantifier and inline function parameter binding its own slot (`bindLocal`); the nodes write the slot of the frame
  of the expression (`DynamicContext.getLocalFrame`) in place and the references read it (`LocalVarRefNode`). The
  context keeps one frame field: a local frame links to the host frame (`VariableFrame.createLocal`), `getFrame`
  follows the link and `withFrame` drops the local frame (a second field made every context 8 bytes larger and the
  XSLT workloads allocate 2 to 6 % more). The root of a compiled expression that binds variables is a
  `LocalFrameNode`, which creates a new frame per evaluation (so a re-entrant evaluation never shares one; keep it
  so even though the paths through stylesheet functions drop frames anyway); an inline function body has its own
  layout and a new frame per call (`InlineFunctionItem.Body`), and the variables of the enclosing scope it
  references are copied into its closure by name when the item is created (`FunctionBoundary` captures; a reference
  across a function boundary compiles to a name lookup). An expression that binds the name shadows a host slot
  variable (`_isBoundByExpression`). `CallMemo` tokens of such variables come from their slot (`getTokenSlot`).
  Tests: `LocalVariableSlotTest` in `phoxtrot-xpath` (closures, recursion through function items, memo) and in
  `phoxtrot-xslt` (an expression re-entered by a recursive stylesheet function).
- Static context reuse (closure compilation C2): every XSLT expression and pattern has its own `StaticContext`,
  but most differ only in their declared variables, which evaluation never reads. `CompileContext.createStaticContext`
  interns each one (`StaticContext.internRunTimeIdentity`, one map per compilation,
  `StylesheetCompiler.getRunTimeIdentities`); every setter of a run-time field drops the identity again (a new
  run-time field must be added to `RunTimeKey` and reset it). `isRunTimeEquivalent` contexts give the same results,
  so `DynamicContext.withStaticContext` returns the same context for one, `XsltContext.getDynamicContextFor` keeps
  the context of the last expression evaluated in it, and every context derived from it starts from that one
  (`getDynamicContext ()` gives the context with the static context of the instructions, created once per
  `XsltContext` when needed; keep the cache in its own field: writing it back into the base field stops the JIT from
  removing contexts that do not escape, `keys` allocated 9 % more) and `Engine.getPatternContext
  (StaticContext)` that of the last pattern. Never change the static context of the root context of a run to make it
  equivalent: instructions read it through `XsltContext.getDynamicContext ()` (declared type conversions must not run
  in XPath 1.0 mode). `StaticContextReuseTest` uses constructs that read the static context at run time (casts to
  `xs:QName`, collations, `static-base-uri`, 1.0 comparisons); names in steps are resolved at compile time and test
  nothing here.
- Static calls and named function references resolve through the `FunctionCallSite` of their `IExpr.FunctionCallExpr`/
  `IExpr.NamedFunctionRefExpr` (cached per library instance
  and `FunctionLibrary.getModificationStamp`, the sum of the change counters of the parent chain). Every new
  `FunctionLibrary` method that changes what `getFunction` returns must call `_checkWritable` and increment
  `m_nModCount` inside the write lock (so a change cannot race with `freeze`). A call site reuses an entry for a
  library that was frozen before the lookup without reading the stamp (`FunctionLibrary.freeze`, only after the
  parent).
- `FunctionLibrary.getDefault ()` is shared by every static context and compiled stylesheet and is frozen (changes
  throw); stylesheets, static expressions and `xsl:evaluate` register into a `createChild ()` of it, never call
  `createDefault ()` per compilation. `StylesheetCompiler._freezeFunctionLibraries` freezes the stylesheet, package
  and xsl:original libraries at the end of `compile`, and `EvaluateExtension` freezes its library: anything that
  registers functions must do so before (a registration afterwards throws).
- Packages (XSLT 3.0 section 3.5) are flattened (`PackageModel`). A component that one use hides from the using
  package (private, not exposed, or accepted as hidden; `PackageModel.isHiddenByUse`) never takes the flattened place of
  a homonym that package declares itself or sees through another use (`isShadowedByVisibleHomonym`): such a function is
  registered only in the function scope of its own package, such a named template only per package
  (`CompiledStylesheet.addPackageNamedTemplate`, found by `getNamedTemplate (PackageUnit, name)` of
  `xsl:call-template`), and the global variable views (`StylesheetCompiler._getGlobalViewDown`) skip it. Results must
  not depend on the order of the xsl:use-package elements (`PackageComponentsSpecTest`).
- Patterns: `XsltPattern.canMatch` rejects a node that the last step of no union path can select (it must stay a pure
  pre-test of what the path search rejects first). A union pattern tests it inside its match
  (`isCanMatchTestedByMatches`), so `CompiledPattern.matches` skips the separate call for it; a pattern whose match
  can evaluate something before that test must keep returning `false` there. `getFinalNames` gives the exact element/attribute names when every
  alternative ends in one, and `Engine._buildKeyIndex` then tests only those nodes from the document's name index
  instead of walking the tree (`Engine.getKeyIndexFromNamesCount ()` tells tests which path ran). A key index keeps
  the nodes of each value as one `XdmSequence` in document order without duplicates, which `key()` with one value
  returns as it is: never change it. `KeyIndexBuilder.add` must get the nodes in document order (both ways of filling,
  the tree walk and the name index candidates, do), so `build` needs no sort; a new way of filling must keep that
  order or sort. A value with one node keeps the node without a list; strings are kept as the string itself (no other
  kind of value gives a `String`). `use="@a"`/`use="c"` (exact name, `KeyDefinition.getDirectUseStep`) read untyped
  nodes directly (`Engine._indexDirectUse`, not with an expression trace listener, `getKeyDirectUseCount ()` for
  tests), and `key()` with one untyped node looks up its string value without atomising. Numbers are kept by kind (`Engine.KeyIndex`: xs:decimal/xs:integer by exact value,
  xs:double, xs:float), as eq is not transitive across kinds; a number is also looked up under the other kinds present,
  promoted as eq promotes it (decimals by double or float in views built on first need), and only a result merged
  from several entries is sorted. Composite values with a number are kept apart by the doubles of their numbers and
  compared atom by atom. Sort keys (`SortKeyDef`): without data-type, decimals in a key column with xs:double (else
  xs:float) values compare as that type (XSLT 3.0 section 13.1.2, decided once per column, a settings copy only then);
  xsl:merge decides it over all inputs (buffered run only). The streamed merge (`MergeInstruction._mergeInputs`)
  compares each pair as the lt operator promotes it, since the values of records not read yet are unknown: a
  deviation, listed in README "Known deviations".
  `CompiledXsltPattern` opens a parenthesised union whose predicates pass `ExprWalker.isFocusFreeBoolean`
  (`(P1 | P2)[q]` is matched as `P1[q] | P2[q]`, the source, priority and alternatives unchanged), so it has union
  paths and final names. A union path of only `child`/`attribute` steps without `position`/`last`/`function-lookup`
  in its predicates (and the path `/`, a parentless document node) is matched bottom-up by `PatternMatcher.DirectPath`
  (one candidate per step, no `PathSearch`; the last step is not tested again after `_canLastStepSelect`, the node
  kind of `_canAxisSelect` comes from a type check); a predicate that `ExprWalker.isFocusFreeBoolean` accepts is
  decided by its effective boolean value, all predicates of a step share one focus context, and a
  predicate that returns a number hands the path back to the search. One without predicates evaluates nothing and
  gets the caller's context; the context with the candidate as current item is only created for a path that needs it.
  A path with a descendant step tests the predicates of its last step first (`PatternMatcher.LastStepPredicates`,
  child or attribute axis, no `position`/`last`/`function-lookup`): an existence predicate `[@a]`/`[a]` on the node
  without a context (`XPathEvaluator.getExistenceStep`/`isExistenceStepTrue`), the others in one context with the
  candidate as focus and current item, shared through the run (`DynamicContext.getSharedFocusAndCurrentItem`: one
  per pattern context and node, so by all rules of a mode tested with the same pattern context); a predicate that
  `ExprWalker.isFocusFreeBoolean` accepts by its effective boolean value (early exit), any other one by its value (a
  number hands the path to the search).
- Rules for absent names (S90): `XsltPattern.getRequiredElementNames` gives per alternative the exact element names
  of the steps before the last (they select elements of the node's own tree); `Mode` keeps them when at least
  `MIN_REQUIRED_NAME_RULES` rules have some, and `Engine._findRule` skips the rules whose every alternative needs a
  name the document of the item lacks (`_getImpossibleRules`: per mode for the last document, from the name index,
  not with an expression trace listener; `getImpossibleRuleSetCount ()` for tests, explain `required-names`).
  `ImpossibleRulesPropertyTest` compares with a run that has an expression trace listener.
- `XsltState.withCurrentRule` keeps up to `RULE_STATE_CACHE_SIZE` derived states per state (not on `EMPTY`, which all
  runs share), so the calls of one apply-templates share one state per rule.
- Template rules: `Mode.sortRules` also builds a rule index (modes with at least `Mode.MIN_INDEXED_RULES` rules, 2
  by measurement): the rule positions by the final element/attribute names of their patterns (`getFinalNames`) and
  the positions of all other rules, these also by the node kinds their patterns can match (`XsltPattern.getNodeKinds`,
  from the last steps of the union paths via `PatternMatcher.getSelectableKinds`, which must stay in line with
  `_canAxisSelect`; `/` gives the document node; an item that is no node gets all of them), except for nodes the rules
  whose patterns name the parent of their nodes (`XsltPattern.getParentNames`: every path ends in a child or attribute
  step after a child step with an exact name, `a/b/*`), which are kept by that name (`Mode.getParentRuleIndexes`).
  The named rules of an element or attribute name and the other rules of its node kind are merged into one list per
  name when the index is built (`Mode.getCandidateRuleIndexes`); `Engine._findRule` merges it with the parent rules
  (disjoint) in rule order, so precedence, priority, xsl:next-match, xsl:apply-imports and the multiple-match check (which still
  scans the following rules of the full list) are unchanged. A rule added to a mode after `sortRules` would not be in
  the index; rules are only added at compile time.
- Rules told apart by a value (S83, go-xslt `be14c6c`/`79a59bf`): `XsltPattern.getValueConditions`
  (`CompiledXsltPattern._getValueConditions`) gives the comparisons of a single attribute or child step with an exact
  name (`@a`, `p:c`) with string literals by `=` (a sequence of them too) or `eq` (one) in the predicates of the
  last step of every union path, also as operands of `and` (the attribute or child that every path compares, values
  united), only under the codepoint collation and outside XPath 1.0 compatibility mode. `Mode._createValueIndex`
  splits an element candidate list (per name, and the unnamed element rules) by the attribute or child that most of its
  rules compare (at least `Mode.MIN_VALUE_INDEXED_RULES`, first in rule order on a tie): per value the rules without a
  condition on it plus those that accept the value, in rule order. The index keeps only the accepting rules per value
  and merges them with the rules without a condition on the first lookup of a value (`ValueIndex._getRulesFor`, a
  concurrent map shared by the runs, not kept beyond `MAX_VALUE_INDEX_MERGED_ENTRIES`): merged up front, thousands of
  values and rules made the index quadratic. The rule index is built with growing lists (`Mode.IntList`), never by
  copying an array per rule. `Mode.ValueIndex.select` (from
  `getCandidateRuleIndexes`, so `Engine._findRule` is unchanged) reads the untyped attribute or the only untyped
  child of the name and takes the list of its string value (no such attribute or child, or a value no rule names: the
  rules without a condition); several children of the name or a typed one give the whole list. One mechanism for
  attributes and children; a new form of condition must give false exactly where the string comparison does. Explain:
  `index-value`/`index-values` of a rule. Tests: `RuleValueIndexPropertyTest` (against the comparisons written as
  `(...) or false()`), `SchemaAwareTest.testRulesByValueOnTypedNodes`; benchmark case `schematron`/`values`.
- Rules matched by node kind (S77): a pattern whose union paths are all single relative steps without predicates
  whose node test reads only the kind (`CompiledXsltPattern._isKindOnlyTest`) is `XsltPattern.isMatchedByNodeKind`;
  `Mode` keeps a kind mask per rule (`getMatchedKindMask`, only with the rule index) and `Engine._isRulePatternMatch`
  answers such a rule from `NodeTestMatcher.getKind` (also in the multiple-match scan), except with an expression
  trace listener (match attempts stay traced). Explain marks them (`match` attribute of the mode index).
- S77 runtime memos and shortcuts: `Engine.copyInScopeNamespaces` (xsl:copy, shallow-copy) shares the in-scope map
  of the nearest declaring ancestor-or-self, remembered for the last such element, and finds that ancestor for a
  child or a sibling of the last source without walking up (`m_aLastScopeSource`/`m_aLastScopeParent`; relies on
  declarations not changing within a run); `key()` takes the resolved name (`Engine.getRecentKeyName`) and the index and settings
  (`findKeyNodes`, two slots, `getKeyFullLookupCount` for tests) from the last two lookups, only successful
  resolutions are kept so XTDE1260/XTDE0640 stay; literal attributes
  go in at once (`ContentOutput.appendNewAttributes`) only without attribute sets, for at least 2 unprefixed
  attributes without a namespace whose names are distinct after xsl:namespace-alias (namespace-alias-1909), deep
  copies use `IXdmNode.addAttributes`.
- `xsl:for-each` whose body is only `<xsl:sequence select="."/>` (`ControlInstructions.ContextItemSequenceBody`, the
  XSLT 2.0 way to sort a sequence) appends its (sorted) items at once and counts one step per item; with an
  instruction trace listener it runs the body per item. `SortKeyDef.sort` keeps the key values in one flat array and
  tests NaN by the payload type.
- Read a `String` through `java.io.StringReader`, never `NonBlockingStringReader` (its constructor copies the string
  into a new array: 20 % slower on a 913 KB document); the other `NonBlocking*` streams measured the same as the JDK
  classes and are fine.
- `XdmParser.parse (byte [], String)` (also behind `parse (InputStream, String)`, `parse (Path)`/`parse (Path, String)`,
  which read the whole file unless it is larger than `MAX_DECODED_BYTES` or unreadable, and the JAXP `StreamSource`
  with a byte stream or only a `file:` system ID, `JaxpSources._parseFast`) decodes a UTF-8 document with the JDK and
  parses the string; `getUtf8TextStart` decides UTF-8 as XML 1.0 appendix F does (byte order mark, first byte, zero
  bytes, the encoding of the XML declaration) and fails closed, and a decoded text with U+FFFD goes back to the
  parser's byte stream, so malformed input gives the parser's error. Keep the system ID the caller gave (document
  URI). Differential tests: `XdmParserPropertyTest.testBytesMatchByteStream*` (against the bytes as an `InputSource`).
  `parseUtf8 (byte [], String)` skips the decision (UTF-8 whatever the declaration says, BOM through
  `EUnicodeBOM.BOM_UTF_8`); its fallback is the byte stream with the encoding set to UTF-8, which
  `testUtf8BytesMatchByteStream` compares it with.
- Namespace well-formedness (Namespaces in XML 1.0 section 7): the JDK parsers refuse most violations; a leading
  colon in a name and a colon in a PI target are refused by `XdmTreeBuilder` (`_getName` checks a name once, when
  it enters the name cache; `processingInstruction`, both `SAXParseException`) and `XdmStreamReader` (same places).
  `DomToXdm` turns them into `IllegalArgumentException`. Test: `NamespaceWellFormedTest`.
- `XdmParser` keeps one JDK SAX parser per thread and per setting of external entities, taken out of the cache while
  in use (a nested parse on the same thread creates its own) and reset with its handlers cleared afterwards, so the
  cache holds no tree. Every per-parse setting must stay in `_parse` (set on each parse), the factory settings in
  `_createSAXParser`.
  A source with a character stream is read through `BracketHoldBackReader` (never ends a chunk with `]`): the XML 1.1
  scanner of the JDK drops or repeats text characters when a `]` ends its buffer. Keep it for every character source;
  byte sources are decoded by the JDK and stay affected. `XdmStreamReader` refuses XML 1.1, so it needs no wrapper.
- XML declaration (`XmlDeclaration`, `XmlDeclarationReader`, `phoxtrot-xdm`): the rules the JDK parser leaves out are applied
  to the declaration alone (read ahead at most `MAX_DECLARATION_LENGTH`, 512 characters or code units, never a pass over
  the document): an encoding name that is no `EncName` (XML 1.0 production 81) is refused (the JDK ignores it for
  characters and for bytes with an encoding given by the caller; `XmlDeclaration.DeclarationException`, which `XdmParser`
  reports with a `SAXParseException` at 1:1), and a version number `1.x` other than 1.0 and 1.1 is presented as `1.0`
  followed by spaces, so that no position moves (section 2.8: an XML 1.0 processor processes it as 1.0; the JDK refuses
  it). Characters: `XmlDeclarationReader` (`XdmParser._getParserSource`, below `BracketHoldBackReader`;
  `XdmStreamReader.open` with a character stream). Bytes in an ASCII compatible encoding or UTF-16: `getReplacedHead`
  (`XdmParser` byte streams through `getWithDeclarationApplied (InputStream)`, `XdmStreamReader._createByteStreamReader`).
  Left to the JDK (deviation, such a version is refused there): UCS-4 and EBCDIC, a source with only a system ID that the
  parser opens itself (`XdmParser.parse (InputSource)`, a file larger than `MAX_DECODED_BYTES` or unreadable), the text
  declarations of external parsed entities and a `SAXSource` with the caller's `XMLReader`. A U+FEFF at the start of a
  character source stays an error. A new parse site goes through these readers.
- Streamability (XSLT 3.0 section 19): `com.helger.phoxtrot.xpath.stream.XPathStreamability` classifies expressions and
  patterns; the XSLT layer supplies its knowledge through `StreamContext`. It fails closed: an unknown construct is
  roaming/free-ranging, never "streamable". `XPathStreamabilityAnalyzer` is its public facade (no AST in its API); its
  reasons come from re-analysing sub-expressions (`ExprWalker.getAllChildren`, path prefixes), not from the analysis
  itself, and have no text position (the AST keeps none). The call-site signature of a function is built in one place,
  `StreamFunctionSignature.createForParameterTypes` (used by `XsltStreamability` and the facade). The burst mode of the
  facade (`EStreamContextMode.BURST`) is no rule of the specification: `XPathBurstAnalysis` tracks which region of the
  document (context node, below it, ancestors, their attributes, external nodes) each value can hold nodes from, uses
  the function usages of `XPathStreamability`, and fails closed like it. In burst mode a motionless expression still
  goes through it when it references an external node variable, and a pattern is burst when only the predicates of
  its last steps need the subtree. The facade (streamed and burst) sets `StreamContext.setDocumentElementAncestor`
  (`/x` analysed as `ancestor-or-self::x`, assuming the context node is no document node); the XSLT layer never sets
  it, so its section 19 analysis is unchanged. Two consuming operands of an instruction are reported as definite
  (XTSE3430 for `xsl:source-document`) only for the operands of a literal result element (`XsltStreamability._general`
  with `bOperandsStated`), not for the other instructions (`si-copy-028`); array constructor members have navigation
  usage (section 19.8.8). Bound variables (`addBoundVariable`) are not modelled in the analyses:
  `analyze` wraps the expression in a `LetExpr` with their stored bindings, so the result equals the written `let`
  form by construction; patterns are not wrapped.
- Concurrency: every class and record (not enums, interfaces, exceptions) carries `@Immutable`, `@NotThreadSafe` or
  `@ThreadSafe`; a new one does too. Compiled artefacts (`CompiledXPath`, `XsltExecutable`/`CompiledStylesheet` with its
  model and `Xsl*` tree, `XsdSchema` with its components) are filled during compilation, unguarded, and shared by
  concurrent runs after a safe hand-over: run-time code never writes to them, and a lazy cache in them is `volatile`
  holding a value that is never changed (as `XslElement.getInScopeNamespaces`). The document order numbering on demand
  (`compareDocumentOrder`) is deliberately unsynchronised (documented on `IXdmNode`): a tree shared between threads is
  numbered before it is handed over. Shared static tables are private or unmodifiable (`List.of`/`Set.of`). The
  lazy shared caches are tested by concurrent first use: `XPathConcurrentEvaluationTest` (`phoxtrot-xpath`) and
  `XsltConcurrentRunsTest` (`phoxtrot-xslt`) run new compiled expressions or a new stylesheet over a new document per
  round on 8 threads released together and compare with single-threaded results; a new lazy cache in a compiled
  artefact or a document gets a case there.
- When merging parallel work, check for the same mechanism implemented twice in different places (a clean git merge
  does not catch it); it happened with the XPath 1.0 compatibility conversions.

