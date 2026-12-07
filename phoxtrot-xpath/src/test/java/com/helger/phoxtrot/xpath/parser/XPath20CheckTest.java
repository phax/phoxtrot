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
package com.helger.phoxtrot.xpath.parser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.XPathLanguageWarning;
import com.helger.phoxtrot.xpath.context.StaticContext;

/**
 * The XPath 2.0 language check of the parser
 * ({@link StaticContext#setXPath20WarningListener(com.helger.phoxtrot.xpath.IXPathLanguageWarningListener)},
 * {@link StaticContext#setXPath20Strict(boolean)}).
 *
 * @author Philip Helger
 */
public final class XPath20CheckTest
{
  // Expression, error code, offset of the construct
  private static final Object [] [] NEWER = { { "1 ! 2", "XPST0003", Integer.valueOf (2) },
                                              { "'a' || 'b'", "XPST0003", Integer.valueOf (4) },
                                              { "let $a := 1 return $a", "XPST0003", Integer.valueOf (0) },
                                              { "'a' => string-length()", "XPST0003", Integer.valueOf (4) },
                                              { "function ($a) { $a }", "XPST0003", Integer.valueOf (0) },
                                              { "count#1", "XPST0003", Integer.valueOf (0) },
                                              { "count#1(())", "XPST0003", Integer.valueOf (0) },
                                              { "substring(?, 1)", "XPST0003", Integer.valueOf (10) },
                                              { "map { 1: 2 }", "XPST0003", Integer.valueOf (0) },
                                              { "[1, 2]", "XPST0003", Integer.valueOf (0) },
                                              { "array { 1 }", "XPST0003", Integer.valueOf (0) },
                                              { "(1, 2) ! ?1", "XPST0003", Integer.valueOf (7) },
                                              { "Q{http://www.w3.org/2005/xpath-functions}true()",
                                                "XPST0003",
                                                Integer.valueOf (0) },
                                              { ". instance of map(*)", "XPST0003", Integer.valueOf (14) },
                                              { ". instance of function(*)", "XPST0003", Integer.valueOf (14) },
                                              { ". instance of array(*)", "XPST0003", Integer.valueOf (14) },
                                              { "namespace::namespace-node()", "XPST0003", Integer.valueOf (11) },
                                              { "string-join(('a', 'b'))", "XPST0017", Integer.valueOf (0) },
                                              { "round(1.5, 1)", "XPST0017", Integer.valueOf (0) },
                                              { "sort((2, 1))", "XPST0017", Integer.valueOf (0) },
                                              { "math:pi()", "XPST0017", Integer.valueOf (0) },
                                              { "head((1, 2))", "XPST0017", Integer.valueOf (0) },
                                              { "data()", "XPST0017", Integer.valueOf (0) } };

  private static final String [] XPATH20 = { "for $a in (1, 2), $b in 3 return $a + $b",
                                             "if (1) then 2 else 3",
                                             "some $x in (1, 2) satisfies $x = 1",
                                             "every $x in (1, 2) satisfies $x = 1",
                                             "string-join(('a', 'b'), ',')",
                                             "concat('a', 'b', 'c', 'd')",
                                             "//a[1]/@b",
                                             "xs:integer('1') instance of xs:integer",
                                             "1 to 5",
                                             "a union b | c",
                                             "a intersect b except c",
                                             "'2020-01-01' castable as xs:date",
                                             "round-half-to-even(1.25, 1)",
                                             "self::element(a)",
                                             "/document-node()",
                                             "(1, 2)[. = 1]",
                                             "-1 idiv 2 * 3 mod 4",
                                             "$x treat as xs:integer",
                                             "(: comment :) 1 ne 2",
                                             "fn:true() and fn:not(false())",
                                             "matches('a', 'a', 'i')",
                                             "replace('a', 'a', 'b', 'i')",
                                             "deep-equal((1), (1))",
                                             "resolve-QName('a', .)",
                                             "a/b/(c | d)",
                                             "1 is 1 or a << b" };

  @NonNull
  private static StaticContext _ctx ()
  {
    return new StaticContext ().declareVariable (new XdmQName ("x"));
  }

  @NonNull
  private static ICommonsList <XPathLanguageWarning> _warnings (@NonNull final String sExpr)
  {
    final ICommonsList <XPathLanguageWarning> ret = new CommonsArrayList <> ();
    XPathParser.parse (sExpr, _ctx ().setXPath20WarningListener (ret::add));
    return ret;
  }

