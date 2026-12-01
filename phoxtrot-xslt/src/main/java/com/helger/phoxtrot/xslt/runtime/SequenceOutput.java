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
package com.helger.phoxtrot.xslt.runtime;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * An output that keeps the items of a sequence constructor as they are. New
 * nodes are finished (namespace fixup, document order) when they are appended,
 * since they become visible as items immediately.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class SequenceOutput implements IXsltOutput
{
  private final XdmSequence.Builder m_aItems = new XdmSequence.Builder ();

  /**
   * Create a new empty sequence output.
   */
  public SequenceOutput ()
  {}

  public void append (@NonNull final IXdmItem aItem)
  {
    m_aItems.add (aItem);
  }

  /**
   * Keep all items of a sequence, in order. Optimisation: one bulk addition, which shares the item
   * array of the sequence if nothing was collected before (xsl:sequence, a sorting xsl:for-each).
   */
  @Override
  public void appendAll (@NonNull final XdmSequence aSeq)
  {
    m_aItems.addAll (aSeq);
  }

  /**
   * Finish the new node right away (namespace fixup and document order
   * numbering via {@link NamespaceFixup#finish(IXdmNode)}) and keep it as an
   * item.
   */
  public void appendNew (@NonNull final IXdmNode aNode)
  {
    NamespaceFixup.finish (aNode);
    m_aItems.add (aNode);
  }

  /**
   * Get the number of items collected so far.
   *
   * @return The number of items so far.
   */
  public int size ()
  {
    return m_aItems.size ();
  }

  /**
   * Build the sequence of the collected items.
   *
   * @return The collected items.
   */
  @NonNull
  public XdmSequence getSequence ()
  {
    return m_aItems.build ();
  }
}
