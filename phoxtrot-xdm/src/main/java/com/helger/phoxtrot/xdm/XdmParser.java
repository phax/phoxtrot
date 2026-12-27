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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.EntityResolver2;
import org.xml.sax.helpers.DefaultHandler;

import com.helger.annotation.Nonnegative;
import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.annotation.style.VisibleForTesting;
import com.helger.base.charset.EUnicodeBOM;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.base.string.StringHex;
import com.helger.phoxtrot.xdm.schema.IXdmSchemaSet;

/**
 * Reads XML with the JDK parser into an {@link IXdmNode} tree, also when another JAXP
 * implementation is on the class path. The defaults are safe: secure processing is on and external
 * entities and the external DTD subset are not loaded.
 * <p>
 * With a {@link #setSchemaSet(IXdmSchemaSet) schema set} the document is validated (strict) after
 * the tree is built, and the nodes carry the schema information (see
 * {@link IXdmSchemaSet#validateDocument(IXdmNode)}).
 *
 * @author Philip Helger
 */
@NotThreadSafe
public class XdmParser
{
  /**
   * The default of {@link #setLoadExternalEntities(boolean)}: external entities and the external
   * DTD subset are not read.
   */
  public static final boolean DEFAULT_LOAD_EXTERNAL_ENTITIES = false;
  /**
   * The maximum element nesting depth. JDK 25 enforces 100 under secure processing, JDK 21 enforces
   * none, so the limit is always set explicitly.
   */
  public static final int DEFAULT_MAX_ELEMENT_DEPTH = 10_000;
  /**
   * The schemes the parser may open itself for the external DTD subset and external entities when
   * they are loaded ({@link #setAccessExternalDtd(String)}): all.
   */
  public static final String DEFAULT_ACCESS_EXTERNAL_DTD = "all";
  /**
   * Whether the nodes get the location the parser reports. Off by default: an input document of a
   * transformation or query needs none. Every parse of a stylesheet module, a package, a schema
   * document or a document whose validation errors are reported with a line switches it on
   * explicitly ({@link #setRecordLocations(boolean)}), and a resolver asked for a stylesheet module
   * gets it on as default of the current thread ({@link #getWithRecordLocations(Supplier)}).
   */
  public static final boolean DEFAULT_RECORD_LOCATIONS = false;

  private static final Logger LOGGER = LoggerFactory.getLogger (XdmParser.class);
  // The location default of the parsers and tree builders created on a thread
  // while getWithRecordLocations runs there; not set outside of it
  private static final ThreadLocal <Boolean> RECORD_LOCATIONS_SCOPE = new ThreadLocal <> ();
  // Optimisation: the reusable SAX parser of each thread, without (index 0) and with
  // (index 1) external entities, instead of a new parser per parse; a slot is empty while its
  // parser is in use
  private static final ThreadLocal <SAXParser []> PARSERS = ThreadLocal.withInitial (() -> new SAXParser [2]);
  /**
   * Whether the JDK parser accepts a code point in an XML 1.0 name, per code point that XML 1.0
   * (5th edition) allows; filled on demand
   */
  private static final Map <Integer, Boolean> JDK_NAME_CHARS = new ConcurrentHashMap <> ();
  // The bytes within which an XML declaration must end to be looked at for its encoding
  private static final int MAX_XML_DECLARATION_LENGTH = 512;
  // The encoding pseudo-attribute of an XML declaration
  private static final Pattern ENCODING_DECLARATION = Pattern.compile ("[ \\t\\r\\n]encoding[ \\t\\r\\n]*=[ \\t\\r\\n]*([\"'])([^\"']*)\\1");
  // Documents larger than this are decoded by the parser while it reads, without a string of the
  // whole document next to the bytes
  private static final int MAX_DECODED_BYTES = Integer.MAX_VALUE / 4;

  /**
   * Entity limits of the JDK parser, set explicitly because the secure processing defaults differ
   * between JDK versions (JDK 25 allows only 2,500 entity expansions, JDK 21 64,000). The values
   * are the JDK 21 defaults. They refuse the usual expansion attacks (billion laughs, quadratic
   * blow-up, parameter entities) on every supported JDK. The attributes per element are limited the
   * same way (JDK 25 allows 200, JDK 21 10,000).
   */
  static final String [] [] ENTITY_LIMITS = { { "entityExpansionLimit", "64000" },
                                              { "totalEntitySizeLimit", "50000000" },
                                              { "maxGeneralEntitySizeLimit", "0" },
                                              { "maxParameterEntitySizeLimit", "1000000" },
                                              { "entityReplacementLimit", "3000000" },
                                              { "elementAttributeLimit", "10000" } };

  /**
   * The entity resolver installed on the SAX parser when external entities are read and the user
   * set a resolver: it asks the user's resolver first and returns <code>null</code> (the parser
   * then opens the system ID itself) when that has no answer. A source the user's resolver returns
   * without a system ID gets the absolute system ID of the entity, so that the base URI of the
   * nodes read from it stays the entity's URI.
   */
  @Immutable
  private static final class UserEntityResolver implements EntityResolver2
  {
    private final EntityResolver m_aDelegate;

    UserEntityResolver (@NonNull final EntityResolver aDelegate)
    {
      m_aDelegate = aDelegate;
    }

    /**
     * @return The system ID resolved against the base URI; as written if there is no base URI, if
     *         it is absolute already or if either is no valid URI.
     */
    @Nullable
    private static String _getAbsoluteSystemID (@Nullable final String sBaseURI, @Nullable final String sSystemID)
    {
      if (sSystemID == null || sBaseURI == null)
        return sSystemID;
      try
      {
        final URI aSystemURI = new URI (sSystemID);
        if (aSystemURI.isAbsolute ())
          return sSystemID;
        return new URI (sBaseURI).resolve (aSystemURI).toString ();
      }
      catch (final URISyntaxException | IllegalArgumentException ex)
      {
        return sSystemID;
      }
    }

