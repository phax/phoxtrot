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
package com.helger.phoxtrot.xpath.serialize;

import static com.helger.phoxtrot.xpath.serialize.XPathTestEval.assertError;
import static com.helger.phoxtrot.xpath.serialize.XPathTestEval.evalString;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.StringWriter;

import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Test class for class {@link XdmSerializer}.
 *
 * @author Philip Helger
 */
public final class XdmSerializerTest
{
  @Test
  public void testSequenceNormalisation ()
  {
    assertEquals ("", evalString ("serialize(())"));
    assertEquals ("1 2<a/>3 4", evalString ("serialize((1, 2, parse-xml('<a/>'), 3, 4))"));
    assertEquals ("1|2|<a/>|3", evalString ("serialize((1, 2, parse-xml('<a/>'), 3), map{'item-separator':'|'})"));
    assertEquals ("1 2 3", evalString ("serialize([1, [2, 3]])"));
    assertError ("SENR0001", "serialize(map{})");
    assertError ("SENR0001", "serialize(map:size#1)");
    assertError ("SENR0001", "serialize(parse-xml('<a x=\"1\"/>')/a/@x)");
  }

  @Test
  public void testXml ()
  {
    assertEquals ("<a xmlns=\"u\"><b x=\"&lt;&amp;&#34;\">&lt;&amp;&gt;</b><!--c--><?p d?><c xmlns=\"\"/></a>",
                  evalString ("serialize(parse-xml('<a xmlns=\"u\"><b x=\"&lt;&amp;&quot;\">&lt;&amp;&gt;</b><!--c--><?p d?><c xmlns=\"\"/></a>'))"));
    assertEquals ("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><a/>",
                  evalString ("serialize(parse-xml('<a/>'), map{'omit-xml-declaration':false(), 'standalone':true()})"));
    assertEquals ("<!DOCTYPE a SYSTEM \"a.dtd\"><a/>",
                  evalString ("serialize(parse-xml('<a/>'), map{'doctype-system':'a.dtd'})"));
    assertEquals ("<a>\n  <b>x</b>\n  <c>\n    <d/>\n  </c>\n</a>",
                  evalString ("serialize(parse-xml('<a><b>x</b><c><d/></c></a>'), map{'indent':true()})"));
    assertEquals ("<a><![CDATA[x<y]]></a>",
                  evalString ("serialize(parse-xml('<a>x&lt;y</a>'), parse-xml('<output:serialization-parameters " +
                              "xmlns:output=\"http://www.w3.org/2010/xslt-xquery-serialization\">" +
                              "<output:cdata-section-elements value=\"a\"/></output:serialization-parameters>')/*)"));
    assertEquals ("<a>&#233;</a>", evalString ("serialize(parse-xml('<a>&#233;</a>'), map{'encoding':'US-ASCII'})"));
    assertEquals ("<a>£1</a>", evalString ("serialize(parse-xml('<a>$1</a>'), map{'use-character-maps':map{'$':'£'}})"));
    assertError ("SEPM0009", "serialize(parse-xml('<a/>'), map{'standalone':true()})");
    assertError ("SESU0007", "serialize(parse-xml('<a/>'), map{'encoding':'no-such-encoding'})");
  }

  @Test
  public void testHtmlXhtml ()
  {
    assertEquals ("<!DOCTYPE html><html><head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\">" +
                  "</head><body><br><p></p><input checked></body></html>",
                  evalString ("serialize(parse-xml('<html><head/><body><br/><p/><input checked=\"checked\"/></body></html>'), " +
                              "map{'method':'html', 'html-version':5})"));
    assertEquals ("<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><br /><p></p></body></html>",
                  evalString ("serialize(parse-xml('<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><br/><p/></body></html>'), " +
                              "map{'method':'xhtml'})"));
  }

  @Test
  public void testText ()
  {
    assertEquals ("xy1 2", evalString ("serialize((parse-xml('<a>x<b>y</b><!--c--></a>'), 1, 2), map{'method':'text'})"));
  }

  @Test
  public void testJson ()
  {
    assertEquals ("null", evalString ("serialize((), map{'method':'json'})"));
    assertEquals ("{\"a\":[1,2.5,\"x\\/\\\"\",true,null]}",
                  evalString ("serialize(map{'a':[1, 2.5, 'x/\"', true(), ()]}, map{'method':'json'})"));
    assertEquals ("\"<a\\/>\"", evalString ("serialize(parse-xml('<a/>'), map{'method':'json'})"));
    assertError ("SERE0023", "serialize((1, 2), map{'method':'json'})");
    assertError ("SERE0020", "serialize(0e0 div 0e0, map{'method':'json'})");
    assertError ("SERE0022", "serialize(map{'1':1, 1:2}, map{'method':'json'})");
    assertEquals ("{\"1\":1,\"1\":2}",
                  evalString ("serialize(map{'1':1, 1:2}, map{'method':'json', 'allow-duplicate-names':true()})"));
    assertError ("SERE0021", "serialize(map:size#1, map{'method':'json'})");
  }

