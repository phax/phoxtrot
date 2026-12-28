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

import java.io.IOException;
import java.io.Reader;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.base.enforce.ValueEnforcer;

/**
 * A reader of a document given as characters that applies the rules of {@link XmlDeclaration} to
 * its XML declaration: on the first read it reads ahead up to the end of the declaration (at most
 * {@value XmlDeclaration#MAX_DECLARATION_LENGTH} characters, and only as far as the start can still
 * be one), refuses an encoding name that is no <code>EncName</code> with a
 * {@link XmlDeclaration.DeclarationException} and presents a version number other than 1.0 and 1.1
 * as 1.0. Everything after the declaration is passed on as it is read.
 *
 * @author Philip Helger
 */
@NotThreadSafe
final class XmlDeclarationReader extends Reader
{
  private final Reader m_aIn;
  /** The characters read ahead, <code>null</code> before the first read */
  private char [] m_aHead;
  private int m_nHeadLen;
  private int m_nHeadPos;

  XmlDeclarationReader (@NonNull final Reader aIn)
  {
    ValueEnforcer.notNull (aIn, "Reader");
    m_aIn = aIn;
  }

  /**
   * @return <code>true</code> while the characters read so far can still be the start of an XML
   *         declaration that has not ended.
   */
  private boolean _isOpenDeclaration ()
  {
    final String sStart = "<?xml ";
    final int nCheck = Math.min (m_nHeadLen, sStart.length ());
    for (int i = 0; i < nCheck; ++i)
    {
      final char c = m_aHead[i];
      if (i < sStart.length () - 1)
      {
        if (c != sStart.charAt (i))
          return false;
      }
      else
        if (c != ' ' && c != '\t' && c != '\r' && c != '\n')
          return false;
    }
    // Only "?>" ends it: a '>' inside a literal (a damaged encoding name) does not
    for (int i = sStart.length (); i < m_nHeadLen; ++i)
      if (m_aHead[i] == '>' && m_aHead[i - 1] == '?')
        return false;
    return m_nHeadLen < m_aHead.length;
  }

  /**
   * Read ahead up to the end of the XML declaration and apply the rules to it.
   */
  private void _readHead () throws IOException
  {
    m_aHead = new char [XmlDeclaration.MAX_DECLARATION_LENGTH];
    while (_isOpenDeclaration ())
    {
      final int nRead = m_aIn.read (m_aHead, m_nHeadLen, m_aHead.length - m_nHeadLen);
      if (nRead < 0)
        break;
      m_nHeadLen += nRead;
    }
    final String sHead = new String (m_aHead, 0, m_nHeadLen);
    final int nDeclEnd = XmlDeclaration.getDeclarationEnd (sHead);
    if (nDeclEnd >= 0)
    {
      final int [] aRange = XmlDeclaration.getVersionToReplace (sHead.substring (0, nDeclEnd));
      if (aRange != null)
        XmlDeclaration.replaceVersion (m_aHead, aRange);
    }
  }

  @Override
  public int read (final char @NonNull [] aBuf, final int nOfs, final int nLen) throws IOException
  {
    ValueEnforcer.isArrayOfsLen (aBuf, nOfs, nLen);
    if (nLen == 0)
      return 0;
    if (m_aHead == null)
      _readHead ();
    if (m_nHeadPos < m_nHeadLen)
    {
      final int nCount = Math.min (nLen, m_nHeadLen - m_nHeadPos);
      System.arraycopy (m_aHead, m_nHeadPos, aBuf, nOfs, nCount);
      m_nHeadPos += nCount;
      return nCount;
    }
    return m_aIn.read (aBuf, nOfs, nLen);
  }

  @Override
  public void close () throws IOException
  {
    m_aIn.close ();
  }
}
