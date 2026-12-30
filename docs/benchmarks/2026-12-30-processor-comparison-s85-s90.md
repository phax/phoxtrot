# phoxtrot after S85 to S90 compared with Saxon-HE 12 and 13 and Dagný (2026-12-30)

The comparison of `2026-12-30-processor-comparison.md` run again after the suggestions S85 to S90, with the same workloads, documents and settings.
Raw data: `2026-12-30-processor-comparison-s85-s90.csv` (milliseconds and allocation per transformation, with the JMH error).

## Setup

* phoxtrot `0.6.2-SNAPSHOT` at `1960f9c0`, Saxon-HE 12.10, Saxon-HE 13.1, Dagný 1.0.0.
* Apple M5 (10 cores), 24 GB, macOS; Temurin 25.0.5.1 for all four processors.
* JMH 1.37, one fork per benchmark, 5 warm-up and 5 measurement iterations of 1 second, `-Xmx3g -Xss8m`, `-prof gc`; the processors ran one after the other on a quiet machine (15:30 to 16:47).
* One change in the measurement: the `native` phoxtrot adapter now writes to a `StringWriter` (`XsltExecutable.transform (request, Writer)`), as the Saxon and Dagný adapters do, instead of `principalSerialized ()`.
  Where the output definition allows it, phoxtrot then serialises the result while it is built instead of building the result tree first.
  JAXP is unchanged (it already wrote to a `StreamResult`).
* Every result was checked once against the result computed in Java before the measurement, all benchmarks of every processor passed.

As in the first run, a change below about 10 to 15 % is within the error of a single run.

## Summary

Geometric mean over all workloads of the time factor to phoxtrot (above 1: phoxtrot is faster), before and after:

| API | Saxon-HE 12.10 | Saxon-HE 13.1 | Dagný 1.0.0 |
|---|---:|---:|---:|
| JAXP | 1.51 → 1.61 | 1.54 → 1.63 | 1.37 → 1.40 |
| native | 1.33 → 1.55 | 1.35 → 1.57 | 1.64 → 1.83 |

phoxtrot before and after, in the workloads the suggestions were aimed at (milliseconds per transformation, allocation in MB):

| API | Case | Lines | Before | After | Change | Allocation | Fastest other after |
|---|---|---:|---:|---:|---:|---|---|
| native | `descendant` | 200 | 2.49 | 0.43 | -83 % | 6.91 → 0.87 | Dagný 0.87 |
| jaxp | `descendant` | 200 | 2.87 | 0.73 | -74 % | 7.56 → 1.58 | Dagný 1.07 |
| native | `identity` | 10,000 | 24.48 | 12.78 | -48 % | 102.3 → 39.8 | Dagný 18.25 |
| jaxp | `identity` | 10,000 | 32.36 | 26.22 | -19 % | 111.9 → 71.6 | Dagný 35.74 |
| native | `keys` | 10,000 | 3.46 | 2.68 | -22 % | 13.09 → 4.18 | Saxon 12 1.88 |
| native | `muenchian` | 10,000 | 1.65 | 1.17 | -29 % | 6.93 → 3.35 | Saxon 12 0.88 |
| native | `dispatch` | 10,000 | 14.01 | 11.27 | -20 % | 48.5 → 33.1 | Saxon 12 7.71 |
| native | `serialize-html` | 10,000 | 10.79 | 8.20 | -24 % | 41.5 → 29.5 | Dagný 7.92 |
| native | `serialize-xml` | 10,000 | 8.65 | 6.92 | -20 % | 31.9 → 30.9 | Saxon 13 8.75 |
| native | `sort` | 10,000 | 5.02 | 4.28 | -15 % | 11.5 → 8.4 | Saxon 13 3.61 |
| native | `recursion` | 10,000 | 19.22 | 17.06 | -11 % | 80.5 → 76.2 | Saxon 12 9.99 |

