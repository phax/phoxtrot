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

import org.jspecify.annotations.NonNull;
import org.junit.Test;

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
 * Property based tests for <code>fn:key</code> (XSLT 3.0 section 20.2): the key
 * index, built from the name index of the document where every match pattern
 * names its elements ({@link Engine#getKeyIndexFromNamesCount()}) or by a walk
 * over the tree otherwise, must find exactly the nodes of the equivalent path
 * expression, also restricted to a subtree by the third argument.
 *
 * @author Philip Helger
 */
public final class KeyIndexPropertyTest
{
  /** A match pattern with names, the same without names, and the equivalent predicate */
  private record KeyMatch (@NonNull String named, @NonNull String unnamed, @NonNull String predicate)
  {}

  private static final IGenerator <String> NAMES = Generators.of (RandomXmlDocument.SIMPLE_NAMES);

  private static final IGenerator <KeyMatch> MATCHES = aChoices -> {
    final String sN = NAMES.generate (aChoices);
    final String sM = NAMES.generate (aChoices);
    final String sUN = "*[local-name() = '" + sN + "']";
    final String sUM = "*[local-name() = '" + sM + "']";
    return switch ((int) aChoices.draw (3))
    {
      case 1 -> new KeyMatch (sN + " | " + sM, sUN + " | " + sUM, "self::" + sN + " or self::" + sM);
      case 2 -> new KeyMatch (sN + "[@m]", sUN + "[@m]", "self::" + sN + " and @m");
      case 3 -> new KeyMatch (sM + "/" + sN, sUM + "/" + sUN, "self::" + sN + " and parent::" + sM);
      default -> new KeyMatch (sN, sUN, "self::" + sN);
    };
  };

  /** Single values of <code>@k</code> and the tokens of <code>@m</code> */
  private static final IGenerator <String> USES = Generators.of ("@k", "tokenize(@m)");

  @NonNull
  private static String _sheet (@NonNull final KeyMatch aMatch, @NonNull final String sUse)
  {
    final String sValues = "('1', '2', '01', 'a', 'b', 'c', 'b c', '')";
    return XsltTestHelper.SHEET +
           "<xsl:output method='text'/>" +
           "<xsl:key name='named' match=\"" +
           aMatch.named () +
           "\" use='" +
           sUse +
           "'/>" +
           "<xsl:key name='unnamed' match=\"" +
           aMatch.unnamed () +
           "\" use='" +
           sUse +
           "'/>" +
           "<xsl:template match='/'>" +
           "<xsl:for-each select='/, //*'>" +
           "<xsl:variable name='top' select='.'/>" +
           "<xsl:for-each select=\"" +
           sValues +
           "\">" +
           "<xsl:variable name='v' select='.'/>" +
           "<xsl:value-of select=\"key('named', $v, $top) ! generate-id()\"/>/" +
           "<xsl:value-of select=\"key('unnamed', $v, $top) ! generate-id()\"/>/" +
           "<xsl:value-of select=\"$top/descendant-or-self::*[" +
           aMatch.predicate () +
           "][" +
           sUse +
           " = $v] ! generate-id()\"/>/" +
           "<xsl:value-of select=\"key('named', ($v, '1', $v), $top) ! generate-id()\"/>/" +
           "<xsl:value-of select=\"$top/descendant-or-self::*[" +
           aMatch.predicate () +
           "][" +
           sUse +
           " = ($v, '1')] ! generate-id()\"/>|" +
           "</xsl:for-each>" +
           "</xsl:for-each>" +
           "</xsl:template>" +
           XsltTestHelper.END;
  }

  /**
   * For every value and every subtree of a generated document, the key with a
   * named match pattern, the same key without names and the path expression
   * find the same nodes in the same order; so do the key with several values
   * (one of them twice) and its path expression. Over all tries the name index must
   * have been used.
   */
  @Test
  public void testKeyMatchesPathExpression ()
  {
    final long nBefore = Engine.getKeyIndexFromNamesCount ();
    new PropertyChecker ().setTries (1000)
                          .forAll (MATCHES, USES, RandomXmlDocument.simpleDocuments (3, 8), (aMatch, sUse, sSource) -> {
                            final XsltExecutable aExec = XsltCompiler.compile (_sheet (aMatch, sUse), new XsltCompileOptions ());
                            final String sResult = aExec.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                                                        .principalSerialized ();
                            for (final String sCase : sResult.split ("\\|"))
                            {
                              final String [] aParts = sCase.split ("/", -1);
                              assertEquals (sResult, 5, aParts.length);
                              assertEquals (sResult, aParts[2], aParts[0]);
                              assertEquals (sResult, aParts[2], aParts[1]);
                              assertEquals (sResult, aParts[4], aParts[3]);
                            }
                          });
    assertTrue (Engine.getKeyIndexFromNamesCount () > nBefore);
  }
  /** Lexical forms of numbers, several of which are equal as xs:double or xs:float but not as xs:decimal */
  private static final String [] NUMBERS = { "0.1",
                                             "0.3",
                                             "0.30000000000000004",
                                             "563.7857142857143",
                                             "563.7857142857142857",
                                             "1",
                                             "1.0",
                                             "0",
                                             "-0",
                                             "16777216",
                                             "16777217",
                                             "9007199254740992",
                                             "9007199254740993" };

  private static final String [] NUMBER_TYPES = { "dec", "int", "dbl", "flt" };

  /** A document of elements i with a number of a type */
  private static final IGenerator <String> NUMBER_DOCUMENTS = Generators.lists (Generators.of (NUMBERS)
                                                                                          .flatMap (v -> Generators.of (NUMBER_TYPES)
                                                                                                                   .map (t -> "<i t='" +
                                                                                                                              t +
                                                                                                                              "' v='" +
                                                                                                                              v +
                                                                                                                              "'/>")),
                                                                                0,
                                                                                12)
                                                                        .map (l -> "<r>" + String.join ("", l) + "</r>");

  @NonNull
  private static String _numberSheet ()
  {
    final String sNumbers = "('" + String.join ("', '", NUMBERS) + "')";
    final String sTypes = "('" + String.join ("', '", NUMBER_TYPES) + "')";
    return XsltTestHelper.SHEET +
           "<xsl:output method='text'/>" +
           "<xsl:function name='f:typed' xmlns:f='urn:f'><xsl:param name='t'/><xsl:param name='v'/>" +
           "<xsl:sequence select=\"if ($t = 'int' and matches($v, '^-?[0-9]+$')) then xs:integer($v) else if ($t = 'dbl') then xs:double($v)" +
           " else if ($t = 'flt') then xs:float($v) else xs:decimal($v)\"/></xsl:function>" +
           "<xsl:key name='k' match='i' use='f:typed(@t, @v)' xmlns:f='urn:f'/>" +
           "<xsl:key name='c' match='i' composite='yes' use=\"'x', f:typed(@t, @v)\" xmlns:f='urn:f'/>" +
           "<xsl:template match='/' xmlns:f='urn:f'>" +
           "<xsl:for-each select=\"for $v in " +
           sNumbers +
           ", $t in " +
           sTypes +
           " return f:typed($t, $v)\">" +
           "<xsl:variable name='s' select='.'/>" +
           "<xsl:value-of select=\"key('k', $s, $doc) ! generate-id()\"/>/" +
           "<xsl:value-of select=\"$doc//i[f:typed(@t, @v) eq $s] ! generate-id()\"/>/" +
           "<xsl:value-of select=\"key('c', ('x', $s), $doc) ! generate-id()\"/>/" +
           "<xsl:value-of select=\"key('k', ($s, 0.1), $doc) ! generate-id()\"/>/" +
           "<xsl:value-of select=\"$doc//i[f:typed(@t, @v) = ($s, 0.1)] ! generate-id()\"/>|" +
           "</xsl:for-each>" +
           "</xsl:template>" +
           "<xsl:variable name='doc' select='/'/>" +
           XsltTestHelper.END;
  }

  /**
   * Numbers of the kinds xs:decimal, xs:integer, xs:double and xs:float, with values equal as doubles or floats but
   * not as decimals: for every searched number, the key finds exactly the nodes whose key value is equal to it under
   * eq (XSLT 3.0 section 20.2.2), with one value, with a composite key and with several values.
   */
  @Test
  public void testNumericKeyMatchesEq ()
  {
    final XsltExecutable aExec = XsltCompiler.compile (_numberSheet (), new XsltCompileOptions ());
    new PropertyChecker ().setTries (300).forAll (NUMBER_DOCUMENTS, sSource -> {
      final String sResult = aExec.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                                  .principalSerialized ();
      for (final String sCase : sResult.split ("\\|"))
      {
        final String [] aParts = sCase.split ("/", -1);
        assertEquals (sResult, 5, aParts.length);
        assertEquals (sSource, aParts[1], aParts[0]);
        assertEquals (sSource, aParts[1], aParts[2]);
        assertEquals (sSource, aParts[4], aParts[3]);
      }
    });
  }

  /** The use expressions read directly (an attribute, child elements) */
  private static final IGenerator <String> DIRECT_USES = Generators.of ("@k", "@m", "a", "c");

  @NonNull
  private static String _directUseSheet (@NonNull final String sUse, @NonNull final String sCollation)
  {
    final String sCollationAttr = sCollation.isEmpty () ? "" : " collation='" + sCollation + "'";
    final String sSelect = "(/, //*, //@*) ! (" +
                           "string-join(key('direct', ., /) ! generate-id(), ',') || '/' || " +
                           "string-join(key('general', ., /) ! generate-id(), ',') || '/' || " +
                           "string-join(key('direct', string(.), /) ! generate-id(), ',') || '/' || " +
                           "string-join(key('general', string(.), /) ! generate-id(), ',') || '/' || " +
                           "string-join(key('compat', ., /) ! generate-id(), ',') || '|')";
    return XsltTestHelper.SHEET +
           "<xsl:output method='text'/>" +
           "<xsl:key name='direct' match='*' use='" +
           sUse +
           "'" +
           sCollationAttr +
           "/>" +
           "<xsl:key name='general' match='*' use='(" +
           sUse +
           ")[true()]'" +
           sCollationAttr +
           "/>" +
           "<xsl:key name='compat' match='*' use='" +
           sUse +
           "' version='1.0'" +
           sCollationAttr +
           "/>" +
           "<xsl:template match='/'><xsl:value-of select=\"" +
           sSelect +
           "\" separator=''/></xsl:template>" +
           XsltTestHelper.END;
  }

  /**
   * A key whose use expression is a single attribute or child step (read from the nodes directly)
   * finds the same nodes as the same expression in a form that is evaluated, with and without a
   * collation and in backwards compatible mode, for lookups by an untyped node and by its string
   * value. Over all tries the direct path must have been used.
   */
  @Test
  public void testDirectUseMatchesEvaluatedUse ()
  {
    final long nBefore = Engine.getKeyDirectUseCount ();
    new PropertyChecker ().setTries (500)
                          .forAll (DIRECT_USES,
                                   Generators.of ("", "http://www.w3.org/2005/xpath-functions/collation/html-ascii-case-insensitive"),
                                   RandomXmlDocument.simpleDocuments (3, 8),
                                   (sUse, sCollation, sSource) -> {
                                     final XsltExecutable aExec = XsltCompiler.compile (_directUseSheet (sUse, sCollation),
                                                                                        new XsltCompileOptions ());
                                     final String sResult = aExec.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                                                                 .principalSerialized ();
                                     for (final String sCase : sResult.split ("\\|"))
                                     {
                                       final String [] aParts = sCase.split ("/", -1);
                                       assertEquals (sResult, 5, aParts.length);
                                       assertEquals (sResult, aParts[1], aParts[0]);
                                       assertEquals (sResult, aParts[3], aParts[2]);
                                       assertEquals (sResult, aParts[1], aParts[4]);
                                     }
                                   });
    assertTrue (Engine.getKeyDirectUseCount () > nBefore);
  }
}
