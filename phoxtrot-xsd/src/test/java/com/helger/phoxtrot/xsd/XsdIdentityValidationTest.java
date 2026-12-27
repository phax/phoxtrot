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

import static org.junit.Assert.assertTrue;

import java.util.function.Function;

import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xsd.XsdTestSupport.Compiled;
import com.helger.phoxtrot.xsd.XsdTestSupport.EVerdict;
import com.helger.phoxtrot.xsd.XsdTestSupport.RuleCase;
import com.helger.phoxtrot.xsd.XsdTestSupport.Tally;

/**
 * Identity constraints on instances (Structures section 3.11): cvc-identity-constraint
 * (field tuples, value equality, key presence, keyref resolution), and
 * the namespaces of selectors and fields (go-xslt
 * <code>identity_spec_test.go</code>). The selector and field XPath subset is
 * tested in {@link XsdIdentityCompilerTest}.
 *
 * @author Philip Helger
 */
public final class XsdIdentityValidationTest
{
  private static final String KEY_ISBN = "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@isbn\"/></xs:key>";

  private record Ic (String name, String ic, String instance, boolean valid)
  {}

  private static final Ic [] CASES = {
    new Ic ("key-ok", KEY_ISBN, "<lib><book isbn=\"1\"/><book isbn=\"2\"/></lib>", true),
    new Ic ("key-duplicate", KEY_ISBN, "<lib><book isbn=\"1\"/><book isbn=\"1\"/></lib>", false),
    new Ic ("key-missing-field", KEY_ISBN, "<lib><book isbn=\"1\"/><book/></lib>", false),
    new Ic ("unique-missing-field", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@isbn\"/></xs:unique>", "<lib><book isbn=\"1\"/><book/><book/></lib>", true),
    new Ic ("unique-duplicate", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@isbn\"/></xs:unique>", "<lib><book isbn=\"1\"/><book isbn=\"1\"/></lib>", false),
    new Ic ("key-element-field", "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"title\"/></xs:key>", "<lib><book><title>A</title></book><book><title>B</title></book></lib>", true),
    new Ic ("key-element-field-dup", "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"title\"/></xs:key>", "<lib><book><title>A</title></book><book><title>A</title></book></lib>", false),
    new Ic ("field-multiple-nodes", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"author\"/></xs:unique>", "<lib><book><author>x</author><author>y</author></book></lib>", false),
    new Ic ("field-complex-element", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"meta\"/></xs:unique>", "<lib><book><meta><m/></meta></book></lib>", false),
    new Ic ("multi-field-distinct", "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@a\"/><xs:field xpath=\"@b\"/></xs:key>", "<lib><book a=\"1\" b=\"1\"/><book a=\"1\" b=\"2\"/></lib>", true),
    new Ic ("multi-field-dup", "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@a\"/><xs:field xpath=\"@b\"/></xs:key>", "<lib><book a=\"1\" b=\"2\"/><book a=\"1\" b=\"2\"/></lib>", false),
    // Tuples of three fields: the keys are joined in field order, so a shifted value is distinct
    new Ic ("three-field-distinct", "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@a\"/><xs:field xpath=\"@b\"/><xs:field xpath=\"@n\"/></xs:key>", "<lib><book a=\"1\" b=\"2\" n=\"3\"/><book a=\"2\" b=\"1\" n=\"3\"/><book a=\"12\" b=\"\" n=\"3\"/></lib>", true),
    new Ic ("three-field-dup", "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@a\"/><xs:field xpath=\"@b\"/><xs:field xpath=\"@n\"/></xs:key>", "<lib><book a=\"1\" b=\"2\" n=\"3.0\"/><book a=\"1\" b=\"2\" n=\"03\"/></lib>", false),
    // xs:string keys keep their whitespace and are compared as written
    new Ic ("string-whitespace-distinct", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@s\"/></xs:unique>", "<lib><book s=\" x \"/><book s=\"x\"/></lib>", true),
    new Ic ("string-equal", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@s\"/></xs:unique>", "<lib><book s=\" x \"/><book s=\" x \"/></lib>", false),
    new Ic ("decimal-value-equal", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@n\"/></xs:unique>", "<lib><book n=\"1.0\"/><book n=\"01\"/></lib>", false),
    new Ic ("decimal-value-distinct", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@n\"/></xs:unique>", "<lib><book n=\"1.0\"/><book n=\"1.5\"/></lib>", true),
    new Ic ("string-lexical-distinct", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@s\"/></xs:unique>", "<lib><book s=\"1.0\"/><book s=\"1\"/></lib>", true),
    new Ic ("selector-union", "<xs:unique name=\"u\"><xs:selector xpath=\"book | ref\"/><xs:field xpath=\"@isbn\"/></xs:unique>", "<lib><book isbn=\"1\"/><book isbn=\"2\"/></lib>", true),
    new Ic ("selector-descendant", "<xs:unique name=\"u\"><xs:selector xpath=\".//author\"/><xs:field xpath=\".\"/></xs:unique>", "<lib><book><author>x</author></book><book><author>x</author></book></lib>", false),
    new Ic ("selector-child-axis", "<xs:unique name=\"u\"><xs:selector xpath=\"child::book/child::title\"/><xs:field xpath=\".\"/></xs:unique>", "<lib><book><title>x</title></book><book><title>x</title></book></lib>", false),
    new Ic ("selector-wildcard", "<xs:unique name=\"u\"><xs:selector xpath=\"*\"/><xs:field xpath=\"@isbn\"/></xs:unique>", "<lib><book isbn=\"1\"/><book isbn=\"1\"/></lib>", false),
    new Ic ("field-attribute-axis", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"attribute::isbn\"/></xs:unique>", "<lib><book isbn=\"1\"/><book isbn=\"1\"/></lib>", false),
    new Ic ("field-descendant", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\".//m\"/></xs:unique>", "<lib><book><meta><m>1</m></meta></book><book><meta><m>1</m></meta></book></lib>", false),
    new Ic ("keyref-ok", KEY_ISBN + "<xs:keyref name=\"r\" refer=\"k\"><xs:selector xpath=\"ref\"/><xs:field xpath=\"@to\"/></xs:keyref>", "<lib><book isbn=\"1\"/><ref to=\"1\"/><ref/></lib>", true),
    new Ic ("keyref-dangling", KEY_ISBN + "<xs:keyref name=\"r\" refer=\"k\"><xs:selector xpath=\"ref\"/><xs:field xpath=\"@to\"/></xs:keyref>", "<lib><book isbn=\"1\"/><ref to=\"2\"/></lib>", false),
    new Ic ("keyref-to-unique", "<xs:unique name=\"u\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@isbn\"/></xs:unique><xs:keyref name=\"r\" refer=\"u\"><xs:selector xpath=\"ref\"/><xs:field xpath=\"@to\"/></xs:keyref>", "<lib><book isbn=\"1\"/><ref to=\"1\"/></lib>", true),
    new Ic ("keyref-value-space", "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@n\"/></xs:key><xs:keyref name=\"r\" refer=\"k\"><xs:selector xpath=\"ref\"/><xs:field xpath=\"@num\"/></xs:keyref>", "<lib><book n=\"2\"/><ref num=\"2.00\"/></lib>", true),
    new Ic ("keyref-integer-vs-decimal", "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@n\"/></xs:key><xs:keyref name=\"r\" refer=\"k\"><xs:selector xpath=\"ref\"/><xs:field xpath=\"@int\"/></xs:keyref>", "<lib><book n=\"3.0\"/><ref int=\"3\"/></lib>", true),
    new Ic ("keyref-string-vs-decimal", "<xs:key name=\"k\"><xs:selector xpath=\"book\"/><xs:field xpath=\"@n\"/></xs:key><xs:keyref name=\"r\" refer=\"k\"><xs:selector xpath=\"ref\"/><xs:field xpath=\"@to\"/></xs:keyref>", "<lib><book n=\"3\"/><ref to=\"3\"/></lib>", false)
  };

