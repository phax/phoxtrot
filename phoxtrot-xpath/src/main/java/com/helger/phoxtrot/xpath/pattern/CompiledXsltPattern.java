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
package com.helger.phoxtrot.xpath.pattern;

import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.ReturnsMutableCopy;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.ENodeKind;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.ExplainNode;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.ast.EAxis;
import com.helger.phoxtrot.xpath.ast.EBinaryOp;
import com.helger.phoxtrot.xpath.ast.EComparisonOp;
import com.helger.phoxtrot.xpath.ast.ENodeTestKind;
import com.helger.phoxtrot.xpath.ast.ExprPrinter;
import com.helger.phoxtrot.xpath.ast.ExprWalker;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.ast.NodeTest;
import com.helger.phoxtrot.xpath.collation.CollationRegistry;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.eval.AbstractCompiledExpr;
import com.helger.phoxtrot.xpath.eval.XPathEvaluator;
import com.helger.phoxtrot.xpath.value.EAtomicType;

/**
 * The implementation of {@link XsltPattern} created by
 * {@link XsltPatternParser}. Immutable and thread-safe.
 * <p>
 * Dynamic errors during matching make the item not match (XSLT 3.0 section
 * 5.5.4), except a circularity (XTDE0640), a limit violation (XPDY0130) and a
 * cancellation, which propagate.
 *
 * @author Philip Helger
 */
@Immutable
public final class CompiledXsltPattern implements XsltPattern
{
  private final String m_sSource;
  private final IExpr m_aExpr;
  private final double m_dDefaultPriority;
  private final List <CompiledXsltPattern> m_aAlternatives;
  private final Set <IExpr> m_aPositionalPredicates;
  // The static context the pattern was parsed with, for its variables bound by
  // slot; null if unknown
  private final StaticContext m_aStaticCtx;
  // The compiled expressions the matcher evaluates, by identity
  private final Map <IExpr, AbstractCompiledExpr> m_aCompiled;
  // The paths of a pattern that is a union of paths, for the quick test of
  // canMatch, with boolean predicates of parenthesised unions distributed
  // over their paths; null for any other pattern
  private final List <IExpr.PathExpr> m_aUnionPaths;
  // Parallel to m_aUnionPaths: the precomputed last step of each path, null
  // for a path the pre-test does not decide
  private final PatternMatcher.LastStep [] m_aLastSteps;
  // Parallel to m_aUnionPaths: the direct matcher of each path, null for a
  // path that needs the general search
  private final PatternMatcher.DirectPath [] m_aDirectPaths;
  // Parallel to m_aUnionPaths: the pre-test of the last step of a path without a direct matcher,
  // null if it has none
  private final PatternMatcher.LastStepPredicates [] m_aLastStepPredicates;
  // See getFinalNames; null if not every path ends in an exact name test
  private final PatternFinalNames m_aFinalNames;
  // See getNodeKinds; null if a path is not decided by its last step
  private final Set <ENodeKind> m_aNodeKinds;
  // See getParentNames; null if not every path names the parent of the node
  private final List <XdmQName> m_aParentNames;
  private final List <List <XdmQName>> m_aRequiredElementNames;
  // See isMatchedByNodeKind
  private final boolean m_bMatchedByNodeKind;
  // See getValueConditions; empty if the pattern puts none on its nodes
  private final List <PatternValueCondition> m_aValueConditions;

  /**
   * Compile the expressions of a pattern that the matcher evaluates (the predicate pattern
   * <code>.[...]</code>, the start expressions and the predicates of the steps of its paths), by
   * identity. The pattern tree is walked iteratively through set operators and the postfix
   * expressions of parenthesised steps.
   */
  private static void _compileEvaluated (@NonNull final IExpr aPattern,
                                         @Nullable final StaticContext aStaticCtx,
                                         @NonNull final Map <IExpr, AbstractCompiledExpr> aOut)
  {
    final ICommonsList <IExpr> aStack = new CommonsArrayList <> (aPattern);
    while (aStack.isNotEmpty ())
    {
      final IExpr aCur = aStack.removeLast ();
      if (aCur instanceof final IExpr.SetExpr aSet)
      {
        aStack.add (aSet.left ());
        aStack.add (aSet.right ());
      }
      else
        if (aCur instanceof IExpr.FilterExpr)
          aOut.computeIfAbsent (aCur, x -> PatternMatcher.compile (x, aStaticCtx));
        else
          if (aCur instanceof final IExpr.PathExpr aPath)
          {
            if (aPath.start () != null)
              aOut.computeIfAbsent (aPath.start (), x -> PatternMatcher.compile (x, aStaticCtx));
            for (final IExpr.StepExpr aStep : aPath.steps ())
            {
              if (aStep.postfix () != null)
                aStack.add (aStep.postfix ());
              for (final IExpr aPred : aStep.predicates ())
                aOut.computeIfAbsent (aPred, x -> PatternMatcher.compile (x, aStaticCtx));
            }
          }
    }
  }

