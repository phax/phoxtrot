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
package com.helger.phoxtrot.xpath.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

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
import com.helger.phoxtrot.xdm.XdmQName;

/**
 * Test class for class {@link CachingResourceResolver}.
 *
 * @author Philip Helger
 */
public final class CachingResourceResolverTest
{
  private static final String BASE = "http://example.org/dir/";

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

  /**
   * A resolver that creates a new document or text per call and counts the
   * calls; "missing" resources are unavailable.
   */
  private static final class CountingResolver implements IResourceResolver
  {
    private final AtomicInteger m_aDocCalls = new AtomicInteger ();
    private final AtomicInteger m_aTextCalls = new AtomicInteger ();
    private final AtomicInteger m_aModuleCalls = new AtomicInteger ();
    private final AtomicInteger m_aCollectionCalls = new AtomicInteger ();
    private final boolean m_bNumbered;

    CountingResolver (final boolean bNumbered)
    {
      m_bNumbered = bNumbered;
    }

    @Nullable
    public IXdmNode resolveDocument (@NonNull final ResourceUri aUri)
    {
      m_aDocCalls.incrementAndGet ();
      if (aUri.absoluteUri ().contains ("missing"))
        return null;
      if (m_bNumbered)
        return _parse ("<doc><a/><b/></doc>", aUri.absoluteUri ());
      // A tree built by hand is not numbered
      final IXdmNode aDoc = IXdmNode.createDocument ();
      final IXdmNode aRoot = IXdmNode.createElement (new XdmQName ("doc"));
      aRoot.appendChild (IXdmNode.createElement (new XdmQName ("a")));
      aDoc.appendChild (aRoot);
      return aDoc;
    }

    @Override
    @Nullable
    public IXdmNode resolveStylesheetModule (@NonNull final ResourceUri aUri)
    {
      m_aModuleCalls.incrementAndGet ();
      return _parse ("<module/>", aUri.absoluteUri ());
    }

    @Nullable
    public String resolveText (@NonNull final ResourceUri aUri, @Nullable final String sEncoding)
    {
      final int nCall = m_aTextCalls.incrementAndGet ();
      if (aUri.absoluteUri ().contains ("missing"))
        return null;
      return "text " + sEncoding + " " + nCall;
    }

    @Override
    @Nullable
    public ICommonsList <IXdmNode> resolveCollection (@NonNull final ResourceUri aUri)
    {
      m_aCollectionCalls.incrementAndGet ();
      return new CommonsArrayList <> (_parse ("<c/>", null));
    }
  }

  @Test
  public void testDocumentReadOnce ()
  {
    final CountingResolver aDelegate = new CountingResolver (true);
    final CachingResourceResolver aResolver = new CachingResourceResolver (aDelegate);
    final IXdmNode aFirst = aResolver.resolveDocument (ResourceUri.of (BASE + "a.xml"));
    // Another reference to the same absolute URI gives the same document
    final IXdmNode aSecond = aResolver.resolveDocument (ResourceUri.of (BASE + "a.xml", "../dir/a.xml", BASE + "x.xsl"));
    assertSame (aFirst, aSecond);
    assertEquals (1, aDelegate.m_aDocCalls.get ());
    assertEquals (1, aResolver.getDocumentCount ());
    assertTrue (aResolver.resolveDocument (ResourceUri.of (BASE + "b.xml")) != aFirst);
    assertEquals (2, aDelegate.m_aDocCalls.get ());
  }

  @Test
  public void testUnavailableIsNotKept ()
  {
    final CountingResolver aDelegate = new CountingResolver (true);
    final CachingResourceResolver aResolver = new CachingResourceResolver (aDelegate);
    assertNull (aResolver.resolveDocument (ResourceUri.of (BASE + "missing.xml")));
    assertNull (aResolver.resolveDocument (ResourceUri.of (BASE + "missing.xml")));
    assertEquals (2, aDelegate.m_aDocCalls.get ());
    assertNull (aResolver.resolveText (ResourceUri.of (BASE + "missing.txt"), null));
    assertNull (aResolver.resolveText (ResourceUri.of (BASE + "missing.txt"), null));
    assertEquals (2, aDelegate.m_aTextCalls.get ());
    assertEquals (0, aResolver.getDocumentCount ());
    assertEquals (0, aResolver.getTextCount ());
  }

  @Test
  public void testDocumentNumberedBeforeKept ()
  {
    final CachingResourceResolver aResolver = new CachingResourceResolver (new CountingResolver (false));
    final IXdmNode aDoc = aResolver.resolveDocument (ResourceUri.of (BASE + "a.xml"));
    assertTrue (aDoc.isDocumentOrderAssigned ());
  }

