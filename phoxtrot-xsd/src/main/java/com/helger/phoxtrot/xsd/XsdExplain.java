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

import java.util.Arrays;
import java.util.BitSet;
import java.util.function.IntPredicate;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.CommonsLinkedHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.IXdmNode;

/**
 * Explaining a content-model mismatch (go-xslt <code>explain.go</code>).
 * <p>
 * The matcher ({@link XsdContentMatcher}) decides whether children satisfy a
 * content model; it cannot say what is wrong. When it has said "no" (and only
 * then), this class replays the children through a small position automaton
 * built from the same particle tree and names the defects one by one: a
 * required element that is missing, an element that occurs more often than
 * allowed, one that is not allowed at all, one that stands in the wrong place.
 * The repair it assumes is always the cheapest one - fewest missing elements (a
 * shortest path through the automaton) - so that independent defects are
 * reported independently.
 * <p>
 * Nothing here decides validity. A model it cannot express (<code>xs:all</code>,
 * open content, huge occurrence bounds) yields no explanation, and the caller
 * keeps the generic diagnostic. Every walk is iterative or bounded: the group
 * nesting that is followed is limited to {@link #MAX_GROUP_DEPTH}.
 *
 * @author Philip Helger
 */
@Immutable
final class XsdExplain
{
  /** Beyond this many automaton states the model is not explained. */
  private static final int NFA_MAX_STATES = 60000;
  /** The largest min / (max-min) that is unrolled copy by copy. */
  private static final int NFA_MAX_UNROLL = 120;
  /** Defects reported per parent. */
  private static final int NFA_MAX_ERRORS = 100;
  /** The deepest group nesting the automaton follows. */
  private static final int MAX_GROUP_DEPTH = 100;
  /** Beyond this many states the automaton of {@link #buildSubsetNfa} is not built. */
  private static final int SUBSET_MAX_STATES = 10000;
  /** The most count vectors (states) of one xs:all in {@link #buildSubsetNfa}. */
  private static final int ALL_MAX_VECTORS = 4096;
  /** The most children explained. */
  private static final int MAX_KIDS = 5000;
  private static final int INF = Integer.MAX_VALUE >> 1;

  /** The kinds of {@link XsdError#kind()}. */
  static final String KIND_MISSING = "missing";
  static final String KIND_TOO_MANY = "too-many";
  static final String KIND_UNEXPECTED = "unexpected";
  static final String KIND_ORDER = "order";

  @PresentForCodeCoverage
  private static final XsdExplain INSTANCE = new XsdExplain ();

  private XsdExplain ()
  {}

  /** An enclosing group together with the particle that holds it (the group's own occurrence bounds). */
  @Immutable
  private record AncEntry (@NonNull XsdModelGroup group, @NonNull XsdParticle particle)
  {}

  /** An edge label: an element declaration or a wildcard with the context it stands in. */
  @Immutable
  static final class Label
  {
    final XsdElementDecl m_aDecl;
    final XsdWildcard m_aWildcard;
    final XsdParticle m_aPart;
    final ICommonsList <AncEntry> m_aAnc;

    Label (@Nullable final XsdElementDecl aDecl,
           @Nullable final XsdWildcard aWildcard,
           @NonNull final XsdParticle aPart,
           @NonNull final ICommonsList <AncEntry> aAnc)
    {
      m_aDecl = aDecl;
      m_aWildcard = aWildcard;
      m_aPart = aPart;
      m_aAnc = aAnc;
    }
  }

  /** A labelled edge of the automaton: the target state and its label. */
  @Immutable
  record Edge (int to, @NonNull Label label)
  {}

  /** A growable int array. */
  @NotThreadSafe
  private static final class IntList
  {
    private int [] m_aData = new int [4];
    private int m_nSize;

    void add (final int n)
    {
      if (m_nSize == m_aData.length)
        m_aData = Arrays.copyOf (m_aData, m_nSize * 2);
      m_aData[m_nSize++] = n;
    }

    int get (final int i)
    {
      return m_aData[i];
    }

    int size ()
    {
      return m_nSize;
    }
  }

  /** The position automaton: states, epsilon edges, labelled edges and both reversed. */
  @NotThreadSafe
  static final class Nfa
  {
    final ICommonsList <IntList> m_aEps = new CommonsArrayList <> ();
    final ICommonsList <ICommonsList <Edge>> m_aOut = new CommonsArrayList <> ();
    final ICommonsList <IntList> m_aRevEps = new CommonsArrayList <> ();
    /** Reverse labelled edges: source states. */
    final ICommonsList <IntList> m_aRevOut = new CommonsArrayList <> ();
    int m_nStart;
    int m_nAccept;

    int size ()
    {
      return m_aEps.size ();
    }

    /**
     * The epsilon closure of a state set: the states plus every state reachable
     * from them over epsilon edges only, found with an explicit stack.
     *
     * @return A new set; the argument is not modified.
     */
    @NonNull
    BitSet closure (@NonNull final BitSet aSet)
    {
      final BitSet ret = (BitSet) aSet.clone ();
      int [] aStack = new int [16];
      int nSP = 0;
      for (int q = aSet.nextSetBit (0); q >= 0; q = aSet.nextSetBit (q + 1))
      {
        if (nSP == aStack.length)
          aStack = Arrays.copyOf (aStack, nSP * 2);
        aStack[nSP++] = q;
      }
      while (nSP > 0)
      {
        final IntList aEps = m_aEps.get (aStack[--nSP]);
        for (int i = 0; i < aEps.size (); i++)
        {
          final int e = aEps.get (i);
          if (!ret.get (e))
          {
            ret.set (e);
            if (nSP == aStack.length)
              aStack = Arrays.copyOf (aStack, nSP * 2);
            aStack[nSP++] = e;
          }
        }
      }
      return ret;
    }
  }

