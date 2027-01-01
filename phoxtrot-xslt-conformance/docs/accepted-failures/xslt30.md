# XSLT 3.0 (`xslt30-test`): failing cases

Basic processor (no streaming, schema awareness or backwards compatibility claimed): 8,641 of 8,647 applicable cases
pass, 6 fail. Measured offline, on JDK 21 and 25.

Every failing case is named here in backticks under a heading with its status and reason. `XSLT30IT` fails on any
failing case that is not named here (switch that off with `-Dxslt30.checkAccepted=false`), so a regression is loud
and a newly accepted failure needs a written reason. Remove an entry when its case passes. Status **Open** means
winnable later; **Accepted** means a decision not to.

### `unparsed-text-2002`, `unparsed-text-2003`
**Status:** Accepted (offline only).
Both read live pages from www.w3.org. The harness never fetches network resources, so that a result never depends
on the network; the resource is unavailable (FOUT1170, resp. `unparsed-text-available` returns false). go-xslt
accepts the same two offline and passes them with its network switch on.

### `unparsed-entity-50`
**Status:** Open (parser).
ph-xml-parser 0.9.0 reports the system ID of an unparsed entity percent-escaped (`images%5Crepository%5C...`), the JDK
parser reported the characters as written (`images\repository\...`); the stylesheet splits the result of
`unparsed-entity-uri()` on `\`. phoxtrot only sees the escaped form. Reported as
[phax/ph-xml-parser#10](https://github.com/phax/ph-xml-parser/issues/10); remove this entry with the ph-xml-parser
version that fixes it.

### `base-uri-052`
**Status:** Accepted.
Needs XInclude (the expected base URIs are those of included elements). XInclude is a separate specification and
XSLT 3.0 does not require it. go-xslt accepts the same case.

### `date-018`
**Status:** Accepted (suite defect: an expired date).
The stylesheet compares fixed dates with `current-dateTime()` and expects `2026-12-23T13:13:00` to lie in the future.
Since that moment every processor with a correct clock fails it; it passed until then with the same engine.
go-xslt accepts it for the same reason (`469335d`).

### `copy-1221`
**Status:** Accepted.
`xsl:copy-of` with `copy-namespaces="no"`: the copied `aa` element still carries the namespace
`a=http://www.a.com/` of its original parent, which the expected result (changed in 2019) leaves to namespace fixup
alone. go-xslt accepts `copy-1220` and `copy-1221` for the same reason: the only fix found there loses more cases
than it gains. `copy-1220` passes here.
