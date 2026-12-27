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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.ICommonsMap;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xsd.XsdTestSupport.Compiled;
import com.helger.phoxtrot.xsd.XsdTestSupport.EVerdict;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.PropertyChecker;

/**
 * The validation cache of simple types ({@link XsdSimpleType.ValidationCache}, go-xslt
 * <code>cacheSimpleTypes</code> and <code>allValid</code>): a type whose chain accepts every string
 * skips the validation, the cached primitive and whiteSpace replace the walk up the chain, the
 * bounding facets are cast once, and a union member whose primitive refuses a lexical is skipped
 * without validating it. The differential properties compare every verdict with the one of the same
 * type in a second compilation of the schema whose caches are removed, which takes the general path.
 *
 * @author Philip Helger
 */
public final class XsdValidationCachePropertyTest
{
  /** Built-in bases of the generated chains: the string family and others. */
  private static final String [] BASES = { "string",
                                           "normalizedString",
                                           "token",
                                           "anySimpleType",
                                           "language",
                                           "NMTOKEN",
                                           "Name",
                                           "ID",
                                           "anyURI",
                                           "QName",
                                           "decimal",
                                           "int",
                                           "date",
                                           "boolean" };
  /** The facets of one restriction step; a combination the base does not allow gives no schema. */
  private static final String [] FACETS = { "",
                                            "",
                                            "<xs:whiteSpace value=\"collapse\"/>",
                                            "<xs:whiteSpace value=\"replace\"/>",
                                            "<xs:maxLength value=\"3\"/>",
                                            "<xs:pattern value=\"[a-z0-9 ]*\"/>",
                                            "<xs:enumeration value=\"a\"/><xs:enumeration value=\"1\"/>",
                                            "<xs:assertion test=\"string-length(string($value)) lt 4\"/>",
                                            "<xs:explicitTimezone value=\"required\"/>",
                                            "<xs:minInclusive value=\" 1 \"/>",
                                            "<xs:maxExclusive value=\"5\"/>",
                                            "<xs:minExclusive value=\"2000-01-01\"/>" };
  /** The characters of the generated values: XML white space, other white space, markup. */
  private static final String VALUE_CHARS = "a1 \t\n\r-:.Z\u00A0\u00E9&";

  /** The member types of the generated unions: built-ins and restrictions with facets. */
  private static final String [] MEMBERS = { "xs:int",
                                             "xs:decimal",
                                             "xs:double",
                                             "xs:boolean",
                                             "xs:date",
                                             "xs:NCName",
                                             "xs:token",
                                             "xs:hexBinary",
                                             "small",
                                             "early",
                                             "letters",
                                             "nums" };
  /** The characters of the generated union values. */
  private static final String UNION_VALUE_CHARS = "a1 5-.0eEINF+Z:";

  /**
   * @return The schema with the union type <code>u</code> of the given members, and the restrictions
   *         among them.
   */
  @NonNull
  private static String _unionSchema (@NonNull final List <Integer> aMembers)
  {
    final StringBuilder aSB = new StringBuilder (XsdPropertyTestHelper.SCHEMA_START);
    aSB.append ("<xs:simpleType name=\"small\"><xs:restriction base=\"xs:integer\"><xs:minInclusive value=\" -3 \"/>")
       .append ("<xs:maxExclusive value=\"50\"/></xs:restriction></xs:simpleType>")
       .append ("<xs:simpleType name=\"early\"><xs:restriction base=\"xs:date\"><xs:maxInclusive value=\"2000-01-01Z\"/>")
       .append ("</xs:restriction></xs:simpleType>")
       .append ("<xs:simpleType name=\"letters\"><xs:restriction base=\"xs:string\"><xs:pattern value=\"[a-z]+\"/>")
       .append ("</xs:restriction></xs:simpleType>")
       .append ("<xs:simpleType name=\"nums\"><xs:list itemType=\"xs:int\"/></xs:simpleType>")
       .append ("<xs:simpleType name=\"u\"><xs:union memberTypes=\"");
    for (int i = 0; i < aMembers.size (); i++)
      aSB.append (i == 0 ? "" : " ").append (MEMBERS[aMembers.get (i).intValue ()]);
    return aSB.append ("\"/></xs:simpleType>").append (XsdPropertyTestHelper.SCHEMA_END).toString ();
  }

