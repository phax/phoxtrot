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
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xsd.XsdTestSupport.CodeCase;
import com.helger.phoxtrot.xsd.XsdTestSupport.Compiled;
import com.helger.phoxtrot.xsd.XsdTestSupport.EVerdict;

/**
 * Schema and instance rules checked against the clauses of XSD 1.0 and 1.1
 * where go-xslt's reading differs: value constraints and whitespace, xsi:nil
 * whitespace, bound lexicals, the complete attribute wildcard, conditional
 * inclusion, occurrence whitespace, the XPath default namespace and the
 * identity-constraint and regular expression grammars.
 *
 * @author Philip Helger
 */
public final class XsdSpecClauseTest
{
  private static final String XS = "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'" +
                                   " xmlns:vc='http://www.w3.org/2007/XMLSchema-versioning'>";
  private static final String XSI = " xmlns:xsi='http://www.w3.org/2001/XMLSchema-instance'";

  @Rule
  public final TemporaryFolder m_aTmp = new TemporaryFolder ();

  @NonNull
  private static Compiled _compile (@NonNull final String sSchema, @Nullable final Path aBase, @NonNull final EXsdVersion eVersion)
  {
    return XsdTestSupport.compile (sSchema, aBase, eVersion);
  }

  private static void _assertInstance (@NonNull final String sSchema,
                                       @NonNull final String sInstance,
                                       @NonNull final EVerdict eExpected)
  {
    for (final EXsdVersion eVersion : EXsdVersion.values ())
    {
      final Compiled aCompiled = _compile (sSchema, null, eVersion);
      assertEquals (aCompiled.message (), EVerdict.VALID, aCompiled.verdict ());
      assertEquals (eVersion + " " + sInstance, eExpected, XsdTestSupport.validate (aCompiled.schema (), sInstance));
    }
  }

  private static void _assertSchema (@NonNull final String sSchema, @NonNull final EVerdict eExpected)
  {
    for (final EXsdVersion eVersion : EXsdVersion.values ())
      assertEquals (eVersion.toString (), eExpected, _compile (sSchema, null, eVersion).verdict ());
  }

  @Test
  public void testNilWhitespace ()
  {
    // xsi:nil is an xs:boolean, so its value is whitespace-collapsed
    _assertInstance (XS + "<xs:element name='e' type='xs:int' nillable='true'/></xs:schema>",
                     "<e" + XSI + " xsi:nil=' true '/>",
                     EVerdict.VALID);
  }

  @Test
  public void testValueConstraintWhitespace ()
  {
    // Whitespace is character content (cvc-elt.5.2): it is compared with the
    // fixed value and replaces a default
    final String sFixed = XS + "<xs:element name='e' type='xs:string' fixed='abc'/></xs:schema>";
    _assertInstance (sFixed, "<e> </e>", EVerdict.INVALID);
    _assertInstance (sFixed, "<e/>", EVerdict.VALID);
    _assertInstance (sFixed, "<e>abc</e>", EVerdict.VALID);
    final String sDefault = XS + "<xs:element name='e' type='xs:int' default='5'/></xs:schema>";
    _assertInstance (sDefault, "<e> </e>", EVerdict.INVALID);
    _assertInstance (sDefault, "<e/>", EVerdict.VALID);
    _assertInstance (sDefault, "<e><!-- c --></e>", EVerdict.VALID);
  }

  @Test
  public void testBoundWhitespace ()
  {
    // The bound has no timezone once collapsed: against a timezoned value the
    // order depends on the imputed offset, so the pair is incomparable
    _assertInstance (XS +
                     "<xs:element name='e'><xs:simpleType><xs:restriction base='xs:dateTime'>" +
                     "<xs:maxInclusive value='2000-01-01T00:00:00 '/></xs:restriction></xs:simpleType></xs:element></xs:schema>",
                     "<e>2000-01-01T10:00:00+14:00</e>",
                     EVerdict.INVALID);
  }

  @Test
  public void testCompleteWildcardProcessContents ()
  {
    // The local xs:anyAttribute's processContents wins over the group's
    _assertInstance (XS +
                     "<xs:attributeGroup name='g'><xs:anyAttribute processContents='strict'/></xs:attributeGroup>" +
                     "<xs:element name='e'><xs:complexType><xs:attributeGroup ref='g'/>" +
                     "<xs:anyAttribute processContents='skip'/></xs:complexType></xs:element></xs:schema>",
                     "<e xmlns:f='urn:f' f:x='1'/>",
                     EVerdict.VALID);
    // Without a local one, the first group wildcard's
    _assertInstance (XS +
                     "<xs:attributeGroup name='g1'><xs:anyAttribute processContents='skip'/></xs:attributeGroup>" +
                     "<xs:attributeGroup name='g2'><xs:anyAttribute processContents='strict'/></xs:attributeGroup>" +
                     "<xs:element name='e'><xs:complexType><xs:attributeGroup ref='g1'/><xs:attributeGroup ref='g2'/>" +
                     "</xs:complexType></xs:element></xs:schema>",
                     "<e xmlns:f='urn:f' f:x='1'/>",
                     EVerdict.VALID);
  }

