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
package com.helger.phoxtrot.xslt.compile;

import static org.junit.Assert.assertEquals;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.eval.RunIndependentValue;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary;
import com.helger.phoxtrot.xpath.fn.IXPathFunction;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.IXsltTraceListener;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTransformRequest;
import com.helger.phoxtrot.xslt.XsltTraceFunction;
import com.helger.phoxtrot.xslt.XsltTraceInstruction;
import com.helger.phoxtrot.xslt.XsltTransformResult;

/**
 * Pure stylesheet functions ({@link FunctionPurity}): their calls are kept per transformation by the
 * evaluator, calls of other functions are made every time. Extension functions that count their
 * calls show which calls are made: one that declares itself pure
 * ({@link IXPathFunction#isDeterministic()}) and one that does not.
 *
 * @author Philip Helger
 */
public final class FunctionPurityTest
{
  private static final String NS = "urn:phoxtrot:test:purity";
  private static final String HEAD = "<xsl:stylesheet version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform'" +
                                     " xmlns:xs='http://www.w3.org/2001/XMLSchema' xmlns:f='urn:f' xmlns:p='" +
                                     NS +
                                     "'><xsl:output method='text'/>";
  private static final String IT = "<xsl:template name='xsl:initial-template'>";
  private static final String END = "</xsl:template></xsl:stylesheet>";

  /** A counting identity function that declares itself pure or not. */
  private static final class CountingFunction implements IXPathFunction
  {
    private final AtomicInteger m_aCalls = new AtomicInteger ();
    private final boolean m_bDeterministic;

    CountingFunction (final boolean bDeterministic)
    {
      m_bDeterministic = bDeterministic;
    }

    @NonNull
    public XdmSequence call (@NonNull final DynamicContext aCtx, @NonNull final List <XdmSequence> aArgs)
    {
      m_aCalls.incrementAndGet ();
      return aArgs.get (0);
    }

    @Override
    public boolean isDeterministic ()
    {
      return m_bDeterministic;
    }
  }

  @NonNull
  private static XsltTransformResult _run (@NonNull final String sBody,
                                           @NonNull final CountingFunction aPure,
                                           @NonNull final CountingFunction aImpure)
  {
    final Consumer <FunctionLibrary> aContributor = aLib -> {
      aLib.register (NS, "pure", "(xs:string) as xs:string", aPure);
      aLib.register (NS, "impure", "(xs:string) as xs:string", aImpure);
    };
    final XsltExecutable aExec = XsltCompiler.compile (HEAD + sBody + END, new XsltCompileOptions ().addFunctionContributor (aContributor));
    return aExec.transform (new XsltTransformRequest ());
  }

  @Test
  public void testCallsOfPureFunctionsAreKept ()
  {
    final String sFunctions = "<xsl:function name='f:pure' as='xs:string'><xsl:param name='s' as='xs:string'/>" +
                              "<xsl:variable name='v' select='upper-case($s)'/>" +
                              "<xsl:choose><xsl:when test=\"$v = 'A'\"><xsl:sequence select='p:pure($v)'/></xsl:when>" +
                              "<xsl:otherwise><xsl:sequence select='p:pure(lower-case($v))'/></xsl:otherwise></xsl:choose>" +
                              "</xsl:function>" +
                              "<xsl:function name='f:impure' as='xs:string'><xsl:param name='s' as='xs:string'/>" +
                              "<xsl:sequence select='p:impure($s)'/></xsl:function>";
    // A pure function with a literal argument: called once per transformation; the same for a
    // local variable bound to a literal and for the pure extension function itself
    CountingFunction aPure = new CountingFunction (true);
    CountingFunction aImpure = new CountingFunction (false);
    assertEquals ("A A A b b b|", _run (sFunctions +
                                       IT +
                                       "<xsl:for-each select='1 to 3'><xsl:value-of select=\"f:pure('a')\"/><xsl:text> </xsl:text></xsl:for-each>" +
                                       "<xsl:for-each select='1 to 3'><xsl:variable name='x' select=\"'b'\"/><xsl:value-of select='f:pure($x)'/>" +
                                       "<xsl:if test='. lt 3'><xsl:text> </xsl:text></xsl:if></xsl:for-each>|",
                                       aPure,
                                       aImpure).principalSerialized ());
    assertEquals (2, aPure.m_aCalls.get ());

    // A function that calls an extension function that is not declared pure: every call is made
    aPure = new CountingFunction (true);
    aImpure = new CountingFunction (false);
    assertEquals ("a a a", _run (sFunctions + IT + "<xsl:value-of select=\"(1 to 3) ! f:impure('a')\"/>", aPure, aImpure).principalSerialized ());
    assertEquals (3, aImpure.m_aCalls.get ());

    // An argument that changes: a call per value
    aPure = new CountingFunction (true);
    aImpure = new CountingFunction (false);
    assertEquals ("A b b", _run (sFunctions + IT + "<xsl:value-of select=\"('a', 'b', 'b') ! f:pure(.)\"/>", aPure, aImpure).principalSerialized ());
    assertEquals (3, aPure.m_aCalls.get ());
  }

