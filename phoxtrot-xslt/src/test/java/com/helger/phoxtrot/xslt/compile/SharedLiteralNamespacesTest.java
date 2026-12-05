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
package com.helger.phoxtrot.xslt.compile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.jspecify.annotations.NonNull;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.bridge.XdmToDom;
import com.helger.phoxtrot.xdm.bridge.XdmToSax;
import com.helger.phoxtrot.xslt.XsltTestHelper;

/**
 * Test class for the namespace declarations that literal result elements of a compilation share
 * ({@link StylesheetCompiler#getSharedLiteralNamespaces}), and for the walks over the result that
 * skip the declarations of a sibling sharing them (DOM and SAX).
 *
 * @author Philip Helger
 */
public final class SharedLiteralNamespacesTest
{
  // p and q come from different templates with the same declarations; the second q is below y,
  // which binds the prefix a to another URI, so it must declare a again
  private static final String SHEET = "<xsl:stylesheet version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform'" +
                                      " xmlns:a='urn:u1'>" +
                                      "<xsl:template match='/'><r><xsl:apply-templates select='//x'/>" +
                                      "<y xmlns:a='urn:u2'><xsl:apply-templates select='//z'/></y></r></xsl:template>" +
                                      "<xsl:template match='x'><p/></xsl:template>" +
                                      "<xsl:template match='z'><q/></xsl:template>" +
                                      XsltTestHelper.END;
  private static final String SOURCE = "<d><x/><z/><x/></d>";

  @NonNull
  private static IXdmNode _run ()
  {
    return XsltTestHelper.run (SHEET, SOURCE, null).principalTree ().getChildAtIndex (0);
  }

  @Test
  public void testShared ()
  {
    final IXdmNode aR = _run ();
    final IXdmNode aP1 = aR.getChildAtIndex (0);
    final IXdmNode aP2 = aR.getChildAtIndex (1);
    final IXdmNode aY = aR.getChildAtIndex (2);
    final IXdmNode aQ = aY.getChildAtIndex (0);
    assertEquals ("q", aQ.getName ().localName ());
    // Different templates, the same declarations: one map
    assertTrue (aP1.isSharingDeclaredNamespaces (aP2));
    assertTrue (aP1.isSharingDeclaredNamespaces (aQ));
    assertTrue (aR.isSharingDeclaredNamespaces (aQ));
    assertFalse (aY.isSharingDeclaredNamespaces (aQ));
  }

  @Test
  public void testDom ()
  {
    final Document aDoc = XdmToDom.toDocument (_run ().getParent ());
    final Element aR = aDoc.getDocumentElement ();
    assertEquals ("urn:u1", aR.getAttribute ("xmlns:a"));
    final Element aP1 = (Element) aR.getChildNodes ().item (0);
    final Element aP2 = (Element) aR.getChildNodes ().item (1);
    assertFalse (aP1.hasAttribute ("xmlns:a"));
    assertFalse (aP2.hasAttribute ("xmlns:a"));
    final Element aY = (Element) aR.getChildNodes ().item (2);
    assertEquals ("urn:u2", aY.getAttribute ("xmlns:a"));
    final Element aQ = (Element) aY.getFirstChild ();
    assertEquals ("urn:u1", aQ.getAttribute ("xmlns:a"));
    assertEquals ("urn:u1", aQ.lookupNamespaceURI ("a"));
  }

  @Test
  public void testSax () throws Exception
  {
    final StringBuilder aSB = new StringBuilder ();
    XdmToSax.emit (_run ().getParent (), new DefaultHandler ()
    {
      @Override
      public void startPrefixMapping (final String sPrefix, final String sUri)
      {
        aSB.append (sPrefix).append ('=').append (sUri).append (' ');
      }

      @Override
      public void startElement (final String sUri, final String sLocalName, final String sQName, final Attributes aAttrs)
      {
        aSB.append ('<').append (sQName).append ("> ");
      }
    }, null);
    assertEquals ("a=urn:u1 <r> <p> <p> a=urn:u2 <y> a=urn:u1 <q> ", aSB.toString ());
  }
}
