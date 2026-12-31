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
package com.helger.phoxtrot.xpath.eval;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.fn.FnAccessor;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * The equality index of general <code>=</code> against long sequences
 * ({@link XPathOperators#getIndexedEquality(XdmSequence, XdmSequence, DynamicContext)}): a
 * sequence is indexed when it is compared a second time in a run. The reference is the same
 * comparison made once per run, which never uses the index.
 *
 * @author Philip Helger
 */
public final class EqualityIndexTest
{
  private static final String DOC;
  static
  {
    final StringBuilder aSB = new StringBuilder ("<r><p v='c7'/><p v='zz'/><p v='5'/>");
    for (int i = 1; i <= 100; ++i)
      aSB.append ("<q>c").append (i).append ("</q>");
    DOC = aSB.append ("</r>").toString ();
  }

  // The long sequences, bound once per run to $big
  private static final String [] BIG = { "(for $i in 1 to 100 return 'c' || $i)",
                                         "(for $i in 1 to 100 return xs:untypedAtomic('c' || $i))",
                                         "(for $i in 1 to 100 return 'c' || $i, 5)",
                                         "(5, for $i in 1 to 100 return 'c' || $i)",
                                         "(for $i in 1 to 100 return 'c' || $i, map { 1: 2 })",
                                         "(for $i in 1 to 100 return xs:anyURI('c' || $i))",
                                         "(for $i in 1 to 100 return xs:token('c' || $i))",
                                         "(for $i in 1 to 100 return $i)",
                                         "(for $i in 1 to 100 return xs:untypedAtomic(string($i)))",
                                         "(for $i in 1 to 100 return xs:untypedAtomic(string($i)), 'x')",
                                         "/r/q",
                                         "(for $i in 1 to 30 return 'c' || $i)" };

  private static final String [] PROBES = { "'c5'",
                                            "'zz'",
                                            "/r/p[1]/@v",
                                            "/r/p/@v",
                                            "/r/p[3]/@v",
                                            "xs:untypedAtomic('c3')",
                                            "xs:untypedAtomic('5')",
                                            "5",
                                            "1e0",
                                            "xs:double('NaN')",
                                            "('zz', 'c9')",
                                            "('zz', 5)",
                                            "(5, 'c9')",
                                            "()",
                                            "xs:anyURI('c4')",
                                            "/r/q[3]",
                                            "(/r/p[2]/@v, xs:untypedAtomic('c100'))",
                                            "map { 1: 2 }" };

  private static final String [] FORMS = { "$big = P",
                                           "P = $big",
                                           "$big != P",
                                           "some $v in $big satisfies P = $v",
                                           "some $v in $big satisfies $v = P" };

  private static final int RUNS = 3;

  @NonNull
  private static IXdmNode _parse (@NonNull final String sXml)
  {
    try
    {
      return new XdmParser ().parse (sXml);
    }
    catch (final XdmParseException ex)
    {
      throw new IllegalArgumentException (ex);
    }
  }

  @NonNull
  private static String _evalOrError (@NonNull final String sExpr, @NonNull final IXdmNode aDoc)
  {
    try
    {
      final CompiledXPath aCompiled = XPathCompiler.compile (sExpr, new StaticContext ());
      final DynamicContext aCtx = aCompiled.createDynamicContext ().withFocus (aDoc, 1, 1);
      final StringBuilder aSB = new StringBuilder ();
      for (final IXdmItem aItem : aCompiled.evaluate (aCtx))
      {
        if (!aSB.isEmpty ())
          aSB.append (' ');
        aSB.append (FnAccessor.getStringValue (aItem));
      }
      return aSB.toString ();
    }
    catch (final XPathException ex)
    {
      return "error " + ex.getCode ();
    }
  }

  @Test
  public void testEquivalence ()
  {
    final IXdmNode aDoc = _parse (DOC);
    for (final String sBig : BIG)
      for (final String sProbe : PROBES)
        for (final String sForm : FORMS)
        {
          final String sTest = sForm.replace ("P", sProbe);
          // Once per run: never indexed
          final String sOnce = _evalOrError ("let $big := " + sBig + " return " + sTest, aDoc);
          final StringBuilder aExpected = new StringBuilder ();
          if (sOnce.startsWith ("error"))
            aExpected.append (sOnce);
          else
            for (int i = 0; i < RUNS; ++i)
            {
              if (i > 0)
                aExpected.append (' ');
              aExpected.append (sOnce);
            }
          // The same sequence compared several times: indexed from the second comparison on
          final String sRepeated = _evalOrError ("let $big := " +
                                                 sBig +
                                                 " return for $i in 1 to " +
                                                 RUNS +
                                                 " return (" +
                                                 sTest +
                                                 ")",
                                                 aDoc);
          assertEquals (sBig + ": " + sTest, aExpected.toString (), sRepeated);
        }
  }

  /**
   * Two long sequences compared once (answered by an index of one of them, used only for this
   * comparison) give the result of the comparisons of all pairs one by one.
   */
  @Test
  public void testTwoLongSequences ()
  {
    final IXdmNode aDoc = _parse (DOC);
    final String [] aLong = { "(for $i in 1 to 100 return 'c' || $i)",
                              "(for $i in 90 to 200 return 'c' || $i)",
                              "(for $i in 101 to 200 return 'c' || $i)",
                              "(for $i in 1 to 100 return xs:untypedAtomic('c' || $i * 3))",
                              "/r/q",
                              "(/r/q, /r/p/@v)",
                              "(for $i in 1 to 100 return 'd' || $i)",
                              "(for $i in 1 to 100 return $i)",
                              "(for $i in 1 to 100 return 'c' || $i, 5)" };
    for (final String sLeft : aLong)
      for (final String sRight : aLong)
      {
        final String sTest = _evalOrError ("let $l := " + sLeft + " let $r := " + sRight + " return $l = $r", aDoc);
        // The same comparison pair by pair (single items, never indexed)
        final String sReference = _evalOrError ("let $l := " +
                                                sLeft +
                                                " let $r := " +
                                                sRight +
                                                " return exists(for $a in $l, $b in $r return $a[. = $b])",
                                                aDoc);
        if (!sTest.startsWith ("error") && !sReference.startsWith ("error"))
          assertEquals (sLeft + " = " + sRight, sReference, sTest);
      }
    // Without a previous comparison, decided by an index of this comparison alone
    final XdmSequence.Builder aLeft = new XdmSequence.Builder ();
    final XdmSequence.Builder aRight = new XdmSequence.Builder ();
    for (int i = 0; i < 100; ++i)
    {
      aLeft.add (XdmAtomic.string ("c" + i));
      aRight.add (XdmAtomic.untyped ("c" + (i + 99)));
    }
    final DynamicContext aCtx = XPathCompiler.compile ("1", new StaticContext ()).createDynamicContext ();
    assertEquals (Boolean.TRUE, XPathOperators.getIndexedEquality (aLeft.build (), aRight.build (), aCtx));
  }

  @Test
  public void testIndexedOnSecondComparison ()
  {
    final XdmSequence.Builder aBuilder = new XdmSequence.Builder ();
    for (int i = 0; i < 100; ++i)
      aBuilder.add (XdmAtomic.string ("c" + i));
    final XdmSequence aBig = aBuilder.build ();
    final XdmSequence aProbe = XdmSequence.of (XdmAtomic.untyped ("c42"));
    final DynamicContext aCtx = XPathCompiler.compile ("1", new StaticContext ()).createDynamicContext ();
    // First comparison: no index
    assertNull (XPathOperators.getIndexedEquality (aProbe, aBig, aCtx));
    // Second comparison of the same sequence: indexed, also with the operands swapped
    assertEquals (Boolean.TRUE, XPathOperators.getIndexedEquality (aBig, aProbe, aCtx));
    assertEquals (Boolean.FALSE,
                  XPathOperators.getIndexedEquality (XdmSequence.of (XdmAtomic.string ("x")), aBig, aCtx));
    // An equal but different sequence object starts again
    final XdmSequence aOther = aBig.subSequence (0, 99);
    assertNull (XPathOperators.getIndexedEquality (aProbe, aOther, aCtx));
    // A short sequence is never indexed
    final XdmSequence aShort = aBig.subSequence (0, XPathOperators.EQUALITY_INDEX_MIN_SIZE - 1);
    assertNull (XPathOperators.getIndexedEquality (aProbe, aShort, aCtx));
    assertNull (XPathOperators.getIndexedEquality (aProbe, aShort, aCtx));
    // A typed probe that cannot be compared with strings is not decided by the index
    assertNull (XPathOperators.getIndexedEquality (XdmSequence.of (XdmAtomic.bool (true)), aBig, aCtx));
    assertNotNull (XPathOperators.getIndexedEquality (XdmSequence.of (XdmAtomic.string ("c1")), aBig, aCtx));
  }
}
