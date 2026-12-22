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

import java.util.ArrayDeque;
import java.util.function.UnaryOperator;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.base.string.StringHex;
import com.helger.phoxtrot.xpath.XPathException;

/**
 * A strict JSON (RFC 7159) parser for fn:parse-json, fn:json-doc and
 * fn:json-to-xml. Nesting is handled with an explicit stack, and strings are
 * decoded with the escape and fallback rules of F&amp;O 3.1 section 17.5.
 *
 * @author Philip Helger
 */
@NotThreadSafe
final class JsonParser
{
  /** Receives the parse events. */
  interface IHandler
  {
    void startObject ();

    /**
     * @param sKey
     *        The decoded key.
     * @param bEscaped
     *        <code>true</code> if the key contains JSON escape sequences
     *        (only with the escape option).
     */
    void key (@NonNull String sKey, boolean bEscaped);

    void endObject ();

    void startArray ();

    void endArray ();

    /**
     * @param sValue
     *        The decoded string.
     * @param bEscaped
     *        <code>true</code> if the string contains JSON escape sequences
     *        (only with the escape option).
     */
    void string (@NonNull String sValue, boolean bEscaped);

    /**
     * @param sLexical
     *        The number as written in the input.
     */
    void number (@NonNull String sLexical);

    void bool (boolean bValue);

    void nul ();
  }

  private final String m_sInput;
  private final boolean m_bEscape;
  private final UnaryOperator <String> m_aFallback;
  private int m_nPos;
  // Whether the last string token contained an escape sequence (escape option)
  private boolean m_bLastEscaped;

  /**
   * @param sInput
   *        The JSON text; a leading byte order mark is ignored.
   * @param bEscape
   *        The escape option.
   * @param aFallback
   *        The fallback function (called with the escape sequence of a
   *        character that is not a valid XML character), or <code>null</code>
   *        for the default (U+FFFD).
   */
  JsonParser (@NonNull final String sInput, final boolean bEscape, @Nullable final UnaryOperator <String> aFallback)
  {
    m_sInput = sInput;
    m_bEscape = bEscape;
    m_aFallback = aFallback;
    m_nPos = sInput.startsWith ("﻿") ? 1 : 0;
  }

  /**
   * @param sMessage
   *        What is wrong.
   * @return A FOJS0001 error that names the current offset in the input; the
   *         caller throws it.
   */
  @NonNull
  private XPathException _error (@NonNull final String sMessage)
  {
    return XPathException.of ("FOJS0001", "Invalid JSON at offset " + m_nPos + ": " + sMessage);
  }

  /** Advance over JSON whitespace (space, tab, line feed, carriage return). */
  private void _skipWhitespace ()
  {
    while (m_nPos < m_sInput.length ())
    {
      final char c = m_sInput.charAt (m_nPos);
      if (c == ' ' || c == '\t' || c == '\n' || c == '\r')
        m_nPos++;
      else
        break;
    }
  }

  /**
   * Skip whitespace and look at the next character without consuming it.
   *
   * @return The next non-whitespace character.
   * @throws XPathException
   *         FOJS0001 at the end of the input.
   */
  private char _peek ()
  {
    _skipWhitespace ();
    if (m_nPos >= m_sInput.length ())
      throw _error ("unexpected end of input");
    return m_sInput.charAt (m_nPos);
  }

  /**
   * Skip whitespace and consume the given character.
   *
   * @param c
   *        The required character.
   * @throws XPathException
   *         FOJS0001 if the next non-whitespace character is another one or
   *         the input ends.
   */
  private void _expect (final char c)
  {
    if (_peek () != c)
      throw _error ("expected '" + c + "'");
    m_nPos++;
  }

  /**
   * Consume a keyword at the current position, which must be written exactly
   * (case-sensitive). The characters after it are not checked here; trailing
   * garbage is found by the caller as an unexpected character.
   *
   * @param sLiteral
   *        <code>true</code>, <code>false</code> or <code>null</code>.
   * @throws XPathException
   *         FOJS0001 if the input does not continue with it.
   */
  private void _literal (@NonNull final String sLiteral)
  {
    if (!m_sInput.startsWith (sLiteral, m_nPos))
      throw _error ("invalid token");
    m_nPos += sLiteral.length ();
  }

