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
import com.helger.phoxtrot.xdm.XdmConstants;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.fn.FnAccessor;

/**
 * Test of the string comparisons and existence tests of the candidate predicates of
 * {@link XPathEvaluator} (<code>[@name = substring($param, 2)]</code>, <code>[@name]</code>): they
 * give the same results and errors as the generic evaluation, in XPath 1.0 compatibility mode too,
 * and on nodes with a typed value.
 *
 * @author Philip Helger
 */
public final class CandidatePredicateTest
{
  private static final String DOC = "<r><p name='a' value='1'/><p name='b' value='2'><n>b</n><n>c</n></p>" +
                                    "<p name=' a' value='3'>a</p><p value='4'/><p name='' value='5'/>" +
                                    "<q name='a'/>t<!--a--><?a a?></r>";

  private static final String [] PREDICATES = { "@name = $s",
                                                "@name eq $s",
                                                "$s = @name",
                                                "@name = substring(concat('$', $s), 2)",
                                                "string(@name) = $s",
                                                "string(@name) eq $s",
                                                "n = $s",
                                                ". = $s",
                                                ". eq $s",
                                                "string() = $s",
                                                "string(.) = $s",
                                                "@name = $s and @value = '1'",
                                                "@name = ($s, 'b')",
                                                "@name = //q/@name",
                                                "@name",
                                                "n" };

  private static final String [] VALUES = { "'a'",
                                            "''",
                                            "' a'",
                                            "xs:untypedAtomic('b')",
                                            "xs:anyURI(' a')",
                                            "xs:token(' a')",
                                            "1",
                                            "()",
                                            "('a', 'b')",
                                            // At least 16 strings: looked up in a hash set
                                            "(for $i in 1 to 20 return 'x' || $i, 'b')",
                                            "(for $i in 1 to 20 return xs:untypedAtomic('x' || $i), ' a', '')",
                                            "(for $i in 1 to 20 return 'x' || $i)",
                                            "(for $i in 1 to 20 return 'x' || $i, 1)" };

  private static final String [] TEMPLATES = { "string-join(/r/node()#/@value, ',')",
                                               "string-join(/r/p#/@value, ',')",
                                               "string-join(/r/p#[2]/@value, ',')",
                                               "exists(/r/p#)",
                                               "count((/r/node(), /r/p/@*)#)",
                                               "count((/r/p, 1)#)" };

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
      for (final String sValue : VALUES)
      {
        final String sBound = "let $s := " + sValue + " return ";
        // The reference has another shape, so it takes the generic evaluation
        final String sReference = "[if (exists(.)) then (" + sPredicate + ") else ()]";
        final String sDirect = "[" + sPredicate + "]";
        for (final String sTemplate : TEMPLATES)
        {
          final String sExpected = _evalOrError (sBound + sTemplate.replace ("#", sReference), aDoc, bXPath10Compatibility);
          final String sActual = _evalOrError (sBound + sTemplate.replace ("#", sDirect), aDoc, bXPath10Compatibility);
          assertEquals (sTemplate + " with " + sPredicate + ", $s = " + sValue + ", 1.0 mode " + bXPath10Compatibility,
                        sExpected,
                        sActual);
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
  public void testTypedNodes ()
  {
    // Typed values that differ from the string value: an attribute and a child element as xs:integer
    final IXdmNode aDoc = _parse (DOC);
    final IXdmNode aRoot = aDoc.getChildAtIndex (0);
    final IXdmNode aSecond = aRoot.getChildAtIndex (1);
    final XdmQName aInteger = new XdmQName (XdmConstants.NS_XS, "integer", "xs");
    aSecond.getAttribute ("", "value").setTypeAnnotation (aInteger);
    aRoot.getChildAtIndex (0).getAttribute ("", "value").setTypeAnnotation (aInteger);
    _assertEquivalence (aDoc, false);
    assertEquals ("error XPTY0004", _evalOrError ("/r/p[@value = '2']", aDoc, false));
    assertEquals ("b", _evalOrError ("/r/p[@value = 2]/@name", aDoc, false));
  }

  @Test
  public void testResults ()
  {
    final IXdmNode aDoc = _parse (DOC);
    assertEquals ("1", _evalOrError ("let $p := '$a' return /r/p[@name = substring($p, 2)]/@value", aDoc, false));
    assertEquals ("4", _evalOrError ("/r/p[string(@name) = '' and not(@name)]/@value", aDoc, false));
    assertEquals ("5", _evalOrError ("/r/p[@name = '']/@value", aDoc, false));
    assertEquals ("2", _evalOrError ("/r/p[n = 'c']/@value", aDoc, false));
    assertEquals ("3", _evalOrError ("/r/p[. = 'a']/@value", aDoc, false));
    assertEquals ("1 2 3 5", _evalOrError ("/r/p[@name]/@value", aDoc, false));
    assertEquals ("2", _evalOrError ("/r/p[n]/@value", aDoc, false));
    // The value is evaluated only if there is a candidate, and then raises its error
    assertEquals ("", _evalOrError ("/r/x[@name = error()]", aDoc, false));
    assertEquals ("error FOER0000", _evalOrError ("/r/p[@name = error()]", aDoc, false));
    assertEquals ("error XPTY0004", _evalOrError ("/r/p[@name eq ('a', 'b')]", aDoc, false));
    assertEquals ("error XPTY0020", _evalOrError ("(/r/p, 1)[@name = 'a']", aDoc, false));
    assertEquals ("error XPTY0020", _evalOrError ("(/r/p, 1)[@name]", aDoc, false));
  }
}
