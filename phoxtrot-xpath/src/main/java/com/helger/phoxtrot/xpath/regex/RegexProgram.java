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
package com.helger.phoxtrot.xpath.regex;

import java.util.Arrays;
import java.util.BitSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.list.IntArrayList;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.DynamicContext;

/**
 * A backtracking matcher for an XPath regular expression, used where the Java
 * translation cannot give the F&amp;O 3.1 meaning: a back-reference under the 'i'
 * flag (section 5.6.2) is compared character by character, each one equal to
 * or a case variant ({@link CaseVariants}) of the corresponding character of
 * the captured string, whereas {@link java.util.regex.Pattern} compares by its
 * own case folding (it takes U+0130 for a variant of 'i' and U+03D1 for one of
 * U+03F4, and U+FB05 for none of U+FB06). The relation is not transitive, so
 * no mapping of the input lets Java compare it.
 * <p>
 * The program is compiled from the tree {@link RegexTranslator} builds while it
 * translates: every character class, escape and literal (with its case
 * variants) is a Java pattern of one character, so the characters match
 * exactly as in the translation. Everything else is executed here with the
 * semantics of the Java translation: alternatives in order, greedy and
 * reluctant quantifiers, a repetition stops after an iteration that matched
 * the empty string, a group keeps the value of its last iteration, and a
 * back-reference to a group that did not take part matches the empty string
 * (section 5.6.1.4). The matcher is iterative with an explicit backtracking
 * stack, which is bounded ({@link #MAX_STACK_INTS}, XPDY0130 beyond).
 *
 * @author Philip Helger
 */
@Immutable
final class RegexProgram
{
  /** Maximum number of ints on the backtracking stack of one match attempt */
  static final int MAX_STACK_INTS = 1 << 25;

  static final int ANCHOR_START = 0;
  static final int ANCHOR_END = 1;
  static final int ANCHOR_LINE_START = 2;
  static final int ANCHOR_LINE_END = 3;

  private static final int OP_CHAR = 0;
  private static final int OP_SPLIT = 1;
  private static final int OP_JMP = 2;
  private static final int OP_GROUP_START = 3;
  private static final int OP_GROUP_END = 4;
  private static final int OP_ASSERT = 5;
  private static final int OP_BACKREF = 6;
  private static final int OP_LOOP_INIT = 7;
  private static final int OP_LOOP = 8;
  private static final int OP_LOOP_BODY = 9;
  private static final int OP_MATCH = 10;

  private static final int KIND_ATOM = 0;
  private static final int KIND_ANCHOR = 1;
  private static final int KIND_GROUP = 2;
  private static final int KIND_REPEAT = 3;
  private static final int KIND_BACKREF = 4;

  // Entries of the backtracking stack, three ints each
  private static final int ENTRY_CHOICE = 0;
  private static final int ENTRY_CAPTURE = 1;
  private static final int ENTRY_PENDING = 2;
  private static final int ENTRY_COUNT = 3;
  private static final int ENTRY_START = 4;

  private final Pattern [] m_aAtoms;
  private final int [] m_aOps;
  private final int [] m_aArg1;
  private final int [] m_aArg2;
  private final int m_nGroupCount;
  private final int [] m_aLoopMin;
  private final int [] m_aLoopMax;
  private final boolean [] m_aLoopLazy;
  private final boolean m_bCaseInsensitive;
  private final boolean m_bReferenceRepeated;

  /**
   * A node of the expression tree: an atom (one character), an anchor, a
   * group with its alternatives, a repetition of one node, or a
   * back-reference.
   */
  @NotThreadSafe
  private static final class Node
  {
    final int m_nKind;
    // Atom index, anchor kind, group number (0: non-capturing) or referenced group
    final int m_nValue;
    // Group: the alternatives, each a sequence of nodes
    final ICommonsList <ICommonsList <Node>> m_aAlternatives;
    // Repetition
    Node m_aChild;
    int m_nMin;
    int m_nMax;
    boolean m_bLazy;

    Node (final int nKind, final int nValue)
    {
      m_nKind = nKind;
      m_nValue = nValue;
      m_aAlternatives = nKind == KIND_GROUP ? new CommonsArrayList <> () : null;
      if (m_aAlternatives != null)
        m_aAlternatives.add (new CommonsArrayList <> ());
    }
  }

