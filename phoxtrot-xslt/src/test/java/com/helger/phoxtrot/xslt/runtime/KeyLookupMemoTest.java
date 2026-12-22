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
 */package com.helger.phoxtrot.xslt.runtime;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import com.helger.phoxtrot.xslt.XsltTestHelper;

/**
 * The key() calls that take the name, the index and the settings of a key from one of the last
 * two lookups of their run ({@link Engine#getKeyFullLookupCount()}) answer as a lookup of their
 * own: calls that alternate between two key names, between two trees of one name, a composite key
 * and a key with a collation in one run, and an unknown name or a circular definition still fail
 * as before.
 *
 * @author Philip Helger
 */
public final class KeyLookupMemoTest
{
  private static final String SOURCE = "<r><o id='a' c='X'/><o id='b' c='X'/><o id='a' c='Y'/><o id='c' c='Z'/></r>";
  private static final String KEYS = "<xsl:key name='by-id' match='o' use='@id'/>" +
                                     "<xsl:key name='by-c' match='o' use='@c'/>" +
                                     "<xsl:key name='pair' match='o' use='(@id, @c)' composite='yes'/>" +
                                     "<xsl:key name='ci' match='o' use='@c' collation='http://www.w3.org/2005/xpath-functions/collation/html-ascii-case-insensitive'/>";

  /** Alternating names, trees, a composite key and a collation key give the counts of the index. */
  @Test
  public void testMemoAnswersLikeTheIndex ()
  {
    final String sSheet = XsltTestHelper.SHEET +
                          "<xsl:output method='text'/>" +
                          KEYS +
                          "<xsl:variable name='other'><r><o id='a' c='Y'/><o id='b' c='Y'/><o id='a' c='X'/></r></xsl:variable>" +
                          "<xsl:template match='/'>" +
                          "<xsl:for-each select='/r/o'>" +
                          "<xsl:value-of select=\"@id, count(key('by-id', @id)), count(key('by-c', @c)), count(key('by-id', @id, $other))," +
                          " count(key('by-c', @c, $other)), count(key('pair', (@id, @c))), count(key('ci', lower-case(@c)))," +
                          " count(key('by-id', @id))\"/>" +
                          "<xsl:text>;</xsl:text>" +
                          "</xsl:for-each>" +
                          "</xsl:template>" +
                          XsltTestHelper.END;
    assertEquals ("a 2 2 2 1 1 2 2;b 1 2 1 1 1 2 1;a 2 1 2 2 1 1 2;c 1 1 0 0 1 1 1;", XsltTestHelper.transform (sSheet, SOURCE, null));
  }

  /** A loop over two keys of one tree looks each key up once and answers every other call from the memo. */
  @Test
  public void testRepeatedCallsUseTheMemo ()
  {
    final String sSheet = XsltTestHelper.SHEET +
                          "<xsl:output method='text'/>" +
                          KEYS +
                          "<xsl:template match='/'>" +
                          "<xsl:for-each select='/r/o'>" +
                          "<xsl:value-of select=\"count(key('by-id', @id)), count(key('by-c', @c))\"/>" +
                          "<xsl:text>;</xsl:text>" +
                          "</xsl:for-each>" +
                          "</xsl:template>" +
                          XsltTestHelper.END;
    final long nBefore = Engine.getKeyFullLookupCount ();
    assertEquals ("2 2;1 2;2 1;1 1;", XsltTestHelper.transform (sSheet, SOURCE, null));
    assertEquals (2, Engine.getKeyFullLookupCount () - nBefore);
  }

  /** An unknown key name after successful calls, an invalid name and a circular key still fail. */
  @Test
  public void testErrorsAfterMemoisedCalls ()
  {
    final String sPrefix = XsltTestHelper.SHEET + "<xsl:output method='text'/>" + KEYS + "<xsl:template match='/'>";
    final String sSuffix = "</xsl:template>" + XsltTestHelper.END;
    assertEquals ("XTDE1260",
                  XsltTestHelper.errorCode (sPrefix + "<xsl:value-of select=\"count(key('by-id', 'a')), count(key('by-id', 'b')), count(key('nope', 'a'))\"/>" + sSuffix,
                                            SOURCE));
    assertEquals ("XTDE1260",
                  XsltTestHelper.errorCode (sPrefix + "<xsl:value-of select=\"count(key('by-id', 'a')), count(key('by id', 'a'))\"/>" + sSuffix,
                                            SOURCE));
    assertEquals ("XTDE0640",
                  XsltTestHelper.errorCode (XsltTestHelper.SHEET +
                                            "<xsl:key name='k' match='o' use=\"key('k', @id)\"/>" +
                                            "<xsl:template match='/'><xsl:value-of select=\"count(key('k', 'a'))\"/></xsl:template>" +
                                            XsltTestHelper.END,
                                            SOURCE));
  }
}