  @Test
  public void testAdaptive ()
  {
    assertEquals ("1;\"a\"\"b\";true();1.5e6;Q{http://www.w3.org/2005/xpath-functions/map}size;map:size#1;" +
                  "(anonymous-function)#1;[1,(2,3),()];map{\"k\":<a/>}",
                  evalString ("serialize((1, 'a\"b', true(), 1.5e6, function-name(map:size#1), map:size#1, function($x) { $x }, " +
                              "[1, (2, 3), ()], map{'k':parse-xml('<a/>')}), map{'method':'adaptive', 'item-separator':';'})"));
    assertEquals ("x=\"1\"", evalString ("serialize(parse-xml('<a x=\"1\"/>')/a/@x, map{'method':'adaptive'})"));
  }

  @Test
  public void testParams ()
  {
    assertEquals ("<a>\n  <b/>\n</a>",
                  evalString ("serialize(parse-xml('<a><b/></a>'), parse-xml('<output:serialization-parameters " +
                              "xmlns:output=\"http://www.w3.org/2010/xslt-xquery-serialization\"><output:indent value=\"yes\"/>" +
                              "</output:serialization-parameters>')/*)"));
    assertError ("SEPM0017",
                 "serialize(1, parse-xml('<output:serialization-parameters xmlns:output=\"http://www.w3.org/2010/xslt-xquery-serialization\">" +
                             "<output:indent value=\"maybe\"/></output:serialization-parameters>')/*)");
    assertError ("SEPM0019",
                 "serialize(1, parse-xml('<output:serialization-parameters xmlns:output=\"http://www.w3.org/2010/xslt-xquery-serialization\">" +
                             "<output:indent value=\"yes\"/><output:indent value=\"yes\"/></output:serialization-parameters>')/*)");
    assertError ("XPTY0004", "serialize(1, parse-xml('<a/>')/*)");
    assertError ("XPTY0004", "serialize(1, map{'indent':'yes'})");
    assertError ("SEPM0016", "serialize(1, map{'method':'nonsense'})");
    assertError ("SEPM0016", "serialize(1, map{'use-character-maps':map{'ab':'c'}})");
  }

  @Test
  public void testParamsDefaultNamespace ()
  {
    // Serialization 3.1 section 3.1: the element names of
    // cdata-section-elements are xs:QName values, the method is not affected
    // by the default namespace
    assertEquals ("<a xmlns=\"urn:x\"><b><![CDATA[t]]></b><c>u</c></a>",
                  evalString ("serialize(parse-xml('<a xmlns=\"urn:x\"><b>t</b><c>u</c></a>'), parse-xml('<output:serialization-parameters " +
                              "xmlns:output=\"http://www.w3.org/2010/xslt-xquery-serialization\" xmlns=\"urn:x\"><output:method value=\"xml\"/>" +
                              "<output:cdata-section-elements value=\"b\"/></output:serialization-parameters>')/*)"));
    assertEquals ("<a><b>t</b></a>",
                  evalString ("serialize(parse-xml('<a><b>t</b></a>'), parse-xml('<output:serialization-parameters " +
                              "xmlns:output=\"http://www.w3.org/2010/xslt-xquery-serialization\" xmlns=\"urn:x\">" +
                              "<output:cdata-section-elements value=\"b\"/></output:serialization-parameters>')/*)"));
  }

  @Test
  public void testDoctypeSystemWithBothQuotes ()
  {
    assertEquals ("<!DOCTYPE a SYSTEM 'a\"b'><a/>", evalString ("serialize(parse-xml('<a/>'), map{'doctype-system':'a\"b'})"));
    // Serialization 3.1 section 3: no literal can hold both quote characters
    assertError ("SEPM0016", "serialize(parse-xml('<a/>'), map{'doctype-system':'a\"b''c'})");
  }

