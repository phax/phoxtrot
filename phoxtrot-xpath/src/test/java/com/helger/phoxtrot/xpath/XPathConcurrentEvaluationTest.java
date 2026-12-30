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
package com.helger.phoxtrot.xpath;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Concurrent evaluation of compiled expressions against one parsed document: the caches that
 * evaluations fill lazily and share without locks (the name indexes and child lists of the
 * document, the resolution and memo plans of call sites, the function items and maps kept by the
 * compiled nodes, the literal sequences) are filled by several threads at once, released together.
 * Every result must equal the result of the same evaluation on one thread, with expressions and a
 * document of their own.
 *
 * @author Philip Helger
 */
public final class XPathConcurrentEvaluationTest
{
  private static final int THREADS = 8;
  private static final int RUNS_PER_THREAD = 5;
  private static final int ROUNDS = 12;
  private static final XdmQName VAR = new XdmQName ("v");

  /** Expressions that take the fast paths with shared state; $v differs per evaluation */
  private static final String [] EXPRESSIONS = { "count(//item)",
                                                 "count(//item[@cat = ('A', 'B')][position() le $v])",
                                                 "string-join(//item[@n = $v]/sku, ',')",
                                                 "count(/doc/group[1]/item[sku])",
                                                 "count(//absent) + count(/doc/group/absent)",
                                                 // An equality index: the same sequence compared more than once
                                                 "let $all := //item/@n return count((1 to 40)[. + $v = $all])",
                                                 // Loop-invariant calls and filters
                                                 "sum(for $g in /doc/group return count(//item[@cat = 'C']) + count($g/item))",
                                                 "some $i in //item satisfies $i/@n = $v * 3",
                                                 // Constants kept by the compiled nodes
                                                 "map{'a':1, 'b':2, 'f':count#1}('f')(//sku) + $v",
                                                 "count(('info', 'warning', 'error')[. = ('warning', 'x')])",
                                                 "count((//item)[last()]/preceding::item[@cat = 'B'])",
                                                 "count(//item[$v + 1]/following-sibling::item)",
                                                 "sum(//item/@n) div count(//item/@n)",
                                                 "max(//item/@n) - min(//item/@n)",
                                                 "string-join(for $i in 1 to 5 return generate-id((//item)[$i + $v]) = generate-id((//item)[$i + $v]), ' ')",
                                                 "count(//item[matches(sku, '^S1[0-9]$')])",
                                                 "count(//group[item/@cat = 'A' or item/@n = $v])",
                                                 "path((//item)[$v + 1])",
                                                 "serialize(//group[2]/item[$v + 1])" };

  @NonNull
  private static String _document ()
  {
    final StringBuilder aSB = new StringBuilder ("<doc>");
    int n = 0;
    for (int g = 0; g < 5; ++g)
    {
      aSB.append ("<group>");
      // More than 32 children per group for the child lists of the name index
      for (int i = 0; i < 80; ++i, ++n)
      {
        aSB.append ("<item n='").append (n).append ("' cat='").append ("ABC".charAt (n % 3)).append ("'>");
        if (n % 4 != 0)
          aSB.append ("<sku>S").append (n % 50).append ("</sku>");
        aSB.append ("</item>");
      }
      aSB.append ("</group>");
    }
    return aSB.append ("</doc>").toString ();
  }

  @NonNull
  private static List <CompiledXPath> _compile ()
  {
    final List <CompiledXPath> ret = new ArrayList <> ();
    for (final String sExpr : EXPRESSIONS)
    {
      final StaticContext aSC = new StaticContext ();
      aSC.declareVariable (VAR);
      ret.add (XPathCompiler.compile (sExpr, aSC));
    }
    return ret;
  }

  /** @return The results of all expressions for one value of $v, one per line. */
  @NonNull
  private static String _evaluateAll (@NonNull final List <CompiledXPath> aXPaths, @NonNull final IXdmNode aDoc, final int nValue)
  {
    final StringBuilder aSB = new StringBuilder ();
    for (final CompiledXPath aXPath : aXPaths)
    {
      final XdmSequence aResult = aXPath.evaluate (aXPath.createDynamicContext ()
                                                         .withVariable (VAR, XdmSequence.of (XdmAtomic.integer (nValue)))
                                                         .withFocus (aDoc, 1, 1));
      for (int i = 0; i < aResult.size (); ++i)
        aSB.append (i == 0 ? "" : " ").append (((XdmAtomic) aResult.get (i)).getLexical ());
      aSB.append ('\n');
    }
    return aSB.toString ();
  }

  /**
   * Several rounds, each with new compiled expressions and a new document, so that every lazy
   * cache is filled while the threads run; the threads start together and use different values of
   * the variable.
   */
  @Test
  public void testConcurrentEvaluationMatchesSingleThreaded () throws Exception
  {
    final String sDoc = _document ();
    // The expected results: expressions and a document of their own, one thread
    final List <String> aExpected = new ArrayList <> ();
    final List <CompiledXPath> aRefXPaths = _compile ();
    for (int i = 0; i < THREADS * RUNS_PER_THREAD; ++i)
      aExpected.add (_evaluateAll (aRefXPaths, XPathPropertyTestHelper.parse (sDoc), i));
    assertTrue (aExpected.get (0), aExpected.get (0).startsWith ("400\n0\n\n60\n0\n40\n"));

    final ExecutorService aES = Executors.newFixedThreadPool (THREADS);
    try
    {
      for (int nRound = 0; nRound < ROUNDS; ++nRound)
      {
        final List <CompiledXPath> aXPaths = _compile ();
        final IXdmNode aDoc = XPathPropertyTestHelper.parse (sDoc);
        final CountDownLatch aStart = new CountDownLatch (1);
        final List <Future <List <String>>> aFutures = new ArrayList <> ();
        for (int t = 0; t < THREADS; ++t)
        {
          final int nThread = t;
          aFutures.add (aES.submit ( () -> {
            aStart.await ();
            final List <String> ret = new ArrayList <> ();
            for (int r = 0; r < RUNS_PER_THREAD; ++r)
              ret.add (_evaluateAll (aXPaths, aDoc, nThread * RUNS_PER_THREAD + r));
            return ret;
          }));
        }
        aStart.countDown ();
        for (int t = 0; t < THREADS; ++t)
        {
          final List <String> aGot = aFutures.get (t).get ();
          for (int r = 0; r < RUNS_PER_THREAD; ++r)
          {
            final int nValue = t * RUNS_PER_THREAD + r;
            assertEquals ("round " + nRound + ", value " + nValue, aExpected.get (nValue), aGot.get (r));
          }
        }
      }
    }
    finally
    {
      aES.shutdown ();
    }
  }
}
