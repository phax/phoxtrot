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
 */package com.helger.phoxtrot.xsd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.helger.phoxtrot.xsd.XsdTestSupport.Case;
import com.helger.phoxtrot.xsd.XsdTestSupport.Tally;

/**
 * Rules for schemas that no case of the W3C suite covers, each next to a schema
 * that keeps it. Ported from go-xslt (Tim Riep, Apache License 2.0)
 * <code>internal/xsd/schema_rules_test.go</code> (<code>TestSchemaRules</code>)
 * of v0.5.2.
 *
 * @author Philip Helger
 */
public final class XsdSchemaRulesTest
{
  private static final String RULES_HEAD = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns=\"t\" targetNamespace=\"t\" xmlns:u=\"u\">";
  private static final int VER_BOTH = XsdTestSupport.VER_BOTH;
  private static final int VER_10 = XsdTestSupport.VER_10;
  private static final int VER_11 = XsdTestSupport.VER_11;
  /**
   * Open bug: the 1.1 restriction by what the content models match (XSD 1.1
   * Part 1, 3.4.6.4) needs the content model automaton, which is not ported
   * yet.
   */
  private static final int SKIP_BUG = XsdTestSupport.SKIP_BUG;

  private static final String A = "<xs:element name=\"a\" type=\"xs:string\"/>";
  private static final String B = "<xs:element name=\"b\" type=\"xs:string\"/>";
  private static final String A_OPT = "<xs:element name=\"a\" type=\"xs:string\" minOccurs=\"0\"/>";

  private static String _st (final String sName, final String sBody)
  {
    return "<xs:simpleType name=\"" + sName + "\">" + sBody + "</xs:simpleType>";
  }

  private static String _rs (final String sBase, final String sFacets)
  {
    return "<xs:restriction base=\"" + sBase + "\">" + sFacets + "</xs:restriction>";
  }

  private static String _el (final String sName, final String sType, final String sMore)
  {
    return "<xs:element name=\"" + sName + "\" type=\"" + sType + "\" " + sMore + "/>";
  }

  private static String _ct (final String sName, final String sBody)
  {
    return "<xs:complexType name=\"" + sName + "\">" + sBody + "</xs:complexType>";
  }

  private static String _cc (final String sHow, final String sBase, final String sBody)
  {
    return "<xs:complexContent><xs:" + sHow + " base=\"" + sBase + "\">" + sBody + "</xs:" + sHow + "></xs:complexContent>";
  }

  private static String _sc (final String sHow, final String sBase, final String sBody)
  {
    return "<xs:simpleContent><xs:" + sHow + " base=\"" + sBase + "\">" + sBody + "</xs:" + sHow + "></xs:simpleContent>";
  }

  private static String _seq (final String sBody)
  {
    return "<xs:sequence>" + sBody + "</xs:sequence>";
  }

  private static String _inline (final String sBody)
  {
    return "<xs:simpleType>" + sBody + "</xs:simpleType>";
  }

  private static String _alt (final String sName, final String sType, final String sAlternative, final String sMore)
  {
    return "<xs:element name=\"" +
           sName +
           "\" type=\"" +
           sType +
           "\" " +
           sMore +
           "><xs:alternative test=\"@x\" type=\"" +
           sAlternative +
           "\"/></xs:element>";
  }

  private static String _ag (final String sName, final String sBody)
  {
    return "<xs:attributeGroup name=\"" + sName + "\">" + sBody + "</xs:attributeGroup>";
  }

  private static String _ref (final String sName)
  {
    return "<xs:attributeGroup ref=\"" + sName + "\"/>";
  }

  private static String _at (final String sName)
  {
    return "<xs:attribute name=\"" + sName + "\"/>";
  }

  private static final String LANG = _ct ("L", _sc ("extension", "xs:language", ""));