    /**
     * Never an external subset for a document that declares none: the JDK parser asks for it, but
     * does not apply the declarations of the returned subset, so the user's resolver is not asked.
     */
    @Nullable
    public InputSource getExternalSubset (final String sName, final String sBaseURI)
    {
      return null;
    }

    /**
     * Ask the user's resolver for an external entity or the external DTD subset (name
     * <code>[dtd]</code>): an {@link EntityResolver2} gets the SAX2 call with the system ID as
     * written, any other resolver the SAX1 call with the absolute system ID.
     *
     * @return The user's source (with the absolute system ID filled in if it has none), or
     *         <code>null</code> for the parser's default behaviour.
     */
    @Nullable
    public InputSource resolveEntity (final String sName,
                                      final String sPublicID,
                                      final String sBaseURI,
                                      final String sSystemID) throws SAXException, IOException
    {
      final String sAbsoluteSystemID = _getAbsoluteSystemID (sBaseURI, sSystemID);
      final InputSource ret;
      if (m_aDelegate instanceof final EntityResolver2 aResolver2)
        ret = aResolver2.resolveEntity (sName, sPublicID, sBaseURI, sSystemID);
      else
        ret = m_aDelegate.resolveEntity (sPublicID, sAbsoluteSystemID);
      if (ret != null && ret.getSystemId () == null)
        ret.setSystemId (sAbsoluteSystemID);
      return ret;
    }

    @Nullable
    public InputSource resolveEntity (final String sPublicID, final String sSystemID) throws SAXException, IOException
    {
      return resolveEntity (null, sPublicID, null, sSystemID);
    }
  }

  private boolean m_bLoadExternalEntities = DEFAULT_LOAD_EXTERNAL_ENTITIES;
  private int m_nMaxElementDepth = DEFAULT_MAX_ELEMENT_DEPTH;
  private boolean m_bRecordLocations = isRecordLocationsByDefault ();
  private IXdmSchemaSet m_aSchemaSet;
  private EntityResolver m_aEntityResolver;
  private String m_sAccessExternalDtd = DEFAULT_ACCESS_EXTERNAL_DTD;

  /**
   * Create a parser with the default settings.
   */
  public XdmParser ()
  {}

  /**
   * Check whether external entities and the external DTD subset are read (see
   * {@link #setLoadExternalEntities(boolean)}).
   *
   * @return <code>true</code> if they are read. Default {@link #DEFAULT_LOAD_EXTERNAL_ENTITIES}.
   */
  public final boolean isLoadExternalEntities ()
  {
    return m_bLoadExternalEntities;
  }

  /**
   * Allow external entities and the external DTD subset to be read. Needed for default attributes
   * and entities declared outside the document, but opens the document to local file and network
   * reads, so enable it for trusted input only.
   *
   * @param bLoadExternalEntities
   *        <code>true</code> to load them.
   * @return this for chaining
   */
  @NonNull
  public final XdmParser setLoadExternalEntities (final boolean bLoadExternalEntities)
  {
    m_bLoadExternalEntities = bLoadExternalEntities;
    return this;
  }

  /**
   * Get the SAX entity resolver for the external DTD subset and the external entities (see
   * {@link #setEntityResolver(EntityResolver)}).
   *
   * @return The resolver, or <code>null</code> (the default) for none.
   */
  @Nullable
  public final EntityResolver getEntityResolver ()
  {
    return m_aEntityResolver;
  }

  /**
   * Set a SAX entity resolver for the external DTD subset and the external entities (general and
   * parameter). It is used only when they are read ({@link #setLoadExternalEntities(boolean)});
   * with the default settings nothing external is read and the resolver is never called. It is
   * asked first for every external resource; when it returns <code>null</code> the parser opens the
   * system ID itself, as without a resolver. A returned source without system ID gets the absolute
   * system ID of the entity, which stays the base URI of the nodes read from it. An
   * {@link EntityResolver2} gets the SAX2 call (the system ID as written plus the base URI; the JDK
   * parser passes no entity name), any other resolver the SAX1 call with the absolute system ID.
   * {@link EntityResolver2#getExternalSubset(String, String)} is never called. An exception thrown
   * by the resolver fails the parse with an {@link XdmParseException}.
   * <p>
   * {@link XdmStreamReader} has no such hook: it never reads an external resource (a document that
   * would need one is refused or read in full by this parser instead).
   *
   * @param aEntityResolver
   *        The resolver; <code>null</code> (the default) for none.
   * @return this for chaining
   */
  @NonNull
  public final XdmParser setEntityResolver (@Nullable final EntityResolver aEntityResolver)
  {
    m_aEntityResolver = aEntityResolver;
    return this;
  }

  /**
   * Get the schemes the parser may open itself for the external DTD subset and external entities
   * (see {@link #setAccessExternalDtd(String)}).
   *
   * @return The allowed schemes. Never <code>null</code>. Default
   *         {@link #DEFAULT_ACCESS_EXTERNAL_DTD}.
   */
  @NonNull
  public final String getAccessExternalDtd ()
  {
    return m_sAccessExternalDtd;
  }

