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

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.CommonsLinkedHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xpath.context.EXsdVersion;

/**
 * Unique Particle Attribution (go-xslt <code>upa.go</code>). A content model
 * must be deterministic: at any point an element must be attributable to a
 * single particle without lookahead. It is checked with a Glushkov position
 * automaton; each element or wildcard particle is a "position". The model is
 * UPA-valid if no reachable decision set (the first set of the model, or the
 * follow set of any position) contains two distinct element positions with the
 * same expanded name.
 * <p>
 * The check is deliberately conservative: it flags collisions between element
 * positions whose match-name sets overlap (the declaration's own name plus its
 * transitive substitution-group members, honouring abstract and blocking) and,
 * in 1.0, wildcard against element overlap.
 * </p>
 *
 * @author Philip Helger
 */
@Immutable
final class XsdUpa
{
  /** Node budget of the unfolding, as in go-xslt. */
  private static final int UNFOLD_BUDGET = 1 << 17;

  /**
   * One unfolding run: a structurally identical copy of the content model in
   * which every particle and model group is a fresh object, so that one named
   * model group reached through two group references contributes two distinct
   * sets of positions (go-xslt <code>upaUnfold</code>). Only the particle and
   * group spine is duplicated; element and wildcard terms stay shared. A cyclic
   * group reference keeps its cycle.
   */
  @NotThreadSafe
  private static final class Unfolder
  {
    private final ICommonsMap <XsdModelGroup, XsdParticle> m_aActive = new CommonsHashMap <> ();
    private int m_nBudget = UNFOLD_BUDGET;
    /**
     * Per particle of a second copy of a group written out twice, its twin in
     * the first copy; <code>null</code> while no group was written out twice.
     */
    private ICommonsMap <XsdParticle, XsdParticle> m_aTwins;
    /** The unfolded model, or the original when the budget ran out. */
    private XsdParticle m_aResult;

    /**
     * go-xslt <code>pair</code>: record the particles of a copy as the twins of
     * those of the first copy of the same particle.
     *
     * @param aFirst
     *        The particle in the first copy.
     * @param aSecond
     *        The same particle in the second copy.
     * @param aOpen
     *        The groups of the second copy already paired, which ends a cycle.
     * @param nDepth
     *        Current nesting depth, checked against the model limits.
     */
    private void _pair (@NonNull final XsdParticle aFirst,
                        @NonNull final XsdParticle aSecond,
                        @NonNull final Set <XsdModelGroup> aOpen,
                        final int nDepth)
    {
      XsdModelLimits.checkDepth (nDepth);
      final XsdParticle aOrig = m_aTwins.get (aFirst);
      final XsdParticle aA = aOrig != null ? aOrig : aFirst;
      m_aTwins.put (aSecond, aA);
      if (!(aA.m_aTerm instanceof final XsdModelGroup aGA) ||
          !(aSecond.m_aTerm instanceof final XsdModelGroup aGB) ||
          !aOpen.add (aGB))
        return;
      final int nCount = Math.min (aGA.m_aParticles.size (), aGB.m_aParticles.size ());
      for (int i = 0; i < nCount; i++)
        _pair (aGA.m_aParticles.get (i), aGB.m_aParticles.get (i), aOpen, nDepth + 1);
    }

