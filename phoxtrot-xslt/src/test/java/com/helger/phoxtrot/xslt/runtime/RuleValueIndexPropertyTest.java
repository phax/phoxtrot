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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltTestHelper;
import com.helger.phoxtrot.xslt.XsltTransformRequest;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests for the value index of the rule index (&lt;code&gt;Mode.getCandidateRuleIndexes&lt;/code&gt;
 * with the value conditions of &lt;code&gt;XsltPattern.getValueConditions&lt;/code&gt;): the rules chosen
 * for a node (the first one, those reached by xsl:next-match and the XTDE0540 of
 * on-multiple-match="fail") must not depend on whether the rules that compare an attribute or child
 * element with string literals are selected by the value of the node. Every such pattern is also
 * written with the comparison as the operand of an &lt;code&gt;or false()&lt;/code&gt;, which gives the
 * same result and no value condition. Documents have attributes and children with the compared
 * values, other values, values that differ only in case or white space, several children of the
 * name, children of the name in another namespace and children with more than a text; the
 * stylesheets run with the codepoint collation, a case-blind default collation and XPath 1.0
 * compatibility mode.
 *
 * @author Philip Helger
 */
public final class RuleValueIndexPropertyTest
{
  /** A template rule: the pattern with and without value conditions, its priority and whether it calls xsl:next-match */
  private record Rule (@NonNull String pattern, @NonNull String plainPattern, @NonNull String priority, boolean nextMatch)
  {}

  private static final IGenerator <String> PRIORITIES = Generators.of ("0", "-1", "0.5", "1");
  private static final IGenerator <String> ELEMENT_NAMES = Generators.of ("a", "b", "p:a");
  private static final IGenerator <String> KEYS = Generators.of ("@k", "c", "p:c", "@p:k", "child::c", "attribute::k");
  private static final IGenerator <String> VALUES = Generators.of ("1", "2", "A", "a", "", " 1");

  private static final IGenerator <Rule> RULES = aChoices -> {
    final String sN = ELEMENT_NAMES.generate (aChoices);
    final String sKey = KEYS.generate (aChoices);
    final String sV = "'" + VALUES.generate (aChoices) + "'";
    final String sW = "'" + VALUES.generate (aChoices) + "'";
    final String [] aPair = switch ((int) aChoices.draw (11))
    {
      case 0 -> new String [] { sN + "[" + sKey + " = " + sV + "]", sN + "[(" + sKey + " = " + sV + ") or false()]" };
      case 1 -> new String [] { sN + "[" + sV + " = " + sKey + "]", sN + "[(" + sV + " = " + sKey + ") or false()]" };
      case 2 -> new String [] { sN + "[" + sKey + " = (" + sV + ", " + sW + ")]",
                                sN + "[(" + sKey + " = (" + sV + ", " + sW + ")) or false()]" };
      case 3 -> new String [] { sN + "[" + sKey + " eq " + sV + "]", sN + "[(" + sKey + " eq " + sV + ") or false()]" };
      case 4 -> new String [] { sN + "[" + sKey + " = " + sV + " and @m]", sN + "[((" + sKey + " = " + sV + ") or false()) and @m]" };
      case 5 -> new String [] { sN + "[" + sKey + " = " + sV + "][1]", sN + "[(" + sKey + " = " + sV + ") or false()][1]" };
      case 6 -> new String [] { "*[" + sKey + " = " + sV + "]", "*[(" + sKey + " = " + sV + ") or false()]" };
      case 7 -> new String [] { "p:*[" + sKey + " = " + sV + "]", "p:*[(" + sKey + " = " + sV + ") or false()]" };
      case 8 -> new String [] { "(a | b)[" + sKey + " = " + sV + "]", "(a | b)[(" + sKey + " = " + sV + ") or false()]" };
      case 9 -> new String [] { "r/" + sN + "[" + sKey + " = " + sV + "]", "r/" + sN + "[(" + sKey + " = " + sV + ") or false()]" };
      case 10 -> new String [] { sN + "[@m]", sN + "[@m]" };
      default -> new String [] { sN, sN };
    };
    return new Rule (aPair[0], aPair[1], PRIORITIES.generate (aChoices), aChoices.draw (1) == 1);
  };

  private static final String [] ATTRIBUTE_FORMS = { "",
                                                     " k='1'",
                                                     " k='2'",
                                                     " k='A'",
                                                     " k='a'",
                                                     " k=''",
                                                     " k=' 1'",
                                                     " k='1' m='2'",
                                                     " p:k='1'",
                                                     " m='1'" };
  private static final String [] CHILD_FORMS = { "",
                                                 "<c>1</c>",
                                                 "<c>2</c>",
                                                 "<c/>",
                                                 "<c> 1</c>",
                                                 "<c>A</c>",
                                                 "<c>a</c>",
                                                 "<p:c>1</p:c>",
                                                 "<c>1</c><d>2</d>",
                                                 "<c>2</c><c>1</c>",
                                                 "<c>1</c><p:c>3</p:c>",
                                                 "<c><d>1</d></c>",
                                                 "<c>1<!--x--></c>",
                                                 "<c>1<d/></c>",
                                                 "<d>1</d>" };