  @Test
  public void testFunctionsThatAreNotPure ()
  {
    final CountingFunction aPure = new CountingFunction (true);
    final CountingFunction aImpure = new CountingFunction (false);
    // A new node per call
    assertEquals ("false",
                  _run ("<xsl:function name='f:node'><e/></xsl:function>" + IT + "<xsl:value-of select='f:node() is f:node()'/>", aPure, aImpure)
                                                                                                                                       .principalSerialized ());
    // A message per call
    final XsltTransformResult aResult = _run ("<xsl:function name='f:msg' as='xs:integer'><xsl:message>m</xsl:message><xsl:sequence select='1'/></xsl:function>" +
                                              IT +
                                              "<xsl:value-of select='sum((1 to 3) ! f:msg())'/>",
                                              aPure,
                                              aImpure);
    assertEquals ("3", aResult.principalSerialized ());
    assertEquals (3, aResult.messages ().size ());
    // A recursive function keeps its result
    assertEquals ("120 120",
                  _run ("<xsl:function name='f:fact' as='xs:integer'><xsl:param name='n' as='xs:integer'/>" +
                        "<xsl:sequence select='if ($n le 1) then 1 else $n * f:fact($n - 1)'/></xsl:function>" +
                        IT +
                        "<xsl:value-of select='f:fact(5), f:fact(5)'/>",
                        aPure,
                        aImpure).principalSerialized ());
  }

  @Test
  public void testErrorsAreNotKept ()
  {
    final CountingFunction aPure = new CountingFunction (true);
    final CountingFunction aImpure = new CountingFunction (false);
    // A pure function that fails for its literal argument fails on every call
    assertEquals ("E1 E2 E3 ",
                  _run ("<xsl:function name='f:int' as='xs:integer'><xsl:param name='s' as='xs:string'/><xsl:sequence select='xs:integer($s)'/></xsl:function>" +
                        IT +
                        "<xsl:for-each select='1 to 3'><xsl:try><xsl:value-of select=\"f:int('x')\"/>" +
                        "<xsl:catch>E<xsl:value-of select='.'/></xsl:catch></xsl:try><xsl:text> </xsl:text></xsl:for-each>",
                        aPure,
                        aImpure).principalSerialized ());
    // Not evaluated where the loop does not run or the other operand decides
    assertEquals ("0 false",
                  _run ("<xsl:function name='f:int' as='xs:integer'><xsl:param name='s' as='xs:string'/><xsl:sequence select='xs:integer($s)'/></xsl:function>" +
                        IT +
                        "<xsl:value-of select=\"count(()[f:int('x') gt 0]), false() and f:int('x') gt 0\"/>",
                        aPure,
                        aImpure).principalSerialized ());
  }

  @Test
  public void testPureStructure ()
  {
    final CountingFunction aPure = new CountingFunction (true);
    final CountingFunction aImpure = new CountingFunction (false);
    // A variable with content builds a temporary tree: not pure, every call is made
    final String sTree = "<xsl:function name='f:tree' as='xs:string'><xsl:param name='s' as='xs:string'/>" +
                         "<xsl:variable name='t'><xsl:value-of select='$s'/></xsl:variable><xsl:sequence select='p:pure(string($t))'/></xsl:function>";
    assertEquals ("a a a", _run (sTree + IT + "<xsl:value-of select=\"(1 to 3) ! f:tree('a')\"/>", aPure, aImpure).principalSerialized ());
    assertEquals (3, aPure.m_aCalls.get ());
  }