    /**
     * Copy one particle and, recursively, the model group it holds. Every call
     * spends one unit of the node budget; once the budget is used up the particle
     * is returned as it is (shared, not copied). A non-group term is copied as a
     * new particle around the same term. A model group that is already being
     * unfolded higher up on the current path is not entered again: the particle
     * copied for it there is returned, so that a cyclic group reference becomes a
     * cycle in the copy as well.
     *
     * @param aParticle
     *        The particle to copy. May be <code>null</code>.
     * @param nDepth
     *        Current nesting depth, checked against the model limits.
     * @return The copy, the original particle when the budget is exhausted, or
     *         <code>null</code> for a <code>null</code> input.
     * @throws XsdUnsupportedException
     *         if the model is nested too deeply to be walked
     */
    @Nullable
    XsdParticle unfold (@Nullable final XsdParticle aParticle, final int nDepth)
    {
      if (aParticle == null)
        return null;
      XsdModelLimits.checkDepth (nDepth);
      if (aParticle.m_aTerm instanceof final XsdModelGroup aFixedMG &&
          aParticle.m_nMax > 1 &&
          aParticle.m_nMin == aParticle.m_nMax &&
          !m_aActive.containsKey (aFixedMG))
      {
        // A group that occurs a fixed number of times, more than once, is
        // written out twice: what follows its last child is another round of
        // it, or what comes after the group, and the number of rounds read
        // says which, so the two are no competitors. In the second copy each
        // particle is the twin of its original, which is one particle of the
        // schema, no competitor either
        final XsdParticle aOnce = new XsdParticle (1, 1, aFixedMG);
        final XsdParticle aA = unfold (aOnce, nDepth + 1);
        final XsdParticle aB = unfold (aOnce, nDepth + 1);
        if (m_nBudget > 0)
        {
          if (m_aTwins == null)
            m_aTwins = new CommonsHashMap <> ();
          _pair (aA, aB, Collections.newSetFromMap (new IdentityHashMap <> ()), nDepth + 1);
        }
        final XsdModelGroup aSeq = new XsdModelGroup (EXsdCompositor.SEQUENCE);
        aSeq.m_aParticles.add (aA);
        aSeq.m_aParticles.add (aB);
        return new XsdParticle (1, 1, aSeq);
      }
      if (m_nBudget <= 0)
        return aParticle;
      m_nBudget--;
      final XsdParticle aNew = new XsdParticle (aParticle.m_nMin, aParticle.m_nMax, aParticle.m_aTerm);
      if (!(aParticle.m_aTerm instanceof final XsdModelGroup aMG))
        return aNew;
      final XsdParticle aPrev = m_aActive.get (aMG);
      if (aPrev != null)
        return aPrev;
      m_aActive.put (aMG, aNew);
      try
      {
        final XsdModelGroup aNewMG = new XsdModelGroup (aMG.m_eCompositor);
        aNew.m_aTerm = aNewMG;
        for (final XsdParticle aSub : aMG.m_aParticles)
          aNewMG.m_aParticles.add (unfold (aSub, nDepth + 1));
        return aNew;
      }
      finally
      {
        m_aActive.remove (aMG);
      }
    }
  }

  @PresentForCodeCoverage
  private static final XsdUpa INSTANCE = new XsdUpa ();

  private XsdUpa ()
  {}

  /**
   * Whether a particle can match the empty sequence (go-xslt
   * <code>upaNullable</code>): <code>null</code> and every particle with
   * <code>minOccurs=0</code> are nullable; an element or wildcard particle with
   * a positive minimum is not. A choice is nullable if one of its particles is,
   * an empty choice is not (it matches nothing); a sequence or all group is
   * nullable if all of its particles are, so an empty one is. A model group
   * already on the current path (a cyclic reference) counts as not nullable.
   *
   * @param aParticle
   *        The particle. May be <code>null</code>.
   * @param aSeen
   *        The model groups on the current path; restored on return.
   * @param nDepth
   *        Current nesting depth, checked against the model limits.
   * @return <code>true</code> if the particle is nullable.
   * @throws XsdUnsupportedException
   *         if the particle is nested too deeply to be walked
   */
  private static boolean _nullableSeen (@Nullable final XsdParticle aParticle,
                                        @NonNull final Set <XsdModelGroup> aSeen,
                                        final int nDepth)
  {
    if (aParticle == null || aParticle.m_nMin == 0)
      return true;
    if (!(aParticle.m_aTerm instanceof final XsdModelGroup aMG))
      return false;
    XsdModelLimits.checkDepth (nDepth);
    // A cyclic model group is not finitely nullable
    if (!aSeen.add (aMG))
      return false;
    try
    {
      if (aMG.m_eCompositor == EXsdCompositor.CHOICE)
      {
        for (final XsdParticle aSub : aMG.m_aParticles)
          // A branch with maxOccurs="0" is no component (XSD 1.1 section 3.9.2)
          if (aSub.m_nMax != 0 && _nullableSeen (aSub, aSeen, nDepth + 1))
            return true;
        // An empty choice matches nothing, not even the empty sequence
        return false;
      }
      for (final XsdParticle aSub : aMG.m_aParticles)
        if (!_nullableSeen (aSub, aSeen, nDepth + 1))
          return false;
      return true;
    }
    finally
    {
      aSeen.remove (aMG);
    }
  }