* `descendant` (S90) is no longer the exception in Schematron: phoxtrot is now faster than all three processors in every Schematron case, except `scope-rules` through JAXP, where it is as fast as Dagný.
* `identity` (S86, and the writer for `native`) is now faster than Dagný and Saxon through both APIs.
* `keys`, `muenchian` and `dispatch` (S87, S88) improved by 20 to 30 % and allocate a third less to two thirds less; Saxon is still 1.3 to 1.5 times faster there through its own API.
* `serialize-html` (S85, S89) is now as fast as Dagný: with `indent="no"` and the default include-content-type, its result is written while it is built (only `head` is held back) and the tree walk of the html checks is gone.
* `native` `identity-rule` got slower (2.39 → 2.76 ms at 1,000 lines, 24.3 → 26.9 ms at 10,000; allocation unchanged), beyond the error of the scores.
  Profiled afterwards (`MainProfile`, the engine before S85 against the current one, two rounds each): most of it came from the change of the measurement, as writing `identity-rule` while it is built was already about 5 to 10 % slower than building the tree first in the old engine.
  The profile showed two flaws, fixed afterwards: `xsl:copy` walked to the root of the source for the base URI of every copied element (about 10 % of the samples; S86 had removed that walk from the built-in rule only), and the drain tested every element case-insensitively for `head`, also with the xml method (about 2 %).
  With both fixes the engine is faster than before S85 on both paths (tree 22.1 to 22.4 against 23.9 to 24.9 ms, writer 23.6 to 24.1 against 25.5 to 27.1 ms, 10,000 lines; `MainProfile` means, not JMH).
  The other increases (`jaxp` `dispatch` at 1,000 lines, `native` `serialize-json` at 10,000 lines, a few Schematron cases through JAXP) are within the error.

## Results: XSLT workloads: JAXP (parse, transform, serialise to a string)

Milliseconds per transformation; in brackets the factor to phoxtrot (above 1: phoxtrot is faster).

| Case | Lines | phoxtrot | saxon12 | saxon13 | dagny |
|---|---:|---:|---:|---:|---:|
| `identity` | 1,000 | 2.57 | 3.85 (1.50) | 3.76 (1.46) | 2.84 (1.10) |
| `identity` | 10,000 | 26.21 | 42.88 (1.64) | 41.73 (1.59) | 35.74 (1.36) |
| `identity-rule` | 1,000 | 3.90 | 4.63 (1.19) | 4.52 (1.16) | 3.88 (0.99) |
| `identity-rule` | 10,000 | 40.75 | 47.23 (1.16) | 47.51 (1.17) | 45.19 (1.11) |
| `dispatch` | 1,000 | 2.73 | 2.46 (0.90) | 2.60 (0.95) | 2.27 (0.83) |
| `dispatch` | 10,000 | 26.75 | 27.70 (1.04) | 28.08 (1.05) | 26.49 (0.99) |
| `keys` | 1,000 | 1.74 | 2.26 (1.30) | 2.30 (1.33) | 1.45 (0.84) |
| `keys` | 10,000 | 17.58 | 25.69 (1.46) | 25.08 (1.43) | 19.38 (1.10) |
| `muenchian` | 1,000 | 1.57 | 1.88 (1.20) | 2.01 (1.28) | 1.30 (0.83) |
| `muenchian` | 10,000 | 15.97 | 20.14 (1.26) | 22.24 (1.39) | 24.54 (1.54) |
| `grouping` | 1,000 | 1.67 | 2.08 (1.25) | 2.15 (1.29) | 1.41 (0.84) |
| `grouping` | 10,000 | 18.99 | 21.67 (1.14) | 22.81 (1.20) | 17.75 (0.94) |
| `sort` | 1,000 | 1.54 | 1.99 (1.29) | 2.05 (1.33) | 1.38 (0.90) |
| `sort` | 10,000 | 17.37 | 22.31 (1.28) | 22.68 (1.31) | 18.36 (1.06) |
| `iterate` | 1,000 | 1.64 | 4.23 (2.58) | 3.57 (2.17) | 2.41 (1.47) |
| `iterate` | 10,000 | 16.08 | 155.7 (9.69) | 172.0 (10.70) | 123.4 (7.68) |
| `recursion` | 1,000 | 2.98 | 2.85 (0.96) | 2.73 (0.92) | 3.28 (1.10) |
| `recursion` | 10,000 | 31.01 | 27.15 (0.88) | 31.62 (1.02) | 35.28 (1.14) |
| `serialize-xml` | 1,000 | 1.93 | 2.61 (1.35) | 2.61 (1.36) | 2.07 (1.08) |
| `serialize-xml` | 10,000 | 20.96 | 27.15 (1.30) | 27.12 (1.29) | 25.21 (1.20) |
| `serialize-html` | 1,000 | 2.10 | 2.87 (1.37) | 2.79 (1.33) | 1.80 (0.86) |
| `serialize-html` | 10,000 | 22.37 | 29.43 (1.32) | 28.99 (1.30) | 22.63 (1.01) |
| `serialize-json` | 1,000 | 2.05 | 3.02 (1.47) | 2.83 (1.38) | 1.74 (0.85) |
| `serialize-json` | 10,000 | 22.55 | 31.07 (1.38) | 29.47 (1.31) | 25.72 (1.14) |

