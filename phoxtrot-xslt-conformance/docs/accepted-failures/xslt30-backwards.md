# XSLT 3.0 (`xslt30-test`): failing cases of the backwards compatible run

Processor claiming backwards compatibility, the XSLT 1.0 compatibility feature of XSLT 3.0 section 27.4
(`-Dxslt30.backwardsCompatible=true`; no schema-awareness or streaming claimed): 8,744 of 8,762 applicable cases pass,
18 fail. Measured offline, on JDK 21. Stylesheets are compiled with `XsltCompileOptions.setBackwardsCompatibleClaim`, so an
element whose effective version is below 2.0 is processed with XSLT 1.0 behaviour (section 3.9.1) instead of raising
XTDE0160, and `system-property('xsl:supports-backwards-compatibility')` is "yes". The run claims the feature in both
directions: the cases that need it run, and the cases written for a processor without it (`error-0160a`,
`version-031`, `initial-template-080`, `initial-template-081`, `system-property-019a`, `system-property-020`) are
skipped; they run in the default run (`xslt30.md`).

Every failing case is named here in backticks under a heading with its status and reason. `XSLT30IT` run with
`-Dxslt30.backwardsCompatible=true` fails on any failing case that is not named here. Remove an entry when its case
passes. Status **Open** means winnable later; **Accepted** means a decision not to.

## Failures of the default run

The eight failures of the default run (`xslt30.md`) fail here for the same reasons; none of them involves backwards
compatible processing.

### `date-018`
**Status:** Accepted (suite defect: an expired date, see `xslt30.md`).
The expected result compares fixed dates with `current-dateTime()`.

### `collection-006`, `document-2401`, `document-2402`
**Status:** Accepted (see `xslt30.md`).
`xsl:strip-space` per package for documents loaded through `fn:collection`, `document()` and `fn:doc`.

### `unparsed-text-2002`, `unparsed-text-2003`
**Status:** Accepted (offline only, see `xslt30.md`).
Both read live pages from www.w3.org.

### `base-uri-052`
**Status:** Accepted (see `xslt30.md`).
Needs XInclude.

### `copy-1221`
**Status:** Accepted (see `xslt30.md`).
`xsl:copy-of` with `copy-namespaces="no"` and the namespace of the original parent.

## Failures of the backwards compatible run

### `docbook-001`
**Status:** Accepted (unstable EXSLT extension element not implemented).
The DocBook XSL chunker (`xhtml/chunker.xsl`) writes each chunk with one of the extension elements `exsl:document`,
`saxon:output` or `redirect:write`, whichever `element-available` reports, and terminates with "Can't make chunks
with ... processor" (`xsl:message terminate="yes"`, XTMM9000) when none is available. EXSLT - Common lists
`exsl:document` as not stable and not part of its core; phoxtrot provides only the core functions `exsl:node-set` and
`exsl:object-type` (`ExsltCommon`), and XSLT 3.0 has `xsl:result-document` for the same purpose.

### `xpath-compat-0302`, `version-021`
**Status:** Accepted (the W3C specification takes precedence over the expected results; go-xslt special-cases it).
`round(doc/none)` and `floor(nonexistent)` in a 1.0 region, where the path selects no node: the suite expects `NaN`
(the XPath 1.0 result). XPath 3.1 section 3.1.5.2 applies the XPath 1.0 compatibility conversions only to an argument
that is "not of the expected type", and the empty sequence is an instance of `xs:numeric?`, the parameter type of
`fn:round` and `fn:floor` (F&O 3.1 sections 4.4.3 and 4.4.4), so the argument stays empty and so does the result, as
F&O specifies; XSLT 3.0 section 3.9 says the result of backwards compatible processing is defined by the XSLT 3.0 and
XPath 3.0 specifications, not by earlier versions. go-xslt returns NaN for an empty argument of the numeric functions
under XSLT 1.0 behaviour; that deviation is not ported.

### `backwards-022`, `format-number-014`, `format-number-035`, `format-number-038`, `format-number-039`, `format-number-040`, `format-number-041`
**Status:** Accepted (the W3C specification takes precedence over the expected results; decision of 2026-12-27).
A string argument of `fn:round` (`round(concat(..., '.7'))`) or `fn:format-number` (`format-number('foo', ...)`,
`format-number('NaN', ...)`) in a 1.0 region: the suite expects the number or `NaN`, as XPath 1.0 and XPath 2.0
(which applied `fn:number` for every numeric expected type) give. The parameter type of both functions is
`xs:numeric?` (F&O 3.1 sections 4.4.4 and 4.7.2), and XPath 3.1 section 3.1.5.2 applies `fn:number` in XPath 1.0
compatibility mode only when the expected type is `xs:double` or `xs:double?`; a string is not of the expected
type, so the call is XPTY0004. XSLT 3.0 section 3.9 defines backwards compatible processing by the XSLT 3.0 and XPath
3.0 specifications. Until 2026-12-27 phoxtrot applied `fn:number` for `xs:numeric` as well, and these cases passed.
