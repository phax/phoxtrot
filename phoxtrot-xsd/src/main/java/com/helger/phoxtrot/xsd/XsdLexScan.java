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

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.base.state.ETriState;
import com.helger.phoxtrot.xpath.ops.XsdLexical;
import com.helger.phoxtrot.xpath.value.DateTimeCalendar;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.phoxtrot.xpath.value.XdmDateTimeValue;

/**
 * Hand-written lexical scanners for the hot datatypes (go-xslt
 * <code>lexscan.go</code> plus the hexBinary and base64Binary scanners of
 * <code>simpletype.go</code>). Each accepts exactly the language of the regular
 * expression it stands for and costs a character loop instead of a regular
 * expression run, which matters for a base64Binary value of tens of megabytes.
 *
 * @author Philip Helger
 */
@Immutable
final class XsdLexScan
{
  /**
   * The base64 characters (A-Z, a-z, 0-9, '+' and '/') by their ASCII code. A
   * table lookup instead of range comparisons, whose branches are mispredicted
   * on (random) base64 data all the time.
   */
  private static final boolean [] BASE64_CHARS = new boolean [128];

  static
  {
    for (char c = 'A'; c <= 'Z'; c++)
      BASE64_CHARS[c] = true;
    for (char c = 'a'; c <= 'z'; c++)
      BASE64_CHARS[c] = true;
    for (char c = '0'; c <= '9'; c++)
      BASE64_CHARS[c] = true;
    BASE64_CHARS['+'] = true;
    BASE64_CHARS['/'] = true;
  }

  @PresentForCodeCoverage
  private static final XsdLexScan INSTANCE = new XsdLexScan ();

  private XsdLexScan ()
  {}

  private static boolean _isDigit (final char c)
  {
    return c >= '0' && c <= '9';
  }

  /**
   * @param sValue
   *        The value.
   * @return <code>true</code> for <code>[+-]?[0-9]+</code>.
   */
  static boolean isIntegerLex (@NonNull final String sValue)
  {
    final int nLen = sValue.length ();
    int i = 0;
    if (i < nLen && (sValue.charAt (i) == '+' || sValue.charAt (i) == '-'))
      i++;
    if (i == nLen)
      return false;
    for (; i < nLen; i++)
      if (!_isDigit (sValue.charAt (i)))
        return false;
    return true;
  }

  /**
   * @param sValue
   *        The value.
   * @return <code>true</code> for the xs:decimal lexical space
   *         <code>[+-]?([0-9]+\.?[0-9]*|\.[0-9]+)</code>.
   */
  static boolean isDecimalLex (@NonNull final String sValue)
  {
    final int nLen = sValue.length ();
    int i = 0;
    if (i < nLen && (sValue.charAt (i) == '+' || sValue.charAt (i) == '-'))
      i++;
    int nIntDigits = 0;
    while (i < nLen && _isDigit (sValue.charAt (i)))
    {
      i++;
      nIntDigits++;
    }
    int nFracDigits = 0;
    if (i < nLen && sValue.charAt (i) == '.')
    {
      i++;
      while (i < nLen && _isDigit (sValue.charAt (i)))
      {
        i++;
        nFracDigits++;
      }
    }
    return i == nLen && (nIntDigits > 0 || nFracDigits > 0);
  }

  /**
   * An all-ASCII value is decided here (the ASCII part of NameStartChar minus
   * ':' is <code>[A-Za-z_]</code>, NameChar adds <code>[-.0-9]</code>), anything
   * else is left to the full production.
   *
   * @param sValue
   *        The value.
   * @return <code>true</code> for the NCName production.
   */
  static boolean isNCNameLex (@NonNull final String sValue)
  {
    final int nLen = sValue.length ();
    if (nLen == 0)
      return false;
    for (int i = 0; i < nLen; i++)
    {
      final char c = sValue.charAt (i);
      if (c >= 0x80)
        return XsdLexical.isNCName (sValue);
      if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_')
        continue;
      if (i > 0 && (_isDigit (c) || c == '-' || c == '.'))
        continue;
      // An ASCII character no NCName may hold at this position; a later
      // non-ASCII one cannot make the value match
      return false;
    }
    return true;
  }

