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

import java.util.BitSet;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.unittest.property.ChoiceSequence;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyAssume;
import com.helger.unittest.property.PropertyChecker;

/**
 * Differential property test of {@link RegexProgram}: on inputs where Java
 * compares back-references exactly, the program finds the same matches with
 * the same group positions as the Java translation, for expressions with
 * groups, alternatives, greedy and reluctant quantifiers, anchors and
 * back-references under all flags.
 *
 * @author Philip Helger
 */
public final class RegexProgramPropertyTest
{
  private static final DynamicContext CTX = new DynamicContext (new StaticContext ());

  private static final String [] ATOMS = { "a",
                                           "b",
                                           "k",
                                           ".",
                                           "[ab]",
                                           "[^a]",
                                           "[A-Z]",
                                           "\\w",
                                           "\\s",
                                           "\\p{Lu}",
                                           "[a-z-[b]]",
                                           "^",
                                           "$",
                                           "\u00e9",
                                           "\ud83d\ude00" };
  private static final String [] QUANTIFIERS = { "",
                                                 "",
                                                 "",
                                                 "*",
                                                 "+",
                                                 "?",
                                                 "{1,2}",
                                                 "{2}",
                                                 "{0,1}",
                                                 "{2,}",
                                                 "*?",
                                                 "+?",
                                                 "??",
                                                 "{1,3}?" };

  /** Inputs over letters with case variants (also the Kelvin sign), a newline and a supplementary character */
  private static final IGenerator <String> INPUTS = Generators.strings ("aAbBkK\u212A \n\u00e9\u00c9x\ud83d\ude00",
                                                                        0,
                                                                        10)
                                                              .filter (RegexProgramPropertyTest::_isWellFormed);

  /** @return <code>false</code> for a string with an unpaired surrogate */
  private static boolean _isWellFormed (@NonNull final String s)
  {
    for (int i = 0; i < s.length (); ++i)
    {
      final char c = s.charAt (i);
      if (Character.isHighSurrogate (c))
      {
        if (i + 1 >= s.length () || !Character.isLowSurrogate (s.charAt (i + 1)))
          return false;
        i++;
      }
      else
        if (Character.isLowSurrogate (c))
          return false;
    }
    return true;
  }

  /** The state of one expression being generated. */
  @NotThreadSafe
  private static final class GenState
  {
    int m_nGroups;
    final BitSet m_aClosed = new BitSet ();
  }

  /**
   * @return <code>true</code> for a quantifier that allows no iteration.
   */
  private static boolean _isOptional (@NonNull final String sQuantifier)
  {
    return sQuantifier.startsWith ("*") || sQuantifier.startsWith ("?") || sQuantifier.startsWith ("{0");
  }

