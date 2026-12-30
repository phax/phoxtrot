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
package com.helger.phoxtrot.xslt.schema;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.schema.XdmSchemaSupport;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltTestHelper;
import com.helger.phoxtrot.xslt.XsltTransformRequest;

/**
 * Test class for schema-awareness (xsl:import-schema, validation of
 * constructed nodes, schema type tests). Needs the native validator
 * (phoxtrot-xsd) on the test class path.
 *
 * @author Philip Helger
 */
public final class SchemaAwareTest
{
  private static final String SHEET = "<xsl:stylesheet version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform'" +
                                      " xmlns:xs='http://www.w3.org/2001/XMLSchema' xmlns:my='urn:my'>" +
                                      "<xsl:output method='text'/>";
  private static final String SCHEMA = "<xsl:import-schema><xs:schema targetNamespace='urn:my' elementFormDefault='qualified'>" +
                                       "<xs:element name='order' type='my:orderType'/>" +
                                       "<xs:element name='special' substitutionGroup='my:order'/>" +
                                       "<xs:complexType name='orderType'><xs:sequence>" +
                                       "<xs:element name='qty' type='my:size' maxOccurs='5'/>" +
                                       "</xs:sequence><xs:attribute name='sizes' type='my:sizes'/></xs:complexType>" +
                                       "<xs:simpleType name='size'><xs:restriction base='xs:positiveInteger'>" +
                                       "<xs:maxInclusive value='20'/></xs:restriction></xs:simpleType>" +
                                       "<xs:simpleType name='sizes'><xs:list itemType='my:size'/></xs:simpleType>" +
                                       "</xs:schema></xsl:import-schema>";

  @NonNull
  private static String _run (@NonNull final String sBody, final boolean bSchemaAware)
  {
    final XsltCompileOptions aOptions = new XsltCompileOptions ().setSchemaAware (bSchemaAware);
    final XsltTransformRequest aRequest = new XsltTransformRequest ();
    return XsltCompiler.compile (SHEET + sBody + XsltTestHelper.END, aOptions).transform (aRequest).principalSerialized ();
  }

  @NonNull
  private static String _template (@NonNull final String sContent)
  {
    return "<xsl:template name='xsl:initial-template'>" + sContent + "</xsl:template>";
  }

  @NonNull
  private static String _errorCode (@NonNull final String sBody)
  {
    try
    {
      _run (sBody, true);
    }
    catch (final XPathException ex)
    {
      return ex.getCode ();
    }
    throw new IllegalStateException ("No error");
  }

  @Test
  public void testClaim ()
  {
    assertTrue (XdmSchemaSupport.isAvailable ());
    final String sBody = _template ("<xsl:value-of select=\"system-property('xsl:is-schema-aware'), element-available('xsl:import-schema')\"/>");
    assertEquals ("yes true", _run (sBody, true));
    assertEquals ("no false", _run (sBody, false));
    // A basic processor rejects xsl:import-schema
    try
    {
      _run (SCHEMA + _template ("x"), false);
    }
    catch (final XPathException ex)
    {
      assertEquals ("XTSE1650", ex.getCode ());
    }
  }

  @Test
  public void testConstructedNodes ()
  {
    final String sOrder = "<xsl:variable name='o' as='element()'><my:order xsl:validation='strict' sizes='3 4'>" +
                          "<my:qty>7</my:qty></my:order></xsl:variable>";
    assertEquals ("true true true 2 true",
                  _run (SCHEMA +
                        _template (sOrder +
                                   "<xsl:value-of select=\"$o instance of element(*, my:orderType), " +
                                   "$o instance of schema-element(my:order), " +
                                   "data($o/my:qty) instance of my:size, " +
                                   "count(data($o/@sizes)), " +
                                   "type-available('my:size')\"/>"),
                        true));
    // Strict validation of an undeclared element, and of an invalid one
    assertEquals ("XTTE1512", _errorCode (SCHEMA + _template ("<foo xsl:validation='strict'/>")));
    assertEquals ("XTTE1510", _errorCode (SCHEMA + _template ("<my:order xsl:validation='strict'><my:qty>21</my:qty></my:order>")));
    // A type on xsl:attribute
    assertEquals ("XTTE1540", _errorCode (SCHEMA + _template ("<e><xsl:attribute name='a' type='xs:integer' select=\"'abc'\"/></e>")));
    // An unknown type
    assertEquals ("XTSE1520", _errorCode (SCHEMA + _template ("<e xsl:type='my:unknown'/>")));
    // The default strips annotations of copies
    assertEquals ("false true",
                  _run (SCHEMA +
                        _template (sOrder +
                                   "<xsl:variable name='c' as='element()'><w><xsl:copy-of select='$o'/></w></xsl:variable>" +
                                   "<xsl:variable name='p' as='element()'><w xsl:validation='preserve'><xsl:copy-of select='$o' validation='preserve'/></w></xsl:variable>" +
                                   "<xsl:value-of select=\"$c/my:order instance of element(*, my:orderType), " +
                                   "$p/my:order instance of element(*, my:orderType)\"/>"),
                        true));
  }

