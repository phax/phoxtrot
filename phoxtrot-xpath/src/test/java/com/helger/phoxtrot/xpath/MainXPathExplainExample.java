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

import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.context.StaticContext;

/**
 * Example: compile XPath expressions and print how phoxtrot compiled them on stdout. Explain needs
 * no switch: {@link CompiledXPath#explain()} works on every compiled expression and evaluates
 * nothing.
 *
 * @author Philip Helger
 */
public final class MainXPathExplainExample
{
  private MainXPathExplainExample ()
  {}

  public static void main (final String [] aArgs)
  {
    // Everything the expressions reference must be declared, as for a normal compilation
    final StaticContext aSC = new StaticContext ();
    aSC.declareNamespace ("inv", "urn:example:invoice");
    aSC.declareVariable (new XdmQName ("codes"));

    final String [] aExprs = { "exists(/inv:Invoice/inv:Line[inv:Amount > 0])",
                               "some $c in $codes satisfies $c = @unitCode",
                               "inv:Line[position() > 1]/inv:Amount" };
    for (final String sExpr : aExprs)
    {
      final CompiledXPath aXPath = XPathCompiler.compile (sExpr, aSC);
      final ExplainNode aExplanation = aXPath.explain ();
      // Indented text, one line per compiled node
      System.out.println (aExplanation.getAsText ());
    }

    // The same explanation as XML, e.g. for further processing
    System.out.println (XPathCompiler.compile (aExprs[0], aSC).explain ().getAsXml ());
  }
}