  /**
   * Create the pattern and collect, once, its positional predicates (see
   * {@link #_collectPositionalPredicates(IExpr, Set)}) for the matcher.
   *
   * @param sSource
   *        The pattern text as written.
   * @param aExpr
   *        The parsed pattern.
   * @param dDefaultPriority
   *        The default priority; for a top-level union the maximum of the
   *        alternatives.
   * @param aAlternatives
   *        The patterns of the top-level union alternatives, empty if there
   *        is no top-level union. Taken over, not copied.
   * @param aStaticCtx
   *        The static context the pattern was parsed with; its variables bound
   *        by slot are read by slot. May be <code>null</code>.
   */
  CompiledXsltPattern (@NonNull final String sSource,
                       @NonNull final IExpr aExpr,
                       final double dDefaultPriority,
                       @NonNull final List <CompiledXsltPattern> aAlternatives,
                       @Nullable final StaticContext aStaticCtx)
  {
    m_aStaticCtx = aStaticCtx;
    m_sSource = sSource;
    m_aExpr = aExpr;
    m_dDefaultPriority = dDefaultPriority;
    m_aAlternatives = aAlternatives;
    final Set <IExpr> aPositional = Collections.newSetFromMap (new IdentityHashMap <> ());
    _collectPositionalPredicates (aExpr, aPositional);
    m_aPositionalPredicates = Collections.unmodifiableSet (aPositional);
    // Optimisation: a parenthesised union with boolean predicates is matched as a union of its
    // paths, so that it gets final names (rule and key indexes) and direct matchers
    final List <IExpr.PathExpr> aDistributed = _getUnionPaths (aExpr, true);
    m_aUnionPaths = aDistributed != null ? aDistributed : _getUnionPaths (aExpr, false);
    if (m_aUnionPaths == null)
    {
      m_aLastSteps = null;
      m_aDirectPaths = null;
      m_aLastStepPredicates = null;
    }
    else
    {
      m_aLastSteps = new PatternMatcher.LastStep [m_aUnionPaths.size ()];
      m_aDirectPaths = new PatternMatcher.DirectPath [m_aUnionPaths.size ()];
      m_aLastStepPredicates = new PatternMatcher.LastStepPredicates [m_aUnionPaths.size ()];
      for (int i = 0; i < m_aLastSteps.length; ++i)
      {
        m_aLastSteps[i] = PatternMatcher.getLastStep (m_aUnionPaths.get (i));
        m_aDirectPaths[i] = PatternMatcher.getDirectPath (m_aUnionPaths.get (i), aStaticCtx);
        if (m_aDirectPaths[i] == null)
          m_aLastStepPredicates[i] = PatternMatcher.getLastStepPredicates (m_aUnionPaths.get (i), aStaticCtx);
      }
    }
    m_aFinalNames = m_aUnionPaths == null ? null : _getFinalNames (m_aUnionPaths);
    m_aNodeKinds = m_aUnionPaths == null ? null : _getNodeKinds (m_aUnionPaths, m_aLastSteps);
    m_aParentNames = m_aUnionPaths == null ? null : _getParentNames (m_aUnionPaths);
    m_aRequiredElementNames = m_aUnionPaths == null ? null : _getRequiredElementNames (m_aUnionPaths);
    m_bMatchedByNodeKind = m_aUnionPaths != null && m_aNodeKinds != null && _isMatchedByNodeKind (m_aUnionPaths, m_aDirectPaths);
    m_aValueConditions = m_aUnionPaths == null ? List.of () : _getValueConditions (m_aUnionPaths, aStaticCtx);
    final Map <IExpr, AbstractCompiledExpr> aCompiled = new IdentityHashMap <> ();
    _compileEvaluated (aExpr, aStaticCtx, aCompiled);
    if (m_aUnionPaths != null)
      for (final IExpr.PathExpr aPath : m_aUnionPaths)
        _compileEvaluated (aPath, aStaticCtx, aCompiled);
    m_aCompiled = Collections.unmodifiableMap (aCompiled);
  }

  /**
   * A part of a pattern still to be split into union paths, with the predicates of the enclosing
   * parenthesised unions that are distributed over its paths (in the order they apply).
   */
  @Immutable
  private record PendingPart (@NonNull IExpr expr, @NonNull List <IExpr> predicates)
  {}

  /**
   * @return <code>true</code> if the path is a single parenthesised step (<code>(P1 | ... |
   *         Pn)[q1]...[qk]</code>, k &ge; 0) whose predicates all pass
   *         {@link ExprWalker#isFocusFreeBoolean(IExpr)}.
   */
  private static boolean _isDistributable (final IExpr.@NonNull PathExpr aPath)
  {
    if (aPath.start () != null || aPath.absolute () || aPath.steps ().size () != 1)
      return false;
    final IExpr.StepExpr aStep = aPath.steps ().getFirst ();
    if (aStep.postfix () == null)
      return false;
    for (final IExpr aPred : aStep.predicates ())
      if (!ExprWalker.isFocusFreeBoolean (aPred))
        return false;
    return true;
  }

  /**
   * @return The path with the predicates appended to its last step, or <code>null</code> if it has
   *         no steps or ends in a parenthesised step.
   */
  private static IExpr.@Nullable PathExpr _getWithPredicates (final IExpr.@NonNull PathExpr aPath,
                                                              @NonNull final List <IExpr> aPredicates)
  {
    if (aPredicates.isEmpty ())
      return aPath;
    final List <IExpr.StepExpr> aSteps = aPath.steps ();
    if (aSteps.isEmpty ())
      return null;
    final IExpr.StepExpr aLast = aSteps.getLast ();
    if (aLast.postfix () != null)
      return null;
    final ICommonsList <IExpr> aAllPredicates = new CommonsArrayList <> (aLast.predicates ());
    aAllPredicates.addAll (aPredicates);
    final ICommonsList <IExpr.StepExpr> aNewSteps = new CommonsArrayList <> (aSteps);
    aNewSteps.set (aNewSteps.size () - 1,
                   new IExpr.StepExpr (aLast.axis (), aLast.axisExplicit (), aLast.test (), aAllPredicates, null));
    return new IExpr.PathExpr (aPath.start (), aPath.absolute (), aNewSteps);
  }

