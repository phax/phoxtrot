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
}
