# The phive-rules benchmark with phoxtrot 0.5.2 (S62 task 8, 2026-12-05)

Every Schematron XSLT of the phive-rules modules, run through phive's `ValidationExecutorSchematron` (ph-schematron
11.2.0, prebuilt XSLT, SVRL as DOM) on the test files of its VES (at most 12), Saxon-HE 13.1 against the released
phoxtrot 0.5.2 JARs (put in front of the 0.5.1 JARs on the class path of the modules). Harness:
`2026-12-05-phive-rules-S62All.java.txt` (the harness of 2026-12-04, `2026-12-04-phive-rules-XsltProcessorBenchmarkTest.java.txt`,
with a warm-up of at least 2 s and 3 rounds per processor and XSLT before the 5 measured rounds; one JVM per module,
JDK 21, `-Xmx3g`, Saxon and phoxtrot alternating which goes first). Values are the median round over all files of an
XSLT. Data: `2026-12-05-phive-rules-saxon-vs-phoxtrot-0.5.2.csv` (same columns as the earlier runs). One run per
XSLT: below about 1 ms per round, a difference of 10 to 30 % can be noise.

| Run | XSLTs compared | Saxon | phoxtrot | Factor | Saxon more than 5 % faster |
|-----|---------------:|------:|---------:|-------:|---------------------------:|
| 2026-12-04, phoxtrot 0.5.1, no warm-up | 585 | 13,025 ms | 10,946 ms | 0.84 | 221 |
| 2026-12-05, `8ea2054`, warm-up | 585 | 10,440 ms | 7,164 ms | 0.69 | 109 |
| 2026-12-05, phoxtrot 0.5.2, warm-up | 585 | 9,934 ms | 6,641 ms | 0.67 | 74 |

The same 11 XSLTs as before have different results: 6 where Saxon reports only a transformation warning, 5 where Saxon
reports "Internal error interpreting Schematron result"; phoxtrot has no result of its own there. All other results and
locations are equal.

Of the 221 XSLTs on which Saxon was more than 5 % faster on 2026-12-04, 176 are no longer (phoxtrot faster, equal, or
at most 5 % slower), 45 still are (22 of them below 1 ms per round on Saxon). 29 XSLTs are now more than 5 % slower on
phoxtrot that were not before (12 of them below 1 ms per round on Saxon); most of them are close to the threshold.

## No longer faster on Saxon (phive-rules can switch these to phoxtrot)

