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

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.phoxtrot.xpath.ExplainNode;
import com.helger.phoxtrot.xpath.ast.ExprPrinter;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;

/**
 * The state of one explanation of a compiled expression (see
 * {@link XPathEvaluator#explain(AbstractCompiledExpr, StaticContext, ExplainNode)}): a dynamic
 * context without focus for the decisions that read the static context, and the depth of the
 * explanation, which is limited because the compiled tree is walked on the caller's stack.
 *
 * @author Philip Helger
 */
@NotThreadSafe
final class ExplainContext
{
  /** Below this depth the compiled nodes are not explained further. */
  static final int MAX_DEPTH = 200;

  private final DynamicContext m_aCtx;
  private int m_nDepth;

  ExplainContext (@NonNull final StaticContext aStaticCtx)
  {
    m_aCtx = new DynamicContext (aStaticCtx);
  }

  /**
   * @return A dynamic context of the static context of the expression, without focus and
   *         variables, for the decisions that depend on the static context (function resolution,
   *         XPath 1.0 compatibility mode). Never <code>null</code>.
   */
  @NonNull
  DynamicContext getDynamicContext ()
  {
    return m_aCtx;
  }

  /**
   * Add the explanation of a compiled node as a child: its name, its role in the parent, the
   * expression as text and what {@link AbstractCompiledExpr#explainContent(ExplainContext, ExplainNode)}
   * adds. Below {@link #MAX_DEPTH} only the name, role and expression are given, with
   * <code>truncated="true"</code>.
   *
   * @param aExpr
   *        The compiled node.
   * @param aParent
   *        The explanation node to add to.
   * @param sRole
   *        The role of the node in its parent, e.g. <code>predicate</code> or <code>arg</code>;
   *        <code>null</code> for none.
   * @return The new explanation node. Never <code>null</code>.
   */
  @NonNull
  ExplainNode add (@NonNull final AbstractCompiledExpr aExpr, @NonNull final ExplainNode aParent, @Nullable final String sRole)
  {
    final ExplainNode aNode = aParent.addChild (aExpr.getExplainName ());
    aNode.setAttribute ("role", sRole);
    aNode.setAttribute ("expr", ExprPrinter.getAsString (aExpr.getExpression ()));
    if (m_nDepth >= MAX_DEPTH)
    {
      aNode.setAttribute ("truncated", "true");
      return aNode;
    }
    m_nDepth++;
    try
    {
      aExpr.explainContent (this, aNode);
    }
    finally
    {
      m_nDepth--;
    }
    return aNode;
  }
}