  @Test
  public void testIntersectTwoOther () throws IOException
  {
    final Path aDir = m_aTmp.getRoot ().toPath ();
    Files.writeString (aDir.resolve ("b.xsd"),
                       "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema' targetNamespace='urn:b'>" +
                                               "<xs:attributeGroup name='g'><xs:anyAttribute namespace='##other' processContents='lax'/>" +
                                               "</xs:attributeGroup></xs:schema>");
    final String sSchema = "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema' targetNamespace='urn:a' xmlns:b='urn:b'>" +
                           "<xs:import namespace='urn:b' schemaLocation='b.xsd'/>" +
                           "<xs:element name='e'><xs:complexType><xs:attributeGroup ref='b:g'/>" +
                           "<xs:anyAttribute namespace='##other' processContents='lax'/></xs:complexType></xs:element></xs:schema>";
    // 1.0: not(a) and not(b) have no expressible intersection
    assertEquals (EVerdict.INVALID, _compile (sSchema, aDir, EXsdVersion.V10).verdict ());
    // 1.1: not {a, b, absent}
    final Compiled aCompiled = _compile (sSchema, aDir, EXsdVersion.V11);
    assertEquals (aCompiled.message (), EVerdict.VALID, aCompiled.verdict ());
    assertEquals (EVerdict.VALID, XsdTestSupport.validate (aCompiled.schema (), "<a:e xmlns:a='urn:a' xmlns:c='urn:c' c:x='1'/>"));
    assertEquals (EVerdict.INVALID, XsdTestSupport.validate (aCompiled.schema (), "<a:e xmlns:a='urn:a' xmlns:b='urn:b' b:x='1'/>"));
    assertEquals (EVerdict.INVALID, XsdTestSupport.validate (aCompiled.schema (), "<a:e xmlns:a='urn:a' a:x='1'/>"));
  }

  @Test
  public void testConditionalInclusionNames ()
  {
    // Only expanded names in the XML Schema namespace name built-in types and
    // facets: my:string is unknown, so the xs:int declaration is ignored
    final String sMy = XS.replace (">", " xmlns:my='urn:my'>");
    _assertInstance (sMy +
                     "<xs:element name='e' type='xs:int' vc:typeAvailable='my:string'/>" +
                     "<xs:element name='e' type='xs:string' vc:typeUnavailable='my:string'/></xs:schema>",
                     "<e>abc</e>",
                     EVerdict.VALID);
    _assertInstance (sMy +
                     "<xs:element name='e' type='xs:int' vc:facetAvailable='my:pattern'/>" +
                     "<xs:element name='e' type='xs:string' vc:facetUnavailable='my:pattern'/></xs:schema>",
                     "<e>abc</e>",
                     EVerdict.VALID);
    // xs:anyType and xs:anySimpleType are built-in types
    _assertInstance (XS +
                     "<xs:element name='e' type='xs:int' vc:typeAvailable='xs:anyType xs:anySimpleType'/>" +
                     "<xs:element name='e' type='xs:string' vc:typeUnavailable='xs:anyType xs:anySimpleType'/></xs:schema>",
                     "<e>abc</e>",
                     EVerdict.INVALID);
  }

  @Test
  public void testVersionIsDecimal ()
  {
    // vc:minVersion is an xs:decimal: INF is no value of it
    final String sSchema = XS + "<xs:element name='e' type='xs:int' vc:minVersion='INF'/></xs:schema>";
    assertEquals (EVerdict.INVALID, _compile (sSchema, null, EXsdVersion.V11).verdict ());
    final String sPlus = XS + "<xs:element name='e' type='xs:int' vc:minVersion='+1.1'/></xs:schema>";
    assertEquals (EVerdict.VALID, _compile (sPlus, null, EXsdVersion.V11).verdict ());
  }

  @Test
  public void testOccursWhitespace ()
  {
    _assertInstance (XS +
                     "<xs:element name='e'><xs:complexType><xs:sequence>" +
                     "<xs:element name='c' maxOccurs=' unbounded '/></xs:sequence></xs:complexType></xs:element></xs:schema>",
                     "<e><c/><c/><c/></e>",
                     EVerdict.VALID);
  }

