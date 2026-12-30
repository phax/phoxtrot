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
package com.helger.phoxtrot.xdm.jaxp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmConstants;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xdm.XdmValidationException;
import com.helger.phoxtrot.xdm.schema.EXdmContentType;
import com.helger.phoxtrot.xdm.schema.EXdmSimpleVariety;
import com.helger.phoxtrot.xdm.schema.IXdmSchemaSet;
import com.helger.phoxtrot.xdm.schema.IXdmTypeDefinition;
import com.helger.phoxtrot.xdm.schema.XdmSchemaException;
import com.helger.phoxtrot.xdm.schema.XdmSchemaSource;

/**
 * Test class for {@link JdkSchemaProvider}, the schema sets it compiles and their type definitions
 * ({@link JdkTypeDefinition}).
 *
 * @author Philip Helger
 */
public final class JdkSchemaProviderTest
{
  private static final String NS = "urn:t";
  private static final String XSD = "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema' targetNamespace='urn:t' xmlns:t='urn:t'" +
                                    " elementFormDefault='qualified' attributeFormDefault='qualified'>" +
                                    "<xs:element name='root'><xs:complexType><xs:sequence>" +
                                    "<xs:element name='q' type='xs:QName' minOccurs='0'/>" +
                                    "<xs:element name='l' type='t:ints' minOccurs='0'/>" +
                                    "<xs:element name='c' type='t:ct' minOccurs='0'/>" +
                                    "<xs:element name='d' type='xs:string' default='dv' minOccurs='0'/>" +
                                    "<xs:element name='id' type='xs:ID' minOccurs='0' maxOccurs='unbounded'/>" +
                                    "</xs:sequence><xs:attribute name='qa' type='xs:int' default='5'/></xs:complexType></xs:element>" +
                                    "<xs:element name='d' type='xs:string' default='dv'/>" +
                                    "<xs:complexType name='ct'><xs:sequence><xs:element name='n' type='xs:int'/></xs:sequence></xs:complexType>" +
                                    "<xs:simpleType name='ints'><xs:list itemType='xs:int'/></xs:simpleType>" +
                                    "</xs:schema>";

  @Rule
  public final TemporaryFolder m_aTempDir = new TemporaryFolder ();

  private static IXdmSchemaSet _schema () throws XdmSchemaException
  {
    return new JdkSchemaProvider ().compile (new CommonsArrayList <> (new XdmSchemaSource (null, XSD)));
  }

  private static IXdmNode _parse (final String sXml) throws Exception
  {
    return new XdmParser ().parse (sXml);
  }

  private static IXdmNode _parseValidated (final String sXml) throws Exception
  {
    return new XdmParser ().setSchemaSet (_schema ()).parse (sXml).getChildAtIndex (0);
  }

  @Test
  public void testBuiltinSchemaSet () throws Exception
  {
    final IXdmSchemaSet aSet = new JdkSchemaProvider ().compile (new CommonsArrayList <> ());
    final XdmQName aName = new XdmQName (XdmConstants.NS_XS, "int");
    // No component model
    assertNull (aSet.getTypeDefinition (aName));
    assertNull (aSet.getElementDeclaration (aName));
    assertNull (aSet.getAttributeDeclaration (aName));
  }

  @Test
  public void testInvalidSchema ()
  {
    assertThrows (XdmSchemaException.class,
                  () -> new JdkSchemaProvider ().compile (new CommonsArrayList <> (new XdmSchemaSource (null,
                                                                                                         "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'><xs:element name='a' type='xs:nope'/></xs:schema>"))));
  }

  @Test
  public void testReferencedFiles () throws IOException, XdmSchemaException
  {
    final Path aDir = m_aTempDir.getRoot ().toPath ();
    Files.writeString (aDir.resolve ("types.xsd"),
                       "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'><xs:simpleType name='s'><xs:restriction base='xs:string'/></xs:simpleType></xs:schema>",
                       StandardCharsets.UTF_8);
    final Path aMain = aDir.resolve ("main.xsd");
    Files.writeString (aMain,
                       "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'><xs:include schemaLocation='types.xsd'/><xs:element name='a' type='s'/></xs:schema>",
                       StandardCharsets.UTF_8);
    // A source with only a system ID is read by the JDK
    final XdmSchemaSource aSource = new XdmSchemaSource (aMain.toUri ().toString (), null);
    final IXdmSchemaSet aSet = new JdkSchemaProvider ().compile (new CommonsArrayList <> (aSource), true);
    assertNotNull (aSet);

    // Without reading referenced files the include is missing: the type is unknown
    final XdmSchemaSource aText = new XdmSchemaSource (aMain.toUri ().toString (), Files.readString (aMain));
    assertThrows (XdmSchemaException.class, () -> new JdkSchemaProvider ().compile (new CommonsArrayList <> (aText), false));
  }