  private static final Case [] CASES = {
    // Unique Particle Attribution where a group is repeated: what may follow
    // one round is also what begins the next.
    new Case ("upa-twice", VER_BOTH, _ct ("T", "<xs:sequence minOccurs=\"2\" maxOccurs=\"2\">" + A + A_OPT + "</xs:sequence>"), false),
    new Case ("upa-twice-control", VER_BOTH, _ct ("T", "<xs:sequence minOccurs=\"2\" maxOccurs=\"2\">" + A + B + "</xs:sequence>"), true),

    // The values of facets are values of the base type, with its facets
    // (Datatypes §4.3.5 and §4.3.7 to §4.3.10).
    new Case ("enumeration-outside-bounds", VER_BOTH, _st ("A", _rs ("xs:int", "<xs:maxInclusive value=\"5\"/>")) + _st ("B", _rs ("A", "<xs:enumeration value=\"6\"/>")), false),
    new Case ("enumeration-inside-bounds", VER_BOTH, _st ("A", _rs ("xs:int", "<xs:maxInclusive value=\"5\"/>")) + _st ("B", _rs ("A", "<xs:enumeration value=\"5\"/>")), true),
    new Case ("bound-against-pattern", VER_BOTH, _st ("A", _rs ("xs:int", "<xs:pattern value=\"\\d\"/>")) + _st ("B", _rs ("A", "<xs:maxInclusive value=\"10\"/>")), false),
    new Case ("bound-against-digits", VER_BOTH, _st ("A", _rs ("xs:decimal", "<xs:totalDigits value=\"2\"/>")) + _st ("B", _rs ("A", "<xs:maxInclusive value=\"100\"/>")), false),
    new Case ("bound-within-digits", VER_BOTH, _st ("A", _rs ("xs:decimal", "<xs:totalDigits value=\"2\"/>")) + _st ("B", _rs ("A", "<xs:maxInclusive value=\"99\"/>")), true),
    new Case ("bound-without-timezone", VER_11, _st ("A", _rs ("xs:date", "<xs:explicitTimezone value=\"required\"/>")) + _st ("B", _rs ("A", "<xs:maxInclusive value=\"2024-02-29\"/>")), false),
    new Case ("bound-with-timezone", VER_11, _st ("A", _rs ("xs:date", "<xs:explicitTimezone value=\"required\"/>")) + _st ("B", _rs ("A", "<xs:maxInclusive value=\"2024-02-29Z\"/>")), true),
    new Case ("whiteSpace-on-union", VER_BOTH, _st ("A", "<xs:union memberTypes=\"xs:int xs:string\"/>") + _st ("B", _rs ("A", "<xs:whiteSpace value=\"collapse\"/>")), false),
    new Case ("minLength-below-builtin", VER_BOTH, _st ("A", _rs ("xs:NMTOKENS", "<xs:minLength value=\"0\"/>")), false),
    new Case ("minLength-as-builtin", VER_BOTH, _st ("A", _rs ("xs:NMTOKENS", "<xs:minLength value=\"1\"/>")), true),

    // A list of lists, reached through a union.
    new Case ("list-of-union-with-list", VER_BOTH, _st ("L", "<xs:list itemType=\"xs:int\"/>") + _st ("U", "<xs:union memberTypes=\"L xs:date\"/>") + _st ("X", "<xs:list itemType=\"U\"/>"), false),
    new Case ("list-of-union", VER_BOTH, _st ("U", "<xs:union memberTypes=\"xs:int xs:date\"/>") + _st ("X", "<xs:list itemType=\"U\"/>"), true),

    // cos-valid-default.
    new Case ("default-needs-children", VER_BOTH, "<xs:element name=\"e\" default=\"x\"><xs:complexType mixed=\"true\">" + _seq (A) + "</xs:complexType></xs:element>", false),
    new Case ("default-children-optional", VER_BOTH, "<xs:element name=\"e\" default=\"x\"><xs:complexType mixed=\"true\">" + _seq (A_OPT) + "</xs:complexType></xs:element>", true),

    // The restriction of simple content by a type of its own, which is
    // derived from the content type of the base (derivation-ok-restriction
    // 5.1.1; 1.1: 5.2.2.1).
    new Case ("simple-content-other-type", VER_BOTH, LANG + _ct ("T", _sc ("restriction", "L", _inline (_rs ("xs:time", "")))), false),
    new Case ("simple-content-list", VER_BOTH, LANG + _ct ("T", _sc ("restriction", "L", _inline ("<xs:list itemType=\"xs:language\"/>"))), false),
    new Case ("simple-content-same-type", VER_BOTH, LANG + _ct ("T", _sc ("restriction", "L", _inline (_rs ("xs:language", "<xs:maxLength value=\"2\"/>")))), true),
    new Case ("simple-content-declared-later", VER_BOTH, _ct ("T", _sc ("restriction", "L", _inline (_rs ("xs:time", "")))) + LANG, false),

    // An empty content type restricts one that can be empty, however the
    // emptiness is written, and no component comes of maxOccurs="0".
    new Case ("empty-sequence-restricts-optional", VER_BOTH, _ct ("A", "<xs:choice maxOccurs=\"3\">" + A_OPT + "</xs:choice>") + _ct ("B", _cc ("restriction", "A", "<xs:sequence maxOccurs=\"3\"/>")), true),
    new Case ("empty-sequence-restricts-required", VER_BOTH, _ct ("A", _seq (A)) + _ct ("B", _cc ("restriction", "A", "<xs:sequence/>")), false),
    new Case ("choice-without-its-branch", VER_BOTH, _ct ("A", "<xs:choice>" + A + B + "</xs:choice>") + _ct ("B", _cc ("restriction", "A", "<xs:choice>" + A + "<xs:element name=\"b\" minOccurs=\"0\" maxOccurs=\"0\"/></xs:choice>")), true),

    // cos-ct-extends.
    new Case ("extend-simple-by-choice", VER_BOTH, LANG + _ct ("T", _cc ("extension", "L", "<xs:choice/>")), false),
    new Case ("extend-mixed-unmixed", VER_BOTH, "<xs:complexType name=\"A\" mixed=\"true\"/>" + _ct ("B", _cc ("extension", "A", _seq (A))), false),
    new Case ("extend-empty", VER_BOTH, _ct ("A", "") + _ct ("B", _cc ("extension", "A", _seq (A))), true),

    // 1.0 compares the particles, 1.1 what the models match (§3.4.6.4).
    new Case ("choice-restricts-extension-1.0", VER_10, _ct ("A", _seq (A_OPT)) + _ct ("B", _cc ("extension", "A", "<xs:choice maxOccurs=\"unbounded\">" + B + "</xs:choice>")) + _ct ("C", _cc ("restriction", "B", "<xs:choice maxOccurs=\"unbounded\">" + B + "</xs:choice>")), false),
    new Case ("choice-restricts-extension-1.1", VER_11 + SKIP_BUG, _ct ("A", _seq (A_OPT)) + _ct ("B", _cc ("extension", "A", "<xs:choice maxOccurs=\"unbounded\">" + B + "</xs:choice>")) + _ct ("C", _cc ("restriction", "B", "<xs:choice maxOccurs=\"unbounded\">" + B + "</xs:choice>")), true),
    new Case ("choice-restricts-sequence-1.1", VER_11 + SKIP_BUG, _ct ("A", "<xs:sequence minOccurs=\"0\" maxOccurs=\"unbounded\">" + A_OPT + "</xs:sequence>") + _ct ("B", _cc ("restriction", "A", "<xs:choice minOccurs=\"0\" maxOccurs=\"unbounded\">" + A_OPT + "</xs:choice>")), true),
    new Case ("order-not-in-base-1.1", VER_11, _ct ("A", _seq (A + B)) + _ct ("B", _cc ("restriction", "A", _seq (B + A))), false),
    new Case ("element-without-type", VER_BOTH, _ct ("A", _seq (A)) + _ct ("B", _cc ("restriction", "A", _seq ("<xs:element name=\"a\"/>"))), false),

    // {final} and the substitution group: the same type is no derivation.
    new Case ("final-same-type", VER_11, _el ("h", "xs:dateTimeStamp", "final=\"#all\"") + _el ("m", "xs:dateTimeStamp", "substitutionGroup=\"h\""), true),
    new Case ("final-restriction", VER_BOTH, _el ("h", "xs:string", "final=\"#all\"") + _el ("m", "xs:token", "substitutionGroup=\"h\""), false),
    new Case ("timestamp-restricts-itself", VER_11, _ct ("A", _seq (_el ("a", "xs:dateTimeStamp", ""))) + _ct ("B", _cc ("restriction", "A", _seq (_el ("a", "xs:dateTimeStamp", "")))), true),

    // A member of a substitution group has a type derived from the head's
    // (e-props-correct.4).
    new Case ("substitution-type", VER_BOTH, _el ("h", "xs:int", "") + _el ("m", "xs:short", "substitutionGroup=\"h\""), true),
    new Case ("substitution-type-other", VER_BOTH, _el ("h", "xs:int", "") + _el ("m", "xs:long", "substitutionGroup=\"h\""), false),
    new Case ("substitution-list-1.0", VER_10, _el ("h", "xs:int", "") + _el ("g", "xs:int", "") + _el ("m", "xs:int", "substitutionGroup=\"h g\""), false),
    new Case ("substitution-list-1.1", VER_11, _el ("h", "xs:int", "") + _el ("g", "xs:int", "") + _el ("m", "xs:int", "substitutionGroup=\"h g\""), true),

    // So have the type alternatives, of a local element too, and not by a
    // method that the element blocks (e-props-correct.7).
    new Case ("alternative-global", VER_11, _alt ("r", "xs:int", "xs:date", ""), false),
    new Case ("alternative-local", VER_11, _ct ("A", _seq (_alt ("r", "xs:int", "xs:date", ""))), false),
    new Case ("alternative-derived", VER_11, _ct ("A", _seq (_alt ("r", "xs:int", "xs:short", ""))), true),
    new Case ("alternative-error", VER_11, _ct ("A", _seq (_alt ("r", "xs:int", "xs:error", "block=\"#all\""))), true),
    new Case ("alternative-blocked", VER_11, _ct ("A", _seq (_alt ("r", "xs:int", "xs:short", "block=\"restriction\""))), false),

    // {attribute uses} is a set: a group reached twice is no collision.
    new Case ("group-twice", VER_BOTH, _ag ("g", _at ("p")) + _ct ("A", _ref ("g") + _ref ("g")), true),
    new Case ("group-by-two-ways", VER_BOTH, _ag ("g", _at ("p")) + _ag ("h", _ref ("g")) + _ct ("A", _ref ("g") + _ref ("h")), true),
    new Case ("groups-same-name", VER_BOTH, _ag ("g", _at ("p")) + _ag ("h", _at ("p")) + _ct ("A", _ref ("g") + _ref ("h")), false),
    new Case ("group-circle", VER_10, _ag ("g", _at ("p") + _ref ("h")) + _ag ("h", _at ("q") + _ref ("g")), false),

    // The values of a NOTATION enumeration are expanded names.
    new Case ("notation", VER_BOTH, "<xs:notation name=\"n\" public=\"n\"/>" + _st ("N", _rs ("xs:NOTATION", "<xs:enumeration value=\"n\"/>")), true),
    new Case ("notation-other-namespace", VER_BOTH, "<xs:notation name=\"n\" public=\"n\"/>" + _st ("N", _rs ("xs:NOTATION", "<xs:enumeration value=\"u:n\"/>")), false) };

  @Test
  public void testSchemaRules ()
  {
    final Case [] aCases = new Case [CASES.length];
    for (int i = 0; i < CASES.length; i++)
    {
      final Case aCase = CASES[i];
      aCases[i] = new Case (aCase.name (), aCase.ver (), RULES_HEAD + aCase.schema () + "</xs:schema>", aCase.valid ());
    }
    final Tally aTally = XsdTestSupport.runCases (aCases, null, false);
    aTally.finish ("schema rules");
    assertTrue (String.join ("\n", aTally.m_aWrong), aTally.m_aWrong.isEmpty ());
  }
}