  /**
   * Unfold the content model with a fresh {@link Unfolder} so that every group
   * reference contributes its own positions. If the node budget runs out the
   * original, shared tree is checked instead of a partial copy, as go-xslt does.
   *
   * @param aRoot
   *        The effective particle.
   * @return The unfolder with the unfolded copy (or <code>aRoot</code> itself
   *         when the budget was exhausted) and the twins of the particles of
   *         groups written out twice.
   */
  @NonNull
  private static Unfolder _unfold (@NonNull final XsdParticle aRoot)
  {
    final Unfolder aUnfolder = new Unfolder ();
    final XsdParticle aUnfolded = aUnfolder.unfold (aRoot, 0);
    // Budget exhausted: check the shared tree, as go-xslt does
    if (aUnfolder.m_nBudget <= 0 || aUnfolded == null)
    {
      aUnfolder.m_aResult = aRoot;
      aUnfolder.m_aTwins = null;
    }
    else
      aUnfolder.m_aResult = aUnfolded;
    return aUnfolder;
  }

  /**
   * Collect the first positions of a particle (Glushkov first set): the element
   * and wildcard particles that can match the first child. A particle with
   * <code>maxOccurs=0</code> contributes nothing. For a sequence the members are
   * taken from the left up to and including the first one that is not
   * {@link #upaNullable(XsdParticle) nullable}; for a choice or all group every
   * member contributes. A model group already on the current path is skipped.
   * Positions may be added more than once.
   *
   * @param aParticle
   *        The particle. May be <code>null</code>.
   * @param aOut
   *        Receives the positions.
   * @param aSeen
   *        The model groups on the current path; restored on return.
   * @param nDepth
   *        Current nesting depth, checked against the model limits.
   * @throws XsdUnsupportedException
   *         if the particle is nested too deeply to be walked
   */
  private static void _first (@Nullable final XsdParticle aParticle,
                              @NonNull final ICommonsList <XsdParticle> aOut,
                              @NonNull final Set <XsdModelGroup> aSeen,
                              final int nDepth)
  {
    // A maxOccurs=0 particle matches nothing
    if (aParticle == null || aParticle.m_nMax == 0)
      return;
    if (aParticle.m_aTerm instanceof final XsdModelGroup aMG)
    {
      XsdModelLimits.checkDepth (nDepth);
      if (!aSeen.add (aMG))
        return;
      try
      {
        if (aMG.m_eCompositor == EXsdCompositor.SEQUENCE)
        {
          for (final XsdParticle aSub : aMG.m_aParticles)
          {
            _first (aSub, aOut, aSeen, nDepth + 1);
            if (!upaNullable (aSub))
              break;
          }
        }
        else
        {
          for (final XsdParticle aSub : aMG.m_aParticles)
            _first (aSub, aOut, aSeen, nDepth + 1);
        }
      }
      finally
      {
        aSeen.remove (aMG);
      }
    }
    else
      aOut.add (aParticle);
  }

  /**
   * Collect the last positions of a particle (Glushkov last set): the element
   * and wildcard particles that can match the last child. The mirror image of
   * {@link #_first}: a sequence is walked from the right up to and including the
   * first member that is not nullable.
   *
   * @param aParticle
   *        The particle. May be <code>null</code>.
   * @param aOut
   *        Receives the positions.
   * @param aSeen
   *        The model groups on the current path; restored on return.
   * @param nDepth
   *        Current nesting depth, checked against the model limits.
   * @throws XsdUnsupportedException
   *         if the particle is nested too deeply to be walked
   */
  private static void _last (@Nullable final XsdParticle aParticle,
                             @NonNull final ICommonsList <XsdParticle> aOut,
                             @NonNull final Set <XsdModelGroup> aSeen,
                             final int nDepth)
  {
    // A maxOccurs=0 particle matches nothing
    if (aParticle == null || aParticle.m_nMax == 0)
      return;
    if (aParticle.m_aTerm instanceof final XsdModelGroup aMG)
    {
      XsdModelLimits.checkDepth (nDepth);
      if (!aSeen.add (aMG))
        return;
      try
      {
        if (aMG.m_eCompositor == EXsdCompositor.SEQUENCE)
        {
          for (int i = aMG.m_aParticles.size () - 1; i >= 0; i--)
          {
            final XsdParticle aSub = aMG.m_aParticles.get (i);
            _last (aSub, aOut, aSeen, nDepth + 1);
            if (!upaNullable (aSub))
              break;
          }
        }
        else
        {
          for (final XsdParticle aSub : aMG.m_aParticles)
            _last (aSub, aOut, aSeen, nDepth + 1);
        }
      }
      finally
      {
        aSeen.remove (aMG);
      }
    }
    else
      aOut.add (aParticle);
  }

