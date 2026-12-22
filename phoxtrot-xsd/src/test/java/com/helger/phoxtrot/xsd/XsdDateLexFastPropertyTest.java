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
package com.helger.phoxtrot.xsd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.base.state.ETriState;
import com.helger.base.string.StringHelper;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Differential properties of the xs:date and xs:dateTime fast path ({@link XsdLexScan#getDateLexFast}):
 * every value it decides gets the verdict of the cast it replaces, and
 * {@link XsdSimpleTypeValidator#checkPrimitiveLexical} gives every value the verdict of the cast plus
 * the XSD 1.0 rule against year 0000. The values are generated around the edges: months 0 and 13,
 * days 0 and 29 to 32 in every month, leap years (0000, 1900, 2000, 2024, 2100), 24:00:00 with and
 * without fraction, minutes and seconds 59 and 60, timezones up to and beyond 14:00.
 *
 * @author Philip Helger
 */
public final class XsdDateLexFastPropertyTest
{
  private static final String [] YEARS = { "0000",
                                           "0001",
                                           "0004",
                                           "0100",
                                           "0400",
                                           "1900",
                                           "1972",
                                           "2000",
                                           "2023",
                                           "2024",
                                           "2100",
                                           "9999" };
  private static final String [] HOURS = { "00", "01", "12", "23", "24", "25", "99" };
  private static final String [] MINUTES = { "00", "01", "59", "60", "99" };
  private static final String [] SECONDS = { "00", "30", "59", "60", "99" };
  private static final String [] FRACTIONS = { "", "", ".0", ".000", ".5", ".05", ".999999999999", "." };
  private static final String [] TIMEZONES = { "",
                                               "",
                                               "Z",
                                               "+00:00",
                                               "-00:00",
                                               "+14:00",
                                               "-14:00",
                                               "+14:01",
                                               "-14:01",
                                               "+13:59",
                                               "-05:60",
                                               "+15:00",
                                               "+99:99",
                                               "z",
                                               "+1:00",
                                               "+01:0",
                                               "+0100",
                                               " " };
  /** Shapes left to the general path, and broken ones. */
  private static final String [] OTHER_FORMS = { "",
                                                 "2024",
                                                 "2024-04-1",
                                                 " 2024-04-16",
                                                 "-2024-04-16",
                                                 "-0000-01-01",
                                                 "02024-04-16",
                                                 "12024-04-16",
                                                 "2024/04/16",
                                                 "2024-04-16T",
                                                 "2024-04-16T09:30",
                                                 "2024-04-16t09:30:00",
                                                 "2024-04-16T09.30.00",
                                                 "2024-0a-16",
                                                 "20a4-04-16",
                                                 "2024-04-16T09:30:00.5.5" };
  private static final String NOISE = "0129-T:Z+. ";

  @NonNull
  private static String _pad2 (@NonNull final Integer aValue)
  {
    return StringHelper.getLeadingZero (aValue.intValue (), 2);
  }

  /** @return The verdict of the general path: the cast of the XPath layer. */
  private static boolean _isValidByCast (@NonNull final EAtomicType ePrim, @NonNull final String s)
  {
    return XsdValueCompare.castOrNull (s, ePrim) != null;
  }

  private static boolean _isValidLexical (@NonNull final EAtomicType ePrim,
                                          @NonNull final String s,
                                          @NonNull final EXsdVersion eVersion)
  {
    try
    {
      XsdSimpleTypeValidator.checkPrimitiveLexical (ePrim, s, eVersion);
      return true;
    }
    catch (final XsdInvalidException ex)
    {
      return false;
    }
  }

  /**
   * The differential check of one value against the general path, for xs:date and xs:dateTime under
   * both versions.
   *
   * @return <code>true</code> if the fast path decided the value for one of the two types.
   */
  private static boolean _checkValue (@NonNull final String s)
  {
    boolean bDecided = false;
    for (final EAtomicType ePrim : new EAtomicType [] { EAtomicType.DATE, EAtomicType.DATE_TIME })
    {
      final boolean bCast = _isValidByCast (ePrim, s);
      final ETriState eFast = XsdLexScan.getDateLexFast (ePrim, s);
      if (eFast.isDefined ())
      {
        bDecided = true;
        assertEquals (ePrim + " '" + s + "'", Boolean.valueOf (bCast), Boolean.valueOf (eFast.isTrue ()));
      }
      // The whole lexical check: the cast, and in 1.0 no year 0000
      final boolean bYearZero = s.startsWith ("0000") || s.startsWith ("-0000");
      assertEquals (ePrim + " '" + s + "' 1.1",
                    Boolean.valueOf (bCast),
                    Boolean.valueOf (_isValidLexical (ePrim, s, EXsdVersion.V11)));
      assertEquals (ePrim + " '" + s + "' 1.0",
                    Boolean.valueOf (bCast && !bYearZero),
                    Boolean.valueOf (_isValidLexical (ePrim, s, EXsdVersion.V10)));
    }
    return bDecided;
  }

  /**
   * Dates and date-times built from edge values of every field: the fast path decides each form it
   * covers as the cast does, and covers the plain forms.
   */
  @Test
  public void testEdgeValuesMatchCast ()
  {
    final IGenerator <String> aDates = Generators.of (YEARS)
                                                 .flatMap (sYear -> Generators.ints (0, 13)
                                                                              .flatMap (aMonth -> Generators.ints (0, 32)
                                                                                                            .map (aDay -> sYear +
                                                                                                                          "-" +
                                                                                                                          _pad2 (aMonth) +
                                                                                                                          "-" +
                                                                                                                          _pad2 (aDay))));
    final IGenerator <String> aTimes = Generators.of (HOURS)
                                                 .flatMap (sHour -> Generators.of (MINUTES)
                                                                              .flatMap (sMinute -> Generators.of (SECONDS)
                                                                                                             .flatMap (sSecond -> Generators.of (FRACTIONS)
                                                                                                                                            .map (sFraction -> "T" +
                                                                                                                                                               sHour +
                                                                                                                                                               ":" +
                                                                                                                                                               sMinute +
                                                                                                                                                               ":" +
                                                                                                                                                               sSecond +
                                                                                                                                                               sFraction))));
    final AtomicInteger aDecided = new AtomicInteger ();
    new PropertyChecker ().setTries (20000)
                          .forAll (aDates,
                                   aTimes,
                                   Generators.of (TIMEZONES),
                                   Generators.booleans (),
                                   (sDate, sTime, sTimezone, aWithTime) -> {
                                     final String s = sDate + (aWithTime.booleanValue () ? sTime : "") + sTimezone;
                                     if (_checkValue (s))
                                       aDecided.incrementAndGet ();
                                   });
    assertTrue ("the fast path decided too few values: " + aDecided.get (), aDecided.get () > 10000);
  }

  /** Every month and day of a leap year, a common year and year 0000, as dates and at 24:00:00. */
  @Test
  public void testEveryDay ()
  {
    for (final String sYear : new String [] { "0000", "1900", "2000", "2023", "2024" })
      for (int nMonth = 0; nMonth <= 13; nMonth++)
        for (int nDay = 0; nDay <= 32; nDay++)
        {
          final String sDate = sYear + "-" + _pad2 (Integer.valueOf (nMonth)) + "-" + _pad2 (Integer.valueOf (nDay));
          for (final String s : new String [] { sDate,
                                                sDate + "Z",
                                                sDate + "-14:00",
                                                sDate + "T24:00:00",
                                                sDate + "T24:00:01",
                                                sDate + "T24:00:00.000+14:00",
                                                sDate + "T23:59:59.9-14:01" })
            assertTrue (s, _checkValue (s));
        }
  }

  /** Forms the fast path leaves to the general path, and random strings of date characters. */
  @Test
  public void testOtherFormsMatchCast ()
  {
    for (final String s : OTHER_FORMS)
    {
      _checkValue (s);
      _checkValue (s + "Z");
    }
    new PropertyChecker ().setTries (5000).forAll (Generators.strings (NOISE, 0, 26), s -> {
      _checkValue (s);
      // The same characters after a plain date, so that the time part is mostly what varies
      _checkValue ("2024-02-29" + s);
    });
  }
}
