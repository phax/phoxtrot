/*
 * Copyright (C) 2026 Philip Helger (www.helger.com)
 * philip[at]helger[dot]com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.helger.phoxtrot.xpath.bench;

import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * The XSLT workloads of {@link XsltBenchmark}, run by one XSLT processor through one API ({@link CompareWorkload}). The processor is
 * selected with <code>-p m_sProcessor=...</code> and must be on the class path (Maven profile of
 * the same name); more warm-up than the phoxtrot benchmarks, as the other processors generate
 * byte code or optimise at run time.
 *
 * @author Philip Helger
 */
@State (Scope.Benchmark)
@BenchmarkMode (Mode.AverageTime)
@OutputTimeUnit (TimeUnit.MILLISECONDS)
@Warmup (iterations = 5, time = 1)
@Measurement (iterations = 5, time = 1)
@Fork (value = 1, jvmArgsAppend = { "-Xmx3g", "-Xss8m" })
public class CompareXsltBenchmark
{
  /** The processor, an ID of {@link ECompareProcessor}. */
  @Param ({ "phoxtrot" })
  public String m_sProcessor;

  /** The API, an ID of {@link ECompareApi}. */
  @Param ({ "jaxp", "native" })
  public String m_sApi;

  @Param ({ "identity", "identity-rule", "dispatch", "keys", "muenchian", "grouping", "sort", "iterate", "recursion", "serialize-xml", "serialize-html", "serialize-json" })
  public String m_sCase;

  /** The number of invoice lines (about ten elements each). */
  @Param ({ "1000", "10000" })
  public int m_nSize;

  private IWorkload m_aWorkload;

  @Setup
  public void setup () throws Exception
  {
    final ECompareProcessor eProcessor = ECompareProcessor.getFromIDOrNull (m_sProcessor);
    if (eProcessor == null)
      throw new IllegalArgumentException ("Unknown processor '" + m_sProcessor + "'");
    final ECompareApi eApi = ECompareApi.getFromIDOrNull (m_sApi);
    if (eApi == null)
      throw new IllegalArgumentException ("Unknown API '" + m_sApi + "'");
    m_aWorkload = new CompareWorkload (eProcessor, eApi, m_sCase, m_nSize);
    m_aWorkload.runAndVerify ();
  }

  @Benchmark
  public Object run () throws Exception
  {
    return m_aWorkload.run ();
  }
}
