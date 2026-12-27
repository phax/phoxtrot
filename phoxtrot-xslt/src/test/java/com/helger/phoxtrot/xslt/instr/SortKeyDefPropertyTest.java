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

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTestHelper;
import com.helger.phoxtrot.xslt.XsltTransformRequest;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests for xsl:sort ({@link SortKeyDef}, XSLT 3.0 section 13)
 * against sorting in Java: the sort is stable in both directions, numbers
 * compare as doubles with NaN equal to itself and less than any other number,
 * and strings under the Unicode codepoint collation compare by code points.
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
  /** A number of a kind (dec, dbl or flt) at a position */
  private record TypedNumber (int pos, @NonNull String type, @NonNull String value)
  {}

  /** Lexical forms of numbers, several of which are equal as xs:double or xs:float but not as xs:decimal */
  private static final String [] MIXED_NUMBERS = { "0.1",
                                                   "0.3",
                                                   "0.30000000000000004",
                                                   "563.7857142857143",
                                                   "563.7857142857142857",
                                                   "1",
                                                   "-0",
                                                   "16777216",
                                                   "16777217",
                                                   "9007199254740992",
                                                   "9007199254740993" };

  private static final IGenerator <List <TypedNumber>> TYPED_NUMBERS = Generators.lists (Generators.of (MIXED_NUMBERS)
                                                                                                  .flatMap (v -> Generators.of ("dec",
                                                                                                                                "dec",
                                                                                                                                "dbl",
                                                                                                                                "flt")
                                                                                                                           .map (t -> new TypedNumber (0,
                                                                                                                                                       t,
                                                                                                                                                       v))),
                                                                                         0,
                                                                                         10)
                                                                                 .map (l -> {
                                                                                   final List <TypedNumber> ret = new ArrayList <> ();
                                                                                   for (int i = 0; i < l.size (); ++i)
                                                                                     ret.add (new TypedNumber (i, l.get (i).type (), l.get (i).value ()));
                                                                                   return ret;
                                                                                 });

  private static final XsltExecutable MIXED = XsltCompiler.compile (XsltTestHelper.SHEET +
                                                                    "<xsl:output method='text'/>" +
                                                                    "<xsl:template match='/'>" +
                                                                    "<xsl:for-each select='r/i'><xsl:sort select=\"if (@t = 'dbl') then xs:double(@v) else if (@t = 'flt') then xs:float(@v) else xs:decimal(@v)\"/>" +
                                                                    "<xsl:value-of select='@p'/>,</xsl:for-each>|" +
                                                                    "<xsl:merge><xsl:merge-source select='r/i' sort-before-merge='yes'>" +
                                                                    "<xsl:merge-key select=\"if (@t = 'dbl') then xs:double(@v) else if (@t = 'flt') then xs:float(@v) else xs:decimal(@v)\"/>" +
                                                                    "</xsl:merge-source><xsl:merge-action>[<xsl:value-of select='current-merge-group()/@p' separator=','/>]</xsl:merge-action></xsl:merge>" +
                                                                    "</xsl:template>" +
                                                                    XsltTestHelper.END,
                                                                    new XsltCompileOptions ());

  /** @return The number as xs:double: a float exactly, a decimal rounded once. */
  private static double _getAsDouble (@NonNull final TypedNumber a)
  {
    return switch (a.type ())
    {
      case "dbl" -> Double.parseDouble (a.value ());
      case "flt" -> Float.parseFloat (a.value ());
      default -> new BigDecimal (a.value ()).doubleValue ();
    };
  }

  /** @return The number as xs:float, a decimal rounded once (no xs:double among the values). */
  private static float _getAsFloat (@NonNull final TypedNumber a)
  {
    return a.type ().equals ("flt") ? Float.parseFloat (a.value ()) : new BigDecimal (a.value ()).floatValue ();
  }

  /**
   * The comparison of XSLT 3.0 section 13.1.2 in Java: all values as xs:double if there is one, else as xs:float if
   * there is one, else as decimals by their exact values.
   */
  @NonNull
  private static Comparator <TypedNumber> _getMixedComparator (@NonNull final List <TypedNumber> aItems)
  {
    final boolean bDouble = aItems.stream ().anyMatch (x -> x.type ().equals ("dbl"));
    final boolean bFloat = aItems.stream ().anyMatch (x -> x.type ().equals ("flt"));
    if (bDouble)
      return (a, b) -> _compareNumbers (_getAsDouble (a), _getAsDouble (b));
    if (bFloat)
      return (a, b) -> _compareNumbers (_getAsFloat (a), _getAsFloat (b));
    return (a, b) -> new BigDecimal (a.value ()).compareTo (new BigDecimal (b.value ()));
  }

  /**
   * Numbers of several kinds in one sort key or merge key: xsl:sort and xsl:merge give the order and the groups of a
   * stable sort in Java that compares all values as the most specific type they can all be promoted to.
   */
  @Test
  public void testMixedNumbersMatchJava ()
  {
    new PropertyChecker ().setTries (1000).forAll (TYPED_NUMBERS, aItems -> {
      final Comparator <TypedNumber> aComparator = _getMixedComparator (aItems);
      final List <TypedNumber> aSorted = new ArrayList <> (aItems);
      aSorted.sort (aComparator);
      final StringBuilder aExpected = new StringBuilder ();
      for (final TypedNumber aItem : aSorted)
        aExpected.append (aItem.pos ()).append (',');
      aExpected.append ('|');
      for (int i = 0; i < aSorted.size (); ++i)
      {
        aExpected.append (i == 0 || aComparator.compare (aSorted.get (i - 1), aSorted.get (i)) != 0 ? (i == 0 ? "[" : "][") : ",");
        aExpected.append (aSorted.get (i).pos ());
      }
      if (!aSorted.isEmpty ())
        aExpected.append (']');
      final StringBuilder aSource = new StringBuilder ("<r>");
      for (final TypedNumber aItem : aItems)
        aSource.append ("<i p='").append (aItem.pos ()).append ("' t='").append (aItem.type ()).append ("' v='").append (aItem.value ()).append ("'/>");
      aSource.append ("</r>");
      final String sResult = MIXED.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (aSource.toString ())))
                                  .principalSerialized ();
      assertEquals (aSource.toString (), aExpected.toString (), sResult);
    });
  }
}
