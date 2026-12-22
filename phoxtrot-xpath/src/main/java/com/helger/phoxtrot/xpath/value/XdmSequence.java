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
package com.helger.phoxtrot.xpath.value;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.RandomAccess;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.Nonnegative;
import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.annotation.style.ReturnsMutableCopy;
import com.helger.annotation.style.VisibleForTesting;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmItem;

/**
 * An immutable XDM sequence. A sequence never contains another sequence and the
 * empty sequence is the shared {@link #EMPTY}. A single item is its own
 * singleton sequence. Items are 0-based in this API (XPath positions are
 * 1-based).
 * <p>
 * A sequence of exactly one item keeps the item in a field of its own, without
 * an item array; every other sequence keeps an array that is never shared with
 * a caller and never written. A suffix of a sequence (<code>tail</code>,
 * <code>subsequence($s, 2)</code>, <code>$s[position() &gt; 1]</code>) that
 * keeps at least half of the array shares the array from an offset on (see
 * {@link #subSequence(int, int)}), so that a recursion over the rest of a
 * sequence copies each item at most about twice instead of once per step.
 *
 * @author Philip Helger
 */
@Immutable
public final class XdmSequence implements Iterable <IXdmItem>
{
  private static final IXdmItem [] NO_ITEMS = new IXdmItem [0];

  /** The shared empty sequence. */
  public static final XdmSequence EMPTY = new XdmSequence (NO_ITEMS);

  // The items of a sequence of zero or at least two items are those of this array from m_nOffset
  // to its end; null for one item
  private final IXdmItem [] m_aItems;
  // The index of the first item in m_aItems (0 unless the sequence is a suffix of another one)
  private final int m_nOffset;
  // For one item: the item. Otherwise an item type all items were found to match (see
  // getWithItemTypeMark), or null. One field for both keeps an instance at 24 bytes (compressed
  // oops) with the offset.
  private final Object m_aSingleOrMark;

  private XdmSequence (@NonNull final IXdmItem [] aItems)
  {
    this (aItems, 0, null);
  }

  private XdmSequence (@NonNull final IXdmItem [] aItems,
                       @Nonnegative final int nOffset,
                       @Nullable final Object aItemTypeMark)
  {
    m_aItems = aItems;
    m_nOffset = nOffset;
    m_aSingleOrMark = aItemTypeMark;
  }

  private XdmSequence (@NonNull final IXdmItem aSingle)
  {
    m_aItems = null;
    m_nOffset = 0;
    m_aSingleOrMark = aSingle;
  }

  /**
   * Create a sequence of one item.
   *
   * @param aItem
   *        The item.
   * @return A new sequence with exactly this item.
   */
  @NonNull
  public static XdmSequence of (@NonNull final IXdmItem aItem)
  {
    ValueEnforcer.notNull (aItem, "Item");
    return new XdmSequence (aItem);
  }

  /**
   * Create a sequence from items.
   *
   * @param aItems
   *        The items; the array is copied.
   * @return The sequence
   */
  @NonNull
  public static XdmSequence of (@NonNull final IXdmItem... aItems)
  {
    ValueEnforcer.notNull (aItems, "Items");
    return switch (aItems.length)
    {
      case 0 -> EMPTY;
      case 1 -> new XdmSequence (aItems[0]);
      default -> new XdmSequence (Arrays.copyOf (aItems, aItems.length, IXdmItem [].class));
    };
  }

  /**
   * Create a sequence from a list of items.
   *
   * @param aItems
   *        The items; the list is copied.
   * @return The sequence
   */
  @NonNull
  public static XdmSequence of (@NonNull final List <? extends IXdmItem> aItems)
  {
    ValueEnforcer.notNull (aItems, "Items");
    return switch (aItems.size ())
    {
      case 0 -> EMPTY;
      case 1 -> new XdmSequence (aItems.get (0));
      default -> new XdmSequence (aItems.toArray (new IXdmItem [aItems.size ()]));
    };
  }

