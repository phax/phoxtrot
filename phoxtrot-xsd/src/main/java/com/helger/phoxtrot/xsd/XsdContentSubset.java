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
package com.helger.phoxtrot.xsd;

import java.util.BitSet;
import java.util.Collections;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.CommonsLinkedHashSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsOrderedSet;
import com.helger.collection.commons.ICommonsSet;

/**
 * Content Type Restricts (XSD 1.1 Part 1 section 3.4.6.4) by what the two
 * content models match (go-xslt <code>modelsubset.go</code>): every sequence of
 * elements the derived model takes is one the base takes (clause 1), and what
 * the base binds each of them to subsumes what the derived one binds it to
 * (clause 2). The two models are read side by side through their automata
 * ({@link XsdExplain#buildSubsetNfa}, exact, xs:all as an automaton over the
 * member counts), each child taken along the validation-path (an element
 * particle before a competing wildcard, open content only for what the model
 * has no path for), over an alphabet of names that stands for all names: every
 * name a model mentions, its substitution group members, and for wildcards one
 * unmentioned name of every namespace mentioned and of one that is not.
 * <p>
 * The answer is {@link ESubsetAnswer#UNKNOWN} where the work is too much (an
 * automaton that cannot be built, more than {@link #MAX_NAMES} names,
 * {@link #MAX_PAIRS} pairs of state sets, {@link #MAX_STEPS} steps or
 * {@link #MAX_WORK} state visits) or a binding of clause 2 is not plainly
 * subsumed on a path that the derived model can finish: the caller then
 * compares the particles as XSD 1.0 does. Every walk is iterative; the automata
 * follow the group nesting only to a fixed depth.
 *
 * @author Philip Helger
 */
@NotThreadSafe
final class XsdContentSubset
{
  /** A name or a namespace that no schema has (a NUL character). */
  static final String UNMENTIONED = String.valueOf ((char) 0);
  /** Pairs of state sets explored. */
  private static final int MAX_PAIRS = 4000;
  /** Pairs times names. */
  private static final int MAX_STEPS = 60000;
  /** Names of the alphabet. */
  private static final int MAX_NAMES = 400;
  /** States visited while stepping. */
  private static final long MAX_WORK = 20_000_000L;
  /** Children listed in a refusal message. */
  private static final int MAX_REFUSAL_NAMES = 12;

  /** The answer of {@link XsdContentSubset#contentSubset}. */
  enum ESubsetAnswer
  {
    /** Too much work, or clause 2 is not plain. */
    UNKNOWN,
    /** The base refuses a sequence the derived model takes. */
    NO,
    YES
  }

  /**
   * Where reading some children can have led: the closed state set of the
   * automaton, and whether the model is finished with the children after it
   * all taken by open content of mode suffix.
   */
  @Immutable
  private record State (@NonNull BitSet set, boolean tail)
  {
    static final State DEAD = new State (new BitSet (), false);

    boolean isDead ()
    {
      return set.isEmpty () && !tail;
    }
  }

  /** A pair of states of the derived and the base model. */
  @Immutable
  private record PairKey (@NonNull State derived, @NonNull State base)
  {}

  /** The state after a child and the terms that took it. */
  @Immutable
  private record StepResult (@NonNull State state, @NonNull ICommonsList <IXsdTerm> takers)
  {}

  /** One explored pair of states. */
  @NotThreadSafe
  private static final class Pair
  {
    final State m_aDerived;
    final State m_aBase;
    /** The pairs that lead here, the first the one it was found from. */
    final ICommonsList <Integer> m_aFrom = new CommonsArrayList <> ();
    /** The child that led here first. */
    final XsdName m_aBy;
    /** Whether the derived model can be finished from here. */
    boolean m_bLive;

    Pair (@NonNull final State aDerived, @NonNull final State aBase, @Nullable final XsdName aBy)
    {
      m_aDerived = aDerived;
      m_aBase = aBase;
      m_aBy = aBy;
    }
  }

  /** The children of one content model, with its open content. */
  @NotThreadSafe
  private final class Run
  {
    private final XsdExplain.Nfa m_aNfa;
    /** Open content of mode interleave. */
    private final XsdWildcard m_aInterleave;
    /** Open content of mode suffix. */
    private final XsdWildcard m_aSuffix;

