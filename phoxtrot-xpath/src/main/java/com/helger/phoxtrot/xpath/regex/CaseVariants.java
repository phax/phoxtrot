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

import java.util.Arrays;
import java.util.BitSet;
import java.util.Locale;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.base.array.ArrayHelper;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.list.IntArrayList;
import com.helger.collection.map.IntObjectMap;

/**
 * The case variants of a character for the 'i' flag of the XPath regular
 * expression functions (F&amp;O 3.1 section 5.6.2): C2 is a case variant of C1 if
 * <code>fn:lower-case(C1) eq fn:lower-case(C2)</code> or
 * <code>fn:upper-case(C1) eq fn:upper-case(C2)</code>. The relation is not
 * transitive (U+03D1 is a variant of U+03B8, which is one of U+03F4, but
 * U+03D1 and U+03F4 are none of each other), so every character has its own
 * set. The case mappings are those of <code>fn:lower-case</code> and
 * <code>fn:upper-case</code> (full mappings of the JDK per code point, U+037F
 * and U+03F3 unmapped). Characters that are not assigned in Unicode 15.0 have
 * no case variants, so that a newer JDK does not add any.
 *
 * @author Philip Helger
 */
@Immutable
final class CaseVariants
{
  private static final int [] NONE = new int [0];

  @PresentForCodeCoverage
  private static final CaseVariants INSTANCE = new CaseVariants ();

  private CaseVariants ()
  {}

  /**
   * Lazily initialised table of the case variants, built on first use of
   * {@link CaseVariants#getVariants(int)}.
   */
  @Immutable
  private static final class Holder
  {
    // For every code point with case variants: the code point and its variants
    static final IntObjectMap <int []> VARIANTS = _build ();

    /**
     * @return The case mapping of one code point as <code>fn:lower-case</code>
     *         or <code>fn:upper-case</code> gives it (the GREEK YOT pair
     *         U+037F/U+03F3 unmapped, as there).
     */
    @NonNull
    private static String _map (final int c, final boolean bUpper)
    {
      final String s = new String (Character.toChars (c));
      if (c == 0x037F || c == 0x03F3)
        return s;
      return bUpper ? s.toUpperCase (Locale.ROOT) : s.toLowerCase (Locale.ROOT);
    }

    /**
     * Add a code point to the group of a mapped string.
     */
    private static void _addToGroup (@NonNull final ICommonsMap <String, int []> aGroups,
                                     @NonNull final String sKey,
                                     final int c)
    {
      final int [] aOld = aGroups.get (sKey);
      if (aOld == null)
        aGroups.put (sKey, new int [] { c });
      else
      {
        final int [] aNew = Arrays.copyOf (aOld, aOld.length + 1);
        aNew[aOld.length] = c;
        aGroups.put (sKey, aNew);
      }
    }

    /**
     * @return <code>true</code> for a code point that can have case variants:
     *         assigned in Unicode 15.0 ({@link UnicodeCategories}), no
     *         surrogate and no private use character.
     */
    private static boolean _isCandidate (final int c)
    {
      final String sCat = UnicodeCategories.getCategory (c);
      return !"Cn".equals (sCat) && !"Cs".equals (sCat) && !"Co".equals (sCat);
    }

    /**
     * @return The members of both arrays without duplicates, unsorted.
     */
    @NonNull
    private static int [] _union (@NonNull final int [] a, @Nullable final int [] b)
    {
      if (b == null)
        return a;
      int [] ret = a;
      for (final int x : b)
        if (!ArrayHelper.contains (ret, x))
        {
          ret = Arrays.copyOf (ret, ret.length + 1);
          ret[ret.length - 1] = x;
        }
      return ret;
    }

    /**
     * @param sMapped
     *        The lower-case or upper-case mapping of a code point.
     * @param bUpper
     *        Whether it is the upper-case mapping.
     * @return The code point of the mapping if it is a single candidate code
     *         point that the same mapping keeps (so it is a case variant of the
     *         mapped one), -1 otherwise.
     */
    private static int _getSelfMapped (@NonNull final String sMapped, final boolean bUpper)
    {
      if (sMapped.codePointCount (0, sMapped.length ()) != 1)
        return -1;
      final int x = sMapped.codePointAt (0);
      return _isCandidate (x) && _map (x, bUpper).equals (sMapped) ? x : -1;
    }

