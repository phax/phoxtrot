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
package com.helger.phoxtrot.xdm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.junit.Test;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

/**
 * Test class for the rules of the XML declaration that {@link XmlDeclaration} applies where the JDK
 * parser does not (the encoding name of a document read from characters, XML 1.0 production 81, and
 * a version number 1.x read as 1.0, section 2.8), on every way a document gets into
 * {@link XdmParser} and {@link XdmStreamReader}. The cases are those of go-xslt
 * (TestNotWellFormed, TestWellFormedNeighbours, TestXMLDeclWithSpaces).
 *
 * @author Philip Helger
 */
public final class XmlDeclarationTest
{
  private interface IReadPath
  {
    @NonNull
    IXdmNode read (@NonNull String sXml) throws XdmParseException, IOException;
  }

  private record NamedPath (String name, IReadPath path)
  {}

  @NonNull
  private static IXdmNode _readStreamed (@NonNull final InputSource aSource) throws XdmParseException
  {
    try (final XdmStreamReader aReader = XdmStreamReader.open (aSource))
    {
      return aReader.readAll ();
    }
  }

  @NonNull
  private static IXdmNode _readFile (final byte @NonNull [] aBytes) throws XdmParseException, IOException
  {
    final Path aFile = Files.createTempFile ("xmldecl", ".xml");
    try
    {
      Files.write (aFile, aBytes);
      return new XdmParser ().parse (aFile);
    }
    finally
    {
      Files.delete (aFile);
    }
  }

  /**
   * @return Every way a document given as text gets in: as characters, and as bytes in the given
   *         encoding.
   */
  @NonNull
  private static List <NamedPath> _getPaths (@NonNull final Charset aCharset)
  {
    return List.of (new NamedPath ("string", s -> new XdmParser ().parse (s)),
                    new NamedPath ("reader", s -> new XdmParser ().parse (new InputSource (new StringReader (s)))),
                    new NamedPath ("stream reader chars", s -> _readStreamed (new InputSource (new StringReader (s)))),
                    new NamedPath ("bytes", s -> new XdmParser ().parse (s.getBytes (aCharset), null)),
                    new NamedPath ("input stream", s -> new XdmParser ().parse (new ByteArrayInputStream (s.getBytes (aCharset)), null)),
                    new NamedPath ("byte source",
                                   s -> new XdmParser ().parse (new InputSource (new ByteArrayInputStream (s.getBytes (aCharset))))),
                    new NamedPath ("file", s -> _readFile (s.getBytes (aCharset))),
                    new NamedPath ("stream reader bytes",
                                   s -> _readStreamed (new InputSource (new ByteArrayInputStream (s.getBytes (aCharset))))));
  }

  private static void _assertRefused (@NonNull final String sXml, @NonNull final List <NamedPath> aPaths)
  {
    for (final NamedPath aPath : aPaths)
      try
      {
        aPath.path ().read (sXml);
        fail (aPath.name () + ": accepted " + sXml);
      }
      catch (final XdmParseException | IOException ex)
      {
        // expected
      }
  }

  private static void _assertAccepted (@NonNull final String sXml,
                                       @NonNull final List <NamedPath> aPaths,
                                       @NonNull final String sStringValue)
  {
    for (final NamedPath aPath : aPaths)
      try
      {
        assertEquals (aPath.name () + ": " + sXml, sStringValue, aPath.path ().read (sXml).getStringValue ());
      }
      catch (final XdmParseException | IOException ex)
      {
        throw new AssertionError (aPath.name () + ": refused " + sXml + ": " + ex.getMessage (), ex);
      }
  }

  @Test
  public void testEncodingNameMustBeEncName ()
  {
    final List <NamedPath> aPaths = _getPaths (StandardCharsets.UTF_8);
    _assertRefused ("<?xml version=\"1.0\" encoding=\"\"?><a/>", aPaths);
    _assertRefused ("<?xml version=\"1.0\" encoding=\" UTF-8\"?><a/>", aPaths);
    _assertRefused ("<?xml version=\"1.0\" encoding=\"8bit\"?><a/>", aPaths);
    _assertRefused ("<?xml version='1.0' encoding='UTF-8 '?><a/>", aPaths);
    _assertRefused ("<?xml version=\"1.0\" encoding=UTF-8?><a/>", aPaths);
    // A '>' inside the literal does not end the declaration
    _assertRefused ("<?xml version=\"1.0\" encoding=\">TF-8\"?>\n<a/>", aPaths);
    _assertRefused ("<?xml version=\"1.0\" encoding=\"UTF>8\"?><a/>", aPaths);
    // The well-formed neighbours
    _assertAccepted ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><a>x</a>", aPaths, "x");
    _assertAccepted ("<?xml\n version = '1.0'\tencoding = 'utf-8' standalone = 'no' ?>\n<a>x</a>", aPaths, "x");
    _assertAccepted ("<?xml version=\"1.0\" standalone=\"yes\"?><a>x</a>", aPaths, "x");
    _assertAccepted ("<?xml version=\"1.0\"?><a>x</a>", aPaths, "x");
  }

