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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.Charset;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.ENodeKind;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.fn.FnArray;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Serializes XDM sequences (Serialization 3.1) with the output methods xml,
 * xhtml, html, text, json and adaptive. The result is a Java string; the
 * encoding parameter only decides which characters are written as character
 * references or escapes.
 *
 * @author Philip Helger
 */
@Immutable
public final class XdmSerializer
{
  @PresentForCodeCoverage
  private static final XdmSerializer INSTANCE = new XdmSerializer ();

  private XdmSerializer ()
  {}

  /**
   * Check the parameter combinations that are errors before anything is
   * written. Only the xml and xhtml methods are checked; for the other methods
   * nothing happens.
   *
   * @param aParams
   *        The serialization parameters.
   * @throws XPathException
   *         SESU0013 for a version other than 1.0 or 1.1 (an absent version is
   *         accepted); SEPM0009 if omit-xml-declaration is set together with a
   *         standalone value other than omit, or together with a version other
   *         than 1.0 and a doctype-system; SEPM0010 for undeclare-prefixes without XML 1.1;
   *         SEPM0016 for a doctype-public with a character outside the XML &lt;code&gt;PubidChar&lt;/code&gt;
   *         production (Serialization 3.1 section 3)
   */
  static void checkParams (@NonNull final SerializationParams aParams)
  {
    final String sMethod = aParams.getMethod ();
    final boolean bXmlLike = SerializationParams.METHOD_XML.equals (sMethod) ||
                             SerializationParams.METHOD_XHTML.equals (sMethod);
    final String sVersion = aParams.getVersion ();
    if (bXmlLike && sVersion != null && !"1.0".equals (sVersion) && !"1.1".equals (sVersion))
      throw XPathException.of ("SESU0013", "Unsupported XML version '" + sVersion + "'");
    if (bXmlLike && aParams.isOmitXmlDeclaration ())
    {
      if (!SerializationParams.STANDALONE_OMIT.equals (aParams.getStandalone ()))
        throw XPathException.of ("SEPM0009", "standalone requires an XML declaration");
      if (sVersion != null && !"1.0".equals (sVersion) && aParams.getDoctypeSystem () != null)
        throw XPathException.of ("SEPM0009", "XML version " + sVersion + " with doctype-system requires an XML declaration");
    }
    if (bXmlLike && aParams.isUndeclarePrefixes () && !aParams.isXml11 ())
      throw XPathException.of ("SEPM0010", "undeclare-prefixes requires XML version 1.1");
    final String sPublic = aParams.getDoctypePublic ();
    if (bXmlLike && sPublic != null)
      for (int i = 0; i < sPublic.length (); ++i)
      {
        final char c = sPublic.charAt (i);
        if (!(c == ' ' ||
              c == '\r' ||
              c == '\n' ||
              (c >= 'a' && c <= 'z') ||
              (c >= 'A' && c <= 'Z') ||
              (c >= '0' && c <= '9') ||
              "-'()+,./:=?;!*#@$_%".indexOf (c) >= 0))
          throw XPathException.of ("SEPM0016", "doctype-public '" + sPublic + "' is not a valid public identifier");
      }
  }

  /**
   * SEPM0004 (Serialization 3.1 section 5): with a doctype-system or a standalone other than
   * &lt;code&gt;omit&lt;/code&gt;, the normalised sequence of the xml and xhtml methods must have no text
   * child (also one made of an item separator or of atomic values) and at most one element child.
   *
   * @param aItems
   *        The result of {@link #normalize}.
   * @param aParams
   *        The serialization parameters.
   * @throws XPathException
   *         SEPM0004
   */
  private static void _checkDocumentEntity (@NonNull final ICommonsList <Object> aItems,
                                            @NonNull final SerializationParams aParams)
  {
    if (SerializationParams.STANDALONE_OMIT.equals (aParams.getStandalone ()) && aParams.getDoctypeSystem () == null)
      return;
    int nElements = 0;
    for (final Object aItem : aItems)
      if (aItem instanceof String || ((IXdmNode) aItem).getKind () == ENodeKind.TEXT)
        throw XPathException.of ("SEPM0004",
                                 "A result with a top-level text node cannot be serialized with standalone or doctype-system");
      else
        if (((IXdmNode) aItem).getKind () == ENodeKind.ELEMENT)
          nElements++;
    if (nElements > 1)
      throw XPathException.of ("SEPM0004",
                               "A result with " +
                                           nElements +
                                           " top-level elements cannot be serialized with standalone or doctype-system");
  }

