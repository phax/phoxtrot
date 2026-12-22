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
package com.helger.phoxtrot.xpath.serialize;

import static org.junit.Assert.assertEquals;

import java.util.HashSet;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

import com.helger.base.string.StringHex;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmMap;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.unittest.property.ChoiceSequence;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests for {@link JsonWriter}: JSON strings written in runs against the form that
 * escapes every code point on its own, and the duplicate name check of small and large objects.
 *
 * @author Philip Helger
 */
public final class JsonWriterPropertyTest
{
  /**
   * Code points of every escape class: the escaped ASCII characters, the other C0 and C1 controls,
   * printable ASCII, characters ISO-8859-1 can and US-ASCII cannot encode, characters neither can
   * encode, LINE SEPARATOR, surrogate code points without their pair, a supplementary character,
   * and characters a character map or normalisation changes.
   */
  private static final int [] CODE_POINTS = { '"',
                                              '\\',
                                              '/',
                                              '\b',
                                              '\f',
                                              '\n',
                                              '\r',
                                              '\t',
                                              0x0,
                                              0x1,
                                              0x1F,
                                              ' ',
                                              'a',
                                              'z',
                                              '~',
                                              0x7F,
                                              0x80,
                                              0x85,
                                              0x9F,
                                              0xA0,
                                              0xE9,
                                              0xFF,
                                              0x301,
                                              0x20AC,
                                              0x2028,
                                              0xD800,
                                              0xDC00,
                                              0xFFFD,
                                              0x1F600 };
  private static final String [] ENCODINGS = { "UTF-8", "US-ASCII", "ISO-8859-1", "UTF-16" };

  /** Strings of up to 12 code points from {@link #CODE_POINTS} */
  private static final IGenerator <String> STRINGS = aChoices -> _drawString (aChoices);

  @NonNull
  private static String _drawString (@NonNull final ChoiceSequence aChoices)
  {
    final StringBuilder aSB = new StringBuilder ();
    final int nCount = (int) aChoices.draw (12);
    for (int i = 0; i < nCount; ++i)
      aSB.appendCodePoint (CODE_POINTS[(int) aChoices.draw (CODE_POINTS.length - 1)]);
    return aSB.toString ();
  }

  /**
   * The form before the runs: every code point escaped on its own, as JsonWriter wrote JSON strings
   * before.
   */
  private static void _appendStringPerCharacter (@NonNull final StringBuilder aSB,
                                                 @NonNull final String s,
                                                 @Nullable final OutputCharset aCharset,
                                                 final boolean bApplyCharMap)
  {
    aSB.append ('"');
    final OutputCharset.IEscaper aEscaper = (aTarget, sRun) -> {
      for (int i = 0; i < sRun.length ();)
      {
        final int cp = sRun.codePointAt (i);
        i += Character.charCount (cp);
        switch (cp)
        {
          case '"':
            aTarget.append ("\\\"");
            break;
          case '\\':
            aTarget.append ("\\\\");
            break;
          case '/':
            aTarget.append ("\\/");
            break;
          case '\b':
            aTarget.append ("\\b");
            break;
          case '\f':
            aTarget.append ("\\f");
            break;
          case '\n':
            aTarget.append ("\\n");
            break;
          case '\r':
            aTarget.append ("\\r");
            break;
          case '\t':
            aTarget.append ("\\t");
            break;
          default:
            if (cp < 0x20 || (cp >= 0x7F && cp <= 0x9F))
              StringHex.appendHexStringLeadingZero (aTarget.append ("\\u"), cp, 4, true);
            else
              if (aCharset != null && !aCharset.canEncode (cp))
              {
                for (final char c : Character.toChars (cp))
                  StringHex.appendHexStringLeadingZero (aTarget.append ("\\u"), c, 4, false);
              }
              else
                aTarget.appendCodePoint (cp);
        }
      }
    };
    if (aCharset == null)
      aEscaper.escape (aSB, s);
    else
      if (bApplyCharMap)
        aCharset.mapAndEscape (aSB, s, aEscaper);
      else
        aEscaper.escape (aSB, aCharset.normalize (s));
    aSB.append ('"');
  }