  private static boolean _isDigit (final char c)
  {
    return c >= '0' && c <= '9';
  }

  /**
   * Consume a number per the RFC 7159 grammar: an optional minus, either a
   * single <code>0</code> or a digit sequence without leading zero, an
   * optional fraction with at least one digit and an optional exponent with at
   * least one digit. A leading zero followed by more digits ends the number
   * after the zero, so the rest is rejected by the caller.
   *
   * @return The number exactly as written.
   * @throws XPathException
   *         FOJS0001 if no digit follows the minus sign, the point or the
   *         exponent marker.
   */
  @NonNull
  private String _number ()
  {
    final int nStart = m_nPos;
    final String s = m_sInput;
    if (m_nPos < s.length () && s.charAt (m_nPos) == '-')
      m_nPos++;
    if (m_nPos >= s.length () || !_isDigit (s.charAt (m_nPos)))
      throw _error ("invalid number");
    if (s.charAt (m_nPos) == '0')
      m_nPos++;
    else
      while (m_nPos < s.length () && _isDigit (s.charAt (m_nPos)))
        m_nPos++;
    if (m_nPos < s.length () && s.charAt (m_nPos) == '.')
    {
      m_nPos++;
      if (m_nPos >= s.length () || !_isDigit (s.charAt (m_nPos)))
        throw _error ("invalid number");
      while (m_nPos < s.length () && _isDigit (s.charAt (m_nPos)))
        m_nPos++;
    }
    if (m_nPos < s.length () && (s.charAt (m_nPos) == 'e' || s.charAt (m_nPos) == 'E'))
    {
      m_nPos++;
      if (m_nPos < s.length () && (s.charAt (m_nPos) == '+' || s.charAt (m_nPos) == '-'))
        m_nPos++;
      if (m_nPos >= s.length () || !_isDigit (s.charAt (m_nPos)))
        throw _error ("invalid number");
      while (m_nPos < s.length () && _isDigit (s.charAt (m_nPos)))
        m_nPos++;
    }
    return s.substring (nStart, m_nPos);
  }

  /**
   * @param cp
   *        A code point.
   * @return <code>true</code> if it matches the XML 1.0 production
   *         <code>Char</code>: tab, line feed, carriage return, U+0020 to
   *         U+D7FF, U+E000 to U+FFFD or U+10000 to U+10FFFF.
   */
  static boolean isXmlChar (final int cp)
  {
    return cp == 0x9 ||
           cp == 0xA ||
           cp == 0xD ||
           (cp >= 0x20 && cp <= 0xD7FF) ||
           (cp >= 0xE000 && cp <= 0xFFFD) ||
           (cp >= 0x10000 && cp <= 0x10FFFF);
  }

  /**
   * Append <code>&#92;uXXXX</code> with four upper-case hex digits.
   *
   * @param aSB
   *        The target.
   * @param c
   *        A UTF-16 code unit (a supplementary character must be passed as its
   *        two surrogates).
   */
  private static void _appendHex (@NonNull final StringBuilder aSB, final int c)
  {
    StringHex.appendHexStringLeadingZero (aSB.append ("\\u"), c, 4, true);
  }

  /** Emit one decoded character with the escape/fallback rules. */
  private void _emit (@NonNull final StringBuilder aSB, final int cp, @Nullable final String sSeq)
  {
    if (m_bEscape)
    {
      switch (cp)
      {
        case '\\':
          aSB.append ("\\\\");
          return;
        case '\b':
          aSB.append ("\\b");
          return;
        case '\f':
          aSB.append ("\\f");
          return;
        case '\n':
          aSB.append ("\\n");
          return;
        case '\r':
          aSB.append ("\\r");
          return;
        case '\t':
          aSB.append ("\\t");
          return;
        default:
          if (cp < 0x20 || (cp >= 0x7F && cp <= 0x9F) || !isXmlChar (cp))
          {
            if (Character.isSupplementaryCodePoint (cp))
            {
              _appendHex (aSB, Character.highSurrogate (cp));
              _appendHex (aSB, Character.lowSurrogate (cp));
            }
            else
              _appendHex (aSB, cp);
          }
          else
            aSB.appendCodePoint (cp);
          return;
      }
    }
    if (isXmlChar (cp))
      aSB.appendCodePoint (cp);
    else
      if (m_aFallback == null)
        aSB.append ('�');
      else
      {
        String sEscape = sSeq;
        if (sEscape == null)
        {
          final StringBuilder aTmp = new StringBuilder ();
          _appendHex (aTmp, cp);
          sEscape = aTmp.toString ();
        }
        aSB.append (m_aFallback.apply (sEscape));
      }
  }