  @Test
  public void testXPathDefaultNamespaceOfHost ()
  {
    // ##defaultNamespace is the default namespace in scope at the host
    // element (urn:b at the selector), not at xs:schema (urn:a)
    final String sSchema = "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema' targetNamespace='urn:b'" +
                           " elementFormDefault='qualified' xmlns='urn:a' xpathDefaultNamespace='##defaultNamespace'>" +
                           "<xs:element name='e'><xs:complexType><xs:sequence>" +
                           "<xs:element name='i' type='xs:string' maxOccurs='unbounded'/></xs:sequence></xs:complexType>" +
                           "<xs:unique name='u'><xs:selector xmlns='urn:b' xpath='i'/><xs:field xpath='.'/></xs:unique>" +
                           "</xs:element></xs:schema>";
    final Compiled aCompiled = _compile (sSchema, null, EXsdVersion.V11);
    assertEquals (aCompiled.message (), EVerdict.VALID, aCompiled.verdict ());
    assertEquals (EVerdict.INVALID, XsdTestSupport.validate (aCompiled.schema (), "<e xmlns='urn:b'><i>1</i><i>1</i></e>"));
    assertEquals (EVerdict.VALID, XsdTestSupport.validate (aCompiled.schema (), "<e xmlns='urn:b'><i>1</i><i>2</i></e>"));
  }

  @Test
  public void testIdentityXPathAdjacentNames ()
  {
    _assertSchema (XS +
                   "<xs:element name='e'><xs:unique name='u'><xs:selector xpath='a b'/><xs:field xpath='.'/>" +
                   "</xs:unique></xs:element></xs:schema>",
                   EVerdict.INVALID);
    _assertSchema (XS +
                   "<xs:element name='e'><xs:unique name='u'><xs:selector xpath=' a / b | .// c '/><xs:field xpath='@ x'/>" +
                   "</xs:unique></xs:element></xs:schema>",
                   EVerdict.VALID);
  }

  @Test
  public void testRegexUnescapedBrace ()
  {
    // '}' is not a NormalChar
    _assertSchema (XS +
                   "<xs:element name='e'><xs:simpleType><xs:restriction base='xs:string'>" +
                   "<xs:pattern value='a}'/></xs:restriction></xs:simpleType></xs:element></xs:schema>",
                   EVerdict.INVALID);
    _assertSchema (XS +
                   "<xs:element name='e'><xs:simpleType><xs:restriction base='xs:string'>" +
                   "<xs:pattern value='a\\}{2}'/></xs:restriction></xs:simpleType></xs:element></xs:schema>",
                   EVerdict.VALID);
  }

  @Test
  public void testErrorCodes ()
  {
    final Compiled aMixed = _compile (XS +
                                      "<xs:complexType name='b'/><xs:complexType name='t' mixed='true'>" +
                                      "<xs:complexContent mixed='false'><xs:extension base='b'/></xs:complexContent>" +
                                      "</xs:complexType></xs:schema>",
                                      null,
                                      EXsdVersion.V11);
    assertEquals (EVerdict.INVALID, aMixed.verdict ());
    assertTrue (aMixed.message (), aMixed.message ().contains ("src-ct.5"));
    final Compiled aImport = _compile (XS + "<xs:import/></xs:schema>", null, EXsdVersion.V11);
    assertEquals (EVerdict.INVALID, aImport.verdict ());
    assertTrue (aImport.message (), aImport.message ().contains ("src-import.1.2"));
  }

  @Test
  public void testAlternativeContext () throws IOException
  {
    // XSD 1.1 Part 1: the default collection is empty (3.13.4.2), the copy of
    // the element keeps its base URI (3.12.4 clause 1.1, appendix D) and the
    // static base URI is the one of the xs:alternative element (3.13.2)
    final Path aDir = m_aTmp.newFolder ("cta").toPath ();
    final String sSchema = XS +
                           "<xs:element name='when' type='xs:anySimpleType'>" +
                           "<xs:alternative test=\"empty(collection()) and ends-with(base-uri(.), 'when.xml')" +
                           " and ends-with(static-base-uri(), 'when.xsd')\" type='xs:date'/>" +
                           "<xs:alternative type='xs:error'/>" +
                           "</xs:element></xs:schema>";
    final Path aSchemaFile = aDir.resolve ("when.xsd");
    Files.writeString (aSchemaFile, sSchema);
    final XsdSchema aSchema = XsdSchema.compile (new CommonsArrayList <> (XsdSchemaSource.ofFile (aSchemaFile)), EXsdVersion.V11, null);
    final Path aInstance = aDir.resolve ("when.xml");
    Files.writeString (aInstance, "<when>2010-10-16</when>");
    assertTrue (aSchema.validate (aInstance).valid ());
    // Another document name selects the error alternative
    final Path aOther = aDir.resolve ("other.xml");
    Files.writeString (aOther, "<when>2010-10-16</when>");
    assertTrue (!aSchema.validate (aOther).valid ());
  }

