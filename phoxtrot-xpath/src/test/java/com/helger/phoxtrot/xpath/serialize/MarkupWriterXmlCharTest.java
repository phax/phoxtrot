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

import static org.junit.Assert.assertEquals;

import java.io.StringWriter;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * The characters an XML version does not allow (Serialization 3.1 section 5.1.1, SERE0006) in
 * every construct the xml and xhtml methods write: text, attribute values, comments, processing
 * instructions, text with disable-output-escaping and CDATA sections, through
 * {@link XdmSerializer} and {@link XdmIncrementalSerializer}.
 *
 * @author Philip Helger
 */
public final class MarkupWriterXmlCharTest
{
  private static final String TEXT = "text";
  private static final String ATTRIBUTE = "attribute";
  private static final String COMMENT = "comment";
  private static final String PI = "pi";
  private static final String DOE = "doe";
  private static final String CDATA = "cdata";
  private static final String [] CONSTRUCTS = { TEXT, ATTRIBUTE, COMMENT, PI, DOE, CDATA };

  /**
   * @return A document with an element <code>a</code> that holds the string in the given
   *         construct.
   */
  @NonNull
  private static IXdmNode _createDocument (@NonNull final String sConstruct, @NonNull final String s)
  {
    final IXdmNode aDoc = IXdmNode.createDocument ();
    final IXdmNode aElement = IXdmNode.createElement (new XdmQName ("a"));
    aDoc.appendChild (aElement);
    switch (sConstruct)
    {
      case ATTRIBUTE:
        aElement.addAttribute (IXdmNode.createAttribute (new XdmQName ("x"), s));
        break;
      case COMMENT:
        aElement.appendChild (IXdmNode.createComment (s));
        break;
      case PI:
        aElement.appendChild (IXdmNode.createProcessingInstruction ("pi", s));
        break;
      case DOE:
      {
        final IXdmNode aText = IXdmNode.createText (s);
        aText.setDisableOutputEscaping (true);
        aElement.appendChild (aText);
        break;
      }
      default:
        aElement.appendChild (IXdmNode.createText (s));
        break;
    }
    return aDoc;
  }

  @NonNull
  private static SerializationParams _params (@NonNull final String sMethod,
                                              @NonNull final String sVersion,
                                              @NonNull final String sConstruct)
  {
    final SerializationParams ret = new SerializationParams ().setMethod (sMethod)
                                                                 .setVersion (sVersion)
                                                                 .setIncludeContentType (false);
    if (CDATA.equals (sConstruct))
      ret.addCdataSectionElement (new XdmQName ("a"));
    return ret;
  }

  /**
   * @return The output, or the error code prefixed with <code>error:</code>.
   */
  @NonNull
  private static String _serialize (@NonNull final String sMethod,
                                    @NonNull final String sVersion,
                                    @NonNull final String sConstruct,
                                    @NonNull final String s)
  {
    try
    {
      return XdmSerializer.serialize (XdmSequence.of (_createDocument (sConstruct, s)), _params (sMethod, sVersion, sConstruct));
    }
    catch (final XPathException ex)
    {
      return "error:" + ex.getCode ();
    }
  }

  /**
   * @return The output of the incremental serializer, the element opened with its start tag and
   *         its child written as a node, or the error code prefixed with <code>error:</code>.
   */
  @NonNull
  private static String _serializeIncrementally (@NonNull final String sMethod,
                                                 @NonNull final String sVersion,
                                                 @NonNull final String sConstruct,
                                                 @NonNull final String s)
  {
    final IXdmNode aElement = _createDocument (sConstruct, s).getChildAtIndex (0);
    final StringWriter aSW = new StringWriter ();
    try
    {
      final XdmIncrementalSerializer aSer = new XdmIncrementalSerializer (_params (sMethod, sVersion, sConstruct), aSW);
      aSer.startElement (aElement);
      for (int i = 0; i < aElement.getChildCount (); ++i)
        aSer.writeNode (aElement.getChildAtIndex (i));
      aSer.endElement ();
      aSer.finish ();
      return aSW.toString ();
    }
    catch (final XPathException ex)
    {
      return "error:" + ex.getCode ();
    }
  }

  private static void _assertBoth (@NonNull final String sExpected,
                                   @NonNull final String sMethod,
                                   @NonNull final String sVersion,
                                   @NonNull final String sConstruct,
                                   @NonNull final String s)
  {
    final String sMsg = sMethod + " " + sVersion + " " + sConstruct + " " + s.codePoints ().boxed ().toList ();
    assertEquals (sMsg, sExpected, _serialize (sMethod, sVersion, sConstruct, s));
    assertEquals (sMsg + " (incremental)", sExpected, _serializeIncrementally (sMethod, sVersion, sConstruct, s));
  }