    /**
     * Group all candidate code points by their lower-case and by their
     * upper-case mapping (only those that the mapping changes), then give each
     * one the members of its two groups and the code points its mappings are,
     * where those map to themselves. Runs once over all code points, on first
     * use of {@link #VARIANTS}.
     *
     * @return A map from every code point with case variants to the sorted
     *         array of the code point and its variants. Code points without
     *         case variants are absent.
     */
    @NonNull
    private static IntObjectMap <int []> _build ()
    {
      final ICommonsMap <String, int []> aByLower = new CommonsHashMap <> ();
      final ICommonsMap <String, int []> aByUpper = new CommonsHashMap <> ();
      for (int c = 0; c <= Character.MAX_CODE_POINT; ++c)
        if (_isCandidate (c))
        {
          final String sChar = new String (Character.toChars (c));
          final String sLower = _map (c, false);
          if (!sLower.equals (sChar))
            _addToGroup (aByLower, sLower, c);
          final String sUpper = _map (c, true);
          if (!sUpper.equals (sChar))
            _addToGroup (aByUpper, sUpper, c);
        }
      final IntObjectMap <int []> ret = new IntObjectMap <> ();
      for (int c = 0; c <= Character.MAX_CODE_POINT; ++c)
        if (_isCandidate (c))
        {
          final String sLower = _map (c, false);
          final String sUpper = _map (c, true);
          int [] aSet = new int [] { c };
          aSet = _union (aSet, aByLower.get (sLower));
          aSet = _union (aSet, aByUpper.get (sUpper));
          final int nLowerSelf = _getSelfMapped (sLower, false);
          if (nLowerSelf >= 0)
            aSet = _union (aSet, new int [] { nLowerSelf });
          final int nUpperSelf = _getSelfMapped (sUpper, true);
          if (nUpperSelf >= 0)
            aSet = _union (aSet, new int [] { nUpperSelf });
          if (aSet.length > 1)
          {
            Arrays.sort (aSet);
            ret.put (c, aSet);
          }
        }
      return ret;
    }
  }

  /**
   * Lazily initialised table of the characters for which the case-insensitive
   * back-reference of {@link java.util.regex.Pattern} (flags
   * <code>CASE_INSENSITIVE</code> and <code>UNICODE_CASE</code>) and the
   * rule of F&amp;O 3.1 section 5.6.2 disagree. Java takes two code points as
   * equal if they are, or if their simple upper-case mappings are, or if the
   * simple lower-case mappings of those are; that is one equivalence relation,
   * keyed by <code>toLowerCase (toUpperCase (c))</code>. A pair conflicts if
   * exactly one of Java and {@link CaseVariants#getVariants(int)} relates it.
   * On JDK 21 these are U+0130 with I, i and U+0131, U+03D1 with U+03F4,
   * U+037F with U+03F3 (Java only), and U+FB05 with U+FB06, U+0390 with U+1FD3
   * and U+03B0 with U+1FE3 (F&amp;O only); a newer JDK adds the case pairs
   * of characters assigned after Unicode 15.0.
   */
  @Immutable
  private static final class ConflictHolder
  {
    // The code points of all conflicting pairs, sorted
    static final int [] CHARS;
    // Per pair the indexes of its two code points in CHARS
    static final int [] PAIRS;

    static
    {
      final IntArrayList aPairs = new IntArrayList ();
      _collectPairs (aPairs);
      final int [] aChars = aPairs.toArray ();
      Arrays.sort (aChars);
      int n = 0;
      for (final int c : aChars)
        if (n == 0 || aChars[n - 1] != c)
          aChars[n++] = c;
      CHARS = Arrays.copyOf (aChars, n);
      PAIRS = new int [aPairs.size ()];
      for (int i = 0; i < PAIRS.length; ++i)
        PAIRS[i] = Arrays.binarySearch (CHARS, aPairs.get (i));
    }