  /**
   * JSON strings written in runs are the same as written per code point: without output charset,
   * and with encodings that can and cannot represent every character, with and without character
   * map and Unicode normalisation.
   */
  @Test
  public void testStringRunsMatchPerCharacter ()
  {
    new PropertyChecker ().setTries (5000)
                          .forAll (STRINGS,
                                   Generators.ints (),
                                   (sValue, aSeed) -> {
                                     final int nSeed = aSeed.intValue ();
                                     final OutputCharset aCharset;
                                     if ((nSeed & 7) == 0)
                                       aCharset = null;
                                     else
                                     {
                                       final SerializationParams aParams = new SerializationParams ().setMethod (SerializationParams.METHOD_JSON)
                                                                                                     .setEncoding (ENCODINGS[(nSeed >>> 3) %
                                                                                                                             ENCODINGS.length]);
                                       if ((nSeed & 0x100) != 0)
                                         aParams.addCharacterMapping ('a', "[x]").addCharacterMapping (0xE9, "/e\"");
                                       if ((nSeed & 0x200) != 0)
                                         aParams.setNormalizationForm ((nSeed & 0x400) != 0 ? "NFC" : "NFD");
                                       aCharset = new OutputCharset (aParams);
                                     }
                                     final boolean bApplyCharMap = (nSeed & 0x800) != 0;
                                     final StringBuilder aExpected = new StringBuilder ();
                                     _appendStringPerCharacter (aExpected, sValue, aCharset, bApplyCharMap);
                                     final StringBuilder aActual = new StringBuilder ();
                                     JsonWriter.appendString (aActual, sValue, aCharset, bApplyCharMap);
                                     assertEquals (sValue.codePoints ().boxed ().toList () + " seed=" + nSeed,
                                                   aExpected.toString (),
                                                   aActual.toString ());
                                   });
  }

  /**
   * Maps whose keys are the strings and integers 0 to 9 (an integer and the string of its digits
   * have the same JSON name), of up to 14 entries, so that both the linear and the hash set check
   * run: SERE0022 exactly when two keys have the same string value, nothing checked with
   * allow-duplicate-names.
   */
  @Test
  public void testDuplicateNames ()
  {
    final IGenerator <XdmMap> aMaps = aChoices -> {
      final XdmMap.Builder aBuilder = new XdmMap.Builder ();
      final int nCount = (int) aChoices.draw (14);
      for (int i = 0; i < nCount; ++i)
      {
        final int nKey = (int) aChoices.draw (9);
        final XdmAtomic aKey = aChoices.draw (1) == 0 ? XdmAtomic.integer (nKey) : XdmAtomic.string (Integer.toString (nKey));
        aBuilder.put (aKey, XdmSequence.of (XdmAtomic.integer (i)));
      }
      return aBuilder.build ();
    };
    new PropertyChecker ().setTries (2000).forAll (aMaps, aMap -> {
      final Set <String> aNames = new HashSet <> ();
      boolean bDuplicate = false;
      for (final XdmMap.Entry aEntry : aMap.getAllEntries ())
        if (!aNames.add (aEntry.key ().getLexical ()))
          bDuplicate = true;
      final SerializationParams aParams = new SerializationParams ().setMethod (SerializationParams.METHOD_JSON);
      String sCode = null;
      try
      {
        XdmSerializer.serialize (XdmSequence.of (aMap), aParams);
      }
      catch (final XPathException ex)
      {
        sCode = ex.getCode ();
      }
      assertEquals (aMap.toString (), bDuplicate ? "SERE0022" : null, sCode);
      // With allow-duplicate-names every member is written
      final String sAllowed = XdmSerializer.serialize (XdmSequence.of (aMap), aParams.setAllowDuplicateNames (true));
      assertEquals (aMap.toString (), aMap.size (), sAllowed.chars ().filter (c -> c == ':').count ());
    });
  }
}