    Run (final XsdExplain.@NonNull Nfa aNfa, @Nullable final XsdOpenContent aOC)
    {
      m_aNfa = aNfa;
      final boolean bOpen = aOC != null && aOC.m_aWildcard != null && !XsdOpenContent.MODE_NONE.equals (aOC.m_sMode);
      m_aInterleave = bOpen && XsdOpenContent.MODE_INTERLEAVE.equals (aOC.m_sMode) ? aOC.m_aWildcard : null;
      m_aSuffix = bOpen && !XsdOpenContent.MODE_INTERLEAVE.equals (aOC.m_sMode) ? aOC.m_aWildcard : null;
    }

    @NonNull
    State start ()
    {
      final BitSet aStart = new BitSet ();
      aStart.set (m_aNfa.m_nStart);
      return new State (m_aNfa.closure (aStart), false);
    }

    boolean accepts (@NonNull final State aState)
    {
      return aState.tail () || aState.set ().get (m_aNfa.m_nAccept);
    }

    /**
     * Read one child: the model takes it along the validation-path where it
     * can, open content of mode interleave otherwise (the state stays), open
     * content of mode suffix once the model is finished.
     */
    @NonNull
    StepResult step (@NonNull final State aState, @NonNull final XsdName aName)
    {
      final ICommonsList <IXsdTerm> aTakers = new CommonsArrayList <> ();
      if (!aState.set ().isEmpty ())
      {
        final ICommonsList <XsdExplain.Label> aLabels = new CommonsArrayList <> ();
        final BitSet aNext = XsdExplain.stepValidationPath (m_aSchema, m_aNfa, aState.set (), aName, aLabels);
        m_nWork += aState.set ().cardinality () + aNext.cardinality ();
        if (!aNext.isEmpty ())
        {
          for (final XsdExplain.Label aLabel : aLabels)
            aTakers.add (aLabel.m_aDecl != null ? aLabel.m_aDecl : aLabel.m_aWildcard);
          return new StepResult (new State (aNext, false), aTakers);
        }
      }
      if (m_aInterleave != null && m_aInterleave.matches (aName))
      {
        aTakers.add (m_aInterleave);
        return new StepResult (new State (aState.set (), false), aTakers);
      }
      if (m_aSuffix != null && accepts (aState) && m_aSuffix.matches (aName))
      {
        aTakers.add (m_aSuffix);
        return new StepResult (new State (new BitSet (), true), aTakers);
      }
      return new StepResult (State.DEAD, aTakers);
    }
  }

  private final XsdSchema m_aSchema;
  private final XsdRestrictionChecker m_aRC;
  private long m_nWork;
  /** After {@link ESubsetAnswer#NO}: a shortest sequence the base refuses. */
  private ICommonsList <XsdName> m_aRefused;

  XsdContentSubset (@NonNull final XsdSchema aSchema, @NonNull final XsdRestrictionChecker aRC)
  {
    m_aSchema = aSchema;
    m_aRC = aRC;
  }

  /**
   * Add the names of a wildcard and of its parts (iteratively): its excluded
   * names, and an unmentioned name of each namespace it mentions, of its target
   * namespace, of no namespace and of an unmentioned namespace.
   */
  private static void _addWildcardNames (@NonNull final XsdWildcard aWildcard, @NonNull final ICommonsOrderedSet <XsdName> aNames)
  {
    final ICommonsList <XsdWildcard> aStack = new CommonsArrayList <> ();
    final ICommonsSet <XsdWildcard> aSeen = new CommonsHashSet <> ();
    aStack.add (aWildcard);
    while (aStack.isNotEmpty ())
    {
      final XsdWildcard aW = aStack.removeLast ();
      if (!aSeen.add (aW))
        continue;
      aStack.addAll (aW.m_aParts);
      aNames.addAll (aW.m_aNotNames);
      aNames.addAll (aW.m_aNotDefNames);
      for (final String sNS : aW.m_aNamespaces)
        aNames.add (new XsdName (sNS, UNMENTIONED));
      for (final String sNS : aW.m_aNotNS)
        aNames.add (new XsdName (sNS, UNMENTIONED));
      aNames.add (new XsdName (aW.m_sTargetNS, UNMENTIONED));
      aNames.add (new XsdName ("", UNMENTIONED));
      aNames.add (new XsdName (UNMENTIONED, UNMENTIONED));
    }
  }