| Module | XSLT | Saxon / phoxtrot 2026-12-04 (ms) | Saxon / phoxtrot 0.5.2 (ms) | Factor 0.5.2 |
|--------|------|------:|------:|-----:|
| cius-ro | `external/schematron/1.0.4/ROeFactura-UBL-validation-Invoice_v1.0.4.xslt` | 7.0 / 8.1 | 3.1 / 2.2 | 0.73 |
| cius-ro | `external/schematron/1.0.8/ROeFactura-UBL-validation-Invoice_v1.0.8.xslt` | 5.9 / 6.9 | 2.8 / 2.5 | 0.89 |
| cius-ro | `external/schematron/1.0.9/ROeFactura-UBL-validation-Invoice_v1.0.9.xslt` | 6.2 / 8.2 | 3.0 / 2.4 | 0.79 |
| ehf | `external/schematron/2018-11/xslt/EHF-UBL-T01.xslt` | 0.8 / 1.4 | 0.4 / 0.4 | 0.92 |
| ehf | `external/schematron/2018-11/xslt/EHF-UBL-T19.xslt` | 0.8 / 0.9 | 0.3 / 0.3 | 1.00 |
| ehf | `external/schematron/2018-11/xslt/EHF-UBL-T77.xslt` | 2.0 / 2.7 | 0.8 / 0.8 | 1.01 |
| ehf | `external/schematron/2018-11/xslt/OPENPEPPOL-UBL-T01.xslt` | 1.0 / 1.1 | 0.4 / 0.3 | 0.82 |
| ehf | `external/schematron/2018-11/xslt/OPENPEPPOL-UBL-T110.xslt` | 5.4 / 7.4 | 1.7 / 1.5 | 0.88 |
| ehf | `external/schematron/2018-11/xslt/OPENPEPPOL-UBL-T14.xslt` | 2.4 / 2.8 | 0.8 / 0.7 | 0.86 |
| ehf | `external/schematron/2018-11/xslt/OPENPEPPOL-UBL-T58.xslt` | 0.4 / 0.6 | 0.1 / 0.1 | 0.97 |
| ehf | `external/schematron/2018-11/xslt/OPENPEPPOL-UBL-T76.xslt` | 0.3 / 0.4 | 0.1 / 0.1 | 0.91 |
| ehf | `external/schematron/2018-11/xslt/OPENPEPPOL-UBL-T77.xslt` | 1.2 / 1.3 | 0.5 / 0.5 | 0.84 |
| ehf | `external/schematron/2019-06/xslt/BIIRULES-UBL-T110.xslt` | 1.7 / 1.9 | 1.2 / 1.1 | 0.98 |
| ehf | `external/schematron/2019-06/xslt/BIIRULES-UBL-T19.xslt` | 0.4 / 0.5 | 0.2 / 0.2 | 0.95 |
| ehf | `external/schematron/2019-06/xslt/BIIRULES-UBL-T58.xslt` | 0.1 / 0.2 | 0.1 / 0.1 | 1.04 |
| ehf | `external/schematron/2019-06/xslt/BIIRULES-UBL-T77.xslt` | 1.0 / 1.6 | 0.6 / 0.5 | 0.91 |
| ehf | `external/schematron/2019-06/xslt/EHF-UBL-T01.xslt` | 0.6 / 1.0 | 0.4 / 0.4 | 0.99 |
| ehf | `external/schematron/2019-06/xslt/EHF-UBL-T110.xslt` | 1.8 / 3.2 | 1.2 / 1.2 | 1.05 |
| ehf | `external/schematron/2019-06/xslt/EHF-UBL-T16.xslt` | 2.2 / 3.0 | 1.4 / 1.4 | 1.03 |
| ehf | `external/schematron/2019-06/xslt/OPENPEPPOL-UBL-T01.xslt` | 0.6 / 0.9 | 0.4 / 0.3 | 0.73 |
| ehf | `external/schematron/2019-06/xslt/OPENPEPPOL-UBL-T110.xslt` | 2.9 / 3.3 | 1.8 / 1.5 | 0.81 |
| ehf | `external/schematron/2019-06/xslt/OPENPEPPOL-UBL-T58.xslt` | 0.2 / 0.2 | 0.1 / 0.1 | 0.90 |
| ehf | `external/schematron/2019-12/xslt/BIIRULES-UBL-T110.xslt` | 1.5 / 2.0 | 1.2 / 1.1 | 0.99 |
| ehf | `external/schematron/2019-12/xslt/BIIRULES-UBL-T14.xslt` | 1.0 / 1.2 | 0.8 / 0.6 | 0.71 |
| ehf | `external/schematron/2019-12/xslt/BIIRULES-UBL-T19.xslt` | 0.3 / 0.3 | 0.2 / 0.2 | 1.05 |
| ehf | `external/schematron/2019-12/xslt/BIIRULES-UBL-T77.xslt` | 0.9 / 1.2 | 0.6 / 0.6 | 0.90 |
| ehf | `external/schematron/2019-12/xslt/EHF-UBL-T01.xslt` | 0.5 / 0.6 | 0.4 / 0.4 | 0.96 |
| ehf | `external/schematron/2019-12/xslt/EHF-UBL-T16.xslt` | 1.8 / 2.0 | 1.4 / 1.5 | 1.05 |
| ehf | `external/schematron/2019-12/xslt/EHF-UBL-T58.xslt` | 0.1 / 0.2 | 0.1 / 0.1 | 0.94 |
| ehf | `external/schematron/2019-12/xslt/EHF-UBL-T76.xslt` | 0.2 / 0.3 | 0.1 / 0.1 | 1.04 |
| ehf | `external/schematron/2019-12/xslt/OPENPEPPOL-UBL-T01.xslt` | 0.5 / 0.5 | 0.4 / 0.3 | 0.80 |
| ehf | `external/schematron/2019-12/xslt/OPENPEPPOL-UBL-T110.xslt` | 2.5 / 3.2 | 1.8 / 1.5 | 0.87 |
| ehf | `external/schematron/2019-12/xslt/OPENPEPPOL-UBL-T76.xslt` | 0.2 / 0.3 | 0.1 / 0.1 | 0.91 |
| ehf | `external/schematron/2020-03/xslt/advanced-ordering-3.0/EHF-P09-3.0-ORDER-INITIATION.xslt` | 5.6 / 7.5 | 2.4 / 1.3 | 0.54 |
| ehf | `external/schematron/2020-03/xslt/catalogue-3.0/EHF-CATALOGUE-3.0.xslt` | 3.8 / 4.2 | 2.1 / 1.6 | 0.76 |
| ehf | `external/schematron/2020-03/xslt/despatch-advice-3.0/EHF-DESPATCH-ADVICE-3.0.xslt` | 1.7 / 2.7 | 1.3 / 0.8 | 0.62 |
| ehf | `external/schematron/2020-03/xslt/order-agreement-3.0/EHF-ORDER-AGREEMENT-3.0.xslt` | 2.2 / 2.9 | 1.6 / 1.3 | 0.77 |
| ehf | `external/schematron/2020-03/xslt/ordering-3.0/EHF-ORDER-3.0.xslt` | 3.1 / 4.9 | 2.4 / 1.5 | 0.61 |
| ehf | `external/schematron/2020-03/xslt/punch-out-3.0/EHF-PUNCH-OUT-3.0.xslt` | 1.1 / 1.2 | 1.1 / 0.7 | 0.60 |
| ehf | `external/schematron/2020-03/xslt/reminder-3.0/EHF-P06-3.0-REMINDER.xslt` | 1.5 / 2.0 | 1.1 / 0.6 | 0.55 |
| ehf | `external/schematron/2020-03/xslt/reminder-3.0/REMINDER-CEN-EN16931-UBL.xslt` | 1.6 / 2.1 | 0.7 / 0.5 | 0.78 |
| ehf | `external/schematron/2020-03/xslt/reminder-3.0/REMINDER-PEPPOL-EN16931-UBL.xslt` | 1.1 / 1.8 | 0.7 / 0.5 | 0.67 |
| ehf | `external/schematron/2023-02/xslt/advanced-ordering-3.0/EHF-P09-3.0-ORDER-INITIATION.xslt` | 3.4 / 4.6 | 2.5 / 1.3 | 0.51 |
| ehf | `external/schematron/2023-02/xslt/catalogue-3.0/EHF-CATALOGUE-3.0.xslt` | 2.5 / 4.1 | 2.4 / 1.2 | 0.51 |
| ehf | `external/schematron/2023-02/xslt/catalogue-3.0/EHF-CATALOGUE-RESPONSE-3.0.xslt` | 0.3 / 0.3 | 0.2 / 0.2 | 0.86 |
| ehf | `external/schematron/2023-02/xslt/despatch-advice-3.0/EHF-DESPATCH-ADVICE-3.0.xslt` | 1.8 / 1.9 | 1.5 / 0.8 | 0.50 |
| ehf | `external/schematron/2023-02/xslt/order-agreement-3.0/EHF-ORDER-AGREEMENT-3.0.xslt` | 2.6 / 6.0 | 1.4 / 1.0 | 0.67 |
| ehf | `external/schematron/2023-02/xslt/ordering-3.0/EHF-ORDER-3.0.xslt` | 3.7 / 5.2 | 3.4 / 1.4 | 0.42 |
| ehf | `external/schematron/2023-02/xslt/punch-out-3.0/EHF-PUNCH-OUT-3.0.xslt` | 1.3 / 1.4 | 1.1 / 0.6 | 0.53 |
| ehf | `external/schematron/2023-02/xslt/reminder-3.0/EHF-P06-3.0-REMINDER.xslt` | 1.4 / 1.5 | 1.1 / 0.6 | 0.57 |
| ehf | `external/schematron/2026-09/xslt/advanced-ordering-3.0/EHF-P09-3.0-ORDER-INITIATION.xslt` | 3.6 / 4.3 | 2.6 / 1.3 | 0.49 |
| ehf | `external/schematron/2026-09/xslt/catalogue-3.0/EHF-CATALOGUE-3.0.xslt` | 2.9 / 4.2 | 2.3 / 1.7 | 0.72 |
| ehf | `external/schematron/2026-09/xslt/despatch-advice-3.0/EHF-DESPATCH-ADVICE-3.0.xslt` | 1.5 / 1.7 | 1.3 / 0.8 | 0.60 |
| ehf | `external/schematron/2026-09/xslt/order-agreement-3.0/EHF-ORDER-AGREEMENT-3.0.xslt` | 2.2 / 2.9 | 1.7 / 1.1 | 0.64 |
| ehf | `external/schematron/2026-09/xslt/ordering-3.0/EHF-ORDER-3.0.xslt` | 3.5 / 3.9 | 2.3 / 1.3 | 0.55 |
| ehf | `external/schematron/2026-09/xslt/reminder-3.0/EHF-P06-3.0-REMINDER.xslt` | 1.4 / 1.7 | 1.2 / 0.7 | 0.58 |
| en16931 | `external/schematron/1.0.0/ubl/xslt/EN16931-UBL-model.xslt` | 9.4 / 15.9 | 8.2 / 5.8 | 0.70 |
| en16931 | `external/schematron/1.3.1/cii/xslt/EN16931-CII-validation.xslt` | 10.4 / 14.3 | 6.2 / 6.4 | 1.04 |
| en16931 | `external/schematron/1.3.11/cii/EN16931-CII-validation.xslt` | 9.9 / 16.7 | 9.0 / 6.9 | 0.77 |
| en16931 | `external/schematron/1.3.4/cii/xslt/EN16931-CII-validation.xslt` | 8.6 / 9.5 | 7.6 / 6.2 | 0.82 |
| en16931 | `external/schematron/1.3.5/cii/EN16931-CII-validation.xslt` | 10.7 / 11.4 | 7.7 / 7.2 | 0.94 |
| en16931 | `external/schematron/1.3.6/cii/EN16931-CII-validation.xslt` | 10.9 / 12.0 | 8.4 / 8.7 | 1.05 |
| en16931 | `external/schematron/1.3.7/cii/EN16931-CII-validation.xslt` | 11.9 / 16.0 | 23.3 / 7.9 | 0.34 |
| en16931 | `external/schematron/1.3.8/cii/EN16931-CII-validation.xslt` | 11.7 / 12.4 | 8.4 / 7.1 | 0.85 |
| energieefactuur | `external/schematron/simplerinvoicing/si-ubl-1.2.xslt` | 43.2 / 52.5 | 23.8 / 15.1 | 0.63 |
| france | `external/schematron/ctc/1.3.0/xslt/20260216_BR-FR-CDV-Schematron-CDAR_V1.3.0.xslt` | 11.0 / 13.9 | 4.5 / 4.4 | 0.97 |
| france | `external/schematron/ctc/1.3.1/xslt/20260430_BR-FR-CDV-Schematron-CDAR_V1.3.1.xslt` | 9.6 / 12.7 | 4.2 / 4.0 | 0.95 |
| france | `external/schematron/ctc/1.4.0.03/xslt/20260804_BR-FR-CDV-Schematron-CDAR_V1.4.0.03.xslt` | 7.3 / 9.0 | 4.5 / 3.8 | 0.84 |
| france | `external/schematron/ctc/1.4.0.04/xslt/20260903_BR-FR-CDV-Schematron-CDAR_V1.4.0.04.xslt` | 6.9 / 8.6 | 4.0 / 3.8 | 0.95 |
| france | `external/schematron/ctc/1.4.0/xslt/20260630_BR-FR-CDV-Schematron-CDAR_V1.4.0.xslt` | 7.6 / 9.0 | 4.3 / 4.1 | 0.96 |
| oioubl | `external/schematron/oioubl/1.17.2/xslt/OIOUBL_OrderCancellation_Schematron.xslt` | 0.9 / 1.1 | 0.3 / 0.3 | 0.89 |
| peppol | `external/schematron/mls/1.0.1/xslt/peppol-mls-1.0.1.xslt` | 1.0 / 1.2 | 0.6 / 0.6 | 0.87 |
| peppol | `external/schematron/openpeppol/2025.11/xslt/PEPPOLBIS-T19.xslt` | 2.5 / 2.7 | 1.6 / 1.0 | 0.64 |
| peppol | `external/schematron/openpeppol/2025.11/xslt/PEPPOLBIS-T77.xslt` | 1.0 / 1.2 | 0.8 / 0.5 | 0.66 |
| peppol | `external/schematron/openpeppol/2026.11/xslt/PEPPOLBIS-T114.xslt` | 4.4 / 5.6 | 4.7 / 2.9 | 0.61 |
| peppol | `external/schematron/openpeppol/2026.11/xslt/PEPPOLBIS-T16.xslt` | 7.2 / 8.4 | 8.1 / 4.6 | 0.57 |
| peppol | `external/schematron/openpeppol/2026.11/xslt/PEPPOLBIS-T19.xslt` | 8.3 / 10.8 | 9.5 / 4.8 | 0.50 |
| peppol | `external/schematron/openpeppol/2026.11/xslt/PEPPOLBIS-T58.xslt` | 0.2 / 0.3 | 0.2 / 0.1 | 0.88 |
| peppol | `external/schematron/openpeppol/2026.11/xslt/PEPPOLBIS-T76.xslt` | 2.8 / 3.0 | 2.6 / 1.9 | 0.74 |
| peppol | `external/schematron/openpeppol/2026.11/xslt/PEPPOLBIS-T77.xslt` | 0.9 / 0.9 | 0.9 / 0.6 | 0.66 |
| peppol | `external/schematron/openpeppol/2026.5/xslt/PEPPOLBIS-T110.xslt` | 1.3 / 1.4 | 1.4 / 0.9 | 0.60 |
| peppol | `external/schematron/openpeppol/2026.5/xslt/PEPPOLBIS-T16.xslt` | 9.0 / 10.9 | 8.2 / 4.7 | 0.57 |
| peppol | `external/schematron/openpeppol/2026.5/xslt/PEPPOLBIS-T76.xslt` | 2.9 / 3.1 | 2.9 / 2.3 | 0.81 |
| peppol | `external/schematron/openpeppol/2026.5/xslt/PeppolBIS-Envelope-Rules.xslt` | 2.1 / 3.7 | 0.7 / 0.6 | 0.90 |
| peppol | `external/schematron/peppol-aunz/1.0.11/xslt/AUNZ-PEPPOL-SB-validation.xslt` | 3.9 / 6.3 | 2.0 / 1.6 | 0.79 |
| peppol | `external/schematron/peppol-aunz/1.0.11/xslt/AUNZ-PEPPOL-validation.xslt` | 20.5 / 31.0 | 5.9 / 5.1 | 0.86 |
| peppol | `external/schematron/peppol-aunz/1.0.12/xslt/AUNZ-PEPPOL-validation.xslt` | 11.0 / 15.4 | 6.1 / 4.8 | 0.78 |
| peppol | `external/schematron/peppol-sg/2023.7/xslt/SG-Billing3-UBL.xslt` | 7.6 / 10.2 | 3.7 / 3.5 | 0.95 |
| peppol | `external/schematron/peppol-sg/2023.7/xslt/SG-Subset-CEN-EN16931-UBL.xslt` | 13.9 / 15.4 | 9.9 / 4.5 | 0.45 |
| peppol | `external/schematron/peppol-sg/2023.7/xslt/SG-Subset-PEPPOL-EN16931-UBL.xslt` | 8.8 / 15.9 | 5.5 / 4.4 | 0.80 |
| peppol | `external/schematron/peppol-sg/2026.6/xslt/SG-Subset-PEPPOL-EN16931-UBL.xslt` | 6.5 / 7.2 | 6.6 / 4.8 | 0.72 |
| peppol | `external/schematron/peppol-sg/ob-1.0.2/xslt/SGBIS-TOB.xslt` | 1.7 / 2.7 | 1.2 / 0.9 | 0.74 |
| peppol | `external/schematron/peppol-sg/ob-1.0/xslt/SGBIS-TOB.xslt` | 2.4 / 4.2 | 1.2 / 1.1 | 0.96 |
| peppol | `external/schematron/reporting/tsr/1.0.5/xslt/peppol-transaction-statistics-reporting-1.0.5.xslt` | 1.7 / 2.4 | 1.0 / 1.1 | 1.03 |
| peppol-italy | `external/schematron/peppol-italy/2.2.9/AGID-PEPPOL-T01.xslt` | 37.8 / 45.7 | 12.8 / 9.4 | 0.74 |
| peppol-italy | `external/schematron/peppol-italy/2.2.9/AGID-PEPPOL-T16.xslt` | 34.5 / 38.7 | 11.3 / 6.6 | 0.58 |
| peppol-italy | `external/schematron/peppol-italy/2.3.0/despatch-advice/AGID-PEPPOL-T16.xslt` | 17.9 / 20.7 | 9.2 / 6.5 | 0.71 |
| peppol-italy | `external/schematron/peppol-italy/2.3.0/order-agreement/AGID-PEPPOL-T110.xslt` | 3.2 / 4.0 | 1.8 / 1.3 | 0.69 |
| peppol-italy | `external/schematron/peppol-italy/2.3.0/order-response/AGID-PEPPOL-T76.xslt` | 3.0 / 3.6 | 1.6 / 1.2 | 0.74 |
| peppol-italy | `external/schematron/peppol-italy/2.3.0/order/AGID-PEPPOL-T01.xslt` | 23.1 / 25.0 | 11.8 / 8.5 | 0.72 |
| peppol-italy | `external/schematron/peppol-italy/3.0.2/order-agreement/AGID-PEPPOL-T110.xslt` | 2.7 / 3.4 | 1.9 / 1.4 | 0.74 |
| peppol-italy | `external/schematron/peppol-italy/3.0.2/order-response/AGID-PEPPOL-T76.xslt` | 2.9 / 3.4 | 1.9 / 1.6 | 0.85 |
| peppol-italy | `external/schematron/peppol-italy/3.0.2/order/AGID-PEPPOL-T01.xslt` | 20.1 / 24.3 | 14.2 / 9.1 | 0.64 |
| peppol-italy | `external/schematron/peppol-italy/3.1.0/despatch-advice/AGID-PEPPOL-T16.xslt` | 16.7 / 17.8 | 11.7 / 9.1 | 0.78 |
| peppol-italy | `external/schematron/peppol-italy/3.1.0/order/AGID-PEPPOL-T01.xslt` | 22.5 / 26.1 | 16.0 / 12.2 | 0.76 |
| peppol-italy | `external/schematron/peppol-italy/3.2.1/order-agreement/AGID-PEPPOL-T110.xslt` | 2.3 / 2.5 | 1.9 / 1.5 | 0.77 |
| peppol-italy | `external/schematron/peppol-italy/3.2.1/order/AGID-PEPPOL-T01.xslt` | 18.7 / 21.2 | 15.9 / 10.4 | 0.65 |
| peppol-logistics | `external/schematron/logistics/1.3.1/xslt/PEPPOLBIS-T120.xslt` | 55.2 / 78.5 | 14.8 / 11.2 | 0.76 |
| peppol-logistics | `external/schematron/logistics/1.3.1/xslt/PEPPOLBIS-T122.xslt` | 2.4 / 2.5 | 0.9 / 0.7 | 0.84 |
| peppol-logistics | `external/schematron/logistics/1.3.1/xslt/PEPPOLBIS-T123.xslt` | 15.5 / 17.6 | 5.8 / 3.8 | 0.65 |
| peppol-logistics | `external/schematron/logistics/1.3.1/xslt/PEPPOLBIS-T124.xslt` | 17.6 / 26.4 | 9.6 / 6.3 | 0.65 |
| peppol-logistics | `external/schematron/logistics/1.3.1/xslt/PEPPOLBIS-T126.xslt` | 4.0 / 4.3 | 1.4 / 1.3 | 0.91 |
| peppol-logistics | `external/schematron/logistics/1.3.1/xslt/PEPPOLBIS-T127.xslt` | 7.4 / 9.3 | 3.8 / 3.2 | 0.85 |
| peppol-logistics | `external/schematron/logistics/1.3.1/xslt/PEPPOLBIS-T128.xslt` | 10.0 / 12.9 | 4.6 / 3.6 | 0.77 |
| peppol-logistics | `external/schematron/logistics/1.3.1/xslt/PEPPOLBIS-T129.xslt` | 0.8 / 1.2 | 0.3 / 0.3 | 0.91 |
| peppol-pint | `external/schematron/pint-ae/2026.11/selfbilling/PINT-jurisdiction-aligned-rules.xslt` | 1.9 / 2.1 | 0.6 / 0.6 | 0.91 |
| peppol-pint | `external/schematron/pint-ae/2026.3/billing/PINT-UBL-validation-preprocessed.xslt` | 24.2 / 41.2 | 6.5 / 4.7 | 0.71 |
| peppol-pint | `external/schematron/pint-ae/2026.5/billing/PINT-jurisdiction-aligned-rules.xslt` | 9.9 / 12.2 | 3.1 / 3.0 | 0.97 |
| peppol-pint | `external/schematron/pint-ae/2026.5/selfbilling/PINT-jurisdiction-aligned-rules.xslt` | 1.8 / 1.9 | 0.6 / 0.6 | 0.89 |
| peppol-pint | `external/schematron/pint-aunz/1.1.2/xslt/billing/PINT-jurisdiction-aligned-rules.xslt` | 8.2 / 12.3 | 3.3 / 3.0 | 0.90 |
| peppol-pint | `external/schematron/pint-aunz/1.1.2/xslt/selfbilling/PINT-UBL-validation-preprocessed.xslt` | 6.7 / 8.4 | 4.1 / 3.0 | 0.74 |
| peppol-pint | `external/schematron/pint-aunz/1.1.3/xslt/billing/PINT-jurisdiction-aligned-rules.xslt` | 6.7 / 9.4 | 3.6 / 3.5 | 0.98 |
| peppol-pint | `external/schematron/pint-aunz/1.1.3/xslt/selfbilling/PINT-jurisdiction-aligned-rules.xslt` | 4.6 / 5.0 | 2.2 / 2.3 | 1.04 |
| peppol-pint | `external/schematron/pint-eu/1.1.1/xslt/PINT-EN16931-aligned-rules.xslt` | 11.3 / 12.3 | 7.7 / 4.8 | 0.63 |
| peppol-pint | `external/schematron/pint-jp-ntr/1.0.1/xslt/PINT-jurisdiction-aligned-rules.xslt` | 2.9 / 3.1 | 2.7 / 2.1 | 0.76 |
| peppol-pint | `external/schematron/pint-jp-ntr/1.1.0/xslt/PINT-jurisdiction-aligned-rules.xslt` | 2.8 / 4.4 | 2.7 / 2.1 | 0.76 |
| peppol-pint | `external/schematron/pint-jp/1.0.2/xslt/PINT-jurisdiction-aligned-rules.xslt` | 3.9 / 4.9 | 3.6 / 2.7 | 0.73 |
| peppol-pint | `external/schematron/pint-my/1.0.0/xslt/billing/PINT-jurisdiction-aligned-rules.xslt` | 0.6 / 0.7 | 0.5 / 0.5 | 1.04 |
| peppol-pint | `external/schematron/pint-my/1.2.1/xslt/billing/PINT-jurisdiction-aligned-rules.xslt` | 1.9 / 2.2 | 1.6 / 1.4 | 0.92 |
| peppol-pint | `external/schematron/pint-my/1.3.0/xslt/billing/PINT-jurisdiction-aligned-rules.xslt` | 3.7 / 5.2 | 3.7 / 3.0 | 0.81 |
| peppol-pint | `external/schematron/pint-my/1.3.0/xslt/selfbilling/PINT-jurisdiction-aligned-rules.xslt` | 4.2 / 6.1 | 3.0 / 3.1 | 1.02 |
| peppol-pint | `external/schematron/pint-sg/1.1.0/xslt/PINT-jurisdiction-aligned-rules-inv.xslt` | 4.6 / 5.0 | 4.3 / 3.3 | 0.77 |
| peppol-pint | `external/schematron/pint-sg/1.3.0/xslt/PINT-jurisdiction-aligned-rules.xslt` | 4.6 / 4.8 | 4.0 / 3.5 | 0.88 |
| peppol-pint | `external/schematron/pint-sg/1.4.0/xslt/PINT-jurisdiction-aligned-rules.xslt` | 4.7 / 5.6 | 4.3 / 3.5 | 0.81 |
| peppol-taxdata | `external/schematron/tdd/sk/1.0.0/PEPPOL-EN16931-UBL.xslt` | 9.6 / 10.9 | 3.7 / 2.8 | 0.74 |
| peppol-taxdata | `external/schematron/tdd/sk/1.1.0/Peppol-Slovak Republic-TDD.xslt` | 3.9 / 7.3 | 2.6 / 2.6 | 0.98 |
| peppol-taxdata | `external/schematron/tdd/vida/1.0.0/CEN-EN16931-UBL.xslt` | 11.1 / 17.1 | 6.7 / 5.4 | 0.80 |
| serbia | `external/schematron/1.3.8/ubl/EN16931-UBL-validation.xslt` | 13.2 / 18.9 | 2.6 / 1.9 | 0.72 |
| setu | `external/schematron/setu/1.4.2/xslt/RTE-v1.4-TimeCard.xslt` | 1.7 / 1.8 | 0.7 / 0.6 | 0.89 |
| setu | `external/schematron/setu/1.4/xslt/Assignment-v1.4-Assignment.xslt` | 8.7 / 11.6 | 1.8 / 1.2 | 0.69 |
| setu | `external/schematron/setu/1.4/xslt/OrderingAndSelection-v1.4-StaffingOrder.xslt` | 3.3 / 3.8 | 1.3 / 1.2 | 0.95 |
| setu | `external/schematron/setu/1.4/xslt/RTE-v1.4-TimeCard.xslt` | 1.8 / 2.2 | 0.6 / 0.6 | 0.99 |
| simplerinvoicing | `external/schematron/simplerinvoicing/si-ubl-1.2.3-purchaseorder.xslt` | 8.4 / 9.2 | 3.6 / 3.0 | 0.84 |
| simplerinvoicing | `external/schematron/simplerinvoicing/si-ubl-2.0.xslt` | 19.4 / 21.6 | 8.4 / 5.6 | 0.66 |
| xrechnung | `external/schematron/1.2.0/XRechnung-CII-validation.xslt` | 2.7 / 3.1 | 2.1 / 2.1 | 0.97 |
| xrechnung | `external/schematron/1.3.10/cii/EN16931-CII-validation.xslt` | 12.2 / 14.7 | 7.2 / 6.6 | 0.91 |
| xrechnung | `external/schematron/1.3.10/ubl/EN16931-UBL-validation.xslt` | 13.5 / 16.4 | 9.4 / 5.6 | 0.59 |
| xrechnung | `external/schematron/1.3.11/cii/EN16931-CII-validation.xslt` | 14.9 / 19.8 | 6.5 / 6.0 | 0.92 |
| xrechnung | `external/schematron/1.3.16/cii/EN16931-CII-validation.xslt` | 33.2 / 35.3 | 7.1 / 6.3 | 0.88 |
| xrechnung | `external/schematron/1.3.2/ubl/xslt/EN16931-UBL-validation.xslt` | 317.0 / 360.5 | 316.1 / 229.0 | 0.72 |
| xrechnung | `external/schematron/1.3.3/cii/xslt/EN16931-CII-validation.xslt` | 9.3 / 13.5 | 6.4 / 5.3 | 0.83 |
| xrechnung | `external/schematron/1.3.9/cii/EN16931-CII-validation.xslt` | 11.1 / 12.8 | 6.7 / 6.0 | 0.90 |
| xrechnung | `external/schematron/2.0.1/XRechnung-CII-validation.xslt` | 4.0 / 5.2 | 2.5 / 2.2 | 0.85 |
| xrechnung | `external/schematron/2.1.1/XRechnung-CII-validation.xslt` | 2.0 / 2.3 | 2.4 / 2.1 | 0.86 |
| xrechnung | `external/schematron/2.1.1/XRechnung-UBL-validation-CreditNote.xslt` | 3.1 / 3.8 | 3.0 / 2.4 | 0.79 |
| xrechnung | `external/schematron/2.2.0/XRechnung-CII-validation.xslt` | 3.8 / 4.5 | 2.8 / 2.4 | 0.86 |
| xrechnung | `external/schematron/3.0.0/XRechnung-CII-validation.xslt` | 5.8 / 6.4 | 3.5 / 3.5 | 0.98 |
| xrechnung | `external/schematron/3.0.0/XRechnung-UBL-validation.xslt` | 5.6 / 6.2 | 3.4 / 3.0 | 0.88 |
| xrechnung | `external/schematron/3.0.1/XRechnung-CII-validation.xslt` | 8.9 / 10.1 | 3.6 / 3.5 | 0.97 |
| xrechnung | `external/schematron/3.0.1/XRechnung-UBL-validation.xslt` | 6.8 / 10.1 | 3.5 / 3.0 | 0.84 |
| xrechnung | `external/schematron/3.0.2/XRechnung-UBL-validation.xslt` | 10.5 / 12.2 | 3.9 / 3.1 | 0.79 |
| zatca | `external/schematron/3.4.6/20210819_ZATCA_E-invoice_Validation_Rules.xsl` | 27.0 / 30.9 | 10.7 / 10.3 | 0.97 |
| zugferd | `external/schematron/1.3.1/cii/xslt/EN16931-CII-validation.xslt` | 22.4 / 30.9 | 13.5 / 10.4 | 0.77 |
| zugferd | `external/schematron/2.0.1/zugferd2p0_basicwl_minimum.xslt` | 22.4 / 23.7 | 11.5 / 6.5 | 0.56 |
| zugferd | `external/schematron/2.1/FACTUR-X_BASIC-WL.xslt` | 46.6 / 56.3 | 46.6 / 34.4 | 0.74 |
| zugferd | `external/schematron/2.1/FACTUR-X_EN16931.xslt` | 844.1 / 932.5 | 821.2 / 613.2 | 0.75 |
| zugferd | `external/schematron/2.1/FACTUR-X_EXTENDED.xslt` | 1303.7 / 1540.5 | 1251.1 / 913.0 | 0.73 |
| zugferd | `external/schematron/2.1/FACTUR-X_MINIMUM.xslt` | 14.2 / 15.9 | 11.3 / 8.5 | 0.75 |
| zugferd | `external/schematron/2.3.2/Factur-X_1.07.2_MINIMUM.xslt` | 1.5 / 2.0 | 1.4 / 1.1 | 0.80 |
| zugferd | `external/schematron/2.4/FACTUR-X_BASIC-WL.xslt` | 5.9 / 6.5 | 3.3 / 2.5 | 0.74 |
| zugferd | `external/schematron/2.5.2/FACTUR-X_BASIC.xslt` | 18.6 / 21.5 | 9.2 / 7.4 | 0.80 |
| zugferd | `external/schematron/2.5/FACTUR-X_BASIC-WL.xslt` | 4.1 / 5.1 | 3.1 / 2.7 | 0.87 |
| zugferd | `external/schematron/2.5/FACTUR-X_BASIC.xslt` | 12.1 / 16.8 | 10.2 / 9.5 | 0.93 |
| zugferd | `external/schematron/2.5/FACTUR-X_EN16931.xslt` | 89.2 / 94.8 | 68.9 / 50.0 | 0.73 |
| zugferd | `external/schematron/2.5/FACTUR-X_EXTENDED.xslt` | 136.3 / 196.7 | 114.8 / 112.9 | 0.98 |
| zugferd | `external/schematron/2.5/FACTUR-X_MINIMUM.xslt` | 2.1 / 2.3 | 1.5 / 1.2 | 0.80 |