  @Test
  public void testTwoInlineSchemasWithDifferentFormDefaults ()
  {
    // Merged into one document: the local declarations of the second schema
    // keep their unqualified form
    final String sSchemas = "<xsl:import-schema><xs:schema targetNamespace='urn:m' elementFormDefault='qualified'>" +
                            "<xs:element name='a'><xs:complexType><xs:sequence><xs:element name='c'/></xs:sequence></xs:complexType></xs:element>" +
                            "</xs:schema></xsl:import-schema>" +
                            "<xsl:import-schema><xs:schema targetNamespace='urn:m'>" +
                            "<xs:element name='b'><xs:complexType><xs:sequence><xs:element name='d'/></xs:sequence></xs:complexType></xs:element>" +
                            "</xs:schema></xsl:import-schema>";
    assertEquals ("2 ok",
                  _run (sSchemas +
                        _template ("<xsl:variable name='v' as='element()+'>" +
                                   "<m:a xmlns:m='urn:m' xsl:validation='strict'><m:c/></m:a>" +
                                   "<m:b xmlns:m='urn:m' xsl:validation='strict'><d/></m:b>" +
                                   "</xsl:variable><xsl:value-of select=\"count($v), 'ok'\"/>"),
                        true));
    assertEquals ("XTTE1510",
                  _errorCode (sSchemas +
                              _template ("<xsl:variable name='v' as='element()+'>" +
                                         "<m:a xmlns:m='urn:m' xsl:validation='strict'><c/></m:a>" +
                                         "</xsl:variable><xsl:value-of select=\"count($v), 'ok'\"/>")));
    assertEquals ("XTTE1510",
                  _errorCode (sSchemas +
                              _template ("<xsl:variable name='v' as='element()+'>" +
                                         "<m:b xmlns:m='urn:m' xsl:validation='strict'><m:d/></m:b>" +
                                         "</xsl:variable><xsl:value-of select=\"count($v), 'ok'\"/>")));
  }

  @Test
  public void testMergedSchemaImportsFirst ()
  {
    // The xs:import of the second inline schema must precede the
    // declarations of the first one in the merged document
    final String sSchemas = "<xsl:import-schema><xs:schema targetNamespace='urn:o'><xs:element name='x'/></xs:schema></xsl:import-schema>" +
                            "<xsl:import-schema><xs:schema targetNamespace='urn:m'><xs:element name='a'/></xs:schema></xsl:import-schema>" +
                            "<xsl:import-schema><xs:schema targetNamespace='urn:m' xmlns:o='urn:o'><xs:import namespace='urn:o'/>" +
                            "<xs:element name='b'><xs:complexType><xs:sequence><xs:element ref='o:x'/></xs:sequence></xs:complexType></xs:element>" +
                            "</xs:schema></xsl:import-schema>";
    assertEquals ("1 ok",
                  _run (sSchemas +
                        _template ("<xsl:variable name='v' as='element()'>" +
                                   "<m:b xmlns:m='urn:m' xsl:validation='strict'><o:x xmlns:o='urn:o'/></m:b>" +
                                   "</xsl:variable><xsl:value-of select=\"count($v), 'ok'\"/>"),
                        true));
  }

