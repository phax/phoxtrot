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

import static com.helger.phoxtrot.xslt.XsltTestHelper.END;
import static com.helger.phoxtrot.xslt.XsltTestHelper.SHEET;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xslt.tree.XsltNames;

/**
 * Test class for the expression tracing of {@link IXsltTraceListener}
 * ({@link IXsltTraceListener#isTraceExpressions()}): pattern matches, XPath
 * expressions and global variables.
 *
 * @author Philip Helger
 */
public final class XsltExpressionTraceTest
{
  private static final String SOURCE = "<r><a/><a x='1'/><b/></r>";
  /**
   * Several template rules in one mode, a global variable read by all of
   * them, and an xsl:if per template.
   */
  private static final String RULES = SHEET +
                                      "\n<xsl:variable name='g' select='count(//*)'/>" +
                                      "\n<xsl:template match='/'><out><xsl:apply-templates select='r/*'/></out></xsl:template>" +
                                      "\n<xsl:template match='a[@x]' priority='3'><xsl:if test='$g gt 1'>A</xsl:if></xsl:template>" +
                                      "\n<xsl:template match='a'><xsl:if test='$g gt 2'>a</xsl:if></xsl:template>" +
                                      "\n<xsl:template match='*'><xsl:if test='$g gt 0'>*</xsl:if></xsl:template>" +
                                      END;

  /**
   * Records the template, pattern match, expression and global variable calls
   * as short texts, checks with a stack that each leave call matches the
   * latest open enter call, and keeps the steps of every leave call.
   */
  private static final class RecordingTrace implements IXsltTraceListener
  {
    private final boolean m_bExpressions;
    private final ICommonsList <String> m_aEvents = new CommonsArrayList <> ();
    private final ICommonsList <Object> m_aOpen = new CommonsArrayList <> ();
    private final ICommonsList <XsltTraceExpression> m_aExpressions = new CommonsArrayList <> ();
    private final ICommonsMap <String, Long> m_aSteps = new CommonsHashMap <> ();

    RecordingTrace (final boolean bExpressions)
    {
      m_bExpressions = bExpressions;
    }

    private void _enter (@NonNull final String sEvent, @NonNull final Object aKey)
    {
      m_aEvents.add ("+" + sEvent);
      m_aOpen.add (aKey);
    }

    private void _leave (@NonNull final String sEvent, @NonNull final Object aKey)
    {
      m_aEvents.add ("-" + sEvent);
      assertFalse ("Unbalanced leave " + sEvent, m_aOpen.isEmpty ());
      assertEquals (m_aOpen.removeLast (), aKey);
    }

    private void _leave (@NonNull final String sEvent, @NonNull final Object aKey, final long nSteps)
    {
      assertTrue ("Negative steps for " + sEvent, nSteps >= 0);
      _leave (sEvent, aKey);
      m_aSteps.put ("-" + sEvent, Long.valueOf (nSteps));
    }

    @NonNull
    private static String _expr (@NonNull final XsltTraceExpression aExpr)
    {
      return "x " +
             aExpr.elementName ().localName () +
             "/" +
             (aExpr.attributeName () == null ? "text()" : aExpr.attributeName ().localName ()) +
             " " +
             aExpr.source ();
    }

    public void onTemplateRuleEnter (@NonNull final XsltTraceTemplate aTemplate, @NonNull final IXdmItem aContextItem)
    {
      _enter ("rule " + aTemplate.matchPattern (), aTemplate);
    }

    public void onTemplateRuleLeave (@NonNull final XsltTraceTemplate aTemplate, @NonNull final IXdmItem aContextItem)
    {
      _leave ("rule " + aTemplate.matchPattern (), aTemplate);
    }

    public boolean isTraceExpressions ()
    {
      return m_bExpressions;
    }

    public void onPatternMatchEnter (@NonNull final XsltTraceTemplate aTemplate, @NonNull final IXdmItem aItem)
    {
      _enter ("match " + aTemplate.matchPattern (), aTemplate);
    }

    public void onPatternMatchLeave (@NonNull final XsltTraceTemplate aTemplate,
                                     @NonNull final IXdmItem aItem,
                                     final boolean bMatched,
                                     final long nSteps)
    {
      _leave ("match " + aTemplate.matchPattern () + " " + bMatched, aTemplate, nSteps);
    }