  /** Builds the automaton of a particle with its occurrence bounds, unrolled. */
  @NotThreadSafe
  private static final class NfaBuilder
  {
    final Nfa m_aNfa = new Nfa ();
    ICommonsList <AncEntry> m_aAnc = new CommonsArrayList <> ();
    int m_nDepth;
    boolean m_bFail;
    /**
     * Build a loop for bounds too large to unroll instead of failing: the
     * automaton then accepts more than the model, never less (for
     * {@link XsdDeclAttribution}, which only follows children through the
     * model).
     */
    boolean m_bLoose;
    /**
     * Build an xs:all as an automaton over the occurrence counts of its
     * members instead of failing (for {@link #buildSubsetNfa}).
     */
    boolean m_bAllGroups;
    /** The most states; beyond it the build fails. */
    int m_nMaxStates = NFA_MAX_STATES;

    /**
     * Add a new state without edges. Once the automaton holds
     * {@link #m_nMaxStates} states nothing is added: the builder is marked as
     * failed and state 0 is returned.
     *
     * @return The index of the new state.
     */
    int state ()
    {
      if (m_aNfa.size () >= m_nMaxStates)
      {
        m_bFail = true;
        return 0;
      }
      m_aNfa.m_aEps.add (new IntList ());
      m_aNfa.m_aOut.add (new CommonsArrayList <> ());
      m_aNfa.m_aRevEps.add (new IntList ());
      m_aNfa.m_aRevOut.add (new IntList ());
      return m_aNfa.size () - 1;
    }

    /**
     * Add an epsilon edge and its reverse; ignored once the build has failed.
     */
    void epsEdge (final int nFrom, final int nTo)
    {
      if (m_bFail)
        return;
      m_aNfa.m_aEps.get (nFrom).add (nTo);
      m_aNfa.m_aRevEps.get (nTo).add (nFrom);
    }

    /**
     * Add a labelled edge and its reverse; ignored once the build has failed.
     */
    void edge (final int nFrom, final int nTo, @NonNull final Label aLabel)
    {
      if (m_bFail)
        return;
      m_aNfa.m_aOut.get (nFrom).add (new Edge (nTo, aLabel));
      m_aNfa.m_aRevOut.get (nTo).add (nFrom);
    }

    /** @return in and out state of the fragment of p with its occurrence bounds */
    @NonNull
    int [] particle (@NonNull final XsdParticle aParticleIn)
    {
      XsdParticle aParticle = aParticleIn;
      if (m_bLoose &&
          (aParticle.m_nMin > NFA_MAX_UNROLL ||
           (aParticle.m_nMax != XsdConstants.UNBOUNDED && (long) aParticle.m_nMax - aParticle.m_nMin > NFA_MAX_UNROLL)))
        aParticle = new XsdParticle (Math.min (aParticle.m_nMin, 1), XsdConstants.UNBOUNDED, aParticle.m_aTerm);
      final int nIn = state ();
      int nCur = nIn;
      if (aParticle.m_nMin > NFA_MAX_UNROLL)
      {
        m_bFail = true;
        return new int [] { nIn, nIn };
      }
      for (int i = 0; i < aParticle.m_nMin && !m_bFail; i++)
      {
        final int [] aTerm = term (aParticle);
        epsEdge (nCur, aTerm[0]);
        nCur = aTerm[1];
      }
      if (aParticle.m_nMax == XsdConstants.UNBOUNDED)
      {
        final int nHub = state ();
        epsEdge (nCur, nHub);
        final int [] aTerm = term (aParticle);
        epsEdge (nHub, aTerm[0]);
        epsEdge (aTerm[1], nHub);
        return new int [] { nIn, nHub };
      }
      final long nOpt = (long) aParticle.m_nMax - aParticle.m_nMin;
      if (nOpt > NFA_MAX_UNROLL)
      {
        m_bFail = true;
        return new int [] { nIn, nIn };
      }
      final int nExit = state ();
      for (int i = 0; i < nOpt && !m_bFail; i++)
      {
        epsEdge (nCur, nExit);
        final int [] aTerm = term (aParticle);
        epsEdge (nCur, aTerm[0]);
        nCur = aTerm[1];
      }
      epsEdge (nCur, nExit);
      return new int [] { nIn, nExit };
    }

    /**
     * Build one occurrence of an xs:all between nIn and nOut: a state per
     * vector of member occurrence counts, an edge for each member with room
     * from a vector to the one with that member's count raised, and an epsilon
     * edge to nOut from every vector that meets all minOccurs. A member without
     * upper bound is counted up to max(minOccurs, 1), where it loops. The
     * members are elements and wildcards (an xs:all holds nothing else);
     * anything else, a bound above {@link #NFA_MAX_UNROLL} or more than
     * {@link #ALL_MAX_VECTORS} vectors fails the build.
     */
    void allGroup (@NonNull final XsdModelGroup aMG, final int nIn, final int nOut)
    {
      final ICommonsList <XsdParticle> aMembers = XsdContentMatcher.allMembers (aMG);
      if (aMembers == null)
      {
        m_bFail = true;
        return;
      }
      final int nMembers = aMembers.size ();
      final int [] aCap = new int [nMembers];
      final int [] aRadix = new int [nMembers];
      int nVectors = 1;
      for (int i = 0; i < nMembers; i++)
      {
        final XsdParticle aSub = aMembers.get (i);
        if (!(aSub.m_aTerm instanceof XsdElementDecl) && !(aSub.m_aTerm instanceof XsdWildcard))
        {
          m_bFail = true;
          return;
        }
        aCap[i] = aSub.m_nMax == XsdConstants.UNBOUNDED ? Math.max (aSub.m_nMin, 1) : aSub.m_nMax;
        if (aCap[i] > NFA_MAX_UNROLL || (long) nVectors * (aCap[i] + 1) > ALL_MAX_VECTORS)
        {
          m_bFail = true;
          return;
        }
        aRadix[i] = nVectors;
        nVectors *= aCap[i] + 1;
      }
      final int nFirst = m_aNfa.size ();
      for (int v = 0; v < nVectors; v++)
        state ();
      if (m_bFail)
        return;
      epsEdge (nIn, nFirst);
      for (int v = 0; v < nVectors; v++)
      {
        boolean bDone = true;
        for (int i = 0; i < nMembers; i++)
        {
          final XsdParticle aSub = aMembers.get (i);
          final int nCount = (v / aRadix[i]) % (aCap[i] + 1);
          final Label aLabel = aSub.m_aTerm instanceof final XsdElementDecl aDecl ? new Label (aDecl, null, aSub, m_aAnc)
                                                                                    : new Label (null,
                                                                                                 (XsdWildcard) aSub.m_aTerm,
                                                                                                 aSub,
                                                                                                 m_aAnc);
          if (nCount < aCap[i])
            edge (nFirst + v, nFirst + v + aRadix[i], aLabel);
          else
            if (aSub.m_nMax == XsdConstants.UNBOUNDED)
              edge (nFirst + v, nFirst + v, aLabel);
          if (nCount < aSub.m_nMin)
            bDone = false;
        }
        if (bDone)
          epsEdge (nFirst + v, nOut);
      }
    }

