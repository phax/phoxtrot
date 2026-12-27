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
package com.helger.phoxtrot.xpath.fn;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.base.string.StringHelper;
import com.helger.collection.map.IntIntMap;
import com.helger.phoxtrot.xdm.XmlNames;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.value.DateTimeCalendar;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.phoxtrot.xpath.value.XdmDateTimeValue;

/**
 * The picture-string language of <code>fn:format-date</code>,
 * <code>fn:format-time</code> and <code>fn:format-dateTime</code> (F&amp;O 3.1
 * section 9.8): components, presentation and width modifiers, languages
 * (English plus German, French and Italian names and words), calendars (AD and
 * ISO; other known calendars fall back to AD with a "[Calendar: AD]" marker)
 * and the <code>$place</code> argument (Olson timezone names, DST included).
 *
 * @author Philip Helger
 */
@Immutable
public final class FormatDateTime
{
  private static final String COMPONENT_LETTERS = "YMDdFWwHhPmsfZzCE";
  /** Width modifiers are clamped to this, so a crafted picture cannot exhaust memory. */
  private static final int MAX_WIDTH = 1000;

  private static final Set <String> KNOWN_CALENDARS = Set.of ("AD",
                                                              "AH",
                                                              "AME",
                                                              "AM",
                                                              "AP",
                                                              "AS",
                                                              "BE",
                                                              "CB",
                                                              "CE",
                                                              "CL",
                                                              "CS",
                                                              "EE",
                                                              "FE",
                                                              "ISO",
                                                              "JE",
                                                              "KE",
                                                              "KY",
                                                              "ME",
                                                              "MS",
                                                              "NS",
                                                              "OS",
                                                              "RS",
                                                              "SE",
                                                              "SH",
                                                              "SS",
                                                              "TE",
                                                              "VE",
                                                              "VS");

  private static final String [] MONTHS_EN = { "January",
                                               "February",
                                               "March",
                                               "April",
                                               "May",
                                               "June",
                                               "July",
                                               "August",
                                               "September",
                                               "October",
                                               "November",
                                               "December" };
  private static final String [] DAYS_EN = { "Monday",
                                             "Tuesday",
                                             "Wednesday",
                                             "Thursday",
                                             "Friday",
                                             "Saturday",
                                             "Sunday" };
  private static final String [] MONTHS_DE = { "Januar",
                                               "Februar",
                                               "März",
                                               "April",
                                               "Mai",
                                               "Juni",
                                               "Juli",
                                               "August",
                                               "September",
                                               "Oktober",
                                               "November",
                                               "Dezember" };
  private static final String [] DAYS_DE = { "Montag",
                                             "Dienstag",
                                             "Mittwoch",
                                             "Donnerstag",
                                             "Freitag",
                                             "Samstag",
                                             "Sonntag" };
  private static final String [] MONTHS_FR = { "janvier",
                                               "février",
                                               "mars",
                                               "avril",
                                               "mai",
                                               "juin",
                                               "juillet",
                                               "août",
                                               "septembre",
                                               "octobre",
                                               "novembre",
                                               "décembre" };
  private static final String [] DAYS_FR = { "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche" };
  private static final String [] MONTHS_IT = { "gennaio",
                                               "febbraio",
                                               "marzo",
                                               "aprile",
                                               "maggio",
                                               "giugno",
                                               "luglio",
                                               "agosto",
                                               "settembre",
                                               "ottobre",
                                               "novembre",
                                               "dicembre" };
  private static final String [] DAYS_IT = { "lunedì",
                                             "martedì",
                                             "mercoledì",
                                             "giovedì",
                                             "venerdì",
                                             "sabato",
                                             "domenica" };

  private static final DateTimeFormatter ZONE_NAME_FORMATTER = DateTimeFormatter.ofPattern ("zzz", Locale.US);

  @PresentForCodeCoverage
  private static final FormatDateTime INSTANCE = new FormatDateTime ();

  /** The per-call decisions for $language, $calendar and $place. */
  @NotThreadSafe
  private static final class Options
  {
    private boolean m_bLangFallback;
    private String m_sCalPrefix = "";
    private boolean m_bUsedLang;
    // null = English
    private String m_sLang;
    // the zone abbreviation if a $place moved the value
    private String m_sZoneName;
  }

  /** A width modifier: 0 means unspecified. */
  @Immutable
  private record Width (String modifier, int min, int max)
  {}

  /** A parsed timezone digit pattern. */
  @Immutable
  private record TzPattern (int hourDigits, int minuteDigits, String separator, int zero)
  {}

  /** A parsed fractional-seconds pattern. */
  @NotThreadSafe
  private static final class FracPattern
  {
    private int m_nMandatory;
    private int m_nTotal;
    private int m_nZero = '0';
    private final IntIntMap m_aSeps = new IntIntMap ();
  }

  private FormatDateTime ()
  {}