  /** With XML 1.0, a non-whitespace C0 control character cannot be written in any construct. */
  @Test
  public void testXml10C0Control ()
  {
    for (final String sMethod : new String [] { SerializationParams.METHOD_XML, SerializationParams.METHOD_XHTML })
      for (final String sConstruct : CONSTRUCTS)
        for (final int cp : new int [] { 0x1, 0x8, 0xB, 0xC, 0xE, 0x1F })
          _assertBoth ("error:SERE0006", sMethod, "1.0", sConstruct, "x" + (char) cp + "y");
  }

  /**
   * No XML version allows U+0000, U+FFFE, U+FFFF or a surrogate without its pair, in any
   * construct.
   */
  @Test
  public void testNoXmlCharacter ()
  {
    for (final String sVersion : new String [] { "1.0", "1.1" })
      for (final String sConstruct : CONSTRUCTS)
        for (final int cp : new int [] { 0x0, 0xD800, 0xDFFF, 0xFFFE, 0xFFFF })
          _assertBoth ("error:SERE0006", SerializationParams.METHOD_XML, sVersion, sConstruct, "x" + (char) cp + "y");
  }

  /**
   * With XML 1.1, the C0 controls and the C1 controls other than NEL are RestrictedChar: allowed
   * as character references in text and attribute values (in a CDATA section between two
   * sections), but not in comments and processing instructions, which take no character references,
   * nor in text with disable-output-escaping, which is written without references.
   */
  @Test
  public void testXml11RestrictedChar ()
  {
    for (final int cp : new int [] { 0x1, 0x1F, 0x7F, 0x80, 0x84, 0x86, 0x9F })
    {
      final String s = "x" + (char) cp + "y";
      final String sRef = "x&#" + cp + ";y";
      _assertBoth ("<a>" + sRef + "</a>", SerializationParams.METHOD_XML, "1.1", TEXT, s);
      _assertBoth ("<a x=\"" + sRef + "\"/>", SerializationParams.METHOD_XML, "1.1", ATTRIBUTE, s);
      _assertBoth ("error:SERE0006", SerializationParams.METHOD_XML, "1.1", DOE, s);
      _assertBoth ("error:SERE0006", SerializationParams.METHOD_XHTML, "1.1", DOE, s);
      _assertBoth ("<a><![CDATA[x]]>&#" + cp + ";<![CDATA[y]]></a>", SerializationParams.METHOD_XML, "1.1", CDATA, s);
      _assertBoth ("error:SERE0006", SerializationParams.METHOD_XML, "1.1", COMMENT, s);
      _assertBoth ("error:SERE0006", SerializationParams.METHOD_XML, "1.1", PI, s);
      _assertBoth ("error:SERE0006", SerializationParams.METHOD_XHTML, "1.1", COMMENT, s);
    }
  }

  /**
   * What the XML version allows literally stays literal in comments, processing instructions and
   * text with disable-output-escaping: with XML 1.0 the C1 controls, with both versions NEL, LINE
   * SEPARATOR, tab, LF and CR and a supplementary character.
   */
  @Test
  public void testAllowedLiterally ()
  {
    for (final String sConstruct : new String [] { COMMENT, PI, DOE })
    {
      final String sStart = COMMENT.equals (sConstruct) ? "<!--" : PI.equals (sConstruct) ? "<?pi " : "";
      final String sEnd = COMMENT.equals (sConstruct) ? "-->" : PI.equals (sConstruct) ? "?>" : "";
      final String s10 = "x\u0080\u009F\u0085\u2028\t\n\r\uD83D\uDE00y";
      _assertBoth ("<a>" + sStart + s10 + sEnd + "</a>",
                   SerializationParams.METHOD_XML,
                   "1.0",
                   sConstruct,
                   s10);
      final String s11 = "x\u0085\u2028\t\n\r\uD83D\uDE00y";
      _assertBoth ("<a>" + sStart + s11 + sEnd + "</a>",
                   SerializationParams.METHOD_XML,
                   "1.1",
                   sConstruct,
                   s11);
    }
  }

  /** The html method has no XML version: a control character in a comment is written as it is. */
  @Test
  public void testHtmlUnchecked ()
  {
    final SerializationParams aParams = new SerializationParams ().setMethod (SerializationParams.METHOD_HTML)
                                                                  .setIncludeContentType (false);
    assertEquals ("<a><!--x\u0001y--></a>",
                  XdmSerializer.serialize (XdmSequence.of (_createDocument (COMMENT, "x\u0001y")), aParams));
  }
}
