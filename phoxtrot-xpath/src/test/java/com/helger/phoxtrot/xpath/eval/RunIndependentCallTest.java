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
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.fn.FnAccessor;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary;
import com.helger.phoxtrot.xpath.fn.IXPathFunction;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Calls of a run-independent function ({@link IXPathFunction#isRunIndependent(DynamicContext)})
 * with only literal arguments: the call site keeps the value for all evaluations with the same
 * implicit timezone and default language, without a memo entry of the run.
 *
 * @author Philip Helger
 */
public final class RunIndependentCallTest
{
  private static final String NS = "urn:phoxtrot:test:run-independent";

  /**
   * Returns the length of its argument plus the implicit timezone in minutes, counts its calls and
   * fails for "error".
   */
  private static final class CountingFunction implements IXPathFunction
  {
    private final AtomicInteger m_aCalls = new AtomicInteger ();
    private final AtomicBoolean m_aRunIndependent = new AtomicBoolean (true);

    @NonNull
    public XdmSequence call (@NonNull final DynamicContext aCtx, @NonNull final List <XdmSequence> aArgs)
    {
      m_aCalls.incrementAndGet ();
      final String sArg = FnAccessor.getStringValue (aArgs.get (0).getFirst ());
      if ("error".equals (sArg))
        throw new XPathException ("FOER0000", "Failed on purpose");
      return XdmSequence.of (XdmAtomic.integer (sArg.length () + aCtx.getImplicitTimezoneMinutes ()));
    }

    @Override
    public boolean isDeterministic ()
    {
      return true;
    }

    @Override
    public boolean isRunIndependent (@NonNull final DynamicContext aCtx)
    {
      return m_aRunIndependent.get ();
    }
  }

  @NonNull
  private static StaticContext _createStaticContext (@NonNull final CountingFunction aFunction)
  {
    final FunctionLibrary aLib = FunctionLibrary.getDefault ().createChild ();
    aLib.register (NS, "f", "(xs:string) as xs:integer", aFunction);
    final StaticContext aSC = new StaticContext ();
    aSC.declareNamespace ("p", NS);
    aSC.setFunctionLibrary (aLib);
    return aSC;
  }

  @NonNull
  private static String _eval (@NonNull final CompiledXPath aCompiled, @NonNull final DynamicContext aCtx)
  {
    final StringBuilder aSB = new StringBuilder ();
    for (final IXdmItem aItem : aCompiled.evaluate (aCtx))
    {
      if (!aSB.isEmpty ())
        aSB.append (' ');
      aSB.append (FnAccessor.getStringValue (aItem));
    }
    return aSB.toString ();
  }

  @Test
  public void testKeptByCallSite ()
  {
    final CountingFunction aFunction = new CountingFunction ();
    final StaticContext aSC = _createStaticContext (aFunction);
    // Twenty call sites, each evaluated once per run, as SchXslt2's numeric-severity calls
    final StringBuilder aExpr = new StringBuilder ();
    for (int i = 0; i < 20; ++i)
    {
      if (i > 0)
        aExpr.append (", ");
      aExpr.append ("p:f('info')");
    }
    final CompiledXPath aCompiled = XPathCompiler.compile (aExpr.toString (), aSC);
    final String sExpected = "4 4 4 4 4 4 4 4 4 4 4 4 4 4 4 4 4 4 4 4";
    final long nCreated = RunIndependentValue.getCreatedCount ();
    for (int nRun = 0; nRun < 3; ++nRun)
    {
      final DynamicContext aCtx = aCompiled.createDynamicContext ();
      aCtx.setImplicitTimezoneMinutes (0);
      assertEquals (sExpected, _eval (aCompiled, aCtx));
      // No memo entry of the run for these calls
      assertTrue (aCtx.getRunMemo ().isEmpty ());
    }
    // Called once per call site, in the first run only
    assertEquals (20, aFunction.m_aCalls.get ());
    assertEquals (nCreated + 20, RunIndependentValue.getCreatedCount ());

    // Another implicit timezone: called again, the value of that run
    final DynamicContext aOther = aCompiled.createDynamicContext ();
    aOther.setImplicitTimezoneMinutes (60);
    assertEquals (sExpected.replace ("4", "64"), _eval (aCompiled, aOther));
    assertEquals (40, aFunction.m_aCalls.get ());

    // An evaluation in which the function refuses: called every time
    aFunction.m_aRunIndependent.set (false);
    final DynamicContext aRefused = aCompiled.createDynamicContext ();
    aRefused.setImplicitTimezoneMinutes (60);
    assertEquals (sExpected.replace ("4", "64"), _eval (aCompiled, aRefused));
    assertEquals (60, aFunction.m_aCalls.get ());
  }

  @Test
  public void testNotKept ()
  {
    final CountingFunction aFunction = new CountingFunction ();
    final StaticContext aSC = _createStaticContext (aFunction);
    // An error is raised on every evaluation
    final CompiledXPath aError = XPathCompiler.compile ("p:f('error')", aSC);
    for (int i = 0; i < 2; ++i)
      try
      {
        _eval (aError, aError.createDynamicContext ());
        fail ();
      }
      catch (final XPathException ex)
      {
        assertEquals ("FOER0000", ex.getCode ());
      }
    assertEquals (2, aFunction.m_aCalls.get ());

    // An argument that is no literal: not kept by the call site
    final CompiledXPath aComputed = XPathCompiler.compile ("p:f(string-join(('in', 'fo')))", aSC);
    for (int i = 0; i < 2; ++i)
    {
      final DynamicContext aCtx = aComputed.createDynamicContext ();
      aCtx.setImplicitTimezoneMinutes (0);
      assertEquals ("4", _eval (aComputed, aCtx));
    }
    assertEquals (4, aFunction.m_aCalls.get ());
  }
}