  /**
   * @param aParticle
   *        The particle.
   * @return A new list with the first positions of the particle, see
   *         {@link #_first}.
   */
  @NonNull
  private static ICommonsList <XsdParticle> _firstOf (@NonNull final XsdParticle aParticle)
  {
    final ICommonsList <XsdParticle> ret = new CommonsArrayList <> ();
    _first (aParticle, ret, new CommonsHashSet <> (), 0);
    return ret;
  }

  /**
   * @param aParticle
   *        The particle.
   * @return A new list with the last positions of the particle, see
   *         {@link #_last}.
   */
  @NonNull
  private static ICommonsList <XsdParticle> _lastOf (@NonNull final XsdParticle aParticle)
  {
    final ICommonsList <XsdParticle> ret = new CommonsArrayList <> ();
    _last (aParticle, ret, new CommonsHashSet <> (), 0);
    return ret;
  }

  private static void _addFollow (@NonNull final ICommonsMap <XsdParticle, ICommonsList <XsdParticle>> aFollow,
                                  @NonNull final XsdParticle aFrom,
                                  @NonNull final ICommonsList <XsdParticle> aTo)
  {
    aFollow.computeIfAbsent (aFrom, k -> new CommonsArrayList <> ()).addAll (aTo);
  }

  /**
   * Build the follow sets of all positions in a particle (Glushkov follow
   * relation): for each position, the positions that may match the next child.
   * In a sequence, the last positions of each member are followed by the first
   * positions of the next members, up to and including the first one that is not
   * nullable. In an all group, the last positions of each member are followed by
   * the first positions of every other member. A choice adds no edges between
   * its members. The members are then walked recursively; a model group already
   * on the current path is skipped. Finally a particle that can repeat
   * (<code>maxOccurs</code> unbounded, or above 1 and different from
   * <code>minOccurs</code>) gets loop edges from its last to its first
   * positions; a fixed count such as <code>b{2,2}</code> gets none, because it
   * never offers a choice between looping and leaving. A particle with
   * <code>maxOccurs=0</code> contributes nothing.
   *
   * @param aParticle
   *        The particle. May be <code>null</code>.
   * @param aFollow
   *        Receives the follow sets, keyed by position (identity).
   * @param aSeen
   *        The model groups on the current path; restored on return.
   * @param nDepth
   *        Current nesting depth, checked against the model limits.
   * @throws XsdUnsupportedException
   *         if the particle is nested too deeply to be walked
   */
  private static void _follow (@Nullable final XsdParticle aParticle,
                               @NonNull final ICommonsMap <XsdParticle, ICommonsList <XsdParticle>> aFollow,
                               @NonNull final Set <XsdModelGroup> aSeen,
                               final int nDepth)
  {
    // A maxOccurs=0 particle contributes no positions
    if (aParticle == null || aParticle.m_nMax == 0)
      return;
    if (aParticle.m_aTerm instanceof final XsdModelGroup aMG)
    {
      XsdModelLimits.checkDepth (nDepth);
      if (!aSeen.add (aMG))
        return;
      try
      {
        final ICommonsList <XsdParticle> aParts = aMG.m_aParticles;
        switch (aMG.m_eCompositor)
        {
          case SEQUENCE:
            for (int i = 0; i < aParts.size (); i++)
            {
              final ICommonsList <XsdParticle> aLastI = _lastOf (aParts.get (i));
              final ICommonsList <XsdParticle> aFirstNext = new CommonsArrayList <> ();
              for (int j = i + 1; j < aParts.size (); j++)
              {
                _first (aParts.get (j), aFirstNext, new CommonsHashSet <> (), 0);
                if (!upaNullable (aParts.get (j)))
                  break;
              }
              for (final XsdParticle aLast : aLastI)
                _addFollow (aFollow, aLast, aFirstNext);
            }
            break;
          case ALL:
            // In an all group any member may follow any other
            for (int i = 0; i < aParts.size (); i++)
            {
              final ICommonsList <XsdParticle> aLastI = _lastOf (aParts.get (i));
              for (int j = 0; j < aParts.size (); j++)
              {
                if (i == j)
                  continue;
                final ICommonsList <XsdParticle> aFirstJ = _firstOf (aParts.get (j));
                for (final XsdParticle aLast : aLastI)
                  _addFollow (aFollow, aLast, aFirstJ);
              }
            }
            break;
          default:
            break;
        }
        for (final XsdParticle aSub : aParts)
          _follow (aSub, aFollow, aSeen, nDepth + 1);
      }
      finally
      {
        aSeen.remove (aMG);
      }
    }
    // A repeatable particle can loop: its last positions are followed by its
    // first. A counted particle with min == max never offers a loop-versus-exit
    // choice, so no loop edge there (mgZ005: b{2,2} followed by b{1,1} is valid)
    if (aParticle.m_nMax == XsdConstants.UNBOUNDED ||
        (aParticle.m_nMax > 1 && aParticle.m_nMin != aParticle.m_nMax))
    {
      final ICommonsList <XsdParticle> aFirst = _firstOf (aParticle);
      for (final XsdParticle aLast : _lastOf (aParticle))
        _addFollow (aFollow, aLast, aFirst);
    }
  }

