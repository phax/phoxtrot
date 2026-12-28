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
package com.helger.phoxtrot.xpath.regex;

import java.util.regex.Matcher;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.NotThreadSafe;

/**
 * A matcher of an {@link XPathRegex} over one input, with the capturing
 * groups numbered as in the XPath expression. It runs the Java translation,
 * or for an expression with back-references under the 'i' flag on an input
 * where the Java comparison of back-references differs from F&amp;O 3.1 section
 * 5.6.2 ({@link CaseVariants#isJavaBackReferenceExact(String)}), the
 * {@link RegexProgram} of the expression. Both give the same matches wherever
 * Java compares exactly.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class XPathRegexMatcher
{
  private final XPathRegex m_aRegex;
  private final String m_sInput;
  // Exactly one of the two is set
  private final Matcher m_aJavaMatcher;
  private final RegexProgram.Run m_aRun;
  // Program only: where find () continues, beyond the input if nothing is left
  private int m_nNextFrom;
  private boolean m_bMatched;

  XPathRegexMatcher (@NonNull final XPathRegex aRegex,
                     @NonNull final String sInput,
                     @Nullable final Matcher aJavaMatcher,
                     final RegexProgram.@Nullable Run aRun)
  {
    m_aRegex = aRegex;
    m_sInput = sInput;
    m_aJavaMatcher = aJavaMatcher;
    m_aRun = aRun;
  }

  /**
   * Search with the program from a position on: every position up to the end
   * of the input, except the middle of a surrogate pair.
   */
  private boolean _searchProgram (final int nFrom)
  {
    final int nLen = m_sInput.length ();
    for (int nPos = nFrom; nPos <= nLen; ++nPos)
    {
      if (nPos > 0 &&
          nPos < nLen &&
          Character.isLowSurrogate (m_sInput.charAt (nPos)) &&
          Character.isHighSurrogate (m_sInput.charAt (nPos - 1)))
        continue;
      if (m_aRun.matchAt (nPos))
      {
        m_bMatched = true;
        final int nEnd = m_aRun.end (0);
        // After an empty match the next search starts one character later, as in Java
        m_nNextFrom = nEnd == m_aRun.start (0) ? nEnd + 1 : nEnd;
        return true;
      }
    }
    m_bMatched = false;
    m_nNextFrom = nLen + 1;
    return false;
  }

  private void _checkMatched ()
  {
    if (!m_bMatched)
      throw new IllegalStateException ("No match available");
  }

  /**
   * Find the next match: from the start of the input, or after the previous
   * match (one character after an empty one), as
   * {@link Matcher#find()}.
   *
   * @return <code>true</code> if there is one.
   */
  public boolean find ()
  {
    if (m_aJavaMatcher != null)
      return m_aJavaMatcher.find ();
    if (m_nNextFrom > m_sInput.length ())
    {
      m_bMatched = false;
      return false;
    }
    return _searchProgram (m_nNextFrom);
  }

  /**
   * Find the first match that starts at or after a position, as
   * {@link Matcher#find(int)}; {@link #find()} continues after it.
   *
   * @param nFrom
   *        The position, from 0 to the input length.
   * @return <code>true</code> if there is one.
   */
  public boolean find (final int nFrom)
  {
    if (m_aJavaMatcher != null)
      return m_aJavaMatcher.find (nFrom);
    if (nFrom < 0 || nFrom > m_sInput.length ())
      throw new IndexOutOfBoundsException ("Illegal start index " + nFrom);
    return _searchProgram (nFrom);
  }

  /**
   * @return The start of the current match.
   */
  public int start ()
  {
    return start (0);
  }

  /**
   * @return The end of the current match.
   */
  public int end ()
  {
    return end (0);
  }

  /**
   * @param nGroup
   *        A capturing group number of the XPath expression, 0 for the whole
   *        match.
   * @return The start of the group in the current match, -1 if it did not take
   *         part.
   */
  public int start (final int nGroup)
  {
    if (m_aJavaMatcher != null)
      return m_aJavaMatcher.start (m_aRegex.getJavaGroup (nGroup));
    _checkMatched ();
    return m_aRun.start (nGroup);
  }

  /**
   * @param nGroup
   *        A capturing group number of the XPath expression, 0 for the whole
   *        match.
   * @return The end of the group in the current match, -1 if it did not take
   *         part.
   */
  public int end (final int nGroup)
  {
    if (m_aJavaMatcher != null)
      return m_aJavaMatcher.end (m_aRegex.getJavaGroup (nGroup));
    _checkMatched ();
    return m_aRun.end (nGroup);
  }

  /**
   * @return The text of the current match.
   */
  @NonNull
  public String group ()
  {
    return m_sInput.substring (start (), end ());
  }

  /**
   * @param nGroup
   *        A capturing group number of the XPath expression, 0 for the whole
   *        match.
   * @return The text the group captured in the current match,
   *         <code>null</code> if it did not take part.
   */
  @Nullable
  public String group (final int nGroup)
  {
    final int nStart = start (nGroup);
    return nStart < 0 ? null : m_sInput.substring (nStart, end (nGroup));
  }

  /**
   * @return <code>true</code> if this matcher runs the {@link RegexProgram}
   *         instead of the Java translation.
   */
  boolean isProgram ()
  {
    return m_aRun != null;
  }
}