  /**
   * The alternatives of a pattern that consists only of path patterns joined by top-level or
   * nested unions, walked iteratively from left to right.
   * <p>
   * With distribution, a path that is a parenthesised union with predicates that are never read as
   * a position (see {@link #_isDistributable(IExpr.PathExpr)}) is opened:
   * <code>(P1 | ... | Pn)[q1]...[qk]</code> becomes <code>P1[q1]...[qk] | ... |
   * Pn[q1]...[qk]</code>, the predicates appended to the last step of each path. Both select the
   * nodes that some <code>Pi</code> selects and for which every <code>qj</code> is true with the
   * node as context item, since such a predicate has the same value at every position.
   *
   * @param aPattern
   *        The parsed pattern.
   * @param bDistribute
   *        <code>true</code> to open parenthesised unions.
   * @return The paths, or <code>null</code> if the pattern contains anything else (a predicate
   *         pattern, an intersection or a difference) or, with distribution, if a path inside a
   *         parenthesised union with predicates cannot take them (no steps, or a parenthesised last
   *         step).
   */
  @Nullable
  private static List <IExpr.PathExpr> _getUnionPaths (@NonNull final IExpr aPattern, final boolean bDistribute)
  {
    final ICommonsList <IExpr.PathExpr> ret = new CommonsArrayList <> ();
    final ICommonsList <PendingPart> aStack = new CommonsArrayList <> (new PendingPart (aPattern, List.of ()));
    while (aStack.isNotEmpty ())
    {
      final PendingPart aCur = aStack.removeLast ();
      if (aCur.expr () instanceof final IExpr.SetExpr aSet && aSet.op () == IExpr.SetExpr.ESetOp.UNION)
      {
        aStack.add (new PendingPart (aSet.right (), aCur.predicates ()));
        aStack.add (new PendingPart (aSet.left (), aCur.predicates ()));
      }
      else
        if (aCur.expr () instanceof final IExpr.PathExpr aPath)
        {
          if (bDistribute && _isDistributable (aPath))
          {
            // The predicates of the inner parentheses apply first
            final IExpr.StepExpr aStep = aPath.steps ().getFirst ();
            final ICommonsList <IExpr> aPredicates = new CommonsArrayList <> (aStep.predicates ());
            aPredicates.addAll (aCur.predicates ());
            aStack.add (new PendingPart (aStep.postfix (), aPredicates));
          }
          else
          {
            final IExpr.PathExpr aWith = _getWithPredicates (aPath, aCur.predicates ());
            if (aWith == null)
              return null;
            ret.add (aWith);
          }
        }
        else
          return null;
    }
    return Collections.unmodifiableList (ret);
  }

  /**
   * The node kinds the paths of a union pattern can match (see {@link #getNodeKinds()}): the kinds
   * the last step of each path can select, and for the path <code>/</code> the document node.
   *
   * @param aPaths
   *        The paths of a union pattern.
   * @param aLastSteps
   *        Parallel to the paths: their last steps, <code>null</code> for a path without one.
   * @return The kinds (unmodifiable), or <code>null</code> if a path other than <code>/</code> has
   *         no last step.
   */
  @Nullable
  private static Set <ENodeKind> _getNodeKinds (@NonNull final List <IExpr.PathExpr> aPaths,
                                                final PatternMatcher.@NonNull LastStep [] aLastSteps)
  {
    final EnumSet <ENodeKind> ret = EnumSet.noneOf (ENodeKind.class);
    for (int i = 0; i < aLastSteps.length; ++i)
    {
      final PatternMatcher.LastStep aLast = aLastSteps[i];
      if (aLast != null)
        ret.addAll (aLast.getSelectableKinds ());
      else
      {
        final IExpr.PathExpr aPath = aPaths.get (i);
        // "/" only matches a parentless document node
        if (aPath.start () != null || !aPath.absolute () || !aPath.steps ().isEmpty ())
          return null;
        ret.add (ENodeKind.DOCUMENT);
      }
    }
    return Collections.unmodifiableSet (ret);
  }

  /**
   * @return <code>true</code> if the node test accepts every node of the kinds a step on the child or
   *         attribute axis can select with it: a name test <code>*</code>, <code>node()</code>,
   *         <code>text()</code>, <code>comment()</code>, <code>processing-instruction()</code>
   *         without a name, <code>element()</code> and <code>attribute()</code> without name and type
   *         (see {@link PatternMatcher#getSelectableKinds(EAxis, NodeTest, ENodeKind)}).
   */
  private static boolean _isKindOnlyTest (@NonNull final NodeTest aTest)
  {
    return switch (aTest.kind ())
    {
      case NAME -> aTest.anyName ();
      case ANY_NODE, TEXT, COMMENT -> true;
      case PROCESSING_INSTRUCTION -> aTest.name () == null;
      case ELEMENT, ATTRIBUTE -> (aTest.anyName () || aTest.name () == null) &&
                                 aTest.typeName () == null &&
                                 aTest.typeDefinition () == null;
      default -> false;
    };
  }

  /**
   * Whether a union pattern is decided by the node kind alone (see {@link #isMatchedByNodeKind()}):
   * every path is a single relative step without predicates with a direct matcher (so its effective
   * axis is child or attribute) and a node test of {@link #_isKindOnlyTest(NodeTest)}. Its direct
   * matcher then accepts every node its last step accepts: the parent, or for a parentless node the
   * node itself, is the context node, and no predicate is evaluated.
   *
   * @param aPaths
   *        The paths of a union pattern.
   * @param aDirectPaths
   *        Parallel to the paths: their direct matchers, <code>null</code> for a path without one.
   * @return <code>true</code> if every path has this shape.
   */
  private static boolean _isMatchedByNodeKind (@NonNull final List <IExpr.PathExpr> aPaths,
                                               final PatternMatcher.@NonNull DirectPath [] aDirectPaths)
  {
    for (int i = 0; i < aDirectPaths.length; ++i)
    {
      final IExpr.PathExpr aPath = aPaths.get (i);
      if (aDirectPaths[i] == null || aPath.start () != null || aPath.absolute () || aPath.steps ().size () != 1)
        return false;
      final IExpr.StepExpr aStep = aPath.steps ().getFirst ();
      if (aStep.postfix () != null || !aStep.predicates ().isEmpty () || !_isKindOnlyTest (aStep.test ()))
        return false;
    }
    return true;
  }

