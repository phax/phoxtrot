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
package com.helger.phoxtrot.xpath.fn;

import static org.junit.Assert.assertEquals;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.StaticContext;

/**
 * Folds whose function accumulates (<code>function ($a, $x) { ($a, E) }</code>, collected once
 * instead of copied at every step) give the result and error of the same fold with a declared type
 * on the accumulator, which takes the plain path. Also <code>map:merge</code> with
 * <code>combine</code>.
 *
 * @author Philip Helger
 */
public final class FoldAccumulationTest
{
  private static final String [] SEQUENCES = { "()", "1", "1 to 7", "(3, 1, 4, 1, 5)", "('a', 1)", "(1, 2, 'x', 4)" };

  private static final String [] ZEROS = { "()", "0", "(10, 11)" };

  private static final String [] PARTS = { "$x",
                                           "$x * 2",
                                           "()",
                                           "($x, $x)",
                                           "if ($x mod 2 = 0) then $x else ()",
                                           "1 div ($x - 3)",
                                           "$x + 1",
                                           "count($a)",
                                           "function () { $a } () [1]",
                                           "let $a := 100 return $a + $x",
                                           "for $a in 1 to 2 return $a * $x" };

  // Left: the function of fold-left; right: the function of fold-right ({A} the accumulator type)
  private static final String [] FOLDS = { "fold-left(S, Z, function ($a{A}, $x) { (E, $a) })",
                                           "fold-left(S, Z, function ($a{A}, $x) { ($a, E) })",
                                           "fold-right(S, Z, function ($x, $a{A}) { (E, $a) })",
                                           "fold-right(S, Z, function ($x, $a{A}) { ($a, E) })",
                                           "fold-left(S, Z, function ($a{A}, $x) { ($a, E) }) => count()" };

  @NonNull
  private static String _evalOrError (@NonNull final String sExpr)
  {
    try
    {
      final CompiledXPath aCompiled = XPathCompiler.compile (sExpr, new StaticContext ());
      final StringBuilder aSB = new StringBuilder ();
      for (final IXdmItem aItem : aCompiled.evaluate (aCompiled.createDynamicContext ()))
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

  @Test
  public void testSameAsPlainFold ()
  {
    for (final String sFold : FOLDS)
      for (final String sSeq : SEQUENCES)
        for (final String sZero : ZEROS)
          for (final String sPart : PARTS)
          {
            final String sExpr = sFold.replace ("S", sSeq).replace ("Z", sZero).replace ("E", sPart);
            final String sExpected = _evalOrError (sExpr.replace ("{A}", " as item()*"));
            assertEquals (sExpr, sExpected, _evalOrError (sExpr.replace ("{A}", "")));
          }
  }

  @Test
  public void testResults ()
  {
    assertEquals ("0 2 4 6", _evalOrError ("fold-left(1 to 3, 0, function ($a, $x) { ($a, $x * 2) })"));
    assertEquals ("6 4 2 0", _evalOrError ("fold-left(1 to 3, 0, function ($a, $x) { ($x * 2, $a) })"));
    assertEquals ("0 6 4 2", _evalOrError ("fold-right(1 to 3, 0, function ($x, $a) { ($a, $x * 2) })"));
    assertEquals ("2 4 6 0", _evalOrError ("fold-right(1 to 3, 0, function ($x, $a) { ($x * 2, $a) })"));
    assertEquals ("100000", _evalOrError ("count(fold-left(1 to 100000, (), function ($a, $x) { ($a, $x) }))"));
  }

  @Test
  public void testMapMergeCombine ()
  {
    final String sMaps = "(map { 1: 'a', 'k': 1 }, map { 1: ('b', 'c') }, map { 1.0: 'd', 'k': 2, 'n': () })";
    assertEquals ("a b c d", _evalOrError ("map:merge(" + sMaps + ", map { 'duplicates': 'combine' })(1)"));
    assertEquals ("1 2", _evalOrError ("map:merge(" + sMaps + ", map { 'duplicates': 'combine' })('k')"));
    assertEquals ("0", _evalOrError ("count(map:merge(" + sMaps + ", map { 'duplicates': 'combine' })('n'))"));
    // The key of the last duplicate is kept, the place of the first
    assertEquals ("xs:decimal k n",
                  _evalOrError ("map:keys(map:merge(" +
                                sMaps +
                                ", map { 'duplicates': 'combine' })) ! (if (. instance of xs:decimal) then 'xs:decimal' else .)"));
    assertEquals ("50000", _evalOrError ("count(map:merge(for $i in 1 to 50000 return map { 1: $i }, map { 'duplicates': 'combine' })(1))"));
  }
}