  /** Add the members of the substitution group of a head, transitively (iteratively). */
  private void _addSubstitutionMembers (@NonNull final XsdName aHead, @NonNull final ICommonsOrderedSet <XsdName> aNames)
  {
    final ICommonsList <XsdName> aStack = new CommonsArrayList <> ();
    aStack.add (aHead);
    while (aStack.isNotEmpty ())
    {
      final ICommonsList <XsdElementDecl> aMembers = m_aSchema.m_aSubstMembers.get (aStack.removeLast ());
      if (aMembers != null)
        for (final XsdElementDecl aMember : aMembers)
          if (aNames.add (aMember.m_aName))
            aStack.add (aMember.m_aName);
    }
  }

  /**
   * Add the names of a content model (iteratively): its elements with the
   * members of their substitution groups, and the names of its wildcards.
   *
   * @return <code>true</code> if the model has a wildcard.
   */
  private boolean _addModelNames (@Nullable final XsdParticle aParticle, @NonNull final ICommonsOrderedSet <XsdName> aNames)
  {
    boolean bWild = false;
    final ICommonsList <XsdParticle> aStack = new CommonsArrayList <> ();
    final ICommonsSet <XsdModelGroup> aGroups = new CommonsHashSet <> ();
    if (aParticle != null)
      aStack.add (aParticle);
    while (aStack.isNotEmpty ())
    {
      final XsdParticle aCur = aStack.removeLast ();
      if (aCur.m_nMax == 0)
        continue;
      switch (aCur.m_aTerm)
      {
        case final XsdElementDecl aDecl ->
        {
          aNames.add (aDecl.m_aName);
          if (m_aSchema.m_aElements.get (aDecl.m_aName) == aDecl)
            _addSubstitutionMembers (aDecl.m_aName, aNames);
        }
        case final XsdWildcard aWC ->
        {
          bWild = true;
          _addWildcardNames (aWC, aNames);
        }
        case final XsdModelGroup aMG ->
        {
          if (aGroups.add (aMG))
            // Reversed, so that the names come in the order of the model
            for (int i = aMG.m_aParticles.size () - 1; i >= 0; i--)
              aStack.add (aMG.m_aParticles.get (i));
        }
      }
    }
    return bWild;
  }

  /**
   * The names that stand for all there are (go-xslt <code>subsetNames</code>):
   * those of the derived model, and if it has a wildcard (or open content)
   * those of the base too; otherwise the derived model takes no name but its
   * own.
   *
   * @return The names, or <code>null</code> for more than {@link #MAX_NAMES}.
   */
  @Nullable
  private ICommonsList <XsdName> _getNames (@Nullable final XsdParticle aDerived,
                                            @Nullable final XsdOpenContent aDerivedOC,
                                            @Nullable final XsdParticle aBase,
                                            @Nullable final XsdOpenContent aBaseOC)
  {
    final ICommonsOrderedSet <XsdName> aNames = new CommonsLinkedHashSet <> ();
    boolean bWild = _addModelNames (aDerived, aNames);
    if (aDerivedOC != null && aDerivedOC.m_aWildcard != null)
    {
      bWild = true;
      _addWildcardNames (aDerivedOC.m_aWildcard, aNames);
    }
    if (bWild)
    {
      _addModelNames (aBase, aNames);
      if (aBaseOC != null && aBaseOC.m_aWildcard != null)
        _addWildcardNames (aBaseOC.m_aWildcard, aNames);
    }
    return aNames.size () <= MAX_NAMES ? new CommonsArrayList <> (aNames) : null;
  }

