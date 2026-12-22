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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.function.UnaryOperator;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests for the string tokens of {@link JsonParser}: a string
 * without escapes and without characters that need replacement or escaping is
 * taken as written (suggestion S77), which must give the same result as the
 * per-character path in every option combination.
 *
 * @author Philip Helger
 */
public final class JsonParserPropertyTest
{
  /**
   * Pieces of string content: plain ASCII, C1 controls (escaped with the
   * escape option), the edges of the XML character ranges, a byte order mark,
   * surrogate pairs and lone surrogates, raw control characters and quotes
   * (errors or early ends), and escape sequences.
   */
  private static final String [] PIECES = { "a",
                                            "Z",
                                            " ",
                                            "~",
                                            "\u007f",
                                            "\u0080",
                                            "\u0085",
                                            "\u009f",
                                            "\u00a0",
                                            "\u00e9",
                                            "\ud7ff",
                                            "\ue000",
                                            "\ufeff",
                                            "\ufffd",
                                            "\ufffe",
                                            "\uffff",
                                            "\ud83d\ude00",
                                            "\udbff\udfff",
                                            "\ud800",
                                            "\udc00",
                                            "\u0001",
                                            "\t",
                                            "\"",
                                            "\\\"",
                                            "\\\\",
                                            "\\/",
                                            "\\n",
                                            "\\t",
                                            "\\u0000",
                                            "\\u001f",
                                            "\\u007F",
                                            "\\uD800",
                                            "\\uDC00",
                                            "\\uD83D\\uDE00",
                                            "\\uFFFE" };

  /** Up to 12 pieces, mostly plain ones */
  private static final IGenerator <String> CONTENTS = Generators.lists (Generators.oneOf (Generators.of ("abc",
                                                                                                         "x y",
                                                                                                         "\u00e9t\u00e9",
                                                                                                         "\ud83d\ude00"),
                                                                                          Generators.of (PIECES)),
                                                                        0,
                                                                        12)
                                                                 .map (x -> String.join ("", x));

  /** The JSON texts a content is tested in: as a value, as a key, twice in an array. */
  private static final String [] TEMPLATES = { "\"#\"", "{\"#\":1}", "[\"#\",\"#\"]" };

  /** Records the strings and keys a parse reports, with their escaped flag. */
  @NotThreadSafe
  private static final class Recorder implements JsonParser.IHandler
  {
    private final boolean m_bStripFirst;
    private final ICommonsList <String> m_aEvents = new CommonsArrayList <> ();

    Recorder (final boolean bStripFirst)
    {
      m_bStripFirst = bStripFirst;
    }

    @NonNull
    private String _text (@NonNull final String s)
    {
      if (!m_bStripFirst)
        return s;
      // The forced form starts every string with an escaped 'A'
      assertTrue (s, s.startsWith ("A"));
      return s.substring (1);
    }

    public void startObject ()
    {
      m_aEvents.add ("{");
    }

    public void key (@NonNull final String sKey, final boolean bEscaped)
    {
      m_aEvents.add ("key " + bEscaped + " " + _text (sKey));
    }

    public void endObject ()
    {
      m_aEvents.add ("}");
    }

    public void startArray ()
    {
      m_aEvents.add ("[");
    }

    public void endArray ()
    {
      m_aEvents.add ("]");
    }

    public void string (@NonNull final String sValue, final boolean bEscaped)
    {
      m_aEvents.add ("string " + bEscaped + " " + _text (sValue));
    }

    public void number (@NonNull final String sLexical)
    {
      m_aEvents.add (sLexical);
    }

    public void bool (final boolean bValue)
    {
      m_aEvents.add (Boolean.toString (bValue));
    }

    public void nul ()
    {
      m_aEvents.add ("null");
    }
  }

  /**
   * @return The events of the parse, or the error code if it failed (the
   *         error offsets of the two forms differ).
   */
  @NonNull
  private static String _parse (@NonNull final String sJson,
                                final boolean bEscape,
                                @Nullable final UnaryOperator <String> aFallback,
                                final boolean bStripFirst)
  {
    final Recorder aRecorder = new Recorder (bStripFirst);
    try
    {
      new JsonParser (sJson, bEscape, aFallback).parse (aRecorder);
    }
    catch (final XPathException ex)
    {
      return "error " + ex.getCode ();
    }
    return String.join ("|", aRecorder.m_aEvents);
  }

  /**
   * A string token gives the same events (value, escaped flag, errors) as the
   * same token that starts with the escape sequence of 'A', which the parser
   * decodes character by character from the start, with every option
   * combination: defaults, a fallback function, the escape option.
   */
  @Test
  public void testPlainStringsMatchPerCharacterPath ()
  {
    new PropertyChecker ().setTries (3000).forAll (CONTENTS, Generators.ints (0, 2), (sContent, aMode) -> {
      final int nMode = aMode.intValue ();
      final boolean bEscape = nMode == 2;
      final UnaryOperator <String> aFallback = nMode == 1 ? x -> "[" + x + "]" : null;
      for (final String sTemplate : TEMPLATES)
      {
        final String sPlain = sTemplate.replace ("#", sContent);
        final String sForced = sTemplate.replace ("#", "\\u0041" + sContent);
        assertEquals (sPlain + " (mode " + nMode + ")",
                      _parse (sForced, bEscape, aFallback, true),
                      _parse (sPlain, bEscape, aFallback, false));
      }
    });
  }
}
