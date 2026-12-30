#!/usr/bin/env bash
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

# Runs the comparison of XSLT processors (CompareXsltBenchmark, CompareSchematronBenchmark) for
# phoxtrot, Saxon-HE 12, Saxon-HE 13 and Dagny, one after the other, and writes a report.
#
# Usage: compare-processors.sh [output-dir] [JMH arguments...]
# Example: compare-processors.sh /tmp/compare -p m_sCase=keys -p m_nSize=10000
#
# Each processor needs its own class path (Saxon-HE 12 and 13 cannot share one), so the module is
# built once per processor with its Maven profile ("mvn -o -q clean package -P<processor>") and
# JMH runs from that build. phoxtrot is the engine of ~/.m2 (install the checkout first). Needs
# Java 25 (Dagny). Writes <processor>.json (JMH, with -prof gc), versions.txt, report.md and
# results.csv to the output directory (default: a new temporary directory).
#
# Environment:
#   BENCH_PROCESSORS  the processors to run (default: "phoxtrot saxon12 saxon13 dagny")

set -euo pipefail

cd "$(dirname "$0")"

OUT_DIR=${1:-$(mktemp -d)}
if [ $# -gt 0 ]; then
  shift
fi
mkdir -p "$OUT_DIR"
PROCESSORS=${BENCH_PROCESSORS:-"phoxtrot saxon12 saxon13 dagny"}

JAVA_VERSION=$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java.specification.version = //p')
if [ "$JAVA_VERSION" -lt 25 ]; then
  echo "Java 25 or later is needed (Dagny), found $JAVA_VERSION" >&2
  exit 1
fi

: > "$OUT_DIR/versions.txt"
for PROCESSOR in $PROCESSORS; do
  PROFILE=()
  if [ "$PROCESSOR" != "phoxtrot" ]; then
    PROFILE=("-P$PROCESSOR")
  fi
  echo "Building for $PROCESSOR"
  mvn -o -q clean package "${PROFILE[@]+"${PROFILE[@]}"}"
  CP="target/classes:$(cat target/classpath.txt)"
  echo "$PROCESSOR $(java -cp "$CP" com.helger.phoxtrot.xpath.bench.MainCompareVersion "$PROCESSOR")" >> "$OUT_DIR/versions.txt"
  java -Duser.language=en -Duser.country=US -cp "$CP" org.openjdk.jmh.Main \
    -p m_sProcessor="$PROCESSOR" -prof gc -rf json -rff "$OUT_DIR/$PROCESSOR.json" \
    ${@+"$@"} 'Compare(Xslt|Schematron)Benchmark'
done

python3 -I compare-report.py "$OUT_DIR" > "$OUT_DIR/report.md"
echo "Report: $OUT_DIR/report.md"