  /** lib holds book children; the constraints are inserted into lib's declaration. */
  private static String _lib (final String sIdentityConstraints)
  {
    return """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
        <xs:element name="lib"><xs:complexType><xs:sequence>
          <xs:element name="book" minOccurs="0" maxOccurs="unbounded"><xs:complexType><xs:sequence>
            <xs:element name="title" type="xs:string" minOccurs="0"/>
            <xs:element name="author" type="xs:string" minOccurs="0" maxOccurs="unbounded"/>
            <xs:element name="meta" minOccurs="0"><xs:complexType><xs:sequence><xs:element name="m" minOccurs="0"/></xs:sequence></xs:complexType></xs:element>
          </xs:sequence>
          <xs:attribute name="isbn" type="xs:string"/><xs:attribute name="n" type="xs:decimal"/>
          <xs:attribute name="s" type="xs:string"/><xs:attribute name="a" type="xs:string"/><xs:attribute name="b" type="xs:string"/>
          </xs:complexType></xs:element>
          <xs:element name="ref" minOccurs="0" maxOccurs="unbounded"><xs:complexType>
            <xs:attribute name="to" type="xs:string"/><xs:attribute name="num" type="xs:decimal"/><xs:attribute name="int" type="xs:integer"/>
          </xs:complexType></xs:element>
        </xs:sequence></xs:complexType>""" + sIdentityConstraints + """
        </xs:element>
      </xs:schema>""";
  }