  @Test
  public void testInvariantVariables ()
  {
    final String sMap = "<xsl:variable name='m' as='map(*)'><xsl:map>" +
                        "<xsl:map-entry key=\"'a'\"><xsl:variable name='s' select=\"'x'\"/><xsl:sequence select='p:pure($s)'/></xsl:map-entry>" +
                        "<xsl:map-entry key=\"'b'\" select=\"p:pure('y')\"/></xsl:map></xsl:variable>";
    final String sTemplates = "<xsl:template match='.' mode='m'>" +
                              sMap +
                              "<xsl:value-of select=\"$m('a') || $m('b')\"/><xsl:text> </xsl:text></xsl:template>";
    // The same map everywhere in a transformation: built once per run
    CountingFunction aPure = new CountingFunction (true);
    final CountingFunction aImpure = new CountingFunction (false);
    final String sBody = sTemplates + IT + "<xsl:apply-templates select='1 to 3' mode='m'/>";
    assertEquals ("xy xy xy ", _run (sBody, aPure, aImpure).principalSerialized ());
    assertEquals (2, aPure.m_aCalls.get ());
    // Once per run, not once per compilation
    assertEquals ("xy xy xy ", _run (sBody, aPure, aImpure).principalSerialized ());
    assertEquals (4, aPure.m_aCalls.get ());

    // A value that reads the context item or a non-literal local variable is evaluated every time
    aPure = new CountingFunction (true);
    assertEquals ("1 2 3 ",
                  _run ("<xsl:template match='.' mode='m'><xsl:variable name='n' select='string(.)'/>" +
                        "<xsl:variable name='v' select='p:impure($n)'/><xsl:value-of select='$v'/><xsl:text> </xsl:text></xsl:template>" +
                        IT +
                        "<xsl:apply-templates select='1 to 3' mode='m'/>",
                        aPure,
                        aImpure).principalSerialized ());
    assertEquals (3, aImpure.m_aCalls.get ());

    // Content without "as" builds a new temporary tree each time
    assertEquals ("false",
                  _run ("<xsl:function name='f:t'><xsl:variable name='t'><e/></xsl:variable><xsl:sequence select='$t'/></xsl:function>" +
                        IT +
                        "<xsl:value-of select='f:t() is f:t()'/>",
                        aPure,
                        aImpure).principalSerialized ());

    // An invariant value is still lazy (not evaluated where it is not read), and its error is not
    // kept (raised again on every read)
    assertEquals ("ok E E ",
                  _run ("<xsl:template match='.' mode='m'>" +
                        "<xsl:try><xsl:variable name='v' select=\"xs:integer('x')\"/>" +
                        "<xsl:value-of select='if (. = 1) then \"ok\" else $v'/><xsl:catch>E</xsl:catch></xsl:try>" +
                        "<xsl:text> </xsl:text></xsl:template>" +
                        IT +
                        "<xsl:apply-templates select='1 to 3' mode='m'/>",
                        aPure,
                        aImpure).principalSerialized ());
  }

  @Test
  public void testLiteralWithMatchingAs ()
  {
    // SchXslt2 declares the severity with "as"; a literal that matches it is bound to the literal,
    // so the map that uses it is invariant and the pure call is made once per run
    final CountingFunction aPure = new CountingFunction (true);
    final CountingFunction aImpure = new CountingFunction (false);
    assertEquals ("x x x ",
                  _run ("<xsl:template match='.' mode='m'><xsl:variable name='sev' as='xs:string' select=\"'x'\"/>" +
                        "<xsl:variable name='m' as='map(xs:string, xs:string)'><xsl:map><xsl:map-entry key=\"'a'\" select='p:pure($sev)'/>" +
                        "</xsl:map></xsl:variable><xsl:value-of select=\"$m('a')\"/><xsl:text> </xsl:text></xsl:template>" +
                        IT +
                        "<xsl:apply-templates select='1 to 3' mode='m'/>",
                        aPure,
                        aImpure).principalSerialized ());
    assertEquals (1, aPure.m_aCalls.get ());
    // A subtype of the declared type is no conversion either
    assertEquals ("3",
                  _run (IT + "<xsl:variable name='d' as='xs:decimal' select='3'/><xsl:value-of select='$d'/>", aPure, aImpure)
                                                                                                                  .principalSerialized ());
    // A literal that does not match still raises the type error when it is read
    assertEquals ("ok XTTE0570",
                  _run (IT +
                        "<xsl:text>ok </xsl:text><xsl:try xmlns:err='http://www.w3.org/2005/xqt-errors'>" +
                        "<xsl:variable name='v' as='xs:integer' select=\"'a'\"/><xsl:value-of select='$v'/>" +
                        "<xsl:catch><xsl:value-of select='local-name-from-QName($err:code)'/></xsl:catch></xsl:try>",
                        aPure,
                        aImpure).principalSerialized ());
  }