  /** The types of the value constraint tests: mixed content and what xsi:type can put in its place. */
  private static final String VC_TYPES = "<xs:complexType name='mixed' mixed='true'><xs:sequence><xs:element name='a' minOccurs='0'/></xs:sequence></xs:complexType>" +
                                         "<xs:complexType name='only'><xs:complexContent><xs:restriction base='mixed'><xs:sequence><xs:element name='a' minOccurs='0'/></xs:sequence></xs:restriction></xs:complexContent></xs:complexType>" +
                                         "<xs:complexType name='empty'><xs:complexContent><xs:restriction base='mixed'/></xs:complexContent></xs:complexType>" +
                                         "<xs:complexType name='same' mixed='true'><xs:complexContent><xs:restriction base='mixed'><xs:sequence><xs:element name='a' minOccurs='0'/></xs:sequence></xs:restriction></xs:complexContent></xs:complexType>" +
                                         "<xs:complexType name='ext' mixed='true'><xs:complexContent><xs:extension base='mixed'><xs:attribute name='k'/></xs:extension></xs:complexContent></xs:complexType>" +
                                         "<xs:complexType name='needs' mixed='true'><xs:complexContent><xs:restriction base='mixed'><xs:sequence><xs:element name='a'/></xs:sequence></xs:restriction></xs:complexContent></xs:complexType>" +
                                         "<xs:complexType name='simple'><xs:simpleContent><xs:restriction base='mixed'><xs:simpleType><xs:restriction base='xs:string'/></xs:simpleType></xs:restriction></xs:simpleContent></xs:complexType>" +
                                         "<xs:complexType name='number'><xs:simpleContent><xs:restriction base='mixed'><xs:simpleType><xs:restriction base='xs:int'/></xs:simpleType></xs:restriction></xs:simpleContent></xs:complexType>" +
                                         "<xs:simpleType name='short'><xs:restriction base='xs:string'><xs:maxLength value='2'/></xs:restriction></xs:simpleType>";

  private static CodeCase _cc (@NonNull final String sInstance, @NonNull final String sRule)
  {
    return new CodeCase (sInstance, sRule);
  }

  /** An element with xsi:type and the given content. */
  @NonNull
  private static String _typed (@NonNull final String sName, @NonNull final String sType, @NonNull final String sContent)
  {
    return "<" + sName + XSI + " xmlns:xs='http://www.w3.org/2001/XMLSchema' xsi:type='" + sType + "'>" + sContent + "</" + sName + ">";
  }

  /**
   * A value constraint that supplies the content must be a valid default for a
   * type given by xsi:type (cvc-elt 5.1.1, Element Default Valid (Immediate):
   * 1.0 3.3.6, 1.1 3.3.6.2), in both versions (go-xslt
   * <code>TestValueConstraintInstanceType</code>).
   */
  @Test
  public void testValueConstraintInstanceType ()
  {
    final String sInvalid = "cvc-elt.5.1.1";
    final ICommonsList <CodeCase> aCases = new CommonsArrayList <> ();
    // Nilled: the constraint does not apply
    aCases.add (_cc ("<mn" + XSI + " xsi:type='only' xsi:nil='true'/>", ""));
    aCases.add (_cc (_typed ("mn", "only", ""), sInvalid));
    // Simple types: the value has to be valid for the actual type, and is not
    // normalised for it
    aCases.add (_cc (_typed ("s", "short", ""), "cvc-"));
    aCases.add (_cc (_typed ("s", "short", "xy"), ""));
    aCases.add (_cc (_typed ("s2", "short", ""), ""));
    aCases.add (_cc (_typed ("sp", "xs:token", ""), sInvalid));
    aCases.add (_cc (_typed ("sp", "xs:string", ""), ""));
    aCases.add (_cc (_typed ("sp", "xs:token", " y "), ""));
    aCases.add (_cc (_typed ("dec", "xs:int", ""), ""));
    aCases.add (_cc (_typed ("dec", "xs:int", "7"), ""));
    aCases.add (_cc (_typed ("any", "xs:int", ""), "cvc-"));
    aCases.add (_cc (_typed ("any", "xs:string", ""), ""));
    aCases.add (_cc (_typed ("any", "xs:anyType", ""), ""));
    aCases.add (_cc (_typed ("any", "only", ""), sInvalid));
    // fixed, default
    for (final String sName : new String [] { "m", "md" })
    {
      aCases.add (_cc ("<" + sName + "/>", ""));
      aCases.add (_cc (_typed (sName, "mixed", ""), ""));
      aCases.add (_cc (_typed (sName, "same", ""), ""));
      aCases.add (_cc (_typed (sName, "ext", ""), ""));
      aCases.add (_cc (_typed (sName, "only", ""), sInvalid));
      aCases.add (_cc (_typed (sName, "only", "<!-- --><?p ?>"), sInvalid));
      aCases.add (_cc (_typed (sName, "empty", ""), sInvalid));
      aCases.add (_cc (_typed (sName, "simple", ""), ""));
      aCases.add (_cc (_typed (sName, "number", ""), "cvc-"));
      // Mixed, but the particle is not emptiable: the content model says so
      aCases.add (_cc (_typed (sName, "needs", ""), "cvc-complex-type.2.4"));
    }
    // With children of its own the element is what is validated
    aCases.add (_cc (_typed ("md", "only", "<a/>"), ""));
    aCases.add (_cc (_typed ("md", "only", " "), ""));
    aCases.add (_cc (_typed ("md", "needs", "<a/>"), ""));
    aCases.add (_cc (_typed ("md", "number", "5"), ""));
    aCases.add (_cc (_typed ("free", "only", ""), ""));
    XsdTestSupport.assertCodeCases ("value constraint and xsi:type",
                                    XS +
                                                                     VC_TYPES +
                                                                     "<xs:element name='m' type='mixed' fixed='x'/>" +
                                                                     "<xs:element name='md' type='mixed' default='x'/>" +
                                                                     "<xs:element name='mn' type='mixed' default='x' nillable='true'/>" +
                                                                     "<xs:element name='free' type='mixed'/>" +
                                                                     "<xs:element name='s' type='xs:string' default='xyz'/>" +
                                                                     "<xs:element name='s2' type='xs:string' default='xy'/>" +
                                                                     "<xs:element name='sp' type='xs:string' default=' x '/>" +
                                                                     "<xs:element name='dec' type='xs:decimal' default=' 5 '/>" +
                                                                     "<xs:element name='any' default='x'/></xs:schema>",
                                    XsdTestSupport.VER_BOTH,
                                    false,
                                    aCases);
  }