  /**
   * @param sValue
   *        The value.
   * @return <code>true</code> for <code>([0-9A-Fa-f]{2})*</code>: an even
   *         number of hex digits, no whitespace.
   */
  static boolean isHexBinaryLex (@NonNull final String sValue)
  {
    final int nLen = sValue.length ();
    if (nLen % 2 != 0)
      return false;
    for (int i = 0; i < nLen; i++)
    {
      final char c = sValue.charAt (i);
      if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')))
        return false;
    }
    return true;
  }

  private static boolean _isBase64Char (final char c)
  {
    return c < BASE64_CHARS.length && BASE64_CHARS[c];
  }

  /**
   * The XSD Part 2 grammar: base64 characters in groups of four with optional
   * single spaces between characters, where only the final group may be padded
   * ("=" needs a B16 character before it, "==" a B04 character before that).
   *
   * @param sValue
   *        The (collapsed) value.
   * @return <code>true</code> for the xs:base64Binary lexical space.
   */
  static boolean isBase64BinaryLex (@NonNull final String sValue)
  {
    final int nLen = sValue.length ();
    // The leading run of base64 characters (usually all but the padding) in a
    // tight loop
    int nRun = 0;
    while (nRun < nLen && _isBase64Char (sValue.charAt (nRun)))
      nRun++;
    // Base64 characters and '=' seen, spaces excluded
    int n = nRun;
    // '=' seen so far; nothing but '=' may follow the first
    int nPad = 0;
    // The last base64 character, the one before any padding
    char cLast = nRun > 0 ? sValue.charAt (nRun - 1) : 0;
    for (int i = nRun; i < nLen; i++)
    {
      final char c = sValue.charAt (i);
      if (_isBase64Char (c))
      {
        if (nPad > 0)
          return false;
        cLast = c;
      }
      else
        if (c == ' ')
        {
          // A single space between characters; none leading, trailing or
          // doubled
          if (i == 0 || i == nLen - 1 || sValue.charAt (i - 1) == ' ')
            return false;
          continue;
        }
        else
          if (c == '=')
            nPad++;
          else
            return false;
      n++;
    }
    if (n % 4 != 0)
      return false;
    switch (nPad)
    {
      case 0:
        return true;
      case 1:
        return "AEIMQUYcgkosw048".indexOf (cLast) >= 0;
      case 2:
        return "AQgw".indexOf (cLast) >= 0;
      default:
        return false;
    }
  }

  /**
   * @return The value of the two ASCII digits at <code>i</code> and
   *         <code>i + 1</code>, which must exist, or -1 if one of them is no
   *         ASCII digit.
   */
  private static int _twoDigits (@NonNull final String s, final int i)
  {
    final char c1 = s.charAt (i);
    final char c2 = s.charAt (i + 1);
    if (!_isDigit (c1) || !_isDigit (c2))
      return -1;
    return (c1 - '0') * 10 + (c2 - '0');
  }

  /**
   * The timezone that ends a date/time lexical: nothing, <code>Z</code> or
   * <code>(+|-)hh:mm</code> with at most 14:00 (Datatypes 1.1
   * <code>timezoneFrag</code>).
   *
   * @param s
   *        The lexical.
   * @param nPos
   *        Where the timezone starts.
   * @return {@link ETriState#TRUE} for a valid timezone (or none),
   *         {@link ETriState#FALSE} for one of the right shape that is out of
   *         range, {@link ETriState#UNDEFINED} for any other rest.
   */
  @NonNull
  private static ETriState _timezoneAtEnd (@NonNull final String s, final int nPos)
  {
    final int nRest = s.length () - nPos;
    if (nRest == 0)
      return ETriState.TRUE;
    if (nRest == 1)
      return s.charAt (nPos) == 'Z' ? ETriState.TRUE : ETriState.UNDEFINED;
    if (nRest != 6)
      return ETriState.UNDEFINED;
    final char cSign = s.charAt (nPos);
    if ((cSign != '+' && cSign != '-') || s.charAt (nPos + 3) != ':')
      return ETriState.UNDEFINED;
    final int nHour = _twoDigits (s, nPos + 1);
    final int nMinute = _twoDigits (s, nPos + 4);
    if (nHour < 0 || nMinute < 0)
      return ETriState.UNDEFINED;
    return ETriState.valueOf (nMinute <= 59 && nHour * 60 + nMinute <= XdmDateTimeValue.MAX_TIMEZONE_MINUTES);
  }