  @Test
  public void testLaxWithoutDeclaration ()
  {
    // The element itself is not known (xs:anyType), its declared children and
    // attributes are validated
    final String sSchema = "<xsl:import-schema><xs:schema targetNamespace='urn:l'>" +
                           "<xs:element name='n' type='xs:integer'/><xs:attribute name='at' type='xs:integer'/>" +
                           "</xs:schema></xsl:import-schema>";
    assertEquals ("false true true true",
                  _run (sSchema +
                        _template ("<xsl:variable name='v' as='element()'><w xmlns:l='urn:l' l:at='3' xsl:validation='lax'><u><l:n>5</l:n></u></w></xsl:variable>" +
                                   "<xsl:value-of select=\"$v instance of element(*, xs:untyped), $v/u instance of element(*, xs:anyType), " +
                                   "data($v/u/*) instance of xs:integer, data($v/@*) instance of xs:integer\"/>"),
                        true));
    assertEquals ("XTTE1515",
                  _errorCode (sSchema +
                              _template ("<xsl:variable name='v' as='element()'><w xmlns:l='urn:l' xsl:validation='lax'><l:n>x</l:n></w></xsl:variable>" +
                                         "<xsl:value-of select='count($v)'/>")));
  }

  @Test
  public void testCasts ()
  {
    assertEquals ("true false 2",
                  _run (SCHEMA +
                        _template ("<xsl:value-of select=\"my:size('7') instance of my:size, " +
                                   "'21' castable as my:size, " +
                                   "count(my:sizes('1 2'))\"/>"),
                        true));
  }

  /**
   * The typed value of an element follows the content type of its complex type (XDM 3.1 section
   * 6.2.2): none for element-only content, also without children; the empty sequence for empty
   * content (also a model written empty, XSD 1.1 section 3.4.2.3.3); the string value for mixed
   * content. Ported from go-xslt (TestTypedValueByContentType, v0.5.2), Apache 2.0.
   */
  @Test
  public void testTypedValueByContentType ()
  {
    final String sSheet = "<xsl:stylesheet version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform'" +
                          " xmlns:xs='http://www.w3.org/2001/XMLSchema'><xsl:output method='text'/>" +
                          "<xsl:import-schema><xs:schema>" +
                          "<xs:complexType name='only'><xs:sequence><xs:element name='i' type='xs:string' minOccurs='0'/></xs:sequence></xs:complexType>" +
                          "<xs:complexType name='mixed' mixed='true'><xs:sequence><xs:element name='i' type='xs:string' minOccurs='0'/></xs:sequence></xs:complexType>" +
                          "<xs:complexType name='empty'><xs:sequence/><xs:attribute name='a'/></xs:complexType>" +
                          "<xs:complexType name='more'><xs:complexContent><xs:extension base='only'><xs:attribute name='a'/></xs:extension></xs:complexContent></xs:complexType>" +
                          "<xs:element name='r'><xs:complexType><xs:sequence>" +
                          "<xs:element name='only' type='only'/><xs:element name='only0' type='only'/>" +
                          "<xs:element name='mixed' type='mixed'/><xs:element name='mixed0' type='mixed'/>" +
                          "<xs:element name='empty' type='empty'/><xs:element name='more' type='more'/>" +
                          "</xs:sequence></xs:complexType></xs:element>" +
                          "</xs:schema></xsl:import-schema>" +
                          "<xsl:template name='xsl:initial-template'>" +
                          "<xsl:variable name='r' as='element(r)'><r xsl:validation='strict'><only><i>x</i></only><only0/>" +
                          "<mixed><i>x</i></mixed><mixed0/><empty/><more><i>x</i></more></r></xsl:variable>" +
                          "<xsl:for-each select=\"$r, $r/*, analyze-string('c','((c))')/*\">" +
                          "<xsl:value-of select='local-name()'/>" +
                          "<xsl:try><xsl:text>=</xsl:text><xsl:value-of select='count(data(.)), data(.) instance of xs:untypedAtomic'/>" +
                          "<xsl:catch errors='*:FOTY0012'>none</xsl:catch></xsl:try><xsl:text>;</xsl:text>" +
                          "</xsl:for-each></xsl:template></xsl:stylesheet>";
    final String sResult = XsltCompiler.compile (sSheet, new XsltCompileOptions ().setSchemaAware (true))
                                       .transform (new XsltTransformRequest ())
                                       .principalSerialized ();
    assertEquals ("rnone;onlynone;only0none;mixed=1 true;mixed0=1 true;empty=0 false;morenone;match=1 true;",
                  sResult.replace ("=none", "none"));
  }