  /**
   * Under a fixed value constraint an element has no element children,
   * whatever its type (cvc-elt 5.2.2.1; go-xslt
   * <code>TestFixedElementChildren</code>).
   */
  @Test
  public void testFixedElementChildren ()
  {
    final String sInvalid = "cvc-elt.5.2.2.1";
    final String sOnly = XSI + " xsi:type='only'>";
    XsdTestSupport.assertCodeCases ("fixed element children",
                                    XS +
                                                               VC_TYPES +
                                                               "<xs:element name='m' type='mixed' fixed='x'/>" +
                                                               "<xs:element name='md' type='mixed' default='x'/>" +
                                                               "<xs:element name='free' type='mixed'/></xs:schema>",
                                    XsdTestSupport.VER_BOTH,
                                    false,
                                    new CommonsArrayList <> (_cc ("<m" + sOnly + "<a/></m>", sInvalid),
                                                             _cc ("<m" + sOnly + " <a/> </m>", sInvalid),
                                                             _cc ("<m><a/></m>", sInvalid),
                                                             _cc ("<m>x<a/></m>", sInvalid),
                                                             _cc ("<m" + sOnly + " </m>", ""),
                                                             _cc ("<m>x</m>", ""),
                                                             _cc ("<md" + sOnly + "<a/></md>", ""),
                                                             _cc ("<md><a/></md>", ""),
                                                             _cc ("<free" + sOnly + "<a/></free>", "")));
  }

  /**
   * A type alternative is no "instance-specified type definition", so cvc-elt
   * 5.1.1 does not apply to it; 5.2.2.1 does (go-xslt
   * <code>TestValueConstraintTypeAlternative</code>).
   */
  @Test
  public void testValueConstraintTypeAlternative ()
  {
    XsdTestSupport.assertCodeCases ("value constraint and type alternative",
                                    XS +
                                                                             VC_TYPES +
                                                                             "<xs:element name='m' type='mixedk' fixed='x'><xs:alternative test='@k' type='onlyk'/></xs:element>" +
                                                                             "<xs:complexType name='mixedk' mixed='true'><xs:sequence><xs:element name='a' minOccurs='0'/></xs:sequence><xs:attribute name='k'/></xs:complexType>" +
                                                                             "<xs:complexType name='onlyk'><xs:complexContent><xs:restriction base='mixedk'><xs:sequence><xs:element name='a' minOccurs='0'/></xs:sequence></xs:restriction></xs:complexContent></xs:complexType>" +
                                                                             "</xs:schema>",
                                    XsdTestSupport.VER_11,
                                    true,
                                    new CommonsArrayList <> (_cc ("<m/>", ""),
                                                             _cc ("<m k=''/>", ""),
                                                             _cc ("<m k=''><a/></m>", "cvc-elt.5.2.2.1")));
  }

  /** An element with simple content of the base type, an attribute k and the assertions. */
  @NonNull
  private static String _assertedElement (@NonNull final String sName,
                                          @NonNull final String sConstraint,
                                          @NonNull final String sBase,
                                          @NonNull final String... aTests)
  {
    final StringBuilder aSB = new StringBuilder ("<xs:element name='" +
                                                 sName +
                                                 "' " +
                                                 sConstraint +
                                                 "><xs:complexType><xs:simpleContent><xs:extension base='" +
                                                 sBase +
                                                 "'><xs:attribute name='k'/>");
    for (final String sTest : aTests)
      aSB.append ("<xs:assert test=\"").append (sTest).append ("\"/>");
    return aSB.append ("</xs:extension></xs:simpleContent></xs:complexType></xs:element>").toString ();
  }

