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
 * Single expressions of the tests of the XSLT that SchXslt2 creates from the BII rules (suggestion
 * S60), each evaluated for every element of a document of <code>n</code> elements (a
 * <code>cbc:CustomizationID</code> as the first child of the root, then <code>n - 2</code> empty
 * elements <code>e</code> with a <code>name</code> attribute), {@link #OUTER} times. The output is
 * the number of elements for which the test is true, per pass. The case is the test:
 * <ul>
 * <li><code>call</code>: <code>f:ns(string(@name)) ge 0</code>, <code>f:ns</code> SchXslt2's
 * <code>schxslt:numeric-severity</code> (<code>(index-of(('info', 'warning', 'error', 'fatal'),
 * $severity), 4)[1]</code>)</li>
 * <li><code>call-constant</code>: as <code>call</code>, the body of the function only
 * <code>4</code></li>
 * <li><code>call-inline</code>: the body of <code>f:ns</code> written inline</li>
 * <li><code>preceding-contains</code>: <code>contains(preceding::cbc:CustomizationID, 'urn')</code></li>
 * <li><code>preceding-exists</code>: <code>exists(preceding::cbc:CustomizationID)</code></li>
 * <li><code>preceding-any</code>: <code>exists(preceding::*)</code></li>
 * </ul>
 * Measured: one transformation including the serialisation of the text result; not measured:
 * generating and parsing the document and compiling the stylesheet.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class ExpressionWorkload implements IWorkload
{
  /** The number of passes over all elements. */
  public static final int OUTER = 40;

  /** The number of elements of the document of the JMH benchmark, about as many as the BII order example has. */
  public static final int DEFAULT_SIZE = 250;

  private static final String NS_CBC = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";

  private static final String NS_FUNCTION = "<xsl:sequence select=\"(index-of(('info', 'warning', 'error', 'fatal'), $severity), 4)[1]\"/>";

  /**
   * One case: the test, the body of the function and whether the test is true for the elements
   * after the first two (otherwise for all elements).
   */
  @Immutable
  private record ExpressionCase (@NonNull String sID, @NonNull String sTest, @NonNull String sFunctionBody, boolean bAfterFirst)
  {}

  private static final List <ExpressionCase> CASES = List.of (new ExpressionCase ("call", "f:ns(string(@name)) ge 0", NS_FUNCTION, false),
                                                              new ExpressionCase ("call-constant",
                                                                                  "f:ns(string(@name)) ge 0",
                                                                                  "<xsl:sequence select=\"4\"/>",
                                                                                  false),
                                                              new ExpressionCase ("call-inline",
                                                                                  "(index-of(('info', 'warning', 'error', 'fatal'), string(@name)), 4)[1] ge 0",
                                                                                  NS_FUNCTION,
                                                                                  false),
                                                              new ExpressionCase ("preceding-contains",
                                                                                  "contains(preceding::cbc:CustomizationID, 'urn')",
                                                                                  NS_FUNCTION,
                                                                                  true),
                                                              new ExpressionCase ("preceding-exists",
                                                                                  "exists(preceding::cbc:CustomizationID)",
                                                                                  NS_FUNCTION,
                                                                                  true),
                                                              new ExpressionCase ("preceding-any", "exists(preceding::*)", NS_FUNCTION, true));

  private final ExpressionCase m_aCase;
  private final int m_nSize;
  private final IXdmNode m_aDoc;
  private final XsltExecutable m_aExecutable;

  /**
   * @param sCase
   *        One of {@link #getAllCaseIDs()}.
   * @param nSize
   *        The number of elements of the document (at least 2).
   * @throws Exception
   *         if parsing or compiling fails
   */
  public ExpressionWorkload (@NonNull final String sCase, final int nSize) throws Exception
  {
    final ExpressionCase aCase = _getCaseOrNull (sCase);
    if (aCase == null)
      throw new IllegalArgumentException ("Unknown expression case '" + sCase + "'");
    if (nSize < 2)
      throw new IllegalArgumentException ("The document needs at least 2 elements");
    m_aCase = aCase;
    m_nSize = nSize;
    final StringBuilder aXml = new StringBuilder ("<Order xmlns:cbc=\"" + NS_CBC + "\"><cbc:CustomizationID>urn:x</cbc:CustomizationID>");
    for (int i = 0; i < nSize - 2; ++i)
      aXml.append ("<e name=\"").append (i % 3 == 0 ? "info" : "other").append ("\"/>");
    aXml.append ("</Order>");
    m_aDoc = BenchData.parse (aXml.toString ().getBytes (StandardCharsets.UTF_8), "urn:bench:order.xml");
    final String sXslt = "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\"" +
                         " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns:f=\"urn:bench:f\" xmlns:cbc=\"" +
                         NS_CBC +
                         "\">" +
                         "<xsl:output method=\"text\"/>" +
                         "<xsl:function name=\"f:ns\" as=\"xs:integer\"><xsl:param name=\"severity\" as=\"xs:string\"/>" +
                         aCase.sFunctionBody () +
                         "</xsl:function>" +
                         "<xsl:template match=\"/\">" +
                         // The document node once per pass, so that the path is evaluated every time (a
                         // filter of a variable would be kept by the memo of loop-invariant filters)
                         "<xsl:for-each select=\"for $i in 1 to " +
                         OUTER +
                         " return /\">" +
                         "<xsl:value-of select=\"count(//*[" +
                         aCase.sTest () +
                         "])\"/>" +
                         "<xsl:text>,</xsl:text>" +
                         "</xsl:for-each>" +
                         "</xsl:template>" +
                         "</xsl:stylesheet>";
    m_aExecutable = XsltCompiler.compile (sXslt, new XsltCompileOptions ());
  }

  @Nullable
  private static ExpressionCase _getCaseOrNull (@Nullable final String sID)
  {
    for (final ExpressionCase aCase : CASES)
      if (aCase.sID ().equals (sID))
        return aCase;
    return null;
  }

  /** @return The IDs of all cases in their order. Never <code>null</code>. */
  @NonNull
  public static List <String> getAllCaseIDs ()
  {
    return CASES.stream ().map (ExpressionCase::sID).toList ();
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
    // The root and the cbc:CustomizationID have no preceding element
    final int nCount = m_aCase.bAfterFirst () ? m_nSize - 2 : m_nSize;
    final StringBuilder aExpected = new StringBuilder ();
    for (int i = 0; i < OUTER; ++i)
      aExpected.append (nCount).append (',');
    BenchAssert.assertEquals (m_aCase.sID () + " output", aExpected.toString (), aResult);
  }
}