  @Test
  public void testEscapingRuns ()
  {
    // Characters written as they are are appended in runs between the escaped ones: runs at the start, in the middle
    // and at the end, escapes next to each other, non-ASCII and a supplementary character
    assertEquals ("<a x=\"1&amp;2&lt;3&gt;4&#34;5&#9;6&#10;7&#13;8\u00e99\">1&amp;2&lt;3&gt;4\t5\n6&#13;7\u00e98\uD800\uDC009</a>",
                  evalString ("serialize(parse-xml('<a x=\"1&amp;2&lt;3&gt;4&quot;5&#9;6&#10;7&#13;8\u00e99\">1&amp;2&lt;3&gt;4&#9;5&#10;6&#13;7\u00e98\uD800\uDC009</a>'))"));
    assertEquals ("<a x=\"&amp;&amp;\">&lt;&lt;</a><b>plain</b><c x=\"\"/>",
                  evalString ("serialize((parse-xml('<a x=\"&amp;&amp;\">&lt;&lt;</a>'), parse-xml('<b>plain</b>'), parse-xml('<c x=\"\"/>')), map{'item-separator':''})"));
    // HTML: '<' and an ampersand before '{' stay in attribute values, CR stays in text
    assertEquals ("<p title=\"a<b&amp;c&{d}\">x&amp;y&#13;z</p>".replace ("&#13;", "\r"),
                  evalString ("serialize(parse-xml('<p title=\"a&lt;b&amp;c&amp;{d}\">x&amp;y&#13;z</p>'), map{'method':'html'})"));
    // Outside the encoding: references within a run
    assertEquals ("<a x=\"a&#233;b\">a&#233;b</a>",
                  evalString ("serialize(parse-xml('<a x=\"a\u00e9b\">a\u00e9b</a>'), map{'encoding':'us-ascii'})"));
  }

  @Test
  public void testCharactersOutsideTheEncoding ()
  {
    // Character references in text and attributes
    assertEquals ("<a x=\"&#233;\">&#233;</a>",
                  evalString ("serialize(parse-xml('<a x=\"\u00e9\">\u00e9</a>'), map{'encoding':'us-ascii'})"));
    // No character references in HTML script and style elements
    // (Serialization 3.1 section 7.1)
    assertError ("SERE0008",
                 "serialize(parse-xml('<html><script>\u00e9</script></html>'), map{'encoding':'us-ascii', 'method':'html'})");
    assertEquals ("<html><script>e</script></html>",
                  evalString ("serialize(parse-xml('<html><script>e</script></html>'), map{'encoding':'us-ascii', 'method':'html'})"));
  }

  @Test
  public void testDisableOutputEscapingOutsideTheEncoding () throws XdmParseException
  {
    final IXdmNode aDoc = new XdmParser ().parse ("<a>&lt;b/&gt;\u00e9</a>");
    final IXdmNode aText = aDoc.getChildAtIndex (0).getChildAtIndex (0);
    aText.setDisableOutputEscaping (true);
    // XSLT 3.0 section 26.2: the request is ignored for a character the
    // encoding cannot represent
    assertEquals ("<a><b/>&#233;</a>",
                  XdmSerializer.serialize (XdmSequence.of (aDoc), new SerializationParams ().setEncoding ("US-ASCII").setOmitXmlDeclaration (true)));
  }

  /**
   * Serialization 3.1 errors: SEPM0004 (section 5, more than an element with standalone or
   * doctype-system), SEPM0016 (section 3, doctype-public of PubidChar characters), SESU0011 (an
   * unsupported normalization form), SERE0008 (section 5.1.3, a name outside the encoding). Ported
   * from go-xslt (TestSerializeAtomicsAsText and TestOutputSpecEncoding, v0.5.2), Apache 2.0.
   */
  @Test
  public void testSerializationErrors ()
  {
    assertError ("SEPM0004", "serialize((parse-xml('<r/>')/r, 1), map{'omit-xml-declaration':false(), 'standalone':true()})");
    assertError ("SEPM0004", "serialize((parse-xml('<r/>')/r, parse-xml('<r/>')/r), map{'doctype-system':'s'})");
    assertError ("SEPM0004", "serialize((parse-xml('<r/>')/r, ' '), map{'doctype-system':'s'})");
    assertError ("SEPM0016", "serialize(parse-xml('<r/>'), map{'doctype-public':'a\"b'})");
    assertError ("SESU0011", "serialize(parse-xml('<r/>'), map{'normalization-form':'NFX'})");
    assertError ("SERE0008", "serialize(parse-xml('<\u00e9/>'), map{'encoding':'us-ascii'})");
    assertError ("SERE0008", "serialize(parse-xml('<r \u00e9=\"1\"/>'), map{'encoding':'us-ascii'})");
    assertError ("SERE0008", "serialize(parse-xml('<\u00e9:r xmlns:\u00e9=\"u\"/>'), map{'encoding':'us-ascii'})");
    assertEquals ("<r/>", evalString ("serialize(parse-xml('<r/>'), map{'doctype-public':'-//X//EN'})"));
  }

