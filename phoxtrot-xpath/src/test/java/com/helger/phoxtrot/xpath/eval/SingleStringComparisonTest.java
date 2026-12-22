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
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

import com.helger.base.wrapper.Wrapper;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.XPathPropertyTestHelper;
import com.helger.phoxtrot.xpath.ast.EComparisonOp;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Differential test for the general <code>=</code> and <code>!=</code> of operands that are
 * no literals, which compare strings when one operand is one string or untyped value (see
 * <code>XPathEvaluator.ComparisonNode</code>): the comparison gives the same result or error as
 * the generic comparison ({@link XPathOperators#compare(EComparisonOp, XdmSequence, XdmSequence,
 * DynamicContext)}) of the two operands evaluated on their own (left first), with every node of
 * the document as context item, also against a sequence long enough for the equality index.
 *
 * @author Philip Helger
 */
public final class SingleStringComparisonTest
{
  /** Operands that are no literals: strings, untyped values, nodes, and values to leave alone */
  private static final String [] OPERANDS = { "@x",
                                              "@y",
                                              "$v",
                                              "$w",
                                              "a",
                                              "*",
                                              "text()",
                                              ".",
                                              "..",
                                              "/",
                                              "string(@x)",
                                              "data(@x)",
                                              "@x/string()",
                                              "upper-case(@x)",
                                              "name()",
                                              "(@x, 1)",
                                              "(@x, @y)",
                                              "($v, $w)",
                                              "comment()",
                                              "processing-instruction()",
                                              "xs:anyURI(string(@x))",
                                              "xs:token(string(@x))",
                                              "number(@x)",
                                              "//@x",
                                              "(//@x)[1]",
                                              "//text()",
                                              "//@x ! xs:untypedAtomic(.)",
                                              "(for $i in 1 to 70 return string($i))",
                                              "(for $i in 1 to 70 return xs:untypedAtomic($i))",
                                              "error()" };

  private static final IGenerator <XdmSequence> VALUES = Generators.of (XdmSequence.EMPTY,
                                                                        XdmSequence.of (XdmAtomic.string ("a")),
                                                                        XdmSequence.of (XdmAtomic.string ("1")),
                                                                        XdmSequence.of (XdmAtomic.untyped ("a")),
                                                                        XdmSequence.of (XdmAtomic.untyped ("2")),
                                                                        XdmSequence.of (XdmAtomic.anyUri ("a")),
                                                                        XdmSequence.of (XdmAtomic.string ("a"), XdmAtomic.string ("1")),
                                                                        XdmSequence.of (XdmAtomic.integer (1)),
                                                                        XdmSequence.of (XdmAtomic.dbl (2.0)));

  private final XPathPropertyTestHelper m_aHelper = new XPathPropertyTestHelper ();

  /**
   * @return The error code of the evaluation, or <code>null</code> if it succeeded (the result
   *         is then put into the holder).
   */
  @Nullable
  private String _tryEval (@NonNull final String sExpr,
                           @NonNull final IXdmItem aContextItem,
                           @NonNull final XdmSequence aV,
                           @NonNull final XdmSequence aW,
                           @NonNull final Wrapper <XdmSequence> aResult)
  {
    try
    {
      aResult.set (m_aHelper.eval (sExpr, aContextItem, aV, aW));
      return null;
    }
    catch (final XPathException ex)
    {
      return ex.getCode ();
    }
  }

  /**
   * @return The error code of the generic comparison, or <code>null</code> if it succeeded
   *         (the result is then put into the holder).
   */
  @Nullable
  private String _tryGeneric (@NonNull final EComparisonOp eOp,
                              @NonNull final XdmSequence aLeft,
                              @NonNull final XdmSequence aRight,
                              @NonNull final Wrapper <XdmSequence> aResult)
  {
    // A fresh context of the same static context (codepoint collation, no XPath 1.0 mode)
    final DynamicContext aCtx = m_aHelper.compile ("1").createDynamicContext ();
    try
    {
      aResult.set (XPathOperators.compare (eOp, aLeft, aRight, aCtx));
      return null;
    }
    catch (final XPathException ex)
    {
      return ex.getCode ();
    }
  }