    private static int _getJavaKey (final int c)
    {
      return Character.toLowerCase (Character.toUpperCase (c));
    }

    /**
     * Add every conflicting pair as two consecutive entries: the pairs of one
     * Java equivalence class that are no case variants, then the case variants
     * in different Java classes.
     */
    private static void _collectPairs (@NonNull final IntArrayList aPairs)
    {
      final IntObjectMap <int []> aClasses = new IntObjectMap <> ();
      for (int c = 0; c <= Character.MAX_CODE_POINT; ++c)
      {
        final int nKey = _getJavaKey (c);
        if (nKey != c || aClasses.containsKey (c))
        {
          final int [] aOld = aClasses.get (nKey);
          if (aOld == null)
            aClasses.put (nKey, nKey == c ? new int [] { c } : new int [] { c, nKey });
          else
            if (!ArrayHelper.contains (aOld, c))
            {
              final int [] aNew = Arrays.copyOf (aOld, aOld.length + 1);
              aNew[aOld.length] = c;
              aClasses.put (nKey, aNew);
            }
        }
      }
      aClasses.forEach ( (nKey, aClass) -> {
        for (final int a : aClass)
          for (final int b : aClass)
            if (a < b && _getJavaKey (a) == _getJavaKey (b) && !isVariant (a, b))
            {
              aPairs.add (a);
              aPairs.add (b);
            }
      });
      for (int c = 0; c <= Character.MAX_CODE_POINT; ++c)
        for (final int v : getVariants (c))
          if (c < v && _getJavaKey (c) != _getJavaKey (v))
          {
            aPairs.add (c);
            aPairs.add (v);
          }
    }
  }

  /**
   * @param c1
   *        A code point.
   * @param c2
   *        Another code point.
   * @return <code>true</code> if <code>c2</code> is a case variant of
   *         <code>c1</code> (F&amp;O 3.1 section 5.6.2), not for
   *         <code>c1 == c2</code> without other variants.
   */
  static boolean isVariant (final int c1, final int c2)
  {
    return Arrays.binarySearch (getVariants (c1), c2) >= 0;
  }

  /**
   * Check whether the case-insensitive back-references of the Java translation
   * compare every pair of characters of an input as F&amp;O 3.1 section 5.6.2
   * says: true unless the input contains both characters of a pair on which
   * Java and the F&amp;O rule disagree (see {@link ConflictHolder}). A
   * back-reference compares two characters of the input, so on any other input
   * the Java result is exact. The first call computes the pairs (one pass over
   * all code points).
   *
   * @param sInput
   *        The input to be matched.
   * @return <code>true</code> if Java compares back-references exactly on it.
   */
  static boolean isJavaBackReferenceExact (@NonNull final String sInput)
  {
    final int [] aChars = ConflictHolder.CHARS;
    BitSet aPresent = null;
    for (int i = 0; i < sInput.length ();)
    {
      final int c = sInput.codePointAt (i);
      // Most characters are below the first conflicting one ('I')
      if (c >= aChars[0])
      {
        final int nIndex = Arrays.binarySearch (aChars, c);
        if (nIndex >= 0)
        {
          if (aPresent == null)
            aPresent = new BitSet (aChars.length);
          aPresent.set (nIndex);
        }
      }
      i += Character.charCount (c);
    }
    if (aPresent == null)
      return true;
    final int [] aPairs = ConflictHolder.PAIRS;
    for (int i = 0; i < aPairs.length; i += 2)
      if (aPresent.get (aPairs[i]) && aPresent.get (aPairs[i + 1]))
        return false;
    return true;
  }

  /**
   * @param c
   *        A code point.
   * @return All code points that match <code>c</code> case-insensitively,
   *         including <code>c</code> itself, in code point order; an empty
   *         array if there is no other one.
   */
  @NonNull
  static int [] getVariants (final int c)
  {
    final int [] ret = Holder.VARIANTS.get (c);
    return ret == null ? NONE : ret;
  }
}