  /**
   * Move the collected text, if any, as one string to the output list and
   * clear the buffer. Nothing is added for an empty buffer.
   */
  private static void _flushText (@NonNull final StringBuilder aText, @NonNull final ICommonsList <Object> aOut)
  {
    if (aText.length () > 0)
      aOut.add (aText.toString ());
    aText.setLength (0);
  }

  /**
   * Sequence normalisation (Serialization 3.1 section 2) for the xml, xhtml,
   * html and text methods.
   *
   * @param aSeq
   *        The input sequence.
   * @param sItemSeparator
   *        The item-separator or <code>null</code>.
   * @return The children of the normalised document: nodes (element, text,
   *         comment, processing instruction) and strings for merged text.
   */
  @NonNull
  static ICommonsList <Object> normalize (@NonNull final XdmSequence aSeq, @Nullable final String sItemSeparator)
  {
    final XdmSequence aFlat = aSeq.isEmpty () ? XdmSequence.of (XdmAtomic.string ("")) : FnArray.flatten (aSeq);
    final ICommonsList <Object> ret = new CommonsArrayList <> ();
    final StringBuilder aText = new StringBuilder ();
    boolean bPrevString = false;
    for (int i = 0; i < aFlat.size (); ++i)
    {
      final IXdmItem aItem = aFlat.get (i);
      if (i > 0)
      {
        if (sItemSeparator != null)
          aText.append (sItemSeparator);
        else
          if (bPrevString && aItem instanceof XdmAtomic)
            aText.append (' ');
      }
      bPrevString = false;
      if (aItem instanceof final XdmAtomic aAtomic)
      {
        aText.append (aAtomic.getLexical ());
        bPrevString = true;
      }
      else
        if (aItem instanceof final IXdmNode aNode)
        {
          switch (aNode.getKind ())
          {
            case ATTRIBUTE:
            case NAMESPACE:
              throw XPathException.of ("SENR0001",
                                       "An attribute or namespace node cannot be serialized on its own");
            case TEXT:
              if (aNode.isDisableOutputEscaping ())
              {
                // Kept as a node, so that the writer does not escape it
                _flushText (aText, ret);
                ret.add (aNode);
              }
              else
                aText.append (aNode.getValue ());
              break;
            case DOCUMENT:
              for (final IXdmNode aChild : aNode.getAllChildren ())
              {
                if (aChild.getKind () == ENodeKind.TEXT && !aChild.isDisableOutputEscaping ())
                  aText.append (aChild.getValue ());
                else
                {
                  _flushText (aText, ret);
                  ret.add (aChild);
                }
              }
              break;
            default:
              _flushText (aText, ret);
              ret.add (aNode);
              break;
          }
        }
        else
          throw XPathException.of ("SENR0001", "A function item cannot be serialized with this output method");
    }
    _flushText (aText, ret);
    return ret;
  }

  /**
   * Append text with the rules of the text output method: the character map
   * and normalisation are applied, every other character is written as it is.
   *
   * @param aSB
   *        Target.
   * @param s
   *        The text.
   * @param aCharset
   *        The output charset.
   * @throws XPathException
   *         SERE0008 for a character the encoding cannot represent
   */
  static void appendTextMethod (@NonNull final StringBuilder aSB,
                                @NonNull final String s,
                                @NonNull final OutputCharset aCharset)
  {
    aCharset.mapAndEscape (aSB, s, (aTarget, sRun) -> {
      for (int i = 0; i < sRun.length ();)
      {
        final int cp = sRun.codePointAt (i);
        i += Character.charCount (cp);
        if (!aCharset.canEncode (cp))
          throw XPathException.of ("SERE0008",
                                   "The character U+" +
                                                Integer.toHexString (cp) +
                                                " cannot be represented in the output encoding");
        aTarget.appendCodePoint (cp);
      }
    });
  }