  /**
   * Collects the expression tree during a translation (one call per construct,
   * in pattern order) and compiles it into a {@link RegexProgram}.
   */
  @NotThreadSafe
  static final class Builder
  {
    private final ICommonsList <String> m_aAtoms = new CommonsArrayList <> ();
    // The open groups, the outermost (the whole expression) first
    private final ICommonsList <Node> m_aOpen = new CommonsArrayList <> ();
    private int m_nLoops;
    private final IntArrayList m_aOps = new IntArrayList ();
    private final IntArrayList m_aArg1 = new IntArrayList ();
    private final IntArrayList m_aArg2 = new IntArrayList ();
    private final IntArrayList m_aLoopMin = new IntArrayList ();
    private final IntArrayList m_aLoopMax = new IntArrayList ();
    private final ICommonsList <Boolean> m_aLoopLazy = new CommonsArrayList <> ();

    Builder ()
    {
      m_aOpen.add (new Node (KIND_GROUP, 0));
    }

    private void _add (@NonNull final Node aNode)
    {
      m_aOpen.getLastOrNull ().m_aAlternatives.getLastOrNull ().add (aNode);
    }

    /**
     * Add an atom.
     *
     * @param sJavaClass
     *        The Java expression of exactly one character, as the translation
     *        has it.
     */
    void addAtom (@NonNull final String sJavaClass)
    {
      _add (new Node (KIND_ATOM, m_aAtoms.size ()));
      m_aAtoms.add (sJavaClass);
    }

    void addAnchor (final int nKind)
    {
      _add (new Node (KIND_ANCHOR, nKind));
    }

    void addBackReference (final int nGroup)
    {
      _add (new Node (KIND_BACKREF, nGroup));
    }

    void openGroup (final int nGroup)
    {
      m_aOpen.add (new Node (KIND_GROUP, nGroup));
    }

    void closeGroup ()
    {
      final Node aGroup = m_aOpen.removeLast ();
      _add (aGroup);
    }

    void addAlternative ()
    {
      m_aOpen.getLastOrNull ().m_aAlternatives.add (new CommonsArrayList <> ());
    }

    /**
     * Make the last node of the current sequence a repetition.
     *
     * @param nMin
     *        Minimum number of iterations.
     * @param nMax
     *        Maximum number of iterations, <code>Integer.MAX_VALUE</code>
     *        for no maximum.
     */
    void quantify (final int nMin, final int nMax)
    {
      final ICommonsList <Node> aSeq = m_aOpen.getLastOrNull ().m_aAlternatives.getLastOrNull ();
      final Node aRepeat = new Node (KIND_REPEAT, 0);
      aRepeat.m_aChild = aSeq.removeLast ();
      aRepeat.m_nMin = nMin;
      aRepeat.m_nMax = nMax;
      _add (aRepeat);
    }

    /** Make the repetition just added reluctant. */
    void setLazy ()
    {
      m_aOpen.getLastOrNull ().m_aAlternatives.getLastOrNull ().getLastOrNull ().m_bLazy = true;
    }

    private int _emit (final int nOp, final int nArg1, final int nArg2)
    {
      m_aOps.add (nOp);
      m_aArg1.add (nArg1);
      m_aArg2.add (nArg2);
      return m_aOps.size () - 1;
    }

    private void _emitAlternativesRecursive (@NonNull final ICommonsList <ICommonsList <Node>> aAlternatives)
    {
      final IntArrayList aJumps = new IntArrayList ();
      final int nCount = aAlternatives.size ();
      for (int i = 0; i < nCount; ++i)
      {
        // Each alternative but the last is tried first, the rest on failure
        final int nSplit = i < nCount - 1 ? _emit (OP_SPLIT, m_aOps.size () + 1, -1) : -1;
        for (final Node aNode : aAlternatives.get (i))
          _emitNodeRecursive (aNode);
        if (nSplit >= 0)
        {
          aJumps.add (_emit (OP_JMP, -1, 0));
          m_aArg2.set (nSplit, m_aOps.size ());
        }
      }
      for (int i = 0; i < aJumps.size (); ++i)
        m_aArg1.set (aJumps.get (i), m_aOps.size ());
    }