  /**
   * @param aList
   *        The namespaces of a list wildcard.
   * @param aExcluded
   *        The namespaces excluded by an <code>##any</code> wildcard.
   * @return <code>true</code> if at least one namespace of the list is not
   *         excluded.
   */
  private static boolean _anyNSOutside (@NonNull final ICommonsList <String> aList,
                                        @NonNull final ICommonsList <String> aExcluded)
  {
    for (final String sNS : aList)
      if (!aExcluded.contains (sNS))
        return true;
    return false;
  }

  /**
   * go-xslt <code>upaMatchNames</code>: the set of element names a position can
   * match: its own name (unless abstract) plus every transitive
   * substitution-group member it permits. Expansion applies only to the global
   * declaration a head actually is.
   *
   * @param aSchema
   *        The schema.
   * @param aDecl
   *        The element declaration.
   * @param aCache
   *        Cache per declaration (identity).
   * @return The match names, never <code>null</code>; do not modify.
   */
  @NonNull
  static ICommonsSet <XsdName> upaMatchNames (@NonNull final XsdSchema aSchema,
                                              @NonNull final XsdElementDecl aDecl,
                                              @NonNull final Map <XsdElementDecl, ICommonsSet <XsdName>> aCache)
  {
    final ICommonsSet <XsdName> aCached = aCache.get (aDecl);
    if (aCached != null)
      return aCached;
    final ICommonsSet <XsdName> aNames = new CommonsHashSet <> ();
    aCache.put (aDecl, aNames);
    if (!aDecl.m_bAbstract)
      aNames.add (aDecl.m_aName);
    if (aSchema.m_aElements.get (aDecl.m_aName) != aDecl)
      return aNames;
    final ICommonsSet <XsdName> aSeen = new CommonsHashSet <> ();
    final ICommonsList <XsdName> aStack = new CommonsArrayList <> ();
    aStack.add (aDecl.m_aName);
    while (aStack.isNotEmpty ())
    {
      final XsdName aHead = aStack.removeLast ();
      for (final XsdElementDecl aMember : aSchema.substMembersOf (aHead))
      {
        if (!aSeen.add (aMember.m_aName))
          continue;
        // 1.1 counts abstract members for schema-time UPA too (bug 4337);
        // 1.0 keeps the exclusion (elemZ028 family)
        if ((!aMember.m_bAbstract || aSchema.m_eVersion == EXsdVersion.V11) &&
            aSchema.substitutionAllowed (aDecl, aMember))
          aNames.add (aMember.m_aName);
        aStack.add (aMember.m_aName);
      }
    }
    return aNames;
  }

