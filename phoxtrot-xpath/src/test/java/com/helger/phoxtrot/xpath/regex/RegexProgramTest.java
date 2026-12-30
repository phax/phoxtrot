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
package com.helger.phoxtrot.xpath.regex;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.collection.map.IntObjectMap;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Test class for class {@link RegexProgram}: back-references under the 'i'
 * flag compare case variants as F&amp;O 3.1 section 5.6.2 defines them.
 *
 * @author Philip Helger
 */
public final class RegexProgramTest
{
  private static final DynamicContext CTX = new DynamicContext (new StaticContext ());

  private static boolean _matches (@NonNull final XPathRegex aRegex, @NonNull final String sInput)
  {
    return aRegex.matcher (CTX, sInput).find ();
  }

  /** @return The Java equivalence key of the case-insensitive back-reference. */
  private static int _getJavaKey (final int c)
  {
    return Character.toLowerCase (Character.toUpperCase (c));
  }

  @Test
  public void testConflictingInputs ()
  {
    assertTrue (CaseVariants.isJavaBackReferenceExact (""));
    assertTrue (CaseVariants.isJavaBackReferenceExact ("abc"));
    assertTrue (CaseVariants.isJavaBackReferenceExact ("Iii\u0131"));
    assertTrue (CaseVariants.isJavaBackReferenceExact ("\u03B8\u03D1\u0398"));
    assertTrue (CaseVariants.isJavaBackReferenceExact ("\u0130x"));
    // Java takes U+0130 for a variant of i, F&O does not
    assertFalse (CaseVariants.isJavaBackReferenceExact ("\u0130i"));
    assertFalse (CaseVariants.isJavaBackReferenceExact ("I x \u0130"));
    // Java relates the two theta symbols through U+0398, F&O does not
    assertFalse (CaseVariants.isJavaBackReferenceExact ("\u03D1\u03F4"));
    // Same full upper-case mapping (ST), different simple ones
    assertFalse (CaseVariants.isJavaBackReferenceExact ("\uFB05\uFB06"));
  }

  @Test
  public void testRouting ()
  {
    final XPathRegex aRegex = XPathRegex.compile ("(.)\\1", "i");
    assertFalse (aRegex.matcher (CTX, "aa").isProgram ());
    assertTrue (aRegex.matcher (CTX, "\u0130i").isProgram ());
    // Without a back-reference or without 'i' Java is exact
    assertFalse (XPathRegex.compile ("(.)\\1", "").matcher (CTX, "\u0130i").isProgram ());
    assertFalse (XPathRegex.compile ("(.)i", "i").matcher (CTX, "\u0130i").isProgram ());
  }

  /**
   * Every pair of a character and a candidate partner (its Java class, its
   * case variants and its simple case mappings) is matched by
   * <code>^(.)\1$</code> with the 'i' flag exactly if the expression of F&amp;O
   * 3.1 section 5.6.2 says the second is the same as or a case variant of the
   * first, on the routed matcher and on the program alone.
   */
  /** @return <code>true</code> for a code point that is assigned in Unicode 15.0. */
  private static boolean _isAssignedInUnicode15 (final int c)
  {
    return !"Cn".equals (UnicodeCategories.getCategory (c));
  }

