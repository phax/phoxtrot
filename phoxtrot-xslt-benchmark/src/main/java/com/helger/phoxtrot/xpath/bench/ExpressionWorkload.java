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
 * <li><code>call-literal</code>: <code>f:ns('info') ge 0 and $i gt 0</code>, the same for the whole
 * filter (suggestion S61, K1)</li>
 * <li><code>call-literal-inline</code>: as <code>call-literal</code> with the body of
 * <code>f:ns</code> written inline (K2)</li>
 * <li><code>template-literal</code>: a template applied to every element with
 * <code>&lt;xsl:if test="f:ns('info') ge 5"&gt;</code> (K3)</li>
 * <li><code>template-map</code>: a template applied to every element that builds a 20-entry map as
 * SchXslt2 does (<code>xsl:map-entry</code> with <code>&lt;xsl:variable name="severity"
 * select="'fatal'"/&gt;&lt;xsl:sequence select="f:ns($severity)"/&gt;</code>) and reads one entry
 * (K4)</li>
 * <li><code>template-map-as</code>: as <code>template-map</code> with the declared types SchXslt2
 * writes, <code>as="xs:string"</code> on the severity and <code>map(xs:string, xs:integer)</code>
 * on the map (suggestion S61, follow-up)</li>
 * </ul>
 * The template cases output one character per element the template accepts and count them.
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

  /** For which elements the test of a case is true. */
  private enum ECount
  {
    /** All elements. */
    ALL,
    /** All but the root and the <code>cbc:CustomizationID</code>. */
    AFTER_FIRST,
    /** No element. */
    NONE
  }

  /**
   * One case: the test (in the predicate of a path over all elements), the body of the function,
   * the elements the test is true for, and for a template case the body of the template applied to
   * every element instead of the test.
   */
  @Immutable
  private record ExpressionCase (@NonNull String sID,
                                 @NonNull String sTest,
                                 @NonNull String sFunctionBody,
                                 @NonNull ECount eCount,
                                 @Nullable String sTemplateBody)
  {
    ExpressionCase (@NonNull final String sID, @NonNull final String sTest, @NonNull final String sFunctionBody, final boolean bAfterFirst)
    {
      this (sID, sTest, sFunctionBody, bAfterFirst ? ECount.AFTER_FIRST : ECount.ALL, null);
    }
  }

  /**
   * The body of the template of the cases <code>template-map</code> and <code>template-map-as</code>:
   * a 20-entry map as SchXslt2 builds it.
   *
   * @param bTyped
   *        <code>true</code> for the declared types SchXslt2 writes (<code>as="xs:string"</code> on
   *        the severity, <code>map(xs:string, xs:integer)</code>).
   */
  @NonNull
  private static String _getMapTemplate (final boolean bTyped)
  {
    final StringBuilder aSB = new StringBuilder ("<xsl:variable name=\"m\" as=\"");
    aSB.append (bTyped ? "map(xs:string, xs:integer)" : "map(*)").append ("\"><xsl:map>");
    for (int i = 0; i < 20; ++i)
      aSB.append ("<xsl:map-entry key=\"'d")
         .append (i)
         .append ("'\"><xsl:variable name=\"severity\"")
         .append (bTyped ? " as=\"xs:string\"" : "")
         .append (" select=\"'fatal'\"/><xsl:sequence select=\"f:ns($severity)\"/></xsl:map-entry>");
    aSB.append ("</xsl:map></xsl:variable><xsl:if test=\"map:get($m, 'd3') ge 0\">x</xsl:if>");
    return aSB.toString ();
  }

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
                                                              new ExpressionCase ("preceding-any", "exists(preceding::*)", NS_FUNCTION, true),
                                                              new ExpressionCase ("call-literal", "f:ns('info') ge 0 and $i gt 0", NS_FUNCTION, false),
                                                              new ExpressionCase ("call-literal-inline",
                                                                                  "(index-of(('info', 'warning', 'error', 'fatal'), 'info'), 4)[1] ge 0 and $i gt 0",
                                                                                  NS_FUNCTION,
                                                                                  false),
                                                              new ExpressionCase ("template-literal",
                                                                                  "",
                                                                                  NS_FUNCTION,
                                                                                  ECount.NONE,
                                                                                  "<xsl:if test=\"f:ns('info') ge 5\">x</xsl:if>"),
                                                              new ExpressionCase ("template-map", "", NS_FUNCTION, ECount.ALL, _getMapTemplate (false)),
                                                              new ExpressionCase ("template-map-as",
                                                                                  "",
                                                                                  NS_FUNCTION,
                                                                                  ECount.ALL,
                                                                                  _getMapTemplate (true)));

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
                         " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns:f=\"urn:bench:f\"" +
                         " xmlns:map=\"http://www.w3.org/2005/xpath-functions/map\" xmlns:cbc=\"" +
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
                         "<xsl:variable name=\"i\" select=\"position()\"/>" +
                         (aCase.sTemplateBody () == null ? "<xsl:value-of select=\"count(//*[" + aCase.sTest () + "])\"/>"
                                                         : "<xsl:variable name=\"r\"><xsl:apply-templates select=\"//*\" mode=\"m\"/></xsl:variable>" +
                                                           "<xsl:value-of select=\"string-length($r)\"/>") +
                         "<xsl:text>,</xsl:text>" +
                         "</xsl:for-each>" +
                         "</xsl:template>" +
                         (aCase.sTemplateBody () == null ? "" : "<xsl:template match=\"*\" mode=\"m\">" + aCase.sTemplateBody () + "</xsl:template>") +
                         "</xsl:stylesheet>";
    m_aExecutable = BenchExplain.apply (XsltCompiler.compile (sXslt, new XsltCompileOptions ()));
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
    final int nCount = switch (m_aCase.eCount ())
    {
      case ALL -> m_nSize;
      case AFTER_FIRST -> m_nSize - 2;
      case NONE -> 0;
    };
    final StringBuilder aExpected = new StringBuilder ();
    for (int i = 0; i < OUTER; ++i)
      aExpected.append (nCount).append (',');
    BenchAssert.assertEquals (m_aCase.sID () + " output", aExpected.toString (), aResult);
  }
}
