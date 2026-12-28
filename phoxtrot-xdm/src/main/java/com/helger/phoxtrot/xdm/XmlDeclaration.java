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
package com.helger.phoxtrot.xdm;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;

/**
 * The rules of the XML declaration (XML 1.0 fifth edition section 2.8 and 4.3.3) that the JDK
 * parser does not apply, applied to the declaration alone, never to the rest of the document:
 * <ul>
 * <li>An XML 1.0 processor processes a document with a version number <code>1.x</code> other than
 * <code>1.0</code> as an XML 1.0 document (section 2.8, note to production 26), where the JDK
 * parser refuses every version except 1.0 and 1.1. Such a version is presented to the parser as
 * <code>1.0</code>, followed by as many spaces as the version number was longer, so that the
 * positions of everything after it stay the same.</li>
 * <li>The encoding name must match production 81 (<code>EncName</code>); the JDK parser does not
 * look at it in a document read from characters or from bytes with an encoding given by the
 * caller.</li>
 * </ul>
 * A declaration that does not end within {@value #MAX_DECLARATION_LENGTH} characters, and one
 * whose start does not have the form of production 23 and 24, is left to the parser.
 *
 * @author Philip Helger
 */
@Immutable
final class XmlDeclaration
{
  /** The characters (or code units of the bytes) within which an XML declaration must end. */
  static final int MAX_DECLARATION_LENGTH = 512;

  /** Raised for an XML declaration that is not well-formed, from the reader of the document. */
  static final class DeclarationException extends IOException
  {
    DeclarationException (@NonNull final String sMessage)
    {
      super (sMessage);
    }
  }

  // The start of an XML declaration up to its version number (productions 23, 24, 25, 26)
  private static final Pattern VERSION_INFO = Pattern.compile ("<\\?xml[ \\t\\r\\n]+version[ \\t\\r\\n]*=[ \\t\\r\\n]*(?:\"([^\"]*)\"|'([^']*)')");
  // The encoding declaration after the version (production 80)
  private static final Pattern ENCODING_DECL = Pattern.compile ("[ \\t\\r\\n]+encoding[ \\t\\r\\n]*=[ \\t\\r\\n]*(?:\"([^\"]*)\"|'([^']*)')");
  // Production 26, VersionNum
  private static final Pattern VERSION_NUM = Pattern.compile ("1\\.[0-9]+");
  // Production 81, EncName
  private static final Pattern ENC_NAME = Pattern.compile ("[A-Za-z][A-Za-z0-9._-]*");
  private static final String VERSION_10 = "1.0";

  private XmlDeclaration ()
  {}

  /**
   * @return The index after the <code>?&gt;</code> that ends the XML declaration at the start of the
   *         text, or -1 if the text does not start with <code>&lt;?xml</code> and white space, or the
   *         declaration does not end within the text.
   */
  static int getDeclarationEnd (@NonNull final CharSequence aText)
  {
    final int nLen = aText.length ();
    if (nLen < 6 || aText.charAt (0) != '<' || aText.charAt (1) != '?' || aText.charAt (2) != 'x' || aText.charAt (3) != 'm' || aText.charAt (4) != 'l')
      return -1;
    final char c = aText.charAt (5);
    if (c != ' ' && c != '\t' && c != '\r' && c != '\n')
      return -1;
    for (int i = 6; i < nLen - 1; ++i)
      if (aText.charAt (i) == '?' && aText.charAt (i + 1) == '>')
        return i + 2;
    return -1;
  }

  /**
   * Check the encoding name of an XML declaration and find a version number to present as 1.0.
   *
   * @param sDeclaration
   *        The XML declaration, from <code>&lt;?xml</code> to <code>?&gt;</code>.
   * @return The start and end (the index of the closing quote) of a version number other than 1.0
   *         and 1.1 that production 26 allows, <code>null</code> if there is none.
   * @throws DeclarationException
   *         if the encoding name does not match production 81
   */
  static int @Nullable [] getVersionToReplace (@NonNull final String sDeclaration) throws DeclarationException
  {
    final Matcher aVersion = VERSION_INFO.matcher (sDeclaration);
    // Any other form is the parser's error
    if (!aVersion.lookingAt ())
      return null;
    final int nGroup = aVersion.start (1) >= 0 ? 1 : 2;
    final Matcher aEncoding = ENCODING_DECL.matcher (sDeclaration);
    aEncoding.region (aVersion.end (), sDeclaration.length ());
    if (aEncoding.lookingAt ())
    {
      final String sEncName = aEncoding.group (aEncoding.start (1) >= 0 ? 1 : 2);
      if (!ENC_NAME.matcher (sEncName).matches ())
        throw new DeclarationException ("The encoding name '" +
                                        sEncName +
                                        "' of the XML declaration is no EncName (XML 1.0 production 81)");
    }
    final String sVersion = aVersion.group (nGroup);
    if (sVersion.equals (VERSION_10) || sVersion.equals ("1.1") || !VERSION_NUM.matcher (sVersion).matches ())
      return null;
    return new int [] { aVersion.start (nGroup), aVersion.end (nGroup) };
  }

  /**
   * Replace a version number by 1.0, its closing quote and spaces in a character array.
   *
   * @param aChars
   *        The characters.
   * @param aRange
   *        The version number as {@link #getVersionToReplace(String)} found it.
   */
  static void replaceVersion (final char @NonNull [] aChars, final int @NonNull [] aRange)
  {
    final char cQuote = aChars[aRange[1]];
    for (int i = aRange[0]; i <= aRange[1]; ++i)
    {
      final int nInValue = i - aRange[0];
      if (nInValue < VERSION_10.length ())
        aChars[i] = VERSION_10.charAt (nInValue);
      else
        if (nInValue == VERSION_10.length ())
          aChars[i] = cQuote;
        else
          aChars[i] = ' ';
    }
  }

