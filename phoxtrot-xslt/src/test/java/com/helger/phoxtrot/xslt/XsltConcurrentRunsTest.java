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
package com.helger.phoxtrot.xslt;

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
import com.helger.phoxtrot.xpath.EThreading;
import com.helger.phoxtrot.xpath.eval.RunIndependentValue;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.runtime.Engine;

/**
 * Concurrent runs of one compiled stylesheet over one parsed document: the caches that the runs
 * fill lazily and share without locks (the name indexes and child lists of the document, the values
 * a compiled stylesheet keeps across runs, the derived XSLT states, the call sites, the rule indexes)
 * are filled by several threads at once, released together. Every result must equal the result of
 * the same run on one thread, with a stylesheet and a document of their own.
 *
 * @author Philip Helger
 */
public final class XsltConcurrentRunsTest
{
  private static final int THREADS = 8;
  private static final int RUNS_PER_THREAD = 6;
  private static final int ROUNDS = 12;
  private static final XdmQName PARAM = new XdmQName ("p");

  private static final String SHEET = XsltTestHelper.SHEET.replace ("<xsl:stylesheet ", "<xsl:stylesheet xmlns:f='urn:f' ") +
                                      "<xsl:output method='text'/>" +
                                      "<xsl:param name='p' as='xs:integer' select='0'/>" +
                                      "<xsl:key name='byCat' match='item' use='@cat'/>" +
                                      "<xsl:key name='bySku' match='item' use='sku'/>" +
                                      // A pure function: its values are kept across runs
                                      "<xsl:function name='f:square' as='xs:integer'><xsl:param name='n' as='xs:integer'/>" +
                                      "<xsl:sequence select='$n * $n'/></xsl:function>" +
                                      "<xsl:function name='f:label' as='xs:string'><xsl:param name='s' as='xs:string'/>" +
                                      "<xsl:sequence select=\"upper-case($s) || '-' || string-length($s)\"/></xsl:function>" +
                                      "<xsl:template match='/'>" +
                                      "<xsl:variable name='consts' select=\"map{'a':1, 'b':2, 'f':count#1}\"/>" +
                                      "<xsl:value-of select=\"'p=' || $p, 'sq=' || f:square(12), 'lab=' || f:label('abc')," +
                                      " 'items=' || count(//item), 'A=' || count(key('byCat', 'A')), 'x=' || count(//group[@x])," +
                                      " 'sku=' || string-join(key('bySku', 'S' || ($p mod 50))/@n, ','), 'c=' || $consts('f')(//sku)," +
                                      " 'pre=' || count((//item)[last()]/preceding::item[@cat = 'B'])\" separator=';'/>" +
                                      "<xsl:text>&#10;</xsl:text>" +
                                      "<xsl:apply-templates select='/doc/group' mode='m'/>" +
                                      "<xsl:apply-templates select='/doc/group[1]/item[position() le 40]' mode='num'/>" +
                                      "</xsl:template>" +
                                      // Rules for names the document lacks (skipped as a set) and by value
                                      "<xsl:template match='absent1//*[@k]' mode='m'>!1</xsl:template>" +
                                      "<xsl:template match='absent2//*[@k]' mode='m'>!2</xsl:template>" +
                                      "<xsl:template match='absent3/*' mode='m'>!3</xsl:template>" +
                                      "<xsl:template match='absent4//item' mode='m'>!4</xsl:template>" +
                                      "<xsl:template match=\"item[@cat = 'A']\" mode='m'>a<xsl:value-of select='f:square(xs:integer(@n) mod 7)'/></xsl:template>" +
                                      "<xsl:template match=\"item[@cat = 'B']\" mode='m'>b</xsl:template>" +
                                      "<xsl:template match='doc//item[sku]' mode='m' priority='-1'>c</xsl:template>" +
                                      "<xsl:template match='group' mode='m'>[<xsl:apply-templates select='item' mode='m'/>]</xsl:template>" +
                                      "<xsl:template match='item' mode='num'><xsl:number level='any' count='item'/>.<xsl:number/>,</xsl:template>" +
                                      XsltTestHelper.END;