    /** @return in and out state of one occurrence of the particle's term */
    @NonNull
    int [] term (@NonNull final XsdParticle aParticle)
    {
      final int nIn = state ();
      final int nOut = state ();
      final int [] ret = new int [] { nIn, nOut };
      if (m_bFail)
        return ret;
      if (aParticle.m_aTerm instanceof final XsdElementDecl aDecl)
        edge (nIn, nOut, new Label (aDecl, null, aParticle, m_aAnc));
      else
        if (aParticle.m_aTerm instanceof final XsdWildcard aWC)
          edge (nIn, nOut, new Label (null, aWC, aParticle, m_aAnc));
        else
          if (aParticle.m_aTerm instanceof final XsdModelGroup aMG)
          {
            if ((aMG.m_eCompositor == EXsdCompositor.ALL && !m_bAllGroups) || m_nDepth > MAX_GROUP_DEPTH)
            {
              m_bFail = true;
              return ret;
            }
            final ICommonsList <AncEntry> aSaved = m_aAnc;
            final ICommonsList <AncEntry> aNew = new CommonsArrayList <> (aSaved.size () + 1);
            aNew.add (new AncEntry (aMG, aParticle));
            aNew.addAll (aSaved);
            m_aAnc = aNew;
            m_nDepth++;
            if (aMG.m_eCompositor == EXsdCompositor.ALL)
              allGroup (aMG, nIn, nOut);
            else
              if (aMG.m_eCompositor == EXsdCompositor.CHOICE)
              {
                for (final XsdParticle aSub : aMG.m_aParticles)
                {
                  final int [] aFrag = particle (aSub);
                  epsEdge (nIn, aFrag[0]);
                  epsEdge (aFrag[1], nOut);
                }
              }
              else
              {
                int nCur = nIn;
                for (final XsdParticle aSub : aMG.m_aParticles)
                {
                  final int [] aFrag = particle (aSub);
                  epsEdge (nCur, aFrag[0]);
                  nCur = aFrag[1];
                }
                epsEdge (nCur, nOut);
              }
            m_nDepth--;
            m_aAnc = aSaved;
          }
          else
            m_bFail = true;
      return ret;
    }
  }

  /**
   * Build the position automaton of a particle with its occurrence bounds:
   * the start state is the entry of the particle, the accepting state its
   * exit.
   *
   * @return The automaton, or <code>null</code> if the model cannot be
   *         expressed: an <code>xs:all</code> group, a term that is neither an
   *         element, a wildcard nor a model group, group nesting deeper than
   *         {@link #MAX_GROUP_DEPTH}, a minOccurs or a finite
   *         maxOccurs-minOccurs above {@link #NFA_MAX_UNROLL}, or more than
   *         {@link #NFA_MAX_STATES} states.
   */
  @Nullable
  private static Nfa _buildNfa (@NonNull final XsdParticle aParticle)
  {
    return _buildNfa (aParticle, false);
  }

  @Nullable
  private static Nfa _buildNfa (@NonNull final XsdParticle aParticle, final boolean bLoose)
  {
    final NfaBuilder aBuilder = new NfaBuilder ();
    aBuilder.m_bLoose = bLoose;
    final int [] aFrag = aBuilder.particle (aParticle);
    if (aBuilder.m_bFail)
      return null;
    aBuilder.m_aNfa.m_nStart = aFrag[0];
    aBuilder.m_aNfa.m_nAccept = aFrag[1];
    return aBuilder.m_aNfa;
  }

  /**
   * Build the automaton {@link XsdDeclAttribution} follows the children through
   * (go-xslt <code>buildAttributionNFA</code>): occurrence bounds too large to
   * unroll become loops instead of failing the build.
   *
   * @param aParticle
   *        The content model; may be <code>null</code>.
   * @return The automaton, or <code>null</code> if the model cannot be
   *         expressed (no particle, an <code>xs:all</code> group, too deep
   *         nesting or too many states).
   */
  @Nullable
  static Nfa buildAttributionNfa (@Nullable final XsdParticle aParticle)
  {
    return aParticle == null ? null : _buildNfa (aParticle, true);
  }

  /**
   * Build the automaton {@link #hasValidationPath} follows the children
   * through: the exact one, since a loop for large bounds would let an element
   * particle take a child that the model gives to a wildcard.
   *
   * @param aParticle
   *        The content model.
   * @return The automaton, or <code>null</code> if the model cannot be
   *         expressed (see {@link #_buildNfa(XsdParticle)}).
   */
  @Nullable
  static Nfa buildValidationPathNfa (@NonNull final XsdParticle aParticle)
  {
    return _buildNfa (aParticle, false);
  }

  /**
   * Build the automaton {@link XsdContentSubset} compares two content models
   * with: the exact one, with xs:all groups as automata over the occurrence
   * counts of their members, and with at most {@link #SUBSET_MAX_STATES}
   * states.
   *
   * @param aParticle
   *        The content model; <code>null</code> for empty content, whose
   *        automaton accepts only the empty sequence.
   * @return The automaton, or <code>null</code> if the model cannot be
   *         expressed (too deep nesting, too large bounds, too many states).
   */
  @Nullable
  static Nfa buildSubsetNfa (@Nullable final XsdParticle aParticle)
  {
    final NfaBuilder aBuilder = new NfaBuilder ();
    aBuilder.m_bAllGroups = true;
    aBuilder.m_nMaxStates = SUBSET_MAX_STATES;
    if (aParticle == null)
    {
      final int nState = aBuilder.state ();
      aBuilder.m_aNfa.m_nStart = nState;
      aBuilder.m_aNfa.m_nAccept = nState;
      return aBuilder.m_aNfa;
    }
    final int [] aFrag = aBuilder.particle (aParticle);
    if (aBuilder.m_bFail)
      return null;
    aBuilder.m_aNfa.m_nStart = aFrag[0];
    aBuilder.m_aNfa.m_nAccept = aFrag[1];
    return aBuilder.m_aNfa;
  }