    /**
     * Emit the instructions of one node. The recursion follows the nesting of
     * groups and repetitions, which the translator limits to
     * {@link RegexTranslator#MAX_NESTING}.
     */
    private void _emitNodeRecursive (@NonNull final Node aNode)
    {
      switch (aNode.m_nKind)
      {
        case KIND_ATOM:
          _emit (OP_CHAR, aNode.m_nValue, 0);
          break;
        case KIND_ANCHOR:
          _emit (OP_ASSERT, aNode.m_nValue, 0);
          break;
        case KIND_BACKREF:
          _emit (OP_BACKREF, aNode.m_nValue, 0);
          break;
        case KIND_GROUP:
          if (aNode.m_nValue > 0)
            _emit (OP_GROUP_START, aNode.m_nValue, 0);
          _emitAlternativesRecursive (aNode.m_aAlternatives);
          if (aNode.m_nValue > 0)
            _emit (OP_GROUP_END, aNode.m_nValue, 0);
          break;
        case KIND_REPEAT:
        {
          final int nLoop = m_nLoops++;
          m_aLoopMin.add (aNode.m_nMin);
          m_aLoopMax.add (aNode.m_nMax);
          m_aLoopLazy.add (Boolean.valueOf (aNode.m_bLazy));
          _emit (OP_LOOP_INIT, nLoop, 0);
          final int nTop = _emit (OP_LOOP, nLoop, -1);
          _emit (OP_LOOP_BODY, nLoop, 0);
          _emitNodeRecursive (aNode.m_aChild);
          _emit (OP_JMP, nTop, 0);
          m_aArg2.set (nTop, m_aOps.size ());
          break;
        }
        default:
          throw new IllegalStateException ("Unknown node kind " + aNode.m_nKind);
      }
    }

    /**
     * Collect the capturing groups that are inside a repetition and the
     * groups that are referenced. The recursion follows the nesting of groups
     * and repetitions, which the translator limits.
     */
    private static void _collectRecursive (@NonNull final Node aNode,
                                           final boolean bInRepeat,
                                           @NonNull final BitSet aRepeated,
                                           @NonNull final BitSet aReferenced)
    {
      switch (aNode.m_nKind)
      {
        case KIND_BACKREF:
          aReferenced.set (aNode.m_nValue);
          break;
        case KIND_GROUP:
          if (bInRepeat && aNode.m_nValue > 0)
            aRepeated.set (aNode.m_nValue);
          for (final ICommonsList <Node> aSeq : aNode.m_aAlternatives)
            for (final Node aChild : aSeq)
              _collectRecursive (aChild, bInRepeat, aRepeated, aReferenced);
          break;
        case KIND_REPEAT:
          _collectRecursive (aNode.m_aChild, true, aRepeated, aReferenced);
          break;
        default:
          break;
      }
    }

    /**
     * Compile the collected tree.
     *
     * @param nGroupCount
     *        The number of capturing groups.
     * @param bCaseInsensitive
     *        'i' flag: back-references compare case variants.
     * @return The program.
     */
    @NonNull
    RegexProgram build (final int nGroupCount, final boolean bCaseInsensitive)
    {
      if (m_aOpen.size () != 1)
        throw new IllegalStateException ("Unclosed group");
      final BitSet aRepeated = new BitSet ();
      final BitSet aReferenced = new BitSet ();
      _collectRecursive (m_aOpen.getFirstOrNull (), false, aRepeated, aReferenced);
      _emitAlternativesRecursive (m_aOpen.getFirstOrNull ().m_aAlternatives);
      _emit (OP_MATCH, 0, 0);
      final Pattern [] aAtoms = new Pattern [m_aAtoms.size ()];
      for (int i = 0; i < aAtoms.length; ++i)
        aAtoms[i] = Pattern.compile (m_aAtoms.get (i));
      final boolean [] aLazy = new boolean [m_nLoops];
      for (int i = 0; i < m_nLoops; ++i)
        aLazy[i] = m_aLoopLazy.get (i).booleanValue ();
      return new RegexProgram (aAtoms,
                               m_aOps.toArray (),
                               m_aArg1.toArray (),
                               m_aArg2.toArray (),
                               nGroupCount,
                               m_aLoopMin.toArray (),
                               m_aLoopMax.toArray (),
                               aLazy,
                               bCaseInsensitive,
                               aRepeated.intersects (aReferenced));
    }
  }