  /**
   * Set the schemes the parser may open itself for the external DTD subset and external entities,
   * as the JAXP property {@link XMLConstants#ACCESS_EXTERNAL_DTD} defines it: <code>all</code>, or
   * a comma-separated list of schemes such as <code>file,jar</code>; the empty string allows none.
   * It applies only when they are loaded ({@link #setLoadExternalEntities(boolean)}). A resource
   * the {@link #setEntityResolver(EntityResolver) entity resolver} returns is not checked, so with
   * the empty string only the entity resolver gives access. A resource that is not allowed fails
   * the parse with an {@link XdmParseException}.
   *
   * @param sAccessExternalDtd
   *        The allowed schemes. May not be <code>null</code>; the default is
   *        {@link #DEFAULT_ACCESS_EXTERNAL_DTD}.
   * @return this for chaining
   */
  @NonNull
  public final XdmParser setAccessExternalDtd (@NonNull final String sAccessExternalDtd)
  {
    ValueEnforcer.notNull (sAccessExternalDtd, "AccessExternalDtd");
    m_sAccessExternalDtd = sAccessExternalDtd;
    return this;
  }

  /**
   * Get the maximum element nesting depth.
   *
   * @return The maximum depth; 0 means unlimited. Default {@link #DEFAULT_MAX_ELEMENT_DEPTH}.
   */
  @Nonnegative
  public final int getMaxElementDepth ()
  {
    return m_nMaxElementDepth;
  }

  /**
   * Set the maximum element nesting depth.
   *
   * @param nMaxElementDepth
   *        The maximum element nesting depth; 0 means unlimited, which is unsafe for untrusted
   *        input.
   * @return this for chaining
   */
  @NonNull
  public final XdmParser setMaxElementDepth (@Nonnegative final int nMaxElementDepth)
  {
    ValueEnforcer.isGE0 (nMaxElementDepth, "MaxElementDepth");
    m_nMaxElementDepth = nMaxElementDepth;
    return this;
  }

  /**
   * Get the default location setting of the current thread.
   *
   * @return The location setting a parser or an {@link XdmTreeBuilder} created now on the current
   *         thread starts with: <code>true</code> while {@link #getWithRecordLocations(Supplier)}
   *         runs on this thread, otherwise {@link #DEFAULT_RECORD_LOCATIONS}.
   */
  public static boolean isRecordLocationsByDefault ()
  {
    final Boolean aScoped = RECORD_LOCATIONS_SCOPE.get ();
    return aScoped != null ? aScoped.booleanValue () : DEFAULT_RECORD_LOCATIONS;
  }

  /**
   * Call the supplier with node locations on by default for every parser and every
   * {@link XdmTreeBuilder} created on the current thread meanwhile. A parser whose
   * {@link #setRecordLocations(boolean)} is called keeps that explicit value. Used to resolve a
   * stylesheet module through a resolver that parses with the default setting
   * (<code>IResourceResolver.resolveStylesheetModule</code>). Calls may be nested; the previous
   * default of the thread is restored afterwards, also if the supplier throws.
   *
   * @param <T>
   *        The result type.
   * @param aSupplier
   *        The code to call. May not be <code>null</code>.
   * @return What the supplier returned.
   */
  public static <T> T getWithRecordLocations (@NonNull final Supplier <T> aSupplier)
  {
    ValueEnforcer.notNull (aSupplier, "Supplier");
    final Boolean aPrevious = RECORD_LOCATIONS_SCOPE.get ();
    RECORD_LOCATIONS_SCOPE.set (Boolean.TRUE);
    try
    {
      return aSupplier.get ();
    }
    finally
    {
      if (aPrevious == null)
        RECORD_LOCATIONS_SCOPE.remove ();
      else
        RECORD_LOCATIONS_SCOPE.set (aPrevious);
    }
  }

  /**
   * Check whether the nodes get the line and column the parser reports (see
   * {@link #setRecordLocations(boolean)}).
   *
   * @return <code>true</code> if locations are recorded.
   */
  public final boolean isRecordLocations ()
  {
    return m_bRecordLocations;
  }

  /**
   * Decide whether the nodes get the line and column the parser reports (see
   * {@link IXdmNode#getLine()}). Only elements, comments and processing instructions have location
   * fields (attributes and text nodes report the location of their parent); without, each of them
   * is 8 bytes smaller and all locations are 0. Off by default ({@link #DEFAULT_RECORD_LOCATIONS},
   * or on while {@link #getWithRecordLocations(Supplier)} runs on the creating thread); switch it
   * on for documents whose node locations are read: the error messages of stylesheets and schemas
   * and <code>xsl:try</code> use them, and so does the line of an instance validation error of the
   * native XSD validator (without, such an error has line 0 and only its path). The one rule of
   * phoxtrot: every reader leaves them out, only the parses of stylesheet modules, packages, schema
   * documents and XSD instance validation switch them on (for a stylesheet module read through a
   * resolver: <code>IResourceResolver.resolveStylesheetModule</code>).
   *
   * @param bRecordLocations
   *        <code>true</code> to record them.
   * @return this for chaining
   */
  @NonNull
  public final XdmParser setRecordLocations (final boolean bRecordLocations)
  {
    m_bRecordLocations = bRecordLocations;
    return this;
  }

  /**
   * Get the schema set documents are validated against after they are read (see
   * {@link #setSchemaSet(IXdmSchemaSet)}).
   *
   * @return The schema set, or <code>null</code> if documents are not validated.
   */
  @Nullable
  public final IXdmSchemaSet getSchemaSet ()
  {
    return m_aSchemaSet;
  }