    public void onExpressionEnter (@NonNull final XsltTraceExpression aExpression)
    {
      m_aExpressions.add (aExpression);
      _enter (_expr (aExpression), aExpression);
    }

    public void onExpressionLeave (@NonNull final XsltTraceExpression aExpression, final long nSteps)
    {
      _leave (_expr (aExpression), aExpression, nSteps);
    }

    public void onGlobalVariableEnter (@NonNull final XsltTraceVariable aVariable)
    {
      _enter ("global " + aVariable.name ().localName (), aVariable);
    }

    public void onGlobalVariableLeave (@NonNull final XsltTraceVariable aVariable, final long nSteps)
    {
      _leave ("global " + aVariable.name ().localName (), aVariable, nSteps);
    }

    long steps (@NonNull final String sLeaveEvent)
    {
      final Long aSteps = m_aSteps.get (sLeaveEvent);
      assertNotNull ("No leave call " + sLeaveEvent, aSteps);
      return aSteps.longValue ();
    }

    void assertBalanced ()
    {
      assertTrue ("Still open: " + m_aOpen, m_aOpen.isEmpty ());
    }
  }

  @NonNull
  private static XsltTransformRequest _sourceRequest ()
  {
    return new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (SOURCE));
  }

  @Test
  public void testMatchesExpressionsAndGlobal ()
  {
    final XsltExecutable aExec = XsltCompiler.compile (RULES, new XsltCompileOptions ());
    final RecordingTrace aTrace = new RecordingTrace (true);
    final XsltTransformResult aResult = aExec.transform (_sourceRequest ().setTraceListener (aTrace));
    aTrace.assertBalanced ();
    // Every rule the engine tests is reported once, matched or not: the rule index offers only the
    // rules named a and the rule for any element to an a element, in rule order
    assertEquals (new CommonsArrayList <> ("+match /",
                                           "-match / true",
                                           "+rule /",
                                           "+x apply-templates/select r/*",
                                           "-x apply-templates/select r/*",
                                           "+match a[@x]",
                                           "-match a[@x] false",
                                           "+match a",
                                           "-match a true",
                                           "+rule a",
                                           "+x if/test $g gt 2",
                                           "+global g",
                                           "+x variable/select count(//*)",
                                           "-x variable/select count(//*)",
                                           "-global g",
                                           "-x if/test $g gt 2",
                                           "-rule a",
                                           "+match a[@x]",
                                           "-match a[@x] true",
                                           "+rule a[@x]",
                                           "+x if/test $g gt 1",
                                           "-x if/test $g gt 1",
                                           "-rule a[@x]",
                                           "+match *",
                                           "-match * true",
                                           "+rule *",
                                           "+x if/test $g gt 0",
                                           "-x if/test $g gt 0",
                                           "-rule *",
                                           "-rule /"),
                  aTrace.m_aEvents);
    // The steps of a leave call include those of the calls nested in it
    assertTrue (aTrace.steps ("-x if/test $g gt 2") >= aTrace.steps ("-global g"));
    assertTrue (aTrace.steps ("-global g") >= aTrace.steps ("-x variable/select count(//*)"));

    // The same result as without a listener
    final String sPlain = aExec.transform (_sourceRequest ()).principalSerialized ();
    assertEquals (sPlain, aResult.principalSerialized ());
    assertTrue (sPlain.endsWith (">aA*</out>"));

    // Without expression tracing only the templates
    final RecordingTrace aTemplatesOnly = new RecordingTrace (false);
    assertEquals (sPlain, aExec.transform (_sourceRequest ().setTraceListener (aTemplatesOnly)).principalSerialized ());
    assertEquals (aTrace.m_aEvents.getAll (s -> s.startsWith ("+rule") || s.startsWith ("-rule")),
                  aTemplatesOnly.m_aEvents);
  }

  @Test
  public void testExpressionDetails ()
  {
    final XsltExecutable aExec = XsltCompiler.compile (SHEET +
                                                       "<xsl:template match='/' expand-text='yes'>" +
                                                       "<o v='[{count(r/*)}]'>{name(r)}</o>" +
                                                       "<xsl:apply-templates/>" +
                                                       "</xsl:template>" +
                                                       "<xsl:template match='r'/>" +
                                                       END,
                                                       new XsltCompileOptions ().setBaseUri ("urn:test:expr.xsl"));
    final RecordingTrace aTrace = new RecordingTrace (true);
    aExec.transform (_sourceRequest ().setTraceListener (aTrace));
    aTrace.assertBalanced ();
    assertEquals (3, aTrace.m_aExpressions.size ());

    // An attribute value template of a literal result element: the attribute name, the expression
    // part only
    final XsltTraceExpression aAvt = aTrace.m_aExpressions.get (0);
    assertEquals (new XdmQName ("o"), aAvt.elementName ());
    assertEquals (new XdmQName ("v"), aAvt.attributeName ());
    assertEquals ("count(r/*)", aAvt.source ());
    assertEquals ("urn:test:expr.xsl", aAvt.moduleUri ());
    assertTrue (aAvt.line () > 0);
    assertTrue (aAvt.column () > 0);

    // A text value template has no attribute
    final XsltTraceExpression aTvt = aTrace.m_aExpressions.get (1);
    assertEquals (new XdmQName ("o"), aTvt.elementName ());
    assertNull (aTvt.attributeName ());
    assertEquals ("name(r)", aTvt.source ());

    // The default select of xsl:apply-templates
    final XsltTraceExpression aDefault = aTrace.m_aExpressions.get (2);
    assertEquals (new XdmQName (XsltNames.NS_XSL, "apply-templates"), aDefault.elementName ());
    assertEquals (new XdmQName ("select"), aDefault.attributeName ());
    assertEquals ("child::node()", aDefault.source ());

    // The same description for every evaluation of an expression
    final RecordingTrace aAgain = new RecordingTrace (true);
    aExec.transform (_sourceRequest ().setTraceListener (aAgain));
    assertEquals (aTrace.m_aExpressions, aAgain.m_aExpressions);
  }

  @Test
  public void testGlobalParameter ()
  {
    final XsltExecutable aExec = XsltCompiler.compile (SHEET +
                                                       "<xsl:param name='p' select='1 + 1'/>" +
                                                       "<xsl:template match='/'><out><xsl:value-of select='$p'/></out></xsl:template>" +
                                                       END,
                                                       new XsltCompileOptions ());
    final ICommonsList <XsltTraceVariable> aVariables = new CommonsArrayList <> ();
    final IXsltTraceListener aTrace = new IXsltTraceListener ()
    {
      public boolean isTraceExpressions ()
      {
        return true;
      }

      public void onGlobalVariableEnter (@NonNull final XsltTraceVariable aVariable)
      {
        aVariables.add (aVariable);
      }
    };
    final String sResult = aExec.transform (_sourceRequest ().setTraceListener (aTrace)).principalSerialized ();
    assertTrue (sResult, sResult.endsWith (">2</out>"));
    // Evaluated once, although checked at the start and read later
    assertEquals (1, aVariables.size ());
    assertEquals (new XdmQName ("p"), aVariables.get (0).name ());
    assertTrue (aVariables.get (0).parameter ());
    assertTrue (aVariables.get (0).line () > 0);
  }

  @Test
  public void testDynamicErrorInPatternIsNoMatch ()
  {
    final XsltExecutable aExec = XsltCompiler.compile (SHEET +
                                                       "<xsl:template match='/'><out><xsl:apply-templates select='r/a'/></out></xsl:template>" +
                                                       "<xsl:template match='a[xs:integer(@x) gt 0]' priority='2'>bad</xsl:template>" +
                                                       "<xsl:template match='a'>ok</xsl:template>" +
                                                       END,
                                                       new XsltCompileOptions ());
    final RecordingTrace aTrace = new RecordingTrace (true);
    final IXdmNode aDoc = XsltTestHelper.parse ("<r><a x='q'/></r>");
    final String sResult = aExec.transform (new XsltTransformRequest ().setGlobalContextItem (aDoc)
                                                                       .setTraceListener (aTrace))
                                .principalSerialized ();
    // A dynamic error while matching a pattern means that it does not match (XSLT 3.0 section 5.5.4)
    assertTrue (sResult, sResult.endsWith (">ok</out>"));
    aTrace.assertBalanced ();
    assertTrue (aTrace.m_aEvents.contains ("-match a[xs:integer(@x) gt 0] false"));
    assertTrue (aTrace.m_aEvents.contains ("-match a true"));
  }
}