  @Test
  public void testTypeDefinitions () throws Exception
  {
    final IXdmNode aRoot = _parseValidated ("<root xmlns='urn:t' xmlns:t='urn:t'><q>t:a</q><l>1 2 3</l><c><n>1</n></c></root>");

    // Anonymous complex type
    final IXdmTypeDefinition aRootType = aRoot.getSchemaType ().getTypeDefinition ();
    assertTrue (aRootType instanceof JdkTypeDefinition);
    assertNull (aRootType.getName ());
    assertTrue (aRootType.isAnonymous ());
    // The JDK names anonymous types itself (#AnonType_root)
    assertTrue (aRootType.getAnnotationName ().localName ().startsWith ("#"));
    assertFalse (aRootType.hasComponentModel ());
    assertTrue (aRootType.isComplex ());
    assertThrows (UnsupportedOperationException.class, aRootType::getContentType);
    assertThrows (UnsupportedOperationException.class, aRootType::getBaseType);
    assertNull (aRootType.getVariety ());
    assertNull (aRootType.getItemType ());
    assertNull (aRootType.getBuiltinAtomicType ());
    assertFalse (aRootType.isNamespaceSensitive ());
    assertFalse (aRootType.hasUnionFacets ());
    assertTrue (aRootType.toString ().contains (aRootType.getAnnotationName ().getEQName ()));

    // xs:QName
    final IXdmTypeDefinition aQType = aRoot.getChildAtIndex (0).getSchemaType ().getTypeDefinition ();
    assertEquals (new XdmQName (XdmConstants.NS_XS, "QName"), aQType.getName ());
    assertFalse (aQType.isComplex ());
    assertEquals (EXdmContentType.SIMPLE, aQType.getContentType ());
    assertSame (aQType, aQType.getSimpleContentType ());
    assertEquals (EXdmSimpleVariety.ATOMIC, aQType.getVariety ());
    assertTrue (aQType.getMemberTypes ().isEmpty ());
    assertTrue (aQType.isNamespaceSensitive ());
    assertTrue (aQType.isDerivedFrom (aQType));
    assertTrue (aQType.isDerivedFrom (new XdmQName (XdmConstants.NS_XS, "anySimpleType")));
    assertFalse (aQType.isDerivedFrom (new XdmQName (XdmConstants.NS_XS, "string")));
    assertThrows (UnsupportedOperationException.class, () -> aQType.validate ("a", null));

    // A named list type
    final IXdmTypeDefinition aListType = aRoot.getChildAtIndex (1).getSchemaType ().getTypeDefinition ();
    assertEquals (new XdmQName (NS, "ints"), aListType.getName ());
    assertEquals (EXdmSimpleVariety.LIST, aListType.getVariety ());
    assertFalse (aListType.isNamespaceSensitive ());
    final IXdmTypeDefinition aItemType = aListType.getItemType ();
    assertNotNull (aItemType);
    assertNull (aItemType.getName ());
    assertEquals ("int", aItemType.getBuiltinAtomicType ().localName ());
    assertTrue (aItemType.toString ().endsWith (", item]"));
    // Equality is the identity of the reported type and the item flag
    assertNotEquals (aListType, aItemType);
    assertEquals (aListType.getItemType (), aItemType);
    assertEquals (aListType.getItemType ().hashCode (), aItemType.hashCode ());
    assertEquals (aListType, aListType);
    assertNotEquals (aListType, null);
    assertNotEquals (aListType, "ints");
    // The item type of the list derives from xs:int, not from the list type, and vice versa
    assertTrue (aItemType.isDerivedFrom (new XdmQName (XdmConstants.NS_XS, "int")));
    assertTrue (aItemType.isDerivedFrom (new XdmQName (XdmConstants.NS_XS, "decimal")));
    assertFalse (aItemType.isDerivedFrom (new XdmQName (NS, "ints")));
    assertFalse (aListType.isDerivedFrom (new XdmQName (XdmConstants.NS_XS, "int")));
    assertTrue (aItemType.isDerivedFrom (aListType.getItemType ()));
    assertFalse (aListType.isDerivedFrom (aItemType));
    assertFalse (aItemType.isDerivedFrom (aListType));
    assertFalse (aQType.isDerivedFrom (aListType));

    // A named complex type
    final IXdmTypeDefinition aCType = aRoot.getChildAtIndex (2).getSchemaType ().getTypeDefinition ();
    assertEquals (new XdmQName (NS, "ct"), aCType.getName ());
    assertTrue (aCType.isComplex ());
    assertTrue (aCType.isDerivedFrom (new XdmQName (XdmConstants.NS_XS, "anyType")));
  }

