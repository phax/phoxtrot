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
package com.helger.phoxtrot.xslt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xpath.ExplainNode;
import com.helger.unittest.property.PropertyChecker;

/**
 * Test class for {@link XsltExecutable#explain()}: the decisions of the compilation it shows, and
 * that explaining changes nothing a transformation reads.
 *
 * @author Philip Helger
 */
public final class XsltExplainTest
{
  private static final String SHEET = XsltTestHelper.SHEET +
                                      "<xsl:output method='xml'/>" +
                                      "<xsl:key name='k' match='b' use='@k'/>" +
                                      "<xsl:variable name='codes' select=\"('1', '2')\"/>" +
                                      "<xsl:function name='f:pure' xmlns:f='urn:f'><xsl:param name='s'/>" +
                                      "<xsl:sequence select='upper-case($s)'/></xsl:function>" +
                                      "<xsl:function name='f:loop' xmlns:f='urn:f'><xsl:param name='s'/>" +
                                      "<xsl:for-each select='$s'><xsl:value-of select='.'/></xsl:for-each></xsl:function>" +
                                      "<xsl:template match='/'><r><xsl:apply-templates/></r></xsl:template>" +
                                      "<xsl:template match='a'><a n='{count(key(\"k\", \"1\"))}' xmlns:f='urn:f' u='{f:pure(name())}'>" +
                                      "<xsl:apply-templates select='@*|node()'/></a></xsl:template>" +
                                      "<xsl:template match='b/@k'><k v='{. = $codes}'/></xsl:template>" +
                                      "<xsl:template match='c/*'><child/><xsl:apply-templates/></xsl:template>" +
                                      "<xsl:template match='a//b[@m]'><deep/><xsl:apply-templates/></xsl:template>" +
                                      "<xsl:template match='text()'><xsl:value-of select='normalize-space()'/></xsl:template>" +
                                      "<xsl:template match='node()[1]' priority='-1'><first/><xsl:apply-templates/></xsl:template>" +
                                      XsltTestHelper.END;

  @NonNull
  private static ICommonsList <ExplainNode> _findAll (@NonNull final ExplainNode aRoot, @NonNull final String sName)
  {
    final ICommonsList <ExplainNode> ret = new CommonsArrayList <> ();
    final ICommonsList <ExplainNode> aStack = new CommonsArrayList <> (aRoot);
    while (aStack.isNotEmpty ())
    {
      final ExplainNode aNode = aStack.removeLast ();
      if (aNode.getName ().equals (sName))
        ret.add (aNode);
      final ICommonsList <ExplainNode> aChildren = aNode.getAllChildren ();
      for (int i = aChildren.size () - 1; i >= 0; --i)
        aStack.add (aChildren.get (i));
    }
    return ret;
  }

  /** @return The rule whose pattern has the given source. */
  @Nullable
  private static ExplainNode _findRule (@NonNull final ExplainNode aRoot, @NonNull final String sPattern)
  {
    for (final ExplainNode aRule : _findAll (aRoot, "rule"))
      if (sPattern.equals (aRule.findFirst ("pattern").getAttribute ("source")))
        return aRule;
    return null;
  }