  private RegexProgram (@NonNull final Pattern [] aAtoms,
                        @NonNull final int [] aOps,
                        @NonNull final int [] aArg1,
                        @NonNull final int [] aArg2,
                        final int nGroupCount,
                        @NonNull final int [] aLoopMin,
                        @NonNull final int [] aLoopMax,
                        @NonNull final boolean [] aLoopLazy,
                        final boolean bCaseInsensitive,
                        final boolean bReferenceRepeated)
  {
    m_bReferenceRepeated = bReferenceRepeated;
    m_aAtoms = aAtoms;
    m_aOps = aOps;
    m_aArg1 = aArg1;
    m_aArg2 = aArg2;
    m_nGroupCount = nGroupCount;
    m_aLoopMin = aLoopMin;
    m_aLoopMax = aLoopMax;
    m_aLoopLazy = aLoopLazy;
    m_bCaseInsensitive = bCaseInsensitive;
  }

  /**
   * The matching state of a program over one input. It keeps the group
   * positions of the last successful match.
   */
  @NotThreadSafe
  final class Run
  {
    private final String m_sInput;
    private final DynamicContext m_aCtx;
    private final Matcher [] m_aAtomMatchers;
    // Start and end per group (index 0: the whole match), -1 if not set
    private final int [] m_aCaptures;
    // The start of the iteration of a group that is still open
    private final int [] m_aPending;
    private final int [] m_aCounts;
    private final int [] m_aIterationStarts;
    private int [] m_aStack = new int [96];
    private int m_nStackSize;
    private int m_nSteps;

    Run (@NonNull final String sInput, @Nullable final DynamicContext aCtx)
    {
      m_sInput = sInput;
      m_aCtx = aCtx;
      m_aAtomMatchers = new Matcher [m_aAtoms.length];
      m_aCaptures = new int [2 * (m_nGroupCount + 1)];
      m_aPending = new int [m_nGroupCount + 1];
      m_aCounts = new int [m_aLoopMin.length];
      m_aIterationStarts = new int [m_aLoopMin.length];
    }

    private void _push (final int nType, final int nA, final int nB)
    {
      if (m_nStackSize + 3 > m_aStack.length)
      {
        if (m_aStack.length >= MAX_STACK_INTS)
          throw XPathException.of ("XPDY0130", "The regular expression is too complex for the input string");
        final int [] aNew = new int [Math.min (MAX_STACK_INTS, m_aStack.length * 2)];
        System.arraycopy (m_aStack, 0, aNew, 0, m_nStackSize);
        m_aStack = aNew;
      }
      m_aStack[m_nStackSize++] = nType;
      m_aStack[m_nStackSize++] = nA;
      m_aStack[m_nStackSize++] = nB;
    }

    /**
     * @return The end of the character of atom <code>nAtom</code> at
     *         <code>nPos</code>, or -1 if it does not match there.
     */
    private int _matchAtom (final int nAtom, final int nPos)
    {
      if (nPos >= m_sInput.length ())
        return -1;
      Matcher aMatcher = m_aAtomMatchers[nAtom];
      if (aMatcher == null)
      {
        aMatcher = m_aAtoms[nAtom].matcher (m_sInput);
        m_aAtomMatchers[nAtom] = aMatcher;
      }
      aMatcher.region (nPos, m_sInput.length ());
      return aMatcher.lookingAt () ? aMatcher.end () : -1;
    }

    /**
     * @return Whether the anchor holds at the position: <code>^</code> and
     *         <code>$</code> at the string start and end, with the 'm' flag
     *         after every #xA that is not the last character and before every
     *         #xA and at the end of a string that does not end with #xA.
     */
    private boolean _isAnchorAt (final int nKind, final int nPos)
    {
      final int nLen = m_sInput.length ();
      return switch (nKind)
      {
        case ANCHOR_START -> nPos == 0;
        case ANCHOR_END -> nPos == nLen;
        case ANCHOR_LINE_START -> nPos == 0 || (m_sInput.charAt (nPos - 1) == '\n' && nPos < nLen);
        case ANCHOR_LINE_END -> (nPos < nLen && m_sInput.charAt (nPos) == '\n') ||
                                (nPos == nLen && (nLen == 0 || m_sInput.charAt (nLen - 1) != '\n'));
        default -> throw new IllegalStateException ("Unknown anchor " + nKind);
      };
    }