  /**
   * Concatenate sequences (the comma operator).
   *
   * @param aParts
   *        The sequences to join, none <code>null</code>.
   * @return The joined sequence
   */
  @NonNull
  public static XdmSequence concat (@NonNull final XdmSequence... aParts)
  {
    int nTotal = 0;
    XdmSequence aOnlyNonEmpty = null;
    int nNonEmpty = 0;
    for (final XdmSequence aPart : aParts)
      if (!aPart.isEmpty ())
      {
        nTotal += aPart.size ();
        aOnlyNonEmpty = aPart;
        nNonEmpty++;
      }
    if (nNonEmpty == 0)
      return EMPTY;
    if (nNonEmpty == 1)
      return aOnlyNonEmpty;
    final IXdmItem [] aRet = new IXdmItem [nTotal];
    int nPos = 0;
    for (final XdmSequence aPart : aParts)
      nPos = aPart._copyTo (aRet, nPos);
    return new XdmSequence (aRet);
  }

  /**
   * Copy the items of this sequence into an array.
   *
   * @return The position after the last copied item.
   */
  private int _copyTo (@NonNull final IXdmItem [] aTarget, @Nonnegative final int nPos)
  {
    if (m_aItems == null)
    {
      aTarget[nPos] = (IXdmItem) m_aSingleOrMark;
      return nPos + 1;
    }
    final int nSize = m_aItems.length - m_nOffset;
    System.arraycopy (m_aItems, m_nOffset, aTarget, nPos, nSize);
    return nPos + nSize;
  }

  /**
   * Get the number of items.
   *
   * @return The item count. Always &ge; 0.
   */
  @Nonnegative
  public int size ()
  {
    return m_aItems == null ? 1 : m_aItems.length - m_nOffset;
  }

  /**
   * Check if this sequence has no items.
   *
   * @return <code>true</code> if the sequence is empty.
   */
  public boolean isEmpty ()
  {
    return m_aItems != null && m_aItems.length == m_nOffset;
  }

  /**
   * Get the atomic type of a single atomic item.
   *
   * @return The type of the only item if this sequence is exactly one atomic
   *         value, otherwise <code>null</code>.
   */
  @Nullable
  public EAtomicType getSingleAtomicType ()
  {
    return m_aItems == null && m_aSingleOrMark instanceof final XdmAtomic aAtomic ? aAtomic.getType () : null;
  }

  /**
   * Check if this sequence has exactly one item.
   *
   * @return <code>true</code> if the sequence consists of exactly one item.
   */
  public boolean isSingleton ()
  {
    return m_aItems == null;
  }

  /**
   * Get an item by index.
   *
   * @param nIndex
   *        0-based item index.
   * @return The item at the index.
   * @throws ArrayIndexOutOfBoundsException
   *         if the index is negative or not below {@link #size()}
   */
  @NonNull
  public IXdmItem get (@Nonnegative final int nIndex)
  {
    if (m_aItems != null)
    {
      // A negative index must not reach the items before the offset
      if (nIndex < 0)
        throw new ArrayIndexOutOfBoundsException (nIndex);
      return m_aItems[m_nOffset + nIndex];
    }
    if (nIndex != 0)
      throw new ArrayIndexOutOfBoundsException (nIndex);
    return (IXdmItem) m_aSingleOrMark;
  }

  /**
   * Get the first item.
   *
   * @return The first item.
   * @throws NoSuchElementException
   *         if the sequence is empty.
   */
  @NonNull
  public IXdmItem getFirst ()
  {
    if (m_aItems == null)
      return (IXdmItem) m_aSingleOrMark;
    if (m_aItems.length == m_nOffset)
      throw new NoSuchElementException ();
    return m_aItems[m_nOffset];
  }

