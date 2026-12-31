# phoxtrot 0.7.0-SNAPSHOT compared with Saxon-HE 13 and Dagný (2026-12-31)

The comparison of `2026-12-30-processor-comparison-s85-s90.md` run again with the current engine (the `identity-rule` fixes and the findings of the scaling probe), with the same workloads, documents and settings.
Saxon-HE 12 is left out: it was within a few percent of Saxon-HE 13 in both earlier runs.
Raw data: `2026-12-31-processor-comparison.csv` (milliseconds and allocation per transformation, with the JMH error).

## Setup

* phoxtrot `0.7.0-SNAPSHOT` at `8e5bb0e5`, Saxon-HE 13.1, Dagný 1.0.0.
  No newer release of Saxon-HE or Dagný was on Maven Central.
* Apple M5 (10 cores), 24 GB, macOS; Temurin 25.0.5.1 for all three processors.
* JMH 1.37, one fork per benchmark, 5 warm-up and 5 measurement iterations of 1 second, `-Xmx3g -Xss8m`, `-prof gc`; the processors ran one after the other on a quiet machine (10:01 to 10:36).
* Every result was checked once against the result computed in Java before the measurement, all benchmarks of every processor passed.

As before, a change below about 10 to 15 % is within the error of a single run.

## Summary

Geometric mean over all workloads of the time factor to phoxtrot (above 1: phoxtrot is faster), 2026-12-30 after S85 to S90 and today:

| API | Saxon-HE 13.1 | Dagný 1.0.0 |
|---|---:|---:|
| JAXP | 1.63 → 1.64 | 1.40 → 1.45 |
| native | 1.57 → 1.56 | 1.83 → 1.91 |

The geometric mean of the times of each processor against its own times of 2026-12-30 is 1.00 for phoxtrot and Saxon-HE 13 and 1.04 for Dagný: no change beyond the error.

phoxtrot cases that changed by more than 12 % (milliseconds per transformation):

| API | Case | Lines | 2026-12-30 | Today | Change |
|---|---|---:|---:|---:|---:|
| native | `descendant` (Schematron) | 200 | 0.430 | 0.329 | -23 % |
| native | `values` (Schematron) | 200 | 0.603 | 0.508 | -16 % |
| native | `identity-rule` | 10,000 | 26.92 | 22.85 | -15 % |
| native | `identity-rule` | 1,000 | 2.76 | 2.40 | -13 % |
| native | `serialize-json` | 10,000 | 9.36 | 8.13 | -13 % |
| native | `iterate` | 10,000 | 3.55 | 3.12 | -12 % |
| native | `dispatch` | 1,000 | 1.22 | 1.39 | +14 % |
| native | `skeleton` (Schematron) | 200 | 0.933 | 1.060 | +14 % |
| native | `serialize-json` | 1,000 | 0.866 | 1.147 | +33 % |

* `identity-rule` gained what the two fixes after the run of 2026-12-30 promised (`xsl:copy` without the walk to the root for the base URI, the drain without the case-insensitive `head` test): it is now faster than Saxon-HE 13 and Dagný through both APIs.
* `serialize-json` at 1,000 lines is noise: one measurement iteration was an outlier (error ±2.62 ms on 1.15 ms).
* `dispatch` and `skeleton` through the native API are about 14 % slower with small errors (±0.10 and ±0.015 ms), but unchanged through JAXP and `dispatch` at 10,000 lines only 8 % slower (within its error).
  Both select template rules through the mode's rule index, which the scaling probe changed (the value index merges its lists on first use, `Mode.ValueIndex._getRulesFor`); whether that costs time here is not established by this run.
* Where the others stay ahead through their own API: Saxon in `dispatch` (0.59 to 0.70), `keys` (0.53 to 0.80), `muenchian`, `grouping`, `sort` and `recursion` (0.57 to 0.88); Dagný in `dispatch`, `grouping`, `sort` and `serialize-json` at 1,000 lines.
* phoxtrot stays faster than both in every Schematron case and in `iterate` (35 to 42 times at 10,000 lines through the native API).

## Results: XSLT workloads: JAXP (parse, transform, serialise to a string)

Milliseconds per transformation; in brackets the factor to phoxtrot (above 1: phoxtrot is faster).

