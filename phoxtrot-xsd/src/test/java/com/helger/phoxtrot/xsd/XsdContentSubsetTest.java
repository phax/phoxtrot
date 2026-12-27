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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xsd.XsdTestSupport.Compiled;
import com.helger.phoxtrot.xsd.XsdTestSupport.EVerdict;

/**
 * Test class for {@link XsdContentSubset}: the XSD 1.1 restriction by what the
 * content models match (Content Type Restricts, XSD 1.1 Part 1 section
 * 3.4.6.4), its message and its fallback to the particle comparison.
 *
 * @author Philip Helger
 */
public final class XsdContentSubsetTest
{
  private static final String EL_A = "<xs:element name=\"a\" type=\"xs:string\"/>";
  private static final String EL_B = "<xs:element name=\"b\" type=\"xs:string\"/>";

  /** A schema with type A of the base content and type R restricting it. */
  private static String _schema (final String sBase, final String sDerived)
  {
    return XsdTestSupport.reprSchema ("<xs:complexType name=\"A\">" +
                                      sBase +
                                      "</xs:complexType><xs:complexType name=\"R\"><xs:complexContent>" +
                                      "<xs:restriction base=\"A\">" +
                                      sDerived +
                                      "</xs:restriction></xs:complexContent></xs:complexType>");
  }

  @Test
  public void testRefusedChildrenAreNamed ()
  {
    final Compiled aC = XsdTestSupport.compile (_schema ("<xs:sequence>" + EL_A + EL_B + "</xs:sequence>",
                                                         "<xs:sequence>" + EL_B + EL_A + "</xs:sequence>"),
                                                null,
                                                EXsdVersion.V11);
    assertEquals (EVerdict.INVALID, aC.verdict ());
    assertTrue (aC.message (), aC.message ().contains ("which does not allow the children b, a"));
  }

  @Test
  public void testRefusedEmptyContent ()
  {
    final Compiled aC = XsdTestSupport.compile (_schema ("<xs:sequence>" + EL_A + "</xs:sequence>",
                                                         "<xs:choice minOccurs=\"0\">" + EL_A + "</xs:choice>"),
                                                null,
                                                EXsdVersion.V11);
    assertEquals (EVerdict.INVALID, aC.verdict ());
    assertTrue (aC.message (), aC.message ().contains ("which does not allow empty content"));
  }

  @Test
  public void testAllCountsAreCompared ()
  {
    // Two optional members against one member with room for both
    final String sBase = "<xs:all>" +
                         "<xs:element name=\"a\" type=\"xs:string\" minOccurs=\"0\" maxOccurs=\"3\"/>" +
                         "<xs:element name=\"b\" type=\"xs:string\" minOccurs=\"0\"/></xs:all>";
    assertEquals (EVerdict.VALID,
                  XsdTestSupport.compile (_schema (sBase,
                                                   "<xs:sequence><xs:element name=\"a\" type=\"xs:string\" maxOccurs=\"3\"/></xs:sequence>"),
                                          null,
                                          EXsdVersion.V11)
                                .verdict ());
    assertEquals (EVerdict.INVALID,
                  XsdTestSupport.compile (_schema (sBase,
                                                   "<xs:sequence><xs:element name=\"a\" type=\"xs:string\" maxOccurs=\"4\"/></xs:sequence>"),
                                          null,
                                          EXsdVersion.V11)
                                .verdict ());
  }

  @Test
  public void testLargeBoundsFallBackToParticles ()
  {
    // Bounds beyond what the automata unroll: the particles are compared
    final String sBase = "<xs:sequence><xs:element name=\"a\" type=\"xs:string\" maxOccurs=\"500\"/></xs:sequence>";
    assertEquals (EVerdict.VALID,
                  XsdTestSupport.compile (_schema (sBase,
                                                   "<xs:sequence><xs:element name=\"a\" type=\"xs:string\" maxOccurs=\"400\"/></xs:sequence>"),
                                          null,
                                          EXsdVersion.V11)
                                .verdict ());
    assertEquals (EVerdict.INVALID,
                  XsdTestSupport.compile (_schema (sBase,
                                                   "<xs:sequence><xs:element name=\"a\" type=\"xs:string\" maxOccurs=\"600\"/></xs:sequence>"),
                                          null,
                                          EXsdVersion.V11)
                                .verdict ());
  }

  @Test
  public void testWildcardTakesWhatTheModelLeaves ()
  {
    // The derived model names an element the base takes with a lax wildcard
    final String sBase = "<xs:sequence><xs:any processContents=\"lax\" maxOccurs=\"unbounded\"/></xs:sequence>";
    assertEquals (EVerdict.VALID,
                  XsdTestSupport.compile (_schema (sBase, "<xs:sequence>" + EL_A + EL_B + "</xs:sequence>"),
                                          null,
                                          EXsdVersion.V11)
                                .verdict ());
    // A skip wildcard does not restrict a lax one
    assertEquals (EVerdict.INVALID,
                  XsdTestSupport.compile (_schema (sBase,
                                                   "<xs:sequence><xs:any processContents=\"skip\" maxOccurs=\"unbounded\"/></xs:sequence>"),
                                          null,
                                          EXsdVersion.V11)
                                .verdict ());
  }
}