  /**
   * Read one child along the validation-path (XSD 1.1 section 3.8.4.2) from a
   * closed state set: where an element edge accepts the child, the wildcard
   * edges that accept it are not followed.
   *
   * @param aSchema
   *        The schema (substitution groups).
   * @param aNfa
   *        The automaton.
   * @param aCur
   *        The closed state set before the child. Not modified.
   * @param aName
   *        The name of the child.
   * @param aTakers
   *        If not <code>null</code>, receives the labels of the edges that take
   *        the child (all elements or all wildcards).
   * @return The closed state set after the child; empty if no particle takes
   *         it.
   */
  @NonNull
  static BitSet stepValidationPath (@NonNull final XsdSchema aSchema,
                                    @NonNull final Nfa aNfa,
                                    @NonNull final BitSet aCur,
                                    @NonNull final XsdName aName,
                                    @Nullable final ICommonsList <Label> aTakers)
  {
    final BitSet aByElement = new BitSet ();
    final BitSet aByWildcard = new BitSet ();
    for (int q = aCur.nextSetBit (0); q >= 0; q = aCur.nextSetBit (q + 1))
      for (final Edge aEdge : aNfa.m_aOut.get (q))
        if (labelMatches (aSchema, aEdge.label (), aName))
        {
          if (aEdge.label ().m_aDecl != null)
            aByElement.set (aEdge.to ());
          else
            aByWildcard.set (aEdge.to ());
        }
    // An element particle goes before a competing wildcard
    final boolean bElement = !aByElement.isEmpty ();
    final BitSet aNext = bElement ? aByElement : aByWildcard;
    if (aNext.isEmpty ())
      return aNext;
    if (aTakers != null)
      for (int q = aCur.nextSetBit (0); q >= 0; q = aCur.nextSetBit (q + 1))
        for (final Edge aEdge : aNfa.m_aOut.get (q))
          if ((aEdge.label ().m_aDecl != null) == bElement && labelMatches (aSchema, aEdge.label (), aName))
            aTakers.add (aEdge.label ());
    return aNfa.closure (aNext);
  }

  /**
   * Whether a sequence of children has a validation-path in a content model
   * (XSD 1.1 section 3.8.4.2): a path that takes a child with a wildcard
   * particle only where no path of the children before it, the same up to
   * there, takes it with an element particle. Followed through the automaton
   * of the model as a set of states: where an element edge accepts a child,
   * the wildcard edges that accept it are not followed. In a model that
   * satisfies Unique Particle Attribution only an element particle and a
   * wildcard particle can compete, so the states left after each child are
   * those of one path, and the set decides exactly. The sequence must also be
   * in the language of the model, which the caller checks first.
   *
   * @param aSchema
   *        The schema (substitution groups).
   * @param aNfa
   *        The automaton of {@link #buildValidationPathNfa}.
   * @param aNames
   *        The names of the children, in order.
   * @return <code>true</code> if the children have a validation-path.
   */
  static boolean hasValidationPath (@NonNull final XsdSchema aSchema,
                                    @NonNull final Nfa aNfa,
                                    @NonNull final XsdName [] aNames)
  {
    final BitSet aStart = new BitSet ();
    aStart.set (aNfa.m_nStart);
    BitSet aCur = aNfa.closure (aStart);
    for (final XsdName aName : aNames)
    {
      aCur = stepValidationPath (aSchema, aNfa, aCur, aName, null);
      if (aCur.isEmpty ())
        return false;
    }
    return aCur.get (aNfa.m_nAccept);
  }

  /**
   * @return <code>true</code> if a child with the expanded name is matched by
   *         the label: by the element declaration (including its substitution
   *         group members, as decided by
   *         {@link XsdSchema#matchesElementName}) or by the wildcard
   *         ({@link XsdWildcard#matches}).
   */
  static boolean labelMatches (@NonNull final XsdSchema aSchema,
                                        @NonNull final Label aLabel,
                                        @NonNull final XsdName aName)
  {
    if (aLabel.m_aDecl != null)
      return aSchema.matchesElementName (aLabel.m_aDecl, aName);
    return aLabel.m_aWildcard.matches (aName);
  }

  /** The new (closed) state set after a child, and the labels the child was matched by. */
  @Immutable
  private record StepResult (@NonNull BitSet next, @NonNull ICommonsList <Label> labels)
  {}

  /** Consume one child from the state set cur. */
  @NonNull
  private static StepResult _step (@NonNull final XsdSchema aSchema,
                                   @NonNull final Nfa aNfa,
                                   @NonNull final BitSet aCur,
                                   @NonNull final XsdName aName)
  {
    final BitSet aNext = new BitSet ();
    final ICommonsList <Label> aLabels = new CommonsArrayList <> ();
    for (int q = aCur.nextSetBit (0); q >= 0; q = aCur.nextSetBit (q + 1))
      for (final Edge aEdge : aNfa.m_aOut.get (q))
        if (labelMatches (aSchema, aEdge.label (), aName))
        {
          aNext.set (aEdge.to ());
          aLabels.add (aEdge.label ());
        }
    return new StepResult (aNfa.closure (aNext), aLabels);
  }