## Still more than 5 % faster on Saxon

| Module | XSLT | Saxon / phoxtrot 2026-12-04 (ms) | Saxon / phoxtrot 0.5.2 (ms) | Factor 0.5.2 |
|--------|------|------:|------:|-----:|
| ehf | `external/schematron/2018-11/xslt/BIIRULES-UBL-T01.xslt` | 0.6 / 0.8 | 0.2 / 0.2 | 1.18 |
| ehf | `external/schematron/2018-11/xslt/BIIRULES-UBL-T58.xslt` | 0.4 / 0.4 | 0.0 / 0.1 | 1.26 |
| ehf | `external/schematron/2018-11/xslt/BIIRULES-UBL-T76.xslt` | 0.2 / 0.3 | 0.1 / 0.1 | 1.20 |
| ehf | `external/schematron/2018-11/xslt/EHF-UBL-T110.xslt` | 2.6 / 3.5 | 1.2 / 1.3 | 1.09 |
| ehf | `external/schematron/2018-11/xslt/EHF-UBL-T58.xslt` | 0.4 / 0.5 | 0.1 / 0.1 | 1.15 |
| ehf | `external/schematron/2018-11/xslt/EHF-UBL-T76.xslt` | 0.4 / 0.5 | 0.1 / 0.1 | 1.05 |
| ehf | `external/schematron/2019-06/xslt/BIIRULES-UBL-T01.xslt` | 0.4 / 0.4 | 0.2 / 0.2 | 1.22 |
| ehf | `external/schematron/2019-06/xslt/BIIRULES-UBL-T16.xslt` | 0.9 / 1.4 | 0.5 / 0.6 | 1.17 |
| ehf | `external/schematron/2019-06/xslt/BIIRULES-UBL-T76.xslt` | 0.1 / 0.1 | 0.1 / 0.1 | 1.32 |
| ehf | `external/schematron/2019-06/xslt/EHF-UBL-T19.xslt` | 0.5 / 0.5 | 0.3 / 0.3 | 1.07 |
| ehf | `external/schematron/2019-06/xslt/EHF-UBL-T58.xslt` | 0.2 / 0.2 | 0.1 / 0.1 | 1.07 |
| ehf | `external/schematron/2019-06/xslt/OPENPEPPOL-UBL-T76.xslt` | 0.2 / 0.3 | 0.1 / 0.1 | 1.06 |
| ehf | `external/schematron/2019-12/xslt/BIIRULES-UBL-T16.xslt` | 0.8 / 1.2 | 0.5 / 0.6 | 1.16 |
| ehf | `external/schematron/2019-12/xslt/BIIRULES-UBL-T58.xslt` | 0.1 / 0.2 | 0.0 / 0.0 | 1.09 |
| ehf | `external/schematron/2019-12/xslt/BIIRULES-UBL-T76.xslt` | 0.1 / 0.1 | 0.1 / 0.1 | 1.29 |
| ehf | `external/schematron/2019-12/xslt/EHF-UBL-T110.xslt` | 1.6 / 3.1 | 1.2 / 1.4 | 1.15 |
| ehf | `external/schematron/2019-12/xslt/EHF-UBL-T77.xslt` | 1.0 / 1.2 | 0.7 / 0.7 | 1.06 |
| ehf | `external/schematron/2019-12/xslt/OPENPEPPOL-UBL-T58.xslt` | 0.1 / 0.2 | 0.1 / 0.1 | 1.10 |
| ehf | `external/schematron/2026-09/xslt/punch-out-3.0/EHF-PUNCH-OUT-3.0.xslt` | 1.5 / 2.0 | 1.1 / 1.2 | 1.12 |
| en16931 | `external/schematron/1.0.0/cii/xslt/EN16931-CII-validation.xslt` | 31.7 / 42.6 | 7.4 / 8.3 | 1.12 |
| en16931 | `external/schematron/1.2.3/cii/xslt/EN16931-CII-validation.xslt` | 12.9 / 15.5 | 6.7 / 7.1 | 1.07 |
| en16931 | `external/schematron/1.3.0/cii/xslt/EN16931-CII-validation.xslt` | 11.6 / 14.5 | 8.2 / 9.4 | 1.15 |
| isdoc | `external/schematron/isdoc/6.0.1/isdoc-6.0.1.xslt` | 8.9 / 11.0 | 1.0 / 1.2 | 1.16 |
| peppol | `external/schematron/peppol-sg/2024.12/xslt/SG-Billing3-UBL.xslt` | 4.4 / 5.7 | 3.3 / 3.5 | 1.07 |
| peppol | `external/schematron/reporting/tsr/1.0.4/xslt/peppol-transaction-statistics-reporting-1.0.4.xslt` | 2.3 / 3.8 | 1.1 / 1.3 | 1.14 |
| peppol-pint | `external/schematron/pint-ae/2026.3/billing/PINT-jurisdiction-aligned-rules.xslt` | 14.2 / 20.2 | 3.5 / 4.2 | 1.22 |
| peppol-pint | `external/schematron/pint-my/1.1.0/xslt/billing/PINT-jurisdiction-aligned-rules.xslt` | 1.5 / 1.6 | 1.2 / 1.4 | 1.11 |
| peppol-taxdata | `external/schematron/tdd/ae/xslt/peppol-ae-tdd-1.0.1.xslt` | 4.5 / 5.9 | 0.5 / 0.7 | 1.31 |
| peppol-taxdata | `external/schematron/tdd/ae/xslt/peppol-ae-tdd-1.0.2.xslt` | 3.8 / 5.7 | 0.5 / 0.7 | 1.24 |
| peppol-taxdata | `external/schematron/tdd/ae/xslt/peppol-ae-tdd-1.0.3.xslt` | 3.7 / 4.6 | 0.6 / 0.7 | 1.24 |
| peppol-taxdata | `external/schematron/tdd/ae/xslt/peppol-ae-tdd-1.0.5.xslt` | 2.5 / 5.4 | 0.6 / 0.7 | 1.27 |
| peppol-taxdata | `external/schematron/tdd/om/1.0.0/peppol-om-tdd.xslt` | 1.6 / 1.8 | 0.4 / 0.5 | 1.15 |
| peppol-taxdata | `external/schematron/tdd/om/1.0.1/peppol-om-tdd.xslt` | 4.0 / 6.5 | 1.0 / 1.2 | 1.22 |
| peppol-taxdata | `external/schematron/tdd/sk/1.0.0/Peppol-Slovak Republic-TDD.xslt` | 3.2 / 4.3 | 1.2 / 1.4 | 1.18 |
| peppol-taxdata | `external/schematron/tdd/vida/1.0.0/Peppol-ViDA-TDD.xslt` | 4.6 / 7.1 | 2.1 / 2.3 | 1.10 |
| peppol-taxdata | `external/schematron/tdd/vida/1.1.0/Peppol-ViDA-TDD.xslt` | 4.4 / 5.6 | 2.1 / 2.6 | 1.27 |
| svefaktura | `external/schemas/1.0/svenfaktura-1.0-sch.xslt` | 26.4 / 40.4 | 8.9 / 10.6 | 1.19 |
| xrechnung | `external/schematron/1.2.2/XRechnung-CII-validation.xslt` | 2.3 / 2.7 | 1.7 / 1.8 | 1.09 |
| xrechnung | `external/schematron/1.3.0/cii/xslt/EN16931-CII-validation.xslt` | 6.6 / 7.7 | 5.9 / 7.0 | 1.19 |
| xrechnung | `external/schematron/1.3.2/cii/xslt/EN16931-CII-validation.xslt` | 6.2 / 7.0 | 5.6 / 6.7 | 1.20 |
| xrechnung | `external/schematron/2.0.0/XRechnung-CII-validation.xslt` | 2.2 / 2.7 | 2.1 / 2.7 | 1.30 |
| xrechnung | `external/schematron/2.1.1/XRechnung-UBL-validation-Invoice.xslt` | 3.5 / 4.6 | 2.0 / 2.4 | 1.22 |
| xrechnung | `external/schematron/2.2.0/XRechnung-UBL-validation-Invoice.xslt` | 2.8 / 3.2 | 2.1 / 2.2 | 1.06 |
| zatca | `external/schematron/2.3.8/20210819_ZATCA_E-invoice_Validation_Rules.xsl` | 31.4 / 46.2 | 9.4 / 11.2 | 1.19 |
| zugferd | `external/schematron/2.5.2/FACTUR-X_MINIMUM.xslt` | 1.4 / 3.2 | 0.9 / 1.9 | 2.07 |