  /**
   * @return The schema with the simple types <code>t0</code> to <code>t(n-1)</code>, each restricting
   *         the one before, <code>t0</code> the built-in base.
   */
  @NonNull
  private static String _chainSchema (@NonNull final String sBase, @NonNull final List <Integer> aFacets)
  {
    final StringBuilder aSB = new StringBuilder (XsdPropertyTestHelper.SCHEMA_START);
    for (int i = 0; i < aFacets.size (); i++)
    {
      aSB.append ("<xs:simpleType name=\"t")
         .append (i)
         .append ("\"><xs:restriction base=\"")
         .append (i == 0 ? "xs:" + sBase : "t" + (i - 1))
         .append ("\">")
         .append (FACETS[aFacets.get (i).intValue ()])
         .append ("</xs:restriction></xs:simpleType>");
    }
    return aSB.append (XsdPropertyTestHelper.SCHEMA_END).toString ();
  }

  /**
   * @return The error code of validating the raw value, <code>""</code> if it is valid.
   */
  @NonNull
  private static String _verdict (@NonNull final XsdSimpleType aType,
                                  @NonNull final String sRaw,
                                  @NonNull final EXsdVersion eVersion)
  {
    try
    {
      XsdSimpleTypeValidator.validateIn (aType, sRaw, null, eVersion);
      return "";
    }
    catch (final XsdInvalidException ex)
    {
      return ex.getError ().code ();
    }
  }

  /** Remove the cache of every simple type of the schema, so that validation takes the general path. */
  private static void _clearCaches (@NonNull final XsdSchema aSchema)
  {
    for (final IXsdType aType : aSchema.m_aTypes.values ())
      if (aType instanceof final XsdSimpleType aST)
        aST.m_aValidationCache = null;
  }

  /**
   * Differential property: a chain of one to three restrictions of a built-in type, each step with
   * no facet, a whiteSpace facet or a constraining facet (or an assertion under 1.1), gives every
   * value the same verdict with the cache (the fast path for a chain that accepts every string, the
   * cached primitive and whiteSpace otherwise) as without it.
   */
  @Test
  public void testCacheMatchesGeneralPath ()
  {
    final ICommonsMap <String, XsdSchema> aSchemas = new CommonsHashMap <> ();
    final ICommonsMap <String, XsdSchema> aGeneral = new CommonsHashMap <> ();
    final AtomicInteger aAccepting = new AtomicInteger ();
    final AtomicInteger aOthers = new AtomicInteger ();
    new PropertyChecker ().setTries (3000)
                          .forAll (Generators.of (BASES),
                                   Generators.lists (Generators.ints (0, FACETS.length - 1), 1, 3),
                                   Generators.booleans (),
                                   Generators.strings (VALUE_CHARS, 0, 6),
                                   (sBase, aFacets, aV11, sRaw) -> {
                                     final EXsdVersion eVersion = aV11.booleanValue () ? EXsdVersion.V11
                                                                                       : EXsdVersion.V10;
                                     final String sSchema = _chainSchema (sBase, aFacets);
                                     final String sKey = eVersion.getID () + sSchema;
                                     if (!aSchemas.containsKey (sKey))
                                     {
                                       final Compiled aCompiled = XsdTestSupport.compile (sSchema, null, eVersion);
                                       final boolean bValid = aCompiled.verdict () == EVerdict.VALID;
                                       aSchemas.put (sKey, bValid ? aCompiled.schema () : null);
                                       if (bValid)
                                       {
                                         // The same schema once more, its caches removed
                                         final XsdSchema aPlain = XsdTestSupport.compile (sSchema, null, eVersion).schema ();
                                         _clearCaches (aPlain);
                                         aGeneral.put (sKey, aPlain);
                                       }
                                     }
                                     final XsdSchema aSchema = aSchemas.get (sKey);
                                     if (aSchema == null)
                                       return;
                                     final XsdName aName = new XsdName ("", "t" + (aFacets.size () - 1));
                                     final XsdSimpleType aCached = (XsdSimpleType) aSchema.m_aTypes.get (aName);
                                     final XsdSimpleType aPlain = (XsdSimpleType) aGeneral.get (sKey).m_aTypes.get (aName);
                                     assertNotNull (sSchema, aCached.m_aValidationCache);
                                     final String sExpected = _verdict (aPlain, sRaw, eVersion);
                                     if (aCached.m_aValidationCache.acceptsEveryString ())
                                     {
                                       aAccepting.incrementAndGet ();
                                       assertEquals (sSchema + " '" + sRaw + "'", "", sExpected);
                                     }
                                     else
                                       aOthers.incrementAndGet ();
                                     assertEquals (sSchema + " '" + sRaw + "' " + eVersion.getID (),
                                                   sExpected,
                                                   _verdict (aCached, sRaw, eVersion));
                                   });
    assertTrue ("no chain accepted every string", aAccepting.get () > 0);
    assertTrue ("every chain accepted every string", aOthers.get () > 0);
  }