  /**
   * The declarations that govern an element of the name: for a member of a
   * substitution group its own.
   */
  private boolean _declSubsumes (@NonNull final XsdElementDecl aBaseIn,
                                 @NonNull final XsdElementDecl aDerivedIn,
                                 @NonNull final XsdName aName)
  {
    final XsdElementDecl aBase = aBaseIn.m_aName.equals (aName) ? aBaseIn : m_aSchema.m_aElements.get (aName);
    final XsdElementDecl aDerived = aDerivedIn.m_aName.equals (aName) ? aDerivedIn : m_aSchema.m_aElements.get (aName);
    return aBase != null && aDerived != null && (aBase == aDerived || m_aRC.elementRestrictsElement (aDerived, aBase));
  }

  /**
   * Whether what the base takes a child of the name with subsumes what the
   * derived model takes it with (clause 2).
   */
  private boolean _bindingSubsumes (@NonNull final IXsdTerm aBase, @NonNull final IXsdTerm aDerived, @NonNull final XsdName aName)
  {
    if (aBase instanceof final XsdWildcard aBW)
    {
      if (XsdWildcard.PROCESS_SKIP.equals (aBW.m_sProcess))
        return true;
      if (aDerived instanceof final XsdWildcard aDW)
        return XsdWildcard.processRank (aDW.m_sProcess) >= XsdWildcard.processRank (aBW.m_sProcess);
      final XsdElementDecl aGlobal = m_aSchema.m_aElements.get (aName);
      if (aGlobal == null)
        return XsdWildcard.PROCESS_LAX.equals (aBW.m_sProcess);
      return aDerived instanceof final XsdElementDecl aDE && _declSubsumes (aGlobal, aDE, aName);
    }
    if (aBase instanceof final XsdElementDecl aBE)
      return aDerived instanceof final XsdElementDecl aDE && _declSubsumes (aBE, aDE, aName);
    return false;
  }

  /** Whether every term of the base that takes the child subsumes every one of the derived model. */
  private boolean _bindingsSubsume (@NonNull final ICommonsList <IXsdTerm> aBase,
                                    @NonNull final ICommonsList <IXsdTerm> aDerived,
                                    @NonNull final XsdName aName)
  {
    for (final IXsdTerm aB : aBase)
      for (final IXsdTerm aD : aDerived)
        if (!_bindingSubsumes (aB, aD, aName))
          return false;
    return true;
  }