  /**
   * An element that takes the value of its value constraint has it as
   * <code>$value</code> (XSD 1.1 3.13.4.1 clause 2.3.1) and, in the data model
   * an assertion is evaluated against, as a text node (clause 1.3, XDM 6.2.4);
   * go-xslt <code>TestAssertSuppliedContent</code>.
   */
  @Test
  public void testAssertSuppliedContent ()
  {
    final String sRule = "cvc-assertion";
    final String sSchema = XS +
                           "<xs:simpleType name='ints'><xs:list itemType='xs:int'/></xs:simpleType>" +
                           "<xs:simpleType name='intOrName'><xs:union memberTypes='xs:int xs:NCName'/></xs:simpleType>" +
                           _assertedElement ("d", "default='5'", "xs:int", "$value = 5", "$value instance of xs:integer") +
                           _assertedElement ("f", "fixed='5'", "xs:int", "$value = 5") +
                           _assertedElement ("no", "default='6'", "xs:int", "$value = 5") +
                           _assertedElement ("ws", "default=' 5 '", "xs:int", "$value = 5", "string(.) = '5'") +
                           _assertedElement ("list", "default='1 2 3'", "ints", "count($value) = 3", "sum($value) = 6") +
                           _assertedElement ("union", "default='5'", "intOrName", "$value + 1 = 6") +
                           _assertedElement ("dot",
                                             "default='5'",
                                             "xs:int",
                                             ". = '5'",
                                             "string(.) = '5'",
                                             "count(node()) = 1",
                                             "text() = '5'",
                                             "data(.) instance of xs:untypedAtomic") +
                           _assertedElement ("none", "", "xs:string", "$value = ''", "empty(node())") +
                           _assertedElement ("zero", "default=''", "xs:string", "$value = ''", "empty(node())") +
                           "<xs:element name='mix' default='x'><xs:complexType mixed='true'><xs:sequence/><xs:assert test='empty($value)'/></xs:complexType></xs:element>" +
                           "<xs:element name='p'><xs:complexType><xs:sequence>" +
                           "<xs:element name='n' type='xs:int' default='5' maxOccurs='9'/>" +
                           "<xs:element name='u' type='intOrName' default='7' minOccurs='0'/>" +
                           "<xs:element name='l' type='ints' default='1 2' minOccurs='0'/>" +
                           "<xs:element name='z' type='xs:string' nillable='true' default='q' minOccurs='0'/>" +
                           "<xs:element name='e' type='xs:string' minOccurs='0'/>" +
                           "</xs:sequence><xs:attribute name='sum' type='xs:int'/>" +
                           "<xs:assert test='sum(n) = @sum'/>" +
                           "<xs:assert test='every $n in n satisfies data($n) instance of xs:integer and count($n/text()) = 1'/>" +
                           "<xs:assert test='every $u in u satisfies $u + 1 = 8'/>" +
                           "<xs:assert test='every $l in l satisfies count(data($l)) = 2'/>" +
                           "<xs:assert test=\"every $z in z satisfies string($z) = (if ($z/@*) then '' else 'q')\"/>" +
                           "<xs:assert test='empty(e/node())'/>" +
                           "<xs:assert test='every $n in n satisfies $n &lt;&lt; $n/text() and (every $m in $n/following-sibling::* satisfies $n/text() &lt;&lt; $m)'/>" +
                           "<xs:assert test='deep-equal(for $x in (.//text() | .//*) return name($x), for $x in .//node() return name($x))'/>" +
                           "</xs:complexType></xs:element></xs:schema>";
    XsdTestSupport.assertCodeCases ("assertions on supplied content",
                                    sSchema,
                                    XsdTestSupport.VER_11,
                                    true,
                                    new CommonsArrayList <> (_cc ("<d/>", ""),
                                                             _cc ("<d>5</d>", ""),
                                                             _cc ("<d><!-- --></d>", ""),
                                                             _cc ("<d>6</d>", sRule),
                                                             _cc ("<d k='1'/>", ""),
                                                             _cc ("<f/>", ""),
                                                             _cc ("<f>5</f>", ""),
                                                             _cc ("<no/>", sRule),
                                                             _cc ("<no>5</no>", ""),
                                                             _cc ("<ws/>", ""),
                                                             _cc ("<list/>", ""),
                                                             _cc ("<list>6 0 0</list>", ""),
                                                             _cc ("<list>1</list>", sRule),
                                                             _cc ("<union/>", ""),
                                                             _cc ("<union>5</union>", ""),
                                                             _cc ("<dot/>", ""),
                                                             _cc ("<dot>5</dot>", ""),
                                                             _cc ("<dot k='1'/>", ""),
                                                             _cc ("<none/>", ""),
                                                             _cc ("<zero/>", ""),
                                                             _cc ("<mix/>", ""),
                                                             _cc ("<p sum='5'><n/></p>", ""),
                                                             _cc ("<p sum='0'><n/></p>", sRule),
                                                             _cc ("<p sum='13'><n/><n>3</n><n/></p>", ""),
                                                             _cc ("<p sum='13'><n/><n>3</n><n/><u/><l/><z/><e/></p>", ""),
                                                             _cc ("<p sum='5'><n/><u>8</u></p>", sRule),
                                                             _cc ("<p sum='5'><n/><z" + XSI + " xsi:nil='true'/></p>", "")));
  }