| Case | Lines | phoxtrot | saxon13 | dagny |
|---|---:|---:|---:|---:|
| `identity` | 1,000 | 2.70 | 3.87 (1.43) | 3.00 (1.11) |
| `identity` | 10,000 | 27.33 | 40.82 (1.49) | 38.53 (1.41) |
| `identity-rule` | 1,000 | 3.70 | 4.91 (1.33) | 4.00 (1.08) |
| `identity-rule` | 10,000 | 38.37 | 47.05 (1.23) | 44.24 (1.15) |
| `dispatch` | 1,000 | 2.73 | 2.65 (0.97) | 2.45 (0.90) |
| `dispatch` | 10,000 | 26.10 | 27.01 (1.03) | 26.22 (1.00) |
| `keys` | 1,000 | 1.80 | 2.35 (1.30) | 1.52 (0.84) |
| `keys` | 10,000 | 18.07 | 24.56 (1.36) | 19.69 (1.09) |
| `muenchian` | 1,000 | 1.53 | 2.01 (1.31) | 1.41 (0.92) |
| `muenchian` | 10,000 | 16.65 | 20.99 (1.26) | 24.52 (1.47) |
| `grouping` | 1,000 | 1.59 | 2.14 (1.34) | 1.43 (0.90) |
| `grouping` | 10,000 | 18.16 | 22.61 (1.25) | 19.17 (1.06) |
| `sort` | 1,000 | 1.54 | 2.04 (1.33) | 1.39 (0.90) |
| `sort` | 10,000 | 17.13 | 23.05 (1.35) | 19.68 (1.15) |
| `iterate` | 1,000 | 1.63 | 3.62 (2.22) | 2.41 (1.48) |
| `iterate` | 10,000 | 15.97 | 150.7 (9.43) | 122.6 (7.67) |
| `recursion` | 1,000 | 2.82 | 2.83 (1.00) | 3.33 (1.18) |
| `recursion` | 10,000 | 32.12 | 28.73 (0.89) | 36.49 (1.14) |
| `serialize-xml` | 1,000 | 1.94 | 2.69 (1.39) | 2.01 (1.04) |
| `serialize-xml` | 10,000 | 19.22 | 27.72 (1.44) | 25.61 (1.33) |
| `serialize-html` | 1,000 | 2.10 | 2.84 (1.35) | 1.89 (0.90) |
| `serialize-html` | 10,000 | 20.88 | 29.88 (1.43) | 23.78 (1.14) |
| `serialize-json` | 1,000 | 2.11 | 2.91 (1.38) | 1.83 (0.87) |
| `serialize-json` | 10,000 | 22.59 | 30.29 (1.34) | 29.59 (1.31) |

Allocation in MB per transformation (jaxp):

| Case | Lines | phoxtrot | saxon13 | dagny |
|---|---:|---:|---:|---:|
| `identity` | 1,000 | 7.98 | 9.47 | 7.48 |
| `identity` | 10,000 | 77.33 | 93.05 | 78.64 |
| `identity-rule` | 1,000 | 12.11 | 10.53 | 8.84 |
| `identity-rule` | 10,000 | 118.7 | 95.20 | 92.18 |
| `dispatch` | 1,000 | 6.51 | 4.65 | 3.90 |
| `dispatch` | 10,000 | 65.10 | 46.97 | 45.01 |
| `keys` | 1,000 | 3.95 | 4.20 | 4.10 |
| `keys` | 10,000 | 38.92 | 44.26 | 45.82 |
| `muenchian` | 1,000 | 3.82 | 3.16 | 6.97 |
| `muenchian` | 10,000 | 38.09 | 31.58 | 349.8 |
| `grouping` | 1,000 | 5.05 | 3.88 | 4.17 |
| `grouping` | 10,000 | 49.89 | 38.60 | 47.90 |
| `sort` | 1,000 | 4.09 | 2.81 | 3.96 |
| `sort` | 10,000 | 40.41 | 28.73 | 45.95 |
| `iterate` | 1,000 | 4.32 | 4.48 | 4.38 |
| `iterate` | 10,000 | 43.31 | 45.89 | 50.05 |
| `recursion` | 1,000 | 10.73 | 7.90 | 13.04 |
| `recursion` | 10,000 | 108.2 | 73.32 | 136.8 |
| `serialize-xml` | 1,000 | 6.45 | 5.67 | 6.24 |
| `serialize-xml` | 10,000 | 63.66 | 57.26 | 69.47 |
| `serialize-html` | 1,000 | 6.41 | 5.40 | 4.94 |
| `serialize-html` | 10,000 | 63.39 | 52.79 | 56.76 |
| `serialize-json` | 1,000 | 7.58 | 7.18 | 6.83 |
| `serialize-json` | 10,000 | 76.28 | 72.55 | 76.91 |