  /**
   * Append one alternative: one to three pieces, each an atom, a group or a
   * back-reference to a group closed before, with a quantifier. A piece that
   * can match the empty string is never repeated: Java gives the group of an
   * iteration that matched the empty string a value depending on the node it
   * chose (GroupCurly or Loop), the program always that of the iteration.
   *
   * @return <code>true</code> if the alternative can match the empty string.
   */
  private static boolean _appendRegexRecursive (@NonNull final ChoiceSequence aChoices,
                                                @NonNull final StringBuilder aSB,
                                                final int nDepth,
                                                @NonNull final GenState aState)
  {
    boolean bNullable = true;
    final int nTerms = 1 + (int) aChoices.draw (2);
    for (int i = 0; i < nTerms; ++i)
    {
      final long nKind = aChoices.draw (5);
      final boolean bPieceNullable;
      boolean bCapturingGroup = false;
      if (nDepth < 2 && nKind == 0)
      {
        final boolean bCapturing = aChoices.draw (3) > 0;
        aSB.append (bCapturing ? "(" : "(?:");
        final int nGroup = bCapturing ? ++aState.m_nGroups : 0;
        boolean bGroupNullable = _appendRegexRecursive (aChoices, aSB, nDepth + 1, aState);
        if (aChoices.draw (2) == 0)
        {
          aSB.append ('|');
          // Evaluate both alternatives
          final boolean bSecond = _appendRegexRecursive (aChoices, aSB, nDepth + 1, aState);
          bGroupNullable = bGroupNullable || bSecond;
        }
        aSB.append (')');
        if (nGroup > 0)
          aState.m_aClosed.set (nGroup);
        bPieceNullable = bGroupNullable;
        bCapturingGroup = bCapturing;
      }
      else
        if (nKind == 1 && !aState.m_aClosed.isEmpty ())
        {
          // Any group closed before; it may have matched the empty string
          int nPick = (int) aChoices.draw (aState.m_aClosed.cardinality () - 1);
          int nRef = aState.m_aClosed.nextSetBit (1);
          while (nPick-- > 0)
            nRef = aState.m_aClosed.nextSetBit (nRef + 1);
          aSB.append ('\\').append (nRef);
          bPieceNullable = true;
        }
        else
        {
          final String sAtom = ATOMS[(int) aChoices.draw (ATOMS.length - 1)];
          aSB.append (sAtom);
          bPieceNullable = sAtom.equals ("^") || sAtom.equals ("$");
        }
      final String sQuantifier = QUANTIFIERS[(int) aChoices.draw (QUANTIFIERS.length - 1)];
      // Java keeps the capture of a failed iteration below the minimum of a
      // repeated group of fixed content (GroupCurly), so require at most one
      if (!bPieceNullable && !(bCapturingGroup && sQuantifier.startsWith ("{2")))
        aSB.append (sQuantifier);
      bNullable = bNullable && (bPieceNullable || _isOptional (sQuantifier));
    }
    return bNullable;
  }

  /** Valid expressions with back-references only to groups closed before them */
  private static final IGenerator <String> REGEXES = aChoices -> {
    final StringBuilder aSB = new StringBuilder ();
    final GenState aState = new GenState ();
    _appendRegexRecursive (aChoices, aSB, 0, aState);
    if (aChoices.draw (3) == 0)
    {
      aSB.append ('|');
      _appendRegexRecursive (aChoices, aSB, 0, aState);
    }
    return aSB.toString ();
  };

  /**
   * @return All matches with the positions of all groups; <code>null</code>
   *         if one starts in the middle of a surrogate pair, where the Java
   *         matcher also tries a match and the program, which matches
   *         characters, does not.
   */
  @Nullable
  private static String _getAllMatches (@NonNull final String sInput,
                                        @NonNull final XPathRegexMatcher aMatcher,
                                        final int nGroupCount)
  {
    final StringBuilder aSB = new StringBuilder ();
    while (aMatcher.find ())
    {
      final int nStart = aMatcher.start ();
      if (nStart > 0 && nStart < sInput.length () && Character.isLowSurrogate (sInput.charAt (nStart)))
        return null;
      for (int i = 0; i <= nGroupCount; ++i)
        aSB.append (aMatcher.start (i)).append ('-').append (aMatcher.end (i)).append (' ');
      aSB.append ('|');
    }
    return aSB.toString ();
  }

  @Test
  public void testProgramMatchesJava ()
  {
    new PropertyChecker ().setTries (4000)
                          .forAll (INPUTS, REGEXES, Generators.of ("", "i", "s", "m", "im", "is"), (sInput, sRegex, sFlags) -> {
                            PropertyAssume.that (CaseVariants.isJavaBackReferenceExact (sInput));
                            final XPathRegex aRegex = XPathRegex.compileWithProgram (sRegex, sFlags);
                            // Where the program is used for every input, there is no Java result to compare with
                            PropertyAssume.that (!aRegex.isProgramAlwaysUsed ());
                            final XPathRegexMatcher aJava = aRegex.matcher (CTX, sInput);
                            assertFalse (aJava.isProgram ());
                            final String sJava = _getAllMatches (sInput, aJava, aRegex.getGroupCount ());
                            PropertyAssume.that (sJava != null);
                            final String sMsg = "'" + sInput + "' / '" + sRegex + "' / '" + sFlags + "'";
                            assertEquals (sMsg,
                                          sJava,
                                          _getAllMatches (sInput,
                                                          aRegex.matcherWithProgram (CTX, sInput),
                                                          aRegex.getGroupCount ()));
                          });
  }
}