  @Test
  public void testStylesheet ()
  {
    final ExplainNode aRoot = XsltCompiler.compile (SHEET, new XsltCompileOptions ()).explain ();
    final String sText = aRoot.getAsText ();
    assertEquals (sText, "stylesheet", aRoot.getName ());
    assertEquals (sText, "yes, if the serialization parameters allow it", aRoot.findFirst ("output").getAttribute ("write-while-built"));

    final ExplainNode aMode = aRoot.findFirst ("mode");
    assertEquals (sText, "#unnamed", aMode.getAttribute ("name"));
    assertEquals (sText, "yes", aMode.getAttribute ("rule-index"));
    assertEquals (sText, "7", aMode.getAttribute ("rules"));

    final ExplainNode aRuleA = _findRule (aRoot, "a");
    assertNotNull (sText, aRuleA);
    assertEquals (sText, "by name", aRuleA.getAttribute ("index"));
    assertEquals (sText, "a", aRuleA.getAttribute ("index-elements"));
    assertEquals (sText, "direct", aRuleA.findFirst ("pattern-path").getAttribute ("matcher"));

    assertEquals (sText, "k", _findRule (aRoot, "b/@k").getAttribute ("index-attributes"));

    final ExplainNode aRuleParent = _findRule (aRoot, "c/*");
    assertEquals (sText, "by parent name", aRuleParent.getAttribute ("index"));
    assertEquals (sText, "c", aRuleParent.getAttribute ("index-parents"));

    final ExplainNode aRuleDeep = _findRule (aRoot, "a//b[@m]");
    assertEquals (sText, "search, last step pre-tested", aRuleDeep.findFirst ("pattern-path").getAttribute ("matcher"));
    assertEquals (sText, "predicate", aRuleDeep.findFirst ("path").getAttribute ("role"));

    final ExplainNode aRuleText = _findRule (aRoot, "text()");
    assertEquals (sText, "by node kind", aRuleText.getAttribute ("index"));
    assertEquals (sText, "text", aRuleText.getAttribute ("index-kinds"));
    assertEquals (sText, "/", _findRule (aRoot, "/").findFirst ("pattern").getAttribute ("source"));
    assertEquals (sText, "document", _findRule (aRoot, "/").getAttribute ("index-kinds"));

    final ExplainNode aRuleFirst = _findRule (aRoot, "node()[1]");
    assertEquals (sText,
                  "direct, a numeric predicate value hands it to the search",
                  aRuleFirst.findFirst ("pattern-path").getAttribute ("matcher"));

    final ExplainNode aFunction = aRoot.findFirst ("function");
    assertEquals (sText, "true", aFunction.getAttribute ("pure"));
    assertEquals (sText, "true", aFunction.getAttribute ("run-independent"));
    assertEquals (sText, "upper-case($s)", aFunction.findFirst ("xpath").getAttribute ("source"));

    final ExplainNode aLoop = _findAll (aRoot, "function").get (1);
    assertEquals (sText, "false", aLoop.getAttribute ("pure"));
    assertEquals (sText, "not kept (compile with XsltCompileOptions.setExplainBodies (true))", aLoop.getAttribute ("body"));
    assertEquals (sText, "not kept (compile with XsltCompileOptions.setExplainBodies (true))", aRuleA.getAttribute ("body"));
    assertEquals (sText, "no (nothing is executed streamed)", aRoot.findFirst ("streaming").getAttribute ("claimed"));

    final ExplainNode aVar = aRoot.findFirst ("variable");
    assertEquals (sText, "codes", aVar.getAttribute ("name"));
    assertEquals (sText, "built once", aVar.findFirst ("sequence").getAttribute ("constant"));

    final ExplainNode aKey = aRoot.findFirst ("key");
    assertEquals (sText, "from the name index", aKey.getAttribute ("index"));
    assertEquals (sText, "use", aKey.findFirst ("xpath").getAttribute ("role"));

    // Explaining twice gives the same text
    assertEquals (sText, XsltCompiler.compile (SHEET, new XsltCompileOptions ()).explain ().getAsText ());
  }

  @Test
  public void testSmallMode ()
  {
    final ExplainNode aRoot = XsltCompiler.compile (XsltTestHelper.SHEET +
                                                    "<xsl:template match='/'><r/></xsl:template>" +
                                                    XsltTestHelper.END,
                                                    new XsltCompileOptions ())
                                           .explain ();
    assertEquals (aRoot.getAsText (), "no (fewer than 2 rules)", aRoot.findFirst ("mode").getAttribute ("rule-index"));
    assertEquals (aRoot.getAsText (), "no (no explicit output method; SAX results only)",
                  aRoot.findFirst ("output").getAttribute ("write-while-built"));
  }

  @Test
  public void testBodies ()
  {
    final ExplainNode aRoot = XsltCompiler.compile (SHEET,
                                                    new XsltCompileOptions ().setExplainBodies (true))
                                           .explain ();
    final String sText = aRoot.getAsText ();
    // The attribute value templates of the literal result element a
    final ExplainNode aBodyA = _findRule (aRoot, "a").findFirst ("body");
    assertNotNull (sText, aBodyA);
    final ExplainNode aInstrA = aBodyA.findFirst ("instruction");
    assertEquals (sText, "a", aInstrA.getAttribute ("name"));
    assertEquals (sText, "count(key(\"k\", \"1\"))", aInstrA.findFirst ("xpath").getAttribute ("source"));
    assertEquals (sText, "xsl:apply-templates", aBodyA.getAllChildren ().getLast ().getAttribute ("name"));
    assertEquals (sText, "@*|node()", aBodyA.getAllChildren ().getLast ().findFirst ("xpath").getAttribute ("source"));
    // A stylesheet function is named as such, an XSLT function as registered by the host
    String sPureCall = null;
    String sKeyCall = null;
    for (final ExplainNode aCall : _findAll (aBodyA, "function-call"))
      if ("f:pure(name())".equals (aCall.getAttribute ("expr")))
        sPureCall = aCall.getAttribute ("function");
      else
        if ("key('k', '1')".equals (aCall.getAttribute ("expr")))
          sKeyCall = aCall.getAttribute ("function");
    assertEquals (sText, "stylesheet", sPureCall);
    assertEquals (sText, "host", sKeyCall);

    // A function that is not pure: its instructions in the order they were compiled
    final ExplainNode aLoop = _findAll (aRoot, "function").get (1);
    final ICommonsList <ExplainNode> aLoopInstrs = aLoop.findFirst ("body").getAllChildren ();
    assertEquals (sText, "xsl:for-each", aLoopInstrs.get (0).getAttribute ("name"));
    assertEquals (sText, "xsl:value-of", aLoopInstrs.get (1).getAttribute ("name"));
    assertEquals (sText, "2", aLoop.findFirst ("body").getAttribute ("expressions"));
  }