  /**
   * go-xslt <code>wildcardsOverlap</code>: whether two wildcards can admit a
   * common name. Deliberately conservative: only the namespace constraint is
   * considered, and a union wildcard counts as overlapping nothing.
   *
   * @param aA
   *        First wildcard.
   * @param aB
   *        Second wildcard.
   * @return <code>true</code> if they may overlap.
   */
  static boolean wildcardsOverlap (@NonNull final XsdWildcard aA, @NonNull final XsdWildcard aB)
  {
    if (aA.m_aParts.isNotEmpty () || aB.m_aParts.isNotEmpty ())
      return false;
    final boolean bAAny = XsdWildcard.NS_ANY.equals (aA.m_sNsMode);
    final boolean bBAny = XsdWildcard.NS_ANY.equals (aB.m_sNsMode);
    final boolean bAList = XsdWildcard.NS_LIST.equals (aA.m_sNsMode);
    final boolean bBList = XsdWildcard.NS_LIST.equals (aB.m_sNsMode);
    final boolean bAOther = XsdWildcard.NS_OTHER.equals (aA.m_sNsMode);
    final boolean bBOther = XsdWildcard.NS_OTHER.equals (aB.m_sNsMode);
    if (bAAny || bBAny)
    {
      // Refinement for 1.1 notNamespace: an ##any wildcard excluding a finite
      // namespace list still shares infinitely many namespaces with anything
      // except another finite list; only there must a listed namespace survive
      if (bAAny && bBList)
        return _anyNSOutside (aB.m_aNamespaces, aA.m_aNotNS);
      if (bBAny && bAList)
        return _anyNSOutside (aA.m_aNamespaces, aB.m_aNotNS);
      return true;
    }
    if (bAList && bBList)
    {
      for (final String sNS : aA.m_aNamespaces)
        if (aB.m_aNamespaces.contains (sNS))
          return true;
      return false;
    }
    if (bAOther && bBOther)
      return true;
    if (bAOther)
    {
      for (final String sNS : aB.m_aNamespaces)
        if (!sNS.equals (aA.m_sTargetNS) && !sNS.isEmpty ())
          return true;
      return false;
    }
    // b is "other", a is "list"
    for (final String sNS : aA.m_aNamespaces)
      if (!sNS.equals (aB.m_sTargetNS) && !sNS.isEmpty ())
        return true;
    return false;
  }

