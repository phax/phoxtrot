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
package com.helger.phoxtrot.xslt.spec;

import static com.helger.phoxtrot.xslt.spec.UsePackageSpecTest.PKA_NS;
import static com.helger.phoxtrot.xslt.spec.UsePackageSpecTest.pkAMain;
import static com.helger.phoxtrot.xslt.spec.UsePackageSpecTest.pkAPkg;
import static com.helger.phoxtrot.xslt.spec.UsePackageSpecTest.pkAWant;
import static com.helger.phoxtrot.xslt.spec.UsePackageSpecTest.pkAWantErr;
import static com.helger.phoxtrot.xslt.spec.UsePackageSpecTest.pkgs;

import org.jspecify.annotations.NonNull;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Package cases ported from go-xslt v0.5.3 (Apache 2.0):
 * <code>TestInsPrivateHomonyms</code> (<code>internal/xslt/ins_rest_test.go</code>),
 * the case "components of one name in two packages" of
 * <code>TestCorePackageComponents</code>
 * (<code>internal/xslt/covcore_packages_test.go</code>) and rows of
 * <code>TestInsPackageVersions</code>, <code>TestInsExpose</code>,
 * <code>TestInsAccept</code> and <code>TestInsOverride</code>
 * (<code>internal/xslt/ins_package_test.go</code>), checked against XSLT 3.0
 * section 3.5.
 *
 * @author Philip Helger
 */
public final class PackageComponentsSpecTest
{
  /** The library of the override rows of go-xslt's TestInsOverride. */
  private static final String OVERRIDE_LIB = pkAPkg ("urn:p", "", """
      <xsl:function name="l:f" as="xs:string" visibility="public"><xsl:param name="x" as="xs:integer"/><xsl:sequence select="'f'"/></xsl:function>
      <xsl:function name="l:any" visibility="public"><xsl:param name="x"/><xsl:sequence select="'any'"/></xsl:function>
      <xsl:template name="l:t" visibility="public" as="xs:string">
        <xsl:context-item as="node()" use="optional"/>
        <xsl:param name="a" as="xs:string?" select="'a'"/>
        <xsl:param name="tun" tunnel="yes" as="xs:string" select="'t'"/>
        <xsl:sequence select="$a || $tun"/>
      </xsl:template>
      <xsl:template name="l:abs" visibility="abstract"/>
      <xsl:variable name="l:v" visibility="public" as="xs:integer" select="1"/>
      <xsl:param name="l:p" as="xs:integer" select="1"/>
      <xsl:variable name="l:any-v" visibility="public" select="1"/>
      <xsl:mode name="l:m" visibility="public"/>
      <xsl:mode name="l:n" visibility="final"/>
      <xsl:template match="*" mode="l:m">m</xsl:template>
      <xsl:attribute-set name="l:st" visibility="public" streamable="yes"><xsl:attribute name="a" select="1"/></xsl:attribute-set>""");

  /** The overriding abstract template every override row needs. */
  private static final String ABS = "<xsl:template name=\"l:abs\">A</xsl:template>";

  /** The template rule of the override rows. */
  private static final String RUN = "<xsl:template match=\"/\"><xsl:value-of select=\"l:f(1), l:any(1), $l:v, $l:p\"/>," +
                                    "<xsl:call-template name=\"l:t\"/>,<xsl:call-template name=\"l:abs\"/>," +
                                    "<xsl:apply-templates select=\"r\" mode=\"l:m\"/></xsl:template>";

  @Rule
  public final TemporaryFolder m_aTempDir = new TemporaryFolder ();

  @NonNull
  private static String _override (@NonNull final String sDecls)
  {
    return pkAMain ("<xsl:use-package name=\"urn:p\"><xsl:override>" + ABS + sDecls + "</xsl:override></xsl:use-package>" + RUN);
  }