  /**
   * Get a range of items. A suffix of at least two items (the range ends at the end of this
   * sequence) that keeps at least half of the item array shares the array, with the item type
   * mark; any other range of at least two items is copied. Measured against the array and not
   * against this sequence, a recursion that drops the first item per step (<code>tail($s)</code>)
   * shares until half of the array is dropped and then copies the other half once, so it copies
   * each item at most about twice in all (instead of once per step, quadratic), and a short range
   * never keeps a long array alive.
   *
   * @param nFrom
   *        0-based start, inclusive
   * @param nTo
   *        0-based end, exclusive
   * @return The subsequence
   */
  @NonNull
  public XdmSequence subSequence (@Nonnegative final int nFrom, @Nonnegative final int nTo)
  {
    if (nFrom >= nTo)
      return EMPTY;
    final int nSize = size ();
    if (nFrom == 0 && nTo == nSize)
      return this;
    final IXdmItem [] aItems;
    final int nOffset;
    final Object aMark;
    if (m_aItems == null)
    {
      aItems = new IXdmItem [] { (IXdmItem) m_aSingleOrMark };
      nOffset = 0;
      aMark = null;
    }
    else
    {
      aItems = m_aItems;
      nOffset = m_nOffset;
      aMark = m_aSingleOrMark;
    }
    if (nTo - nFrom == 1 && nOffset + nFrom < aItems.length)
      return new XdmSequence (aItems[nOffset + nFrom]);
    if (nTo == nSize && 2L * (nTo - nFrom) >= aItems.length)
    {
      // Optimisation: a suffix that keeps at least half of the array shares it (the array is
      // never written), so that a recursion over tail($s) is linear and not quadratic
      return new XdmSequence (aItems, nOffset + nFrom, aMark);
    }
    // Arrays.copyOfRange pads a range beyond the end with null, as before (the end of the
    // array is the end of the sequence)
    final IXdmItem [] aRange = Arrays.copyOfRange (aItems, nOffset + nFrom, nOffset + nTo);
    if (aRange.length == 1)
      return new XdmSequence (aRange[0]);
    // The items of a range are items of this sequence: they match the item type it is marked with
    // (unless padded beyond the end)
    return new XdmSequence (aRange, 0, nTo <= nSize ? aMark : null);
  }

  /**
   * Internal, for tests: check whether two sequences share their item array.
   *
   * @param aOther
   *        The other sequence. May not be <code>null</code>.
   * @return <code>true</code> if both keep their items in the same array.
   */
  @VisibleForTesting
  boolean isSharingItemsWith (@NonNull final XdmSequence aOther)
  {
    return m_aItems != null && m_aItems == aOther.m_aItems;
  }

  /**
   * Internal: the item type mark of this sequence (see {@link #getWithItemTypeMark(Object)}).
   *
   * @return The item type all items of this sequence were found to match, or <code>null</code> if
   *         unknown (always for fewer than two items).
   */
  @Nullable
  public Object getItemTypeMark ()
  {
    return m_aItems == null ? null : m_aSingleOrMark;
  }

  /**
   * Internal, for the sequence type matching: remember that all items match an item type, so that a
   * check of this sequence or of a subsequence ({@link #subSequence(int, int)}) against an equal
   * item type need not look at the items again. The mark must only be set for an item type whose
   * match depends on nothing but the item.
   *
   * @param aItemType
   *        The item type all items match. May not be <code>null</code>.
   * @return This sequence if it has fewer than two items or already has an equal mark, otherwise a
   *         sequence with the same items (sharing the item array) and the mark.
   */
  @NonNull
  public XdmSequence getWithItemTypeMark (@NonNull final Object aItemType)
  {
    if (m_aItems == null || m_aItems.length - m_nOffset < 2 || aItemType.equals (m_aSingleOrMark))
      return this;
    return new XdmSequence (m_aItems, m_nOffset, aItemType);
  }

  /**
   * Get a copy of the items as a list.
   *
   * @return A new list with the items in sequence order.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <IXdmItem> getAsList ()
  {
    if (m_aItems == null)
    {
      final ICommonsList <IXdmItem> ret = new CommonsArrayList <> (1);
      ret.add ((IXdmItem) m_aSingleOrMark);
      return ret;
    }
    if (m_nOffset == 0)
      return new CommonsArrayList <> (m_aItems);
    final ICommonsList <IXdmItem> ret = new CommonsArrayList <> (m_aItems.length - m_nOffset);
    for (int i = m_nOffset; i < m_aItems.length; ++i)
      ret.add (m_aItems[i]);
    return ret;
  }

  /**
   * @return An iterator over the items in sequence order, reading the item
   *         array (or the single item) directly; it does not support
   *         <code>remove</code>.
   */
  @Override
  public Iterator <IXdmItem> iterator ()
  {
    if (m_aItems == null)
      return new Iterator <> ()
      {
        private boolean m_bDone = false;

        public boolean hasNext ()
        {
          return !m_bDone;
        }

        public IXdmItem next ()
        {
          if (m_bDone)
            throw new NoSuchElementException ();
          m_bDone = true;
          return (IXdmItem) m_aSingleOrMark;
        }
      };
    return new Iterator <> ()
    {
      private int m_nIndex = m_nOffset;

      public boolean hasNext ()
      {
        return m_nIndex < m_aItems.length;
      }

      public IXdmItem next ()
      {
        if (m_nIndex >= m_aItems.length)
          throw new NoSuchElementException ();
        return m_aItems[m_nIndex++];
      }
    };
  }