  /**
   * The text output method (Serialization 3.1 section 8) on a normalised
   * sequence: the strings and the string values of element and text nodes are
   * concatenated, comments and processing instructions are dropped, and the
   * result goes through {@link #appendTextMethod}.
   *
   * @param aItems
   *        The result of {@link #normalize}.
   * @param aCharset
   *        The output charset.
   * @return The serialized text.
   * @throws XPathException
   *         SERE0008 for a character the encoding cannot represent
   */
  @NonNull
  private static String _serializeText (@NonNull final ICommonsList <Object> aItems,
                                        @NonNull final OutputCharset aCharset)
  {
    final StringBuilder aRaw = new StringBuilder ();
    for (final Object aItem : aItems)
      if (aItem instanceof final String sText)
        aRaw.append (sText);
      else
      {
        final IXdmNode aNode = (IXdmNode) aItem;
        if (aNode.getKind () == ENodeKind.ELEMENT || aNode.getKind () == ENodeKind.TEXT)
          aRaw.append (aNode.getStringValue ());
      }
    final StringBuilder ret = new StringBuilder (aRaw.length ());
    appendTextMethod (ret, aRaw.toString (), aCharset);
    return ret.toString ();
  }

  /**
   * Append a JSON string literal with the escaping of the JSON output method
   * (also used by fn:xml-to-json).
   *
   * @param aSB
   *        Target.
   * @param s
   *        The string.
   */
  public static void appendJsonString (@NonNull final StringBuilder aSB, @NonNull final String s)
  {
    JsonWriter.appendString (aSB, s, null, false);
  }

  /**
   * Check the parameters, write the byte order mark (as U+FEFF) if requested
   * and dispatch to the writer of the output method. The xml, xhtml, html and
   * text methods work on the normalised sequence (see {@link #normalize}),
   * json and adaptive on the raw sequence.
   *
   * @param aSeq
   *        The sequence to serialize.
   * @param aParams
   *        The serialization parameters.
   * @param aSB
   *        The buffer the output is appended to.
   * @param aTarget
   *        If not <code>null</code>, the markup writer moves the buffer
   *        content to this writer in pieces while writing; the rest stays in
   *        the buffer for the caller to write. Ignored by the other methods.
   * @param bCheckCommentEncoding
   *        <code>false</code> to write a character the encoding cannot represent in a
   *        comment or processing instruction as it is instead of raising SERE0008 (see
   *        {@link MarkupWriter#setCheckCommentEncoding(boolean)}).
   * @throws XPathException
   *         SEPM0016 for an unknown method, and the errors of
   *         {@link #checkParams} and of the method writers
   */
  private static void _serialize (@NonNull final XdmSequence aSeq,
                                  @NonNull final SerializationParams aParams,
                                  @NonNull final StringBuilder aSB,
                                  @Nullable final Writer aTarget,
                                  final boolean bCheckCommentEncoding)
  {
    ValueEnforcer.notNull (aSeq, "Seq");
    ValueEnforcer.notNull (aParams, "Params");
    checkParams (aParams);
    final OutputCharset aCharset = new OutputCharset (aParams);
    if (aParams.isByteOrderMark ())
      aSB.append ('\uFEFF');
    final String sMethod = aParams.getMethod ();
    switch (sMethod)
    {
      case SerializationParams.METHOD_JSON:
        new JsonWriter (aParams, aCharset, aSB).write (aSeq);
        break;
      case SerializationParams.METHOD_ADAPTIVE:
        new AdaptiveWriter (aParams, aCharset, aSB).write (aSeq);
        break;
      case SerializationParams.METHOD_TEXT:
        aSB.append (_serializeText (normalize (aSeq, aParams.getItemSeparator ()), aCharset));
        break;
      case SerializationParams.METHOD_XML:
      case SerializationParams.METHOD_XHTML:
      case SerializationParams.METHOD_HTML:
      {
        final ICommonsList <Object> aItems = normalize (aSeq, aParams.getItemSeparator ());
        if (!SerializationParams.METHOD_HTML.equals (sMethod))
          _checkDocumentEntity (aItems, aParams);
        final MarkupWriter aMarkup = new MarkupWriter (aParams, aCharset, aSB, sMethod, aTarget);
        aMarkup.setCheckCommentEncoding (bCheckCommentEncoding);
        aMarkup.write (aItems);
        break;
      }
      default:
        throw XPathException.of ("SEPM0016", "Unsupported serialization method '" + sMethod + "'");
    }
  }