  /**
   * A private variable, function or named template of one used package never
   * answers a reference meant for the public one of another, whatever the
   * order of the xsl:use-package elements, and the package's own code goes on
   * seeing its own (XSLT 3.0 section 3.5.3.2).
   */
  @Test
  public void testPrivateHomonymsOfTwoPackages ()
  {
    final String sNames = " xmlns:n=\"urn:n\"";
    final String sReads = "<xsl:function name=\"n:%\" visibility=\"public\"" +
                          sNames +
                          "><xsl:value-of select=\"$n:v, n:f()\"/><xsl:call-template name=\"n:t\"/></xsl:function>";
    final String sP = pkAPkg ("urn:p", "1", _homonyms ("public", "p", sNames) + sReads.replace ("%", "readp"));
    final String sQ = pkAPkg ("urn:q", "1", _homonyms ("private", "q", sNames) + sReads.replace ("%", "readq"));
    final String sUse = "<xsl:template match=\"/\"" +
                        sNames +
                        "><xsl:value-of select=\"$n:v, n:f()\"/><xsl:call-template name=\"n:t\"/>" +
                        "<xsl:value-of select=\"'', n:readp(), n:readq()\"/></xsl:template>";
    pkAWant (m_aTempDir,
             "private first",
             pkAMain ("<xsl:use-package name=\"urn:q\"/><xsl:use-package name=\"urn:p\"/>" + sUse),
             pkgs (sP, sQ),
             "p pp p ppq qq");
    pkAWant (m_aTempDir,
             "private last",
             pkAMain ("<xsl:use-package name=\"urn:p\"/><xsl:use-package name=\"urn:q\"/>" + sUse),
             pkgs (sP, sQ),
             "p pp p ppq qq");
  }

  @NonNull
  private static String _homonyms (@NonNull final String sVis, @NonNull final String sValue, @NonNull final String sNames)
  {
    return "<xsl:variable name=\"n:v\" visibility=\"" +
           sVis +
           "\" select=\"'" +
           sValue +
           "'\"" +
           sNames +
           "/><xsl:function name=\"n:f\" visibility=\"" +
           sVis +
           "\"" +
           sNames +
           ">" +
           sValue +
           "</xsl:function><xsl:template name=\"n:t\" visibility=\"" +
           sVis +
           "\"" +
           sNames +
           ">" +
           sValue +
           "</xsl:template>";
  }

  /**
   * A private variable, function or named template of a used package is no
   * conflict with a declaration of the same name in the using package: each
   * package sees its own (XSLT 3.0 section 3.5.3), and a local variable hides
   * both.
   */
  @Test
  public void testComponentsOfOneNameInTwoPackages ()
  {
    final String sLib = pkAPkg ("urn:pkA:lib", "", """
        <xsl:variable name="l:p" select="'lib'"/><xsl:function name="l:g"><xsl:sequence select="'libg'"/></xsl:function><xsl:template name="l:t">libt</xsl:template>
        <xsl:function name="l:f" visibility="public"><xsl:param name="a"/><xsl:sequence select="$l:p, l:g(), $a"/></xsl:function>
        <xsl:function name="l:local" visibility="public"><xsl:param name="l:p"/><xsl:sequence select="$l:p, (for $l:p in 1 to 2 return $l:p)"/></xsl:function>
        <xsl:template name="l:call" visibility="public"><xsl:call-template name="l:t"/></xsl:template>""");
    pkAWant (m_aTempDir,
             "components of one name in two packages",
             pkAMain ("<xsl:use-package name=\"urn:pkA:lib\"/><xsl:variable name=\"l:p\" select=\"'main'\"/>" +
                      "<xsl:function name=\"l:g\"><xsl:sequence select=\"'maing'\"/></xsl:function><xsl:template name=\"l:t\">maint</xsl:template>" +
                      "<xsl:template match=\"/\"><xsl:value-of select=\"$l:p, l:g(), l:f(0), l:local(7)\"/>," +
                      "<xsl:call-template name=\"l:t\"/>,<xsl:call-template name=\"l:call\"/></xsl:template>"),
             pkgs (sLib),
             "main maing lib libg 0 7 1 2,maint,libt");
  }

  /**
   * The NamePart of a package version is one NCName, so 1-alpha-2 is a version
   * with the portions 1 and alpha-2 (XSLT 3.0 section 3.5.1, note); "1-" is
   * none.
   */
  @Test
  public void testPackageVersionWithHyphenInName ()
  {
    final String sLib = pkAPkg ("urn:p", "1-alpha-2", "<xsl:variable name=\"l:v\" visibility=\"public\" select=\"'1-alpha-2'\"/>");
    pkAWant (m_aTempDir,
             "1-alpha-2",
             pkAMain ("<xsl:use-package name=\"urn:p\" package-version=\"1-alpha-2\"/><xsl:template match=\"/\"><xsl:value-of select=\"$l:v\"/></xsl:template>"),
             pkgs (sLib),
             "1-alpha-2");
    pkAWantErr (m_aTempDir,
                "1-",
                pkAMain ("<xsl:use-package name=\"urn:p\" package-version=\"1-\"/><xsl:template match=\"/\"/>"),
                pkgs (sLib),
                "XTSE0020");
  }