## Newly more than 5 % faster on Saxon

These were not more than 5 % faster on Saxon on 2026-12-04 (the warm-up changed both sides); measure them again
before drawing a conclusion.

| Module | XSLT | Saxon / phoxtrot 2026-12-04 (ms) | Saxon / phoxtrot 0.5.2 (ms) | Factor 0.5.2 |
|--------|------|------:|------:|-----:|
| cius-dk | `external/schematron/1.17.0/DK-EN16931-UBL.xslt` | 5.2 / 5.3 | 1.8 / 1.9 | 1.06 |
| ehf | `external/schematron/2018-11/xslt/BIIRULES-UBL-T14.xslt` | 2.2 / 1.9 | 0.7 / 0.8 | 1.06 |
| ehf | `external/schematron/2018-11/xslt/EHF-UBL-T16.xslt` | 3.4 / 3.5 | 1.4 / 1.9 | 1.39 |
| ehf | `external/schematron/2018-11/xslt/EHF-UBL-T17.xslt` | 0.6 / 0.4 | 0.1 / 0.1 | 1.13 |
| ehf | `external/schematron/2019-06/xslt/OPENPEPPOL-UBL-T19.xslt` | 0.7 / 0.5 | 0.4 / 0.8 | 2.02 |
| ehf | `external/schematron/2019-12/xslt/BIIRULES-UBL-T01.xslt` | 0.3 / 0.3 | 0.2 / 0.2 | 1.19 |
| ehf | `external/schematron/2019-12/xslt/EHF-UBL-T19.xslt` | 0.4 / 0.4 | 0.3 / 0.3 | 1.08 |
| ehf | `external/schematron/2023-02/xslt/reminder-3.0/REMINDER-PEPPOL-EN16931-UBL.xslt` | 0.9 / 0.8 | 0.7 / 0.7 | 1.07 |
| ehf | `external/schematron/2026-09/xslt/catalogue-3.0/EHF-CATALOGUE-RESPONSE-3.0.xslt` | 0.2 / 0.2 | 0.2 / 0.2 | 1.13 |
| ehf | `external/schematron/2026-09/xslt/payment-request-3.0/EHF-P07-3.0-PAYMENT-REQUEST-3.0.xslt` | 2.4 / 2.0 | 1.5 / 1.9 | 1.28 |
| en16931 | `external/schematron/1.1.0/cii/xslt/EN16931-CII-validation.xslt` | 20.7 / 19.7 | 7.1 / 12.9 | 1.83 |
| isdoc | `external/schematron/isdoc/6.0.2/isdoc-6.0.2.xslt` | 7.2 / 6.4 | 1.4 / 1.7 | 1.18 |
| peppol | `external/schematron/openpeppol/2026.11/xslt/PEPPOLBIS-T115.xslt` | 1.2 / 1.2 | 1.1 / 1.2 | 1.12 |
| peppol | `external/schematron/openpeppol/2026.5/xslt/PEPPOLBIS-T71.xslt` | 0.2 / 0.2 | 0.2 / 0.3 | 1.08 |
| peppol | `external/schematron/peppol-sg/2023.12/xslt/SG-Billing3-UBL.xslt` | 5.2 / 5.4 | 3.2 / 3.5 | 1.08 |
| peppol | `external/schematron/peppol-sg/2026.6/xslt/SG-Billing3-UBL.xslt` | 5.2 / 4.4 | 3.4 / 4.1 | 1.21 |
| peppol-pint | `external/schematron/pint-aunz/1.1.2/xslt/selfbilling/PINT-jurisdiction-aligned-rules.xslt` | 5.8 / 5.7 | 2.4 / 3.0 | 1.26 |
| peppol-pint | `external/schematron/pint-jp-ntr/1.1.1/xslt/PINT-UBL-validation-preprocessed.xslt` | 7.7 / 5.1 | 5.9 / 9.8 | 1.64 |
| peppol-pint | `external/schematron/pint-jp/1.1.1/xslt/PINT-jurisdiction-aligned-rules.xslt` | 4.2 / 3.3 | 3.2 / 3.5 | 1.07 |
| peppol-pint | `external/schematron/pint-my/1.3.1/xslt/selfbilling/PINT-jurisdiction-aligned-rules.xslt` | 4.5 / 3.8 | 3.3 / 5.3 | 1.61 |
| peppol-pint | `external/schematron/pint-sg/1.1.0/xslt/PINT-jurisdiction-aligned-rules-cn.xslt` | 0.4 / 0.3 | 0.2 / 0.3 | 1.06 |
| peppol-pint | `external/schematron/pint-sg/1.4.1/xslt/PINT-jurisdiction-aligned-rules.xslt` | 5.6 / 5.3 | 4.8 / 5.0 | 1.05 |
| peppol-taxdata | `external/schematron/tdd/ae/xslt/peppol-ae-tdd-1.0.0.xslt` | 5.9 / 5.4 | 0.4 / 0.5 | 1.08 |
| peppol-taxdata | `external/schematron/tdd/ae/xslt/peppol-ae-tdd-1.0.4.xslt` | 4.9 / 4.0 | 0.6 / 0.7 | 1.16 |
| simplerinvoicing | `external/schematron/simplerinvoicing/si-ubl-2.0-ext-gaccount-1.0.3.xslt` | 1.3 / 0.8 | 0.7 / 1.0 | 1.33 |
| xrechnung | `external/schematron/1.1.0/cii/xslt/EN16931-CII-validation.xslt` | 11.3 / 11.5 | 8.5 / 9.2 | 1.09 |
| xrechnung | `external/schematron/1.3.6a/cii/EN16931-CII-validation.xslt` | 7.6 / 7.2 | 6.5 / 7.1 | 1.09 |
| zatca | `external/schematron/2.3.8/CEN-EN16931-UBL.xsl` | 38.9 / 32.4 | 5.2 / 5.7 | 1.09 |
| zugferd | `external/schematron/2.3.3/Factur-X_1.07.3_MINIMUM.xslt` | 1.1 / 1.1 | 1.1 / 1.1 | 1.07 |