  @Test
  public void testNewerConstructsWarn ()
  {
    for (final Object [] aCase : NEWER)
    {
      final String sExpr = (String) aCase[0];
      final ICommonsList <XPathLanguageWarning> aWarnings = _warnings (sExpr);
      assertTrue (sExpr + ": " + aWarnings, aWarnings.isNotEmpty ());
      final XPathLanguageWarning aFirst = aWarnings.getFirstOrNull ();
      assertEquals (sExpr, aCase[1], aFirst.errorCode ());
      assertEquals (sExpr, ((Integer) aCase[2]).intValue (), aFirst.offset ());
      assertEquals (sExpr, sExpr, aFirst.expression ());
    }
  }

  @Test
  public void testNewerConstructsStrict ()
  {
    for (final Object [] aCase : NEWER)
    {
      final String sExpr = (String) aCase[0];
      try
      {
        XPathParser.parse (sExpr, _ctx ().setXPath20Strict (true));
        fail (sExpr);
      }
      catch (final XPathException ex)
      {
        assertEquals (sExpr, aCase[1], ex.getCode ());
        assertEquals (sExpr, ((Integer) aCase[2]).intValue (), ex.getExpressionOffset ());
      }
    }
  }

  @Test
  public void testXPath20Accepted ()
  {
    for (final String sExpr : XPATH20)
    {
      assertEquals (sExpr, "[]", _warnings (sExpr).toString ());
      // Strict accepts it too
      XPathParser.parse (sExpr, _ctx ().setXPath20Strict (true));
    }
  }

  @Test
  public void testOffByDefault ()
  {
    for (final Object [] aCase : NEWER)
      XPathParser.parse ((String) aCase[0], _ctx ());
  }

  @Test
  public void testAllInTextOrder ()
  {
    final ICommonsList <XPathLanguageWarning> aWarnings = _warnings ("let $a := Q{}b ! map:size(map { 1: 2 }) return $a || 'x'");
    final ICommonsList <String> aConstructs = aWarnings.getAllMapped (XPathLanguageWarning::construct);
    assertEquals ("[let expression, URI-qualified name 'Q{...}', simple map operator '!', function Q{http://www.w3.org/2005/xpath-functions/map}size#1, map constructor, string concatenation operator '||']",
                  aConstructs.toString ());
    final ICommonsList <XPathLanguageWarning> aLines = _warnings ("1 +\n  (1 ! 2)");
    assertEquals (1, aLines.size ());
    assertEquals (2, aLines.getFirstOrNull ().line ());
    assertEquals (6, aLines.getFirstOrNull ().column ());
  }

  @Test
  public void testPatterns ()
  {
    final String [] aNewer = { ".[@a]",
                               "$x/a",
                               "doc('a.xml')/b",
                               "root()/a",
                               "id('a', $x)",
                               "descendant::a",
                               "self::a",
                               "(a | b)/c",
                               "a union b",
                               "a except b",
                               "a intersect b" };
    for (final String sPattern : aNewer)
    {
      final ICommonsList <XPathLanguageWarning> aWarnings = new CommonsArrayList <> ();
      XPathParser.parsePattern (sPattern, _ctx ().setXPath20WarningListener (aWarnings::add));
      assertTrue (sPattern, aWarnings.isNotEmpty ());
    }
    final String [] aXPath20 = { "a | b", "child::a/attribute::b", "id('a')/b", "/", "a//b[1]", "@*", "node()" };
    for (final String sPattern : aXPath20)
    {
      final ICommonsList <XPathLanguageWarning> aWarnings = new CommonsArrayList <> ();
      XPathParser.parsePattern (sPattern, _ctx ().setXPath20WarningListener (aWarnings::add));
      assertEquals (sPattern, "[]", aWarnings.toString ());
    }
  }

  @Test
  public void testSequenceTypes ()
  {
    for (final String sType : new String [] { "map(*)", "array(xs:string)", "function(*)", "item()*", "element(a)?" })
    {
      final ICommonsList <XPathLanguageWarning> aWarnings = new CommonsArrayList <> ();
      XPathParser.parseSequenceType (sType, _ctx ().setXPath20WarningListener (aWarnings::add));
      assertEquals (sType, sType.startsWith ("item") || sType.startsWith ("element") ? 0 : 1, aWarnings.size ());
    }
  }
}