  /**
   * The content checks of the html method (Serialization 3.1 section 7.3): SERE0015 for a
   * processing instruction with <code>&gt;</code>, SERE0014 below HTML5 for a character in
   * #x7F-#x9F in text and attribute values (not in comments and processing instructions).
   */
  @Test
  public void testHtmlContentErrors ()
  {
    assertError ("SERE0015", "serialize(parse-xml('<p><?q a>b?></p>'), map{'method':'html'})");
    assertError ("SERE0015", "serialize(parse-xml('<?q a>b?><p/>'), map{'method':'html'})");
    assertEquals ("<p><?q a>b?></p>", evalString ("serialize(parse-xml('<p><?q a>b?></p>'), map{'method':'xml', 'omit-xml-declaration':true()})"));
    assertError ("SERE0014", "serialize(parse-xml('<p>&#x85;</p>'), map{'method':'html', 'html-version':4})");
    assertError ("SERE0014", "serialize(parse-xml('<p a=\"&#x7F;\"/>'), map{'method':'html', 'version':'4.01'})");
    assertError ("SERE0014", "serialize(codepoints-to-string(159), map{'method':'html', 'version':'4.0'})");
    assertEquals ("<p><!--\u0085--></p>", evalString ("serialize(parse-xml('<p><!--' || codepoints-to-string(133) || '--></p>'), map{'method':'html', 'html-version':4})"));
    assertEquals ("<p>&#133;</p>", evalString ("serialize(parse-xml('<p>&#x85;</p>'), map{'method':'html', 'html-version':5})"));
  }

  /**
   * With include-content-type a head element is written as a whole by the incremental serializer:
   * its start tag depends on its children.
   */
  @Test
  public void testIncrementalHead () throws XdmParseException
  {
    final SerializationParams aParams = new SerializationParams ();
    aParams.setMethod (SerializationParams.METHOD_HTML);
    aParams.setIndent (false);
    assertTrue (XdmIncrementalSerializer.isSupported (aParams));
    final IXdmNode aDoc = new XdmParser ().parse ("<html><head><title>t</title></head><body/></html>");
    final IXdmNode aHtml = aDoc.getChildAtIndex (0);
    final StringWriter aSW = new StringWriter ();
    final XdmIncrementalSerializer aSer = new XdmIncrementalSerializer (aParams, aSW);
    assertFalse (aSer.isWrittenWhole (aHtml));
    assertTrue (aSer.isWrittenWhole (aHtml.getChildAtIndex (0)));
    aSer.startElement (aHtml);
    try
    {
      aSer.startElement (aHtml.getChildAtIndex (0));
      fail ();
    }
    catch (final IllegalArgumentException ex)
    {
      // expected
    }
    aSer.writeNode (aHtml.getChildAtIndex (0));
    aSer.writeNode (aHtml.getChildAtIndex (1));
    aSer.endElement ();
    aSer.finish ();
    assertEquals (XdmSerializer.serialize (XdmSequence.of (aDoc), aParams), aSW.toString ());

    aParams.setIncludeContentType (false);
    assertFalse (new XdmIncrementalSerializer (aParams, new StringWriter ()).isWrittenWhole (aHtml.getChildAtIndex (0)));
  }

  /**
   * The html output method (Serialization 3.1 section 7): boolean attributes of HTML5 minimised on
   * their elements, keygen void, script in the XHTML namespace unescaped with HTML5, no document type
   * declaration after text, cdata-section-elements only in XML islands. Ported from go-xslt
   * (TestOutputSpecMarkup, v0.5.2), Apache 2.0.
   */
  @Test
  public void testHtmlCorrections ()
  {
    assertEquals ("<input required hidden><x open=\"open\"></x>",
                  evalString ("serialize((parse-xml('<input required=\"required\" hidden=\"hidden\"/>'), parse-xml('<x open=\"open\"/>')), map{'method':'html', 'html-version':5})"));
    assertEquals ("<p><keygen></p>", evalString ("serialize(parse-xml('<p><keygen/></p>'), map{'method':'html', 'html-version':5})"));
    assertEquals ("<script xmlns=\"http://www.w3.org/1999/xhtml\">a<b</script>",
                  evalString ("serialize(parse-xml('<script xmlns=\"http://www.w3.org/1999/xhtml\">a&lt;b</script>'), map{'method':'html', 'html-version':5})"));
    assertEquals ("x<html></html>", evalString ("serialize(('x', parse-xml('<html/>')), map{'method':'html', 'html-version':5, 'item-separator':''})"));
    assertEquals ("<!DOCTYPE html><html></html>", evalString ("serialize(parse-xml('<html/>'), map{'method':'html', 'html-version':5})"));
    assertEquals ("<p>&lt;<svg xmlns=\"u\"><![CDATA[<]]></svg></p>",
                  evalString ("serialize(parse-xml('<p>&lt;<svg xmlns=\"u\">&lt;</svg></p>'), map{'method':'html', 'cdata-section-elements':(QName('', 'p'), QName('u', 'svg'))})"));
  }
}
