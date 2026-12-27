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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xsd.XsdTestSupport.Compiled;
import com.helger.phoxtrot.xsd.XsdTestSupport.DocCheck;
import com.helger.phoxtrot.xsd.XsdTestSupport.EVerdict;

/**
 * Schemas of several documents, each written as its file names and bodies
 * ("@" before the name: a document without a target namespace, "u:" a
 * document with the target namespace u, otherwise t), the first one being the
 * schema. Ported from go-xslt (Tim Riep, Apache License 2.0)
 * <code>internal/xsd/multidoc_test.go</code> (<code>TestSchemaDocumentSets</code>)
 * of v0.5.2.
 *
 * @author Philip Helger
 */
public final class XsdSchemaDocumentSetsTest
{
  private static final int VER_BOTH = XsdTestSupport.VER_BOTH;

  private static final String INCLUDE = "<xs:include schemaLocation=\"b.xsd\"/>";
  private static final String RESTRICT = "<xs:simpleType name=\"s\"><xs:restriction base=\"s\"><xs:maxLength value=\"3\"/></xs:restriction></xs:simpleType>";
  private static final String REDEF_S = "<xs:redefine schemaLocation=\"b.xsd\">" + RESTRICT + "</xs:redefine>";
  private static final String S = "<xs:simpleType name=\"s\"><xs:restriction base=\"xs:string\"/></xs:simpleType>";
  private static final String KEYS = "<xs:element name=\"r\"><xs:complexType><xs:sequence><xs:element name=\"a\" maxOccurs=\"9\"><xs:complexType><xs:attribute name=\"k\"/><xs:attribute name=\"f\"/></xs:complexType></xs:element></xs:sequence></xs:complexType>" +
                                     "<xs:key name=\"k\"><xs:selector xpath=\"a\"/><xs:field xpath=\"@k\"/></xs:key><xs:keyref name=\"f\" refer=\"k\"><xs:selector xpath=\"a\"/><xs:field xpath=\"@f\"/></xs:keyref></xs:element>";
  private static final String SIMPLE = "<xs:complexType name=\"c1\"><xs:simpleContent><xs:extension base=\"xs:string\"/></xs:simpleContent></xs:complexType>";
  private static final String EXTENDED = "<xs:complexType name=\"c2\"><xs:complexContent><xs:extension base=\"c1\"><xs:sequence><xs:element name=\"a\"/></xs:sequence></xs:extension></xs:complexContent></xs:complexType>";
  private static final String GROUPS = "<xs:attributeGroup name=\"ga\"><xs:attribute name=\"p\"/></xs:attributeGroup><xs:attributeGroup name=\"gb\"><xs:attribute name=\"q\"/><xs:attributeGroup ref=\"ga\"/></xs:attributeGroup><xs:element name=\"r\"><xs:complexType><xs:attributeGroup ref=\"gb\"/></xs:complexType></xs:element>";

  /**
   * A case.
   *
   * @param name
   *        The case name.
   * @param ver
   *        The version selector.
   * @param files
   *        File names and bodies, alternating.
   * @param valid
   *        The expected schema verdict.
   * @param docs
   *        Instance checks against the compiled schema.
   */
  private record SetCase (String name, int ver, String [] files, boolean valid, DocCheck... docs)
  {}

  private static String [] _files (final String... aFiles)
  {
    return aFiles;
  }