  /** Counts the function bodies and the given instructions a transformation runs. */
  private static final class CountingTraceListener implements IXsltTraceListener
  {
    private final String m_sInstruction;
    private final AtomicInteger m_aFunctions = new AtomicInteger ();
    private final AtomicInteger m_aInstructions = new AtomicInteger ();

    CountingTraceListener (@NonNull final String sInstruction)
    {
      m_sInstruction = sInstruction;
    }

    public void onFunctionEnter (@NonNull final XsltTraceFunction aFunction)
    {
      m_aFunctions.incrementAndGet ();
    }

    public boolean isTraceInstructions ()
    {
      return true;
    }

    public void onInstructionEnter (@NonNull final XsltTraceInstruction aInstruction)
    {
      if (aInstruction.name ().localName ().equals (m_sInstruction))
        m_aInstructions.incrementAndGet ();
    }
  }

  @NonNull
  private static String _transform (@NonNull final XsltExecutable aExec,
                                    @Nullable final IXsltTraceListener aListener,
                                    @Nullable final OffsetDateTime aNow,
                                    @Nullable final String sParam)
  {
    final XsltTransformRequest aRequest = new XsltTransformRequest ().setTraceListener (aListener).setCurrentDateTime (aNow);
    if (sParam != null)
      aRequest.params ().put (new XdmQName ("g"), XdmSequence.of (XdmAtomic.string (sParam)));
    return aExec.transform (aRequest).principalSerialized ();
  }

  @Test
  public void testRunIndependentValues () throws Exception
  {
    // A function and a variable that depend on nothing of the transformation are computed once for
    // all runs of the stylesheet, also on another thread
    final XsltExecutable aExec = XsltCompiler.compile (HEAD +
                                                       "<xsl:function name='f:sev' as='xs:integer'><xsl:param name='s' as='xs:string'/>" +
                                                       "<xsl:sequence select=\"if ($s = 'info') then 1 else 2\"/></xsl:function>" +
                                                       "<xsl:template match='.' mode='m'><xsl:variable name='sev' as='xs:string' select=\"'info'\"/>" +
                                                       "<xsl:variable name='m' as='map(xs:string, xs:integer)'><xsl:map>" +
                                                       "<xsl:map-entry key=\"'a'\" select='f:sev($sev)'/><xsl:map-entry key=\"'b'\" select='3'/>" +
                                                       "</xsl:map></xsl:variable><xsl:value-of select=\"$m('a') + $m('b')\"/><xsl:text> </xsl:text></xsl:template>" +
                                                       IT +
                                                       "<xsl:apply-templates select='1 to 3' mode='m'/><xsl:value-of select=\"f:sev('x')\"/>" +
                                                       END,
                                                       new XsltCompileOptions ());
    // Created once: the values of f:sev('info') and f:sev('x') kept by the function, the value
    // of f:sev('x') kept by its call site (only literal arguments) and the map
    final long nCreated = RunIndependentValue.getCreatedCount ();
    assertEquals ("4 4 4 2", _transform (aExec, null, null, null));
    assertEquals (nCreated + 4, RunIndependentValue.getCreatedCount ());
    assertEquals ("4 4 4 2", _transform (aExec, null, null, null));
    final Thread aThread = new Thread ( () -> assertEquals ("4 4 4 2", _transform (aExec, null, null, null)));
    aThread.start ();
    aThread.join ();
    assertEquals (nCreated + 4, RunIndependentValue.getCreatedCount ());

    // A run with a trace listener neither uses nor keeps them: every run reports the same, the
    // function body once per argument value (then kept per run), the map entries once
    for (int i = 0; i < 2; ++i)
    {
      final CountingTraceListener aListener = new CountingTraceListener ("map-entry");
      assertEquals ("4 4 4 2", _transform (aExec, aListener, null, null));
      assertEquals (2, aListener.m_aFunctions.get ());
      assertEquals (2, aListener.m_aInstructions.get ());
    }
    assertEquals (nCreated + 4, RunIndependentValue.getCreatedCount ());

    // Still computed per run: a value that reads a global parameter, the current date and time, or
    // the implicit timezone (kept, but only used by a run with the same one)
    final XsltExecutable aExec2 = XsltCompiler.compile (HEAD +
                                                        "<xsl:param name='g' as='xs:string' select=\"'-'\"/>" +
                                                        "<xsl:function name='f:g' as='xs:string'><xsl:sequence select='$g'/></xsl:function>" +
                                                        "<xsl:function name='f:now' as='xs:string'><xsl:sequence select='string(current-dateTime())'/></xsl:function>" +
                                                        "<xsl:function name='f:tz' as='xs:boolean'><xsl:sequence select=" +
                                                        "\"xs:dateTime('2020-01-01T00:00:00') lt xs:dateTime('2020-01-01T00:30:00Z')\"/></xsl:function>" +
                                                        "<xsl:template match='.' mode='m'><xsl:variable name='v' select='$g || 1'/><xsl:variable name='w'" +
                                                        " select=\"xs:time('00:00:00') lt xs:time('00:30:00Z')\"/><xsl:value-of select='$v, $w'/></xsl:template>" +
                                                        IT +
                                                        "<xsl:value-of select='f:g(), f:now(), f:tz()'/><xsl:text> </xsl:text><xsl:apply-templates select='1' mode='m'/>" +
                                                        END,
                                                        new XsltCompileOptions ());
    assertEquals ("a 2020-01-01T10:00:00+01:00 true a1 true",
                  _transform (aExec2, null, OffsetDateTime.of (2020, 1, 1, 10, 0, 0, 0, ZoneOffset.ofHours (1)), "a"));
    // Same implicit timezone, another parameter and time
    assertEquals ("b 2021-01-01T10:00:00+01:00 true b1 true",
                  _transform (aExec2, null, OffsetDateTime.of (2021, 1, 1, 10, 0, 0, 0, ZoneOffset.ofHours (1)), "b"));
    // Another implicit timezone only
    assertEquals ("b 2021-01-01T10:00:00-01:00 false b1 false",
                  _transform (aExec2, null, OffsetDateTime.of (2021, 1, 1, 10, 0, 0, 0, ZoneOffset.ofHours (-1)), "b"));
    assertEquals ("a 2020-01-01T10:00:00+01:00 true a1 true",
                  _transform (aExec2, null, OffsetDateTime.of (2020, 1, 1, 10, 0, 0, 0, ZoneOffset.ofHours (1)), "a"));
  }

