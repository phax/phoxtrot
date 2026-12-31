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

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.SequenceInputStream;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.util.Arrays;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.Location;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.events.EntityDeclaration;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.xml.sax.InputSource;

import com.helger.annotation.Nonnegative;
import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.base.string.XmlWhitespace;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.ICommonsMap;

/**
 * Reads a document incrementally with the JDK StAX parser and builds ordinary {@link IXdmNode}s one
 * event at a time, the input side of streamed execution (XSLT 3.0 section 19). A port of go-xslt's
 * <code>internal/xmltree/stream.go</code>.
 * <p>
 * The nodes are of the same kinds and shapes {@link XdmParser} builds, so the XPath evaluator and
 * the XSLT engine work on them unchanged. They are linked into the {@link #getDocument() document}
 * as they are read, and numbered as they are created in the order a finished tree would have: an
 * open element covers every node that is read until its end tag. The caller decides what to keep:
 * {@link #drop(IXdmNode)} detaches a completed node and {@link #skipSubtree()} passes over an
 * element without building it. A caller that drops nothing ends up with the whole document. Peak
 * memory is then the ancestor spine plus what the caller keeps.
 * <p>
 * The parser settings follow {@link XdmParser}: the internal DTD subset is read (default
 * attributes, ID types, entities), the external subset and external entities are not, and the same
 * entity and depth limits apply. Adjacent character data forms one text node (the reader merges it
 * itself; the coalescing mode of the JDK parser reports some whitespace in element content
 * inconsistently), whitespace in element-only content (a DTD declaration) is dropped, and
 * whitespace text can be stripped by element name while it is read, honouring
 * <code>xml:space</code>.
 * <p>
 * A document that needs more than an incremental read is refused with
 * {@link XdmStreamUnsupportedException} before the first event is returned: XML 1.1, an external
 * parsed entity, and an external DTD subset when external entities are to be loaded. Locations are
 * recorded only on request, like {@link XdmParser#setRecordLocations(boolean)} does (off by
 * default, {@link XdmParser#DEFAULT_RECORD_LOCATIONS}; no streamed path reads the location of a
 * source node): elements, comments and processing instructions then get the one the parser reports,
 * attributes and text nodes report the one of their parent (as in {@link XdmTreeBuilder}). Not
 * reproduced: the declaration order of entities is the one the parser lists.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class XdmStreamReader implements AutoCloseable
{
  /** What {@link XdmStreamReader#next()} read. */
  public enum EEvent
  {
    /**
     * The start tag of an element: the node has its name, namespaces and attributes and is linked
     * to its parent, but has no children yet.
     */
    ENTER,
    /** The end tag of an element: its subtree is complete. */
    EXIT,
    /** A complete text, comment or processing-instruction node. */
    LEAF,
    /** The end of the document. */
    END
  }

  /**
   * A queued event: what was read, the node it concerns and the depth of that node (see
   * {@link XdmStreamReader#getDepth()}).
   */
  @Immutable
  private record Event (@NonNull EEvent kind, @NonNull AbstractXdmNode node, int depth)
  {}

  /** The maximum number of nodes, so that the document order stays an int. */
  private static final int MAX_NODES = Integer.MAX_VALUE - 1;

  /** The number of leading bytes in which the XML declaration is searched for its encoding name. */
  private static final int MAX_DECLARATION_BYTES = 512;

  /** The UTF-8 byte order mark. */
  private static final byte [] UTF8_BOM = { (byte) 0xef, (byte) 0xbb, (byte) 0xbf };

  /** The start of an XML declaration up to its encoding name (XML 1.0 productions 23, 24, 80, 81). */
  private static final Pattern ENCODING_DECLARATION = Pattern.compile ("^<\\?xml[ \t\r\n]+version[ \t\r\n]*=[ \t\r\n]*(?:\"[^\"]*\"|'[^']*')" +
                                                                       "[ \t\r\n]+encoding[ \t\r\n]*=[ \t\r\n]*(?:\"([A-Za-z][A-Za-z0-9._-]*)\"|'([A-Za-z][A-Za-z0-9._-]*)')");

  /** The bytes of the start of an XML declaration in an encoding that is compatible with ASCII. */
  private static final byte [] DECLARATION_START = "<?xml".getBytes (StandardCharsets.US_ASCII);

  private final XMLStreamReader m_aReader;
  private final InputStream m_aOwnedStream;
  private final boolean m_bLoadExternalEntities;
  private final int m_nMaxElementDepth;
  private final Predicate <XdmQName> m_aStripWhitespace;
  private final boolean m_bRecordLocations;
  private final XdmDocumentNode m_aDocument;
  private final AbstractXdmNode.TreeStamp m_aTree;
  private int m_nOrder;
  // The open elements below the document node, innermost last
  private final ArrayDeque <AbstractXdmParentNode> m_aSpine = new ArrayDeque <> ();
  // xml:space="preserve" in effect, per open element
  private final ArrayDeque <Boolean> m_aPreserve = new ArrayDeque <> ();
  private final StringBuilder m_aText = new StringBuilder ();
  private final ArrayDeque <Event> m_aQueue = new ArrayDeque <> ();
  private Event m_aCurrent;
  private boolean m_bEnded;
  // The nodes drop took children from; bounded by the live spine
  private final Set <IXdmNode> m_aIncomplete = Collections.newSetFromMap (new IdentityHashMap <> ());
  private final ICommonsMap <String, ICommonsMap <String, XdmQName>> m_aNames = new CommonsHashMap <> ();

  /**
   * Create the streamed document node and number it as the first node of a new tree. Its end order
   * is {@link Integer#MAX_VALUE} until the end of the document is read, so that it covers every
   * node read in the meantime.
   *
   * @param aReader
   *        The StAX reader, positioned at the start of the document.
   * @param aOwnedStream
   *        The stream this reader opened itself and closes in {@link #close()}; <code>null</code>
   *        if the caller owns the input.
   * @param sSystemId
   *        The system ID, which becomes the document URI; may be <code>null</code>.
   * @param bLoadExternalEntities
   *        See {@link #open(InputSource, boolean, int, Predicate)}.
   * @param nMaxElementDepth
   *        The maximum element nesting depth, 0 for unlimited.
   * @param aStripWhitespace
   *        The element names whose whitespace-only text is stripped; may be <code>null</code>.
   * @param bRecordLocations
   *        <code>true</code> to give elements, comments and processing instructions their line and
   *        column.
   */
  private XdmStreamReader (@NonNull final XMLStreamReader aReader,
                           @Nullable final InputStream aOwnedStream,
                           @Nullable final String sSystemId,
                           final boolean bLoadExternalEntities,
                           final int nMaxElementDepth,
                           @Nullable final Predicate <XdmQName> aStripWhitespace,
                           final boolean bRecordLocations)
  {
    m_aReader = aReader;
    m_aOwnedStream = aOwnedStream;
    m_bLoadExternalEntities = bLoadExternalEntities;
    m_nMaxElementDepth = nMaxElementDepth;
    m_aStripWhitespace = aStripWhitespace;
    m_bRecordLocations = bRecordLocations;
    m_aDocument = new XdmDocumentNode ();
    m_aDocument.internalSetStreamed (true);
    if (sSystemId != null)
      m_aDocument.setDocumentUri (sSystemId);
    // No root in the numbering: drop detaches nodes and keeps their numbering
    m_aTree = AbstractXdmNode.internalNewTree (null);
    m_aDocument.internalStamp (m_aTree, m_nOrder++);
    m_aDocument.internalSetEndOrder (Integer.MAX_VALUE);
  }

  /**
   * Give a node the next document order number of this tree.
   *
   * @throws XdmParseException
   *         if the document has more than {@link #MAX_NODES} nodes
   */
  private void _stamp (@NonNull final AbstractXdmNode aNode) throws XdmParseException
  {
    if (m_nOrder >= MAX_NODES)
      throw new XdmParseException ("The streamed document has more than " + MAX_NODES + " nodes");
    aNode.internalStamp (m_aTree, m_nOrder++);
  }

  /**
   * @return The innermost open element, or the document node at document level: the node new
   *         content is appended to.
   */
  @NonNull
  private AbstractXdmParentNode _top ()
  {
    final AbstractXdmParentNode ret = m_aSpine.peekLast ();
    return ret != null ? ret : m_aDocument;
  }

  /**
   * @param sQName
   *        A lexical QName.
   * @return The part before the first colon, or the empty string if there is no colon.
   */
  @NonNull
  private static String _getPrefix (@NonNull final String sQName)
  {
    final int nIndex = sQName.indexOf (':');
    return nIndex < 0 ? "" : sQName.substring (0, nIndex);
  }

  /**
   * @return The current position of the reader as text to append to an error message.
   */
  @NonNull
  private String _getLocationSuffix ()
  {
    final Location aLoc = m_aReader.getLocation ();
    return aLoc == null ? "" : " at line " + aLoc.getLineNumber () + ", column " + aLoc.getColumnNumber ();
  }

  /**
   * Get the shared name instance for a namespace URI and lexical name, creating it on first use
   * with canonical strings, like {@link XdmTreeBuilder} does. The cache key includes the prefix, so
   * that each node keeps the prefix used in the source.
   *
   * @param sUri
   *        Namespace URI; <code>null</code> or empty for none.
   * @param sLocalName
   *        Local part.
   * @param sPrefix
   *        Prefix; <code>null</code> or empty for none.
   * @return The name. Never <code>null</code>.
   * @throws XdmParseException
   *         if the name is no qualified name
   */
  @NonNull
  private XdmQName _getName (@Nullable final String sUri,
                             @NonNull final String sLocalName,
                             @Nullable final String sPrefix) throws XdmParseException
  {
    final String sRealUri = sUri == null ? "" : sUri;
    final String sRealPrefix = sPrefix == null ? "" : sPrefix;
    final String sQName = sRealPrefix.isEmpty () ? sLocalName : sRealPrefix + ':' + sLocalName;
    // Plain get/put instead of computeIfAbsent, so that no capturing lambda is
    // created per name
    ICommonsMap <String, XdmQName> aByQName = m_aNames.get (sRealUri);
    if (aByQName == null)
    {
      aByQName = new CommonsHashMap <> ();
      m_aNames.put (sRealUri, aByQName);
    }
    XdmQName ret = aByQName.get (sQName);
    if (ret == null)
    {
      // A new name: checked once (Namespaces in XML 1.0 section 7; the JDK reader accepts a
      // leading colon as part of the local name)
      if (!XmlNames.isNCName (sLocalName) || (!sRealPrefix.isEmpty () && !XmlNames.isNCName (sRealPrefix)))
        throw new XdmParseException ("Failed to parse XML: the name '" +
                                     sQName +
                                     "' is no qualified name (Namespaces in XML 1.0 section 7)" +
                                     _getLocationSuffix ());
      ret = new XdmQName (sRealUri, sLocalName, _getPrefix (sQName)).getInterned ();
      aByQName.put (sQName, ret);
    }
    return ret;
  }

  /**
   * Map the DTD attribute type reported by StAX to the ID kind.
   *
   * @param sType
   *        The attribute type; may be <code>null</code>.
   * @return {@link EIDKind#ID}, {@link EIDKind#IDREF} or {@link EIDKind#IDREFS} for these types,
   *         {@link EIDKind#NONE} for every other type.
   */
  @NonNull
  private static EIDKind _getIDKind (@Nullable final String sType)
  {
    if (sType != null)
      switch (sType)
      {
        case "ID":
          return EIDKind.ID;
        case "IDREF":
          return EIDKind.IDREF;
        case "IDREFS":
          return EIDKind.IDREFS;
        default:
          break;
      }
    return EIDKind.NONE;
  }

  /**
   * @return A parse exception with the message and cause of the StAX exception, to be thrown by the
   *         caller.
   */
  @NonNull
  private static XdmParseException _wrap (@NonNull final XMLStreamException ex)
  {
    return new XdmParseException ("Failed to parse XML: " + ex.getMessage (), ex);
  }

  /**
   * @return <code>true</code> if the DOCTYPE declaration names an external subset (SYSTEM or PUBLIC
   *         before the internal subset).
   */
  private static boolean _hasExternalSubset (@Nullable final String sDoctype)
  {
    if (sDoctype == null)
      return false;
    int nEnd = sDoctype.indexOf ('[');
    if (nEnd < 0)
      nEnd = sDoctype.length ();
    final String sHead = sDoctype.substring (0, nEnd);
    return sHead.contains ("SYSTEM") || sHead.contains ("PUBLIC");
  }

  /**
   * Take the entity declarations of the internal DTD subset the parser reports at the DTD event.
   * Parameter entities are ignored. An unparsed entity is recorded on the document with its system
   * ID resolved against the declaration's base URI (kept as written if it is no valid URI or there
   * is no base URI; skipped without system ID); an internal parsed entity is recorded by name.
   *
   * @throws XdmStreamUnsupportedException
   *         if external entities are to be loaded and the DOCTYPE names an external subset, or if
   *         an external parsed entity is declared
   */
  private void _readDTD () throws XdmParseException
  {
    if (m_bLoadExternalEntities && _hasExternalSubset (m_aReader.getText ()))
      throw new XdmStreamUnsupportedException ("The DOCTYPE names an external DTD subset");
    if (m_aReader.getProperty ("javax.xml.stream.entities") instanceof final List <?> aEntities)
      for (final Object aObj : aEntities)
        if (aObj instanceof final EntityDeclaration aDecl &&
            aDecl.getName () != null &&
            !aDecl.getName ().startsWith ("%"))
        {
          if (aDecl.getNotationName () != null)
          {
            String sSystemId = aDecl.getSystemId ();
            if (sSystemId == null)
              continue;
            try
            {
              if (aDecl.getBaseURI () != null && !URI.create (sSystemId).isAbsolute ())
                sSystemId = URI.create (aDecl.getBaseURI ()).resolve (sSystemId).toString ();
            }
            catch (final IllegalArgumentException ex)
            {
              // Kept as written
            }
            m_aDocument.addUnparsedEntity (aDecl.getName (), sSystemId, aDecl.getPublicId ());
          }
          else
          {
            if (aDecl.getSystemId () != null)
              throw new XdmStreamUnsupportedException ("The DTD declares the external parsed entity '" +
                                                       aDecl.getName () +
                                                       "'");
            m_aDocument.addParsedEntityName (aDecl.getName ());
          }
        }
  }

  /**
   * @return <code>true</code> if the string consists of XML whitespace (space, tab, line feed,
   *         carriage return) only, also for the empty string.
   */
  private static boolean _isWhitespace (@NonNull final String s)
  {
    // Unlike XmlWhitespace.isAllXmlWhitespace, the empty string counts as whitespace only
    return s.isEmpty () || XmlWhitespace.isAllXmlWhitespace (s);
  }

  /**
   * Turn the character data collected since the last node into one text node appended to the
   * innermost open element, numbered and queued as a {@link EEvent#LEAF}. Character data at
   * document level is discarded, and so is whitespace-only text whose parent name the strip
   * predicate accepts while no <code>xml:space="preserve"</code> is in effect. A no-op without
   * pending character data.
   *
   * @throws XdmParseException
   *         if the node limit is exceeded
   */
  private void _flushText () throws XdmParseException
  {
    if (m_aText.isEmpty ())
      return;
    final String sText = m_aText.toString ();
    m_aText.setLength (0);
    final AbstractXdmParentNode aParent = _top ();
    // Character data outside the document element is whitespace (anything
    // else is not well-formed) and not part of the tree
    if (aParent == m_aDocument)
      return;
    if (m_aStripWhitespace != null &&
        !m_aPreserve.peekLast ().booleanValue () &&
        _isWhitespace (sText) &&
        m_aStripWhitespace.test (aParent.getName ()))
      return;
    final XdmTextNode aText = new XdmTextNode (sText);
    aParent.internalAppendNumbered (aText);
    _stamp (aText);
    m_aQueue.add (new Event (EEvent.LEAF, aText, m_aSpine.size () + 1));
  }

  /**
   * Handle a start tag, after flushing pending text. The element gets its name, location, namespace
   * declarations and attributes (DTD ID types and <code>xml:id</code> set the ID kind and normalise
   * the value, as in {@link XdmTreeBuilder}; the attributes report the location of the element). It
   * is appended to the innermost open element and numbered, then its attributes; its end order
   * stays {@link Integer#MAX_VALUE} until its end tag. The <code>xml:space</code> setting in effect
   * is inherited from the parent and changed by an own <code>xml:space</code> attribute of
   * <code>preserve</code> or <code>default</code> (any other value keeps the inherited one). The
   * element is pushed on the spine and queued as {@link EEvent#ENTER}.
   *
   * @throws XdmParseException
   *         if the element is nested deeper than the maximum depth or the node limit is exceeded
   */
  private void _startElement () throws XdmParseException
  {
    _flushText ();
    if (m_nMaxElementDepth > 0 && m_aSpine.size () >= m_nMaxElementDepth)
      throw new XdmParseException ("Failed to parse XML: the element nesting is deeper than " + m_nMaxElementDepth);
    final XdmQName aElementName = _getName (m_aReader.getNamespaceURI (),
                                            m_aReader.getLocalName (),
                                            m_aReader.getPrefix ());
    final XdmElementNode aElement = m_bRecordLocations ? new XdmElementNode.Located (aElementName,
                                                                                     m_aReader.getLocation ()
                                                                                              .getLineNumber (),
                                                                                     m_aReader.getLocation ()
                                                                                              .getColumnNumber ())
                                                       : new XdmElementNode (aElementName);
    for (int i = 0; i < m_aReader.getNamespaceCount (); ++i)
    {
      final String sPrefix = m_aReader.getNamespacePrefix (i);
      final String sUri = m_aReader.getNamespaceURI (i);
      aElement.declareNamespace (sPrefix == null ? "" : sPrefix, sUri == null ? "" : sUri);
    }
    final int nAttrs = m_aReader.getAttributeCount ();
    final AbstractXdmNode [] aAttrs = nAttrs == 0 ? null : new AbstractXdmNode [nAttrs];
    for (int i = 0; i < nAttrs; ++i)
    {
      final XdmQName aName = _getName (m_aReader.getAttributeNamespace (i),
                                       m_aReader.getAttributeLocalName (i),
                                       m_aReader.getAttributePrefix (i));
      final String sValue = m_aReader.getAttributeValue (i);
      EIDKind eIDKind = _getIDKind (m_aReader.getAttributeType (i));
      if (eIDKind == EIDKind.NONE && aName.isSameName (XdmConstants.NS_XML, "id"))
        eIDKind = EIDKind.ID;
      final XdmAttributeNode aAttr = new XdmAttributeNode (aName,
                                                           eIDKind == EIDKind.NONE ? sValue
                                                                                   : XdmTreeBuilder.normaliseTokenised (sValue));
      aAttr.setIDKind (eIDKind);
      aAttrs[i] = aAttr;
    }
    if (aAttrs != null)
      aElement.internalSetAttributes (aAttrs);
    _top ().internalAppendNumbered (aElement);
    _stamp (aElement);
    for (int i = 0; i < aElement.getAttributeCount (); ++i)
      _stamp (aElement.getAttributeAtIndex (i));
    aElement.internalSetEndOrder (Integer.MAX_VALUE);
    final boolean bInherited = m_aPreserve.isEmpty () ? false : m_aPreserve.peekLast ().booleanValue ();
    boolean bPreserve = bInherited;
    final IXdmNode aSpace = aElement.getAttribute (XdmConstants.NS_XML, "space");
    if (aSpace != null)
    {
      final String s = aSpace.getValue ().trim ();
      if ("preserve".equals (s))
        bPreserve = true;
      else
        if ("default".equals (s))
          bPreserve = false;
    }
    m_aSpine.addLast (aElement);
    m_aPreserve.addLast (Boolean.valueOf (bPreserve));
    m_aQueue.add (new Event (EEvent.ENTER, aElement, m_aSpine.size ()));
  }

  /**
   * Close the innermost open element: pop it from the spine, set its end order to the last number
   * given so far and queue an {@link EEvent#EXIT}.
   *
   * @return The closed element.
   */
  @NonNull
  private AbstractXdmParentNode _popElement ()
  {
    final int nDepth = m_aSpine.size ();
    final AbstractXdmParentNode aElement = m_aSpine.removeLast ();
    m_aPreserve.removeLast ();
    aElement.internalSetEndOrder (m_nOrder - 1);
    m_aQueue.add (new Event (EEvent.EXIT, aElement, nDepth));
    return aElement;
  }

  /**
   * Flush pending text, then append a comment or processing instruction node (created with the
   * current location) to the innermost open element (or the document), number it and queue it as
   * {@link EEvent#LEAF}.
   *
   * @throws XdmParseException
   *         if the node limit is exceeded
   */
  private void _leaf (@NonNull final AbstractXdmNode aNode) throws XdmParseException
  {
    _flushText ();
    _top ().internalAppendNumbered (aNode);
    _stamp (aNode);
    m_aQueue.add (new Event (EEvent.LEAF, aNode, m_aSpine.size () + 1));
  }

  /**
   * Handle the end of the input: flush pending text, finish the document's end order, mark the
   * reader as ended and queue {@link EEvent#END}.
   *
   * @throws XdmParseException
   *         if an element is still open
   */
  private void _end () throws XdmParseException
  {
    _flushText ();
    if (!m_aSpine.isEmpty ())
      throw new XdmParseException ("Failed to parse XML: unexpected end of document inside an element");
    m_aDocument.internalSetEndOrder (m_nOrder - 1);
    m_bEnded = true;
    m_aQueue.add (new Event (EEvent.END, m_aDocument, 0));
  }

  /** Read until at least one more event is queued. */
  private void _pump () throws XdmParseException
  {
    final int nQueued = m_aQueue.size ();
    try
    {
      while (m_aQueue.size () == nQueued)
      {
        if (!m_aReader.hasNext ())
        {
          _end ();
          return;
        }

        final int nEvent = m_aReader.next ();
        switch (nEvent)
        {
          case XMLStreamConstants.DTD:
            _readDTD ();
            break;
          case XMLStreamConstants.START_ELEMENT:
            _startElement ();
            break;
          case XMLStreamConstants.END_ELEMENT:
            _flushText ();
            _popElement ();
            break;
          case XMLStreamConstants.CHARACTERS:
          case XMLStreamConstants.CDATA:
            m_aText.append (m_aReader.getTextCharacters (), m_aReader.getTextStart (), m_aReader.getTextLength ());
            break;
          case XMLStreamConstants.SPACE:
            // Whitespace in element-only content (XDM 3.1 section 6.7.3), and
            // outside the document element
            break;
          case XMLStreamConstants.COMMENT:
            _leaf (m_bRecordLocations ? new XdmCommentNode.Located (m_aReader.getText (),
                                                                    m_aReader.getLocation ().getLineNumber (),
                                                                    m_aReader.getLocation ().getColumnNumber ())
                                      : new XdmCommentNode (m_aReader.getText ()));
            break;
          case XMLStreamConstants.PROCESSING_INSTRUCTION:
          {
            final String sTarget = m_aReader.getPITarget ();
            // Namespaces in XML 1.0 section 7: no PI target contains a colon
            if (sTarget.indexOf (':') >= 0)
              throw new XdmParseException ("Failed to parse XML: the processing instruction target '" +
                                           sTarget +
                                           "' contains a colon (Namespaces in XML 1.0 section 7)" +
                                           _getLocationSuffix ());
            final XdmQName aTarget = new XdmQName (sTarget);
            final String sData = m_aReader.getPIData () == null ? "" : m_aReader.getPIData ();
            _leaf (m_bRecordLocations ? new XdmProcessingInstructionNode.Located (aTarget,
                                                                                  sData,
                                                                                  m_aReader.getLocation ()
                                                                                           .getLineNumber (),
                                                                                  m_aReader.getLocation ()
                                                                                           .getColumnNumber ())
                                      : new XdmProcessingInstructionNode (aTarget, sData));
            break;
          }
          case XMLStreamConstants.ENTITY_REFERENCE:
            throw new XdmParseException ("Failed to parse XML: the entity '" +
                                         m_aReader.getLocalName () +
                                         "' cannot be expanded");
          case XMLStreamConstants.END_DOCUMENT:
            _end ();
            return;
          default:
            break;
        }
      }
    }
    catch (final XMLStreamException ex)
    {
      throw _wrap (ex);
    }
  }

  /**
   * Get the document node being read.
   *
   * @return The document node. It is live: its subtree grows as {@link #next()} runs and shrinks as
   *         the caller drops nodes.
   */
  @NonNull
  public IXdmNode getDocument ()
  {
    return m_aDocument;
  }

  /**
   * Check whether the nodes this reader creates carry their location.
   *
   * @return <code>true</code> if the nodes this reader creates carry their line and column (see
   *         {@link #open(InputSource, boolean, int, Predicate, boolean)}).
   */
  public boolean isRecordLocations ()
  {
    return m_bRecordLocations;
  }

  /**
   * Get the number of currently open elements.
   *
   * @return The number of open elements (0 = at document level).
   */
  @Nonnegative
  public int getOpenDepth ()
  {
    return m_aSpine.size ();
  }

  /**
   * Read the next event.
   *
   * @return The event. After {@link EEvent#END} every call returns {@link EEvent#END} again.
   * @throws XdmParseException
   *         if the document is not well-formed
   */
  @NonNull
  public EEvent next () throws XdmParseException
  {
    if (m_aQueue.isEmpty ())
    {
      if (m_bEnded)
        return EEvent.END;
      _pump ();
    }
    m_aCurrent = m_aQueue.removeFirst ();
    return m_aCurrent.kind ();
  }

  /**
   * Get the node of the last event.
   *
   * @return The node of the last event: the element for {@link EEvent#ENTER} and
   *         {@link EEvent#EXIT}, the leaf, or the document node for {@link EEvent#END}.
   */
  @NonNull
  public IXdmNode getNode ()
  {
    if (m_aCurrent == null)
      throw new IllegalStateException ("next() was not called");
    return m_aCurrent.node ();
  }

  /**
   * Get the depth of the node of the last event.
   *
   * @return The depth of the node of the last event: the document element is 1, a leaf child of it
   *         2, the document node 0.
   */
  @Nonnegative
  public int getDepth ()
  {
    if (m_aCurrent == null)
      throw new IllegalStateException ("next() was not called");
    return m_aCurrent.depth ();
  }

  /**
   * Detach a completed node from its parent, so that it becomes garbage. The parent is then
   * {@link #isIncomplete(IXdmNode) incomplete}.
   *
   * @param aNode
   *        A node of this document that is not open. May not be <code>null</code>.
   */
  public void drop (@NonNull final IXdmNode aNode)
  {
    ValueEnforcer.notNull (aNode, "Node");
    final AbstractXdmParentNode aParent = (AbstractXdmParentNode) aNode.getParent ();
    if (aParent == null)
      return;
    if (m_aSpine.contains (aNode))
      throw new IllegalArgumentException ("An open element cannot be dropped");
    if (aParent.internalDetachNumbered ((AbstractXdmNode) aNode))
    {
      m_aIncomplete.add (aParent);
      m_aIncomplete.remove (aNode);
    }
  }

  /**
   * Pass over the element the last {@link EEvent#ENTER} returned, with everything inside it,
   * without building any of it, and drop it. No {@link EEvent#EXIT} is returned for it.
   *
   * @throws XdmParseException
   *         if the document is not well-formed
   */
  public void skipSubtree () throws XdmParseException
  {
    if (m_aCurrent == null ||
        m_aCurrent.kind () != EEvent.ENTER ||
        m_aSpine.peekLast () != m_aCurrent.node () ||
        !m_aQueue.isEmpty ())
      throw new IllegalStateException ("skipSubtree() must directly follow the ENTER of an element");

    try
    {
      int nNested = 0;
      while (true)
      {
        if (!m_aReader.hasNext ())
          throw new XdmParseException ("Failed to parse XML: unexpected end of document inside an element");

        final int nEvent = m_aReader.next ();
        if (nEvent == XMLStreamConstants.START_ELEMENT)
        {
          if (m_nMaxElementDepth > 0 && m_aSpine.size () + nNested >= m_nMaxElementDepth)
            throw new XdmParseException ("Failed to parse XML: the element nesting is deeper than " +
                                         m_nMaxElementDepth);
          nNested++;
        }
        else
          if (nEvent == XMLStreamConstants.END_ELEMENT)
          {
            if (nNested == 0)
              break;
            nNested--;
          }
          else
            if (nEvent == XMLStreamConstants.ENTITY_REFERENCE)
            {
              throw new XdmParseException ("Failed to parse XML: the entity '" +
                                           m_aReader.getLocalName () +
                                           "' cannot be expanded");
            }
      }
    }
    catch (final XMLStreamException ex)
    {
      throw _wrap (ex);
    }
    final AbstractXdmParentNode aElement = m_aSpine.removeLast ();
    m_aPreserve.removeLast ();
    aElement.internalSetEndOrder (m_nOrder - 1);
    m_aCurrent = null;
    drop (aElement);
  }

  /**
   * Check whether children were dropped from a node.
   *
   * @param aNode
   *        A node of this document.
   * @return <code>true</code> if {@link #drop(IXdmNode)} took children away from it: its string
   *         value, its child and descendant axes and every walk through it describe less than the
   *         document contains.
   */
  public boolean isIncomplete (@Nullable final IXdmNode aNode)
  {
    return aNode != null && m_aIncomplete.contains (aNode);
  }

  /**
   * Read the rest of the document without dropping anything, for a caller that turns out to need it
   * in full. The result is the tree {@link XdmParser} builds, and no longer
   * {@link XdmDocumentNode#isStreamed() streamed}.
   *
   * @return The complete document node.
   * @throws XdmParseException
   *         if the document is not well-formed
   * @throws IllegalStateException
   *         if a node was dropped or skipped already
   */
  @NonNull
  public IXdmNode readAll () throws XdmParseException
  {
    if (!m_aIncomplete.isEmpty ())
      throw new IllegalStateException ("Nodes were dropped already");
    while (next () != EEvent.END)
    {
      // Keep everything
    }
    m_aDocument.internalSetStreamed (false);
    return m_aDocument;
  }

  /**
   * Close the StAX reader and the stream this reader opened itself. A stream passed in by the
   * caller is not closed.
   *
   * @throws XdmParseException
   *         if closing fails
   */
  public void close () throws XdmParseException
  {
    try
    {
      m_aReader.close ();
      if (m_aOwnedStream != null)
        m_aOwnedStream.close ();
    }
    catch (final XMLStreamException ex)
    {
      throw _wrap (ex);
    }
    catch (final IOException ex)
    {
      throw new XdmParseException ("Failed to close the streamed document: " + ex.getMessage (), ex);
    }
  }

  /**
   * Close a stream, ignoring <code>null</code> and any {@link IOException}.
   */
  private static void _closeQuietly (@Nullable final InputStream aIS)
  {
    if (aIS != null)
      try
      {
        aIS.close ();
      }
      catch (final IOException ex)
      {
        // ignore
      }
  }

  /**
   * Create the JDK StAX factory with the settings of {@link XdmParser}: namespace aware, not
   * coalescing (text is merged by this reader), not validating, the internal DTD subset read and
   * entity references replaced, the external DTD subset ignored, every external resource refused by
   * the resolver, and the {@link XdmParser#ENTITY_LIMITS} and depth limit set.
   *
   * @param nMaxElementDepth
   *        The maximum element nesting depth, 0 for unlimited.
   * @return The new factory.
   */
  @NonNull
  private static XMLInputFactory _createFactory (final int nMaxElementDepth)
  {
    // Always the JDK parser, as in XdmParser
    final XMLInputFactory aFactory = XMLInputFactory.newDefaultFactory ();
    aFactory.setProperty (XMLInputFactory.IS_NAMESPACE_AWARE, Boolean.TRUE);
    aFactory.setProperty (XMLInputFactory.IS_COALESCING, Boolean.FALSE);
    aFactory.setProperty (XMLInputFactory.IS_VALIDATING, Boolean.FALSE);
    aFactory.setProperty (XMLInputFactory.SUPPORT_DTD, Boolean.TRUE);
    aFactory.setProperty (XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
    aFactory.setProperty (XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, Boolean.TRUE);
    aFactory.setProperty ("http://java.sun.com/xml/stream/properties/ignore-external-dtd", Boolean.TRUE);
    aFactory.setXMLResolver ((sPublicId, sSystemId, sBaseUri, sNamespace) -> {
      throw new XMLStreamException ("External resources are not read by the stream reader: " + sSystemId);
    });
    for (final String [] aLimit : XdmParser.ENTITY_LIMITS)
      aFactory.setProperty ("http://www.oracle.com/xml/jaxp/properties/" + aLimit[0], aLimit[1]);
    aFactory.setProperty ("http://www.oracle.com/xml/jaxp/properties/maxElementDepth",
                          Integer.toString (nMaxElementDepth));
    return aFactory;
  }

  /**
   * @param sEncoding
   *        An encoding name, from the source or from the XML declaration. May be <code>null</code>.
   * @return The charset if the name is one that Java knows under another canonical name (as
   *         <code>UTF8</code> or <code>Cp1252</code>) and that encodes the XML declaration as ASCII
   *         does, <code>null</code> otherwise.
   */
  @Nullable
  private static Charset _getAliasCharset (@Nullable final String sEncoding)
  {
    if (sEncoding == null)
      return null;
    final Charset aCharset;
    try
    {
      aCharset = Charset.forName (sEncoding);
    }
    catch (final IllegalCharsetNameException | UnsupportedCharsetException ex)
    {
      // The StAX parser reports the unknown name
      return null;
    }
    // A canonical name is left to the StAX parser, which knows the IANA names
    if (aCharset.name ().equalsIgnoreCase (sEncoding))
      return null;
    // Only where the declaration itself reads the same as in ASCII
    if (!aCharset.canEncode () || !Arrays.equals (DECLARATION_START, "<?xml".getBytes (aCharset)))
      return null;
    return aCharset;
  }

  /**
   * @param aHead
   *        The leading bytes of the document.
   * @param nOffset
   *        The offset after a byte order mark.
   * @return The encoding name of the XML declaration at the offset, <code>null</code> if there is
   *         none.
   */
  @Nullable
  private static String _getDeclaredEncoding (final byte @NonNull [] aHead, final int nOffset)
  {
    final Matcher aMatcher = ENCODING_DECLARATION.matcher (new String (aHead,
                                                                       nOffset,
                                                                       aHead.length - nOffset,
                                                                       StandardCharsets.ISO_8859_1));
    if (!aMatcher.find ())
      return null;
    return aMatcher.group (1) != null ? aMatcher.group (1) : aMatcher.group (2);
  }

  /**
   * Create the StAX reader for a byte stream. The JDK StAX parser knows only the IANA encoding names,
   * while the JDK SAX parser of {@link XdmParser} also reads the Java names (as <code>UTF8</code>
   * or <code>Cp1252</code>). For such a name, from the source or from the XML declaration, the bytes
   * are decoded here and the parser reads characters; any other document is read from the bytes as
   * before. Like the SAX parser, which reads a Java name with a Java reader, malformed and unmappable
   * bytes become U+FFFD under such a name (under <code>UTF-8</code> they stay an error).
   */
  @NonNull
  private static XMLStreamReader _createByteStreamReader (@NonNull final XMLInputFactory aFactory,
                                                          @Nullable final String sSystemId,
                                                          @NonNull final InputStream aIS,
                                                          @Nullable final String sEncoding) throws XMLStreamException,
                                                                                            IOException
  {
    final BufferedInputStream aBIS = new BufferedInputStream (aIS);
    aBIS.mark (MAX_DECLARATION_BYTES);
    final byte [] aHead = aBIS.readNBytes (MAX_DECLARATION_BYTES);
    aBIS.reset ();
    // The encoding name is checked, and a version number 1.x other than 1.0 and 1.1 is read as 1.0
    // (XML 1.0 section 2.8), where the StAX parser refuses it
    final byte [] aReplacedHead = XmlDeclaration.getReplacedHead (aHead, 0, aHead.length);
    InputStream aIn = aBIS;
    if (aReplacedHead != null)
    {
      aBIS.skipNBytes (aReplacedHead.length);
      aIn = new SequenceInputStream (new ByteArrayInputStream (aReplacedHead), aBIS);
    }
    final boolean bUtf8Bom = aHead.length >= UTF8_BOM.length &&
                             Arrays.equals (aHead, 0, UTF8_BOM.length, UTF8_BOM, 0, UTF8_BOM.length);
    final Charset aCharset = _getAliasCharset (sEncoding != null ? sEncoding
                                                                 : _getDeclaredEncoding (aHead,
                                                                                         bUtf8Bom ? UTF8_BOM.length : 0));
    // A byte order mark is skipped only for UTF-8; any other conflict is left to the StAX parser
    if (aCharset != null && (!bUtf8Bom || aCharset.equals (StandardCharsets.UTF_8)))
    {
      if (bUtf8Bom)
        aIn.skipNBytes (UTF8_BOM.length);
      // Replaced as by the Java reader of the SAX parser, so that both read the same characters
      final CharsetDecoder aDecoder = aCharset.newDecoder ()
                                              .onMalformedInput (CodingErrorAction.REPLACE)
                                              .onUnmappableCharacter (CodingErrorAction.REPLACE);
      return aFactory.createXMLStreamReader (sSystemId, new InputStreamReader (aIn, aDecoder));
    }
    return sEncoding != null ? aFactory.createXMLStreamReader (aIn, sEncoding)
                             : aFactory.createXMLStreamReader (sSystemId, aIn);
  }

  /**
   * Start reading a document. The prolog up to the start tag of the document element is read here,
   * so that a document this reader does not stream is refused before the first event.
   *
   * @param aSource
   *        The source: a byte stream, a character stream or a system ID (URL) that the reader
   *        opens. The system ID becomes the document URI. May not be <code>null</code>.
   * @param bLoadExternalEntities
   *        <code>true</code> if the caller would read the document with external entities
   *        ({@link XdmParser#setLoadExternalEntities(boolean)}): a document with an external DTD
   *        subset is then refused, since this reader never reads it. For the same reason there is
   *        no entity resolver here (see
   *        {@link XdmParser#setEntityResolver(org.xml.sax.EntityResolver)}).
   * @param nMaxElementDepth
   *        The maximum element nesting depth, 0 for unlimited.
   * @param aStripWhitespace
   *        The names of the elements whose whitespace-only text children are removed while reading,
   *        unless <code>xml:space="preserve"</code> is in effect. May be <code>null</code> to strip
   *        nothing.
   * @param bRecordLocations
   *        <code>true</code> to give elements, comments and processing instructions the line and
   *        column the parser reports, as {@link XdmParser#setRecordLocations(boolean)} does;
   *        <code>false</code> to leave them out (all locations are then 0), which saves memory per
   *        retained element.
   * @return The reader. Close it after use.
   * @throws XdmStreamUnsupportedException
   *         if the document must be read in full by {@link XdmParser}
   * @throws XdmParseException
   *         if the document cannot be read
   */
  @NonNull
  public static XdmStreamReader open (@NonNull final InputSource aSource,
                                      final boolean bLoadExternalEntities,
                                      @Nonnegative final int nMaxElementDepth,
                                      @Nullable final Predicate <XdmQName> aStripWhitespace,
                                      final boolean bRecordLocations) throws XdmParseException
  {
    ValueEnforcer.notNull (aSource, "Source");
    ValueEnforcer.isGE0 (nMaxElementDepth, "MaxElementDepth");
    final String sSystemId = aSource.getSystemId ();
    final XMLInputFactory aFactory = _createFactory (nMaxElementDepth);
    InputStream aOwned = null;
    final XMLStreamReader aReader;
    try
    {
      if (aSource.getCharacterStream () != null)
        aReader = aFactory.createXMLStreamReader (sSystemId, new XmlDeclarationReader (aSource.getCharacterStream ()));
      else
      {
        InputStream aIS = aSource.getByteStream ();
        if (aIS == null)
        {
          if (sSystemId == null)
            throw new IllegalArgumentException ("The source has neither a stream nor a system ID");
          aOwned = URI.create (sSystemId).toURL ().openStream ();
          aIS = aOwned;
        }
        aReader = _createByteStreamReader (aFactory, sSystemId, aIS, aSource.getEncoding ());
      }
    }
    catch (final XMLStreamException ex)
    {
      _closeQuietly (aOwned);
      throw _wrap (ex);
    }
    catch (final IOException | IllegalArgumentException ex)
    {
      _closeQuietly (aOwned);
      throw new XdmParseException ("Failed to open the streamed document: " + ex.getMessage (), ex);
    }
    @SuppressWarnings ("resource")
    final XdmStreamReader ret = new XdmStreamReader (aReader,
                                                     aOwned,
                                                     sSystemId,
                                                     bLoadExternalEntities,
                                                     nMaxElementDepth,
                                                     aStripWhitespace,
                                                     bRecordLocations);
    try
    {
      final String sVersion = aReader.getVersion ();
      if (sVersion != null && "1.1".equals (sVersion.trim ().toLowerCase (Locale.ROOT)))
        throw new XdmStreamUnsupportedException ("XML 1.1 documents are read in full");
      // The prolog: the DTD is the last place a document can be refused
      while (!ret.m_bEnded && (ret.m_aQueue.isEmpty () || ret.m_aQueue.peekLast ().kind () == EEvent.LEAF))
        ret._pump ();
    }
    catch (final XdmParseException ex)
    {
      try
      {
        ret.close ();
      }
      catch (final XdmParseException ex2)
      {
        // The original error stands
      }
      throw ex;
    }
    return ret;
  }

  /**
   * Start reading a document without node locations ({@link XdmParser#DEFAULT_RECORD_LOCATIONS}).
   *
   * @param aSource
   *        The source. May not be <code>null</code>.
   * @param bLoadExternalEntities
   *        See {@link #open(InputSource, boolean, int, Predicate, boolean)}.
   * @param nMaxElementDepth
   *        The maximum element nesting depth, 0 for unlimited.
   * @param aStripWhitespace
   *        The names of the elements whose whitespace-only text children are removed while reading.
   *        May be <code>null</code> to strip nothing.
   * @return The reader. Close it after use.
   * @throws XdmStreamUnsupportedException
   *         if the document must be read in full by {@link XdmParser}
   * @throws XdmParseException
   *         if the document cannot be read
   */
  @NonNull
  public static XdmStreamReader open (@NonNull final InputSource aSource,
                                      final boolean bLoadExternalEntities,
                                      @Nonnegative final int nMaxElementDepth,
                                      @Nullable final Predicate <XdmQName> aStripWhitespace) throws XdmParseException
  {
    return open (aSource,
                 bLoadExternalEntities,
                 nMaxElementDepth,
                 aStripWhitespace,
                 XdmParser.DEFAULT_RECORD_LOCATIONS);
  }

  /**
   * Start reading a document with the defaults of {@link XdmParser}.
   *
   * @param aSource
   *        The source. May not be <code>null</code>.
   * @return The reader. Close it after use.
   * @throws XdmParseException
   *         if the document cannot be read or is not streamed
   */
  @NonNull
  public static XdmStreamReader open (@NonNull final InputSource aSource) throws XdmParseException
  {
    return open (aSource, XdmParser.DEFAULT_LOAD_EXTERNAL_ENTITIES, XdmParser.DEFAULT_MAX_ELEMENT_DEPTH, null);
  }
}
