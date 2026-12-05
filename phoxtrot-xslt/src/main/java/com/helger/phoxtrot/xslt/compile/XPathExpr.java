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

import com.helger.annotation.concurrent.Immutable;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xpath.ExplainNode;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.eval.AbstractCompiledExpr;
import com.helger.phoxtrot.xpath.eval.XPathEvaluator;
import com.helger.phoxtrot.xpath.ops.Atomizer;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.runtime.XsltContext;
import com.helger.phoxtrot.xslt.tree.XslElement;

/**
 * An XPath expression written in a stylesheet, compiled with the static
 * context of its element (namespaces, xpath-default-namespace, variables in
 * scope, ...). Immutable.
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
   */
  public XPathExpr (@NonNull final String sSource,
                    @NonNull final IExpr aExpr,
                    @NonNull final StaticContext aStaticContext,
                    @NonNull final XslElement aElement)
  {
    m_sSource = sSource;
    m_aExpr = aExpr;
    m_aCompiled = XPathEvaluator.compile (aExpr, aStaticContext);
    m_aStaticContext = aStaticContext;
    m_aElement = aElement;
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
   * Evaluate the expression against the dynamic context of the run (focus,
   * local variables), using the static context it was compiled with.
   *
   * @param aCtx
   *        Run-time context.
   * @return The value.
   */
  @NonNull
  public XdmSequence evaluate (@NonNull final XsltContext aCtx)
  {
    return XPathEvaluator.evaluate (m_aCompiled, aCtx.getDynamicContextFor (m_aStaticContext));
  }

  /**
   * Evaluate the expression to its effective boolean value.
   *
   * @param aCtx
   *        Run-time context.
   * @return The effective boolean value, evaluated with early exit
   *         ({@link XPathEvaluator#evaluateEffectiveBooleanValue(IExpr, DynamicContext)}).
   */
  public boolean evaluateBoolean (@NonNull final XsltContext aCtx)
  {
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