  private static final SetCase [] CASES = {
    // Chameleon pre-processing (Structures 1.1 §F.1) is for every reference.
    new SetCase ("chameleon-keyref",
                 VER_BOTH,
                 _files ("a.xsd", INCLUDE, "@b.xsd", KEYS),
                 true,
                 new DocCheck ("<t:r xmlns:t=\"t\"><a k=\"1\"/><a k=\"2\" f=\"1\"/></t:r>", true),
                 new DocCheck ("<t:r xmlns:t=\"t\"><a k=\"1\"/><a k=\"2\" f=\"3\"/></t:r>", false)),
    new SetCase ("chameleon-substitution-group",
                 VER_BOTH,
                 _files ("a.xsd",
                         INCLUDE,
                         "@b.xsd",
                         "<xs:element name=\"h\"/><xs:element name=\"m\" substitutionGroup=\"h\"/><xs:element name=\"r\"><xs:complexType><xs:sequence><xs:element ref=\"h\"/></xs:sequence></xs:complexType></xs:element>"),
                 true,
                 new DocCheck ("<t:r xmlns:t=\"t\"><t:m/></t:r>", true),
                 new DocCheck ("<t:r xmlns:t=\"t\"><m/></t:r>", false)),
    new SetCase ("chameleon-in-two-namespaces",
                 VER_BOTH,
                 _files ("a.xsd",
                         "<xs:import namespace=\"u\" schemaLocation=\"u.xsd\"/>" +
                                  INCLUDE +
                                  "<xs:element name=\"r\"><xs:complexType><xs:sequence><xs:element ref=\"e\"/><xs:element ref=\"u:e\"/></xs:sequence></xs:complexType></xs:element>",
                         "@b.xsd",
                         "<xs:element name=\"e\" type=\"s\"/><xs:simpleType name=\"s\"><xs:restriction base=\"xs:int\"/></xs:simpleType>",
                         "u:u.xsd",
                         INCLUDE),
                 true,
                 new DocCheck ("<r xmlns=\"t\"><e>1</e><e xmlns=\"u\">2</e></r>", true),
                 new DocCheck ("<r xmlns=\"t\"><e>1</e><e xmlns=\"u\">x</e></r>", false)),

    // Every reference to a redefined type is to the redefined one (§4.2.4),
    // the literals checked against it included.
    new SetCase ("redefined-default", VER_BOTH, _files ("a.xsd", REDEF_S, "b.xsd", S + "<xs:element name=\"e\" type=\"s\" default=\"abcd\"/>"), false),
    new SetCase ("redefined-default-ok", VER_BOTH, _files ("a.xsd", REDEF_S, "b.xsd", S + "<xs:element name=\"e\" type=\"s\" default=\"abc\"/>"), true),
    new SetCase ("redefined-enumeration",
                 VER_BOTH,
                 _files ("a.xsd",
                         REDEF_S,
                         "b.xsd",
                         S + "<xs:simpleType name=\"d\"><xs:restriction base=\"s\"><xs:enumeration value=\"abcd\"/></xs:restriction></xs:simpleType>"),
                 false),
    new SetCase ("redefined-attribute-group",
                 VER_BOTH,
                 _files ("a.xsd",
                         "<xs:redefine schemaLocation=\"b.xsd\"><xs:attributeGroup name=\"ga\"><xs:attributeGroup ref=\"ga\"/><xs:attribute name=\"w\"/></xs:attributeGroup></xs:redefine>",
                         "b.xsd",
                         GROUPS),
                 true,
                 new DocCheck ("<r xmlns=\"t\" p=\"1\" q=\"1\" w=\"1\"/>", true),
                 new DocCheck ("<r xmlns=\"t\" p=\"1\" q=\"1\" x=\"1\"/>", false)),
    // The type that is redefined has to be correct as well.
    new SetCase ("redefined-type-incorrect",
                 VER_BOTH,
                 _files ("a.xsd",
                         "<xs:redefine schemaLocation=\"b.xsd\"><xs:complexType name=\"c2\"><xs:complexContent><xs:extension base=\"c2\"><xs:attribute name=\"w\"/></xs:extension></xs:complexContent></xs:complexType></xs:redefine>" +
                                  SIMPLE,
                         "b.xsd",
                         EXTENDED),
                 false),
    // The base of an anonymous type stands in a later document.
    new SetCase ("inline-base-later",
                 VER_BOTH,
                 _files ("a.xsd",
                         INCLUDE +
                                  "<xs:simpleType name=\"d\"><xs:union><xs:simpleType><xs:restriction base=\"z\"><xs:enumeration value=\"GG\"/></xs:restriction></xs:simpleType></xs:union></xs:simpleType>",
                         "b.xsd",
                         "<xs:simpleType name=\"z\"><xs:union memberTypes=\"xs:int xs:hexBinary\"/></xs:simpleType>"),
                 false) };

  @Rule
  public final TemporaryFolder m_aTmp = new TemporaryFolder ();

  @Test
  public void testSchemaDocumentSets () throws IOException
  {
    final ICommonsList <String> aWrong = new CommonsArrayList <> ();
    for (final SetCase aCase : CASES)
    {
      final Path aDir = m_aTmp.newFolder (aCase.name ()).toPath ();
      String sMain = null;
      for (int i = 0; i < aCase.files ().length; i += 2)
      {
        String sName = aCase.files ()[i];
        String sNamespace = "t";
        if (sName.startsWith ("@"))
        {
          sName = sName.substring (1);
          sNamespace = "";
        }
        else
        {
          final int nColon = sName.indexOf (':');
          if (nColon >= 0)
          {
            sNamespace = sName.substring (0, nColon);
            sName = sName.substring (nColon + 1);
          }
        }
        String sHead = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns:u=\"u\">";
        if (!sNamespace.isEmpty ())
          sHead = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns:u=\"u\" xmlns=\"" +
                  sNamespace +
                  "\" targetNamespace=\"" +
                  sNamespace +
                  "\">";
        final String sText = sHead + aCase.files ()[i + 1] + "</xs:schema>";
        if (i == 0)
          sMain = sText;
        Files.writeString (aDir.resolve (sName), sText, StandardCharsets.UTF_8);
      }
      for (final EXsdVersion eVersion : XsdTestSupport.versionsOf (aCase.ver ()))
      {
        final String sLabel = aCase.name () + "/" + eVersion.getID ();
        final Compiled aCompiled = XsdTestSupport.compile (sMain, aDir, eVersion);
        if (aCompiled.verdict () == EVerdict.UNSUPPORTED || (aCompiled.verdict () == EVerdict.VALID) != aCase.valid ())
        {
          aWrong.add (sLabel + ": schema " + aCompiled.verdict () + ", want valid=" + aCase.valid () + " (" + aCompiled.message () + ")");
          continue;
        }
        if (aCompiled.schema () != null)
          for (final DocCheck aDoc : aCase.docs ())
          {
            final EVerdict eDoc = XsdTestSupport.validate (aCompiled.schema (), aDoc.instance ());
            if (eDoc == EVerdict.UNSUPPORTED || (eDoc == EVerdict.VALID) != aDoc.valid ())
              aWrong.add (sLabel + ": " + aDoc.instance () + " " + eDoc + ", want valid=" + aDoc.valid ());
          }
      }
    }
    assertTrue (String.join ("\n", aWrong), aWrong.isEmpty ());
  }
}
