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

import com.helger.phoxtrot.xslt.IXsltTraceListener;
import com.helger.phoxtrot.xslt.RandomXmlDocument;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTestHelper;
import com.helger.phoxtrot.xslt.XsltTransformRequest;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Template rules whose patterns need element names a document lacks are skipped for its nodes
 * (<code>Engine._getImpossibleRules</code>); the result must be that of testing every rule, which
 * a run with an expression trace listener does.
 *
 * @author Philip Helger
 */
public final class ImpossibleRulesPropertyTest
{
  /** The element names of the documents and two names they never contain */
  private static final IGenerator <String> NAMES = Generators.of ("a", "b", "c", "x", "y");

  /** Patterns with steps before the last one, with names that may be absent */
  private static final IGenerator <String> PATTERNS = aChoices -> {
    final String sN = NAMES.generate (aChoices);
    final String sM = NAMES.generate (aChoices);
    return switch ((int) aChoices.draw (6))
    {
      case 1 -> sN + "/" + sM;
      case 2 -> sN + "//" + sM + "[@m]";
      case 3 -> sN + "//@k";
      case 4 -> "//" + sN + "/*";
      case 5 -> sN + "/" + sM + "//*[@k] | " + sM + "//" + sN;
      case 6 -> sN;
      default -> sN + "//*[@k]";
    };
  };

  /** A trace listener that receives the expressions, which turns the skipping off */
  private static final IXsltTraceListener EXPRESSION_TRACE = new IXsltTraceListener ()
  {
    @Override
    public boolean isTraceExpressions ()
    {
      return true;
    }
  };

  @NonNull
  private static String _sheet (@NonNull final List <String> aPatterns)
  {
    final StringBuilder aSB = new StringBuilder (XsltTestHelper.SHEET);
    aSB.append ("<xsl:output method='text'/>");
    aSB.append ("<xsl:template match='/'><xsl:apply-templates select='.' mode='m'/></xsl:template>");
    for (int i = 0; i < aPatterns.size (); ++i)
      aSB.append ("<xsl:template mode='m' priority='")
         .append (i + 1)
         .append ("' match=\"")
         .append (aPatterns.get (i))
         .append ("\">")
         .append (i + 1)
         .append (";<xsl:apply-templates select='@*|node()' mode='m'/></xsl:template>");
    aSB.append ("<xsl:template mode='m' match='@*|node()' priority='-5'>-;<xsl:apply-templates select='@*|node()' mode='m'/></xsl:template>");
    aSB.append (XsltTestHelper.END);
    return aSB.toString ();
  }

  /**
   * The rules a run selects for the nodes of a generated document are the same with and without
   * the skipping of rules for absent names. Over all tries rules must have been skipped.
   */
  @Test
  public void testSameRulesAsWithoutSkipping ()
  {
    final long nBefore = Engine.getImpossibleRuleSetCount ();
    new PropertyChecker ().setTries (500)
                          .forAll (Generators.lists (PATTERNS, 4, 9),
                                   RandomXmlDocument.simpleDocuments (3, 6),
                                   (aPatterns, sSource) -> {
                                     final XsltExecutable aExec = XsltCompiler.compile (_sheet (aPatterns), new XsltCompileOptions ());
                                     final String sSkipped = aExec.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                                                                  .principalSerialized ();
                                     final String sAll = aExec.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource))
                                                                                                     .setTraceListener (EXPRESSION_TRACE))
                                                              .principalSerialized ();
                                     assertEquals (aPatterns + " " + sSource, sAll, sSkipped);
                                   });
    assertTrue (Engine.getImpossibleRuleSetCount () > nBefore);
  }
}