  @Test
  public void testIdentityConstraintSemantics ()
  {
    final Tally aTally = new Tally ();
    for (final Ic aCase : CASES)
      for (final EXsdVersion eVersion : new EXsdVersion [] { EXsdVersion.V10, EXsdVersion.V11 })
      {
        final Compiled aCompiled = XsdTestSupport.compile (_lib (aCase.ic ()), null, eVersion);
        if (aCompiled.verdict () == EVerdict.UNSUPPORTED)
        {
          aTally.m_nUndecided++;
          continue;
        }
        assertTrue (aCase.name () + ": " + aCompiled.message (), aCompiled.verdict () == EVerdict.VALID);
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
    aTally.finish ("identity constraints");
    assertTrue (aTally.m_aWrong.toString (), aTally.m_aWrong.isEmpty ());
  }

  private static String _nsSchema (final String sIdentityConstraint, final String sSchemaAttrs)
  {
    return """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:t" xmlns:t="urn:t" elementFormDefault="qualified" attributeFormDefault="qualified"\
      """ + sSchemaAttrs + """
      >
        <xs:element name="root"><xs:complexType><xs:sequence>
          <xs:element name="it" maxOccurs="unbounded"><xs:complexType><xs:attribute name="id" type="xs:string"/></xs:complexType></xs:element>
        </xs:sequence></xs:complexType>""" + sIdentityConstraint + """
        </xs:element></xs:schema>""";
  }

  /**
   * Namespaced selectors and fields: prefixes resolve against the schema
   * document's in-scope namespaces; 1.1 xpathDefaultNamespace sets the
   * namespace of unprefixed names.
   */
  @Test
  public void testIdentityConstraintNamespaces ()
  {
    final String sDup = "<t:root xmlns:t=\"urn:t\"><t:it t:id=\"1\"/><t:it t:id=\"1\"/></t:root>";
    // name, versions (0 both, 2 only 1.1), constraint, schema attributes, verdict on the duplicate
    final Object [] [] aCases = {
      { "prefixed", Integer.valueOf (0), "<xs:unique name=\"u\"><xs:selector xpath=\"t:it\"/><xs:field xpath=\"@t:id\"/></xs:unique>", "", Boolean.FALSE },
      // Unprefixed names are in no namespace: the selector selects nothing, so no duplicates are found
      { "unprefixed-no-namespace", Integer.valueOf (0), "<xs:unique name=\"u\"><xs:selector xpath=\"it\"/><xs:field xpath=\"@t:id\"/></xs:unique>", "", Boolean.TRUE },
      { "ns-wildcard", Integer.valueOf (0), "<xs:unique name=\"u\"><xs:selector xpath=\"t:*\"/><xs:field xpath=\"@t:id\"/></xs:unique>", "", Boolean.FALSE },
      { "xpath-default-ns-selector", Integer.valueOf (2), "<xs:unique name=\"u\"><xs:selector xpath=\"it\" xpathDefaultNamespace=\"##targetNamespace\"/><xs:field xpath=\"@t:id\"/></xs:unique>", "", Boolean.FALSE },
      { "xpath-default-ns-schema", Integer.valueOf (2), "<xs:unique name=\"u\"><xs:selector xpath=\"it\"/><xs:field xpath=\"@t:id\"/></xs:unique>", " xpathDefaultNamespace=\"urn:t\"", Boolean.FALSE },
      { "xpath-default-ns-local", Integer.valueOf (2), "<xs:unique name=\"u\"><xs:selector xpath=\"it\"/><xs:field xpath=\"@t:id\"/></xs:unique>", " xpathDefaultNamespace=\"##local\"", Boolean.TRUE } };
    final Tally aTally = new Tally ();
    for (final Object [] aCase : aCases)
      for (final EXsdVersion eVersion : XsdTestSupport.versionsOf (((Integer) aCase[1]).intValue ()))
      {
        final Compiled aCompiled = XsdTestSupport.compile (_nsSchema ((String) aCase[2], (String) aCase[3]), null, eVersion);
        if (aCompiled.verdict () == EVerdict.UNSUPPORTED)
        {
          aTally.m_nUndecided++;
          continue;
        }
        assertTrue (aCase[0] + ": " + aCompiled.message (), aCompiled.verdict () == EVerdict.VALID);
        final EVerdict eVerdict = XsdTestSupport.validate (aCompiled.schema (), sDup);
        if (eVerdict == EVerdict.UNSUPPORTED)
        {
          aTally.m_nUndecided++;
          continue;
        }
        aTally.m_nDecided++;
        if ((eVerdict == EVerdict.VALID) != ((Boolean) aCase[4]).booleanValue ())
          aTally.m_aWrong.add (aCase[0] + "/" + eVersion.getID () + ": valid=" + (eVerdict == EVerdict.VALID));
      }
    aTally.finish ("identity constraint namespaces");
    assertTrue (aTally.m_aWrong.toString (), aTally.m_aWrong.isEmpty ());
  }

  private static final String NIL_RULE = "cvc-identity-constraint.4.2.3";

  /** go-xslt <code>ic</code>: a constraint of the given kind on element r. */
  private static String _ic (final String sKind, final String sSelector, final String... aFields)
  {
    final StringBuilder aSB = new StringBuilder ("<xs:" + sKind + " name=\"k\"><xs:selector xpath=\"" + sSelector + "\"/>");
    for (final String sField : aFields)
      aSB.append ("<xs:field xpath=\"").append (sField).append ("\"/>");
    return aSB.append ("</xs:").append (sKind).append ('>').toString ();
  }

  private static RuleCase _nillableCase (final String sName,
                                         final int nVer,
                                         final String sContent,
                                         final String sGlobals,
                                         final String sIC,
                                         final String sInstance,
                                         final String sRule)
  {
    return new RuleCase (sName,
                         nVer,
                         "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">" +
                               sGlobals +
                               "<xs:element name=\"r\"><xs:complexType><xs:sequence>" +
                               sContent +
                               "</xs:sequence></xs:complexType>" +
                               sIC +
                               "</xs:element></xs:schema>",
                         sInstance,
                         sRule);
  }

  /**
   * cvc-identity-constraint.4.2.3: no element member of the key-sequence of a
   * key may be assessed against an element declaration whose {nillable} is
   * true - whether or not the element is nilled (go-xslt
   * <code>TestKeyFieldOnNillableElement</code>).
   */
  @Test
  public void testKeyFieldOnNillableElement ()
  {
    final String sNillableI = "<xs:element name=\"i\" type=\"xs:string\" nillable=\"true\" maxOccurs=\"9\"/>";
    final String sPlainI = "<xs:element name=\"i\" type=\"xs:string\" maxOccurs=\"9\"/>";
    final String sAttrI = "<xs:element name=\"i\" nillable=\"true\" maxOccurs=\"9\"><xs:complexType><xs:simpleContent><xs:extension base=\"xs:string\"><xs:attribute name=\"a\" type=\"xs:string\"/></xs:extension></xs:simpleContent></xs:complexType></xs:element>";
    final String sGlobalI = "<xs:element name=\"i\" type=\"xs:string\" nillable=\"true\"/>";
    final String sPlainG = "<xs:element name=\"i\" type=\"xs:string\"/>";
    final String sRow = "<xs:element name=\"row\" maxOccurs=\"9\"><xs:complexType><xs:sequence><xs:element name=\"i\" type=\"xs:string\" nillable=\"true\" minOccurs=\"0\"/><xs:element name=\"j\" type=\"xs:string\" minOccurs=\"0\"/></xs:sequence></xs:complexType></xs:element>";
    // row has a type whose i is nillable, and in 1.1 an alternative that
    // restricts it to one whose i is not
    final String sAltTypes = "<xs:complexType name=\"T\"><xs:sequence><xs:element name=\"i\" type=\"xs:string\" nillable=\"true\"/></xs:sequence><xs:attribute name=\"v\"/></xs:complexType>" +
                             "<xs:complexType name=\"U\"><xs:complexContent><xs:restriction base=\"T\"><xs:sequence><xs:element name=\"i\" type=\"xs:string\"/></xs:sequence></xs:restriction></xs:complexContent></xs:complexType>";
    final String sAltRow = "<xs:element name=\"row\" type=\"T\" maxOccurs=\"9\"><xs:alternative test=\"@v = 'u'\" type=\"U\"/></xs:element>";
    final String sSameMixed = "<xs:element name=\"i\" type=\"xs:string\"/><xs:element name=\"b\"/><xs:element name=\"i\" type=\"xs:string\" nillable=\"true\" minOccurs=\"0\"/>";
    final int nBoth = XsdTestSupport.VER_BOTH;
    XsdTestSupport.assertRuleCases ("key field on a nillable element",
                                    _nillableCase ("key", nBoth, sNillableI, "", _ic ("key", "i", "."), "<r><i>a</i></r>", NIL_RULE),
                                    _nillableCase ("key-nil-false",
                                                   nBoth,
                                                   sNillableI,
                                                   "",
                                                   _ic ("key", "i", "."),
                                                   "<r><i xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:nil=\"false\">a</i></r>",
                                                   NIL_RULE),
                                    _nillableCase ("key-nothing-selected", nBoth, sNillableI, "", _ic ("key", "x", "."), "<r><i>a</i></r>", ""),
                                    _nillableCase ("unique", nBoth, sNillableI, "", _ic ("unique", "i", "."), "<r><i>a</i><i>b</i></r>", ""),
                                    _nillableCase ("unique-duplicate",
                                                   nBoth,
                                                   sNillableI,
                                                   "",
                                                   _ic ("unique", "i", "."),
                                                   "<r><i>a</i><i>a</i></r>",
                                                   "cvc-identity-constraint.4.1"),
                                    _nillableCase ("key-not-nillable", nBoth, sPlainI, "", _ic ("key", "i", "."), "<r><i>a</i><i>b</i></r>", ""),
                                    _nillableCase ("key-attribute-of-nillable",
                                                   nBoth,
                                                   sAttrI,
                                                   "",
                                                   _ic ("key", "i", "@a"),
                                                   "<r><i a=\"1\">x</i><i a=\"2\">x</i></r>",
                                                   ""),
                                    _nillableCase ("key-simple-content", nBoth, sAttrI, "", _ic ("key", "i", "."), "<r><i a=\"1\">x</i></r>", NIL_RULE),
                                    // A keyref's own fields are not covered by the clause
                                    _nillableCase ("keyref",
                                                   nBoth,
                                                   sPlainI + "<xs:element name=\"n\" type=\"xs:string\" nillable=\"true\"/>",
                                                   "",
                                                   _ic ("key", "i", ".") +
                                                       "<xs:keyref name=\"kr\" refer=\"k\"><xs:selector xpath=\"n\"/><xs:field xpath=\".\"/></xs:keyref>",
                                                   "<r><i>a</i><n>a</n></r>",
                                                   ""),
                                    // Any field counts; a target with a field missing violates 4.2.1 instead
                                    _nillableCase ("second-field", nBoth, sRow, "", _ic ("key", "row", "j", "i"), "<r><row><i>a</i><j>b</j></row></r>", NIL_RULE),
                                    _nillableCase ("other-field", nBoth, sRow, "", _ic ("key", "row", "j"), "<r><row><i>a</i><j>b</j></row></r>", ""),
                                    _nillableCase ("field-missing",
                                                   nBoth,
                                                   sRow,
                                                   "",
                                                   _ic ("key", "row", "i", "j"),
                                                   "<r><row><i>a</i></row></r>",
                                                   "cvc-identity-constraint.4.2.1"),
                                    // The global declaration governs a reference, a substitution-group
                                    // member and a wildcard's child; none governs a skipped one
                                    _nillableCase ("ref", nBoth, "<xs:element ref=\"i\"/>", sGlobalI, _ic ("key", "i", "."), "<r><i>a</i></r>", NIL_RULE),
                                    _nillableCase ("subst-member",
                                                   nBoth,
                                                   "<xs:element ref=\"h\"/>",
                                                   "<xs:element name=\"h\" type=\"xs:string\"/><xs:element name=\"i\" substitutionGroup=\"h\" nillable=\"true\"/>",
                                                   _ic ("key", "i", "."),
                                                   "<r><i>a</i></r>",
                                                   NIL_RULE),
                                    _nillableCase ("subst-head-only",
                                                   nBoth,
                                                   "<xs:element ref=\"h\"/>",
                                                   "<xs:element name=\"h\" type=\"xs:string\" nillable=\"true\"/><xs:element name=\"i\" substitutionGroup=\"h\"/>",
                                                   _ic ("key", "i", "."),
                                                   "<r><i>a</i></r>",
                                                   ""),
                                    _nillableCase ("lax-wildcard", nBoth, "<xs:any processContents=\"lax\"/>", sGlobalI, _ic ("key", "i", "."), "<r><i>a</i></r>", NIL_RULE),
                                    _nillableCase ("lax-wildcard-not-nillable",
                                                   nBoth,
                                                   "<xs:any processContents=\"lax\"/>",
                                                   sPlainG,
                                                   _ic ("key", "i", "."),
                                                   "<r><i>a</i></r>",
                                                   ""),
                                    _nillableCase ("skip-wildcard", nBoth, "<xs:any processContents=\"skip\"/>", sGlobalI, _ic ("key", "i", "."), "<r><i>a</i></r>", ""),
                                    // Two particles of one name may differ in {nillable}: the child's place says which governs
                                    _nillableCase ("same-name-mixed", nBoth, sSameMixed, "", _ic ("key", "i", "."), "<r><i>a</i><b/></r>", ""),
                                    _nillableCase ("same-name-second", nBoth, sSameMixed, "", _ic ("key", "i", "."), "<r><i>a</i><b/><i>c</i></r>", NIL_RULE),
                                    _nillableCase ("same-name-nillable-first",
                                                   nBoth,
                                                   "<xs:element name=\"i\" type=\"xs:string\" nillable=\"true\" minOccurs=\"0\"/><xs:element name=\"b\"/><xs:element name=\"i\" type=\"xs:string\"/>",
                                                   "",
                                                   _ic ("key", "i", "."),
                                                   "<r><b/><i>c</i></r>",
                                                   ""),
                                    // Also where the declaration's default is the value
                                    _nillableCase ("defaulted",
                                                   nBoth,
                                                   "<xs:element name=\"i\" type=\"xs:string\" nillable=\"true\" default=\"x\"/>",
                                                   "",
                                                   _ic ("key", "i", "."),
                                                   "<r><i/></r>",
                                                   NIL_RULE),
                                    _nillableCase ("same-name-both",
                                                   nBoth,
                                                   "<xs:element name=\"i\" type=\"xs:string\" nillable=\"true\"/><xs:element name=\"b\"/><xs:element name=\"i\" type=\"xs:string\" nillable=\"true\" minOccurs=\"0\"/>",
                                                   "",
                                                   _ic ("key", "i", "."),
                                                   "<r><i>a</i><b/></r>",
                                                   NIL_RULE),
                                    // The child after b is the wildcard's, governed by the global i
                                    _nillableCase ("wildcard-after-particle",
                                                   nBoth,
                                                   "<xs:element name=\"i\" type=\"xs:string\" nillable=\"true\" minOccurs=\"0\"/><xs:element name=\"b\"/><xs:any processContents=\"lax\"/>",
                                                   sPlainG,
                                                   _ic ("key", "i", "."),
                                                   "<r><b/><i>a</i></r>",
                                                   ""),
                                    _nillableCase ("alternative-not-nillable",
                                                   XsdTestSupport.VER_11,
                                                   sAltRow,
                                                   sAltTypes,
                                                   _ic ("key", "row", "i"),
                                                   "<r><row v=\"u\"><i>a</i></row></r>",
                                                   ""),
                                    _nillableCase ("alternative-not-selected",
                                                   XsdTestSupport.VER_11,
                                                   sAltRow,
                                                   sAltTypes,
                                                   _ic ("key", "row", "i"),
                                                   "<r><row v=\"t\"><i>a</i></row></r>",
                                                   NIL_RULE));
  }

  private static String _defaultsSchema (final String sModel, final String sIC, final String sGlobals)
  {
    return "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns:p=\"urn:p\"><xs:element name=\"r\"><xs:complexType>" +
           sModel +
           "</xs:complexType>" +
           sIC +
           "</xs:element>" +
           sGlobals +
           "</xs:schema>";
  }

  private static String _seq (final String sItems)
  {
    return "<xs:sequence>" + sItems + "</xs:sequence>";
  }

  private static RuleCase _vc (final String sName, final String sSchema, final String sInstance, final boolean bValid)
  {
    return new RuleCase (sName, XsdTestSupport.VER_BOTH, sSchema, sInstance, bValid ? "" : XsdTestSupport.ANY_RULE);
  }

  /**
   * A field that selects an element without content takes the default or
   * fixed value of the element's declaration into the key-sequence (section
   * 3.11.4: the [schema actual value] in 1.1, the [schema normalized value] in
   * 1.0), for keyref as well (go-xslt
   * <code>TestIdentityConstraintElementDefaults</code>).
   */
  @Test
  public void testIdentityConstraintElementDefaults ()
  {
    final String sSelf = "<xs:selector xpath=\"i\"/><xs:field xpath=\".\"/>";
    final String sUni = "<xs:unique name=\"u\">" + sSelf + "</xs:unique>";
    final String sKey = "<xs:key name=\"k\">" + sSelf + "</xs:key>";
    final String sRef = "<xs:keyref name=\"f\" refer=\"k\"><xs:selector xpath=\"j\"/><xs:field xpath=\".\"/></xs:keyref>";
    final Function <String, String> aElemI = s -> _seq ("<xs:element name=\"i\" maxOccurs=\"9\" " + s + "/>");
    final String sStr = aElemI.apply ("type=\"xs:string\" default=\"x\"");
    final String sIJ = _seq ("<xs:element name=\"i\" type=\"xs:string\" default=\"x\" maxOccurs=\"9\"/><xs:element name=\"j\" type=\"xs:string\" default=\"x\" minOccurs=\"0\" maxOccurs=\"9\"/>");
    final String sIJY = _seq ("<xs:element name=\"i\" type=\"xs:string\" maxOccurs=\"9\"/><xs:element name=\"j\" type=\"xs:string\" fixed=\"y\" minOccurs=\"0\" maxOccurs=\"9\"/>");
    // Two particles of one name (and type) with different defaults
    final String sTwice = _seq ("<xs:element name=\"i\" type=\"xs:string\" default=\"x\"/><xs:element name=\"b\"/><xs:element name=\"i\" type=\"xs:string\" default=\"y\" maxOccurs=\"9\"/>");
    final String sXsi = " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"";
    final String sSmall = "<xs:simpleType name=\"small\"><xs:restriction base=\"xs:decimal\"><xs:maxInclusive value=\"9\"/></xs:restriction></xs:simpleType>";
    final String sSC = "<xs:complexType name=\"sc\"><xs:simpleContent><xs:extension base=\"xs:string\"><xs:attribute name=\"a\"/></xs:extension></xs:simpleContent></xs:complexType>";
    final String sHead = "<xs:element name=\"h\" type=\"xs:string\"/><xs:element name=\"m\" type=\"xs:string\" substitutionGroup=\"h\" default=\"x\"/>";
    final String sChildUni = "<xs:unique name=\"u\"><xs:selector xpath=\"t\"/><xs:field xpath=\"i\"/></xs:unique>";
    final String sAnyUni = "<xs:unique name=\"u\"><xs:selector xpath=\"*\"/><xs:field xpath=\".\"/></xs:unique>";
    XsdTestSupport.assertRuleCases ("element defaults in key-sequences",
                                    _vc ("default-dup", _defaultsSchema (sStr, sUni, ""), "<r><i/><i>x</i></r>", false),
                                    _vc ("default-dup-both-empty", _defaultsSchema (sStr, sUni, ""), "<r><i/><i></i></r>", false),
                                    _vc ("default-distinct", _defaultsSchema (sStr, sUni, ""), "<r><i/><i>y</i></r>", true),
                                    _vc ("no-default", _defaultsSchema (aElemI.apply ("type=\"xs:string\""), sUni, ""), "<r><i/><i>x</i></r>", true),
                                    _vc ("no-default-dup", _defaultsSchema (aElemI.apply ("type=\"xs:string\""), sUni, ""), "<r><i/><i/></r>", false),
                                    _vc ("comment-is-no-content", _defaultsSchema (sStr, sUni, ""), "<r><i><!--c--></i><i>x</i></r>", false),
                                    _vc ("white-space-is-content", _defaultsSchema (sStr, sUni, ""), "<r><i> </i><i>x</i></r>", true),
                                    _vc ("fixed-dup", _defaultsSchema (aElemI.apply ("type=\"xs:string\" fixed=\"x\""), sUni, ""), "<r><i/><i>x</i></r>", false),
                                    _vc ("fixed-once", _defaultsSchema (aElemI.apply ("type=\"xs:string\" fixed=\"x\""), sUni, ""), "<r><i/></r>", true),
                                    _vc ("key-dup", _defaultsSchema (sStr, sKey, ""), "<r><i/><i>x</i></r>", false),
                                    _vc ("key-distinct", _defaultsSchema (sStr, sKey, ""), "<r><i/><i>y</i></r>", true),
                                    // The value space and the white space of the governing type
                                    _vc ("decimal-dup", _defaultsSchema (aElemI.apply ("type=\"xs:decimal\" default=\"1.0\""), sUni, ""), "<r><i/><i>01</i></r>", false),
                                    _vc ("decimal-distinct", _defaultsSchema (aElemI.apply ("type=\"xs:decimal\" default=\"1.0\""), sUni, ""), "<r><i/><i>10</i></r>", true),
                                    _vc ("token-dup", _defaultsSchema (aElemI.apply ("type=\"xs:token\" default=\" x  y \""), sUni, ""), "<r><i/><i>x y</i></r>", false),
                                    _vc ("list-dup", _defaultsSchema (aElemI.apply ("type=\"xs:NMTOKENS\" default=\"a  b\""), sUni, ""), "<r><i/><i>a b</i></r>", false),
                                    _vc ("list-distinct", _defaultsSchema (aElemI.apply ("type=\"xs:NMTOKENS\" default=\"a  b\""), sUni, ""), "<r><i/><i>ab</i></r>", true),
                                    _vc ("xsi-type-dup",
                                         _defaultsSchema (aElemI.apply ("type=\"xs:decimal\" default=\"1.0\""), sUni, sSmall),
                                         "<r" + sXsi + "><i xsi:type=\"small\"/><i>1</i></r>",
                                         false),
                                    _vc ("xsi-type-distinct",
                                         _defaultsSchema (aElemI.apply ("type=\"xs:decimal\" default=\"1.0\""), sUni, sSmall),
                                         "<r" + sXsi + "><i xsi:type=\"small\"/><i>2</i></r>",
                                         true),
                                    // A QName default is read with the schema's prefixes
                                    _vc ("qname-dup",
                                         _defaultsSchema (aElemI.apply ("type=\"xs:QName\" default=\"p:n\""), sUni, ""),
                                         "<r xmlns:p=\"urn:other\"><i/><i xmlns:q=\"urn:p\">q:n</i></r>",
                                         false),
                                    _vc ("qname-distinct",
                                         _defaultsSchema (aElemI.apply ("type=\"xs:QName\" default=\"p:n\""), sUni, ""),
                                         "<r xmlns:p=\"urn:other\"><i/><i>p:n</i></r>",
                                         true),
                                    // Complex type with simple content; a nilled element has no value
                                    _vc ("simple-content-dup", _defaultsSchema (aElemI.apply ("type=\"sc\" default=\"x\""), sUni, sSC), "<r><i a=\"1\"/><i a=\"2\">x</i></r>", false),
                                    _vc ("simple-content-distinct",
                                         _defaultsSchema (aElemI.apply ("type=\"sc\" default=\"x\""), sUni, sSC),
                                         "<r><i a=\"1\"/><i a=\"2\">y</i></r>",
                                         true),
                                    _vc ("nilled",
                                         _defaultsSchema (aElemI.apply ("type=\"xs:string\" default=\"x\" nillable=\"true\""), sUni, ""),
                                         "<r" + sXsi + "><i xsi:nil=\"true\"/><i>x</i></r>",
                                         true),
                                    _vc ("nillable-not-nilled",
                                         _defaultsSchema (aElemI.apply ("type=\"xs:string\" default=\"x\" nillable=\"true\""), sUni, ""),
                                         "<r" + sXsi + "><i xsi:nil=\"false\"/><i>x</i></r>",
                                         false),
                                    // The declaration: a child of the target, a substitution-group member,
                                    // one of several particles of the same name
                                    _vc ("child-field-dup",
                                         _defaultsSchema (_seq ("<xs:element name=\"t\" maxOccurs=\"9\"><xs:complexType>" + sStr + "</xs:complexType></xs:element>"),
                                                          sChildUni,
                                                          ""),
                                         "<r><t><i/></t><t><i>x</i></t></r>",
                                         false),
                                    _vc ("child-field-absent",
                                         _defaultsSchema (_seq ("<xs:element name=\"t\" maxOccurs=\"9\"><xs:complexType>" +
                                                                _seq ("<xs:element name=\"i\" type=\"xs:string\" default=\"x\" minOccurs=\"0\"/>") +
                                                                "</xs:complexType></xs:element>"),
                                                          sChildUni,
                                                          ""),
                                         "<r><t/><t/><t><i/></t></r>",
                                         true),
                                    _vc ("member-dup", _defaultsSchema (_seq ("<xs:element ref=\"h\" maxOccurs=\"9\"/>"), sAnyUni, sHead), "<r><h>x</h><m/></r>", false),
                                    _vc ("member-distinct", _defaultsSchema (_seq ("<xs:element ref=\"h\" maxOccurs=\"9\"/>"), sAnyUni, sHead), "<r><h/><m/></r>", true),
                                    _vc ("same-name-distinct", _defaultsSchema (sTwice, sUni, ""), "<r><i/><b/><i/></r>", true),
                                    _vc ("same-name-first", _defaultsSchema (sTwice, sUni, ""), "<r><i/><b/><i>x</i></r>", false),
                                    _vc ("same-name-first-distinct", _defaultsSchema (sTwice, sUni, ""), "<r><i/><b/><i>y</i></r>", true),
                                    _vc ("same-name-second", _defaultsSchema (sTwice, sUni, ""), "<r><i>y</i><b/><i/></r>", false),
                                    // keyref: the default counts on both sides
                                    _vc ("keyref-both-default", _defaultsSchema (sIJ, sKey + sRef, ""), "<r><i/><j/></r>", true),
                                    _vc ("keyref-key-default", _defaultsSchema (sIJ, sKey + sRef, ""), "<r><i/><j>x</j></r>", true),
                                    _vc ("keyref-ref-default", _defaultsSchema (sIJ, sKey + sRef, ""), "<r><i>x</i><j/></r>", true),
                                    _vc ("keyref-ref-default-dangling", _defaultsSchema (sIJ, sKey + sRef, ""), "<r><i>z</i><j/></r>", false),
                                    _vc ("keyref-key-default-dangling", _defaultsSchema (sIJ, sKey + sRef, ""), "<r><i/><j>z</j></r>", false),
                                    _vc ("keyref-fixed", _defaultsSchema (sIJY, sKey + sRef, ""), "<r><i>y</i><j/></r>", true),
                                    _vc ("keyref-fixed-not-empty-text", _defaultsSchema (sIJY, sKey + sRef, ""), "<r><i/><j/></r>", false));
  }

  private static String _nilledFieldSchema (final String sIC)
  {
    return """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
        <xs:complexType name="ab"><xs:sequence>
          <xs:element name="a" type="xs:string" nillable="true" minOccurs="0"/>
          <xs:element name="b" type="xs:string" nillable="true" minOccurs="0"/>
        </xs:sequence></xs:complexType>
        <xs:complexType name="sc"><xs:simpleContent><xs:extension base="xs:string"><xs:attribute name="x"/></xs:extension></xs:simpleContent></xs:complexType>
        <xs:element name="g" type="xs:string" nillable="true"/>
        <xs:element name="r"><xs:complexType><xs:sequence>
          <xs:element name="i" type="xs:string" nillable="true" minOccurs="0" maxOccurs="9"/>
          <xs:element name="n" type="xs:string" minOccurs="0" maxOccurs="9"/>
          <xs:element name="c" type="sc" nillable="true" minOccurs="0" maxOccurs="9"/>
          <xs:element name="ref" type="xs:string" nillable="true" minOccurs="0" maxOccurs="9"/>
          <xs:element name="p" type="ab" minOccurs="0" maxOccurs="9"/>
          <xs:element name="q" type="ab" minOccurs="0" maxOccurs="9"/>
          <xs:element name="w" minOccurs="0"><xs:complexType><xs:sequence><xs:any processContents="lax" maxOccurs="9"/></xs:sequence></xs:complexType></xs:element>
        </xs:sequence></xs:complexType>""" + sIC + "</xs:element></xs:schema>";
  }

  /** Two cases of one body, for 1.0 and 1.1, with the clause number of each ("" for valid). */
  private static void _addNilled (final ICommonsList <RuleCase> aCases,
                                  final String sName,
                                  final String sIC,
                                  final String sBody,
                                  final String sClause10,
                                  final String sClause11)
  {
    final String sInstance = "<r xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">" +
                             sBody +
                             "</r>";
    aCases.add (new RuleCase (sName,
                              XsdTestSupport.VER_10,
                              _nilledFieldSchema (sIC),
                              sInstance,
                              sClause10.isEmpty () ? "" : "cvc-identity-constraint." + sClause10));
    aCases.add (new RuleCase (sName,
                              XsdTestSupport.VER_11,
                              _nilledFieldSchema (sIC),
                              sInstance,
                              sClause11.isEmpty () ? "" : "cvc-identity-constraint." + sClause11));
  }

  /**
   * Fields that select a nilled element (section 3.11.4). It has no value in
   * either version, so two of them are never equal. In 1.1 the key-sequence is
   * shorter than {fields} and the target leaves the qualified node set: a key
   * fails on clause 4.2.1, a keyref is not checked. In 1.0 (go-xslt's reading,
   * see {@link XsdIdentityValidator}) the target stays in it: a key fails on
   * clause 4.2.3 and a keyref finds no equal entry (clause 4.3). Exactly one
   * error is expected (go-xslt <code>TestIdentityConstraintNilledField</code>).
   */
  @Test
  public void testIdentityConstraintNilledField ()
  {
    final String sUnique = "<xs:unique name=\"u\"><xs:selector xpath=\"i\"/><xs:field xpath=\".\"/></xs:unique>";
    final String sKey = "<xs:key name=\"k\"><xs:selector xpath=\"i\"/><xs:field xpath=\".\"/></xs:key>";
    // n is not nillable (4.2.3)
    final String sKeyN = "<xs:key name=\"k\"><xs:selector xpath=\"n\"/><xs:field xpath=\".\"/></xs:key>";
    final String sRefTo = "<xs:keyref name=\"f\" refer=\"";
    final String sRefRest = "\"><xs:selector xpath=\"ref\"/><xs:field xpath=\".\"/></xs:keyref>";
    final String sPair = "<xs:unique name=\"p\"><xs:selector xpath=\"p\"/><xs:field xpath=\"a\"/><xs:field xpath=\"b\"/></xs:unique>";
    final String sPairKey = "<xs:key name=\"pk\"><xs:selector xpath=\"p\"/><xs:field xpath=\"a\"/><xs:field xpath=\"b\"/></xs:key>";
    final String sPairRef = sPairKey +
                            "<xs:keyref name=\"pf\" refer=\"pk\"><xs:selector xpath=\"q\"/><xs:field xpath=\"a\"/><xs:field xpath=\"b\"/></xs:keyref>";
    final String sWild = "<xs:unique name=\"w\"><xs:selector xpath=\"w/*\"/><xs:field xpath=\".\"/></xs:unique>";
    final String sNil = " xsi:nil=\"true\"/>";
    final ICommonsList <RuleCase> aCases = new CommonsArrayList <> ();
    _addNilled (aCases, "unique-two-nilled", sUnique, "<i" + sNil + "<i" + sNil, "", "");
    _addNilled (aCases, "unique-nil-1", sUnique, "<i xsi:nil=\"1\"/><i xsi:nil=\"1\"/>", "", "");
    _addNilled (aCases, "unique-nilled-and-empty", sUnique, "<i" + sNil + "<i/>", "", "");
    // xsi:nil="false" is not nilled: the value is the empty string
    _addNilled (aCases, "unique-two-empty", sUnique, "<i/><i xsi:nil=\"false\"/>", "4.1", "4.1");
    _addNilled (aCases, "unique-equal-beside-nilled", sUnique, "<i>x</i><i" + sNil + "<i>x</i>", "4.1", "4.1");
    _addNilled (aCases,
                "unique-simple-content",
                "<xs:unique name=\"u\"><xs:selector xpath=\"c\"/><xs:field xpath=\".\"/></xs:unique>",
                "<c" + sNil + "<c" + sNil,
                "",
                "");
    // A nilled target whose field is an attribute has its value
    _addNilled (aCases,
                "unique-attribute-of-nilled",
                "<xs:unique name=\"u\"><xs:selector xpath=\"c\"/><xs:field xpath=\"@x\"/></xs:unique>",
                "<c x=\"1\"" + sNil + "<c x=\"1\"" + sNil,
                "4.1",
                "4.1");
    _addNilled (aCases, "unique-pair-one-nilled", sPair, "<p><a>1</a><b" + sNil + "</p><p><a>1</a><b" + sNil + "</p>", "", "");
    _addNilled (aCases, "unique-pair-equal", sPair, "<p><a>1</a><b/></p><p><a>1</a><b/></p>", "4.1", "4.1");
    // Below a lax wildcard: g has a global nillable declaration, h has none and so cannot be nilled
    _addNilled (aCases, "unique-wildcard-declared", sWild, "<w><g" + sNil + "<g" + sNil + "</w>", "", "");
    _addNilled (aCases,
                "unique-wildcard-undeclared",
                sWild,
                "<w><h xsi:type=\"xs:string\"" + sNil + "<h xsi:type=\"xs:string\"" + sNil + "</w>",
                "4.1",
                "4.1");
    _addNilled (aCases, "key-nilled", sKey, "<i" + sNil, "4.2.3", "4.2.1");
    _addNilled (aCases, "key-pair-nilled", sPairKey, "<p><a" + sNil + "<b>1</b></p>", "4.2.3", "4.2.1");
    // The missing field takes the target out of 1.0's qualified node set too
    _addNilled (aCases, "key-pair-nilled-and-missing", sPairKey, "<p><a" + sNil + "</p>", "4.2.1", "4.2.1");
    _addNilled (aCases, "keyref-nilled", sKeyN + sRefTo + "k" + sRefRest, "<n>x</n><ref>x</ref><ref" + sNil, "4.3", "");
    _addNilled (aCases, "keyref-ok", sKeyN + sRefTo + "k" + sRefRest, "<n>x</n><ref>x</ref>", "", "");
    _addNilled (aCases, "keyref-empty", sKeyN + sRefTo + "k" + sRefRest, "<n>x</n><ref/>", "4.3", "4.3");
    _addNilled (aCases, "keyref-nilled-to-nilled", sUnique + sRefTo + "u" + sRefRest, "<i" + sNil + "<ref" + sNil, "4.3", "");
    // A nilled target is no entry an empty value could refer to
    _addNilled (aCases, "keyref-empty-to-nilled", sUnique + sRefTo + "u" + sRefRest, "<i" + sNil + "<ref/>", "4.3", "4.3");
    _addNilled (aCases, "keyref-pair-nilled-and-missing", sPairRef, "<q><a" + sNil + "</q>", "", "");
    XsdTestSupport.assertRuleCases ("nilled identity-constraint fields", true, aCases.toArray (new RuleCase [0]));
  }
}