  /**
   * A default or fixed value applies only to an element with "neither element
   * nor character [children]" (cvc-elt 5.1), and white space is character
   * children. Otherwise the element's own content is validated and, under
   * fixed, compared: by value for simple content, as written for mixed content
   * (5.2.2.2); go-xslt <code>TestValueConstraintWhiteSpace</code>.
   */
  @Test
  public void testValueConstraintWhiteSpaceCases ()
  {
    final String sOpt = "<xs:sequence><xs:element name='a' minOccurs='0'/></xs:sequence>";
    final String sSchema = XS +
                           "<xs:element name='f' type='xs:string' fixed='x'/>" +
                           "<xs:element name='f0' type='xs:string' fixed=''/>" +
                           "<xs:element name='f1' type='xs:string' fixed=' '/>" +
                           "<xs:element name='tok' type='xs:token' fixed='x'/>" +
                           "<xs:element name='tok0' type='xs:token' fixed=''/>" +
                           "<xs:element name='int' type='xs:int' fixed='1'/>" +
                           "<xs:element name='dint' type='xs:int' default='1'/>" +
                           "<xs:element name='dstr' default='abc'><xs:simpleType><xs:restriction base='xs:string'><xs:minLength value='3'/></xs:restriction></xs:simpleType></xs:element>" +
                           "<xs:element name='sc' fixed='x'><xs:complexType><xs:simpleContent><xs:extension base='xs:string'><xs:attribute name='k'/></xs:extension></xs:simpleContent></xs:complexType></xs:element>" +
                           "<xs:element name='scd' default='1'><xs:complexType><xs:simpleContent><xs:extension base='xs:int'/></xs:simpleContent></xs:complexType></xs:element>" +
                           "<xs:complexType name='mixed' mixed='true'>" +
                           sOpt +
                           "</xs:complexType>" +
                           "<xs:complexType name='only'><xs:complexContent><xs:restriction base='mixed'>" +
                           sOpt +
                           "</xs:restriction></xs:complexContent></xs:complexType>" +
                           "<xs:element name='m' type='mixed' fixed='x'/>" +
                           "<xs:element name='ms' type='mixed' fixed='a  b'/>" +
                           "<xs:element name='md' type='mixed' default='x'/>" +
                           "<xs:element name='any' fixed='x'/></xs:schema>";
    final String s5222 = "cvc-elt.5.2.2.2";
    XsdTestSupport.assertCodeCases ("value constraints and white space",
                                    sSchema,
                                    XsdTestSupport.VER_BOTH,
                                    false,
                                    new CommonsArrayList <> (
                                                             // No children: the constraint is the value. Comments and
                                                             // processing instructions are no character children
                                                             _cc ("<f/>", ""),
                                                             _cc ("<f><!-- --></f>", ""),
                                                             _cc ("<f><?p ?></f>", ""),
                                                             _cc ("<int/>", ""),
                                                             _cc ("<dint/>", ""),
                                                             _cc ("<dstr/>", ""),
                                                             _cc ("<sc/>", ""),
                                                             _cc ("<scd/>", ""),
                                                             _cc ("<m/>", ""),
                                                             _cc ("<md/>", ""),
                                                             _cc ("<any/>", ""),
                                                             _cc ("<f>x</f>", ""),
                                                             _cc ("<int> 01 </int>", ""),
                                                             _cc ("<m>x</m>", ""),
                                                             _cc ("<any>x</any>", ""),
                                                             // White space with xs:string (preserve) is a value of its own
                                                             _cc ("<f> </f>", s5222),
                                                             _cc ("<f>\n\t</f>", s5222),
                                                             _cc ("<f> <!-- --></f>", s5222),
                                                             _cc ("<f><![CDATA[ ]]></f>", s5222),
                                                             _cc ("<f> x</f>", s5222),
                                                             _cc ("<f0> </f0>", s5222),
                                                             _cc ("<f1> </f1>", ""),
                                                             _cc ("<f1/>", ""),
                                                             _cc ("<f1>  </f1>", s5222),
                                                             _cc ("<sc> </sc>", s5222),
                                                             // Collapsed, it is the empty string
                                                             _cc ("<tok> </tok>", s5222),
                                                             _cc ("<tok> x </tok>", ""),
                                                             _cc ("<tok0> </tok0>", ""),
                                                             _cc ("<int> </int>", "cvc-"),
                                                             _cc ("<dint> </dint>", "cvc-"),
                                                             _cc ("<scd>\n</scd>", "cvc-"),
                                                             _cc ("<dstr> </dstr>", "cvc-"),
                                                             _cc ("<dstr>   </dstr>", ""),
                                                             // Mixed: the initial value, without normalisation
                                                             _cc ("<m> </m>", s5222),
                                                             _cc ("<m> x </m>", s5222),
                                                             _cc ("<m><!-- -->x</m>", ""),
                                                             _cc ("<any> </any>", s5222),
                                                             _cc ("<ms>a  b</ms>", ""),
                                                             _cc ("<ms>a b</ms>", s5222),
                                                             _cc ("<m> <a/></m>", "cvc-elt.5.2.2.1"),
                                                             _cc ("<md> </md>", ""),
                                                             _cc ("<md> <a/> </md>", ""),
                                                             // Element-only by xsi:type: neither case of 5.2.2.2 applies
                                                             _cc ("<m" + XSI + " xsi:type='only'> </m>", "")));
  }

