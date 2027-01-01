# phoxtrot

<!-- ph-badge-start -->
[![Sonatype Central](https://maven-badges.sml.io/sonatype-central/com.helger.phoxtrot/phoxtrot-parent-pom/badge.svg)](https://maven-badges.sml.io/sonatype-central/com.helger.phoxtrot/phoxtrot-parent-pom/)
[![javadoc](https://javadoc.io/badge2/com.helger.phoxtrot/phoxtrot-xdm/javadoc.svg)](https://javadoc.io/doc/com.helger.phoxtrot/phoxtrot-xdm)

> If this project saved you some time or made your day a little easier, a star would mean a lot — it helps others find it too.
<!-- ph-badge-end -->

A pure Java implementation of XPath 3.1 and XSLT 3.0, intended as an Apache 2.0 licensed alternative to Saxon.
XML parsing is left to the JDK; everything on top of it, including an XML Schema 1.0 validator, is implemented here.

Status: initially released.
* The native XML Schema validator passes 99.99% of the applicable W3C xsdtests cases for XSD 1.0 (39,396 of 39,401) and XSD 1.1 (41,596 of 41,600);
  failing cases and the reasons: [xsd-native.md](phoxtrot-xsd-conformance/docs/accepted-failures/xsd-native.md).
* The XPath 3.1 engine passes 99.98% of the applicable W3C QT3 test cases (22,397 of 22,401; the 4 failing ones
  expect the XPath 2.0 conversion of `xs:numeric` arguments in XPath 1.0 compatibility mode);
  failing and skipped cases and the reasons: [qt3.md](phoxtrot-xpath-conformance/docs/accepted-failures/qt3.md).
* The XSLT 3.0 engine passes 99.9% of the applicable W3C xslt30-test cases as a basic processor (8,641 of 8,647);
  failing cases and the reasons: [xslt30.md](phoxtrot-xslt-conformance/docs/accepted-failures/xslt30.md).

Schema-awareness and streaming are available as opt-ins (streaming: the streamability analysis, streamed execution of guaranteed-streamable constructs and output written while it is built).
XSLT 1.0 stylesheets run with backwards compatible behaviour (claimed by default; 8,747 of 8,762 cases with the claim), with the EXSLT - Common functions `exsl:node-set` and `exsl:object-type`.
A JAXP `TransformerFactory`, a W3C DOM bridge and a command line client (also as Docker image) are included.
See [docs/PLAN.md](docs/PLAN.md) for the roadmap.

## Modules

| Module | Content | Status |
|--------|---------|--------|
| `phoxtrot-xdm` | XPath data model: node tree built from SAX, incremental StAX reader for streamed documents, names, document order, W3C DOM and SAX bridge | usable |
| `phoxtrot-xpath` | XPath 3.1: values, parser, evaluator, F&O 3.1 function library, regex, collations, serialisation | usable |
| `phoxtrot-xpath-conformance` | W3C QT3 test harness (not deployed) | usable |
| `phoxtrot-xslt` | XSLT 3.0: stylesheet compiler, modules, templates and modes, all instruction families, XSLT functions, packages, schema-awareness, streaming (analysis, streamed execution, output written while it is built), JAXP `TransformerFactory` | usable |
| `phoxtrot-xslt-conformance` | W3C xslt30-test harness (not deployed) | usable |
| `phoxtrot-xsd` | Native XML Schema 1.0 and 1.1 validator (port of go-xslt's `internal/xsd`): loader, include/import/redefine/override, schema-for-schemas checks, simple types and facets, content models with open content, instance validation with identity constraints, assertions and conditional type assignment, read-only component view, validation API that reports all errors; the default schema provider for XPath and XSLT (schemas compiled as XSD 1.1) | usable |
| `phoxtrot-cli` | Command line client: check and run stylesheets, check, analyse and evaluate XPath expressions, check XML Schemas and validate documents (executable JAR, not part of the BOM; Dockerfile) | usable |
| `phoxtrot-xsd-conformance` | W3C xsdtests (XML Schema) harness with a pluggable validator (not deployed) | usable |
| `phoxtrot-xslt-benchmark` | JMH benchmarks and profiling workloads for parsing, XPath, XSLT, XSD, streaming and compiling (standalone, not in the reactor, not deployed; see its `README.md` and `docs/benchmarks`) | usable |
| `phoxtrot-xdm-memory-benchmark` | Retained heap of the node tree compared with ph-xml MicroDOM and Saxon TinyTree (standalone, not deployed) | usable |

Requires Java 21. CI runs on Java 21 and 25.

## Maven usage

The deployed modules are `phoxtrot-xdm`, `phoxtrot-xpath`, `phoxtrot-xslt` and `phoxtrot-xsd`. For XSLT 3.0 add
`phoxtrot-xslt` (it brings `phoxtrot-xpath` and `phoxtrot-xdm`); for XPath 3.1 alone `phoxtrot-xpath`:

```xml
<dependency>
  <groupId>com.helger.phoxtrot</groupId>
  <artifactId>phoxtrot-xslt</artifactId>
  <version>0.3.0</version>
</dependency>
```

Add `phoxtrot-xsd` as well for schema-awareness (see below).

## Schema-awareness (optional dependency)

Schema-awareness (`XsltCompileOptions.setSchemaAware (true)`: `xsl:import-schema`, `[xsl:]validation`/`[xsl:]type`,
typed sources, `schema-element()` and user-defined types in XPath) needs the native validator (module `phoxtrot-xsd`)
on the class path. Without it the engine is a basic XSLT 3.0 processor. It needs no further dependencies; imported
schemas are compiled as XSD 1.1, so assertions, conditional type assignment, open content and `xs:override` work.

XML is parsed with ph-xml-parser (see "News and noteworthy" of 0.7.0). The validator reads the documents an imported schema references
(`xs:include`, `xs:import`, `xs:redefine`, `xs:override`) only from local files, never from the network, and only while
`XsltCompileOptions.setReadLocalSchemaFiles` allows it (default `true`; the JAXP adapter derives it from
`ACCESS_EXTERNAL_STYLESHEET`). A `schema-location` itself is read through the resolver of the compile options if one
is set. `phoxtrot-xsd` can also be used on its own to validate documents (`XsdSchema.validate`, which reports all
errors), against XSD 1.0 or 1.1; the `xsi:schemaLocation` hints of an instance are only followed with
`XsdValidationOptions.setFollowSchemaLocationHints (true)`, because the instance then decides which local files are
read.
`XsdSchema.validateNode` validates a document (or an element) that is already parsed, so that one parse serves several validations and further processing (e.g. Schematron); `assessNode` is the same variant of `assessText`.
The result is that of the document's text, with error lines only for a tree parsed with `XdmParser.setRecordLocations (true)` (without locations, the errors have line and column 0 and come in the order they were found).
The tree is only read, so several threads may validate it at once; a tree that is not numbered in document order is validated as a numbered copy.

```xml
<dependency>
  <groupId>com.helger.phoxtrot</groupId>
  <artifactId>phoxtrot-xsd</artifactId>
  <version>0.3.0</version>
</dependency>
```

[docs/SCHEMA.md](docs/SCHEMA.md) explains how the validator is loaded and what the JDK validator cannot provide.

## XPath API

Plain XPath 3.1 without XSLT (e.g. a Schematron binding that evaluates rule by rule) uses `phoxtrot-xpath` directly:

```java
StaticContext aSC = new StaticContext ();
aSC.declareNamespace ("cbc", "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2");
aSC.declareVariable (new XdmQName ("limit"));
SeqType aDouble = SeqType.of (ItemType.atomic (EAtomicType.DOUBLE), EOccurrence.ONE);
aSC.setFunctionLibrary (FunctionLibrary.getDefault ().createChild ()
                                       .register (new XdmQName ("urn:ext", "twice"), List.of (aDouble), aDouble,
                                                  (aCtx, aArgs) -> ...));
CompiledXPath aXPath = XPathCompiler.compile ("count(//cbc:ID) le $limit", aSC);  // immutable, thread-safe

DynamicContext aCtx = aXPath.createDynamicContext ().withFocus (aDocNode, 1, 1)
                            .withVariable (new XdmQName ("limit"), XdmSequence.of (XdmAtomic.integer (10)));
aCtx.setMaxSteps (1_000_000);                      // optional, XPDY0130 when exceeded
Boolean aValid = LargeStackRunner.run (() -> Boolean.valueOf (aXPath.evaluateEffectiveBooleanValue (aCtx)),
                                       "my-xpath", EThreading.THREAD_POOL);
```

* Source compatible within 0.x (changes only with a note in "News and noteworthy"): in `com.helger.phoxtrot.xpath`
  `XPathCompiler`, `CompiledXPath`, `XPathException`, `EThreading`, `LargeStackRunner`, `ExplainNode`,
  `XPathStreamabilityAnalyzer`, `XPathStreamabilityResult`, `XPathStreamabilityReason`, `XPathStreamabilityBinding`,
  `EStreamabilityVerdict`, `EStreamabilityConstruct`, `EStreamContextMode`, `XPathLanguageWarning` and
  `IXPathLanguageWarningListener`; `StaticContext`, `DynamicContext`, `IResourceResolver`, `ResourceUri`, `CachingResourceResolver`, `VariableFrame`, `VariableFrameLayout` and `VariableSlot` (`context`);
  `FunctionLibrary` and `IXPathFunction` (`fn`); `SeqType`, `ItemType` and `EOccurrence` (`ast`); `EPosture`, `ESweep`,
  `PostureSweep` and `EStreamFunctionCategory` (`stream`); the value types of `value`, `XPathOperators` (`eval`) and the node model
  of `phoxtrot-xdm`. Everything else in `ast` (expression nodes), `eval`, `parser`, `ops`, `pattern` and `stream` is
  internal.
* Extension functions: `FunctionLibrary.register` with the signature as text (`"(xs:string?) as xs:integer"`) or as
  `SeqType`s; the arguments are converted by the XPath 3.1 function conversion rules before the call (see
  `IXPathFunction`). A compiled stylesheet's library is frozen; register into a `createChild ()`.
* `CompiledXPath.getFreeVariables ()`: the variables of the static context an expression uses, to bind only these.
* `CompiledXPath.explain ()` and `XsltExecutable.explain ()`: how an expression or a stylesheet was compiled, as an
  `ExplainNode` tree (`getAsText ()`, `getAsXml ()`): the fast paths each part of an expression takes, and per mode the
  template rules with their rule index bucket and pattern matcher. The expressions of template bodies and of stylesheet
  functions that are not pure are listed only for a stylesheet compiled with `XsltCompileOptions.setExplainBodies
  (true)` (off by default, so that a compiled stylesheet keeps nothing for an explanation); the streamability verdicts
  only with the streaming claim. Explaining costs nothing at run time and changes nothing a run reads; see [docs/PERFORMANCE-GUIDELINES.md](docs/PERFORMANCE-GUIDELINES.md).
* Threads: a `CompiledXPath`, a compiled `XsltExecutable` and a compiled `XsdSchema` may be used by several threads at
  once if they are handed over safely (a `final` or `volatile` field, a concurrent collection, an executor); the
  `StaticContext` of a compiled expression must not change afterwards, and a `DynamicContext` (with the function items
  an evaluation returns) is for one thread at a time. A node tree that several threads read must be numbered first:
  parsed trees are, a tree built with the `IXdmNode.create*` factories or `appendChild` needs `assignDocumentOrder ()`
  on its root, because comparing nodes of an unnumbered tree numbers it without synchronisation.
* Limits: `DynamicContext.setMaxSteps` (loop iterations and function calls, unlimited by default), the function call
  depth (10,000) and `LargeStackRunner` for a thread with a large stack (2 GB by default; the system property
  `phoxtrot.stack.size`, in bytes, sets another size, e.g. on a host with little memory: a stack overflow commits the
  whole stack, and unwinding it takes native memory of several times the stack size).
* Errors: `XPathException` with code, description and error object; a static error has its position in the
  expression (`getExpressionOffset`, `getExpressionLine`, `getExpressionColumn`). An error raised in an
  `xsl:function` is an `XsltException` naming the function (`getFunctionFrame`).
* Streamability: `XPathStreamabilityAnalyzer` tells whether an expression (`analyze`) or a match pattern
  (`analyzePattern`) can be evaluated while streaming, with the analysis of XSLT 3.0 section 19: posture and sweep, a
  verdict (motionless, consuming, free-ranging) and for a verdict other than motionless the construct that causes it
  (an axis step, a function, a variable, without position in the text). Options: the context node streamed, buffered
  with its whole tree, or in burst mode (`EStreamContextMode.BURST`: only its subtree is buffered, verdict `BURST` for
  an expression or pattern predicate that needs nothing outside it, e.g. one Schematron rule per element; the
  document element counts as an ancestor of a streamed context node, so `/x/@a` is motionless), variables bound to
  streamed nodes or (burst mode) to nodes outside the subtree or with a binding expression compiled once
  (`analyzeBinding`, `addBoundVariable`: analysed as a `let` around each expression), the streamability category of
  extension functions
  (undeclared ones are not streamable). `FunctionLibrary.createDefaultWithXsltSignatures ()` adds the signatures of
  the XSLT functions (`fn:key`, `fn:current`, `fn:document`, ...) for compiling expressions of an XSLT-based language
  without `phoxtrot-xslt`.
* Static typing (XPath 3.1 section 4.1, optional): `StaticContext.setStaticTyping (true)` infers the static type of the
  expression at compile time and raises type errors (XPTY0004, XPTY0019, XPTY0020) and XPST0005 where the inferred
  type is not accepted, before anything is evaluated. It is pessimistic by definition: declare the context item type
  (`setContextItemStaticType`) and the variable types (`declareVariable (name, SeqType)`), and use `treat as` where
  only you know more. Off by default; XSLT does not use it.
* Stylesheet functions without Java code: compile a module with the `xsl:function`s (and the keys and global variables
  they use) and compile the expressions against `XsltExecutable.createStaticContext ()`, evaluated with the dynamic
  context of `XsltExecutable.createEvaluation (request).createDynamicContext ()`.

## JAXP (`javax.xml.transform`)

`com.helger.phoxtrot.xslt.jaxp.PhoxtrotTransformerFactory` is a JAXP `TransformerFactory` for XSLT 3.0 (`Templates`
are thread-safe, a `Transformer` is for one thread at a time). It is deliberately not registered in
`META-INF/services`, which would replace the JDK transformer for every application on the class path; create it
directly or by name:

```java
TransformerFactory aTF = new PhoxtrotTransformerFactory ();
// or: TransformerFactory.newInstance ("com.helger.phoxtrot.xslt.jaxp.PhoxtrotTransformerFactory", aClassLoader)
aTF.setURIResolver (aURIResolver);      // xsl:include/import, document(), doc(), unparsed-text()
Templates aTemplates = aTF.newTemplates (new StreamSource (aXslFile));
Transformer aTransformer = aTemplates.newTransformer ();
aTransformer.setErrorListener (aErrorListener);  // xsl:message arrives as warning()
aTransformer.setParameter ("phase", "#ALL");
aTransformer.transform (new DOMSource (aDoc), new DOMResult ());
```

* Sources: `StreamSource`, `DOMSource`, `SAXSource` (with or without `XMLReader`) and `XdmSource` (a phoxtrot tree);
  results: `StreamResult` (writer, stream or `file:` system ID; written while it is built where the output
  definition allows it), `DOMResult` and `SAXResult` (passed to the handler while it is built where the stylesheet
  allows it: not schema-aware, no `xsl:result-document`, a tree is built; an exception of the handler stops the
  transformation). `newTransformer ()` is the identity transformer. Natively: `XsltExecutable.transform (request,
  OutputStream|Writer)` and `transform (request, ContentHandler, LexicalHandler)`.
* Extension functions for the stylesheets of one factory only: the factory attribute
  `PhoxtrotTransformerFactory.ATTR_FUNCTION_CONTRIBUTOR` (a `Consumer <FunctionLibrary>`; natively
  `XsltCompileOptions.addFunctionContributor`), visible in calls, `function-available`, `use-when` and nested
  `fn:transform`; `XsltExtensionRegistry.registerFunctions` registers for every stylesheet of the JVM.
* Parameters: `String` becomes `xs:untypedAtomic` (so `as="xs:integer"` accepts "42"), numbers, `Boolean`, `URI`,
  `QName`, DOM nodes, phoxtrot items and sequences, arrays and collections (as sequences). Names `{uri}local`.
* Output properties: the `OutputKeys` and the other XSLT 3.0 serialization attributes except `use-character-maps`
  override the unnamed `xsl:output` for a `StreamResult`; namespaced names are accepted without effect.
* Errors: compile errors are reported to `ErrorListener.fatalError` and thrown as `TransformerConfigurationException`,
  run errors as `TransformerException`; the message starts with the error code, the locator has module, line and
  column, the cause is the `XsltException`. `xsl:message` and failed `xsl:assert` go to `ErrorListener.warning` while
  the transformation runs, or to an `IXsltMessageListener` (`PhoxtrotTransformer.setMessageListener`, factory
  attribute `PhoxtrotTransformerFactory.ATTR_MESSAGE_LISTENER`).
* Tracing: an `IXsltTraceListener` (`PhoxtrotTransformer.setTraceListener`, factory attribute
  `PhoxtrotTransformerFactory.ATTR_TRACE_LISTENER`) follows the template rules, named templates, stylesheet functions
  and optionally instructions and expressions (pattern matches, XPath expressions, global variables) of each
  transformation; the same listener as `XsltTransformRequest.setTraceListener`.
* Current date-time: `PhoxtrotTransformer.setCurrentDateTime` fixes the value of `fn:current-dateTime()` (its offset
  also being the implicit timezone) for the transformations of a transformer, e.g. for reproducible output.
* Threads: compilations and transformations run on the thread the factory attribute
  `PhoxtrotTransformerFactory.ATTR_THREADING` chooses (an `EThreading` or its name; default `NEW_THREAD`, a new
  thread with a large stack per call; also `THREAD_POOL` and `CALLING_THREAD`), a transformer can override it with
  `PhoxtrotTransformer.setThreading`.
* The `URIResolver` is called as JAXP specifies: with the `href` as written and the base URI it is resolved against
  (the empty string if there is none, e.g. a stylesheet without system ID).
* `XMLConstants.FEATURE_SECURE_PROCESSING` is on by default (unlike the JDK transformer): only the `URIResolver` and
  the `EntityResolver` give access to other resources, and `xsl:result-document` with `href` does not compile.
  Setting it to `false` sets both access attributes below to `all`, setting it to `true` sets them to the empty
  string.
* What the `URIResolver` does not resolve is read directly if `XMLConstants.ACCESS_EXTERNAL_STYLESHEET` allows the
  scheme (default empty, so nothing; `all` without secure processing; a `jar:` URI needs its nested URI
  allowed too). A `URIResolver` that throws refuses the URI: `xsl:include`/`xsl:import` fail with XTSE0165,
  `document()`/`doc()` with FODC0002, `unparsed-text()`/`json-doc()` with FOUT1170, each with its message, and the
  `*-available` functions return `false`.
* External DTDs and entities are only read with the attribute `ATTR_LOAD_EXTERNAL_ENTITIES`, for stylesheets, modules,
  sources and documents alike: an `EntityResolver` (factory attribute `ATTR_ENTITY_RESOLVER`,
  `PhoxtrotTransformer.setEntityResolver`) is asked first, and the parser opens them itself only for the schemes of
  `XMLConstants.ACCESS_EXTERNAL_DTD` (default empty, `all` without `FEATURE_SECURE_PROCESSING`). Further attributes:
  `ATTR_SCHEMA_AWARE` (the `schema-location` of `xsl:import-schema` goes through the `URIResolver` and
  `ACCESS_EXTERNAL_STYLESHEET` like a module; the documents it references are read only if `file` is allowed),
  `ATTR_MAX_STEPS` and `ATTR_MAX_DEPTH` (the nesting depth of templates and functions, default 10,000,
  `XsltTransformRequest.UNLIMITED_DEPTH` for no limit but the stack; `PhoxtrotTransformer.setMaxDepth` per
  transformer).
* Not supported: `SAXTransformerFactory` (`TransformerHandler`, `TemplatesHandler`), StAX sources and results, and
  writing secondary results (`xsl:result-document`); these are available from `PhoxtrotTransformer.getLastResult ()`.
  With `FEATURE_SECURE_PROCESSING` a stylesheet with an `xsl:result-document` that has an `href` attribute does not
  compile (XTSE0010), as in Saxon (`XsltCompileOptions.setSecondaryResultsAllowed`).
  Initial templates, modes and functions need the phoxtrot API (`PhoxtrotTemplates.getExecutable ()`).

## W3C DOM bridge

`com.helger.phoxtrot.xdm.bridge` converts between W3C DOM and the phoxtrot tree without serialising:
`DomToXdm.convertDocument (aNode, sSystemId)` builds the tree of a DOM (namespace fixup for DOMs built with
`createElementNS`, DOM level 1 names, entity references expanded, ID attributes, unparsed entities, the document URI)
and `DomToXdm.convert` returns the counterpart of a given DOM node in it; `DomToXdm.convertWithMapping` also keeps
the way back from every XDM node to its DOM node (`DomNodeMapping.getDomNode`); `XdmToDom.toDocument`,
`toDocumentFragment` and `appendTo` write a tree, a subtree or a parentless node into a DOM with correct namespace
declarations; `XdmToSax.emit` writes a tree as SAX events, `XdmSaxWriter` the same events piece by piece. `XdmDomView` shows a tree as a read-only DOM without
copying it (`new XdmDomView (aDoc).getNode (aXdmNode)`, one DOM node per XDM node, `XdmDomView.getXdmNode` back), e.g.
to report a node an XPath expression matched to code that expects `org.w3c.dom` nodes.

## Command line client

`phoxtrot-cli` builds an executable JAR (`phoxtrot-cli-x.y.z-shaded.jar`, Java 21) for checking stylesheets,
expressions and schemas without writing Java code, e.g. in a build or CI step:

```
java -jar phoxtrot-cli-x.y.z-shaded.jar <group> <command> [options]
```

| Command | Description |
|---------|-------------|
| `xslt check STYLESHEET...` | Compile stylesheets and report their static errors with module, line and column, without running them. `--streamable` claims streaming and enforces the streamability rules (XTSE3430) |
| `xslt explain STYLESHEET...` | Compile stylesheets and print how they were compiled: per mode the template rules with the rule index bucket and the matcher of each pattern, the expressions of each template and function body, the purity of the functions, global variables, keys, and whether the result can be written while it is built. `--streamed` (claim streaming, list the streamability verdicts), `--format text\|xml` |
| `xslt run -s STYLESHEET [SOURCE]` | Run a stylesheet and write the principal result to `-o FILE` (deleted again if the run fails) or the standard output. `-p NAME=VALUE` and `--xparam NAME=XPATH` set parameters, `--initial-template [NAME]` and `--initial-mode NAME` select the start, `--streamed` reads the source as a stream, `--result-documents DIR` allows `xsl:result-document` with `href` and writes its results to `DIR` (UTF-8), `--trace` and `--trace-instructions` print what is entered. `xsl:message` and the trace go to the error output |
| `xpath check XPATH... / -f FILE...` | Compile expressions and report their static errors with line and column. `--declare NAME[=TYPE]` declares variables, `--static-typing` with `--context-type ITEMTYPE` raises type errors at compile time, `--xslt-functions` knows the XSLT functions |
| `xpath explain XPATH... / -f FILE...` | Compile expressions and print how they were compiled (early exit, name index, candidate and position predicates, memo, kept values, variable lookup), without evaluating them. `--declare NAME`, `--xpath10-compatibility`, `--xslt-functions`, `--format text\|xml` |
| `xpath streamability XPATH...` | The streamability verdict (XSLT 3.0 section 19) with posture, sweep and the construct that causes it; `--mode STREAMED\|BURST\|GROUNDED`, `--pattern` for match patterns, `--streamed-var NAME` |
| `xpath eval XPATH...` | Evaluate expressions against `-c FILE` (optional) and print each result; `--var NAME=VALUE`, `--xvar NAME=XPATH`, `--method adaptive\|xml\|json\|text`, `--indent` |
| `xsd check SCHEMA...` | Compile schema documents as one schema and report its error |
| `xsd validate --xsd SCHEMA FILE...` | Validate documents and report every error with line and column (`--max-errors N`); `xsi:schemaLocation` hints are not followed |
| `help [COMMAND]`, `generate-completion` | The help of a command; a bash/zsh completion script |

Shared options: `--ns PREFIX=URI` (XPath commands), `--xsd-version 1.0|1.1` (XSD commands, default 1.0),
`--schema-aware`, `--no-backwards-compatible` and `--static-param NAME=VALUE` (XSLT commands), `--threading MODE` and
`--max-steps N`, `-q`/`--quiet` and `-v`/`--verbose`. Names are `local`, `prefix:local` (with `--ns`; `xsl:` is
predefined for the XSLT commands), `Q{uri}local` or `{uri}local`; string values are `xs:untypedAtomic`, so they are
converted to the declared type.

Secure by default: only local files are read, never the network, without external entities, and only from the folders
of the files named on the command line (stylesheet, source, context document, schemas) and the `--resource-dir DIR`
folders. A refused access is reported as warning, and the engine then raises its error (XTSE0165 for a module, FODC0002
for a document). `--allow-file-access` allows any local file; only then are the schema documents that an
`xsl:import-schema` schema references read. `xsl:result-document` with `href` is rejected (XTSE0010) unless
`--result-documents` is given, and its results must stay inside that folder.

Exit codes: `0` success, `1` a check failed (static error, not streamable, invalid document) or a run raised an error,
`2` invalid command line, `3` technical error (I/O, unreadable source, unusable schema, no verdict of the validator).

`examples/basic` has an invoice with stylesheets, XPath files and an XSD 1.1 schema, and one script per command group
(see its `README.md`).

### Docker

`phoxtrot-cli/Dockerfile` builds an image with the client (Eclipse Temurin 25 JRE); the arguments of `docker run`
after the image name are passed to the client. Mount the files to work on to `/data`, the working directory of the
image:

```
docker run --rm -v "$PWD:/data" phelger/phoxtrot xslt check --streamable my.xsl
docker run --rm -v "$PWD:/data" phelger/phoxtrot xslt run -s to-html.xsl -o out.html invoice.xml
docker run --rm -v "$PWD:/data" phelger/phoxtrot xsd validate --xsd-version 1.1 --xsd invoice.xsd invoice.xml
```

Only files below the mounted folder are visible, so included modules and documents must be inside it too. The exit
code of the client is the exit code of `docker run`.

`docker/build-all.sh [version]` (run from `docker/`) builds the image `phelger/phoxtrot` of a released version for linux/amd64 and
linux/arm64 and pushes it, tagged `<version>` and `latest`; without the parameter, the version set in the script is used.
The `Dockerfile` (build argument `VERSION`, required) always downloads `phoxtrot-cli-<version>-shaded.jar` from the GitHub
release of the tag `phoxtrot-parent-pom-<version>`. A local build is never used, so that no local files end up in the image.
Pushing needs a `docker login` first. The image contains an AOT cache of JDK 25 (classes loaded and linked ahead of time), created when the image is built
by a training run (an XSLT transformation of `examples/basic` of the release) - every run starts considerably faster.

## Performance

[docs/PERFORMANCE-GUIDELINES.md](docs/PERFORMANCE-GUIDELINES.md) describes how to use the API and how to write XPath
expressions, match patterns and stylesheets that phoxtrot compiles and runs efficiently, and which patterns defeat
its optimisations. `CompiledXPath.explain ()`, `XsltExecutable.explain ()` and the CLI commands `xpath explain` and
`xslt explain` show which of them a given expression or stylesheet gets. The JMH workloads are in
`phoxtrot-xslt-benchmark`, the reports in `docs/benchmarks/`.

## Implementation-dependent values

* `fn:generate-id` returns `d`, the number of the node's tree in the run, `n` and the number of the node in that tree,
  both counted in the order the identifiers are first requested (`d1n1`, `d1n2`, `d2n1`, ...). The values differ from
  Saxon's (which also differ between Saxon's tree models), so output that contains them, such as the
  `active-pattern/@id` of an SVRL created by the ISO Schematron skeleton from abstract patterns, differs between
  processors; compare such output with the generated IDs normalised.

## Known deviations

* Streamed `xsl:merge` (streaming claim only): two numbers of a merge key are compared as the `lt` operator promotes
  that pair, not as the most specific type of all values of the key (XSLT 3.0 section 13.1.2), because the values of
  the records not read yet are unknown without buffering the inputs.
  The order differs from the buffered merge only for a key with `xs:decimal` or `xs:integer` values together with
  `xs:double` or `xs:float` values; a cast in the merge key (`select="xs:double(@k)"`) avoids the difference.

## Origin and acknowledgements

This library is a port of [go-xslt](https://github.com/tim-riep/go-xslt) by Tim Riep (Apache 2.0), a from-scratch Go
implementation of XSLT 3.0, XPath 3.1 and XSD. Its architecture, its test strategy and large parts of its behaviour are the
basis of this project. See [NOTICE](NOTICE).

# News and noteworthy

v0.7.0 - work in progress
* Requires at least ph-commons 12.9.2
* XML is now parsed with [ph-xml-parser](https://github.com/phax/ph-xml-parser) 0.9.0 instead of the JDK parser, on
  every path that reads a document (`XdmParser`, the JAXP adapter except a `SAXSource` with its own `XMLReader`, and
  `XdmStreamReader` for streamed runs).
  It parses faster and applies XML 1.0 (5th edition) as phoxtrot does elsewhere: names that the 4th edition rejects,
  such as U+09EA or emoji in element names, are now read instead of failing with an explanation.
  The rules of the XML declaration that phoxtrot applied in front of the JDK parser (encoding names, versions `1.x`,
  Java encoding names in streamed runs) and the guard against the XML 1.1 scanner bug of the JDK are done by the
  parser itself now; the readers for them were removed.
  Adds the dependencies `ph-xml-parser-core` and `ph-xml-parser-stax` to `phoxtrot-xdm`.
  One W3C XSLT 3.0 case fails until ph-xml-parser reports the system IDs of unparsed entities as written
  (`unparsed-entity-50`, phax/ph-xml-parser#10)
* New `CachingResourceResolver` (`com.helger.phoxtrot.xpath.context`, public API): wraps any `IResourceResolver`
  and keeps the documents and texts it returns across runs, numbered and indexed and shared by concurrent runs, for
  files a stylesheet reads in every run (localisation files of the HL7 CDA stylesheet and DocBook; suggestion S93).
  Opt-in: XSLT only requires documents to be stable within one run
* Fixed: `system-property('xsl:product-version')` gave `0.1`; it now gives the version of the build (suggestion S91)
* Fixed growth that was faster than linear, found with the new scaling probe of the benchmark module (`MainScaling`):
  steps with a literal position (`following-sibling::x[1]`, `ancestor::x[1]`, `preceding::x[1]`) and existence
  checks of sibling, ancestor, preceding and following steps stop at the node they need; `$nodes/preceding::x` walks
  the axis once; `fold-left`/`fold-right` with an accumulating function (`($a, E)`) and `map:merge` with
  `combine` take linear time; general `=` of two long sequences and candidate predicates with many values use hash
  sets; calls and filters over absolute paths in predicates (`(//item)[last()]`) are kept per document; deeply nested
  calls, arrow chains and `let`/`for` expressions compile in linear time
* Fixed XSLT growth that was faster than linear, found with the XSLT cases of the scaling probe: the namespace fixup of
  deep result trees and the namespaces of shallow copies of deep trees no longer walk up to the root per element;
  positional patterns (`item[last()]`, `item[position() mod 2 = 0]`) and key patterns (`key('k', 'A')`) no longer
  collect their candidates per node; modes with thousands of rules told apart by a value (`item[@n = '1']`) keep
  their value index
* `PhoxtrotVersion` now reads the version via `BuildVersionInfo` from ph-commons 12.9.2
* Renamed `PhoxtrotVersion` to `CPhoxtrotVersion` (incompatible change, no deprecated alias)
* Faster keys (suggestion S88, from the comparison with Saxon-HE and Dagný): string values are kept without a new
  prefixed string per node and lookup, `use="@a"` and `use="c"` read untyped nodes directly, a value with one node
  needs no list, the entries are no longer sorted (they are built in document order), and `key()` with one untyped
  node takes its string value without atomising
* The html and xhtml methods with `include-content-type` (the default) write the result while it is built too, when it
  goes to a stream or writer and is not indented: only the `head` element is held back until it is complete
  (suggestion S85)
* Fixed: a result written to a SAX `ContentHandler` while it was built could report the `xmlns=""` undeclaration of an
  element in no namespace below a default namespace after the element's other namespace declarations (the order of
  the complete tree is: first the element name's)
* The html content errors SERE0014 and SERE0015 are raised by the serializer while it writes, so `fn:serialize`
  raises them too, and an XSLT result is no longer walked for them before serialisation (suggestion S85)
* Faster template rules (suggestions S87 and S90): the calls of one `xsl:apply-templates` share one state per rule,
  `[@a]`/`[a]` on the last step of a pattern are tested on the node without a context, the other last-step
  predicates share one context per node across the rules of a mode, and rules whose patterns need element names the
  document does not contain (`x//*[@y]`, as Schematron rules for other document types) are skipped for its nodes
* Faster built-in shallow copy (suggestion S86): no sequence and no new context per child, no base URI walk to the
  root for every copied element, text copied without an intermediate node; `xsl:copy` makes the base URI walk only
  for a copy that can stay parentless too
* Fewer temporary objects in serialisation and simple content (suggestion S89): the start tag buffers are reused,
  `xsl:value-of` of one untyped node writes its string value directly, an attribute value template of two parts
  needs no builder
* Benchmark: the XSLT and Schematron workloads can also run on Saxon-HE 12 and 13 and on Dagny, through JAXP and
  through each processor's own API (`compare-processors.sh`, Java 25)
* Benchmark cases `schematron`/`scope-rules`, `scope-paths` and `scope-names`: one scope check written as rules and as
  disjunctions of `self::` tests and parent chains
* Faster disjunctions of `self::` name tests and parent chains (suggestion S76, Schematron scope checks in one rule):
  `and`/`or` chains are one loop without boolean sequences (also `not(...)`), an `or` of four or more operands that
  start with `self::N` or `parent::N` evaluates only the operands of the names of the context node and its parent,
  and `self::`/`parent::` steps in conditions test their one node directly
* XSD validation: element-only content, empty content and nilled elements no longer accept Unicode white space other
  than space, tab, CR and LF (such as U+00A0 or U+3000) as white space (cvc-complex-type.2.3)
* Serialization: with the xml and xhtml methods, a character the XML version does not allow is now SERE0006 in
  comments, processing instructions and text with disable-output-escaping too (XML 1.0: the C0 controls; XML 1.1: the
  C0 controls and the C1 controls other than NEL, which XML 1.1 allows only as character references); U+0000, U+FFFE, U+FFFF and unpaired surrogates are SERE0006 with both versions
* `XdmParser` (bytes, streams, files): a document whose XML declaration has a malformed encoding declaration (a quote
  inside the value, no quotes) is no longer read as UTF-8 but rejected by the parser
* New `IXdmNode.addAttributes (IXdmNode [])`: appends several parentless attributes at once
* Faster from the ideas of go-xslt 0.5.0 (suggestion S77):
  * XSLT: `xsl:copy` and the shallow-copy rule share the in-scope namespaces of the nearest declaring element, template
    rules whose patterns read only the node kind (`@*|node()`, `*`, `text()`) are answered from the kind of the node,
    `key()` reuses the resolved name and index of the last two lookups, and literal and deep-copied attributes are added
    with one array
  * XPath: `tail`, `subsequence` without length, `remove($s, 1)` and `[position() > n]` share the items of their
    argument when they keep at least half of it (a recursion over the rest of a sequence is linear instead of
    quadratic); `sum`, `avg`, `min` and `max` over untyped nodes read the numbers from the strings; a general `=` or
    `!=` of one string or untyped value against strings and untyped nodes compares strings, also without a literal;
    `translate` and `format-date` names without extra copies
  * JSON: `fn:parse-json`, `fn:json-doc` and `fn:json-to-xml` take a string without escapes as written,
    `fn:parse-json` needs one map lookup per member, maps of many entries build their hash trie in one pass, and
    `fn:json-to-xml` with `duplicates=retain` and `fn:xml-to-json` for arrays and small maps collect no key set
  * Serialization: the xml method writes start tags in place when no character map, normalisation,
    cdata-section-elements, suppress-indentation or indentation applies; JSON strings are written in runs
  * XSD: plain string types without facets, the common `xs:date`/`xs:dateTime` forms and elements without attributes
    are validated with less work
* Benchmark group `json` (`parse`, `lookup`, `json-to-xml`, `xml-to-json`), cases `xslt`/`identity-rule` and
  `xpath`/`aggregates`, `string-equals`, `translate`, `format-date-names`
* XSD validation corrected as go-xslt 0.5.1 reads the W3C texts (suggestion S79); a document that was accepted before
  can be reported as invalid now:
  * a child is governed by the declaration of the particle it matched, not by the last declaration of its name in the
    content model (`nillable`, default and fixed values, `block` and identity constraints can differ between them)
  * an `xs:key` field that selects an element declared `nillable` is invalid, also when the element is not nilled
    (cvc-identity-constraint 4.2.3)
  * an empty element counts with the default or fixed value of its declaration in `xs:key`, `xs:unique` and
    `xs:keyref`
  * a nilled element selected by a field has no value: `xs:unique` accepts it, `xs:key` does not, and an `xs:keyref`
    is not checked for it in XSD 1.1 and finds no matching key in XSD 1.0 (go-xslt's reading, the 1.0 text does not name
    the case)
  * a nilled element is still checked for an abstract type, its own identity constraints and, in XSD 1.1, its assertions
    (with an empty `$value`)
  * the default or fixed value of an empty element must be valid for the type its `xsi:type` names (cvc-elt 5.1.1), an
    element with a fixed value has no element children whatever its type (cvc-elt 5.2.2.1), and XSD 1.1 assertions see
    a supplied default or fixed value as `$value` and as text
  * white space is character content: an element of only white space takes no default and does not satisfy a fixed
    value, fixed mixed content is compared as written, and in XSD 1.0 too empty content and nilled elements accept no
    white space; a reference to an empty group is element-only content, not empty content
  * with `XsdValidationOptions.setFollowSchemaLocationHints (true)`, hints that name only documents of the compiled
    schema set no longer compile the schema again
* `xsl:key` with numeric key values: a node is found exactly when its key value is equal to the requested value under
  `eq` (XSLT 3.0 section 20.2.2), also for composite keys; decimals and integers that differ only after about the
  sixteenth digit no longer match each other (they were indexed by their `xs:double`)
* `xsl:sort`, `xsl:perform-sort`, the sorted groups of `xsl:for-each-group` and `xsl:merge` compare all numbers of a
  sort key column with one comparison (XSLT 3.0 section 13.1.2): with `xs:decimal` and `xs:double` values mixed, all are
  compared as `xs:double`, with `xs:float` (and no double) as `xs:float`; for `xsl:merge` over all merge inputs, a
  streamed merge source still compares pair by pair
* `AtomicCaster.toFloat` and `AtomicComparator.getCanonicalNumber` are public
* XSLT30 gate: `date-018` is an accepted failure (it expects 23 December 2026 to lie in the future)
* Corrections of go-xslt 0.5.2 (suggestion S79 for XSD 0.5.1 above, S80 here); XSD validation is stricter again:
  * XSD identity constraints: a keyref also finds keys declared on descendant elements (XSD 1.1 section 3.11.5 hands
    their tables up), absent attributes with a default or fixed value count in fields, key values are compared by value
    (a union value by its first accepting member, a list of one item equals that item, 0 equals -0), and keys of an
    element typed by `xs:alternative` are compared in the selected type
  * XSD content models: in XSD 1.1 an element particle takes a child before a competing wildcard (validation-path), a
    particle with `maxOccurs="0"` is no part of the content model, and a group repeated a fixed number of times is no
    longer reported as ambiguous against itself
  * XSD instances: `xsi:type` on a union-typed element must name a type derived from a member and governs an undeclared
    element under a strict wildcard; QName and NOTATION enumerations (also in unions and lists) compare expanded names
  * XSD schemas: a chameleon include rewrites every QName reference (also keyref `refer` and `substitutionGroup`) once
    per adopting namespace; `xs:redefine` applies right after the original component is built; one attribute use
    reached through two attribute groups is no collision, and an extension may not redeclare an attribute of its base;
    type alternatives of local elements and members of a substitution group must derive from the declared or head type;
    facet values are checked against the base type with all its facets (enumeration on `xs:boolean` and whiteSpace on a
    union are rejected, minExclusive may equal maxExclusive); the inline simple type of a simple content restriction
    must derive from the base's content type
  * XSD schema documents: unbound QName prefixes, XSD 1.1 constructs in a 1.0 schema, `targetNamespace` together with
    `form`, an `xs:alternative` without exactly one type, whiteSpace values outside the vocabulary and (XSD 1.1) a
    missing substitution group head are errors
  * XSD 1.1: a complex type restriction is checked by what the two content models accept (Content Type Restricts,
    section 3.4.6.4), also for `xs:all` and open content; very large models fall back to the particle comparison
  * XSD 1.1: circular attribute group references are allowed, and `xsi:type` must derive from the type the type
    alternatives select
  * XSD: `xsi:nil` must be a valid `xs:boolean`; fixed values of type `xs:QName`/`xs:NOTATION` compare as expanded
    names; a union only stands for its member types while neither it nor a union it restricts has facets or assertions
  * XSD: faster union validation (no exception for a member whose primitive type refuses the value) and bounding facets
    cast once per type
  * XSD conformance: `particlesZ026` (XSD 1.1) passes now
* Corrections of go-xslt 0.5.3 (suggestion S81):
  * XPath 1.0 compatibility mode applies only to static function calls (not to dynamic calls, partial application,
    inline function results or the arguments and results of stylesheet functions), as XPath 3.1 section 3.1.5.2 and
    XSLT 3.0 section 10.3.2 say
  * In XPath 1.0 compatibility mode `fn:number` is applied only to arguments whose parameter type is `xs:double`, as
    XPath 3.1 section 3.1.5.2 says (incompatible change): XSLT 1.0 stylesheets that pass a non-numeric string to
    `round`, `format-number` and other functions with `xs:numeric` parameters now get XPTY0004 (FORG0001 for untyped
    values) instead of NaN; the W3C cases written for the XPath 2.0 rule (QT3 `numberformat15/38/41/42`, xslt30-test
    `backwards-022`, `format-number-014/035/038/039/040/041`) are accepted failures
  * A stylesheet function in an XSLT 1.0 region that returns the wrong type raises XTTE0780; a static variable of the
    wrong type raises XTTE0570; `new-each-time="no"` gives identical results for equal map and array arguments
  * `fn:transform`: `build-tree="no"` delivers raw by default, serialization parameters apply to the principal result
    only, and an entry of `()` resets to the `xsl:output` default
  * `json-node-output-method` accepts only xml, xhtml, html and text (SEPM0016); a date picture with anything other
    than a width modifier after its last comma is FOFD1340; a reserved-namespace prefix in
    `xsl:extension-element-prefixes` of a literal result element is XTSE0085; `xsl:merge-source/@for-each-source`
    holding a map or function is FOTY0013; `document()` with a fragment identifier that is no XPointer is XTDE1160
  * Documents with a leading colon in a name or a colon in a processing instruction target are refused
    (`fn:parse-xml`: FODC0006); `XdmTreeBuilder.startElement`/`processingInstruction` declare `SAXException`
  * Serialization: the html and xhtml methods escape all URI attributes of Serialization 3.1 Appendix D, a character map
    whose replacement the encoding cannot represent is SERE0008, and attributes, maps and functions at the top of a
    secondary result or inside an array at the top of any result are SENR0001
  * Packages: a component that a used package keeps to itself no longer takes the place of a homonym in another
    package, whatever the order of the `xsl:use-package` elements; overrides: an absent `as` counts as `item()*`
    (XTSE3070), a streamable attribute set must be overridden by a streamable one, a template rule added to a final
    mode through `default-mode` is XTSE3060, homonymous declarations are XTSE3055; `xsl:accept component="*"` with a
    name that is not a wildcard is XTSE3032, naming a private component XTSE3040; package versions such as `1-alpha-2`
    are accepted; `xsl:expose` in a stylesheet with a version above 3.0 is ignored (forwards-compatible processing)
  * `xsl:strip-space`/`xsl:preserve-space` apply per package (XSLT 3.0 section 4.4) to `fn:doc`, `fn:doc-available`,
    `fn:collection`, `document()` and `xsl:source-document`; the nodes of a collection are stripped too
    (`collection-006`, `document-2401`, `document-2402` pass now)
  * Strict and lax validation take a top-level declaration missing from the imported schemas from the host schema of
    its namespace (`XsltCompileOptions.hostSchemas`, section 25.4.1.1; `catalog-005`, `catalog-005b` pass now)
  * Streamability: two consuming operands of a literal result element give XTSE3430 in a streamable
    `xsl:source-document`, array constructor members have navigation usage, and `xsl:call-template` to a template
    with `xsl:context-item use="absent"` adds no context operand (`si-fork-951`, `si-fork-954`,
    `sx-square-array-201` pass now)
  * XSD: `xs:override` children are checked like top-level components; the governing declaration is found in content
    models too large to unroll and with open content; `$value` of a list of unions and of a union with a list member;
    type tables compare by equivalence; an element of simple type cannot be restricted to a complex type that extends
    it; fixed values compare as values (also bounds in another lexical form); attribute wildcard unions, `##defined` and
    name exclusions follow the wildcard algebra of the specification; an `xs:all` member shared by two particles of a
    restriction counts for both; a redefined attribute group must restrict the original's wildcard; redefine circles of
    three documents and more are found; a key field on an attribute matched by a wildcard compares the typed value; an
    abstract element under a strict or lax wildcard is invalid; a defaultAttributes group the type also references is
    no `ct-props-correct.4` error; error codes `src-ct.4`, `src-import.1`, `c-props-correct.1` (1.0) /
    `sch-props-correct.2` (1.1)
  * XSD conformance: `s3_4_2_4si03s` (XSD 1.1) is an accepted failure: XSD 1.1 allows the circle of attribute groups
    it expects to be an error (Structures 1.1 section 3.6.2.1)
  * `XsdSchemaView.getType` names every built-in type of the schema's version; a union type with facets is no pure
    union type for `element(*, T)`/`attribute(*, T)` (new default method `IXdmTypeDefinition.hasUnionFacets`)
  * Deep copies of literal result elements share their namespace declaration maps
* Corrections of go-xslt 0.6.0 (suggestion S82): an encoding name in the XML declaration that is not an `EncName`
  (XML 1.0 production 81, e.g. `encoding=""`, `" UTF-8"`, `"8bit"`) is refused as not well-formed also for documents
  read from characters (strings, readers, `fn:parse-xml`, stylesheet text, `XsdSchema.validateText`, JAXP reader
  sources, `XdmStreamReader`) and from bytes with a caller-given encoding; a document declaring a version `1.x` other
  than 1.0 and 1.1 (e.g. `<?xml version="1.2"?>`) is processed as XML 1.0, as XML 1.0 section 2.8 requires, instead of
  being refused (positions unchanged; not for UCS-4/EBCDIC, sources the JDK opens itself and external entities)
* `xsl:evaluate` in a library package whose `xsl:strip-space`/`xsl:preserve-space` differ from the top-level package
  reads `fn:doc`, `fn:doc-available` and `fn:collection` with that package's whitespace stripping (XSLT 3.0 sections
  4.4 and 10.4.2); `document()` is no longer available in the target expression of `xsl:evaluate` (XTDE3160, section
  10.4.1); neither are the other XSLT-defined functions of the fn namespace (appendix G.2: `key`, `accumulator-before`,
  `accumulator-after`, `copy-of`, `snapshot`, `stream-available`, `available-system-properties` were still available)
* Back-references under the regex `i` flag compare characters as F&O 3.1 section 5.6.2 defines case variants, not by
  Java's case folding (e.g. U+0130 no longer matches `i`, U+FB05 matches U+FB06); back-references to a group inside a
  repetition are fixed (`matches('a', '^(a)*\1$')` was true); `XPathRegex.matcher` returns an `XPathRegexMatcher`
  with XPath group numbers instead of a `java.util.regex.Matcher`
* An XML declaration whose encoding literal contains `>` is refused on every read path (one byte stream path accepted it)
* Template rules are also selected by the value of an attribute or child element (suggestion S83): a mode's rule index
  keeps rules whose last step compares `@a` or a child `c` with string literals (`ram:Tax[ram:CategoryCode = 'S']`,
  `cbc:ID[@schemeID = '0088']`, `*[@type = ('a', 'b')]`) by that value, so an element is only tested against the rules
  that accept its value (codepoint collation, outside XPath 1.0 compatibility mode, untyped input); explain shows
  `index-value`/`index-values`; new `XsltPattern.getValueConditions ()` and record `PatternValueCondition`
* Validation of an already parsed document (suggestion S84): `XsdSchema.validateNode (IXdmNode[, XsdValidationOptions])`
  validates a document node (or an element as the validation root) with the result of its text, so one parse serves
  several validations and further processing such as Schematron; error lines only for a tree parsed with
  `XdmParser.setRecordLocations (true)`; the tree is only read (several threads may validate it at once), a tree not
  numbered in document order is validated as a numbered copy; `XsdSchema.assessNode` is the same variant of
  `assessText`; new `IXdmNode.isDocumentOrderAssigned ()`; `-Dxsd.validateNode=true` makes `XsdNativeIT` validate every
  instance as a parsed tree too
  * The typed value of an element whose complex type has an empty model (`<xs:sequence/>`) is the empty sequence
    (it raised FOTY0012)
  * Serialization: `fn:serialize` raises SEPM0004 and SEPM0016 as XSLT does; an unsupported `normalization-form` is
    SESU0011; an element or attribute name the encoding cannot represent is SERE0008; html method: HTML5 boolean
    attributes are minimised, `keygen` is void, no HTML5 DOCTYPE after leading text, `cdata-section-elements` only in
    XML islands; a missing parameter document is ignored, an ill-formed one is SEPM0017
  * XSLT static errors: XTSE0260 for content in an element that must be empty, XTSE0020 for
    `xsl:mode visibility="abstract"`, XTSE0010 for a required `xsl:param` with content, XTSE3520 (instead of XTDE0700
    at run time) for an implicitly mandatory `xsl:iterate` parameter
  * Date pictures: a lone `]` is FOFD1340, a second modifier follows any first modifier (`[f1o]`, `[hwa]`), `[P1]`
    gives the name; `math:pow` with an integral exponent is correctly rounded (`math:pow(10, -5) eq 1e-5`)
  * Casting: a duration overflow is FODT0002, a value that no member type of `xs:numeric` accepts FORG0001
  * The case variants of the regex `i` flag follow F&O 3.1 section 5.6.2 (`matches('ı', 'i', 'i')` is true);
    back-references with the `i` flag still compare as `java.util.regex` does
* Build: `mvn install -Pcoverage` measures the test coverage with JaCoCo and fails a module below 80% of the
  instructions (90% for `phoxtrot-xdm`, `phoxtrot-xpath`, `phoxtrot-xsd` and `phoxtrot-xslt`; all modules except the W3C conformance
  harnesses); more tests for the command line client and the JDK schema provider
* JDK schema provider (`JdkSchemaProvider`): the item type of a list type now derives from the type it names
  (`xs:int` for a list of `xs:int`), and a list type and its item type are no longer derived from each other

v0.6.1 - 2026-12-11
* Faster template rule matching (suggestion S69): the direct pattern matcher no longer tests the last step twice,
  decides node kinds by type checks, and evaluates predicates that cannot be a number by their effective boolean value
  (early exit) with one focus context per step
* A general comparison `=`/`!=` with string literals (`normalize-space(@code) = 'S'`, `@type = ('A', 'B')`) compares
  strings directly when the other operand gives strings, untyped atomic values or untyped nodes (codepoint collation)
* The template rule search takes one candidate list per element or attribute name, merged when the rule index is
  built, and a step union whose tests depend on the node kind alone (`@*|*|comment()|processing-instruction()`, the
  walk of every Schematron pattern) decides each node by one kind check
* Benchmark case `schematron`/`samepath`: rules with the same steps and different predicates
* `docs/PERFORMANCE-GUIDELINES.md` has a new section "Reading input documents": how to pass a stylesheet and a source
  document from a `byte []`, an `InputStream`, a `File`/`Path` or a parsed tree, natively and through JAXP, with
  measured parse times
* New `XdmParser.parse (byte [], String)`, `parse (InputStream, String)` and `parse (Path, String)`: a document in UTF-8
  (by its byte order mark, its XML declaration or the XML default) is decoded by the JDK instead of the SAX parser,
  any other one by the parser as before. `parse (Path)` reads the whole file this way, and so does the JAXP adapter for
  a `StreamSource` with a byte stream or only a `file:` system ID. On a 913 KB invoice: 19 % faster than the bytes as
  an `InputSource`, 28 % faster than `parse (Path)` before
* New `XdmParser.parseUtf8 (byte [], String)` for bytes the caller knows to be in UTF-8: decoded by the JDK without
  looking at the start of the document, a UTF-8 byte order mark skipped, the XML declaration's encoding ignored
* Strings are read through `StringReader` instead of `NonBlockingStringReader`, which copies the string first
  (stylesheet text of `XsltCompiler.compile`, `fn:transform`, packages, schema texts)
* New: an XPath 2.0 language check (suggestion S72). `StaticContext.setXPath20WarningListener` reports every XPath
  3.0/3.1 construct (`!`, `||`, `let`, `=>`, inline functions, function references and dynamic calls, maps, arrays,
  lookups, `Q{uri}local`, function/map/array tests, `namespace-node()`, the XSLT 3.0 pattern forms) and every function
  outside F&O 1.0 and XSLT 2.0 (by name and arity; `math:`, `map:`, `array:`) with its position to a new
  `IXPathLanguageWarningListener`, `StaticContext.setXPath20Strict (true)` rejects them (XPST0003, XPST0017). For XSLT,
  `XsltCompileOptions.setWarnOnNewerLanguage (true)` with a new `XsltCompileOptions.setCompileWarningListener`
  (`IXsltCompileWarningListener`, `XsltCompileWarning`) reports them for elements of version 2.0 with the location
  of the element. Both are off by default and change nothing at run time
* General `=` against a long sequence (64 or more items, suggestion S71): the hash index of the sequence now also
  answers untyped nodes and values and several strings (`@currencyID = $ISO4217`, and the code list form
  `some $c in $ISO4217 satisfies @currencyID = $c`), not only one typed atomic value; it is built on the second
  comparison of the same sequence in a run, so a sequence compared only once is no longer indexed and kept for the rest
  of the run. With 64 or more string literals (`@code = ('AED', 'AFN', ...)`) the literals are a hash set
* Expression tracing (suggestion S73): an `IXsltTraceListener` whose new `isTraceExpressions ()` returns `true` gets
  every match attempt of a template rule pattern (`onPatternMatchEnter`/`onPatternMatchLeave`, with the result), every
  evaluation of an XPath expression of the stylesheet (`onExpressionEnter`/`onExpressionLeave`, with
  `XsltTraceExpression`: element, attribute, source text and location) and of every global variable and parameter
  (`onGlobalVariableEnter`/`onGlobalVariableLeave`, `XsltTraceVariable`). The leave calls carry the steps counted in
  between (instructions plus XPath steps), a cost measure that does not depend on the machine. A run without it is
  unchanged
* New `StaticContext.resolveQName (String)` (suggestion S74): resolves `local` (no namespace), `prefix:local` and
  `Q{uri}local` against the namespaces of a static context (FOCA0002 for an invalid lexical form, XPST0081 for an
  unbound prefix); the command line client uses it for the names on its command line, so `xml:` names are accepted
  there now, a prefix bound to the empty namespace is refused, and the URI of a `Q{uri}local` name is whitespace
  collapsed as in XPath
* New `IXdmNode.forEachDescendantOrSelf (boolean, Consumer)` (suggestion S75): an iterative, read-only walk over a node
  and its descendants in document order, the attributes of each element optionally directly after it, that neither
  needs nor changes the document order numbering

v0.6.0 - 2026-12-05
* New: explain how an expression or a stylesheet was compiled. `CompiledXPath.explain ()` and
  `XsltExecutable.explain ()` return an `ExplainNode` tree (new public type, written as indented text or XML) with,
  per compiled node of an expression, the fast paths it takes (early exit and how existence is decided, the name
  index, candidate, position and existence predicates, the memo of calls and filters, values kept across runs,
  constant sequences and maps, slot or name lookup of variables), and per mode the template rules in search order with
  their rule index bucket (by name, by parent name, by node kind, every node) and the matcher of each pattern path
  (direct, search with the last-step pre-test, search); further the purity of stylesheet functions with their body
  expressions, global variables, keys (built from the name index or by a tree walk) and whether the principal result
  can be written while it is built. Explain adds no field and no test to the evaluation paths; it changes nothing a run reads (property tests in `phoxtrot-xpath` and `phoxtrot-xslt`)
* New: `XsltCompileOptions.setExplainBodies (true)` keeps the expressions of template bodies and of stylesheet functions
  that are not pure for the explanation, which then lists them per template rule, named template and function, grouped
  by the instruction or literal result element they are written on (off by default: without it a compiled stylesheet
  keeps nothing for an explanation, and the explanation names the templates only)
* New: with the streaming claim, the explanation lists the streamability verdicts (per mode declared streamable whether
  it is guaranteed streamable, the streamable accumulators, the `xsl:source-document` and `xsl:merge` executed streamed)
* New CLI commands `xpath explain` and `xslt explain` (`--format text|xml`); `xslt explain` always lists the bodies,
  `--streamed` claims streaming for the verdicts
* `XsltExecutable` has a new default method `explain ()` (throws `UnsupportedOperationException` for other implementations)
* `IXPathFunction` has a new default method `getExplainKind ()`: the kind of function an explanation names for a call
  that is no built-in function (`function="host"` by default, `"stylesheet"` for `xsl:function`)
* The modules are on version 0.6.0-SNAPSHOT (new public API)
* New: the system property `phoxtrot.stack.size` (`LargeStackRunner.SYSTEM_PROPERTY_STACK_SIZE`, in bytes, at least
  16 MB) sets the stack size of the large-stack worker threads (default 2 GB, `LargeStackRunner.getStackSize ()`).
  The unit tests run with 256 MB: unwinding a stack overflow through JIT-compiled frames takes native memory of about 5
  to 6 times the stack size, which the JVM keeps, so the tests that provoke an overflow on a 2 GB worker made the test
  JVM grow to about 13 GB and the GitHub runners lose contact (JDK 21 and 25)
* `IXdmNode` has a new default method `isSharingDeclaredNamespaces (IXdmNode)` (identity of the declaration maps).
  Literal result elements with the same namespace declarations share one map per compilation, and writing a result to
  a DOM or as SAX events skips the declarations of an element that shares those of a sibling already found bound
  (Schematron SVRL: every `svrl:fired-rule` repeats all namespaces of the stylesheet); a name test decides the node kind
  by a type check. Peppol ViDA TDD 1.1 of phive-rules about 7 % faster
* Benchmark switch `-Dphoxtrot.bench.explain=true` (`phoxtrot-xslt-benchmark`): every workload explains its compiled stylesheet or expression before the measured runs

v0.5.2 - 2026-12-05
* The pattern `/` is decided without the general path search (a parentless document node).
  Every node that the built-in rules of a mode with a `match="/"` template walk is tested against it, as in every Schematron XSLT (`<xsl:apply-templates/>` per pattern); FACTUR-X 2.1 EXTENDED of phive-rules runs about 12 % faster
* A template rule whose pattern cannot match a node of a kind (`text()`, `/`, `@*`) is no longer tested for such nodes: the rules of a mode that name no element or attribute are also kept by node kind.
  The walk of the built-in rules (an element tested against `text()` and `/`) gets cheaper; FACTUR-X 2.1 EXTENDED of phive-rules runs another 10 to 20 % faster, Svefaktura and the EHF order agreement about 10 %
* `some $code in $codes satisfies $code = @unitCode` (the code list checks of Schematron) is evaluated as one general comparison, with `@unitCode` evaluated once instead of once per code; Peppol Logistics T120 of phive-rules runs about 30 % faster
* Template rules whose pattern names the parent of the nodes it matches (`/ubl:OrderResponse/cbc:Note/*`, the checks for unknown elements of Schematron) are only tested for nodes with such a parent
* A path pattern with a descendant step (`a//*[b]`) tests the predicates of its last step before it searches the ancestors, without allocating a search for a node they reject, in one context per candidate (new `DynamicContext.withFocusAndCurrentItem`) and by their effective boolean value where they cannot be a number
* `exists(@a)`, `[b]`, `empty(text())` and the like (a single attribute or child step without predicates) look at the attributes or children directly instead of collecting them; the `schematron`/`descendant` benchmark allocates 70 % less and runs 20 % faster
* Less allocation per template invocation: the start state of the templates an `xsl:apply-templates` invokes is kept, a rule that invokes itself keeps its state, and the context of a built-in rule is created in one step (Svefaktura of phive-rules allocates a third less)
* `XdmToDom` creates the map of namespace declarations of an element only when the element declares one
* New benchmark workload `schematron` (`phoxtrot-xslt-benchmark`) with stylesheets of the shape of the ISO Schematron skeleton: rules on exact names, code list checks, rules for the children of a named parent and rules with a descendant step.
  Against 0.5.1 they run 1.4 to 11 times faster
* New document `docs/PERFORMANCE-GUIDELINES.md`: how to use the API and how to write XPath expressions, match patterns and stylesheets that phoxtrot runs efficiently
* Fixed the result check of the benchmark case `compile`/`xslt` (13 stylesheets since `muenchian`); the benchmark POMs use the current snapshot version

v0.5.1 - 2026-12-02
* The Docker image contains an AOT cache of JDK 25, created by a training run when the image is built, so that every run starts considerably faster
* Fixed the Docker image for a non-root user (`--user`): the folder of the JAR was not accessible
* The Docker image sets `-Djava.security.egd=file:/dev/urandom`, `-XX:MinRAMPercentage=50 -XX:MaxRAMPercentage=80` (the heap follows a memory limit of the container) and the label `org.opencontainers.image.version`
* **Security: the Docker image now blocks the 16 compromised eMudhra intermediate CA certificates.**
* The Docker image is only built from the JAR of the GitHub release (`docker/build-all.sh <version>`, build argument `VERSION`); the snapshot builds from the local `target/` were removed
* Renamed the Docker build script `docker/build.sh` to `docker/build-all.sh`
* Faster predicates that compare an attribute, a child element, the context node or `string()` of one with a value that is the same for every candidate (`$all[@name = substring($param, 2)]`): the value is evaluated once per filter and compared as a string, without the generic comparison per node; `[@a]` and `[a]` test the attributes or children directly.
* A filter expression whose value depends only on variables bound outside a loop (`$all[@name = $last]`, `count($all[@name])` in an `xsl:for-each`) is evaluated once while its variables keep their bindings, like the built-in calls before; a call over such a filter no longer counts as reading the focus
* New benchmark workload `filter` (`phoxtrot-xslt-benchmark`) with these predicate filters, modelled on the parameter lookup of SchXslt's `expand.xsl`; they run 3.5 to 10 times faster, the two that are the same for the whole loop 130 to 400 times
* A predicate that compares `position()` with a value that is the same for every item (`$seq[position() > 1]`, `[position() le $n]`, `[position() = 2 to $n]`) keeps a subsequence, without evaluating the predicate per item
* A node sequence that passed a parameter or variable type such as `element(p)*` keeps that knowledge, and so do its subsequences (`$s[position() > 1]`, `tail($s)`, `subsequence($s, 2)`): passed to an equal type, its items are not checked again (new `XdmSequence.getItemTypeMark`/`getWithItemTypeMark`, for the type matching).
  A recursion over the rest of a parameter list no longer checks the whole rest on every level
* Integer comparisons of values that fit into a `long` (positions, lengths, counts, also as sort keys) no longer go through `BigInteger`; `xsl:sort` no longer converts every numeric key to `xs:double` per comparison to test for NaN and keeps its key values in one array
* An `xsl:for-each` whose body is only `<xsl:sequence select="."/>` (sorting a sequence in XSLT 2.0) adds its items at once, without a context per item
* New benchmark workload `recursion` (`phoxtrot-xslt-benchmark`) modelled on SchXslt's recursive `schxslt:replace-params`; the recursion over `$params[position() > 1]` runs about 23 times faster, the whole function about twice as fast
* A local variable that is only passed on with `xsl:with-param` (`select="$v"`) is evaluated when the template reads the parameter, and not at all if it never does, as a local variable that is never read; the variable passed to a template that reads it under a condition that is never true now costs about as much as one that is never read in the same template (20 times faster in the benchmark)
* `EThreading.THREAD_POOL` hands a run to an idle pool thread and back without parking either thread for short runs (the pool is no `ThreadPoolExecutor` any more): a tiny transformation on the pool takes about 1.5 microseconds longer than on the calling thread instead of about 5.5, and about 30 % less time when several callers use the pool
* The memo of loop-invariant calls and filters resolves the variables of an expression to their slots once instead of looking them up by name per evaluation, and stops memoising an expression for the run after 32 evaluations in a row that did not find the kept value
* New benchmark cases `filter`/`param-unread`, `param-read`, `variable-unread` and `recursion`/`index`
* A `preceding::` or `following::` step with an element name takes its nodes from the document's name index instead of walking the axis, and `exists(preceding::*)` (or `empty`, or a predicate) stops at the first node of the axis: `contains(preceding::cbc:CustomizationID, 'urn')` for every element of a document is about 20 times faster
* A sequence of literals such as `('info', 'warning', 'error', 'fatal')` is built once instead of on every evaluation, and a call with only such arguments is not memoised; a stylesheet function called in a loop reuses the state of its body
* New benchmark workload `expr` (`phoxtrot-xslt-benchmark`) with single test expressions per element: a small stylesheet function as created by SchXslt2, and the preceding axis
* Pure stylesheet functions: a function whose body only selects values (`xsl:sequence`, `xsl:variable` with `select`, `xsl:choose`, `xsl:if`) with built-in functions or other pure functions is recognised when the stylesheet is compiled, and its calls are kept per transformation like those of the built-in functions; a call with literal arguments such as SchXslt2's `schxslt:numeric-severity ('info')` is evaluated once per transformation (13 times faster in the benchmark).
  Such calls are no longer reported to a trace listener after the first, as with `cache="yes"`
* New `IXPathFunction.isDeterministic ()` (default `false`): an extension function that declares itself pure is treated the same way
* A local variable bound to a literal (`<xsl:variable name="severity" select="'fatal'"/>`) is bound to the literal itself, so a pure call that uses it is kept as well
* `xsl:map` puts the entries of its `xsl:map-entry` children into one map directly, without a map per entry (a template that builds a 20-entry map 3.8 times faster together with the above)
* A local variable whose value is the same everywhere in a transformation (only built-in and pure functions, no context item, no local variable other than one bound to a literal; content only with `as`, e.g. the map from assert ID to severity that SchXslt2 builds in every fired rule) is evaluated once per transformation, still only when it is first read; a template that builds a 20-entry map runs 43 times faster in the benchmark
* `fn:index-of` and `fn:distinct-values` compare strings with `String.equals` under the code point collation
* A local variable bound to a literal that already matches its `as` (`<xsl:variable name="severity" as="xs:string" select="'fatal'"/>`, as SchXslt2 writes it) counts as bound to the literal too, so the map variable that uses it is evaluated once per transformation as well (the template that builds a 20-entry map with these types: 36.1 to 1.2 ms in the benchmark); a literal that does not match still raises the type error when the variable is read
* Values that depend on nothing of the transformation are kept by the compiled stylesheet for all its runs, also on other threads: calls of a pure stylesheet function with atomic arguments, and the value of a local variable that is evaluated once per transformation, if neither references a global variable or parameter, `current-dateTime`, `current-date` or `current-time` or an extension function, and the value consists of atomic values, maps and arrays only.
  A kept value is only used by a run with the implicit timezone and default language it was computed with; errors are not kept.
  SchXslt2's severity maps and `schxslt:numeric-severity ('info')` calls, reached about once per validation, are no longer evaluated again for every document.
  A run with a trace listener does not use them, so it reports the same calls as every other traced run
* A call of such a function whose arguments are all literals (SchXslt2's `schxslt:numeric-severity ('info')` in hundreds of `xsl:when` tests) keeps its value at the call site for all runs, without the memo of the run, the conversion of the arguments or a lookup by argument values
* New `IXPathFunction.isRunIndependent (DynamicContext)` (default `false`): an extension function whose value depends only on its arguments, the implicit timezone and the default language can declare it, and its calls with literal arguments are kept the same way
* New benchmark case `expr`/`template-map-as`

v0.5.0 - 2026-11-28
* New benchmark workload `rounding` (`phoxtrot-xslt-benchmark`) with the rounding stylesheets of the property tests
* XPath expressions are compiled once into a tree of evaluation nodes instead of being interpreted per evaluation
  (`XPathEvaluator.compile (IExpr)`, `compile (IExpr, StaticContext)`, new class `AbstractCompiledExpr`); `CompiledXPath`,
  stylesheet expressions and patterns keep the compiled form
* XSLT local variables and parameters are bound by slot in a variable frame per template or function call instead of
  by name along a chain of contexts (new public classes `VariableFrame`, `VariableFrameLayout`, `VariableSlot`;
  `DynamicContext.getFrame`/`withFrame`, `StaticContext.declareFrameVariable`/`getFrameVariable`)
* An XSLT expression or pattern evaluation creates no dynamic context of its own when its static context differs
  from the previous one only in the declared variables (new `StaticContext.internRunTimeIdentity` and
  `isRunTimeEquivalent`; `DynamicContext.withStaticContext` returns the context itself for an equivalent static
  context)
* The variables an XPath expression binds itself (`for`, `let`, `some`/`every`, inline function parameters) are
  bound by slot in a frame per evaluation instead of a new dynamic context per binding (new
  `DynamicContext.getLocalFrame`/`withNewLocalFrame`, `VariableFrame.isLocal`)
* `XdmParser` works around a bug of the XML 1.1 parser of the JDK (JDK 17 to 27, XML 1.0 is not affected), which drops
  or repeats characters of a text when a `]` is the last character of its buffer (after the first 64 characters, then
  every 8 KB; for example `a]a]]&gt;` read as `a]a]a]]>`): a source given as characters (a string, a character
  stream) is read through a reader that never ends a chunk with `]`.
  A source of bytes or a URI is decoded by the JDK
  parser itself and stays affected; a CDATA section ending in `]` (`]]]>`) is still a parse error under XML 1.1
* The function conversion of arguments checks a single item without an iterator, keeps unchanged function items
  without a sequence builder and, in XPath 1.0 compatibility mode, checks a value that already matches only once
* A named function reference (`f#2`) keeps the resolution of its name in the function library (new component `site`
  of `IExpr.NamedFunctionRefExpr`, as for static calls) and returns the same function item while it resolves to the
  same function, unless the function is focus-dependent; a map constructor with literal keys whose values are
  literals or named function references (a dispatch table) keeps its map while every reference resolves to the same
  function
* A template or stylesheet function call creates one dynamic context for its body, with the frame of its parameters,
  instead of one context per changed property (new `DynamicContext.forHostCall`)
* A tree without grandchildren (such as the temporary tree of an XSLT variable whose content is text) is numbered in
  document order and given its namespace fixup without the stacks of the general tree walk
* An XSLT template call, function call or variable body starts with the dynamic context of the caller's last
  expression, so its first expression creates no dynamic context of its own when its static context is equivalent at
  run time (`XsltContext.getDynamicContext` keeps returning the context with the static context of the instructions)
* The existence or effective boolean value of a path whose steps after the first take the child, attribute or self
  axis (such as `/a/b/c/@d` in a per-line Schematron assertion) stops at the first node of the last step instead of
  evaluating all steps before it completely
* A template rule whose pattern is a union of paths tests the last steps of the paths once per candidate instead of
  twice (new `XsltPattern.isCanMatchTestedByMatches`)
* The abstract class `XslNode` of the stylesheet tree is renamed to `AbstractXslNode` (incompatible change for code
  that names the type, such as callers of `XsltException.at`/`locate`)
* `AbstractXslNode` is sealed (`permits XslElement, XslText`); it could not be usefully subclassed outside its package
  before either
* An equality or inequality of two `generate-id` calls (the Muenchian grouping of XSLT 1.0,
  `generate-id() = generate-id(key('k', @a)[1])`) compares the nodes instead of creating both identifiers
* `key()` with one value returns the nodes kept in the key index without copying and sorting them per call:
  `key('k', @a)[1]` for every node of a group took time proportional to the square of the group size
* JAXP: a `SAXResult` gets the events while the result is built where the stylesheet allows it (not schema-aware, no
  `xsl:result-document`, a tree is built), so that a large result is not held as a tree first; an exception of the
  handler stops the transformation at once (before, it came after the whole result was built).
  The events are those of the complete tree, as before.
  Behaviour change: `PhoxtrotTransformer.getLastResult ()` no longer has the
  principal result tree and raw sequence for a `SAXResult` (as for a `StreamResult`)
* New `XsltExecutable.transform (XsltTransformRequest, ContentHandler, LexicalHandler)`: the principal result tree to
  SAX handlers, while it is built where the stylesheet allows it; a handler's `SAXException` is thrown as it is
* New `XdmSaxWriter` (`phoxtrot-xdm`, package `bridge`): writes the SAX events of `XdmToSax.emit` piece by piece
  (complete nodes, start and end tags of elements whose content follows); `XdmToSax.emit` uses it
* Extension functions per compilation: new `XsltCompileOptions.addFunctionContributor`/`functionContributors` and the
  JAXP factory attribute `PhoxtrotTransformerFactory.ATTR_FUNCTION_CONTRIBUTOR`; the functions are visible to the
  stylesheets of these options or that factory only (calls, `function-available`, `use-when`, static variables,
  `xsl:evaluate`, nested `fn:transform`), after the globally registered ones
* The XSLT30 harness rerun `-Dxslt30.writeTo=true` also passes every result to a SAX handler and compares the events
  with those of the result tree
* A path whose last child step names an element the document does not contain is only answered from the document's
  name index if the index is built already, or once such checks have been made for a quarter of the nodes of the
  tree (then the index is built): a single pass that asks once per element (`number(Item/value)` per line) no longer
  pays for indexing the whole document.
  A last descendant step builds the index at once, as its evaluation does.
  New `XdmDocumentNode.getElementsByNameWhenRepeated`
* XSLT: the namespace fixup of a finished result tree runs in the walk that numbers it instead of a walk of its own
  (about 7 % of a run that writes 20,000 SVRL elements).
  New `IXdmNode.assignDocumentOrder (Consumer)`, which calls a visitor for every element while numbering
* `fn:sum` and `fn:avg` add values of one numeric kind (all xs:double, all integers, integers and decimals) in one
  loop instead of one `+` with a new atomic value per value; the results are those of the pairwise addition
* xs:decimal division decides whether the quotient terminates in `long` arithmetic for values of up to 18 digits
  (about twice as fast); a map or array called as a function takes its argument without an argument list
* XSD 1.0: the check for late schema location hints is skipped when the parser recorded no xsi attribute below the
  document element (new `XdmDocumentNode.getHasDescendantAttributeNamespace`); required and defaulted attribute uses
  are checked by position instead of by name
* `xsl:iterate` creates the frame of its parameters once instead of once per item, and `xsl:next-iteration` builds no
  lists; `xsl:number` with a count pattern that needs testing and references no variable tests each node once per run
  (5,000 siblings: from 313 ms to 1.5 ms); `xsl:for-each-group` with `composite="yes"` finds the group of a key
  through buckets instead of comparing it with every group
* Complete Javadoc for the public and protected API of all modules: `mvn javadoc:javadoc` runs without errors or
  warnings

v0.4.0 - 2026-11-26
* Added property based tests (ph-commons `ph-unittest-property`) for the tree builders, the stream reader, tree
  changes and the DOM bridge, the XPath parser, operators, optimised evaluation paths, regex, string and format
  functions, maps and arrays, serialisation, JSON, date/time arithmetic, sequence functions, collations, binary casts
  and case mapping, the XSD lexical checks, built-in types, facets (patterns, temporal bounds, white space, lists,
  value equality), identity constraints and content models, the name checks, node accessors, the read-only DOM view
  and the namespace fixup, and the XSLT compiler, template rule and key indexes, patterns, `xsl:number`, sorting,
  grouping, `xsl:analyze-string`, `xsl:iterate`, `xsl:merge`, `on-no-match`, output methods, character maps,
  accumulators, computed names, simple content, streaming, the result drain and the JAXP adapter, and the
  `java.math.RoundingMode` modes as XSLT 3.0 functions and as XSLT 1.0 named templates (the latter with XSLT 1.0 and
  XSLT 3.0 behaviour and on the XSLT 1.0 processor of the JDK) against `BigDecimal.setScale`
* `IXdmNode.appendChild` refuses a node that is the new parent itself or one of its ancestors (it made the tree a
  cycle, so walks up to the root and the document order numbering never ended)
* `XdmStreamReader` reads documents whose encoding has a Java name (`UTF8`, `Cp1252`, `ISO8859_1`) as `XdmParser`
  does; the JDK StAX parser knows only the IANA names, so a streamed run failed on a source the buffered run read
* XSD 1.0: `+INF` for xs:float/xs:double and the year 0000 in the date family are refused wherever an atomic value is
  checked (list items, union members, facet values, default and fixed values), not only for the type of an element
  or attribute
* XSD value equality (enumeration, fixed values): an enumeration of a union compares the value of the first member
  that accepts each side (with `memberTypes="xs:int xs:boolean"` the enumeration value `1` admits `01`, not `true`),
  and an enumeration value outside the value space of the base union is a schema error; enumerations of
  xs:hexBinary and xs:base64Binary compare octets (`0a` equals `0A`); a date/time value without timezone never equals
  one with a timezone; a fixed value of a union equals the instance value when the values are equal, also if
  different members accept them
* Serialisation (xml and xhtml methods): CR, NEL, U+2028 and the control characters #x7F-#x9F (under version 1.1
  also #x1-#x1F) are written as character references in text and attribute values, also inside CDATA sections
  (which are closed for them, as for an unencodable character; a C0 control under version 1.0 is SERE0006 there as in
  text); a character the encoding cannot hold in a comment or processing instruction is SERE0008 (xml, xhtml and html
  methods, not the adaptive method); `XdmIncrementalSerializer` writes an element without content in the same form
  as `XdmSerializer` (`<a/>`, `<br>`, `<br />`)
* `xsl:analyze-string`: after a zero-length match the next character is a whole code point, so a character outside
  the BMP is no longer split into its surrogates
* `XdmDomView`: `isDefaultNamespace (null)` follows DOM Level 3 Core appendix B.3 (false for a node without an
  element that is unprefixed or declares the default namespace, for example a comment outside the document element)
* New module `phoxtrot-cli`: a command line client (executable JAR) with `xslt check` (static errors, `--streamable`),
  `xslt run`, `xpath check` (static errors, static typing), `xpath streamability`, `xpath eval`, `xsd check` and
  `xsd validate`.
  It reads only local files from the folders named on the command line unless `--allow-file-access`
  is given, and allows `xsl:result-document` with `href` only with `--result-documents`. With a Dockerfile
  (`phoxtrot-cli/Dockerfile`, `docker/build.sh`) and examples (`examples/basic`)
* XSD: the xs:base64Binary lexical check uses a lookup table and a tight loop for the leading run of base64
  characters instead of range comparisons, whose branches are mispredicted on base64 data: about 8 times faster,
  which halves the validation time of an e-invoice with a 200 KB attachment
* `XdmTreeBuilder` uses a new buffer for each text node that is merged from several character events: a reused
  buffer that once held a non-Latin-1 character stays UTF-16, so all later text was inflated and compressed again
* XSD: new `XsdSchema.assessText` validates instance text like `validateText` and also reports the governing type
  definition of every element and attribute (`XsdAssessment`, `XsdNodeType`), with `xsi:type`, conditional type
  assignment, substitution groups and wildcards resolved. Nodes are identified by their element positions, so a
  caller can map them to its own parse of the same text
* XSD: new `XsdSimpleTypeView.getEffectiveFacets` adds the facets XSD Datatypes defines for the built-in derived types
  (the bounds of `xs:byte`, `xs:int`, `xs:unsignedLong`, `xs:positiveInteger` etc. and `fractionDigits` 0 of
  `xs:integer`) to the declared ones; `getFacets` still reports only the declared facets
* XSD: new `XsdSimpleTypeView.getValueError`/`isValidValue` check a value against a simple type exactly as the validator
  does (whiteSpace, lexical space, all facets), and new `XsdPatternMatcher` matches the regular expression of a
  `pattern` facet without a schema
* XSD: `XsdNodeType` (of `XsdSchema.assessText`) also reports the element declaration an element was assessed against
* XSD: an undeclared `xml:*` attribute (`xml:lang`, `xml:space`, `xml:base`, `xml:id`) is now invalid under 1.0 and
  1.1 unless an attribute use (`ref="xml:lang"`) or a wildcard admits it (cvc-complex-type.3.2.2, on a simple-typed
  element cvc-type.3.1.1); before, it was accepted under 1.0 and on every simple-typed element. Only `xsi:type`,
  `xsi:nil`, `xsi:schemaLocation` and `xsi:noNamespaceSchemaLocation` are exempt, so `xsi:foo` is rejected too
* XSLT: functions registered with `XsltExtensionRegistry.registerFunctions` are now also visible in static expressions
  (`use-when`, static variables and parameters, shadow attributes), so `function-available` answers there as at run
  time; the run-time XSLT functions (`current()`, `key()`, `current-group()` etc.) stay unavailable there
* The classes and records of the engine modules (enums, interfaces and exceptions excepted) carry a concurrency
  annotation (`@Immutable`, `@NotThreadSafe` or `@ThreadSafe`); `FnTransform` is now `@ThreadSafe` instead of
  `@Immutable`
* XSLT: the lazily built in-scope namespaces of a stylesheet element (`xsl:evaluate`,
  `XsltExecutable.createStaticContext`) are published safely, so concurrent transformations of one compiled stylesheet
  no longer race on them
* `FunctionLibrary.register` with an implementation for dynamic calls registers the complete definition under the
  write lock; before, the dynamic implementation was set afterwards without the lock and the frozen check
* XSLT API change: `OutputDefinition.ATTRIBUTES` is an unmodifiable `List`, `XsltElementSpecs.STANDARD_ATTRIBUTES`
  and `ElementValidator.TOP_LEVEL_DECLARATIONS` are unmodifiable `Set`s, and `XsltExtensionRegistry.EXTENSION_CLASS_NAMES`,
  `XsltExtensionRegistry.CORE_DECLARATIONS` and `XsltFunctions.SYSTEM_PROPERTIES` are private: before, any caller
  could change these shared tables for every thread
* Documented the thread rules of `CompiledXPath`, `XsltExecutable`, `XsdSchema` and node trees (README "XPath API",
  Javadoc)

v0.3.0 - 2026-11-17
* JAXP: the attribute names of `PhoxtrotTransformerFactory` (`ATTR_PREFIX`) are now URNs starting with
  `urn:fdc:helger.com:phoxtrot:jaxp:` instead of `http://helger.com/phoxtrot/jaxp/`, and `XdmSource.FEATURE` is
  `urn:fdc:helger.com:phoxtrot:jaxp:feature:xdm-source`; the old names are no longer accepted
* JAXP: `PhoxtrotTransformerFactory` now has `FEATURE_SECURE_PROCESSING` on by default (new
  `DEFAULT_SECURE_PROCESSING`), so `ACCESS_EXTERNAL_STYLESHEET` and `ACCESS_EXTERNAL_DTD` default to the empty string
  (`DEFAULT_ACCESS_EXTERNAL`; `ACCESS_EXTERNAL_ALL` is `all`) and `xsl:result-document` with `href` does not compile:
  includes, imports and documents need a `URIResolver` or an allowed scheme. Setting the feature to `false` now sets
  both access attributes to `all`
* JAXP: new `PhoxtrotTransformer.setCurrentDateTime` to fix the value of `fn:current-dateTime()`
* Schema-awareness: Apache Xerces-J is no longer supported as schema processor; the native validator (`phoxtrot-xsd`) is
  the only one. Removed the package `com.helger.phoxtrot.xdm.xerces`, the optional dependency on `xerces:xercesImpl`
  and the system property `xdm.schemaProvider` (`XdmSchemaSupport.SYSTEM_PROPERTY_PROVIDER`)
* XPath: `fn:parse-xml` can read the external DTD subset and external entities of the parsed string through an entity
  resolver (new `DynamicContext.setParseXmlEntityResolver`, `XsltTransformRequest.setParseXmlEntityResolver`; JAXP:
  the transformer's entity resolver when the factory loads external entities); without one nothing is read, as
  before. Relative references are resolved against the static base URI (new `XdmParser.parse (String, String)`)
* XPath: the optional Static Typing Feature (`StaticContext.setStaticTyping`) now infers the static type of every
  expression and raises a type error where the inferred type is not accepted: function arguments (after the function
  conversion rules, function coercion included), arithmetic, comparison, cast and range operands, path operands
  (XPTY0019/XPTY0020), dynamic calls and lookups, and inline function bodies against their declared return type; and
  XPST0005 for every expression other than `()` and `data(())` inferred as `empty-sequence()`. Before, it only
  rejected provably empty axis steps. It is pessimistic: hosts declare the types of what they supply with the new
  `StaticContext.setContextItemStaticType` and `StaticContext.declareVariable (name, SeqType)` (otherwise the context
  item is `item()` and a variable `item()*`)

v0.2.0 - 2026-11-14
* XSLT: the static context of every expression shares the set of the global variable names instead of copying it
  (Schematron stylesheets with hundreds of globals compile 30 to 40 % faster); new
  `StaticContext.declareSharedVariables`
* XPath/XSLT: the `xs:integer` values from -128 to 127 are shared instances; attribute value templates and
  `xsl:value-of` take the string of a single atomic value directly; the serializer appends runs of characters that
  need no escaping in one go
* XSD: identity constraints build the key of one field without a list and join, and do not cast `xs:string` values;
  the XSD 1.0 check of late schema location hints adds a namespace to its set only when it changes
* XSD 1.1: with assertions in the schema, the types recorded for the typed values that assertions read are dropped
  whenever no element with assertions is open, so the record no longer grows with the document (10,000 invoice lines:
  29 % faster, a quarter of the GC time); the per-name child counts of the dynamic EDC check are only kept for a content
  model with a lax or strict wildcard (from go-xslt 0.4.3)
* XPath: `fn:tokenize`, `fn:replace` and `fn:matches` with a pattern of plain characters (no flags and no
  metacharacter, or the `q` flag) search the string without a regular expression (44 % faster); `format-date`,
  `format-dateTime` and `format-time` render pictures of ASCII digits only (`[D01]`, `[Y0001]`) without parsing a digit
  pattern (40 % faster, 63 % less allocated) (from go-xslt 0.4.3)
* XPath: `fn:path` counts the sibling positions of the children of a parent once per run, so the paths of many
  siblings are linear; a predicate comparing `name()`, `local-name()` or `namespace-uri()` with a value that is the same
  for every candidate (`[name() = name(current())]`, also joined with `and`) evaluates that value once and compares the
  names directly (ISO Schematron locations about 4 to 7 times faster). `FnAccessor.getName`, `getLocalName` and
  `getNamespaceUri` are public; the XSLT `current()` is `FnContext.XSLT_CURRENT`
* XPath/XSD: regular expressions with category escapes (`\w`, `\W`, `\d`, `\p{..}`) are fast again on JDK 24 and
  later: an input without a code point whose category changed after Unicode 15.0 is matched with the built-in classes
  of the JDK instead of the corrected ones (same result); new `XPathRegex.getPattern (String)`
* XPath: `XPathStreamabilityAnalyzer` has a burst context mode (`setContextMode (EStreamContextMode.BURST)`, verdict
  `EStreamabilityVerdict.BURST`): is an expression evaluable on the buffered subtree of the context node, and if not,
  which construct leaves it; added `addExternalNodeVariable`. Behaviour change: `XPathStreamabilityResult.isStreamable ()`
  is `true` for motionless and consuming only; `isBurstStreamable ()` includes burst
* XPath: in burst mode `XPathStreamabilityAnalyzer.analyzePattern` gives `BURST` for a pattern whose last-step
  predicates need only the subtree of the matched node (`cac:Line[cbc:Quantity < 0]`), and navigating from an external
  node variable is free-ranging also in an otherwise motionless expression. In streamed and burst mode the context node
  is taken to be no document node: `/x` is the document element, an ancestor-or-self (`/x/@a`, `name (/*)`
  motionless, `/x/y` still free-ranging)
* XPath: `XPathStreamabilityAnalyzer.analyzeBinding` and `addBoundVariable` declare a variable with a binding
  expression compiled once (e.g. a `sch:let` shared by the assertions of a rule); every analysed expression gets the
  result of the same expression in `let $a := (...) return`
* XPath: added `FunctionLibrary.createDefaultWithXsltSignatures ()`, the built-in functions plus the signatures of the
  XSLT functions (`fn:key`, `fn:current`, `fn:document`, ...) for hosts that only compile and analyse expressions
* API change: every `IResourceResolver` method now takes a `ResourceUri` (the resolved URI, the reference as written
  and its base URI) instead of the absolute URI as string; implementations use `ResourceUri.absoluteUri ()`
* JAXP: the `URIResolver` is now called as JAXP specifies, with the `href` as written and the base URI (the empty
  string without one), so a resolver can apply its own default base for a stylesheet without system ID
* JAXP: a transformation into a `DOMResult` or `SAXResult` no longer serialises the result it never uses; added
  `XsltTransformRequest.setPrincipalTreeOnly`
* Added `IXdmNode.declaredNamespaces ()`, a read-only view of the own namespace declarations without copying, used by
  the serialiser and the DOM and SAX bridges
* JAXP: with `FEATURE_SECURE_PROCESSING` a stylesheet with an `xsl:result-document` that has an `href` attribute now
  fails to compile with XTSE0010, as in Saxon; added `XsltCompileOptions.setSecondaryResultsAllowed`, inherited by
  `fn:transform`
* XPath: a union of single attribute and child steps without predicates, such as `*|comment()|processing-instruction()`
  or `@*|*`, is evaluated in one pass over each axis without sorting (as in the ISO Schematron skeleton)
* XSLT: pattern matching creates no new dynamic context for a path pattern without predicates such as `/root/item`
  or `node()`
* XSLT: the elements built by one literal result element share one map of namespace declarations until one of them
  changes; added `IXdmNode.declareSharedNamespaces`
* `XdmDocumentNode.getChildElementsByName` no longer builds the name index of the whole document; it goes through the
  children of the parent once and keeps the result
* `DomToXdm` allocates less than half as much per conversion (no per-node walk records, attribute and namespace
  objects only where needed, DOM text used without copying); added `XdmTreeBuilder.characters (String)`
* JAXP: added the factory attribute `ATTR_MAX_DEPTH` and `PhoxtrotTransformer.setMaxDepth` for the nesting depth
  limit of templates and functions
* JAXP: the output properties are kept in the unsynchronised `NonBlockingProperties` of ph-commons; the JAXP methods
  still take and return `java.util.Properties`
* Behaviour change: `XsltTransformRequest.setMaxDepth` can now raise the limit above the default of 10,000; added
  `XsltTransformRequest.UNLIMITED_DEPTH` for no limit but the stack
* Behaviour change: `fn:generate-id` now returns values of the form `d1n5` (tree number and node number) instead of
  `id5`, so they no longer collide with IDs like `id1` written by authors
* Added `PhoxtrotVersion` with the version number and build timestamp of phoxtrot
* Updated to ph-commons 12.6.0 and replaced own helpers with its new ones (code points, XML whitespace and name
  characters, hex output, primitive `int` collections)
* The caches of compiled regular expressions and UCA collations are now readable without locking
* JAXP: added the factory attribute `ATTR_ENTITY_RESOLVER` and `PhoxtrotTransformer.setEntityResolver`, used for the
  external DTDs and entities of stylesheets, modules, sources and documents read at run time
* JAXP: `XMLConstants.ACCESS_EXTERNAL_DTD` is now applied (new `XdmParser.setAccessExternalDtd`), so secure processing
  also stops external DTDs and entities that only the entity resolver may then provide
* JAXP: a `jar:` URI is only read directly if `ACCESS_EXTERNAL_STYLESHEET` allows `jar` and its nested URI
* A `URIResolver` that refuses a URI now gives a located error with its reason: XTSE0165 for `xsl:include` and
  `xsl:import`, XTSE0020 for `xsl:output parameter-document`, XTSE3000 for `xsl:use-package`, FOXT0002 for
  `fn:transform`, FODC0002 for `document()` and `doc()`, FOUT1170 for `unparsed-text()` and `json-doc()`
* A document read directly that is not well-formed is now logged as a warning
* The `schema-location` of `xsl:import-schema` is now read through the resolver of the compile options (in JAXP the
  `URIResolver` and `ACCESS_EXTERNAL_STYLESHEET`); added `XsltCompileOptions.setReadLocalSchemaFiles`
* Schema processors never read referenced schema documents from the network; added
  `IXdmSchemaProvider.compile (List, boolean)` to forbid local reads as well, and the Xerces-J provider now uses secure
  processing
* Behaviour change: `XsdSchema.validate` no longer follows the `xsi:schemaLocation` hints of an instance unless
  `XsdValidationOptions.setFollowSchemaLocationHints (true)` is set
* Added `FunctionLibrary.freeze`: the function libraries of a compiled stylesheet are now frozen, so a static function
  call no longer reads the modification stamp of the library chain on every call
* Behaviour change: registering into the function library of a compiled stylesheet (e.g. the one of
  `XsltExecutable.createStaticContext`) now throws an `IllegalStateException`; register into a `createChild ()` instead
* XPath: a call of a built-in function whose value only depends on the context item and its variables is evaluated
  once while they stay the same, e.g. `normalize-space($item/a)` in a predicate or `normalize-space(a)` in the body
  of a `some`/`every`/`for` (loop-invariant hoisting); new `DynamicContext.getVariableToken`, `getRunMemo` and
  `getLoopFocus`
* XPath: `//name` from the document node and a child step from a node with many children reuse one sequence of the
  name index per run instead of copying it on every step; new `AxisNavigator.getNamedIndexList`
* API change: `EXsltThreading` is now `com.helger.phoxtrot.xpath.EThreading` and `LargeStackRunner` moved to
  `com.helger.phoxtrot.xpath` (module `phoxtrot-xpath`), so plain XPath evaluations can use the large-stack threads
* XPath: added a step limit for plain XPath (`DynamicContext.setMaxSteps`, XPDY0130 when exceeded, unlimited by
  default)
* XPath: added `CompiledXPath.getFreeVariables` (the variables of the static context an expression uses)
* XPath: a static error now has its position in the expression (`XPathException.getExpressionOffset`,
  `getExpressionLine`, `getExpressionColumn`)
* XPath: added `FunctionLibrary.register (XdmQName, List, SeqType, IXPathFunction)` for extension functions with typed
  signatures; the argument conversion is documented in `IXPathFunction`
* XPath: the public API of `phoxtrot-xpath` is listed in the README and the package documentation
* XSLT: an error raised in the body of an `xsl:function` names that function (`XsltException.getFunctionFrame`)
* DOM bridge: added `DomToXdm.convertWithMapping`, which keeps the DOM node of every XDM node (`DomNodeMapping`)
* DOM bridge: added `XdmDomView`, a read-only W3C DOM view over an XDM tree that copies nothing
* XPath: added `XPathStreamabilityAnalyzer`, the public streamability analysis of expressions and patterns; `EPosture`,
  `ESweep`, `PostureSweep` and `EStreamFunctionCategory` of `stream` are now public API

v0.1.0 - 2026-11-10
* Initial release
* XSD 1.0 and XSD 1.1 support
* XPath 3.1 support
* XSLT 3.0 support incl. streaming

# Contributing

Copyright (C) 2026 Philip Helger. Licensed under the Apache License, Version 2.0.

---

My personal [Coding Styleguide](https://github.com/phax/meta/blob/master/CodingStyleguide.md) |
It is appreciated if you star the GitHub project if you like it.
