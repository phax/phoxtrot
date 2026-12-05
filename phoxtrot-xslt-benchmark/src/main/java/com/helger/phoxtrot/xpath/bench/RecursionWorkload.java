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

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTransformRequest;

/**
 * A recursive stylesheet function over a parameter list, as the parameter replacement of the XSLT
 * 2.0 stylesheets of SchXslt (<code>schxslt:replace-params</code>, suggestion S58): a document of
 * <code>n</code> elements <code>&lt;p name="param<i>i</i>" value="v<i>i</i>"/&gt;</code> and an
 * XSLT 2.0 function that takes a string and the remaining elements (<code>element(p)*</code>),
 * does the work of the case with the first one and calls itself with the others, so n recursion
 * levels per call; it is called for the first {@link #OUTER} elements with
 * <code>'$param<i>i</i>'</code>. The case is the work per level:
 * <ul>
 * <li><code>function</code>: the whole function: the elements sorted by the length of their name
 * (descending), two regex replacements with the first one, the recursion with
 * <code>$paramsSorted[position() &gt; 1]</code></li>
 * <li><code>sort</code>: only the sort and the recursion with
 * <code>$paramsSorted[position() &gt; 1]</code></li>
 * <li><code>replace</code>: only the replacements and the recursion with
 * <code>$params[position() &gt; 1]</code></li>
 * <li><code>position</code>: only the recursion with <code>$params[position() &gt; 1]</code></li>
 * <li><code>tail</code>: only the recursion with <code>tail($params)</code></li>
 * <li><code>subsequence</code>: only the recursion with <code>subsequence($params, 2)</code></li>
 * <li><code>index</code>: a recursion over an index instead, as ph-schematron's
 * <code>iae:multi-macro-expand</code> (suggestion S59): per level <code>count($params)</code>,
 * <code>$params[$index]/@name</code> and <code>$params[$index]/@value</code>, the index new on
 * every level</li>
 * </ul>
 * Measured: one transformation including the serialisation of the text result; not measured:
 * generating and parsing the document and compiling the stylesheet.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class RecursionWorkload implements IWorkload
{
  /** The number of calls of the function. */
  public static final int OUTER = 40;

  /** The number of elements of the document of the JMH benchmark, as many as BII core has parameters. */
  public static final int DEFAULT_SIZE = 457;

  private static final String SORTED = "<xsl:variable name=\"paramsSorted\" as=\"element(p)*\">" +
                                       "<xsl:for-each select=\"$params\">" +
                                       "<xsl:sort select=\"string-length(@name)\" order=\"descending\"/>" +
                                       "<xsl:sequence select=\".\"/>" +
                                       "</xsl:for-each>" +
                                       "</xsl:variable>";

  /** The two replacements of the function with the parameter element of the given expression. */
  @NonNull
  private static String _getReplacements (@NonNull final String sParam)
  {
    return "<xsl:variable name=\"value\" select=\"replace(replace(" +
           sParam +
           "/@value, '\\\\', '\\\\\\\\'), '\\$', '\\\\\\$')\"/>" +
           "<xsl:variable name=\"src\" select=\"replace($src, concat('(\\W*)\\$', " +
           sParam +
           "/@name, '(\\W*)'), concat('$1', $value, '$2'))\"/>";
  }

  @NonNull
  private static String _getRecursion (@NonNull final String sRest)
  {
    return "<xsl:value-of select=\"f:replace-params($src, " + sRest + ")\"/>";
  }

  /**
   * One case: the instructions of the recursive branch and whether the parameters are replaced.
   */
  @Immutable
  private record RecursionCase (@NonNull String sID, @NonNull String sBody, boolean bReplaced, @NonNull String sFunctions)
  {
    RecursionCase (@NonNull final String sID, @NonNull final String sBody, final boolean bReplaced)
    {
      this (sID, sBody, bReplaced, "");
    }
  }

  /** The recursion over an index of the case <code>index</code>. */
  private static final String INDEX_FUNCTION = "<xsl:function name=\"f:index\" as=\"xs:string?\">" +
                                               "<xsl:param name=\"src\" as=\"xs:string\"/>" +
                                               "<xsl:param name=\"params\" as=\"element(p)*\"/>" +
                                               "<xsl:param name=\"index\" as=\"xs:integer\"/>" +
                                               "<xsl:choose>" +
                                               "<xsl:when test=\"$index gt count($params)\"><xsl:value-of select=\"$src\"/></xsl:when>" +
                                               "<xsl:otherwise><xsl:value-of select=\"f:index(if (concat('$', $params[$index]/@name) = $src)" +
                                               " then string($params[$index]/@value) else $src, $params, $index + 1)\"/></xsl:otherwise>" +
                                               "</xsl:choose>" +
                                               "</xsl:function>";

  private static final List <RecursionCase> CASES = List.of (new RecursionCase ("function",
                                                                                SORTED +
                                                                                            _getReplacements ("$paramsSorted[1]") +
                                                                                            _getRecursion ("$paramsSorted[position() > 1]"),
                                                                                true),
                                                             new RecursionCase ("sort",
                                                                                SORTED + _getRecursion ("$paramsSorted[position() > 1]"),
                                                                                false),
                                                             new RecursionCase ("replace",
                                                                                _getReplacements ("$params[1]") +
                                                                                           _getRecursion ("$params[position() > 1]"),
                                                                                true),
                                                             new RecursionCase ("position",
                                                                                _getRecursion ("$params[position() > 1]"),
                                                                                false),
                                                             new RecursionCase ("tail", _getRecursion ("tail($params)"), false),
                                                             new RecursionCase ("subsequence",
                                                                                _getRecursion ("subsequence($params, 2)"),
                                                                                false),
                                                             new RecursionCase ("index",
                                                                                "<xsl:value-of select=\"f:index($src, $params, 1)\"/>",
                                                                                true,
                                                                                INDEX_FUNCTION));

  private final RecursionCase m_aCase;
  private final int m_nSize;
  private final IXdmNode m_aDoc;
  private final XsltExecutable m_aExecutable;

  /**
   * @param sCase
   *        One of {@link #getAllCaseIDs()}.
   * @param nSize
   *        The number of elements of the document.
   * @throws Exception
   *         if parsing or compiling fails
   */
  public RecursionWorkload (@NonNull final String sCase, final int nSize) throws Exception
  {
    final RecursionCase aCase = _getCaseOrNull (sCase);
    if (aCase == null)
      throw new IllegalArgumentException ("Unknown recursion case '" + sCase + "'");
    m_aCase = aCase;
    m_nSize = nSize;
    final StringBuilder aXml = new StringBuilder ("<root>");
    for (int i = 0; i < nSize; ++i)
      aXml.append ("<p name=\"param").append (i).append ("\" value=\"v").append (i).append ("\"/>");
    aXml.append ("</root>");
    m_aDoc = BenchData.parse (aXml.toString ().getBytes (StandardCharsets.UTF_8), "urn:bench:params.xml");
    final String sXslt = "<xsl:stylesheet version=\"2.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\"" +
                         " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns:f=\"urn:bench:f\">" +
                         "<xsl:output method=\"text\"/>" +
                         "<xsl:function name=\"f:replace-params\" as=\"xs:string?\">" +
                         "<xsl:param name=\"src\" as=\"xs:string\"/>" +
                         "<xsl:param name=\"params\" as=\"element(p)*\"/>" +
                         "<xsl:choose>" +
                         "<xsl:when test=\"empty($params)\"><xsl:value-of select=\"$src\"/></xsl:when>" +
                         "<xsl:otherwise>" +
                         aCase.sBody () +
                         "</xsl:otherwise>" +
                         "</xsl:choose>" +
                         "</xsl:function>" +
                         aCase.sFunctions () +
                         "<xsl:template match=\"/\">" +
                         "<xsl:for-each select=\"root/p[position() &lt;= " +
                         OUTER +
                         "]\">" +
                         "<xsl:value-of select=\"f:replace-params(concat('$', @name), /root/p)\"/>" +
                         "<xsl:text>,</xsl:text>" +
                         "</xsl:for-each>" +
                         "</xsl:template>" +
                         "</xsl:stylesheet>";
    m_aExecutable = BenchExplain.apply (XsltCompiler.compile (sXslt, new XsltCompileOptions ()));
  }

  @Nullable
  private static RecursionCase _getCaseOrNull (@Nullable final String sID)
  {
    for (final RecursionCase aCase : CASES)
      if (aCase.sID ().equals (sID))
        return aCase;
    return null;
  }

  /** @return The IDs of all cases in their order. Never <code>null</code>. */
  @NonNull
  public static List <String> getAllCaseIDs ()
  {
    return CASES.stream ().map (RecursionCase::sID).toList ();
  }

  @NonNull
  public Object run ()
  {
    // No instruction limit: the default limit would stop large sizes
    final XsltTransformRequest aRequest = new XsltTransformRequest ().setGlobalContextItem (m_aDoc)
                                                                     .setMaxSteps (Long.MAX_VALUE);
    return m_aExecutable.transform (aRequest).principalSerialized ();
  }

  public void verify (@NonNull final Object aResult)
  {
    // Every '$param<i>' becomes 'v<i>': sorted by name length, $param12 is replaced before
    // $param1; in document order, $param1 is replaced first in $param12 and leaves 'v1' + '2'
    final StringBuilder aExpected = new StringBuilder ();
    final int nOuter = Math.min (OUTER, m_nSize);
    for (int i = 0; i < nOuter; ++i)
      aExpected.append (m_aCase.bReplaced () ? "v" : "$param").append (i).append (',');
    BenchAssert.assertEquals (m_aCase.sID () + " output", aExpected.toString (), aResult);
  }
}
