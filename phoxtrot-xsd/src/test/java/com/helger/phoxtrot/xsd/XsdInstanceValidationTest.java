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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xsd.XsdTestSupport.Compiled;
import com.helger.phoxtrot.xsd.XsdTestSupport.DocCheck;
import com.helger.phoxtrot.xsd.XsdTestSupport.EVerdict;
import com.helger.phoxtrot.xsd.XsdTestSupport.RuleCase;
import com.helger.phoxtrot.xsd.XsdTestSupport.Tally;

/**
 * Instance validity per the validation rules of Structures section 3.3.4
 * (cvc-elt), 3.4.4 (cvc-complex-type), 3.10.4 (cvc-wildcard), 3.15.4 / 3.3.4
 * for ID/IDREF (cvc-id) and 3.9.4 particles with substitution groups (go-xslt
 * <code>instance_spec_test.go</code>). While the simple type and content model
 * phases are stubs a case may be undecidable; a decided verdict must be the
 * expected one.
 *
 * @author Philip Helger
 */
public final class XsdInstanceValidationTest
{
  /** Declares the global components the instance tests use. Any global element may serve as the validation root. */
  static final String PRELUDE = """
<xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
  <xs:complexType name="Base"><xs:sequence><xs:element name="a" type="xs:string"/></xs:sequence></xs:complexType>
  <xs:complexType name="Ext"><xs:complexContent><xs:extension base="Base"><xs:sequence><xs:element name="b" type="xs:int"/></xs:sequence></xs:extension></xs:complexContent></xs:complexType>
  <xs:complexType name="Res"><xs:complexContent><xs:restriction base="Base"><xs:sequence><xs:element name="a" type="xs:string" fixed="r"/></xs:sequence></xs:restriction></xs:complexContent></xs:complexType>
  <xs:complexType name="NoExt" block="extension"><xs:sequence><xs:element name="a" type="xs:string"/></xs:sequence></xs:complexType>
  <xs:complexType name="NoExtD"><xs:complexContent><xs:extension base="NoExt"><xs:sequence><xs:element name="b" type="xs:int"/></xs:sequence></xs:extension></xs:complexContent></xs:complexType>
  <xs:complexType name="Abs" abstract="true"><xs:sequence/></xs:complexType>
  <xs:complexType name="Conc"><xs:complexContent><xs:extension base="Abs"/></xs:complexContent></xs:complexType>
  <xs:simpleType name="IntOrDate"><xs:union memberTypes="xs:int xs:date"/></xs:simpleType>

  <xs:element name="eBase" type="Base"/>
  <xs:element name="eBlocked" type="Base" block="extension"/>
  <xs:element name="eNoExt" type="NoExt"/>
  <xs:element name="eAbs" type="Base" abstract="true"/>
  <xs:element name="eAbsType" type="Abs"/>
  <xs:element name="eNil" type="xs:int" nillable="true"/>
  <xs:element name="eNilFixed" type="xs:int" nillable="true" fixed="5"/>
  <xs:element name="eInt" type="xs:int"/>
  <xs:element name="eUnion" type="IntOrDate"/>
  <xs:element name="eNilCT" type="Base" nillable="true"/>
  <xs:element name="eDef" type="xs:int" default="7"/>
  <xs:element name="eFix" type="xs:string" fixed="x"/>
  <xs:element name="eFixCT" fixed="x"><xs:complexType mixed="true"><xs:sequence><xs:element name="a" minOccurs="0"/></xs:sequence></xs:complexType></xs:element>
  <xs:element name="eMixed"><xs:complexType mixed="true"><xs:sequence><xs:element name="a" type="xs:string" maxOccurs="unbounded"/></xs:sequence></xs:complexType></xs:element>
  <xs:element name="eEmpty"><xs:complexType/></xs:element>
  <xs:element name="eAnyType"/>
  <xs:element name="eSC"><xs:complexType><xs:simpleContent><xs:extension base="xs:int"><xs:attribute name="u" type="xs:int"/></xs:extension></xs:simpleContent></xs:complexType></xs:element>
  <xs:element name="eAttrs"><xs:complexType>
    <xs:attribute name="req" type="xs:int" use="required"/>
    <xs:attribute name="opt" type="xs:string" default="d"/>
    <xs:attribute name="fix" type="xs:string" fixed="f"/>
    <xs:attribute name="no" type="xs:string" use="prohibited"/>
  </xs:complexType></xs:element>
  <xs:element name="eAnyAttr"><xs:complexType><xs:anyAttribute namespace="##other" processContents="lax"/></xs:complexType></xs:element>
  <xs:element name="eAnyAttrStrict"><xs:complexType><xs:anyAttribute processContents="strict"/></xs:complexType></xs:element>
  <xs:attribute name="gAttr" type="xs:int"/>
  <xs:element name="eStrict"><xs:complexType><xs:sequence><xs:any processContents="strict" maxOccurs="unbounded"/></xs:sequence></xs:complexType></xs:element>
  <xs:element name="eLax"><xs:complexType><xs:sequence><xs:any processContents="lax" maxOccurs="unbounded"/></xs:sequence></xs:complexType></xs:element>
  <xs:element name="eSkip"><xs:complexType><xs:sequence><xs:any processContents="skip" maxOccurs="unbounded"/></xs:sequence></xs:complexType></xs:element>
  <xs:element name="eOther"><xs:complexType><xs:sequence><xs:any namespace="##other" processContents="lax"/></xs:sequence></xs:complexType></xs:element>
  <xs:element name="eList"><xs:complexType><xs:sequence><xs:any namespace="urn:a ##local" processContents="skip"/></xs:sequence></xs:complexType></xs:element>
  <xs:element name="eIDs"><xs:complexType><xs:sequence><xs:element name="item" maxOccurs="unbounded"><xs:complexType>
    <xs:attribute name="id" type="xs:ID"/><xs:attribute name="ref" type="xs:IDREF"/><xs:attribute name="refs" type="xs:IDREFS"/>
  </xs:complexType></xs:element><xs:element name="cid" type="xs:ID" minOccurs="0" maxOccurs="unbounded"/></xs:sequence></xs:complexType></xs:element>
  <xs:element name="h" type="Base"/>
  <xs:element name="m" type="Ext" substitutionGroup="h"/>
  <xs:element name="mm" substitutionGroup="m"/>
  <xs:element name="hb" type="Base" block="substitution"/>
  <xs:element name="mb" substitutionGroup="hb"/>
  <xs:element name="hx" type="Base" block="extension"/>
  <xs:element name="mx" type="Ext" substitutionGroup="hx"/>
  <xs:element name="ha" type="Base" abstract="true"/>
  <xs:element name="ma" substitutionGroup="ha"/>
  <xs:element name="eHold"><xs:complexType><xs:sequence>
    <xs:element ref="h" minOccurs="0"/><xs:element ref="hb" minOccurs="0"/><xs:element ref="hx" minOccurs="0"/><xs:element ref="ha" minOccurs="0"/>
  </xs:sequence></xs:complexType></xs:element>
  <xs:element name="eChoice"><xs:complexType><xs:choice minOccurs="2" maxOccurs="3"><xs:element name="p"/><xs:element name="q"/></xs:choice></xs:complexType></xs:element>
  <xs:element name="eAll"><xs:complexType><xs:all><xs:element name="p"/><xs:element name="q" minOccurs="0"/></xs:all></xs:complexType></xs:element>
</xs:schema>""";

  private static final String XSI = " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"";

  private record Inst (String name, String instance, boolean valid)
  {}