  /**
   * For every state, the fewest labelled edges (elements that would have to be
   * inserted) on a path to a goal state; epsilon edges are free.
   */
  @NonNull
  private static int [] _distToGoal (@NonNull final Nfa aNfa, @NonNull final IntPredicate aGoal)
  {
    final int [] aDist = new int [aNfa.size ()];
    Arrays.fill (aDist, INF);
    // 0-1 BFS on the reverse graph, as two alternating frontiers
    IntList aCur = new IntList ();
    IntList aNext = new IntList ();
    for (int q = 0; q < aDist.length; q++)
      if (aGoal.test (q))
      {
        aDist[q] = 0;
        aCur.add (q);
      }
    for (int d = 0; aCur.size () > 0; d++)
    {
      for (int i = 0; i < aCur.size (); i++) // aCur grows while epsilon edges are followed
      {
        final int q = aCur.get (i);
        if (aDist[q] != d)
          continue;
        final IntList aRevEps = aNfa.m_aRevEps.get (q);
        for (int j = 0; j < aRevEps.size (); j++)
        {
          final int f = aRevEps.get (j);
          if (aDist[f] > d)
          {
            aDist[f] = d;
            aCur.add (f);
          }
        }
        final IntList aRevOut = aNfa.m_aRevOut.get (q);
        for (int j = 0; j < aRevOut.size (); j++)
        {
          final int f = aRevOut.get (j);
          if (aDist[f] > d + 1)
          {
            aDist[f] = d + 1;
            aNext.add (f);
          }
        }
      }
      aCur = aNext;
      aNext = new IntList ();
    }
    return aDist;
  }

  /** The alternative labels at each step of a cheapest insertion path, and the closed state set reached. */
  @Immutable
  private record Insertions (@NonNull ICommonsList <ICommonsList <Label>> steps, @NonNull BitSet reached)
  {}

  /**
   * Walk a cheapest insertion path from cur (closed) to a goal state given
   * dist.
   */
  @NonNull
  private static Insertions _insertions (@NonNull final Nfa aNfa, @NonNull final BitSet aCurIn, @NonNull final int [] aDist)
  {
    BitSet aCur = aCurIn;
    int d = INF;
    for (int q = aCur.nextSetBit (0); q >= 0; q = aCur.nextSetBit (q + 1))
      if (aDist[q] < d)
        d = aDist[q];
    final ICommonsList <ICommonsList <Label>> aSteps = new CommonsArrayList <> ();
    if (d >= INF)
      return new Insertions (aSteps, aCur);
    for (; d > 0; d--)
    {
      final ICommonsList <Label> aAlts = new CommonsArrayList <> ();
      final BitSet aTargets = new BitSet ();
      for (int q = aCur.nextSetBit (0); q >= 0; q = aCur.nextSetBit (q + 1))
      {
        if (aDist[q] != d)
          continue;
        for (final Edge aEdge : aNfa.m_aOut.get (q))
          if (aDist[aEdge.to ()] == d - 1)
          {
            aAlts.add (aEdge.label ());
            aTargets.set (aEdge.to ());
          }
      }
      aSteps.add (aAlts);
      aCur = aNfa.closure (aTargets);
    }
    return new Insertions (aSteps, aCur);
  }

  /** One finding of {@link #_explainContent}. */
  @Immutable
  private static final class CardDefect
  {
    final String m_sKind;
    final IXdmNode m_aKid;
    /** missing: the alternatives; order: what was expected */
    final ICommonsList <Label> m_aAlts;
    /** too-many: the label the earlier occurrences used */
    final Label m_aPrev;
    /** too-many: the group that occurs more often than allowed */
    final AncEntry m_aGroup;

    CardDefect (@NonNull final String sKind,
                @Nullable final IXdmNode aKid,
                @Nullable final ICommonsList <Label> aAlts,
                @Nullable final Label aPrev,
                @Nullable final AncEntry aGroup)
    {
      m_sKind = sKind;
      m_aKid = aKid;
      m_aAlts = aAlts;
      m_aPrev = aPrev;
      m_aGroup = aGroup;
    }
  }

  /** The labels that could be consumed next from cur. */
  @NonNull
  private static ICommonsList <Label> _expectedFrom (@NonNull final Nfa aNfa, @NonNull final BitSet aCur)
  {
    final ICommonsList <Label> ret = new CommonsArrayList <> ();
    final ICommonsSet <XsdElementDecl> aSeen = new CommonsHashSet <> ();
    for (int q = aCur.nextSetBit (0); q >= 0; q = aCur.nextSetBit (q + 1))
      for (final Edge aEdge : aNfa.m_aOut.get (q))
      {
        if (aEdge.label ().m_aDecl != null && !aSeen.add (aEdge.label ().m_aDecl))
          continue;
        ret.add (aEdge.label ());
      }
    return ret;
  }

  /**
   * Find the enclosing group of the child just consumed that has used up its
   * occurrences although the next child would be valid as the start of one more
   * iteration of it - a second alternative of a choice that may occur once,
   * say. That child is "too many" of the group, not out of order.
   */
  @Nullable
  private static AncEntry _exhaustedGroup (@NonNull final XsdSchema aSchema,
                                           @NonNull final XsdParticle aRoot,
                                           @NonNull final ICommonsList <Label> aLast,
                                           @NonNull final XsdName aName)
  {
    for (final Label aLabel : aLast)
      for (final AncEntry aAnc : aLabel.m_aAnc)
      {
        if (aAnc.particle () == aRoot || aAnc.particle ().m_nMax == XsdConstants.UNBOUNDED)
          continue;
        final Nfa aNfa = _buildNfa (new XsdParticle (1, 1, aAnc.group ()));
        if (aNfa == null)
          continue;
        final BitSet aStart = new BitSet ();
        aStart.set (aNfa.m_nStart);
        if (!_step (aSchema, aNfa, aNfa.closure (aStart), aName).next ().isEmpty ())
          return aAnc;
      }
    return null;
  }