  /**
   * Serialize a sequence.
   *
   * @param aSeq
   *        The sequence to serialize.
   * @param aParams
   *        The serialization parameters.
   * @return The serialized form.
   * @throws XPathException
   *         with a serialization error code (SENR, SEPM, SERE, SESU).
   */
  @NonNull
  public static String serialize (@NonNull final XdmSequence aSeq, @NonNull final SerializationParams aParams)
  {
    final StringBuilder aSB = new StringBuilder ();
    _serialize (aSeq, aParams, aSB, null, true);
    return aSB.toString ();
  }

  /**
   * Serialize a node for the adaptive method, which writes it with the xml method: as
   * {@link #serialize(XdmSequence, SerializationParams)}, but a character the encoding cannot
   * represent in a comment or processing instruction is written as it is instead of raising
   * SERE0008, as the adaptive method is meant to serialize any instance without an error
   * (Serialization 3.1 section 10).
   *
   * @param aSeq
   *        The sequence to serialize.
   * @param aParams
   *        The serialization parameters.
   * @return The serialized form.
   */
  @NonNull
  static String serializeForAdaptive (@NonNull final XdmSequence aSeq, @NonNull final SerializationParams aParams)
  {
    final StringBuilder aSB = new StringBuilder ();
    _serialize (aSeq, aParams, aSB, null, false);
    return aSB.toString ();
  }

  /**
   * Serialize a sequence to a writer. The characters are the same as those
   * {@link #serialize(XdmSequence, SerializationParams)} returns; the xml,
   * xhtml and html methods write them in pieces, the others at the end. The
   * writer is flushed but not closed. On an error, part of the output may
   * have been written.
   *
   * @param aSeq
   *        The sequence to serialize.
   * @param aParams
   *        The serialization parameters.
   * @param aWriter
   *        The target.
   * @throws XPathException
   *         with a serialization error code (SENR, SEPM, SERE, SESU).
   * @throws UncheckedIOException
   *         on a write error
   */
  public static void serialize (@NonNull final XdmSequence aSeq,
                                @NonNull final SerializationParams aParams,
                                @NonNull final Writer aWriter)
  {
    ValueEnforcer.notNull (aWriter, "Writer");
    final StringBuilder aSB = new StringBuilder ();
    _serialize (aSeq, aParams, aSB, aWriter, true);
    try
    {
      aWriter.append (aSB);
      aWriter.flush ();
    }
    catch (final IOException ex)
    {
      throw new UncheckedIOException (ex);
    }
  }

  /**
   * Get the Java charset for the encoding parameter.
   *
   * @param aParams
   *        The serialization parameters.
   * @return The Java charset to encode the serialized characters with, for
   *         the encoding parameter.
   * @throws XPathException
   *         SESU0007 if the encoding is not supported
   */
  @NonNull
  public static Charset getEncodingCharset (@NonNull final SerializationParams aParams)
  {
    ValueEnforcer.notNull (aParams, "Params");
    return OutputCharset.getCharset (aParams);
  }
}
