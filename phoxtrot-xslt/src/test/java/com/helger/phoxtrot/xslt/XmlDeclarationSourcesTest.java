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
package com.helger.phoxtrot.xslt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.Map;

import javax.xml.transform.TransformerException;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xslt.jaxp.PhoxtrotTransformerFactory;

/**
 * Test class for the XML declaration of documents and stylesheets given as characters: an encoding
 * name that is no <code>EncName</code> (XML 1.0 production 81) is refused, a version number 1.x
 * other than 1.0 and 1.1 is read as 1.0 (section 2.8), for <code>fn:parse-xml</code>,
 * {@link XsltCompiler#compile(String, XsltCompileOptions)} and JAXP stream sources with a reader.
 * The cases are those of go-xslt (TestNotWellFormed, TestWellFormedNeighbours).
 *
 * @author Philip Helger
 */
public final class XmlDeclarationSourcesTest
{
  private static final String [] REFUSED = { "<?xml version=\"1.0\" encoding=\"\"?>",
                                             "<?xml version=\"1.0\" encoding=\" UTF-8\"?>",
                                             "<?xml version=\"1.0\" encoding=\"8bit\"?>",
                                             "<?xml version=\"2.0\"?>" };
  private static final String [] ACCEPTED = { "<?xml\n version = '1.0'\tencoding = 'utf-8' standalone = 'no' ?>\n",
                                              "<?xml version=\"1.0\" standalone=\"yes\"?>",
                                              "<?xml version=\"1.2\"?>",
                                              "<?xml version='1.10' encoding='UTF-8'?>",
                                              "" };
  private static final String COPY = "<xsl:stylesheet version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform'>" +
                                     "<xsl:output method='xml' omit-xml-declaration='yes'/>" +
                                     "<xsl:template match='/'><r><xsl:copy-of select='.'/></r></xsl:template>" +
                                     XsltTestHelper.END;

  @NonNull
  private static String _parseXml (@NonNull final String sXml)
  {
    return XsltTestHelper.transform (XsltTestHelper.SHEET +
                                     "<xsl:output method='xml' omit-xml-declaration='yes'/><xsl:param name='s'/>" +
                                     "<xsl:template name='xsl:initial-template'><xsl:copy-of select='parse-xml($s)'/></xsl:template>" +
                                     XsltTestHelper.END,
                                     null,
                                     Map.of ("s", sXml));
  }

  @NonNull
  private static String _jaxp (@NonNull final String sSheet, @NonNull final String sXml) throws TransformerException
  {
    final StringWriter aSW = new StringWriter ();
    new PhoxtrotTransformerFactory ().newTemplates (new StreamSource (new StringReader (sSheet)))
                                     .newTransformer ()
                                     .transform (new StreamSource (new StringReader (sXml)), new StreamResult (aSW));
    return aSW.toString ();
  }

  @Test
  public void testParseXml ()
  {
    for (final String sDecl : ACCEPTED)
      assertEquals (sDecl, "<a>x</a>", _parseXml (sDecl + "<a>x</a>"));
    for (final String sDecl : REFUSED)
      try
      {
        _parseXml (sDecl + "<a/>");
        fail (sDecl);
      }
      catch (final XPathException ex)
      {
        assertEquals (sDecl, "FODC0006", ex.getCode ());
      }
  }

  @Test
  public void testStylesheet ()
  {
    for (final String sDecl : ACCEPTED)
      assertEquals (sDecl, "<r><a/></r>", XsltTestHelper.transform (sDecl + COPY, "<a/>", null));
    for (final String sDecl : REFUSED)
      try
      {
        XsltCompiler.compile (sDecl + COPY, new XsltCompileOptions ());
        fail (sDecl);
      }
      catch (final XPathException ex)
      {
        assertEquals (sDecl, "XTSE0010", ex.getCode ());
      }
  }

  @Test
  public void testJaxpReaderSources () throws TransformerException
  {
    for (final String sDecl : ACCEPTED)
    {
      assertTrue (sDecl, _jaxp (COPY, sDecl + "<a/>").endsWith ("<r><a/></r>"));
      assertTrue (sDecl, _jaxp (sDecl + COPY, "<a/>").endsWith ("<r><a/></r>"));
    }
    for (final String sDecl : REFUSED)
    {
      try
      {
        _jaxp (COPY, sDecl + "<a/>");
        fail (sDecl);
      }
      catch (final TransformerException ex)
      {
        // expected
      }
      try
      {
        _jaxp (sDecl + COPY, "<a/>");
        fail (sDecl);
      }
      catch (final TransformerException ex)
      {
        // expected
      }
    }
  }
}