  /**
   * Validate documents against a schema set after they are read. Validation is strict: the document
   * element must be declared, and an invalid document is rejected with an
   * {@link XdmValidationException}. Elements and attributes then carry their {@link XdmSchemaType},
   * <code>xsi:nil</code> sets the nilled property, schema IDs and IDREFs are recognised, and
   * whitespace in element-only content is dropped (see
   * {@link IXdmSchemaSet#validateDocument(IXdmNode)}).
   *
   * @param aSchemaSet
   *        The compiled schema set (thread-safe, may be shared); <code>null</code> to read without
   *        validation.
   * @return this for chaining
   */
  @NonNull
  public final XdmParser setSchemaSet (@Nullable final IXdmSchemaSet aSchemaSet)
  {
    m_aSchemaSet = aSchemaSet;
    return this;
  }

  /**
   * Probe the JDK parser (namespace aware, no other settings) with a small document.
   *
   * @param sXml
   *        The complete document to parse.
   * @return <code>true</code> if it is read without error, <code>false</code> on any parse or
   *         configuration error.
   */
  private static boolean _parsesWithJdk (@NonNull final String sXml)
  {
    try
    {
      final SAXParserFactory aFactory = SAXParserFactory.newDefaultInstance ();
      aFactory.setNamespaceAware (true);
      // StringReader reads from the string itself, NonBlockingStringReader would copy it
      aFactory.newSAXParser ().parse (new InputSource (new StringReader (sXml)), new DefaultHandler ());
      return true;
    }
    catch (final ParserConfigurationException | SAXException | IOException ex)
    {
      return false;
    }
  }

  /**
   * The JDK parser applies the name rules of XML 1.0 (4th edition) to XML 1.0 documents.
   *
   * @return <code>true</code> if the code point is an XML 1.0 (5th edition) name character in a
   *         position where the JDK parser rejects it.
   */
  private static boolean _isRejectedNameChar (final int c)
  {
    if (c < 0x80 || !XmlNames.isNameChar (c))
      return false;
    final Boolean aAccepted = JDK_NAME_CHARS.computeIfAbsent (Integer.valueOf (c), k -> {
      final String sChar = new String (Character.toChars (c));
      boolean bAccepted = _parsesWithJdk ("<a" + sChar + "/>");
      if (bAccepted && XmlNames.isNameStartChar (c))
        bAccepted = _parsesWithJdk ("<" + sChar + "/>");
      return Boolean.valueOf (bAccepted);
    });
    return !aAccepted.booleanValue ();
  }

  /**
   * Get the source text again to explain a parse error, without consuming a stream: only a
   * <code>file:</code> system ID of a source without byte or character stream is read, as UTF-8.
   *
   * @param aSource
   *        The source that failed to parse.
   * @param sText
   *        The text the source was made from, if known.
   * @return <code>sText</code> if not <code>null</code>, otherwise the file content, or
   *         <code>null</code> if it cannot be read.
   */
  @Nullable
  private static String _readSourceText (@NonNull final InputSource aSource, @Nullable final String sText)
  {
    if (sText != null)
      return sText;
    final String sSystemId = aSource.getSystemId ();
    if (aSource.getByteStream () != null || aSource.getCharacterStream () != null || sSystemId == null)
      return null;
    try
    {
      final URI aURI = new URI (sSystemId);
      if (!"file".equalsIgnoreCase (aURI.getScheme ()))
        return null;
      return Files.readString (Path.of (aURI), StandardCharsets.UTF_8);
    }
    catch (final URISyntaxException | IOException | IllegalArgumentException ex)
    {
      // Not readable as UTF-8 text: no explanation, the parser's error stands
      return null;
    }
  }

  /**
   * Explain a parse error that comes from a name the JDK parser does not accept although XML 1.0
   * (5th edition) allows it: the markup of the error line up to the tag at the reported column is
   * searched for such characters.
   *
   * @return The explanation, or <code>null</code> if there is none.
   */
  @Nullable
  private static String _explainNameError (@NonNull final SAXParseException ex, @Nullable final String sText)
  {
    if (sText == null || ex.getLineNumber () < 1)
      return null;
    final String [] aLines = sText.split ("\r\n|\r|\n", -1);
    if (ex.getLineNumber () > aLines.length)
      return null;
    String sLine = aLines[ex.getLineNumber () - 1];
    // Up to the end of the tag at the reported column: the column may lie
    // before or after the character the parser stopped at
    if (ex.getColumnNumber () > 0 && ex.getColumnNumber () < sLine.length ())
    {
      final int nTagEnd = sLine.indexOf ('>', ex.getColumnNumber ());
      if (nTagEnd >= 0)
        sLine = sLine.substring (0, nTagEnd + 1);
    }
    // Names only occur in markup: inside a tag outside quoted values, and in
    // entity references. A line that starts inside a tag is not recognised as
    // such, which only means no explanation.
    final StringBuilder aChars = new StringBuilder ();
    boolean bInTag = false;
    boolean bInRef = false;
    int cQuote = 0;
    int i = 0;
    while (i < sLine.length ())
    {
      final int c = sLine.codePointAt (i);
      i += Character.charCount (c);
      if (cQuote != 0)
      {
        if (c == cQuote)
          cQuote = 0;
        continue;
      }
      if (bInTag)
      {
        if (c == '>')
          bInTag = false;
        else
          if (c == '"' || c == '\'')
            cQuote = c;
      }
      else
        if (bInRef)
        {
          if (c == ';')
            bInRef = false;
        }
        else
        {
          if (c == '<')
            bInTag = true;
          else
            if (c == '&')
              bInRef = true;
          continue;
        }
      final String sChar = StringHex.appendHexStringLeadingZero (new StringBuilder ("U+"), c, 4, true).toString ();
      if (_isRejectedNameChar (c) && aChars.indexOf (sChar) < 0)
      {
        if (!aChars.isEmpty ())
          aChars.append (", ");
        aChars.append (sChar);
      }
    }
    if (aChars.isEmpty ())
      return null;
    return "line " +
           ex.getLineNumber () +
           " contains " +
           aChars +
           ", which XML 1.0 (5th edition) allows in names, but the JDK XML parser applies the name rules of the 4th edition to XML 1.0 documents";
  }