    /**
     * Match a back-reference (F&amp;O 3.1 section 5.6.1.4): the string the group
     * captured, or the empty string if the group did not take part. With the
     * 'i' flag each character must be the same as the corresponding captured
     * one or a case variant of it (section 5.6.2); case variants are single
     * characters of the same UTF-16 length.
     *
     * @return The end of the match at <code>nPos</code>, -1 for none.
     */
    private int _matchBackReference (final int nGroup, final int nPos)
    {
      final int nStart = m_aCaptures[2 * nGroup];
      if (nStart < 0)
        return nPos;
      final int nLen = m_aCaptures[2 * nGroup + 1] - nStart;
      if (nPos + nLen > m_sInput.length ())
        return -1;
      if (!m_bCaseInsensitive)
        return m_sInput.regionMatches (nStart, m_sInput, nPos, nLen) ? nPos + nLen : -1;
      int i = 0;
      while (i < nLen)
      {
        final int c1 = m_sInput.codePointAt (nStart + i);
        final int c2 = m_sInput.codePointAt (nPos + i);
        final int nCount = Character.charCount (c1);
        if (c1 != c2 && (Character.charCount (c2) != nCount || !CaseVariants.isVariant (c1, c2)))
          return -1;
        i += nCount;
      }
      return nPos + nLen;
    }

    /**
     * Try to match the program at one start position, with the iterative
     * backtracking loop. On success the group positions are kept.
     *
     * @param nStart
     *        The start position.
     * @return <code>true</code> if the expression matches there.
     */
    boolean matchAt (final int nStart)
    {
      Arrays.fill (m_aCaptures, -1);
      Arrays.fill (m_aPending, -1);
      Arrays.fill (m_aIterationStarts, -1);
      Arrays.fill (m_aCounts, 0);
      m_nStackSize = 0;
      int nPc = 0;
      int nPos = nStart;
      while (true)
      {
        if ((++m_nSteps & 0xFFFF) == 0 && m_aCtx != null)
          m_aCtx.checkInterrupt ();
        boolean bFail = false;
        final int nArg = m_aArg1[nPc];
        switch (m_aOps[nPc])
        {
          case OP_CHAR:
          {
            final int nEnd = _matchAtom (nArg, nPos);
            if (nEnd < 0)
              bFail = true;
            else
            {
              nPos = nEnd;
              nPc++;
            }
            break;
          }
          case OP_SPLIT:
            _push (ENTRY_CHOICE, m_aArg2[nPc], nPos);
            nPc = nArg;
            break;
          case OP_JMP:
            nPc = nArg;
            break;
          case OP_GROUP_START:
            _push (ENTRY_PENDING, nArg, m_aPending[nArg]);
            m_aPending[nArg] = nPos;
            nPc++;
            break;
          case OP_GROUP_END:
            _push (ENTRY_CAPTURE, 2 * nArg, m_aCaptures[2 * nArg]);
            _push (ENTRY_CAPTURE, 2 * nArg + 1, m_aCaptures[2 * nArg + 1]);
            m_aCaptures[2 * nArg] = m_aPending[nArg];
            m_aCaptures[2 * nArg + 1] = nPos;
            nPc++;
            break;
          case OP_ASSERT:
            if (_isAnchorAt (nArg, nPos))
              nPc++;
            else
              bFail = true;
            break;
          case OP_BACKREF:
          {
            final int nEnd = _matchBackReference (nArg, nPos);
            if (nEnd < 0)
              bFail = true;
            else
            {
              nPos = nEnd;
              nPc++;
            }
            break;
          }
          case OP_LOOP_INIT:
            _push (ENTRY_COUNT, nArg, m_aCounts[nArg]);
            _push (ENTRY_START, nArg, m_aIterationStarts[nArg]);
            m_aCounts[nArg] = 0;
            m_aIterationStarts[nArg] = -1;
            nPc++;
            break;
          case OP_LOOP:
          {
            final int nExit = m_aArg2[nPc];
            final int nCount = m_aCounts[nArg];
            if (m_aIterationStarts[nArg] == nPos)
            {
              // An iteration that matched the empty string ends the repetition
              nPc = nExit;
            }
            else
              if (nCount < m_aLoopMin[nArg])
                nPc++;
              else
                if (nCount < m_aLoopMax[nArg])
                {
                  if (m_aLoopLazy[nArg])
                  {
                    _push (ENTRY_CHOICE, nPc + 1, nPos);
                    nPc = nExit;
                  }
                  else
                  {
                    _push (ENTRY_CHOICE, nExit, nPos);
                    nPc++;
                  }
                }
                else
                  nPc = nExit;
            break;
          }
          case OP_LOOP_BODY:
            _push (ENTRY_COUNT, nArg, m_aCounts[nArg]);
            _push (ENTRY_START, nArg, m_aIterationStarts[nArg]);
            m_aCounts[nArg]++;
            m_aIterationStarts[nArg] = nPos;
            nPc++;
            break;
          case OP_MATCH:
            m_aCaptures[0] = nStart;
            m_aCaptures[1] = nPos;
            return true;
          default:
            throw new IllegalStateException ("Unknown instruction " + m_aOps[nPc]);
        }
        if (bFail)
        {
          // Undo the changes back to the last choice and resume there
          boolean bResumed = false;
          while (!bResumed)
          {
            if (m_nStackSize == 0)
            {
              Arrays.fill (m_aCaptures, -1);
              return false;
            }
            m_nStackSize -= 3;
            final int nA = m_aStack[m_nStackSize + 1];
            final int nB = m_aStack[m_nStackSize + 2];
            switch (m_aStack[m_nStackSize])
            {
              case ENTRY_CHOICE:
                nPc = nA;
                nPos = nB;
                bResumed = true;
                break;
              case ENTRY_CAPTURE:
                m_aCaptures[nA] = nB;
                break;
              case ENTRY_PENDING:
                m_aPending[nA] = nB;
                break;
              case ENTRY_COUNT:
                m_aCounts[nA] = nB;
                break;
              default:
                m_aIterationStarts[nA] = nB;
                break;
            }
          }
        }
      }
    }