  /**
   * @param sMsg
   *        What is wrong.
   * @return A FOFD1340 error (invalid picture or calendar); the caller throws
   *         it.
   */
  @NonNull
  private static XPathException _err (@NonNull final String sMsg)
  {
    return new XPathException ("FOFD1340", sMsg);
  }

  /**
   * Validate the $calendar argument (a lexical QName or Q{uri}local) and
   * return the "[Calendar: AD]" prefix for a calendar that is not implemented.
   */
  @NonNull
  private static String _calendarPrefix (@NonNull final String sCalendar)
  {
    final String sCal = sCalendar.strip ();
    boolean bNamespaced = false;
    String sLocal = sCal;
    if (sCal.startsWith ("Q{"))
    {
      final int i = sCal.indexOf ('}');
      if (i < 0)
        throw _err ("Invalid calendar name '" + sCalendar + "'");
      bNamespaced = i > 2;
      sLocal = sCal.substring (i + 1);
    }
    else
    {
      final int i = sCal.indexOf (':');
      if (i >= 0)
      {
        if (!XmlNames.isNCName (sCal.substring (0, i)))
          throw _err ("Invalid calendar name '" + sCalendar + "'");
        bNamespaced = true;
        sLocal = sCal.substring (i + 1);
      }
    }
    if (!XmlNames.isNCName (sLocal))
      throw _err ("Invalid calendar name '" + sCalendar + "'");
    if (bNamespaced)
      return "[Calendar: AD]";
    if (sLocal.equals ("AD") || sLocal.equals ("ISO"))
      return "";
    if (KNOWN_CALENDARS.contains (sLocal))
      return "[Calendar: AD]";
    throw _err ("Unknown calendar '" + sCalendar + "'");
  }

  /**
   * @param aOpts
   *        The options of the call.
   * @return The twelve month names in the language of the call: English
   *         without a native language, else German, French or Italian.
   */
  @NonNull
  private static String [] _monthNames (@NonNull final Options aOpts)
  {
    if (aOpts.m_sLang == null)
      return MONTHS_EN;
    switch (aOpts.m_sLang)
    {
      case "de":
        return MONTHS_DE;
      case "fr":
        return MONTHS_FR;
      default:
        return MONTHS_IT;
    }
  }

  /**
   * @param aOpts
   *        The options of the call.
   * @return The seven day names, Monday first, in the language of the call:
   *         English without a native language, else German, French or Italian.
   */
  @NonNull
  private static String [] _dayNames (@NonNull final Options aOpts)
  {
    if (aOpts.m_sLang == null)
      return DAYS_EN;
    switch (aOpts.m_sLang)
    {
      case "de":
        return DAYS_DE;
      case "fr":
        return DAYS_FR;
      default:
        return DAYS_IT;
    }
  }

  /**
   * @param s
   *        A width value.
   * @return Its value if it consists of one to nine ASCII digits, -1
   *         otherwise.
   */
  private static int _parsePositiveInt (@NonNull final String s)
  {
    if (s.isEmpty () || s.length () > 9)
      return -1;
    for (final char c : s.toCharArray ())
      if (c < '0' || c > '9')
        return -1;
    return Integer.parseInt (s);
  }

  /**
   * Separate the presentation modifier from an optional trailing ",min-max"
   * width modifier, split at the last comma: F&O 3.1 section 9.8.4.1 treats it
   * as introducing the width modifier, so a tail that is no width is FOFD1340
   * (go-xslt 9faeaf6).
   */
  @NonNull
  private static Width _splitWidth (@NonNull final String sRest)
  {
    final int k = sRest.lastIndexOf (',');
    if (k < 0)
      return new Width (sRest, 0, 0);
    final String sTail = sRest.substring (k + 1);
    final int nDash = sTail.indexOf ('-');
    final String [] aParts = nDash < 0 ? new String [] { sTail }
                                       : new String [] { sTail.substring (0, nDash), sTail.substring (nDash + 1) };
    final int [] aVals = new int [aParts.length];
    for (int i = 0; i < aParts.length; ++i)
    {
      final String p = aParts[i];
      if (p.equals ("*"))
        continue;
      final int n = _parsePositiveInt (p);
      if (n < 0)
        throw _err ("Invalid width modifier '" + sTail + "'");
      if (n == 0)
        throw _err ("Zero width modifier");
      aVals[i] = Math.min (n, MAX_WIDTH);
    }
    final int nMin = aVals[0];
    final int nMax = aVals.length == 2 ? aVals[1] : 0;
    if (nMin > 0 && nMax > 0 && nMin > nMax)
      throw _err ("Width modifier minimum " + nMin + " exceeds maximum " + nMax);
    return new Width (sRest.substring (0, k), nMin, nMax);
  }

  /**
   * @param s
   *        A string.
   * @param nMin
   *        The minimum length in code points.
   * @return The string padded with spaces on the right to that length.
   */
  @NonNull
  private static String _padRight (@NonNull final String s, final int nMin)
  {
    final int n = s.codePointCount (0, s.length ());
    return n < nMin ? s + " ".repeat (nMin - n) : s;
  }