  /**
   * Read the XML declaration at the start of a document given as bytes, in an encoding that encodes
   * the declaration as ASCII does or in UTF-16 (with or without byte order mark), check its encoding
   * name and present a version number other than 1.0 and 1.1 as 1.0. Other encodings (UCS-4,
   * EBCDIC) are left to the parser.
   *
   * @param aBytes
   *        The bytes.
   * @param nOfs
   *        The offset of the document.
   * @param nLen
   *        The number of bytes of the document available.
   * @return A copy of the bytes from the offset up to the end of the declaration with the version
   *         replaced, <code>null</code> if nothing is to be replaced.
   * @throws DeclarationException
   *         if the encoding name does not match production 81
   */
  static byte @Nullable [] getReplacedHead (final byte @NonNull [] aBytes,
                                            final int nOfs,
                                            final int nLen) throws DeclarationException
  {
    int nStart = nOfs;
    final int nEnd = nOfs + nLen;
    // The byte order marks of UTF-8 and UTF-16 (one of UTF-32 is no declaration below)
    if (nLen >= 3 && aBytes[nStart] == (byte) 0xef && aBytes[nStart + 1] == (byte) 0xbb && aBytes[nStart + 2] == (byte) 0xbf)
      nStart += 3;
    else
      if (nLen >= 2 &&
          ((aBytes[nStart] == (byte) 0xfe && aBytes[nStart + 1] == (byte) 0xff) ||
           (aBytes[nStart] == (byte) 0xff && aBytes[nStart + 1] == (byte) 0xfe)))
        nStart += 2;
    if (nEnd - nStart < 4)
      return null;
    // The width of a code unit and the position of the ASCII byte in it, from "<?"
    final int nWidth;
    final int nAscii;
    if (aBytes[nStart] == '<' && aBytes[nStart + 1] == '?')
    {
      nWidth = 1;
      nAscii = 0;
    }
    else
      if (aBytes[nStart] == 0 && aBytes[nStart + 1] == '<' && aBytes[nStart + 2] == 0 && aBytes[nStart + 3] == '?')
      {
        nWidth = 2;
        nAscii = 1;
      }
      else
        if (aBytes[nStart] == '<' && aBytes[nStart + 1] == 0 && aBytes[nStart + 2] == '?' && aBytes[nStart + 3] == 0)
        {
          nWidth = 2;
          nAscii = 0;
        }
        else
          return null;
    final int nUnits = Math.min ((nEnd - nStart) / nWidth, MAX_DECLARATION_LENGTH);
    final StringBuilder aSB = new StringBuilder (nUnits);
    for (int i = 0; i < nUnits; ++i)
    {
      final int nPos = nStart + i * nWidth;
      final int nByte = aBytes[nPos + nAscii];
      // Only ASCII is looked at; the other byte of a UTF-16 code unit must be zero
      if (nByte <= 0 || (nWidth == 2 && aBytes[nPos + 1 - nAscii] != 0))
        break;
      aSB.append ((char) nByte);
      // The declaration ends with "?>"; a '>' inside a literal (a damaged encoding name) does not end it
      if (nByte == '>' && i > 0 && aSB.charAt (i - 1) == '?')
        break;
    }
    final int nDeclEnd = getDeclarationEnd (aSB);
    if (nDeclEnd < 0)
      return null;
    final int [] aRange = getVersionToReplace (aSB.substring (0, nDeclEnd));
    if (aRange == null)
      return null;
    final char [] aChars = aSB.substring (0, nDeclEnd).toCharArray ();
    replaceVersion (aChars, aRange);
    final int nHeadLen = nStart - nOfs + nDeclEnd * nWidth;
    final byte [] ret = new byte [nHeadLen];
    System.arraycopy (aBytes, nOfs, ret, 0, nHeadLen);
    for (int i = aRange[0]; i <= aRange[1]; ++i)
      ret[nStart - nOfs + i * nWidth + nAscii] = (byte) aChars[i];
    return ret;
  }

  /**
   * Get a byte stream with the encoding name of its XML declaration checked and a version number
   * other than 1.0 and 1.1 presented as 1.0, see {@link #getReplacedHead(byte[], int, int)}. The
   * leading bytes are read ahead for it.
   *
   * @param aIS
   *        The stream. Read from it only through the returned stream.
   * @return The stream to read.
   * @throws IOException
   *         if the leading bytes cannot be read, or as {@link DeclarationException} if the encoding
   *         name does not match production 81
   */
  @NonNull
  static InputStream getWithDeclarationApplied (@NonNull final InputStream aIS) throws IOException
  {
    final int nMax = MAX_DECLARATION_LENGTH * 2 + 3;
    final BufferedInputStream aBIS = new BufferedInputStream (aIS);
    aBIS.mark (nMax);
    final byte [] aLead = aBIS.readNBytes (nMax);
    aBIS.reset ();
    final byte [] aHead = getReplacedHead (aLead, 0, aLead.length);
    if (aHead == null)
      return aBIS;
    aBIS.skipNBytes (aHead.length);
    return new SequenceInputStream (new ByteArrayInputStream (aHead), aBIS);
  }
}