  /**
   * xsl:expose in an xsl:stylesheet with an effective version above 3.0 is
   * ignored with its content under forwards compatible behaviour (XSLT 3.0
   * section 3.10); at version 3.0 it is XTSE0010.
   */
  @Test
  public void testExposeInStylesheetOfLaterVersion ()
  {
    pkAWant (m_aTempDir,
             "in a stylesheet of a later version",
             "<xsl:stylesheet version=\"4.0\" " +
                                                   PKA_NS +
                                                   "><xsl:output method=\"text\"/>" +
                                                   "<xsl:expose component=\"function\" names=\"f\" visibility=\"public\"/>" +
                                                   "<xsl:expose component=\"template mode\" names=\"a* b\" visibility=\"public\"/>" +
                                                   "<xsl:template match=\"/\">ok</xsl:template></xsl:stylesheet>",
             pkgs (),
             "ok");
    pkAWantErr (m_aTempDir,
                "in a stylesheet",
                pkAMain ("<xsl:expose component=\"mode\" names=\"*\" visibility=\"public\"/>"),
                pkgs (),
                "XTSE0010");
  }

  /**
   * xsl:accept with component="*" needs wildcard names (XTSE3032), and a name
   * that selects a private component is XTSE3040: the table of XSLT 3.0
   * section 3.5.3.2 permits no visibility for a private component.
   */
  @Test
  public void testAcceptErrors ()
  {
    final String sLib = pkAPkg ("urn:p", "", """
        <xsl:template name="l:t" visibility="public">T</xsl:template>
        <xsl:template name="l:priv">P</xsl:template>""");
    final String sCall = "<xsl:template match=\"/\"><xsl:call-template name=\"l:t\"/></xsl:template>";
    pkAWantErr (m_aTempDir,
                "a name with component=*",
                pkAMain ("<xsl:use-package name=\"urn:p\"><xsl:accept component=\"*\" names=\"l:t\" visibility=\"private\"/></xsl:use-package>" +
                         sCall),
                pkgs (sLib),
                "XTSE3032");
    pkAWantErr (m_aTempDir,
                "a private component",
                pkAMain ("<xsl:use-package name=\"urn:p\"><xsl:accept component=\"template\" names=\"l:priv\" visibility=\"public\"/></xsl:use-package>" +
                         sCall),
                pkgs (sLib),
                "XTSE3040");
    pkAWant (m_aTempDir,
             "a name before a wildcard",
             pkAMain ("<xsl:use-package name=\"urn:p\"><xsl:accept component=\"template\" names=\"l:t\" visibility=\"private\"/>" +
                      "<xsl:accept component=\"*\" names=\"*:*\" visibility=\"hidden\"/></xsl:use-package>" +
                      sCall),
             pkgs (sLib),
             "T");
  }