  /**
   * Create a JDK SAX parser with the factory settings of a parse: namespace aware, not validating,
   * secure processing on, and external entities and the external DTD subset as given.
   *
   * @param bLoadExternalEntities
   *        Whether external entities and the external DTD subset are loaded.
   * @return The new parser.
   * @throws ParserConfigurationException
   *         if the JDK parser does not support a setting
   * @throws SAXException
   *         if the JDK parser does not support a feature
   */
  @NonNull
  private static SAXParser _createSAXParser (final boolean bLoadExternalEntities) throws ParserConfigurationException, SAXException
  {
    // Always the JDK parser: the JAXP lookup would pick up another
    // implementation on the class path (e.g. Apache Xerces), which rejects
    // the JDK properties set in _parse
    final SAXParserFactory aFactory = SAXParserFactory.newDefaultInstance ();
    aFactory.setNamespaceAware (true);
    aFactory.setValidating (false);
    aFactory.setFeature (XMLConstants.FEATURE_SECURE_PROCESSING, true);
    aFactory.setFeature ("http://xml.org/sax/features/external-general-entities", bLoadExternalEntities);
    aFactory.setFeature ("http://xml.org/sax/features/external-parameter-entities", bLoadExternalEntities);
    aFactory.setFeature ("http://apache.org/xml/features/nonvalidating/load-external-dtd", bLoadExternalEntities);
    return aFactory.newSAXParser ();
  }

  /**
   * Put a parser back into the cache of the current thread after a parse, reset to its factory
   * settings and without the handlers and resolver of the parse, so that the cache keeps no
   * reference to the tree or to user objects. A parser that cannot be reset is dropped.
   *
   * @param aParsers
   *        The parser cache of the current thread.
   * @param nSlot
   *        The slot of the parser.
   * @param aParser
   *        The parser used for the parse.
   */
  private static void _releaseSAXParser (@NonNull final SAXParser [] aParsers,
                                         final int nSlot,
                                         @NonNull final SAXParser aParser)
  {
    try
    {
      aParser.reset ();
      final XMLReader aReader = aParser.getXMLReader ();
      aReader.setContentHandler (null);
      aReader.setErrorHandler (null);
      aReader.setDTDHandler (null);
      aReader.setEntityResolver (null);
      aReader.setProperty ("http://xml.org/sax/properties/lexical-handler", null);
      aReader.setProperty ("http://xml.org/sax/properties/declaration-handler", null);
      aParsers[nSlot] = aParser;
    }
    catch (final SAXException | RuntimeException ex)
    {
      // Not reused
      LOGGER.warn ("Failed to reset the SAX parser for reuse: " + ex.getMessage ());
    }
  }

  /**
   * Get the source the JDK parser reads: a source with a character stream is read through a
   * {@link BracketHoldBackReader}, which keeps the XML 1.1 scanner of the JDK from misreading a
   * <code>]</code> at the end of its buffer, over an {@link XmlDeclarationReader}, which applies
   * the rules of the XML declaration the JDK parser does not apply. A source of bytes is decoded by
   * the parser itself; the same rules are applied to its XML declaration
   * ({@link XmlDeclaration#getWithDeclarationApplied(InputStream)}). A source with only a system ID
   * is passed on unchanged. The given source is not changed.
   *
   * @param aSource
   *        The source to read.
   * @return The source to pass to the parser.
   * @throws IOException
   *         if the start of a byte stream cannot be read
   */
  @NonNull
  private static InputSource _getParserSource (@NonNull final InputSource aSource) throws IOException
  {
    final Reader aCharStream = aSource.getCharacterStream ();
    final InputSource ret;
    if (aCharStream != null)
      ret = new InputSource (new BracketHoldBackReader (new XmlDeclarationReader (aCharStream)));
    else
      if (aSource.getByteStream () != null)
        ret = new InputSource (XmlDeclaration.getWithDeclarationApplied (aSource.getByteStream ()));
      else
        return aSource;
    ret.setPublicId (aSource.getPublicId ());
    ret.setSystemId (aSource.getSystemId ());
    ret.setEncoding (aSource.getEncoding ());
    return ret;
  }

