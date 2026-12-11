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

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.ExplainNode;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.eval.AbstractCompiledExpr;
import com.helger.phoxtrot.xpath.eval.XPathEvaluator;
import com.helger.phoxtrot.xpath.ops.Atomizer;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.IXsltTraceListener;
import com.helger.phoxtrot.xslt.XsltTraceExpression;
import com.helger.phoxtrot.xslt.runtime.Engine;
import com.helger.phoxtrot.xslt.runtime.XsltContext;
import com.helger.phoxtrot.xslt.tree.XslElement;

/**
 * An XPath expression written in a stylesheet, compiled with the static
 * context of its element (namespaces, xpath-default-namespace, variables in
 * scope, ...). Immutable: its only lazily set field holds a value that never
 * changes.
 *
 * @author Philip Helger
 */
@Immutable
public final class XPathExpr
{
  private final String m_sSource;
  private final IExpr m_aExpr;
  private final AbstractCompiledExpr m_aCompiled;
  private final StaticContext m_aStaticContext;
  private final XslElement m_aElement;
  private final XdmQName m_aAttributeName;
  // The description for the trace listener, created when first traced
  private volatile XsltTraceExpression m_aTraceExpression;

  /**
   * Create an expression and compile it for evaluation with its static context.
   *
   * @param sSource
   *        The expression as written in the stylesheet. May not be <code>null</code>.
   * @param aExpr
   *        The parsed expression. May not be <code>null</code>.
   * @param aStaticContext
   *        The static context it was parsed with. May not be <code>null</code>.
   * @param aElement
   *        The stylesheet element the expression belongs to. May not be <code>null</code>.
   * @param aAttributeName
   *        The name of the attribute the expression belongs to (also for the default expression of
   *        an absent attribute), <code>null</code> for an expression of a text value template.
   */
  public XPathExpr (@NonNull final String sSource,
                    @NonNull final IExpr aExpr,
                    @NonNull final StaticContext aStaticContext,
                    @NonNull final XslElement aElement,
                    @Nullable final XdmQName aAttributeName)
  {
    m_sSource = sSource;
    m_aExpr = aExpr;
    m_aCompiled = XPathEvaluator.compile (aExpr, aStaticContext);
    m_aStaticContext = aStaticContext;
    m_aElement = aElement;
    m_aAttributeName = aAttributeName;
  }

  /**
   * Get the source text of the expression.
   *
   * @return The expression as written in the stylesheet. Never <code>null</code>.
   */
  @NonNull
  public String getSource ()
  {
    return m_sSource;
  }

  /**
   * Get the parsed expression.
   *
   * @return The expression tree. Never <code>null</code>.
   */
  @NonNull
  public IExpr getExpression ()
  {
    return m_aExpr;
  }

  /**
   * Get the static context of the expression.
   *
   * @return The static context it was parsed with. Never <code>null</code>.
   */
  @NonNull
  public StaticContext getStaticContext ()
  {
    return m_aStaticContext;
  }

  /**
   * Get the stylesheet element of the expression.
   *
   * @return The element the expression belongs to. Never <code>null</code>.
   */
  @NonNull
  public XslElement getElement ()
  {
    return m_aElement;
  }

  /**
   * Get the name of the attribute of the expression.
   *
   * @return The name of the attribute the expression belongs to, <code>null</code> for an
   *         expression of a text value template.
   */
  @Nullable
  public XdmQName getAttributeName ()
  {
    return m_aAttributeName;
  }

  /**
   * Get the description of this expression for the trace listener, created on first use and kept
   * (the same value for every call, as all its components are fixed at compile time).
   *
   * @return The description. Never <code>null</code>.
   */
  @NonNull
  private XsltTraceExpression _getTraceExpression ()
  {
    XsltTraceExpression ret = m_aTraceExpression;
    if (ret == null)
    {
      ret = new XsltTraceExpression (m_aElement.getName (),
                                     m_aAttributeName,
                                     m_sSource,
                                     m_aElement.getModule ().getUri (),
                                     m_aElement.getLine (),
                                     m_aElement.getColumn ());
      m_aTraceExpression = ret;
    }
    return ret;
  }

  /**
   * Get the XPath dynamic context for evaluating this expression.
   *
   * @param aCtx
   *        Run-time context.
   * @return The XPath dynamic context for this expression.
   */
  @NonNull
  public DynamicContext createDynamicContext (@NonNull final XsltContext aCtx)
  {
    return aCtx.getDynamicContextFor (m_aStaticContext);
  }