  /**
   * The exact element names of the steps before the last steps of the paths (see
   * {@link #getParentNames()}): each last step must be an axis step (not parenthesised) on the
   * child or attribute axis, and the step before it an axis step on the child axis with a name
   * test without wildcard. Then the node the last step selects is a child or attribute of the
   * element that step selected.
   *
   * @param aPaths
   *        The paths of a union pattern.
   * @return The distinct names in order of appearance, or <code>null</code> if a path does not
   *         have this shape.
   */
  @Nullable
  private static List <XdmQName> _getParentNames (@NonNull final List <IExpr.PathExpr> aPaths)
  {
    final ICommonsList <XdmQName> ret = new CommonsArrayList <> ();
    for (final IExpr.PathExpr aPath : aPaths)
    {
      final List <IExpr.StepExpr> aSteps = aPath.steps ();
      if (aSteps.size () < 2)
        return null;
      final IExpr.StepExpr aLast = aSteps.get (aSteps.size () - 1);
      if (aLast.postfix () != null || (aLast.axis () != EAxis.CHILD && aLast.axis () != EAxis.ATTRIBUTE))
        return null;
      final IExpr.StepExpr aParent = aSteps.get (aSteps.size () - 2);
      if (aParent.postfix () != null || aParent.axis () != EAxis.CHILD)
        return null;
      final NodeTest aTest = aParent.test ();
      if (aTest.kind () != ENodeTestKind.NAME ||
          aTest.anyName () ||
          aTest.anyNamespace () ||
          aTest.anyLocalName () ||
          aTest.name () == null)
        return null;
      if (!ret.contains (aTest.name ()))
        ret.add (aTest.name ());
    }
    return Collections.unmodifiableList (ret);
  }

  /**
   * The exact element names of the axis steps before the last step of each path (see
   * {@link #getRequiredElementNames()}): child, descendant, descendant-or-self and self steps with
   * a name test without wildcard.
   *
   * @param aPaths
   *        The paths of a union pattern.
   * @return Per path the distinct names, or <code>null</code> if a path has none.
   */
  @Nullable
  private static List <List <XdmQName>> _getRequiredElementNames (@NonNull final List <IExpr.PathExpr> aPaths)
  {
    final ICommonsList <List <XdmQName>> ret = new CommonsArrayList <> ();
    for (final IExpr.PathExpr aPath : aPaths)
    {
      final List <IExpr.StepExpr> aSteps = aPath.steps ();
      final ICommonsList <XdmQName> aNames = new CommonsArrayList <> ();
      for (int i = 0; i < aSteps.size () - 1; ++i)
      {
        final IExpr.StepExpr aStep = aSteps.get (i);
        final EAxis eAxis = aStep.axis ();
        if (aStep.postfix () != null ||
            (eAxis != EAxis.CHILD && eAxis != EAxis.DESCENDANT && eAxis != EAxis.DESCENDANT_OR_SELF && eAxis != EAxis.SELF))
          continue;
        final NodeTest aTest = aStep.test ();
        if (aTest != null &&
            aTest.kind () == ENodeTestKind.NAME &&
            !aTest.anyName () &&
            !aTest.anyNamespace () &&
            !aTest.anyLocalName () &&
            aTest.name () != null &&
            !aNames.contains (aTest.name ()))
          aNames.add (aTest.name ());
      }
      if (aNames.isEmpty ())
        return null;
      ret.add (Collections.unmodifiableList (aNames));
    }
    return ret.isEmpty () ? null : Collections.unmodifiableList (ret);
  }

  /**
   * The exact names of the last steps of the paths (see {@link #getFinalNames()}): each last step
   * must be an axis step (not parenthesised) with a name test without wildcard on an axis whose
   * principal node kind is element (child, descendant, descendant-or-self, self) or attribute.
   *
   * @param aPaths
   *        The paths of a union pattern.
   * @return The distinct names in order of appearance, or <code>null</code> if a path does not end
   *         in such a step.
   */
  @Nullable
  private static PatternFinalNames _getFinalNames (@NonNull final List <IExpr.PathExpr> aPaths)
  {
    final ICommonsList <XdmQName> aElements = new CommonsArrayList <> ();
    final ICommonsList <XdmQName> aAttributes = new CommonsArrayList <> ();
    for (final IExpr.PathExpr aPath : aPaths)
    {
      final List <IExpr.StepExpr> aSteps = aPath.steps ();
      if (aSteps.isEmpty ())
        return null;
      final IExpr.StepExpr aLast = aSteps.get (aSteps.size () - 1);
      if (aLast.postfix () != null)
        return null;
      final NodeTest aTest = aLast.test ();
      if (aTest.kind () != ENodeTestKind.NAME ||
          aTest.anyName () ||
          aTest.anyNamespace () ||
          aTest.anyLocalName () ||
          aTest.name () == null)
        return null;
      final ICommonsList <XdmQName> aTarget;
      switch (aLast.axis ())
      {
        case CHILD:
        case DESCENDANT:
        case DESCENDANT_OR_SELF:
        case SELF:
          aTarget = aElements;
          break;
        case ATTRIBUTE:
          aTarget = aAttributes;
          break;
        default:
          return null;
      }
      if (!aTarget.contains (aTest.name ()))
        aTarget.add (aTest.name ());
    }
    return new PatternFinalNames (Collections.unmodifiableList (aElements), Collections.unmodifiableList (aAttributes));
  }

  /**
   * @return The step of a relative path of a single attribute or child step with an exact name test
   *         and without predicates (&lt;code&gt;@a&lt;/code&gt;, &lt;code&gt;p:c&lt;/code&gt;, &lt;code&gt;child::c&lt;/code&gt;), or
   *         &lt;code&gt;null&lt;/code&gt;.
   */
  private static IExpr.@Nullable StepExpr _getOwnValueStep (@NonNull final IExpr aExpr)
  {
    if (!(aExpr instanceof final IExpr.PathExpr aPath) ||
        aPath.start () != null ||
        aPath.absolute () ||
        aPath.steps ().size () != 1)
      return null;
    final IExpr.StepExpr aStep = aPath.steps ().getFirst ();
    if (aStep.postfix () != null ||
        !aStep.predicates ().isEmpty () ||
        (aStep.axis () != EAxis.ATTRIBUTE && aStep.axis () != EAxis.CHILD))
      return null;
    final NodeTest aTest = aStep.test ();
    if (aTest == null ||
        aTest.kind () != ENodeTestKind.NAME ||
        aTest.anyName () ||
        aTest.anyNamespace () ||
        aTest.anyLocalName () ||
        aTest.name () == null)
      return null;
    return aStep;
  }

