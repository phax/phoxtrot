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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmConstants;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.XPathPropertyTestHelper;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.fn.FnNumeric;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Differential tests for <code>fn:sum</code>, <code>fn:avg</code>, <code>fn:min</code> and
 * <code>fn:max</code> of arity 1 over untyped nodes and xs:untypedAtomic values, whose doubles a
 * static call reads from the strings (see <code>FnNumeric.getUntypedAggregate</code>): the same
 * call through a named function reference (<code>fn:sum#1(...)</code>, a dynamic call, which
 * takes the function conversion rules and the general implementation) gives the same result or
 * error, over values in every lexical form of xs:double, strings that are none, and mixes with
 * typed values, comments and empty input.
 *
 * @author Philip Helger
 */
public final class UntypedAggregateTest
{
  /** Lexical forms, including white space, special values, overflow and strings that are no double */
  private static final String [] LEXICALS = { "1",
                                              "2.5",
                                              "-3",
                                              " 4 ",
                                              "1e3",
                                              "-0",
                                              "0",
                                              "NaN",
                                              "INF",
                                              "-INF",
                                              "+INF",
                                              "Inf",
                                              "abc",
                                              "",
                                              "0x10",
                                              "9007199254740993",
                                              "1.7976931348623157e308",
                                              "4.9e-324",
                                              ".5",
                                              "5.",
                                              "+7",
                                              "1e400",
                                              "-1E-2",
                                              "00012" };

  /** Arguments; <code>$v</code> is a typed value, <code>$w</code> is empty */
  private static final String [] ARGUMENTS = { "//v",
                                               "//v/@a",
                                               "//v/text()",
                                               "/r/v[1]",
                                               "(//v)[last()]",
                                               "//v ! data(.)",
                                               "//v/@a ! xs:untypedAtomic(.)",
                                               "(//v, //@a)",
                                               "(//v, $v)",
                                               "($v, //v)",
                                               "(//v, //comment())",
                                               "(//v, 1)",
                                               "//v/@zz",
                                               "$w",
                                               "/",
                                               "//v ! string(.)" };

  private static final String [] FUNCTIONS = { "sum", "avg", "min", "max" };

  private static final IGenerator <XdmSequence> TYPED_VALUES = Generators.of (XdmSequence.of (XdmAtomic.integer (2)),
                                                                              XdmSequence.of (XdmAtomic.dbl (-0.0)),
                                                                              XdmSequence.of (XdmAtomic.dbl (Double.NaN)),
                                                                              XdmSequence.of (XdmAtomic.flt (1.5f)),
                                                                              XdmSequence.of (XdmAtomic.untyped ("7")),
                                                                              XdmSequence.of (XdmAtomic.untyped ("x")),
                                                                              XdmSequence.of (XdmAtomic.string ("1")));

  private final XPathPropertyTestHelper m_aHelper = new XPathPropertyTestHelper ();

  /**
   * Each function over each argument gives the same as the dynamic call of the same function.
   */
  @Test
  public void testMatchesGeneralPath ()
  {
    new PropertyChecker ().setTries (500)
                          .forAll (Generators.lists (Generators.ints (0, LEXICALS.length - 1), 0, 6),
                                   TYPED_VALUES,
                                   (aLexicals, aV) -> {
                                     final StringBuilder aSB = new StringBuilder ("<r>");
                                     for (final Integer aIndex : aLexicals)
                                     {
                                       final String sLexical = LEXICALS[aIndex.intValue ()];
                                       aSB.append ("<v a=\"").append (sLexical).append ("\">").append (sLexical).append ("</v>");
                                     }
                                     aSB.append ("<!--1--></r>");
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (aSB.toString ());
                                     for (final String sFunction : FUNCTIONS)
                                       for (final String sArgument : ARGUMENTS)
                                         m_aHelper.assertEquivalent (sFunction + "(" + sArgument + ")",
                                                                     "fn:" + sFunction + "#1(" + sArgument + ")",
                                                                     aDoc,
                                                                     aV,
                                                                     XdmSequence.EMPTY);
                                   });
  }

  /**
   * The four functions of arity 1 resolve to the implementations the static call aggregates from
   * the strings, and the aggregation answers for untyped values and declines a string that is no
   * double; arity 2 of sum and min and max does not take it.
   */
  @Test
  public void testFastPathIsTaken ()
  {
    final FunctionLibrary aLib = FunctionLibrary.getDefault ();
    for (final String sFunction : FUNCTIONS)
      assertTrue (sFunction, FnNumeric.isUntypedAggregate (aLib.getFunction (new XdmQName (XdmConstants.NS_FN, sFunction), 1).getImpl ()));
    for (final String sFunction : new String [] { "sum", "min", "max" })
      assertFalse (sFunction, FnNumeric.isUntypedAggregate (aLib.getFunction (new XdmQName (XdmConstants.NS_FN, sFunction), 2).getImpl ()));
    final DynamicContext aCtx = m_aHelper.compile ("1").createDynamicContext ();
    final XdmSequence aValues = XdmSequence.of (XdmAtomic.untyped (" 1 "), XdmAtomic.untyped ("-0"), XdmAtomic.untyped ("2.5"));
    assertTrue (FnNumeric.isUntypedAggregateInput (aValues));
    assertEquals ("3.5", ((XdmAtomic) FnNumeric.getUntypedAggregate (FnNumeric.SUM, aValues, aCtx).getFirst ()).getLexical ());
    assertEquals ("-0", ((XdmAtomic) FnNumeric.getUntypedAggregate (FnNumeric.MIN, aValues, aCtx).getFirst ()).getLexical ());
    assertNull (FnNumeric.getUntypedAggregate (FnNumeric.SUM, XdmSequence.of (XdmAtomic.untyped ("x")), aCtx));
    assertFalse (FnNumeric.isUntypedAggregateInput (XdmSequence.EMPTY));
    assertFalse (FnNumeric.isUntypedAggregateInput (XdmSequence.of (XdmAtomic.string ("1"))));
  }

  /**
   * Many values: the interruption checks of the general path are made, and the sum is added from
   * left to right.
   */
  @Test
  public void testManyValues ()
  {
    final StringBuilder aSB = new StringBuilder ("<r>");
    for (int i = 0; i < 3000; ++i)
      aSB.append ("<v a=\"").append (i % 7 == 0 ? "0.1" : Integer.toString (i)).append ("\"/>");
    aSB.append ("</r>");
    final IXdmNode aDoc = XPathPropertyTestHelper.parse (aSB.toString ());
    for (final String sFunction : List.of ("sum", "avg", "min", "max"))
      m_aHelper.assertEquivalent (sFunction + "(//v/@a)", "fn:" + sFunction + "#1(//v/@a)", aDoc);
  }
}
