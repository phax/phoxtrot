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
 */package com.helger.phoxtrot.xslt.instr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xslt.RandomXmlDocument;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTestHelper;
import com.helger.phoxtrot.xslt.XsltTransformRequest;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests for the literal attributes of literal result elements: those added at once
 * (several attributes in no namespace, no attribute set) give the result of the attribute by
 * attribute path, which an empty attribute set forces, also when the content replaces an
 * attribute or adds attributes of the source, and when the result is written while it is built.
 *
 * @author Philip Helger
 */
public final class LiteralAttributesPropertyTest
{
  private static final String [] NAMES = { "a", "b", "c", "k", "m" };
  private static final String [] VALUES = { "1", "x y", "", "{@k}", "{name()}-{@m}", "&lt;&amp;&quot;" };
  private static final String [] CONTENTS = { "",
                                              "<xsl:attribute name='b'>r</xsl:attribute>",
                                              "<xsl:copy-of select='@*'/>",
                                              "<xsl:attribute name='p:q' namespace='urn:p'>n</xsl:attribute>",
                                              "<xsl:value-of select='name()'/>" };

  /** The literal result element: its attributes (names distinct) and its content */
  private static final IGenerator <String []> ELEMENTS = aChoices -> {
    final List <String> aAttrs = new ArrayList <> ();
    final int nAttrs = (int) aChoices.draw (NAMES.length);
    for (int i = 0; i < nAttrs; ++i)
    {
      final String sName = NAMES[(int) aChoices.draw (NAMES.length - 1)];
      boolean bDuplicate = false;
      for (final String sAttr : aAttrs)
        if (sAttr.startsWith (sName + "="))
          bDuplicate = true;
      if (!bDuplicate)
        aAttrs.add (sName + "=\"" + VALUES[(int) aChoices.draw (VALUES.length - 1)] + "\"");
    }
    return new String [] { String.join (" ", aAttrs), CONTENTS[(int) aChoices.draw (CONTENTS.length - 1)] };
  };

  @NonNull
  private static XsltExecutable _compile (final String @NonNull [] aElement, final boolean bAttributeSet)
  {
    return XsltCompiler.compile (XsltTestHelper.SHEET +
                                 "<xsl:output method='xml'/>" +
                                 "<xsl:attribute-set name='none'/>" +
                                 "<xsl:template match='/'><out><xsl:for-each select='//*'>" +
                                 "<e " +
                                 (bAttributeSet ? "xsl:use-attribute-sets='none' " : "") +
                                 aElement[0] +
                                 ">" +
                                 aElement[1] +
                                 "</e>" +
                                 "</xsl:for-each></out></xsl:template>" +
                                 XsltTestHelper.END,
                                 new XsltCompileOptions ());
  }

  @NonNull
  private static XsltTransformRequest _request (@NonNull final String sSource)
  {
    return new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource));
  }

  /**
   * A literal result element gives the same characters with its attributes added at once as with
   * an empty attribute set before them, which makes them go one by one; also through the writer,
   * where the result is written while it is built.
   */
  @Test
  public void testAttributesAtOnceMatchOneByOne ()
  {
    new PropertyChecker ().setTries (1000).forAll (ELEMENTS, RandomXmlDocument.simpleDocuments (3, 6), (aElement, sSource) -> {
      final XsltExecutable aAtOnce = _compile (aElement, false);
      final String sExpected = _compile (aElement, true).transform (_request (sSource)).principalSerialized ();
      assertEquals (sExpected, aAtOnce.transform (_request (sSource)).principalSerialized ());
      final StringWriter aSW = new StringWriter ();
      aAtOnce.transform (_request (sSource), aSW);
      assertEquals (sExpected, aSW.toString ());
    });
  }

  /**
   * A namespace alias that maps a namespaced attribute onto the name of an unprefixed one gives the
   * result of the attribute by attribute path (the later attribute wins).
   */
  @Test
  public void testAliasedAttributesOfTheSameName ()
  {
    final String sSheet = XsltTestHelper.SHEET.replace ("<xsl:stylesheet ", "<xsl:stylesheet xmlns:a='urn:a' ") +
                          "<xsl:namespace-alias stylesheet-prefix='a' result-prefix='#default'/>" +
                          "<xsl:attribute-set name='none'/>" +
                          "<xsl:template match='/'><out><a:foo a:bar='baz' bar='zoo'/>" +
                          "<a:foo xsl:use-attribute-sets='none' a:bar='baz' bar='zoo'/></out></xsl:template>" +
                          XsltTestHelper.END;
    final String sOut = XsltCompiler.compile (sSheet, new XsltCompileOptions ())
                                    .transform (_request ("<r/>"))
                                    .principalSerialized ();
    assertTrue (sOut, sOut.contains ("><foo bar=\"zoo\"/><foo bar=\"zoo\"/></out>"));
  }
}