  /**
   * Read a source with the JDK SAX parser into a tree built by {@link XdmTreeBuilder}: namespace
   * aware, not DTD validating, secure processing on, external entities and the external DTD subset
   * only with {@link #setLoadExternalEntities(boolean)} (then through the
   * {@link #setEntityResolver(EntityResolver) entity resolver} if one is set, and opened by the
   * parser itself only for the schemes of {@link #setAccessExternalDtd(String)}), the
   * {@link #ENTITY_LIMITS} and the {@link #getMaxElementDepth() maximum element depth} set
   * explicitly. With a schema set the finished document is validated afterwards. A parse error that
   * comes from a name the JDK parser rejects against the 5th edition rules gets an explanation
   * appended to the message, which is also logged.
   * <p>
   * The SAX parser is reused: each thread keeps one per setting of external entities. It is taken
   * out of the cache for the parse, so that a parse started during it on the same thread (e.g. from
   * an entity resolver) creates its own.
   *
   * @param aSource
   *        The source to read.
   * @param sText
   *        The source text, if the source was made from a string; used only to explain a parse
   *        error.
   * @return The document node.
   * @throws XdmValidationException
   *         if a schema set is set and the document is not valid against it
   * @throws XdmParseException
   *         on any other parser, configuration or I/O error
   */
  @NonNull
  private IXdmNode _parse (@NonNull final InputSource aSource, @Nullable final String sText) throws XdmParseException
  {
    final SAXParser [] aParsers = PARSERS.get ();
    final int nSlot = m_bLoadExternalEntities ? 1 : 0;
    SAXParser aParser = aParsers[nSlot];
    aParsers[nSlot] = null;
    try
    {
      if (aParser == null)
        aParser = _createSAXParser (m_bLoadExternalEntities);
      final XMLReader aReader = aParser.getXMLReader ();
      // Secure processing denies every external access by default, which
      // would make the features above ineffective; the JDK parser applies the
      // list to the external DTD subset and external entities, but not to a
      // source the entity resolver returns
      if (m_bLoadExternalEntities)
        aReader.setProperty (XMLConstants.ACCESS_EXTERNAL_DTD, m_sAccessExternalDtd);
      final XdmTreeBuilder aBuilder = new XdmTreeBuilder (m_bRecordLocations);
      aReader.setContentHandler (aBuilder);
      aReader.setErrorHandler (aBuilder);
      aReader.setDTDHandler (aBuilder);
      // The user's resolver only where the parser reads external resources
      if (m_bLoadExternalEntities && m_aEntityResolver != null)
        aReader.setEntityResolver (new UserEntityResolver (m_aEntityResolver));
      else
        aReader.setEntityResolver (aBuilder);
      aReader.setProperty ("http://xml.org/sax/properties/lexical-handler", aBuilder);
      aReader.setProperty ("http://xml.org/sax/properties/declaration-handler", aBuilder);
      for (final String [] aLimit : ENTITY_LIMITS)
        aReader.setProperty ("http://www.oracle.com/xml/jaxp/properties/" + aLimit[0], aLimit[1]);
      aReader.setProperty ("http://www.oracle.com/xml/jaxp/properties/maxElementDepth",
                           Integer.toString (m_nMaxElementDepth));
      aReader.parse (_getParserSource (aSource));
      final IXdmNode aDocument = aBuilder.getDocument ();
      if (m_aSchemaSet != null)
        m_aSchemaSet.validateDocument (aDocument);
      return aDocument;
    }
    catch (final SAXParseException ex)
    {
      final String sExplanation = _explainNameError (ex, _readSourceText (aSource, sText));
      if (sExplanation == null)
        throw new XdmParseException ("Failed to parse XML: " + ex.getMessage (), ex);
      final String sMessage = "Failed to parse XML: " + ex.getMessage () + " - " + sExplanation;
      LOGGER.error (sMessage + (aSource.getSystemId () != null ? " [" + aSource.getSystemId () + "]" : ""));
      throw new XdmParseException (sMessage, ex);
    }
    catch (final XmlDeclaration.DeclarationException ex)
    {
      // Raised by the reader before the parser sees the declaration
      throw new XdmParseException ("Failed to parse XML: " + ex.getMessage (),
                                   new SAXParseException (ex.getMessage (),
                                                          aSource.getPublicId (),
                                                          aSource.getSystemId (),
                                                          1,
                                                          1));
    }
    catch (final ParserConfigurationException | SAXException | IOException ex)
    {
      throw new XdmParseException ("Failed to parse XML: " + ex.getMessage (), ex);
    }
    finally
    {
      if (aParser != null)
        _releaseSAXParser (aParsers, nSlot, aParser);
    }
  }

  /**
   * @return <code>true</code> for the XML whitespace bytes (space, tab, line feed, carriage return).
   */
  private static boolean _isXmlWhitespace (final byte n)
  {
    return n == 0x20 || n == 0x09 || n == 0x0a || n == 0x0d;
  }

  /**
   * @return <code>true</code> if the bytes from the given offset start with an XML declaration
   *         (<code>&lt;?xml</code> and whitespace) in an ASCII compatible encoding.
   */
  private static boolean _startsWithXmlDeclaration (final byte @NonNull [] aBytes, final int nStart)
  {
    return aBytes.length >= nStart + 6 &&
           aBytes[nStart] == '<' &&
           aBytes[nStart + 1] == '?' &&
           aBytes[nStart + 2] == 'x' &&
           aBytes[nStart + 3] == 'm' &&
           aBytes[nStart + 4] == 'l' &&
           _isXmlWhitespace (aBytes[nStart + 5]);
  }

  /**
   * @return The length of the UTF-8 byte order mark the bytes start with, 0 if they start without
   *         one.
   */
  private static int _getUtf8BomLength (final byte @NonNull [] aBytes)
  {
    return EUnicodeBOM.BOM_UTF_8.isPresent (aBytes) ? EUnicodeBOM.BOM_UTF_8.getByteCount () : 0;
  }

