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
package com.helger.phoxtrot.xsd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.xml.parsers.DocumentBuilderFactory;

import org.jspecify.annotations.NonNull;
import org.junit.Test;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xdm.bridge.DomToXdm;
import com.helger.phoxtrot.xpath.context.EXsdVersion;

/**
 * Tests for {@link XsdSchema#validateNode(IXdmNode, XsdValidationOptions)} and
 * {@link XsdSchema#assessNode(IXdmNode, XsdValidationOptions)}: a parsed document gives the result
 * of its text.
 *
 * @author Philip Helger
 */
public final class XsdValidateNodeTest
{
  private static final String SCHEMA = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">" +
                                       "<xs:element name=\"order\"><xs:complexType><xs:sequence>" +
                                       "<xs:element ref=\"line\" maxOccurs=\"unbounded\"/>" +
                                       "</xs:sequence><xs:attribute name=\"date\" type=\"xs:date\"/></xs:complexType>" +
                                       "<xs:key name=\"k\"><xs:selector xpath=\"line\"/><xs:field xpath=\"@no\"/></xs:key>" +
                                       "</xs:element>" +
                                       "<xs:element name=\"line\"><xs:complexType><xs:simpleContent>" +
                                       "<xs:extension base=\"xs:decimal\"><xs:attribute name=\"no\" type=\"xs:int\" use=\"required\"/>" +
                                       "</xs:extension></xs:simpleContent></xs:complexType></xs:element>" +
                                       "</xs:schema>";

  /** Invalid three times: a date, a decimal and an int. */
  private static final String INVALID = "<order date=\"2024-02-30\">\n" +
                                        "  <line no=\"1\">1.5</line>\n" +
                                        "  <line no=\"2\">x</line>\n" +
                                        "  <line no=\"y\">2</line>\n" +
                                        "</order>";

  private static final String VALID = "<order date=\"2024-02-29\"><line no=\"1\">1.5</line><line no=\"2\">2</line></order>";

  @NonNull
  private static XsdSchema _compile (@NonNull final String sSchema)
  {
    return XsdSchema.compile (new CommonsArrayList <> (XsdSchemaSource.ofText (sSchema, null)),
                              EXsdVersion.V11,
                              new XsdCompileOptions ().setFileAccess (XsdFileAccess.NONE));
  }

  @NonNull
  private static IXdmNode _parse (@NonNull final String sXml, final boolean bLocations) throws Exception
  {
    return new XdmParser ().setRecordLocations (bLocations).parse (sXml);
  }

  /**
   * @param aResult
   *        XSD validation result
   * @return The errors without line and column, in a fixed order (a tree without locations reports
   *         them in the order they were found).
   */
  @NonNull
  static ICommonsList <String> getUnlocated (@NonNull final XsdValidationResult aResult)
  {
    final ICommonsList <String> ret = new CommonsArrayList <> ();
    for (final XsdError aError : aResult.errors ())
      ret.add (aError.code () +
               "|" +
               aError.message () +
               "|" +
               aError.rule () +
               "|" +
               aError.path () +
               "|" +
               aError.kind () +
               "|" +
               aError.particle ());
    ret.sort (String::compareTo);
    return ret;
  }

  /**
   * @param aAssessment
   *        XSD assessment
   * @return The node types as comparable strings.
   */
  @NonNull
  static ICommonsList <String> getNodeTypes (@NonNull final XsdAssessment aAssessment)
  {
    final ICommonsList <String> ret = new CommonsArrayList <> ();
    for (final XsdNodeType aNodeType : aAssessment.nodeTypes ())
      ret.add (aNodeType.elementPath () +
               (aNodeType.isAttribute () ? "@" + aNodeType.attribute () : "") +
               " " +
               aNodeType.type ().getName () +
               " " +
               (aNodeType.declaration () == null ? "-" : aNodeType.declaration ().getName ()));
    return ret;
  }

  @Test
  public void testLocatedTreeGivesResultOfText () throws Exception
  {
    final XsdSchema aSchema = _compile (SCHEMA);
    final XsdValidationOptions aOptions = new XsdValidationOptions ();
    final XsdValidationResult aText = aSchema.validateText (INVALID, aOptions);
    assertFalse (aText.valid ());
    assertEquals (aText.errors ().toString (), 3, aText.errors ().size ());
    final XsdValidationResult aNode = aSchema.validateNode (_parse (INVALID, true), aOptions);
    assertEquals (aText, aNode);
    assertTrue (aNode.errors ().getFirstOrNull ().line () > 0);
    assertTrue (aSchema.validateNode (_parse (VALID, true)).valid ());
  }