  /**
   * @param s
   *        A presentation modifier.
   * @return <code>true</code> if it is not empty and consists of the ASCII
   *         digits <code>0</code> to <code>9</code> only.
   */
  private static boolean _isAsciiDigits (@NonNull final String s)
  {
    if (s.isEmpty ())
      return false;
    for (int i = 0; i < s.length (); i++)
    {
      final char c = s.charAt (i);
      if (c < '0' || c > '9')
        return false;
    }
    return true;
  }

  /**
   * @param s
   *        A presentation modifier.
   * @return The number of Unicode decimal digits in it.
   */
  private static int _countDigits (@NonNull final String s)
  {
    return (int) s.codePoints ().filter (FormatInteger::isDigit).count ();
  }

  /**
   * @param s
   *        A string.
   * @param c
   *        A character.
   * @return How often it occurs.
   */
  private static int _countChar (@NonNull final String s, final char c)
  {
    int ret = 0;
    for (final char x : s.toCharArray ())
      if (x == c)
        ret++;
    return ret;
  }

  /** @return <code>[min, max]</code>, max 0 = unbounded. */
  @NonNull
  private static int [] _effectiveWidths (final int nMandatory, final int nTotal, final int nWMin, final int nWMax)
  {
    int nMin = Math.max (nMandatory, nWMin);
    int nMax = 0;
    if (nTotal > 1)
      nMax = nTotal;
    if (nWMax > 0)
      nMax = nWMax;
    if (nMax > 0 && nMax < nMin)
      nMax = nMin;
    return new int [] { nMin, nMax };
  }

  /**
   * @param sName
   *        A month or day name or am/pm marker.
   * @param sMod
   *        The presentation modifier: <code>N</code> for upper case,
   *        <code>n</code> for lower case, <code>Nn</code> (and anything else)
   *        for title case.
   * @return The name in that case.
   */
  @NonNull
  private static String _applyNameModifier (@NonNull final String sName, @NonNull final String sMod)
  {
    if (sMod.startsWith ("Nn"))
      return FormatWords.titleCase (sName);
    if (sMod.startsWith ("N"))
      return sName.toUpperCase (Locale.ROOT);
    if (sMod.startsWith ("n"))
      return sName.toLowerCase (Locale.ROOT);
    return FormatWords.titleCase (sName);
  }