  /**
   * An absent as attribute is <code>item()*</code> (XSLT 3.0 section 3.5.3.3),
   * so a component with a type and one without have different signatures
   * (XTSE3070), for functions, templates and variables in both directions; a
   * type written with other white space is the same.
   */
  @Test
  public void testOverrideSignaturesWithoutType ()
  {
    final String sF = "<xsl:function name=\"l:f\" as=\"xs:string\"><xsl:param name=\"x\" as=\"xs:integer\"/><xsl:sequence select=\"'f'\"/></xsl:function>";
    pkAWantErr (m_aTempDir,
                "a function without a result type",
                _override (sF.replace (" as=\"xs:string\"", "")),
                pkgs (OVERRIDE_LIB),
                "XTSE3070");
    pkAWantErr (m_aTempDir,
                "a function with a parameter without a type",
                _override (sF.replace (" as=\"xs:integer\"", "")),
                pkgs (OVERRIDE_LIB),
                "XTSE3070");
    pkAWant (m_aTempDir,
             "item()* written out",
             _override ("<xsl:function name=\"l:any\" as=\"item( ) *\"><xsl:param name=\"y\" as=\"item()*\"/><xsl:sequence select=\"'over'\"/></xsl:function>"),
             pkgs (OVERRIDE_LIB),
             "f over 1 1,at,A,m");
    pkAWantErr (m_aTempDir,
                "a template without a result type",
                _override ("<xsl:template name=\"l:t\"><xsl:context-item use=\"optional\" as=\" node( ) \"/>" +
                           "<xsl:param name=\"a\" as=\"xs:string?\"/><xsl:sequence select=\"''\"/></xsl:template>"),
                pkgs (OVERRIDE_LIB),
                "XTSE3070");
    pkAWantErr (m_aTempDir,
                "a variable without a type",
                _override ("<xsl:variable name=\"l:v\" select=\"2\"/>"),
                pkgs (OVERRIDE_LIB),
                "XTSE3070");
    pkAWantErr (m_aTempDir,
                "a variable that gets a type",
                _override ("<xsl:variable name=\"l:any-v\" as=\"xs:integer\" select=\"2\"/>"),
                pkgs (OVERRIDE_LIB),
                "XTSE3070");
    pkAWant (m_aTempDir,
             "a variable by a parameter",
             _override ("<xsl:param name=\"l:v\" as=\"xs:integer\" select=\"2\"/>"),
             pkgs (OVERRIDE_LIB),
             "f any 2 1,at,A,m");
  }

  /**
   * An overridden streamable attribute set needs a streamable one (XTSE3070,
   * XSLT 3.0 section 3.5.3.3); a template rule must not be added to a final
   * mode, also not by way of default-mode (XTSE3060, section 3.5.4); a
   * declaration in xsl:override has no homonym elsewhere in the using package
   * (XTSE3055).
   */
  @Test
  public void testOverrideRules ()
  {
    pkAWantErr (m_aTempDir,
                "a streamable attribute set by one that is not",
                _override ("<xsl:attribute-set name=\"l:st\"><xsl:attribute name=\"a\" select=\"2\"/></xsl:attribute-set>"),
                pkgs (OVERRIDE_LIB),
                "XTSE3070");
    pkAWant (m_aTempDir,
             "a streamable attribute set by one that is",
             _override ("<xsl:attribute-set name=\"l:st\" streamable=\"yes\"><xsl:attribute name=\"a\" select=\"2\"/></xsl:attribute-set>"),
             pkgs (OVERRIDE_LIB),
             "f any 1 1,at,A,m");
    pkAWant (m_aTempDir,
             "a rule in the default mode l:m",
             _override ("<xsl:template match=\"r\" default-mode=\"l:m\">r</xsl:template>"),
             pkgs (OVERRIDE_LIB),
             "f any 1 1,at,A,r");
    pkAWantErr (m_aTempDir,
                "a rule in a final mode by default",
                _override ("<xsl:template match=\"r\" default-mode=\"l:n\">r</xsl:template>"),
                pkgs (OVERRIDE_LIB),
                "XTSE3060");
    pkAWantErr (m_aTempDir,
                "twice the same",
                _override ("<xsl:variable name=\"l:v\" as=\"xs:integer\" select=\"2\"/><xsl:variable name=\"l:v\" as=\"xs:integer\" select=\"3\"/>"),
                pkgs (OVERRIDE_LIB),
                "XTSE3055");
    pkAWantErr (m_aTempDir,
                "the abstract template overridden twice",
                _override ("<xsl:template name=\"l:abs\"><xsl:call-template name=\"xsl:original\"/></xsl:template>"),
                pkgs (OVERRIDE_LIB),
                "XTSE3055");
    pkAWantErr (m_aTempDir,
                "an override and a declaration of the same name",
                pkAMain ("<xsl:use-package name=\"urn:p\"><xsl:override>" +
                         ABS +
                         "<xsl:variable name=\"l:v\" as=\"xs:integer\" select=\"2\"/></xsl:override></xsl:use-package>" +
                         "<xsl:variable name=\"l:v\" as=\"xs:integer\" select=\"3\"/>" +
                         RUN),
                pkgs (OVERRIDE_LIB),
                "XTSE3055");
  }
}
