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
package com.helger.phoxtrot.xpath.bench;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.Nonnegative;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParser;

/**
 * The input that grows in a scaling case ({@link MainScaling}): what the size <code>n</code>
 * means, the default start and maximum size, and the generated inputs. Every case gets the
 * variable <code>$n</code>; the document kinds also get the document as context item, the string
 * kind the variables <code>$s</code> and <code>$as</code>.
 *
 * @author Philip Helger
 */
public enum EScalingInput
{
  /** Only <code>$n</code>: the expression builds its sequences, maps, arrays or strings itself. */
  NUMBER ("number", 1_000, 1_024_000),
  /**
   * A flat document of <code>n</code> <code>item</code> elements ({@link #getFlatDocumentText(int)}).
   */
  // Not larger: from about a million nodes on the times of linear walks grow faster (caches)
  FLAT ("flat", 1_000, 32_000),
  /** A document of <code>n</code> nested <code>e</code> elements ({@link #getDeepDocumentText(int)}). */
  DEEP ("deep", 128, 32_768),
  /** <code>$s</code> ({@link #getString(int)}) and <code>$as</code> ({@link #getRepeatedA(int)}). */
  STRING ("string", 1_000, 1_024_000),
  /**
   * The expression itself has size <code>n</code>; each measured run compiles and evaluates it, with
   * the flat document of 10 items as context item.
   */
  EXPRESSION ("expression", 32, 65_536);

  /** The size of the flat document of the {@link #EXPRESSION} cases */
  public static final int EXPRESSION_DOCUMENT_SIZE = 10;

  private final String m_sID;
  private final int m_nStartSize;
  private final int m_nMaxSize;

  EScalingInput (@NonNull final String sID, final int nStartSize, final int nMaxSize)
  {
    m_sID = sID;
    m_nStartSize = nStartSize;
    m_nMaxSize = nMaxSize;
  }

  @NonNull
  public String getID ()
  {
    return m_sID;
  }

  public int getStartSize ()
  {
    return m_nStartSize;
  }

  public int getMaxSize ()
  {
    return m_nMaxSize;
  }

  /**
   * Item <code>i</code> (1-based) of the flat document has the category
   * <code>"ABC".charAt (i % 3)</code>.
   *
   * @param nIndex
   *        1-based item index
   * @return The category of the item.
   */
  public static char getCategory (final int nIndex)
  {
    return "ABC".charAt (nIndex % 3);
  }

  /**
   * The flat document: <code>&lt;doc xmlns:p="urn:p" xml:lang="en"&gt;</code>, then per item
   * <code>i</code> = 1..n <code>&lt;item xml:id="i{i}" n="{i}" cat="{A|B|C}"&gt;&lt;name&gt;N{i}&lt;/name&gt;&lt;val&gt;{i}&lt;/val&gt;&lt;/item&gt;</code>,
   * after every tenth item a comment; no white space.
   *
   * @param n
   *        Number of items.
   * @return The document text.
   */
  @NonNull
  public static String getFlatDocumentText (@Nonnegative final int n)
  {
    final StringBuilder aSB = new StringBuilder (n * 64 + 64);
    aSB.append ("<doc xmlns:p=\"urn:p\" xml:lang=\"en\">");
    for (int i = 1; i <= n; ++i)
    {
      aSB.append ("<item xml:id=\"i")
         .append (i)
         .append ("\" n=\"")
         .append (i)
         .append ("\" cat=\"")
         .append (getCategory (i))
         .append ("\"><name>N")
         .append (i)
         .append ("</name><val>")
         .append (i)
         .append ("</val></item>");
      if (i % 10 == 0)
        aSB.append ("<!--c").append (i).append ("-->");
    }
    return aSB.append ("</doc>").toString ();
  }

  /**
   * The deep document: <code>n</code> nested elements <code>&lt;e d="{i}"&gt;</code>, the outermost
   * with <code>xmlns:p="urn:p" xml:lang="en"</code>, the innermost with the text <code>leaf</code>.
   *
   * @param n
   *        Nesting depth, at least 1.
   * @return The document text.
   */
  @NonNull
  public static String getDeepDocumentText (@Nonnegative final int n)
  {
    final StringBuilder aSB = new StringBuilder (n * 16 + 64);
    for (int i = 1; i <= n; ++i)
    {
      aSB.append ("<e");
      if (i == 1)
        aSB.append (" xmlns:p=\"urn:p\" xml:lang=\"en\"");
      aSB.append (" d=\"").append (i).append ("\">");
    }
    aSB.append ("leaf");
    for (int i = 1; i <= n; ++i)
      aSB.append ("</e>");
    return aSB.toString ();
  }

  /**
   * @param n
   *        Length, at least 1.
   * @return <code>"ab1 "</code> repeated to the length <code>n - 1</code>, then <code>z</code>.
   */
  @NonNull
  public static String getString (@Nonnegative final int n)
  {
    final StringBuilder aSB = new StringBuilder (n);
    while (aSB.length () < n - 1)
      aSB.append ("ab1 ");
    aSB.setLength (n - 1);
    return aSB.append ('z').toString ();
  }

  /**
   * @param n
   *        Number of <code>a</code>.
   * @return <code>n</code> times <code>a</code>, then <code>!</code>.
   */
  @NonNull
  public static String getRepeatedA (@Nonnegative final int n)
  {
    return "a".repeat (n) + "!";
  }

  /**
   * Parse a generated document, without a depth limit.
   *
   * @param sText
   *        Document text.
   * @return The parsed and numbered document.
   */
  @NonNull
  public static IXdmNode parse (@NonNull final String sText)
  {
    try
    {
      return new XdmParser ().setMaxElementDepth (0).parse (sText);
    }
    catch (final Exception ex)
    {
      throw new IllegalStateException ("Failed to parse a generated document", ex);
    }
  }
}