Allocation in MB per transformation (jaxp):

| Case | Lines | phoxtrot | saxon12 | saxon13 | dagny |
|---|---:|---:|---:|---:|---:|
| `identity` | 1,000 | 7.40 | 9.50 | 9.47 | 7.48 |
| `identity` | 10,000 | 71.57 | 93.18 | 93.05 | 78.64 |
| `identity-rule` | 1,000 | 12.01 | 9.87 | 10.53 | 8.84 |
| `identity-rule` | 10,000 | 117.8 | 96.38 | 102.9 | 92.18 |
| `dispatch` | 1,000 | 6.51 | 4.73 | 4.65 | 3.87 |
| `dispatch` | 10,000 | 65.10 | 50.31 | 46.97 | 45.01 |
| `keys` | 1,000 | 3.95 | 4.12 | 4.20 | 4.10 |
| `keys` | 10,000 | 38.92 | 43.45 | 44.26 | 45.50 |
| `muenchian` | 1,000 | 3.82 | 3.04 | 3.16 | 6.97 |
| `muenchian` | 10,000 | 38.09 | 29.64 | 31.58 | 349.8 |
| `grouping` | 1,000 | 5.05 | 3.67 | 3.88 | 4.17 |
| `grouping` | 10,000 | 49.89 | 36.44 | 38.60 | 47.90 |
| `sort` | 1,000 | 4.09 | 2.73 | 2.81 | 3.96 |
| `sort` | 10,000 | 40.41 | 28.40 | 28.73 | 45.95 |
| `iterate` | 1,000 | 4.32 | 9.67 | 4.48 | 4.38 |
| `iterate` | 10,000 | 43.31 | 43.40 | 45.89 | 50.05 |
| `recursion` | 1,000 | 10.73 | 8.06 | 7.71 | 13.04 |
| `recursion` | 10,000 | 108.2 | 72.91 | 75.82 | 136.8 |
| `serialize-xml` | 1,000 | 6.45 | 5.00 | 5.71 | 6.24 |
| `serialize-xml` | 10,000 | 63.66 | 53.68 | 54.65 | 69.47 |
| `serialize-html` | 1,000 | 6.46 | 6.56 | 5.36 | 4.94 |
| `serialize-html` | 10,000 | 63.39 | 65.52 | 52.50 | 56.76 |
| `serialize-json` | 1,000 | 7.58 | 7.70 | 7.16 | 6.83 |
| `serialize-json` | 10,000 | 76.12 | 78.12 | 72.07 | 77.55 |

## Results: XSLT workloads: Native API (document parsed once; transform, serialise to a string)

Milliseconds per transformation; in brackets the factor to phoxtrot (above 1: phoxtrot is faster).

| Case | Lines | phoxtrot | saxon12 | saxon13 | dagny |
|---|---:|---:|---:|---:|---:|
| `identity` | 1,000 | 1.39 | 2.01 (1.44) | 2.05 (1.47) | 1.75 (1.26) |
| `identity` | 10,000 | 12.78 | 22.50 (1.76) | 22.48 (1.76) | 18.25 (1.43) |
| `identity-rule` | 1,000 | 2.76 | 2.79 (1.01) | 2.76 (1.00) | 2.62 (0.95) |
| `identity-rule` | 10,000 | 26.92 | 30.09 (1.12) | 29.32 (1.09) | 28.22 (1.05) |
| `dispatch` | 1,000 | 1.22 | 0.810 (0.66) | 0.799 (0.65) | 1.05 (0.86) |
| `dispatch` | 10,000 | 11.27 | 7.71 (0.68) | 8.41 (0.75) | 11.44 (1.02) |
| `keys` | 1,000 | 0.355 | 0.158 (0.44) | 0.171 (0.48) | 0.365 (1.03) |
| `keys` | 10,000 | 2.68 | 1.88 (0.70) | 2.22 (0.83) | 3.67 (1.37) |
| `muenchian` | 1,000 | 0.147 | 0.085 (0.58) | 0.106 (0.72) | 0.194 (1.31) |
| `muenchian` | 10,000 | 1.17 | 0.875 (0.75) | 1.07 (0.92) | 10.33 (8.82) |
| `grouping` | 1,000 | 0.396 | 0.320 (0.81) | 0.327 (0.83) | 0.327 (0.83) |
| `grouping` | 10,000 | 4.09 | 2.96 (0.72) | 3.41 (0.83) | 3.55 (0.87) |
| `sort` | 1,000 | 0.291 | 0.247 (0.85) | 0.249 (0.85) | 0.279 (0.96) |
| `sort` | 10,000 | 4.28 | 4.49 (1.05) | 3.60 (0.84) | 4.06 (0.95) |
| `iterate` | 1,000 | 0.320 | 2.58 (8.05) | 1.65 (5.17) | 1.34 (4.19) |
| `iterate` | 10,000 | 3.55 | 273.4 (77.07) | 148.0 (41.72) | 108.5 (30.57) |
| `recursion` | 1,000 | 1.66 | 1.00 (0.61) | 1.01 (0.61) | 2.19 (1.32) |
| `recursion` | 10,000 | 17.06 | 9.99 (0.59) | 10.28 (0.60) | 22.70 (1.33) |
| `serialize-xml` | 1,000 | 0.735 | 0.804 (1.09) | 0.903 (1.23) | 0.922 (1.25) |
| `serialize-xml` | 10,000 | 6.92 | 9.13 (1.32) | 8.75 (1.26) | 9.64 (1.39) |
| `serialize-html` | 1,000 | 0.830 | 1.06 (1.27) | 1.06 (1.28) | 0.755 (0.91) |
| `serialize-html` | 10,000 | 8.20 | 11.47 (1.40) | 10.62 (1.29) | 7.92 (0.97) |
| `serialize-json` | 1,000 | 0.866 | 1.23 (1.42) | 1.12 (1.29) | 0.945 (1.09) |
| `serialize-json` | 10,000 | 9.36 | 11.79 (1.26) | 11.47 (1.22) | 9.28 (0.99) |