  /**
   * Present a component value per the presentation modifier (F&amp;O 3.1
   * sections 9.8.4.1 to 9.8.4.4). A second modifier <code>o</code> (ordinal)
   * is taken off; <code>t</code> and <code>c</code> are ignored, and so is
   * <code>a</code> after a digit or <code>#</code>. A maximum width below 10
   * on the year first reduces the value to that many low-order digits. Then: a
   * modifier containing <code>N</code> or <code>n</code> on a component with a
   * name gives the name in that case, shortened to the conventional three
   * letters (if the width range allows) or truncated if it exceeds the maximum
   * width, and for months and days padded with spaces to the minimum width;
   * <code>I</code>/<code>i</code> give Roman and <code>a</code>/<code>A</code>
   * alphabetic numbering for values above 0, padded with spaces;
   * <code>w</code>, <code>W</code> and <code>Ww</code> spell the number in
   * words. Anything else is a decimal digit pattern (default <code>1</code>; a
   * modifier that is no valid pattern and does not look like one falls back to
   * <code>1</code>): the number is padded with zeros to the minimum width,
   * only the year is cut to the maximum width, the digits are rendered in the
   * pattern's digit family and grouping, then the ordinal suffix and a minus
   * sign are added. Using names, words or ordinals marks the language as used,
   * for the "[Language: en]" fallback marker.
   *
   * @param cComp
   *        The component specifier.
   * @param nNum
   *        The numeric value.
   * @param sName
   *        The name of the value (month, day, am/pm), or <code>null</code>.
   * @param sModifier
   *        The presentation modifier without the width.
   * @param nWMin
   *        The minimum width, 0 if unspecified.
   * @param nWMax
   *        The maximum width, 0 if unspecified.
   * @param aOpts
   *        The options of the call; updated.
   * @return The presentation.
   * @throws XPathException
   *         FOFD1340 for a modifier that looks like a digit pattern but is not
   *         a valid one.
   */
  @NonNull
  private static String _presentNumberOrName (final char cComp,
                                              final long nNum,
                                              @Nullable final String sName,
                                              @NonNull final String sModifier,
                                              final int nWMin,
                                              final int nWMax,
                                              @NonNull final Options aOpts)
  {
    String sMod = sModifier;
    boolean bOrdinal = false;
    final int nLen = sMod.length ();
    if (nLen > 1)
    {
      final char cLast = sMod.charAt (nLen - 1);
      // F&O 3.1 section 9.8.4.1: the last character of a modifier of more than
      // one character is the second presentation modifier if it is one
      if (cLast == 'o')
      {
        bOrdinal = true;
        sMod = sMod.substring (0, nLen - 1);
      }
      else
        if (cLast == 't' || cLast == 'c' || cLast == 'a')
          sMod = sMod.substring (0, nLen - 1);
    }
    long nValue = nNum;
    // A maximum width on the year keeps its low-order digits whatever the
    // numbering
    if (cComp == 'Y' && nWMax > 0 && nWMax < 10)
    {
      long p = 1;
      for (int i = 0; i < nWMax; ++i)
        p *= 10;
      nValue %= p;
    }
    if ((sMod.indexOf ('N') >= 0 || sMod.indexOf ('n') >= 0) && sName != null)
    {
      aOpts.m_bUsedLang = true;
      String s = _applyNameModifier (sName, sMod);
      if (nWMax > 0 && s.codePointCount (0, s.length ()) > nWMax)
      {
        // A name that must be shortened takes its conventional three-letter
        // abbreviation when that fits the width, else it is truncated
        final int nCut = nWMin <= 3 && 3 <= nWMax ? 3 : nWMax;
        s = s.substring (0, s.offsetByCodePoints (0, nCut));
      }
      // Section 9.8.4.3: "If FN is shorter than the minimum width, then it is
      // padded by appending spaces to the end of the name." That section
      // covers the integer-valued components only, so of the named ones M
      // and F, not the am/pm marker P
      if (cComp == 'M' || cComp == 'F')
        s = _padRight (s, nWMin);
      return s;
    }
    if (sMod.equals ("I") || sMod.equals ("i"))
    {
      if (nValue > 0)
        return _padRight (FormatInteger.toRoman (nValue, sMod.equals ("I")), nWMin);
    }
    else
      if (sMod.equals ("a") || sMod.equals ("A"))
      {
        if (nValue > 0)
          return _padRight (FormatInteger.toAlphabetic (nValue, FormatInteger.getLatinAlphabet (sMod.equals ("A"))),
                            nWMin);
      }
      else
        if (sMod.equals ("w") || sMod.equals ("W") || sMod.equals ("Ww"))
        {
          aOpts.m_bUsedLang = true;
          return FormatWords.spell (nValue, sMod, bOrdinal, aOpts.m_sLang, "");
        }
    if (bOrdinal)
      aOpts.m_bUsedLang = true;
    if (sMod.isEmpty ())
      sMod = "1";
    FormatInteger.DigitPattern aDP = null;
    final int nMandatory;
    final int nDigitSigns;
    if (_isAsciiDigits (sMod))
    {
      // Fast path (go-xslt 3928a52): a picture of ASCII digits only ([D01],
      // [Y0001], the default "1") has a mandatory digit per character, the
      // ASCII digit family and no grouping separator, so the zero-padded number
      // is its rendering
      nMandatory = sMod.length ();
      nDigitSigns = sMod.length ();
    }
    else
    {
      aDP = FormatInteger.parseDigitPattern (sMod);
      if (aDP == null)
      {
        if (FormatInteger.isDigitPatternPicture (sMod) || sMod.indexOf ('#') >= 0)
          throw _err ("Invalid presentation modifier [" + cComp + sMod + "]");
        aDP = FormatInteger.parseDigitPattern ("1");
        sMod = "1";
      }
      nMandatory = aDP.getMandatory ();
      nDigitSigns = _countDigits (sMod) + _countChar (sMod, '#');
    }
    final int [] aW = _effectiveWidths (nMandatory, nDigitSigns, nWMin, nWMax);
    final boolean bNeg = nValue < 0;
    String s = Long.toString (Math.abs (nValue));
    // Only the year is cut to its low-order digits (section 9.8.4.4); for
    // every other component "The maximum width, if specified, is ignored"
    // (section 9.8.4.3)
    if (cComp == 'Y' && aW[1] > 0 && s.length () > aW[1])
      s = s.substring (s.length () - aW[1]);
    if (s.length () < aW[0])
      s = "0".repeat (aW[0] - s.length ()) + s;
    if (aDP != null)
      s = aDP.render (s);
    if (bOrdinal)
      s += FormatWords.getOrdinalSuffix (nValue);
    return bNeg ? "-" + s : s;
  }

