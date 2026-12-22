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
package com.helger.phoxtrot.xslt.instr;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.collation.CollationRegistry;
import com.helger.phoxtrot.xpath.collation.ICollation;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTestHelper;
import com.helger.phoxtrot.xslt.XsltTransformRequest;
import com.helger.unittest.property.ChoiceSequence;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests for xsl:sort ({@link SortKeyDef}, XSLT 3.0 section 13)
 * against sorting in Java: the sort is stable in both directions, numbers
 * compare as doubles with NaN equal to itself and less than any other number,
 * and strings under the Unicode codepoint collation compare by code points.
 * The comparison decided once per column of one kind of values gives the
 * order of the generic comparison.
 *
 * @author Philip Helger
 */
public final class SortKeyDefPropertyTest
{
  /** One item to sort: its position in the source, its number and string values */
  private record Item (int pos, @NonNull String number, @NonNull String string)
  {}

  /** The lexical forms of the numbers and the double that fn:number gives for them */
  private static final Map <String, Double> NUMBERS = Map.ofEntries (Map.entry ("1", Double.valueOf (1)),
                                                                     Map.entry ("-1", Double.valueOf (-1)),
                                                                     Map.entry ("0", Double.valueOf (0)),
                                                                     Map.entry ("-0", Double.valueOf (-0.0)),
                                                                     Map.entry ("2.5", Double.valueOf (2.5)),
                                                                     Map.entry ("10", Double.valueOf (10)),
                                                                     Map.entry ("1e2", Double.valueOf (100)),
                                                                     Map.entry (" 3 ", Double.valueOf (3)),
                                                                     Map.entry ("INF", Double.valueOf (Double.POSITIVE_INFINITY)),
                                                                     Map.entry ("-INF", Double.valueOf (Double.NEGATIVE_INFINITY)),
                                                                     Map.entry ("NaN", Double.valueOf (Double.NaN)),
                                                                     Map.entry ("abc", Double.valueOf (Double.NaN)));

  private static final IGenerator <String> STRINGS = Generators.lists (Generators.of ("a",
                                                                                      "B",
                                                                                      "1",
                                                                                      " ",
                                                                                      "\u00e4",
                                                                                      "\uff21",
                                                                                      "\ud83d\ude00",
                                                                                      "\ud800\udc00"),
                                                                       0,
                                                                       3)
                                                               .map (l -> String.join ("", l));

  private static final IGenerator <List <Item>> ITEMS = Generators.lists (Generators.of (NUMBERS.keySet ()
                                                                                                .toArray (new String [0]))
                                                                                    .flatMap (n -> STRINGS.map (s -> new Item (0,
                                                                                                                               n,
                                                                                                                               s))),
                                                                          0,
                                                                          12)
                                                                  .map (l -> {
                                                                    final List <Item> ret = new ArrayList <> ();
                                                                    for (int i = 0; i < l.size (); ++i)
                                                                      ret.add (new Item (i, l.get (i).number (), l.get (i).string ()));
                                                                    return ret;
                                                                  });

  private static final Comparator <Item> BY_NUMBER = (a, b) -> _compareNumbers (NUMBERS.get (a.number ()).doubleValue (),
                                                                                NUMBERS.get (b.number ()).doubleValue ());
  private static final Comparator <Item> BY_STRING = (a, b) -> _compareCodepoints (a.string (), b.string ());

  /** Strings whose UTF-16 order differs from their code point order, equal ones and case variants */
  private static final String [] KEY_STRINGS = { "", "a", "A", "b", "ab", "\u00e4", "\uff21", "\ud83d\ude00", "\ud800\udc00" };
  private static final double [] KEY_DOUBLES = { Double.NaN, 0.0, -0.0, 1.0, -1.5, 2.5, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY };
  private static final long [] KEY_LONGS = { 0, 1, -1, 7, Long.MAX_VALUE, Long.MIN_VALUE };
  /** The collations of a column: the codepoint collation (null), case-blind HTML ASCII and UCA */
  private static final String [] COLLATIONS = { null,
                                                "http://www.w3.org/2005/xpath-functions/collation/html-ascii-case-insensitive",
                                                CollationRegistry.UCA_URI + "?lang=en" };

  private static final XsltExecutable ASCENDING = _compile ("ascending");
  private static final XsltExecutable DESCENDING = _compile ("descending");

  private static int _compareNumbers (final double d1, final double d2)
  {
    // NaN is equal to NaN and less than any other value; -0 equals 0
    if (Double.isNaN (d1))
      return Double.isNaN (d2) ? 0 : -1;
    if (Double.isNaN (d2))
      return 1;
    return d1 < d2 ? -1 : d1 > d2 ? 1 : 0;
  }

  private static int _compareCodepoints (@NonNull final String s1, @NonNull final String s2)
  {
    final int [] a1 = s1.codePoints ().toArray ();
    final int [] a2 = s2.codePoints ().toArray ();
    for (int i = 0; i < a1.length && i < a2.length; ++i)
      if (a1[i] != a2[i])
        return Integer.compare (a1[i], a2[i]);
    return Integer.compare (a1.length, a2.length);
  }