  @Test
  public void testBackReferenceByDefinition ()
  {
    final StaticContext aStaticCtx = new StaticContext ();
    final XdmQName aA = new XdmQName ("a");
    final XdmQName aB = new XdmQName ("b");
    aStaticCtx.declareVariable (aA);
    aStaticCtx.declareVariable (aB);
    final CompiledXPath aDefinition = XPathCompiler.compile ("$a eq $b or lower-case($a) eq lower-case($b) or upper-case($a) eq upper-case($b)",
                                                             aStaticCtx);
    final IntObjectMap <int []> aJavaClasses = new IntObjectMap <> ();
    for (int c = 0; c <= Character.MAX_CODE_POINT; ++c)
    {
      final int nKey = _getJavaKey (c);
      final int [] aOld = aJavaClasses.get (nKey);
      if (aOld == null)
        aJavaClasses.put (nKey, new int [] { c });
      else
      {
        final int [] aNew = Arrays.copyOf (aOld, aOld.length + 1);
        aNew[aOld.length] = c;
        aJavaClasses.put (nKey, aNew);
      }
    }
    final XPathRegex aRegex = XPathRegex.compile ("^(.)\\1$", "is");
    final XPathRegex aForced = XPathRegex.compileWithProgram ("^(.)\\1$", "is");
    final Pattern aJavaPattern = Pattern.compile ("^(.)(?iu:\\1)$", Pattern.DOTALL);
    int nPairs = 0;
    int nDiffering = 0;
    for (int c = 0; c <= Character.MAX_CODE_POINT; ++c)
    {
      if (Character.getType (c) == Character.SURROGATE)
        continue;
      final int [] aJavaClass = aJavaClasses.get (_getJavaKey (c));
      final int [] aVariants = CaseVariants.getVariants (c);
      if (aJavaClass.length < 2 && aVariants.length == 0)
        continue;
      final TreeSet <Integer> aPartners = new TreeSet <> ();
      for (final int d : aJavaClass)
        aPartners.add (Integer.valueOf (d));
      for (final int d : aVariants)
        aPartners.add (Integer.valueOf (d));
      aPartners.add (Integer.valueOf (Character.toLowerCase (c)));
      aPartners.add (Integer.valueOf (Character.toUpperCase (c)));
      aPartners.add (Integer.valueOf (Character.toTitleCase (c)));
      final String s1 = new String (Character.toChars (c));
      for (final Integer aPartner : aPartners)
      {
        final String s2 = new String (Character.toChars (aPartner.intValue ()));
        final DynamicContext aCtx = aDefinition.createDynamicContext ()
                                               .withVariable (aA, XdmSequence.of (XdmAtomic.string (s1)))
                                               .withVariable (aB, XdmSequence.of (XdmAtomic.string (s2)));
        // The case variants are pinned to Unicode 15.0 (CaseVariants): a character that is not
        // assigned there has none, also where a newer JDK maps an assigned one to it (U+019B and
        // U+A7DC on JDK 25), while fn:upper-case and fn:lower-case follow the JDK
        final boolean bExpected;
        if (_isAssignedInUnicode15 (c) && _isAssignedInUnicode15 (aPartner.intValue ()))
          bExpected = ((XdmAtomic) aDefinition.evaluate (aCtx).get (0)).getBoolean ();
        else
          bExpected = c == aPartner.intValue ();
        final String sMsg = Integer.toHexString (c).toUpperCase (Locale.ROOT) +
                            " " +
                            Integer.toHexString (aPartner.intValue ()).toUpperCase (Locale.ROOT);
        assertEquals (sMsg, Boolean.valueOf (bExpected), Boolean.valueOf (_matches (aRegex, s1 + s2)));
        assertEquals (sMsg,
                      Boolean.valueOf (bExpected),
                      Boolean.valueOf (aForced.matcherWithProgram (CTX, s1 + s2).find ()));
        if (bExpected != aJavaPattern.matcher (s1 + s2).find ())
          nDiffering++;
        nPairs++;
      }
    }
    assertTrue (Integer.toString (nPairs), nPairs > 5000);
    // The ordered pairs where Java's own comparison is not the F&O one
    assertTrue (Integer.toString (nDiffering), nDiffering >= 16);
  }

  /** The example of F&amp;O 3.1 section 5.6.2, also on inputs that take the program. */
  @Test
  public void testSpecExample ()
  {
    final XPathRegex aRegex = XPathRegex.compile ("^([md])[aeiou]\\1$", "i");
    for (final String s : new String [] { "Mum", "mom", "Dad", "DUD" })
      assertTrue (s, _matches (aRegex, s));
    final XPathRegex aSearch = XPathRegex.compile ("([md])[aeiou]\\1", "i");
    assertTrue (aSearch.matcher (CTX, "\u0130i Mum").isProgram ());
    assertTrue (_matches (aSearch, "\u0130i Mum"));
    assertTrue (_matches (aSearch, "\u0130i DUD"));
    assertFalse (_matches (aSearch, "\u0130i Mud"));
  }

  @Test
  public void testGroupsAndFind ()
  {
    final XPathRegex aRegex = XPathRegex.compile ("(a)?(\\w)\\2", "i");
    final XPathRegexMatcher aMatcher = aRegex.matcher (CTX, "\u0130i xAa \u03D1\u03F4 \u03B8\u03D1 bB");
    assertTrue (aMatcher.isProgram ());
    assertTrue (aMatcher.find ());
    assertEquals ("Aa", aMatcher.group ());
    // (a)? first takes the A, then gives way, as \w\2 needs two characters
    assertEquals (-1, aMatcher.start (1));
    assertEquals ("A", aMatcher.group (2));
    assertTrue (aMatcher.find ());
    assertEquals ("\u03B8\u03D1", aMatcher.group ());
    assertTrue (aMatcher.find ());
    assertEquals ("bB", aMatcher.group ());
    assertFalse (aMatcher.find ());
    assertTrue (aMatcher.find (0));
    assertEquals ("Aa", aMatcher.group ());
  }
}