  /**
   * @param nStart
   *        The index of the first of four hex digits of a <code>&#92;u</code>
   *        escape.
   * @return Their value (0 to 0xFFFF), which may be a lone surrogate.
   * @throws XPathException
   *         FOJS0001 if the input ends before four characters or one of them
   *         is no hex digit.
   */
  private int _hex4 (final int nStart)
  {
    if (nStart + 4 > m_sInput.length ())
      throw _error ("truncated \\u escape");
    int ret = 0;
    for (int i = nStart; i < nStart + 4; ++i)
    {
      final int d = Character.digit (m_sInput.charAt (i), 16);
      if (d < 0)
        throw _error ("invalid \\u escape");
      ret = ret * 16 + d;
    }
    return ret;
  }

  /**
   * Find the end of the leading part of a string token that
   * {@link #_emit(StringBuilder, int, String)} would copy unchanged: no
   * quote, no backslash, no control character (an error), only XML
   * characters (a surrogate only as part of a pair), and with the escape
   * option no C1 control character (U+007F to U+009F), which it escapes.
   *
   * @param nStart
   *        The index of the first character after the opening quote.
   * @return The index of the first character that ends the part: the closing
   *         quote, a character that needs the per-character path, or the end
   *         of the input.
   */
  private int _getPlainEnd (final int nStart)
  {
    final String s = m_sInput;
    final int nLen = s.length ();
    int i = nStart;
    while (i < nLen)
    {
      final char c = s.charAt (i);
      if (c < 0x20 || c == '"' || c == '\\')
        return i;
      // Printable ASCII, the common case
      if (c < 0x7F)
      {
        i++;
        continue;
      }
      if (c <= 0x9F)
      {
        // C1 controls are XML characters, but the escape option escapes them
        if (m_bEscape)
          return i;
        i++;
        continue;
      }
      if (c < 0xD800 || (c >= 0xE000 && c <= 0xFFFD))
      {
        i++;
        continue;
      }
      // A surrogate pair is a supplementary character, always an XML character
      if (Character.isHighSurrogate (c) && i + 1 < nLen && Character.isLowSurrogate (s.charAt (i + 1)))
      {
        i += 2;
        continue;
      }
      // A lone surrogate, U+FFFE or U+FFFF: replaced, escaped or passed to
      // the fallback
      return i;
    }
    return i;
  }