  /**
   * Empty content has "no character or element information item [children]"
   * (cvc-complex-type 2.1; 1.1: 1.1), nor has a nilled element (cvc-elt
   * 3.2.1; 1.1: 3.2.3.1), in both versions. Which content is empty is said by
   * the XML mapping (3.4.2); element-only content admits white space even when
   * nothing else matches (go-xslt <code>TestEmptyContentWhiteSpace</code>).
   */
  @Test
  public void testEmptyContentWhiteSpace ()
  {
    final StringBuilder aSchema = new StringBuilder (XS);
    aSchema.append ("<xs:group name='g'><xs:sequence/></xs:group><xs:element name='n' type='xs:string' nillable='true'/>");
    final String [] [] aTypes = { { "none", "" },
                                  { "attr", "<xs:attribute name='k'/>" },
                                  { "seq", "<xs:sequence/>" },
                                  { "all", "<xs:all/>" },
                                  { "choice", "<xs:choice minOccurs='0'/>" },
                                  { "max0", "<xs:sequence minOccurs='0' maxOccurs='0'><xs:element name='a'/></xs:sequence>" },
                                  { "rest", "<xs:complexContent><xs:restriction base='xs:anyType'/></xs:complexContent>" },
                                  { "extnone", "<xs:complexContent><xs:extension base='Tnone'><xs:attribute name='k'/></xs:extension></xs:complexContent>" },
                                  { "extseq", "<xs:complexContent><xs:extension base='Tseq'><xs:sequence/></xs:extension></xs:complexContent>" },
                                  { "group", "<xs:group ref='g'/>" },
                                  { "nested", "<xs:sequence><xs:sequence/></xs:sequence>" },
                                  { "opt", "<xs:sequence><xs:element name='a' minOccurs='0'/></xs:sequence>" },
                                  { "extopt", "<xs:complexContent><xs:extension base='Topt'><xs:sequence/></xs:extension></xs:complexContent>" },
                                  { "addopt",
                                    "<xs:complexContent><xs:extension base='Tnone'><xs:sequence><xs:element name='a' minOccurs='0'/></xs:sequence></xs:extension></xs:complexContent>" } };
    for (final String [] aType : aTypes)
      aSchema.append ("<xs:element name='")
             .append (aType[0])
             .append ("' type='T")
             .append (aType[0])
             .append ("'/><xs:complexType name='T")
             .append (aType[0])
             .append ("'>")
             .append (aType[1])
             .append ("</xs:complexType>");
    aSchema.append ("<xs:element name='mix'><xs:complexType mixed='true'/></xs:element></xs:schema>");
    final ICommonsList <CodeCase> aCases = new CommonsArrayList <> ();
    for (final String sName : new String [] { "none", "attr", "seq", "all", "choice", "max0", "rest", "extnone", "extseq" })
    {
      final String sEnd = "</" + sName + ">";
      aCases.add (_cc ("<" + sName + "/>", ""));
      aCases.add (_cc ("<" + sName + "><!-- -->" + sEnd, ""));
      aCases.add (_cc ("<" + sName + "> " + sEnd, "cvc-complex-type.2.1"));
      aCases.add (_cc ("<" + sName + ">\n" + sEnd, "cvc-complex-type.2.1"));
      aCases.add (_cc ("<" + sName + ">x" + sEnd, "cvc-complex-type.2"));
      aCases.add (_cc ("<" + sName + "> <a/> " + sEnd, "cvc-complex-type.2"));
    }
    for (final String sName : new String [] { "group", "nested", "opt", "extopt", "addopt" })
    {
      final String sEnd = "</" + sName + ">";
      aCases.add (_cc ("<" + sName + "/>", ""));
      aCases.add (_cc ("<" + sName + "> " + sEnd, ""));
      aCases.add (_cc ("<" + sName + ">x" + sEnd, "cvc-complex-type.2.3"));
    }
    final String sNil = XSI + " xsi:nil='true'";
    aCases.add (_cc ("<mix> </mix>", ""));
    aCases.add (_cc ("<n" + sNil + "/>", ""));
    aCases.add (_cc ("<n" + sNil + "><!-- --></n>", ""));
    aCases.add (_cc ("<n" + sNil + "> </n>", "cvc-elt.3.2.1"));
    XsdTestSupport.assertCodeCases ("empty content and white space", aSchema.toString (), XsdTestSupport.VER_BOTH, false, aCases);
  }
}
