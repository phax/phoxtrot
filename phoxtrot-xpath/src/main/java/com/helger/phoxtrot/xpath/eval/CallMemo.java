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

import java.util.Map;
import java.util.function.Function;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.ast.ExprWalker;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.context.VariableFrame;
import com.helger.phoxtrot.xpath.context.VariableSlot;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary.FunctionDef;
import com.helger.phoxtrot.xpath.fn.MemoPlanHolder;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Memoisation of static calls of built-in functions and of filter expressions whose value is
 * determined by the context item and the variables they reference (loop-invariant hoisting,
 * evaluated on first use): such a call or filter in a predicate, in the body of a
 * <code>for</code>, <code>some</code> or <code>every</code> expression or in an XSLT loop is
 * computed once and reused while neither the bindings of its variables nor (if it reads the focus)
 * the context item change, e.g. <code>normalize-space($item/a/b)</code> in the predicate of
 * <code>//x[normalize-space(c) = normalize-space($item/a/b)]</code>,
 * <code>normalize-space(a/b)</code> in <code>some $p in //c satisfies normalize-space($p) =
 * normalize-space(a/b)</code>, or <code>$all[@name = $last]</code> and
 * <code>count($all[@name])</code> in the body of an <code>xsl:for-each</code> with
 * <code>$all</code> and <code>$last</code> bound outside it.
 * <ul>
 * <li>Only calls that {@link ExprWalker#isDeterminedByContextItem(IExpr, java.util.function.Predicate)}
 * accepts, with every static call inside resolving to the implementation of
 * {@link FunctionLibrary#getDefault()}, and with an argument that is more than a literal, a
 * variable or the context item (otherwise the lookup costs as much as the call). The same for a
 * filter expression with a predicate that is no literal.</li>
 * <li>Whether a call or filter reads the focus is decided by
 * {@link ExprWalker#isOuterFocusIndependent(IExpr, java.util.function.Predicate)}: the predicates
 * of a filter read the focus of its items, not that of the expression.</li>
 * <li>A call or filter that does not read the focus is reused for the same bindings of its variables and the
 * same static context, wherever it is evaluated. A call that reads the focus only within the
 * innermost loop and with the loop's context item ({@link DynamicContext#getLoopFocus()}), where
 * the focus does not change between iterations; in a predicate inside the loop the focus is
 * another item and nothing is looked up.</li>
 * <li>One value is kept per call or filter expression and run (the last one); an error is not kept, so the
 * next evaluation raises it again.</li>
 * </ul>
 *
 * @author Philip Helger
 */
@Immutable
final class CallMemo
{
  /** What is known about one call site, for one function library state. */
  @Immutable
  static final class Plan
  {
    private final boolean m_bEligible;
    private final boolean m_bUsesFocus;
    private final XdmQName [] m_aVariables;

    private Plan (final boolean bEligible, final boolean bUsesFocus, @NonNull final XdmQName [] aVariables)
    {
      m_bEligible = bEligible;
      m_bUsesFocus = bUsesFocus;
      m_aVariables = aVariables;
    }
  }

  /** The last value of a call, with what it was computed for. */
  @Immutable
  private record Entry (@NonNull StaticContext staticContext, @Nullable IXdmItem item, @NonNull Object [] tokens, @NonNull XdmSequence value)
  {}

  private static final XdmQName [] NO_VARIABLES = new XdmQName [0];
  private static final Object [] NO_TOKENS = new Object [0];
  /** The plan of a call that is never memoised. */
  private static final Plan NO_PLAN = new Plan (false, false, NO_VARIABLES);

  private CallMemo ()
  {}

  private static boolean _isBuiltIn (final IExpr.@NonNull FunctionCallExpr aCall, @NonNull final FunctionLibrary aLibrary)
  {
    final int nArity = aCall.args ().size ();
    final FunctionDef aDef = aCall.site ().getFunction (aLibrary, aCall.name (), nArity);
    if (aDef == null)
      return false;
    final FunctionDef aDefault = FunctionLibrary.getDefault ().getFunction (aCall.name (), nArity);
    return aDefault != null && aDefault.getImpl () == aDef.getImpl ();
  }

  /** An argument that costs more than a lookup: anything but a literal, a variable or <code>.</code>. */
  private static boolean _hasWork (final IExpr.@NonNull FunctionCallExpr aCall)
  {
    for (final IExpr aArg : aCall.args ())
      if (!(aArg instanceof IExpr.LiteralExpr) && !(aArg instanceof IExpr.VarRefExpr) && !(aArg instanceof IExpr.ContextItemExpr))
        return true;
    return false;
  }

  /** The plan of an expression that is determined by the context item and its variables. */
  @NonNull
  private static Plan _createEligiblePlan (@NonNull final IExpr aExpr, @NonNull final FunctionLibrary aLibrary)
  {
    final boolean bUsesFocus = !ExprWalker.isOuterFocusIndependent (aExpr, x -> _isBuiltIn (x, aLibrary));
    final ICommonsSet <XdmQName> aVariables = ExprWalker.getAllVariableReferences (aExpr);
    return new Plan (true, bUsesFocus, aVariables.toArray (new XdmQName [aVariables.size ()]));
  }

  @NonNull
  private static Plan _createPlan (final IExpr.@NonNull FunctionCallExpr aCall, @NonNull final FunctionLibrary aLibrary)
  {
    if (aCall.args ().isEmpty () ||
        !_hasWork (aCall) ||
        aCall.site ().hasPlaceholder (aCall.args ()) ||
        !ExprWalker.isDeterminedByContextItem (aCall, x -> _isBuiltIn (x, aLibrary)))
      return NO_PLAN;
    return _createEligiblePlan (aCall, aLibrary);
  }

  @NonNull
  private static Plan _createFilterPlan (final IExpr.@NonNull FilterExpr aFilter, @NonNull final FunctionLibrary aLibrary)
  {
    // Literal predicates ($x[1]) cost less than the lookup
    boolean bWork = false;
    for (final IExpr aPredicate : aFilter.predicates ())
      if (!(aPredicate instanceof IExpr.LiteralExpr))
      {
        bWork = true;
        break;
      }
    if (!bWork || !ExprWalker.isDeterminedByContextItem (aFilter, x -> _isBuiltIn (x, aLibrary)))
      return NO_PLAN;
    return _createEligiblePlan (aFilter, aLibrary);
  }

  /**
   * @param aCall
   *        The call.
   * @return The function that creates the plan of the call for a function
   *         library, to be kept with the compiled call.
   */
  @NonNull
  static Function <FunctionLibrary, Object> createPlanCreator (final IExpr.@NonNull FunctionCallExpr aCall)
  {
    return x -> _createPlan (aCall, x);
  }

  /**
   * @param aFilter
   *        The filter expression.
   * @return The function that creates the plan of the filter for a function library, to be kept
   *         with the compiled filter.
   */
  @NonNull
  static Function <FunctionLibrary, Object> createPlanCreator (final IExpr.@NonNull FilterExpr aFilter)
  {
    return x -> _createFilterPlan (aFilter, x);
  }

  /**
   * @return The plan if it is applicable in this context: eligible, and for a plan that reads the
   *         focus only at the focus of the innermost loop. Otherwise <code>null</code>.
   */
  @Nullable
  private static Plan _getIfApplicable (@NonNull final Plan aPlan, @NonNull final DynamicContext aCtx)
  {
    if (!aPlan.m_bEligible)
      return null;
    if (aPlan.m_bUsesFocus)
    {
      // Only where the focus stays the same between evaluations: the loop body at its own focus
      final IXdmItem aItem = aCtx.getContextItem ();
      if (aItem == null || aItem != aCtx.getLoopFocus ())
        return null;
    }
    return aPlan;
  }

  /**
   * @param aCall
   *        The call.
   * @param aPlanCreator
   *        Creates the plan of the call for a function library, from
   *        {@link #createPlanCreator(IExpr.FunctionCallExpr)}; kept by the
   *        caller, so that no function object is created per evaluation.
   * @param aCtx
   *        The dynamic context of its evaluation.
   * @return The plan if the call is memoised in this context, else <code>null</code>.
   */
  @Nullable
  static Plan getApplicablePlan (final IExpr.@NonNull FunctionCallExpr aCall,
                                 @NonNull final Function <FunctionLibrary, Object> aPlanCreator,
                                 @NonNull final DynamicContext aCtx)
  {
    final Plan aPlan = (Plan) aCall.site ().getMemoPlan (aCtx.getStaticContext ().getFunctionLibrary (), aPlanCreator);
    return _getIfApplicable (aPlan, aCtx);
  }

  /**
   * @param aHolder
   *        The plan holder of a filter expression.
   * @param aPlanCreator
   *        Creates the plan of the filter for a function library, from
   *        {@link #createPlanCreator(IExpr.FilterExpr)}; kept by the caller.
   * @param aCtx
   *        The dynamic context of its evaluation.
   * @return The plan if the filter is memoised in this context, else <code>null</code>.
   */
  @Nullable
  static Plan getApplicablePlan (@NonNull final MemoPlanHolder aHolder,
                                 @NonNull final Function <FunctionLibrary, Object> aPlanCreator,
                                 @NonNull final DynamicContext aCtx)
  {
    final Plan aPlan = (Plan) aHolder.getPlan (aCtx.getStaticContext ().getFunctionLibrary (), aPlanCreator);
    return _getIfApplicable (aPlan, aCtx);
  }

  /**
   * @return The identity token of the binding of a variable: for a variable bound by slot the
   *         value in the slot (a new binding is a new value object), otherwise the token of the
   *         dynamic context.
   */
  @NonNull
  private static Object _getToken (@NonNull final XdmQName aName,
                                   @Nullable final Map <XdmQName, VariableSlot> aFrameVariables,
                                   @NonNull final DynamicContext aCtx)
  {
    final VariableSlot aSlot = aFrameVariables == null ? null : aFrameVariables.get (aName);
    if (aSlot != null)
    {
      // A slot of the host frame or of the frame of the expression's own variables
      VariableFrame aFrame = aCtx.getFrame ();
      if (aFrame == null || aFrame.getLayout () != aSlot.layout ())
        aFrame = aCtx.getLocalFrame ();
      if (aFrame != null && aFrame.getLayout () == aSlot.layout ())
      {
        final Object aToken = aFrame.getToken (aSlot.index ());
        if (aToken != null)
          return aToken;
      }
    }
    return aCtx.getVariableToken (aName);
  }

  /**
   * Evaluate a call or filter with the memo: the kept value if it was computed for the same static
   * context, variable bindings and (if it reads the focus) context item, otherwise the evaluation,
   * which is then kept.
   *
   * @param aPlan
   *        The plan from one of the <code>getApplicablePlan</code> methods.
   * @param aExpr
   *        The call or filter expression, the key of the memo (by identity).
   * @param aFrameVariables
   *        The variables of the expression that are bound by slot, <code>null</code> for none.
   * @param aCtx
   *        The dynamic context.
   * @param aEval
   *        Evaluates the expression in the given context; kept by the caller, so
   *        that no function object is created per evaluation.
   * @return The value of the expression.
   */
  @NonNull
  static XdmSequence evaluate (@NonNull final Plan aPlan,
                               @NonNull final IExpr aExpr,
                               @Nullable final Map <XdmQName, VariableSlot> aFrameVariables,
                               @NonNull final DynamicContext aCtx,
                               @NonNull final Function <DynamicContext, XdmSequence> aEval)
  {
    final XdmQName [] aVariables = aPlan.m_aVariables;
    final StaticContext aStatic = aCtx.getStaticContext ();
    final IXdmItem aItem = aPlan.m_bUsesFocus ? aCtx.getContextItem () : null;
    final Map <Object, Object> aMemo = aCtx.getRunMemo ();
    if (aMemo.get (aExpr) instanceof final Entry aEntry && aEntry.staticContext () == aStatic && aEntry.item () == aItem)
    {
      // Optimisation: the tokens are compared as they are looked up, so a hit allocates nothing
      boolean bSame = true;
      for (int i = 0; i < aVariables.length; ++i)
        if (aEntry.tokens ()[i] != _getToken (aVariables[i], aFrameVariables, aCtx))
        {
          bSame = false;
          break;
        }
      if (bSame)
        return aEntry.value ();
    }
    // Optimisation: an expression without variables shares one empty token array
    final Object [] aTokens = aVariables.length == 0 ? NO_TOKENS : new Object [aVariables.length];
    for (int i = 0; i < aVariables.length; ++i)
      aTokens[i] = _getToken (aVariables[i], aFrameVariables, aCtx);
    final XdmSequence ret = aEval.apply (aCtx);
    aMemo.put (aExpr, new Entry (aStatic, aItem, aTokens, ret));
    return ret;
  }
}
