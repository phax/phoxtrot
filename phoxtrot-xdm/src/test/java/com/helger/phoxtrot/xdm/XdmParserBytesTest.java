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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.base.charset.EUnicodeBOM;

/**
 * Test class for the byte, stream and file entry points of {@link XdmParser} and the UTF-8
 * decision of {@link XdmParser#getUtf8TextStart(byte[])}.
 *
 * @author Philip Helger
 */
public final class XdmParserBytesTest
{
  private static final byte [] BOM = EUnicodeBOM.BOM_UTF_8.getAllBytes ();

  private static byte @NonNull [] _concat (final byte @NonNull [] a, final byte @NonNull [] b)
  {
    final byte [] ret = new byte [a.length + b.length];
    System.arraycopy (a, 0, ret, 0, a.length);
    System.arraycopy (b, 0, ret, a.length, b.length);
    return ret;
  }

  private static int _start (@NonNull final String sXml)
  {
    return XdmParser.getUtf8TextStart (sXml.getBytes (StandardCharsets.UTF_8));
  }

  @Test
  public void testUtf8TextStart ()
  {
    assertEquals (0, _start ("<a/>"));
    assertEquals (0, _start ("\n<a/>"));
    assertEquals (0, _start ("<?xml version=\"1.0\"?><a/>"));
    assertEquals (0, _start ("<?xml version='1.0' encoding='UTF-8'?><a/>"));
    assertEquals (0, _start ("<?xml version=\"1.0\" encoding = \"utf-8\" standalone=\"yes\"?><a/>"));
    assertEquals (0, _start ("<?xml version=\"1.1\"\nencoding=\"Utf-8\"?><a/>"));
    assertEquals (3, XdmParser.getUtf8TextStart (_concat (BOM, "<a/>".getBytes (StandardCharsets.UTF_8))));
    // Left to the parser
    assertEquals (-1, _start ("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><a/>"));
    assertEquals (-1, _start ("<?xml version=\"1.0\" encoding=\"UTF8\"?><a/>"));
    assertEquals (-1, _start ("<?xml version=\"1.0\" encoding=\"UTF-16\"?><a/>"));
    // Malformed encoding declarations: the parser rejects them, they must not be read as UTF-8
    assertEquals (-1, _start ("<?xml version=\"1.0\" encoding=\"'TF-8\"?><a/>"));
    assertEquals (-1, _start ("<?xml version=\"1.0\" encoding=UTF-8?><a/>"));
    assertEquals (-1, _start ("<?xml version=\"1.0\"" + " ".repeat (600) + "?><a/>"));
    assertEquals (-1, _start ("x<a/>"));
    assertEquals (-1, _start (""));
    assertEquals (-1, XdmParser.getUtf8TextStart (BOM));
    assertEquals (-1, XdmParser.getUtf8TextStart ("<a/>".getBytes (StandardCharsets.UTF_16)));
    assertEquals (-1, XdmParser.getUtf8TextStart ("<a/>".getBytes (StandardCharsets.UTF_16LE)));
    assertEquals (-1, XdmParser.getUtf8TextStart ("<a/>".getBytes (StandardCharsets.UTF_16BE)));
  }

  @Test
  public void testParseBytes () throws XdmParseException
  {
    final XdmParser aParser = new XdmParser ();
    assertEquals ("ä€", aParser.parse ("<a>ä€</a>".getBytes (StandardCharsets.UTF_8), null).getStringValue ());
    assertEquals ("x", aParser.parse (_concat (BOM, "<a>x</a>".getBytes (StandardCharsets.UTF_8)), null).getStringValue ());
    // Another encoding is decoded by the parser
    assertEquals ("ä",
                  aParser.parse ("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><a>ä</a>".getBytes (StandardCharsets.ISO_8859_1),
                                 null)
                         .getStringValue ());
    assertEquals ("ä", aParser.parse ("<a>ä</a>".getBytes (StandardCharsets.UTF_16), null).getStringValue ());
    // A U+FFFD of the document itself is kept
    assertEquals ("�", aParser.parse ("<a>�</a>".getBytes (StandardCharsets.UTF_8), null).getStringValue ());
    // A malformed sequence is refused as the parser refuses it
    try
    {
      aParser.parse (new byte [] { '<', 'a', '>', (byte) 0xc3, '<', '/', 'a', '>' }, null);
      fail ();
    }
    catch (final XdmParseException ex)
    {
      // expected
    }
    assertEquals ("urn:doc", aParser.parse ("<a/>".getBytes (StandardCharsets.UTF_8), "urn:doc").getDocumentUri ());
  }

  @Test
  public void testParseUtf8 () throws XdmParseException
  {
    final XdmParser aParser = new XdmParser ();
    assertEquals ("ä€", aParser.parseUtf8 ("<a>ä€</a>".getBytes (StandardCharsets.UTF_8), null).getStringValue ());
    assertEquals ("x", aParser.parseUtf8 (_concat (BOM, "<a>x</a>".getBytes (StandardCharsets.UTF_8)), null).getStringValue ());
    // UTF-8 whatever the XML declaration says
    assertEquals ("ä",
                  aParser.parseUtf8 ("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><a>ä</a>".getBytes (StandardCharsets.UTF_8),
                                     null)
                         .getStringValue ());
    // A U+FFFD of the document itself is kept
    assertEquals ("\uFFFD", aParser.parseUtf8 ("<a>\uFFFD</a>".getBytes (StandardCharsets.UTF_8), null).getStringValue ());
    // A malformed sequence is refused as the parser refuses it, also with another declared encoding
    for (final String sDecl : new String [] { "", "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>" })
      try
      {
        aParser.parseUtf8 (_concat (sDecl.getBytes (StandardCharsets.UTF_8),
                                    new byte [] { '<', 'a', '>', (byte) 0xc3, '<', '/', 'a', '>' }),
                           null);
        fail (sDecl);
      }
      catch (final XdmParseException ex)
      {
        // expected
      }
    assertEquals ("urn:doc", aParser.parseUtf8 ("<a/>".getBytes (StandardCharsets.UTF_8), "urn:doc").getDocumentUri ());
  }

  /** A stream that records whether it was closed. */
  private static final class CloseRecordingStream extends ByteArrayInputStream
  {
    private boolean m_bClosed;

    CloseRecordingStream (final byte @NonNull [] aBytes)
    {
      super (aBytes);
    }

    @Override
    public void close ()
    {
      m_bClosed = true;
    }
  }

  @Test
  public void testParseStream () throws XdmParseException
  {
    final CloseRecordingStream aIS = new CloseRecordingStream ("<a>s</a>".getBytes (StandardCharsets.UTF_8));
    assertEquals ("s", new XdmParser ().parse (aIS, null).getStringValue ());
    assertFalse (aIS.m_bClosed);
  }

  @Test
  public void testParsePath () throws IOException, XdmParseException
  {
    final Path aFile = Files.createTempFile ("phoxtrot", ".xml");
    try
    {
      Files.write (aFile, "<a>fä</a>".getBytes (StandardCharsets.UTF_8));
      final IXdmNode aDoc = new XdmParser ().parse (aFile);
      assertEquals ("fä", aDoc.getStringValue ());
      assertEquals (aFile.toUri ().toString (), aDoc.getDocumentUri ());
      assertEquals ("urn:given", new XdmParser ().parse (aFile, "urn:given").getDocumentUri ());
    }
    finally
    {
      Files.delete (aFile);
    }
    // A missing file is reported by the parser, as before
    try
    {
      new XdmParser ().parse (aFile);
      fail ();
    }
    catch (final XdmParseException ex)
    {
      // expected
    }
  }
}