  @Test
  public void testTextKeptPerEncoding ()
  {
    final CountingResolver aDelegate = new CountingResolver (true);
    final CachingResourceResolver aResolver = new CachingResourceResolver (aDelegate);
    final ResourceUri aUri = ResourceUri.of (BASE + "t.txt");
    assertEquals ("text null 1", aResolver.resolveText (aUri, null));
    assertEquals ("text null 1", aResolver.resolveText (aUri, null));
    assertEquals ("text UTF-8 2", aResolver.resolveText (aUri, "UTF-8"));
    assertEquals ("text UTF-8 2", aResolver.resolveText (aUri, "UTF-8"));
    assertEquals (2, aDelegate.m_aTextCalls.get ());
    assertEquals (2, aResolver.getTextCount ());
  }

  @Test
  public void testOldestDroppedWhenFull ()
  {
    final CountingResolver aDelegate = new CountingResolver (true);
    final CachingResourceResolver aResolver = new CachingResourceResolver (aDelegate, 2);
    final IXdmNode aA = aResolver.resolveDocument (ResourceUri.of (BASE + "a.xml"));
    aResolver.resolveDocument (ResourceUri.of (BASE + "b.xml"));
    aResolver.resolveDocument (ResourceUri.of (BASE + "c.xml"));
    assertEquals (2, aResolver.getDocumentCount ());
    // a.xml was kept longest, so it was dropped and is read again
    final IXdmNode aA2 = aResolver.resolveDocument (ResourceUri.of (BASE + "a.xml"));
    assertFalse (aA == aA2);
    assertEquals (4, aDelegate.m_aDocCalls.get ());
    // c.xml is still kept
    aResolver.resolveDocument (ResourceUri.of (BASE + "c.xml"));
    assertEquals (4, aDelegate.m_aDocCalls.get ());
  }

  @Test
  public void testClear ()
  {
    final CountingResolver aDelegate = new CountingResolver (true);
    final CachingResourceResolver aResolver = new CachingResourceResolver (aDelegate);
    aResolver.resolveDocument (ResourceUri.of (BASE + "a.xml"));
    aResolver.resolveText (ResourceUri.of (BASE + "t.txt"), null);
    aResolver.clear ();
    assertEquals (0, aResolver.getDocumentCount ());
    assertEquals (0, aResolver.getTextCount ());
    aResolver.resolveDocument (ResourceUri.of (BASE + "a.xml"));
    assertEquals (2, aDelegate.m_aDocCalls.get ());
  }

  @Test
  public void testModulesAndCollectionsNotKept ()
  {
    final CountingResolver aDelegate = new CountingResolver (true);
    final CachingResourceResolver aResolver = new CachingResourceResolver (aDelegate);
    final IXdmNode aModule1 = aResolver.resolveStylesheetModule (ResourceUri.of (BASE + "m.xsl"));
    final IXdmNode aModule2 = aResolver.resolveStylesheetModule (ResourceUri.of (BASE + "m.xsl"));
    assertFalse (aModule1 == aModule2);
    assertEquals (2, aDelegate.m_aModuleCalls.get ());
    assertEquals (0, aDelegate.m_aDocCalls.get ());
    aResolver.resolveCollection (ResourceUri.of (BASE + "col"));
    aResolver.resolveCollection (ResourceUri.of (BASE + "col"));
    assertEquals (2, aDelegate.m_aCollectionCalls.get ());
    assertEquals (0, aResolver.getDocumentCount ());
  }

  /**
   * Threads that ask for the same document at the same time all get one kept
   * document.
   */
  @Test
  public void testConcurrentFirstUse () throws Exception
  {
    final int nThreads = 8;
    final CachingResourceResolver aResolver = new CachingResourceResolver (new CountingResolver (true));
    final ExecutorService aExecutor = Executors.newFixedThreadPool (nThreads);
    try
    {
      final CountDownLatch aStart = new CountDownLatch (1);
      final ICommonsList <Future <IXdmNode>> aFutures = new CommonsArrayList <> ();
      for (int i = 0; i < nThreads; ++i)
        aFutures.add (aExecutor.submit ( () -> {
          aStart.await ();
          return aResolver.resolveDocument (ResourceUri.of (BASE + "shared.xml"));
        }));
      aStart.countDown ();
      final IXdmNode aKept = aResolver.resolveDocument (ResourceUri.of (BASE + "shared.xml"));
      for (final Future <IXdmNode> aFuture : aFutures)
        assertSame (aKept, aFuture.get (30, TimeUnit.SECONDS));
      assertEquals (1, aResolver.getDocumentCount ());
    }
    finally
    {
      aExecutor.shutdownNow ();
    }
  }
}