  /**
   * @return The strings of a string literal, or of a parenthesised sequence of string literals
   *         (only with &lt;code&gt;bSequence&lt;/code&gt;), or &lt;code&gt;null&lt;/code&gt; for any other expression.
   */
  @Nullable
  private static ICommonsList <String> _getLiteralStrings (@NonNull final IExpr aExpr, final boolean bSequence)
  {
    final List <IExpr> aItems;
    if (aExpr instanceof IExpr.LiteralExpr)
      aItems = List.of (aExpr);
    else
      if (bSequence && aExpr instanceof final IExpr.SequenceExpr aSeq && !aSeq.items ().isEmpty ())
        aItems = aSeq.items ();
      else
        return null;
    final ICommonsList <String> ret = new CommonsArrayList <> ();
    for (final IExpr aItem : aItems)
    {
      if (!(aItem instanceof final IExpr.LiteralExpr aLiteral) || aLiteral.value ().getType () != EAtomicType.STRING)
        return null;
      final String sValue = aLiteral.value ().getString ();
      if (!ret.contains (sValue))
        ret.add (sValue);
    }
    return ret;
  }

  /**
   * @return The condition of a comparison of an own attribute or child with string literals (see
   *         {@link #getValueConditions()}), or &lt;code&gt;null&lt;/code&gt; for any other comparison.
   */
  @Nullable
  private static PatternValueCondition _getValueCondition (final IExpr.@NonNull ComparisonExpr aComp)
  {
    final boolean bGeneral = aComp.op () == EComparisonOp.GENERAL_EQ;
    if (!bGeneral && aComp.op () != EComparisonOp.VALUE_EQ)
      return null;
    IExpr.StepExpr aStep = _getOwnValueStep (aComp.left ());
    IExpr aOther = aComp.right ();
    if (aStep == null)
    {
      aStep = _getOwnValueStep (aComp.right ());
      aOther = aComp.left ();
    }
    if (aStep == null)
      return null;
    // A value comparison with several literals is an error, never a match: left to the comparison
    final ICommonsList <String> aValues = _getLiteralStrings (aOther, bGeneral);
    if (aValues == null)
      return null;
    return new PatternValueCondition (aStep.axis () == EAxis.CHILD, aStep.test ().name (), Collections.unmodifiableList (aValues));
  }

  /** @return The condition of the list on the same attribute or child as the given one, or &lt;code&gt;null&lt;/code&gt;. */
  @Nullable
  private static PatternValueCondition _findCondition (@NonNull final List <PatternValueCondition> aConditions,
                                                       @NonNull final PatternValueCondition aCondition)
  {
    for (final PatternValueCondition aCur : aConditions)
      if (aCur.child () == aCondition.child () && aCur.name ().equals (aCondition.name ()))
        return aCur;
    return null;
  }

  /**
   * @return The value conditions of the predicates of the last step of a path (see
   *         {@link #getValueConditions()}), the first per attribute or child name; the predicates
   *         and the operands of their &lt;code&gt;and&lt;/code&gt; expressions are walked iteratively.
   */
  @NonNull
  private static ICommonsList <PatternValueCondition> _getPathValueConditions (final IExpr.@NonNull PathExpr aPath)
  {
    final ICommonsList <PatternValueCondition> ret = new CommonsArrayList <> ();
    final List <IExpr.StepExpr> aSteps = aPath.steps ();
    if (aSteps.isEmpty () || aSteps.getLast ().postfix () != null)
      return ret;
    final ICommonsList <IExpr> aStack = new CommonsArrayList <> (aSteps.getLast ().predicates ());
    while (aStack.isNotEmpty ())
    {
      final IExpr aCur = aStack.removeLast ();
      if (aCur instanceof final IExpr.BinaryExpr aBinary && aBinary.op () == EBinaryOp.AND)
      {
        aStack.add (aBinary.left ());
        aStack.add (aBinary.right ());
      }
      else
        if (aCur instanceof final IExpr.ComparisonExpr aComp)
        {
          final PatternValueCondition aCondition = _getValueCondition (aComp);
          if (aCondition != null && _findCondition (ret, aCondition) == null)
            ret.add (aCondition);
        }
    }
    return ret;
  }

  /**
   * The value conditions of the pattern (see {@link #getValueConditions()}): those on an attribute
   * or child that every path compares, with the values of all paths. A predicate of the last step
   * is evaluated with the matched node as context item, and the node passes it only if it is
   * true, so a comparison in it (or a conjunct of it) that is false excludes the node; errors in
   * patterns are non-matches anyway.
   *
   * @param aPaths
   *        The paths of a union pattern.
   * @param aStaticCtx
   *        The static context of the pattern, &lt;code&gt;null&lt;/code&gt; if unknown.
   * @return The conditions (unmodifiable), empty if there are none or the static context has
   *         another default collation than the codepoint collation, XPath 1.0 compatibility mode or
   *         is unknown.
   */
  @NonNull
  private static List <PatternValueCondition> _getValueConditions (@NonNull final List <IExpr.PathExpr> aPaths,
                                                                   @Nullable final StaticContext aStaticCtx)
  {
    if (aStaticCtx == null ||
        aStaticCtx.isXPath10Compatibility () ||
        !CollationRegistry.CODEPOINT_URI.equals (aStaticCtx.getDefaultCollation ()) ||
        aPaths.isEmpty ())
      return List.of ();
    ICommonsList <PatternValueCondition> ret = _getPathValueConditions (aPaths.getFirst ());
    for (int i = 1; i < aPaths.size () && ret.isNotEmpty (); ++i)
    {
      final ICommonsList <PatternValueCondition> aPathConditions = _getPathValueConditions (aPaths.get (i));
      final ICommonsList <PatternValueCondition> aCommon = new CommonsArrayList <> ();
      for (final PatternValueCondition aCondition : ret)
      {
        final PatternValueCondition aOther = _findCondition (aPathConditions, aCondition);
        if (aOther != null)
        {
          final ICommonsList <String> aValues = new CommonsArrayList <> (aCondition.values ());
          for (final String sValue : aOther.values ())
            if (!aValues.contains (sValue))
              aValues.add (sValue);
          aCommon.add (new PatternValueCondition (aCondition.child (), aCondition.name (), Collections.unmodifiableList (aValues)));
        }
      }
      ret = aCommon;
    }
    return Collections.unmodifiableList (ret);
  }