  /**
   * Parse a string token. m_nPos is at the opening quote.
   * Sets m_bLastEscaped when the result contains a backslash escape.
   */
  @NonNull
  private String _string ()
  {
    m_nPos++;
    final String s = m_sInput;
    final int nPlainEnd = _getPlainEnd (m_nPos);
    // Fast path: a string that needs no decoding, replacement or escaping is
    // its text as written (it contains no backslash, so nothing is escaped)
    if (nPlainEnd < s.length () && s.charAt (nPlainEnd) == '"')
    {
      final String ret = s.substring (m_nPos, nPlainEnd);
      m_nPos = nPlainEnd + 1;
      m_bLastEscaped = false;
      return ret;
    }
    // The plain part is copied as it is; the rest character by character
    final StringBuilder aSB = new StringBuilder (nPlainEnd - m_nPos + 16);
    aSB.append (s, m_nPos, nPlainEnd);
    m_nPos = nPlainEnd;
    while (true)
    {
      if (m_nPos >= s.length ())
        throw _error ("unterminated string");
      final char c = s.charAt (m_nPos);
      if (c == '"')
      {
        m_nPos++;
        break;
      }
      if (c < 0x20)
        throw _error ("unescaped control character in string");
      if (c != '\\')
      {
        final int cp = s.codePointAt (m_nPos);
        m_nPos += Character.charCount (cp);
        _emit (aSB, cp, null);
        continue;
      }
      if (m_nPos + 1 >= s.length ())
        throw _error ("unterminated escape");
      final char cEsc = s.charAt (m_nPos + 1);
      int cp;
      int nLen = 2;
      switch (cEsc)
      {
        case '"':
          cp = '"';
          break;
        case '\\':
          cp = '\\';
          break;
        case '/':
          cp = '/';
          break;
        case 'b':
          cp = '\b';
          break;
        case 'f':
          cp = '\f';
          break;
        case 'n':
          cp = '\n';
          break;
        case 'r':
          cp = '\r';
          break;
        case 't':
          cp = '\t';
          break;
        case 'u':
        {
          cp = _hex4 (m_nPos + 2);
          nLen = 6;
          if (Character.isHighSurrogate ((char) cp) &&
              m_nPos + 12 <= s.length () &&
              s.charAt (m_nPos + 6) == '\\' &&
              s.charAt (m_nPos + 7) == 'u')
          {
            final int nLow = _hex4 (m_nPos + 8);
            if (Character.isLowSurrogate ((char) nLow))
            {
              cp = Character.toCodePoint ((char) cp, (char) nLow);
              nLen = 12;
            }
          }
          break;
        }
        default:
          throw _error ("invalid escape \\" + cEsc);
      }
      final String sSeq = s.substring (m_nPos, m_nPos + nLen);
      m_nPos += nLen;
      _emit (aSB, cp, sSeq);
    }
    final String ret = aSB.toString ();
    m_bLastEscaped = m_bEscape && ret.indexOf ('\\') >= 0;
    return ret;
  }

  /**
   * Parse the whole input.
   *
   * @param aHandler
   *        The event receiver.
   */
  void parse (@NonNull final IHandler aHandler)
  {
    // Container stack: true = object, false = array
    final ArrayDeque <Boolean> aStack = new ArrayDeque <> ();
    // State: expecting a value
    boolean bExpectValue = true;
    while (true)
    {
      if (bExpectValue)
      {
        final char c = _peek ();
        switch (c)
        {
          case '{':
            m_nPos++;
            aHandler.startObject ();
            if (_peek () == '}')
            {
              m_nPos++;
              aHandler.endObject ();
              bExpectValue = false;
            }
            else
            {
              aStack.push (Boolean.TRUE);
              if (_peek () != '"')
                throw _error ("expected an object key");
              final String sKey = _string ();
              aHandler.key (sKey, m_bLastEscaped);
              _expect (':');
            }
            continue;
          case '[':
            m_nPos++;
            aHandler.startArray ();
            if (_peek () == ']')
            {
              m_nPos++;
              aHandler.endArray ();
              bExpectValue = false;
            }
            else
              aStack.push (Boolean.FALSE);
            continue;
          case '"':
          {
            final String sValue = _string ();
            aHandler.string (sValue, m_bLastEscaped);
            break;
          }
          case 't':
            _literal ("true");
            aHandler.bool (true);
            break;
          case 'f':
            _literal ("false");
            aHandler.bool (false);
            break;
          case 'n':
            _literal ("null");
            aHandler.nul ();
            break;
          default:
            if (c == '-' || _isDigit (c))
              aHandler.number (_number ());
            else
              throw _error ("unexpected character '" + c + "'");
        }
        bExpectValue = false;
        continue;
      }
      // After a value
      if (aStack.isEmpty ())
      {
        _skipWhitespace ();
        if (m_nPos < m_sInput.length ())
          throw _error ("unexpected content after the JSON value");
        return;
      }
      final boolean bObject = aStack.peek ().booleanValue ();
      final char c = _peek ();
      if (c == ',')
      {
        m_nPos++;
        if (bObject)
        {
          if (_peek () != '"')
            throw _error ("expected an object key");
          final String sKey = _string ();
          aHandler.key (sKey, m_bLastEscaped);
          _expect (':');
        }
        bExpectValue = true;
      }
      else
        if (bObject && c == '}')
        {
          m_nPos++;
          aStack.pop ();
          aHandler.endObject ();
        }
        else
          if (!bObject && c == ']')
          {
            m_nPos++;
            aStack.pop ();
            aHandler.endArray ();
          }
          else
            throw _error ("unexpected character '" + c + "'");
    }
  }
}
