# Suggestions

Suggestions for phoxtrot from projects that use it, from S9 on from the plan for a ph-schematron engine on phoxtrot.
Proposals only; the numbering continues the earlier suggestions S1 to S6 and S8 (all done, see `PLAN.md`).

## S7 - Simple xsl:function bodies as XPath conditional (key indexes and calls)

Status: closed (2026-11-11), not implemented. Measured 2026-11-06 (`PLAN.md` "Function calls, conversions and key patterns"). A working
implementation (compiled bodies with lazy variables and exact error locations) gave no measurable gain: 100,000 key
`use` calls 94 ms before and 97 ms after, against 79 ms for the same `use` written inline. The instruction
interpreter is a few percent of a call; the 36.6 % was inclusive of the XPath work below the call. The costs are the
function lookup per call, the `as` conversions and the pattern matcher allocation per key match, which are being
fixed instead.

Status: implemented on branch `sch-s7` (2026-11-05), no measurable gain, not merged (2026-11-06).

**Correction of the finding:** the 36.6 % for `Engine._buildKeyIndex` on a transaction statistics report (TSR) with
50,000 subtotals of each type was an inclusive figure: it counted all the XPath work of the `use` expressions and the
match patterns. Split by self time (JFR, `-XX:+DebugNonSafepoints`, phoxtrot `main` 5fb228e, 2026-11-06), the key
index build is 41 % of the validation, of which the instruction interpreter (`SequenceConstructor`, `xsl:choose`,
`xsl:value-of`, `xsl:text`, `UserFunction`) is 0.4 % of the validation; XDM navigation and values 9.5 %, the XPath
evaluator 9.1 %, XPath functions 6.5 %, the walk over the document and the match patterns about 8 %. Only 8.4 % of the
validation is under a function call at all (inclusive).

**Measured downstream** (best warm run of six, three alternating rounds, load about 1): TSR with 50,000 subtotals
2,506-2,602 ms (`main`) against 2,558-2,720 ms (`sch-s7`); TSR with 10,000 395-421 against 406-416 ms; end user
statistics report with 10,000 subsets 403-423 against 404-413 ms. This confirms the measurement of phoxtrot: no gain.

## Suggestions from the ph-schematron engine plan (2026-11-08)

Source: `../ph-schematron/docs/PLAN-phoxtrot-engine.md`. The plan adds a ph-schematron module that runs the ISO
Schematron XSLT pipeline (three XSLT 2.0 steps, then the generated XSLT on the instance document) on phoxtrot, without
Saxon, behind the existing `ISchematronResource` API (W3C DOM in and out, JAXP `ErrorListener` and `URIResolver`).
None of the points below blocks the plan; each one removes glue code or a documented limitation there.

### S9 - JAXP adapter (`TransformerFactory`, `Templates`, `Transformer`)

Status: done (2026-11-09): `com.helger.phoxtrot.xslt.jaxp.PhoxtrotTransformerFactory` with `Templates` and `Transformer`; not registered under `META-INF/services` (see README).

Open in `PLAN.md` X3. ph-schematron's XSLT engines are built on JAXP (`ISchematronXSLTBasedProvider` returns a
`Transformer`). With an adapter, the existing ISO, SchXslt and prebuilt-XSLT engines could run on phoxtrot by
configuration, instead of each needing its own module. Needed: `URIResolver`, `ErrorListener`, parameters,
`DOMSource`/`StreamSource`/`SAXSource` input, `DOMResult`/`StreamResult`/`SAXResult` output.

### S10 - Public W3C DOM bridge

Status: done (2026-11-09): `com.helger.phoxtrot.xdm.bridge` (`DomToXdm`, `XdmToDom`, `XdmToSax`).

There is no conversion between W3C DOM and `IXdmNode` in either direction. The plan writes both:
- DOM input via a JDK identity transformer into `XdmTreeBuilder`;
- an `IXdmNode` → `Document` walker for the SVRL result.

A tested public helper in phoxtrot (namespaces, base URI, document URI, PIs, comments) would avoid every user doing
this again, and could build the tree from a DOM without a SAX round trip.

### S11 - Error and message listener

Status: done (2026-11-09): `IXsltMessageListener` on `XsltTransformRequest`, `XsltException.getCollectedMessages ()`.

- Compile and dynamic errors are thrown one at a time, and `xsl:message` texts are only available after a successful
  run.
- The ISO skeleton reports its explanations with `xsl:message` before it fails. These are lost on the error path.
- Proposal:
  - an optional listener on `XsltCompileOptions` and `XsltTransformRequest` that receives messages live, and warnings
    such as recoverable errors;
  - or at least the messages collected so far, attached to the thrown `XsltException`.

### S12 - Transform on the calling thread

Status: done (2026-11-09): `EXsltThreading` (`THREAD_POOL`, `CALLING_THREAD`) on `XsltCompileOptions` and `XsltTransformRequest`; see `PLAN.md` batch 4.

- Every `compile` and `transform` call runs on a new worker thread with a 2 GB stack reservation.
- A Schematron validation is one `transform` per document, often of small documents, many of them in parallel in a
  server.
- Proposal: an option to run on the calling thread (the caller then provides the stack) or on a reusable pool. To
  be measured first with the planned warm benchmarks of small documents.

### S13 - Explicit "no step limit"

Status: done (2026-11-09): `XsltTransformRequest.UNLIMITED_STEPS`.

- `setMaxSteps (0)` means the default of 20,000,000 steps. Large business documents with many rules can exceed it
  (XPDY0130).
- Proposal: a documented value for "unlimited", e.g. `Long.MAX_VALUE` or a constant, so an engine can offer the limit
  as an option without guessing.

### S14 - Entity resolver hook in `XdmParser`

Status: done (2026-11-09): `XdmParser.setEntityResolver`.

ph-schematron resources accept a SAX `EntityResolver`. `XdmParser` has no hook for it, so the plan has to fall back
to its own SAX parser into `XdmTreeBuilder` when one is configured. Proposal: `XdmParser.setEntityResolver
(EntityResolver)`, used only when external entities are enabled, or for the DTD only.

### S15 - Trace hook for template and rule execution

Status: done (2026-11-09): `IXsltTraceListener` on `XsltTransformRequest` (template rules, named templates, functions, optionally instructions; balanced enter/leave), JAXP `PhoxtrotTransformerFactory.ATTR_TRACE_LISTENER`.

ph-schematron offers per-rule execution telemetry on Saxon through a `TraceListener` (template enter and leave). phoxtrot
has only the global `fn:trace` listener. Proposal: a per-run listener for template and instruction enter and leave,
with the instruction's module URI, line and match pattern, and no cost when not set.

### S16 - XSLT 1.0 backwards compatible mode

Status: done (2026-11-09): XSLT 1.0 backwards compatible processing, claimed by default (`XsltCompileOptions.setBackwardsCompatibleClaim`), plus EXSLT - Common (`exsl:node-set`, `exsl:object-type`).

Open in `PLAN.md` X3. The ISO pipeline creates XSLT 2.0, so the plan does not need it. Prebuilt Schematron XSLT files
are often XSLT 1.0 (`iso_svrl_for_xslt1`) and today run with XPath 3.1 semantics, e.g. XPTY0004 where XSLT 1.0 takes
the first node. This mode is the precondition for a phoxtrot variant of ph-schematron's prebuilt-XSLT engine.

### S17 - Java baseline

Decided (2026-11-08): phoxtrot keeps Java 21 as baseline. ph-schematron stays on Java 17 and builds its phoxtrot
module in a Maven profile that is active from JDK 21, so its CI matrix stays 17, 21 and 25. No change in phoxtrot.

### S18 - Size of the XDM tree

Status: done (2026-11-09) except item 5 for text values (too slow; closed 2026-11-11, not implemented); input documents can be parsed with `XdmParser.setRecordLocations (false)`; see `PLAN.md` batch 4.

Decided (2026-11-08): to be tackled.

- The ph-xdm tree needs 2.3 to 7.2 times the heap of the Saxon TinyTree (`phoxtrot-xdm-memory-benchmark`).
- For a validation server, the input tree is the largest per-request allocation.

The proposals below are based on the field layout of `AbstractXdmNode`, `AbstractXdmParentNode`, `XdmElementNode`,
`XdmAttributeNode` and `XdmTextNode`, and on the class footprint of the "Bank transactions" document in the
`phoxtrot-xdm-memory-benchmark` README. There, of 45.17 MB:
- `String` + `byte[]` take 14.50 MB;
- `CommonsArrayList` + `Object[]` take 8.55 MB;
- the attribute nodes take 10.68 MB.

Only changes that keep the current tree design are listed (cheap steps first). Each proposal must be measured with
the memory benchmark and the XSLT and QT3 conformance runs.

1. **Measure with compact object headers first.** The README figures are without compact object headers. On JDK 25
   (`-XX:+UseCompactObjectHeaders`) every object loses 4 bytes. Add a column for it to the benchmark. It costs nothing
   in code and shows how much of the gap is object headers.
2. **Arrays instead of lists for children and attributes.**
   - Every element with children or attributes holds a `CommonsArrayList` plus its `Object[]`. An `ArrayList` grows
     with spare capacity.
   - Proposal: build them as lists in `XdmTreeBuilder`, and at `endElement` store a trimmed `AbstractXdmNode[]`, or
     a shared empty array.
   - This saves the list object and the spare capacity per element. The read API can stay, with a list view
     created on demand.
3. **Source locations optional.**
   - `m_nLine` and `m_nColumn` take 8 bytes in every node.
   - They are needed for stylesheets (error locations) but rarely for instance documents.
   - Proposal: an `XdmParser` option, on for stylesheet parsing and off by default for input documents. Without
     locations the fields move into the `Details` holder, or into a subclass for located trees.
4. **Tree identifier as `int`.** `m_nTree` is a `long` in every node. Proposal: an `int` (4 bytes less per node),
   if the number of trees per JVM run can be bounded or the counter may wrap safely.
5. **Shared strings while building.**
   - Whitespace-only text nodes (indentation) and repeated short values (code values such as `EUR`, `0088`, `true`)
     are separate `String` + `byte[]` objects per node.
   - Proposal: a per-document string cache in `XdmTreeBuilder` for whitespace-only text and for text and attribute
     values up to a small length (e.g. 32 characters), the same way names are already shared.
   - It is a bounded map that is dropped after the build.
6. **Rarely used element fields into the holder.**
   - `XdmElementNode` carries `m_eIDKind`, `m_aSchemaType` and `m_aNamespaceNodes` in every element.
   - Without schema validation and without `xml:id`/DTD IDs these are always the default.
   - Proposal: move them into `Details`, or into a subclass for typed trees. The `Details` holder already does this
     for the other rare properties; the README says the schema type was kept in the node for validated trees, so the
     split should depend on whether the tree is typed.

### S19 - Threading in the JAXP adapter

Status: done (2026-11-09): factory attribute `PhoxtrotTransformerFactory.ATTR_THREADING` (an `EXsltThreading` or its
name) for compilation and the transformers, `PhoxtrotTransformer.setThreading` per transformer.

Source: the update of the ph-schematron plan (2026-11-09).

- The ph-schematron engine runs on the JAXP adapter (`PhoxtrotTransformerFactory`), because its XSLT engines are
  built on `Templates` and `Transformer`.
- `EXsltThreading` can be set on `XsltCompileOptions` and `XsltTransformRequest`, but the JAXP adapter has no
  setting for it. Every JAXP transformation therefore uses `NEW_THREAD`.
- Proposal: a factory attribute (e.g. `ATTR_THREADING` with the enum name) that applies to compilation and
  transformation, and the same on `PhoxtrotTransformer`.
- Its use depends on the warm benchmarks of small documents in ph-schematron; the attribute lets them compare
  `NEW_THREAD`, `THREAD_POOL` and `CALLING_THREAD` without leaving JAXP.

### S20 - Interruption in the JAXP adapter

Status: done for transformations (2026-11-09): `PhoxtrotTransformer.transform` sets the interrupt hook to the
interrupted state of the calling thread, and keeps it set once the call ends interrupted, so a run left on a worker
thread stops at its next check. Compilation has no interrupt hook yet (`XsltCompileOptions`), so it is not covered.

Source: the update of the ph-schematron plan (2026-11-09).

- ph-schematron stops a validation when the calling thread is interrupted (`SchematronInterruptedException`).
- With `NEW_THREAD` an interrupted caller gets FOER0000, but the transformation goes on in the background until it
  ends (`EXsltThreading` Javadoc). The JAXP adapter sets no interrupt hook.
- Proposal: the JAXP adapter sets `XsltTransformRequest.setInterrupt` to the interrupted state of the calling thread
  (captured when `transform` starts), so a cancelled validation also stops using CPU. The same applies to
  compilation.


## Suggestions from the Schematron validation profile (2026-11-09)

Measured: the ISO Schematron pipeline (`iso_dsdl_include`, `iso_abstract_expand`, `iso_svrl_for_xslt2`, then the
generated XSLT on the instance document) through the JAXP adapter against Saxon-HE 12.10, Peppol rules 2025.11
(`PEPPOL-EN16931-UBL.sch`: 13 patterns, 38 rules; `CEN-EN16931-UBL.sch`: 3 patterns, 105 rules), invoice
`base-example.xml` with its first line copied N times. JDK 21, minimum of 10 to 15 warm runs, load average about 2;
JFR profiles on the calling thread (444 to 588 samples). Both engines report the same failed asserts and fired rules.

| Rules | Size | Saxon | phoxtrot |
|---|--:|--:|--:|
| `PEPPOL-EN16931-UBL` | 1 line | 0.50 ms | 0.89 to 0.95 ms |
| `PEPPOL-EN16931-UBL` | 1,000 lines | 80 ms | 131 ms |
| `PEPPOL-EN16931-UBL` | 10,000 lines | 758 ms | 1,339 ms |
| `CEN-EN16931-UBL` | 1 line | 0.60 ms | 0.82 to 0.85 ms |
| `CEN-EN16931-UBL` | 1,000 lines | 81 ms | 91 ms |
| `CEN-EN16931-UBL` | 10,000 lines | 758 ms | 928 ms |

Compiling the generated XSLT is faster on phoxtrot (5 to 14 ms against 16 to 42 ms); the three ISO steps take the
same time on both. `THREAD_POOL` and `CALLING_THREAD` save only about 5 % on 1-line documents.

### S21 - Template rules indexed by name per mode

Status: done (2026-11-09): `Mode.sortRules` builds the index (from 2 rules on), `Engine._findRule` merges the named
candidates with the other rules in rule order; the multiple-match check still scans the following rules of the full
list. Synthetic workload (10 modes, 20,000 elements of 40 names, rules with a predicate, best of 15): 16 rules per mode
39.5 → 20.0 ms, 41 rules per mode 81.9 → 30.1 ms; a mode with 2 or 3 rules is not slower. The Peppol figures above are
still to be measured again in ph-schematron.

- `Engine._findRule` tests the rules of a mode one by one against every item (`Mode.rules ()`). With
  `CompiledXsltPattern.canMatch` before each full match, this is still 41 % (`PEPPOL-EN16931-UBL`, 1 line), 57 %
  (`PEPPOL-EN16931-UBL`, 10,000 lines) and 38 % (`CEN-EN16931-UBL`, 10,000 lines) of the validation; the self time is
  in `PatternMatcher._canAxisSelect`, `CompiledXsltPattern._canLastStepSelect` and `PatternMatcher$LastStep.canSelect`.
- The ISO skeleton applies templates to the whole document once per pattern, each in its own mode, so every node
  is tested against every rule of every pattern.
- Proposal: an index per mode, built after `Mode.sortRules`, from the node kind and the names of the last step of
  each pattern (`XsltPattern.getFinalNames`, already used for keys in S8) to the rules in sorted order. Rules
  without a final name (wildcards, `node()`, `text()`, union branches without a name) go into a list per node kind
  and are merged in rule order with the named candidates. `xsl:next-match`, `xsl:apply-imports` and the
  multiple-match checks then scan the merged candidates instead of all rules.
- Expected: phoxtrot about at Saxon's level on these workloads.

### S22 - `xsl:result-document` check once per stylesheet

Status: done (2026-11-09): computed at the end of the compilation (`CompiledStylesheet.hasResultDocument`).

- `XsltTransformer._hasResultDocument` walks the element trees of all modules on every run to decide whether the
  principal result can be drained while it is built (`_createDrain`). For the 220 KB XSLT generated from
  `PEPPOL-EN16931-UBL.sch` this is 7.7 % of a 1-line validation, plus `XslElement.getElementChildren` below it.
- Proposal: compute it once per compiled stylesheet (it does not depend on the run).

### S23 - No new SAX parser per parse

Status: done (2026-11-09): `XdmParser` keeps one JDK SAX parser per thread and per setting of external entities,
reset after each parse; a parse started during another on the same thread creates its own. A small document parses in
2.7 µs instead of 19.7 µs (best of 10 rounds of 20,000 parses, JDK 21).

- `XdmParser` creates a `SAXParserFactory` and a `SAXParser` on every parse (`SAXParserFactory.newDefaultInstance`,
  `newSAXParser`): about 3 % of a 1-line validation (`SAXParserFactoryImpl.setFeature`, `SAXParserImpl.<init>`).
- Proposal: a configured factory shared per `XdmParser` configuration, and the `XMLReader` reused per thread (with
  `reset` semantics of the JDK parser), or at least the factory created once.

### S24 - Path patterns matched without a search

Status: done (2026-11-09): both parts in `CompiledXsltPattern` and `PatternMatcher.DirectPath`. Part 2 also takes
predicates that are not provably boolean (such as `[$isGreekSender]`) as long as they call neither `position`,
`last` nor `function-lookup`: a predicate that returns a single number at run time hands the path back to the search.

Measured again after S21 to S23 (`1e44250`, same set-up as above, load average 2.2 to 2.6):

| Rules | Size | Saxon | before S21 | after S23 |
|---|--:|--:|--:|--:|
| `PEPPOL-EN16931-UBL` | 1 line | 0.50 ms | 0.89 to 0.95 ms | 0.70 to 0.76 ms |
| `PEPPOL-EN16931-UBL` | 1,000 lines | 78 ms | 131 ms | 116 ms |
| `PEPPOL-EN16931-UBL` | 10,000 lines | 767 ms | 1,339 ms | 1,118 ms |
| `CEN-EN16931-UBL` | 1 line | 0.62 ms | 0.82 to 0.85 ms | 0.48 to 0.54 ms |
| `CEN-EN16931-UBL` | 1,000 lines | 79 ms | 91 ms | 60 ms |
| `CEN-EN16931-UBL` | 10,000 lines | 734 ms | 928 ms | 646 ms |

With `PEPPOL-EN16931-UBL`, `Engine._findRule` is still 44 % (1 line) and 48 % (10,000 lines) of the validation, now
in the full match of candidates whose name already fits: `CompiledXsltPattern.matches` 25 to 26 % inclusive, with
`PatternMatcher` and `PathSearch` allocated per match (`PathSearch.<init>` 3.5 to 3.8 % self), the anchor search
(`PatternMatcher.getAnchors`, `_getPostfixContexts` 5.7 %) and `HashSet`/`AnchorSet` creation. The index lookup itself
(`Mode.getNamedRuleIndexes`) is 1.2 to 3.5 %.

The patterns behind it, from the XSLT the ISO skeleton generates for `PEPPOL-EN16931-UBL.sch` (after abstract rule
expansion; 119 template rules in 13 pattern modes):
- Unions of short child paths with boolean predicates, e.g. eleven rules
  `cbc:EndpointID[@schemeID = '0088'] | cac:PartyIdentification/cbc:ID[@schemeID = '0088'] | cbc:CompanyID[@schemeID = '0088']`
  for the scheme identifiers, the amount rule with 13 names, `cac:TaxCategory[upper-case(cbc:TaxExemptionReasonCode)='VATEX-EU-O']`
  and absolute paths such as `/ubl-invoice:Invoice/cbc:ID[$isGreekSender]`. Every `cbc:ID`, `cbc:CompanyID` and
  amount element is a candidate of several of them, and each full match runs the general search.
- Ten German rules (mode `M41`, 10 of its 12 rules) of the form
  `(/ubl-invoice:Invoice/cac:TaxTotal/cac:TaxSubtotal | /ubl-creditnote:CreditNote/cac:TaxTotal/cac:TaxSubtotal)[$supplierCountryIsDE and $customerCountryIsDE]`.
  The parenthesised union with a predicate is a single path with a postfix step: it has no final names and no last
  step for the pre-test, so S21 puts it in the list for every node and each element of the document goes through
  `getAnchors` (a `PathSearch` per branch) and, when a branch matches, the whole filter expression evaluated from the
  root.

Proposal, two parts:

1. **Distribute a boolean predicate over a parenthesised union** when compiling the matcher. For
   `(P1 | ... | Pn)[q1]...[qk]` where every `Pi` is a path pattern and every `qj` passes
   `ExprWalker.isFocusFreeBoolean` (never read as a position, so its value only depends on the node as context item),
   match it as `P1[q1]...[qk] | ... | Pn[q1]...[qk]`, the predicates appended to the last step of each `Pi`. A node
   is selected by the left side if and only if it is selected by some `Pi` and every `qj` is true for it as context
   item, which is the right side. This only changes `m_aUnionPaths`, `m_aLastSteps` and `m_aFinalNames` of
   `CompiledXsltPattern`; the pattern source, the default priority (0.5 for the parenthesised form) and the split into
   alternatives of XSLT 3.0 section 6.5 stay as they are. The German rules then get final names, go into the S21
   index, and the postfix search is not needed for them. Predicates that fail the test (numeric or positional)
   keep the current path.
2. **A direct matcher for simple path patterns.** At compile time, mark each union path whose steps are all `child`
   or `attribute` axis steps (plus the leading `/` of an absolute path) with name or kind tests and only predicates
   passing `ExprWalker.isFocusFreeBoolean`. Such a path is matched bottom-up without `PatternMatcher`, `PathSearch`,
   `AnchorSet` or visited sets: test the last step on the node, evaluate its predicates with the node as context
   item (`withFocus (aNode, 1, 1)`, as the fast path of `_predicatesMatch` already does, without the numeric check),
   go to the parent for the previous step, and at the start require a document node for an absolute path, or apply
   the child-or-top rule for a relative one-step path as `PathSearch.search` does. Each step has exactly one
   candidate (the parent), so there is no branching and no search state. Everything else (`//`, other axes, `start`
   expressions, postfix steps, positional or possibly numeric predicates) keeps the general search.

- Both parts can be checked with the existing pattern tests and the XSLT 3.0 conformance run; part 1 also with
  patterns whose predicate is numeric at run time (`(a | b)[$n]` with `$n` = 1 must keep the union semantics).
- Expected: most of the 25 % of the full matches and the 5.7 % of the postfix search on `PEPPOL-EN16931-UBL`;
  `CEN-EN16931-UBL` (no parenthesised patterns, mostly single names) gains less.

### S25 - Smaller costs in the Peppol reporting rules

Status: items 1, 2 and 4 done (2026-11-10): string `eq`/`ne`/`=`/`!=` through `_stringsEqual` in
`AtomicComparator._compareAtomics` and `_generalPair10`; a node without schema type to `xs:string` straight from its
string value in `SequenceTypeMatcher._convertSingleAtomic` (after the XPath 1.0 compatibility conversions, so every
rule of the function conversion still applies); `AtomicCaster.castStringToDouble` for the untyped values of the
aggregate functions (only the type dispatch is saved, the parse stays). Item 3 done (2026-11-11):
`FunctionLibrary.freeze` (only after the parent; the shared default library is frozen), `StylesheetCompiler` freezes
the stylesheet, package and xsl:original libraries at the end of the compilation and `EvaluateExtension` its library;
`FunctionCallSite` reuses an entry whose library was frozen before the lookup without reading the stamp.

Measured 2026-11-10: the same pipeline with Peppol Transaction Statistics Reporting 1.0.5 (TSR) and End User
Statistics Reporting 1.1.5 (EUSR), on generated valid reports with N unique entries (TSR: N subtotals each of
`PerSP-DT-PR` and `PerSP-DT-PR-CC`; EUSR: N subsets each of `PerDT-PR`, `PerDT-PR-EUC` and `PerDT-EUC`). Build
`1e44250` plus the S24 working copy, `CALLING_THREAD`, minimum of 4 to 8 runs, load average 6 to 7 (the ratios are more
reliable than the absolute times). Both engines report 0 failed asserts on the generated reports and the same results
on the 20 official test files of TSR 1.0.4 and 1.0.5 and EUSR 1.1.4 and 1.1.5.

| Rules | N | Size | Saxon | phoxtrot |
|---|--:|--:|--:|--:|
| TSR | 1 | 2 KB | 0.09 ms | 0.10 ms |
| TSR | 1,000 | 1.1 MB | 40 ms | 49 ms |
| TSR | 10,000 | 11 MB | 399 ms | 538 ms |
| TSR | 50,000 | 54 MB | 2,015 ms | 2,822 ms |
| EUSR | 1 | 12 KB | 0.38 ms | 0.43 ms |
| EUSR | 1,000 | 1.5 MB | 40 ms | 44 ms |
| EUSR | 10,000 | 15 MB | 371 ms | 493 ms |
| EUSR | 50,000 | 76 MB | 1,915 ms | 2,564 ms |

There is no dominant cost as in S21 or S24. In JFR profiles of N = 10,000 (shares of all samples; the recorded stacks
are cut at 64 frames, so the shares of outer frames are lower bounds) the large blocks are of similar size on both
engines: building the `xsl:key` indexes (phoxtrot `Engine._buildKeyIndex` 19 to 20 %, Saxon `KeyIndex.buildIndex`
21.6 %, TSR), parsing, rule lookup (phoxtrot `Engine._findRule` 6 to 9 %, Saxon `SimpleMode.getRule` 6.9 %) and
writing the SVRL. The gap is spread over the XPath evaluation of the asserts and the key `use` expressions. Four
items stand out:

1. **String equality through the collation order.** `AtomicComparator._compareAtomics` decides `eq`, `ne`, `=` and
   `!=` on two strings via `_compareComparable` → `_compareStrings` → `CollationRegistry.CODEPOINT.compare`, a
   code point loop: 4.0 % (TSR) and 3.2 % (EUSR) self time, from `normalize-space(@type) = 'PerSP-DT-PR'` and
   `normalize-space(@metaSchemeID) = 'SP'` in rule contexts, predicates and key `use` expressions. The node comparisons
   already use `_stringsEqual`, which is `String.equals` for the codepoint collation. Proposal: for `VALUE_EQ`,
   `VALUE_NE`, `GENERAL_EQ` and `GENERAL_NE` on two values of the string class, use `_stringsEqual` instead of the
   order.
2. **Argument conversion of built-in functions.** `XPathOperators.convertArgument` → `SequenceTypeMatcher.convert` is
   6.5 % (TSR) and 6.0 % (EUSR) inclusive, nearly all for built-in calls such as `normalize-space(@type)` with a single
   node as argument: atomisation (`Atomizer.getUntypedValue`), a new `xs:untypedAtomic` (`XdmAtomic.of`) and its cast
   to `xs:string` (`_convertSingleAtomic`). Proposal: a fast path for a single node passed to an optional atomic
   string parameter, from the string value of the node to the converted value without the intermediate atomic value.
   Whether this preserves every rule of the function conversion (typed nodes, XPath 1.0 compatibility mode) must be
   checked first.
3. **Modification stamp per function call.** `FunctionCallSite.getFunction` reads
   `FunctionLibrary.getModificationStamp` on every call, which adds the counters of the whole parent chain: 1.2 %
   (TSR) and 0.6 % (EUSR) self time. Proposal: if a library cannot change after compilation, mark it as frozen and
   return the cached definition without reading the stamp; otherwise keep a stamp that a change propagates, so that
   the read is a single field.
4. **Untyped values in `min` and `max`.** `FnNumeric._getAggregateInput` casts each `xs:untypedAtomic` to `xs:double`
   through the general `AtomicCaster.cast`: 2.7 % in EUSR, from the three `max(eusr:Subset/...)` asserts over 30,000
   values each. Proposal: a direct `xs:untypedAtomic` to `xs:double` conversion for this rule.

Checked and not proposed: `contains($cl_iso3166, ...)` (1.4 %) already ends in `String.indexOf` for the codepoint
collation; the key indexes are built once per key and document, from the name index (`_getKeyCandidatesFromNames`).

- Expected: items 1 to 4 together a few percent, not the whole gap (phoxtrot takes 1.1 to 1.4 times as long as Saxon).

## Suggestions from the ph-commons review (2026-11-10)

A review of ph-base and ph-collection for phoxtrot found three changes phoxtrot can make with the current ph-commons
(12.5.3), without waiting for new API. Larger proposals (code point compare, primitive int collections, XML
whitespace and name helpers, hex helpers, a concurrent bounded cache) are being added to ph-commons 12.6.0 and are
not listed here.

### S26 - Use the existing ph-commons helpers

Status: done (2026-11-10), with ph-commons 12.6.0. Item 1 was
replaced by `ConcurrentBoundedCache` (see S28); items 2 and 3 use `StringHelper.iterateCodePoints`/`getCodePoints`
(33 sites) and `StringHex.appendHexStringLeadingZero`.

1. **Regex cache through `LRUMap`.** `XPathRegex` (`phoxtrot-xpath/.../regex/XPathRegex.java:51-59`) declares an
   anonymous access-ordered `LinkedHashMap` subclass with `removeEldestEntry`. ph-collection's `LRUMap` is the same
   design (`new LRUMap <> (CACHE_SIZE)`), so the anonymous class can go. The write lock per lookup stays as long as
   the map is access-ordered.
2. **Code points without streams.** 10 `codePoints ().forEach (...)` calls in main code can use
   `StringHelper.iterateCodePoints (String, IntConsumer)` (ph-base), which avoids the `IntStream` pipeline. The 24
   `codePoints ().toArray ()` calls need an `int []`; from ph-commons 12.6.0 on, `StringHelper.getCodePoints (String)`
   returns it without a stream.
3. **No `String.format` for `\uXXXX`.** `JsonWriter.java:121,127`, `JsonParser.java:257` and `FnJson.java:790` (and
   `XdmParser.java:508` for `U+XXXX`) format 4 hex digits with `String.format`. `StringHex.getHexStringLeadingZero
   (int, 4)` gives the lower case form; for upper case, upper-case the 4 characters, or use a 16 character table.
   From ph-commons 12.6.0 on, `StringHex.appendHexStringLeadingZero (aSB, nValue, 4, true)` appends the upper case
   form without an intermediate String.

### S28 - Use the new ph-commons 12.6.0 helpers

Status: done (2026-11-10) for the targeted sites below, with ph-commons 12.6.0.

- Code point collation: `CollationRegistry.CODEPOINT.compare` is `CompareHelper.compareByCodePoint` (callers use only
  the sign).
- XML names: the checks of `XmlNames` delegate to `XmlNameChars` (same rules); `XmlNames` keeps the code point ranges
  for the regular expression classes `\i` and `\c`.
- XML whitespace: `XsdLexical` (`isXmlWhitespace`, `replaceWhitespace`, `collapseWhitespace`, `trimWhitespace`),
  `FnString.normalizeSpace`, `XsltNames.trimXmlWhitespace`/`isWhitespaceOnly` and `XdmDateTimeValue.trimXmlWhitespace`
  delegate to `XmlWhitespace`; the private copies in `XdmDateTimeValue`, `FnConstructor`, `FnSequence`, `FnString`,
  `XPathLexer`, `XsltNames` and `XsdFacetValidator` are gone. The whitespace-only checks of `XdmStreamReader`,
  `XdmToDom`, `MarkupWriter`, `FnJson` and `XsdBridge` keep "empty counts as whitespace" around
  `XmlWhitespace.isAllXmlWhitespace` (false for the empty string). `XsdInstanceValidator._isSpace` is Unicode
  whitespace, not XML whitespace, and stays.
- Caches: the regex cache (`XPathRegex`, was LRU with a write lock per lookup) and the UCA collation cache
  (`CollationRegistry`, was a read lock and a complete clear at 256 entries) are `ConcurrentBoundedCache`: lock-free
  reads, approximate eviction.
- `xsl:sort` (`SortKeyDef`) and the sorted groups of `xsl:for-each-group` keep the JDK sort of a list of boxed
  positions. `CollectionSort.getSortedIndices` (no boxing) was tried and reverted: the key comparison is the cost,
  and its insertion and merge sort needs more comparisons than the JDK's TimSort (comparator calls at 10,000 items:
  random 172,316 against 120,434, reversed 194,800 against 9,999, nearly sorted 78,038 against 13,932).
- Primitive int collections instead of `Integer` lists, sets and maps: `RegexTranslator` (group bookkeeping,
  `IntArrayList`), `FormatNumber`/`FormatInteger`/`FormatDateTime` (separator positions, `IntArrayList`, `IntHashSet`,
  `IntIntMap`), `CaseVariants.VARIANTS` and `NumberFormatter` (`FAMILY_INDEX`, `ALPHABET_INDEX`, `IntObjectMap`).

Not proposed:
- the character maps (`SerializationParams`, `CharacterMapExtension`: public API with `Integer` keys),
  compile-time `Integer` lists in the XSD and XSLT compilers, type-only swaps of `IdentityHashMap` and `ArrayDeque`,
  `codePointCount (0, len)` (no stream) and `XdmParser.JDK_NAME_CHARS` (parse error path only).

## Suggestions from the ph-schematron v11 plan (2026-11-10)

Source: `../ph-schematron/docs/PLAN-phoxtrot-engine.md`. ph-schematron 11 runs its XSLT pipelines on Saxon or
phoxtrot. For `document()`, `doc()` and `unparsed-text()` at validation time it gives phoxtrot the same policy as
Saxon today (`SaxonSecureResourceResolver`): local URL schemes are always allowed, remote network schemes are blocked
unless explicitly allowed, and `jar:` URIs are checked against the nested URI. ph-schematron implements this as a
JAXP `URIResolver` that throws for a blocked URI, so it relies on the resolver paths of the JAXP adapter below.

### S27 - Resolver and entity resolver of the JAXP adapter: tests and gaps

Status: done (2026-11-10), tests in `JaxpResolverTest` and `XdmParserEntityResolverTest.testAccessExternalDtd`.
1. Factory attribute `ATTR_ENTITY_RESOLVER` and `PhoxtrotTransformer.setEntityResolver` (initially the factory's);
   every parser of the adapter (stylesheets, modules, sources, `document()`/`doc()`) is created from
   `JaxpParserSettings`.
2. `XdmParser.setAccessExternalDtd` (default `all`), set from the factory's `ACCESS_EXTERNAL_DTD`. The JDK parser
   applies it to the external DTD and external entities, not to a source the entity resolver returns (checked on JDK
   21), so with secure processing only the entity resolver gives access.
3. A `jar:` URI needs `jar` and its nested URI allowed, checked down every nesting level.
4. A refusing `URIResolver`: modules fail with XTSE0165 at the `xsl:include`/`xsl:import` with the resolver's message
   (`StylesheetLoader`, a resolver that throws was unlocated before); `resolveText` raises FOUT1170 with the message
   instead of returning `null`; `doc-available`/`unparsed-text-available` stay `false`.
5. A directly read document that is not well-formed is logged as a warning; the other paths have tests.

The direct parser API is well tested (`XdmParserEntityResolverTest`: external DTD and entity, `null` from the
resolver, `EntityResolver2`, `SAXException` and `IOException` from the resolver, no call without external entities).
The JAXP adapter has three tests for resolution (`PhoxtrotTransformerFactoryTest.testUriResolverForInclude`,
`testUriResolverForDocument`, `testSecureProcessingBlocksDirectAccess`). Missing:

1. **No entity resolver on the JAXP path.** `phoxtrot-xslt` never calls `XdmParser.setEntityResolver`. Documents
   read for `document()`/`doc()` and stylesheet modules (`JaxpResourceResolver`, `FileResourceResolver`) are parsed
   without one; only `ATTR_LOAD_EXTERNAL_ENTITIES` switches external DTDs and entities on or off. Proposal: a factory
   attribute (e.g. `ATTR_ENTITY_RESOLVER`) and `PhoxtrotTransformer.setEntityResolver`, passed to every parser of
   the adapter. Tests: a `document()`-loaded file with an external DTD and an external entity, with
   `ATTR_LOAD_EXTERNAL_ENTITIES` off (nothing read, resolver not called) and on (resolver called with the resolved
   system ID, its result used), the same for an `xsl:include`d module.
2. **`ACCESS_EXTERNAL_DTD` has no effect.** The factory accepts and returns it, but with
   `ATTR_LOAD_EXTERNAL_ENTITIES` on `XdmParser` sets `ACCESS_EXTERNAL_DTD` to `all` on the reader
   (`XdmParser.java:629`), so secure processing (which sets it to the empty string) does not stop external DTDs.
   Either pass the factory value through or document that it is ignored. Test: secure processing plus
   `ATTR_LOAD_EXTERNAL_ENTITIES` on, a `document()` with an external DTD.
3. **Nested schemes pass the scheme check.** `JaxpResourceResolver.isAccessAllowed` (line 96) checks only the outer
   scheme: with `ACCESS_EXTERNAL_STYLESHEET` = `jar`, `jar:http://host/x.jar!/a.xml` is read. Check the nested URI
   of `jar:` too (as `SaxonSecureResourceResolver.isResourceAccessAllowed` does). Tests: `jar:file:` allowed and
   `jar:http:` refused with `jar` allowed; `jar:jar:http:` refused.
4. **A `URIResolver` that refuses.** No test for a resolver that throws `TransformerException`, which is how a
   blocking resolver works. Tests for `xsl:include`/`xsl:import` (compile error with location), `document()`,
   `doc()` (FODC0002 with the resolver's message), `doc-available()` (`false` or error, as specified), and
   `unparsed-text()`/`unparsed-text-available()`. In `resolveText` (line 298) the FODC0002 of the resolver is caught
   as `RuntimeException` and becomes "unavailable", so the reason of the refusal is lost; `resolveDocument` keeps it.
   Proposal: let the `XPathException` of the resolver through in `resolveText` as well.
5. **Smaller paths without tests:**
   - a directly read document that is not well-formed returns `null` (line 200) without a log entry, so
     `document()` cannot tell "missing" from "broken";
   - a URI without a scheme is refused by `isAccessAllowed`;
   - schemes are compared case-insensitively (`FILE:` against `file`);
   - the `URIResolver` of the factory against the one set on the `Transformer` for `document()` at run time.

### S29 - API for a Schematron XPath binding (`ph-schematron-pure-xpath-phoxtrot`)

Status: done (2026-11-11), item 2 (b) moved to S33 (done).
1. The public API of `phoxtrot-xpath` is listed in the README ("XPath API") and in the `package-info` of
   `com.helger.phoxtrot.xpath`, source compatible within 0.x.
2. (a) `DomToXdm.convertWithMapping` returns a `DomNodeMapping` with the DOM node of every XDM node (a merged text node
   maps to the first DOM text node of its run).
3. No new API: a module with the `xsl:function`s is compiled with `XsltCompiler` and the expressions against
   `XsltExecutable.createStaticContext`, evaluated with `createEvaluation` (functions see their global variables and
   keys); documented and tested (`XsltEvaluationTest`).
4. `FunctionLibrary.register (XdmQName, List <SeqType>, SeqType, IXPathFunction)`; the conversion rules are in the
   Javadoc of `IXPathFunction`.
5. `DynamicContext.setMaxSteps` (counted in `checkInterrupt` and `enterCall`, unlimited by default);
   `LargeStackRunner` and `EThreading` (renamed from `EXsltThreading`) moved to `com.helger.phoxtrot.xpath`.
6. `CompiledXPath.getFreeVariables` (`ExprWalker.getFreeVariables`, scoped).
7. Static errors: `XPathException.getExpressionOffset`/`Line`/`Column`; errors in an `xsl:function`:
   `XsltException.getFunctionFrame` (innermost function). Dynamic errors have no position in the expression (the AST
   keeps none).

ph-schematron 11 splits its pure engine (Schematron evaluated rule by rule with XPath, no XSLT) into a core and one
XPath binding per processor. The Saxon binding (`ph-schematron-pure-xpath-saxon`) uses s9api: `XPathCompiler`,
`XPathExecutable`/`XPathSelector` with context item and variables, `ExtensionFunction`, user functions loaded from
XQuery modules (`XQueryAsXPathFunctionConverter`), and Saxon's `DocumentWrapper` and `NodeOverNodeInfo` to move
between W3C DOM and the XPath tree. The phoxtrot binding builds on `XPathCompiler.compile (String, StaticContext)`,
`CompiledXPath` (immutable, thread-safe), `StaticContext`, `DynamicContext` (`withFocus`, `withVariable`,
`withLazyVariable`, `setGlobalVariableResolver`, `setResourceResolver`, `setInterrupt`) and `FunctionLibrary.register`
with `IXPathFunction`. What is missing:

1. **Stable public XPath API.** The classes above sit next to internal ones (`ast`, `eval`, `parser`), and
   `FunctionLibrary`/`IXPathFunction` are in the `fn` package with the built-in functions. Declare (Javadoc, package
   documentation or a facade package) which types are public API in 0.x and keep them source compatible, so a
   binding does not break with every phoxtrot release.
2. **From an XDM node back to the DOM node.** The validation handler API of the pure engine reports the rule context
   node as `org.w3c.dom.Node`, and callers often validate a DOM they own. `DomToXdm.convert (Node, String)` gives the
   XDM counterpart of one DOM node, but there is no way back from an `IXdmNode` (a rule match) to the original DOM
   node, and `XdmToDom` copies whole trees. Proposal, either:
   - (a) `DomToXdm` with an optional mapping (`IXdmNode` → source `Node`, e.g. a `Function` or a stored user data
     reference on the XDM node), or
   - (b) a read-only DOM view over an `IXdmNode` tree (like Saxon's `NodeOverNodeInfo`) for input that was parsed
     with `XdmParser`, so no DOM has to be built at all.
   Both are needed for drop-in behaviour: (a) for DOM input, (b) for stream input.
3. **User functions without Java code.** The Saxon binding loads user functions from XQuery modules. phoxtrot has no
   XQuery. Proposal: let `XsltCompiler` (or a small helper) compile a stylesheet module and export its public
   `xsl:function`s into a `FunctionLibrary` that `XPathCompiler` can use (the functions keep their own static
   context, global variables and keys of that module). The same would serve `xsl:function` elements inside a
   Schematron schema (ISO query binding `xslt2`/`xslt3`). Plain XPath 3.1 function items bound to variables
   (`let $f := function ($x) {...}`) work already and need no API.
4. **Typed Java extension functions.** `FunctionLibrary.register` takes the signature as a string in F&O notation.
   For an extension function API comparable to s9api `ExtensionFunction` (name, argument and result types as objects,
   argument conversion done by phoxtrot), a typed overload (`XdmQName`, `List <SeqType>`, `SeqType`, implementation)
   and documented conversion rules (atomisation, untyped promotion, cardinality errors) are needed.
5. **Limits for plain XPath.** `XsltTransformRequest` has a step limit and the large stack threads
   (`LargeStackRunner` in `phoxtrot-xslt`); plain XPath evaluation has only the function call depth
   (`DynamicContext`, XPDY0130) and runs on the calling thread. Deeply nested `and`/`or` chains or recursive user
   functions in a Schematron rule can overflow the default stack. Proposal: a step limit on `DynamicContext`, and the
   large stack runner moved to `phoxtrot-xpath` (or `phoxtrot-xdm`) so an XPath caller can use it.
6. **Free variables of a compiled expression.** The Saxon binding sets only the variables an expression references
   (`XPathExecutable.iterateExternalVariables`). With phoxtrot every `sch:let` must be declared on the
   `StaticContext` before compiling, and `setGlobalVariableResolver` supplies values on demand. A
   `CompiledXPath.getFreeVariables ()` (the declared variables the expression actually uses) would let the binding
   skip unused `sch:let` values and report unused ones; not required, the resolver works without it.
7. **Error details.** `XPathException` carries the error code. For the SVRL and the error handler the binding also
   needs the position in the expression (column) and, for errors raised in a user function, the function name and
   module location, as `XsltException` gives for XSLT.

## Suggestions from the FACTUR-X EXTENDED profile (2026-11-11)

From ph-sch2java: a FACTUR-X 2.5.2 EXTENDED invoice with 1,788 lines (394 group lines) took 456 s with the
Schematron interpreter on phoxtrot (Saxon HE on the isosch XSLT: 211 s). Most of it was one rule test that
ph-sch2java now evaluates once per document; the remaining line rules are quadratic in the number of lines
(`BR-FXEXT-08`, `-11`, `-12`), with sub-expressions that do not change within a predicate or quantifier but are
evaluated for every candidate or item.

### S30 - Loop-invariant function calls

Status: done (2026-11-11). `CallMemo` (package `eval`): a static call of a built-in function whose value is
determined by the context item and the variables it references (`ExprWalker.isDeterminedByContextItem`: no
`position`/`last`, no function items or lookups, only the focus-free functions and the context functions without
argument, each resolving to the default implementation) and that has an argument with work (not only literals,
variables or `.`) is kept per run with the identity tokens of the bindings of its variables
(`DynamicContext.getVariableToken`, an over-approximation of the free variables by
`ExprWalker.getAllVariableReferences`) and the static context. A call that reads the focus is only looked up in the
body of the innermost `for`/`some`/`every` at the focus of that loop (`DynamicContext.getLoopFocus`), where the
focus stays the same between iterations; in a predicate inside the body it is another item and nothing is looked up.
One value per call expression and run; errors are not kept. The plan of a call site is kept in its
`FunctionCallSite` per library state like the resolution. Examples: `normalize-space($item/.../ram:LineID)` in the
predicate of `//ram:IncludedSupplyChainTradeLineItem[normalize-space(.../ram:ParentLineID) = normalize-space($item/.../ram:LineID)]`,
`normalize-space(ram:AssociatedDocumentLineDocument/ram:ParentLineID)` in
`some $p in //.../ram:LineID satisfies normalize-space($p) = normalize-space(ram:AssociatedDocumentLineDocument/ram:ParentLineID)`.

### S31 - No copy of a whole index list per step

Status: done (2026-11-11). A named child or descendant step from one node whose result is a complete list of the
document's name index (`AxisNavigator.getNamedIndexList`: the kept child elements of a node with many children, or
all elements with the name for `//name` from a node whose subtree holds all of them) becomes a sequence once per run
and list (`XPathEvaluator._getIndexListSequence`, run memo by list identity) instead of being copied on every step.
The generated code of ph-sch2java (`XRt.step`) does not use it yet; it has no dynamic context there.

### S32 - `AbstractXdmNode.getRoot` in `collectNamedChildren`

Status: closed (2026-11-11), not reproduced. A JFR profile of the interpreter showed 18 % self time in `getRoot`
below `AxisNavigator.collectNamedChildren`, but only one element of the invoice has more than 32 children, so it is
called about a thousand times per validation; after S30 and S31 it is 0.1 % of the samples. Taken as an attribution
artefact of the profile.

## Suggestions deferred from S29 (2026-11-11)

### S33 - Read-only DOM view over an XDM tree

Status: done (2026-11-11). `XdmDomView` (`com.helger.phoxtrot.xdm.bridge`): `new XdmDomView (aNode).getNode (aXdmNode)`
gives the DOM node of any node of the tree, `getDocument ()` the document, `XdmDomView.getXdmNode (aDomNode)` the way
back. One DOM node per XDM node and view (kept on first access, so DOM nodes compare by identity); namespace
declarations are `xmlns` attributes before the attributes; no document type node; mutating methods throw
`NO_MODIFICATION_ALLOWED_ERR`, node creation, `cloneNode`, `importNode` and user data `NOT_SUPPORTED_ERR`. Tested by
reading the view back with `DomToXdm` and the JDK serialiser (`XdmDomViewTest`).

S29 item 2 (b): for input that is parsed with `XdmParser` (or streamed), a pure Schematron engine that reports
`org.w3c.dom.Node`s would need a DOM without building one: a read-only implementation of `Node`, `Document`,
`Element`, `Attr`, `Text`, `Comment`, `ProcessingInstruction`, `NodeList` and `NamedNodeMap` over `IXdmNode` (like
Saxon's `NodeOverNodeInfo`), every mutating method throwing `DOMException.NO_MODIFICATION_ALLOWED_ERR`. Not needed for
DOM input, which `DomToXdm.convertWithMapping` covers.

### S34 - Public streamability analysis for XPath expressions and patterns

Status: done (2026-11-11), option 1. `XPathStreamabilityAnalyzer` in `com.helger.phoxtrot.xpath` (`analyze` for a
`CompiledXPath` or text, `analyzePattern` for a pattern text; `setContextStreamed`, `addStreamedVariable`,
`addFunction` with category and parameter types) returns an `XPathStreamabilityResult` (posture, sweep,
`EStreamabilityVerdict`, `XPathStreamabilityReason`). `EPosture`, `ESweep`, `PostureSweep` and
`EStreamFunctionCategory` became public API; only `phoxtrot-xpath` is needed. Deviations: the reason names the
construct (axis step, root, function, variable, positional predicate, expression kind) without offset, as the AST
keeps no positions; it is found by re-analysing sub-expressions with the context of the whole, so it is a hint, and
among several offending operands the one found is not necessarily the first in the text. Not done: running the XSLT
3.0 streamability cases through the facade.

ph-schematron wants to tell upfront whether, and how, a Schematron can be validated while streaming. Per rule the
question is: can the rule context (an XSLT pattern) be matched on the current node alone, and do the `sch:assert`,
`sch:report` and `sch:let` expressions need (a) nothing beyond the context node, its attributes and ancestors
(motionless: one pass, constant memory), (b) only the subtree of the context node (burst: one pass, the matched
subtree buffered), or (c) anything else (`//` from the root, `preceding`/`following`, keys or `id ()` over the
instance, document-wide variables): two passes or the whole tree. This is the XSLT 3.0 posture and sweep analysis
(section 19), which phoxtrot has in `com.helger.phoxtrot.xpath.stream` (`XPathStreamability.getStreamability (IExpr,
StreamContext)`, `getPatternStreamability`, `PostureSweep`, `EPosture`, `ESweep`, `StreamContext`,
`IStreamFunctionResolver`). The README lists `stream` as internal, and the entry points take AST nodes (`IExpr`,
`CompiledXsltPattern`) from internal packages.

Options:

1. **Public wrapper (preferred).** A small, source compatible facade in `com.helger.phoxtrot.xpath` (or
   `com.helger.phoxtrot.xpath.streamability`), for example `XPathStreamabilityAnalyzer`:
   - Input: a `CompiledXPath` (or expression text plus `StaticContext`) for tests and variables; a pattern text plus
     `StaticContext` for rule contexts (no `CompiledXsltPattern` needed by the caller).
   - Context: whether the context item is a streamed node (striding) or a buffered one (grounded), so a caller can
     ask both "streamable as is" and "streamable after buffering the context subtree" (burst).
   - Variables: declare a variable as grounded (an atomic or a value computed in an earlier pass) or as streamed
     nodes, so schema-level `sch:let`s can be classified as precomputable.
   - Functions: a stream category per extension function or `xsl:function` (as `IStreamFunctionResolver` does
     internally), with a documented default for unknown ones.
   - Result: an immutable value with posture and sweep (public enums, the existing ones or copies), a simplified
     verdict (motionless, consuming downward, free-ranging), and the reason: the first offending sub-expression with
     its offset in the expression text and the construct (axis, function, variable).
   - Only `phoxtrot-xpath` needed (no `phoxtrot-xslt`), so an analysis tool does not pull in the XSLT engine.
2. **Make the existing API public.** Declare `stream` public and add a way to get the AST of a `CompiledXPath`
   (`getExpression ()` exists, but `IExpr` is internal) and to compile a pattern publicly. Less work, but exposes the
   AST and the 2,700 line analyser as API, which then cannot change freely within 0.x.

Tests: the XSLT 3.0 streamability test cases that phoxtrot already passes, run through the facade; Schematron-like
cases (attribute test, child test, `//` test, `preceding-sibling` test, `count (//x)` against a grounded variable,
a pattern with a downward predicate `cac:InvoiceLine[cbc:Quantity < 0]`).

## Suggestions from the ph-schematron v11 implementation (2026-11-11)

### S35 - Nesting limit settable through the JAXP adapter

Status: done (2026-11-11), point 1; point 2 not taken (the default stays 10,000 in every threading mode). The cap
at the default in `Engine` is gone, so `XsltTransformRequest.setMaxDepth` can raise the limit;
`XsltTransformRequest.UNLIMITED_DEPTH` (`Integer.MAX_VALUE`) means no limit but the stack (an overflow is still
XPDY0130). JAXP: factory attribute `PhoxtrotTransformerFactory.ATTR_MAX_DEPTH` (initial value of the transformers,
there is no depth limit at compile time) and `PhoxtrotTransformer.setMaxDepth`; test
`PhoxtrotTransformerFactoryTest.testDepthLimit` (50,000 levels on `THREAD_POOL`).

The ISO Schematron include step (`iso_dsdl_include.xsl`) checks expressions with named templates that recurse about
once per character. For the EUGEN UBL T14 and T15 rules of the ph-schematron test files (a code list test of 23,537
characters in `include/EUGEN-T14-codes.sch`) the step fails on phoxtrot with
`XPDY0130: Templates and functions are nested more than 10000 levels deep`; Saxon (no nesting counter, only the Java
stack) converts them. The limit is `XsltTransformRequest.setMaxDepth` (default 10,000), which the JAXP adapter does
not expose: the factory has `ATTR_MAX_STEPS`, but no attribute for the depth, so ph-schematron cannot raise it.

Proposal:

1. A factory attribute `ATTR_MAX_DEPTH` (a `Number` or a decimal string, 0 for the engine default, a value for no
   limit, like `ATTR_MAX_STEPS`), also applied to compilations, and `PhoxtrotTransformer.setMaxDepth`.
2. Consider a higher default (or no depth limit) when the transformation runs on a thread with the large stack
   (`NEW_THREAD`, `THREAD_POOL`), where a `StackOverflowError` is turned into XPDY0130 anyway; the depth counter then
   only cuts off legitimate deep recursion earlier than the stack would.

ph-schematron would set it like the step limit: no limit by default (as Saxon), configurable.

Test: a stylesheet with a named template recursing 50,000 times, run through `PhoxtrotTransformerFactory` with the
attribute set, on `THREAD_POOL`.

### S36 - Reject `xsl:result-document` under secure processing

Status: done (2026-11-11), as proposed below. `XsltCompileOptions.setSecondaryResultsAllowed` (default `true`,
`DEFAULT_SECONDARY_RESULTS_ALLOWED`), checked in `ResultDocumentExtension._compile`; `PhoxtrotTransformerFactory` sets
it to `!FEATURE_SECURE_PROCESSING` for each compilation. A nested `fn:transform` inherits it, at run time from the
caller's compile options and in a static expression (`use-when`, static parameters) from the options of the
compilation, which `StylesheetLoader` now passes as the host of the static dynamic context (so such a call also
inherits the other options, e.g. external entities and the backwards compatible claim). Tests:
`SecondaryResultsAllowedTest` (the cases of the table, an included module, `fn:transform` at run time and in a static
parameter) and `PhoxtrotTransformerFactoryTest.testSecureProcessingRejectsResultDocumentHref`.

With `XMLConstants.FEATURE_SECURE_PROCESSING` Saxon refuses to compile a stylesheet that contains
`xsl:result-document` (the secondary output destinations are disabled), so ph-schematron reports such a Schematron
XSLT as invalid (`SchematronSecureProcessingTest.testResultDocumentIsRejected`). phoxtrot compiles it and keeps the
secondary results in memory (`PhoxtrotTransformer.getLastResult ()`); nothing is written, but the stylesheet is
accepted. For the same behaviour on both processors, the JAXP adapter should reject an `xsl:result-document` with an
`href` at compile time when secure processing is on (a static error such as XTSE0010-style "not allowed", or a
phoxtrot specific code), and accept it as before otherwise.

Test: the `result-document.xslt` of ph-schematron (`xsl:result-document href="secondary.xml"`): `newTemplates` fails
with secure processing, succeeds without.

**Comparison with Saxon-HE 13.1** (black box through its JAXP factory, 2026-11-11). With
`FEATURE_SECURE_PROCESSING` Saxon fails `newTemplates` with XTSE0010 "xsl:result-document is disabled when extension
functions are disabled", located at the element, for every `xsl:result-document` that has an `href` attribute:

| Stylesheet | Saxon, secure processing | Saxon, default |
|---|---|---|
| `href="secondary.xml"` | XTSE0010 at compile time | runs, writes `secondary.xml` next to the result |
| `href=""` | XTSE0010 | runs, the content goes to the principal result |
| `href="{'x' \|\| '.xml'}"` (AVT) | XTSE0010 | runs, writes `x.xml` |
| in a named template that is never called | XTSE0010 | runs |
| under `xsl:if test="false()"` | XTSE0010 | runs |
| with `use-when="false()"` | compiles and runs | compiles and runs |
| without `href` | compiles and runs (principal result) | compiles and runs |
| only `format` | compiles and runs | compiles and runs |

So the check is static and depends only on the presence of the attribute, not on its value or on whether the
instruction is reached; `use-when` removes the element before it.

**Proposal:**

1. `XsltCompileOptions.setSecondaryResultsAllowed (boolean)` (default `true`). With `false`, compiling an
   `xsl:result-document` that has an `href` attribute (any value, an AVT included) is the static error XTSE0010
   located at the element, as in Saxon; one without `href` stays allowed. The check goes into
   `ResultDocumentExtension._compile`, so elements removed by `use-when` are not affected, and it covers included and
   imported modules and packages. A nested `fn:transform` inherits the setting (like the backwards compatible claim),
   so a stylesheet cannot get around it.
2. `PhoxtrotTransformerFactory` sets it to `false` while `FEATURE_SECURE_PROCESSING` is on (no separate attribute), and
   to `true` again when the feature is switched off.
3. Error code: XTSE0010 as Saxon does. The specification has no code for a disabled instruction; XTSE0010 is the code
   for an XSLT element that is not allowed in its place, which fits closest, and a phoxtrot specific code would make
   ph-schematron tell the two processors apart for no gain.

Note: the difference is about behaviour, not risk. phoxtrot's JAXP adapter never writes secondary results (they stay
in `PhoxtrotTransformer.getLastResult ()`), so secure processing loses nothing there that it needs to protect.

Tests: the eight stylesheets of the table through `PhoxtrotTransformerFactory`, with and without secure processing;
an `href` in an included module; `fn:transform` of such a stylesheet from a secure run.

### S37 - `generate-id()` values like Saxon

Status: closed (2026-11-11), not implemented: phoxtrot keeps its own scheme (following Saxon's would need its
sources, which phoxtrot does not use, and differs by tree model anyway). The form changed with S38; documented in
README "Implementation-dependent values".

ph-schematron treats Saxon as the reference: every difference of phoxtrot is recorded here. The ISO Schematron step
`iso_abstract_expand.xsl` builds the IDs of patterns instantiated from abstract patterns as
`concat(generate-id(.), $is-a)`, so these IDs end up in the created XSLT and in the SVRL (`active-pattern/@id`).
Saxon 13.1 gives e.g. `w141aac11spacesAtStartEnd` (for a node of a wrapped W3C DOM), phoxtrot `id1spacesAtStartEnd`
(ph-schematron test files `CellarBook.sch` and `schematron-svrl.sch`; ph-schematron normalises them in its comparison
tests for now). The values are implementation-dependent by the specification, so this is about compatibility, not
conformance.

To decide in phoxtrot: produce the same values as Saxon for the same input (which would mean following Saxon's
scheme, also for its different tree models: TinyTree, DOM wrapper), or keep the own scheme and document the
difference. If the scheme is kept, ph-schematron keeps the normalisation and documents the difference for users who
compare SVRL across processors.

### S38 - `generate-id()` values collide with IDs of the input

Status: done (2026-11-11). Addendum to S37. `fn:generate-id` gives `d<tree>n<node>` (e.g. `d1n5`): the number of
the tree (root) in the run and the number of the node in it, both in the order of the first request
(`FnAccessor._generateId`). F&O allows only ASCII letters and digits, so the form cannot use a separator that IDs
rarely contain; it is still unlike `id1`-style author IDs.

SchXslt 1 and 2 use `generate-id()` for pattern IDs, template names, modes and map keys. phoxtrot's values (`id1`,
`id2`, ...) have the same form as IDs that authors write themselves: for `example-assert.sch` of the ph-schematron
test files (an `assert` with `id="id1"`) the XSLT created on phoxtrot has the generated pattern ID `id1` next to the
assert ID `id1`; Saxon's values (`w84148aab7` on a wrapped DOM, `d84976e9` on its own tree) do not collide there.
The SVRL is still the same in that case, but a stylesheet that mixes generated and author IDs in one key space can
behave differently. If S37 keeps an own scheme, it should at least use a form that is unlikely in documents (e.g. with
a document number and a character that IDs rarely contain, like Saxon's `d<doc>e<node>`).

### S39 - `URIResolver.resolve` with the original `href` and the base URI

Status: done (2026-11-11). API change: every `IResourceResolver` method takes a `ResourceUri` (`absoluteUri`, `href`
as written, `baseUri`), filled at every call site (include/import, `document()`, `fn:doc`, `unparsed-text`, `json-doc`,
collections, `xsl:source-document`, `xsl:merge-source`, `fn:transform`, `parameter-document`, `schema-location`;
a package location and the streamed principal source have no reference and pass the URI as both).
`JaxpResourceResolver` calls `URIResolver.resolve (href, base)` with `""` for no base and reads the absolute URI
itself when it returns `null`. Tests: `PhoxtrotTransformerFactoryTest.testUriResolverForInclude` (with and without
system ID) and `testUriResolverForDocument`.

The JAXP adapter calls `URIResolver.resolve (href, base)` with the URI it resolved itself as both arguments (README:
"with the absolute URI the engine resolved as href and as base"). JAXP specifies `href` as the attribute value as
written (relative or absolute) and `base` as the base URI in effect, and Saxon calls it that way. The difference
breaks resolvers that resolve relative references against their own default base when the stylesheet has no base
URI: ph-schematron compiles the XSLT created from a Schematron from a DOM without system ID and uses a
`DefaultTransformURIResolver` with the Schematron's directory as default base. For
`<xsl:include href="include.xsl"/>` (ph-schematron `Issue077Test`, Schematron with `allow-foreign`) Saxon calls
`resolve ("include.xsl", "")`, the resolver uses its default base and finds the file; phoxtrot calls
`resolve ("include.xsl", "include.xsl")`, the resolver treats `include.xsl` as the base, the include is not found
(XTSE0165) and the Schematron is reported as invalid.

Proposal: call `resolve` with the `href` as written and the base URI of the module (or of the instruction for
`document()`/`doc()`/`unparsed-text()`), `null` or `""` if there is none, as Saxon does; resolve against the base only
when the `URIResolver` returns `null`.

Test: a stylesheet without system ID with `<xsl:include href="inc.xsl"/>` and a `URIResolver` that records its
arguments: it must receive (`inc.xsl`, `""` or `null`); with a system ID `file:/a/main.xsl` it must receive
(`inc.xsl`, `file:/a/main.xsl`).

### S40 - JAXP `DOMResult`: no serialisation, no namespace map copies

Status: items 1 and 2 done (2026-11-11), items 3 and 4 see the measurement below. Item 1:
`XsltTransformRequest.setPrincipalTreeOnly`, set by `PhoxtrotTransformer` for `DOMResult` and `SAXResult`
(`principalSerialized ()` is then empty). Item 2: `IXdmNode.declaredNamespaces ()`, a read-only view without copying,
used by `MarkupWriter`, `XdmToDom`, `XdmToSax`, `XdmSaxEmitter`, `XdmDomNamedNodeMap`, `NodeCopier` and `FnJson`.

Profile of ph-schematron's `BenchmarkProcessorSize.validateDom` (ISO Schematron, 20,000 items, compiled once; JFR,
2026-11-11, phoxtrot `7fab8a1`): 56.9 ms per validation on phoxtrot against 42.3 ms on Saxon-HE 13.1. Split by phase
(share of the CPU samples, converted to ms per validation):

| Phase | Saxon | phoxtrot |
| ----- | ----: | -------: |
| Input: DOM navigation (Saxon wraps the DOM) / `DomToXdm` (phoxtrot) plus the XSLT execution | 32.3 | 42.5 |
| ... of which serialising the result (`XsltTransformer._run` → `XdmSerializer.serialize`) | - | 9.3 |
| ... of which `DomToXdm` | - | 6.1 |
| Result tree to the `DOMResult` (Saxon `DOMWriter`, phoxtrot `XdmToDom`) | 8.0 | 10.4 |
| Reading the SVRL DOM with JAXB (same code on both) | 1.9 | 4.0 |

Without the serialisation and the input conversion, phoxtrot's XSLT execution itself (about 27 ms) is not slower than
Saxon's execution on the wrapped DOM (32.3 ms). The overhead is around it:

1. **Unused serialisation for a `DOMResult`.** `PhoxtrotTransformer._transformToDom` calls
   `XsltExecutable.transform (aRequest)` without raw delivery, so `XsltTransformer._run` builds the result tree *and*
   serialises it into `XsltTransformResult`'s string, which `_transformToDom` never reads. 139 of 846 samples (16 %).
   Proposal: request the tree only (like `isRawDelivery`, but with the tree) for `DOMResult` and `SAXResult`, or build
   the DOM directly from the result events.
2. **`AbstractXdmNode.getDeclaredNamespaces ()` copies a `CommonsLinkedHashMap` on every call**
   (`CommonsLinkedHashMap.getClone`), and it is called per element by `MarkupWriter._writeStartTag` (74 samples) and
   `XdmToDom._createElement` (61 samples), together 135 samples (16 %, overlapping with item 1). Proposal: a read-only
   view or an iteration method (`forEachDeclaredNamespace`) for internal callers; most elements declare none, so an
   empty-check before the copy already avoids most of it.
3. **Input conversion.** `DomToXdm` takes about 6 ms for 20,000 elements (`XdmTreeBuilder.startElement`,
   `ArrayDeque.addFirst`, `XdmTreeBuilder.<init>` per document); `XdmDocumentNode._buildNameIndex` adds 4 % of the
   execution samples. Saxon avoids the conversion by navigating the DOM through a wrapper.
4. **Not explained:** reading the same SVRL DOM with JAXB takes 4.0 ms after phoxtrot and 1.9 ms after Saxon; the DOM
   built by `XdmToDom` has the same elements, attributes, namespace declarations and text nodes as the one of Saxon's
   `DOMWriter` (checked on a small SVRL). Possibly a JIT or measurement effect; to be checked once items 1 and 2 are done.

Allocation per validation is about twice Saxon's (148 MB against 71 MB for 20,000 items). Items 1 and 2 cause
14 % of the sampled allocated bytes (serialisation 11 %, map copies 9 %, overlapping); most of the rest is allocated
by the XSLT execution itself (68 % of the samples including the serialisation).

**Measured after items 1 and 2** (2026-11-11; JMH `BenchmarkProcessorSize.validateDom`, 20,000 items, the
benchmark jar built once against phoxtrot `7fab8a1` and once against the change, same machine, one after the other):

| | `7fab8a1` | with items 1 and 2 | Saxon-HE 13.1 |
| --- | ---: | ---: | ---: |
| ms per validation | 56.3 ± 1.5 | 46.7 ± 1.6 | 42.2 ± 0.4 |
| MB allocated per validation | 148 | 124 | 72 |

Split of the new profile (JFR execution samples, all threads): XSLT execution 62.5 %, result tree to DOM 18.6 %,
`DomToXdm` 13.1 %, JAXB 5.7 % (Saxon: execution 73.3 %, DOM writing 24.2 %, JAXB 2.0 %). The remaining gap of about
4.5 ms is about the input conversion (13.1 % of 46.7 ms = 6.1 ms).

Item 4: the DOMs are the same. For 20,000 items both processors' SVRL DOMs are `DocumentImpl` with 20,003
`ElementNSImpl`, 20,004 attributes, 5 namespace attributes, one comment, no text nodes, and reading them with
`SVRLMarshaller.read` in one JVM takes the same time (about 21 ms each, also for a deep copy of phoxtrot's DOM made by
`importNode`). The JAXB difference in the benchmark (2.7 against 0.9 ms, all in `DOMScanner.visit` self time) is
therefore not caused by the DOM phoxtrot builds but by the state of the run around it (JIT, memory).

Item 3: no DOM wrapper (decided 2026-11-11). `IXdmNode` is sealed (`permits AbstractXdmNode`) and the engine relies on
its own node model (document order numbers, name indexes, numbered tree builders), so a wrapper would be a second node
model, which `CLAUDE.md` rules out. `DomToXdm` was tuned instead: the walk follows the sibling and parent links instead
of pushing two records per node, the SAX attributes object is reused, the namespace map is only created for an
element with declarations, and DOM text goes to the new `XdmTreeBuilder.characters (String)` without a `char []`
copy. For the 20,000 items of the benchmark (about 100,000 DOM nodes) one conversion went from 2.62 ms and 18.3 MB
allocated to 2.29 ms and 8.1 MB (best of 200 runs after 100 warm-up runs, one JVM).

### S41 - XSLT execution hotspots of a Schematron validation

Status: items 1 (see S42), 2, 3 (in part) and 4 done (2026-11-11).

* Item 2: `CompiledXsltPattern._matchesUnionPaths` creates the context with the node as current item only for a path
  that needs it (`PatternMatcher.DirectPath.hasPredicates`, or the general search); `/root/item`, `text()` and
  `node()` are matched with the caller's context. No node-kind index for the other rules (`canMatch` already
  rejects `text()` for an element cheaply).
* Item 3: the elements of one literal result element share one map of namespace declarations, built at compile time
  (`IXdmNode.declareSharedNamespaces`; `AbstractXdmNode.internalDeclareNamespace` copies it before the first change of
  an element). The declarations themselves are unchanged (no namespace reducer). The fixup walk was not changed:
  measured alone on an SVRL-shaped tree of 20,001 elements (best of 300 runs, one JVM), `fixNamespaces` takes
  0.15 ms with shared maps (0.23 ms with one map per element) and `assignDocumentOrder` 0.13 ms, so carrying the
  scope down the walk or merging it with the numbering could save a fraction of 0.3 ms at most.
* Item 4: the premise did not hold. A child lookup only uses the index for a parent with more than 32 children
  (`AxisNavigator.MIN_CHILDREN_FOR_INDEX`), here the root with its 20,000 `item` children; that lookup built the
  index of all 40,001 elements. `XdmDocumentNode.getChildElementsByName` now keeps the child lists on their own
  (per numbering) and fills a list from one pass over the children of the parent, or from the element index if that
  is built already; it never builds the index itself.

Measured with S42 (2026-11-11; JMH `BenchmarkProcessorSize.validateDom`, 20,000 items, the benchmark jar built once
against phoxtrot `a996fee` and once against the change, same machine, one after the other):

| | `a996fee` | with S41 and S42 | Saxon-HE 13.1 |
| --- | ---: | ---: | ---: |
| ms per validation | 45.9 ± 0.7 | 37.5 ± 0.8 | 41.8 ± 1.0 |
| MB allocated per validation | 111 | 79 | 72 |

Profile of ph-schematron's `BenchmarkProcessorSize.validateDom` after S40 (ISO Schematron, 20,000 items, compiled once;
JFR, 2026-11-11, phoxtrot `a996fee`, Saxon-HE 13.1): 46.1 ms per validation on phoxtrot against 43.8 ms on Saxon,
111 MB allocated against 72 MB. Split by phase (share of the CPU samples, converted to ms per validation):

| Phase | Saxon | phoxtrot |
| ----- | ----: | -------: |
| Input: DOM navigation through the wrapper (Saxon) / `DomToXdm` (phoxtrot) | 16.5 | 5.3 |
| XSLT execution | 16.9 | 28.7 |
| Result tree to the `DOMResult` | 8.7 | 7.9 |
| Reading the SVRL DOM with JAXB (same code on both) | 1.7 | 4.2 |

Input plus execution is now on par (33.4 against 34.0 ms). The JAXB difference of S40 item 4 is not a property of the
DOM: in one JVM, reading the two SVRL DOMs alternately (also directly after each transformation) takes the same time.
No action proposed for it.

phoxtrot's execution (404 samples, about 28.7 ms) has these hotspots:

1. **Union of child steps in every `xsl:apply-templates`.** `XPathEvaluator._evalSet` takes 92 samples (23 %, about
   6.5 ms, including the child steps themselves). Details and measurement in S42.
2. **Template rule search.** `Engine._findRule` takes 63 samples (16 %, about 4.5 ms), 37 of them in
   `CompiledXsltPattern.matches` (`_matchesUnionPaths`, `PatternMatcher$DirectPath.match`,
   `DynamicContext.withCurrentItem`, `PatternMatcher._canAxisSelect`). The patterns of the mode are tested one after
   the other for every node. Proposal: check whether `Mode.getNamedRuleIndexes` pre-filters path patterns like
   `/root/item` and the fallbacks (`text()`, `@*|node()`) by node kind and name, and avoid a new dynamic context per
   pattern test.
3. **Namespace declarations of literal result elements.** Each `svrl:fired-rule` declares all five in-scope namespaces
   of the stylesheet (`CoreInstructions` line 389 → `XdmElementNode.declareNamespace`: a new `CommonsLinkedHashMap` per
   element, and the namespace node cache is dropped per declaration): 23 samples (about 1.6 ms), 2.6 % of the sampled
   allocation. Afterwards `NamespaceFixup.finish` walks the finished tree twice: `fixNamespaces` (`_isBound` →
   `lookupNamespaceUri` through the ancestors for every element, 28 samples) and `assignDocumentOrder` (15 samples),
   together 43 samples (11 %, about 3 ms). The resulting DOM has the declarations on the root only. Proposal: do not
   declare on a literal result element a namespace that its parent in the result tree already binds to the same URI
   (like Saxon's namespace reducer), or share one immutable map per instruction; and fix and number in one walk.
4. **Name index of the input document.** The first child lookup by name (`AxisNavigator.getNamedIndexList` →
   `XdmDocumentNode._buildNameIndex`) indexes all elements of the document: 13 samples (about 0.9 ms); measured alone
   0.6 ms and 1.8 MB for the 40,001 elements. In a single validation pass every lookup is on a parent with one or two
   children. Proposal (low priority): use the index only for descendant searches or parents with many children.

The interrupt check (`PhoxtrotTransformer` line 562, `aCaller.isInterrupted ()`) shows up with 7 samples (2 %).

Note on JFR allocation samples: their weights overrate large arrays. The name index appeared with 8.7 % of the sampled
bytes (about 9.7 MB per validation), but one build allocates 1.8 MB.

### S42 - Union of steps on the same axis as one step

Status: done (2026-11-11), items 1 to 3. The parser's `IExpr.SetExpr` derives `stepUnion ()` (`IExpr.StepUnion`, the
node tests of the `attribute::` and of the `child::` operands) for a union whose operands are all relative paths of
one such step without predicates, or unions of them (the 3-argument constructor keeps every call site).
`XPathEvaluator._evalStepUnion` then scans the attributes and the children of the context node once each and keeps
a node that passes any test of its axis: attributes before children is document order, and one scan gives no
duplicates, so nothing is sorted. The errors stay those of the steps (XPDY0002, XPTY0020). Other axes and steps with
predicates keep the general evaluation. The operator name is only built for the XPTY0004 message. Measurement: see
S41.

The ISO Schematron skeleton (`iso_schematron_skeleton_for_saxon.xsl`, variable `context-xpath`, used in the
`xsl:apply-templates` of the fallback template `match="@*|node()"`, i.e. for every node of the input) selects

* `*|comment()|processing-instruction()` by default,
* `@*|*|comment()|processing-instruction()` if a rule context contains `@` or `attribute`,
* `*` if a rule context contains `(`.

Its comment says that `node()[not(self::text())]` is slower in Saxon than the union, so Saxon optimises the union.
phoxtrot evaluates it literally (`XPathEvaluator._evalSet`): a left-deep binary `SetExpr` tree, where every level
evaluates both operands (one scan of the child axis per step), checks them with `_checkNodes`, concatenates them and
sorts and deduplicates them with `NodeSorter.sortAndDeduplicate`. In addition, `_evalSet` computes
`aExpr.op ().name ().toLowerCase (Locale.ROOT)` on every evaluation, although the name is only used in the error
message of `_checkNodes` (8 samples and 3 % of the sampled allocation in the S41 profile).

Measurement (2026-11-11, phoxtrot `a996fee`, Saxon-HE 13.1, JDK 21; a stylesheet with the skeleton's template
structure in mode `M0`: `match="/root/item"` with priority 1000, `match="text()"` priority -1, `match="@*|node()"`
priority -2, each applying templates to the select below; input 20,000 `item` elements with a `value` child and
whitespace text, passed as `DOMSource`, so the input conversion is included; best of 15 runs after warm-up, one JVM):

| `select` | Saxon [ms] | phoxtrot [ms] |
| -------- | ---------: | ------------: |
| `*` | 5.0 | 6.3 |
| `*\|comment()\|processing-instruction()` | 5.9 | 9.1 |
| `node()[not(self::text())]` | 6.1 | 9.1 |
| `node()` | 6.2 | 8.7 |
| `@*\|*\|comment()\|processing-instruction()` | 18.7 | 14.0 |

The union costs phoxtrot 2.8 ms over `*` (Saxon 0.9 ms); the predicate form is no faster on phoxtrot. With attributes
phoxtrot is faster than Saxon.

Proposal:

1. At compile time, rewrite a union (`|`/`union`) whose operands are all single-step relative paths on the same axis
   without predicates into one step with a union node test (e.g. `child::(element() | comment() |
   processing-instruction())` as an internal node test that matches if any of the tests matches). One scan of the
   axis gives the nodes in document order without duplicates, so no sorting is needed.
2. For operands on different axes from the same context where the order is known statically, concatenate without
   sorting: `@*|child::...` is "attributes, then children", which is document order (attributes of an element precede
   its children).
3. Compute the operator name in `_evalSet` only when `_checkNodes` raises the error (or use a constant per `ESetOp`).

Saxon is the reference for the result, which must not change: the same nodes in document order without duplicates.


### S43 - Remaining hotspots after S41 and S42: namespace fixup pass and name index

Status: item 2 done (2026-11-28), with a change: the proposal "use the shortcut only if the index already exists"
loses where it pays off, so a last child step uses `XdmDocumentNode.getElementsByNameWhenRepeated` (the index if it
is built, otherwise nothing until such calls were made for a quarter of the nodes of the tree, then it is built; rent
or buy). A last descendant step still builds the index, as its evaluation does. Measured on JDK 21 (20,000 lines of
8 nodes, one per-line expression evaluated from each line, best of 300 runs, one JVM, µs per pass):

| Per line | before | now |
|---|--:|--:|
| `number(Item/value)` (the name occurs) | 1,942 | 911 |
| `exists(Item/Tax/Reason)` (absent) | 1,181 | 538 |
| `Item/Tax/Reason` (absent) | 1,119 | 371 |
| five absent `exists(Item/X/Y)` joined by `or` | 1,949 | 2,500 |

The index costs about 1 ms here, a check without it about 20 ns; the last row is the price of the rule (the index
comes after 40,000 checks), below twice the cost of building it at once. Item 3 closed (2026-11-28) without a change: it names no single cost (no
method above 7 samples) and S54 has since removed the second test of the last step of a pattern in the rule search.

Item 1 done (2026-11-28) with proposal (c) in a smaller form: `NamespaceFixup.finish` fixes each element in the walk
that numbers the tree (`IXdmNode.assignDocumentOrder (Consumer)`, the same pre-order as `fixNamespaces`) instead of
walking the finished tree twice. Proposal (a) was not taken: an element whose shared namespace map binds its names
already costs only one map lookup on itself, so a flag would save that lookup and still need the walk. Measured on
JDK 21 with an SVRL-shaped run (20,000 `svrl:fired-rule` and about 2,900 `svrl:failed-assert` elements from a
literal result stylesheet, tree result only, calling thread, best of 300 runs, one JVM): 4.81 ms before, 4.48 ms now;
without any fixup (incorrect, for comparison only) 4.34 ms.

Measured 2026-11-11 with phoxtrot `c09e6c0` (S36, S41, S42), Saxon-HE 13.1, JDK 21. Effect of S41 and S42 on
ph-schematron's `BenchmarkProcessorSize` (ISO Schematron, compiled once; JMH, `-prof gc`):

| Input | Items | Saxon [ms] | phoxtrot `a996fee` [ms] | phoxtrot `c09e6c0` [ms] | Alloc Saxon / `c09e6c0` [MB] |
| ----- | ----: | ---------: | ----------------------: | ----------------------: | ---------------------------: |
| DOM | 1,000 | 2.00 | 2.18 | 1.83 | 3.8 / 4.0 |
| DOM | 20,000 | 42.52 | 46.46 | 38.48 | 71.5 / 79.1 |
| stream | 20,000 | 47.12 | 52.15 | 44.69 | 85.9 / 94.2 |

The S42 measurement again (same stylesheet and input): `*|comment()|processing-instruction()` 9.1 → 6.3 ms (Saxon
5.9 ms), `@*|*|comment()|processing-instruction()` 14.0 → 8.1 ms (Saxon 19.0 ms).

JFR profile of the DOM validation with 20,000 items (37.6 ms on phoxtrot, 42.4 ms on Saxon; share of the CPU samples
converted to ms per validation): input conversion 5.9 ms (Saxon navigates the DOM through its wrapper: 16.7 ms),
execution 23.6 ms (Saxon 14.4 ms), result tree to DOM 5.2 ms (Saxon 8.8 ms), JAXB 3.0 ms (Saxon 2.4 ms). The execution
(385 samples) has these hotspots:

1. **`NamespaceFixup.finish` is now the largest single item:** 56 samples (15 % of the execution, about 3.4 ms). It
   walks the finished result tree twice: `fixNamespaces` (43 samples; `_fixElement` → `_isBound` →
   `AbstractXdmNode.lookupNamespaceUri`, one `LinkedHashMap.get` per element, 27 samples) and `assignDocumentOrder`
   (13 samples). Both run after the whole tree is built, so the nodes are no longer in the cache. Proposals: (a) mark
   the elements that can need a fixup (`xsl:element`, `xsl:copy`, namespaced attributes added later) and skip the
   others: a literal result element whose shared namespace map binds its own prefix and those of its attributes is
   correct by construction; (b) or fix an element when it is attached to its parent, when the parent's bindings are at
   hand; (c) number the nodes while the tree is built (in document order, as the builder appends), instead of a
   second pass.
2. **Name index built for an empty check:** `XPathEvaluator._isEmptyByNameIndex` (from a path in a function argument,
   `_evalFunctionCallDirect` → `_evalPath`) calls `XdmDocumentNode.getElementsByName`, which builds the index of all
   elements of the input document: 16 samples (about 1 ms; 0.6 ms and 1.8 MB measured alone for 40,001 elements). In
   a single validation pass the name occurs (`value` in `number(value)`), so the shortcut never pays off. Proposal: use
   the shortcut only if the index already exists, or build it only for descendant searches.
3. **Template rule search** (`Engine._findRule`): 76 samples (20 %, about 4.6 ms), spread over `_isRuleMatch`,
   `CompiledPattern.matches`, `PatternMatcher._canAxisSelect`, `DirectPath.match`, `Mode.getNamedRuleIndexes` and the
   step counting of `checkInterrupt`, without a single hotspot (no method above 7 samples). Only an observation; S41
   item 2 did not change it measurably (63 of 404 samples before, 76 of 385 now).

### S44 - Burst context mode for the streamability facade, and XSLT function signatures for analysis hosts

Status: done (2026-11-12), items 1 and 2. `EStreamContextMode` (`STREAMED`, `BURST`, `GROUNDED`) via
`XPathStreamabilityAnalyzer.setContextMode`, verdict `EStreamabilityVerdict.BURST` (new constant; `isStreamable ()`
now means motionless or consuming, `isBurstStreamable ()` is anything but free-ranging), `addExternalNodeVariable`;
the walk is `com.helger.phoxtrot.xpath.stream.XPathBurstAnalysis` (regions per value: context node, below it,
ancestors, attributes of ancestors, external nodes; fails closed). A burst verdict carries the reason of the streamed
analysis, a free-ranging one the construct that leaves the subtree. Deviations from the proposal: the result of the
expression must not contain ancestors (the host may atomise it); `fn:current-group`, `fn:current-merge-group` and
the accumulator functions are free-ranging (fail closed); function items and map or array entries must not hold nodes
of the document. Item 2: `FunctionLibrary.createDefaultWithXsltSignatures ()`, the signatures of `phoxtrot-xslt`,
calls raise XPST0017 (as the XSLT functions outside a transformation do).

ph-schematron wants a report that sorts each Schematron rule into one of three classes (decided 2026-11-12: report only,
in a new module `ph-schematron-streamability` that depends on `phoxtrot-xpath` only):

| Class | Meaning | Example test |
|---|---|---|
| Motionless | everything is known at the start tag of the context element; constant memory | `@currencyID = 'EUR'` |
| Burst | only the subtree of the context element is needed; it is buffered, checked and dropped | `cbc:A = 'x' or cbc:B = 'y'` |
| Non-local | data outside the subtree is needed: the whole tree or a second pass | `//cbc:ID`, `../cbc:X`, `key('k', @id)` |

The line between burst and non-local is the one that matters: most rules of the Peppol and EN 16931 rule sets look
at one line or party and its children, and a rule set that is all burst can be validated element by element on any
document size.

`XPathStreamabilityAnalyzer` (S34, phoxtrot `cc8329b`) cannot draw that line. Measured 2026-11-12 with a probe
(`analyze` with the expression text; `cbc`, `cac`, `u` declared; `key`, `current`, `document` registered as stand-ins):

| Expression | Streamed context (default) | `setContextStreamed (false)` |
|---|---|---|
| `@id = 'x'` | MOTIONLESS | MOTIONLESS |
| `cbc:ID`, `count(cac:Line) > 0` | CONSUMING | MOTIONLESS |
| `cbc:A = 'x' or cbc:B = 'y'`, `exists(cbc:A) and exists(cbc:B)` | FREE_RANGING | MOTIONLESS |
| `sum(cac:L/cbc:A) = cbc:Total` | FREE_RANGING | MOTIONLESS |
| `let $x := @id return $x = 'a'`, `every $l in cac:Line satisfies $l/cbc:Q > 0` | FREE_RANGING | MOTIONLESS |
| `../cbc:ID`, `//cbc:ID`, `/Invoice/cbc:ID`, `preceding-sibling::cac:Line` | FREE_RANGING | MOTIONLESS |
| `key('k', @id)` | FREE_RANGING | MOTIONLESS |
| `u:check(@id)` (undeclared extension function) | FREE_RANGING | FREE_RANGING |

Both answers are correct for what they ask, but neither is the burst question:

- A streamed context applies the XSLT 3.0 rules for one forward pass without buffering, so two downward reads or a
  variable bound to streamed nodes is free-ranging, the same class as `//` and `key ()`.
- A grounded context is a node with the whole tree in memory, so every axis is available and `//cbc:ID` or
  `../cbc:ID` is motionless. This was the "streamable after buffering the context subtree" question of S34; it
  cannot tell the subtree from the rest of the tree.

**Proposal:**

1. **A burst context mode.** For example `XPathStreamabilityAnalyzer.setContextMode (EStreamContextMode)` with
   `STREAMED` (today's default), `BURST` and `GROUNDED` (today's `setContextStreamed (false)`; the boolean setter can
   stay as a shortcut). In `BURST` the context node is the root of a buffered subtree, as after `copy-of (.)`, but
   keeps its place in the document:
   - The context node, its attributes and every node below it are grounded: any number of reads, any downward
     axis, predicates, variables and higher-order use are fine.
   - The ancestors of the context node and their attributes are available as in streaming (name, attributes,
     `ancestor::x/@id` motionless); their other children and anything reached from them are not.
   - Not available (free-ranging): the root (`/`, `//` from the root, `root ()`), `parent::` and `ancestor::` followed
     by a downward or sideways step, the `preceding`/`following` and sibling axes from the context node,
     `fn:key`, `fn:id`, `fn:idref`, `fn:element-with-id` over the instance (also with an explicit third argument
     that is not a node of the subtree), and positional patterns that need the siblings.
   - `fn:doc`, `fn:document`, `fn:collection` and literal values stay as today (other documents are not the streamed
     one).
   - The verdict: `MOTIONLESS` if the expression is motionless with a streamed context (as today), else `BURST`
     (new constant, or a separate `isBurstStreamable ()` on the result, whichever keeps the result simpler) if it is
     streamable in `BURST` mode, else `FREE_RANGING`. The reason then names the construct that leaves the subtree
     (`../`, `//`, `preceding-sibling::`, `key#2`), which is what the report shows the user.
   - Variables: a variable declared with `addStreamedVariable` is treated as a node of the subtree in `BURST` mode; a
     new `addExternalNodeVariable (XdmQName)` declares one bound to nodes outside the subtree (a schema-level
     `sch:let` computed from the whole document), so navigating from it is free-ranging while comparing its atomised
     value stays fine. Undeclared variables stay grounded values as today.
   - Patterns: `analyzePattern` is unchanged (a rule context is matched on the streamed node; a pattern predicate
     that needs the subtree stays free-ranging, as `cac:InvoiceLine[cbc:Quantity < 0]` today).
2. **XSLT function signatures without `phoxtrot-xslt`.** A host that analyses XPath from an XSLT-based language
   (Schematron with `queryBinding="xslt2"`/`"xslt3"`) needs `fn:key`, `fn:current`, `fn:document`,
   `fn:system-property`, `fn:unparsed-entity-uri`, `fn:unparsed-entity-public-id`, `fn:element-available`,
   `fn:function-available`, `fn:type-available`, `fn:regex-group`, `fn:current-group`, `fn:current-grouping-key`,
   `fn:copy-of`, `fn:snapshot`, `fn:accumulator-before`, `fn:accumulator-after` and `fn:available-system-properties`
   in the static context, which `FunctionLibrary.createDefault ()` does not have. Today the host registers stand-ins
   with hand-written signatures (as `XPathStreamabilityTest._createStaticContext` does). Proposal: a public factory in
   `phoxtrot-xpath`, e.g. `FunctionLibrary.createDefaultWithXsltSignatures ()` (or a method on the analyser that
   returns a suitable `StaticContext`), with the signatures of XSLT 3.0 section 5.4.2 and implementations that raise
   a dynamic error if called, for analysis only. The table of section 19.8.9 in `XPathStreamability` already knows
   these names.

Tests: the rows of the table above in `BURST` mode: the first five rows `BURST` (or `MOTIONLESS` for `@id = 'x'`), the
sixth and seventh `FREE_RANGING` with the reasons `parent::`/`//`/root/`preceding-sibling::` and `key#2`, the extension
function `FREE_RANGING`; `ancestor::cac:X/@id` motionless; `let $p := .. return $p/cbc:X` free-ranging; a variable
declared with `addExternalNodeVariable`: `$v = @id` burst, `$v/cbc:X` free-ranging. For item 2: compiling `key('k',
@id)`, `current()/@id` and `document('x.xml')` with the new library, and calling one raises the dynamic error.

### S45 - Burst mode: external node variables in streamed-motionless expressions, burst patterns, the document element

Status: done (2026-11-12), items 1 to 3. Item 1: in `BURST` mode an expression that references an external node
variable goes through the burst walk even if it is motionless when streamed (`$ext/cbc:X = 'a'` free-ranging with
reason `$ext`, `$ext = @id` motionless). Item 2: in `BURST` mode `analyzePattern` checks each alternative without the
predicates of its last step with the pattern rules, and those predicates as non-positional and burst
(`XPathBurstAnalysis.getPredicateBurstFailure`, effective boolean value, so they may return ancestors); predicates of
other steps stay under the streamed rules, and every predicate goes through the burst walk when the pattern references
an external node variable. Item 3 (decided 2026-11-12: the context node is assumed to be no document node, in
`STREAMED` and `BURST`): new opt-in `StreamContext.setDocumentElementAncestor`, set by the facade, never by the XSLT
layer, analyses the first step of `/x` (child axis, element test) as `ancestor-or-self::x`; the burst walk has a root
region whose element child is an ancestor. `/cac:Doc/@a = 'x'`, `/*/@version`, `name (/*)` motionless,
`/cac:Doc/cac:Title`, `//x`, `/comment()` and `string (/*)` free-ranging. For a rule context `/` the host evaluates
such a test after the start tag of the document element.

Found 2026-11-12 while building `ph-schematron-streamability` against phoxtrot `8297590` (S44).

1. **Navigating from an external node variable is motionless if the expression is motionless when streamed.** The
   Javadoc of `addExternalNodeVariable` says "navigating from its nodes is free-ranging", and
   `testBurstVariablesAndFunctions` checks `$ext/cbc:X = cbc:ID` (free-ranging). But burst mode first takes the
   streamed verdict, where the variable is grounded, so an expression that reads nothing of the subtree stays
   motionless:

   | Expression (`BURST`, `$ext` declared with `addExternalNodeVariable`) | Verdict | Expected |
   |---|---|---|
   | `$ext/cbc:X = cbc:ID` | FREE_RANGING | FREE_RANGING |
   | `$ext/cbc:X = 'a'` | MOTIONLESS | FREE_RANGING (`$ext`) |
   | `$ext/cbc:X` | MOTIONLESS | FREE_RANGING (`$ext`) |
   | `$ext = @id` | MOTIONLESS | MOTIONLESS or BURST (comparing is fine) |

   Proposal: in `BURST` mode, check the external node variables (navigation from them) before taking the motionless
   verdict of the streamed analysis, or run the burst walk whenever an external node variable is referenced.

2. **Patterns ignore the burst mode.** `analyzePattern` gives `cac:InvoiceLine[cbc:Quantity < 0]` free-ranging in
   every mode. A burst validator can match the name on the streamed node, buffer the subtree of every candidate and
   evaluate the predicate on it, so a pattern whose predicates need only the subtree of the matched node (and the
   ancestors as in streaming) is burst. Proposal: in `BURST` mode `analyzePattern` gives `BURST` for such a pattern
   (non-positional predicates analysed with the burst rules and the matched node as context), and stays
   `FREE_RANGING` for positional predicates, rooted paths through predicates that leave the subtree
   (`cac:Line[../cbc:X]`), `key ()` and the like. Patterns without such predicates stay motionless as today.

3. **The document element is an ancestor.** In `BURST` mode every path from the root is free-ranging (reason
   `root /`), also `/ex:Document/@classification` and `name (/*)`. The document element is an ancestor-or-self of
   every node but the document node, so its name and attributes are available as for `ancestor::*` (motionless), and
   from a context that is the document node it is a child (burst). Seen in ph-schematron's
   `check-classifications.sch` (xfront): three rules with `ex:Para[...]` contexts that only read
   `/ex:Document/@classification`. Proposal: in `BURST` (and `STREAMED`) mode, treat `/` followed by a child step to
   an element and then only attribute steps, `name ()`/`local-name ()`/`node-name ()` or nothing, like the same steps
   on the ancestor axis (`ancestor-or-self::ex:Document[not (parent::*)]/@classification`). A child step from the
   document element (`/ubl:Invoice/cbc:ID`) stays free-ranging.

Tests: the rows of the table for item 1; for item 2 `cac:InvoiceLine[cbc:Quantity < 0]` and
`cac:A[count (cac:B) > 1]` burst, `cac:Line[1]`, `cac:Line[../cbc:X]` and `cac:Line[key ('k', @id)]` free-ranging,
`cac:Line` and `cac:Line[@id]` motionless, all in `BURST` mode, the `STREAMED` results unchanged; for item 3
`/ex:Document/@classification = 'x'`, `/*/@version` and `name (/*)` motionless with a streamed or burst element
context, `/ex:Document/ex:Title` and `//ex:Para` free-ranging.

### S46 - Streamability: declare a variable with an already analysed binding

Status: done (2026-11-12). `XPathStreamabilityAnalyzer.analyzeBinding (String|CompiledXPath)` returns an immutable
`XPathStreamabilityBinding` (the compiled binding and `getResult ()`, the binding analysed on its own) and
`addBoundVariable (XdmQName, XPathStreamabilityBinding)` declares it. Deviation from the proposal: the binding object
does not hold a precomputed posture, sweep or burst region; `analyze` wraps the expression in a `let` clause with the
stored bindings (in declaration order, all of them, used or not, as the written form), so the binding is not parsed
again but is analysed again for each expression. That makes verdict, posture, sweep and reason equal to the written
`let` form by construction, in all three modes, which a precomputed value would have to reproduce in both analyses and
the reason search. Patterns are not wrapped (a bound variable is grounded there, like an undeclared one).

Found 2026-11-12 in `ph-schematron-streamability` (phoxtrot `17a53fb`).

A host that analyses many expressions sharing the same `let` bindings (the `sch:let`s of a Schematron rule are used by
all its assertions and messages) must put them in front of every expression as `let $a := (...), $b := (...) return`,
so that their values are analysed where they are used. The binding expressions are then parsed and analysed again for
every expression. `XPathStreamabilityAnalyzer` can declare a variable only as streamed (`addStreamedVariable`) or as an
external node variable (`addExternalNodeVariable`), not as a variable whose binding has a known streamability.

Where: `XPathStreamabilityAnalyzer` (`_createContext`, `analyze`, the burst walk), the `LetExpr` branch of
`stream/XPathStreamability` (binding as navigation operand) and of `stream/XPathBurstAnalysis` (`_bind`/`_unbind` with
the region of the binding); `stream/StreamContext` has one posture and sweep for all streaming parameters.

Proposal: `XPathStreamabilityBinding analyzeBinding (String sExpr, StaticContext aSC)` returns an immutable object with
the posture and sweep of the binding (streamed analysis) and its burst region or failure, and
`addBoundVariable (XdmQName aName, XPathStreamabilityBinding aBinding)` declares a variable with it. A binding may
reference variables bound before. `analyze` treats a reference to such a variable exactly as if the expression were
wrapped in the `let` clause, including the reason (`expression let`, or a new reason naming the variable).

Tests: for expressions E and bindings X, Y, `analyze ("let $a := (X), $b := (Y) return E")` and `analyze ("E")` after
`addBoundVariable` for `$a` and `$b` give the same verdict, posture, sweep and reason in all three context modes; with
bindings that are motionless, consuming, burst (descendants), free-ranging (`parent::x`, `//x`) and unused.

### S47 - Regular expressions with category escapes are slow on JDK 24 and later

Found 2026-11-13 in `ph-schematron-benchmarks` (`BenchmarkProcessorCompile`, phoxtrot `422534e`; the same with
`a996fee`).

The SchXslt 1 and SchXslt 2 conversions of a Schematron with abstract patterns take 18 ms on JDK 25 against 7.2 ms on
JDK 21, with the same jars (ISO Schematron: 7.3 ms on both). The stack profile on JDK 25 has about 30 % of the run time
in `java.util.regex.Pattern.lambda$union$0/$1`, which does not show on JDK 21. The trigger is SchXslt's replacement of
abstract pattern parameters, `replace ($src, concat ('(\W*)\$', $name, '(\W*)'), ...)`, applied to every expression once
per parameter: `\W` is translated with `UnicodeCategories.getClassExpression` for `P`, `Z` and `C`.

Cause: `UnicodeCategories` pins the categories to Unicode 15.0 and corrects the built-in `\p{..}` classes by the code
points whose category in the running JDK differs. JDK 21 has Unicode 15.0, so there is no difference and `\p{C}` stays
5 characters long. JDK 25 has Unicode 16.0: 5,813 code points differ (5,812 of them unassigned in 15.0 and assigned in
16.0, the first is U+0897), and the class expressions grow to `C` 759, `L` 356, `N` 147, `Nd` 148 and `P` 123
characters. `java.util.regex.Pattern` turns every range of a bracketed class into one more nested union predicate, so
each character tested by `\W*` walks a chain of hundreds of predicates.

Where: `regex/UnicodeCategories` (`_buildExpression`, `getClassExpression`), `regex/RegexTranslator` (`\w`, `\W`, `\d`,
`\D`, `\p{..}`, `\P{..}`), and the place where the translated `Pattern` is compiled and matched (`fn/FnRegex`).

Proposal: keep the Unicode 15.0 semantics, but match with the fast built-in classes whenever the input cannot tell the
difference. When the translation of a regular expression used a corrected category expression, also compile the
uncorrected translation (built-in `\p{..}` only). Before matching, scan the input once for a code point from the
difference set (a `BitSet` or a sorted array of the differing code points, built in `UnicodeCategories.Holder`); if
there is none, which is the case for any input below U+0897, use the uncorrected pattern, otherwise the corrected one.
Both patterns can be cached with the translated expression. A cheaper partial measure: put the built-in class in front
of the added runs (`[\p{P}...runs]` instead of `[runs...\p{P}]`), so that members of the built-in class do not walk the
runs; this does not help for characters outside the class.

Tests: `matches`, `replace`, `tokenize` and `analyze-string` with `\w`, `\W`, `\d`, `\p{L}`, `\P{C}` give the same
results with both patterns on ASCII input and on input with a code point that is unassigned in Unicode 15.0 and
assigned in the running JDK (e.g. U+0897 on JDK 24 and later); a benchmark of `replace ($s, '(\W*)\$name(\W*)', ...)`
on a 1 KB ASCII string is on JDK 25 within 20 % of JDK 21.

Status: implemented as proposed. `RegexTranslator` records whether a category class needed a correction and then
repeats its last pass with the built-in classes (`Result.builtInJavaPattern`); `XPathRegex` compiles both, and
`getPattern (String)` (used by `matcher`, so by `fn:matches`, `replace`, `tokenize`, `analyze-string` and
`xsl:analyze-string`, and by `XsdPattern`) picks the built-in one when `UnicodeCategories.containsDifference` finds no
changed code point (sorted array, binary search only for code points from the first difference on; about 120 ns per KB
of ASCII on JDK 25). The partial measure (built-in class in front) was not done. Measured with the replacement of the
proposal on 1 KB of ASCII: JDK 21 14.5 µs, JDK 25 12.4 µs (corrected pattern alone on JDK 25: 264 µs). A benchmark that
runs the corrected pattern in the same JVM slows every pattern down (the predicate call sites in `java.util.regex`
become megamorphic), so it must not be measured after it. Tests: `XPathRegexTest.testBuiltInCategoryPattern`,
`UnicodeCategoriesTest.testContainsDifference`, `FnRegexTest.testUnicode15Categories` (also run on JDK 25).

### S48 - Sibling positions are counted again for every node (`fn:path`, `count(preceding-sibling::*[...])`)

Found 2026-11-13 with a failure heavy document in ph-schematron (phoxtrot `509ca49`, JDK 25): `N` sibling `item`
elements, every second one failing an assert on `item`, so that the SVRL `location` of `N / 2` nodes is computed. Time
per validation in ms:

| Pipeline / processor | N = 2,500 | 5,000 | 10,000 |
|---|---|---|---|
| ISO / Saxon | 69 | 257 | 1,027 |
| ISO / phoxtrot | 189 | 739 | 2,915 |
| SchXslt 1 / Saxon | 61 | 224 | 881 |
| SchXslt 1 / phoxtrot | 17 | 26 | 51 |
| SchXslt 2 / Saxon | 58 | 212 | 826 |
| SchXslt 2 / phoxtrot | 16 | 40 | 112 |

Saxon is quadratic in all three (its `fn:path` counts the preceding siblings for every node), so this is not a
difference in results, only in speed. Two separate causes in phoxtrot:

1. ISO Schematron computes the location with `1 + count(preceding-sibling::*[name()=name(current())])` (and the
   `local-name()` / `namespace-uri()` variant), which is quadratic by construction, but phoxtrot is about 3 times slower
   than Saxon per sibling. The JFR profile has the time in the predicate evaluation through the generic function call
   path, for every sibling: `XPathEvaluator._tryExistenceCall` 12 %, `XPathOperators.invokeBuiltIn` 11 %,
   `_evalFunctionCallDirect` 9 %, `AtomicComparator._compareAtomics` 8 %, `FnAccessor._getNode` 7 %,
   `SequenceTypeMatcher.matches` 7 %, `XdmSequence.get` / `Objects.checkIndex` 14 %.
2. `fn:path` (`FnAccessor.getPath`) calls `_getSiblingPosition` for every element step, which walks the children of the
   parent from the first one up to the node, so a path of each of `N` siblings is quadratic as well
   (`_getStepLabel` 19 %, `_isSameStep` 14 % for SchXslt 2 at N = 10,000). It is cheap per sibling, which is why
   SchXslt 1 and 2 are still much faster than Saxon.

Where: `fn/FnAccessor` (`getPath`, `_getSiblingPosition`); `eval/XPathEvaluator` (predicate evaluation, `_tryExistenceCall`,
`_evalFunctionCallDirect`), `eval/XPathOperators.invokeBuiltIn`, `ops/AtomicComparator`.

Proposal:

1. `fn:path`: remember the positions per run, like `generate-id` does with `RUN_CACHE_GENERATE_ID`: on the first request
   for a child of a parent, walk the children of that parent once and store the position of every child (per kind and
   name, as `_isSameStep` defines it); later requests are a map lookup. This makes the location of all `N` siblings
   linear.
2. Predicates of the form `[name() = name(current())]`, `[local-name() = local-name(current())]` and
   `[namespace-uri() = namespace-uri(current())]`: evaluate the operand that does not depend on the focus of the
   predicate (`name(current())`) once per predicate application instead of once per candidate node, and give the
   context item forms of `name()`, `local-name()` and `namespace-uri()` a direct path that skips the argument matching and
   `SequenceTypeMatcher`. The goal is Saxon's speed per sibling; the expression itself stays quadratic.

Tests: `fn:path` gives the same results as before for elements with same named siblings in different namespaces,
attributes, text, comment, processing instruction and namespace nodes, and in a tree without document node;
`count(preceding-sibling::*[name()=name(current())])` gives the same results; the SchXslt 2 row of the table is linear
(N = 10,000 at most twice N = 5,000), the ISO row within 20 % of Saxon.

Status: implemented as proposed, measured on JDK 21 with an XSLT stylesheet that computes the expression for every
second of `N` sibling `item` elements (best of 8, ms; before = `509ca49`):

| Expression | N = 2,500 | 5,000 | 10,000 |
|---|---|---|---|
| `path()` before / now | 4 / 2 | 10 / 3 | 33 / 3 |
| `1+count(preceding-sibling::*[name()=name(current())])` before / now | 91 / 23 | 362 / 84 | 1,450 / 325 |
| the `local-name()` and `namespace-uri()` variant before / now | 171 / 25 | 689 / 96 | 2,724 / 391 |

1. `fn:path`: `FnAccessor.SiblingPositions` in the run cache (`fn:path`) maps every child of a counted parent weakly to
   its position per kind and name, counted in one walk on the first request; parents with fewer than 16 children are
   still walked, and an entry is recounted when the parent's child count changed.
2. Name predicates: `XPathEvaluator._getNameComparisons` recognises an `and` of `=`/`eq` comparisons of a built-in
   `name()`, `local-name()` or `namespace-uri()` of the context node with an expression that has the same value for
   every candidate (`ExprWalker.isFocusIndependent` with built-in functions, `current()`, or a name accessor of
   `current()`), under the codepoint collation; `_applyPredicate` and `_findPassing` then test each candidate with
   `_isNamePredicateTrue`: the comparisons left to right, the value of each evaluated once when the first candidate
   reaches it, the name of the candidate compared as a string. To recognise `current()`, its XSLT implementation moved
   to `FnContext.XSLT_CURRENT` (registered by `XsltFunctions`). Instead of a direct path for the context item forms of
   the name functions in general, only the predicate shape is covered. Whether ISO is now within 20 % of Saxon must be
   measured in ph-schematron (the expression alone is 4.5 and 7 times faster).

Tests: `NamePredicateTest` (17 predicates in 7 contexts against a form that takes the generic path, including errors,
non-string values and non-node candidates), `FnAccessorTest.testPathOfManySiblings` (all node kinds, same local names
in two namespaces, a tree without document node, against the uncached `getPath`),
`XsltFunctionsTest.testCurrentInNamePredicate`.

### S49 - `use-when` does not see functions registered through `XsltExtensionRegistry.registerFunctions`

Status: done (2026-11-21). `XsltExtensionRegistry` records how many function contributors it registered while it was
built (`XsltFunctions.registerRuntime` and the default extensions: accumulators, grouping, merge); the new
`contributeUserFunctions` calls only the later ones, and the `StylesheetLoader` constructor calls it for the library of
the static expressions. So `function-available` in `use-when`, static variables and shadow attributes answers as at run
time for a user function, and such a function may also be called there; `current()`, `key()`, `current-group()` and
the other run-time XSLT functions stay unavailable in static expressions (XSLT 3.0 section 9.7). A user contributor is
therefore called twice per compilation. Tests: `UserFunctionsInStaticExpressionsTest` (`use-when` with and without
arity, wrong arity, unknown function, a call in a static variable, the run-time XSLT functions unavailable).

Found 2026-11-13 in ph-schematron (phoxtrot `a653b31`, JDK 25). ph-schematron registers an extension function
`Q{urn:com:helger:schematron:pure-xslt-functions:v1.0}index-by-ns-name#1` with
`XsltExtensionRegistry.getInstance ().registerFunctions (...)`, so that a stylesheet can compute the SVRL `location` in
linear time (the portable `count(preceding-sibling::*[...])` stays quadratic, see S48). To stay portable, such a
stylesheet picks the function at compile time (this was tried for the ISO Schematron skeleton, which ph-schematron
did not change in the end for an unrelated reason):

```xml
<xsl:variable name="preceding" use-when="function-available('phsch:index-by-ns-name', 1)"
              select="phsch:index-by-ns-name(.) - 1"/>
<xsl:variable name="preceding" use-when="not(function-available('phsch:index-by-ns-name', 1))"
              select="count(preceding-sibling::*[local-name()=local-name(current()) and namespace-uri()=namespace-uri(current())])"/>
```

A call of the function at run time works, and so does `function-available` outside of `use-when`. Inside `use-when`,
`function-available('phsch:index-by-ns-name', 1)` is `false`, so the stylesheet always takes the `count()` variant.
Saxon (functions registered via `Configuration.registerExtensionFunction`) answers `true` in `use-when` as well.

Cause: `StylesheetLoader` evaluates `use-when`, static variables and shadow attributes against `m_aStaticFunctions`
(`FunctionLibrary.getDefault ().createChild ()` plus `XsltFunctions.registerStatic` and `registerClaims`), but only
`StylesheetCompiler` calls `XsltExtensionRegistry.contributeFunctions` (for the library of the compiled stylesheet).

Where: `compile/StylesheetLoader` (constructor, `_createStaticContext`), `compile/StylesheetCompiler` (the library of the
stylesheet).

Proposal: let `StylesheetLoader` call `XsltExtensionRegistry.contributeFunctions` on `m_aStaticFunctions` as well, so that
`function-available` in a static expression gives the same answer as at run time. Whether a call of a contributed
function inside `use-when` should also be allowed is up to you; ph-schematron only needs `function-available`.

Tests: an extension function contributed through `registerFunctions` is available in `use-when`
(`function-available('p:f', 1)` true, the element is kept) and in a static variable; an unknown function stays
unavailable. ph-schematron: `PhoxtrotLocationFunctionsTest.testAvailableViaUseWhen` expects `3 3` once this is fixed.

### S50 - Performance items of go-xslt 0.4.3

Found 2026-11-14 by checking the release go-xslt 0.4.3 (`v0.4.2..v0.4.3`, six performance rounds, no conformance change)
against phoxtrot `4c1acbd`. Most of its items are Go allocation details (interface boxing, values copied by value,
`encoding/xml`, `json.Decoder`) or were already done here (key index over the name index, xsl:number decisions per
evaluation, AVT with one part, serializer decisions in the `MarkupWriter` constructor, no second parse of modules).
Four have the same problem in phoxtrot:

1. `c533853`: under XSD 1.1 with assertions, `XsdValidationRun.m_aAssertTypes` got an entry for every simple-typed
   element and attribute of the instance and was never emptied (and was presized to the node count of the document),
   although only the assertions of an open element read it, for its subtree.
2. `99bf54d`: under XSD 1.1, `_validateChildren` counted the children per name for every element with declared
   children, although only the dynamic EDC check reads the counts, and it needs a lax or strict wildcard.
3. `ddbdb15`: `fn:tokenize` (and `fn:replace`, `fn:matches`) built the cache key of `XPathRegex.compile`, looked it up
   and ran a `Matcher` for a pattern of plain characters.
4. `3928a52`: `format-date`/`-dateTime`/`-time` parsed the digit pattern of every component (`FormatInteger.
   parseDigitPattern`: code point arrays, two `IntIntMap`s, a list) and rendered it again, also for `[D01]`, `[Y0001]`.

Status: implemented, measured on JDK 21 with `compare.sh 4c1acbd <new>` (`-f 2`, the XSD rows `-f 3 -wi 5 -i 8`, with
`-prof gc`; ms per operation, MB allocated per operation):

| Workload | before | now | allocated before / now |
|---|---|---|---|
| xpath `tokenize` (new), 10,000 lines | 5.43 | 3.04 | 21.2 / 14.9 |
| xpath `format-date` (new), 10,000 lines | 11.97 | 7.21 | 99.9 / 36.7 |
| xsd 1.1, 10,000 lines | 71.9 | 51.2 | 200.0 / 192.7 (JMH `gc.time` 4.3 s / 1.2 s) |
| xsd 1.1, 1,000 lines | 4.89 | 4.74 | 19.5 / 18.4 |
| xsd 1.0, 1,000 / 10,000 lines | 2.84 / 30.3 | 2.91 / 29.6 | unchanged within the spread |
| xpath `regex`, `strings`, `exists` | | | unchanged within the spread |

1. `XsdInstanceValidator._validateComplex` wraps the former body (`_validateComplexContent`): for a schema with
   assertions it calls `XsdValidationRun.enterAssertedElement` for an element whose child model has assertions and
   `leaveComplexElement` in a `finally`, which empties the record (`clear`, which keeps the table) when no asserted
   element is open. `expectAssertNodes` is gone.
2. `bCheckEDC` (XSD 1.1 and a lax or strict wildcard in the child model) guards the counting and both EDC branches.
3. `FnRegex._isPlainPattern`: a non-empty pattern without flags and without `\ ^ $ . | ? * + ( ) [ ] { }`, or any
   non-empty pattern with exactly the flag `q`, and no surrogate (a regular expression never matches half a pair).
   `tokenize` splits with `indexOf`, `matches` is `contains`, `replace` is `String.replace` when the replacement has no
   `$` and no `\` (or the flag is `q`); everything else goes through `XPathRegex` as before.
4. `FormatDateTime`: a picture of ASCII digits only has a mandatory digit per character, the ASCII family and no
   separator, so it skips `parseDigitPattern` and `render`; 168 date and time picture/value pairs give the same output
   as before.

Tests: `FnRegexTest.testPlainPatterns` (plain patterns against the same pattern as a non-capturing group, `q`, `$` and
`\` replacements, empty pattern, other flags, surrogates), `FnFormatTest.testFormatDatePlainDigitPictures`,
`XsdFeatures11Test` case `assert-typed-descendants-across-records` (fails if the record is emptied while an asserted
element is open); QT3 unchanged (22,419 of 22,478), `XsdNativeIT` passes. New benchmark cases `tokenize` and
`format-date` (XPath group).

Measured but not ported (JFR, `settings=profile`, share of the CPU samples / of the allocated bytes of the workload):

| Item | Workload | CPU | allocated | Verdict |
|---|---|---|---|---|
| `6e4a2d6`: a new `DynamicContext` (`RunState`, `OffsetDateTime.now ()`) per assertion, assertion facet and type alternative (`XsdAssertions._createContext`) | xsd 1.1 | not visible | 5.7 % (3.4 % of it `OffsetDateTime.now`) | small; a context per element would need the run state to be reusable |
| `c4ba9d2`: identity key tuple as a list plus `String.join`, every field through `castOrNull` (`XsdIdentityValidator._tupleFor`) | xsd 1.0 / 1.1 | 1.4 % / 1.8 % | 11.0 % / 7.5 % | worth it for the allocation |
| `4a88a84`: xsi attributes in separate scans (`XdmElementNode.getAttribute`) | xsd 1.1 | 0.3 % | 0 | no |
| `f0d0e79`: `string-join` without a presized `StringBuilder` | xpath `tokenize` | 2.1 % | 1.8 % | no |
| `6772c77`: `XdmAtomic.integer` without a cache of small values | xpath `strings` / `tokenize` | 2.2 % / 0.8 % | 7.6 % / 6.2 % | worth it for the allocation |
| `6772c77`: `XPathOperators.atomizeOptional` with a builder for one node | xpath `arithmetic` | 1.5 % | 3.8 % | small |
| `2ef7d5a`: `XslText.isXmlSpacePreserve` walks the ancestors per whitespace text node | compiling three Schematron stylesheets (ZATCA 3.4.6 rules and CEN-EN16931-UBL, FinvoiceEnglanti 3.0, about 750 KB) | 0.8 % | 1.5 % | no |
| `93491d8`: `XslElement.getAllAttributes`/`getChildren` copy their lists | same | 1.7 % / 0.4 % | 0.9 % / 0.8 % | no |
| xml:space pass, prefixed name concatenation in `XdmStreamReader` | streaming `streamed` | `getAttribute` not visible | 1.7 % | no |

Found while measuring (no go-xslt item):

- `CompileContext.getVariablesInScope` copies every global variable name into a new `CommonsLinkedHashSet` for every
  static context, and `StaticContexts.create` declares each of them again (`StaticContext.declareVariable`): one copy
  of all globals per XPath expression. Compiling the three Schematron stylesheets above (23.5 ms per round): 44 % of
  the CPU samples and 55 % of the allocated bytes. The largest item by far; a shared set of the global names in the
  static context would remove it.
- `XsdInstanceValidator.checkLateHints` (XSD 1.0 only) walks the whole instance once more and adds the namespace of
  every element and attribute to a `HashSet`: 10.2 % of the CPU samples of xsd 1.0 (8.6 % in `HashSet.add`), plus two
  lists per element. Adding only a namespace that differs from the previous one, and creating the lists only for an
  element with a hint, would remove most of it.
- `MarkupWriter._escapeText`/`_appendChar` handle every code point through a switch: 10 to 15 % of the CPU samples
  (self 7 to 9 %) of xslt `identity`, `serialize-xml` and `serialize-html`. Appending runs without a character to
  escape in bulk would save part of the self time.
- `SimpleContent.join` (AVTs, `xsl:value-of`) builds a sequence and atomizes it for every item, also for a single
  atomic value: 4 % of the CPU samples and 11 % of the allocated bytes of xslt `serialize-xml`.

### S51 - Follow-ups of S50: static context globals, late hints, escaping, integers, identity keys

The two "worth it for the allocation" items of S50 and the four findings made while measuring it, all implemented.

1. `CompileContext.createStaticContext` declares the locals of the scope chain one by one and the globals with the new
   `StaticContext.declareSharedVariables (set, excluded)`: a reference to `StylesheetCompiler.
   getGlobalVariableNameSnapshot ()`, an unmodifiable copy of the global names that `_prepareGlobal` drops when it adds
   a name, so each static context sees the globals known when it was created, as before; the excluded name is the
   hidden own global of a global variable's definition. A multi-package compilation keeps the copy per expression (each
   package sees another subset).
2. `XsdInstanceValidator.checkLateHints` adds a namespace to its set only when it differs from the previous one and
   creates the two lists only for an element with a hint.
3. `MarkupWriter._escapeText`/`_escapeAttr` append the runs of ASCII characters that are written as they are with
   every method and encoding (`TEXT_AS_IS`, `ATTR_AS_IS`: printable except `& < >`, for attributes also `"`, for text
   also tab and LF) in one `append`; every other character takes the old switch.
4. `SimpleContent.join` returns the string value of a single atomic item directly and appends atomic items without
   atomizing a one-item sequence.
5. `XdmAtomic` shares the `xs:integer` values -128 to 127 (`integer (long)`, and `of` for `INTEGER` with a
   `BigInteger` of at most 7 bits, which covers `integer (BigInteger)` and casts to `xs:integer`).
6. `XsdIdentityValidator`: the type prefixes of the keys are built once per type (`PRIM_PREFIXES`), a value of
   primitive type `xs:string` is not cast (the cast returns it unchanged), and a tuple of one field is its key, without
   a list and `String.join`.

Measured on JDK 21 against `8a97b7c` (`compare.sh`, `-f 2 -prof gc`, the rows marked * again with `-f 3 -wi 5 -i 8`;
ms per operation, MB allocated per operation, 10,000 lines):

| Workload | before | now | allocated before / now |
|---|---|---|---|
| xsd 1.0 * | 31.0 | 30.0 | 105.6 / 97.6 |
| xsd 1.1 | 56.3 | 54.5 | 192.8 / 190.9 |
| xslt `identity` * | 29.7 | 28.4 | 155.3 / 157.7 |
| xslt `serialize-xml` | 11.0 | 10.9 | 44.0 / 37.6 |
| xslt `serialize-html` | 12.8 | 12.5 | 47.7 / 44.1 |
| xslt `keys` | 6.55 | 5.90 | 24.1 / 22.6 |
| xpath `strings` | 4.33 | 4.20 | 18.5 / 17.6 |
| xpath `tokenize` * | 3.46 | 2.84 | 15.1 / 14.9 |
| xpath `arithmetic`, `predicate`; compile `xslt` | | | unchanged within the spread |

Compiling the three Schematron stylesheets of S50 (ZATCA 3.4.6 rules and CEN-EN16931-UBL, FinvoiceEnglanti 3.0) in a
loop for 20 s, mean per round including the warm-up: 24.6 to 25.0 ms before, 14.1 to 17.8 ms now. The `identity`
workload allocates 1.5 % more in every run although no changed code allocates on its path; not explained.

Tests: `StaticContextTest.testSharedVariables`, `XsltInstructionsTest.testVariablesAndParams` (a global used before its
declaration, a global in its own declaration is XPST0008, a local of the same name inside it), `XdmSerializerTest.
testEscapingRuns`, `XdmAtomicTest`, `XsdIdentityValidationTest` (three-field tuples, whitespace in `xs:string` keys);
`XdmSequenceTest.testLiteralExpr` uses 1000 instead of 1, as it needs two equal instances. Full conformance gate
unchanged (QT3 22,419 of 22,478, XSLT30 8,640 of 8,647, XSD 1.0 39,396 of 39,401, XSD 1.1 41,596 of 41,600).

## Suggestions from the XMLPerm wiki (2026-11-21)

### S52 - Undeclared `xml:*` attributes are accepted (XSD 1.0, and simple types in 1.1)

Status: done (2026-11-21), as proposed. `XsdAttributeValidator.isExemptAttribute` names the four `xsi` attributes; it
is the only exemption in `validateAttributes` and in the simple-type checks of `XsdInstanceValidator`
(`_validateAgainstType`, and `_assessNilledElement`, which had the same exemption). Any other `xml:*` or `xsi:*`
attribute needs an attribute use or a wildcard (cvc-complex-type.3.2.2) and is cvc-type.3.1.1 on a simple-typed
element, under 1.0 and 1.1. Tests: `XsdInstanceValidationTest.testXmlAndXsiAttributes`. `XsdNativeIT` unchanged
(XSD 1.0 39,396 of 39,401, XSD 1.1 41,596 of 41,600, same fail lists).

Found 2026-11-21 while writing the XMLPerm wiki (phoxtrot `424e897`): the example of the XMLPerm mutator
`xml-attributes` adds `xml:lang`, `xml:space`, `xml:base` and `xml:id` to an element whose type declares none of them,
and phoxtrot judges every created document valid.

Two places exempt the whole `xml` namespace (both ported from go-xslt in `58d989e`):

- `XsdAttributeValidator.validateAttributes`: an `xml:*` attribute without an attribute use is skipped under 1.0
  ("1.0 keeps the lenient skip"); under 1.1 it needs an admitting attribute wildcard.
- `XsdInstanceValidator._validateAgainstType`: on a simple-typed element every `xsi:*` and `xml:*` attribute is
  skipped, under 1.0 and 1.1.

The specification exempts only four `xsi` attributes, and no `xml` attribute: cvc-complex-type.3.2 (1.0) and
cvc-complex-type.3.2.2 (1.1) for complex types, cvc-type.3.1.1 for simple types (the attributes must be empty except
`xsi:type`, `xsi:nil`, `xsi:schemaLocation` and `xsi:noNamespaceSchemaLocation`). An undeclared `xml:lang` is therefore
invalid unless an attribute use or a wildcard admits it - the usual way is `<xs:attribute ref="xml:lang"/>` with the
imported `xml.xsd`. The same applies to an `xsi` attribute other than the four (e.g. `xsi:foo`), which both places
accept as well.

Proposal: exempt only the four `xsi` attributes in both places, under 1.0 and 1.1, and treat any other `xml:*` or
`xsi:*` attribute like an attribute of another namespace (attribute use, else wildcard, else cvc-complex-type.3.2.2 /
cvc-type.3.1.1). If the leniency is kept on purpose (go-xslt compatibility, a conformance test that depends on it),
document it in the README as a known deviation, so that users of the validator know an `xml:*` attribute is never
reported.

Tests: an undeclared `xml:lang` on an element of a complex type without wildcard is cvc-complex-type.3.2.2 under 1.0
and 1.1; with `ref="xml:lang"` or an `##other` wildcard it is valid; on a simple-typed element it is cvc-type.3.1.1;
`xsi:type`/`xsi:nil` stay accepted everywhere, `xsi:foo` is rejected. Full conformance gate (XSD 1.0 and 1.1) unchanged
or better. XMLPerm: once fixed, the wiki example of `xml-attributes` can use a schema again and the mutator could derive
"invalid" for an attribute the schema type does not admit.

## Suggestions from the ph-schematron validation profile on 0.5.0-SNAPSHOT (2026-11-26)

Measured 2026-11-26 with phoxtrot `f29bb2f` (0.5.0-SNAPSHOT), Saxon-HE 13.1, JDK 25, ph-schematron 11.1.0-SNAPSHOT,
prebuilt XSLTs of phive-rules (`SchematronResourceXSLT`, SVRL read with JAXB). Average of a timed loop after warm-up,
the second of two windows; the machine was not otherwise quiet, so take differences below 10 % as noise. The larger
inputs repeat the first line item of the sample invoice (`cac:InvoiceLine` or `ram:IncludedSupplyChainTradeLineItem`).

| Use case | Input | Saxon [ms] | phoxtrot [ms] |
| -------- | ----- | ---------: | ------------: |
| Peppol BIS Billing (CEN-EN16931-UBL + PEPPOL-EN16931-UBL 2026.5), DOM | `base-example.xml` | 5.5 | 1.0 |
| Peppol BIS Billing, DOM | 500 lines | 991 (wrapped DOM) | 53 |
| Peppol BIS Billing, stream | 500 lines | 114 | 64 |
| Peppol BIS Billing, stream | 5,000 lines | 1,136 | 700 |
| EN 16931 CII 1.3.15, DOM | `CII_example9.xml` | 1.07 | 0.36 |
| EN 16931 CII 1.3.15, stream | 500 lines | 62 | 69 |
| EN 16931 CII 1.3.15, stream | 5,000 lines | 1,157 | **3,166** |
| EN 16931 UBL + XRechnung 3.0.2, DOM | `01.01a-INVOICE_ubl.xml` | 3.8 | 0.75 |
| Compile of the Peppol pair (first use) | - | 600 | 300 |
| ISO Schematron SCH to XSLT + validation (EN16931-UBL `.sch`, best of 15) | `ubl-tc434-example1.xml` | 149 | 129 |
| SchXslt2 SCH to XSLT + validation (same) | same | 176 | 78 |

phoxtrot is faster everywhere except for large CII invoices, where it grows quadratically (S53). The Saxon figure for
the wrapped DOM is not a phoxtrot matter: ph-schematron converts a DOM into a TinyTree only for its own documents and
for a `SaxonDOMSource`.

### S53 - Existence of a path stops at the first node of the last step

Status: done (2026-11-26, `7864d1b`, `ae1ad30`), as proposed, with two changes: the steps after the first one must take
the child, attribute or self axis (they give distinct nodes for distinct context nodes; a descendant or ancestor step
after the first could visit a node many times without the deduplication of the full evaluation), and the walk is
iterative. Beyond the proposal, boolean predicates that read no position (`ExprWalker.isFocusFreeBoolean`) are tested
on the nodes the walk visits instead of on the whole step result (`/a/b[@c = 'x']/d`). New benchmark case
`rules-absolute` (two per-line assertions with an absolute path, 10,000 lines). `compare.sh f29bb2f 132cf84`, JDK 21,
`-f 2`, both orders:

| Case (10,000 lines) | Before | After |
| ------------------- | -----: | ----: |
| `rules-absolute` time | 1,353 / 1,446 ms | 2.4 / 2.5 ms |
| `rules-absolute` allocation | 6.86 GB | 11.6 MB |
| `exists` time | 1.09 / 1.11 ms | 0.60 / 0.62 ms |
| `exists` allocation | 5.79 MB | 2.81 MB |

`child`, `descendant`, `predicate` and `rules` unchanged within their error (the 1 to 5 % more allocation of
`predicate` is inside the error of the new runs). Without the lazy predicates (`7864d1b` alone), `rules-absolute`
took 793 ms. The ph-schematron profile was not rerun.

EN 16931 CII 1.3.15 with 5,000 line items takes 3,166 ms on phoxtrot against 1,157 ms on Saxon, and 69 ms for 500
line items (46 times as long for 10 times the input). JFR: 90 % of the samples are in assert tests, 84 % under
`PathNode._existsInPath` → `_evalPrefix` → `_applyStep` (the loop over several context nodes) →
`AxisNavigator.collectNamedChildren`. Timing every assert of the stylesheet on its rule context alone (phoxtrot XPath
API, 779 tests, 2,763 ms in all) names one test with 2,663 ms:

```
rule   //ram:*[ends-with(name(), 'Quantity')]
assert not(@unitCode) or (/rsm:CrossIndustryInvoice/rsm:SupplyChainTradeTransaction/ram:IncludedSupplyChainTradeLineItem/ram:SpecifiedLineTradeDelivery/ram:BilledQuantity/@unitCode)
```

The right operand of `or` is a path in a boolean context. `_existsInPath` evaluates every step before the last one
completely ("All steps before the last one are evaluated completely") and then checks the last step: for each of the
about 5,000 `Quantity` elements all 5,000 line items, their `SpecifiedLineTradeDelivery` and `BilledQuantity`
children are collected and sorted, although the first line item already has the attribute. Saxon evaluates the path
lazily and stops at the first item. The pattern "one absolute path in a per-line assert" is common in the EN 16931,
XRechnung and Peppol rules, so any large CII or UBL invoice with a matching shape is affected.

Proposal: answer the existence (and the effective boolean value) of a path of axis steps depth-first: from the start
node, take the result of step 1 per context node (with its predicates, as `_evalAxisStep` does: positions are counted
per context node, so the result per node is the same as in the full evaluation), and for each of its nodes in order
continue with step 2, down to the last step, which is tested with `_hasPassingItem` as now; return `true` at the first
node that passes. The sort and deduplication of the intermediate steps are not needed for an existence question.
XPath 3.1 section 2.3.4 allows the early exit (an error a later context node would raise need not be raised).

Prototype (in a scratch clone, not committed): a flag `m_bDepthFirst` on `PathNode`, set when the path has no start
expression, a last axis step, at least one step before it, and no postfix step and no unfused
`descendant-or-self::node()` in the prefix (that one stays with the attribute index shortcut and the full
evaluation); `_existsInPath` then calls

```java
private boolean _existsDepthFirstRecursive (@NonNull final IXdmNode aNode, final int nStep, @NonNull final DynamicContext aCtx)
{
  if (nStep >= m_nPrefix)
  {
    aCtx.checkInterrupt ();
    return _hasPassingItem (_collectAxisCandidates (m_aLast, aNode, aCtx), m_aLast.m_aPredicates, aCtx);
  }
  CompiledStep aStep = m_aSteps[nStep];
  int nNext = nStep + 1;
  if (aStep.m_aFused != null)
  {
    aStep = aStep.m_aFused;
    nNext++;
  }
  for (final IXdmItem aChild : _evalAxisStep (aStep, aNode, aCtx))
    if (_existsDepthFirstRecursive ((IXdmNode) aChild, nNext, aCtx))
      return true;
  return false;
}
```

from the context node, or from its root for an absolute path (XPDY0050 if that is not a document node), after the
name index check. The recursion depth is the number of steps of the expression, not the input. Measured with the
prototype (same setup, same SVRL: same number of failed asserts):

| Input | Before [ms] | Prototype [ms] | Saxon [ms] |
| ----- | ----------: | -------------: | ---------: |
| EN 16931 CII, 500 lines, stream | 64 | 40 | 62 |
| EN 16931 CII, 5,000 lines, stream | 4,049 | 459 | 1,157 |
| Peppol BIS Billing, 500 lines, DOM | 60 | 53 | 991 |

Tests: existence and EBV of `/a/b/c/@x`, `a/b[2]/c`, `a/b[last()]/c` and `//a/b/c` with the first match early, late
and absent, compared with the full evaluation; a path whose later context node would raise an error (not required to
raise it); interruption inside a long walk.

A possible further step, not measured: an absolute path without variables and without focus-dependent functions has
the same value for every context item of one transformation, so `count (...)` or `sum (...)` over such a path in a
per-line assert (still quadratic after this change) could be computed once per document and transformation, like
the loop-invariant calls of S30.

### S54 - The rule search tests the last step of a pattern twice

Status: done (2026-11-26, `9854fbd`) with the first variant: `XsltPattern.isCanMatchTestedByMatches` (true for a
union of paths) lets `CompiledPattern.matches` skip the pre-test. XSLT workloads at 10,000 lines against `f29bb2f`
(`-f 2`, both orders): `dispatch` 0.91 in time, allocation unchanged; `identity`, `keys`, `grouping` and
`recursion` unchanged within the noise of the machine. The ph-schematron profile was not rerun.

Peppol BIS Billing with 500 lines (JFR, 3,521 samples): 42.5 % of the samples are under `Engine._findRule`, flat (no
method above 2.4 % self time). `CompiledXsltPattern._canLastStepSelect` is in 11.6 % of the samples: 5.1 % from the
pre-test `CompiledPattern.matches` → `CompiledXsltPattern.canMatch` (line 53), which runs it for every path of a
union, and 6.4 % from `CompiledXsltPattern._matchesUnionPaths` (line 475), which runs it again for every path before
its direct matcher or search once the pre-test has passed. For a rule taken from the name index
of the mode the name part of that test is known to pass already.

Proposal: test the last steps once per rule: either let `CompiledPattern.matches` call a variant of `matches` that
skips the pre-test of the union paths it has just checked (keeping the per-path check only for the paths `canMatch`
did not decide), or drop the separate `canMatch` call for union patterns and create the pattern context lazily inside
`_matchesUnionPaths`, which it already does. Expected gain: a few per cent of a validation with the ISO Schematron
skeleton, where every element is matched against the rules of every pattern mode.

### S55 - Items of go-xslt 0.4.4

Status: `generate-id` comparison done (2026-11-27), together with a quadratic `key()` that the new benchmark case
`muenchian` (XSLT 1.0 Muenchian grouping, `line[generate-id() = generate-id(key('byCat', @cat)[1])]`) showed: every
call copied the nodes of its value into a new sequence and sorted it, so `key('k', @a)[1]` per line grew with the square
of the group size. The key index now keeps one sorted sequence per value, returned as it is for a lookup of one value.
Measured at 10,000 lines, both orders, JMH `-prof gc`:

| Change | Case | Time | Allocation per run |
| ------ | ---- | ---- | ------------------ |
| `key()` one sequence per value | `muenchian` | 162 ms to 1.65 ms | 776 MB to 7.3 MB |
| | `keys` | 0.70 / 0.69 | 0.70 / 0.68 |
| | `dispatch` | unchanged (within the error) | unchanged |
| `generate-id` comparison, on top of the `key()` change | `muenchian` | 0.72 / 0.74 | 0.70 / 0.67 |
| `generate-id` comparison, before the `key()` change | `keys`, `dispatch`, `grouping`, XPath `predicate`, `arithmetic`, `rules` | unchanged (within the error) | unchanged |

`sum`/`avg` done (2026-11-28) without a new payload: `FnNumeric._sumOfOneKind` adds all xs:double in a `double`,
all integers in a `long` (a `BigInteger` after an overflow) and integers with decimals as one `BigDecimal`, each
with the result of the pairwise `+` (differential property `FnSequencePropertyTest.testSumMatchesPairwiseAddition`
against `fold-left`); floats, mixes with doubles and durations still add pairwise. Measured on JDK 21 (10,000
values, best of 2,000 evaluations, µs, including the path and casts before the sum): `sum(1 to 10000)` 223 to 128,
`sum(doc/line/xs:integer(qty))` 576 to 537, `sum(doc/line/amount)` (untyped to double) 564 to 540,
`sum`/`avg` of `xs:decimal(amount)` unchanged within the spread (the `BigDecimal` additions dominate either way).
The other rows were tried on 2026-11-28 and kept only where they gain (measured on JDK 21, one JVM, best of many
runs unless JMH is named; each kept change has a differential property test that a deliberately broken variant fails):

| Row | Result |
| --- | ------ |
| Compact decimals: division | Kept. `AtomicArithmetic.divideDecimal` decides whether the quotient terminates in `long` arithmetic (`isTerminatingLong`) for unscaled values below 2^62, the `BigInteger` form (`isTerminatingWide`) otherwise; property `AtomicArithmeticPropertyTest`. 20,000 divisions (µs, with the loop and the sum around them, 742 for the loop alone): `xs:decimal($i) div 8` 1,768 to 1,226, `($i * 1.25) div 100` 1,980 to 1,282, `xs:decimal($i) div 3` (rounded) 2,670 to 1,638, `$i div 4` 1,681 to 946. `idiv` and `mod` already compute in `long` for integers. |
| Compact decimals: a long payload in `XdmAtomic` | Not done. Upper bound measured instead: `sum(for $i in 1 to 100000 return $i * 3 + 7)` takes 6.56 ms, the same with `xs:double` operands (a `Double` payload, plus an extra cast per item) 6.31 ms, so the `BigInteger` payload costs at most a few percent; it would need a public API change (`getValue ()` is read at 368 places, also by generated code) or a second field in every atomic value. |
| XSD 1.0 late-hint walk | Kept. `XdmTreeBuilder` records the namespaces of the attributes of the elements below the document element with its numbering (`XdmDocumentNode.getHasDescendantAttributeNamespace`, `ETriState`); `checkLateHints` returns at once without an xsi attribute there, since a hint on the validation root is never late. 10,000 lines: the walk took 0.51 ms of an 8.0 ms `validateText` (parse included), now 7.1 to 7.5 ms. |
| XSD attribute use presence by position | Kept. `AttrUseIndex.isPresentAt` reads the bit of the use's position (markPresent sets it for every use of the name) instead of scanning the uses by name, for required and for defaulted uses. 20,000 elements with four required and two optional attributes: 10.46 to 9.72 ms. Both XSD rows together, JMH `XsdBenchmark` 1.0 at 10,000 lines: 28.8 to 27.8 ms. |
| `xsl:iterate` | Kept. The parameters are bound once before the first item, so the frame of their slots is created once and every item writes the slots in place (as a loop does once its body has a frame); `xsl:next-iteration` carries its names as an array fixed at compile time and its values as an array. JMH `iterate` at 10,000 lines: 3.23 to 2.98 ms, 13.8 to 11.7 MB allocated. Parameters are still matched by name. |
| `xsl:number` | Kept, differently from Go: a count pattern that needs testing and references no variable has its match results kept for the run (`NumberInstruction.CountMemo`, weak by parent and document): per parent with more than 32 children the number of matching children before each child (single, multiple), per name list of the index the number of matching elements before each position (any). 5,000 siblings: `count='item[@a]'` 313 ms to 1.5 ms, `level='any' count='item[@a = 1]'` 767 ms to 1.9 ms. Still quadratic: patterns with variables, and `level="any"` by walk (patterns without element names). Property `NumberInstructionPropertyTest.testKeptMatchesCountLikeEveryTest` against the same pattern with a `$t` predicate. |
| group-by: allocation per item | Tried and reverted: a path without the list of joined groups for a single key value gave no gain (20,000 items, 50 groups: 942 µs before, 970 µs with it). |
| group-by: `composite="yes"` | Kept. Composite keys use the bucket index too, with the list of the bucket keys of their values (a key with a value without bucket key goes to the scanned list, as single values do). 20,000 items, 200 groups: 8.30 to 1.89 ms. Property `ForEachGroupInstructionPropertyTest.testCompositeGroupsMatchJava` (equal across types: 1 and 01, xs:integer 16777217 and xs:float 16777216). |
| Map call without argument list | Kept. `DynamicCallNode` calls a map or array with the single argument without building a list. 100,000 map lookups: 6.04 to 5.36 ms; arrays unchanged (4.68 / 4.63). |

The table below is the proposal as found on 2026-11-26 by reading `v0.4.3..upstream/main` of go-xslt (80 commits, release v0.4.4,
performance rounds 13 to 15, no conformance change, output byte-identical according to its release notes); nothing
measured yet. Most commits are Go-specific (scratch and lent arrays, pools, escape analysis, the Go tokenizer and
readers, which phoxtrot does not have: it reads through the JDK SAX parser and StAX). Not to be ported: Go's
`dispatchFunc` sends every call with the prefix `xs` to the constructors whatever the prefix is bound to;
phoxtrot resolves functions by namespace URI.

| go-xslt | Idea | phoxtrot | Value |
| ------- | ---- | -------- | ----- |
| `010ff32` | `generate-id(A) = generate-id(B)` (`!=`, `eq`, `ne`, codepoint collation) compares the nodes (two empty arguments are equal) | not there: every call does a run cache lookup, a `WeakHashMap.computeIfAbsent` (one entry per node) and builds an atomic (`FnAccessor._generateId`); a `ComparisonNode` shape for two built-in `generate-id` calls | medium to high for Muenchian grouping (XSLT 1.0, Schematron) |
| `35d9a3e`, `644742a`, `ab6d5b3`, `dbe4462` | integers and decimals kept compact as a long; `div`, `idiv`, `mod`, `sum`, `avg` stay compact | partly: `_longArithmetic` computes in long but allocates a `BigInteger` result; `divideDecimal` always works on `BigInteger`s; `sum` adds pairwise with an atomic per step (`AtomicArithmetic`, `FnNumeric`) | medium (allocation in invoice rules); a long payload in `XdmAtomic` is a larger change |
| `82ec44e` | the XSD 1.0 late-hint walk only runs if a schema location hint sits below the root | not there: `XsdInstanceValidator.checkLateHints` walks every instance; the attribute name index can answer it | low to medium (XSD 1.0) |
| `962eb11`, `4faf6f9` | attribute use presence by position | not there: `AttrUseIndex.isPresent` scans the uses by name, twice per use (`XsdAttributeValidator`) | low to medium |
| `8529681`, `fdf8153` | an `xsl:iterate` iteration keeps its frame, `xsl:next-iteration` is one allocation | partly: a new frame and context per iteration when the body has no binding before the loop; two lists per `next-iteration`, parameters matched by name (`IterateInstruction`) | low to medium |
| `ed5c571` | `xsl:number` counts on from the last sibling it numbered | mostly there (name index and binary search); still quadratic for count patterns with predicates and for `level="any"` by walk (`NumberInstruction`) | low to medium (rare shape) |
| `028403d` | group-by over one plain node finds its group by the string | there (hash buckets); left: allocation per item; `composite="yes"` scans all groups linearly, as in Go (`ForEachGroupInstruction`) | low |
| `fdf8153` | a map call takes its key without an argument list | `DynamicCallNode` builds a list per call before the map branch | low |

Already there: a literal predicate indexes the sequence (`_applyPredicate`); scopes and frames per loop (C3/C4 slots);
node lists filled in place (`XdmSequence.ListBuilder`, index lists). Suggested order: `generate-id`, compact
decimal division and `sum`/`avg`, the two XSD 1.0 items, `xsl:iterate`; the rest only if a profile shows it.

## Suggestions from the ph-schematron `pure-xslt` plan (2026-11-27)

ph-schematron's `pure-xslt` engine generates an XSLT 3.0 stylesheet from a Schematron in Java (a DOM `Document`)
and validates with it on Saxon s9api only. The ph-schematron plan (`docs/PLAN-phoxtrot-engine.md`, section
"`pure-xslt` on phoxtrot (D12 reopened)") proposes running it on phoxtrot through the JAXP adapter, like the ISO
Schematron and SchXslt pipelines. Checked against phoxtrot 0.5.0-SNAPSHOT (`2440481`): compiling the generated stylesheet from a
`DOMSource`, validating an `XdmSource` (or a DOM via `XdmDomView`), `SAXResult`, `URIResolver`, `ErrorListener` and
`IXsltTraceListener` cover everything the engine needs functionally. The two items below are what the s9api path has
and the JAXP adapter has not. Neither blocks a first version.

### S56 - Streaming `SAXResult` and a function library per factory

Status: done (2026-11-27). 1: a `SAXResult` (and the new native
`XsltExecutable.transform (request, ContentHandler, LexicalHandler)`) gets its events while the result is built, through
the drain of `StreamResult` with a new sink (`IResultDrainSink`: the incremental serializer or `SaxResultSink` over the
new `XdmSaxWriter` of `phoxtrot-xdm`, which also writes `XdmToSax.emit`). Conditions: not schema-aware, no
`xsl:result-document`, a tree is built (method and serialization parameters do not matter); otherwise the finished tree
goes to the handler as before. A handler's `SAXException` stops the run at once (carried as
`SaxResultSink.HandlerException`, which no `xsl:try` catches), thrown as it is natively and as cause of the
`TransformerException` in JAXP. `getLastResult ()` has no principal tree for a `SAXResult` any more. Tests:
`SaxResultTest` (events before the run ends, a handler exception, fallbacks, JAXP), the property
`ResultDrainPropertyTest.testSaxMatchesTree` (2,000 generated stylesheets, same events as `XdmToSax.emit` of the tree),
and the `-Dxslt30.writeTo=true` rerun, which now also compares the SAX events of every XSLT30 case. 2:
`XsltCompileOptions.addFunctionContributor` and the factory attribute `ATTR_FUNCTION_CONTRIBUTOR` (a
`Consumer <FunctionLibrary>`, set replaces, `null` removes); called after the global contributors for the stylesheet
library (so `xsl:evaluate` sees them) and the library of the static expressions, and passed on to a nested
`fn:transform`. Tests: `FunctionContributorTest`.

1. **Streaming `SAXResult`.** `PhoxtrotTransformer._transformToSax` sets `setPrincipalTreeOnly (true)`, builds the
   whole principal result tree and then emits it with `XdmToSax.emit`. Saxon's `SAXDestination` (and its JAXP
   `SAXResult`) passes the events to the content handler while the result is produced. ph-schematron reads the SVRL
   from these events straight into a JAXB `UnmarshallerHandler`, and checks validity with a content handler that only
   looks for `svrl:failed-assert`; with the tree first, a large SVRL (failure-heavy documents, Peppol reports) is held
   twice, as the XDM tree and as the JAXB objects. `StreamResult` is already written while it is built where the
   output definition allows it.
   Proposal: emit SAX events while the principal result is constructed when the result is a `SAXResult` (same
   conditions as for `StreamResult`, falling back to the tree otherwise), optionally with a native counterpart on
   `XsltTransformRequest` (a push destination taking a `ContentHandler` and `LexicalHandler`). A `SAXException` from
   the handler should stop the transformation (today it can only surface after the transformation has finished).
   Tests: SAX events arrive before the transformation ends (e.g. a handler that records the step count at the first
   `startElement`); the event sequence is identical to the current `XdmToSax.emit` output for the existing
   `SAXResult` tests; a handler exception stops the run and is reported as `TransformerException` with the cause.
2. **Extension functions per factory or per compilation.** Functions can only be added globally
   (`XsltExtensionRegistry.getInstance ().registerFunctions`); `PhoxtrotTransformerFactory` has no attribute for it and
   `XsltCompileOptions` has no function library. Saxon registers extension functions per `Configuration`
   (`Configuration.registerExtensionFunction`), so `pure-xslt` registers its three location functions
   (`index-by-name`, `index-by-ns-name`, `fn-path` in `urn:com:helger:schematron:pure-xslt-functions:v1.0`) only on
   its own `Processor`. On phoxtrot they become visible to every stylesheet of the JVM, and a caller cannot have two
   factories with different functions.
   Proposal: a `Consumer <FunctionLibrary>` (or a `FunctionLibrary` child) on `XsltCompileOptions`, and a factory
   attribute (e.g. `ATTR_FUNCTION_CONTRIBUTOR`) that passes it on; contributed after the global ones, visible in
   static expressions as in S49.
   Tests: a function contributed on one factory is available in stylesheets of that factory (call and
   `function-available`, also in `use-when`) and unknown (XPST0017) in stylesheets of another factory; a global
   function stays available on both.

## Suggestions from the ph-schematron Saxon vs. phoxtrot benchmark (2026-12-01)

ph-schematron's `BenchmarkSaxonVsPhoxtrot` (module `ph-schematron-benchmarks`, JMH, phoxtrot 0.5.0 against Saxon-HE
13.1, JDK 25) compiles the BII core order rules (`BIICORE-UBL-T01.sch`, one abstract pattern with 457 `sch:param` and
about 2,000 asserts) 6.5 times slower on phoxtrot with the SchXslt 1 XSLT 1.0 stylesheets (7,950 against 1,224 ms) and
1.8 to 2 times slower with the XSLT 2.0 stylesheets of SchXslt 1 and SchXslt 2. Everywhere else phoxtrot compiles
faster (0.3 to 0.65 of Saxon's time).

### S57 - Predicate filters over a node list: cost per node and invariant parts evaluated per node

Status: done (2026-12-01), items 1 to 3. The name predicates became candidate predicates
(`XPathEvaluator._isCandidatePredicateTrue`): an `and` of `=`/`eq` comparisons of `@a`, a child `a` (`=` only), `.`,
`string(@a)`, `string()`/`string(.)` or a name accessor with a candidate-invariant value. The value is evaluated once
per filter (when the first candidate reaches it, so an empty sequence raises nothing), atomised once (a temporary tree
too) and compared as strings with the string value of the untyped node. Typed nodes and values that are not exactly
xs:string/xs:untypedAtomic still take the generic comparison. `[@a]` and `[a]` test the attributes or children
directly. New benchmark group `filter` (`PredicateFilterWorkload`, the cases E to J below), JDK 21, ms per run,
before/after: E `attr-var` 277/67, F `attr-substring` 519/66, G `attr-substring-tree` 588/67, I `string-attr-var`
286/55, H `attr-literal` 614/65, J `count-attr` 194/55. E and F are now within the Saxon figures below.
Item 3: `CallMemo` also keeps filter expressions (`FilterNode`, plan in a `MemoPlanHolder` per function library state
as for calls, extracted from `FunctionCallSite`), and whether a call or filter reads the focus is now decided by
`ExprWalker.isOuterFocusIndependent`, which lets predicates read the focus of the filtered items (and of the steps
after a start expression) as far as `isDeterminedByContextItem` accepts them. On a hit the tokens are compared as they
are looked up, without an array. H 65 -> 1.6 ms, J 55 -> 1.5 ms (Saxon 2 and 1); E to I unchanged (a miss per
iteration costs nothing measurable). `DynamicContextStepLimitTest` adds `position()` to its filter, which would
otherwise be kept.

Timed per step (SchXslt 1.10.1, best of three warm runs): `include` 5 ms, `compile-for-svrl` 4 ms and the compilation
of the created XSLT 18 ms (Saxon 44 ms) are fast. All of the difference is in `xslt/1.0/expand.xsl`: 8,047 ms against
1,163 ms on Saxon (`xslt/2.0/expand.xsl`: 7,906 against 4,716 ms). For every `@test`, `@context`, `@select` and
`@value` of the instantiated pattern, `expand.xsl` calls the recursive named template `schxslt:replace-params` once per
parameter, and each call evaluates

```xml
<xsl:variable name="replacement" select="key('schxslt:params', $instanceId)[@name = substring($param, 2)]/@value"/>
```

where `$param` is a temporary tree (`xsl:variable` with an `xsl:choose` body). That is about 2,000 x 457 filters over
457 nodes, around 400 million evaluations of the predicate. The sort of the parameters and the recursive string
templates are not the problem (phoxtrot is about 3 times faster than Saxon on the recursion alone).

Isolated with a document of 457 `<p name="..." value="..."/>` and 40 x 457 filters
(`<xsl:for-each select="root/p[position() <= 40]"><xsl:for-each select="/root/p">` ... `</xsl:for-each></xsl:for-each>`,
`$all` = `key('params', generate-id(root))`), milliseconds per run, version 1.0 (2.0 similar):

| Filter in the inner loop | Saxon | phoxtrot | Ratio |
| ------------------------ | ----: | -------: | ----: |
| E `$all[@name = $s]`, `$s` = `string(@name)` in a variable | 65 | 276 | 4.2 |
| F `$all[@name = substring($param, 2)]`, `$param` a string | 75 | 459 | 6.1 |
| G as F, `$param` a temporary tree (as in `expand.xsl`) | 68 | 519 | 7.6 |
| I `$all[string(@name) = $s]` | 69 | 339 | 4.9 |
| H `$all[@name = 'param400']` (invariant for the whole loop) | 2 | 240 | 120 |
| J `count($all[@name])` (invariant for the whole loop) | 1 | 190 | 190 |

1. **Cost per node of a simple predicate (E).** About 33 ns per node against 8 ns on Saxon for
   `[@name = $s]`. A JFR profile of `expand.xsl` shows no single hot spot, but the general machinery per node:
   `SequenceTypeMatcher._convertNoCompat` / `matches` / `_convertSingleAtomic` (6.4, 6.1, 2.7 %),
   `NodeTestMatcher.matches` (6.2 %), `AtomicComparator._generalCompare10` (6.1 %), `XPathOperators.invokeBuiltIn`
   (5.7 %), `XdmAtomic.getAsDouble` (4.9 %), `XmlWhitespace.isXmlWhitespace` (5.3 %), `XPathOperators.atomize` (4.3 %),
   `XdmAtomic.<init>` (3.7 %), `Preconditions.checkFromToIndex` (11 %, sub lists) and `Arrays.copyOf` (3 %).
   Proposal: a fast path for a predicate that compares an attribute or child of the context node with a string value
   (no sequence type conversion and no `XdmAtomic` per node: compare the string value of the node directly), and no
   sub list or array copy per predicate evaluation.
2. **Invariant parts of a predicate are evaluated for every node (F, G against E).** `substring($param, 2)` does not
   depend on the focus, but it is evaluated, and the temporary tree `$param` atomised, once per node of the filtered
   sequence. S30 does not cover it: its arguments are only a variable and a literal ("an argument with work" is
   required), and S30 explicitly looks nothing up in a predicate. Saxon evaluates such an operand once per filter
   (F costs it 10 ms more than E, phoxtrot 183 ms).
   Proposal: evaluate the operands of a predicate that do not depend on the focus (no context item, `position`,
   `last`, no context-dependent functions) once per evaluation of the filter expression, before the loop over the
   nodes; this includes the atomisation of a variable bound to a temporary tree.
3. **Expressions invariant for the whole loop (H, J).** Saxon evaluates `$all[@name = 'param400']` once, phoxtrot
   for every iteration of the enclosing `xsl:for-each`. Not the cause in `expand.xsl` (there the filter depends on the
   parameter of the template call), so lower priority; it would extend the memo of S30 to filter expressions whose
   variables are bound outside the loop.

Tests: the timings of E to J as regression benchmarks (E and F within a factor of 2 of Saxon); for item 2 a predicate
with a focus-independent operand that raises an error only if evaluated (must not raise for an empty sequence, as
now); ph-schematron `BenchmarkSaxonVsPhoxtrot -p scenario=biicore-t01` and
`SVRLPhoxtrotVsSaxonComparisonTest` (no SVRL difference).

### S58 - `$seq[position() > 1]` in a recursion and integer comparisons via `BigInteger`

Status: done (2026-12-01), items 1 to 3. Item 1: position predicates (`XPathEvaluator._getPositionRange`): an
ordering comparison of the built-in `position()` with focus-independent numeric values, and `position() = $a to $b`,
keeps one range of positions; the operand is evaluated once and the bound found by a binary search with the comparison
as written. Item 2: `AtomicComparator._compareNumeric` compares integers that fit into an int or a long directly;
`SortKeyDef` tests NaN by the payload type (it converted every numeric key to double per comparison) and keeps the
key values in one flat array. Item 3: `XdmQName.equals` tests identity of the interned strings first; a node sequence
that passed a node kind test of name and kind only carries that item type (`XdmSequence.getWithItemTypeMark`), kept
by subsequences, so an equal parameter type checks no item again. Also found in the profile: `xsl:for-each` with a body
of only `<xsl:sequence select="."/>` adds its sorted items at once, and `SequenceOutput.appendAll` adds in bulk. New
benchmark group `recursion` (`RecursionWorkload`, the cases K to P below), JDK 21, ms per run, before/after (Saxon
figures below): K `function` 470/242, L `sort` 448/221, M `replace` 119/13, N `position` 96/4.2, O `tail` 17/2.5,
P `subsequence` 17/2.5. N is within a factor of 2 of O. Not run: ph-schematron `BenchmarkSaxonVsPhoxtrot` and
`SVRLPhoxtrotVsSaxonComparisonTest`.

Measured on 0.5.1-SNAPSHOT (after S57, `8b6fa29`) with the same setup as S57. S57 closed the XSLT 1.0 case: the
compilation of `BIICORE-UBL-T01.sch` with the SchXslt 1 XSLT 1.0 stylesheets went from 7,950 to 1,697 ms (Saxon
1,196 ms; `xslt/1.0/expand.xsl` alone 8,047 -> 1,665 ms, Saxon 1,155 ms). The XSLT 2.0 stylesheets did not gain:
SchXslt 1 6,933 ms (Saxon 3,664), SchXslt 2 7,213 ms (Saxon 4,042); `xslt/2.0/expand.xsl` alone 7,496 against
4,407 ms. Both use the same recursive function (`xslt/2.0/expand.xsl` of SchXslt 1.10.1 and `content/transpile.xsl` of
SchXslt2 1.9), which has no key filter:

```xml
<xsl:function name="schxslt:replace-params" as="xs:string?">
  <xsl:param name="src" as="xs:string"/>
  <xsl:param name="params" as="element(sch:param)*"/>
  <xsl:choose>
    <xsl:when test="empty($params)"><xsl:value-of select="$src"/></xsl:when>
    <xsl:otherwise>
      <xsl:variable name="paramsSorted" as="element(sch:param)*">
        <xsl:for-each select="$params">
          <xsl:sort select="string-length(@name)" order="descending"/>
          <xsl:sequence select="."/>
        </xsl:for-each>
      </xsl:variable>
      <xsl:variable name="value" select="replace(replace($paramsSorted[1]/@value, '\\', '\\\\'), '\$', '\\\$')"/>
      <xsl:variable name="src" select="replace($src, concat('(\W*)\$', $paramsSorted[1]/@name, '(\W*)'), concat('$1', $value, '$2'))"/>
      <xsl:value-of select="schxslt:replace-params($src, $paramsSorted[position() > 1])"/>
    </xsl:otherwise>
  </xsl:choose>
</xsl:function>
```

That is 457 recursion levels per attribute, each with a sort of the remaining parameters, two regex replacements and
`$paramsSorted[position() > 1]`. Isolated with the input of S57 (457 `p` elements, the function called for 40
attributes with `/root/p`), version 2.0, JDK 25, milliseconds per run:

| Case | Saxon | phoxtrot | Ratio |
| ---- | ----: | -------: | ----: |
| K the whole function as above | 235 | 489 | 2.1 |
| L only the sort and the recursion with `[position() > 1]` | 190 | 451 | 2.4 |
| M only the replacements and the recursion with `[position() > 1]` | 35 | 116 | 3.3 |
| N only the recursion with `$params[position() > 1]` | 3 | 102 | 34 |
| O as N with `tail($params)` | 9 | 21 | 2.3 |
| P as N with `subsequence($params, 2)` | 4 | 19 | 4.8 |

Without the recursion (N), the sort costs Saxon 187 ms and phoxtrot 349 ms (L - N), the replacements Saxon 32 ms and
phoxtrot 14 ms (M - N). So the recursion and the sort make up the difference; the regex replacements are faster on phoxtrot.

1. **`$seq[position() > N]` is filtered item by item (N against O).** JFR of N (457 instead of 40 attributes, 1,061
   against 47 ms): `XPathEvaluator$FunctionCallNode._evalDirect` 28 % (`position()`), `ComparisonNode.evaluate` 14 %,
   `XdmSequence.get` 12 %, `_applyPredicate` 5 %. Saxon rewrites a numeric position predicate into a subsequence.
   Proposal: compile `[position() > $n]`, `[position() >= $n]`, `[position() < $n]`, `[position() <= $n]`,
   `[position() = $a to $b]` with a focus-independent integer bound to a subsequence (no focus, no evaluation per
   item). `tail` and `subsequence` themselves are fine (O, P).
2. **Integer comparisons go through `BigInteger`.** In both profiles `AtomicComparator._compareNumeric` ->
   `BigInteger.compareTo` -> `ArraysSupport.mismatch(int[], int[], int)` is the top JDK method (N 16 %, sort L 7 %):
   `position() > 1` and the sort keys `string-length(@name)` are compared as `BigInteger`. Proposal: a `long` fast
   path in `_compareNumeric` (and in the sort key comparison) when both values are xs:integer (or subtypes) that fit
   into a `long`.
3. **The type check of a function parameter `element(p)*` per call.** Each recursion level checks every item of the
   remaining sequence again: `SequenceTypeMatcher.matches` / `matchesItem` (4 + 5 %) and
   `NodeTestMatcher._matchesKindName` -> `XdmQName.equals` -> `String.hashCode` (7 %; in L also via
   `_matchesNameTest`, 6 %); why `XdmQName.equals` computes string hash codes was not checked. Proposal: a cheaper name
   comparison in `XdmQName.equals`, and skip the per-item check when the argument is
   statically known to match the parameter type (here: a subsequence of a value that was already checked against
   the same type).

Tests: N, O, P and L as regression benchmarks (N within a factor of 2 of O); a position predicate with a
non-integer, negative or `NaN` bound, an empty sequence and a bound from a variable (same result as now); ph-schematron
`BenchmarkSaxonVsPhoxtrot -p scenario=biicore-t01` (engines `schxslt` and `schxslt2`) and
`SVRLPhoxtrotVsSaxonComparisonTest`.

### S59 - Remaining moderate gaps: eager template parameters, thread hand-off per transformation, memo bookkeeping

Status: done (2026-12-01), items 1 to 3; item 4 only partly. Item 1: a non-tunnel `xsl:with-param` of a template
invocation whose `select` is only a reference to a local variable that is not evaluated yet is passed lazily
(`ParamValue.evaluateForTemplate`): evaluated in the caller's context with a snapshot of the caller's frame when the
template reads it, converted to the declared type then; errors carry the xsl:try scope of the call. An unread
parameter raises nothing (tested, also for a failing value and a type error). Other `xsl:with-param` values stay
eager. New `filter` cases, JDK 21, ms, before/after: T `param-unread` 57/2.7, U `param-read` 63/64, V
`variable-unread` 1.2/1.2 (T is about 2.3 times V, which calls no template at all). Item 2: the pool of
`THREAD_POOL` is an own hand-off (no `ThreadPoolExecutor`): idle threads and waiting callers spin 50 us before they
park. `SmallTransformBenchmark` (JMH, us/op): single caller pool 14.8 -> 11.0 (calling thread 9.5), 8 callers 39.4 ->
28.6 (calling thread 19). Spinning only in the caller made it worse (18.8), the worker side was the cost. Item 3: the
variables of a memoised expression and their slots are resolved when the node is compiled (`CallMemo.Variables`),
and an expression stops being memoised for the run after 32 misses in a row. New `recursion` case `index` (the shape
of `iae:multi-macro-expand`): 5.07 -> 4.5 ms. Item 4: the default collation was already the shared codepoint
constant for stylesheets without `default-collation` (an identity check); a codepoint URI that is set explicitly is
now kept as that constant too. Resolving the collation at compile time would need the implementations of all string
functions to take it as an argument and was not done. Not run: the ph-schematron checks.

Measured on 0.5.1-SNAPSHOT after S58 (`de4b88c`), same setup as S57. After S57 and S58 the large gaps are gone (BII
T01 compile with SchXslt 2.0 / SchXslt2 1.06 / 0.97 of Saxon's time). Left are moderate ones: compile with the SchXslt
1 XSLT 1.0 stylesheets 1,651 against 1,238 ms (1.33), compile with ISO Schematron 116 against 89 ms (1.28), and the
validation of tiny documents (`valid03`, all pipelines) about 1.4 times Saxon's time.

1. **A template parameter is evaluated even if the template never reads it.** In `xslt/1.0/expand.xsl` (see S57)
   `$replacement` (the key filter) is passed with `xsl:with-param` to `schxslt:replace-single-param`, which reads it
   only when `contains($source, $param)` is true, i.e. for the few parameters that occur in the attribute. Saxon
   evaluates the variable lazily and so almost never runs the filter: its JFR profile of `expand.xsl` shows 72 % in
   `normalize-space` and almost nothing in the key filter, while phoxtrot spends about 45 % in the candidate predicate
   of S57 (`_findAttribute` -> `NodeTestMatcher.matches` 15 %, `_containsString` 11 %, `_isCandidatePredicateTrue`
   10 %, `_isUntyped` 6 %, `_testCandidateNode` 4 %). Isolated (input of S57, 40 x 457 iterations, version 1.0, ms):

   | Case | Saxon | phoxtrot |
   | ---- | ----: | -------: |
   | T `<xsl:variable name="replacement" select="key(...)[@name = $s]/@value"/>` passed with `xsl:with-param`, the template reads it only under a condition that is never true | 6 | 71 |
   | U as T, condition always true | 139 | 73 |
   | V as T, but read under the condition in the same template (no `xsl:call-template`) | 2 | 2 |

   An unused local variable is already lazy (V); a variable or `select` passed as a template parameter is not.
   Proposal: pass the value of `xsl:with-param` (and of a variable that is only passed on) as a closure that is
   evaluated on the first read, as for local variables (a dynamic error then only when read; Saxon's behaviour for
   an unread failing parameter was not checked). The `normalize-space` part is not a problem (phoxtrot is 3 times
   faster than Saxon on it).
2. **Thread hand-off per transformation.** ph-schematron runs phoxtrot with `EThreading.THREAD_POOL`. Time per
   validation of `valid03` with the SchXslt 1 XSLT 1.0 pipeline (JDK 25, 3 x 50,000 runs after 30,000 warm-up runs):
   Saxon 17.3 us, phoxtrot `CALLING_THREAD` 16.2 us, `THREAD_POOL` 24.6 us, `NEW_THREAD` 54.2 us. So the whole
   difference for tiny documents is the hand-off to the pool thread and back (about 8 us; the caller parks while the
   pool thread works). Proposal: make the wait cheaper for short runs, e.g. a short spin (`Thread.onSpinWait`) before
   parking in `LargeStackRunner._runOnPool`, and/or hand the task to an idle pool thread without the
   `ThreadPoolExecutor` queue; measure against `CALLING_THREAD` as the lower bound.
3. **Memo bookkeeping in recursions that never hit.** ISO Schematron compile of BII T01 (JFR, phoxtrot): 9.8 % of the
   samples are in the bookkeeping of `CallMemo` (`CallMemo._getToken` -> `HashMap.get` 8 %, `CallMemo.evaluate`
   2 %): per evaluation of a memoised call or filter, each variable is looked up by `XdmQName` in the frame variable
   map. The hot spot is ph-schematron's `iae:multi-macro-expand` (a recursion with `count($params)`,
   `$params[$index]/@name` and `$params[$index]/@value` per level, `$index` new on every level, so the entries
   containing `$index` always miss). Isolated (457 parameters, 40 texts, version 2.0, ms): the function 13 / 19
   (Saxon / phoxtrot), only the recursion with `count($params)` 1 / 4, plus the two `$params[$index]` lookups 6 / 9.
   Proposal: resolve the variables of a plan to their slots once (an array next to `m_aVariables`, no map lookup per
   evaluation), and stop memoising a site after a number of consecutive misses.
4. **Collation lookup per call.** `FnString._contains` -> `FnString._collation` is 2.5 % of the same profile (one
   `contains` per recursion level of `iae:replace-substring`). Proposal: resolve the default collation of a call
   without a collation argument at compile time.

Tests: T, U, V as regression benchmarks (T within a factor of 2 of V) and a test that an unread parameter whose
evaluation fails raises nothing; the `valid03` time per validation on `THREAD_POOL` against `CALLING_THREAD`;
ph-schematron `BenchmarkSaxonVsPhoxtrot -p scenario=biicore-t01` (engines `schxslt-xslt1` and `iso-schematron`),
`-p scenario=valid03`, and `SVRLPhoxtrotVsSaxonComparisonTest`.

### S60 - User function calls, the preceding axis, function lookup per call (SchXslt2 validation)

Status: partly done (2026-12-01). Item 2 done: a preceding or following step with an exact element name takes
its nodes from the document's name index (`AxisNavigator.collectNamedPrecedingOrFollowing`), and the early exit of a
preceding or following step without predicates stops at the first node of the axis
(`AxisNavigator.existsOnPrecedingOrFollowing`). New benchmark group `expr` (`ExpressionWorkload`, 250 elements x 40,
JDK 21, ms, before/after): H1 `preceding-contains` 9.5/0.45, H2 `preceding-exists` 9.8/0.35, H3 `preceding-any`
11.1/0.54. Item 1 only the cheaper call path: a sequence of literals is built once (`SequenceNode`) and is no
argument with work for the memo (the `index-of` call of the function was memoised in vain), and the state of a
function body is kept in the calling state (`XsltState.forFunctionCall`); `call` 1.71/1.59, `call-constant`
1.00/0.90, `call-inline` 1.19/1.08. The call costs about 50 ns more than the inline expression here, not 170 ns.
Inlining and folding were not done: the body would have to keep its semantics in the caller (no focus, XTTE0790 for
the arguments, errors located at the function, trace events, the depth limit, node identity of constructed nodes),
and folding needs a way to tell a pure stylesheet function from the XPath layer (`IXPathFunction` is public API).
Item 3 not reproduced: counted with an instrumented `FunctionLibrary.getFunction`, a transformation makes no
lookup at all (direct API, JAXP, and the SchXslt2 stylesheet `reverse-features-schxslt2.xslt` of ph-schematron); the
call sites hit their cache (`FunctionCallSite`). The profile probably shows the cache check
(`XPathOperators.getFunctionDef` -> `FunctionCallSite.getFunction`); the BII XSLT was not at hand to check it.
Not run: the ph-schematron checks.

Measured on 0.5.1-SNAPSHOT after S59 (`aed3ce2`), JDK 25. After S57 to S59 phoxtrot is level with or faster than
Saxon in 27 of the 30 cases of ph-schematron's `BenchmarkSaxonVsPhoxtrot`. The clear outlier is the validation of the
BII order example with the XSLT created by SchXslt2 1.9 from `BIICORE-UBL-T01.sch`: 0.67 against 0.44 ms (1.51). The
plain transformation of that XSLT (`Templates.newTransformer ().transform (StreamSource, DOMResult)`, no SVRL
handling) shows the same: 663 against 396 us. Variants of the created XSLT (same input, us per transformation,
Saxon / phoxtrot):

| Variant | Saxon | phoxtrot | Ratio |
| ------- | ----: | -------: | ----: |
| as created | 396 | 663 | 1.67 |
| `schxslt:numeric-severity ('info')` in the 449 tests replaced by `0` | 375 | 577 | 1.54 |
| the 449 map entries `<variable name="severity" select="'fatal'"/><sequence select="schxslt:numeric-severity($severity)"/>` replaced by `<sequence select="4"/>` | 371 | 581 | 1.57 |
| both | 356 | 488 | 1.37 |
| no severity map at all (no `xsl:map`, no `map:get`) | 323 | 408 | 1.27 |

SchXslt2 builds, per fired rule, a map from assert ID to the numeric severity, and tests
`map:get ($severity, 'd14e60') ge schxslt:numeric-severity ('info')` before each assert, with

```xml
<function as="xs:integer" name="schxslt:numeric-severity">
  <param as="xs:string" name="severity"/>
  <sequence select="(index-of(('info', 'warning', 'error', 'fatal'), $severity), 4)[1]"/>
</function>
```

So the 898 calls of a tiny user function cost phoxtrot about 170 us (Saxon about 45 us), and the map with its
449 lookups another 80 us (Saxon 34 us).

1. **Cost of a user function call.** Isolated (version 3.0, 20 x 457 calls): `f:ns(string(@name)) ge 0` with the
   function above 1 against 8 ms; a function whose body is only `<xsl:sequence select="4"/>` 0 against 3 ms; the same
   `index-of` expression written inline 0 against 0 ms. So it is the call, not the body: about 170 ns per call on
   phoxtrot. JFR of a call loop: `XdmSequence$Builder.add` 14 %, `CallMemo._getIfApplicable` 8 % (memo check per
   call), `SequenceTypeMatcher._convertNoCompat` / `_convertAtomics` 8 + 5 % (argument and result conversion),
   `UserFunction._invoke` 5 %, `XsltState._filterSlots` 3 %. Saxon is close to zero on these cases; it presumably
   inlines small non-recursive functions and folds calls with literal arguments (not checked in the Saxon sources).
   Proposal: inline a non-recursive function whose body is a single `xsl:sequence` (with the argument conversion of
   the parameter types), fold a call whose arguments are literals when the body is deterministic and
   focus-independent (`schxslt:numeric-severity ('info')` becomes `1`), and make the remaining call path cheaper
   (no `XdmSequence` builder for a single item, no memo check for a site whose plan is not eligible, no conversion
   when the argument already has the declared type).
2. **The preceding axis is collected completely.** The BII asserts contain
   `contains(preceding::cbc:CustomizationID, '...')` (about 30 tests). JFR of the transformation:
   `AxisNavigator._addPreceding` -> `_addSubtreeReverse` -> `_add`. Isolated on the BII order (250 elements, every
   element x 40, ms):

   | Expression | Saxon | phoxtrot |
   | ---------- | ----: | -------: |
   | H1 `contains(preceding::cbc:CustomizationID, '...')` | 8 | 37 |
   | H2 `exists(preceding::cbc:CustomizationID)` | 4 | 31 |
   | H3 `exists(preceding::*)` | 0 | 37 |

   Proposal: evaluate the preceding (and following) axis lazily, so that `exists`, `[1]`, `empty` and a
   comparison that is decided by the first item stop at the first match; for a step with a name test use the name
   index of the document (`XdmDocumentNode.getElementsByName...`) restricted by document order and without the
   ancestors, instead of walking all preceding nodes.
3. **Function lookup per call.** `XPathEvaluator$FunctionCallNode._evalDirect` -> `XPathOperators.getFunctionDef`
   -> `FunctionLibrary.getFunction` (under `SimpleReadWriteLock.readLockedGet`, `HashMap.get`) for every evaluation
   of a built-in call: about 7 % of the transformation without the severity code (`getFunctionDef` 4.6 % self time
   plus the lock and map). Isolated: three built-in calls per element 3 against 6 ms. Proposal: bind the function
   definition to the call node once per function library state (as the memo plan holder of S57 does), no lookup per
   evaluation.

Tests: the cases F (call), H1 to H3 (preceding) as regression benchmarks; for item 1 a recursive function, a
function with a parameter type that needs conversion (`xs:integer` from `xs:untypedAtomic`), a function raising an
error for some arguments and a non-deterministic body (`generate-id`, `current-dateTime`) must keep their results;
for item 2 the order of `preceding::*` in a path and in `reverse ()`; ph-schematron
`BenchmarkSaxonVsPhoxtrot.validate -p scenario=biicore-t01` (all engines, `schxslt2` in particular) and
`SVRLPhoxtrotVsSaxonComparisonTest`.

Follow-up (2026-12-02, measured on the working tree with the partial implementation, JDK 25):

- **Results.** Item 2 is confirmed (H1 37 -> 6 ms, H2 31 -> 3 ms; Saxon 11 and 5), and so is the analysis of item 3:
  in a profile of the BII XSLT, real lookups (`FunctionCallSite.getFunction` -> `FunctionLibrary.getFunction`) are
  0.3 % of the samples, and `XPathOperators.getFunctionDef` (2.4 %) is the cache check. Three built-in calls per
  element are now level with Saxon (20 / 20 ms with 400 iterations). ph-schematron `BenchmarkSaxonVsPhoxtrot.validate`
  with `schxslt2` on `biicore-t01` went from 1.51 to 1.34 (0.67 against 0.50 ms); everything else in that benchmark
  is between 0.18 and 1.19.
- **What Saxon does with these calls (correction of item 1).** Saxon neither inlines `schxslt:numeric-severity` nor
  folds it. `net.sf.saxon.Transform -explain` of the BII XSLT keeps every call as `ufCall` with its literal argument,
  in the tests and in the map entries. It only turns the `xsl:map` into one `map:merge ((map:entry (...), ...))`
  expression and inlines the local `$severity` variables into the calls. In the micro case F1 Saxon *lifts* the
  loop-invariant `f:ns('info') ge 0` out of the loop (`OPT : Lifted (f:ns(...) ge 0) above (let $doc := ...)`), so
  F1/F3 measure that lifting, not the cost of a call. Inlining and folding are therefore not needed to reach Saxon
  here. The real gap is the cost of each call and of building the map.
- **Cost per call in the BII XSLT (us per transformation, Saxon / phoxtrot):** as created 395 / 585 (1.48);
  without the 449 calls `numeric-severity('info')` 380 / 523; without the 449 calls in the map entries 374 / 523;
  without both 353 / 457; without the map 325 / 379 (1.17). That makes 33 to 47 ns per call on Saxon and about
  137 ns on phoxtrot, and 28 against 78 us for building the 449-entry map and doing the 449 `map:get` calls. The
  severity code accounts for about 140 of the 190 us difference.
- **Where phoxtrot spends it (JFR of the BII XSLT, pool thread, self time and callers):**
  - `XPathOperators.convertArgument` -> `SequenceTypeMatcher.convert` -> `_convertNoCompat` (3.8 %): the
    argument of `numeric-severity` is a string literal and the parameter is `as="xs:string"`, so no conversion is
    needed. Proposal: when the static type of the argument already matches the parameter type (a literal, a
    variable with the same declared type), skip the conversion at compile time.
  - `AtomicComparator._compareStrings` -> `CollationRegistry$1.compare` -> `CompareHelper.compareByCodePoint`
    (2.8 %): `index-of(('info', 'warning', 'error', 'fatal'), $severity)` compares with the code point collation
    through `compare`. Proposal: an equality test (`index-of`, `=`, `eq`, `distinct-values`) with the code point
    collation uses `String.equals`, not an ordering comparison.
  - `UserFunction._invoke` (3.1 %) and `FunctionCallNode._evalDirect` (7.4 %, mostly under
    `ComparisonNode.evaluate`, i.e. the `ge` tests): the call path itself.
  - Building the map: `MapExtension._compileMapEntry` creates a one-entry `XdmMap.of` per `xsl:map-entry`
    (`HashMap.put`), and `MapExtension._compileMap` copies each into the builder again (`HashMap.putIfAbsent`):
    3.3 % for `HashMap.putVal` alone. Proposal: when all children of `xsl:map` are `xsl:map-entry`, put the entries
    straight into one builder, without a map per entry. `XdmMap.get` for the 449 `map:get` calls is 2.5 %.
  - Not related to the severity code: `AxisNavigator.collectNamedChildren` -> `XdmQName.equals` (4.9 % in all)
    for child steps in the asserts, and `XdmDocumentNode.getChildElementsByName` with `ConcurrentHashMap.computeIfAbsent`.
- **How to get the BII XSLT.** In ph-schematron (`../ph-schematron`):
  `SchematronResourceSchXslt2.builder (new ClassPathResource ("external/test-sch/biicore/BIICORE-UBL-T01.sch", SchematronTestHelper.getCL ())).xsltProcessor (new SaxonXsltProcessor ()).build ().getXSLTProvider ().getXSLTDocument ()`,
  written with a JAXP identity transformer (`OutputKeys.INDENT` yes). ph-xml's `XMLWriter` drops namespace
  declarations that are only used inside XPath expressions, and then the XSLT does not compile. The input is
  `ph-schematron-testfiles/src/main/resources/external/test-xml/BII03 Order example 01.xml`. A copy of both (and of
  the variants above) is in the ph-schematron session's scratch directory
  `/private/tmp/claude-501/-Users-philip-dev-git-ph-schematron/5039cc69-e25d-45e2-befe-388b16467e31/scratchpad/stepprof/hot/`
  (`schxslt2.xslt`, `input.xml`, `B-*.xslt` to `E-*.xslt`); it is temporary.

### S61 - Evaluate expressions that do not depend on the loop once: hoisting out of loops and filters, and per transformation

Status: item 2a and the measurable part of item 1 done (2026-12-02), together with the proposals of the S60
follow-up. Pure stylesheet functions (`compile.FunctionPurity`, decided once at the end of the compilation: only
`xsl:sequence`, `xsl:variable` with `select`, `xsl:choose`/`when`/`otherwise`, `xsl:if`, calls only of listed
built-ins or other pure functions, no recursion) declare themselves through the new `IXPathFunction.isDeterministic
()`; `CallMemo` keeps their calls per run, also with literal arguments only, and treats them as reading no focus, so
a predicate with such a call is focus-independent and evaluated once per filter (which covers K1 without a general
hoisting). A local variable bound to a literal is bound to the literal's own sequence, so `f:ns($severity)` hits the
memo too (Saxon's "Inlined constant variable"). From the S60 follow-up: `xsl:map` puts the entries of
`xsl:map-entry` into one builder (`MapContentOutput`), and `fn:index-of`/`fn:distinct-values` compare strings with
`String.equals`; the argument conversion of a literal was already kept per call site, and the child step's
`XdmQName.equals` already tests identity first (S58). New `expr` cases, JDK 21, 250 elements x 40, ms, before/after:
K1 `call-literal` 1.56/0.11 (K2 `call-literal-inline` 0.13), K3 `template-literal` 1.61/0.47, K4 `template-map`
46.7/13.1. Item 2b done as well (2026-12-02): a local variable whose value is the same everywhere in a transformation
(`FunctionPurity.decideInvariantVariables`: select without content, or content with `as` of only pure-function
instructions, `xsl:map` and `xsl:map-entry`; focus-independent expressions with listed built-ins and pure
functions; references only to global variables, expression-bound variables and local variables bound to a literal)
keeps its value per run (still lazy, errors not kept): K4 13.1 -> 1.08 ms. Not done: hoisting in general (item 1
beyond pure calls and invariant variables; the memo already gives K1 the value of K2). Not run: the ph-schematron
checks. Follow-up of 2026-12-02 (ph-schematron) done as well, see its status at the end of this suggestion.

Background: S60 follow-up. Saxon does not inline or fold `schxslt:numeric-severity ('info')`, but it lifts expressions
that have no relation to the surrounding loop or filter out of it. A condition that is the same for every iteration
should be evaluated once, before the loop. Isolated (version 3.0, the function `f:ns` = `schxslt:numeric-severity`
of S60, input of S57 with 457 `p`, 200 x 457 evaluations, ms, Saxon / phoxtrot, Saxon's
`net.sf.saxon.Transform -explain` messages):

| Case | Saxon | phoxtrot | Saxon |
| ---- | ----: | -------: | ----- |
| K1 `count($doc/root/p[f:ns('info') ge 0 and $i gt 0])` in `xsl:for-each select="1 to 200"` | 2 | 16 | `Lifted (f:ns(...) ge 0) above (let $doc := ...)` and `Lifted (f:ns(...) ge 0 and $i gt 0) above (<r .../>)` |
| K2 as K1 with the body of `f:ns` written inline (built-in calls only) | 1 | 1 | |
| K3 a template applied to each `p` with `<xsl:if test="f:ns('info') ge 5">` | 8 | 18 | nothing lifted (not across template calls) |
| K4 a template applied to each `p` that builds a 20-entry map (`xsl:map-entry` with `<xsl:variable name="severity" select="'fatal'"/><xsl:sequence select="f:ns($severity)"/>`, as SchXslt2) and reads one entry | 112 | 389 | `Inlined constant variable severity`, nothing lifted |

phoxtrot already treats K2 well (built-in calls on literals). For K1, the predicate does not depend on the focus,
and its first operand does not even depend on `$i`, but the user function call is evaluated for every node of every
iteration. The memo of S30/S57 does not take it, because the call has only a literal argument ("an argument with
work" is required).

1. **Hoist loop- and filter-invariant subexpressions (what Saxon does).** A subexpression of a predicate, of the
   body of `for`, `!`, `/`, a quantified expression or of `xsl:for-each` / `xsl:iterate`, that does not depend on
   the focus of the loop or filter and not on variables bound inside it, is evaluated once per evaluation of the
   enclosing expression, before the first iteration. It must be evaluated lazily, on the first iteration that
   needs it: no evaluation and no error for an empty sequence or when the `and` / `or` is decided by another
   operand, as today. This covers user function calls (`xsl:function`) whose body is deterministic: no node
   construction (node identity), no `generate-id` of constructed nodes, no extension function
   (`IXPathFunction` is public API, so unknown functions count as not deterministic unless they declare it), no
   `xsl:message` or `xsl:result-document`; the compiler has the body of a stylesheet function, so it can tell.
   The XPath functions that are stable within a transformation (`current-dateTime`, `doc` of the same URI) count
   as deterministic. A dynamic error is not cached: the call is evaluated (and fails) again where it would be now.
2. **Evaluate transformation-invariant expressions once per transformation (beyond Saxon).** An expression that
   depends on nothing but literals, variables bound to literals, global variables and parameters, and
   deterministic functions (as in item 1) has the same value everywhere in a transformation. phoxtrot could keep
   its value per transformation like a lazily evaluated global variable. For calls this is the memo of S30 with
   an empty key: a call to a deterministic stylesheet function whose arguments are all literals (or local
   variables bound to literals, which Saxon inlines: `Inlined constant variable severity`) is eligible, and its
   plan has no variable tokens, so it hits on every evaluation after the first. For instructions, it would be an
   `xsl:variable` whose content (here an `xsl:map` with literal keys and `xsl:map-entry` contents of that kind)
   is transformation-invariant and constructs no nodes. That is harder, and item 2b below.
   - 2a, calls: in the BII XSLT of S60 these are the 449 `schxslt:numeric-severity ('info')` calls in the
     tests and the 449 `schxslt:numeric-severity ($severity)` calls in the map entries (`$severity` bound to a
     literal). Measured by replacing them with their value (S60 follow-up, variant E): phoxtrot 585 -> 457 us,
     Saxon 395 -> 353 us.
   - 2b, the severity map: SchXslt2 builds the same literal map from assert ID to severity on every fired rule.
     Building it once per transformation would remove almost all of the remaining severity code (variant B: phoxtrot
     379 us, against 395 us of Saxon for the XSLT as created), i.e. phoxtrot would be faster than Saxon on this
     case.

Tests: K1 to K4 as regression benchmarks (K1 within a factor of 2 of K2); a hoisted operand that raises an error
must raise it only when the loop runs and the operand is needed (empty loop, `false() and f:error()`, a
predicate on an empty sequence: no error); a function that constructs a node (`<xsl:function><e/></xsl:function>`)
must still return a new node per call (`f:node() is f:node()` false); a function calling an extension function is
not hoisted; `current-dateTime ()` is the same before and after hoisting; ph-schematron
`BenchmarkSaxonVsPhoxtrot.validate -p engine=schxslt2 -p scenario=biicore-t01` and
`SVRLPhoxtrotVsSaxonComparisonTest`.

Follow-up (ph-schematron, 2026-12-02). The ph-schematron build with all tests passes, including
`SVRLPhoxtrotVsSaxonComparisonTest`. The K cases as filed (457 `p`, 200 passes, ms, Saxon / phoxtrot, before -> after):
K1 2/16 -> 2/4, K3 8/18 -> 8/9 (noisy, three runs between 7 and 12 on both processors), K4 112/389 -> 115/307. The
JMH comparison is unchanged: `validate engine=schxslt2 scenario=biicore-t01` 0.474/0.636 ms, ratio 1.34 as after S60;
all other ratios are within the noise of the S60 run. Neither item 2a nor item 2b applies to the BII XSLT, for two
reasons:

1. **`as` on the variable bound to a literal.** SchXslt2 writes `<xsl:variable as="xs:string" name="severity"
   select="'fatal'"/>`, and the K4 of this suggestion has it too (the K4 of the `expr` benchmark has no `as`). With
   `as` the variable does not count as bound to a literal, so neither the map variable nor `f:ns($severity)` is
   invariant. Saxon inlines it with `as` ("Inlined constant variable severity" in the explain output of K4). K4 variants
   (ms, Saxon / phoxtrot): as filed 169/342; without `as="xs:string"` on `$severity` 156/10; map `as="map(*)"`
   instead of `map(xs:string, xs:integer)` 144/324; both 145/7. So only the `as` of the literal variable matters.
   Without it, the following do not block either: an EQName as the variable name (`Q{urn:x}m`) 20 ms, the map inside
   `xsl:choose`/`xsl:otherwise` of a template with an `xsl:param` 14 ms, an EQName as the function name 8 ms.
   Proposal: a variable whose `select` is a literal and whose `as` the literal already matches (a string literal and
   `xs:string`, an integer literal and `xs:integer`, ...; no conversion, no error possible) counts as bound to that
   literal.
2. **One transformation reuses nothing.** On the BII input only 6 rules fire per transformation (5 of the 6 rule
   templates with a severity map once, one twice). Every map is built about once per transformation, and every one of
   the 449 `schxslt:numeric-severity ('info')` call sites is reached about once. A value kept per transformation is
   computed and then not read again. With `as` removed from all 449 `$severity` variables (variant F of the BII XSLT),
   phoxtrot is at 586 us against 602 us for the XSLT as created (Saxon 390/397 us). The K4 gain comes from one
   template that is applied 91,400 times in a single transformation, a pattern SchXslt2 only has on large inputs.
   Proposal: an expression or variable that depends on nothing of the transformation keeps its value per compiled
   stylesheet (`Templates`), not per transformation. Nothing of the transformation means: no focus, no global
   parameter and no global variable that depends on one, no `current-dateTime`/`current-date`/`current-time`/
   `implicit-timezone`, no `doc`/`collection`/`unparsed-text`/`document`, no node construction, no extension function.
   It is still computed lazily on first use, published thread-safe, and only a successful value is kept (an error is
   raised again at every use, as today). Alternatively it can be folded at compile time if the evaluation raises no
   error. Measured upper bound with the values replaced by literals (S60 follow-up, this round): variant E (calls
   only) 438 us, variant B (no map) 376 us, against Saxon 353/321 us for the same variants and 388 us for the XSLT as
   created. This goes beyond Saxon, which only lifts within one expression.

Tests: K4 with `as="xs:string"` on `$severity` within a factor of 2 of K4 without; an `as` the literal does not match
(`<xsl:variable as="xs:integer" select="'a'"/>`) still raises the type error as before (XTTE0570; Saxon is the reference for whether statically or at run
time); two
transformations with the same `Templates` and different global parameters must not share a value that depends on a
parameter; two transformations on two threads with the same `Templates` see the same kept value; ph-schematron
`BenchmarkSaxonVsPhoxtrot.validate -p engine=schxslt2 -p scenario=biicore-t01` (expected ratio about 1.0 or below).
How to recreate the BII XSLT and its variants: S60 follow-up. The K4 variants differ from K4 as filed only in the
attributes named above.

Status of the follow-up: done (2026-12-02), items 1 and 2. Item 1: a local variable whose `select` is a literal that
matches its `as` (`SequenceTypeMatcher.matches`, so no conversion and no error is possible) is bound to the literal;
one that does not match still raises XTTE0570 when it is read (at run time, as before). Item 2: a second pass of
`FunctionPurity` decides which pure functions and invariant variables are run-independent (no reference to a global
variable or parameter, no `current-dateTime`/`current-date`/`current-time`, only built-ins and other run-independent
stylesheet functions, no extension function, since `isDeterministic` only promises the same value within one run).
Their values are kept by the compiled stylesheet (`runtime.RunIndependentValue`): only values of atomic values, maps
and arrays, recorded with the implicit timezone and default language of the run (the parts of the dynamic context a
request can still change that such a value can depend on: date/time comparisons, formatting) and used only by a run
with the same ones; errors are not kept. A function keeps its call values by the memo key of its atomic arguments
(`ConcurrentHashMap`, at most 256 entries, as the arguments can come from the input), so the 449 call sites of
`schxslt:numeric-severity ('info')` share one value; a variable keeps its value in a volatile field and a run takes it
when it first evaluates the variable (taking it on every binding instead of the run's own value measured slower,
1.33 against 1.13 ms on `template-map`, for no clear reason). A run with a trace listener neither uses nor keeps
these values, so that a trace does not depend on earlier runs (`XsltTraceListenerTest` compares two traced runs of
one executable); within a run, kept calls stay untraced as before. Not done: folding at compile time. New `expr` case
`template-map-as` (K4 with the types SchXslt2 writes), JDK 21, ms, before/after: 250 elements `template-map` 1.13/1.15
(noise), `template-map-as` 36.1/1.16; 2 elements (where the map is built once per run) `template-map` 0.060/0.054,
`template-map-as` 0.369/0.054. Tests (`FunctionPurityTest`): K4 shape with `as` one call per run; a non-matching `as`
raises XTTE0570; a function and a map variable are evaluated once for three runs, one of them on another thread
(counted with `RunIndependentValue.getCreatedCount ()`), and two traced runs report the same; a function and a variable reading a global parameter, `current-dateTime` or the
implicit timezone give the value of each run. Eight deliberately wrong versions were each caught. Not run: the
ph-schematron checks (`BenchmarkSaxonVsPhoxtrot` biicore-t01).

Second follow-up (ph-schematron, 2026-12-02, measured with `79f8f71`, JDK 25). The ph-schematron build with all tests
passes, including `SVRLPhoxtrotVsSaxonComparisonTest`. JMH `validate engine=schxslt2 scenario=biicore-t01`: 0.451/0.491
ms, ratio 1.34 -> 1.09; all other ratios unchanged (validate 0.15 to 1.05, compile 0.33 to 1.09). The BII XSLT of the
S60 follow-up run directly (us, Saxon / phoxtrot, before -> after this follow-up): as created 397/602 -> 393/478;
F (no `as` on `$severity`) 390/586 -> 389/470; E (literals instead of the `numeric-severity` calls) 353/438 ->
352/400; B (no severity map) 321/376 -> 323/368. K4 variants (ms): with `as` 167/342 -> 167/24, without 166/9.

The severity map is done: map construction no longer shows up in a profile, and B and E are now 32 us apart (was
62). What is left is the gap between the XSLT as created and E: 78 us for the 449 call sites of
`schxslt:numeric-severity ('info')` in the `xsl:when` tests, each reached about once per run, i.e. about 170 ns per
call site. In Saxon the same calls cost 41 us (393 - 352), about 90 ns per call site. JFR (`-Donly.phoxtrot=10`, 831
samples on phoxtrot code, stack depth 40, % of these samples; the transformation itself is only part of them, the
rest is parsing, the result tree and the pool hand-off): all of these calls go `ComparisonNode.evaluate` ->
`FunctionCallNode.evaluate` -> `CallMemo.evaluate` (14.2 % inclusive):

| Part | % | Callers |
| ---- | -: | ------- |
| per-run `CallMemo`: `IdentityHashMap.put` (with `resize`, as 449 new entries per run) and `get` | 4.8 | `CallMemo.evaluate` |
| `ConcurrentHashMap.get` of the run-independent value | 4.0 | `UserFunction.invoke` |
| `UserFunction._getMemoKey` | 3.9 | `UserFunction.invoke` |
| `FunctionCallSite.getMemoPlan` | 3.1 | `CallMemo.getApplicablePlan` |
| `_getConvertedLiterals` / `FunctionCallSite.hasLiteralArgument` | 2.5 | `FunctionCallNode._evalDirect` |

So the value is shared by the compiled stylesheet as intended, but every call site pays the per-run memo, the plan,
the conversion of its literals, a memo key and a hash lookup on every run, to get a value that is fixed for the call
site.

Proposal: a call site whose arguments are all literals (or literal-bound variables) and whose function is
run-independent keeps the value itself, after the first successful evaluation: a volatile field of the call site,
recorded with the implicit timezone and default language as `RunIndependentValue` does. A later evaluation in any run
with the same ones returns it directly, without `CallMemo`, memo key or `ConcurrentHashMap`. Errors are not kept, and
a run with a trace listener does not use it (as now). At least the per-run `CallMemo` entry should be skipped for a
call that the run-independent value answers: it can never hit in a way the run-independent value would not, and it
costs the `IdentityHashMap` growth. Alternatively the call can be folded at compile time, which is listed as not done.
Expected from variant E: about 400 us against Saxon's 393 us for the XSLT as created, i.e. a ratio of about 1.0 on
`biicore-t01`.

Tests: as in `FunctionPurityTest`, the 449-call-site shape (one stylesheet, many `f:ns('info')` call sites, each
reached once per run) evaluates the function once for several runs and creates no per-run memo entries for these
calls; a call site in a run with a different implicit timezone gives the value of that run; ph-schematron
`BenchmarkSaxonVsPhoxtrot.validate -p engine=schxslt2 -p scenario=biicore-t01`. How to recreate the BII XSLT and the
variants: S60 follow-up; F differs from the XSLT as created only in the removed `as` of the 449 `$severity`
variables.

Status of the second follow-up: done (2026-12-02), for call sites whose arguments are all literals or sequences of
literals (also none). Not done: literal-bound variables as arguments (a slot reference is not constant at the XPath
level; the BII calls are literal) and folding at compile time. New `IXPathFunction.isRunIndependent (DynamicContext)`
(default `false`), asked per evaluation; `UserFunction` answers `true` for a run-independent function in a run without
a trace listener. `XPathEvaluator.FunctionCallNode` then resolves the definition (frozen-library fast path) and returns
the value kept in its volatile field if it was computed for the same definition, XPath 1.0 compatibility mode,
implicit timezone and default language; otherwise it calls the function directly (no `CallMemo`, so no per-run memo
entry) and keeps a shareable value. `RunIndependentValue` moved to `phoxtrot-xpath` (package `eval`). Tests:
`RunIndependentCallTest` (20 call sites, three runs: 20 calls and no run memo entries; another implicit timezone
calls again; a refusing evaluation calls every time; errors and computed arguments are not kept at the call site),
`FunctionPurityTest.testRunIndependentCallSites` (30 `xsl:when` call sites, each reached once per run: 31 kept values
over four runs, a traced run enters the function at every call site) and the existing `f:tz()` case for the implicit
timezone. Two deliberately wrong versions (no timezone check at the call site, trace listener ignored) were each
caught. Not run: the ph-schematron benchmark.

## Suggestions from the phive-rules Saxon vs. phoxtrot benchmark (2026-12-04)

phive-rules 5.1.0 chooses the XSLT processor per Schematron XSLT. To choose, every prebuilt Schematron XSLT of
phive-rules (`../phive-rules`, all 2.0) was run on Saxon-HE 13.1 and on phoxtrot 0.5.1. The run used phive 13 and
ph-schematron 11.2.0 (`SchematronResourceXSLT`, the result converted to SVRL by phive on both sides) on JDK 21. Per
XSLT the benchmark took up to 12 test files of the VES that use it. It measured the first call (compilation included)
and then 5 rounds over all files, and kept the median round.

- 596 XSLTs. For 585, both processors gave identical results, error locations included. The other 11 (EHF T10/T14,
  OIOUBL 1.17.2) did not compile on Saxon 13.1 ([Saxon issue 7357](https://saxonica.plan.io/issues/7357)). Their rows
  in the data have Saxon times, but the only result on Saxon is the compile error, so they are not compared.
- Over the 585, phoxtrot needs 0.84 of Saxon's time. It compiles faster for almost all of them, often in a third of
  the time.
- Saxon is more than 5 % faster on 221 of them (another 37 by less than 5 %). phive-rules runs these 221 on Saxon.
- Raw data: `docs/benchmarks/2026-12-04-phive-rules-saxon-vs-phoxtrot.csv`. The times are in µs per round, and
  `nResults` is the number of errors and warnings over all files. The harness, with instructions to run it again, is
  `docs/benchmarks/2026-12-04-phive-rules-XsltProcessorBenchmarkTest.java.txt`.
- One run, not JMH: below about 10 % or a few ms, a difference may be noise.

### S62 - Rule sets that run faster on Saxon

Status: done (2026-12-05). The remaining gaps have no dominant expression; the general speed-up of rule matching
and path evaluation continues in S69. Task 1: the 11 XSLTs of the table below measured standalone through phive's
executor (one JVM per processor, 3 forks, 10 s warm-up, median of 10 rounds). About half of the gaps came from the
warm-up of the original run (5 rounds right after compiling): PINT, AUNZ, ZATCA, EN 16931 CII and XRechnung show no
gap; Svefaktura (2.6), Peppol Logistics T120 (1.7) and EHF order agreement (1.6) keep theirs, FACTUR-X 6 to 18 %.
First finding (JFR, FACTUR-X 2.1 EXTENDED): the pattern `/` of the main template had no direct matcher, so every node
the built-in rules walk in the default mode (`<xsl:apply-templates/>` per Schematron pattern) allocated a
`PathSearch` (46.7 million in one run). `PatternMatcher.getDirectPath` now takes the absolute path without steps;
FACTUR-X 2.1 EXTENDED went from 1,103 to 976 ms per round (Saxon 1,022 ms). Second finding (JFR, Svefaktura): every node was tested against all rules of
the mode that name no element or attribute (an element against `text()` and `/` in the default mode, against `text()`
in each pattern mode), each test fetching the pattern context first. `Mode` now keeps these rules also by the node
kinds their patterns can match (`XsltPattern.getNodeKinds`): FACTUR-X 2.1 EXTENDED 849 to 887 ms (Saxon 1,062 to
1,075), Svefaktura 10.0 to 10.6 ms (before 11.4 to 11.6, Saxon 8.1 to 8.3), EHF order agreement 4.3 to 4.7 ms (before
5.0 to 5.5, Saxon 4.3). Third finding (JFR, Peppol Logistics T120): the code list checks `some $code in $clUNECERec20
satisfies $code = @unitCode` bound every code and evaluated `@unitCode` per code. `XPathEvaluator.QuantifiedNode` now
evaluates this shape as one general comparison: T120 17.4 to 18.7 ms (before 25.0 to 28.2, Saxon 16.4 to 16.7). Fourth batch (`4a94bf7`, JFR on Svefaktura, EHF order
agreement and ISDOC): rules whose patterns name the parent of their nodes (`/ubl:OrderResponse/X/*`, the unknown
element checks) are indexed by that name (`XsltPattern.getParentNames`); a path with a descendant step tests the
predicates of its last step before a `PathSearch` is allocated; `XsltState.forTemplateCall` is kept per state,
`_filterSlots` allocates nothing when it drops nothing, `withCurrentRule` keeps an unchanged state and the built-in
rule's context is derived in one step (Svefaktura allocates 27.4 instead of 40.5 MB per round). The gap table measured
again with these changes (report `docs/benchmarks/2026-12-05-s62-gap-table.md`): 8 of the 11 XSLTs are now faster on
phoxtrot (factors 0.65 to 0.85); Svefaktura 1.06, ZATCA 1.07 and EN 16931 CII 1.0.0 1.21 remain. The whole benchmark on
`8ea2054` with warm-up: 0.69 of Saxon's time, Saxon more than 5 % faster on 109 XSLTs (before 221). Gates (2026-12-05, all S62 changes and the lazy
declaration map of `XdmToDom`): `mvn install -Pconformance` green, QT3 0 fails, XSLT30 7 fails (`base-uri-052`,
`collection-006`, `copy-1221`, `document-2401`, `document-2402`, `unparsed-text-2002`, `unparsed-text-2003`), the same 7
with `-Dxslt30.writeTo=true`, xsd 256, native 5 / 4. Task 7 (2026-12-05): the findings are
isolated in the benchmark group `schematron` (`SchematronWorkload`, four cases) and have their own items S63 to S66,
each with its `compare.sh` result in both orders. Gates again on `c9edcdc` (S66, second step): the same results by
name. Task 8 (2026-12-05, report `docs/benchmarks/2026-12-05-phive-rules-0.5.2.md`): the whole benchmark with the released
0.5.2 and the warm-up: 0.67 of Saxon's time (585 XSLTs), Saxon more than 5 % faster on 74 XSLTs (original run: 221);
176 of the 221 are no longer faster on Saxon and are listed for phive-rules to switch, 45 still are (22 of them below
1 ms per round), 29 are newly above the threshold (most of them close to it, 12 below 1 ms). The largest remaining
gaps: FACTUR-X 2.5.2 MINIMUM (2.07, 1.9 against 0.9 ms), EN 16931 CII 1.1.0 (1.83), PINT JP NTR 1.1.1 (1.64), PINT MY
1.3.1 self-billing (1.61). Of the remaining gaps only the newest versions of a VES count (2026-12-05: the older
versions do not matter); PINT MY 1.3.1 self-billing and Peppol ViDA TDD 1.1 were profiled (standalone JAXP
harness, `DOMResult` as ph-schematron, 2 s rounds, Saxon and phoxtrot in turn). ViDA 1.53 (Saxon 3.0 ms, phoxtrot
4.6 ms over 26 files), PINT MY 1.21 (2.6 against 3.2 ms over 13 files). Neither has a dominant expression: the time is
spread over pattern matching (`@*|node()` walks of the skeleton, rules by name), axis steps and the result conversion.
Two fixes: literal result elements with the same declarations share one map per compilation and `XdmToDom`/
`XdmSaxWriter` skip the declarations of a sibling sharing them (every `svrl:fired-rule` repeats the 12 namespaces of
the stylesheet, about 10 % of the ViDA samples), and a name test decides the node kind by a type check instead of two
megamorphic interface calls. ViDA 4.6 to 4.3 ms (1.42), PINT MY unchanged within the noise (1.2). XML parsing is
17 to 19 % of PINT MY on both processors.

The 221 XSLTs by rule family. The times are median rounds summed over the family; the last column is the largest
factor of a single XSLT.

| Family | XSLTs | Saxon | phoxtrot | Factor | Max. |
| ------ | ----: | ----: | -------: | -----: | ---: |
| FACTUR-X (ZUGFeRD) | 12 | 2,478 ms | 2,892 ms | 1.17 | 2.20 |
| CEN EN 16931 UBL (also in XRechnung, Serbia, TDD) | 7 | 380 ms | 446 ms | 1.18 | 1.69 |
| CEN EN 16931 CII (also in ZUGFeRD, XRechnung) | 18 | 246 ms | 307 ms | 1.24 | 1.69 |
| Peppol PINT | 21 | 125 ms | 169 ms | 1.35 | 1.71 |
| Peppol Logistics | 10 | 119 ms | 160 ms | 1.35 | 1.50 |
| EHF | 71 | 100 ms | 134 ms | 1.34 | 2.28 |
| Italy AGID | 13 | 206 ms | 236 ms | 1.15 | 1.26 |
| Peppol AUNZ/SG | 5 | 51 ms | 76 ms | 1.50 | 1.80 |
| Peppol tax data (TDD) | 11 | 46 ms | 65 ms | 1.43 | 2.17 |
| ZATCA | 2 | 58 ms | 77 ms | 1.32 | 1.47 |
| Others (Peppol BIS, XRechnung, France CTC, Svefaktura, SI, SETU, ...) | 51 | | | 1.07 to 1.53 | 1.77 |

The largest single gaps (path below `../phive-rules/<module>/src/main/resources`; the test files are those of the
VES in the module's `src/test/java/.../mock/CTestFiles.java`):

| Module | XSLT | VES | Files | Results | Saxon | phoxtrot |
| ------ | ---- | --- | ----: | ------: | ----: | -------: |
| zugferd | `external/schematron/2.1/FACTUR-X_EXTENDED.xslt` | `de.zugferd:extended:2.1` | 5 | 0 | 1,304 ms | 1,541 ms |
| zugferd | `external/schematron/2.1/FACTUR-X_EN16931.xslt` | `de.zugferd:en16931:2.1` | 12 | 0 | 844 ms | 933 ms |
| zugferd | `external/schematron/2.5/FACTUR-X_EXTENDED.xslt` | `de.zugferd:extended:2.5` | 12 | 0 | 136 ms | 197 ms |
| xrechnung | `external/schematron/1.3.2/ubl/xslt/EN16931-UBL-validation.xslt` | `de.xrechnung:ubl-invoice:2` | 12 | 1,042 | 317 ms | 361 ms |
| peppol-logistics | `external/schematron/logistics/1.3.1/xslt/PEPPOLBIS-T120.xslt` | `org.peppol.logistics:advanced-despatch-advice:1.4` | 12 | 0 | 55 ms | 79 ms |
| peppol-pint | `external/schematron/pint-ae/2026.3/billing/PINT-UBL-validation-preprocessed.xslt` | `org.peppol.pint.ae:invoice:2026.3` | 12 | 0 | 24 ms | 41 ms |
| zatca | `external/schematron/2.3.8/20210819_ZATCA_E-invoice_Validation_Rules.xsl` | `sa.zatca:ubl-invoice:2.3.8` | 12 | 0 | 31 ms | 46 ms |
| svefaktura | `external/schemas/1.0/svenfaktura-1.0-sch.xslt` | `se.sfti:svefaktura:1` | 5 | 7 | 26 ms | 40 ms |
| en16931 | `external/schematron/1.0.0/cii/xslt/EN16931-CII-validation.xslt` | `eu.cen.en16931:cii:1` | 12 | 7 | 32 ms | 43 ms |
| peppol | `external/schematron/peppol-aunz/1.0.11/xslt/AUNZ-PEPPOL-validation.xslt` | `eu.peppol.bis3.aunz.ubl:invoice:1.0.11` | 12 | 0 | 21 ms | 31 ms |
| ehf | `external/schematron/2023-02/xslt/order-agreement-3.0/EHF-ORDER-AGREEMENT-3.0.xslt` | `no.ehf.g3:order-agreement:3.0.3` | 1 | 0 | 2.6 ms | 6.0 ms |

Tasks:

1. **Confirm the gaps.** Measure the XSLTs of the table above standalone (XSLT and test files, no phive). Use
   several forks and both orders, with the ph-schematron prebuilt XSLT path on both processors (e.g. a scenario in
   ph-schematron's `BenchmarkSaxonVsPhoxtrot`). Drop what does not hold. The real XSLTs and files cannot become
   workloads of `phoxtrot-xslt-benchmark`, whose inputs are generated (`BenchData`). Every finding is isolated into
   such a workload in tasks 2 to 6.
2. **FACTUR-X 2.1 EXTENDED and EN16931** (the largest absolute gap, about 410 ms per round). Profile with JFR and find
   the expressions that dominate. phive-rules knows one expensive rule there: `BR-FXEXT-08`, rewritten for
   performance in its locally patched `2.5.2-ph1` VES (`phive-rules-zugferd/src/test/resources/external/rule-source/2.5.2-ph1/FACTUR-X_EXTENDED.sch`).
   Check whether the gap is in this rule, by comparing 2.1, 2.5 and 2.5.2-ph1 (all in the same module).
3. **CEN EN 16931 UBL and CII.** These rules run in most phive-rules VES (EN 16931 itself, and as a layer of XRechnung,
   ZUGFeRD, Peppol BIS and many CIUS), so a gain there counts many times. The XRechnung 1.3.2 UBL case produces 1,042
   failed asserts over 12 files. Check separately the cost of failed asserts (SVRL output, the location path of the
   `schematron-select-full-path` mode) and that of valid files.
4. **PINT, Peppol Logistics, AUNZ/SG, TDD and ZATCA** (factors 1.3 to 2.2 on mid-sized XSLTs). Profile one of each and
   look for shared patterns before fixing anything individually.
5. **Small XSLTs (EHF, 71 XSLTs, up to 2.28 times; most of them only a few ms per round).** Check whether the gap is a
   fixed cost per transformation, by comparing an empty run of the stylesheet with a full one. Possible fixed costs
   are global variables, the start-up of a run and the thread hand-off.
6. **The rest** (Italy AGID, XRechnung national rules, France CTC, Svefaktura, SI, SETU, CIUS-RO, ISDOC, OIOUBL).
   Measure them again after tasks 2 to 5, then analyse what remains.
7. **Per finding**, as usual: a generated workload with a check against a value computed in Java, the fix, the gates
   (QT3, XSLT30 and `-Dxslt30.writeTo=true` fail lists unchanged by name), and `compare.sh` in both orders. Each
   finding gets its own item here (S63 and following).
8. **Run the phive-rules benchmark again** with the next phoxtrot release (copy the harness into the phive-rules
   modules, see its Javadoc). Report which XSLTs are no longer faster on Saxon, so that phive-rules can switch them to
   phoxtrot.

### S63 - The pattern `/` and rules that name no element or attribute (from S62)

Status: done (2026-12-05, `cd05fc2`, `de23ffa`, `4a94bf7`). The ISO Schematron skeleton applies every pattern mode to
the document node, and the built-in rules and the `@*|node()` rule of each mode walk the whole tree. Every node was
tested against the pattern `/` with a general path search, and against all rules of the mode that name no element or
attribute. Fixes: `/` is matched by `PatternMatcher.DirectPath`; `Mode` keeps those rules also by the node kinds
their patterns can match; less allocation per template invocation (`XsltState.forTemplateCall` kept, `_filterSlots`
and `withCurrentRule` without allocation for an unchanged state). Workload `schematron`/`skeleton` (200 lines), median
of 5 iterations, `compare.sh` 0.5.1 (`eccbae2`) against `2e9f4f3`: 2.09 to 1.56 ms (0.75; other order 1.36), 6.5 to
3.5 MB per run.

### S64 - Code list checks as one general comparison (from S62)

Status: done (2026-12-05, `8ea2054`). `some $c in $list satisfies $c = @code` bound every code and evaluated `@code`
per code; `XPathEvaluator.QuantifiedNode` evaluates it as one general comparison (`E op $c` as one comparison per
item, so that errors come from the same pair). Workload `schematron`/`codelist` (lists of about 150 codes):
1.49 to 1.01 ms (0.68; other order 1.42), 5.2 to 2.3 MB per run.

### S65 - Rules for the children of a named parent (from S62)

Status: done (2026-12-05, `4a94bf7`). Rules such as `/ubl:OrderResponse/cac:X/*` (the unknown element checks, 208 of
them in the EHF order agreement) name no element, so every element was tested against all of them. `Mode` keeps them
by the parent name (`XsltPattern.getParentNames`, `Mode.getParentRuleIndexes`). Workload `schematron`/`parent` (60
rules `x{i}/*` and 60 rules `x{i}/@*` for parents the document does not contain, besides the real ones): 5.93 to
0.53 ms (0.09; other order 10.6).

### S66 - Rules with a descendant step (from S62)

Status: done (2026-12-05, `4a94bf7`). Patterns such as `cac:X//*[cbc:Y]` (ISDOC) cannot be matched along the parents;
every candidate allocated a `PathSearch`. The predicates of the last step are now tested first
(`PatternMatcher.LastStepPredicates`). Workload `schematron`/`descendant` (60 rules `x{i}//*[@y]` for names the
document does not contain, besides the real ones): 7.80 to 3.15 ms (0.40; other order 2.33), 44 to 23 MB per run.
Second step (`c9edcdc`): the pre-test shares one context with the candidate as focus and current item for all paths of
the union (`DynamicContext.withFocusAndCurrentItem`), the context of the path search is only created after it passed,
a focus-free boolean predicate is tested by its effective boolean value (early exit), and a single attribute or child
step without predicates from the context item (`[@y]` written as a path, `exists(@y)`) is answered without collecting
nodes (`XPathEvaluator._selectsFromNode`). `compare.sh` `2e9f4f3` against `c9edcdc`, both orders: 23.0 to 7.0 MB per
run (200 lines), 114 to 34.5 MB (1,000 lines), 17.4 to 13.9 ms and 17.0 to 13.5 ms (1,000 lines; 200 lines within the
noise of the runs). `parent` allocates 7 % less, `preceding-exists` 30 %; the `xpath` and `expr` groups allocate the
same, their times differ by order of the runs, not by engine.

## Suggestions from the S62 follow-up (2026-12-05)

### S67 - Benchmarks beyond the warm single-thread workloads

Status: proposed (2026-12-05). Every workload of `phoxtrot-xslt-benchmark` measures a warm JVM, one thread, documents
of up to 100,000 lines and the engine API with XDM input. The phive-rules benchmark (S62) showed that the cases that
decide in practice are elsewhere: the first calls after start-up, the DOM conversion of a JAXP host, many threads. The
first of the seven proposed benchmarks, generated workloads for the S62 findings, is the group `schematron` (S62 task
7). The other six, in the proposed order:

1. **I/O paths** (new group `io`). The same transformation (the `schematron` stylesheet `skeleton`, and `identity`)
   with every input and output a host can choose: bytes to `OutputStream`, `IXdmNode` to `principalSerialized ()`,
   JAXP `StreamSource`/`StreamResult`, `DOMSource`/`DOMResult`, `SAXResult`; plus `DomToXdm.convert` and `XdmToDom`
   alone. Check: all paths give the same serialised result. On EN 16931 CII the DOM conversion was about 11 % of a
   run (S62), so this is the closest to what ph-schematron and phive pay.
2. **Cold start** (new group `cold`, JMH `Mode.SingleShotTime`, no warm-up, 20 forks): compile plus the first run,
   and the first 10 and 100 runs (`batchSize`), for `identity`, the `schematron` cases and a compiled XPath. The S62
   gap table showed that about half of the original gaps came from the warm-up; phive validates many document types
   once each. Run it with and without the JDK 25 AOT cache of the Docker image (item 6).
3. **Concurrent throughput** (extend the group `small`, `Mode.Throughput`): 1, 2, 4, 8 and 16 threads (`-t`), the
   three `EThreading` modes, a tiny transformation (`identity` with 3 lines) and a medium one (`schematron`
   `skeleton` with 50 lines). Report per thread count; the result depends on the core count (the development machine
   has 4 performance and 6 efficiency cores), so a report names the machine.
4. **Large documents** (new sizes, `-Xmx8g`, `Mode.SingleShotTime` with 3 forks): 1 and 5 million lines (10 and 50
   million elements) for `parse`, `xpath`/`rules`, `xslt`/`identity` and `schematron`/`skeleton`, with
   `gc.alloc.rate.norm`. Check that time and allocation per line stay constant across sizes; a growing ratio is a
   superlinear path (as `xsl:number` was).
5. **Memory and compile time of compiled stylesheets** (in `phoxtrot-xdm-memory-benchmark`, JOL): the retained heap
   of an `XsltExecutable` and its compile time for generated Schematron stylesheets of 100, 1,000 and 5,000 rules
   (the shape of the `schematron` group), and of a `CompiledXPath`. phive keeps several hundred compiled XSLTs in
   memory; nothing measures their size today.
6. **JDK 25** as an option of `compare.sh` (e.g. `BENCH_JAVA_VERSION=25`, default 21) and a full run of all groups on
   JDK 21 and 25 with the same commit. Only for benchmarks: the gates stay on JDK 21.

Per item: the workload with its check against a value computed in Java, the case IDs in
`EWorkloadGroup.getAllCaseIDs` and the `@Param` lists, a README row in `phoxtrot-xslt-benchmark`, a first report in
`docs/benchmarks/`. Findings become their own items.

### S68 - Explain: show how phoxtrot compiled an expression or a stylesheet

Status: done (2026-12-05, `3849ae2`, `dbf2a9e`), version 0.6.0-SNAPSHOT. Implemented as planned, with these
decisions: the explain methods are `AbstractCompiledExpr.explainContent` (one override per compiled node class,
depth-limited through `ExplainContext`), `XsltPattern.explain`/`CompiledXsltPattern.explain`, `Mode.explain` (read
from the built rule index) and `CompiledStylesheet.explain`; the public entry points are `CompiledXPath.explain ()`,
`XsltExecutable.explain ()` (a default method that throws for other implementations) and `XPathExpr.explain`, the
model is `ExplainNode` (public, `getAsText`, `getAsXml`), and `ExprPrinter` (package `ast`, internal) prints the
expressions back. The run-time decisions are computed again from the static context (`_getPredicateEvaluation`, the
static part of the position range split out as `_isPositionRangePredicate`, the memo plan through its plan creator,
the function through `FunctionLibrary.getFunction`); only the resolution cache of a call site can be filled by the
plan creator, with the value every evaluation fills it with, which the plan allowed for no cache: the text above is
corrected by this. Follow-up (2026-12-05): template bodies (closures, `CompiledInstruction`, without a tree to walk) are
explained from their expressions, collected while the body compiles, but only with the new
`XsltCompileOptions.setExplainBodies (true)` (default off, so that the rule "no explain data kept per compilation"
holds for every other compilation; the CLI `xslt explain` sets it): per template rule, named template and function
that is not pure, grouped by the instruction or literal result element; the streamability verdicts of `StreamVerdicts`
with the streaming claim (CLI `--streamed`). Tests: `ExplainTest` and
`XPathEvaluatorPropertyTest.testPrintedExpressionMeansTheSame`/`testExplainChangesNothing` (xpath),
`XsltExplainTest` (xslt, with the property that an explained stylesheet gives the results of one never explained),
CLI tests. The benchmark switch `-Dphoxtrot.bench.explain=true` found a crash for functions whose body expressions are
not kept (fixed in `dbf2a9e`).

Measured (2026-12-05, `compare.sh phoxtrot-parent-pom-0.5.2 dbf2a9e -prof gc`, groups xslt, xpath, expr, filter,
recursion, schematron, small, number and compile, 92 cases, JDK 21): without explain, the geometric mean of the
time ratio new/0.5.2 is 0.96 (0.99 with the order of the two commits reversed), with `-Dphoxtrot.bench.explain=true`
(every workload explains its compiled stylesheet or expression once before the measurement) 0.96; the geometric mean
of `gc.alloc.rate.norm` is 1.003 and 0.997. No time is lost either way. The single cases that differ by more than
10 % move in both directions and in the reversed run too; the four cases whose allocation moved with explain
(`call-inline`, recursion `sort`, schematron `parent`, `string-attr-var`) were rerun twice with and without explain:
their allocation per operation jumps between two values from one JVM fork to the next with and without explain
(e.g. `call-inline` 4.72 or 5.04 MB, `sort` 1.32 or 1.46 GB, both seen in either setting), which is the JIT, not explain.

Proposed (2026-12-05), after the 0.5.2 release. Saxon's `-explain` prints the expression tree after
optimisation. phoxtrot makes most of its decisions when it compiles (the node classes of `XPathEvaluator`, the rule
index of `Mode`, `PatternMatcher.DirectPath`, `FunctionPurity`), but they are invisible: whether a rule uses the index,
whether a pattern has a direct matcher, whether a quantifier runs as one comparison, whether a function is pure. The
guidelines (`docs/PERFORMANCE-GUIDELINES.md`) tell a stylesheet author what to write; explain would show whether it
worked.

Requirement: no cost at run time. Explain reads what compilation already stored and adds nothing to the evaluation
paths:

- No new field on a run-time path and no flag tested during a run. Every explain method is a separate virtual method
  (`AbstractCompiledExpr.explain (ExplainBuilder)`, `CompiledXsltPattern`, `Mode`, the instruction classes), never
  called by evaluation, so it changes neither the inlining of `evaluate` nor the size of the objects.
- A decision that is made at run time and not stored (the resolution of a function call site, the memo plan of a
  call, the position range of a predicate) is computed again by the explain method from the static context and the
  compiled node, without writing to the caches of the run. Where that is not possible, explain says "decided at run
  time" instead of adding a field to record it.
- No explain data is kept per compilation. The source text of each XPath expression is already kept
  (`CompiledXPath.getSource`, the XSLT `XPathExpr`); the AST is printed back by a new `ExprPrinter` (there is none
  today), used only by explain.
- Gate: `compare.sh` over all groups before and after shows no difference beyond noise, and the retained heap of a
  compiled stylesheet (S67 item 5) is unchanged.

Content:

1. **XPath** (`CompiledXPath.explain ()`): the compiled node tree, one line per node with its kind and its decisions:
   early exit, depth-first existence, the name of the name index check, focus-independent and candidate predicates,
   position ranges, the quantified comparison, `CallMemo` eligibility, a run-independent call, literal sequences
   built once, slot or name lookup of each variable.
2. **Patterns**: per union path the matcher (direct path, search, the last-step pre-test), the final names, the parent
   names and the node kinds.
3. **Modes**: the rules in precedence order with priority, import precedence and the index bucket they are in (by
   name, by parent, by node kind, unindexed), so that a rule that is tested against every node is visible.
4. **Stylesheet**: per function its purity and run independence, per variable whether it is invariant, constant or
   run-independent, per key whether its index is built from the name index, whether the principal result can be
   written while it is built, and the streamability verdicts when the claim is on.
5. **Output**: a model of nodes with name, attributes and children (`ExplainNode`), written as indented text or as
   XML. Public API `CompiledXPath.explain ()` and `XsltExecutable.explain ()`; CLI `xpath explain` and
   `xslt explain`. New public types, so the version after 0.5.2 becomes 0.6.0.
6. **Tests**: expected explain output for small stylesheets covering each decision, and a property test that a
   stylesheet run after `explain ()` gives the same result as one without (explain must not change state that a run
   reads).

Out of scope for the first version: run-time counters (rule hits, memo hits and misses). They would need counting on
the hot paths and belong behind the trace listener (`IXsltTraceListener`), which already costs nothing when it is
null.

## Suggestions from the close of S62 (2026-12-05)

### S69 - Faster rule matching and path evaluation

Status: done (2026-12-06): steps 1 to 3, 4a, 5 and 6 implemented, step 4 dropped, step 7 measured (see below); the
next larger option is S70. Benchmark case `schematron`/`samepath` added (`a8844bb`). Steps 1 to 3 done
(`c89af1a`): `compare.sh a8844bb c89af1a` with 3 forks in both orders, `samepath` 1.10 to 1.00 ms and 0.99 to 0.98 ms
(0.91 and 1.00), `skeleton` 2.08 to 1.61 ms and 1.66 to 1.60 ms, 4 to 6 % less allocation for both; single forks
differed by up to 20 % between the orders, so the gain is small and close to the noise. Gates on `c89af1a`: QT3 0 fails, XSLT30 the 7 known fails by name, xsd native 5 / 4. A JFR profile of
`samepath` after the three steps: `DirectPath.match` 17 % of the samples, of which the predicate comparisons
(`normalize-space(@rate) = 'R1'` through `XPathOperators.generalCompare`/`AtomicComparator`, 13 % in all) are most;
the structural test is only a small part, so step 4 promises little and moves behind the new step 4a. The step
union of `xsl:apply-templates select="@*|*|comment()|processing-instruction()"` (`_evalStepUnion`) is 12 %.

Step 4a done (`f31bf10`): `compare.sh c89af1a f31bf10 -f 2` (schematron and xpath groups) in both orders. The
allocation is the steady signal: `xpath`/`rules` and `rules-absolute` (1,000 and 10,000 lines) 20 % less, `schematron`/
`parent` 7 to 19 % less, `samepath` 6 % less; the times went the same way in the second order (`rules` 0.86/0.82,
`samepath` 0.77) but the runs of this machine differed by up to 50 % in workloads the change does not touch (`regex`,
`descendant`), so single figures are not reliable. Gates on `f31bf10`: QT3 0 fails, XSLT30 the 7 known fails by name, xsd native 5 / 4.

Step 5 done (`077893a`): `compare.sh 8dddf28 077893a -f 2` in both orders, `samepath` 0.94 and 0.94, `codelist`
0.94 and 0.93, the other cases within the noise. Step 6 done (`fd0ba2e`), as a mask of node kinds per step union
instead of specialised axis loops (child name steps already take `collectNamedChildren`; the profile showed the
step union of the skeleton's `@*|*|comment()|processing-instruction()`, which tested every whitespace text node
against three node tests): `compare.sh 077893a fd0ba2e -f 2` in both orders, `skeleton` 0.85 and 0.88, `parent` 0.84
and 0.88, `codelist` 0.89 and 0.94, `descendant` 0.97, `samepath` within the noise. Step 4 not done: after the other
steps the structural test of the direct paths is a few percent of `samepath` (`DirectPath.match` lines of the steps
about 7 % self time with the predicates), less in real rule sets, and sharing it would change the rule search for
every rule. The profiles of `skeleton` and `samepath` are now flat (the instruction loop of `SequenceConstructor`,
step counting, context creation); what is left needs a design of its own (step 7). Gates on `fd0ba2e`: QT3 0 fails, XSLT30 the 7 known fails by name, xsd native 5 / 4.

Step 7, measured against Saxon (2026-12-05). Standalone JAXP harness (S62; 2 s rounds, `DOMResult` as
ph-schematron), mean of three rounds per processor, Saxon 13.1 / phoxtrot 0.6.0 / `fd0ba2e` in ms:

| XSLT | File input | DOM input (parsed once, as phive passes it) |
| ---- | ---------: | ------------------------------------------: |
| Peppol ViDA TDD 1.1 (26 files) | 2.87 / 4.41 / 4.30 | 2.45 / 3.47 / 3.39 |
| PINT MY self-billing 1.3.1 (13 files) | 2.55 / 3.15 / 3.12 | 2.82 / 2.48 / 2.45 |
| PINT JP NTR 1.1.1 | 5.20 / 2.89 / 2.84 | 7.50 / 2.39 / 2.32 |
| Peppol SG Billing 2026.6 | 4.12 / 4.56 / 4.59 | 12.18 / 3.86 / 3.80 |
| FACTUR-X 2.5.2 MINIMUM | 0.84 / 0.016 / 0.016 | 0.77 / 0.016 / 0.016 |

Through the phive harness (2 forks, 10 s warm-up, phoxtrot 0.6.0), the 15 XSLTs that the 0.5.2 benchmark had more
than 10 % faster on Saxon: Saxon is still more than 10 % faster only on EHF T17 2018-11 (0.09 against 0.105 ms),
Peppol AE TDD 1.0.4 (0.55 / 0.67) and SG Billing 2026.6 (2.90 / 3.24); PINT JP NTR (5.91 / 3.14), EN 16931 CII 1.1.0
(7.58 / 6.78), SI G-account 1.0.3 (0.73 / 0.38) and seven more are faster on phoxtrot, PINT MY 1.3.1 and ISDOC 6.0.2
within 7 %. The single-run figures of the whole benchmark (S62 task 8) were not reliable for these; phive-rules keeps
those 12 on phoxtrot. Of the XSLTs measured, only ViDA keeps a clear gap (1.38 to 1.50); what is left in its profile
is the general cost of the instruction loop, the context creation and the result conversion.

New step 4a, before 4: **general comparisons of a string with a string literal.** A general comparison `=`/`!=`
of a static call of a built-in that returns `xs:string` (`normalize-space`, `string`, `upper-case`, `lower-case`,
`concat`, `substring`, ...; resolved to the default implementation) or of an attribute or child of untyped value
with a string literal (or a sequence of string literals) can be decided under the codepoint collation by comparing
strings, without the atomisation into a sequence and the generic pair loop; anything else (typed nodes, XPath 1.0
compatibility mode, another default collation) keeps the generic comparison. Differential property against the same
comparison with the literal wrapped in a function that defeats the shape.

After S62 to S66, the Schematron XSLTs that still run faster on Saxon (PINT MY 1.3.1
self-billing 1.2, Peppol ViDA TDD 1.1 1.42) have no dominant expression: the profiles spread the time over finding the
template rule (`Engine._findRule`, `CompiledXsltPattern._matchesUnionPaths`, `PatternMatcher.DirectPath.match`, about
15 to 25 % of the samples), axis steps (`XPathEvaluator._collectAxisCandidates`, `AxisNavigator.collect`,
`_evalStepUnion` for `@*|node()`) and the name tests below both (`NodeTestMatcher.matches`, the hottest self frame).
The ISO Schematron skeleton walks every node of the document once per pattern mode (`@*|node()` rule), so every node
goes through `_findRule` several times per run, and most of the rules a node meets test the same structure again.

The proposals below are ordered by expected gain per effort. Each is a separate step, as in S62 task 7: a generated
workload in the `schematron` group (or a new case there) with its check against a value computed in Java, the change,
`compare.sh` in both orders, and the gates (QT3, XSLT30 and `-Dxslt30.writeTo=true` fail lists unchanged by name).
Every new fast path gets its line in the explanation (S68) and a differential property against a form that defeats
it.

1. **Do not test the last step twice.** `_matchesUnionPaths` rejects a node with `_canLastStepSelect` and then
   `DirectPath.match` tests the same last step (kind and node test) again with `_canAxisSelect`. Start the direct
   match at the parent when the pre-test passed. Small, safe, every match.
2. **Node kind by type check in the pattern matcher.** `_canAxisSelect` calls `getKind ()` on every node of every
   step (an interface method over all node classes, megamorphic), as `NodeTestMatcher.matches` did before `35496b1`.
   Decide the axis condition and the kind with type checks on the engine's own node classes, falling back to
   `getKind ()` for other `IXdmNode` implementations. The same for `AxisNavigator` and the step union.
3. **Predicates of a direct path by their effective boolean value.** `DirectPath.match` evaluates every predicate to a
   sequence (to see whether it is a number) and allocates a focus context per predicate and node
   (`withFocus (aCur, 1, 1)`). A predicate that `ExprWalker.isFocusFreeBoolean` accepts can never be a number:
   evaluate it with `evaluateEffectiveBooleanValue` (early exit, no sequence), as `LastStepPredicates` already does,
   and create the focus context once per step. Schematron rule contexts such as
   `cac:TaxCategory[normalize-space(cbc:ID) = 'SA'][cac:TaxScheme/...]` are this shape.
4. **Share the structural test of rules with the same path.** Schematron rule sets often have many rules for one
   element with the same steps and different predicates (PINT MY: 7 rules
   `/*/cac:TaxTotal/cac:TaxSubtotal/cac:TaxCategory[...]`, ViDA: up to 13 rules for `cbc:ID` under different parents).
   Each walks the same ancestors again. At `Mode.sortRules`, group the direct paths of a mode by their steps without
   predicates (axis and node test per step); in `_findRule` decide the structure once per node and group, and test only
   the predicates per rule. The result of the structure may only be kept within one `_findRule` call (no run cache:
   it depends on nothing but the node and the steps, so it is not wrong to keep it longer, but a per-node map would
   cost more than it saves).
5. **One candidate list per name.** `_findRule` looks up three lists per node (`getNamedRuleIndexes`,
   `getUnnamedRuleIndexes`, `getParentRuleIndexes`, each a hash lookup by `XdmQName`) and merges them per call. Build
   the merged list per element or attribute name at `sortRules` (named rules plus the rules by node kind; the rules by
   parent name stay a separate small list, as they depend on the parent), and look it up by the identity of the name
   (`XdmQName` instances are shared per document) with an equality lookup as fallback. A name with only the catch-all
   rules then gets a constant list.
6. **Axis steps without the lambda.** `_collectAxisCandidates` passes the node test as a lambda
   (`x -> NodeTestMatcher.matches (aTest, x, ePrincipal)`) to `AxisNavigator.collect`, which calls it per node through
   a megamorphic `Predicate`. Specialise the common axes (child, attribute, descendant) for a name test and for
   `node()`/`*`: a loop over the children or attributes with the type check and an identity compare of the interned
   local name.
7. **Measure what is left against Saxon.** After 1 to 6, measure PINT MY and ViDA again with the standalone JAXP
   harness (S62) and the whole phive-rules benchmark, and profile what remains before proposing more. Larger
   options that need a design of their own: a decision tree per mode over the element name and the parent name
   (compiled rule dispatch), and keeping the node kind in a field of `AbstractXdmNode` (memory per node, measure with
   `phoxtrot-xdm-memory-benchmark` first).

Workloads: the `schematron` group already has `skeleton`, `codelist`, `parent` and `descendant`. Steps 1 to 5 need a
new case `samepath` (many rules with the same steps and different predicates, a document where most nodes reach the
catch-all rule); step 6 is covered by the `xpath` and `expr` groups.

### S70 - Integer name codes for name tests

Status: closed (2026-12-06), not implemented. Option 1 was built (`XdmQName` as a final class with a name code from
a global pool capped at 2^20 codes, assigned by `getInterned ()`, compared in `equals` when both names have one; all
tests green) and measured with the standalone harness and DOM input: ViDA 3.37 against 3.36 ms, PINT MY within the
noise. A profile with `-XX:+UnlockDiagnosticVMOptions -XX:+DebugNonSafepoints` showed `XdmQName.equals` at 0.9 %
of the samples: the 14 % below came from a profile without these options, which attributes the time of inlined
code to the wrong frames. The same profile put 6.2 % on the declaration loop of `XdmToDom._createElement`, which a
counter showed to run once per document (the S62 shortcut skips it for every other element), so line-level
profiles of ViDA are not reliable enough to choose micro-optimisations. The change was reverted. Lesson for the
profiles in these suggestions: always record with `DebugNonSafepoints` (as the benchmark README does) and confirm a
hot spot with a counter or a microbenchmark before building on it.

The original proposal: after S69, the profile of Peppol ViDA TDD 1.1 (the only measured phive-rules XSLT that
is still clearly faster on Saxon, 1.38 with DOM input) has `XdmQName.equals` at 14 % of the samples, nearly all from
name tests: the ancestor steps of direct pattern paths (`PatternMatcher.DirectPath.match`, the many rules per element
name with different parent paths of a Schematron rule set), axis steps with a name test and the rule index lookup.
Equal names are decided by identity (interned strings), but most tests compare different names, which reads the hash
codes of both local names (`XdmQName.equals`, line of the hash comparison). Saxon compares integer name codes.

Proposal: give every interned name an integer code from one global, thread-safe name pool, and compare codes where
both names carry one. `XdmQName` is a public record (`phoxtrot-xdm`), so a code cannot be an extra component without
an API change; options, to be measured first:

1. Turn `XdmQName` into a final class with the same constructors, accessors (`namespaceUri ()`, `localName ()`,
   `prefix ()`), `equals`/`hashCode` and a private code field set by `getInterned ()` (source compatible except for
   record patterns, which are unlikely in user code; check the dependants ph-schematron, ph-sch2java, XMLPerm).
2. Keep the record and let `NodeTest` and the tree builders hold the code next to the name (the node classes would
   need a field: memory per node, measure with `phoxtrot-xdm-memory-benchmark`).

Workload: a `schematron` case with many rules per element name and different parent paths (the ViDA shape); check
the gain on ViDA with the standalone harness and DOM input.

## Suggestions from schopti (2026-12-07)

### S71 - General comparison with a large sequence of strings as a hash lookup

Status: done (2026-12-07), with two changes. phoxtrot already had a hash index of long sequences for `=`
(`XPathOperators`, 64 items or more, by sequence identity in the run cache), but it answered only one typed atomic
value, never an untyped node such as `@currencyID`, an untyped value or several values, and the S64 form `E = $c`
compared item by item. Now the index also answers strings, untyped values and untyped nodes (any number) against a
sequence of only `xs:string` and `xs:untypedAtomic` values (`getIndexedEquality`, index kind 3), and
`QuantifiedNode` asks it for `E = $v`; it answers only where no pair of atoms can raise an error (an atomisation
error gives no index), so the order of the pairs does not matter. Changes against the proposal: the threshold stays
64 (the existing one, not measured again for 16 to 63), and a sequence is indexed on its second comparison in a run
(a bounded ring of 64 sequences seen once), so a sequence built anew per comparison is no longer indexed and kept
for the rest of the run (it was, for one typed probe). A general `=` with 64 or more string literals uses a hash set
built at compile time. Tests: `EqualityIndexTest`, `XPathEvaluatorPropertyTest.testLiteralStringComparison` (a list
of 74 literals). Workload `schematron`/`codelist` (lists of about 150 codes, already above the threshold),
`compare.sh 488c3d1 22aac20`: 1.096 to 0.773 ms (0.71); other order 0.796 against 1.847 ms; `skeleton` (no long
lists) 0.91 and 1.43, the order of the runs. Not measured on the Peppol BIS Billing pipeline.

Found by the Schematron optimiser schopti (`~/svn-philip/dev/sch-optimize`, rule `codelist-map`).

After S64, `some $c in $ISO4217 satisfies @currencyID = $c` is one general comparison, but the comparison still walks
the sequence: with Peppol BIS Billing 2026.11 on a 10,000-line invoice, `PEPPOL-EN16931-CL007` (20,013 evaluations
against the 180 ISO 4217 codes) is the most expensive test (24.6 ms of 151 ms expression time in the schopti
profiler). schopti rewrites such checks to `map:contains ($m, string ($x))` with
`$m := map:merge (for $c in $ISO4217 return map:entry ($c, true ()))` as a global variable. Measured on the whole
pipeline (ISO skeleton, 10,000 lines, best of 3 runs): phoxtrot +5.1 % / +5.3 % in two runs with all Peppol code
lists rewritten (and +9 to +15 % in an earlier hand-made variant without the other schopti rewrites); Saxon HE shows
no difference (within +-2 %), so Saxon apparently does something equivalent already (not verified in the Saxon
sources).

Proposal: when one operand of a general comparison `=` is a sequence of strings (or untyped atomics) that does not
depend on the focus - typically a global variable, or `tokenize ('...', '\s')` of literals - and it is longer than a
threshold (say 16), build a hash set of its string values once (per variable value, i.e. per evaluation of the
global variable) and look up the string values of the other operand. Only valid where the comparison is a string
comparison with the codepoint collation: both sides strings or untyped atomics (untyped atomics are cast to
`xs:string` against strings); fall back to the existing loop for any other type, so type errors still come from the
same pairs. The same set serves `$c = X` and `X = $seq`.

Workload: the `schematron`/`codelist` case of S64 with 180 instead of 150 codes; check that nothing changes for
short lists.

### S72 - Warn about XPath 3.0/3.1 constructs in an XSLT 2.0 stylesheet

Status: done (2026-12-07), with a listener instead of a boolean switch alone. XPath:
`StaticContext.setXPath20WarningListener (IXPathLanguageWarningListener)` reports every construct as an
`XPathLanguageWarning` (error code, construct, expression, offset, line, column) after a successful parse,
`StaticContext.setXPath20Strict (true)` raises XPST0003 (syntax) or XPST0017 (function) at the first one. Checked:
`!`, `||`, `let`, `=>` (in the parser, before it becomes a plain call), inline functions, named function references,
dynamic calls, argument placeholders, map and array constructors, lookups, `Q{uri}local`, function/map/array tests,
`namespace-node()`, the XSLT 3.0 pattern forms (predicate patterns, a variable or a function other than `id#1`/`key#2`
at the start, axes other than child and attribute, parentheses, `union`, `intersect`, `except`), and every call of
an `fn` function that F&O 1.0 (second edition) and XSLT 2.0 do not define with that arity, and of any `math:`,
`map:` or `array:` function (`XPath20Functions`, a fixed table; the arity is that of the call, so `=>` counts the
base). XSLT: `XsltCompileOptions.setWarnOnNewerLanguage (true)` with the new
`XsltCompileOptions.setCompileWarningListener (IXsltCompileWarningListener)` reports them as `XsltCompileWarning`
with module, line and column of the element, for expressions, AVTs, patterns and sequence types of elements whose
effective version is at least 2.0 and below 3.0. Not checked: static expressions (`use-when`, static variables,
shadow attributes), `xsl:evaluate`, nested `fn:transform`, and XSLT 3.0 instructions and attributes (only XPath).
No JAXP attribute and no CLI option yet. Tests: `XPath20CheckTest`, `WarnOnNewerLanguageTest`.

Found by the Schematron optimiser schopti (`~/svn-philip/dev/sch-optimize`).

A stylesheet with `version="2.0"` promises XPath 2.0. phoxtrot (like Saxon HE) processes it as XSLT 3.0 with XPath
3.1, which is conformant (XSLT 3.0 section 3.9; `XslElement.isXslt10Version` treats everything from 2.0 as 3.0), so
map functions, `!`, `||`, `let`, `=>`, inline functions, map and array constructors and the lookup operator are
silently accepted there. The stylesheet then fails on a real XSLT 2.0 processor, and nobody notices while only XSLT
3.0 processors are used.

Seen in practice: schopti rewrote code list checks of Peppol BIS Billing 2026.11 (`queryBinding="xslt2"`, so the ISO
skeleton generates `version="2.0"`) to `map:contains`. The verification on Saxon HE 12 and phoxtrot passed, but the
result was no longer a valid XSLT 2.0 Schematron. schopti now checks its rewrites itself on the phoxtrot AST, but the
AST cannot see everything: `=>` is resolved into a plain function call, and the functions that XPath 3.0/3.1 added to
`fn` (`parse-json`, `sort`, `string-join` with one argument, ...) look like any other call.

Proposal: an opt-in compile option (e.g. `XsltCompileOptions.setWarnOnNewerLanguage (true)`, off by default) that
reports a warning, with location, for every XPath 3.0/3.1 construct and every function that is not in the XPath 2.0
function library, in an element whose effective version is 2.0 (and below 3.0). The same as an option of
`XPathParser` / `StaticContext` (XPath language level 2.0: warn or raise XPST0003/XPST0017), so that a caller that
only parses expressions (schopti, ph-schematron's pure engine with `queryBinding="xslt2"`) can check them; the parser
is the only place that still knows the syntax (`=>`, the arity of a call before resolution).

Workload: a version 2.0 stylesheet with one construct each; no warning for the same stylesheet with `version="3.0"`,
and no effect when the option is off.

## Suggestions from schotspot (2026-12-11)

Source: `../schotspot` (Schematron hotspot finder: end-to-end benchmark of the ISO skeleton and SchXslt2 on Saxon and
phoxtrot, and a per-expression profile per dispatch style). Its profiler (`ExpressionProfiler`) cannot measure the
real Schematron XSLT, so it compiles the rule contexts, lets and tests itself (`XsltPatternParser`, `XPathCompiler`,
global lets in a generated stylesheet) and emulates the dispatch of each style by hand. That emulation is the source
of most of its complexity and of all its documented limitations.

### S73 - Expression-level tracing: pattern matching, XPath evaluation and global variables

Status: done (2026-12-11), version 0.6.1-SNAPSHOT, with enter/leave pairs and a step delta in the leave calls.
`IXsltTraceListener.isTraceExpressions ()` (asked once per run) switches on `onPatternMatchEnter`/
`onPatternMatchLeave (template, item, bMatched, nSteps)` for every match attempt of a template rule pattern that the
engine really makes (the rule index leaves out rules that cannot match by node kind or name; an error while matching
counts as no match, as XSLT 3.0 section 5.5.4 says), `onExpressionEnter`/`onExpressionLeave (XsltTraceExpression,
nSteps)` for every evaluation of a stylesheet expression (`XsltTraceExpression`: element name, attribute name - also
for a default such as `child::node()`, `null` for a text value template -, source text, module, line, column; the
attribute name is passed at compile time) and `onGlobalVariableEnter`/`onGlobalVariableLeave (XsltTraceVariable,
nSteps)`. The steps are inclusive (executed instructions of the execution budget plus the XPath steps of the run), so
a listener gets the exclusive cost by subtracting the nested calls; a global variable is nested in the expression that
first reads it, a lazy local variable in the place that reads it. The XPath step count is coarse (it is counted in
function calls and loops, `count(//*)` is one step). Not reported: pattern predicates (part of the match), static
expressions, the expression built by `xsl:evaluate` (its `xpath` attribute is) and the predicates a streamed run tests
per record. Test: `XsltExpressionTraceTest`. Without the option the run pays one field read and null check per
expression evaluation (not measured with the benchmarks).

`IXsltTraceListener` reports templates, functions and (on request) instructions, but by its own Javadoc not pattern
matching and not XPath evaluation. Instruction tracing gets part of the way for Schematron (an assert becomes an
`xsl:choose`/`xsl:if` in the generated XSLT), but:
- the cost of matching rule contexts is invisible; on SchXslt2, where every rule of every pattern is matched per node,
  this is often the hotspot;
- a local variable evaluated lazily "may do its work after its leave call", so `sch:let` costs land elsewhere;
- a global variable (global and pattern lets) is evaluated lazily on first use and its cost is booked on whatever
  instruction first reads it.

Because of this schotspot emulates the dispatch: per pattern, first matching rule fires (ISO); one traversal, all
rules of all patterns per node, first match per pattern fires, later matches suppressed but evaluated, group rules
always fire (SchXslt2, derived from its `transpile.xsl`). It then needs a fidelity check (failed assert and successful
report IDs per document against a real pipeline) to show that the emulation behaves like the real thing, and it cannot
handle phases, pattern `@documents`, `@visit-each`, rule lets with element content, or the exact order between
`sch:pattern` and `sch:group`.

Proposal: opt-in callbacks on `IXsltTraceListener`, asked once per run like `isTraceInstructions ()` (e.g.
`isTraceExpressions ()`), so that a run without them pays nothing:
- `onPatternMatch (XsltTraceTemplate, IXdmItem, boolean bMatched)` for every match attempt of a template rule
  pattern, or enter/leave around it, so that the listener can measure time and steps;
- `onExpressionEnter` / `onExpressionLeave` for the XPath expressions of instructions, with the owning element (name,
  module, line, column), the attribute name (`test`, `select`, `match`, ...) and the source text of the expression;
- `onGlobalVariableEnter` / `onGlobalVariableLeave` (name, module, line, column) around the evaluation of a global
  variable or parameter.

The step count of the run (`DynamicContext.getStepCount ()`) at enter and leave would be useful as well, or a step
delta in the leave call: the listener has no `DynamicContext`, and steps are the deterministic cost measure (time is
distorted by the callbacks themselves).

The callbacks run synchronously on the worker thread, so a listener can also read the thread allocation counter
there.

Effect on schotspot: the profile would run the real compiled Schematron (ISO or SchXslt2 XSLT, generated by
ph-schematron) on phoxtrot. Fidelity would hold by construction, and the emulation, `ProfilingStylesheetBuilder` and
the limitations above would go away. ph-schematron already installs a phoxtrot trace listener on its transformer
(`PhoxtrotXsltProcessor.installTemplateTelemetry`), so the wiring exists. Mapping back to the Schematron is done in
schotspot: the skeleton and SchXslt2 copy the `context` and `test` texts verbatim into the generated XSLT; whether
text and position are enough to map them back must still be checked against real Schematrons (EN 16931, Peppol BIS,
XRechnung).

Workload: a stylesheet with several template rules in one mode, a global variable used by two templates and an
`xsl:if` per template; check that every match attempt is reported once (matched or not), that the global variable is
reported once with its cost outside the first user, and that results and timings without the option are unchanged.

### S74 - Public lexical QName resolution against a static context

Status: done (2026-12-11), version 0.6.1-SNAPSHOT. `StaticContext.resolveQName (String)` accepts `local` (no
namespace, like a variable name: neither default namespace applies), `prefix:local` (also the predeclared prefixes such
as `xml`) and `Q{uri}local` (URI read as the lexer does: whitespace collapsed, no `{`); FOCA0002 for an invalid
lexical form (as `fn:QName`), XPST0081 for an unbound prefix or one bound to the empty string. `CliHelper.parseName`
keeps its JAXP form `{uri}local` and delegates the rest (same messages; `xml:` names are now accepted without a static
context). `JaxpValueConverter.parseName` is unchanged: it has no static context and its Clark form takes the URI
literally. Tests: `StaticContextResolveQNameTest`, `CliHelperTest`.

schotspot resolves `sch:let/@name` against the namespaces of `sch:ns` with its own helper (`QNameHelper`: split at the
colon, `StaticContext.getNamespaceUri`). phoxtrot already has this logic twice, but not publicly:
`CliHelper.parseName (String, StaticContext)` (package-private in `phoxtrot-cli`; `local`, `prefix:local`,
`Q{uri}local`, `{uri}local`, with NCName checks) and `JaxpValueConverter.parseName (String)` (no prefixes).

Proposal: a public method in `phoxtrot-xpath`, e.g. `StaticContext.resolveQName (String sLexical)` or a static helper
next to `XdmQName`, that accepts `local`, `prefix:local` and `Q{uri}local`, checks the NCName parts and raises an error
for an undeclared prefix. `CliHelper` and `JaxpValueConverter` could use it as well.

Workload: none (API only); unit tests for the forms and the errors.

### S75 - Walk over the descendant-or-self nodes of a tree

Status: done (2026-12-11), version 0.6.1-SNAPSHOT. `IXdmNode.forEachDescendantOrSelf (boolean bIncludeAttributes,
Consumer <? super IXdmNode>)` (implemented once in `AbstractXdmNode`): pre-order document order, the attributes of a
node directly after it, no namespace nodes; an explicit stack of (parent, next index), no object per node; numbering and
name indexes are neither needed nor changed. The existing internal walks were left as they are (they visit elements
only and are faster as direct loops). Tests: `XdmDescendantOrSelfWalkTest` (including 100,000 levels),
`XdmDescendantOrSelfWalkPropertyTest` (against a reference walk and against `getOrder ()`/`getEndOrder ()` after
numbering).

schotspot collects all nodes that a rule context is matched against (document node, elements and, if needed,
attributes, in document order) with its own iterative stack over `getChildAtIndex`/`getAttributeAtIndex`. Similar
walks exist inside phoxtrot (`AbstractXdmDomNode` collects descendant elements iteratively, `assignDocumentOrder`
takes an element visitor but renumbers the tree).

Proposal: a public, iterative, read-only walk on `IXdmNode`, e.g.
`forEachDescendantOrSelf (boolean bIncludeAttributes, Consumer <? super IXdmNode>)` or an `Iterable`, in document order
and without changing the numbering.

Workload: none (API only); a property test against the `descendant-or-self::node()` axis (plus attributes) on
`XdmDocumentGenerator` trees.

## Suggestions from schopti (2026-12-15)

### S76 - Disjunctions of `self::` name tests and parent chains: dispatch by name, no sequences

Status: done (2026-12-15): steps 1 to 3 in one change (`948708a`), step 4 measured. Benchmark cases
`schematron`/`scope-rules` (v0), `scope-paths` (v2) and `scope-names` (v3) added (`88aacf3`; 68 paths under 30
names, every `note` reported). A JFR profile of `scope-paths` before the change confirmed the cause: `BinaryNode.evaluate`,
`getEbv` and `Atomizer.getEffectiveBooleanValue` 29 % of the samples, and the `self::`/`parent::` steps through
`_collectAxisCandidates` (`ListBuilder`, `Builder`, the node test lambda) 77 % of the allocation. Implemented:
`LogicalNode` (n-ary `and`/`or`, flattened iteratively, `tryEarlyEbv`), `FunctionCallNode.tryEarlyEbv` for
`not`/`boolean`/`exists`/`empty`, the dispatch of an `or` by the names of the context node and its parent (from
`MIN_DISPATCH_OPERANDS` = 4 operands with a `self::N`/`parent::N` name test, also as the first operand of an `and`),
and `self::`/`parent::` steps tested on their one node in `_selectsFromNode` (one focus for the predicates). The trie
over the parent names of step 3 was not built: the parent chains of one name are an `or` of `parent::N[...]` operands,
which the same dispatch covers from four chains on, and fewer chains cost one parent lookup each.

`compare.sh 88aacf3 948708a -f 2 -prof gc` (schematron and xpath groups) in both orders, ms per run and allocation:

| Case | 200 lines | 1,000 lines | Allocation |
| ---- | --------: | ----------: | ---------: |
| `scope-paths` | 2.75 to 0.45, 2.85 to 0.43 | 16.5 to 2.24, 21.2 to 1.95 | 0.09 |
| `scope-names` | 1.74 to 0.39, 1.68 to 0.41 | 8.57 to 3.02, 15.1 to 1.71 | 0.16 |
| `scope-rules` | 0.31 to 0.37, 0.36 to 0.36 | 1.60 to 1.95, 2.27 to 1.84 | 1.00 |

The other schematron and xpath cases allocate the same (`parent` within its spread) and their times moved by up to
20 % in both directions between the orders (noise of this machine). Step 4: after the change both predicate forms
allocate the same (941 KB at 200 lines against 652 KB for `scope-rules`) and run 0.39 to 0.45 ms against 0.31 to
0.36 ms for `scope-rules`, so they are within about 25 % of v0 but not yet as fast; a profile of `scope-paths` shows
the evaluation of the dispatched operands under the `not (...)` call (17 % of the samples) and the rule matching
(`DirectPath.match`, `_matchesUnionPaths`) as the largest parts, no single overhead. Gates on `948708a`: QT3 0 fails,
XSLT30 the 7 known fails by name, xsd native 5 / 4 (`-Dxslt30.writeTo=true` not run: no output path changed).

Found by the Schematron optimiser schopti (`../schopti`) on the shape of real scope checks (whitelists). A scope
check has one pattern with an empty rule per allowed absolute path and a last rule `//*` with
`assert test="false()"`, so every element that no earlier rule matched is reported. The same check can be written
as a single rule whose context lists the allowed paths in a predicate, which removes hundreds of template rules:

- v0 (the usual form): `<rule context="/r:Receipt/c:Line/b:ID"/>` ... (one empty rule per path), then `//*`
- v2: `<rule context="*[not((self::r:Receipt and not(parent::*)) or (self::b:ID and parent::r:Receipt[not(parent::*)]) or ...)]">`,
  one operand per allowed path
- v3: as v2, but the operands grouped by the element name:
  `*[not((self::b:ID and (parent::r:Receipt[not(parent::*)] or parent::c:Line[parent::r:Receipt[not(parent::*)]] or ...)) or (self::b:Name and (...)) or ...)]`

A path `/A/B/C` becomes `self::C and parent::B[parent::A[not(parent::*)]]`. All variants give the same failed
asserts on all documents (checked by schotspot).

Measured with schotspot 0.1.2-SNAPSHOT (`run --style iso,schxslt-xslt1 --no-profile --forks 2 --iterations 8`, phoxtrot
0.6.1, Saxon HE 13.1; the variants ran one after the other, not interleaved): schopti's test Schematron
`schopti-rules/src/test/resources/optimise/scope.sch` (68 allowed element paths, 32 element names, `queryBinding="xslt"`)
on its two test documents and a generated receipt with 5,000 lines (1.6 MB). Median time of one pass, change against
v0 (all significant, the 99 % confidence intervals do not overlap, except where noted):

| Variant | iso:saxon | iso:phoxtrot | schxslt-xslt1:saxon | schxslt-xslt1:phoxtrot |
| ------- | --------: | -----------: | ------------------: | ---------------------: |
| v0 empty rules + `//*` | 55.0 ms | 33.1 ms | 391 ms | 84.8 ms |
| v1 one rule with the union of the paths + `//*` | +11.9 % | +46.0 % | -16.1 % | +29.0 % |
| v2 `*[not(...)]`, operands in path order | +18.1 % | +223 % (107 ms) | -82.3 % | +6.8 % (not significant) |
| v3 `*[not(...)]`, operands grouped by name | -34.0 % (36.3 ms) | +64.1 % (54.2 ms) | -89.4 % | -38.2 % |

phoxtrot is the fastest processor for v0 (S69: rule index by name, direct paths), but the predicate forms lose that
advantage: on the ISO skeleton v3 takes 54.2 ms on phoxtrot against 36.3 ms on Saxon, and v2 107 ms against 65.0 ms.
For a Schematron optimiser this means the rewrite pays off on Saxon and SchXslt 1 but not on ISO/phoxtrot, so it
cannot be applied for mixed targets.

The cause, read from the code (`XPathEvaluator`, not profiled; confirm with a profile recorded with
`DebugNonSafepoints` or a counter first, see S70):

- `and` and `or` are a `BinaryNode` without `tryEarlyEbv`: `getEbv` calls `evaluate`, which returns a boolean
  sequence per operator, and `Atomizer.getEffectiveBooleanValue` reads it back. (Correction: `_bool` returns the
  shared `TRUE_SEQ`/`FALSE_SEQ`, so nothing is allocated; the cost is the extra calls and the read-back.) The parser
  nests a chain of n `or` operands into n binary nodes, so every element walks a recursion of up to 68 (v2) or 32
  (v3) levels.
- Nothing dispatches on the name: every operand tests `self::N` through a `PathNode` existence check
  (`_existsInPath`), in order, until one is true. For an allowed element that is about half of all operands; for
  the elements that are reported, all of them.
- Each `parent::X[...]` level of a chain evaluates its predicate with a new focus context (`withFocus`) and goes
  through the general step machinery, although the parent axis yields at most one node (position and size are 1).

Proposal, in steps like S69 (each with a workload, `compare.sh` in both orders and the gates; every new fast path
gets its line in the explanation of S68 and a differential property against a form that defeats it):

1. **EBV of `and`/`or` without a sequence.** `BinaryNode` overrides `tryEarlyEbv` for `AND` and `OR` and returns the
   combined `getEbv` of the operands; the same for the call of the built-in `fn:not` (correction: not `UnaryNode`,
   which is the arithmetic `-x`/`+x`; `not (...)` is a `FunctionCallNode`, whose `evaluate` already answers it with
   `_tryExistenceCall` as `_bool (!aArg.getEbv (aCtx))`, but without `tryEarlyEbv` a predicate `[not (...)]` reads it
   back from that sequence). Flatten a chain of the same operator into one n-ary node at compile
   time (iteratively), so a long chain is a loop and not a recursion. Small, safe, every predicate with `and`/`or`.
2. **Dispatch a disjunction by the name in a `self::` test.** For an n-ary `or` whose operands are mostly
   `self::QName` or `self::QName and R` (element name test without predicate), build at compile time a map from the
   name to the operand indexes (in source order) plus the list of the other operands. At run time, if the context
   item is an element, evaluate only the operands of its name and the other operands, in source order; an operand
   whose `self::` test cannot be true is false without evaluating `R`, which the normal evaluation does as well. If
   the context item is not a node, take the generic path, so that XPTY0020 is raised as before. This turns v2 into
   the cost of v3 and v3 into one hash lookup per element. The same holds inside `not (...)` and for the operands of
   an `and` (a `self::` test that is false decides it).
3. **Parent chains as a walk up.** A predicate-free or boolean-predicate chain `parent::A[parent::B[...[not(parent::*)]]]`
   in a boolean context is a test of the ancestors of one node: walk up with the name tests of the steps, as
   `PatternMatcher.DirectPath.match` does for `/B/A/...` (including the S69 step 3 handling of predicates by their
   effective boolean value and one focus per step), without building sequences. `not(parent::*)` on an element is
   "the parent is not an element"; keep it as its own test, it is not the same as the pattern `/` (a parentless
   element). A union of such chains for the same name, as in v3, can share the walk: decide the parent name once
   and test only the chains that start with it (a trie over the parent names, built at compile time).
4. **Measure.** After 1 to 3 the predicate forms should be at least as fast as v0 on phoxtrot; if they are, schopti
   can offer the rewrite for all targets.

Workload: a new `schematron` case `scope` with the three forms (v0, v2, v3) of one whitelist (about 70 paths under
about 30 names, a document of a few thousand repeated lines with a few elements out of scope), checked against the
number of reported elements computed in Java.

## Suggestions from go-xslt 0.5.0 (2026-12-22)

### S77 - Items of go-xslt 0.5.0, and two bugs found while checking them

Status: done (2026-12-22), every row and both bugs, in five branches merged into main, plus two follow-ups found by
measuring the merge: the one-pass `XdmMap.Builder` build allocated more for small maps (`serialize-json` +15 %;
now only from 16 entries on, `db4f391`) and `xsl:sort` copied the order and the key columns (recursion cases with a
sort +5 % allocation; now on the payloads, `a675a26`; the sort specialisation was later reverted, S78). Not ported: go-xslt `86c63ee` (one-pass leaf) and
the byte-level tail writes of the serializer (no gain in Java, `_escapeText` already appends runs). `key()` keeps the
last two lookups per run instead of resolving the name at compile time. The XSD white space bug is in go-xslt too
(reproduced at `3a5a22c` with a Go test, `nonWSText`/`strings.TrimSpace` in `internal/xsd/instance.go`; filed as tim-riep/go-xslt#62).
The final gate found an older bug by a random seed of `XdmParserPropertyTest.testBytesMatchByteStream`: the UTF-8
decision of `XdmParser.getUtf8TextStart` read a malformed encoding declaration (`encoding="'TF-8"`) as none and decoded
the document as UTF-8, where the parser rejects it; it now fails closed. Decided afterwards: an XML 1.1 RestrictedChar in disable-output-escaping text is SERE0006 (it was written as a
character reference, which is not the unescaped text that was asked for).

Gates on the merge: QT3 0 fails, XSLT30 the 7 known fails by name (also with `-Dxslt30.writeTo=true`: 7,886 writer and
SAX runs without difference), xsd native 5 / 4 by name. `compare.sh f220354 <merge>` with `-prof gc` (3 forks unless
noted; the times of this machine moved by up to 25 % between runs of the same commit, the allocation is the firmer
figure):

| Case | Time | Allocation per run |
| ---- | ---: | -----------------: |
| xslt `identity` (10,000) | 0.80 | 0.70 |
| xslt `identity-rule` (10,000) | 0.70 | 0.68 |
| xslt `dispatch`, `keys`, `muenchian` (10,000) | 0.77, 0.88, 0.89 | 1.01, 0.99, 0.96 |
| xslt `serialize-xml`, `-html`, `-json` (10,000) | 1.00, 0.91, 0.97 | 0.91, 1.01, 0.97 |
| xslt `sort` (10,000, 5 forks, quiet machine) | 0.96 | 1.00 |
| xslt `recursion` (10,000, 5 forks, quiet machine) | 1.01 | 1.00 |
| xpath `aggregates`, `string-equals`, `translate` (1,000, 1 fork) | 0.78, 0.93, 0.77 | 0.48, 0.62, 0.60 |
| xpath `format-date`, `format-date-names` (1,000, 1 fork) | 0.74, 0.74 | 0.82, 0.67 |
| recursion `tail`, `subsequence` (1 fork) | 0.83, 0.86 | 0.34, 0.34 |
| recursion `position`, `function`, `sort` (5 forks) | 0.91, 1.02, 0.92 | 0.49, 0.99, 0.99 |
| json `parse`, `lookup`, `json-to-xml`, `xml-to-json` | 0.72, 0.75, 0.76, 0.81 | 0.80, 0.83, 0.77, 0.92 |
| xsd 1.0 / 1.1 (10,000) | 0.97 / 0.98 | 0.95 / 0.94 |

The `sort` and `recursion` rows are from a rerun on a quiet machine (in the first runs the base alone moved between 4.3
and 6.8 ms and between 21 and 33 ms). The sort specialisation (go-xslt `d291717`) showed no measurable gain there and
was reverted (S78).

Found by reading `00ea394..3a5a22c` of go-xslt (`upstream/main` on 2026-12-22; `00ea394` was `upstream/main` when S55
was written): 170 commits, released as v0.5.0 (performance rounds 13 to 22 in one release; rounds 13 to 15 were already
read for S55 as 0.4.4). Every W3C conformance number is unchanged, the output is byte-identical and the library API is
the same. The only visible change: on the `TransformTo` writer path the output is written before SERE0006 is reported.
phoxtrot already does that on the drain path and on the buffered writer path (`MarkupWriter` flushes every 16K
characters); the state of serialized results after a dynamic error is implementation-defined. Nothing was measured
for this table; the values are estimates from the code. Not to be ported (Go-specific or already there in another
form): scratch and lent arrays, pools, free lists of frames, argument stacks, defers, reflection, byte tables for UTF-8,
the HAMT node in one allocation, name tests and the descendant walk (name index, interned names), step unions
(`SetNode`), key index builds (name index), `xsl:number` (name index, constant picture), typed parameters of a subset
(item type marks), declared type parses and static context reuse (C2), the SERE0006 scan in the escaping pass
(`MarkupWriter._checkXml10Char`), output gathered in pieces (16K buffer), parse-json validation in one pass.

Bugs found while checking (both older than this range):

| Bug | Where |
| --- | ----- |
| XSD: element-only content and empty content (XSD 1.0) accept every Unicode white space character (U+00A0, U+3000, ...) as white space; cvc-complex-type.2.3 allows only XML white space. Ported from go-xslt's `strings.TrimSpace` (go-xslt very likely has the same bug, not checked). | `XsdInstanceValidator._isSpace`/`_isBlank`/`_trimSpace` |
| Serializer: a C0 control character in a comment, a processing instruction or `disable-output-escaping` text is written without SERE0006 (xml/xhtml method, XML 1.0); in text and attributes it is raised. | `MarkupWriter._appendUnreferenced`, `_writeUnescaped` |

| go-xslt | Idea | phoxtrot | Value |
| ------- | ---- | -------- | ----- |
| `17c1fc6` | a simple type whose chain is a plain string type without facets and assertions accepts every value without white space handling or facet walk | `XsdSimpleTypeValidator.validateIn` allocates a set, walks the chain for the white space and checks the facets of every level per value; no per-type cache | high (string values are most of an instance) |
| `346360a`, `28443d4`, `d857be7`, `86c63ee`, `bb9c7c4`, `b887bde`, `66f4f67` | a plain serializer path (xml method, no character map, no normalisation, no cdata or suppress-indentation lists), decided once, writes start tags, text and end tags without the general machinery | `MarkupWriter._writeStartTag` builds two `StringBuilder`s and copies the attribute list per element, `_plainName` creates an `XdmQName` per prefixed element and text node | high for large outputs |
| `23fb1f1` | `xsl:copy` skips the namespace map it has none of | `NodeInstructions` calls `copyNamespaces` for every copied element, which builds `getInScopeNamespaces ()` (a walk up the ancestors into a `LinkedHashMap`) and declares every entry | high for identity transforms |
| `7f4a0cb`, `52242af` | parse-json hands out a JSON string without escapes as written | `JsonParser._string` builds a `StringBuilder` and checks every code point | high for JSON input |
| `a162025` | a map is created with room for its members | `XdmMap.Builder.build` inserts every entry into the persistent trie, copying the path each time | high for maps built from many entries (parse-json, `xsl:map`, `map:merge`) |
| `d291717` | a sort decides the comparison of each column once | `SortKeyDef._compare` calls the generic `AtomicComparator.compareForOrder` for every comparison | medium |
| `38a38b0` | `fn:subsequence` hands out a cut of its argument | `XdmSequence.subSequence` copies the range, so a recursion over `subsequence`/`tail`/`[position() > 1]` is quadratic | medium (one more field per sequence) |
| `37f8fcd` | `sum`/`avg`/`min`/`max` over untyped nodes read the doubles from the strings | an `xs:untypedAtomic` and an `xs:double` per node (`FnNumeric`) | medium |
| `95f407e` | the common `xs:date`/`xs:dateTime` forms are decided in place | `XdmDateTimeValue.parse` with a scanner and a `BigDecimal` per value | medium (XSD) |
| `ceb51de`, `4f9c935`, `291ee56` | duplicate JSON keys without a hash set where none is needed; JSON strings written in runs | json-to-xml fills a key set also for `duplicates=retain` (never read), `JsonWriter` builds one also with `allow-duplicate-names`; `JsonWriter.appendString` appends per code point | medium |
| `aac49a8`, `509f02f` | `key()` remembers its last index and declarations, a key name that needs no resolution is not resolved | every call resolves the name, looks up the declarations, the index and the collation | low to medium (Muenchian grouping) |
| `cf91e42`, `51720de` | a rule whose pattern reads only the node kind is matched from the kind | the rule index gives the candidates by kind, but each still runs its pattern (`@*\|node()`) | low to medium |
| `a6d0aba` | general `=`/`!=` between untyped nodes and one string compares strings | only with a literal (`_tryLiteralStringComparison`) and in candidate predicates; `@type = $t` outside a predicate atomises | low to medium |
| `6198e4c`, `3eabb20` | attributes of a literal result element or a copy appended into a list of their number | one `Arrays.copyOf` per attribute; `ContentOutput._addAttribute` scans for the name | low to medium |
| `8ecc654`, `21a7fc8` | parse-json reuses the key atoms of recent keys; duplicate test and insert in one lookup | a new key atom and two lookups per member (`FnJson`) | low to medium |
| `ad66db9`, `398c408`, `dcc3079` | XSD: the content test only for elements with a fixed or default value; no assertion annotation while no asserted element is open; one lookup in `elementTypeOf` | `_hasValueConstraintContent` before the flags, `annotateAssertType` with no open asserted element, `containsKey` then `get` | low |
| `1ecc97a` (`translate` only), `83dfd14` | `translate` without code point arrays; `format-date` names without copies | two `int []` per `translate` call; `_stripWhitespace`/`titleCase` always | low |

Suggested order: the two bugs, then the high rows, each with a differential test against the general path; the JSON
rows need a JSON round trip benchmark case first.

### S78 - Sort keys compared by column kind (go-xslt `d291717`): tried and reverted

Status: reverted (2026-12-22). Not to be tried again without a workload whose run time is dominated by sort
comparisons.

What was tried (S77, `4c4617e` and `a675a26`): `SortKeyDef.getSortOrder` decided once per sort key whether all its
values were strings under the codepoint collation without `case-order`, all `xs:double`/`xs:float` or all integers
that fit into a `long`, and compared such a key on the payloads (code point order; doubles with NaN first and -0 equal
to 0; `Long.compare`) instead of calling `AtomicComparator.compareForOrder` per pair; a key with mixed types took the
generic comparison. `SortKeyDefPropertyTest` compared it with the generic form. The first version kept the key values
in extra column arrays and copied the order into an `int []`, which made the recursion cases with a sort allocate 5 %
more; `a675a26` removed both.

Measured on a quiet machine (`compare.sh`, `-prof gc`, 5 forks) between `403ee1b` and the same commit with both
commits reverted:

| Case | Time without -> with | Allocation |
| ---- | -------------------: | ---------: |
| xslt `sort` (10,000) | 1.12 with one order of the commits, 0.98 with the other | 0.98, 1.01 |
| recursion `sort` | 250.8 +- 5.6 -> 248.2 +- 4.7 ms (0.99) | 0.98 |
| recursion `function` | 265.6 +- 6.0 -> 259.2 +- 4.7 ms (0.98) | 0.98 |

The xslt `sort` case moved by about 10 % between the two orders, the recursion cases stay within their error. No
measurable gain for about 300 lines of code and a property test, so both commits were reverted; `SortKeyDef` is again
the form before S77 (key values in one flat array, NaN tested by the payload type). Why the gain is not visible was not
profiled.

## Suggestions from go-xslt 0.5.1 (2026-12-27)

### S79 - Corrections of go-xslt 0.5.1, and the performance rounds 23 to 33

Status: corrections done (2026-12-27), in two branches merged into main (XSD: `798ce33` to `d67183a`; `xsl:key`,
`xsl:sort` and `xsl:merge`: `c66f9e4`, `f88da92`); performance rows open.
The XSD harness of the check (go-xslt's tests and local cases through `XsdSchema`) agrees on all 646 cases; go-xslt's
local cases are in `phoxtrot-xsd/src/test/resources/go-xslt-local` (`XsdGoXsltLocalCasesTest`).
A streamed `xsl:merge-source` still compares mixed numeric merge keys pair by pair (its records are not known in
advance).
Gates on the merge: QT3 0 fails, XSLT30 the 7 known fails plus `date-018` (expired date, accepted as in go-xslt),
xsd native 5 / 4 by name.

Found by reading `3a5a22c..v0.5.1` of go-xslt (45 commits; `3a5a22c` was read for S77).
The release has performance rounds 23 to 33, the new `engine.CompileSchema` and corrections found by comparing every shortcut with the
plain evaluation, plus XSD validation checked against the text of XSD 1.0 and 1.1.
Every W3C conformance number of go-xslt is unchanged; the XSD corrections have local cases of their own
(`test/conformance/localtests/xsd`).

Corrections that also apply to phoxtrot (checked with go-xslt's tests and local cases: 205 of 646 XSD cases differed):

| go-xslt | Bug | phoxtrot |
| ------- | --- | -------- |
| `a826842` | XSD: a child is governed by the declaration of the particle it matched (1.0 §3.9.4, 1.1 §3.8.6.4), not by the last declaration of its name | `ChildModel` kept one declaration per name |
| `5fced0c` | XSD: an `xs:key` field that selects an element declared nillable is invalid, nilled or not (cvc-identity-constraint 4.2.3) | not checked |
| `f412b0e` | XSD: an empty element counts with the default or fixed value of its declaration in key-sequences | only for attributes |
| `88b2a3a` | XSD: a nilled element selected by a field has no value (1.1: not in the qualified node set; 1.0: no [schema normalized value], read as equal to nothing as go-xslt does) | counted as the empty string |
| `e71ae47`, `71fb7e7` | XSD: a nilled element still gets the abstract type check, its own identity constraints and the XSD 1.1 assertions (`$value` empty) | skipped by an early return |
| `eb69c0c` | XSD: a default or fixed value must be valid for the type `xsi:type` names (cvc-elt 5.1.1); a fixed value excludes element children for every type (5.2.2.1); `$value` of an empty element is its default | missing, or only for mixed content |
| `a8f3f1d` | XSD: white space is content for value constraints, XSD 1.0 empty content and nilled elements; a reference to an empty group is no empty content | white space was ignored there |
| `8d50501` | `xsl:key`: numeric key values match by `eq` (XSLT 3.0 §20.2.2), decimals and integers by their exact value | every numeric value was indexed by its double |
| `8d50501` | `xsl:sort`/`xsl:merge`: one `lt` for the whole key column; with `xs:decimal` and `xs:double` mixed all compare as `xs:double` (XSLT 3.0 §13.1.2, §15.7) | every pair was compared by its own types |

Checked and not affected: decimals in the XPath operators, `min`, `max`, `distinct-values` and map keys; `1 div 3` and
`PT0.3S div PT0.1S`; white space as XML's four characters (#62, fixed in S77); the colon after a name in map constructors
(`0c2e237`); a lookup inside the predicate of another (`ec2a494`, go-xslt's own memo); discarded stylesheets kept alive
(`d204f68`, no such static maps); two `xmlns` attributes and the prefix of `name()` (`be14c6c`); typed values of a body
with `as="item()*"` (`89a575e`); a hinted schema resolving its own references against its own directory (`58e0777`).
`e37835e` (`engine.CompileSchema`): `XsdSchema` already validates any number of instances with one compilation; only the
recompilation for `xsi:schemaLocation` hints that name documents of the compiled set was left.

Performance ideas (estimates from the code, nothing measured):

| go-xslt | Idea | phoxtrot | Value |
| ------- | ---- | -------- | ----- |
| `56d5a51` | an axis step is walked only as far as its reader needs (`following-sibling::*[1]`, `(//x)[1]`, `[position() <= $n]`) | `XPathEvaluator._collectAxisCandidates` collects the whole axis; `AxisNavigator._getChildIndex` searches linearly, so `following-sibling::*[1]` over a flat list is quadratic | high |
| `4de513f`, `6946841`, `61f7ee0`, `d38de81` | lookups without a key (`//item[@id = $ref]`, `$x[@k = current()/@k]`, also behind other predicates, dates, tokens, typed nodes) from an index made on the second evaluation | candidate predicates make each test cheap, but a lookup stays linear | high |
| `5ddcd3f` | XSD enumerations looked up in an index | `XsdFacetValidator` compares value by value with a cast each | high for code lists |
| `5ddcd3f` | a long `xs:choice` finds its branch by name; substitution group membership walks up from the member | `XsdContentMatcher._group` tries every branch; `XsdSchema.matchesElementName` walks down with a new set per call | medium |
| `56d5a51` | pattern predicates with `position()`/`last()` count on from the sibling matched before | `PatternMatcher._predicatesMatch` collects the axis and searches it per match | medium |
| `56d5a51` | `fn:id`, `element-with-id`, `idref` from an index made on the second search | `FnSequence._id`/`_idref` walk the document per call | medium |
| `4de513f`, `4f197e4` | running sums, maxima, first places and nearest equal values over the preceding siblings (`not(@k = preceding-sibling::x/@k)`) | missing | medium |
| `be14c6c` | template rules found by the value of one attribute (`*[@type = 'x']`, DITA `contains(@class, ...)`) | the rule index is by name and kind only | medium for many value-dispatched rules |
| `89a575e` | a function of a whole sequence (`@p div sum(//item/@p)`) kept by the identity of that value | `CallMemo` keeps it only at the loop focus, so a call that reads the focus misses per item | medium |
| `4de513f` | a path that depends only on its start (`$config//rule`) walked once per run | only name index lists and calls are kept | medium |
| `61f7ee0` | joins written with `some` | `QuantifiedNode` only for a bare `$v op E` | medium to low |
| `6946841` | value columns for orderings and prefix tests (`$rows[@price > $x]`, `starts-with`) | missing | medium to low |
| `89a575e` | conditional sums per group (`sum(//item[@g = $g]/@p)`) | missing | medium to low |
| `d728bf6` | `xsl:evaluate` parses the same text once | `EvaluateExtension` parses per evaluation | low to medium |
| `6946841`, `61f7ee0` | lookups in the maps of a JSON array (`$json?*[?id = $ref]`) | missing | low to medium |
| `89a575e`, `61f7ee0` | `(1 to $n)[$i]`, `map:keys` and paths in a `for` over numbers built once | built per evaluation | low to medium |
| `fd88ef5` | `. << $x`, `>>` and pages (`(position() - 1) idiv $size`) as ranges | `intersect`/`except` are already linear; the rest is not | low to medium |
| `d728bf6` | `key()` with a third argument searches the range of the subtree | `Engine.findKeyNodes` walks up from every hit | low |
| `61f7ee0` | the string value of a large node kept (`contains(string(/), @w)`) | rebuilt per call | low |
| `c2c4b78` | random expressions evaluated with and without everything a run remembers | `XPathEvaluatorPropertyTest` generates random expressions, but there is no switch that turns all memos off | medium, as the test base for the indexes |
| `4bbfdc0` | `siblings` workload | missing | needed before the sibling, pattern position and `fn:id` rows |

Not to be ported (Go-specific or already there in another form): argument stacks, the `disable*` switches, small LRU
caches, size classes of node extensions, capacity-cut slices, byte offsets of UTF-8 substrings, text grown in a buffer
(`XdmTextNode.appendValue`), following/preceding from the context node, grouping buckets (`GroupIndex`), the
`xsl:merge` comparability check, the rule index by name and kind (`Mode`), shared namespaces of copies, the position
range, `innermost`/`outermost`, `fn:path` sibling positions, the `=` index of a long sequence (S71), predicates prepared
per loop (candidate predicates and `CallMemo`).

Suggested order for the performance rows: a `siblings` benchmark group and a memo-off switch for the random expression
test first, then the axis walk with a sibling index, lookups without a key and the XSD enumeration index, each with a
differential property test against the general path.

## Suggestions from go-xslt 0.5.2 (2026-12-27)

### S80 - Corrections of go-xslt 0.5.2, and the performance rounds 34 to 49

Status: corrections done (2026-12-27), in four branches merged into main (XSD instances and identity constraints,
XSD schema compilation, XPath/XSLT/serializer, and a follow-up that unified what the two XSD branches did twice and
ported the XSD 1.1 restriction by what the content models match, `XsdContentSubset`); go-xslt's local XSD suite of
v0.5.2 (250 cases) gives 0 wrong results; performance rows open except the first two (done).
Open: back-references with the regex `i` flag compare as `java.util.regex` does (`matches('ϑϴ', '^(ϑ)\1$', 'i')` is
true, F&O 3.1 says false); that needs an own regex engine.
Gates on the merge: QT3 0 fails (strict-code mismatches 58 to 54), XSLT30 the 8 known fails, xsd native 5 / 3 by name
(`particlesZ026` passes now).

Found by reading `v0.5.1..v0.5.2` of go-xslt (21 commits, rounds 34 to 49).
Most of the release checks the engine against the W3C texts in places no suite covers.
go-xslt's local XSD suite of v0.5.2 (`test/conformance/localtests/xsd`, 242 cases) gave 67 wrong results with
phoxtrot after S79, all from test sets new in this range; on the XPath/XSLT side almost all cases of rounds 38 to 41
already passed.

Corrections that apply to phoxtrot:

| go-xslt | Bug |
| ------- | --- |
| `78f9408` | XSD: a keyref finds a key declared further down (node tables are handed up, 1.1 §3.11.5); an absent attribute with a default counts in fields; key values compare by value (union members, a list of one item, 0 and -0) |
| `562e625` | XSD 1.1: keys below an `xs:alternative` are compared in the selected type |
| `697ce8f` | XSD: an element particle beats a competing wildcard on the validation path; a `maxOccurs="0"` particle is no component; `xsi:type` on a union must derive from a member and governs an undeclared element under a strict wildcard; 1.1 restriction by what the content models match; a restricted simpleContent type derives from the base content type; facet values are checked against the base type |
| `dfa1cbe` | XSD: QName enumerations (also in unions and lists) compare expanded names |
| `6af216f` | XSD: a chameleon include rewrites every reference (keyref `refer`, `substitutionGroup`, one copy per namespace); a redefinition applies where the component is built; one attribute use reached through two groups is no collision; a local element's alternative type derives from the declared type; a simple-content type is not extended by element content |
| `ab1f280` | XSD schema document checks (unbound prefix, 1.1 constructs in a 1.0 schema, `targetNamespace` with `form`, `xs:alternative` type, whiteSpace values, missing substitution group head); XSLT error codes XTSE0260, XTTE0780, parameter documents |
| `ad8074e` | The typed value of an element whose type has empty content is the empty sequence (phoxtrot raised FOTY0012) |
| `721674a`, `081a22c` | Serialization errors: SEPM0004 with `standalone`/`doctype-system` and several top-level items, SESU0011 for an unknown normalisation form, SERE0008 for a name the encoding cannot represent |
| `03ca4a7` | Picture strings (`]` alone, `[P1]`, second modifier `a`), `math:pow(10, -5)` exact |
| known bugs | `xsl:mode visibility="abstract"` is XTSE0020, a required `xsl:param` with content XTSE0010, an implicitly mandatory `xsl:iterate` parameter XTSE3520 |

Decided by the specification while fixing (html output method rules, `doctype-public` with a quote, `[f1o]`, the regex
`i` flag with dotless i, error codes of some casts): see the commits of this suggestion.

Performance ideas (estimates from the code, nothing measured):

| go-xslt | Idea | phoxtrot | Value |
| ------- | ---- | -------- | ----- |
| `be42da6` | union members asked yes or no, without error objects | `XsdSimpleTypeValidator` catches an `XsdInvalidException` with a stack trace per rejected member | high for union types (taken into S80) |
| `562e625` | bounds facets compared without casting the bound per value | `XsdFacetValidator._checkBounds`/`_order` collapse and cast the bound for every value | medium to high (taken into S80) |
| `02d5d45` | small maps in one allocation | `XdmMap.Builder` inserts maps under 16 entries one by one (the one-pass build allocated more for them, S77) | medium, needs another layout |
| `b89a9f4` | assertions get string nodes bare, bounded integers without big integers, stored dates not parsed again | `XsdAssertions.typedAtomicValue` casts the string again | low to medium |
| `ad8074e` | a pattern facet becomes a state table after warm-up | `XsdPattern` matches with `java.util.regex` per value | low to medium (needs a DFA, no new dependency) |
| `562e625` | `format-number` and rounding without big rationals | `FormatNumber` creates a `BigDecimal` per value | low to medium |
| `13e7b03` | higher-order function calls share frame and argument list | `FnHigherOrder` builds a `List.of (arg)` per item | low to medium |
| `03ca4a7` | groups as cut slices; fewer objects in `xsl:try` and `xsl:merge` | not checked | low to medium |

Not to be ported: GC tuning, slabs and size classes, the size of the evaluation frame, name prediction of the tokenizer,
the backtracker with its own stack (phoxtrot runs on the large stack); a white space text node beside the root with
`doctype-system` (go-xslt allows it, Serialization 3.1 makes no exception, so SEPM0004 stays); XTDE3052 where phoxtrot
reports XTSE3080 for a top-level package (as the specification asks); comparisons with a literal (S77), action functions
without captured context (`FunctionBoundary`), one-pass escaping (`MarkupWriter._escapeText`), shared names and date
scanning (`XsdLexScan.getDateLexFast`), which are already there.

## Suggestions from go-xslt 0.5.3 (2026-12-27)

### S81 - Corrections of go-xslt 0.5.3

Status: done (2026-12-27), in four branches merged into main (XPath/XSLT functions and serialization, packages, XSD
component rules, the cases go-xslt passes that were accepted failures here); performance rows open.

Found by reading `v0.5.2..v0.5.3` of go-xslt (91 commits, about 45 of them corrections), with go-xslt's XSD rule tables
(`internal/xsd/*_rules_test.go`, 1,759 schemas and 2,961 checks) run through phoxtrot: 59 wrong before, 0 after
(`XsdGoXsltRuleCasesTest` keeps the 69 cases phoxtrot got wrong); the 112 package cases of the check give go-xslt's
results. The local XSD suite of go-xslt did not change in this range.

Decided by the user: in XPath 1.0 compatibility mode `fn:number` is applied only for the parameter type `xs:double`, as
XPath 3.1 section 3.1.5.2 says (XPath 2.0 said "a numeric type"); the W3C cases that expect the XPath 2.0 conversion of
`xs:numeric` arguments (QT3 `numberformat15/38/41/42`, xslt30-test `backwards-022`, `format-number-014/035/038/039/040/041`)
are accepted failures.

Corrections (details in the commits and the release notes):

| Area | go-xslt | phoxtrot before |
| ---- | ------- | --------------- |
| XPath 1.0 mode only for static calls; arguments and results of stylesheet functions never | `8fae05e`, `2e3b18f`, `a19bdde` | dynamic calls, partial application, inline function results and stylesheet function arguments were converted |
| `new-each-time="no"` with map and array arguments | `c8a64dc` | no memo key for them |
| `fn:transform` delivery format and serialization parameters | `1830491` | three deviations |
| option errors, XTSE0085, FOTY0013, XTTE0570, XTDE1160 | `9faeaf6`, `fd08749`, `a14ee67`, `a6af485` | accepted or other codes |
| namespace well-formedness of names and PI targets | `343440b` | `:a` and `p:q` targets accepted |
| URI attributes of Serialization 3.1 Appendix D, SERE0008 for character maps, SENR0001 for secondary results | `2832d11`, `b5da738` | missing |
| packages: private homonyms, overrides, `xsl:accept`, versions, `xsl:expose` in later versions | `29e12f9`, `1228baa`, `4c676d3` | homonyms depended on the package order; several checks missing |
| XSD component rules (override children, governing declarations, `$value` of lists of unions, type tables, fixed values, wildcard algebra, `xs:all` restrictions, redefined attribute groups, typed key fields, built-in types of the model, unions with facets) | `a3d873a`, `159b995`, `82a2630`, `03ce827`, `91280ab`, `426d489`, `23a4616`, `bffbee2`, `6822efd`, `8b6c177`, `1862fee`, `077a5c7`, `da1cdac` | 59 rule cases wrong |
| strip-space per package, streamability of literal result elements and array members, host schemas in validation | `e68138c` and others | `collection-006`, `document-2401/2402`, `si-fork-951/954`, `sx-square-array-201`, `catalog-005/005b` were accepted failures |

Not taken from go-xslt (the specification decides otherwise): `()` as `""` or NaN in 1.0 mode (`()` matches `xs:string?`);
XTDE0420/XTDE0450 at the top of a principal result (section 2.3.6.1 makes it SENR0001); `value` on `input` as a URI
attribute (withdrawn, W3C cases `output-0724`, `attribute-0301`); the duplicate identity-constraint name as
`c-props-correct.1` in XSD 1.1 (`sch-props-correct.2` there); `src-ct.1` for a mixed conflict (`src-ct.5` in 1.1); an
unresolvable `xsi:type` under a lax wildcard as invalid (laxly assessed); `xs:precisionDecimal` as available for
`vc:typeAvailable`; an error for a circle of attribute groups (`s3_4_2_4si03s` is an accepted failure here).
Open: `xsl:evaluate` inside a used package still reads documents with the principal package's whitespace rules.

Performance ideas (estimates from the code, nothing measured):

| go-xslt | Idea | phoxtrot | Value |
| ------- | ---- | -------- | ----- |
| `1cdca1e` | constructed elements share one namespace declaration list | done here for deep copies whose source shares its map | done |
| `8c36d0b` | one parsed document for many runs, also for XSD validation | `XsdSchema.validate` takes text or bytes only (error lines need a tree parsed with locations) | medium (new API) |
| `457e11e` | Schematron validator workload: many rules in three modes, about eight namespaces, 200 runs of a small document | the `schematron` and `scope-*` cases and `SmallTransformWorkload` cover parts | medium as a benchmark case |
| `8fae05e` | `translate` through a table | `FnString.translateChars` calls `indexOf` per character | low |

Not to be ported: the rule index kept in the compiled stylesheet (`Mode.sortRules` already), testing 1.0 mode arguments
as they are first (`SequenceTypeMatcher.convert` already), the key of a plain node from its string value (another
form), variable and map reads without a call, pattern errors off the hot path and the own tokenizer (Go-specific).

## Suggestions from go-xslt 0.6.0 (2026-12-27)

### S82 - Corrections of go-xslt 0.6.0

Status: corrections done (2026-12-27); the performance row is open.

Found by reading `v0.5.3..v0.6.0` of go-xslt (8 commits: refusing XML that is not well-formed, issues 79 to 83, read
access to a document's nodes, cheaper Schematron rules). The well-formedness checks of go-xslt's own tokenizer are done
by the JDK parser here (all probed cases refused on every read path), except two, fixed here: an encoding name that is
no `EncName` was accepted for character input and for bytes with a caller-given encoding (`XmlDeclarationReader`,
`XmlDeclaration`), and a version `1.x` other than 1.0 and 1.1 was refused where XML 1.0 section 2.8 processes it as 1.0.
xmlconf (3,078 files, five read paths) changed in 17 files, all for the better (`errata-4e/008.xml` accepted, the
`P81`/`encoding` not-wf cases refused on the string paths too). New tests: a streamed document is read to its end,
and `RulesMatchApartPropertyTest` (go-xslt `TestRulesMatchApart`: all rules together against each rule alone).
Not taken from go-xslt: a string that starts with U+FEFF stays refused by `XdmParser.parse (String)` and `fn:parse-xml`,
as by the JDK parsers (SAX, DOM and StAX all refuse it in a character stream); a byte order mark in byte input (UTF-8,
UTF-16BE, UTF-16LE) is accepted, as by the JDK.

| go-xslt | Idea | phoxtrot | Value |
| ------- | ---- | -------- | ----- |
| `79a59bf`, `be14c6c` | the rule index also picks rules by the value of one attribute or child element (`ram:Tax[ram:CategoryCode = 'S']`) | `Mode` indexes by final name, kind and parent name only | medium for Schematron; one mechanism for attribute and child values (also the S79 row) |
| `b6e6b1c` | Schematron workload with 100 value-dispatched rules, long `//` tests and long namespace URIs | `SchematronWorkload` has `samepath` and `scope-*` only | needed before measuring the row above |

Not to be ported: the prefix memo, comparing the local name first (`XdmQName.equals` already), the last-name pointer,
the context shared between rules (`Engine.getPatternContext`), the read-only `engine.Node` wrapper and
`OutputAndDocument` (`IXdmNode`, `principalTree ()` and `principalSerialized ()` already).

## Suggestions after go-xslt 0.6.0 (2026-12-28)

### S83 - Template rules by attribute or child value

Status: implemented (2026-12-28), benchmark case `schematron`/`values`; measured (2026-12-28, `docs/benchmarks/2026-12-28-s83.md`): `values` 0.33 of the time before, `samepath` 0.8, the cases without value conditions unchanged; the `fn:translate` table is left out (a table per call is unlikely to pay off without a measurement).

go-xslt indexes template rules not only by the name of the node but also by the value of one attribute
(`be14c6c`, `cbc:*[@schemeID = 'X']`) or of one child element (`79a59bf`, `ram:Tax[ram:CategoryCode = 'S']`).
Compiled Schematron (phive) has many rules of this shape on the same element name, and phoxtrot tests each of them on
its own (`Mode` indexes by final name, node kind and parent name only).

* A Schematron workload in the spirit of go-xslt `b6e6b1c` (about 100 value-dispatched rules, long `//` tests, long
  namespace URIs) comes first, so the gain can be measured.
* One mechanism for attribute and child values: rules whose last step compares `@a` or a child `c` of the candidate
  with string literals by `=`/`eq` are kept by (name, value); the candidate's value selects them, merged in rule
  order with the other rules of the name, so precedence, priority, `xsl:next-match`, `xsl:apply-imports` and the
  multiple-match check do not change.
  Only where a string comparison gives the generic result (codepoint collation, untyped nodes, not in XPath 1.0
  compatibility mode); anything else tests the rule as before.
* Small item of the same round: `fn:translate` through a lookup table (go-xslt `8fae05e`).
* Measuring needs a quiet machine (the runs of 2026-12-27 varied by 20 % and more).

### S84 - One parsed document for several XSD validations

Status: done (2026-12-28): `XsdSchema.validateNode`, `assessNode`; the W3C xsdtests instances give the same results through it (`-Dxsd.validateNode=true`).

go-xslt `8c36d0b` validates a document that was parsed once against several schemas.
`XsdSchema.validate` takes text or bytes only, because the error lines need a tree parsed with locations.
A validation of an `IXdmNode` (parsed with `XdmParser.setRecordLocations (true)`) would save the parse for every
validation after the first, e.g. when phive validates one document against XSD and several Schematron layers.

* New public API in `phoxtrot-xsd`: `validate (IXdmNode)` with the line numbers of the tree, or without lines when the
  tree has none.
* To be decided: whether the API is wanted, and whether `assessText` gets the same variant.

## Suggestions from the processor comparison (2026-12-30)

From `docs/benchmarks/2026-12-30-processor-comparison.md`: the native-API cases where Saxon-HE or Dagný is faster than phoxtrot.
Measured after the implementation: `docs/benchmarks/2026-12-30-processor-comparison-s85-s90.md`.
Found with JFR (`MainProfile`, 15 s per case, `settings=profile`, Temurin 25, phoxtrot `2aeb624f`) and by reading Dagný 1.0.0 (Apache-2.0; no Saxon sources were read).
Percentages are shares of the CPU samples or of the allocation of one case.
Dagný's general advantage (a node is an `int` in flat arrays, names are `int` fingerprints, generated bytecode writes straight to the serializer, focus in primitive stacks) is out of reach for an engine with an object per node; the suggestions take what carries over.
Ordered by expected gain per effort; nothing is measured yet.

### S85 - Measure the native API with a writer, and drain the html method

Status: closed (2026-12-30), implemented in part. Measured in `docs/benchmarks/2026-12-30-processor-comparison-s85-s90.md`.
Done:
* `PhoxtrotCompareAdapter` writes to a `StringWriter` (`transform (request, Writer)`), as the Saxon and Dagný adapters do; `XsltWorkload` keeps measuring the tree path.
* The html and xhtml methods are drained with include-content-type: a `head` element is written as a whole when it is complete (`XdmIncrementalSerializer.isWrittenWhole`, `IResultDrainSink.isWrittenWhole`), everything else as before.
* The serializer raises SERE0015 and SERE0014 itself while it writes (`MarkupWriter._checkHtmlC1`, `_writeLeaf`); the tree walk `SerializationChecks.checkHtmlContent` is gone, and `fn:serialize` has the checks too.
* Found while testing: the drain reported the `xmlns=""` of a detached element after its other declarations (SAX order only); fixed in `ResultDrain._commit`.

Not done:
* `principalSerialized ()` without the tree: `XsltTransformResult` also hands out the tree and the raw sequence, which a caller may read after asking for the string, so the string alone cannot decide the path; a request flag would be a new API for what `transform (request, Writer)` already offers.
* Draining an indented result: indentation depends on the following siblings (mixed content, suppress-indentation), so the serializer would need a look-ahead of one node per level; not worth it while `indent="no"` and the writer give the fast path.
* Measured afterwards: for `identity-rule` writing while building is about 5 % slower than building the tree first (the drain's per-element bookkeeping); no single flaw, left as it is.

`PhoxtrotCompareAdapter` and `XsltWorkload` call `transform (request).principalSerialized ()`, which builds the whole result tree, numbers it with the namespace fixup (`NamespaceFixup.finish`: 6.6 % of `identity`, 12 % of `serialize-html`) and serialises it afterwards.
The Saxon and Dagný adapters write to a serializer over a `StringWriter`, which phoxtrot can do too: `XsltExecutable.transform (request, Writer)` drains the result while it is built (`ResultDrain`).

* Compare adapter: use `transform (request, StringWriter)`, so all three processors are measured the same way; keep `XsltWorkload` as it is (it measures the tree path) or give it a `writer` variant.
* `principalSerialized ()` could take the drain too when the caller wants only the string, e.g. by a request flag.
* The html method is never drained by default: `XdmIncrementalSerializer.isSupported` refuses `include-content-type` (the default), because the `meta` element depends on `head`.
  Holding back only the `head` element (written when it ends) would let the rest of an HTML result stream; `serialize-html` builds and numbers 50,000 elements per run now.
* The html checks (`SerializationChecks.checkHtmlContent`, 15 % of `serialize-html`) walk the whole tree before it is serialised; for HTML5 they only look for a `>` in a processing instruction.
  The serializer writes every PI anyway and can raise SERE0015 (and SERE0014 below HTML5) itself, which makes the walk unnecessary and also covers the drained path.

### S86 - Built-in shallow copy without double copies and base URI walks (`identity`)

Status: closed (2026-12-30), implemented in part. Measured in `docs/benchmarks/2026-12-30-processor-comparison-s85-s90.md`.
Done:
* Text nodes are copied as text (`appendText`), without the intermediate node.
* The base URI walk is made only for a copy that can stay parentless (`IXsltOutput.isNodeContent`); a copy appended as content takes its base URI from its position anyway. Afterwards (profile of `identity-rule`) the same for `xsl:copy`, which also walked to the root for every element.
* The built-in rules recurse over attributes and children without a sequence, and the built-in rule of a child runs with the context of the calling built-in rule (`Engine._applyTemplatesFromBuiltIn`); contexts are created only when a template rule is invoked.

Not done:
* A deep copy for a mode without rules: after the recursion without contexts `identity` was already faster than Dagný and Saxon (24.5 to 12.8 ms native), and a separate deep-copy path would need its own handling of type annotations, namespaces and the drain.
* The replay of the buffered principal result into the result document still copies the tree: moving the nodes would empty `principalRaw ()`, which the result also hands out. The writer path (S85) has no buffer.
* `_escapeText` writing runs without a builder: the profiled growth is that of the whole result string, not of a per-text buffer, so there is nothing to save per text.

`identity` (`on-no-match="shallow-copy"`, no rules) allocates 102 MB per run of 10,000 lines (Dagný 41 MB, Saxon 72 MB).

* Text nodes are copied twice: `NodeCopier.copyShallow` creates a text node in `Engine.applyBuiltIn`, and `ContentOutput.appendNew` → `_appendNode` → `_addText` creates another one with the same value (`XdmTextNode` is 18 % of the allocation, half of it avoidable).
  `appendNew` of a fresh text node, or the built-in rule itself, can hand the string to `_addText` without the intermediate node.
* `FnAccessor.getBaseUri` runs for every copied element (4 % of the CPU, plus `isDocument`/`isElement` 17 %, mostly from this walk): it walks to the root and allocates a list, and `setBaseUri` then creates the `Details` holder of every copy (3.8 % of the allocation).
  Only the outermost copy needs the base URI set; a copy below it inherits it from its new parent, unless the source element has an `xml:base` attribute or a base URI of its own.
* Every node passes through `Engine.applyTemplates`, which creates a `DynamicContext` and an `XsltContext` per node (`forHostCall`/`forCall`, 22 % of the allocation) that the built-in rule never reads.
  The built-in rules (shallow-copy, shallow-skip, text-only-copy) can recurse with the caller's context while no template rule can match a node of the subtree, and create the contexts only when a rule is invoked.
  A mode without any rules (as here) is the simple case: shallow-copy is then a deep copy of the subtree.
* `MarkupWriter._escapeText` grows its `StringBuilder` per text (13 % of the allocation from `Arrays.copyOf (byte [])`); a run without an escapable character can be written with one `append (CharSequence, int, int)` (Dagný writes runs straight to the writer).

### S87 - Cheaper template invocations (`dispatch`)

Status: closed (2026-12-30), implemented in part. Measured in `docs/benchmarks/2026-12-30-processor-comparison-s85-s90.md`. `dispatch`: 14.0 to 11.3 ms and 49 to 33 MB at 10,000 lines (native).
Done:
* `XsltState.withCurrentRule` keeps up to 8 derived states per state (not on the shared `EMPTY`), so the calls of one `xsl:apply-templates` share one state per rule.
* The text method output: with the writer of S85 the result is written while it is built instead of being replayed.

Not done:
* A lazy `DynamicContext` in `XsltContext`: the XSLT state, the frame and the focus live in the dynamic context, and every instruction reads them through it, so making it lazy changes the context layout throughout the engine, and a field more per context has cost before (closure compilation C3: 8 bytes more per context, 2 to 6 % more allocation in the XSLT workloads). Left as the largest remaining lever for `dispatch`; a new suggestion needs a profile first.
* Pattern predicates with literals decided on the node: the value index of S83 already selects the candidate rules by the attribute or child value, and S90 decides `[@a]`/`[a]` without a context; the remaining comparison shapes were not profiled again, so their share is unknown.

`dispatch` (one rule invocation per element in three modes) allocates 49 MB per 10,000 lines (Saxon 27 to 30 MB, Dagný 7 MB); 46 % of it is three objects per invocation: `DynamicContext.forHostCall` (18 %), `XsltContext.forCall` (13 %) and `XsltState.withCurrentRule` (14 %).

* `XsltState.withCurrentRule` creates a state for every change of the rule.
  The calls from one `xsl:apply-templates` all start from the same state, so a one-entry cache per `TemplateRule` (last incoming state, resulting state) or per incoming state hits on nearly every call.
* `XsltContext` could create its `DynamicContext` lazily, on the first expression it evaluates: a body like `X<xsl:apply-templates mode="fields"/>` or `<xsl:template match="text()"/>` evaluates no expression.
* The text method result goes into one `XdmTextNode` through `appendValue` (`StringBuilder` growth 7.8 % of the CPU) and is replayed (`BufferedOutput.replayAll`, 3.9 %); with the writer of S85 it is written directly.
* Pattern predicates `[@cat = 'A']`, `[. = '1']`, `[starts-with(., 'A')]` go through `PatternMatcher.DirectPath` and `FunctionCallNode.tryEarlyEbv` (11 % of the CPU) with a focus context each.
  Dagný decides an attribute or child compared with a literal on the node directly (`TransformCompareFastPath.testAttrStringCompare`): find the attribute by name, compare its string with the literal, no context and no sequence.
  The candidate predicates of `XPathEvaluator._isCandidatePredicateTrue` know these shapes already; a pattern-level form that needs no focus context would serve S90 as well.

### S88 - Key index without concatenated strings (`keys`)

Status: closed (2026-12-30), implemented, except the index across runs (not suggested). Measured in `docs/benchmarks/2026-12-30-processor-comparison-s85-s90.md`. `keys`: 3.46 to 2.68 ms and 13.1 to 4.2 MB at 10,000 lines (native).
String keys without prefix, direct `use="@a"`/`use="c"` (`Engine._indexDirectUse`), single nodes without a list, no sort in `build` (the nodes arrive in document order), lookups by one untyped node without atomising.

`keys` builds three indexes over 10,000 lines per run; Saxon needs 0.59 of the time.

* `Engine._getKeyValue` makes the lookup key of a string `"S" + s`: a new string per indexed node and per lookup, whose hash is computed every time (`StringLatin1.hashCode` 13 % of the CPU, `StringConcatHelper.doConcat` 8 % of the allocation).
  Using the string itself (a string caches its hash) needs only that `AtomicComparator.getMapKey` never returns a `String` for another type, or a small key class for those.
* `_indexNode` evaluates `use` through a focus context, an `XdmSequence` and `Atomizer.atomize` per node.
  `use="@a"` and `use="c"` (one name, untyped nodes) can read the attribute value or the string value directly; Dagný has the same fast path (`populateSingleDef`).
* `KeyIndexBuilder` keeps a `CommonsArrayList` per value and sorts every entry in `build` (`NodeSorter.sortAndDeduplicate`).
  The candidates come from the name index in document order, so the lists are sorted already; skip the sort when they are, and keep a single node without a list (Dagný creates a bucket only on the second node).
* The lookup `key('bySku', $l/sku)` evaluates `$l/sku` into a sequence and atomises it (`_collectAxisCandidates` 14.5 %, `XdmSequence.of`/`Builder.build`/`XdmAtomic.of` 28 % of the allocation): a single untyped node argument can give its string value directly.
* Not suggested: keeping an index across runs on the same document. It would win most in this benchmark and least in real use (one document, one transformation).

### S89 - Serializer allocation for start tags (`serialize-html`)

Status: closed (2026-12-30), implemented in part. Measured in `docs/benchmarks/2026-12-30-processor-comparison-s85-s90.md`. `serialize-html` (with S85): 10.8 to 8.2 ms and 41 to 29 MB at 10,000 lines (native).
Done: the start tag buffers are fields of the writer, attributes are read by index, `xsl:value-of` of one untyped node and AVTs of two parts need no builder.

Not done: a per-name cache of the lower-case name and the element class. `toLowerCase` returns the string itself when it is lower case already (the usual case), so it allocates nothing there, and a map per writer would add a lookup per element; the trade was not measured and judged too small to be worth the code.

* `MarkupWriter._writeStartTag` allocates two `StringBuilder`s per element (`aDecls`, `aAttrs`; 15 % of the allocation of `serialize-html`), and `_openElement`/`_closeElement` grow the output builder.
  Both can be fields of the writer, reset per element.
* The html method lowercases every element name (`StringLatin1.toLowerCase` 2.4 % of the CPU) and compares names with `XdmQName.equals` (6.3 %); the lowercased name and the element class (void, raw text, ...) can be kept per `XdmQName` instance in a small identity map of the writer.
* `xsl:value-of` (`SimpleContent.join`) and the AVT `cat-{@cat}` (`Avt.evaluate`) each allocate a `StringBuilder` per evaluation even for a single part; one part can return its string.

### S90 - Rules `p//*[q]` for names the document does not contain (Schematron `descendant`)

Status: closed (2026-12-30), implemented. Measured in `docs/benchmarks/2026-12-30-processor-comparison-s85-s90.md`. `descendant`: 2.49 to 0.43 ms and 6.9 to 0.9 MB (native), now faster than Dagný.
* `[@a]`/`[a]` of the last step are decided on the node (`XPathEvaluator.isExistenceStepTrue`); the other last-step predicates share one focus context per node and pattern context (`DynamicContext.getSharedFocusAndCurrentItem`).
* Rules whose every alternative needs an element name the document lacks are skipped for its nodes (`XsltPattern.getRequiredElementNames`, `Engine._getImpossibleRules`, explain `required-names`).
  Deviation from the proposal: the names come from the document's name index, not from the builder's name cache (that cache is per builder and gone with it; the index is built once per document and shared by every later lookup).
* `XdmQName.equals` was not changed: different names are already told apart by their cached hash codes before any character is compared, so the cost was the number of calls, which the skipped rules remove.
* `[@a = 'lit']` on the node: see S87.

In `descendant` (60 rules `x#//*[@y]` for absent names, one mode) Dagný needs 0.34 of phoxtrot's time and a quarter of the allocation.
`PatternMatcher.LastStepPredicates` already tests `[@y]` before the ancestors, as Dagný does; the cost is around it: 83 % of the allocation is `DynamicContext.withFocusAndCurrentItem`, created per rule and node in `CompiledXsltPattern._matchesUnionPaths`, and `PathNode._existsInPath` plus `_selectsFromNode` are 51 % of the CPU for a one-attribute test.

* Share the focus context of a candidate across the rules of `Engine._findRule` instead of one per pattern (120,000 contexts per run here).
* Decide `[@a]`, `[c]` and `[@a = 'lit']` of the last step on the node without a context (see S87); `_isExistencePredicateTrue` does it for expressions already.
* Drop rules that cannot match in this document: a pattern whose steps require an element name (`x17//*`, `x17/*`) that the document does not contain can never match.
  Per mode and document, the candidate lists without such rules would be kept in the run memo; whether a name occurs can come from the names the tree builder has seen (its name cache) without building the name index.
  Dagný does not do this; it would cut the 60 rules to the 3 that can match.
* `XdmQName.equals` in `PatternMatcher._canAxisSelect` is 14 % of the CPU: names are interned, so equal names are decided by identity, but different names still compare strings.
  With both sides known to be interned (node test names and the builder's names), a mismatch can be decided by identity too.

## Suggestions from xslt-schematron-bench (2026-12-31)

From the cross-language benchmark `../xslt-schematron-bench` (https://github.com/phax/xslt-schematron-bench), which runs phoxtrot 0.6.1 next to Saxon-HE 13.1, Dagný 1.0.0, go-xslt 0.6.0, rustic-xslt and valmatik.
phoxtrot gives the expected result on all 46 workloads, including the new real-world ones (DocBook XSL 1.79.2, DocBook xslTNG 2.7.1 and the HL7 CDA stylesheet 4.1.0-beta.2).

### S91 - `system-property('xsl:product-version')` gives `0.1`

Status: done (0.7.0): `product-version` is `CPhoxtrotVersion.BUILD_VERSION` (`XsltFunctionsTest.testProductVersion`).
`XsltFunctions.getSystemProperty` returns the constant `"0.1"` for `product-version`, so phoxtrot 0.6.1 reports itself as version 0.1.
Stylesheets write this value into their output: DocBook xslTNG puts `phoxtrot 0.1` into its generator `meta` element.
Return `CPhoxtrotVersion.BUILD_VERSION` instead (`phoxtrot-xdm`, on the class path of `phoxtrot-xslt`), with a test that the property equals it.

### S92 - Default HTML version of the html output method

Status: open, optional (no bug).
For `method="html"` without `version` and `html-version`, phoxtrot serialises HTML 4 (no document type declaration), as Dagný and go-xslt do; Saxon-HE 13.1 uses 5.0 and writes `<!DOCTYPE html>`.
XSLT 3.0 section 26 leaves the default to the implementation ("The set of permitted values, and the default value, are implementation-defined"), so both are conformant.
The DocBook XSL 1.79.2 stylesheets and many XSLT 1.0 stylesheets rely on this default; the benchmark pins `version="4.01"` in a wrapper to compare the processors.
Worth deciding only if users ask for output identical to Saxon's; a change of the default would be a change of behaviour for the next major version.

### S93 - Keep documents that a stylesheet reads from its own files across runs (HL7 CDA, DocBook)

Status: done (0.7.0) as `CachingResourceResolver` (`phoxtrot-xpath`, package `context`): a wrapper around any `IResourceResolver` that keeps documents (numbered, with their name indexes) and texts by absolute URI across runs, up to a maximum (64 each by default, the entry kept longest is dropped first), shared by concurrent runs (`CachingResourceResolverTest`, `CachingResourceResolverRunsTest`).
Stylesheet modules, streamed documents and collections are not kept.
Not done: the key indexes stay per run (`Engine.m_aKeyIndexes`); keeping them per document and key definition in the executable would save the remaining 5 % of the CDA profile, but needs a shared, synchronised index store in the compiled stylesheet and is left until a measurement shows it is worth it.
The documents a run strips with xsl:strip-space are still copied per run (`WhitespaceStripper.strip`); the HL7 CDA stylesheet and DocBook XSL strip nothing, xslTNG strips the elements of DocBook, so its locale files are parsed once but still copied per run.
In the benchmark workload `hl7/cda/documents` (seven C-CDA documents of 111 KB on average, HL7 CDA stylesheet 4.1.0-beta.2) phoxtrot needs 5.5 ms per document, go-xslt 4.4 ms and Dagný 4.8 ms (warm, 2026-12-31).
JFR on the benchmark driver (phoxtrot 0.6.1, Temurin 25, 1,368 samples): 58 % of the time is XML parsing, 5 % building the name index and 5 % the key index of a document, 30 % the transformation and 3 % serialisation.
Most of the parsing is not the input: the stylesheet reads its 572 KB localisation file with `document($vocFile)` into a global variable, and every run parses it again, builds its name index and the index of `xsl:key name="util-i18nkey"` over it.
Per document that is five times the size of the input.
DocBook does the same with its locale files (`../common/en.xml` in DocBook XSL, `doc('../locale/en.xml')` in xslTNG).

Proposal: an opt-in cache of documents across runs of one `XsltExecutable`, for example a `CachingResourceResolver` around any `IResourceResolver` (keyed by absolute URI, documents kept with their numbering and name index, a size bound), or a compile option that keeps the documents read from URIs below the stylesheet's own location.
XSLT 3.0 only requires stable documents within one transformation, so keeping them across runs is the host's choice and must stay off by default (a file may change between runs).
A cached document is shared by concurrent runs: it must be numbered and indexed before it is handed out (see the concurrency rules for trees shared between threads).
With the key index kept per document and key definition in the executable as well, the CDA workload would lose more than half of its time (the localisation file is about 84 % of the parsed bytes, plus both indexes).