  /**
   * derives-from of XPath 3.1 section 2.5.6.1: a type derives from a pure union
   * type that has it as a member, but a union with facets, also one that only
   * restricts such a union, is no pure union type (go-xslt 077a5c7).
   */
  @Test
  public void testUnionWithFacetsIsNoPureUnion ()
  {
    final String sSchema = "<xsl:import-schema><xs:schema targetNamespace='urn:my'>" +
                           "<xs:element name='n' type='xs:int'/>" +
                           "<xs:simpleType name='U'><xs:union memberTypes='xs:int xs:date'/></xs:simpleType>" +
                           "<xs:simpleType name='UR'><xs:restriction base='my:U'><xs:pattern value='\\d'/></xs:restriction></xs:simpleType>" +
                           "<xs:simpleType name='UR2'><xs:restriction base='my:UR'/></xs:simpleType>" +
                           "</xs:schema></xsl:import-schema>";
    assertEquals ("true false false",
                  _run (sSchema +
                        _template ("<xsl:variable name='n' as='element()'><my:n xsl:validation='strict'>5</my:n></xsl:variable>" +
                                   "<xsl:value-of select=\"$n instance of element(*, my:U), " +
                                   "$n instance of element(*, my:UR), " +
                                   "$n instance of element(*, my:UR2)\"/>"),
                        true));
  }

  @Test
  public void testHostSchemaInValidation () throws IOException
  {
    // XSLT 3.0 section 25.4.1.1: a declaration that the imported schemas lack
    // may be located from the namespace, here in the schema the host offers
    final Path aXsd = Files.createTempFile ("phoxtrot-host", ".xsd");
    try
    {
      Files.writeString (aXsd,
                         "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema' targetNamespace='urn:host'>" +
                               "<xs:element name='h' type='xs:integer'/></xs:schema>",
                         StandardCharsets.UTF_8);
      final String sSheet = SHEET +
                            SCHEMA +
                            _template ("<xsl:variable name='v' as='element()'><h xmlns='urn:host' xsl:validation='strict'>5</h></xsl:variable>" +
                                       "<xsl:value-of select='data($v) instance of xs:integer'/>") +
                            XsltTestHelper.END;
      assertEquals ("XTTE1512", _errorCode (SCHEMA + _template ("<h xmlns='urn:host' xsl:validation='strict'>5</h>")));
      final XsltCompileOptions aOptions = new XsltCompileOptions ().setSchemaAware (true);
      aOptions.hostSchemas ().add (new XsltCompileOptions.HostSchema ("urn:host", aXsd.toUri ().toString ()));
      assertEquals ("true", XsltCompiler.compile (sSheet, aOptions).transform (new XsltTransformRequest ()).principalSerialized ());
    }
    finally
    {
      Files.delete (aXsd);
    }
  }
  /**
   * The value index of the rule index (rules told apart by the value of an attribute or child
   * element) leaves rules for typed attributes and children to their patterns: the typed value of
   * a list is compared item by item, not as its string value.
   */
  @Test
  public void testRulesByValueOnTypedNodes ()
  {
    final String sSchema = "<xsl:import-schema><xs:schema targetNamespace='urn:t' xmlns:t='urn:t' elementFormDefault='qualified'>" +
                           "<xs:simpleType name='strings'><xs:list itemType='xs:string'/></xs:simpleType>" +
                           "<xs:element name='e'><xs:complexType><xs:sequence><xs:element name='n' type='t:strings'/>" +
                           "</xs:sequence><xs:attribute name='k' type='t:strings'/></xs:complexType></xs:element>" +
                           "</xs:schema></xsl:import-schema>";
    final String sMain = "<xsl:template name='xsl:initial-template'><xsl:variable name='v' as='element()'>" +
                         "<t:e xmlns:t='urn:t' k='2 1' xsl:validation='strict'><t:n>2 1</t:n></t:e></xsl:variable>" +
                         "<xsl:apply-templates select='$v' mode='m'/><xsl:apply-templates select='$v' mode='p'/></xsl:template>";
    final StringBuilder aRules = new StringBuilder ();
    // Matched: the first and the third (the typed values are lists); not matched: the others (the
    // last one is an error for a list of two items)
    final String [] aConditions = { "@k = '1'", "@k = '2 1'", "t:n = '1'", "t:n = ('2 1', '3')", "@k eq '1'" };
    for (int i = 0; i < aConditions.length; ++i)
    {
      aRules.append ("<xsl:template xmlns:t='urn:t' mode='m' priority='")
            .append (10 - i)
            .append ("' match=\"t:e[")
            .append (aConditions[i])
            .append ("]\">m")
            .append (i)
            .append (";<xsl:next-match/></xsl:template>");
      aRules.append ("<xsl:template xmlns:t='urn:t' mode='p' priority='")
            .append (10 - i)
            .append ("' match=\"t:e[(")
            .append (aConditions[i])
            .append (") or false()]\">p")
            .append (i)
            .append (";<xsl:next-match/></xsl:template>");
    }
    aRules.append ("<xsl:template xmlns:t='urn:t' mode='m p' match='t:e'>none;</xsl:template>");
    assertEquals ("m0;m2;none;p0;p2;none;", _run (sSchema + sMain + aRules, true));
  }

