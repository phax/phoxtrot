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

import java.util.function.Predicate;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.GuardedBy;
import com.helger.annotation.concurrent.ThreadSafe;
import com.helger.base.concurrent.SimpleReadWriteLock;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.collection.commons.CommonsLinkedHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsOrderedMap;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xdm.XdmStreamReader;

/**
 * A resolver that keeps the documents and texts of another resolver across
 * evaluations and transformations, so that a resource every run reads (the
 * localisation file of a stylesheet, a code list) is parsed once instead of
 * once per run. XSLT 3.0 and XPath 3.1 only require a document to be stable
 * within one evaluation; keeping it longer is the host's choice: use this
 * resolver only for resources that do not change while it is in use, and call
 * {@link #clear()} when they may have changed.
 * <p>
 * Documents ({@link #resolveDocument(ResourceUri)}) are kept by their absolute
 * URI, texts ({@link #resolveText(ResourceUri, String)}) by absolute URI and
 * requested encoding, each up to a maximum number; when a cache is full, the
 * entry kept longest is dropped. Nothing that is unavailable is kept. Stylesheet
 * modules, streamed documents and collections are passed on to the wrapped
 * resolver every time.
 * <p>
 * A kept document is shared by all runs that read it, also concurrently: it is
 * numbered in document order before it is kept (see
 * {@link IXdmNode#assignDocumentOrder()}), and must not be changed by the
 * caller afterwards. Its name indexes are built on first use and kept with it,
 * so later runs do not build them again.
 *
 * @author Philip Helger
 */
@ThreadSafe
public final class CachingResourceResolver implements IResourceResolver
{
  /** The default maximum number of kept documents, and of kept texts. */
  public static final int DEFAULT_MAX_ENTRIES = 64;

  private final IResourceResolver m_aDelegate;
  private final int m_nMaxEntries;
  private final SimpleReadWriteLock m_aRWLock = new SimpleReadWriteLock ();
  @GuardedBy ("m_aRWLock")
  private final ICommonsOrderedMap <String, IXdmNode> m_aDocuments = new CommonsLinkedHashMap <> ();
  @GuardedBy ("m_aRWLock")
  private final ICommonsOrderedMap <String, String> m_aTexts = new CommonsLinkedHashMap <> ();

  /**
   * Create a resolver that keeps up to {@link #DEFAULT_MAX_ENTRIES} documents
   * and texts.
   *
   * @param aDelegate
   *        The resolver whose resources are kept. May not be <code>null</code>.
   */
  public CachingResourceResolver (@NonNull final IResourceResolver aDelegate)
  {
    this (aDelegate, DEFAULT_MAX_ENTRIES);
  }

  /**
   * Create a resolver with an own maximum.
   *
   * @param aDelegate
   *        The resolver whose resources are kept. May not be <code>null</code>.
   * @param nMaxEntries
   *        The maximum number of kept documents, and of kept texts. Must be
   *        &gt; 0.
   */
  public CachingResourceResolver (@NonNull final IResourceResolver aDelegate, final int nMaxEntries)
  {
    ValueEnforcer.notNull (aDelegate, "Delegate");
    ValueEnforcer.isGT0 (nMaxEntries, "MaxEntries");
    m_aDelegate = aDelegate;
    m_nMaxEntries = nMaxEntries;
  }

  /**
   * Add an entry to one of the caches unless another thread added one for the
   * key meanwhile, and drop the entry kept longest if the cache is full.
   *
   * @return The entry kept for the key: the given one or the one added before.
   */
  @NonNull
  private <T> T _keep (@NonNull final ICommonsOrderedMap <String, T> aMap,
                       @NonNull final String sKey,
                       @NonNull final T aValue)
  {
    return m_aRWLock.writeLockedGet ( () -> {
      final T aOld = aMap.get (sKey);
      if (aOld != null)
        return aOld;
      if (aMap.size () >= m_nMaxEntries)
        aMap.remove (aMap.getFirstKey ());
      aMap.put (sKey, aValue);
      return aValue;
    });
  }

  /**
   * @return The resolver whose resources are kept. Never <code>null</code>.
   */
  @NonNull
  public IResourceResolver getDelegate ()
  {
    return m_aDelegate;
  }

  /**
   * @return The maximum number of kept documents, and of kept texts.
   */
  public int getMaxEntries ()
  {
    return m_nMaxEntries;
  }

  /**
   * @return The number of documents kept now.
   */
  public int getDocumentCount ()
  {
    return m_aRWLock.readLockedInt (m_aDocuments::size);
  }

  /**
   * @return The number of texts kept now.
   */
  public int getTextCount ()
  {
    return m_aRWLock.readLockedInt (m_aTexts::size);
  }

  /**
   * Drop all kept documents and texts, for example after the resources
   * changed. Runs that already read a document keep it.
   */
  public void clear ()
  {
    m_aRWLock.writeLocked ( () -> {
      m_aDocuments.clear ();
      m_aTexts.clear ();
    });
  }

  @Nullable
  public IXdmNode resolveDocument (@NonNull final ResourceUri aUri)
  {
    final String sKey = aUri.absoluteUri ();
    // Optimisation: a kept document is neither read nor parsed again
    final IXdmNode aKept = m_aRWLock.readLockedGet ( () -> m_aDocuments.get (sKey));
    if (aKept != null)
      return aKept;
    final IXdmNode aDoc = m_aDelegate.resolveDocument (aUri);
    if (aDoc == null)
      return null;
    // A document that concurrent runs share is numbered before it is handed
    // out: numbering on demand is not synchronised
    if (!aDoc.isDocumentOrderAssigned ())
      aDoc.assignDocumentOrder ();
    return _keep (m_aDocuments, sKey, aDoc);
  }

  /**
   * A stylesheet module is never kept: it is parsed with node locations, and the
   * compiler reads it once per compilation.
   */
  @Override
  @Nullable
  public IXdmNode resolveStylesheetModule (@NonNull final ResourceUri aUri)
  {
    return m_aDelegate.resolveStylesheetModule (aUri);
  }

  /**
   * A streamed document is read anew every time.
   */
  @Override
  @Nullable
  public XdmStreamReader openDocumentStream (@NonNull final ResourceUri aUri,
                                             @Nullable final Predicate <XdmQName> aStripWhitespace) throws XdmParseException
  {
    return m_aDelegate.openDocumentStream (aUri, aStripWhitespace);
  }

  @Nullable
  public String resolveText (@NonNull final ResourceUri aUri, @Nullable final String sEncoding)
  {
    // The encoding decides the text, so it is part of the key
    final String sKey = aUri.absoluteUri () + '\u0000' + (sEncoding == null ? "" : sEncoding);
    // Optimisation: a kept text is neither read nor decoded again
    final String sKept = m_aRWLock.readLockedGet ( () -> m_aTexts.get (sKey));
    if (sKept != null)
      return sKept;
    final String sText = m_aDelegate.resolveText (aUri, sEncoding);
    if (sText == null)
      return null;
    return _keep (m_aTexts, sKey, sText);
  }

  /**
   * A collection is resolved anew every time.
   */
  @Override
  @Nullable
  public ICommonsList <? extends IXdmItem> resolveCollection (@NonNull final ResourceUri aUri)
  {
    return m_aDelegate.resolveCollection (aUri);
  }

  /**
   * A URI collection is resolved anew every time.
   */
  @Override
  @Nullable
  public ICommonsList <String> resolveUriCollection (@NonNull final ResourceUri aUri)
  {
    return m_aDelegate.resolveUriCollection (aUri);
  }
}