Allocation in MB per transformation (native):

| Case | Lines | phoxtrot | saxon12 | saxon13 | dagny |
|---|---:|---:|---:|---:|---:|
| `identity` | 1,000 | 4.22 | 7.46 | 7.45 | 4.30 |
| `identity` | 10,000 | 39.83 | 72.02 | 72.60 | 40.74 |
| `identity-rule` | 1,000 | 8.83 | 7.83 | 8.51 | 5.66 |
| `identity-rule` | 10,000 | 86.04 | 75.70 | 74.75 | 54.29 |
| `dispatch` | 1,000 | 3.33 | 3.33 | 2.63 | 0.717 |
| `dispatch` | 10,000 | 33.12 | 29.63 | 26.52 | 7.81 |
| `keys` | 1,000 | 0.473 | 0.805 | 0.839 | 0.920 |
| `keys` | 10,000 | 4.18 | 10.05 | 11.01 | 7.23 |
| `muenchian` | 1,000 | 0.347 | 0.517 | 0.610 | 3.73 |
| `muenchian` | 10,000 | 3.35 | 5.02 | 6.06 | 312.1 |
| `grouping` | 1,000 | 1.84 | 1.65 | 1.85 | 1.05 |
| `grouping` | 10,000 | 16.95 | 15.76 | 18.15 | 10.35 |
| `sort` | 1,000 | 0.886 | 0.713 | 0.809 | 0.776 |
| `sort` | 10,000 | 8.43 | 7.97 | 7.80 | 7.84 |
| `iterate` | 1,000 | 1.11 | 7.71 | 2.50 | 1.22 |
| `iterate` | 10,000 | 11.33 | 567.9 | 25.44 | 12.26 |
| `recursion` | 1,000 | 7.52 | 5.26 | 5.88 | 11.23 |
| `recursion` | 10,000 | 76.17 | 56.07 | 58.51 | 107.0 |
| `serialize-xml` | 1,000 | 3.16 | 3.07 | 3.44 | 3.10 |
| `serialize-xml` | 10,000 | 30.85 | 31.41 | 35.57 | 30.44 |
| `serialize-html` | 1,000 | 3.01 | 4.56 | 3.48 | 1.74 |
| `serialize-html` | 10,000 | 29.48 | 44.36 | 33.01 | 18.81 |
| `serialize-json` | 1,000 | 4.40 | 5.79 | 5.18 | 3.74 |
| `serialize-json` | 10,000 | 44.37 | 56.49 | 52.10 | 38.40 |

## Results: Schematron workloads: JAXP (parse, transform, serialise to a string)

Milliseconds per transformation; in brackets the factor to phoxtrot (above 1: phoxtrot is faster).