  /**
   * Collect the axis-step predicates of the pattern that may depend on the
   * position or size of the focus.
   * <p>
   * The pattern tree is walked iteratively through set operators and the
   * postfix expressions of parenthesised steps; a predicate is collected
   * (by identity) if it calls <code>fn:position</code> or
   * <code>fn:last</code> anywhere.
   */
  private static void _collectPositionalPredicates (@NonNull final IExpr aPattern, @NonNull final Set <IExpr> aOut)
  {
    final ICommonsList <IExpr> aStack = new CommonsArrayList <> (aPattern);
    while (aStack.isNotEmpty ())
    {
      final IExpr aCur = aStack.removeLast ();
      if (aCur instanceof final IExpr.SetExpr aSet)
      {
        aStack.add (aSet.left ());
        aStack.add (aSet.right ());
      }
      else
        if (aCur instanceof final IExpr.PathExpr aPath)
          for (final IExpr.StepExpr aStep : aPath.steps ())
            if (aStep.postfix () != null)
              aStack.add (aStep.postfix ());
            else
              for (final IExpr aPred : aStep.predicates ())
                if (ExprWalker.containsFunction (aPred, ExprWalker::isPositionOrLast))
                  aOut.add (aPred);
    }
  }

  /**
   * Get the static context of this pattern.
   *
   * @return The static context the pattern was parsed with, or <code>null</code>
   *         if unknown.
   */
  @Nullable
  public StaticContext getStaticContext ()
  {
    return m_aStaticCtx;
  }

  @NonNull
  public String getSource ()
  {
    return m_sSource;
  }

  /**
   * Get the parsed pattern expression.
   *
   * @return The parsed pattern. A predicate pattern is a
   *         {@link IExpr.ContextItemExpr} or a {@link IExpr.FilterExpr} on it;
   *         a selection pattern consists of {@link IExpr.SetExpr} nodes over
   *         {@link IExpr.PathExpr} nodes, where a parenthesised pattern is a
   *         step with a postfix. See
   *         {@link com.helger.phoxtrot.xpath.parser.XPathParser#parsePattern(String, com.helger.phoxtrot.xpath.context.StaticContext)}.
   */
  @NonNull
  public IExpr getPatternExpr ()
  {
    return m_aExpr;
  }

  /**
   * Check if this is a predicate pattern.
   *
   * @return <code>true</code> for a predicate pattern (<code>.</code> with zero or more predicates).
   */
  public boolean isPredicatePattern ()
  {
    return m_aExpr instanceof IExpr.ContextItemExpr ||
           (m_aExpr instanceof final IExpr.FilterExpr aFilter && aFilter.primary () instanceof IExpr.ContextItemExpr);
  }

  /**
   * Check if the pattern refers to a function whose name passes a filter.
   *
   * @param aFilter
   *        Tests a function name.
   * @return <code>true</code> if the pattern, including its predicates,
   *         contains a static call of (or a named reference to) a function
   *         whose name passes the filter. Used for static checks such as
   *         XTSE1060 (<code>current-group()</code> in a pattern).
   */
  public boolean containsFunction (@NonNull final Predicate <XdmQName> aFilter)
  {
    ValueEnforcer.notNull (aFilter, "Filter");
    return ExprWalker.containsFunction (m_aExpr, aFilter);
  }

  /**
   * The pre-test of {@link PatternMatcher#canLastStepSelect(IExpr.PathExpr, IXdmNode)} for the union path at the
   * passed index, with the last step computed when the pattern was created.
   */
  private boolean _canLastStepSelect (final int nIndex, @NonNull final IXdmNode aNode)
  {
    final PatternMatcher.LastStep aLast = m_aLastSteps[nIndex];
    return aLast == null || aLast.canSelect (aNode);
  }

  /**
   * For a pattern that is a union of paths: <code>false</code> if the item is a node that the last
   * step of no path can select (wrong node kind for the axis or failing node test), so that no
   * path can match it; such a node would be rejected by the search of every path before anything
   * is evaluated. <code>true</code> for every other pattern and item.
   */
  @Override
  public boolean canMatch (@NonNull final IXdmItem aItem)
  {
    if (m_aUnionPaths == null || !(aItem instanceof final IXdmNode aNode))
      return true;
    for (int i = 0; i < m_aLastSteps.length; ++i)
      if (_canLastStepSelect (i, aNode))
        return true;
    return false;
  }

  /**
   * @return <code>true</code> for a pattern that is a union of paths: its match tests the last step
   *         of every path before anything else ({@link #_matchesUnionPaths(IXdmNode, DynamicContext)}),
   *         which is all that {@link #canMatch(IXdmItem)} tests.
   */
  @Override
  public boolean isCanMatchTestedByMatches ()
  {
    return m_aUnionPaths != null;
  }

  @Override
  @Nullable
  public PatternFinalNames getFinalNames ()
  {
    return m_aFinalNames;
  }

  /**
   * The kinds of the nodes a union pattern can match: the union of the kinds the last steps of its
   * paths can select ({@link #canMatch(IXdmItem)} rejects every node of another kind). A union
   * pattern matches no item that is not a node.
   */
  @Override
  @Nullable
  public Set <ENodeKind> getNodeKinds ()
  {
    return m_aNodeKinds;
  }

  @Override
  @Nullable
  public List <XdmQName> getParentNames ()
  {
    return m_aParentNames;
  }

  @Override
  @Nullable
  public List <List <XdmQName>> getRequiredElementNames ()
  {
    return m_aRequiredElementNames;
  }