  @NonNull
  private static XsltExecutable _compile (@NonNull final String sOrder)
  {
    final String sCodepoint = "http://www.w3.org/2005/xpath-functions/collation/codepoint";
    return XsltCompiler.compile (XsltTestHelper.SHEET +
                                 "<xsl:output method='text'/>" +
                                 "<xsl:template match='/'>" +
                                 "<xsl:for-each select='r/i'><xsl:sort select='@n' data-type='number' order='" +
                                 sOrder +
                                 "'/><xsl:value-of select='@p'/>,</xsl:for-each>|" +
                                 "<xsl:for-each select='r/i'><xsl:sort select='string(@s)' collation='" +
                                 sCodepoint +
                                 "' order='" +
                                 sOrder +
                                 "'/><xsl:sort select='number(@n)' order='" +
                                 sOrder +
                                 "'/><xsl:value-of select='@p'/>,</xsl:for-each>|" +
                                 "<xsl:value-of select=\"sort(r/i, '" +
                                 sCodepoint +
                                 "', function ($i) { string($i/@s) }) ! string(@p)\" separator=','/>" +
                                 "</xsl:template>" +
                                 XsltTestHelper.END,
                                 new XsltCompileOptions ());
  }

  @NonNull
  private static String _source (@NonNull final List <Item> aItems)
  {
    final StringBuilder aSB = new StringBuilder ("<r>");
    for (final Item aItem : aItems)
      aSB.append ("<i p='").append (aItem.pos ()).append ("' n='").append (aItem.number ()).append ("' s='").append (aItem.string ()).append ("'/>");
    return aSB.append ("</r>").toString ();
  }

  @NonNull
  private static String _positions (@NonNull final List <Item> aItems, @NonNull final Comparator <Item> aComparator, @NonNull final String sEnd)
  {
    final List <Item> aSorted = new ArrayList <> (aItems);
    aSorted.sort (aComparator);
    final StringBuilder aSB = new StringBuilder ();
    for (final Item aItem : aSorted)
    {
      if (aSB.length () > 0 && sEnd.isEmpty ())
        aSB.append (',');
      aSB.append (aItem.pos ()).append (sEnd);
    }
    return aSB.toString ();
  }

  /**
   * Sorting by a number, by a string and a number, and with fn:sort by a
   * string gives the order of a stable sort in Java with the comparison rules
   * of the specification, ascending and descending.
   */
  @Test
  public void testSortMatchesJava ()
  {
    new PropertyChecker ().setTries (2000).forAll (ITEMS, Generators.booleans (), (aItems, aDescending) -> {
      final boolean bDescending = aDescending.booleanValue ();
      final Comparator <Item> aByNumber = bDescending ? BY_NUMBER.reversed () : BY_NUMBER;
      final Comparator <Item> aByStringAndNumber = bDescending ? BY_STRING.thenComparing (BY_NUMBER).reversed ()
                                                               : BY_STRING.thenComparing (BY_NUMBER);
      final String sExpected = _positions (aItems, aByNumber, ",") +
                               "|" +
                               _positions (aItems, aByStringAndNumber, ",") +
                               "|" +
                               _positions (aItems, BY_STRING, "");
      final String sSource = _source (aItems);
      final String sResult = (bDescending ? DESCENDING : ASCENDING).transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                                                                   .principalSerialized ();
      assertEquals (sSource, sExpected, sResult);
    });
  }

  /**
   * Draw one key value of a column of the given profile: 0 strings, 1 doubles, 2 integers (also beyond a long),
   * 3 numbers of all types, 4 anything (strings, untyped values, tokens and numbers, so that two values may not be
   * comparable). About every sixth value is the empty key.
   */
  private static XdmAtomic _drawValue (@NonNull final ChoiceSequence aChoices, final int nProfile)
  {
    if (aChoices.draw (5) == 0)
      return null;
    final int nKind;
    if (nProfile <= 2)
      nKind = nProfile;
    else
      nKind = nProfile == 3 ? 1 + (int) aChoices.draw (2) : (int) aChoices.draw (5);
    switch (nKind)
    {
      case 0:
        return XdmAtomic.string (KEY_STRINGS[(int) aChoices.draw (KEY_STRINGS.length - 1)]);
      case 1:
        return XdmAtomic.dbl (KEY_DOUBLES[(int) aChoices.draw (KEY_DOUBLES.length - 1)]);
      case 2:
        if (aChoices.draw (4) == 0)
          return XdmAtomic.integer (BigInteger.valueOf (Long.MAX_VALUE).add (BigInteger.valueOf (aChoices.draw (2))));
        return XdmAtomic.integer (KEY_LONGS[(int) aChoices.draw (KEY_LONGS.length - 1)]);
      case 3:
        return aChoices.draw (1) == 0 ? XdmAtomic.decimal (new BigDecimal ("1.5")) : XdmAtomic.flt (0.5f);
      case 4:
        return XdmAtomic.of (EAtomicType.UNTYPED_ATOMIC, KEY_STRINGS[(int) aChoices.draw (KEY_STRINGS.length - 1)]);
      default:
        return XdmAtomic.of (EAtomicType.TOKEN, "a");
    }
  }

