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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.annotation.concurrent.Immutable;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests for {@link XdmSequence#subSequence(int, int)}, whose suffixes share the item
 * array of the sequence they are taken from: random chains of ranges, item type marks, builder
 * additions and concatenations, each applied to the latest or an earlier version, are compared with
 * a copied {@link List} per version (the copying form). Every version must stay unchanged.
 *
 * @author Philip Helger
 */
public final class XdmSequencePropertyTest
{
  private static final int OP_RANGE = 0;
  private static final int OP_SUFFIX = 1;
  private static final int OP_MARK = 2;
  private static final int OP_BUILDER = 3;
  @SuppressWarnings ("unused")
  private static final int OP_CONCAT = 4;
  private static final int OP_COUNT = 5;

  /** An item type mark; only its identity matters here */
  private static final Object MARK = "mark";

  /** One operation on an earlier version, with two numbers for positions */
  @Immutable
  private record Op (int base, int kind, int pos1, int pos2)
  {}

  /** Up to 30 operations; suffixes (tail) are the most frequent */
  private static final IGenerator <List <Op>> OPS = Generators.lists (Generators.lists (Generators.ints (0, 1000), 4, 4)
                                                                                .map (x -> {
                                                                                  final int nKind = x.get (1)
                                                                                                     .intValue () % 8;
                                                                                  return new Op (x.get (0).intValue (),
                                                                                                 nKind < OP_COUNT ? nKind
                                                                                                                  : OP_SUFFIX,
                                                                                                 x.get (2).intValue (),
                                                                                                 x.get (3).intValue ());
                                                                                }), 0, 30);

  /** Check every accessor of the sequence against the model. */
  private static void _assertMatchesModel (@NonNull final String sMsg,
                                           @NonNull final List <IXdmItem> aModel,
                                           @NonNull final XdmSequence aSeq)
  {
    final int nSize = aModel.size ();
    assertEquals (sMsg, nSize, aSeq.size ());
    assertTrue (sMsg, (nSize == 0) == aSeq.isEmpty ());
    assertTrue (sMsg, (nSize == 1) == aSeq.isSingleton ());
    for (int i = 0; i < nSize; ++i)
      assertSame (sMsg + " [" + i + "]", aModel.get (i), aSeq.get (i));
    for (final int nIndex : new int [] { -1, nSize })
      try
      {
        aSeq.get (nIndex);
        fail (sMsg + ": get (" + nIndex + ")");
      }
      catch (final ArrayIndexOutOfBoundsException ex)
      {
        // expected
      }
    if (nSize > 0)
      assertSame (sMsg, aModel.get (0), aSeq.getFirst ());
    final ICommonsList <IXdmItem> aList = aSeq.getAsList ();
    assertEquals (sMsg, aModel, aList);
    int nIndex = 0;
    final Iterator <IXdmItem> it = aSeq.iterator ();
    while (it.hasNext ())
      assertSame (sMsg, aModel.get (nIndex++), it.next ());
    assertEquals (sMsg, nSize, nIndex);
    // The copying form of the whole sequence and of the builder
    _assertSameItems (sMsg, aModel, XdmSequence.of (aList));
    _assertSameItems (sMsg, aModel, new XdmSequence.Builder ().addAll (aSeq).build ());
    _assertSameItems (sMsg, aModel, XdmSequence.concat (XdmSequence.EMPTY, aSeq));
    if (nSize < 2)
      assertNull (sMsg, aSeq.getItemTypeMark ());
  }

  private static void _assertSameItems (@NonNull final String sMsg,
                                        @NonNull final List <IXdmItem> aModel,
                                        @NonNull final XdmSequence aSeq)
  {
    assertEquals (sMsg, aModel.size (), aSeq.size ());
    for (int i = 0; i < aModel.size (); ++i)
      assertSame (sMsg + " [" + i + "]", aModel.get (i), aSeq.get (i));
  }

  /**
   * Ranges (also suffixes of suffixes), item type marks, builder additions and concatenations
   * applied to any version give the items of the model (a copied list per version), and no
   * operation changes an earlier version. The mark of a range is the mark of its source.
   */
  @Test
  public void testRangesMatchCopies ()
  {
    new PropertyChecker ().setTries (1000).forAll (Generators.ints (0, 40), OPS, (aInitialSize, aOps) -> {
      final List <XdmSequence> aVersions = new ArrayList <> ();
      final List <List <IXdmItem>> aModels = new ArrayList <> ();
      final List <IXdmItem> aInitial = new ArrayList <> ();
      for (int i = 0; i < aInitialSize.intValue (); ++i)
        aInitial.add (XdmAtomic.integer (1000 + i));
      aVersions.add (XdmSequence.of (aInitial));
      aModels.add (aInitial);
      for (final Op aOp : aOps)
      {
        final int nBase = aOp.base () % aVersions.size ();
        final XdmSequence aSeq = aVersions.get (nBase);
        final List <IXdmItem> aModel = aModels.get (nBase);
        final int nSize = aModel.size ();
        final XdmSequence aNew;
        final List <IXdmItem> aNewModel;
        switch (aOp.kind ())
        {
          case OP_RANGE:
          {
            final int nFrom = nSize == 0 ? 0 : aOp.pos1 () % (nSize + 1);
            final int nTo = nFrom + (nSize == 0 ? 0 : aOp.pos2 () % (nSize - nFrom + 1));
            aNew = aSeq.subSequence (nFrom, nTo);
            aNewModel = new ArrayList <> (aModel.subList (nFrom, nTo));
            break;
          }
          case OP_SUFFIX:
          {
            // tail($s), subsequence($s, 2) and $s[position() > n]
            final int nFrom = Math.min (nSize, 1 + aOp.pos1 () % 3);
            aNew = aSeq.subSequence (nFrom, nSize);
            aNewModel = new ArrayList <> (aModel.subList (nFrom, nSize));
            break;
          }
          case OP_MARK:
            aNew = aSeq.getWithItemTypeMark (MARK);
            aNewModel = aModel;
            assertSame (nSize >= 2 ? MARK : null, aNew.getItemTypeMark ());
            break;
          case OP_BUILDER:
          {
            final XdmSequence.Builder aBuilder = new XdmSequence.Builder ();
            aBuilder.addAll (aSeq);
            aNewModel = new ArrayList <> (aModel);
            for (int i = aOp.pos1 () % 3; i > 0; --i)
            {
              final IXdmItem aItem = XdmAtomic.integer (2000 + i);
              aBuilder.add (aItem);
              aNewModel.add (aItem);
            }
            if (aOp.pos2 () % 2 == 0)
            {
              aBuilder.addAll (aSeq);
              aNewModel.addAll (aModel);
            }
            aNew = aBuilder.build ();
            break;
          }
          default:
          {
            final XdmSequence aOther = aVersions.get (aOp.pos1 () % aVersions.size ());
            aNew = XdmSequence.concat (aSeq, aOther);
            aNewModel = new ArrayList <> (aModel);
            aNewModel.addAll (aModels.get (aOp.pos1 () % aVersions.size ()));
            break;
          }
        }
        if ((aOp.kind () == OP_RANGE || aOp.kind () == OP_SUFFIX) && aNewModel.size () >= 2)
          assertSame (aSeq.getItemTypeMark (), aNew.getItemTypeMark ());
        aVersions.add (aNew);
        aModels.add (aNewModel);
      }
      for (int i = 0; i < aVersions.size (); ++i)
        _assertMatchesModel ("version " + i + " of " + aOps, aModels.get (i), aVersions.get (i));
    });
  }

  /**
   * A recursion that drops the first item per step (<code>tail($s)</code>) copies each item at most
   * about twice in all: a suffix shares the array until half of it is dropped. The copying form
   * copied n * (n - 1) / 2 items.
   */
  @Test
  public void testTailRecursionIsLinear ()
  {
    final int nCount = 100_000;
    final IXdmItem [] aItems = new IXdmItem [nCount];
    for (int i = 0; i < nCount; ++i)
      aItems[i] = XdmAtomic.integer (i);
    XdmSequence aSeq = XdmSequence.of (aItems);
    long nCopied = 0;
    int nExpected = 0;
    while (!aSeq.isEmpty ())
    {
      assertSame (aItems[nExpected], aSeq.getFirst ());
      final XdmSequence aTail = aSeq.subSequence (1, aSeq.size ());
      if (aTail.size () >= 2 && !aTail.isSharingItemsWith (aSeq))
        nCopied += aTail.size ();
      aSeq = aTail;
      nExpected++;
    }
    assertEquals (nCount, nExpected);
    assertTrue ("copied " + nCopied, nCopied <= nCount);
    // The same through the remainder from position 3 on: n / 2 recursion steps
    aSeq = XdmSequence.of (aItems);
    nCopied = 0;
    while (aSeq.size () > 2)
    {
      final XdmSequence aRest = aSeq.subSequence (2, aSeq.size ());
      if (aRest.size () >= 2 && !aRest.isSharingItemsWith (aSeq))
        nCopied += aRest.size ();
      aSeq = aRest;
    }
    assertTrue ("copied " + nCopied, nCopied <= nCount);
  }

  /**
   * A short range of a long sequence is copied, so that it does not keep the long array alive; a
   * suffix that keeps at least half of it shares it.
   */
  @Test
  public void testShortRangeIsCopied ()
  {
    final IXdmItem [] aItems = new IXdmItem [10];
    for (int i = 0; i < aItems.length; ++i)
      aItems[i] = XdmAtomic.integer (i);
    final XdmSequence aSeq = XdmSequence.of (aItems);
    assertTrue (aSeq.subSequence (5, 10).isSharingItemsWith (aSeq));
    assertTrue (aSeq.subSequence (1, 10).subSequence (4, 9).isSharingItemsWith (aSeq));
    assertTrue (!aSeq.subSequence (6, 10).isSharingItemsWith (aSeq));
    assertTrue (!aSeq.subSequence (1, 10).subSequence (5, 9).isSharingItemsWith (aSeq));
    // A range that does not end at the end is copied
    assertTrue (!aSeq.subSequence (0, 9).isSharingItemsWith (aSeq));
    assertTrue (!aSeq.subSequence (1, 9).isSharingItemsWith (aSeq));
  }

  /**
   * The XPath forms of a suffix share the array of their argument: <code>tail</code>,
   * <code>subsequence</code> without length, <code>remove</code> of the first item and a position
   * predicate.
   */
  @Test
  public void testXPathSuffixesShare ()
  {
    final XdmQName aVarName = new XdmQName ("s");
    final StaticContext aStaticCtx = new StaticContext ();
    aStaticCtx.declareVariable (aVarName);
    final IXdmItem [] aItems = new IXdmItem [100];
    for (int i = 0; i < aItems.length; ++i)
      aItems[i] = XdmAtomic.integer (i);
    final XdmSequence aSeq = XdmSequence.of (aItems);
    for (final String sExpr : new String [] { "tail($s)",
                                              "subsequence($s, 2)",
                                              "remove($s, 1)",
                                              "$s[position() > 1]",
                                              "tail(tail($s))" })
    {
      final CompiledXPath aXPath = XPathCompiler.compile (sExpr, aStaticCtx);
      final XdmSequence aResult = aXPath.evaluate (aXPath.createDynamicContext ().withVariable (aVarName, aSeq));
      assertTrue (sExpr, aResult.isSharingItemsWith (aSeq));
      assertSame (sExpr, aItems[aItems.length - 1], aResult.get (aResult.size () - 1));
    }
  }
}