  /**
   * Decide the common xs:date and xs:dateTime lexical forms in place (go-xslt
   * <code>dateLexicalFast</code>, extended by timezone offsets and fractional
   * seconds): a year of exactly four digits without sign, then for xs:date
   * <code>-MM-DD</code>, for xs:dateTime <code>-MM-DDThh:mm:ss</code> with an
   * optional fraction, each followed by no timezone, <code>Z</code> or
   * <code>(+|-)hh:mm</code>. The verdict is the one of the cast
   * ({@link XdmDateTimeValue#parse}): the month 1 to 12, the day in the month
   * (proleptic Gregorian, year 0000 a leap year), minute and second below 60,
   * the hour below 24 or <code>24:00:00</code> with a zero fraction, the
   * timezone at most 14:00. The XSD 1.0 rule against year 0000 is checked by
   * the caller before. Anything else (a sign, a longer year, white space,
   * another type) is left to the general path.
   *
   * @param ePrim
   *        The built-in primitive of the value.
   * @param s
   *        The whitespace-normalised value.
   * @return {@link ETriState#TRUE} if the value is valid,
   *         {@link ETriState#FALSE} if it is invalid and
   *         {@link ETriState#UNDEFINED} if the general path must decide.
   */
  @NonNull
  static ETriState getDateLexFast (@NonNull final EAtomicType ePrim, @NonNull final String s)
  {
    if (ePrim != EAtomicType.DATE && ePrim != EAtomicType.DATE_TIME)
      return ETriState.UNDEFINED;
    final int nLen = s.length ();
    if (nLen < 10 || s.charAt (4) != '-' || s.charAt (7) != '-')
      return ETriState.UNDEFINED;
    final int nCentury = _twoDigits (s, 0);
    final int nYearInCentury = _twoDigits (s, 2);
    final int nMonth = _twoDigits (s, 5);
    final int nDay = _twoDigits (s, 8);
    if (nCentury < 0 || nYearInCentury < 0 || nMonth < 0 || nDay < 0)
      return ETriState.UNDEFINED;
    final boolean bDateOK = nMonth >= 1 &&
                            nMonth <= 12 &&
                            nDay >= 1 &&
                            nDay <= DateTimeCalendar.getDaysInMonth (nCentury * 100 + nYearInCentury, nMonth);
    if (ePrim == EAtomicType.DATE)
    {
      final ETriState eTimezone = _timezoneAtEnd (s, 10);
      if (!eTimezone.isDefined ())
        return ETriState.UNDEFINED;
      return ETriState.valueOf (bDateOK && eTimezone.isTrue ());
    }
    if (nLen < 19 || s.charAt (10) != 'T' || s.charAt (13) != ':' || s.charAt (16) != ':')
      return ETriState.UNDEFINED;
    final int nHour = _twoDigits (s, 11);
    final int nMinute = _twoDigits (s, 14);
    final int nSecond = _twoDigits (s, 17);
    if (nHour < 0 || nMinute < 0 || nSecond < 0)
      return ETriState.UNDEFINED;
    int nPos = 19;
    boolean bZeroFraction = true;
    if (nPos < nLen && s.charAt (nPos) == '.')
    {
      nPos++;
      final int nFractionStart = nPos;
      while (nPos < nLen && _isDigit (s.charAt (nPos)))
      {
        if (s.charAt (nPos) != '0')
          bZeroFraction = false;
        nPos++;
      }
      // A dot without digits is left to the general path
      if (nPos == nFractionStart)
        return ETriState.UNDEFINED;
    }
    final ETriState eTimezone = _timezoneAtEnd (s, nPos);
    if (!eTimezone.isDefined ())
      return ETriState.UNDEFINED;
    // Two digits of seconds are below 60 with any fraction
    final boolean bTimeOK = nMinute <= 59 &&
                            nSecond <= 59 &&
                            (nHour < 24 || (nHour == 24 && nMinute == 0 && nSecond == 0 && bZeroFraction));
    return ETriState.valueOf (bDateOK && bTimeOK && eTimezone.isTrue ());
  }
}