  /**
   * The types that accept every string are the facet-free restrictions of the string family over
   * bases that are the same (whiteSpace facets allowed); a constraining facet, an assertion, a list,
   * a union or another primitive at any step excludes a type. A value of an ID-like type (an atomic
   * ID, IDREF or ENTITY, a list or a union) may carry an ID.
   */
  @Test
  public void testAcceptsEveryString ()
  {
    final String sSchema = """
<xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:t" xmlns:t="urn:t">
  <xs:simpleType name="plain"><xs:restriction base="xs:string"/></xs:simpleType>
  <xs:simpleType name="plain2"><xs:restriction base="t:plain"/></xs:simpleType>
  <xs:simpleType name="tok"><xs:restriction base="xs:token"/></xs:simpleType>
  <xs:simpleType name="norm"><xs:restriction base="xs:normalizedString"><xs:whiteSpace value="collapse"/></xs:restriction></xs:simpleType>
  <xs:simpleType name="bounded"><xs:restriction base="xs:string"><xs:maxLength value="3"/></xs:restriction></xs:simpleType>
  <xs:simpleType name="bounded2"><xs:restriction base="t:bounded"/></xs:simpleType>
  <xs:simpleType name="pat"><xs:restriction base="xs:token"><xs:pattern value="[a-z]+"/></xs:restriction></xs:simpleType>
  <xs:simpleType name="enum"><xs:restriction base="xs:string"><xs:enumeration value="a"/></xs:restriction></xs:simpleType>
  <xs:simpleType name="nmtok"><xs:restriction base="xs:NMTOKEN"/></xs:simpleType>
  <xs:simpleType name="id"><xs:restriction base="xs:ID"/></xs:simpleType>
  <xs:simpleType name="uri"><xs:restriction base="xs:anyURI"/></xs:simpleType>
  <xs:simpleType name="num"><xs:restriction base="xs:decimal"/></xs:simpleType>
  <xs:simpleType name="lst"><xs:list itemType="xs:string"/></xs:simpleType>
  <xs:simpleType name="uni"><xs:union memberTypes="xs:string xs:int"/></xs:simpleType>
  <xs:element name="e" type="xs:string"/>
</xs:schema>""";
    final String sAsserted = """
<xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:a" xmlns:a="urn:a">
  <xs:simpleType name="ass"><xs:restriction base="xs:string"><xs:assertion test="string-length($value) lt 3"/></xs:restriction></xs:simpleType>
  <xs:simpleType name="ass2"><xs:restriction base="a:ass"/></xs:simpleType>
  <xs:simpleType name="free"><xs:restriction base="xs:string"/></xs:simpleType>
</xs:schema>""";
    final ICommonsMap <String, Boolean> aExpected = new CommonsHashMap <> ();
    for (final String s : new String [] { "plain", "plain2", "tok", "norm", "free" })
      aExpected.put (s, Boolean.TRUE);
    for (final String s : new String [] { "bounded",
                                          "bounded2",
                                          "pat",
                                          "enum",
                                          "nmtok",
                                          "id",
                                          "uri",
                                          "num",
                                          "lst",
                                          "uni",
                                          "ass",
                                          "ass2" })
      aExpected.put (s, Boolean.FALSE);
    final ICommonsMap <String, Boolean> aIDLike = new CommonsHashMap <> ();
    aIDLike.put ("plain", Boolean.FALSE);
    aIDLike.put ("num", Boolean.FALSE);
    aIDLike.put ("id", Boolean.TRUE);
    aIDLike.put ("lst", Boolean.TRUE);
    aIDLike.put ("uni", Boolean.TRUE);
    int nSeen = 0;
    for (final EXsdVersion eVersion : new EXsdVersion [] { EXsdVersion.V10, EXsdVersion.V11, null })
    {
      // null: the assertions under 1.1
      final Compiled aCompiled = eVersion == null ? XsdTestSupport.compile (sAsserted, null, EXsdVersion.V11)
                                                  : XsdTestSupport.compile (sSchema, null, eVersion);
      assertEquals (aCompiled.message (), EVerdict.VALID, aCompiled.verdict ());
      for (final var aEntry : aCompiled.schema ().m_aTypes.entrySet ())
      {
        if (!(aEntry.getValue () instanceof final XsdSimpleType aST) ||
            XsdConstants.NS_XS.equals (aEntry.getKey ().space ()))
          continue;
        final String sLocal = aEntry.getKey ().local ();
        final String sMsg = eVersion + " " + sLocal;
        assertNotNull (sMsg, aST.m_aValidationCache);
        assertEquals (sMsg, aExpected.get (sLocal), Boolean.valueOf (aST.m_aValidationCache.acceptsEveryString ()));
        if (aIDLike.containsKey (sLocal))
          assertEquals (sMsg, aIDLike.get (sLocal), Boolean.valueOf (aST.m_aValidationCache.idLike ()));
        nSeen++;
      }
      // The built-in reference of a declaration has a cache too
      final XsdElementDecl aDecl = aCompiled.schema ().m_aElements.get (new XsdName ("urn:t", "e"));
      if (aDecl != null)
      {
        final XsdSimpleType aST = (XsdSimpleType) aDecl.m_aType;
        assertNotNull (aST.m_aValidationCache);
        assertTrue (aST.m_aValidationCache.acceptsEveryString ());
      }
    }
    assertEquals (14 + 14 + 3, nSeen);
  }