  /**
   * Decide from the start of a document given as bytes whether it is in UTF-8, as the parser would
   * decide it (XML 1.0 appendix F): a UTF-8 byte order mark or none, the first character
   * <code>&lt;</code> or whitespace, no zero byte among the first four (UTF-16 or UTF-32 without
   * byte order mark), and an XML declaration that names UTF-8 or no encoding, or none. Anything else
   * (another byte order mark or encoding, an XML declaration that does not end within
   * {@value #MAX_XML_DECLARATION_LENGTH} bytes) is left to the parser.
   *
   * @param aBytes
   *        The document.
   * @return The offset of the text after the byte order mark (0 or 3), or -1 if the document is
   *         not known to be in UTF-8.
   */
  @VisibleForTesting
  static int getUtf8TextStart (final byte @NonNull [] aBytes)
  {
    final int nStart = _getUtf8BomLength (aBytes);
    if (nStart >= aBytes.length)
      return -1;
    final byte nFirst = aBytes[nStart];
    if (nFirst != '<' && !_isXmlWhitespace (nFirst))
      return -1;
    final int nProbeEnd = Math.min (aBytes.length, nStart + 4);
    for (int i = nStart; i < nProbeEnd; ++i)
      if (aBytes[i] == 0)
        return -1;
    if (_startsWithXmlDeclaration (aBytes, nStart))
    {
      int nEnd = -1;
      final int nLimit = Math.min (aBytes.length - 1, nStart + MAX_XML_DECLARATION_LENGTH);
      for (int i = nStart + 6; i < nLimit; ++i)
        if (aBytes[i] == '?' && aBytes[i + 1] == '>')
        {
          nEnd = i;
          break;
        }
      if (nEnd < 0)
        return -1;
      final String sDeclaration = new String (aBytes, nStart, nEnd - nStart, StandardCharsets.ISO_8859_1);
      final Matcher aMatcher = ENCODING_DECLARATION.matcher (sDeclaration);
      if (aMatcher.find ())
      {
        if (!"UTF-8".equalsIgnoreCase (aMatcher.group (2)))
          return -1;
      }
      else
      {
        // Fail closed: an encoding declaration of another form (a quote inside the value, no
        // quotes) is left to the parser, which rejects it, instead of reading it as UTF-8
        if (sDeclaration.contains ("encoding"))
          return -1;
      }
    }
    return nStart;
  }

  /**
   * Decode a document given as bytes with the decoder of the JDK if it is in UTF-8 (see
   * {@link #getUtf8TextStart(byte[])}), without the byte order mark.
   *
   * @param aBytes
   *        The document.
   * @return The text, or <code>null</code> if the document is not known to be in UTF-8, is larger
   *         than {@link #MAX_DECODED_BYTES} or contains a byte sequence the decoder replaced (or a
   *         U+FFFD of its own): the parser then decodes the bytes itself and reports a malformed
   *         sequence as it always does.
   */
  @Nullable
  private static String _getAsUtf8Text (final byte @NonNull [] aBytes)
  {
    if (aBytes.length > MAX_DECODED_BYTES)
      return null;
    final int nStart = getUtf8TextStart (aBytes);
    if (nStart < 0)
      return null;
    final String ret = new String (aBytes, nStart, aBytes.length - nStart, StandardCharsets.UTF_8);
    if (ret.indexOf ('\uFFFD') >= 0)
      return null;
    return ret;
  }

  /**
   * Read a document from a SAX input source.
   *
   * @param aSource
   *        The source to read. May not be <code>null</code>.
   * @return The document node.
   * @throws XdmValidationException
   *         if a schema is set and the document is not valid against it
   * @throws XdmParseException
   *         if the document cannot be read
   */
  @NonNull
  public IXdmNode parse (@NonNull final InputSource aSource) throws XdmParseException
  {
    ValueEnforcer.notNull (aSource, "Source");
    return _parse (aSource, null);
  }

  /**
   * Read a document from an XML text.
   *
   * @param sXml
   *        The XML text to read. May not be <code>null</code>. The document has no system ID, so
   *        relative references cannot be resolved.
   * @return The document node.
   * @throws XdmValidationException
   *         if a schema is set and the document is not valid against it
   * @throws XdmParseException
   *         if the document cannot be read
   */
  @NonNull
  public IXdmNode parse (@NonNull final String sXml) throws XdmParseException
  {
    return parse (sXml, null);
  }

  /**
   * Read a document from an XML text with a system ID.
   *
   * @param sXml
   *        The XML text to read. May not be <code>null</code>.
   * @param sSystemId
   *        The system ID of the text, against which the parser resolves relative references (the
   *        external DTD subset and external entities); <code>null</code> for none.
   * @return The document node.
   * @throws XdmValidationException
   *         if a schema is set and the document is not valid against it
   * @throws XdmParseException
   *         if the document cannot be read
   */
  @NonNull
  public IXdmNode parse (@NonNull final String sXml, @Nullable final String sSystemId) throws XdmParseException
  {
    ValueEnforcer.notNull (sXml, "Xml");
    // StringReader reads from the string itself, where NonBlockingStringReader
    // would copy it into a char array first
    final InputSource aSource = new InputSource (new StringReader (sXml));
    aSource.setSystemId (sSystemId);
    return _parse (aSource, sXml);
  }

  /**
   * Read a document from a file with a given system ID. The file is read completely and parsed as
   * with {@link #parse(byte[], String)} (the parser opens a file larger than
   * {@link #MAX_DECODED_BYTES} or one that cannot be read through the system ID itself, and reports
   * the error of the latter).
   *
   * @param aPath
   *        The file to read. May not be <code>null</code>.
   * @param sSystemId
   *        The system ID of the document, e.g. the URI it was given by. May not be
   *        <code>null</code>.
   * @return The document node.
   * @throws XdmValidationException
   *         if a schema is set and the document is not valid against it
   * @throws XdmParseException
   *         if the document cannot be read
   * @since 0.6.1
   */
  @NonNull
  public IXdmNode parse (@NonNull final Path aPath, @NonNull final String sSystemId) throws XdmParseException
  {
    ValueEnforcer.notNull (aPath, "Path");
    ValueEnforcer.notNull (sSystemId, "SystemId");
    // Optimisation: reading the whole file and decoding it (parse (byte [], String)) is faster
    // than letting the parser open the URL and read it in pieces (on a 913 KB invoice 731 instead
    // of 1013 µs); a large file and one that cannot be read go to the parser, so that it streams
    // the first and reports the error of the second as before
    try
    {
      if (Files.size (aPath) <= MAX_DECODED_BYTES)
        return parse (Files.readAllBytes (aPath), sSystemId);
    }
    catch (final IOException ex)
    {
      // The parser reports it below
    }
    return parse (new InputSource (sSystemId));
  }

