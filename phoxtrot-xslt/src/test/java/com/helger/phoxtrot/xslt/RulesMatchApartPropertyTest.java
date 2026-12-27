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
package com.helger.phoxtrot.xslt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * A template rule matches the nodes it matches alone, whatever the rules tried before it against
 * the same node did: random modes of rules whose patterns differ in their namespaces, bind
 * variables, keep the context in a function item, ask for the time, call stylesheet functions,
 * keys and global variables or fail. All rules of a mode are reached through
 * <code>xsl:next-match</code> (priorities in rule order), and each node must be reported by exactly
 * the rules that match it in a stylesheet with that rule alone. Ported from go-xslt
 * (TestRulesMatchApart).
 *
 * @author Philip Helger
 */
public final class RulesMatchApartPropertyTest
{
  private static final String [] PATTERNS = { "p:a[p:b]",
                                              "a[b]",
                                              "a[p:b = '1']",
                                              "*[. = current()/b]",
                                              "*[f:is(., b)]",
                                              "*[let $x := b return $x = '1']",
                                              "*[some $x in * satisfies $x/self::p:b]",
                                              "*[(function($n) {$n/b})(.)]",
                                              "*[for-each(., function($n) {exists($n/p:b)})]",
                                              "*[b/namespace::p]",
                                              "*[current-date() gt xs:date('2000-01-01')][b]",
                                              "*[error()]",
                                              "*[xs:integer(b) = 1]",
                                              "*[last()]",
                                              "*[2]",
                                              "a[position() = 3]",
                                              "key('k', '1')",
                                              "$v",
                                              "$v/b",
                                              "*[regex-group(1) = '']",
                                              "*[f:is#2(., b)]",
                                              "(a|p:a)[b]",
                                              "*[count(//p:b) gt 1 and b]",
                                              "p:*[. = //b]",
                                              "*[b][p:b]",
                                              "a[b = '1']",
                                              "*[b = '1']",
                                              "a[p:b]",
                                              "*[@x = '1']",
                                              "a[b][2]",
                                              "*[not(b)]" };
  private static final String [] DECLARATIONS = { "",
                                                  " xmlns:p='u2'",
                                                  " xpath-default-namespace='u'",
                                                  " xmlns:p='u2' xpath-default-namespace='u2'" };
  private static final int RULE_COUNT = 12;
  private static final IXdmNode SOURCE = XsltTestHelper.parse ("<r xmlns:p='u' xmlns:q='u2'><a><b>1</b></a><p:a><p:b>1</p:b></p:a>" +
                                                               "<q:a><q:b>1</q:b><b>2</b></q:a><a x='1'><p:b>1</p:b><b/></a><b>1</b>" +
                                                               "<q:a><p:b/></q:a><a>1</a><a><b>1</b></a><a x='1'><b>1</b><b>1</b></a></r>");
  /** The path of every node of the source, in document order */
  private static final List <String> NODE_PATHS = List.of (XsltCompiler.compile (XsltTestHelper.SHEET +
                                                                                 "<xsl:output method='text'/><xsl:template match='/'>" +
                                                                                 "<xsl:for-each select='//node()'><xsl:value-of select='path(.)'/><xsl:text>&#10;</xsl:text></xsl:for-each>" +
                                                                                 "</xsl:template>" +
                                                                                 XsltTestHelper.END,
                                                                                 new XsltCompileOptions ())
                                                                        .transform (new XsltTransformRequest ().setGlobalContextItem (SOURCE))
                                                                        .principalSerialized ()
                                                                        .split ("\n"));

  /**
   * @return The lines "path|rule" of the rules of the mode that each node of the source reaches.
   */
  @NonNull
  private static String _run (@NonNull final List <String> aRules)
  {
    final String sSheet = "<xsl:stylesheet version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform' xmlns:p='u' xmlns:f='f'" +
                          " xmlns:xs='http://www.w3.org/2001/XMLSchema'>" +
                          "<xsl:key name='k' match='*' use='b'/><xsl:variable name='v' select='/*/a'/>" +
                          "<xsl:function name='f:is'><xsl:param name='n'/><xsl:param name='b'/><xsl:sequence select='$n/* = $b'/></xsl:function>" +
                          "<xsl:mode name='m' on-no-match='deep-skip'/><xsl:output method='text'/>" +
                          "<xsl:template match='/'><xsl:for-each select='//node()'><xsl:apply-templates select='.' mode='m'>" +
                          "<xsl:with-param name='p' select='path(.)' tunnel='yes'/></xsl:apply-templates></xsl:for-each></xsl:template>" +
                          String.join ("", aRules) +
                          XsltTestHelper.END;
    return XsltCompiler.compile (sSheet, new XsltCompileOptions ())
                       .transform (new XsltTransformRequest ().setGlobalContextItem (SOURCE))
                       .principalSerialized ();
  }

  /**
   * @return The rule, given by a number that selects a pattern and the namespace declarations.
   */
  @NonNull
  private static String _getRule (final int nChoice, final int nIndex)
  {
    return "<xsl:template match=\"" +
           PATTERNS[nChoice % PATTERNS.length] +
           "\" mode='m' priority='" +
           (100 - nIndex) +
           "'" +
           DECLARATIONS[nChoice / PATTERNS.length] +
           "><xsl:param name='p' tunnel='yes'/><xsl:value-of select='$p'/>|" +
           nIndex +
           "&#10;<xsl:next-match/></xsl:template>";
  }

  @Test
  public void testRulesMatchApart ()
  {
    final IGenerator <List <Integer>> aChoices = Generators.lists (Generators.ints (0, PATTERNS.length * DECLARATIONS.length - 1),
                                                                   RULE_COUNT,
                                                                   RULE_COUNT);
    new PropertyChecker ().setTries (100).forAll (aChoices, aChoice -> {
      final ICommonsList <String> aRules = new CommonsArrayList <> ();
      for (int i = 0; i < RULE_COUNT; ++i)
        aRules.add (_getRule (aChoice.get (i).intValue (), i));
      final ICommonsList <Set <String>> aAlone = new CommonsArrayList <> ();
      for (final String sRule : aRules)
        aAlone.add (Set.of (_run (List.of (sRule)).split ("\n")));
      final StringBuilder aExpected = new StringBuilder ();
      for (final String sPath : NODE_PATHS)
        for (int i = 0; i < RULE_COUNT; ++i)
        {
          final String sLine = sPath + "|" + i;
          if (aAlone.get (i).contains (sLine))
            aExpected.append (sLine).append ('\n');
        }
      assertEquals (String.join ("\n", aRules), aExpected.toString (), _run (aRules));
    });
  }

  /**
   * The patterns match something, so that the property compares more than empty outputs.
   */
  @Test
  public void testPatternsMatch ()
  {
    final ICommonsSet <String> aNone = new CommonsHashSet <> ();
    for (int i = 0; i < PATTERNS.length; ++i)
      if (_run (List.of (_getRule (i, 0))).isEmpty ())
        aNone.add (PATTERNS[i]);
    assertEquals (Set.of ("*[error()]"), aNone);
    assertTrue (NODE_PATHS.size () > 20);
  }
}