    /**
     * @param nGroup
     *        Group number, 0 for the whole match.
     * @return The start of the group in the last successful match, -1 if it did
     *         not take part.
     */
    int start (final int nGroup)
    {
      return m_aCaptures[2 * nGroup];
    }

    /**
     * @param nGroup
     *        Group number, 0 for the whole match.
     * @return The end of the group in the last successful match, -1 if it did
     *         not take part.
     */
    int end (final int nGroup)
    {
      return m_aCaptures[2 * nGroup + 1];
    }
  }

  /**
   * Check whether a back-reference refers to a group inside a repetition
   * (also of a group that is repeated itself, also with '?'). The Java
   * translation gets such a reference wrong where Java repeats a group of
   * fixed content with its GroupCurly node: the groups inside it (the
   * referenced one and the marker group after it) are not set while the rest
   * of the expression is matched, so that <code>^(a)*\1$</code> matches
   * <code>a</code>, and a capture of an iteration that failed below the
   * minimum remains. The program must be used for every input then.
   *
   * @return <code>true</code> if a referenced group is inside a repetition.
   */
  boolean isReferenceRepeated ()
  {
    return m_bReferenceRepeated;
  }

  /**
   * Check whether the Java translation would match an input differently: if
   * a referenced group is inside a repetition ({@link #isReferenceRepeated()}),
   * or with the 'i' flag if the input has both characters of a pair that Java
   * compares differently ({@link CaseVariants#isJavaBackReferenceExact(String)}).
   *
   * @param sInput
   *        The input to be matched.
   * @return <code>true</code> if the input must be matched with the program.
   */
  boolean isNeededFor (@NonNull final String sInput)
  {
    return m_bReferenceRepeated || (m_bCaseInsensitive && !CaseVariants.isJavaBackReferenceExact (sInput));
  }

  /**
   * Check whether the program is needed for some input.
   *
   * @return <code>true</code> if {@link #isNeededFor(String)} can be
   *         <code>true</code>.
   */
  boolean isEverNeeded ()
  {
    return m_bReferenceRepeated || m_bCaseInsensitive;
  }

  /**
   * Create the matching state for one input.
   *
   * @param sInput
   *        The input.
   * @param aCtx
   *        The dynamic context, for interruption; <code>null</code> for none.
   * @return A new run.
   */
  @NonNull
  Run createRun (@NonNull final String sInput, @Nullable final DynamicContext aCtx)
  {
    return new Run (sInput, aCtx);
  }
}