  @Test
  public void testNamedTemplate ()
  {
    final ExplainNode aRoot = XsltCompiler.compile (XsltTestHelper.SHEET +
                                                    "<xsl:template match='/'><xsl:call-template name='t'/></xsl:template>" +
                                                    "<xsl:template name='t'><xsl:param name='p' select='1'/>" +
                                                    "<xsl:if test='$p gt 0'><xsl:sequence select='exists(//x)'/></xsl:if></xsl:template>" +
                                                    XsltTestHelper.END,
                                                    new XsltCompileOptions ().setExplainBodies (true))
                                           .explain ();
    final String sText = aRoot.getAsText ();
    final ExplainNode aTemplate = aRoot.findFirst ("template");
    assertNotNull (sText, aTemplate);
    assertEquals (sText, "t", aTemplate.getAttribute ("name"));
    assertEquals (sText, "1", aTemplate.getAttribute ("params"));
    final ICommonsList <ExplainNode> aInstrs = aTemplate.findFirst ("body").getAllChildren ();
    assertEquals (sText, "xsl:param", aInstrs.get (0).getAttribute ("name"));
    assertEquals (sText, "xsl:if", aInstrs.get (1).getAttribute ("name"));
    assertEquals (sText, "xsl:sequence", aInstrs.get (2).getAttribute ("name"));
    assertNotNull (sText, aInstrs.get (2).findFirst ("path").getAttribute ("exists"));
  }

  @Test
  public void testStreaming ()
  {
    final String sStreamable = XsltTestHelper.SHEET +
                               "<xsl:mode streamable='yes'/>" +
                               "<xsl:template match='/'><r><xsl:value-of select='count(//x)'/></r></xsl:template>" +
                               XsltTestHelper.END;
    ExplainNode aRoot = XsltCompiler.compile (sStreamable, new XsltCompileOptions ().setStreamingClaim (true)).explain ();
    String sText = aRoot.getAsText ();
    final ExplainNode aStreaming = aRoot.findFirst ("streaming");
    assertEquals (sText, "yes", aStreaming.getAttribute ("claimed"));
    assertEquals (sText, null, aStreaming.getAttribute ("declarations"));
    assertEquals (sText, 1, aStreaming.getChildCount ());
    assertEquals (sText,
                  "guaranteed streamable (streamed for a streamed source)",
                  aStreaming.findFirst ("mode").getAttribute ("verdict"));

    // One mode that is not guaranteed streamable: no declaration counts
    aRoot = XsltCompiler.compile (XsltTestHelper.SHEET +
                                  "<xsl:mode streamable='yes'/>" +
                                  "<xsl:template match='/'><r><xsl:value-of select='count(//x) + count(//y)'/></r></xsl:template>" +
                                  XsltTestHelper.END,
                                  new XsltCompileOptions ().setStreamingClaim (true))
                         .explain ();
    sText = aRoot.getAsText ();
    assertEquals (sText, "failed (nothing is executed streamed)", aRoot.findFirst ("streaming").getAttribute ("declarations"));
    assertEquals (sText,
                  "not guaranteed streamable (runs with the whole document)",
                  aRoot.findFirst ("streaming").findFirst ("mode").getAttribute ("verdict"));

    // Without the claim nothing is analysed
    assertEquals (sText,
                  "no (nothing is executed streamed)",
                  XsltCompiler.compile (sStreamable, new XsltCompileOptions ()).explain ().findFirst ("streaming").getAttribute ("claimed"));
  }

  /**
   * Explaining a stylesheet before its first run and between runs changes nothing a run reads:
   * the results are those of a compilation of the same stylesheet that is never explained.
   */
  @Test
  public void testExplainChangesNothing ()
  {
    final XsltExecutable aPlain = XsltCompiler.compile (SHEET, new XsltCompileOptions ());
    // The kept bodies change nothing either
    final XsltExecutable aExplained = XsltCompiler.compile (SHEET, new XsltCompileOptions ().setExplainBodies (true));
    final String sText = aExplained.explain ().getAsText ();
    new PropertyChecker ().setTries (300).forAll (RandomXmlDocument.DOCUMENTS, aDoc -> {
      final String sSource = aDoc.toString ();
      final String sExpected = aPlain.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                                     .principalSerialized ();
      final String sActual = aExplained.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                                       .principalSerialized ();
      assertEquals (sSource, sExpected, sActual);
      assertEquals (sText, aExplained.explain ().getAsText ());
    });
  }
}