  /**
   * Read a document from a file, see {@link #parse(Path, String)}.
   *
   * @param aPath
   *        The file to read. May not be <code>null</code>. Its URI becomes the system ID of the
   *        source.
   * @return The document node.
   * @throws XdmValidationException
   *         if a schema is set and the document is not valid against it
   * @throws XdmParseException
   *         if the document cannot be read
   */
  @NonNull
  public IXdmNode parse (@NonNull final Path aPath) throws XdmParseException
  {
    ValueEnforcer.notNull (aPath, "Path");
    return parse (aPath, aPath.toUri ().toString ());
  }

  /**
   * Read a document from bytes. A document in UTF-8 (by its byte order mark, its XML declaration
   * or the default of XML without either) is decoded with the decoder of the JDK, which is faster
   * than the decoder of the SAX parser; any other document, and one with a malformed UTF-8
   * sequence, is decoded by the parser as the bytes of an {@link InputSource} would be. The result
   * is the same in both cases, also for errors.
   *
   * @param aBytes
   *        The document. May not be <code>null</code>.
   * @param sSystemId
   *        The system ID of the document, against which the parser resolves relative references (the
   *        external DTD subset and external entities); <code>null</code> for none.
   * @return The document node.
   * @throws XdmValidationException
   *         if a schema is set and the document is not valid against it
   * @throws XdmParseException
   *         if the document cannot be read
   * @since 0.6.1
   */
  @NonNull
  public IXdmNode parse (final byte @NonNull [] aBytes, @Nullable final String sSystemId) throws XdmParseException
  {
    ValueEnforcer.notNull (aBytes, "Bytes");
    // Optimisation: the JDK decodes UTF-8 faster than the reader of the SAX parser (on a 913 KB
    // invoice 668 instead of 827 µs, decoding included)
    final String sText = _getAsUtf8Text (aBytes);
    final InputSource aSource = sText != null ? new InputSource (new StringReader (sText))
                                              : new InputSource (new ByteArrayInputStream (aBytes));
    aSource.setSystemId (sSystemId);
    return _parse (aSource, sText);
  }

  /**
   * Read a document of which the caller knows that it is in UTF-8, whatever its XML declaration
   * says. A UTF-8 byte order mark is skipped. The bytes are decoded with the decoder of the JDK
   * without looking at the start of the document as {@link #parse(byte[], String)} does; a document
   * with a malformed UTF-8 sequence (and one larger than {@link #MAX_DECODED_BYTES}) is decoded by
   * the parser as UTF-8 and refused with its error. For a document of unknown encoding use
   * {@link #parse(byte[], String)}, which decodes UTF-8 the same way when the document is in UTF-8.
   *
   * @param aBytes
   *        The document in UTF-8. May not be <code>null</code>.
   * @param sSystemId
   *        The system ID of the document, against which the parser resolves relative references (the
   *        external DTD subset and external entities); <code>null</code> for none.
   * @return The document node.
   * @throws XdmValidationException
   *         if a schema is set and the document is not valid against it
   * @throws XdmParseException
   *         if the document cannot be read
   * @since 0.6.1
   */
  @NonNull
  public IXdmNode parseUtf8 (final byte @NonNull [] aBytes, @Nullable final String sSystemId) throws XdmParseException
  {
    ValueEnforcer.notNull (aBytes, "Bytes");
    final int nStart = _getUtf8BomLength (aBytes);
    final int nLength = aBytes.length - nStart;
    String sText = null;
    // Optimisation: the JDK decodes UTF-8 faster than the reader of the SAX parser
    if (nLength <= MAX_DECODED_BYTES)
    {
      sText = new String (aBytes, nStart, nLength, StandardCharsets.UTF_8);
      if (sText.indexOf ('\uFFFD') >= 0)
        sText = null;
    }
    final InputSource aSource;
    if (sText != null)
      aSource = new InputSource (new StringReader (sText));
    else
    {
      // The given encoding overrides the XML declaration, as the decoded text above does
      aSource = new InputSource (new ByteArrayInputStream (aBytes, nStart, nLength));
      aSource.setEncoding (StandardCharsets.UTF_8.name ());
    }
    aSource.setSystemId (sSystemId);
    return _parse (aSource, sText);
  }

  /**
   * Read a document from a stream: all of it is read first and then parsed as with
   * {@link #parse(byte[], String)}. The stream is not closed.
   *
   * @param aIS
   *        The stream to read. May not be <code>null</code>.
   * @param sSystemId
   *        The system ID of the document, against which the parser resolves relative references (the
   *        external DTD subset and external entities); <code>null</code> for none.
   * @return The document node.
   * @throws XdmValidationException
   *         if a schema is set and the document is not valid against it
   * @throws XdmParseException
   *         if the stream cannot be read or the document cannot be parsed
   * @since 0.6.1
   */
  @NonNull
  public IXdmNode parse (@NonNull final InputStream aIS, @Nullable final String sSystemId) throws XdmParseException
  {
    ValueEnforcer.notNull (aIS, "InputStream");
    final byte [] aBytes;
    try
    {
      aBytes = aIS.readAllBytes ();
    }
    catch (final IOException ex)
    {
      throw new XdmParseException ("Failed to parse XML: " + ex.getMessage (), ex);
    }
    return parse (aBytes, sSystemId);
  }
}
