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
import com.helger.annotation.style.VisibleForTesting;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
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
    private final boolean m_bUsesRoot;

    private Plan (final boolean bEligible, final boolean bUsesFocus, final boolean bUsesRoot)
    {
      m_bEligible = bEligible;
      m_bUsesFocus = bUsesFocus;
      m_bUsesRoot = bUsesRoot;
    }

    /** @return <code>true</code> if the expression is kept per run. */
    boolean isEligible ()
    {
      return m_bEligible;
    }

    /**
     * @return <code>true</code> if the expression reads the focus, so that it is only kept at the
     *         focus of the innermost loop.
     */
    boolean isUsesFocus ()
    {
      return m_bUsesFocus;
    }

    /**
     * @return <code>true</code> if the expression reads the focus only through absolute paths, so
     *         that it is kept per root of the context node, wherever it is evaluated.
     */
    boolean isUsesRoot ()
    {
      return m_bUsesRoot;
    }
  }

  /**
   * The variables a call or filter references, resolved once when it is compiled: the name of each
   * and its slot if it is bound by slot (<code>null</code> otherwise), so that the tokens are read
   * without a lookup by name.
   */
  @Immutable
  static final class Variables
  {
    private final XdmQName [] m_aNames;
    private final VariableSlot [] m_aSlots;

    private Variables (@NonNull final XdmQName [] aNames, @NonNull final VariableSlot [] aSlots)
    {
      m_aNames = aNames;
      m_aSlots = aSlots;
    }

    /**
     * @param aNames
     *        The names of the variables. Not copied.
     * @param aSlots
     *        The slot of each variable, <code>null</code> for one bound by name. Not copied.
     * @return The variables.
     */
    @NonNull
    static Variables of (@NonNull final XdmQName [] aNames, @NonNull final VariableSlot [] aSlots)
    {
      return new Variables (aNames, aSlots);
    }
  }

  /**
   * The last value of a call, with what it was computed for and the number of evaluations in a row
   * that did not find the value kept before it.
   */
  @Immutable
  private record Entry (@NonNull StaticContext staticContext,
                        @Nullable IXdmItem item,
                        @NonNull Object [] tokens,
                        @NonNull XdmSequence value,
                        int misses)
  {}

  private static final Object [] NO_TOKENS = new Object [0];
  /** The plan of a call that is never memoised. */
  private static final Plan NO_PLAN = new Plan (false, false, false);
  /**
   * The evaluations in a row that do not find the kept value after which an expression is no longer
   * memoised in the run: its variables change on every evaluation (a recursion over an index), and
   * the bookkeeping costs more than it saves.
   */
  static final int MAX_MISSES = 32;
  /**
   * The most expressions a call or filter may contain to be memoised: deciding whether it may be
   * walks its tree, so without a bound n nested calls (<code>abs(abs(...))</code>, a long arrow
   * chain) cost n<sup>2</sup>. The calls inside a larger one are still memoised on their own.
   */
  static final int MAX_EXPRESSIONS = 256;
  /** The memo entry of an expression that is no longer memoised in the run. */
  private static final Object NOT_MEMOISED = new Object ();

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

  /**
   * @return <code>true</code> if a static call resolves to a pure host function (see
   *         {@link com.helger.phoxtrot.xpath.fn.IXPathFunction#isDeterministic()}), such as a pure
   *         stylesheet function.
   */
  static boolean isPureHostCall (final IExpr.@NonNull FunctionCallExpr aCall, @NonNull final FunctionLibrary aLibrary)
  {
    final FunctionDef aDef = aCall.site ().getFunction (aLibrary, aCall.name (), aCall.args ().size ());
    return aDef != null && aDef.getImpl ().isDeterministic ();
  }

  /**
   * @return <code>true</code> for a literal or a sequence of literals (also nested), whose value
   *         the evaluator keeps.
   */
  static boolean isConstantRecursive (@NonNull final IExpr aExpr)
  {
    if (aExpr instanceof IExpr.LiteralExpr)
      return true;
    if (!(aExpr instanceof final IExpr.SequenceExpr aSequence))
      return false;
    for (final IExpr aItem : aSequence.items ())
      if (!isConstantRecursive (aItem))
        return false;
    return true;
  }

  /**
   * An argument that costs more than a lookup: anything but a literal, a sequence of literals, a
   * variable or <code>.</code>.
   */
  private static boolean _hasWork (final IExpr.@NonNull FunctionCallExpr aCall)
  {
    for (final IExpr aArg : aCall.args ())
      if (!isConstantRecursive (aArg) && !(aArg instanceof IExpr.VarRefExpr) && !(aArg instanceof IExpr.ContextItemExpr))
        return true;
    return false;
  }

  /** The plan of an expression that is determined by the context item and its variables. */
  @NonNull
  private static Plan _createEligiblePlan (@NonNull final IExpr aExpr, @NonNull final FunctionLibrary aLibrary)
  {
    if (ExprWalker.isOuterFocusIndependent (aExpr, x -> _isBuiltIn (x, aLibrary), x -> isPureHostCall (x, aLibrary)))
      return new Plan (true, false, false);
    // Optimisation: (//item)[last()] in a predicate is kept per document, not evaluated per node
    if (ExprWalker.isOuterFocusRootOnly (aExpr, x -> _isBuiltIn (x, aLibrary), x -> isPureHostCall (x, aLibrary)))
      return new Plan (true, false, true);
    return new Plan (true, true, false);
  }

  @NonNull
  private static Plan _createPlan (final IExpr.@NonNull FunctionCallExpr aCall, @NonNull final FunctionLibrary aLibrary)
  {
    // The call of a pure host function is work of its own, also with literal arguments only
    final boolean bPureHost = isPureHostCall (aCall, aLibrary);
    if ((!bPureHost && (aCall.args ().isEmpty () || !_hasWork (aCall))) ||
        aCall.site ().hasPlaceholder (aCall.args ()) ||
        !ExprWalker.isDeterminedByContextItem (aCall, x -> _isBuiltIn (x, aLibrary), x -> isPureHostCall (x, aLibrary)))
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
    // The predicates may read position() and last() of the items of the filter
    if (!bWork ||
        !ExprWalker.isFilterDeterminedByContextItem (aFilter, x -> _isBuiltIn (x, aLibrary), x -> isPureHostCall (x, aLibrary)))
      return NO_PLAN;
    return _createEligiblePlan (aFilter, aLibrary);
  }

  /**
   * @param aCall
   *        The call.
   * @return The function that creates the plan of the call for a function
   *         library, to be kept with the compiled call.
   */
  /**
   * @return <code>true</code> if the expression has too many expressions to be memoised (see
   *         {@link #MAX_EXPRESSIONS}).
   */
  static boolean isTooLarge (@NonNull final IExpr aExpr)
  {
    return ExprWalker.hasMoreExpressionsThan (aExpr, MAX_EXPRESSIONS);
  }

  @NonNull
  static Function <FunctionLibrary, Object> createPlanCreator (final IExpr.@NonNull FunctionCallExpr aCall)
  {
    // Optimisation: a call over a large tree is not analysed (linear time for deep nesting)
    if (isTooLarge (aCall))
      return x -> NO_PLAN;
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
    // Optimisation: a filter over a large tree is not analysed (linear time for deep nesting)
    if (isTooLarge (aFilter))
      return x -> NO_PLAN;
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
                                   @Nullable final VariableSlot aSlot,
                                   @NonNull final DynamicContext aCtx)
  {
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
   * @param aCtx
   *        A dynamic context of the run.
   * @param aExpr
   *        A call or filter expression.
   * @return <code>true</code> if the expression is no longer memoised in the run, after
   *         {@link #MAX_MISSES} evaluations in a row did not find the kept value.
   */
  @VisibleForTesting
  static boolean isMemoStopped (@NonNull final DynamicContext aCtx, @NonNull final IExpr aExpr)
  {
    return aCtx.getRunMemo ().get (aExpr) == NOT_MEMOISED;
  }

  /**
   * Evaluate a call or filter with the memo: the kept value if it was computed for the same static
   * context, variable bindings and (if it reads the focus) context item, otherwise the evaluation,
   * which is then kept. After {@link #MAX_MISSES} evaluations in a row that do not find the kept
   * value, the expression is evaluated without the memo for the rest of the run.
   *
   * @param aPlan
   *        The plan from one of the <code>getApplicablePlan</code> methods.
   * @param aExpr
   *        The call or filter expression, the key of the memo (by identity).
   * @param aVariables
   *        The variables of the expression with their slots.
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
                               @NonNull final Variables aVariables,
                               @NonNull final DynamicContext aCtx,
                               @NonNull final Function <DynamicContext, XdmSequence> aEval)
  {
    final Map <Object, Object> aMemo = aCtx.getRunMemo ();
    final Object aKept = aMemo.get (aExpr);
    // Optimisation: an expression that keeps missing is evaluated without the bookkeeping
    if (aKept == NOT_MEMOISED)
      return aEval.apply (aCtx);
    final XdmQName [] aNames = aVariables.m_aNames;
    final VariableSlot [] aSlots = aVariables.m_aSlots;
    final StaticContext aStatic = aCtx.getStaticContext ();
    final IXdmItem aItem;
    if (aPlan.m_bUsesFocus)
      aItem = aCtx.getContextItem ();
    else
      if (aPlan.m_bUsesRoot)
      {
        // The root of a node (an absolute path of another item raises its error, never kept)
        final IXdmItem aContextItem = aCtx.getContextItem ();
        aItem = aContextItem instanceof final IXdmNode aNode ? aNode.getRoot () : aContextItem;
      }
      else
        aItem = null;
    final Entry aEntry = aKept instanceof final Entry aE ? aE : null;
    if (aEntry != null && aEntry.staticContext () == aStatic && aEntry.item () == aItem)
    {
      // Optimisation: the tokens are compared as they are looked up, so a hit allocates nothing
      boolean bSame = true;
      for (int i = 0; i < aNames.length; ++i)
        if (aEntry.tokens ()[i] != _getToken (aNames[i], aSlots[i], aCtx))
        {
          bSame = false;
          break;
        }
      if (bSame)
      {
        // A hit ends a row of misses
        if (aEntry.misses () > 0)
          aMemo.put (aExpr, new Entry (aStatic, aItem, aEntry.tokens (), aEntry.value (), 0));
        return aEntry.value ();
      }
    }
    final int nMisses = aEntry == null ? 0 : aEntry.misses () + 1;
    if (nMisses >= MAX_MISSES)
    {
      aMemo.put (aExpr, NOT_MEMOISED);
      return aEval.apply (aCtx);
    }
    // Optimisation: an expression without variables shares one empty token array
    final Object [] aTokens = aNames.length == 0 ? NO_TOKENS : new Object [aNames.length];
    for (int i = 0; i < aNames.length; ++i)
      aTokens[i] = _getToken (aNames[i], aSlots[i], aCtx);
    final XdmSequence ret = aEval.apply (aCtx);
    aMemo.put (aExpr, new Entry (aStatic, aItem, aTokens, ret, nMisses));
    return ret;
  }
}