  @NonNull
  private static List <IXdmItem> _getContextItems (@NonNull final IXdmNode aDoc)
  {
    final List <IXdmItem> ret = new ArrayList <> ();
    ret.add (aDoc);
    final List <IXdmNode> aStack = new ArrayList <> ();
    aStack.add (aDoc);
    while (!aStack.isEmpty ())
    {
      final IXdmNode aNode = aStack.remove (aStack.size () - 1);
      for (int i = 0; i < aNode.getAttributeCount (); ++i)
        ret.add (aNode.getAttributeAtIndex (i));
      for (int i = 0; i < aNode.getChildCount (); ++i)
      {
        final IXdmNode aChild = aNode.getChildAtIndex (i);
        ret.add (aChild);
        aStack.add (aChild);
      }
    }
    return ret;
  }

  /**
   * <code>A = B</code> and <code>A != B</code> give what the generic comparison gives for the
   * values of A and B, or the error of A, else of B, else of the comparison.
   */
  @Test
  public void testMatchesGenericComparison ()
  {
    new PropertyChecker ().setTries (150)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.lists (Generators.ints (0, 1000), 3, 3),
                                   VALUES,
                                   VALUES,
                                   (sXml, aChoice, aV, aW) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final String sLeft = OPERANDS[aChoice.get (0).intValue () % OPERANDS.length];
                                     final String sRight = OPERANDS[aChoice.get (1).intValue () % OPERANDS.length];
                                     final boolean bEqual = aChoice.get (2).intValue () % 2 == 0;
                                     final EComparisonOp eOp = bEqual ? EComparisonOp.GENERAL_EQ : EComparisonOp.GENERAL_NE;
                                     final String sExpr = sLeft + (bEqual ? " = " : " != ") + sRight;
                                     for (final IXdmItem aContextItem : _getContextItems (aDoc))
                                     {
                                       final String sMsg = sExpr + " at " + aContextItem;
                                       final Wrapper <XdmSequence> aLeft = new Wrapper <> ();
                                       final Wrapper <XdmSequence> aRight = new Wrapper <> ();
                                       final Wrapper <XdmSequence> aExpected = new Wrapper <> ();
                                       String sExpectedError = _tryEval (sLeft, aContextItem, aV, aW, aLeft);
                                       if (sExpectedError == null)
                                         sExpectedError = _tryEval (sRight, aContextItem, aV, aW, aRight);
                                       if (sExpectedError == null)
                                         sExpectedError = _tryGeneric (eOp, aLeft.get (), aRight.get (), aExpected);
                                       final Wrapper <XdmSequence> aActual = new Wrapper <> ();
                                       final String sActualError = _tryEval (sExpr, aContextItem, aV, aW, aActual);
                                       assertEquals (sMsg + ": error code", sExpectedError, sActualError);
                                       if (sExpectedError == null)
                                         XPathPropertyTestHelper.assertSameItems (sMsg, aExpected.get (), aActual.get ());
                                     }
                                   });
  }

  /** The fixed cases: a single string against untyped nodes, both orders, and the declined ones. */
  @Test
  public void testFixedCases ()
  {
    final IXdmNode aDoc = XPathPropertyTestHelper.parse ("<r><a x='p'/><a x='q'>p</a><!--p--></r>");
    final XdmSequence aP = XdmSequence.of (XdmAtomic.string ("p"));
    final XdmSequence aPU = XdmSequence.of (XdmAtomic.untyped ("p"));
    for (final String [] aCase : new String [] [] { { "//@x = $v", "true" },
                                                    { "$v = //@x", "true" },
                                                    { "//@x != $v", "true" },
                                                    { "//a[1]/@x != $v", "false" },
                                                    { "//a = $v", "true" },
                                                    { "//comment() = $v", "true" },
                                                    { "//@x = $w", "false" },
                                                    { "() = $v", "false" },
                                                    { "() != $v", "false" } })
    {
      assertEquals (aCase[0], aCase[1], ((XdmAtomic) m_aHelper.eval (aCase[0], aDoc, aP, XdmSequence.EMPTY).getFirst ()).getLexical ());
      assertEquals (aCase[0], aCase[1], ((XdmAtomic) m_aHelper.eval (aCase[0], aDoc, aPU, XdmSequence.EMPTY).getFirst ()).getLexical ());
    }
    // A number against untyped nodes casts the nodes: FORG0001 for 'p'
    try
    {
      m_aHelper.eval ("//@x = $v", aDoc, XdmSequence.of (XdmAtomic.integer (1)), XdmSequence.EMPTY);
      fail ("FORG0001 expected");
    }
    catch (final XPathException ex)
    {
      assertEquals ("FORG0001", ex.getCode ());
    }
  }
}