  @Test
  public void testEncodingNameOfCharactersOnly () throws XdmParseException
  {
    // A name of the right form is not looked at for characters, also an unknown one
    assertEquals ("x", new XdmParser ().parse ("<?xml version='1.0' encoding='x.y_z-1'?><a>x</a>").getStringValue ());
    // The error is at the start of the document
    try
    {
      new XdmParser ().parse ("<?xml version='1.0' encoding='8bit'?><a/>", "urn:d");
      fail ();
    }
    catch (final XdmParseException ex)
    {
      assertTrue (ex.getMessage (), ex.getMessage ().contains ("'8bit'"));
      final SAXParseException aCause = (SAXParseException) ex.getCause ();
      assertEquals (1, aCause.getLineNumber ());
      assertEquals (1, aCause.getColumnNumber ());
      assertEquals ("urn:d", aCause.getSystemId ());
    }
  }

  @Test
  public void testOtherVersionIsXml10 ()
  {
    for (final Charset aCharset : new Charset [] { StandardCharsets.UTF_8,
                                                   StandardCharsets.ISO_8859_1,
                                                   StandardCharsets.UTF_16,
                                                   StandardCharsets.UTF_16LE,
                                                   StandardCharsets.UTF_16BE })
    {
      final List <NamedPath> aPaths = _getPaths (aCharset);
      // XML 1.0 section 2.8: "it will process it as a 1.0 document"
      _assertAccepted ("<?xml version=\"1.2\"?><a>x</a>", aPaths, "x");
      _assertAccepted ("<?xml version='1.10'?><a>x</a>", aPaths, "x");
      _assertAccepted ("<?xml version=\"1.00\" standalone=\"yes\"?><a>x</a>", aPaths, "x");
      _assertAccepted ("<?xml version = '1.9'\n?><a>x</a>", aPaths, "x");
      // ... as XML 1.0: a character reference that only XML 1.1 allows is refused
      _assertRefused ("<?xml version=\"1.2\"?><a>&#1;</a>", aPaths);
      // Not a VersionNum
      _assertRefused ("<?xml version=\"2.0\"?><a/>", aPaths);
      _assertRefused ("<?xml version=\"1.\"?><a/>", aPaths);
      _assertRefused ("<?xml version=\"1.0a\"?><a/>", aPaths);
      _assertRefused ("<?xml version=\"\"?><a/>", aPaths);
      _assertRefused ("<?xml version=1.2?><a/>", aPaths);
    }
    // After a UTF-8 byte order mark
    _assertAccepted ("\uFEFF<?xml version=\"1.2\"?><a>x</a>", _getPaths (StandardCharsets.UTF_8).subList (3, 8), "x");
  }

  @Test
  public void testOtherVersionKeepsPositions () throws XdmParseException
  {
    final XdmParser aParser = new XdmParser ().setRecordLocations (true);
    // Both declarations have the same length
    final IXdmNode aOther = aParser.parse ("<?xml version=\"1.10\"?><r/>").getChildAtIndex (0);
    final IXdmNode a10 = aParser.parse ("<?xml version=\"1.0\" ?><r/>").getChildAtIndex (0);
    assertEquals (a10.getLine (), aOther.getLine ());
    assertEquals (a10.getColumn (), aOther.getColumn ());
    try (final XdmStreamReader aReader = XdmStreamReader.open (new InputSource (new ByteArrayInputStream ("<?xml version=\"1.10\"?><r/>".getBytes (StandardCharsets.UTF_8))),
                                                               false,
                                                               0,
                                                               null,
                                                               true))
    {
      assertEquals (a10.getColumn (), aReader.readAll ().getChildAtIndex (0).getColumn ());
    }
    final int [] aErrorColumns = new int [2];
    final String [] aErrorDocs = { "<?xml version=\"1.10\"?><a></b>", "<?xml version=\"1.0\" ?><a></b>" };
    for (int i = 0; i < aErrorDocs.length; ++i)
      try
      {
        new XdmParser ().parse (aErrorDocs[i]);
        fail ();
      }
      catch (final XdmParseException ex)
      {
        final SAXParseException aCause = (SAXParseException) ex.getCause ();
        assertNotNull (aCause);
        assertEquals (1, aCause.getLineNumber ());
        aErrorColumns[i] = aCause.getColumnNumber ();
      }
    assertEquals (aErrorColumns[1], aErrorColumns[0]);
  }

  @Test
  public void testXmlDeclarationWithSpaces () throws XdmParseException, IOException
  {
    // White space around the "=" must not hide the encoding
    final byte [] aLatin1 = "<?xml version = \"1.0\" encoding\n=\n'ISO-8859-1'?><a>\u00e9</a>".getBytes (StandardCharsets.ISO_8859_1);
    assertEquals ("\u00e9", new XdmParser ().parse (aLatin1, null).getStringValue ());
    assertEquals ("\u00e9", _readFile (aLatin1).getStringValue ());
    assertEquals ("\u00e9", _readStreamed (new InputSource (new ByteArrayInputStream (aLatin1))).getStringValue ());
    // ... nor the version
    assertEquals ("\u0002",
                  new XdmParser ().parse ("<?xml version = \"1.1\"?><!DOCTYPE a [<!ENTITY e \"&#1;\">]><a>&#2;</a>").getStringValue ());
    assertEquals ("", new XdmParser ().parse ("<?xml version=\"1.1\"?><!DOCTYPE a [<!ENTITY e \"&#1;\">]><a/>").getStringValue ());
  }
}
