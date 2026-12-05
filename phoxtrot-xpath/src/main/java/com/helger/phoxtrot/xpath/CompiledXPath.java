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

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.ReturnsMutableCopy;
import com.helger.collection.commons.ICommonsOrderedSet;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.ast.ExprWalker;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.eval.AbstractCompiledExpr;
import com.helger.phoxtrot.xpath.eval.XPathEvaluator;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * A compiled XPath expression. Immutable and usable from several threads at
 * once, each with its own {@link DynamicContext}.
 * <p>
 * The compiled expression keeps the {@link StaticContext} it was compiled with
 * (no copy): that static context must not be changed after compilation, or
 * concurrent evaluations race with the change and the meaning of the
 * expression changes. A {@link DynamicContext} and everything derived from it
 * (including function items returned by an evaluation, which keep the context
 * of their run) belong to one thread at a time.
 *
 * @author Philip Helger
 */
@Immutable
public final class CompiledXPath
{
  private final String m_sSource;
  private final StaticContext m_aStaticCtx;
  private final IExpr m_aExpr;
  // Compiled on the first evaluation, on the thread of the evaluation (whose
  // stack takes the nesting the parser accepted); never changed afterwards
  private volatile AbstractCompiledExpr m_aCompiled;
  // The free variables, computed on first use
  private volatile ICommonsOrderedSet <XdmQName> m_aFreeVariables;

  CompiledXPath (@NonNull final String sSource, @NonNull final StaticContext aStaticCtx, @NonNull final IExpr aExpr)
  {
    m_sSource = sSource;
    m_aStaticCtx = aStaticCtx;
    m_aExpr = aExpr;
  }

  /**
   * Get the source text of the expression.
   *
   * @return The expression text. Never <code>null</code>.
   */
  @NonNull
  public String getSource ()
  {
    return m_sSource;
  }

  /**
   * Get the static context the expression was compiled with.
   *
   * @return The static context. Never <code>null</code>.
   */
  @NonNull
  public StaticContext getStaticContext ()
  {
    return m_aStaticCtx;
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
   * The variables of the static context the expression uses: the names it
   * references that it does not bind itself (with <code>for</code>,
   * <code>let</code>, <code>some</code>/<code>every</code> or as parameter of
   * an inline function). A host that declares many variables on the static
   * context (e.g. every <code>sch:let</code> of a Schematron schema) can bind
   * only these on the dynamic context, or report the declared ones no
   * expression uses. Computed on the first call.
   *
   * @return The free variable names in the order of their first reference.
   *         Never <code>null</code>.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsOrderedSet <XdmQName> getFreeVariables ()
  {
    ICommonsOrderedSet <XdmQName> ret = m_aFreeVariables;
    if (ret == null)
    {
      // Concurrent first calls may each compute the same set
      ret = ExprWalker.getFreeVariables (m_aExpr);
      m_aFreeVariables = ret;
    }
    return ret.getClone ();
  }

  /**
   * Create a new root dynamic context for this expression.
   *
   * @return A fresh root dynamic context for this expression.
   */
  @NonNull
  public DynamicContext createDynamicContext ()
  {
    return new DynamicContext (m_aStaticCtx);
  }

  /**
   * @return The compiled form, compiled on the first call. Two threads may both
   *         compile it, with the same result.
   */
  @NonNull
  private AbstractCompiledExpr _getCompiled ()
  {
    AbstractCompiledExpr ret = m_aCompiled;
    if (ret == null)
      m_aCompiled = ret = XPathEvaluator.compile (m_aExpr, m_aStaticCtx);
    return ret;
  }

  /**
   * Evaluate the expression. It always sees the static context it was compiled
   * with (decimal formats, default collation, base URI, namespaces for
   * lexical QNames in function arguments), also if the dynamic context was
   * created from another static context, e.g. by a host that evaluates
   * expressions of several origins against one document.
   *
   * @param aCtx
   *        The dynamic context with focus, variables and the run-wide state.
   * @return The result.
   */
  @NonNull
  public XdmSequence evaluate (@NonNull final DynamicContext aCtx)
  {
    final DynamicContext aRealCtx = aCtx.getStaticContext () == m_aStaticCtx ? aCtx : aCtx.withStaticContext (m_aStaticCtx);
    return XPathEvaluator.evaluate (_getCompiled (), aRealCtx);
  }

  /**
   * Explain how the expression was compiled: one node per compiled node with the expression as
   * text and the fast paths it takes (early exit, the name index, candidate and position
   * predicates, the memo of calls and filters, kept values, how variables are looked up). The
   * explanation describes the compiled form that {@link #evaluate(DynamicContext)} uses; it costs
   * nothing at run time and changes nothing an evaluation reads.
   *
   * @return The explanation, an <code>xpath</code> node with the source as attribute and the
   *         explanation of the expression as its only child. Never <code>null</code>.
   * @since 0.6.0
   */
  @NonNull
  public ExplainNode explain ()
  {
    final ExplainNode ret = new ExplainNode ("xpath");
    ret.setAttribute ("source", m_sSource);
    XPathEvaluator.explain (_getCompiled (), m_aStaticCtx, ret);
    return ret;
  }

  /**
   * The effective boolean value of the expression, with the static context as
   * in {@link #evaluate(DynamicContext)}. Paths and filter expressions stop at
   * the first decisive item
   * ({@link XPathEvaluator#evaluateEffectiveBooleanValue(IExpr, DynamicContext)}).
   *
   * @param aCtx
   *        The dynamic context with focus, variables and the run-wide state.
   * @return The effective boolean value.
   */
  public boolean evaluateEffectiveBooleanValue (@NonNull final DynamicContext aCtx)
  {
    final DynamicContext aRealCtx = aCtx.getStaticContext () == m_aStaticCtx ? aCtx : aCtx.withStaticContext (m_aStaticCtx);
    return XPathEvaluator.evaluateEffectiveBooleanValue (_getCompiled (), aRealCtx);
  }
}
