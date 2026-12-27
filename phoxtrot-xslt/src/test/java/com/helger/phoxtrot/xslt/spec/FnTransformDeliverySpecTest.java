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
 */package com.helger.phoxtrot.xslt.spec;

import static com.helger.phoxtrot.xslt.spec.XsltSpecTestHelper.err;
import static com.helger.phoxtrot.xslt.spec.XsltSpecTestHelper.ok;
import static com.helger.phoxtrot.xslt.spec.XsltSpecTestHelper.specRunAll;

import org.junit.Test;

/**
 * fn:transform (F&amp;O 3.1 section 16.3.2): the default delivery format, which is raw for a result
 * whose xsl:output or xsl:result-document says build-tree="no", and the serialization-params
 * option, which applies to the principal result only and in which an empty sequence resets a
 * parameter to its default. Port of rows of go-xslt <code>TestInsTransformOptions</code>
 * (<code>internal/xslt/ins_transform_test.go</code>, 1830491).
 *
 * @author Philip Helger
 */
public final class FnTransformDeliverySpecTest
{
  /** @return The stylesheet with the given body as an XPath string literal in an attribute. */
  private static String _inner (final String sBody)
  {
    final String sSheet = "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\" " +
                          "xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" exclude-result-prefixes=\"xs\">" +
                          sBody +
                          "</xsl:stylesheet>";
    return "'" +
           sSheet.replace ("'", "''").replace ("&", "&amp;").replace ("<", "&lt;").replace ("\"", "&quot;") +
           "'";
  }

  private static String _main (final String sBody)
  {
    return _inner ("<xsl:template name=\"xsl:initial-template\">" + sBody + "</xsl:template>");
  }

  /** @return An outer template that evaluates sAsk with $r bound to the result map. */
  private static String _call (final String sInner, final String sOptions, final String sAsk)
  {
    return "<xsl:template match=\"/\"><xsl:variable name=\"r\" select=\"transform(map{'stylesheet-text':" +
           sInner +
           sOptions +
           "})\"/><xsl:value-of select=\"" +
           sAsk +
           "\"/></xsl:template>";
  }

  @Test
  public void testDeliveryFormat ()
  {
    final String sSec = _inner ("<xsl:output build-tree=\"no\"/><xsl:template name=\"xsl:initial-template\">" +
                                "<xsl:sequence select=\"map{'k':1}\"/>" +
                                "<xsl:result-document href=\"two.xml\" build-tree=\"yes\"><two/></xsl:result-document>" +
                                "<xsl:result-document href=\"three\" method=\"json\"><xsl:sequence select=\"[1, 2]\"/></xsl:result-document>" +
                                "</xsl:template>");
    specRunAll (ok ("documents", _call (_main ("a<b/>"), "", "$r?output instance of document-node(), $r?output/b/name()"), null, "true b"),
                ok ("raw is the default without a tree",
                    _call (sSec,
                           ", 'base-output-uri':'http://e.org/'",
                           "$r('http://e.org/')?k, name($r('http://e.org/two.xml')/*), $r('http://e.org/three')?2"),
                    null,
                    "1 two 2"),
                ok ("a map as raw result",
                    _call (_main ("<xsl:sequence select=\"map{'a':1}, 2, [3]\"/>"),
                           ", 'delivery-format':'raw'",
                           "$r?output[1]?a, $r?output[2], count($r?output), $r?output[3]?1"),
                    null,
                    "1 2 3 3"));
  }

  @Test
  public void testSerializationParams ()
  {
    final String sSer = _main ("<html><head/><b a=\"1\">\u00e9&#x3b1;</b><p/></html>");
    specRunAll (ok ("serialized",
                    _call (sSer, ", 'delivery-format':'serialized'", "contains($r?output, '&lt;meta ')"),
                    null,
                    "true"),
                ok ("a character map",
                    _call (sSer,
                           ", 'delivery-format':'serialized', 'serialization-params':map{'method':'xml', 'omit-xml-declaration':true(), " +
                                 "'use-character-maps':map{'\u00e9':'[e]', '\u03b1':'[a]'}}",
                           "$r?output"),
                    null,
                    "<html><head/><b a=\"1\">[e][a]</b><p/></html>"),
                ok ("the default again",
                    _call (_inner ("<xsl:output omit-xml-declaration=\"yes\" standalone=\"yes\" item-separator=\",\" " +
                                   "cdata-section-elements=\"b\" use-character-maps=\"c\" encoding=\"UTF-16\"/>" +
                                   "<xsl:character-map name=\"c\"><xsl:output-character character=\"x\" string=\"y\"/></xsl:character-map>" +
                                   "<xsl:template name=\"xsl:initial-template\"><a/><b>x</b></xsl:template>"),
                           ", 'delivery-format':'serialized', 'serialization-params':map{'item-separator':(), 'standalone':(), " +
                                                                                     "'cdata-section-elements':(), 'use-character-maps':(), 'encoding':(), 'omit-xml-declaration':()}",
                           "$r?output"),
                    null,
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?><a/><b>x</b>"),
                ok ("indent with exceptions",
                    _call (_main ("<a><b><c/></b><d><e/></d></a>"),
                           ", 'delivery-format':'serialized', 'serialization-params':map{'indent':true(), 'omit-xml-declaration':true(), " +
                                                                                    "'suppress-indentation':[QName('','b')]}",
                           "contains($r?output, '&lt;b&gt;&lt;c/&gt;&lt;/b&gt;'), contains($r?output, '&lt;d&gt;&lt;e/&gt;&lt;/d&gt;')"),
                    null,
                    "true false"),
                ok ("json",
                    _call (_main ("<xsl:sequence select=\"map{'k':[1, true()]}\"/>"),
                           ", 'delivery-format':'serialized', 'serialization-params':map{'method':'json'}",
                           "$r?output"),
                    null,
                    "{\"k\":[1,true]}"),
                err ("a parameter that is no boolean",
                     _call (sSer, ", 'delivery-format':'serialized', 'serialization-params':map{'indent':'yes'}", "count($r)"),
                     null,
                     "XPTY0004"),
                err ("a map as xml",
                     _call (_main ("<xsl:sequence select=\"map{'k':1}\"/>"),
                            ", 'delivery-format':'serialized', 'serialization-params':map{'method':'xml'}",
                            "count($r)"),
                     null,
                     "SENR0001"),
                ok ("only for the principal result",
                    _call (_main ("<a/><xsl:result-document href=\"http://e.org/s\" omit-xml-declaration=\"yes\"><s/></xsl:result-document>"),
                           ", 'delivery-format':'serialized', 'serialization-params':map{'method':'text'}",
                           "$r('http://e.org/s'), '|', $r?output"),
                    null,
                    "<s/> | "),
                err ("an error of serialization",
                     _call (sSer, ", 'delivery-format':'serialized', 'serialization-params':map{'method':'xml', 'normalization-form':'odd'}", "count($r)"),
                     null,
                     "SESU0011"));
  }
}