  @Test
  public void testValidateElement () throws Exception
  {
    final IXdmSchemaSet aSet = _schema ();

    // Against the declaration of its name; the default attribute in a namespace gets a prefix
    IXdmNode aDoc = _parse ("<root xmlns='urn:t'><d/></root>");
    IXdmNode aRoot = aDoc.getChildAtIndex (0);
    aSet.validateElement (aRoot, null, false);
    assertNotNull (aRoot.getSchemaType ());
    IXdmNode aAttr = aRoot.getAttribute (NS, "qa");
    assertNotNull (aAttr);
    assertEquals ("5", aAttr.getValue ());
    assertEquals ("ns0", aAttr.getName ().prefix ());
    // Default element content
    assertEquals ("dv", aRoot.getChildAtIndex (0).getStringValue ());

    // An existing prefix for the namespace is used
    aDoc = _parse ("<t:root xmlns:t='urn:t'/>");
    aRoot = aDoc.getChildAtIndex (0);
    aSet.validateElement (aRoot, null, true);
    aAttr = aRoot.getAttribute (NS, "qa");
    assertEquals ("t", aAttr.getName ().prefix ());

    // The prefix ns0 is taken
    aDoc = _parse ("<root xmlns='urn:t' xmlns:ns0='urn:other'/>");
    aRoot = aDoc.getChildAtIndex (0);
    aSet.validateElement (aRoot, null, false);
    assertEquals ("ns1", aRoot.getAttribute (NS, "qa").getName ().prefix ());

    // Against a named type
    final IXdmTypeDefinition aCType = _parseValidated ("<root xmlns='urn:t'><c><n>1</n></c></root>").getChildAtIndex (0)
                                                                                                    .getSchemaType ()
                                                                                                    .getTypeDefinition ();
    aDoc = _parse ("<x xmlns:t='urn:t'><t:n>4</t:n></x>");
    aRoot = aDoc.getChildAtIndex (0);
    aSet.validateElement (aRoot, aCType, false);
    assertEquals ("int", aRoot.getChildAtIndex (0).getSchemaType ().getAtomicBase ().localName ());

    // Against an anonymous type
    final IXdmTypeDefinition aAnon = _parseValidated ("<root xmlns='urn:t'/>").getSchemaType ().getTypeDefinition ();
    final IXdmNode aRoot2 = _parse ("<root xmlns='urn:t'/>").getChildAtIndex (0);
    assertThrows (IllegalArgumentException.class, () -> aSet.validateElement (aRoot2, aAnon, false));

    // Invalid
    final IXdmNode aInvalid = _parse ("<root xmlns='urn:t'><c><n>x</n></c></root>").getChildAtIndex (0);
    XdmValidationException ex = assertThrows (XdmValidationException.class, () -> aSet.validateElement (aInvalid, null, false));
    assertFalse (ex.isDocumentConstraint ());
    assertTrue (ex.getMessage (), ex.getMessage ().startsWith ("Element Q{urn:t}root is not valid: "));

    // Duplicate IDs are a document constraint
    final IXdmNode aDupIDs = _parse ("<root xmlns='urn:t'><id>a</id><id>a</id></root>").getChildAtIndex (0);
    ex = assertThrows (XdmValidationException.class, () -> aSet.validateElement (aDupIDs, null, true));
    assertTrue (ex.isDocumentConstraint ());
    // Without the document-level constraints it is valid
    aSet.validateElement (aDupIDs, null, false);
  }

  @Test
  public void testValidateDocument () throws Exception
  {
    final IXdmSchemaSet aSet = _schema ();

    // Default attribute and default content of an element with only a comment
    final IXdmNode aDoc = _parse ("<root xmlns='urn:t'><d><!--c--></d></root>");
    aSet.validateDocument (aDoc);
    final IXdmNode aRoot = aDoc.getChildAtIndex (0);
    assertEquals ("5", aRoot.getAttribute (NS, "qa").getValue ());
    assertEquals ("dv", aRoot.getChildAtIndex (0).getStringValue ());

    // No document element
    final IXdmNode aEmpty = IXdmNode.createDocument ();
    aEmpty.appendChild (IXdmNode.createComment ("c"));
    assertThrows (IllegalArgumentException.class, () -> aSet.validateDocument (aEmpty));

    // Not valid
    final IXdmNode aInvalid = _parse ("<other/>");
    final XdmValidationException ex = assertThrows (XdmValidationException.class, () -> aSet.validateDocument (aInvalid));
    assertTrue (ex.getMessage (), ex.getMessage ().startsWith ("Document is not valid: "));
    assertFalse (ex.isDocumentConstraint ());
  }
}