  @Test
  public void testRunIndependentCallSites () throws Exception
  {
    // The shape of SchXslt2: many call sites of a run-independent function with a literal
    // argument, each reached once per run; every call site keeps its value for all runs
    final int nSites = 30;
    final StringBuilder aChoose = new StringBuilder ("<xsl:template match='.' mode='m'><xsl:variable name='n' select='.'/><xsl:choose>");
    for (int i = 0; i < nSites; ++i)
      aChoose.append ("<xsl:when test=\"$n = ")
             .append (i)
             .append (" and f:sev('info') = 1\"><xsl:value-of select='")
             .append (i)
             .append ("'/></xsl:when>");
    aChoose.append ("</xsl:choose></xsl:template>");
    final String sStylesheet = HEAD +
                               "<xsl:function name='f:sev' as='xs:integer'><xsl:param name='s' as='xs:string'/>" +
                               "<xsl:sequence select=\"if ($s = 'info') then 1 else 2\"/></xsl:function>" +
                               aChoose +
                               IT +
                               "<xsl:apply-templates select='0 to " +
                               (nSites - 1) +
                               "' mode='m'/>" +
                               END;
    final XsltExecutable aExec = XsltCompiler.compile (sStylesheet, new XsltCompileOptions ());
    final StringBuilder aExpected = new StringBuilder ();
    for (int i = 0; i < nSites; ++i)
      aExpected.append (i);
    final long nCreated = RunIndependentValue.getCreatedCount ();
    assertEquals (aExpected.toString (), _transform (aExec, null, null, null));
    // One value per call site, one kept by the function
    assertEquals (nCreated + nSites + 1, RunIndependentValue.getCreatedCount ());
    for (int i = 0; i < 3; ++i)
      assertEquals (aExpected.toString (), _transform (aExec, null, null, null));
    assertEquals (nCreated + nSites + 1, RunIndependentValue.getCreatedCount ());

    // A run with a trace listener calls the function at every call site (each reached once)
    final CountingTraceListener aListener = new CountingTraceListener ("when");
    assertEquals (aExpected.toString (), _transform (aExec, aListener, null, null));
    assertEquals (nSites, aListener.m_aFunctions.get ());
    assertEquals (nCreated + nSites + 1, RunIndependentValue.getCreatedCount ());
  }
}
