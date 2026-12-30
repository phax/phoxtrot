#
# Copyright (C) 2026 Philip Helger (www.helger.com)
# philip[at]helger[dot]com
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#         http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#
# Turns the JMH results of compare-processors.sh into Markdown tables (stdout) and results.csv.
# Usage: python3 -I compare-report.py <output-dir>

import csv
import glob
import json
import math
import os
import sys

ORDER = ["phoxtrot", "saxon12", "saxon13", "dagny"]
GROUPS = [("CompareXsltBenchmark", "XSLT workloads"), ("CompareSchematronBenchmark", "Schematron workloads")]
APIS = [("jaxp", "JAXP (parse, transform, serialise to a string)"),
        ("native", "Native API (document parsed once; transform, serialise to a string)")]


def load(out_dir):
    rows = []
    for path in sorted(glob.glob(os.path.join(out_dir, "*.json"))):
        with open(path, encoding="utf-8") as f:
            for entry in json.load(f):
                params = entry["params"]
                # JMH 1.37 names it "gc.alloc.rate.norm", older versions with a leading middle dot
                secondary = entry.get("secondaryMetrics", {})
                alloc = (secondary.get("gc.alloc.rate.norm") or secondary.get("·gc.alloc.rate.norm") or {}).get("score")
                rows.append({"group": entry["benchmark"].split(".")[-2],
                             "processor": params["m_sProcessor"],
                             "api": params["m_sApi"],
                             "case": params["m_sCase"],
                             "size": int(params["m_nSize"]),
                             "ms": entry["primaryMetric"]["score"],
                             "error": entry["primaryMetric"]["scoreError"],
                             "alloc_mb": None if alloc is None else alloc / 1e6})
    return rows


def fmt(v):
    if v is None or (isinstance(v, float) and math.isnan(v)):
        return "-"
    return f"{v:,.3f}" if v < 1 else (f"{v:,.2f}" if v < 100 else f"{v:,.1f}")


def main():
    out_dir = sys.argv[1]
    rows = load(out_dir)
    procs = [p for p in ORDER if any(r["processor"] == p for r in rows)]
    index = {(r["group"], r["api"], r["case"], r["size"], r["processor"]): r for r in rows}

    with open(os.path.join(out_dir, "results.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["group", "api", "case", "size", "processor", "ms_per_op", "ms_error", "alloc_mb_per_op"])
        for r in sorted(rows, key=lambda r: (r["group"], r["api"], r["case"], r["size"], ORDER.index(r["processor"]))):
            w.writerow([r["group"], r["api"], r["case"], r["size"], r["processor"],
                        f"{r['ms']:.4f}", f"{r['error']:.4f}", "" if r["alloc_mb"] is None else f"{r['alloc_mb']:.4f}"])

    versions = os.path.join(out_dir, "versions.txt")
    if os.path.exists(versions):
        print("| Processor | Version |\n|---|---|")
        with open(versions, encoding="utf-8") as f:
            for line in f:
                p, _, v = line.strip().partition(" ")
                print(f"| {p} | {v} |")
        print()

    summary = {}
    for group, title in GROUPS:
        keys = sorted({(r["case"], r["size"]) for r in rows if r["group"] == group},
                      key=lambda k: ([r["case"] for r in rows if r["group"] == group].index(k[0]), k[1]))
        if not keys:
            continue
        for api, api_title in APIS:
            print(f"## {title}: {api_title}\n")
            print("Milliseconds per transformation; in brackets the factor to phoxtrot (above 1: phoxtrot is faster).\n")
            print("| Case | Lines | " + " | ".join(procs) + " |")
            print("|---|---:|" + "---:|" * len(procs))
            for case, size in keys:
                base = index.get((group, api, case, size, "phoxtrot"))
                cells = []
                for p in procs:
                    r = index.get((group, api, case, size, p))
                    if r is None:
                        cells.append("-")
                        continue
                    if base is not None and p != "phoxtrot":
                        factor = r["ms"] / base["ms"]
                        summary.setdefault((api, p), []).append(factor)
                        cells.append(f"{fmt(r['ms'])} ({factor:.2f})")
                    else:
                        cells.append(fmt(r["ms"]))
                print(f"| `{case}` | {size:,} | " + " | ".join(cells) + " |")
            print()
            print(f"Allocation in MB per transformation ({api}):\n")
            print("| Case | Lines | " + " | ".join(procs) + " |")
            print("|---|---:|" + "---:|" * len(procs))
            for case, size in keys:
                cells = [fmt(index[(group, api, case, size, p)]["alloc_mb"]) if (group, api, case, size, p) in index else "-"
                         for p in procs]
                print(f"| `{case}` | {size:,} | " + " | ".join(cells) + " |")
            print()

    print("## Summary\n")
    print("Geometric mean over all workloads of the factor to phoxtrot (above 1: phoxtrot is faster).\n")
    print("| API | " + " | ".join(p for p in procs if p != "phoxtrot") + " |")
    print("|---|" + "---:|" * (len(procs) - 1))
    for api, _ in APIS:
        cells = []
        for p in procs:
            if p == "phoxtrot":
                continue
            factors = summary.get((api, p), [])
            cells.append(f"{math.exp(sum(math.log(x) for x in factors) / len(factors)):.2f}" if factors else "-")
        print(f"| {api} | " + " | ".join(cells) + " |")


if __name__ == "__main__":
    main()
