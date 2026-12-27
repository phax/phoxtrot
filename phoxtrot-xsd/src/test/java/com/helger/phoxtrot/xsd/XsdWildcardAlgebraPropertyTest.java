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
 */package com.helger.phoxtrot.xsd;

import static org.junit.Assert.assertEquals;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests of what is said about two attribute or element wildcards
 * (Wildcard Subset, Structures 1.1 section 3.10.6.2, Attribute Wildcard
 * Intersection, section 3.10.6.4, the union of section 3.10.6.3 and the
 * overlap of Unique Particle Attribution), checked against the names the
 * wildcards admit. The wildcards are all namespace constraints over the absent
 * namespace, &lt;code&gt;t&lt;/code&gt; and &lt;code&gt;u&lt;/code&gt;; the names are one local
 * name in each of these namespaces and in one other. Ported from go-xslt (Tim
 * Riep, Apache License 2.0) &lt;code&gt;internal/xsd/wildcard_algebra_test.go&lt;/code&gt;
 * (&lt;code&gt;TestWildcardAlgebraMatchesNames&lt;/code&gt;) of v0.5.3, commit 23a4616.
 *
 * @author Philip Helger
 */
public final class XsdWildcardAlgebraPropertyTest
{
  private static final String [] NAMESPACES = { "", "t", "u" };
  private static final XsdName [] NAMES = { new XsdName ("", "x"),
                                            new XsdName ("t", "x"),
                                            new XsdName ("u", "x"),
                                            new XsdName ("elsewhere", "x") };
  private static final ICommonsList <XsdWildcard> WILDCARDS = _createWildcards ();

  /**
   * @return A namespace list wildcard and a negation (##any with notNamespace)
   *         for every subset of {@link #NAMESPACES}, and ##other for each of
   *         them as target namespace.
   */
  @NonNull
  private static ICommonsList <XsdWildcard> _createWildcards ()
  {
    final ICommonsList <XsdWildcard> ret = new CommonsArrayList <> ();
    for (int nMask = 0; nMask < 1 << NAMESPACES.length; nMask++)
    {
      final XsdWildcard aList = new XsdWildcard ();
      aList.m_sNsMode = XsdWildcard.NS_LIST;
      aList.m_sProcess = XsdWildcard.PROCESS_STRICT;
      final XsdWildcard aNot = new XsdWildcard ();
      aNot.m_sNsMode = XsdWildcard.NS_ANY;
      aNot.m_sProcess = XsdWildcard.PROCESS_STRICT;
      for (int i = 0; i < NAMESPACES.length; i++)
        if ((nMask & (1 << i)) != 0)
        {
          aList.m_aNamespaces.add (NAMESPACES[i]);
          aNot.m_aNotNS.add (NAMESPACES[i]);
        }
      ret.add (aList);
      ret.add (aNot);
    }
    for (final String sTargetNS : NAMESPACES)
    {
      final XsdWildcard aOther = new XsdWildcard ();
      aOther.m_sNsMode = XsdWildcard.NS_OTHER;
      aOther.m_sTargetNS = sTargetNS;
      aOther.m_sProcess = XsdWildcard.PROCESS_STRICT;
      ret.add (aOther);
    }
    return ret;
  }

  @NonNull
  private static IGenerator <XsdWildcard> _wildcards ()
  {
    return Generators.ints (0, WILDCARDS.size () - 1).map (aIndex -> WILDCARDS.get (aIndex.intValue ()));
  }

  @NonNull
  private static String _show (@NonNull final XsdWildcard aWC)
  {
    return aWC.m_sNsMode + aWC.m_aNamespaces + " not " + aWC.m_aNotNS + " tns '" + aWC.m_sTargetNS + "'";
  }

  /** @return <code>true</code> if every name that a admits b admits too. */
  private static boolean _isSubsetByNames (@NonNull final XsdWildcard aA, @NonNull final XsdWildcard aB)
  {
    for (final XsdName aName : NAMES)
      if (aA.matches (aName) && !aB.matches (aName))
        return false;
    return true;
  }

  /**
   * Model property: the intersection admits exactly the names both wildcards
   * admit, the wildcards overlap exactly if a name is admitted by both, and the
   * subset check of 1.1 agrees with the names; under 1.0 two negations
   * (&lt;code&gt;##other&lt;/code&gt;) are only subsets of each other with the same
   * target namespace (Wildcard Subset clause 2 of 1.0).
   */
  @Test
  public void testIntersectionSubsetAndOverlapMatchNames ()
  {
    new PropertyChecker ().setTries (1000).forAll (_wildcards (), _wildcards (), (aA, aB) -> {
      final String sWhat = _show (aA) + " and " + _show (aB);
      final XsdWildcard aBoth = XsdComponentParser.intersectWildcards (aA, aB, true);
      boolean bOverlap = false;
      for (final XsdName aName : NAMES)
      {
        final boolean bInBoth = aA.matches (aName) && aB.matches (aName);
        bOverlap |= bInBoth;
        assertEquals (sWhat + ": intersection admits " + aName, Boolean.valueOf (bInBoth), Boolean.valueOf (aBoth.matches (aName)));
      }
      boolean bSubset = _isSubsetByNames (aA, aB);
      assertEquals (sWhat + ": 1.1 subset",
                    Boolean.valueOf (bSubset),
                    Boolean.valueOf (XsdRestrictionChecker.nsSubset (aA, aB, EXsdVersion.V11)));
      if (XsdWildcard.NS_OTHER.equals (aA.m_sNsMode) && XsdWildcard.NS_OTHER.equals (aB.m_sNsMode))
        bSubset = aA.m_sTargetNS.equals (aB.m_sTargetNS);
      assertEquals (sWhat + ": 1.0 subset",
                    Boolean.valueOf (bSubset),
                    Boolean.valueOf (XsdRestrictionChecker.nsSubset (aA, aB, EXsdVersion.V10)));
      assertEquals (sWhat + ": overlap", Boolean.valueOf (bOverlap), Boolean.valueOf (XsdUpa.wildcardsOverlap (aA, aB)));
    });
  }

  /**
   * Model property: the union of two wildcards (the parts of an attribute
   * wildcard gathered by extension, 1.1 section 3.10.6.3) is a subset of a
   * third wildcard, and the third a subset of the union, exactly as the names
   * say.
   */
  @Test
  public void testUnionSubsetMatchesNames ()
  {
    new PropertyChecker ().setTries (2000).forAll (_wildcards (), _wildcards (), _wildcards (), (aA, aB, aC) -> {
      final XsdWildcard aUnion = new XsdWildcard ();
      aUnion.m_aParts.add (aA);
      aUnion.m_aParts.add (aB);
      final String sWhat = _show (aA) + " or " + _show (aB) + " compared with " + _show (aC);
      assertEquals (sWhat + ": union within",
                    Boolean.valueOf (_isSubsetByNames (aUnion, aC)),
                    Boolean.valueOf (XsdRestrictionChecker.nsSubset (aUnion, aC, EXsdVersion.V11)));
      assertEquals (sWhat + ": union around",
                    Boolean.valueOf (_isSubsetByNames (aC, aUnion)),
                    Boolean.valueOf (XsdRestrictionChecker.nsSubset (aC, aUnion, EXsdVersion.V11)));
    });
  }
}