  /**
   * Name what keeps kids from satisfying p.
   *
   * @return the defects, or <code>null</code> when it cannot (an unsupported
   *         model, or the automaton accepts what the matcher refused - in both
   *         cases the caller reports the generic mismatch)
   */
  @Nullable
  private static ICommonsList <CardDefect> _explainContent (@NonNull final XsdSchema aSchema,
                                                            @Nullable final XsdParticle aParticle,
                                                            @NonNull final ICommonsList <IXdmNode> aKids)
  {
    if (aParticle == null || aKids.size () > MAX_KIDS)
      return null;
    final Nfa aNfa = _buildNfa (aParticle);
    if (aNfa == null)
      return null;
    final ICommonsList <CardDefect> aDefects = new CommonsArrayList <> ();
    final ICommonsSet <XsdElementDecl> aDeclared = new CommonsHashSet <> ();
    for (final ICommonsList <Edge> aEdges : aNfa.m_aOut)
      for (final Edge aEdge : aEdges)
        if (aEdge.label ().m_aDecl != null)
          aDeclared.add (aEdge.label ().m_aDecl);
    final BitSet aStart = new BitSet ();
    aStart.set (aNfa.m_nStart);
    BitSet aCur = aNfa.closure (aStart);
    final ICommonsList <Label> aConsumed = new CommonsArrayList <> ();
    ICommonsList <Label> aLastLabels = new CommonsArrayList <> (); // the labels the previous child was matched by
    // elements reported as misplaced, expected to turn up later
    final ICommonsMap <XsdElementDecl, Integer> aMoved = new CommonsLinkedHashMap <> ();
    for (int i = 0; i < aKids.size (); i++)
    {
      if (aDefects.size () >= NFA_MAX_ERRORS)
        return aDefects;
      final IXdmNode aKid = aKids.get (i);
      final XsdName aName = XsdInstanceValidator.nameOf (aKid);
      final StepResult aStep = _step (aSchema, aNfa, aCur, aName);
      if (!aStep.next ().isEmpty ())
      {
        aCur = aStep.next ();
        aConsumed.addAll (aStep.labels ());
        aLastLabels = aStep.labels ();
        continue;
      }
      // a misplaced element reported earlier turns up where it belongs
      XsdElementDecl aMovedDecl = null;
      for (final var aEntry : aMoved.entrySet ())
        if (aEntry.getValue ().intValue () > 0 && aSchema.matchesElementName (aEntry.getKey (), aName))
          aMovedDecl = aEntry.getKey ();
      if (aMovedDecl != null)
      {
        aMoved.put (aMovedDecl, Integer.valueOf (aMoved.get (aMovedDecl).intValue () - 1));
        continue;
      }
      final int [] aDist = _distToGoal (aNfa, q -> {
        for (final Edge aEdge : aNfa.m_aOut.get (q))
          if (labelMatches (aSchema, aEdge.label (), aName))
            return true;
        return false;
      });
      int nBest = INF;
      for (int q = aCur.nextSetBit (0); q >= 0; q = aCur.nextSetBit (q + 1))
        if (aDist[q] < nBest)
          nBest = aDist[q];
      if (nBest < INF)
      {
        final Insertions aIns = _insertions (aNfa, aCur, aDist);
        boolean bLater = false;
        if (!aIns.steps ().isEmpty ())
          for (final Label aAlt : aIns.steps ().get (0))
            for (int k = i + 1; k < aKids.size (); k++)
              if (labelMatches (aSchema, aAlt, XsdInstanceValidator.nameOf (aKids.get (k))))
                bLater = true;
        if (bLater)
        {
          // the element that should come first is there, just later: this
          // child is out of order rather than the other missing
          aDefects.add (new CardDefect (KIND_ORDER, aKid, aIns.steps ().get (0), null, null));
          for (final Label aAlt : aIns.steps ().get (0))
            if (aAlt.m_aDecl != null)
            {
              final Integer aCount = aMoved.get (aAlt.m_aDecl);
              aMoved.put (aAlt.m_aDecl, Integer.valueOf (aCount == null ? 1 : aCount.intValue () + 1));
            }
          for (int s = 1; s < aIns.steps ().size (); s++)
            aDefects.add (new CardDefect (KIND_MISSING, null, aIns.steps ().get (s), null, null));
        }
        else
          for (final ICommonsList <Label> aAlts : aIns.steps ())
            aDefects.add (new CardDefect (KIND_MISSING, null, aAlts, null, null));
        final StepResult aAfter = _step (aSchema, aNfa, aIns.reached (), aName);
        aCur = aAfter.next ();
        aConsumed.addAll (aAfter.labels ());
        aLastLabels = aAfter.labels ();
        continue;
      }
      // nothing can be inserted to make the child acceptable: it is surplus
      Label aPrev = null;
      for (int j = aConsumed.size () - 1; j >= 0; j--)
        if (labelMatches (aSchema, aConsumed.get (j), aName))
        {
          aPrev = aConsumed.get (j);
          break;
        }
      AncEntry aGroup = null;
      // The element's own wording wins; otherwise a group that has used up its
      // occurrences (below the content model itself) is the better culprit.
      if (aPrev == null || _cardMessages (KIND_TOO_MANY, new CommonsArrayList <> (aPrev)).isEmpty ())
        aGroup = _exhaustedGroup (aSchema, aParticle, aLastLabels, aName);
      if (aPrev != null && aGroup == null)
        aDefects.add (new CardDefect (KIND_TOO_MANY, aKid, null, aPrev, null));
      else
        if (aGroup != null)
          aDefects.add (new CardDefect (KIND_TOO_MANY, aKid, null, aPrev, aGroup));
        else
        {
          boolean bKnown = false;
          for (final XsdElementDecl aDecl : aDeclared)
            if (aSchema.matchesElementName (aDecl, aName))
            {
              bKnown = true;
              break;
            }
          if (bKnown)
            aDefects.add (new CardDefect (KIND_ORDER, aKid, _expectedFrom (aNfa, aCur), null, null));
          else
            aDefects.add (new CardDefect (KIND_UNEXPECTED, aKid, null, null, null));
        }
    }
    if (!aCur.get (aNfa.m_nAccept))
    {
      final int nAccept = aNfa.m_nAccept;
      final int [] aDist = _distToGoal (aNfa, q -> q == nAccept);
      for (final ICommonsList <Label> aAlts : _insertions (aNfa, aCur, aDist).steps ())
        aDefects.add (new CardDefect (KIND_MISSING, null, aAlts, null, null));
    }
    return aDefects;
  }