  @Override
  @NonNull
  public List <PatternValueCondition> getValueConditions ()
  {
    return m_aValueConditions;
  }

  @Override
  public boolean isMatchedByNodeKind ()
  {
    return m_bMatchedByNodeKind;
  }

  /**
   * Match a node against a pattern that is a union of paths, as <code>PatternMatcher.matchesNode</code> does: the
   * paths from left to right until one matches, each rejected by the pre-test of its precomputed last step before a
   * search is allocated. A path with a direct matcher is decided by it without a search, unless a predicate returns
   * a number. The context with the node as current item is only created for the first path that needs it: one that
   * passes the pre-test and has predicates or needs the search.
   *
   * @param aNode
   *        The candidate node.
   * @param aCtx
   *        Dynamic context for predicates and variable references.
   * @return <code>true</code> if a path matches the node.
   */
  private boolean _matchesUnionPaths (@NonNull final IXdmNode aNode, @NonNull final DynamicContext aCtx)
  {
    DynamicContext aNodeCtx = null;
    PatternMatcher aMatcher = null;
    for (int i = 0; i < m_aLastSteps.length; ++i)
    {
      if (!_canLastStepSelect (i, aNode))
      {
        // As the search would do before rejecting the node at its first step
        aCtx.checkInterrupt ();
        continue;
      }
      // Optimisation for the common simple paths (a/b[@c = 'x'], /a/b): matched along the parents
      // without allocating a search
      final PatternMatcher.DirectPath aDirect = m_aDirectPaths[i];
      if (aDirect != null)
      {
        // Optimisation: a path without predicates evaluates nothing, so it needs no context with
        // the node as current item
        if (aNodeCtx == null && aDirect.hasPredicates ())
          aNodeCtx = aCtx.withCurrentItem (aNode);
        // The last step passed _canLastStepSelect above (a direct path always has a last step)
        final PatternMatcher.EDirectMatch eMatch = aDirect.match (aNode, aDirect.hasPredicates () ? aNodeCtx : aCtx, true);
        if (eMatch == PatternMatcher.EDirectMatch.MATCH)
          return true;
        if (eMatch == PatternMatcher.EDirectMatch.NO_MATCH)
          continue;
        // UNDECIDED: a numeric predicate, the general search decides
      }
      // Optimisation for paths with a descendant step (a//*[b]): the predicates of the last step,
      // which the search would test first, reject most nodes without allocating a search; their
      // context (focus and current item) is shared by all paths and by the patterns tested with
      // the same context, the context for the search is created only for a node they do not reject
      final PatternMatcher.LastStepPredicates aLastPreds = m_aLastStepPredicates[i];
      if (aLastPreds != null &&
          aNode.getParent () != null &&
          aLastPreds.test (aNode, aCtx) == PatternMatcher.EDirectMatch.NO_MATCH)
        continue;
      if (aNodeCtx == null)
        aNodeCtx = aCtx.withCurrentItem (aNode);
      if (aMatcher == null)
        aMatcher = new PatternMatcher (aNodeCtx, aNode, m_aPositionalPredicates, m_aCompiled, m_aStaticCtx);
      if (aMatcher.searchPath (m_aUnionPaths.get (i), aNode))
        return true;
    }
    return false;
  }

  /**
   * Match an item (XSLT 3.0 section 5.5.3). The candidate becomes the current
   * item. A plain <code>.</code> matches every item; a predicate pattern
   * <code>.[...]</code> matches if the filter expression, evaluated with the
   * item as context item at position 1 of 1, is non-empty. A selection pattern
   * never matches an item that is not a node, and otherwise is decided by
   * <code>PatternMatcher.matchesNode</code>.
   * <p>
   * A dynamic error makes the item not match (XSLT 3.0 section 5.5.4), except
   * XTDE0640 and XPDY0130, which are rethrown, and a pending cancellation,
   * which {@link DynamicContext#checkInterrupt()} raises instead. A stack
   * overflow becomes XPDY0130.
   *
   * @param aItem
   *        The candidate item.
   * @param aCtx
   *        Dynamic context for predicates and variable references.
   * @return <code>true</code> if the item matches.
   */
  public boolean matches (@NonNull final IXdmItem aItem, @NonNull final DynamicContext aCtx)
  {
    ValueEnforcer.notNull (aItem, "Item");
    ValueEnforcer.notNull (aCtx, "Ctx");
    try
    {
      if (m_aUnionPaths != null && aItem instanceof final IXdmNode aNode)
        return _matchesUnionPaths (aNode, aCtx);
      final DynamicContext aRealCtx = aCtx.withCurrentItem (aItem);
      if (m_aExpr instanceof IExpr.ContextItemExpr)
        return true;
      if (m_aExpr instanceof final IExpr.FilterExpr aFilter && aFilter.primary () instanceof IExpr.ContextItemExpr)
        return !XPathEvaluator.evaluate (m_aCompiled.get (aFilter), aRealCtx.withFocus (aItem, 1, 1)).isEmpty ();
      if (!(aItem instanceof final IXdmNode aNode))
        return false;
      return new PatternMatcher (aRealCtx, aNode, m_aPositionalPredicates, m_aCompiled, m_aStaticCtx).matchesNode (m_aExpr, aNode);
    }
    catch (final XPathException ex)
    {
      final String sCode = ex.getCode ();
      if ("XTDE0640".equals (sCode) || "XPDY0130".equals (sCode))
        throw ex;
      // A cancellation must not be mistaken for a non-match
      aCtx.checkInterrupt ();
      return false;
    }
    catch (final StackOverflowError ex)
    {
      throw new XPathException ("XPDY0130", "Pattern matching is nested too deeply", ex);
    }
  }

  public double getDefaultPriority ()
  {
    return m_dDefaultPriority;
  }

  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <XsltPattern> getAlternatives ()
  {
    if (m_aAlternatives.isEmpty ())
      return new CommonsArrayList <> (this);
    return new CommonsArrayList <> (m_aAlternatives);
  }

