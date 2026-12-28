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
package com.helger.phoxtrot.xslt.ext.evaluate;

import org.junit.Test;

import com.helger.phoxtrot.xslt.XsltTestHelper;

import static org.junit.Assert.assertEquals;

/**
 * Test class for class {@link EvaluateExtension}.
 *
 * @author Philip Helger
 */
public final class EvaluateExtensionTest
{
  @Test
  public void testEvaluate ()
  {
    assertEquals ("7", XsltTestHelper.text ("<xsl:template name='xsl:initial-template'><xsl:evaluate xpath=\"'3 + 4'\"/></xsl:template>", null));
    assertEquals ("b",
                  XsltTestHelper.text ("<xsl:template name='xsl:initial-template'><xsl:variable name='d'><a><b/></a></xsl:variable>" +
                                       "<xsl:evaluate xpath=\"'name(a/*)'\" context-item='$d'/></xsl:template>",
                                       null));
  }

  @Test
  public void testParams ()
  {
    assertEquals ("5",
                  XsltTestHelper.text ("<xsl:template name='xsl:initial-template'><xsl:evaluate xpath=\"'$x + $y'\" with-params='map{xs:QName(\"y\"): 3}'>" +
                                       "<xsl:with-param name='x' select='2'/></xsl:evaluate></xsl:template>",
                                       null));
  }

  @Test
  public void testErrors ()
  {
    assertEquals ("XTDE3160",
                  XsltTestHelper.errorCode (XsltTestHelper.SHEET + "<xsl:template name='xsl:initial-template'><xsl:evaluate xpath=\"'1 +'\"/></xsl:template>" + XsltTestHelper.END, null));
    assertEquals ("XTDE3160",
                  XsltTestHelper.errorCode (XsltTestHelper.SHEET + "<xsl:template name='xsl:initial-template'><xsl:evaluate xpath=\"'current()'\"/></xsl:template>" + XsltTestHelper.END, null));
    assertEquals ("XTTE3210",
                  XsltTestHelper.errorCode (XsltTestHelper.SHEET + "<xsl:template name='xsl:initial-template'><xsl:evaluate xpath=\"'.'\" context-item='1, 2'/></xsl:template>" + XsltTestHelper.END,
                                            null));
    assertEquals ("XTTE3165",
                  XsltTestHelper.errorCode (XsltTestHelper.SHEET + "<xsl:template name='xsl:initial-template'><xsl:evaluate xpath=\"'1'\" with-params='1'/></xsl:template>" + XsltTestHelper.END,
                                            null));
    assertEquals ("XTTE3165",
                  XsltTestHelper.errorCode (XsltTestHelper.SHEET + "<xsl:template name='xsl:initial-template'><xsl:evaluate xpath=\"'1'\" with-params='map{\"x\": 1}'/></xsl:template>" + XsltTestHelper.END,
                                            null));
    assertEquals ("XPTY0004",
                  XsltTestHelper.errorCode (XsltTestHelper.SHEET + "<xsl:template name='xsl:initial-template'><xsl:evaluate xpath=\"'2 + 2'\" as='xs:string'/></xsl:template>" + XsltTestHelper.END,
                                            null));
    // document() is not in the static context of the target expression (XSLT 3.0 section 10.4.1)
    assertEquals ("XTDE3160",
                  XsltTestHelper.errorCode (XsltTestHelper.SHEET +
                                            "<xsl:template name='xsl:initial-template'><xsl:variable name='e'>document('urn:x')</xsl:variable>" +
                                            "<xsl:evaluate xpath='$e'/></xsl:template>" +
                                            XsltTestHelper.END,
                                            null));
    assertEquals ("XPDY0002",
                  XsltTestHelper.errorCode (XsltTestHelper.SHEET + "<xsl:template name='xsl:initial-template'><xsl:evaluate xpath=\"'position()'\"/></xsl:template>" + XsltTestHelper.END, null));
  }

  /**
   * XSLT 3.0 section 10.4.1: the XSLT-defined functions of appendix G.2 in the fn namespace are not
   * in the static context of the target expression (a call is a static error, so XTDE3160), the
   * ones that F&amp;O 3.1 defines too are.
   */
  @Test
  public void testXsltDefinedFunctions ()
  {
    for (final String sCall : new String [] { "accumulator-after('a')",
                                              "accumulator-before('a')",
                                              "available-system-properties()",
                                              "copy-of()",
                                              "copy-of(1)",
                                              "current()",
                                              "current-group()",
                                              "current-grouping-key()",
                                              "current-merge-group()",
                                              "current-merge-group('a')",
                                              "current-merge-key()",
                                              "current-output-uri()",
                                              "document('urn:x')",
                                              "document('urn:x', /)",
                                              "element-available('xsl:if')",
                                              "function-available('concat')",
                                              "function-available('concat', 2)",
                                              "key('k', 'v')",
                                              "key('k', 'v', /)",
                                              "regex-group(1)",
                                              "snapshot()",
                                              "snapshot(1)",
                                              "stream-available('urn:x')",
                                              "system-property('xsl:version')",
                                              "type-available('xs:string')",
                                              "unparsed-entity-public-id('e')",
                                              "unparsed-entity-public-id('e', /)",
                                              "unparsed-entity-uri('e')",
                                              "unparsed-entity-uri('e', /)" })
      assertEquals (sCall,
                    "XTDE3160",
                    XsltTestHelper.errorCode (XsltTestHelper.SHEET +
                                              "<xsl:key name='k' match='*' use='.'/><xsl:accumulator name='a' initial-value='0'>" +
                                              "<xsl:accumulator-rule match='*' select='0'/></xsl:accumulator>" +
                                              "<xsl:template match='/'><xsl:variable name='e'>" +
                                              sCall +
                                              "</xsl:variable><xsl:evaluate xpath='$e' context-item='/'/></xsl:template>" +
                                              XsltTestHelper.END,
                                              "<r/>"));
    // Defined in F&O 3.1 as well
    assertEquals ("true",
                  XsltTestHelper.text ("<xsl:template name='xsl:initial-template'><xsl:variable name='e'>collation-key('a') instance of xs:base64Binary</xsl:variable>" +
                                       "<xsl:evaluate xpath='$e'/></xsl:template>",
                                       null));
    assertEquals ("[1]",
                  XsltTestHelper.text ("<xsl:template name='xsl:initial-template'><xsl:variable name='e'>xml-to-json(json-to-xml('[1]'))</xsl:variable>" +
                                       "<xsl:evaluate xpath='$e'/></xsl:template>",
                                       null));
  }

  @Test
  public void testSystemProperty ()
  {
    assertEquals ("yes", XsltTestHelper.text ("<xsl:template name='xsl:initial-template'><xsl:value-of select=\"system-property('xsl:supports-dynamic-evaluation')\"/></xsl:template>", null));
  }
}