## Results: XSLT workloads: Native API (document parsed once; transform, serialise to a string)

Milliseconds per transformation; in brackets the factor to phoxtrot (above 1: phoxtrot is faster).

| Case | Lines | phoxtrot | saxon13 | dagny |
|---|---:|---:|---:|---:|
| `identity` | 1,000 | 1.55 | 2.09 (1.35) | 1.83 (1.19) |
| `identity` | 10,000 | 13.18 | 22.53 (1.71) | 17.88 (1.36) |
| `identity-rule` | 1,000 | 2.40 | 2.71 (1.13) | 2.74 (1.14) |
| `identity-rule` | 10,000 | 22.85 | 28.00 (1.23) | 28.68 (1.26) |
| `dispatch` | 1,000 | 1.39 | 0.815 (0.59) | 1.06 (0.76) |
| `dispatch` | 10,000 | 12.17 | 8.50 (0.70) | 10.75 (0.88) |
| `keys` | 1,000 | 0.329 | 0.176 (0.53) | 0.339 (1.03) |
| `keys` | 10,000 | 2.70 | 2.17 (0.80) | 4.60 (1.71) |
| `muenchian` | 1,000 | 0.146 | 0.100 (0.69) | 0.241 (1.65) |
| `muenchian` | 10,000 | 1.25 | 1.02 (0.82) | 10.23 (8.17) |
| `grouping` | 1,000 | 0.417 | 0.337 (0.81) | 0.326 (0.78) |
| `grouping` | 10,000 | 4.22 | 3.51 (0.83) | 3.58 (0.85) |
| `sort` | 1,000 | 0.312 | 0.238 (0.76) | 0.287 (0.92) |
| `sort` | 10,000 | 4.44 | 3.91 (0.88) | 4.14 (0.93) |
| `iterate` | 1,000 | 0.328 | 1.72 (5.23) | 3.46 (10.52) |
| `iterate` | 10,000 | 3.12 | 130.5 (41.89) | 109.1 (35.02) |
| `recursion` | 1,000 | 1.59 | 1.08 (0.68) | 2.30 (1.44) |
| `recursion` | 10,000 | 18.65 | 10.61 (0.57) | 23.29 (1.25) |
| `serialize-xml` | 1,000 | 0.696 | 0.942 (1.35) | 0.962 (1.38) |
| `serialize-xml` | 10,000 | 6.87 | 9.23 (1.34) | 9.76 (1.42) |
| `serialize-html` | 1,000 | 0.828 | 1.01 (1.22) | 0.751 (0.91) |
| `serialize-html` | 10,000 | 8.72 | 10.97 (1.26) | 8.26 (0.95) |
| `serialize-json` | 1,000 | 1.15 | 1.13 (0.99) | 0.722 (0.63) |
| `serialize-json` | 10,000 | 8.13 | 11.52 (1.42) | 9.66 (1.19) |

Allocation in MB per transformation (native):

| Case | Lines | phoxtrot | saxon13 | dagny |
|---|---:|---:|---:|---:|
| `identity` | 1,000 | 4.79 | 7.45 | 4.30 |
| `identity` | 10,000 | 45.59 | 71.87 | 40.74 |
| `identity-rule` | 1,000 | 8.93 | 8.51 | 5.66 |
| `identity-rule` | 10,000 | 87.00 | 74.75 | 54.29 |
| `dispatch` | 1,000 | 3.31 | 2.63 | 0.789 |
| `dispatch` | 10,000 | 33.12 | 27.00 | 7.09 |
| `keys` | 1,000 | 0.473 | 0.839 | 0.920 |
| `keys` | 10,000 | 4.18 | 10.90 | 7.55 |
| `muenchian` | 1,000 | 0.347 | 0.610 | 3.73 |
| `muenchian` | 10,000 | 3.35 | 6.06 | 312.2 |
| `grouping` | 1,000 | 1.84 | 1.85 | 1.05 |
| `grouping` | 10,000 | 16.95 | 18.15 | 10.35 |
| `sort` | 1,000 | 0.822 | 0.809 | 0.776 |
| `sort` | 10,000 | 8.43 | 8.04 | 7.84 |
| `iterate` | 1,000 | 1.11 | 2.50 | 1.22 |
| `iterate` | 10,000 | 11.33 | 25.48 | 12.26 |
| `recursion` | 1,000 | 7.84 | 5.88 | 11.23 |
| `recursion` | 10,000 | 76.17 | 58.51 | 111.5 |
| `serialize-xml` | 1,000 | 3.16 | 3.29 | 3.10 |
| `serialize-xml` | 10,000 | 30.85 | 33.12 | 30.44 |
| `serialize-html` | 1,000 | 3.04 | 3.48 | 1.74 |
| `serialize-html` | 10,000 | 29.49 | 33.47 | 18.57 |
| `serialize-json` | 1,000 | 4.37 | 5.18 | 3.74 |
| `serialize-json` | 10,000 | 44.53 | 52.10 | 38.40 |

