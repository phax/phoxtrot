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
import static org.junit.Assert.assertFalse;

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Template rules with positional child steps (<code>a[last()]</code>, <code>a[3]</code>) and with
 * key patterns match the same nodes as patterns of the same meaning that defeat the fast paths:
 * the candidates of a positional child step are kept per parent for the run, and the nodes of a
 * key pattern per key sequence. The positional patterns are compared with the same pattern
 * behind a <code>[true()]</code> predicate (several predicates take the general path), the key
 * patterns with <code>*[. intersect key(...)]</code>. The documents have parents with up to 60
 * children of several kinds, so that some have more than the 16 children from which the
 * candidates are kept. The rules are applied to the nodes of the source and of a copy of it in one
 * run, so that a key pattern gives a different sequence for each.
 *
 * @author Philip Helger
 */
public final class PositionalPatternPropertyTest
{
  private static final String [] [] PATTERNS = { { "a[last()]", "a[true()][last()]" },
                                                 { "a[1]", "a[true()][1]" },
                                                 { "a[3]", "a[true()][3]" },
                                                 { "a[position() mod 3 = 1]", "a[true()][position() mod 3 = 1]" },
                                                 { "*[last() - 1]", "*[true()][last() - 1]" },
                                                 { "b[position() gt 10]", "b[true()][position() gt 10]" },
                                                 { "node()[5]", "node()[true()][5]" },
                                                 { "text()[2]", "text()[true()][2]" },
                                                 { "comment()[last()]", "comment()[true()][last()]" },
                                                 { "s/a[2]", "s/a[true()][2]" },
                                                 { "a[position() = last() idiv 2]", "a[true()][position() = last() idiv 2]" },
                                                 { "s[2]/b[last()]", "s[true()][2]/b[true()][last()]" },
                                                 { "key('k', 'x')", "*[. intersect key('k', 'x')]" },
                                                 { "key('k', $kv)", "*[. intersect key('k', $kv)]" },
                                                 { "key('k', 'y')/c", "*[. intersect key('k', 'y')/c]" } };
  private static final String [] CHILDREN = { "<a v='x'/>", "<b v='y'><c/></b>", "t", "<!--c-->", "<a v='y'><c/></a>" };

  /** @return The paths of the nodes the pattern matches, one per line. */
  @NonNull
  private static String _run (@NonNull final String sPattern, @NonNull final IXdmNode aSource)
  {
    final String sSheet = XsltTestHelper.SHEET +
                          "<xsl:key name='k' match='*' use='@v'/><xsl:variable name='kv' select=\"'x', 'y'\"/><xsl:mode name='m' on-no-match='deep-skip'/>" +
                          "<xsl:output method='text'/>" +
                          "<xsl:template match='/'><xsl:variable name='copy'><xsl:copy-of select='/'/></xsl:variable>" +
                          "<xsl:for-each select='//node(), $copy//node()'><xsl:apply-templates select='.' mode='m'/>" +
                          "</xsl:for-each></xsl:template>" +
                          "<xsl:template match=\"" +
                          sPattern +
                          "\" mode='m'><xsl:value-of select='path(.)'/>&#10;</xsl:template>" +
                          XsltTestHelper.END;
    return XsltCompiler.compile (sSheet, new XsltCompileOptions ())
                       .transform (new XsltTransformRequest ().setGlobalContextItem (aSource))
                       .principalSerialized ();
  }

  /** @return A document with three <code>s</code> elements whose children the choices give. */
  @NonNull
  private static IXdmNode _createSource (@NonNull final List <Integer> aChildCounts, @NonNull final List <Integer> aKinds)
  {
    final StringBuilder aSB = new StringBuilder ("<r>");
    int nKind = 0;
    for (final Integer aCount : aChildCounts)
    {
      aSB.append ("<s>");
      for (int i = 0; i < aCount.intValue (); ++i)
        aSB.append (CHILDREN[aKinds.get (nKind++ % aKinds.size ()).intValue ()]);
      aSB.append ("</s>");
    }
    return XsltTestHelper.parse (aSB.append ("</r>").toString ());
  }

  @Test
  public void testSameMatchesAsGeneralPath ()
  {
    final IGenerator <List <Integer>> aCounts = Generators.lists (Generators.ints (0, 60), 3, 3);
    final IGenerator <List <Integer>> aKinds = Generators.lists (Generators.ints (0, CHILDREN.length - 1), 1, 40);
    final IGenerator <Integer> aPattern = Generators.ints (0, PATTERNS.length - 1);
    new PropertyChecker ().setTries (300).forAll (aCounts, aKinds, aPattern, (aCount, aKind, aChoice) -> {
      final IXdmNode aSource = _createSource (aCount, aKind);
      final String [] aPair = PATTERNS[aChoice.intValue ()];
      assertEquals (aPair[0], _run (aPair[1], aSource), _run (aPair[0], aSource));
    });
  }

  /** The patterns match something on a large document, so that the property compares more than empty outputs. */
  @Test
  public void testPatternsMatch ()
  {
    final IXdmNode aSource = _createSource (List.of (Integer.valueOf (40), Integer.valueOf (60), Integer.valueOf (3)),
                                            List.of (Integer.valueOf (0),
                                                     Integer.valueOf (1),
                                                     Integer.valueOf (2),
                                                     Integer.valueOf (3),
                                                     Integer.valueOf (4)));
    for (final String [] aPair : PATTERNS)
    {
      final String sResult = _run (aPair[0], aSource);
      assertFalse (aPair[0], sResult.isEmpty ());
      assertEquals (aPair[0], _run (aPair[1], aSource), sResult);
    }
  }
}