  /**
   * Differential property: a union of two or three members (built-ins, bounded restrictions, a
   * pattern restriction and a list) gives every value the same verdict and the same accepting member
   * ({@link XsdTypeDefinition#acceptingMember}) with the caches (members refused by their primitive
   * skipped without an exception, bounds cast once) as without them, where every member is validated
   * and a refusal is an exception.
   */
  @Test
  public void testUnionMembersMatchGeneralPath ()
  {
    final ICommonsMap <String, XsdSchema []> aSchemas = new CommonsHashMap <> ();
    final AtomicInteger aRefused = new AtomicInteger ();
    final XsdName aName = new XsdName ("", "u");
    new PropertyChecker ().setTries (3000)
                          .forAll (Generators.lists (Generators.ints (0, MEMBERS.length - 1), 2, 3),
                                   Generators.booleans (),
                                   Generators.strings (UNION_VALUE_CHARS, 0, 8),
                                   (aMembers, aV11, sRaw) -> {
                                     final EXsdVersion eVersion = aV11.booleanValue () ? EXsdVersion.V11
                                                                                       : EXsdVersion.V10;
                                     final String sSchema = _unionSchema (aMembers);
                                     final XsdSchema [] aPair = aSchemas.computeIfAbsent (eVersion.getID () + sSchema, k -> {
                                       final Compiled aCompiled = XsdTestSupport.compile (sSchema, null, eVersion);
                                       assertEquals (aCompiled.message (), EVerdict.VALID, aCompiled.verdict ());
                                       final XsdSchema aPlain = XsdTestSupport.compile (sSchema, null, eVersion).schema ();
                                       _clearCaches (aPlain);
                                       return new XsdSchema [] { aCompiled.schema (), aPlain };
                                     });
                                     final XsdSimpleType aCached = (XsdSimpleType) aPair[0].m_aTypes.get (aName);
                                     final XsdSimpleType aPlain = (XsdSimpleType) aPair[1].m_aTypes.get (aName);
                                     final String sMsg = sSchema + " '" + sRaw + "' " + eVersion.getID ();
                                     assertEquals (sMsg, _verdict (aPlain, sRaw, eVersion), _verdict (aCached, sRaw, eVersion));
                                     final XsdSimpleType aMemberCached = XsdTypeDefinition.acceptingMember (aCached,
                                                                                                           sRaw,
                                                                                                           null,
                                                                                                           eVersion);
                                     final XsdSimpleType aMemberPlain = XsdTypeDefinition.acceptingMember (aPlain,
                                                                                                          sRaw,
                                                                                                          null,
                                                                                                          eVersion);
                                     assertEquals (sMsg,
                                                   aMemberPlain == null ? null : aMemberPlain.m_aName,
                                                   aMemberCached == null ? null : aMemberCached.m_aName);
                                     for (final XsdSimpleType aMember : aCached.m_aMembers)
                                       if (XsdSimpleTypeValidator.isLexicallyRefused (aMember, sRaw, eVersion))
                                       {
                                         // A refusal without an exception is always a refusal
                                         aRefused.incrementAndGet ();
                                         assertTrue (sMsg, _verdict (aMember, sRaw, eVersion).length () > 0);
                                       }
                                   });
    assertTrue ("no member refused a value by its primitive", aRefused.get () > 0);
  }
}
