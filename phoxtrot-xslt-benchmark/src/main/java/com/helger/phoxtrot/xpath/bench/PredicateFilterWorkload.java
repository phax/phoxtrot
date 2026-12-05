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
 * Predicate filters over a node list, as the parameter replacement of SchXslt's
 * <code>expand.xsl</code> does them (suggestion S57): a document of <code>n</code> elements
 * <code>&lt;p name="param<i>i</i>" value="v<i>i</i>"/&gt;</code>, all of them in
 * <code>$all</code> (a key lookup), and an XSLT 1.0 stylesheet that filters <code>$all</code> once
 * per element in a loop over all elements, repeated for the first {@link #OUTER} elements, so
 * {@link #OUTER} x n filters over n nodes. The case is the filter:
 * <ul>
 * <li><code>attr-var</code>: <code>$all[@name = $s]</code>, <code>$s</code> the name as a
 * string</li>
 * <li><code>attr-substring</code>: <code>$all[@name = substring($param, 2)]</code>,
 * <code>$param</code> a string</li>
 * <li><code>attr-substring-tree</code>: as <code>attr-substring</code>, <code>$param</code> a
 * temporary tree (as in <code>expand.xsl</code>)</li>
 * <li><code>string-attr-var</code>: <code>$all[string(@name) = $s]</code></li>
 * <li><code>attr-literal</code>: <code>$all[@name = 'param<i>n-1</i>']</code>, the same for the
 * whole loop</li>
 * <li><code>count-attr</code>: <code>count($all[@name])</code>, the same for the whole loop</li>
 * <li><code>param-unread</code>: <code>$all[@name = $s]/@value</code> in a variable that is
 * passed with <code>xsl:with-param</code> to a named template, which reads it only under a
 * condition that is never true (suggestion S59)</li>
 * <li><code>param-read</code>: as <code>param-unread</code>, the condition always true</li>
 * <li><code>variable-unread</code>: as <code>param-unread</code>, but the variable is read under
 * the condition in the same template</li>
 * </ul>
 * Measured: one transformation including the serialisation of the text result; not measured:
 * generating and parsing the document and compiling the stylesheet.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class PredicateFilterWorkload implements IWorkload
{
  /** The number of elements the outer loop runs over. */
  public static final int OUTER = 40;

  /** The number of elements of the document of the JMH benchmark, as many as BII core has parameters. */
  public static final int DEFAULT_SIZE = 457;

  /**
   * One case: the instructions in the inner loop and how the expected output of one inner
   * iteration is computed.
   */
  @Immutable
  private record FilterCase (@NonNull String sID, @NonNull String sBody, @NonNull Kind eKind)
  {}

  private enum Kind
  {
    /** The value of the element of the inner loop. */
    OWN_VALUE,
    /** The value of the last element. */
    LAST_VALUE,
    /** The number of elements. */
    COUNT,
    /** Nothing. */
    NONE
  }

  /** The variable of the template parameter cases. */
  private static final String REPLACEMENT = "<xsl:variable name=\"s\" select=\"string(@name)\"/>" +
                                            "<xsl:variable name=\"replacement\" select=\"$all[@name = $s]/@value\"/>";

  /** Pass the variable of the template parameter cases to the template that reads it if the condition is true. */
  @NonNull
  private static String _callUse (@NonNull final String sCondition)
  {
    return REPLACEMENT +
           "<xsl:call-template name=\"use\">" +
           "<xsl:with-param name=\"r\" select=\"$replacement\"/>" +
           "<xsl:with-param name=\"c\" select=\"" +
           sCondition +
           "\"/>" +
           "</xsl:call-template>";
  }

  private static final String SEPARATOR = "<xsl:text>,</xsl:text>";

  private static final List <FilterCase> CASES = List.of (new FilterCase ("attr-var",
                                                                          "<xsl:variable name=\"s\" select=\"string(@name)\"/>" +
                                                                                      "<xsl:value-of select=\"$all[@name = $s]/@value\"/>",
                                                                          Kind.OWN_VALUE),
                                                          new FilterCase ("attr-substring",
                                                                          "<xsl:variable name=\"param\" select=\"concat('$', @name)\"/>" +
                                                                                            "<xsl:value-of select=\"$all[@name = substring($param, 2)]/@value\"/>",
                                                                          Kind.OWN_VALUE),
                                                          new FilterCase ("attr-substring-tree",
                                                                          "<xsl:variable name=\"param\"><xsl:choose>" +
                                                                                                 "<xsl:when test=\"@name\"><xsl:value-of select=\"concat('$', @name)\"/></xsl:when>" +
                                                                                                 "<xsl:otherwise>$</xsl:otherwise>" +
                                                                                                 "</xsl:choose></xsl:variable>" +
                                                                                                 "<xsl:value-of select=\"$all[@name = substring($param, 2)]/@value\"/>",
                                                                          Kind.OWN_VALUE),
                                                          new FilterCase ("string-attr-var",
                                                                          "<xsl:variable name=\"s\" select=\"string(@name)\"/>" +
                                                                                             "<xsl:value-of select=\"$all[string(@name) = $s]/@value\"/>",
                                                                          Kind.OWN_VALUE),
                                                          new FilterCase ("attr-literal",
                                                                          "<xsl:value-of select=\"$all[@name = $last]/@value\"/>",
                                                                          Kind.LAST_VALUE),
                                                          new FilterCase ("count-attr",
                                                                          "<xsl:value-of select=\"count($all[@name])\"/>",
                                                                          Kind.COUNT),
                                                          new FilterCase ("param-unread", _callUse ("@name = 'none'"), Kind.NONE),
                                                          new FilterCase ("param-read", _callUse ("@name != 'none'"), Kind.OWN_VALUE),
                                                          new FilterCase ("variable-unread",
                                                                          REPLACEMENT +
                                                                                             "<xsl:if test=\"@name = 'none'\"><xsl:value-of select=\"$replacement\"/></xsl:if>",
                                                                          Kind.NONE));

  private final FilterCase m_aCase;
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
  public PredicateFilterWorkload (@NonNull final String sCase, final int nSize) throws Exception
  {
    final FilterCase aCase = _getCaseOrNull (sCase);
    if (aCase == null)
      throw new IllegalArgumentException ("Unknown predicate filter case '" + sCase + "'");
    m_aCase = aCase;
    m_nSize = nSize;
    final StringBuilder aXml = new StringBuilder ("<root>");
    for (int i = 0; i < nSize; ++i)
      aXml.append ("<p name=\"param").append (i).append ("\" value=\"v").append (i).append ("\"/>");
    aXml.append ("</root>");
    m_aDoc = BenchData.parse (aXml.toString ().getBytes (StandardCharsets.UTF_8), "urn:bench:params.xml");
    // The literal of attr-literal is a global constant, so that the stylesheet stays the same for every size
    final String sXslt = "<xsl:stylesheet version=\"1.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">" +
                         "<xsl:output method=\"text\"/>" +
                         "<xsl:key name=\"params\" match=\"p\" use=\"generate-id(..)\"/>" +
                         "<xsl:variable name=\"last\" select=\"'param" +
                         (nSize - 1) +
                         "'\"/>" +
                         "<xsl:template match=\"/\">" +
                         "<xsl:variable name=\"all\" select=\"key('params', generate-id(root))\"/>" +
                         "<xsl:for-each select=\"root/p[position() &lt;= " +
                         OUTER +
                         "]\">" +
                         "<xsl:for-each select=\"/root/p\">" +
                         aCase.sBody () +
                         SEPARATOR +
                         "</xsl:for-each>" +
                         "</xsl:for-each>" +
                         "</xsl:template>" +
                         "<xsl:template name=\"use\"><xsl:param name=\"r\"/><xsl:param name=\"c\"/>" +
                         "<xsl:if test=\"$c\"><xsl:value-of select=\"$r\"/></xsl:if>" +
                         "</xsl:template>" +
                         "</xsl:stylesheet>";
    m_aExecutable = BenchExplain.apply (XsltCompiler.compile (sXslt, new XsltCompileOptions ()));
  }

  @Nullable
  private static FilterCase _getCaseOrNull (@Nullable final String sID)
  {
    for (final FilterCase aCase : CASES)
      if (aCase.sID ().equals (sID))
        return aCase;
    return null;
  }

  /** @return The IDs of all cases in their order. Never <code>null</code>. */
  @NonNull
  public static List <String> getAllCaseIDs ()
  {
    return CASES.stream ().map (FilterCase::sID).toList ();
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
    final StringBuilder aExpected = new StringBuilder ();
    final int nOuter = Math.min (OUTER, m_nSize);
    for (int nOut = 0; nOut < nOuter; ++nOut)
      for (int i = 0; i < m_nSize; ++i)
      {
        switch (m_aCase.eKind ())
        {
          case OWN_VALUE -> aExpected.append ('v').append (i);
          case LAST_VALUE -> aExpected.append ('v').append (m_nSize - 1);
          case COUNT -> aExpected.append (m_nSize);
          case NONE -> {
            // Nothing but the separator
          }
        }
        aExpected.append (',');
      }
    BenchAssert.assertEquals (m_aCase.sID () + " output", aExpected.toString (), aResult);
  }
}