  /**
   * Evaluate the expression like {@link #evaluate(XsltContext)}, enclosed in the expression enter
   * and leave calls of the trace listener; the leave call also happens when the evaluation ends
   * with an error.
   */
  @NonNull
  private XdmSequence _evaluateTraced (@NonNull final XsltContext aCtx, @NonNull final IXsltTraceListener aTrace)
  {
    final Engine aEngine = aCtx.getEngine ();
    final XsltTraceExpression aInfo = _getTraceExpression ();
    aTrace.onExpressionEnter (aInfo);
    final long nStart = aEngine.getTraceStepCount ();
    try
    {
      return XPathEvaluator.evaluate (m_aCompiled, aCtx.getDynamicContextFor (m_aStaticContext));
    }
    finally
    {
      aTrace.onExpressionLeave (aInfo, aEngine.getTraceStepCount () - nStart);
    }
  }

  /**
   * Evaluate the expression against the dynamic context of the run (focus,
   * local variables), using the static context it was compiled with. With an
   * expression trace listener the evaluation is enclosed in its expression
   * enter and leave calls.
   *
   * @param aCtx
   *        Run-time context.
   * @return The value.
   */
  @NonNull
  public XdmSequence evaluate (@NonNull final XsltContext aCtx)
  {
    final IXsltTraceListener aTrace = aCtx.getEngine ().getExpressionTraceListener ();
    if (aTrace != null)
      return _evaluateTraced (aCtx, aTrace);
    return XPathEvaluator.evaluate (m_aCompiled, aCtx.getDynamicContextFor (m_aStaticContext));
  }

  /**
   * Evaluate the expression like {@link #evaluateBoolean(XsltContext)}, enclosed in the expression
   * enter and leave calls of the trace listener; the leave call also happens when the evaluation
   * ends with an error.
   */
  private boolean _evaluateBooleanTraced (@NonNull final XsltContext aCtx, @NonNull final IXsltTraceListener aTrace)
  {
    final Engine aEngine = aCtx.getEngine ();
    final XsltTraceExpression aInfo = _getTraceExpression ();
    aTrace.onExpressionEnter (aInfo);
    final long nStart = aEngine.getTraceStepCount ();
    try
    {
      return XPathEvaluator.evaluateEffectiveBooleanValue (m_aCompiled, aCtx.getDynamicContextFor (m_aStaticContext));
    }
    finally
    {
      aTrace.onExpressionLeave (aInfo, aEngine.getTraceStepCount () - nStart);
    }
  }

  /**
   * Evaluate the expression to its effective boolean value. With an expression trace listener the
   * evaluation is enclosed in its expression enter and leave calls.
   *
   * @param aCtx
   *        Run-time context.
   * @return The effective boolean value, evaluated with early exit
   *         ({@link XPathEvaluator#evaluateEffectiveBooleanValue(IExpr, DynamicContext)}).
   */
  public boolean evaluateBoolean (@NonNull final XsltContext aCtx)
  {
    final IXsltTraceListener aTrace = aCtx.getEngine ().getExpressionTraceListener ();
    if (aTrace != null)
      return _evaluateBooleanTraced (aCtx, aTrace);
    return XPathEvaluator.evaluateEffectiveBooleanValue (m_aCompiled,
                                                         aCtx.getDynamicContextFor (m_aStaticContext));
  }

  /**
   * Evaluate, atomise the result and join the string values of the atomic
   * items with the separator. Unlike the rules for simple content, text nodes
   * are not merged first.
   *
   * @param aCtx
   *        Run-time context.
   * @param sSeparator
   *        Separator between the string values of the atomized items.
   * @return The joined string values of the atomized result.
   */
  @NonNull
  public String evaluateString (@NonNull final XsltContext aCtx, @NonNull final String sSeparator)
  {
    final XdmSequence aAtomized = Atomizer.atomize (evaluate (aCtx));
    if (aAtomized.isEmpty ())
      return "";
    if (aAtomized.isSingleton ())
      return Atomizer.getStringValue (aAtomized.get (0));
    final StringBuilder aSB = new StringBuilder ();
    boolean bFirst = true;
    for (final IXdmItem aItem : aAtomized)
    {
      if (!bFirst)
        aSB.append (sSeparator);
      aSB.append (Atomizer.getStringValue (aItem));
      bFirst = false;
    }
    return aSB.toString ();
  }

  /**
   * Explain how the expression was compiled (see
   * {@link XPathEvaluator#explain(AbstractCompiledExpr, StaticContext, ExplainNode)}): an
   * <code>xpath</code> node with the source text and the explanation of the compiled expression as
   * its child.
   *
   * @param aParent
   *        The explanation node to add to.
   * @return The new <code>xpath</code> node. Never <code>null</code>.
   * @since 0.6.0
   */
  @NonNull
  public ExplainNode explain (@NonNull final ExplainNode aParent)
  {
    final ExplainNode ret = aParent.addChild ("xpath");
    ret.setAttribute ("source", m_sSource);
    XPathEvaluator.explain (m_aCompiled, m_aStaticContext, ret);
    return ret;
  }

  @Override
  public String toString ()
  {
    return m_sSource;
  }
}
