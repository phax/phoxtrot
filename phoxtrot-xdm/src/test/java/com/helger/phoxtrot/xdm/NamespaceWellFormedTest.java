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
 */package com.helger.phoxtrot.xdm;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.StringReader;

import org.jspecify.annotations.NonNull;
import org.junit.Test;
import org.xml.sax.InputSource;

/**
 * Both readers refuse a document that is not namespace-well-formed (Namespaces in XML 1.0 section
 * 7). The JDK parsers already refuse undeclared prefixes, duplicate attributes and reserved
 * prefixes; a leading colon in a name and a colon in a processing instruction target are checked
 * by phoxtrot. Port of go-xslt <code>internal/xmltree/nswf_test.go</code> (343440b).
 *
 * @author Philip Helger
 */
public final class NamespaceWellFormedTest
{
  private static void _assertRefusedByTree (@NonNull final String sXml, @NonNull final String sPart)
  {
    try
    {
      new XdmParser ().parse (sXml);
      fail ("tree: " + sXml);
    }
    catch (final XdmParseException ex)
    {
      assertTrue (sXml + ": " + ex.getMessage (), ex.getMessage ().contains (sPart));
    }
  }

  private static void _assertRefusedByStream (@NonNull final String sXml, @NonNull final String sPart)
  {
    try (final XdmStreamReader aReader = XdmStreamReader.open (new InputSource (new StringReader (sXml))))
    {
      aReader.readAll ();
      fail ("stream: " + sXml);
    }
    catch (final XdmParseException ex)
    {
      assertTrue (sXml + ": " + ex.getMessage (), ex.getMessage ().contains (sPart));
    }
  }

  private static void _assertAccepted (@NonNull final String sXml) throws XdmParseException
  {
    assertNotNull (new XdmParser ().parse (sXml));
    try (final XdmStreamReader aReader = XdmStreamReader.open (new InputSource (new StringReader (sXml))))
    {
      assertNotNull (aReader.readAll ());
    }
  }

  @Test
  public void testRefused ()
  {
    for (final String [] aRow : new String [] [] { { "<:a/>", "':a'" },
                                                   { "<a><b :c=''/></a>", "':c'" },
                                                   { "<a>\n<?p:q r?></a>", "'p:q'" },
                                                   { "<?p:q r?><a/>", "'p:q'" } })
    {
      _assertRefusedByTree (aRow[0], aRow[1]);
      _assertRefusedByStream (aRow[0], aRow[1]);
    }
    // Refused by the JDK parsers themselves
    for (final String sXml : new String [] { "<a: />", "<x:a/>", "<a x:b='1'/>", "<a b='1' b='2'/>", "<a xmlns:xml='u'/>" })
    {
      _assertRefusedByTree (sXml, "Failed to parse XML");
      _assertRefusedByStream (sXml, "Failed to parse XML");
    }
  }

  @Test
  public void testAccepted () throws XdmParseException
  {
    _assertAccepted ("<x:a xmlns:x='u' x:b=''><x:a/></x:a>");
    _assertAccepted ("<a xml:lang='de' xml:space='preserve'/>");
    _assertAccepted ("<a>\n<?p r?><?q a:b?></a>");
    _assertAccepted ("<a xmlns:x='u' xmlns='u' x:c='1' c='2'/>");
  }
}