  /**
   * Compare the content model of a restriction with that of its base.
   *
   * @param aDerived
   *        The content model of the restriction; <code>null</code> for empty
   *        content.
   * @param aDerivedOC
   *        Its effective open content; may be <code>null</code>.
   * @param aBase
   *        The effective content model of the base; <code>null</code> for empty
   *        content.
   * @param aBaseOC
   *        Its effective open content; may be <code>null</code>.
   * @return The answer. After {@link ESubsetAnswer#NO},
   *         {@link #getRefusal()} names the children the base refuses.
   */
  @NonNull
  ESubsetAnswer contentSubset (@Nullable final XsdParticle aDerived,
                               @Nullable final XsdOpenContent aDerivedOC,
                               @Nullable final XsdParticle aBase,
                               @Nullable final XsdOpenContent aBaseOC)
  {
    m_aRefused = null;
    m_nWork = 0;
    final ICommonsList <XsdName> aNames = _getNames (aDerived, aDerivedOC, aBase, aBaseOC);
    if (aNames == null)
      return ESubsetAnswer.UNKNOWN;
    final XsdExplain.Nfa aDerivedNfa = XsdExplain.buildSubsetNfa (aDerived);
    final XsdExplain.Nfa aBaseNfa = aDerivedNfa == null ? null : XsdExplain.buildSubsetNfa (aBase);
    if (aBaseNfa == null)
      return ESubsetAnswer.UNKNOWN;
    final Run aDR = new Run (aDerivedNfa, aDerivedOC);
    final Run aBR = new Run (aBaseNfa, aBaseOC);
    final ICommonsList <Pair> aPairs = new CommonsArrayList <> ();
    final ICommonsMap <PairKey, Integer> aKnown = new CommonsHashMap <> ();
    final Pair aStart = new Pair (aDR.start (), aBR.start (), null);
    aPairs.add (aStart);
    aKnown.put (new PairKey (aStart.m_aDerived, aStart.m_aBase), Integer.valueOf (0));
    // Steps that clause 2 may not allow, as from and to indexes
    final ICommonsList <int []> aDoubtful = new CommonsArrayList <> ();
    int nSteps = 0;
    for (int i = 0; i < aPairs.size (); i++)
    {
      final Pair aPair = aPairs.get (i);
      for (final XsdName aName : aNames)
      {
        if (++nSteps > MAX_STEPS)
          return ESubsetAnswer.UNKNOWN;
        final StepResult aDS = aDR.step (aPair.m_aDerived, aName);
        if (aDS.state ().isDead ())
          continue;
        final StepResult aBS = aPair.m_aBase.isDead () ? null : aBR.step (aPair.m_aBase, aName);
        if (m_nWork > MAX_WORK)
          return ESubsetAnswer.UNKNOWN;
        final State aNB = aBS == null || aBS.state ().isDead () ? State.DEAD : aBS.state ();
        final PairKey aKey = new PairKey (aDS.state (), aNB);
        final Integer aTo = aKnown.get (aKey);
        final int nTo;
        if (aTo != null)
          nTo = aTo.intValue ();
        else
        {
          nTo = aPairs.size ();
          if (nTo == MAX_PAIRS)
            return ESubsetAnswer.UNKNOWN;
          aKnown.put (aKey, Integer.valueOf (nTo));
          aPairs.add (new Pair (aDS.state (), aNB, aName));
        }
        aPairs.get (nTo).m_aFrom.add (Integer.valueOf (i));
        if (!aNB.isDead () && !_bindingsSubsume (aBS.takers (), aDS.takers (), aName))
          aDoubtful.add (new int [] { i, nTo });
      }
    }
    // A pair counts only if the derived model can be finished from it
    final ICommonsList <Integer> aTodo = new CommonsArrayList <> ();
    for (int i = 0; i < aPairs.size (); i++)
    {
      final Pair aPair = aPairs.get (i);
      if (aDR.accepts (aPair.m_aDerived))
      {
        if (aPair.m_aBase.isDead () || !aBR.accepts (aPair.m_aBase))
        {
          // The way here, from the first pair each was found from: a shortest one
          final ICommonsList <XsdName> aRefused = new CommonsArrayList <> ();
          for (int j = i; j > 0; j = aPairs.get (j).m_aFrom.getFirstOrNull ().intValue ())
            aRefused.add (aPairs.get (j).m_aBy);
          Collections.reverse (aRefused);
          m_aRefused = aRefused;
          return ESubsetAnswer.NO;
        }
        aPair.m_bLive = true;
        aTodo.add (Integer.valueOf (i));
      }
    }
    while (aTodo.isNotEmpty ())
      for (final Integer aFrom : aPairs.get (aTodo.removeLast ().intValue ()).m_aFrom)
      {
        final Pair aPrev = aPairs.get (aFrom.intValue ());
        if (!aPrev.m_bLive)
        {
          aPrev.m_bLive = true;
          aTodo.add (aFrom);
        }
      }
    for (final int [] aStep : aDoubtful)
      if (aPairs.get (aStep[1]).m_bLive)
        return ESubsetAnswer.UNKNOWN;
    return ESubsetAnswer.YES;
  }

  /**
   * @return After {@link ESubsetAnswer#NO} the children the base refuses, as
   *         the end of an error message (starting with a comma), otherwise the
   *         empty string.
   */
  @NonNull
  String getRefusal ()
  {
    if (m_aRefused == null)
      return "";
    if (m_aRefused.isEmpty ())
      return ", which does not allow empty content";
    final StringBuilder aSB = new StringBuilder (", which does not allow the children ");
    for (int i = 0; i < m_aRefused.size (); i++)
    {
      if (i == MAX_REFUSAL_NAMES)
      {
        aSB.append (", ...");
        break;
      }
      if (i > 0)
        aSB.append (", ");
      final XsdName aName = m_aRefused.get (i);
      if (!UNMENTIONED.equals (aName.local ()))
        aSB.append (aName.toString ());
      else
        if (UNMENTIONED.equals (aName.space ()))
          aSB.append ("an element of another namespace");
        else
          aSB.append ("another element of namespace '").append (aName.space ()).append ("'");
    }
    return aSB.toString ();
  }
}