## Results: Schematron workloads: JAXP (parse, transform, serialise to a string)

Milliseconds per transformation; in brackets the factor to phoxtrot (above 1: phoxtrot is faster).

| Case | Lines | phoxtrot | saxon13 | dagny |
|---|---:|---:|---:|---:|
| `skeleton` | 200 | 1.21 | 3.58 (2.96) | 2.73 (2.26) |
| `codelist` | 200 | 0.909 | 2.11 (2.32) | 1.56 (1.71) |
| `parent` | 200 | 0.735 | 3.33 (4.53) | 1.42 (1.93) |
| `descendant` | 200 | 0.756 | 4.06 (5.37) | 1.08 (1.43) |
| `samepath` | 200 | 0.874 | 1.50 (1.72) | 1.18 (1.35) |
| `scope-rules` | 200 | 0.614 | 0.801 (1.30) | 0.615 (1.00) |
| `scope-paths` | 200 | 0.596 | 1.58 (2.65) | 3.15 (5.29) |
| `scope-names` | 200 | 0.594 | 1.22 (2.06) | 2.02 (3.41) |
| `values` | 200 | 1.08 | 1.74 (1.61) | 18.37 (17.09) |

Allocation in MB per transformation (jaxp):

| Case | Lines | phoxtrot | saxon13 | dagny |
|---|---:|---:|---:|---:|
| `skeleton` | 200 | 3.75 | 15.62 | 12.93 |
| `codelist` | 200 | 2.60 | 8.09 | 7.57 |
| `parent` | 200 | 1.62 | 5.18 | 4.51 |
| `descendant` | 200 | 1.58 | 2.98 | 2.44 |
| `samepath` | 200 | 2.90 | 5.75 | 6.88 |
| `scope-rules` | 200 | 1.24 | 2.16 | 2.12 |
| `scope-paths` | 200 | 1.57 | 3.13 | 25.35 |
| `scope-names` | 200 | 1.57 | 3.04 | 13.96 |
| `values` | 200 | 3.04 | 5.11 | 71.27 |

## Results: Schematron workloads: Native API (document parsed once; transform, serialise to a string)

Milliseconds per transformation; in brackets the factor to phoxtrot (above 1: phoxtrot is faster).

| Case | Lines | phoxtrot | saxon13 | dagny |
|---|---:|---:|---:|---:|
| `skeleton` | 200 | 1.06 | 3.33 (3.14) | 2.45 (2.31) |
| `codelist` | 200 | 0.526 | 1.66 (3.16) | 1.37 (2.60) |
| `parent` | 200 | 0.451 | 2.84 (6.28) | 1.17 (2.59) |
| `descendant` | 200 | 0.329 | 3.66 (11.12) | 0.905 (2.75) |
| `samepath` | 200 | 0.552 | 1.10 (2.00) | 0.952 (1.73) |
| `scope-rules` | 200 | 0.282 | 0.425 (1.51) | 0.327 (1.16) |
| `scope-paths` | 200 | 0.314 | 1.23 (3.92) | 2.17 (6.89) |
| `scope-names` | 200 | 0.309 | 0.862 (2.79) | 1.55 (5.02) |
| `values` | 200 | 0.508 | 1.10 (2.16) | 18.05 (35.52) |

Allocation in MB per transformation (native):

| Case | Lines | phoxtrot | saxon13 | dagny |
|---|---:|---:|---:|---:|
| `skeleton` | 200 | 3.10 | 15.19 | 12.41 |
| `codelist` | 200 | 1.95 | 7.66 | 7.06 |
| `parent` | 200 | 0.914 | 4.62 | 3.89 |
| `descendant` | 200 | 0.869 | 2.56 | 1.93 |
| `samepath` | 200 | 2.20 | 5.23 | 6.36 |
| `scope-rules` | 200 | 0.537 | 1.74 | 1.61 |
| `scope-paths` | 200 | 0.918 | 2.67 | 16.02 |
| `scope-names` | 200 | 0.918 | 2.71 | 9.59 |
| `values` | 200 | 2.11 | 4.83 | 70.68 |