  /**
   * Check one decision set (the first set of the model or the follow set of a
   * position) for competing positions. Two different element positions that can
   * match the same name ({@link #upaMatchNames}) collide. Two different wildcard
   * positions collide if they {@link #wildcardsOverlap may overlap}, in both XSD
   * versions. In XSD 1.0 a wildcard also collides with any element position of
   * the set whose match names it admits; in 1.1 the element declaration wins
   * that competition, so it is no error.
   *
   * @param aSchema
   *        The schema (substitution groups, version).
   * @param aSet
   *        The decision set; a position may occur more than once.
   * @param aNamesCache
   *        Cache of the match names per declaration.
   * @throws XsdInvalidException
   *         (code <code>cos-nonambig</code>) on the first collision
   */
  private static void _noCollision (@NonNull final XsdSchema aSchema,
                                    @NonNull final ICommonsList <XsdParticle> aRawSet,
                                    @Nullable final Map <XsdParticle, XsdParticle> aTwins,
                                    @NonNull final Map <XsdElementDecl, ICommonsSet <XsdName>> aNamesCache)
  {
    // A twin stands for its original: one particle of the schema
    final ICommonsList <XsdParticle> aSet;
    if (aTwins == null)
      aSet = aRawSet;
    else
    {
      aSet = new CommonsArrayList <> (aRawSet.size ());
      for (final XsdParticle aPos : aRawSet)
      {
        final XsdParticle aOrig = aTwins.get (aPos);
        aSet.add (aOrig != null ? aOrig : aPos);
      }
    }
    final ICommonsMap <XsdName, XsdParticle> aByName = new CommonsHashMap <> ();
    final ICommonsList <XsdParticle> aWilds = new CommonsArrayList <> ();
    for (final XsdParticle aPos : aSet)
    {
      if (aPos.m_aTerm instanceof final XsdElementDecl aDecl)
      {
        for (final XsdName aName : upaMatchNames (aSchema, aDecl, aNamesCache))
        {
          final XsdParticle aPrev = aByName.get (aName);
          if (aPrev != null && aPrev != aPos)
            throw XsdInvalidException.invalid ("cos-nonambig",
                                               "content model is not deterministic (UPA): element " + aName);
          aByName.put (aName, aPos);
        }
      }
      else
        if (aPos.m_aTerm instanceof final XsdWildcard aWC)
        {
          // Wildcard against wildcard competition violates UPA in both
          // versions; 1.1 only made wildcards weak against element declarations
          for (final XsdParticle aOther : aWilds)
          {
            if (aOther == aPos)
              continue;
            if (wildcardsOverlap ((XsdWildcard) aOther.m_aTerm, aWC))
              throw XsdInvalidException.invalid ("cos-nonambig",
                                                 "content model is not deterministic (UPA): overlapping wildcards");
          }
          if (aSchema.m_eVersion == EXsdVersion.V10)
          {
            // Element against wildcard overlap (1.0 only; in 1.1 the element
            // declaration wins the competition): a wildcard admitting a sibling
            // element position's name competes with it, substitution members
            // included
            for (final XsdParticle aEPos : aSet)
            {
              if (!(aEPos.m_aTerm instanceof final XsdElementDecl aED) || aEPos == aPos)
                continue;
              for (final XsdName aName : upaMatchNames (aSchema, aED, aNamesCache))
                if (aWC.matches (aName))
                  throw XsdInvalidException.invalid ("cos-nonambig",
                                                     "content model is not deterministic (UPA): element " +
                                                                    aName +
                                                                    " vs wildcard");
            }
          }
          aWilds.add (aPos);
        }
    }
  }

  /**
   * go-xslt <code>checkUPA</code> for one effective content model. The loader
   * calls it for every complex type, named and anonymous, with
   * {@link XsdSchema#effectiveParticle(XsdComplexType)} (go-xslt
   * <code>checkAllUPA</code>).
   *
   * @param aSchema
   *        The schema (substitution groups, version).
   * @param aRoot
   *        The effective particle; <code>null</code> for empty content.
   * @throws XsdInvalidException
   *         (code <code>cos-nonambig</code>) if the model violates UPA
   * @throws XsdUnsupportedException
   *         if the model is nested too deeply to be walked
   */
  static void checkUPA (@NonNull final XsdSchema aSchema, @Nullable final XsdParticle aRoot)
  {
    if (aRoot == null)
      return;
    final Unfolder aUnfolder = _unfold (aRoot);
    final XsdParticle aUnfolded = aUnfolder.m_aResult;
    final ICommonsMap <XsdParticle, XsdParticle> aTwins = aUnfolder.m_aTwins;
    final ICommonsMap <XsdParticle, ICommonsList <XsdParticle>> aFollow = new CommonsLinkedHashMap <> ();
    _follow (aUnfolded, aFollow, new CommonsHashSet <> (), 0);

    final ICommonsList <XsdParticle> aFirst = _firstOf (aUnfolded);
    final ICommonsMap <XsdElementDecl, ICommonsSet <XsdName>> aNamesCache = new CommonsHashMap <> ();
    _noCollision (aSchema, aFirst, aTwins, aNamesCache);
    for (final ICommonsList <XsdParticle> aSet : aFollow.values ())
      _noCollision (aSchema, aSet, aTwins, aNamesCache);
  }

  /**
   * go-xslt <code>upaNullable</code>.
   *
   * @param aParticle
   *        The particle.
   * @return <code>true</code> if the particle can match the empty sequence.
   * @throws XsdUnsupportedException
   *         if the particle is nested too deeply to be walked
   */
  static boolean upaNullable (@Nullable final XsdParticle aParticle)
  {
    return _nullableSeen (aParticle, new CommonsHashSet <> (), 0);
  }
}