  /**
   * Keys with <code>use="@k"</code> and <code>use="t:n"</code> on typed nodes and lookups with a
   * typed node: the typed values (lists) are the keys, not the string values that the direct path
   * for untyped nodes reads.
   */
  @Test
  public void testKeysOnTypedNodes ()
  {
    final String sSchema = "<xsl:import-schema><xs:schema targetNamespace='urn:t' xmlns:t='urn:t' elementFormDefault='qualified'>" +
                           "<xs:simpleType name='strings'><xs:list itemType='xs:string'/></xs:simpleType>" +
                           "<xs:element name='e'><xs:complexType><xs:sequence><xs:element name='n' type='t:strings'/>" +
                           "</xs:sequence><xs:attribute name='k' type='t:strings'/></xs:complexType></xs:element>" +
                           "</xs:schema></xsl:import-schema>";
    final String sMain = "<xsl:key name='a' match='t:e' use='@k' xmlns:t='urn:t'/>" +
                         "<xsl:key name='c' match='t:e' use='t:n' xmlns:t='urn:t'/>" +
                         "<xsl:template name='xsl:initial-template' xmlns:t='urn:t'><xsl:variable name='d'>" +
                         "<t:e k='2 1' xsl:validation='strict'><t:n>2 1</t:n></t:e></xsl:variable>" +
                         "<xsl:value-of select=\"count(key('a', '1', $d)), count(key('a', '2 1', $d)), count(key('c', '1', $d))," +
                         " count(key('c', '2 1', $d)), count(key('a', $d/t:e/@k, $d)), count(key('c', $d/t:e/t:n, $d))\"/>" +
                         "</xsl:template>";
    assertEquals ("1 0 1 0 1 1", _run (sSchema + sMain, true));
  }

  /**
   * <code>xsl:value-of</code> and attribute value templates of one node write the typed value of a
   * typed node (canonical form), the string value of an untyped one.
   */
  @Test
  public void testValueOfTypedAndUntypedNode ()
  {
    final String sSchema = "<xsl:import-schema><xs:schema targetNamespace='urn:t' xmlns:t='urn:t'>" +
                           "<xs:element name='e'><xs:complexType><xs:attribute name='d' type='xs:decimal'/></xs:complexType></xs:element>" +
                           "</xs:schema></xsl:import-schema>";
    final String sMain = "<xsl:template name='xsl:initial-template' xmlns:t='urn:t'><xsl:variable name='d'>" +
                         "<t:e d='01.50' xsl:validation='strict'/></xsl:variable><xsl:variable name='u'><e d='01.50'/></xsl:variable>" +
                         "<xsl:value-of select='$d/t:e/@d'/>;<xsl:value-of select='$u/e/@d'/>;" +
                         "<xsl:variable name='x'><x a='{$d/t:e/@d}' b='v{$d/t:e/@d}' c='{$u/e/@d}' f='v{$u/e/@d}'/></xsl:variable>" +
                         "<xsl:value-of select='$x/x/@*' separator=','/></xsl:template>";
    assertEquals ("1.5;01.50;1.5,v1.5,01.50,v01.50", _run (sSchema + sMain, true));
  }
}