  /**
   * Collects items without the copying that {@link #of(List)} does for every
   * call. No array is allocated for the first item; {@link #build()} hands the
   * buffer over to the sequence when it is exactly full and copies it only on
   * the next {@link #add(IXdmItem)}.
   */
  @NotThreadSafe
  public static final class Builder
  {
    private final int m_nInitialCapacity;
    private IXdmItem m_aFirst;
    private IXdmItem [] m_aBuf;
    private int m_nSize = 0;
    // Whether m_aBuf is owned by a built sequence and must not be written
    private boolean m_bShared = false;
    // A sequence of at least two items added to the empty builder, whose items are the items of
    // the builder until the next change (m_aFirst and m_aBuf are null meanwhile); otherwise null
    private XdmSequence m_aSharedSeq;

    /** A builder whose buffer starts with room for 8 items. */
    public Builder ()
    {
      this (8);
    }

    /**
     * Create a builder with the given initial capacity.
     *
     * @param nInitialCapacity
     *        The number of items the buffer has room for when the second item
     *        is added; at least 2 are used.
     */
    public Builder (@Nonnegative final int nInitialCapacity)
    {
      m_nInitialCapacity = Math.max (2, nInitialCapacity);
    }

    /**
     * Copy the items of the shared sequence into a buffer of its own with room for the given
     * number of items.
     */
    private void _copySharedSequence (@Nonnegative final int nCapacity)
    {
      final IXdmItem [] aBuf = new IXdmItem [nCapacity];
      m_aSharedSeq._copyTo (aBuf, 0);
      m_aBuf = aBuf;
      m_bShared = false;
      m_aSharedSeq = null;
    }

    /**
     * Make room for more items at once: the buffer gets at least the room for
     * the current and the additional items (growing to at least double its
     * size, so that repeated calls stay linear), and is no longer shared with a
     * built sequence. Nothing happens while the items fit into the first-item
     * field.
     */
    private void _reserve (@Nonnegative final int nAdditional)
    {
      final int nTotal = m_nSize + nAdditional;
      if (nTotal <= 1)
        return;
      if (m_aSharedSeq != null)
      {
        _copySharedSequence (Math.max (m_nSize * 2, nTotal));
        return;
      }
      if (m_aBuf == null)
      {
        m_aBuf = new IXdmItem [Math.max (m_nInitialCapacity, nTotal)];
        if (m_nSize == 1)
          m_aBuf[0] = m_aFirst;
        m_aFirst = null;
      }
      else
        if (m_bShared || nTotal > m_aBuf.length)
        {
          m_aBuf = Arrays.copyOf (m_aBuf, nTotal > m_aBuf.length ? Math.max (m_aBuf.length * 2, nTotal) : m_aBuf.length);
          m_bShared = false;
        }
    }

    /**
     * Append one item, allocating the buffer for the second item and doubling
     * it when it is full. Unlike {@link XdmSequence#of(IXdmItem)} the item is
     * not checked for <code>null</code>.
     *
     * @param aItem
     *        The item to append.
     * @return this for chaining
     */
    @NonNull
    public Builder add (@NonNull final IXdmItem aItem)
    {
      if (m_aSharedSeq != null)
      {
        _copySharedSequence (m_nSize * 2);
        m_aBuf[m_nSize++] = aItem;
        return this;
      }
      if (m_aBuf == null)
      {
        if (m_nSize == 0)
        {
          m_aFirst = aItem;
          m_nSize = 1;
          return this;
        }
        m_aBuf = new IXdmItem [m_nInitialCapacity];
        m_aBuf[0] = m_aFirst;
        m_aFirst = null;
      }
      else
        if (m_nSize == m_aBuf.length || m_bShared)
        {
          m_aBuf = Arrays.copyOf (m_aBuf, m_nSize == m_aBuf.length ? m_nSize * 2 : m_aBuf.length);
          m_bShared = false;
        }
      m_aBuf[m_nSize++] = aItem;
      return this;
    }