  /**
   * Parse the digit pattern of a fractional seconds presentation modifier:
   * mandatory digits, optional <code>#</code> signs and grouping separators.
   *
   * @param sPattern
   *        The modifier.
   * @return The pattern, or <code>null</code> if it is not a valid one: no
   *         digit sign at all, a mandatory digit after an optional one, digits
   *         of different families, or a separator at either end, next to
   *         another separator or that is a letter or number.
   */
  @Nullable
  private static FracPattern _parseFracPattern (@NonNull final String sPattern)
  {
    final FracPattern ret = new FracPattern ();
    final int [] aCPs = StringHelper.getCodePoints (sPattern);
    int nFamZero = -1;
    boolean bSawOptional = false;
    boolean bLastWasSep = false;
    for (int i = 0; i < aCPs.length; ++i)
    {
      final int c = aCPs[i];
      if (c == '#')
      {
        bSawOptional = true;
        ret.m_nTotal++;
        bLastWasSep = false;
      }
      else
        if (FormatInteger.isDigit (c))
        {
          if (bSawOptional)
            return null;
          final int z = c - FormatInteger.getDigitValue (c);
          if (nFamZero < 0)
            nFamZero = z;
          else
            if (z != nFamZero)
              return null;
          ret.m_nMandatory++;
          ret.m_nTotal++;
          bLastWasSep = false;
        }
        else
        {
          if (i == 0 || i == aCPs.length - 1 || bLastWasSep || Character.isLetter (c) || FormatInteger.isNumber (c))
            return null;
          ret.m_aSeps.put (ret.m_nTotal, c);
          bLastWasSep = true;
        }
    }
    if (ret.m_nTotal == 0)
      return null;
    if (nFamZero >= 0)
      ret.m_nZero = nFamZero;
    return ret;
  }

  /**
   * Render the fractional seconds: the significant digits truncated to the
   * maximum width and zero-filled on the right to the minimum.
   */
  @NonNull
  private static String _formatFractional (@NonNull final BigDecimal aSecond,
                                           @NonNull final String sModifier,
                                           final int nWMin,
                                           final int nWMax)
  {
    String sMod = sModifier.isEmpty () ? "1" : sModifier;
    FracPattern aFP = _parseFracPattern (sMod);
    if (aFP == null)
    {
      if (FormatInteger.isDigitPatternPicture (sMod) || sMod.indexOf ('#') >= 0)
        throw _err ("Invalid presentation modifier [f" + sMod + "]");
      sMod = "1";
      aFP = _parseFracPattern (sMod);
    }
    final int [] aW = _effectiveWidths (aFP.m_nMandatory, aFP.m_nTotal, nWMin, nWMax);
    final BigDecimal aFrac = aSecond.subtract (aSecond.setScale (0, RoundingMode.FLOOR));
    String s = "";
    if (aFrac.signum () != 0)
    {
      final String sPlain = aFrac.toPlainString ();
      s = sPlain.substring (sPlain.indexOf ('.') + 1);
    }
    if (s.length () < 9)
      s = s + "0".repeat (9 - s.length ());
    if (aW[1] > 0 && s.length () > aW[1])
      s = s.substring (0, aW[1]);
    int nEnd = s.length ();
    while (nEnd > aW[0] && s.charAt (nEnd - 1) == '0')
      nEnd--;
    s = s.substring (0, nEnd);
    if (s.length () < aW[0])
      s = s + "0".repeat (aW[0] - s.length ());
    final int [] aDigits = StringHelper.getCodePoints (FormatInteger.mapDigitsToFamily (s, aFP.m_nZero));
    final StringBuilder aSB = new StringBuilder ();
    for (int i = 0; i < aDigits.length; ++i)
    {
      final int nSep = aFP.m_aSeps.get (i, -1);
      if (nSep >= 0 && i > 0)
        aSB.appendCodePoint (nSep);
      aSB.appendCodePoint (aDigits[i]);
    }
    return aSB.toString ();
  }

  /**
   * Split a timezone digit pattern into hour digits, minute digits, their
   * separator and the digit family; no digits at all means "00:00".
   */
  @NonNull
  private static TzPattern _parseTzPattern (@NonNull final String sMod)
  {
    int nH = 0;
    int nM = 0;
    int nZero = -1;
    boolean bInMinutes = false;
    final StringBuilder aSep = new StringBuilder ();
    for (final int c : StringHelper.getCodePoints (sMod))
    {
      if (FormatInteger.isDigit (c) || c == '#')
      {
        if (c != '#' && nZero < 0)
          nZero = c - FormatInteger.getDigitValue (c);
        if (bInMinutes)
          nM++;
        else
          nH++;
      }
      else
      {
        if (nH > 0)
          bInMinutes = true;
        if (bInMinutes && nM == 0)
          aSep.appendCodePoint (c);
      }
    }
    if (nH == 0)
      return new TzPattern (2, 2, ":", '0');
    return new TzPattern (nH, nM, nM > 0 ? aSep.toString () : "", nZero < 0 ? '0' : nZero);
  }

  /**
   * @param n
   *        A non-negative number.
   * @param nWidth
   *        The minimum number of digits.
   * @return The number in ASCII digits, padded with zeros on the left.
   */
  @NonNull
  private static String _pad (final int n, final int nWidth)
  {
    final String s = Integer.toString (n);
    return s.length () < nWidth ? "0".repeat (nWidth - s.length ()) + s : s;
  }