  /** The result of a sort: the positions in order, or the error code */
  @NonNull
  private static String _sortOrError (@NonNull final XdmAtomic [] aValues,
                                      final int nItems,
                                      final SortKeyDef.@NonNull Settings [] aSettings,
                                      @NonNull final DynamicContext aCtx,
                                      final boolean bSpecialise)
  {
    try
    {
      final StringBuilder aSB = new StringBuilder ();
      for (final Integer aIdx : SortKeyDef.getSortOrder (aValues, nItems, aSettings, aCtx, bSpecialise))
        aSB.append (aIdx.intValue ()).append (',');
      return aSB.toString ();
    }
    catch (final XPathException ex)
    {
      return ex.getCode ();
    }
  }

  /**
   * The comparison decided once per column (strings under the codepoint collation, doubles, integers) gives the order
   * of the generic comparison, for one to three keys, ascending or descending, with empty keys, NaN, -0, equal values
   * (stability), other collations and case orders, and for mixed columns also the same error.
   */
  @Test
  public void testSpecialisedColumnsMatchGeneric ()
  {
    final DynamicContext aCtx = new DynamicContext (new StaticContext ());
    final long nBefore = SortKeyDef.getSpecialisedColumnCount ();
    new PropertyChecker ().setTries (3000).forAll (aChoices -> {
      final int nKeys = 1 + (int) aChoices.draw (2);
      final int nItems = (int) aChoices.draw (24);
      final SortKeyDef.Settings [] aSettings = new SortKeyDef.Settings [nKeys];
      final int [] aProfiles = new int [nKeys];
      for (int k = 0; k < nKeys; ++k)
      {
        aProfiles[k] = (int) aChoices.draw (4);
        final String sCollation = COLLATIONS[aChoices.draw (3) == 0 ? 1 + (int) aChoices.draw (1) : 0];
        final ICollation aCollation = sCollation == null ? null : CollationRegistry.getCollation (sCollation);
        final int nCaseOrder = aChoices.draw (4) == 0 ? (aChoices.draw (1) == 0 ? 1 : -1) : 0;
        aSettings[k] = new SortKeyDef.Settings (aChoices.draw (1) == 1, null, nCaseOrder, aCollation);
      }
      final XdmAtomic [] aValues = new XdmAtomic [nItems * nKeys];
      for (int i = 0; i < nItems; ++i)
        for (int k = 0; k < nKeys; ++k)
          aValues[i * nKeys + k] = _drawValue (aChoices, aProfiles[k]);
      return new Object [] { aValues, Integer.valueOf (nItems), aSettings };
    }, aCase -> {
      final XdmAtomic [] aValues = (XdmAtomic []) aCase[0];
      final int nItems = ((Integer) aCase[1]).intValue ();
      final SortKeyDef.Settings [] aSettings = (SortKeyDef.Settings []) aCase[2];
      assertEquals (_sortOrError (aValues, nItems, aSettings, aCtx, false),
                    _sortOrError (aValues, nItems, aSettings, aCtx, true));
    });
    assertTrue (SortKeyDef.getSpecialisedColumnCount () > nBefore);
  }

  /** A sort by a string key and a number key with equal values keeps the input order of equal items. */
  @Test
  public void testSpecialisedColumnsAreStable ()
  {
    final DynamicContext aCtx = new DynamicContext (new StaticContext ());
    final XdmAtomic [] aValues = { XdmAtomic.string ("b"),
                                   XdmAtomic.dbl (1),
                                   XdmAtomic.string ("a"),
                                   XdmAtomic.dbl (2),
                                   XdmAtomic.string ("b"),
                                   XdmAtomic.dbl (1),
                                   null,
                                   XdmAtomic.dbl (Double.NaN),
                                   XdmAtomic.string ("a"),
                                   XdmAtomic.dbl (-0.0),
                                   XdmAtomic.string ("a"),
                                   XdmAtomic.dbl (0.0) };
    final SortKeyDef.Settings aAscending = new SortKeyDef.Settings (false, null, 0, null);
    final SortKeyDef.Settings aDescending = new SortKeyDef.Settings (true, null, 0, null);
    assertArrayEquals (new Integer [] { Integer.valueOf (3), Integer.valueOf (4), Integer.valueOf (5), Integer.valueOf (1), Integer.valueOf (0), Integer.valueOf (2) },
                       SortKeyDef.getSortOrder (aValues, 6, new SortKeyDef.Settings [] { aAscending, aAscending }, aCtx, true));
    assertArrayEquals (new Integer [] { Integer.valueOf (0), Integer.valueOf (2), Integer.valueOf (4), Integer.valueOf (5), Integer.valueOf (1), Integer.valueOf (3) },
                       SortKeyDef.getSortOrder (aValues, 6, new SortKeyDef.Settings [] { aDescending, aAscending }, aCtx, true));
  }
}
