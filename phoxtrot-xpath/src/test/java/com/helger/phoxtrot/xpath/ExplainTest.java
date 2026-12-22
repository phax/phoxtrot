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
package com.helger.phoxtrot.xpath;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary;
import com.helger.phoxtrot.xpath.fn.IXPathFunction;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Test class for {@link CompiledXPath#explain()} and {@link ExplainNode}: each decision of the
 * compilation that the explanation shows.
 *
 * @author Philip Helger
 */
public final class ExplainTest
{
  @NonNull
  private static ExplainNode _explain (@NonNull final String sExpr)
  {
    final StaticContext aSC = new StaticContext ();
    aSC.declareVariable (new XdmQName ("list"));
    return XPathCompiler.compile (sExpr, aSC).explain ();
  }

  @NonNull
  private static String _attr (@NonNull final ExplainNode aRoot, @NonNull final String sNode, @NonNull final String sAttr)
  {
    final ExplainNode aNode = aRoot.findFirst (sNode);
    assertNotNull (sNode + " in\n" + aRoot.getAsText (), aNode);
    return aNode.getAttribute (sAttr);
  }

  @Test
  public void testRoot ()
  {
    final ExplainNode aRoot = _explain ("1 + 2");
    assertEquals ("xpath", aRoot.getName ());
    assertEquals ("1 + 2", aRoot.getAttribute ("source"));
    assertEquals (1, aRoot.getChildCount ());
    assertEquals ("binary", aRoot.getAllChildren ().getFirstOrNull ().getName ());
  }

  @Test
  public void testPaths ()
  {
    assertEquals ("depth-first walk, attributes directly", _attr (_explain ("exists(a/b/@c)"), "path", "exists"));
    assertEquals ("from the context node, children directly", _attr (_explain ("exists(b)"), "path", "exists"));
    assertEquals ("from the context node, first node", _attr (_explain ("exists(preceding::x)"), "path", "exists"));
    assertEquals ("full evaluation (attribute index)", _attr (_explain ("//@x"), "path", "exists"));
    assertEquals ("x", _attr (_explain ("preceding::x"), "step", "name-index"));
    assertEquals ("b", _attr (_explain ("a//b"), "path", "empty-by-name-index"));
    assertEquals ("a//b", _attr (_explain ("a//b"), "path", "expr"));
  }

  @Test
  public void testSelfAndParentSteps ()
  {
    assertEquals ("from the context node, context node directly", _attr (_explain ("exists(self::a)"), "path", "exists"));
    assertEquals ("from the context node, parent directly", _attr (_explain ("exists(parent::a[@x])"), "path", "exists"));
  }

  @Test
  public void testLogical ()
  {
    final ExplainNode aAnd = _explain ("@a and @b and (@c and @d)");
    assertEquals ("and", _attr (aAnd, "logical", "operator"));
    // The chain is one node with all four operands
    assertEquals (4, aAnd.findFirst ("logical").getChildCount ());
    assertNull (_attr (aAnd, "logical", "dispatch"));

    final ExplainNode aOr = _explain ("(self::a and parent::r[not(parent::*)]) or (self::b and parent::a) or self::c or" +
                                      " parent::d[@x] or @y = 1");
    assertEquals ("or", _attr (aOr, "logical", "operator"));
    assertEquals ("by name: 3 self names, 1 parent names, 1 other operands", _attr (aOr, "logical", "dispatch"));
    // Fewer than four operands with a name test: no dispatch
    assertNull (_attr (_explain ("self::a or self::b or self::c or @y"), "logical", "dispatch"));
  }

  @Test
  public void testPredicates ()
  {
    final ExplainNode aRoot = _explain ("//line[@id = 'x'][position() > 1][1][@y][$list][count(*) > 2]");
    final StringBuilder aSB = new StringBuilder ();
    for (final ExplainNode aStep : aRoot.findFirst ("path").getAllChildren ())
      for (final ExplainNode aPredicate : aStep.getAllChildren ())
        if ("predicate".equals (aPredicate.getAttribute ("role")))
          aSB.append (aPredicate.getAttribute ("evaluation")).append ('|');
    assertEquals ("candidate comparison|position range|position literal|attribute or child test|once for all items|per item|",
                  aSB.toString ());
  }

  @Test
  public void testCalls ()
  {
    final ExplainNode aExists = _explain ("exists(//a)");
    assertEquals ("built-in", _attr (aExists, "function-call", "function"));
    assertEquals ("early exit", _attr (aExists, "function-call", "evaluation"));
    assertEquals ("per run", _attr (_explain ("count($list[. = 1])"), "function-call", "memo"));
    assertEquals ("function item", _attr (_explain ("abs#1"), "named-function-ref", "kept"));
  }

  @Test
  public void testLiteralStringComparison ()
  {
    final String sFast = "string comparison with literals (strings, untyped values; codepoint collation)";
    assertEquals (sFast, _attr (_explain ("normalize-space(@x) = 'a'"), "comparison", "evaluation"));
    assertEquals (sFast, _attr (_explain ("('a', 'b') != a"), "comparison", "evaluation"));
    assertNull (_attr (_explain ("@x = 1"), "comparison", "evaluation"));
    assertNull (_attr (_explain ("@x eq 'a'"), "comparison", "evaluation"));
    assertEquals ("string comparison if one operand is one string or untyped value (strings, untyped values; codepoint collation)",
                  _attr (_explain ("@x = @y"), "comparison", "evaluation"));
    assertNull (_attr (_explain ("@x < @y"), "comparison", "evaluation"));
  }

  @Test
  public void testHostFunctionKind ()
  {
    final FunctionLibrary aLib = FunctionLibrary.getDefault ().createChild ();
    aLib.register ("urn:x", "plain", "() as xs:integer", (aCtx, aArgs) -> XdmSequence.of (XdmAtomic.integer (1)));
    aLib.register ("urn:x", "named", "() as xs:integer", new IXPathFunction ()
    {
      public XdmSequence call (@NonNull final DynamicContext aCtx, @NonNull final List <XdmSequence> aArgs)
      {
        return XdmSequence.of (XdmAtomic.integer (2));
      }

      @Override
      public String getExplainKind ()
      {
        return "custom";
      }
    });
    final StaticContext aSC = new StaticContext ();
    aSC.setFunctionLibrary (aLib);
    aSC.declareNamespace ("x", "urn:x");
    assertEquals ("host", _attr (XPathCompiler.compile ("x:plain()", aSC).explain (), "function-call", "function"));
    assertEquals ("custom", _attr (XPathCompiler.compile ("x:named()", aSC).explain (), "function-call", "function"));
  }

  @Test
  public void testConstantsAndVariables ()
  {
    assertEquals ("built once", _attr (_explain ("('info', 'warning')"), "sequence", "constant"));
    assertEquals ("built once", _attr (_explain ("map { 'a' : 1 }"), "map-constructor", "constant"));
    assertNull (_attr (_explain ("map { 'a' : $list }"), "map-constructor", "constant"));
    assertEquals ("by name", _attr (_explain ("$list"), "var-ref", "lookup"));
    final ExplainNode aLet = _explain ("let $a := 1 return $a + 1");
    assertEquals ("1", _attr (aLet, "local-frame", "frame-size"));
    assertEquals ("expression frame slot 0", _attr (aLet, "local-var-ref", "lookup"));
    assertEquals ("$a", _attr (aLet, "binding", "name"));
  }

  @Test
  public void testOtherShapes ()
  {
    assertEquals ("one general comparison", _attr (_explain ("some $c in $list satisfies $c = @code"), "quantified", "evaluation"));
    assertNull (_attr (_explain ("some $c in $list satisfies $c = $c"), "quantified", "evaluation"));
    assertEquals ("one pass per axis, tests by node kind", _attr (_explain ("@*|node()"), "set", "evaluation"));
    assertEquals ("one pass per axis", _attr (_explain ("@x|a"), "set", "evaluation"));
    assertEquals ("node identity (generate-id)", _attr (_explain ("generate-id(.) = generate-id(..)"), "comparison", "evaluation"));
    assertEquals ("first passing item", _attr (_explain ("$list[. > 1]"), "filter", "exists"));
    assertEquals ("$a", _attr (_explain ("let $a := 1 return function () { $a }"), "inline-function", "captures"));
  }

  @Test
  public void testDepthLimit ()
  {
    final StringBuilder aSB = new StringBuilder ("1");
    for (int i = 0; i < 300; ++i)
      aSB.append (" + 1");
    final ExplainNode aRoot = _explain (aSB.toString ());
    assertNotNull (aRoot.getAsText (), aRoot.findFirst ("binary"));
    boolean bTruncated = false;
    ExplainNode aNode = aRoot;
    while (aNode.getChildCount () > 0)
    {
      aNode = aNode.getAllChildren ().getFirstOrNull ();
      if ("true".equals (aNode.getAttribute ("truncated")))
        bTruncated = true;
    }
    assertTrue (bTruncated);
  }

  @Test
  public void testWriters ()
  {
    final ExplainNode aRoot = new ExplainNode ("a");
    aRoot.setAttribute ("x", "1 \"q\" <&>\n");
    aRoot.addChild ("b").setAttribute ("y", "2");
    aRoot.addChild ("c");
    assertEquals ("a x=\"1 \\\"q\\\" <&>\\n\"\n  b y=\"2\"\n  c\n", aRoot.getAsText ());
    assertEquals ("<a x=\"1 &quot;q&quot; &lt;&amp;&gt;&#xA;\">\n  <b y=\"2\"/>\n  <c/>\n</a>\n", aRoot.getAsXml ());
    aRoot.setAttribute ("x", null);
    assertNull (aRoot.getAttribute ("x"));
    assertEquals (2, aRoot.getChildCount ());
  }
}