  @Test
  public void testTreeWithoutLocationsHasNoPositions () throws Exception
  {
    final XsdSchema aSchema = _compile (SCHEMA);
    final XsdValidationOptions aOptions = new XsdValidationOptions ();
    final XsdValidationResult aText = aSchema.validateText (INVALID, aOptions);
    final XsdValidationResult aNode = aSchema.validateNode (_parse (INVALID, false), aOptions);
    assertFalse (aNode.valid ());
    for (final XsdError aError : aNode.errors ())
    {
      assertEquals (0, aError.line ());
      assertEquals (0, aError.column ());
    }
    assertEquals (getUnlocated (aText), getUnlocated (aNode));
  }

  @Test
  public void testDomTree () throws Exception
  {
    final XsdSchema aSchema = _compile (SCHEMA);
    final DocumentBuilderFactory aDBF = DocumentBuilderFactory.newInstance ();
    aDBF.setNamespaceAware (true);
    for (final String sXml : new String [] { INVALID, VALID })
    {
      final Document aDom = aDBF.newDocumentBuilder ().parse (new InputSource (new StringReader (sXml)));
      final IXdmNode aTree = DomToXdm.convert (aDom, null);
      assertTrue (aTree.isDocumentOrderAssigned ());
      final XsdValidationResult aText = aSchema.validateText (sXml);
      final XsdValidationResult aNode = aSchema.validateNode (aTree);
      assertTrue (aText.valid () == aNode.valid ());
      assertEquals (getUnlocated (aText), getUnlocated (aNode));
    }
  }

  @Test
  public void testUnnumberedTreeIsNotWritten () throws Exception
  {
    final XsdSchema aSchema = _compile (SCHEMA);
    final IXdmNode aDoc = _parse (INVALID, true);
    // A structural change drops the numbering; the content is unchanged afterwards
    final IXdmNode aComment = IXdmNode.createComment ("c");
    aDoc.appendChild (aComment);
    aDoc.removeChild (aComment);
    assertFalse (aDoc.isDocumentOrderAssigned ());
    final XsdValidationResult aNode = aSchema.validateNode (aDoc);
    // The copy keeps the locations
    assertEquals (aSchema.validateText (INVALID), aNode);
    assertFalse (aDoc.isDocumentOrderAssigned ());
    assertEquals (getNodeTypes (aSchema.assessText (INVALID, new XsdValidationOptions ())),
                  getNodeTypes (aSchema.assessNode (aDoc, new XsdValidationOptions ())));
    assertFalse (aDoc.isDocumentOrderAssigned ());
  }

  @Test
  public void testFactoryBuiltTree ()
  {
    final XsdSchema aSchema = _compile (SCHEMA);
    final IXdmNode aOrder = IXdmNode.createElement (new XdmQName ("order"));
    for (int i = 0; i < 2; i++)
    {
      final IXdmNode aLine = IXdmNode.createElement (new XdmQName ("line"));
      aLine.addAttribute (IXdmNode.createAttribute (new XdmQName ("no"), "7"));
      aLine.appendChild (IXdmNode.createText ("1"));
      aOrder.appendChild (aLine);
    }
    // A parentless element is the validation root
    final XsdValidationResult aResult = aSchema.validateNode (aOrder);
    assertFalse (aResult.valid ());
    assertEquals (1, aResult.errors ().size ());
    assertEquals (0, aResult.errors ().getFirstOrNull ().line ());
    assertFalse (aOrder.isDocumentOrderAssigned ());
  }

  @Test
  public void testElementAsValidationRoot () throws Exception
  {
    final XsdSchema aSchema = _compile (SCHEMA);
    final IXdmNode aDoc = _parse (INVALID, true);
    final IXdmNode aOrder = XsdNodes.rootElement (aDoc);
    // The document element gives the result of the document
    assertEquals (aSchema.validateNode (aDoc), aSchema.validateNode (aOrder));
    // A nested element: only its subtree is assessed, paths are those of the document
    final IXdmNode aThirdLine = aOrder.getChildAtIndex (5);
    assertEquals ("line", aThirdLine.getName ().localName ());
    final XsdValidationResult aLine = aSchema.validateNode (aThirdLine);
    assertFalse (aLine.valid ());
    assertEquals (1, aLine.errors ().size ());
    final XsdError aError = aLine.errors ().getFirstOrNull ();
    assertEquals ("/order[1]/line[3]", aError.path ());
    assertEquals (4, aError.line ());
    assertTrue (aSchema.validateNode (aOrder.getChildAtIndex (1)).valid ());
    // The positions of the assessment are those of the tree
    final ICommonsList <String> aTypes = getNodeTypes (aSchema.assessNode (aThirdLine, new XsdValidationOptions ()));
    assertFalse (aTypes.isEmpty ());
    assertTrue (aTypes.getFirstOrNull (), aTypes.getFirstOrNull ().startsWith ("[0, 2] "));
  }