  /** Render [Z]/[z] per F&amp;O 3.1 section 9.8.4.6. */
  @NonNull
  private static String _formatTimezone (@NonNull final XdmDateTimeValue aValue,
                                         final char cComp,
                                         @NonNull final String sModifier,
                                         final int nWMax)
  {
    String sMod = sModifier;
    boolean bTraditional = false;
    if (sMod.length () > 1 && sMod.charAt (sMod.length () - 1) == 't')
    {
      bTraditional = true;
      sMod = sMod.substring (0, sMod.length () - 1);
    }
    final boolean bMilitary = sMod.equals ("Z");
    if (!aValue.hasTimezone ())
      return bMilitary ? "J" : "";
    int nOff = aValue.getTimezoneMinutes ();
    final String sSign = nOff < 0 ? "-" : "+";
    nOff = Math.abs (nOff);
    final int nHH = nOff / 60;
    final int nMM = nOff % 60;
    if (bMilitary)
    {
      if (nMM == 0 && nHH <= 12)
      {
        if (nHH == 0)
          return "Z";
        if (sSign.equals ("+"))
          return String.valueOf ((char) (nHH <= 9 ? 'A' + nHH - 1 : 'K' + nHH - 10));
        return String.valueOf ((char) ('N' + nHH - 1));
      }
      sMod = "00:00";
    }
    if (bTraditional && nOff == 0 && cComp == 'Z')
      return "Z";
    final TzPattern aTz = _parseTzPattern (sMod);
    int nHDigits = aTz.hourDigits ();
    int nMDigits = aTz.minuteDigits ();
    String sSep = aTz.separator ();
    final int nZero = aTz.zero ();
    if (sMod.isEmpty () && nWMax >= 1 && nWMax <= 4)
    {
      nHDigits = 2;
      nMDigits = 0;
      sSep = "";
    }
    String s;
    if (sSep.isEmpty () && nHDigits <= 2)
    {
      s = _pad (nHH, nHDigits);
      if (nMM != 0)
        s += ":" + _pad (nMM, 2);
    }
    else
      if (sSep.isEmpty ())
        s = _pad (nHH * 100 + nMM, nHDigits);
      else
        s = _pad (nHH, nHDigits) + sSep + _pad (nMM, nMDigits);
    s = sSign + FormatInteger.mapDigitsToFamily (s, nZero);
    return cComp == 'z' ? "GMT" + s : s;
  }

