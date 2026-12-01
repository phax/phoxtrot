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

/**
 * Test of the position predicates of {@link XPathEvaluator} (<code>[position() &gt; $n]</code>,
 * <code>[position() = $a to $b]</code>), which keep a subsequence: they give the same results and
 * errors as the generic evaluation per item, for every comparison operator, operand order and kind
 * of value, in XPath 1.0 compatibility mode too.
 *
 * @author Philip Helger
 */
public final class PositionPredicateTest
{
  private static final String DOC = "<r><p v='a'/><p v='b'/><p v='c'/><p v='d'/><p v='e'/></r>";

  private static final String [] PREDICATES = { "position() > {B}",
                                                "position() >= {B}",
                                                "position() < {B}",
                                                "position() <= {B}",
                                                "position() gt {B}",
                                                "position() ge {B}",
                                                "position() lt {B}",
                                                "position() le {B}",
                                                "{B} < position()",
                                                "{B} >= position()",
                                                "{B} lt position()",
                                                "{B} ge position()",
                                                "position() = {B}",
                                                "position() eq {B}",
                                                "position() != {B}",
                                                "position() = {B} to 4",
                                                "position() = 2 to {B}",
                                                "position() > {B} to 3",
                                                "position() > . - {B}" };

  private static final String [] BOUNDS = { "1",
                                            "0",
                                            "-1",
                                            "3",
                                            "5",
                                            "6",
                                            "100",
                                            "2.5",
                                            "xs:decimal('2.0')",
                                            "1e0",
                                            "2.5e0",
                                            "xs:double('NaN')",
                                            "xs:double('INF')",
                                            "xs:double('-INF')",
                                            "xs:float(2)",
                                            "2147483648",
                                            "-2147483649",
                                            "99999999999999999999",
                                            "()",
                                            "(1, 3)",
                                            "(3, 1)",
                                            "'a'",
                                            "xs:untypedAtomic('2')",
                                            "true()",
                                            "$n",
                                            "$n + 1",
                                            "count(//p) - 2",
                                            "error()" };

  private static final String [] TEMPLATES = { "string-join((10 to 15)[#] ! string(), ',')",
                                               "string-join((/r/p)[#]/@v, ',')",
                                               "string-join(/r/p[#]/@v, ',')",
                                               "string-join(/r/p[last()]/preceding-sibling::p[#]/@v, ',')",
                                               "string-join((10 to 20)[. mod 2 = 0][#] ! string(), ',')",
                                               "string-join((10 to 20)[#][. mod 2 = 0] ! string(), ',')",
                                               "exists((10 to 15)[#])",
                                               "empty(/r/p[#])",
                                               "count(()[#])",
                                               "string-join((7)[#] ! string(), ',')",
                                               "let $s := /r/p return string-join($s[#]/@v, ',')" };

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
  private static String _evalOrError (@NonNull final String sExpr,
                                      @NonNull final IXdmNode aDoc,
                                      final boolean bXPath10Compatibility)
  {
    try
    {
      final StaticContext aStaticCtx = new StaticContext ().setXPath10Compatibility (bXPath10Compatibility);
      final CompiledXPath aCompiled = XPathCompiler.compile (sExpr, aStaticCtx);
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

  private static void _assertEquivalence (@NonNull final IXdmNode aDoc, final boolean bXPath10Compatibility)
  {
    for (final String sPredicate : PREDICATES)
      for (final String sBound : BOUNDS)
      {
        final String sPred = sPredicate.replace ("{B}", sBound);
        // The reference has another shape, so it takes the generic evaluation
        final String sReference = "[if (true()) then (" + sPred + ") else ()]";
        final String sDirect = "[" + sPred + "]";
        for (final String sTemplate : TEMPLATES)
        {
          final String sLet = "let $n := 2 return ";
          final String sExpected = _evalOrError (sLet + sTemplate.replace ("#", sReference), aDoc, bXPath10Compatibility);
          final String sActual = _evalOrError (sLet + sTemplate.replace ("#", sDirect), aDoc, bXPath10Compatibility);
          assertEquals (sTemplate + " with " + sPred + ", 1.0 mode " + bXPath10Compatibility, sExpected, sActual);
        }
      }
  }

  @Test
  public void testEquivalence ()
  {
    final IXdmNode aDoc = _parse (DOC);
    _assertEquivalence (aDoc, false);
    _assertEquivalence (aDoc, true);
  }

  @Test
  public void testResults ()
  {
    final IXdmNode aDoc = _parse (DOC);
    assertEquals ("b c d e", _evalOrError ("/r/p[position() > 1]/@v", aDoc, false));
    assertEquals ("a b", _evalOrError ("/r/p[position() < 2.5]/@v", aDoc, false));
    assertEquals ("c d e", _evalOrError ("let $n := 2 return /r/p[$n lt position()]/@v", aDoc, false));
    assertEquals ("b c", _evalOrError ("/r/p[position() = 2 to 3]/@v", aDoc, false));
    assertEquals ("", _evalOrError ("/r/p[position() > xs:double('NaN')]/@v", aDoc, false));
    assertEquals ("a b c d e", _evalOrError ("/r/p[position() > (9, 0)]/@v", aDoc, false));
    assertEquals ("", _evalOrError ("/r/p[position() gt ()]/@v", aDoc, false));
    assertEquals ("d c", _evalOrError ("/r/p[last()]/preceding-sibling::p[position() <= 2]/@v ! string() => reverse()", aDoc, false));
    // The errors of the operand and of the comparison come as from the generic evaluation
    assertEquals ("error XPTY0004", _evalOrError ("/r/p[position() gt (1, 2)]", aDoc, false));
    assertEquals ("error XPTY0004", _evalOrError ("/r/p[position() > 'a']", aDoc, false));
    assertEquals ("error FOER0000", _evalOrError ("/r/p[position() > error()]", aDoc, false));
    // No item: the operand is not evaluated
    assertEquals ("", _evalOrError ("/r/x[position() > error()]", aDoc, false));
  }
}
