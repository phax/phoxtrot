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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xpath.context.CachingResourceResolver;
import com.helger.phoxtrot.xpath.context.IResourceResolver;
import com.helger.phoxtrot.xpath.context.ResourceUri;

/**
 * Transformations that read a lookup document with <code>document()</code>,
 * <code>fn:doc</code> and <code>key()</code> through a
 * {@link CachingResourceResolver}: the document is read once for all runs, and
 * every run gives the result of a run that reads it itself.
 *
 * @author Philip Helger
 */
public final class CachingResourceResolverRunsTest
{
  private static final String LOOKUP_URI = "http://example.org/l10n.xml";
  private static final String LOOKUP = "<l10n>\n" +
                                       "  <t key='hello'>  Hallo  </t>\n" +
                                       "  <t key='bye'> Tschüss </t>\n" +
                                       "</l10n>";

  @NonNull
  private static IXdmNode _parse (@NonNull final String sXml, @Nullable final String sSystemID)
  {
    try
    {
      return new XdmParser ().parse (sXml, sSystemID);
    }
    catch (final XdmParseException ex)
    {
      throw new IllegalArgumentException (ex);
    }
  }

  /** Reads the lookup document anew per call and counts the calls. */
  private static final class LookupResolver implements IResourceResolver
  {
    private final AtomicInteger m_aCalls = new AtomicInteger ();

    @Nullable
    public IXdmNode resolveDocument (@NonNull final ResourceUri aUri)
    {
      m_aCalls.incrementAndGet ();
      return LOOKUP_URI.equals (aUri.absoluteUri ()) ? _parse (LOOKUP, LOOKUP_URI) : null;
    }

    @Nullable
    public String resolveText (@NonNull final ResourceUri aUri, @Nullable final String sEncoding)
    {
      return null;
    }
  }

  @NonNull
  private static String _sheet (final boolean bStrip)
  {
    return "<xsl:stylesheet version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform'>" +
           (bStrip ? "<xsl:strip-space elements='*'/>" : "") +
           "<xsl:output method='text'/>" +
           "<xsl:key name='k' match='t' use='@key'/>" +
           "<xsl:variable name='l10n' select=\"document('" +
           LOOKUP_URI +
           "')\"/>" +
           "<xsl:template match='/'>" +
           "<xsl:for-each select='r/w'>" +
           "<xsl:value-of select=\"'[' || key('k', ., $l10n) || ']'\"/>" +
           "</xsl:for-each>" +
           "<xsl:value-of select=\"'|' || count(doc('" +
           LOOKUP_URI +
           "')/l10n/node()) || '|' || (doc('" +
           LOOKUP_URI +
           "') is $l10n)\"/>" +
           "</xsl:template>" +
           "</xsl:stylesheet>";
  }

  @NonNull
  private static String _run (@NonNull final XsltExecutable aExec,
                              @NonNull final String sSource,
                              @NonNull final IResourceResolver aResolver)
  {
    final XsltTransformRequest aRequest = new XsltTransformRequest ();
    aRequest.setGlobalContextItem (_parse (sSource, null));
    aRequest.setResolver (aResolver);
    return aExec.transform (aRequest).principalSerialized ();
  }

  private static void _assertRuns (final boolean bStrip)
  {
    final XsltExecutable aExec = XsltCompiler.compile (_sheet (bStrip), new XsltCompileOptions ());
    final LookupResolver aDelegate = new LookupResolver ();
    final CachingResourceResolver aResolver = new CachingResourceResolver (aDelegate);
    final String [] aSources = { "<r><w>hello</w><w>bye</w></r>", "<r><w>bye</w><w>none</w></r>", "<r><w>hello</w></r>" };
    for (int nRound = 0; nRound < 2; ++nRound)
      for (final String sSource : aSources)
      {
        final String sExpected = _run (aExec, sSource, new LookupResolver ());
        assertEquals (sExpected, _run (aExec, sSource, aResolver));
      }
    // Read once for all six runs
    assertEquals (1, aDelegate.m_aCalls.get ());
  }

  @Test
  public void testRunsShareTheDocument ()
  {
    _assertRuns (false);
    final XsltExecutable aExec = XsltCompiler.compile (_sheet (false), new XsltCompileOptions ());
    assertEquals ("[  Hallo  ][ Tschüss ]|5|true",
                  _run (aExec, "<r><w>hello</w><w>bye</w></r>", new CachingResourceResolver (new LookupResolver ())));
  }

  /**
   * With xsl:strip-space every run strips its own copy of the kept document,
   * which stays unchanged.
   */
  @Test
  public void testRunsShareTheDocumentStripped ()
  {
    _assertRuns (true);
    final XsltExecutable aExec = XsltCompiler.compile (_sheet (true), new XsltCompileOptions ());
    assertEquals ("[  Hallo  ][ Tschüss ]|2|true",
                  _run (aExec, "<r><w>hello</w><w>bye</w></r>", new CachingResourceResolver (new LookupResolver ())));
  }

  /**
   * Concurrent runs that read the kept document for the first time at the same
   * moment (its name and key indexes are built then) give the results of
   * single-threaded runs.
   */
  @Test
  public void testConcurrentRuns () throws Exception
  {
    final int nThreads = 8;
    final XsltExecutable aExec = XsltCompiler.compile (_sheet (false), new XsltCompileOptions ());
    final String sSource = "<r><w>hello</w><w>bye</w><w>hello</w></r>";
    final String sExpected = _run (aExec, sSource, new LookupResolver ());
    for (int nRound = 0; nRound < 20; ++nRound)
    {
      final CachingResourceResolver aResolver = new CachingResourceResolver (new LookupResolver ());
      final ExecutorService aExecutor = Executors.newFixedThreadPool (nThreads);
      try
      {
        final CountDownLatch aStart = new CountDownLatch (1);
        final ICommonsList <Future <String>> aFutures = new CommonsArrayList <> ();
        for (int i = 0; i < nThreads; ++i)
          aFutures.add (aExecutor.submit ( () -> {
            aStart.await ();
            return _run (aExec, sSource, aResolver);
          }));
        aStart.countDown ();
        for (final Future <String> aFuture : aFutures)
          assertEquals (sExpected, aFuture.get (60, TimeUnit.SECONDS));
      }
      finally
      {
        aExecutor.shutdownNow ();
      }
    }
  }
}