  /**
   * Format one variable marker (F&amp;O 3.1 section 9.8.4.1): check the
   * component specifier, split off the width modifier, take the value of the
   * component (year without sign, month, day, day in year, ISO day of week,
   * hour 0-23 or 1-12, am/pm, minute, second, fractional seconds, timezone,
   * era "AD"/"BC", calendar "Gregorian", ISO week of year, week of month) and
   * present it. Defaults where no modifier is given: <code>n</code> for the
   * day name and am/pm, <code>01</code> for minutes and seconds,
   * <code>1</code> otherwise. <code>[ZN]</code>/<code>[zN]</code> give the
   * zone abbreviation when a <code>$place</code> moved the value.
   *
   * @param aValue
   *        The value.
   * @param eType
   *        Its type, which restricts the components.
   * @param sMarker
   *        The marker without brackets and whitespace.
   * @param aOpts
   *        The options of the call; updated.
   * @return The formatted component.
   * @throws XPathException
   *         FOFD1340 for an empty marker, an unknown component, an invalid
   *         width or modifier, FOFD1350 for a time component on an xs:date or
   *         a date component on an xs:time.
   */
  @NonNull
  private static String _formatComponent (@NonNull final XdmDateTimeValue aValue,
                                          @NonNull final EAtomicType eType,
                                          @NonNull final String sMarker,
                                          @NonNull final Options aOpts)
  {
    if (sMarker.isEmpty ())
      throw _err ("Empty variable marker in date/time picture");
    final int nComp = sMarker.codePointAt (0);
    if (nComp > 0x7F || COMPONENT_LETTERS.indexOf (nComp) < 0)
      throw _err ("Unknown component specifier [" + new String (Character.toChars (nComp)) + "] in date/time picture");
    final char cComp = (char) nComp;
    if (eType == EAtomicType.DATE && "HhPmsf".indexOf (cComp) >= 0)
      throw new XPathException ("FOFD1350", "Component [" + cComp + "] is not available in an xs:date");
    if (eType == EAtomicType.TIME && "YMDdFWwE".indexOf (cComp) >= 0)
      throw new XPathException ("FOFD1350", "Component [" + cComp + "] is not available in an xs:time");
    final Width aWidth = _splitWidth (sMarker.substring (1));
    String sMod = aWidth.modifier ();
    final int nWMin = aWidth.min ();
    final int nWMax = aWidth.max ();

    long nNum = 0;
    String sName = null;
    switch (cComp)
    {
      case 'Y':
        nNum = Math.abs (aValue.getYear ());
        break;
      case 'M':
        nNum = aValue.getMonth ();
        sName = _monthNames (aOpts)[aValue.getMonth () - 1];
        break;
      case 'D':
        nNum = aValue.getDay ();
        break;
      case 'd':
        nNum = DateTimeCalendar.getDayOfYear (aValue.getYear (), aValue.getMonth (), aValue.getDay ());
        break;
      case 'F':
      {
        final int nDow = DateTimeCalendar.getIsoDayOfWeek (aValue.getEpochDay ());
        nNum = nDow;
        sName = _dayNames (aOpts)[nDow - 1];
        // F&O 3.1 section 9.8.4.1: the default presentation of F is n (a
        // lower-case name)
        if (sMod.isEmpty ())
          sMod = "n";
        break;
      }
      case 'H':
        nNum = aValue.getHour ();
        break;
      case 'h':
        nNum = aValue.getHour () % 12;
        if (nNum == 0)
          nNum = 12;
        break;
      case 'P':
        sName = aValue.getHour () >= 12 ? "pm" : "am";
        // The marker has no numeric value: a numbering token is not supported
        // and gives the default presentation n (F&O 3.1 section 9.8.4.1)
        if (sMod.indexOf ('N') < 0 && sMod.indexOf ('n') < 0)
          sMod = "n";
        break;
      case 'm':
        nNum = aValue.getMinute ();
        if (sMod.isEmpty ())
          sMod = "01";
        break;
      case 's':
        nNum = aValue.getSecond ().intValue ();
        if (sMod.isEmpty ())
          sMod = "01";
        break;
      case 'f':
        // A second presentation modifier (F&O 3.1 section 9.8.4.1) does not
        // change the digits of the fractional seconds
        if (sMod.length () > 1 && "atco".indexOf (sMod.charAt (sMod.length () - 1)) >= 0)
          sMod = sMod.substring (0, sMod.length () - 1);
        return _formatFractional (aValue.getSecond (), sMod, nWMin, nWMax);
      case 'Z':
      case 'z':
        if (sMod.equals ("N") && aOpts.m_sZoneName != null)
          return aOpts.m_sZoneName;
        return _formatTimezone (aValue, cComp, sMod, nWMax);
      case 'E':
        aOpts.m_bUsedLang = true;
        return aValue.getYear () < 0 ? "BC" : "AD";
      case 'C':
        aOpts.m_bUsedLang = true;
        return "Gregorian";
      case 'W':
        nNum = DateTimeCalendar.getIsoWeekOfYear (aValue.getYear (), aValue.getMonth (), aValue.getDay ());
        break;
      case 'w':
        nNum = DateTimeCalendar.getWeekOfMonth (aValue.getYear (), aValue.getMonth (), aValue.getDay ());
        break;
      default:
        break;
    }
    return _presentNumberOrName (cComp, nNum, sName, sMod, nWMin, nWMax, aOpts);
  }

  /**
   * @return <code>true</code> if every char of the string is between U+0021 and U+007E, none of
   *         which is whitespace or a space character.
   */
  private static boolean _isPrintableAscii (@NonNull final String s)
  {
    final int nLen = s.length ();
    for (int i = 0; i < nLen; ++i)
    {
      final char c = s.charAt (i);
      if (c <= ' ' || c >= 0x7f)
        return false;
    }
    return true;
  }

  /**
   * @param s
   *        The content of a variable marker.
   * @return It without any whitespace or space characters (F&amp;O 3.1 section
   *         9.8.4.1: whitespace inside a variable marker is ignored).
   */
  @NonNull
  private static String _stripWhitespace (@NonNull final String s)
  {
    // Optimisation: a marker of printable ASCII characters (the usual one) has no whitespace or
    // space character and is used as it is
    if (_isPrintableAscii (s))
      return s;
    final StringBuilder aSB = new StringBuilder ();
    for (final int c : StringHelper.getCodePoints (s))
      if (!Character.isWhitespace (c) && !Character.isSpaceChar (c))
        aSB.appendCodePoint (c);
    return aSB.toString ();
  }