  @Override
  public String toString ()
  {
    return m_sSource;
  }

  /** @return The names as a space separated list of EQNames. */
  @NonNull
  private static String _getNameList (@NonNull final List <XdmQName> aNames)
  {
    final StringBuilder aSB = new StringBuilder ();
    for (final XdmQName aName : aNames)
    {
      if (aSB.length () > 0)
        aSB.append (' ');
      aSB.append (aName.getEQName ());
    }
    return aSB.toString ();
  }

  /**
   * @return <code>true</code> if a step of the path has a predicate.
   */
  private static boolean _hasPredicates (final IExpr.@NonNull PathExpr aPath)
  {
    for (final IExpr.StepExpr aStep : aPath.steps ())
      if (!aStep.predicates ().isEmpty ())
        return true;
    return false;
  }

  /**
   * @return <code>true</code> if a predicate of a step of the path may give a number, which the
   *         direct matcher cannot decide (see {@link ExprWalker#isFocusFreeBoolean(IExpr)}).
   */
  private static boolean _hasPossiblyNumericPredicate (final IExpr.@NonNull PathExpr aPath)
  {
    for (final IExpr.StepExpr aStep : aPath.steps ())
      for (final IExpr aPredicate : aStep.predicates ())
        if (!ExprWalker.isFocusFreeBoolean (aPredicate))
          return true;
    return false;
  }

  /**
   * Add the explanation of the compiled predicates (and the start and postfix expressions) of a
   * pattern part, in the order of the steps. A pattern without a static context is explained
   * with the default one.
   */
  private void _explainPredicates (@NonNull final IExpr aPart, @NonNull final ExplainNode aNode)
  {
    final StaticContext aStaticCtx = m_aStaticCtx != null ? m_aStaticCtx : new StaticContext ();
    final ICommonsList <IExpr> aStack = new CommonsArrayList <> (aPart);
    while (aStack.isNotEmpty ())
    {
      final IExpr aCur = aStack.removeLast ();
      final AbstractCompiledExpr aCompiled = m_aCompiled.get (aCur);
      if (aCompiled != null)
      {
        XPathEvaluator.explain (aCompiled, aStaticCtx, aNode).setAttribute ("role", "predicate");
        continue;
      }
      if (aCur instanceof final IExpr.SetExpr aSet)
      {
        aStack.add (aSet.right ());
        aStack.add (aSet.left ());
      }
      else
        if (aCur instanceof final IExpr.PathExpr aPath)
        {
          final List <IExpr.StepExpr> aSteps = aPath.steps ();
          // Pushed in reverse, so that they come out in the order of the steps
          for (int i = aSteps.size () - 1; i >= 0; --i)
          {
            final IExpr.StepExpr aStep = aSteps.get (i);
            for (int j = aStep.predicates ().size () - 1; j >= 0; --j)
              aStack.add (aStep.predicates ().get (j));
            if (aStep.postfix () != null)
              aStack.add (aStep.postfix ());
          }
          if (aPath.start () != null)
            aStack.add (aPath.start ());
        }
    }
  }

  /**
   * Explain how the pattern is matched: the names and node kinds the rule and key indexes use
   * ({@link #getFinalNames()}, {@link #getParentNames()}, {@link #getNodeKinds()}), and per path
   * of a union of paths its matcher: <code>direct</code> (bottom-up along the parents, see
   * {@link PatternMatcher.DirectPath}), <code>search, last step pre-tested</code>
   * ({@link PatternMatcher.LastStepPredicates}) or <code>search</code>; with the explanation of
   * the compiled predicates the matcher evaluates.
   */
  @Override
  @NonNull
  public ExplainNode explain (@NonNull final ExplainNode aParent)
  {
    final ExplainNode ret = aParent.addChild ("pattern");
    ret.setAttribute ("source", m_sSource);
    ret.setAttribute ("default-priority", Double.toString (m_dDefaultPriority));
    if (m_aFinalNames != null)
    {
      if (!m_aFinalNames.elementNames ().isEmpty ())
        ret.setAttribute ("element-names", _getNameList (m_aFinalNames.elementNames ()));
      if (!m_aFinalNames.attributeNames ().isEmpty ())
        ret.setAttribute ("attribute-names", _getNameList (m_aFinalNames.attributeNames ()));
    }
    if (m_aParentNames != null)
      ret.setAttribute ("parent-names", _getNameList (m_aParentNames));
    if (m_aNodeKinds != null)
    {
      final StringBuilder aSB = new StringBuilder ();
      for (final ENodeKind eKind : m_aNodeKinds)
      {
        if (aSB.length () > 0)
          aSB.append (' ');
        aSB.append (eKind.name ().toLowerCase (Locale.ROOT));
      }
      ret.setAttribute ("node-kinds", aSB.toString ());
    }
    if (m_aUnionPaths == null)
    {
      ret.setAttribute ("matcher", "search");
      _explainPredicates (m_aExpr, ret);
    }
    else
      for (int i = 0; i < m_aUnionPaths.size (); ++i)
      {
        final IExpr.PathExpr aPath = m_aUnionPaths.get (i);
        final ExplainNode aPathNode = ret.addChild ("pattern-path");
        aPathNode.setAttribute ("expr", ExprPrinter.getAsString (aPath));
        final String sMatcher;
        if (m_aDirectPaths[i] != null)
          sMatcher = _hasPossiblyNumericPredicate (aPath) ? "direct, a numeric predicate value hands it to the search" : "direct";
        else
          sMatcher = m_aLastStepPredicates[i] != null ? "search, last step pre-tested" : "search";
        aPathNode.setAttribute ("matcher", sMatcher);
        if (m_aDirectPaths[i] != null && _hasPredicates (aPath))
          aPathNode.setAttribute ("predicates",
                                  _hasPossiblyNumericPredicate (aPath) ? "effective boolean value where they cannot be a number, else by value"
                                                                       : "effective boolean value (early exit)");
        _explainPredicates (aPath, aPathNode);
      }
    return ret;
  }
}