  private static final Inst [] CASES = {
    new Inst ("plain", "<eBase><a>x</a></eBase>", true),
    new Inst ("undeclared-root", "<nope/>", false),
    new Inst ("root-wrong-namespace", "<eBase xmlns=\"urn:x\"><a>x</a></eBase>", false),
    new Inst ("xsi-type-extension", "<eBase" + XSI + " xsi:type=\"Ext\"><a>x</a><b>1</b></eBase>", true),
    new Inst ("xsi-type-extension-incomplete", "<eBase" + XSI + " xsi:type=\"Ext\"><a>x</a></eBase>", false),
    new Inst ("xsi-type-restriction", "<eBase" + XSI + " xsi:type=\"Res\"><a>r</a></eBase>", true),
    new Inst ("xsi-type-restriction-fixed", "<eBase" + XSI + " xsi:type=\"Res\"><a>x</a></eBase>", false),
    new Inst ("xsi-type-not-derived", "<eBase" + XSI + " xsi:type=\"xs:int\" xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">1</eBase>", false),
    new Inst ("xsi-type-unknown", "<eBase" + XSI + " xsi:type=\"Nope\"><a>x</a></eBase>", false),
    new Inst ("xsi-type-not-qname", "<eBase" + XSI + " xsi:type=\"1x\"><a>x</a></eBase>", false),
    new Inst ("xsi-type-blocked-by-element", "<eBlocked" + XSI + " xsi:type=\"Ext\"><a>x</a><b>1</b></eBlocked>", false),
    new Inst ("xsi-type-restriction-not-blocked", "<eBlocked" + XSI + " xsi:type=\"Res\"><a>r</a></eBlocked>", true),
    new Inst ("xsi-type-blocked-by-type", "<eNoExt" + XSI + " xsi:type=\"NoExtD\"><a>x</a><b>1</b></eNoExt>", false),
    new Inst ("xsi-type-simple-derived", "<eInt" + XSI + " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xsi:type=\"xs:short\">5</eInt>", true),
    new Inst ("xsi-type-simple-derived-range", "<eInt" + XSI + " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xsi:type=\"xs:short\">100000</eInt>", false),
    new Inst ("xsi-type-simple-not-derived", "<eInt" + XSI + " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xsi:type=\"xs:string\">5</eInt>", false),
    new Inst ("xsi-type-union-member", "<eUnion" + XSI + " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xsi:type=\"xs:int\">5</eUnion>", true),
    new Inst ("xsi-type-union-member-value", "<eUnion" + XSI + " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xsi:type=\"xs:int\">2020-01-01</eUnion>", false),
    new Inst ("union-value", "<eUnion>2020-01-01</eUnion>", true),
    new Inst ("anytype-xsi-type", "<eAnyType" + XSI + " xsi:type=\"Base\"><a>x</a></eAnyType>", true),
    new Inst ("anytype-xsi-type-violated", "<eAnyType" + XSI + " xsi:type=\"Base\"><z/></eAnyType>", false),
    new Inst ("abstract-element", "<eAbs><a>x</a></eAbs>", false),
    new Inst ("abstract-type", "<eAbsType/>", false),
    new Inst ("abstract-type-xsi-concrete", "<eAbsType" + XSI + " xsi:type=\"Conc\"/>", true),
    new Inst ("nil-empty", "<eNil" + XSI + " xsi:nil=\"true\"/>", true),
    new Inst ("nil-numeric-true", "<eNil" + XSI + " xsi:nil=\"1\"/>", true),
    new Inst ("nil-with-content", "<eNil" + XSI + " xsi:nil=\"true\">3</eNil>", false),
    new Inst ("nil-false-content", "<eNil" + XSI + " xsi:nil=\"false\">3</eNil>", true),
    new Inst ("nil-false-empty", "<eNil" + XSI + " xsi:nil=\"false\"/>", false),
    new Inst ("nil-bad-value", "<eNil" + XSI + " xsi:nil=\"maybe\"/>", false),
    new Inst ("nil-not-nillable", "<eInt" + XSI + " xsi:nil=\"true\"/>", false),
    new Inst ("nil-and-fixed", "<eNilFixed" + XSI + " xsi:nil=\"true\"/>", false),
    new Inst ("nil-complex-empty", "<eNilCT" + XSI + " xsi:nil=\"true\"/>", true),
    new Inst ("nil-complex-with-child", "<eNilCT" + XSI + " xsi:nil=\"true\"><a>x</a></eNilCT>", false),
    new Inst ("nil-complex-missing-child", "<eNilCT/>", false),
    new Inst ("default-applied", "<eDef/>", true),
    new Inst ("default-invalid-given", "<eDef>x</eDef>", false),
    new Inst ("fixed-match", "<eFix>x</eFix>", true),
    new Inst ("fixed-empty", "<eFix/>", true),
    new Inst ("fixed-mismatch", "<eFix>y</eFix>", false),
    new Inst ("fixed-mixed-match", "<eFixCT>x</eFixCT>", true),
    new Inst ("fixed-mixed-mismatch", "<eFixCT>y</eFixCT>", false),
    new Inst ("fixed-mixed-with-child", "<eFixCT>x<a/></eFixCT>", false),
    new Inst ("mixed-text-and-elements", "<eMixed>t<a>x</a>u<a>y</a>v</eMixed>", true),
    new Inst ("mixed-missing-element", "<eMixed>t</eMixed>", false),
    new Inst ("empty-ok", "<eEmpty/>", true),
    new Inst ("empty-with-text", "<eEmpty>x</eEmpty>", false),
    new Inst ("empty-with-child", "<eEmpty><a/></eEmpty>", false),
    new Inst ("element-only-text", "<eBase>t<a>x</a></eBase>", false),
    new Inst ("element-only-comment-pi", "<eBase><!-- c --><?p x?><a>x</a></eBase>", true),
    new Inst ("anytype-anything", "<eAnyType z=\"1\">t<q><r/></q></eAnyType>", true),
    new Inst ("simple-content-ok", "<eSC u=\"1\">5</eSC>", true),
    new Inst ("simple-content-bad-attr", "<eSC u=\"x\">5</eSC>", false),
    new Inst ("simple-content-bad-value", "<eSC>x</eSC>", false),
    new Inst ("simple-content-child", "<eSC><a/></eSC>", false),
    new Inst ("attrs-required-present", "<eAttrs req=\"1\"/>", true),
    new Inst ("attrs-required-missing", "<eAttrs/>", false),
    new Inst ("attrs-required-bad", "<eAttrs req=\"x\"/>", false),
    new Inst ("attrs-fixed-match", "<eAttrs req=\"1\" fix=\"f\"/>", true),
    new Inst ("attrs-fixed-mismatch", "<eAttrs req=\"1\" fix=\"g\"/>", false),
    new Inst ("attrs-prohibited", "<eAttrs req=\"1\" no=\"z\"/>", false),
    new Inst ("attrs-undeclared", "<eAttrs req=\"1\" extra=\"z\"/>", false),
    new Inst ("attrs-xsi-allowed", "<eAttrs req=\"1\"" + XSI + " xsi:noNamespaceSchemaLocation=\"x.xsd\"/>", true),
    new Inst ("attrs-xmlns-ignored", "<eAttrs req=\"1\" xmlns:p=\"urn:p\"/>", true),
    new Inst ("any-attr-other", "<eAnyAttr xmlns:p=\"urn:p\" p:z=\"1\"/>", true),
    new Inst ("any-attr-other-local", "<eAnyAttr z=\"1\"/>", false),
    new Inst ("any-attr-strict-declared", "<eAnyAttrStrict gAttr=\"1\"/>", true),
    new Inst ("any-attr-strict-declared-bad", "<eAnyAttrStrict gAttr=\"x\"/>", false),
    new Inst ("any-attr-strict-undeclared", "<eAnyAttrStrict zz=\"1\"/>", false),
    new Inst ("strict-declared", "<eStrict><eDef>7</eDef><eFix>x</eFix></eStrict>", true),
    new Inst ("strict-declared-invalid", "<eStrict><eDef>x</eDef></eStrict>", false),
    new Inst ("strict-undeclared", "<eStrict><zz/></eStrict>", false),
    new Inst ("strict-xsi-type-undeclared", "<eStrict><zz" + XSI + " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xsi:type=\"xs:int\">1</zz></eStrict>", true),
    new Inst ("lax-undeclared", "<eLax><zz><yy/></zz></eLax>", true),
    new Inst ("lax-undeclared-with-declared-inside", "<eLax><zz><eDef>x</eDef></zz></eLax>", false),
    new Inst ("lax-declared-invalid", "<eLax><eDef>x</eDef></eLax>", false),
    new Inst ("skip-declared-invalid", "<eSkip><eDef>x</eDef></eSkip>", true),
    new Inst ("other-no-namespace", "<eOther><zz/></eOther>", false),
    new Inst ("other-namespaced", "<eOther><p:zz xmlns:p=\"urn:p\"/></eOther>", true),
    new Inst ("list-local", "<eList><zz/></eList>", true),
    new Inst ("list-listed", "<eList><p:zz xmlns:p=\"urn:a\"/></eList>", true),
    new Inst ("list-unlisted", "<eList><p:zz xmlns:p=\"urn:b\"/></eList>", false),
    new Inst ("ids-ok", "<eIDs><item id=\"a\"/><item id=\"b\" ref=\"a\" refs=\"a b\"/></eIDs>", true),
    new Inst ("ids-duplicate", "<eIDs><item id=\"a\"/><item id=\"a\"/></eIDs>", false),
    new Inst ("ids-dangling-ref", "<eIDs><item id=\"a\" ref=\"b\"/></eIDs>", false),
    new Inst ("ids-dangling-refs", "<eIDs><item id=\"a\" refs=\"a c\"/></eIDs>", false),
    new Inst ("ids-forward-ref", "<eIDs><item ref=\"z\"/><item id=\"z\"/></eIDs>", true),
    new Inst ("ids-bad-lexical", "<eIDs><item id=\"1a\"/></eIDs>", false),
    new Inst ("ids-element-content", "<eIDs><item ref=\"k\"/><cid>k</cid></eIDs>", true),
    new Inst ("ids-element-content-dup", "<eIDs><item id=\"k\"/><cid>k</cid></eIDs>", false),
    new Inst ("subst-head", "<eHold><h><a>x</a></h></eHold>", true),
    new Inst ("subst-member", "<eHold><m><a>x</a><b>1</b></m></eHold>", true),
    new Inst ("subst-transitive-member", "<eHold><mm><a>x</a><b>1</b></mm></eHold>", true),
    new Inst ("subst-member-invalid-content", "<eHold><m><a>x</a></m></eHold>", false),
    new Inst ("subst-blocked-substitution", "<eHold><mb><a>x</a></mb></eHold>", false),
    new Inst ("subst-blocked-extension", "<eHold><mx><a>x</a><b>1</b></mx></eHold>", false),
    new Inst ("subst-abstract-head", "<eHold><ha><a>x</a></ha></eHold>", false),
    new Inst ("subst-abstract-head-member", "<eHold><ma><a>x</a></ma></eHold>", true),
    new Inst ("subst-order", "<eHold><hb><a>x</a></hb><m><a>x</a><b>1</b></m></eHold>", false),
    new Inst ("choice-min", "<eChoice><p/></eChoice>", false),
    new Inst ("choice-ok", "<eChoice><p/><q/><p/></eChoice>", true),
    new Inst ("choice-max", "<eChoice><p/><q/><p/><q/></eChoice>", false),
    new Inst ("all-any-order", "<eAll><q/><p/></eAll>", true),
    new Inst ("all-optional-absent", "<eAll><p/></eAll>", true),
    new Inst ("all-missing-required", "<eAll><q/></eAll>", false),
    new Inst ("all-repeated", "<eAll><p/><p/></eAll>", false),
    new Inst ("all-unknown", "<eAll><p/><z/></eAll>", false)
  };

  @Rule
  public final TemporaryFolder m_aTempFolder = new TemporaryFolder ();

  @Test
  public void testInstanceValidation ()
  {
    final Tally aTally = new Tally ();
    for (final EXsdVersion eVersion : new EXsdVersion [] { EXsdVersion.V10, EXsdVersion.V11 })
    {
      final Compiled aCompiled = XsdTestSupport.compile (PRELUDE, null, eVersion);
      if (aCompiled.verdict () == EVerdict.UNSUPPORTED)
      {
        aTally.m_nUndecided += CASES.length;
        continue;
      }
      assertSame (aCompiled.message (), EVerdict.VALID, aCompiled.verdict ());
      for (final Inst aCase : CASES)
      {
        final EVerdict eVerdict = XsdTestSupport.validate (aCompiled.schema (), aCase.instance ());
        if (eVerdict == EVerdict.UNSUPPORTED)
        {
          aTally.m_nUndecided++;
          continue;
        }
        aTally.m_nDecided++;
        if ((eVerdict == EVerdict.VALID) != aCase.valid ())
          aTally.m_aWrong.add (aCase.name () + "/" + eVersion.getID () + ": valid=" + (eVerdict == EVerdict.VALID));
      }
    }
    aTally.finish ("instance validation");
    assertTrue (aTally.m_aWrong.toString (), aTally.m_aWrong.isEmpty ());
  }

  /**
   * @return The code of the first error of validating the instance, <code>""</code> if it is valid.
   */
  private static String _firstErrorCode (final XsdSchema aSchema, final String sInstance)
  {
    final XsdValidationResult aResult = aSchema.validateText (sInstance);
    return aResult.valid () ? "" : aResult.errors ().get (0).code ();
  }

  /**
   * Only xsi:type, xsi:nil, xsi:schemaLocation and xsi:noNamespaceSchemaLocation need neither an attribute use nor a
   * wildcard (cvc-complex-type.3.2, cvc-type.3.1.1); an undeclared xml:* attribute or another xsi attribute is
   * invalid under 1.0 and 1.1.
   */
  @Test
  public void testXmlAndXsiAttributes ()
  {
    final String sSchema = """
<xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
  <xs:element name="plain" nillable="true"><xs:complexType><xs:sequence/></xs:complexType></xs:element>
  <xs:element name="withRef"><xs:complexType><xs:sequence/><xs:attribute ref="xml:lang"/></xs:complexType></xs:element>
  <xs:element name="withOther"><xs:complexType><xs:sequence/><xs:anyAttribute namespace="##other" processContents="lax"/></xs:complexType></xs:element>
  <xs:element name="simple" type="xs:int" nillable="true"/>
</xs:schema>""";
    final String sXsi = " xmlns:xsi='http://www.w3.org/2001/XMLSchema-instance'";
    for (final EXsdVersion eVersion : new EXsdVersion [] { EXsdVersion.V10, EXsdVersion.V11 })
    {
      final Compiled aCompiled = XsdTestSupport.compile (sSchema, null, eVersion);
      assertEquals (aCompiled.message (), EVerdict.VALID, aCompiled.verdict ());
      final XsdSchema aSchema = aCompiled.schema ();
      final String sVer = eVersion.getID () + ": ";
      // Complex type without wildcard
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<plain/>"));
      for (final String sAttr : new String [] { "xml:lang='en'", "xml:space='preserve'", "xml:base='a/'", "xml:id='i'" })
        assertEquals (sVer + sAttr, "cvc-complex-type.3.2.2", _firstErrorCode (aSchema, "<plain " + sAttr + "/>"));
      assertEquals (sVer, "cvc-complex-type.3.2.2", _firstErrorCode (aSchema, "<plain" + sXsi + " xsi:foo='x'/>"));
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<plain" + sXsi + " xsi:nil='false'/>"));
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<plain" + sXsi + " xsi:noNamespaceSchemaLocation='x.xsd'/>"));
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<plain" + sXsi + " xsi:schemaLocation='urn:x x.xsd'/>"));
      // An attribute use or an ##other wildcard admits xml:lang
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<withRef xml:lang='en'/>"));
      assertEquals (sVer, "cvc-complex-type.3.2.2", _firstErrorCode (aSchema, "<withRef xml:space='preserve'/>"));
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<withOther xml:lang='en' xml:space='preserve'/>"));
      // Simple type
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<simple>1</simple>"));
      assertEquals (sVer, "cvc-type.3.1.1", _firstErrorCode (aSchema, "<simple xml:lang='en'>1</simple>"));
      assertEquals (sVer, "cvc-type.3.1.1", _firstErrorCode (aSchema, "<simple" + sXsi + " xsi:foo='x'>1</simple>"));
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<simple" + sXsi + " xsi:nil='true'/>"));
      assertEquals (sVer, "cvc-type.3.1.1", _firstErrorCode (aSchema, "<simple" + sXsi + " xsi:nil='true' xml:lang='en'/>"));
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<simple" + sXsi + " xsi:type='xs:int' xmlns:xs='http://www.w3.org/2001/XMLSchema'>1</simple>"));
    }
  }

  /**
   * Element-only content admits only XML white space (space, tab, CR, LF) as character children
   * (cvc-complex-type.2.3); other Unicode white space is character data. Empty content (cvc-complex-type.2.1) and a
   * nilled element (cvc-elt.3.2.1) admit no character children at all, XML white space included, in both versions.
   */
  @Test
  public void testOnlyXmlWhiteSpaceIsWhiteSpace ()
  {
    final String sXsi = " xmlns:xsi='http://www.w3.org/2001/XMLSchema-instance'";
    final String [] aNonXmlSpaces = { "&#xA0;", "&#x3000;", "&#x2028;", "&#x85;", "&#x2003;" };
    for (final EXsdVersion eVersion : new EXsdVersion [] { EXsdVersion.V10, EXsdVersion.V11 })
    {
      final Compiled aCompiled = XsdTestSupport.compile (PRELUDE, null, eVersion);
      assertEquals (aCompiled.message (), EVerdict.VALID, aCompiled.verdict ());
      final XsdSchema aSchema = aCompiled.schema ();
      final String sVer = eVersion.getID () + ": ";
      // XML white space stays white space
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<eBase> &#x9;&#xA;&#xD;<a>x</a> </eBase>"));
      assertEquals (sVer, "", _firstErrorCode (aSchema, "<eNilCT" + sXsi + " xsi:nil='true'/>"));
      assertEquals (sVer, "cvc-complex-type.2.1", _firstErrorCode (aSchema, "<eEmpty> &#x9;&#xA;&#xD;</eEmpty>"));
      assertEquals (sVer, "cvc-elt.3.2.1", _firstErrorCode (aSchema, "<eNilCT" + sXsi + " xsi:nil='true'> &#x9;</eNilCT>"));
      for (final String sSpace : aNonXmlSpaces)
      {
        // Unicode white space that is no XML white space is character data
        assertEquals (sVer + sSpace, "cvc-complex-type.2.3", _firstErrorCode (aSchema, "<eBase>" + sSpace + "<a>x</a></eBase>"));
        assertEquals (sVer + sSpace, "cvc-complex-type.2.1", _firstErrorCode (aSchema, "<eEmpty>" + sSpace + "</eEmpty>"));
        assertEquals (sVer + sSpace,
                      "cvc-elt.3.2.1",
                      _firstErrorCode (aSchema, "<eNilCT" + sXsi + " xsi:nil='true'>" + sSpace + "</eNilCT>"));
      }
    }
  }

  /** A not-well-formed instance and one without a document element are invalid, never "no verdict". */
  @Test
  public void testInstanceNotWellFormed ()
  {
    final Compiled aCompiled = XsdTestSupport.compile (PRELUDE, null, EXsdVersion.V10);
    if (aCompiled.verdict () == EVerdict.UNSUPPORTED)
      return;
    for (final String sInstance : new String [] { "<eBase><a>x</eBase>", "", "<!-- only a comment -->" })
    {
      final XsdValidationResult aResult = aCompiled.schema ().validateText (sInstance);
      assertFalse (sInstance, aResult.valid ());
      assertFalse (sInstance, aResult.errors ().isEmpty ());
    }
  }

  @Test
  public void testErrorLocation ()
  {
    final Compiled aCompiled = XsdTestSupport.compile (PRELUDE, null, EXsdVersion.V10);
    if (aCompiled.verdict () == EVerdict.UNSUPPORTED)
      return;
    final XsdValidationResult aResult;
    try
    {
      aResult = aCompiled.schema ().validateText ("<eHold>\n  <h><a>x</a></h>\n  <hb><b/></hb>\n</eHold>");
    }
    catch (final XsdUnsupportedException ex)
    {
      return;
    }
    assertFalse (aResult.valid ());
    final XsdError aError = aResult.errors ().get (0);
    assertEquals (3, aError.line ());
    assertEquals ("/eHold[1]/hb[1]", aError.path ());
  }

  /**
   * Deeply nested instance elements never overflow the stack. The caller's
   * thread has a small stack here, so everything above the inline bound runs on
   * the validator's own big-stack thread.
   */
  @Test
  public void testDeepNesting () throws InterruptedException
  {
    final String sSchema = """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
        <xs:element name="n"><xs:complexType><xs:sequence>
          <xs:element ref="n" minOccurs="0"/>
        </xs:sequence></xs:complexType></xs:element>
      </xs:schema>""";
    final Compiled aCompiled = XsdTestSupport.compile (sSchema, null, EXsdVersion.V10);
    if (aCompiled.verdict () == EVerdict.UNSUPPORTED)
      return;
    final ICommonsList <Throwable> aFailures = new CommonsArrayList <> ();
    final Thread aThread = new Thread (null, () -> {
      try
      {
        for (final int nDepth : new int [] { 50, XsdValidationRun.MAX_DEPTH, XsdValidationRun.MAX_DEPTH + 1, 4000, 9000 })
        {
          final StringBuilder aSB = new StringBuilder ();
          for (int i = 0; i < nDepth; i++)
            aSB.append ("<n>");
          for (int i = 0; i < nDepth; i++)
            aSB.append ("</n>");
          assertSame ("depth " + nDepth, EVerdict.VALID, XsdTestSupport.validate (aCompiled.schema (), aSB.toString ()));
          // The innermost element is wrong
          final String sWrong = aSB.toString ().replace ("</n></n>", "<x/></n></n>");
          assertSame ("depth " + nDepth, EVerdict.INVALID, XsdTestSupport.validate (aCompiled.schema (), sWrong));
        }
      }
      catch (final Throwable ex)
      {
        aFailures.add (ex);
      }
    }, "deep-nesting", 512 * 1024);
    aThread.start ();
    aThread.join ();
    assertTrue (aFailures.toString (), aFailures.isEmpty ());
  }

  /**
   * The element depth of a tree, the root counting as one: text, comments and
   * processing instructions do not count, the deepest branch may come anywhere,
   * and the walk stops above the largest depth that is validated.
   */
  @Test
  public void testElementDepth () throws XdmParseException
  {
    final XdmParser aParser = new XdmParser ();
    assertEquals (1, XsdInstanceValidator.elementDepth (XsdNodes.rootElement (aParser.parse ("<a/>"))));
    assertEquals (1, XsdInstanceValidator.elementDepth (XsdNodes.rootElement (aParser.parse ("<a>t<!--c--><?p d?></a>"))));
    assertEquals (4,
                  XsdInstanceValidator.elementDepth (XsdNodes.rootElement (aParser.parse ("<a>t<b/>u<c><d>v</d></c>" +
                                                                                          "<e><f><g/></f></e><h/></a>"))));
    assertEquals (3,
                  XsdInstanceValidator.elementDepth (XsdNodes.rootElement (aParser.parse ("<a><b><c/></b><b><c/></b></a>"))));
    // Deeper than the initial stack of the walk
    final StringBuilder aSB = new StringBuilder ("<r><x/>");
    for (int i = 0; i < 300; i++)
      aSB.append ("<n>t<m/>");
    for (int i = 0; i < 300; i++)
      aSB.append ("</n>");
    aSB.append ("<x/></r>");
    assertEquals (302, XsdInstanceValidator.elementDepth (XsdNodes.rootElement (aParser.parse (aSB.toString ()))));
    // A built tree deeper than the parser admits: the walk stops just above
    // the bound
    final IXdmNode aRoot = IXdmNode.createElement (new XdmQName ("n"));
    IXdmNode aCur = aRoot;
    for (int i = 0; i < XsdValidationRun.MAX_DEPTH_BIG_STACK + 100; i++)
    {
      final IXdmNode aChild = IXdmNode.createElement (new XdmQName ("n"));
      aCur.appendChild (aChild);
      aCur = aChild;
    }
    assertEquals (XsdValidationRun.MAX_DEPTH_BIG_STACK + 1, XsdInstanceValidator.elementDepth (aRoot));
  }

  /**
   * The depth for the choice of the stack: the recorded document depth for
   * the document element, a bound from it for a subtree root as long as it
   * decides the same as the walk, and the walk for a changed or built tree.
   */
  @Test
  public void testElementDepthForStack () throws XdmParseException
  {
    final XdmParser aParser = new XdmParser ();
    final String sDoc = "<a>t<b/>u<c><d>v</d></c><e><f><g/></f></e><h/></a>";
    final IXdmNode aA = XsdNodes.rootElement (aParser.parse (sDoc));
    assertEquals (4, XsdInstanceValidator.elementDepthForStack (aA));
    // c: 2 levels, the bound from the document is 3
    final IXdmNode aC = aA.getChildAtIndex (3);
    assertEquals ("c", aC.getName ().localName ());
    assertEquals (3, XsdInstanceValidator.elementDepthForStack (aC));
    assertEquals (2, XsdInstanceValidator.elementDepth (aC));
    // A change drops the recorded depth: the walk counts the new level
    final IXdmNode aX = IXdmNode.createElement (new XdmQName ("x"));
    aX.appendChild (IXdmNode.createElement (new XdmQName ("y")));
    aC.getChildAtIndex (0).appendChild (aX);
    assertEquals (5, XsdInstanceValidator.elementDepthForStack (aA));
    assertEquals (4, XsdInstanceValidator.elementDepthForStack (aC));

    // Deeper than MAX_DEPTH: exact for the document element, the walk below it
    final StringBuilder aSB = new StringBuilder ("<r>");
    for (int i = 0; i < XsdValidationRun.MAX_DEPTH + 10; i++)
      aSB.append ("<n>");
    for (int i = 0; i < XsdValidationRun.MAX_DEPTH + 10; i++)
      aSB.append ("</n>");
    aSB.append ("<x/></r>");
    final IXdmNode aR = XsdNodes.rootElement (aParser.parse (aSB.toString ()));
    assertEquals (XsdValidationRun.MAX_DEPTH + 11, XsdInstanceValidator.elementDepthForStack (aR));
    assertEquals (1, XsdInstanceValidator.elementDepthForStack (aR.getChildAtIndex (1)));
    assertEquals (XsdValidationRun.MAX_DEPTH + 10, XsdInstanceValidator.elementDepthForStack (aR.getChildAtIndex (0)));

    // A tree without document node
    final IXdmNode aRoot = IXdmNode.createElement (new XdmQName ("n"));
    aRoot.appendChild (IXdmNode.createElement (new XdmQName ("n")));
    assertEquals (2, XsdInstanceValidator.elementDepthForStack (aRoot));
  }

  @Test
  public void testSchemaLocationHint () throws IOException
  {
    final Path aDir = m_aTempFolder.newFolder ().toPath ();
    Files.writeString (aDir.resolve ("hint.xsd"),
                       "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:element name=\"h\" type=\"xs:int\"/></xs:schema>");
    Files.writeString (aDir.resolve ("ok.xml"),
                       "<h xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"hint.xsd\">5</h>");
    Files.writeString (aDir.resolve ("bad.xml"),
                       "<h xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"hint.xsd\">x</h>");
    Files.writeString (aDir.resolve ("broken.xml"),
                       "<h xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"missing.xsd\">5</h>");
    final ICommonsList <XsdSchemaSource> aNone = new CommonsArrayList <> ();
    final XsdSchema aSchema;
    try
    {
      aSchema = XsdSchema.compile (aNone, EXsdVersion.V10, null);
    }
    catch (final XsdUnsupportedException ex)
    {
      return;
    }
    // The empty schema set is governed by the hints of the instance, found
    // next to the instance, if they are followed
    final XsdValidationOptions aHints = new XsdValidationOptions ().setFollowSchemaLocationHints (true);
    try
    {
      assertTrue (aSchema.validate (aDir.resolve ("ok.xml"), aHints).valid ());
      assertFalse (aSchema.validate (aDir.resolve ("bad.xml"), aHints).valid ());
      // A hint that cannot be read is ignored: the element is then undeclared
      assertFalse (aSchema.validate (aDir.resolve ("broken.xml"), aHints).valid ());
      // By default no hint is followed: the element is undeclared
      assertFalse (aSchema.validate (aDir.resolve ("ok.xml")).valid ());
    }
    catch (final XsdUnsupportedException ex)
    {
      // simple types of a later phase
    }
  }

  /**
   * Hints that name only documents of the compiled set cause no second
   * compile: a document the compile read is not read again, so a change of the
   * file since then has no effect (go-xslt e37835e). A hint that names a
   * further document still adds its components.
   */
  @Test
  public void testSchemaLocationHintOfCompiledSet () throws IOException
  {
    final Path aDir = m_aTempFolder.newFolder ().toPath ();
    final Path aMain = aDir.resolve ("main.xsd");
    Files.writeString (aMain,
                       "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:include schemaLocation=\"sub.xsd\"/>" +
                              "<xs:element name=\"r\"><xs:complexType><xs:sequence><xs:any processContents=\"strict\"/></xs:sequence></xs:complexType></xs:element></xs:schema>");
    Files.writeString (aDir.resolve ("sub.xsd"),
                       "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:element name=\"a\" type=\"xs:int\"/></xs:schema>");
    Files.writeString (aDir.resolve ("more.xsd"),
                       "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:element name=\"c\" type=\"xs:int\"/></xs:schema>");
    // A Path is an Iterable of its names: add it, do not pass it to the constructor
    final ICommonsList <Path> aFiles = new CommonsArrayList <> ();
    aFiles.add (aMain);
    final XsdSchema aSchema = XsdSchema.compileFiles (aFiles, EXsdVersion.V10, null);
    // sub.xsd now declares b too, which the compiled set does not
    Files.writeString (aDir.resolve ("sub.xsd"),
                       "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:element name=\"a\" type=\"xs:int\"/>" +
                                                 "<xs:element name=\"b\" type=\"xs:int\"/></xs:schema>");
    final XsdValidationOptions aHints = new XsdValidationOptions ().setFollowSchemaLocationHints (true);
    final String sXsi = "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"";
    assertTrue (aSchema.validateText ("<r " + sXsi + " xsi:noNamespaceSchemaLocation=\"sub.xsd\"><a>1</a></r>", aHints).valid ());
    assertFalse (aSchema.validateText ("<r " + sXsi + " xsi:noNamespaceSchemaLocation=\"sub.xsd\"><b>1</b></r>", aHints).valid ());
    assertTrue (aSchema.validateText ("<r " + sXsi + " xsi:noNamespaceSchemaLocation=\"main.xsd\"><a>1</a></r>", aHints).valid ());
    // A further document adds its components
    assertTrue (aSchema.validateText ("<r " + sXsi + " xsi:noNamespaceSchemaLocation=\"more.xsd\"><c>1</c></r>", aHints).valid ());
  }

  /** XSD 1.0 section 4.3.2: a hint after an element or attribute of its namespace is an error. */
  @Test
  public void testLateSchemaLocationHint ()
  {
    final String sSchema = """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
        <xs:element name="r"><xs:complexType><xs:sequence><xs:any processContents="skip"/></xs:sequence></xs:complexType></xs:element>
      </xs:schema>""";
    final String sInstance = "<r xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"><c xsi:noNamespaceSchemaLocation=\"x.xsd\"/></r>";
    final Compiled a10 = XsdTestSupport.compile (sSchema, null, EXsdVersion.V10);
    if (a10.verdict () != EVerdict.UNSUPPORTED)
    {
      final XsdValidationResult aResult = a10.schema ().validateText (sInstance);
      assertFalse (aResult.valid ());
      assertTrue (aResult.errors ().get (0).message (), aResult.errors ().get (0).message ().contains ("4.3.2"));
      assertEquals ("/r[1]/c[1]", aResult.errors ().get (0).path ());
    }
    final Compiled a11 = XsdTestSupport.compile (sSchema, null, EXsdVersion.V11);
    if (a11.verdict () != EVerdict.UNSUPPORTED)
    {
      final EVerdict eVerdict = XsdTestSupport.validate (a11.schema (), sInstance);
      assertTrue (eVerdict != EVerdict.INVALID);
    }
  }

  /**
   * A hint on the validation root is never late, also when the parser recorded that no xsi
   * attribute is below the document element (the walk is skipped then); a tree built without the
   * parser is still walked.
   */
  @Test
  public void testSchemaLocationHintOnRootOnly () throws XdmParseException
  {
    final String sSchema = """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
        <xs:element name="r"><xs:complexType><xs:sequence><xs:any processContents="skip"/></xs:sequence></xs:complexType></xs:element>
      </xs:schema>""";
    final Compiled a10 = XsdTestSupport.compile (sSchema, null, EXsdVersion.V10);
    if (a10.verdict () == EVerdict.UNSUPPORTED)
      return;
    final String sRootHint = "<r xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"x.xsd\"><c a=\"1\"/></r>";
    assertTrue (a10.schema ().validateText (sRootHint).valid ());
    final IXdmNode aParsed = new XdmParser ().parse (sRootHint);
    assertNull (XsdInstanceValidator.checkLateHints (a10.schema (), aParsed.getChildAtIndex (0)));

    // The same late hint as above, in a tree that was changed after parsing (nothing recorded)
    final IXdmNode aChanged = new XdmParser ().parse ("<r xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"><c/></r>");
    final IXdmNode aC = aChanged.getChildAtIndex (0).getChildAtIndex (0);
    aC.addAttribute (IXdmNode.createAttribute (new XdmQName (XsdConstants.NS_XSI, "noNamespaceSchemaLocation", "xsi"), "x.xsd"));
    aChanged.assignDocumentOrder ();
    assertNotNull (XsdInstanceValidator.checkLateHints (a10.schema (), aChanged.getChildAtIndex (0)));
  }

  private static String _particleSchema (final String sModel, final String sNamespaceAttrs)
  {
    return "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"" +
           sNamespaceAttrs +
           "><xs:element name=\"r\"><xs:complexType>" +
           sModel +
           "</xs:complexType></xs:element></xs:schema>";
  }

  private static String _seq (final String... aParts)
  {
    return "<xs:sequence>" + String.join ("", aParts) + "</xs:sequence>";
  }

  private static RuleCase _particleCase (final String sName, final int nVer, final String sModel, final String sBody, final boolean bValid)
  {
    return new RuleCase (sName,
                         nVer,
                         _particleSchema (sModel, ""),
                         "<r xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">" + sBody + "</r>",
                         bValid ? "" : XsdTestSupport.ANY_RULE);
  }

  /**
   * A content model may declare one name in several particles: a child is
   * validated against the declaration of the particle it matched (1.0 section
   * 3.9.4 clause 2.3, 1.1 section 3.8.6.4), not against the last one of its
   * name (go-xslt <code>TestChildGovernedByItsParticle</code>).
   */
  @Test
  public void testChildGovernedByItsParticle ()
  {
    final String sEl = "<xs:element name=\"a\" type=\"xs:string\"";
    final String sNilA = "<a xsi:nil=\"true\"/>";
    final String sB = "<xs:element name=\"b\" minOccurs=\"0\"/>";
    final String sC = "<xs:element name=\"c\"/>";
    final String sBig = " minOccurs=\"0\" maxOccurs=\"200\"/>";
    final String sNilFirst = _seq (sEl + " nillable=\"true\"/>", sB, sC, sEl + "/>");
    final String sNilLast = _seq (sEl + "/>", sC, sEl + " nillable=\"true\"/>");
    final String sChoice = "<xs:choice>" +
                           _seq ("<xs:element name=\"L\" type=\"xs:string\"/>", sEl + " nillable=\"true\"/>") +
                           _seq ("<xs:element name=\"R\" type=\"xs:string\"/>", sEl + "/>") +
                           "</xs:choice>";
    final String sFixed = _seq (sEl + " fixed=\"1\"/>", sC, sEl + " fixed=\"2\"/>");
    final String sFixedFree = _seq (sEl + " fixed=\"1\"/>", sC, sEl + "/>");
    // Counters a greedy run splits wrongly, so that the automaton decides
    final String sGroup = _seq ("<xs:sequence minOccurs=\"2\" maxOccurs=\"3\"><xs:element name=\"e\" maxOccurs=\"2\"/></xs:sequence>",
                                sEl + " nillable=\"true\"/>",
                                sC,
                                sEl + "/>");
    final String sLarge = _seq ("<xs:sequence minOccurs=\"2\" maxOccurs=\"300\"><xs:element name=\"e\" maxOccurs=\"2\"/></xs:sequence>",
                                sEl + " nillable=\"true\"" + sBig,
                                sC,
                                sEl + "/>");
    XsdTestSupport.assertRuleCases ("child governed by its particle",
                                    _particleCase ("nillable-first", XsdTestSupport.VER_BOTH, sNilFirst, sNilA + "<c/><a/>", true),
                                    _particleCase ("nil-on-last", XsdTestSupport.VER_BOTH, sNilFirst, "<a/><c/>" + sNilA, false),
                                    _particleCase ("nillable-last", XsdTestSupport.VER_BOTH, sNilLast, "<a/><c/>" + sNilA, true),
                                    _particleCase ("nil-on-first", XsdTestSupport.VER_BOTH, sNilLast, sNilA + "<c/><a/>", false),
                                    _particleCase ("choice", XsdTestSupport.VER_BOTH, sChoice, "<L/>" + sNilA, true),
                                    _particleCase ("choice-other", XsdTestSupport.VER_BOTH, sChoice, "<R/>" + sNilA, false),
                                    _particleCase ("fixed-first", XsdTestSupport.VER_BOTH, sFixed, "<a>1</a><c/><a>2</a>", true),
                                    _particleCase ("fixed-swapped", XsdTestSupport.VER_BOTH, sFixed, "<a>2</a><c/><a>1</a>", false),
                                    _particleCase ("fixed-then-free", XsdTestSupport.VER_BOTH, sFixedFree, "<a>1</a><c/><a>x</a>", true),
                                    _particleCase ("fixed-then-free-bad", XsdTestSupport.VER_BOTH, sFixedFree, "<a>x</a><c/><a>x</a>", false),
                                    _particleCase ("automaton", XsdTestSupport.VER_BOTH, sGroup, "<e/><e/>" + sNilA + "<c/><a/>", true),
                                    _particleCase ("automaton-bad", XsdTestSupport.VER_BOTH, sGroup, "<e/><e/><a/><c/>" + sNilA, false),
                                    _particleCase ("large-bounds", XsdTestSupport.VER_BOTH, sLarge, "<e/><e/>" + sNilA + sNilA + "<c/><a/>", true),
                                    _particleCase ("prohibited",
                                                   XsdTestSupport.VER_BOTH,
                                                   _seq (sEl + " nillable=\"true\"/>", sC, sEl + " minOccurs=\"0\" maxOccurs=\"0\"/>"),
                                                   sNilA + "<c/>",
                                                   true),
                                    _particleCase ("prohibited-all",
                                                   XsdTestSupport.VER_BOTH,
                                                   "<xs:all>" + sEl + " nillable=\"true\"/>" + sEl + " maxOccurs=\"0\" minOccurs=\"0\"/></xs:all>",
                                                   sNilA,
                                                   true),
                                    _particleCase ("same",
                                                   XsdTestSupport.VER_BOTH,
                                                   _seq (sEl + " nillable=\"true\"/>", sC, sEl + " nillable=\"true\"/>"),
                                                   sNilA + "<c/>" + sNilA,
                                                   true));
  }

  /**
   * Under 1.1 an element particle may compete with a wildcard and open content
   * may stand between the children; both leave the match to the automaton
   * (go-xslt <code>TestChildGovernedByItsParticle11</code>).
   */
  @Test
  public void testChildGovernedByItsParticle11 ()
  {
    final String sNilA = "<a xsi:nil=\"true\"/>";
    final String sA = "<xs:element name=\"a\" type=\"xs:string\"/>";
    final String sAN = "<xs:element name=\"a\" type=\"xs:string\" nillable=\"true\"/>";
    final String sC = "<xs:element name=\"c\"/>";
    final String sOpen = "<xs:openContent mode=\"interleave\"><xs:any namespace=\"##any\" processContents=\"lax\"/></xs:openContent>";
    final String sWild = "<xs:any minOccurs=\"0\" processContents=\"lax\"/>";
    XsdTestSupport.assertRuleCases ("child governed by its particle (1.1)",
                                    _particleCase ("wildcard", XsdTestSupport.VER_11, _seq (sAN, sWild, sC, sA), sNilA + "<c/><a/>", true),
                                    _particleCase ("wildcard-bad", XsdTestSupport.VER_11, _seq (sAN, sWild, sC, sA), "<a/><c/>" + sNilA, false),
                                    _particleCase ("open", XsdTestSupport.VER_11, sOpen + _seq (sAN, sC, sA), "<x/>" + sNilA + "<x/><c/><a/>", true),
                                    _particleCase ("open-bad", XsdTestSupport.VER_11, sOpen + _seq (sAN, sC, sA), "<x/><a/><x/><c/>" + sNilA, false));
  }

  /**
   * A member of a substitution group is governed by its own declaration, also
   * where a local element beside the head has the same name (go-xslt
   * <code>TestSubstitutionMemberBesideLocalOfItsName</code>).
   */
  @Test
  public void testSubstitutionMemberBesideLocalOfItsName ()
  {
    final String sSchema = """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="u" xmlns="u" elementFormDefault="qualified">
        <xs:element name="h" type="xs:string"/><xs:element name="m" type="xs:string" substitutionGroup="h" nillable="true"/>
        <xs:element name="r"><xs:complexType><xs:sequence><xs:element ref="h"/><xs:element name="c"/><xs:element name="m" type="xs:string"/></xs:sequence></xs:complexType></xs:element>
      </xs:schema>""";
    final String sOpen = "<r xmlns=\"u\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">";
    XsdTestSupport.assertRuleCases ("substitution member beside a local of its name",
                                    new RuleCase ("member", XsdTestSupport.VER_BOTH, sSchema, sOpen + "<m xsi:nil=\"true\"/><c/><m/></r>", ""),
                                    new RuleCase ("local-not-nillable",
                                                  XsdTestSupport.VER_BOTH,
                                                  sSchema,
                                                  sOpen + "<m/><c/><m xsi:nil=\"true\"/></r>",
                                                  XsdTestSupport.ANY_RULE));
  }

  private static final String NILLED_ELEMENT_SCHEMA = """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
        <xs:complexType name="Abs" abstract="true"><xs:sequence><xs:element name="c"/></xs:sequence></xs:complexType>
        <xs:complexType name="Conc"><xs:complexContent><xs:extension base="Abs"/></xs:complexContent></xs:complexType>
        <xs:element name="abs" type="Abs" nillable="true"/>

        <xs:complexType name="K"><xs:simpleContent><xs:extension base="xs:int">
          <xs:attribute name="k" type="xs:int"/><xs:attribute name="r" type="xs:int"/>
        </xs:extension></xs:simpleContent></xs:complexType>
        <xs:element name="key" type="K" nillable="true">
          <xs:key name="k1"><xs:selector xpath="."/><xs:field xpath="@k"/></xs:key></xs:element>
        <xs:element name="unique" type="K" nillable="true">
          <xs:unique name="u1"><xs:selector xpath="."/><xs:field xpath="@k"/></xs:unique></xs:element>
        <xs:element name="ref" type="K" nillable="true">
          <xs:key name="k2"><xs:selector xpath="."/><xs:field xpath="@k"/></xs:key>
          <xs:keyref name="r2" refer="k2"><xs:selector xpath="."/><xs:field xpath="@r"/></xs:keyref></xs:element>
        <xs:element name="selfkey" type="K" nillable="true">
          <xs:key name="k3"><xs:selector xpath="."/><xs:field xpath="."/></xs:key></xs:element>
        <xs:element name="selfref" type="K" nillable="true">
          <xs:key name="k4"><xs:selector xpath="."/><xs:field xpath="@k"/></xs:key>
          <xs:keyref name="r4" refer="k4"><xs:selector xpath="."/><xs:field xpath="."/></xs:keyref></xs:element>

        <xs:element name="list"><xs:complexType><xs:sequence>
            <xs:element name="s" type="xs:string" nillable="true" maxOccurs="unbounded"/></xs:sequence></xs:complexType>
          <xs:unique name="u5"><xs:selector xpath="s"/><xs:field xpath="."/></xs:unique></xs:element>
      </xs:schema>""";

  /**
   * What else survives xsi:nil="true", in 1.0 and 1.1 alike: cvc-type clause 2
   * (the type must not be abstract) and cvc-elt clause 6 (the element's own
   * identity constraints). A nilled field has no value: a key fails and a
   * unique leaves the node out; so does a keyref in 1.1, while in 1.0 the node
   * stays in the qualified node set and no key equals it (go-xslt
   * <code>TestNilledElementTypeAndIdentity</code>).
   */
  @Test
  public void testNilledElementTypeAndIdentity ()
  {
    final String sXsi = " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"";
    final String sNilled = sXsi + " xsi:nil=\"true\"";
    XsdTestSupport.assertValidityBothPaths ("nilled element type and identity",
                                            NILLED_ELEMENT_SCHEMA,
                                            XsdTestSupport.VER_BOTH,
                                            new DocCheck ("<abs" + sNilled + "/>", false),
                                            new DocCheck ("<abs" + sNilled + " xsi:type=\"Conc\"/>", true),
                                            new DocCheck ("<key" + sNilled + "/>", false),
                                            new DocCheck ("<key" + sNilled + " k=\"1\"/>", true),
                                            new DocCheck ("<unique" + sNilled + "/>", true),
                                            new DocCheck ("<ref" + sNilled + " k=\"1\" r=\"01\"/>", true),
                                            new DocCheck ("<ref" + sNilled + " k=\"1\" r=\"2\"/>", false),
                                            new DocCheck ("<ref" + sNilled + " k=\"1\"/>", true),
                                            new DocCheck ("<selfkey" + sNilled + "/>", false),
                                            new DocCheck ("<selfref k=\"1\">2</selfref>", false),
                                            new DocCheck ("<list" + sXsi + "><s xsi:nil=\"true\"/><s xsi:nil=\"1\"/></list>", true),
                                            new DocCheck ("<list" + sXsi + "><s xsi:nil=\"true\"/><s/></list>", true),
                                            new DocCheck ("<list" + sXsi + "><s xsi:nil=\"false\"/><s/></list>", false));
    // A nilled keyref field: no value in 1.1 (not checked), a value no key
    // equals in 1.0 (see XsdIdentityValidator)
    final String sSelfRef = "<selfref" + sNilled + " k=\"1\"/>";
    XsdTestSupport.assertValidityBothPaths ("nilled keyref field 1.1",
                                            NILLED_ELEMENT_SCHEMA,
                                            XsdTestSupport.VER_11,
                                            new DocCheck (sSelfRef, true));
    XsdTestSupport.assertValidityBothPaths ("nilled keyref field 1.0",
                                            NILLED_ELEMENT_SCHEMA,
                                            XsdTestSupport.VER_10,
                                            new DocCheck (sSelfRef, false));
  }

  /** The schema body of go-xslt's instance rules: the root element r with the content model. */
  private static String _instanceRulesModel (final String sModel)
  {
    return "<xs:element name=\"r\"><xs:complexType>" + sModel + "</xs:complexType></xs:element>";
  }

  /** The schema body of go-xslt's enumeration rules: r of type E, which restricts the base by the values. */
  private static String _instanceRulesEnum (final String sBase, final String sValues)
  {
    return "<xs:element name=\"r\" type=\"E\"/><xs:simpleType name=\"U\"><xs:union memberTypes=\"xs:int xs:hexBinary xs:string\"/></xs:simpleType>" +
           "<xs:simpleType name=\"E\"><xs:restriction base=\"" +
           sBase +
           "\">" +
           sValues +
           "</xs:restriction></xs:simpleType>";
  }

  /** An attribute group with one attribute and a reference to another group. */
  private static String _instanceRulesGroup (final String sName, final String sAttr, final String sRef)
  {
    return "<xs:attributeGroup name=\"" +
           sName +
           "\"><xs:attribute name=\"" +
           sAttr +
           "\"/><xs:attributeGroup ref=\"" +
           sRef +
           "\"/></xs:attributeGroup>";
  }

  /** A complex type that extends another one without adding anything. */
  private static String _instanceRulesExtends (final String sName, final String sBase)
  {
    return "<xs:complexType name=\"" +
           sName +
           "\"><xs:complexContent><xs:extension base=\"" +
           sBase +
           "\"/></xs:complexContent></xs:complexType>";
  }

  /**
   * Rules for instances that no case of the W3C suite covers (go-xslt 0.5.2
   * <code>TestInstanceRules</code>, by Tim Riep, Apache License 2.0): the
   * validation-path, xsi:type on an element without a declaration and on a
   * union, enumerations of QNames in unions and lists, and a choice with a
   * branch of maxOccurs="0".
   */
  @Test
  public void testInstanceRules ()
  {
    final String sHead = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns=\"t\" targetNamespace=\"t\" xmlns:u=\"u\">";
    final String sXsi = "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"";
    final String sAnyOpt = "<xs:any processContents=\"skip\" minOccurs=\"0\"/>";
    final String sElA = "<xs:element name=\"a\" type=\"xs:string\"/>";
    final String sElB = "<xs:element name=\"b\" type=\"xs:string\"/>";
    final String sUnion = "<xs:element name=\"r\" type=\"U\"/><xs:simpleType name=\"U\"><xs:union memberTypes=\"xs:negativeInteger\">" +
                          "<xs:simpleType><xs:restriction base=\"xs:decimal\"><xs:minExclusive value=\"3\"/></xs:restriction></xs:simpleType>" +
                          "</xs:union></xs:simpleType>";
    final String sBounded = "<xs:element name=\"r\"><xs:simpleType><xs:restriction base=\"xs:decimal\"><xs:minExclusive value=\"3\"/>" +
                            "</xs:restriction></xs:simpleType></xs:element>";
    final String sQNames = "<xs:element name=\"r\" type=\"E\"/><xs:simpleType name=\"Q\"><xs:union><xs:simpleType>" +
                           "<xs:union memberTypes=\"xs:QName xs:gYear\"/></xs:simpleType></xs:union></xs:simpleType>" +
                           "<xs:simpleType name=\"E\"><xs:restriction base=\"Q\"><xs:enumeration value=\"u:a\"/></xs:restriction></xs:simpleType>";
    final String sQNameList = "<xs:element name=\"r\" type=\"E\"/><xs:simpleType name=\"Q\"><xs:list itemType=\"xs:QName\"/></xs:simpleType>" +
                              "<xs:simpleType name=\"E\"><xs:restriction base=\"Q\"><xs:enumeration value=\"u:a u:b\"/></xs:restriction></xs:simpleType>";
    final String sLax = _instanceRulesModel ("<xs:sequence><xs:any processContents=\"lax\"/></xs:sequence>");
    final String sStrict = _instanceRulesModel ("<xs:sequence><xs:any processContents=\"strict\"/></xs:sequence>");
    final String sChoice = _instanceRulesModel ("<xs:choice><xs:element name=\"b\" minOccurs=\"0\" maxOccurs=\"0\"/>" + sElA + "</xs:choice>");
    final String sOpen = "<xs:sequence>" + sElA + sElB + "</xs:sequence>";
    final String sNillable = "<xs:element name=\"r\" type=\"xs:int\" nillable=\"true\"/>";
    final String sFixedQName = "<xs:element name=\"r\" fixed=\"u:a\"><xs:complexType><xs:simpleContent><xs:extension base=\"xs:QName\">" +
                               "<xs:attribute name=\"a\" type=\"xs:QName\" fixed=\"u:a\"/></xs:extension></xs:simpleContent>" +
                               "</xs:complexType></xs:element>";
    final String sCircle = _instanceRulesGroup ("ga", "p", "gb") +
                           _instanceRulesGroup ("gb", "q", "gc") +
                           _instanceRulesGroup ("gc", "w", "ga") +
                           _instanceRulesModel ("<xs:attributeGroup ref=\"gc\"/>");
    final String sSelected = "<xs:complexType name=\"A\"><xs:attribute name=\"k\"/></xs:complexType>" +
                             _instanceRulesExtends ("B", "A") +
                             _instanceRulesExtends ("B2", "B") +
                             _instanceRulesExtends ("C", "A") +
                             "<xs:element name=\"r\" type=\"A\"><xs:alternative test=\"@k\" type=\"B\"/></xs:element>";
    final Object [] [] aCases = { { "any-then-element",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    _instanceRulesModel ("<xs:sequence>" + sAnyOpt + sElA + "</xs:sequence>"),
                                    "<t:r xmlns:t=\"t\"><b/><a/></t:r>",
                                    Boolean.TRUE },
                                  { "any-then-element-twice",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    _instanceRulesModel ("<xs:sequence>" + sAnyOpt + sElA + "</xs:sequence>"),
                                    "<t:r xmlns:t=\"t\"><a/><a/></t:r>",
                                    Boolean.FALSE },
                                  { "all-any-element",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    _instanceRulesModel ("<xs:all>" + sAnyOpt + sElA + "</xs:all>"),
                                    "<t:r xmlns:t=\"t\"><a/><a/></t:r>",
                                    Boolean.TRUE },
                                  { "open-interleave",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    _instanceRulesModel ("<xs:openContent><xs:any namespace=\"##local\" processContents=\"skip\"/></xs:openContent>" +
                                                         sOpen),
                                    "<t:r xmlns:t=\"t\"><x/><a/><a/><b/></t:r>",
                                    Boolean.TRUE },
                                  { "open-suffix-early",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    _instanceRulesModel ("<xs:openContent mode=\"suffix\"><xs:any namespace=\"##local\" processContents=\"skip\"/></xs:openContent>" +
                                                         sOpen),
                                    "<t:r xmlns:t=\"t\"><a/><x/><b/></t:r>",
                                    Boolean.FALSE },
                                  { "open-suffix",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    _instanceRulesModel ("<xs:openContent mode=\"suffix\"><xs:any namespace=\"##local\" processContents=\"skip\"/></xs:openContent>" +
                                                         sOpen),
                                    "<t:r xmlns:t=\"t\"><a/><b/><a/></t:r>",
                                    Boolean.TRUE },
                                  { "lax-xsi-type",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sLax,
                                    "<t:r xmlns:t=\"t\" " + sXsi + "><x xsi:type=\"xs:int\">1</x></t:r>",
                                    Boolean.TRUE },
                                  { "lax-xsi-type-bad",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sLax,
                                    "<t:r xmlns:t=\"t\" " + sXsi + "><x xsi:type=\"xs:int\">a</x></t:r>",
                                    Boolean.FALSE },
                                  { "strict-xsi-type",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sStrict,
                                    "<t:r xmlns:t=\"t\" " + sXsi + "><x xsi:type=\"xs:int\">1</x></t:r>",
                                    Boolean.TRUE },
                                  { "strict-xsi-type-bad",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sStrict,
                                    "<t:r xmlns:t=\"t\" " + sXsi + "><x xsi:type=\"xs:int\">a</x></t:r>",
                                    Boolean.FALSE },
                                  { "strict-nothing",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sStrict,
                                    "<t:r xmlns:t=\"t\" " + sXsi + "><x>1</x></t:r>",
                                    Boolean.FALSE },
                                  { "union-member",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sUnion,
                                    "<t:r xmlns:t=\"t\" " + sXsi + " xsi:type=\"xs:negativeInteger\">-5</t:r>",
                                    Boolean.TRUE },
                                  { "union-not-member",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sUnion,
                                    "<t:r xmlns:t=\"t\" " + sXsi + " xsi:type=\"xs:int\">-5</t:r>",
                                    Boolean.FALSE },
                                  { "anonymous-base",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sBounded,
                                    "<t:r xmlns:t=\"t\" " + sXsi + " xsi:type=\"xs:decimal\">4</t:r>",
                                    Boolean.FALSE },
                                  { "enum-union-qname",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sQNames,
                                    "<t:r xmlns:t=\"t\" xmlns:p=\"u\">p:a</t:r>",
                                    Boolean.TRUE },
                                  { "enum-union-qname-other",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sQNames,
                                    "<t:r xmlns:t=\"t\" xmlns:u=\"v\">u:a</t:r>",
                                    Boolean.FALSE },
                                  { "enum-list-qname",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sQNameList,
                                    "<t:r xmlns:t=\"t\" xmlns:p=\"u\">p:a p:b</t:r>",
                                    Boolean.TRUE },
                                  { "enum-list-qname-other",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sQNameList,
                                    "<t:r xmlns:t=\"t\" xmlns:u=\"v\">u:a u:b</t:r>",
                                    Boolean.FALSE },
                                  { "choice-branch-gone",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sChoice,
                                    "<t:r xmlns:t=\"t\"/>",
                                    Boolean.FALSE },
                                  { "choice-branch-left",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sChoice,
                                    "<t:r xmlns:t=\"t\"><a/></t:r>",
                                    Boolean.TRUE },
                                  { "enum-union-integer",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    _instanceRulesEnum ("U", "<xs:enumeration value=\"1\"/>"),
                                    "<t:r xmlns:t=\"t\">01</t:r>",
                                    Boolean.TRUE },
                                  { "enum-union-string",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    _instanceRulesEnum ("U", "<xs:enumeration value=\"x1\"/>"),
                                    "<t:r xmlns:t=\"t\">x01</t:r>",
                                    Boolean.FALSE },
                                  { "enum-hexBinary",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    _instanceRulesEnum ("xs:hexBinary", "<xs:enumeration value=\"0a\"/>"),
                                    "<t:r xmlns:t=\"t\">0A</t:r>",
                                    Boolean.TRUE },
                                  { "enum-no-timezone",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    _instanceRulesEnum ("xs:date", "<xs:enumeration value=\"2024-01-01\"/>"),
                                    "<t:r xmlns:t=\"t\">2024-01-01Z</t:r>",
                                    Boolean.FALSE },
                                  { "nil-space",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sNillable,
                                    "<t:r xmlns:t=\"t\" " + sXsi + " xsi:nil=\" true \"/>",
                                    Boolean.TRUE },
                                  { "nil-content",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sNillable,
                                    "<t:r xmlns:t=\"t\" " + sXsi + " xsi:nil=\" 1 \">1</t:r>",
                                    Boolean.FALSE },
                                  { "nil-no-boolean",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sNillable,
                                    "<t:r xmlns:t=\"t\" " + sXsi + " xsi:nil=\"yes\">1</t:r>",
                                    Boolean.FALSE },
                                  { "group-circle",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    sCircle,
                                    "<t:r xmlns:t=\"t\" p=\"1\" q=\"1\" w=\"1\"/>",
                                    Boolean.TRUE },
                                  { "group-circle-other",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    sCircle,
                                    "<t:r xmlns:t=\"t\" p=\"1\" x=\"1\"/>",
                                    Boolean.FALSE },
                                  { "alternative-xsi-type",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    sSelected,
                                    "<t:r xmlns:t=\"t\" " + sXsi + " k=\"1\" xsi:type=\"t:B2\"/>",
                                    Boolean.TRUE },
                                  { "alternative-xsi-type-declared",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    sSelected,
                                    "<t:r xmlns:t=\"t\" " + sXsi + " xsi:type=\"t:C\"/>",
                                    Boolean.TRUE },
                                  { "alternative-xsi-type-other",
                                    Integer.valueOf (XsdTestSupport.VER_11),
                                    sSelected,
                                    "<t:r xmlns:t=\"t\" " + sXsi + " k=\"1\" xsi:type=\"t:C\"/>",
                                    Boolean.FALSE },
                                  { "fixed-qname",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sFixedQName,
                                    "<t:r xmlns:t=\"t\" xmlns:p=\"u\" a=\"p:a\">p:a</t:r>",
                                    Boolean.TRUE },
                                  { "fixed-qname-element-other",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sFixedQName,
                                    "<t:r xmlns:t=\"t\" xmlns:p=\"u\" xmlns:u=\"v\" a=\"p:a\">u:a</t:r>",
                                    Boolean.FALSE },
                                  { "fixed-qname-attribute-other",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sFixedQName,
                                    "<t:r xmlns:t=\"t\" xmlns:p=\"u\" xmlns:u=\"v\" a=\"u:a\">p:a</t:r>",
                                    Boolean.FALSE },
                                  { "fixed-qname-empty",
                                    Integer.valueOf (XsdTestSupport.VER_BOTH),
                                    sFixedQName,
                                    "<t:r xmlns:t=\"t\" xmlns:u=\"v\"/>",
                                    Boolean.TRUE } };
    final ICommonsList <RuleCase> aRuleCases = new CommonsArrayList <> ();
    for (final Object [] aCase : aCases)
      aRuleCases.add (new RuleCase ((String) aCase[0],
                                    ((Integer) aCase[1]).intValue (),
                                    sHead + aCase[2] + "</xs:schema>",
                                    (String) aCase[3],
                                    ((Boolean) aCase[4]).booleanValue () ? "" : XsdTestSupport.ANY_RULE));
    XsdTestSupport.assertRuleCases ("instance rules", aRuleCases.toArray (new RuleCase [0]));
  }
}