  /**
   * Render an expanded name the way the instance writes it: the local name when
   * the namespace is the default one there, prefix:local when a prefix is bound
   * to it, Clark notation otherwise.
   */
  @NonNull
  private static String _displayName (@NonNull final IXdmNode aElement, @NonNull final XsdName aName)
  {
    if (aName.space ().isEmpty ())
      return aName.local ();
    final ICommonsMap <String, String> aNS = aElement.getInScopeNamespaces ();
    if (aName.space ().equals (aNS.get ("")))
      return aName.local ();
    String sBest = null;
    for (final var aEntry : aNS.entrySet ())
      if (!aEntry.getKey ().isEmpty () &&
          aEntry.getValue ().equals (aName.space ()) &&
          (sBest == null || aEntry.getKey ().compareTo (sBest) < 0))
        sBest = aEntry.getKey ();
    if (sBest != null)
      return sBest + ":" + aName.local ();
    return _clark (aName);
  }

  /**
   * @return The display name of a label's element declaration in the
   *         instance's prefixes, or <code>"(any element)"</code> for a
   *         wildcard.
   */
  @NonNull
  private static String _display (@NonNull final Label aLabel, @NonNull final IXdmNode aElement)
  {
    if (aLabel.m_aDecl != null)
      return _displayName (aElement, aLabel.m_aDecl.m_aName);
    return "(any element)";
  }

  /**
   * Join the display names of alternative labels with <code>" or "</code>,
   * each distinct name once in the order first seen. If more than nMax (when
   * positive) names remain, only the first nMax are shown followed by
   * <code>" or …"</code>.
   */
  @NonNull
  private static String _joinAlts (@NonNull final IXdmNode aElement,
                                   @NonNull final ICommonsList <Label> aAlts,
                                   final int nMax)
  {
    final ICommonsList <String> aNames = new CommonsArrayList <> ();
    final ICommonsSet <String> aSeen = new CommonsHashSet <> ();
    for (final Label aAlt : aAlts)
    {
      final String sName = _display (aAlt, aElement);
      if (aSeen.add (sName))
        aNames.add (sName);
    }
    boolean bMore = false;
    ICommonsList <String> aShown = aNames;
    if (nMax > 0 && aNames.size () > nMax)
    {
      aShown = new CommonsArrayList <> (aNames.subList (0, nMax));
      bMore = true;
    }
    final String ret = String.join (" or ", aShown);
    return bMore ? ret + " or …" : ret;
  }

  /**
   * Pick the msg:message entries that apply to a cardinality error of kind on
   * the given labels: the declaration's own, else those of the innermost group
   * that holds them all (an xs:choice's appinfo speaks for the alternatives).
   */
  @NonNull
  private static ICommonsList <XsdMessage> _cardMessages (@NonNull final String sKind,
                                                          @NonNull final ICommonsList <Label> aLabels)
  {
    if (aLabels.isEmpty ())
      return new CommonsArrayList <> ();
    final ICommonsSet <XsdElementDecl> aDistinct = new CommonsHashSet <> ();
    for (final Label aLabel : aLabels)
      aDistinct.add (aLabel.m_aDecl);
    final Label aFirst = aLabels.getFirstOrNull ();
    if (aDistinct.size () == 1 && aFirst.m_aDecl != null)
    {
      final ICommonsList <XsdMessage> aMsgs = _filter (aFirst.m_aDecl.m_aMsgs, sKind);
      if (aMsgs.isNotEmpty ())
        return aMsgs;
    }
    for (final AncEntry aAnc : aFirst.m_aAnc)
    {
      boolean bInAll = true;
      for (int i = 1; i < aLabels.size () && bInAll; i++)
      {
        boolean bFound = false;
        for (final AncEntry aOther : aLabels.get (i).m_aAnc)
          if (aOther.group () == aAnc.group ())
          {
            bFound = true;
            break;
          }
        bInAll = bFound;
      }
      if (bInAll)
      {
        final ICommonsList <XsdMessage> aMsgs = _filter (aAnc.group ().m_aMsgs, sKind);
        if (aMsgs.isNotEmpty ())
          return aMsgs;
      }
    }
    return new CommonsArrayList <> ();
  }

  /**
   * @return The messages that apply to an error of the kind: those without an
   *         <code>on</code> restriction and those whose <code>on</code> equals
   *         the kind. Never <code>null</code>.
   */
  @NonNull
  private static ICommonsList <XsdMessage> _filter (@NonNull final ICommonsList <XsdMessage> aMsgs,
                                                    @NonNull final String sKind)
  {
    final ICommonsList <XsdMessage> ret = new CommonsArrayList <> ();
    for (final XsdMessage aMsg : aMsgs)
      if (aMsg.on ().isEmpty () || aMsg.on ().equals (sKind))
        ret.add (aMsg);
    return ret;
  }

  /**
   * @return The name in Clark notation <code>{uri}local</code>, or just the
   *         local name if it has no namespace.
   */
  @NonNull
  private static String _clark (@NonNull final XsdName aName)
  {
    if (aName.space ().isEmpty ())
      return aName.local ();
    return "{" + aName.space () + "}" + aName.local ();
  }

  /**
   * The element names a group is made of, depth first, for "the choice of A,
   * B"; iterative, a group reached twice is listed once.
   */
  @NonNull
  private static ICommonsList <String> _groupElementNames (@NonNull final IXdmNode aElement,
                                                           @NonNull final XsdModelGroup aGroup)
  {
    final ICommonsList <String> ret = new CommonsArrayList <> ();
    final ICommonsSet <XsdModelGroup> aSeen = new CommonsHashSet <> ();
    final ICommonsList <XsdModelGroup> aGroups = new CommonsArrayList <> ();
    final ICommonsList <Integer> aIndexes = new CommonsArrayList <> ();
    aSeen.add (aGroup);
    aGroups.add (aGroup);
    aIndexes.add (Integer.valueOf (0));
    while (aGroups.isNotEmpty ())
    {
      final int nTop = aGroups.size () - 1;
      final XsdModelGroup aCur = aGroups.get (nTop);
      final int nIndex = aIndexes.get (nTop).intValue ();
      if (nIndex >= aCur.m_aParticles.size ())
      {
        aGroups.remove (nTop);
        aIndexes.remove (nTop);
        continue;
      }
      aIndexes.set (nTop, Integer.valueOf (nIndex + 1));
      final IXsdTerm aTerm = aCur.m_aParticles.get (nIndex).m_aTerm;
      if (aTerm instanceof final XsdElementDecl aDecl)
        ret.add (_displayName (aElement, aDecl.m_aName));
      else
        if (aTerm instanceof final XsdModelGroup aSub && aSeen.add (aSub))
        {
          aGroups.add (aSub);
          aIndexes.add (Integer.valueOf (0));
        }
    }
    return ret;
  }