  @NonNull
  private static String _document ()
  {
    final StringBuilder aSB = new StringBuilder ("<doc>");
    int n = 0;
    for (int g = 0; g < 6; ++g)
    {
      aSB.append (g % 2 == 0 ? "<group x='1'>" : "<group>");
      // More than 32 children per group, so that child lists and xsl:number take their index paths
      for (int i = 0; i < 60; ++i, ++n)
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
  private static String _run (@NonNull final XsltExecutable aExec, @NonNull final IXdmNode aDoc, final int nParam, @NonNull final EThreading eThreading)
  {
    final XsltTransformRequest aRequest = new XsltTransformRequest ().setGlobalContextItem (aDoc).setThreading (eThreading);
    aRequest.params ().put (PARAM, XdmSequence.of (XdmAtomic.integer (nParam)));
    return aExec.transform (aRequest).principalSerialized ();
  }

  /**
   * Several rounds, each with a new compiled stylesheet and a new document, so that every lazy
   * cache is filled while the threads run; the threads start together and use different parameter
   * values, half of the runs on the calling thread and half on the pool.
   */
  @Test
  public void testConcurrentRunsMatchSingleThreaded () throws Exception
  {
    final String sDoc = _document ();
    // The expected results: a stylesheet and a document of their own, one thread
    final XsltExecutable aRefExec = XsltCompiler.compile (SHEET, new XsltCompileOptions ());
    final List <String> aExpected = new ArrayList <> ();
    for (int i = 0; i < THREADS * RUNS_PER_THREAD; ++i)
      aExpected.add (_run (aRefExec, XsltTestHelper.parse (sDoc), i, EThreading.CALLING_THREAD));
    assertTrue (aExpected.get (0), aExpected.get (0).startsWith ("p=0;sq=144;lab=ABC-3;items=360;A=120;x=3;"));

    final long nImpossibleBefore = Engine.getImpossibleRuleSetCount ();
    final long nRunIndependentBefore = RunIndependentValue.getCreatedCount ();
    final ExecutorService aES = Executors.newFixedThreadPool (THREADS);
    try
    {
      for (int nRound = 0; nRound < ROUNDS; ++nRound)
      {
        final XsltExecutable aExec = XsltCompiler.compile (SHEET, new XsltCompileOptions ());
        final IXdmNode aDoc = XsltTestHelper.parse (sDoc);
        final CountDownLatch aStart = new CountDownLatch (1);
        final List <Future <List <String>>> aFutures = new ArrayList <> ();
        for (int t = 0; t < THREADS; ++t)
        {
          final int nThread = t;
          aFutures.add (aES.submit ( () -> {
            aStart.await ();
            final List <String> ret = new ArrayList <> ();
            for (int r = 0; r < RUNS_PER_THREAD; ++r)
            {
              final int nParam = nThread * RUNS_PER_THREAD + r;
              ret.add (_run (aExec, aDoc, nParam, (nParam % 2) == 0 ? EThreading.CALLING_THREAD : EThreading.THREAD_POOL));
            }
            return ret;
          }));
        }
        aStart.countDown ();
        for (int t = 0; t < THREADS; ++t)
        {
          final List <String> aGot = aFutures.get (t).get ();
          for (int r = 0; r < RUNS_PER_THREAD; ++r)
          {
            final int nParam = t * RUNS_PER_THREAD + r;
            assertEquals ("round " + nRound + ", parameter " + nParam, aExpected.get (nParam), aGot.get (r));
          }
        }
      }
    }
    finally
    {
      aES.shutdown ();
    }
    // The rules for absent names were skipped, so their caches were filled concurrently too
    assertTrue (Engine.getImpossibleRuleSetCount () > nImpossibleBefore);
    // Each new stylesheet kept values across runs (f:square(12), f:label('abc')), created concurrently
    assertTrue (RunIndependentValue.getCreatedCount () > nRunIndependentBefore);
  }
}