| Case | Lines | phoxtrot | saxon12 | saxon13 | dagny |
|---|---:|---:|---:|---:|---:|
| `skeleton` | 200 | 1.26 | 3.21 (2.56) | 3.64 (2.90) | 2.67 (2.13) |
| `codelist` | 200 | 0.907 | 1.72 (1.89) | 2.09 (2.31) | 1.57 (1.73) |
| `parent` | 200 | 0.739 | 3.04 (4.11) | 3.30 (4.46) | 1.42 (1.93) |
| `descendant` | 200 | 0.731 | 4.74 (6.48) | 4.03 (5.52) | 1.07 (1.46) |
| `samepath` | 200 | 0.906 | 1.30 (1.43) | 1.50 (1.66) | 1.14 (1.26) |
| `scope-rules` | 200 | 0.599 | 0.778 (1.30) | 0.801 (1.34) | 0.600 (1.00) |
| `scope-paths` | 200 | 0.599 | 1.84 (3.08) | 1.55 (2.58) | 3.24 (5.41) |
| `scope-names` | 200 | 0.617 | 1.52 (2.46) | 1.25 (2.02) | 2.00 (3.24) |
| `values` | 200 | 1.12 | 1.55 (1.39) | 1.74 (1.55) | 18.13 (16.18) |

Allocation in MB per transformation (jaxp):

| Case | Lines | phoxtrot | saxon12 | saxon13 | dagny |
|---|---:|---:|---:|---:|---:|
| `skeleton` | 200 | 3.75 | 12.01 | 15.62 | 12.92 |
| `codelist` | 200 | 2.60 | 6.26 | 8.08 | 7.57 |
| `parent` | 200 | 1.62 | 4.61 | 5.18 | 4.49 |
| `descendant` | 200 | 1.58 | 2.53 | 2.98 | 2.39 |
| `samepath` | 200 | 2.91 | 4.46 | 5.63 | 6.88 |
| `scope-rules` | 200 | 1.24 | 2.10 | 2.16 | 2.12 |
| `scope-paths` | 200 | 1.57 | 3.07 | 3.13 | 25.35 |
| `scope-names` | 200 | 1.57 | 2.99 | 3.13 | 13.96 |
| `values` | 200 | 3.29 | 5.67 | 5.11 | 71.27 |

## Results: Schematron workloads: Native API (document parsed once; transform, serialise to a string)

Milliseconds per transformation; in brackets the factor to phoxtrot (above 1: phoxtrot is faster).

| Case | Lines | phoxtrot | saxon12 | saxon13 | dagny |
|---|---:|---:|---:|---:|---:|
| `skeleton` | 200 | 0.933 | 2.65 (2.84) | 3.28 (3.51) | 2.35 (2.52) |
| `codelist` | 200 | 0.506 | 1.35 (2.66) | 1.76 (3.48) | 1.36 (2.69) |
| `parent` | 200 | 0.409 | 2.47 (6.03) | 2.94 (7.18) | 1.16 (2.84) |
| `descendant` | 200 | 0.430 | 3.16 (7.36) | 3.66 (8.52) | 0.873 (2.03) |
| `samepath` | 200 | 0.561 | 0.917 (1.63) | 1.33 (2.37) | 0.939 (1.67) |
| `scope-rules` | 200 | 0.282 | 0.355 (1.26) | 0.437 (1.55) | 0.333 (1.18) |
| `scope-paths` | 200 | 0.310 | 1.50 (4.83) | 1.22 (3.94) | 1.99 (6.43) |
| `scope-names` | 200 | 0.299 | 1.12 (3.75) | 0.813 (2.72) | 1.45 (4.84) |
| `values` | 200 | 0.603 | 0.918 (1.52) | 1.07 (1.78) | 17.45 (28.92) |

Allocation in MB per transformation (native):

| Case | Lines | phoxtrot | saxon12 | saxon13 | dagny |
|---|---:|---:|---:|---:|---:|
| `skeleton` | 200 | 3.12 | 11.58 | 15.19 | 12.42 |
| `codelist` | 200 | 1.95 | 5.83 | 7.60 | 7.15 |
| `parent` | 200 | 0.875 | 4.09 | 4.71 | 3.96 |
| `descendant` | 200 | 0.869 | 2.09 | 2.56 | 1.82 |
| `samepath` | 200 | 2.20 | 3.93 | 5.23 | 6.35 |
| `scope-rules` | 200 | 0.531 | 1.69 | 1.73 | 1.61 |
| `scope-paths` | 200 | 0.924 | 2.59 | 2.71 | 12.73 |
| `scope-names` | 200 | 0.918 | 2.56 | 2.72 | 9.59 |
| `values` | 200 | 2.36 | 5.41 | 4.81 | 70.68 |
