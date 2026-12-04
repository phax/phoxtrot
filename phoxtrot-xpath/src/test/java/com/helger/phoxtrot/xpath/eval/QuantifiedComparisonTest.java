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
package com.helger.phoxtrot.xpath.eval;

import static org.junit.Assert.assertEquals;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.fn.FnAccessor;

/**
 * A quantified expression <code>some $v in S satisfies $v op E</code> (or <code>E op $v</code>)
 * whose E does not reference <code>$v</code> is evaluated as one general comparison of S with E.
 * The reference is the same expression with <code>and true()</code> added to the test, which keeps
 * it on the loop.
 *
 * @author Philip Helger
 */
public final class QuantifiedComparisonTest
{
  private static final String DOC = "<r><p v='a' n='1'/><p v='b' n='2'/><p v='c' n='3'/></r>";

  private static final String [] SEQUENCES = { "()",
                                               "(1, 2, 3)",
                                               "('a', 'b')",
                                               "/r/p/@v",
                                               "/r/p/@n",
                                               "/r/p",
                                               "(1, 'a')",
                                               "('a', 1)",
                                               "(xs:untypedAtomic('2'), 3)",
                                               "(1 to 5)",
                                               "([1, 2], 3)",
                                               "(true(), false())",
                                               "$codes",
                                               "(xs:double('NaN'), 1e0)" };

  private static final String [] OPERANDS = { "2",
                                              "'b'",
                                              "@x",
                                              "/r/p[2]/@v",
                                              "/r/p[2]/@n",
                                              "error()",
                                              "(1, 'b')",
                                              "xs:untypedAtomic('1')",
                                              "/r/p/@v",
                                              "true()",
                                              "()",
                                              "$n",
                                              "count(/r/p)" };

  private static final String [] OPERATORS = { "=", "!=", "<", ">=" };

  @NonNull
  private static IXdmNode _parse (@NonNull final String sXml)
  {
    try
    {
      return new XdmParser ().parse (sXml);
    }
    catch (final XdmParseException ex)
    {
      throw new IllegalArgumentException (ex);
    }
  }

  @NonNull
  private static String _evalOrError (@NonNull final String sExpr,
                                      @NonNull final IXdmNode aDoc,
                                      final boolean bXPath10Compatibility)
  {
    try
    {
      final StaticContext aStaticCtx = new StaticContext ().setXPath10Compatibility (bXPath10Compatibility);
      final CompiledXPath aCompiled = XPathCompiler.compile ("let $n := 2, $codes := ('x', 'b', 'y') return " +
                                                             sExpr,
                                                             aStaticCtx);
      final DynamicContext aCtx = aCompiled.createDynamicContext ().withFocus (aDoc, 1, 1);
      final StringBuilder aSB = new StringBuilder ();
      for (final IXdmItem aItem : aCompiled.evaluate (aCtx))
      {
        if (!aSB.isEmpty ())
          aSB.append (' ');
        aSB.append (FnAccessor.getStringValue (aItem));
      }
      return aSB.toString ();
    }
    catch (final XPathException ex)
    {
      return "error " + ex.getCode ();
    }
  }

  private static void _assertEquivalence (@NonNull final IXdmNode aDoc, final boolean bXPath10Compatibility)
  {
    for (final String sSeq : SEQUENCES)
      for (final String sOperand : OPERANDS)
        for (final String sOp : OPERATORS)
          for (final boolean bVariableLeft : new boolean [] { true, false })
          {
            final String sTest = bVariableLeft ? "$v " + sOp + " " + sOperand : sOperand + " " + sOp + " $v";
            final String sDirect = "some $v in " + sSeq + " satisfies " + sTest;
            final String sReference = "some $v in " + sSeq + " satisfies " + sTest + " and true()";
            assertEquals (sDirect + ", 1.0 mode " + bXPath10Compatibility,
                          _evalOrError (sReference, aDoc, bXPath10Compatibility),
                          _evalOrError (sDirect, aDoc, bXPath10Compatibility));
          }
  }

  @Test
  public void testEquivalence ()
  {
    final IXdmNode aDoc = _parse (DOC);
    _assertEquivalence (aDoc, false);
    _assertEquivalence (aDoc, true);
  }

  @Test
  public void testResults ()
  {
    final IXdmNode aDoc = _parse (DOC);
    assertEquals ("true", _evalOrError ("some $c in $codes satisfies $c = /r/p[2]/@v", aDoc, false));
    assertEquals ("false", _evalOrError ("some $c in $codes satisfies $c = /r/p[1]/@v", aDoc, false));
    assertEquals ("true", _evalOrError ("some $c in $codes satisfies /r/p/@v = $c", aDoc, false));
    // An empty binding sequence does not evaluate the other operand
    assertEquals ("false", _evalOrError ("some $c in () satisfies $c = error()", aDoc, false));
    // The other operand references the variable: the loop
    assertEquals ("true", _evalOrError ("some $c in (1, 2) satisfies $c = $c * 1", aDoc, false));
    assertEquals ("false", _evalOrError ("some $c in (1, 2) satisfies $c = $c + 1", aDoc, false));
    // every is not rewritten
    assertEquals ("false", _evalOrError ("every $c in $codes satisfies $c = 'b'", aDoc, false));
  }
}