    /**
     * Append all items of a sequence, in order: into an empty builder by
     * sharing the sequence until the next change (so that {@link #build()}
     * returns it), otherwise copied at once.
     *
     * @param aSeq
     *        The sequence whose items are appended.
     * @return this for chaining
     */
    @NonNull
    public Builder addAll (@NonNull final XdmSequence aSeq)
    {
      if (aSeq.m_aItems == null)
        return add ((IXdmItem) aSeq.m_aSingleOrMark);
      final int nCount = aSeq.size ();
      if (nCount > 1 && m_nSize == 0)
      {
        // A sequence is immutable: share it until the next change (also a
        // suffix that shares the array of another sequence)
        m_aFirst = null;
        m_aBuf = null;
        m_bShared = false;
        m_aSharedSeq = aSeq;
        m_nSize = nCount;
      }
      else
        if (nCount > 1)
        {
          _reserve (nCount);
          aSeq._copyTo (m_aBuf, m_nSize);
          m_nSize += nCount;
        }
        else
          if (nCount == 1)
            add (aSeq.getFirst ());
      return this;
    }

    /**
     * Get the number of items added so far.
     *
     * @return The item count. Always &ge; 0.
     */
    @Nonnegative
    public int size ()
    {
      return m_nSize;
    }

    /**
     * Build the sequence from the items added so far.
     *
     * @return {@link XdmSequence#EMPTY} if no item was added, the single-item
     *         sequence for one item, the sequence added to the empty builder
     *         by {@link #addAll(XdmSequence)} if nothing was added since,
     *         otherwise a sequence over the buffer
     *         (taken over if it is exactly full, else a trimmed copy). The
     *         builder stays usable and later additions do not affect the
     *         result.
     */
    @NonNull
    public XdmSequence build ()
    {
      if (m_aSharedSeq != null)
        return m_aSharedSeq;
      if (m_nSize == 0)
        return EMPTY;
      if (m_nSize == 1)
        return new XdmSequence (m_aBuf == null ? m_aFirst : m_aBuf[0]);
      if (m_nSize == m_aBuf.length)
      {
        m_bShared = true;
        return new XdmSequence (m_aBuf);
      }
      return new XdmSequence (Arrays.copyOf (m_aBuf, m_nSize));
    }
  }

  /**
   * A list that collects items for one sequence, for code that fills a
   * {@link List} (such as the axis navigation): the same buffer handling as
   * {@link Builder}, with the list operations <code>add</code>,
   * <code>addAll</code>, <code>get</code> and <code>size</code>. Items are
   * not checked for <code>null</code>.
   *
   * @param <T>
   *        The item type the filling code works with.
   */
  @NotThreadSafe
  public static final class ListBuilder <T extends IXdmItem> extends AbstractList <T> implements RandomAccess
  {
    private final Builder m_aBuilder = new Builder ();

    /** An empty list builder. */
    public ListBuilder ()
    {}

    @Override
    public boolean add (@NonNull final T aItem)
    {
      m_aBuilder.add (aItem);
      return true;
    }

    /**
     * Append all items of a collection in its iteration order. Into an empty
     * list of more than one item they are copied at once with
     * {@link Collection#toArray(Object[])}, and that array becomes the buffer.
     */
    @Override
    public boolean addAll (@NonNull final Collection <? extends T> aItems)
    {
      final int nCount = aItems.size ();
      if (nCount == 0)
        return false;
      final Builder aBuilder = m_aBuilder;
      if (aBuilder.m_nSize == 0 && nCount > 1)
      {
        final IXdmItem [] aArray = aItems.toArray (new IXdmItem [nCount]);
        aBuilder.m_aFirst = null;
        aBuilder.m_aBuf = aArray;
        aBuilder.m_nSize = aArray.length;
        aBuilder.m_bShared = false;
        return true;
      }
      aBuilder._reserve (nCount);
      for (final T aItem : aItems)
        aBuilder.add (aItem);
      return true;
    }

    @Override
    @SuppressWarnings ("unchecked")
    public T get (@Nonnegative final int nIndex)
    {
      if (nIndex < 0 || nIndex >= m_aBuilder.m_nSize)
        throw new IndexOutOfBoundsException (nIndex);
      return (T) (m_aBuilder.m_aBuf == null ? m_aBuilder.m_aFirst : m_aBuilder.m_aBuf[nIndex]);
    }

    @Override
    public int size ()
    {
      return m_aBuilder.m_nSize;
    }

    /**
     * Build the sequence of the collected items.
     *
     * @return The sequence of the collected items, as
     *         {@link Builder#build()} gives it.
     */
    @NonNull
    public XdmSequence build ()
    {
      return m_aBuilder.build ();
    }
  }
}