  /** Elements of the names of the rules with the attributes and children of the forms above, two levels deep. */
  private static final IGenerator <String> DOCUMENTS = aChoices -> {
    final StringBuilder aSB = new StringBuilder ("<r xmlns:p='urn:p'>");
    final int nOuter = 1 + (int) aChoices.draw (4);
    for (int i = 0; i < nOuter; ++i)
    {
      final String sOuter = ELEMENT_NAMES.generate (aChoices);
      aSB.append ('<').append (sOuter).append (ATTRIBUTE_FORMS[(int) aChoices.draw (ATTRIBUTE_FORMS.length - 1)]).append ('>');
      aSB.append (CHILD_FORMS[(int) aChoices.draw (CHILD_FORMS.length - 1)]);
      final int nInner = (int) aChoices.draw (2);
      for (int j = 0; j < nInner; ++j)
      {
        final String sInner = ELEMENT_NAMES.generate (aChoices);
        aSB.append ('<')
           .append (sInner)
           .append (ATTRIBUTE_FORMS[(int) aChoices.draw (ATTRIBUTE_FORMS.length - 1)])
           .append ('>')
           .append (CHILD_FORMS[(int) aChoices.draw (CHILD_FORMS.length - 1)])
           .append ("</")
           .append (sInner)
           .append ('>');
      }
      aSB.append ("</").append (sOuter).append ('>');
    }
    return aSB.append ("</r>").toString ();
  };

  /** The settings of a stylesheet that the value conditions depend on. */
  private static final IGenerator <String> SETTINGS = Generators.of ("",
                                                                     " default-collation='http://www.w3.org/2005/xpath-functions/collation/html-ascii-case-insensitive'",
                                                                     " version='1.0'");

  @NonNull
  private static String _sheet (@NonNull final List <Rule> aRules,
                                final boolean bPlain,
                                @NonNull final String sSettings,
                                @NonNull final String sOnMultipleMatch)
  {
    final StringBuilder aSB = new StringBuilder (XsltTestHelper.SHEET.replace ("<xsl:stylesheet ", "<xsl:stylesheet xmlns:p='urn:p' "));
    aSB.append ("<xsl:output method='text'/>")
       .append ("<xsl:mode name='m' on-no-match='deep-skip' on-multiple-match='")
       .append (sOnMultipleMatch)
       .append ("'/>")
       .append ("<xsl:template match='/'>")
       .append ("<xsl:for-each select='//node() | //@*'><xsl:apply-templates select='.' mode='m'/>|</xsl:for-each>")
       .append ("</xsl:template>");
    for (int i = 0; i < aRules.size (); ++i)
    {
      final Rule aRule = aRules.get (i);
      aSB.append ("<xsl:template mode='m' match=\"")
         .append (bPlain ? aRule.plainPattern () : aRule.pattern ())
         .append ("\" priority='")
         .append (aRule.priority ())
         .append ("'")
         .append (sSettings)
         .append (">")
         .append (i)
         .append (';');
      if (aRule.nextMatch ())
        aSB.append ("<xsl:next-match/>");
      aSB.append ("</xsl:template>");
    }
    return aSB.append (XsltTestHelper.END).toString ();
  }

  /** @return The result of the sheet, or the error code. */
  @NonNull
  private static String _runOrError (@NonNull final String sSheet, @NonNull final String sSource)
  {
    try
    {
      return XsltCompiler.compile (sSheet, new XsltCompileOptions ())
                         .transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                         .principalSerialized ();
    }
    catch (final XPathException ex)
    {
      return ex.getCode ();
    }
  }

  /**
   * For every node of a generated document, the same rules are chosen whether the rules that
   * compare an attribute or child element with string literals are selected by the value of the
   * node or tested one by one.
   */
  @Test
  public void testRulesByValueMatchPlainRules ()
  {
    new PropertyChecker ().setTries (1000)
                          .forAll (Generators.lists (RULES, 2, 12),
                                   DOCUMENTS,
                                   SETTINGS,
                                   Generators.of ("use-last", "fail"),
                                   (aRules, sSource, sSettings, sOnMultipleMatch) -> assertEquals (_runOrError (_sheet (aRules,
                                                                                                                         true,
                                                                                                                         sSettings,
                                                                                                                         sOnMultipleMatch),
                                                                                                                 sSource),
                                                                                                    _runOrError (_sheet (aRules,
                                                                                                                         false,
                                                                                                                         sSettings,
                                                                                                                         sOnMultipleMatch),
                                                                                                                 sSource)));
  }

  /**
   * The explanation of a mode names the attribute or child and the values a rule is selected by:
   * the candidate list of &lt;code&gt;a&lt;/code&gt; by the child that most of its rules compare, that of
   * the other elements by the attribute.
   */
  @Test
  public void testExplainNamesValueIndex ()
  {
    final String sText = XsltCompiler.compile (XsltTestHelper.SHEET +
                                               "<xsl:template match=\"a[c = 'S']\"/>" +
                                               "<xsl:template match=\"a[c = ('Z', 'E')]\"/>" +
                                               "<xsl:template match=\"a['G' = c]\"/>" +
                                               "<xsl:template match=\"*[@k = '1']\"/>" +
                                               "<xsl:template match=\"*[@k eq '2']\"/>" +
                                               XsltTestHelper.END,
                                               new XsltCompileOptions ())
                                      .explain ()
                                      .getAsText ();
    assertTrue (sText, sText.contains ("index-value=\"c\""));
    assertTrue (sText, sText.contains ("index-values=\"'E' 'Z'\""));
    assertTrue (sText, sText.contains ("index-value=\"@k\""));
    assertTrue (sText, sText.contains ("index-values=\"'2'\""));
  }
}