  @NonNull
  private static String _groupKindWord (@NonNull final XsdModelGroup aGroup)
  {
    return switch (aGroup.m_eCompositor)
    {
      case CHOICE -> "choice";
      case ALL -> "all group";
      default -> "sequence";
    };
  }

  /**
   * Turn the findings for the children of an element into diagnostics.
   *
   * @param aSchema
   *        The schema.
   * @param aElement
   *        The parent element.
   * @param aParticle
   *        Its effective content model (no open content).
   * @param aKids
   *        Its child elements.
   * @return The diagnostics in the order the defects were found; empty if there
   *         is nothing to report.
   */
  @NonNull
  static ICommonsList <XsdErrorCollector.Entry> cardinalityErrors (@NonNull final XsdSchema aSchema,
                                                                   @NonNull final IXdmNode aElement,
                                                                   @Nullable final XsdParticle aParticle,
                                                                   @NonNull final ICommonsList <IXdmNode> aKids)
  {
    final ICommonsList <XsdErrorCollector.Entry> ret = new CommonsArrayList <> ();
    final ICommonsList <CardDefect> aDefects = _explainContent (aSchema, aParticle, aKids);
    if (aDefects == null || aDefects.isEmpty ())
      return ret;
    final String sParent = _displayName (aElement, XsdInstanceValidator.nameOf (aElement));
    final String sCode = "cvc-complex-type.2.4";
    for (final CardDefect aDefect : aDefects)
    {
      int nLine = 0;
      int nCol = 0;
      String sPath = "";
      String sParticle = "";
      String sMessage = "";
      ICommonsList <XsdMessage> aMsgs = new CommonsArrayList <> ();
      final IXdmNode aKid = aDefect.m_aKid;
      switch (aDefect.m_sKind)
      {
        case KIND_MISSING:
          nLine = aElement.getLine ();
          nCol = aElement.getColumn ();
          sPath = XsdInstanceValidator.elementPath (aElement);
          sMessage = "element " + _joinAlts (aElement, aDefect.m_aAlts, 6) + " is missing in " + sParent;
          if (aDefect.m_aAlts.isNotEmpty () && aDefect.m_aAlts.getFirstOrNull ().m_aDecl != null)
            sParticle = _clark (aDefect.m_aAlts.getFirstOrNull ().m_aDecl.m_aName);
          aMsgs = _cardMessages (KIND_MISSING, aDefect.m_aAlts);
          break;
        case KIND_TOO_MANY:
          nLine = aKid.getLine ();
          nCol = aKid.getColumn ();
          sPath = XsdInstanceValidator.elementPath (aKid);
          sParticle = _clark (XsdInstanceValidator.nameOf (aKid));
          if (aDefect.m_aGroup != null)
          {
            ICommonsList <String> aNames = _groupElementNames (aElement, aDefect.m_aGroup.group ());
            if (aNames.size () > 6)
            {
              aNames = new CommonsArrayList <> (aNames.subList (0, 6));
              aNames.add ("…");
            }
            sMessage = "element " +
                       _displayName (aElement, XsdInstanceValidator.nameOf (aKid)) +
                       ": the " +
                       _groupKindWord (aDefect.m_aGroup.group ()) +
                       " of " +
                       String.join (", ", aNames) +
                       " occurs more often than allowed (maximum " +
                       aDefect.m_aGroup.particle ().m_nMax +
                       ") in " +
                       sParent;
            aMsgs = _filter (aDefect.m_aGroup.group ().m_aMsgs, KIND_TOO_MANY);
            break;
          }
          final String sLimit = aDefect.m_aPrev.m_aPart != null &&
                                aDefect.m_aPrev.m_aPart.m_nMax != XsdConstants.UNBOUNDED ? " (maximum " +
                                                                                           aDefect.m_aPrev.m_aPart.m_nMax +
                                                                                           ")" : "";
          sMessage = "element " +
                     _displayName (aElement, XsdInstanceValidator.nameOf (aKid)) +
                     " occurs more often than allowed" +
                     sLimit +
                     " in " +
                     sParent;
          aMsgs = _cardMessages (KIND_TOO_MANY, new CommonsArrayList <> (aDefect.m_aPrev));
          break;
        case KIND_UNEXPECTED:
          nLine = aKid.getLine ();
          nCol = aKid.getColumn ();
          sPath = XsdInstanceValidator.elementPath (aKid);
          sParticle = _clark (XsdInstanceValidator.nameOf (aKid));
          sMessage = "element " + _displayName (aElement, XsdInstanceValidator.nameOf (aKid)) + " is not allowed in " + sParent;
          break;
        default:
          nLine = aKid.getLine ();
          nCol = aKid.getColumn ();
          sPath = XsdInstanceValidator.elementPath (aKid);
          sParticle = _clark (XsdInstanceValidator.nameOf (aKid));
          sMessage = "element " +
                     _displayName (aElement, XsdInstanceValidator.nameOf (aKid)) +
                     " is not allowed at this position in " +
                     sParent;
          if (aDefect.m_aAlts != null && aDefect.m_aAlts.isNotEmpty ())
            sMessage += ", expected " + _joinAlts (aElement, aDefect.m_aAlts, 6);
          break;
      }
      ret.add (new XsdErrorCollector.Entry (new XsdError (nLine, nCol, sCode, sMessage, "", sPath, aDefect.m_sKind, sParticle),
                                            aMsgs));
    }
    return ret;
  }
}