  @Test
  public void testAssessNodeMatchesAssessText () throws Exception
  {
    final XsdSchema aSchema = _compile (SCHEMA);
    final XsdValidationOptions aOptions = new XsdValidationOptions ();
    for (final String sXml : new String [] { INVALID, VALID })
    {
      final XsdAssessment aText = aSchema.assessText (sXml, aOptions);
      final XsdAssessment aNode = aSchema.assessNode (_parse (sXml, true), aOptions);
      assertEquals (aText.result (), aNode.result ());
      assertEquals (sXml, getNodeTypes (aText), getNodeTypes (aNode));
      assertFalse (getNodeTypes (aNode).isEmpty ());
    }
  }

  @Test
  public void testOtherNodesAreRefused () throws Exception
  {
    final XsdSchema aSchema = _compile (SCHEMA);
    final IXdmNode aDoc = _parse (VALID, false);
    final IXdmNode aAttr = XsdNodes.rootElement (aDoc).getAttributeAtIndex (0);
    try
    {
      aSchema.validateNode (aAttr);
      fail ();
    }
    catch (final IllegalArgumentException ex)
    {
      // expected
    }
    final XsdValidationResult aEmpty = aSchema.validateNode (IXdmNode.createDocument ());
    assertFalse (aEmpty.valid ());
    assertEquals ("no document element", aEmpty.errors ().getFirstOrNull ().message ());
  }

  @Test
  public void testSchemaLocationHintsFromBaseUri () throws Exception
  {
    final Path aDir = Files.createTempDirectory ("xsd-node");
    try
    {
      final Path aXsd = aDir.resolve ("order.xsd");
      Files.writeString (aXsd, SCHEMA, StandardCharsets.UTF_8);
      final Path aXml = aDir.resolve ("order.xml");
      Files.writeString (aXml,
                         VALID.replace ("<order ",
                                        "<order xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"order.xsd\" "),
                         StandardCharsets.UTF_8);
      // The empty schema set: only the hints can supply declarations
      final XsdSchema aEmpty = XsdSchema.compile (new CommonsArrayList <> (),
                                                  EXsdVersion.V11,
                                                  new XsdCompileOptions ().setFileAccess (XsdFileAccess.LOCAL_FILES));
      final IXdmNode aDoc = new XdmParser ().setRecordLocations (true).parse (aXml);
      final XsdValidationOptions aFollow = new XsdValidationOptions ().setFollowSchemaLocationHints (true);
      final XsdValidationOptions aIgnore = new XsdValidationOptions ().setFollowSchemaLocationHints (false);
      assertTrue (aEmpty.validate (aXml, aFollow).valid ());
      assertEquals (aEmpty.validate (aXml, aFollow), aEmpty.validateNode (aDoc, aFollow));
      assertEquals (aEmpty.validate (aXml, aIgnore), aEmpty.validateNode (aDoc, aIgnore));
      assertFalse (aEmpty.validateNode (aDoc, aIgnore).valid ());
      // Without a document URI the hint cannot be resolved
      final IXdmNode aNoUri = new XdmParser ().setRecordLocations (true).parse (Files.readString (aXml));
      assertFalse (aEmpty.validateNode (aNoUri, aFollow).valid ());
    }
    finally
    {
      for (final String sName : new String [] { "order.xsd", "order.xml" })
        Files.deleteIfExists (aDir.resolve (sName));
      Files.deleteIfExists (aDir);
    }
  }

  @Test
  public void testConcurrentValidationsOfOneTree () throws Exception
  {
    final XsdSchema aSchema = _compile (SCHEMA);
    final IXdmNode aDoc = _parse (INVALID, true);
    final XsdValidationResult aExpected = aSchema.validateText (INVALID);
    final ExecutorService aES = Executors.newFixedThreadPool (4);
    try
    {
      final ICommonsList <Future <XsdValidationResult>> aFutures = new CommonsArrayList <> ();
      for (int i = 0; i < 32; i++)
        aFutures.add (aES.submit (() -> aSchema.validateNode (aDoc)));
      for (final Future <XsdValidationResult> aFuture : aFutures)
      {
        final XsdValidationResult aResult = aFuture.get ();
        assertNotNull (aResult);
        assertEquals (aExpected, aResult);
      }
    }
    finally
    {
      aES.shutdown ();
    }
  }
}