  /**
   * Process the picture string: the calendar prefix of the options first, then
   * literal text as it is, <code>[[</code> and <code>]]</code> as single
   * brackets, and every <code>[...]</code> marker through
   * {@link #_formatComponent(XdmDateTimeValue, EAtomicType, String, Options)}.
   * A lone <code>]</code> is FOFD1340 (F&amp;O 3.1 section 9.8.4.1: a bracket in a
   * literal substring must be doubled). If the language fell back to
   * English and some name, word or ordinal was used, the result starts with
   * "[Language: en]".
   *
   * @param aValue
   *        The value.
   * @param eType
   *        Its type.
   * @param sPicture
   *        The picture string.
   * @param aOpts
   *        The options of the call.
   * @return The formatted string.
   * @throws XPathException
   *         FOFD1340 for an unclosed <code>[</code>, a lone <code>]</code> or an invalid marker,
   *         FOFD1350 for a component the type does not have.
   */
  @NonNull
  private static String _formatPicture (@NonNull final XdmDateTimeValue aValue,
                                        @NonNull final EAtomicType eType,
                                        @NonNull final String sPicture,
                                        @NonNull final Options aOpts)
  {
    final StringBuilder aSB = new StringBuilder (aOpts.m_sCalPrefix);
    final int nLen = sPicture.length ();
    int i = 0;
    while (i < nLen)
    {
      final char c = sPicture.charAt (i);
      if (c == '[')
      {
        if (i + 1 < nLen && sPicture.charAt (i + 1) == '[')
        {
          aSB.append ('[');
          i += 2;
          continue;
        }
        final int j = sPicture.indexOf (']', i + 1);
        if (j < 0)
          throw _err ("Unclosed '[' in date/time picture '" + sPicture + "'");
        final String sMarker = _stripWhitespace (sPicture.substring (i + 1, j));
        aSB.append (_formatComponent (aValue, eType, sMarker, aOpts));
        i = j + 1;
      }
      else
        if (c == ']')
        {
          if (i + 1 < nLen && sPicture.charAt (i + 1) == ']')
          {
            aSB.append (']');
            i += 2;
            continue;
          }
          throw _err ("A ']' in a literal substring must be doubled in date/time picture '" + sPicture + "'");
        }
        else
        {
          aSB.append (c);
          i++;
        }
    }
    if (aOpts.m_bLangFallback && aOpts.m_bUsedLang)
      return "[Language: en]" + aSB.toString ();
    return aSB.toString ();
  }

  /**
   * Format a date/time value.
   *
   * @param aValue
   *        The value.
   * @param eType
   *        Its type (xs:date and xs:time restrict the components, FOFD1350).
   * @param sPicture
   *        The picture string.
   * @param sLanguage
   *        Language or <code>null</code> (English). German, French and Italian
   *        are supported natively; another language falls back to English and
   *        says so with a "[Language: en]" prefix.
   * @param sCalendar
   *        Calendar or <code>null</code> (AD).
   * @param sPlace
   *        Place or <code>null</code>: an Olson timezone name (Region/City)
   *        moves a value with timezone into that zone, DST included, and makes
   *        [ZN] show the zone's abbreviation.
   * @return The formatted string.
   * @throws XPathException
   *         FOFD1340 for an invalid picture or calendar, FOFD1350 for a
   *         component the type does not have.
   */
  @NonNull
  public static String format (@NonNull final XdmDateTimeValue aValue,
                               @NonNull final EAtomicType eType,
                               @NonNull final String sPicture,
                               @Nullable final String sLanguage,
                               @Nullable final String sCalendar,
                               @Nullable final String sPlace)
  {
    final Options aOpts = new Options ();
    if (sLanguage != null)
    {
      final String sLang = sLanguage.strip ().toLowerCase (Locale.ROOT);
      aOpts.m_sLang = FormatWords.getNativeLanguage (sLang);
      if (aOpts.m_sLang == null)
        aOpts.m_bLangFallback = !sLang.isEmpty () && !sLang.equals ("en") && !sLang.startsWith ("en-");
    }
    if (sCalendar != null)
      aOpts.m_sCalPrefix = _calendarPrefix (sCalendar);
    XdmDateTimeValue aEffective = aValue;
    if (sPlace != null && aValue.hasTimezone () && sPlace.indexOf ('/') >= 0)
    {
      try
      {
        final ZoneId aZone = ZoneId.of (sPlace.strip ());
        final BigDecimal aEpoch = aValue.getEpochSeconds (0);
        final long nEpochSec = aEpoch.setScale (0, RoundingMode.FLOOR).longValueExact ();
        final Instant aInstant = Instant.ofEpochSecond (nEpochSec);
        final int nOffsetMinutes = aZone.getRules ().getOffset (aInstant).getTotalSeconds () / 60;
        if (Math.abs (nOffsetMinutes) <= XdmDateTimeValue.MAX_TIMEZONE_MINUTES)
        {
          aEffective = XdmDateTimeValue.ofEpochSeconds (aEpoch, Integer.valueOf (nOffsetMinutes));
          final String sAbbrev = ZONE_NAME_FORMATTER.format (ZonedDateTime.ofInstant (aInstant, aZone));
          if (!sAbbrev.isEmpty () &&
              !sAbbrev.startsWith ("GMT+") &&
              !sAbbrev.startsWith ("GMT-") &&
              !sAbbrev.startsWith ("UTC+") &&
              !sAbbrev.startsWith ("UTC-") &&
              sAbbrev.charAt (0) != '+' &&
              sAbbrev.charAt (0) != '-')
            aOpts.m_sZoneName = sAbbrev;
        }
      }
      catch (final DateTimeException | ArithmeticException ex)
      {
        // Unknown place or instant out of range: format without moving
      }
    }
    return _formatPicture (aEffective, eType, sPicture, aOpts);
  }
}
