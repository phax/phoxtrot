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
package com.helger.phoxtrot.xslt.model;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.phoxtrot.xdm.ENodeKind;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.ExplainNode;
import com.helger.phoxtrot.xpath.pattern.PatternFinalNames;
import com.helger.phoxtrot.xpath.pattern.XsltPattern;
import com.helger.phoxtrot.xslt.tree.XslElement;
import com.helger.phoxtrot.xslt.tree.XsltNames;

/**
 * A mode: its template rules, ordered best first (import precedence, then
 * priority, then declaration order), and the properties of its xsl:mode
 * declaration. Filled by the compiler and immutable afterwards.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class Mode
{
  /** The name used for the unnamed mode. */
  public static final XdmQName UNNAMED = new XdmQName (XsltNames.NS_XSL, "unnamed");
  /** The minimum number of rules for which a mode gets a rule index. */
  public static final int MIN_INDEXED_RULES = 2;
  private static final int [] NO_RULES = new int [0];

  private final XdmQName m_aName;
  private EOnNoMatch m_eOnNoMatch = EOnNoMatch.TEXT_ONLY_COPY;
  private boolean m_bFailOnMultipleMatch;
  private boolean m_bWarningOnNoMatch;
  private boolean m_bWarningOnMultipleMatch;
  private String m_sVisibility;
  private String m_sTyped;
  private boolean m_bStreamable;
  private XslElement m_aDeclaration;
  private final ICommonsList <TemplateRule> m_aRules = new CommonsArrayList <> ();
  // The rule index (see getNamedRuleIndexes), null if the mode has none
  private ICommonsMap <XdmQName, int []> m_aElementRules;
  private ICommonsMap <XdmQName, int []> m_aAttributeRules;
  private int [] m_aUnnamedRules;
  // The unnamed rules that can match a node, by the ordinal of its kind
  private int [] [] m_aUnnamedRulesByKind;
  // The unnamed rules whose patterns name the parent of the nodes they match, by that name
  private ICommonsMap <XdmQName, int []> m_aParentRules;
  // The named rules of an element or attribute name merged with the unnamed rules of the node kind
  // (see getCandidateRuleIndexes)
  private ICommonsMap <XdmQName, int []> m_aElementCandidates;
  private ICommonsMap <XdmQName, int []> m_aAttributeCandidates;
  // Per rule position: the node kinds (bit 1 << ordinal) whose every node the pattern of the rule
  // matches without being matched, 0 if the pattern must be matched (see getMatchedKindMask)
  private int [] m_aMatchedKindMasks;

  /**
   * Create a mode without rules and with the default properties.
   *
   * @param aName
   *        The mode name, {@link #UNNAMED} for the unnamed mode. May not be
   *        <code>null</code>.
   */
  public Mode (@NonNull final XdmQName aName)
  {
    m_aName = aName;
  }

  /**
   * Get the mode name.
   *
   * @return The mode name, {@link #UNNAMED} for the unnamed mode.
   */
  @NonNull
  public XdmQName getName ()
  {
    return m_aName;
  }

  /**
   * Check whether this is the unnamed mode.
   *
   * @return <code>true</code> if this is the unnamed mode.
   */
  public boolean isUnnamed ()
  {
    return UNNAMED.equals (m_aName);
  }

  /**
   * Get the on-no-match behaviour of the mode.
   *
   * @return The built-in template rules used when no rule matches (XSLT 3.0
   *         section 6.7); text-only-copy unless the xsl:mode declaration says
   *         otherwise.
   */
  @NonNull
  public EOnNoMatch getOnNoMatch ()
  {
    return m_eOnNoMatch;
  }

  /**
   * Set the on-no-match behaviour of the mode.
   *
   * @param eOnNoMatch
   *        The built-in template rules to use. May not be <code>null</code>.
   */
  public void setOnNoMatch (@NonNull final EOnNoMatch eOnNoMatch)
  {
    m_eOnNoMatch = eOnNoMatch;
  }

  /**
   * Check whether the mode fails on multiple matches.
   *
   * @return <code>true</code> for on-multiple-match="fail": the engine raises
   *         XTDE0540 when several template rules of the same import
   *         precedence and priority match an item.
   */
  public boolean isFailOnMultipleMatch ()
  {
    return m_bFailOnMultipleMatch;
  }

  /**
   * Set whether the mode fails on multiple matches.
   *
   * @param b
   *        <code>true</code> for on-multiple-match="fail".
   */
  public void setFailOnMultipleMatch (final boolean b)
  {
    m_bFailOnMultipleMatch = b;
  }

  /**
   * Get the declared warning-on-no-match value.
   *
   * @return The declared warning-on-no-match value. It is recorded only; the
   *         engine does not read it.
   */
  public boolean isWarningOnNoMatch ()
  {
    return m_bWarningOnNoMatch;
  }

  /**
   * Set the declared warning-on-no-match value.
   *
   * @param b
   *        The declared value.
   */
  public void setWarningOnNoMatch (final boolean b)
  {
    m_bWarningOnNoMatch = b;
  }

  /**
   * Get the declared warning-on-multiple-match value.
   *
   * @return The declared warning-on-multiple-match value. It is recorded
   *         only; the engine does not read it.
   */
  public boolean isWarningOnMultipleMatch ()
  {
    return m_bWarningOnMultipleMatch;
  }

  /**
   * Set the declared warning-on-multiple-match value.
   *
   * @param b
   *        The declared value.
   */
  public void setWarningOnMultipleMatch (final boolean b)
  {
    m_bWarningOnMultipleMatch = b;
  }

  /**
   * Get the declared visibility of the mode.
   *
   * @return The declared visibility or <code>null</code>.
   */
  @Nullable
  public String getVisibility ()
  {
    return m_sVisibility;
  }

  /**
   * Set the declared visibility of the mode.
   *
   * @param s
   *        The declared visibility. May be <code>null</code>.
   */
  public void setVisibility (@Nullable final String s)
  {
    m_sVisibility = s;
  }

  /**
   * Get the declared value of the typed attribute.
   *
   * @return The declared value of the typed attribute (yes, no, strict, lax,
   *         unspecified) or <code>null</code>.
   */
  @Nullable
  public String getTyped ()
  {
    return m_sTyped;
  }

  /**
   * Set the declared value of the typed attribute.
   *
   * @param s
   *        The declared value. May be <code>null</code>.
   */
  public void setTyped (@Nullable final String s)
  {
    m_sTyped = s;
  }

  /**
   * Check whether the mode is declared streamable.
   *
   * @return <code>true</code> if the mode is declared
   *         <code>streamable="yes"</code> (XSLT 3.0 section 6.6.1).
   */
  public boolean isStreamable ()
  {
    return m_bStreamable;
  }

  /**
   * Set whether the mode is declared streamable.
   *
   * @param bStreamable
   *        <code>true</code> for <code>streamable="yes"</code>.
   */
  public void setStreamable (final boolean bStreamable)
  {
    m_bStreamable = bStreamable;
  }

  /**
   * Get the xsl:mode declaration of the mode.
   *
   * @return The (highest precedence) xsl:mode declaration or
   *         <code>null</code>.
   */
  @Nullable
  public XslElement getDeclaration ()
  {
    return m_aDeclaration;
  }

  /**
   * Set the xsl:mode declaration of the mode.
   *
   * @param aDeclaration
   *        The (highest precedence) xsl:mode declaration. May be
   *        <code>null</code>.
   */
  public void setDeclaration (@Nullable final XslElement aDeclaration)
  {
    m_aDeclaration = aDeclaration;
  }

  /**
   * @return The array with the value appended (a new array).
   */
  @NonNull
  private static int [] _append (@Nullable final int [] aArray, final int nValue)
  {
    if (aArray == null)
      return new int [] { nValue };
    final int [] ret = Arrays.copyOf (aArray, aArray.length + 1);
    ret[aArray.length] = nValue;
    return ret;
  }

  /**
   * @return The union of two ascending arrays without common values, ascending (a new array).
   */
  @NonNull
  private static int [] _mergeDisjoint (@NonNull final int [] aA, @NonNull final int [] aB)
  {
    final int [] ret = new int [aA.length + aB.length];
    int nA = 0;
    int nB = 0;
    int n = 0;
    while (nA < aA.length || nB < aB.length)
      if (nB >= aB.length || (nA < aA.length && aA[nA] < aB[nB]))
        ret[n++] = aA[nA++];
      else
        ret[n++] = aB[nB++];
    return ret;
  }

  /**
   * @return Per name, the named rules merged with the unnamed rules of the kind.
   */
  @NonNull
  private static ICommonsMap <XdmQName, int []> _getCandidates (@NonNull final ICommonsMap <XdmQName, int []> aNamed,
                                                               @NonNull final int [] aUnnamedOfKind)
  {
    final ICommonsMap <XdmQName, int []> ret = new CommonsHashMap <> ();
    for (final Map.Entry <XdmQName, int []> aEntry : aNamed.entrySet ())
      ret.put (aEntry.getKey (), _mergeDisjoint (aEntry.getValue (), aUnnamedOfKind));
    return ret;
  }

  /**
   * Build the rule index from the sorted rules: the positions of the rules
   * whose pattern names the elements or attributes it can match
   * ({@link com.helger.phoxtrot.xpath.pattern.XsltPattern#getFinalNames()}),
   * by these names, and the positions of all other rules: for nodes those whose
   * pattern names the parent of the nodes it matches
   * ({@link com.helger.phoxtrot.xpath.pattern.XsltPattern#getParentNames()})
   * by these names, the rest split by the node kinds their patterns can match
   * ({@link com.helger.phoxtrot.xpath.pattern.XsltPattern#getNodeKinds()}).
   * Every array is in ascending order. A mode with fewer than
   * {@link #MIN_INDEXED_RULES} rules gets no index.
   */
  private void _buildRuleIndex ()
  {
    // Optimisation: the rule positions by the final names of their patterns, so that the rule
    // search tests only the rules that can match a node of that name
    m_aElementRules = null;
    m_aAttributeRules = null;
    m_aUnnamedRules = null;
    m_aUnnamedRulesByKind = null;
    m_aParentRules = null;
    m_aElementCandidates = null;
    m_aAttributeCandidates = null;
    m_aMatchedKindMasks = null;
    if (m_aRules.size () < MIN_INDEXED_RULES)
      return;
    // Optimisation: a rule whose pattern reads only the node kind (@*|node(), *, text()) is answered
    // from the kind of the node instead of matching its pattern
    final int [] aMatchedKindMasks = new int [m_aRules.size ()];
    for (int i = 0; i < m_aRules.size (); ++i)
    {
      final XsltPattern aPattern = m_aRules.get (i).getPattern ().pattern ();
      if (aPattern.isMatchedByNodeKind ())
        for (final ENodeKind eKind : aPattern.getNodeKinds ())
          aMatchedKindMasks[i] |= 1 << eKind.ordinal ();
    }
    m_aMatchedKindMasks = aMatchedKindMasks;
    final ICommonsMap <XdmQName, int []> aParentRules = new CommonsHashMap <> ();
    final ICommonsMap <XdmQName, int []> aElementRules = new CommonsHashMap <> ();
    final ICommonsMap <XdmQName, int []> aAttributeRules = new CommonsHashMap <> ();
    int [] aUnnamedRules = NO_RULES;
    final ENodeKind [] aAllKinds = ENodeKind.values ();
    final int [] [] aUnnamedRulesByKind = new int [aAllKinds.length] [];
    Arrays.fill (aUnnamedRulesByKind, NO_RULES);
    for (int i = 0; i < m_aRules.size (); ++i)
    {
      final PatternFinalNames aNames = m_aRules.get (i).getPattern ().pattern ().getFinalNames ();
      if (aNames == null)
      {
        aUnnamedRules = _append (aUnnamedRules, i);
        // Optimisation: a rule whose pattern names the parent of the nodes it matches
        // ("/ubl:Invoice/cbc:Note/*", the unknown element checks of Schematron) is only tested for
        // nodes with such a parent
        final List <XdmQName> aParentNames = m_aRules.get (i).getPattern ().pattern ().getParentNames ();
        if (aParentNames != null)
        {
          // The name list is distinct, so a rule is added once per name
          for (final XdmQName aName : aParentNames)
            aParentRules.put (aName, _append (aParentRules.get (aName), i));
          continue;
        }
        // Optimisation: a rule whose pattern cannot match a node of a kind (text(), "/") is not
        // tested for such nodes; the walk of the built-in rules otherwise tests them on every node
        final Set <ENodeKind> aKinds = m_aRules.get (i).getPattern ().pattern ().getNodeKinds ();
        for (final ENodeKind eKind : aAllKinds)
          if (aKinds == null || aKinds.contains (eKind))
            aUnnamedRulesByKind[eKind.ordinal ()] = _append (aUnnamedRulesByKind[eKind.ordinal ()], i);
      }
      else
      {
        // The name lists are distinct, so a rule is added once per name
        for (final XdmQName aName : aNames.elementNames ())
          aElementRules.put (aName, _append (aElementRules.get (aName), i));
        for (final XdmQName aName : aNames.attributeNames ())
          aAttributeRules.put (aName, _append (aAttributeRules.get (aName), i));
      }
    }
    m_aElementRules = aElementRules;
    m_aAttributeRules = aAttributeRules;
    m_aUnnamedRules = aUnnamedRules;
    m_aUnnamedRulesByKind = aUnnamedRulesByKind;
    m_aParentRules = aParentRules;
    // Optimisation: the candidates of a name are merged once here instead of per rule search
    m_aElementCandidates = _getCandidates (aElementRules, aUnnamedRulesByKind[ENodeKind.ELEMENT.ordinal ()]);
    m_aAttributeCandidates = _getCandidates (aAttributeRules, aUnnamedRulesByKind[ENodeKind.ATTRIBUTE.ordinal ()]);
  }

  /**
   * Append a template rule. The order is irrelevant until
   * {@link #sortRules()} runs.
   *
   * @param aRule
   *        The rule to add.
   */
  public void addRule (@NonNull final TemplateRule aRule)
  {
    m_aRules.add (aRule);
  }

  /**
   * Sort the rules best first: descending by import precedence, then by
   * priority, then by declaration order. The first rule in this order whose
   * pattern matches is the one conflict resolution (XSLT 3.0 section 6.4)
   * selects, the later declared rule winning among equals, and the rules
   * after it are the candidates for xsl:next-match. Called once at the end of
   * compilation.
   */
  public void sortRules ()
  {
    m_aRules.sort (Comparator.comparingInt (TemplateRule::getPrecedence)
                             .thenComparingDouble (TemplateRule::getPriority)
                             .thenComparingInt (TemplateRule::getOrder)
                             .reversed ());
    _buildRuleIndex ();
  }

  /**
   * Get the template rules of the mode.
   *
   * @return The rules, best first (do not modify).
   */
  @NonNull
  public ICommonsList <TemplateRule> rules ()
  {
    return m_aRules;
  }

  /**
   * The rules of the index whose pattern names the item: for an element or
   * attribute the positions (in {@link #rules()}) of the rules whose pattern
   * can match only elements or attributes of the given names and names that
   * of the item; empty for any other item. Together with
   * {@link #getUnnamedRuleIndexes(IXdmItem)} and {@link #getParentRuleIndexes(IXdmItem)} they are all rules that can match the
   * item.
   *
   * @param aItem
   *        The item to find rules for.
   * @return The positions in ascending order (do not modify), or
   *         <code>null</code> if the mode has no rule index: then every rule
   *         must be tested.
   */
  @Nullable
  public int [] getNamedRuleIndexes (@NonNull final IXdmItem aItem)
  {
    if (m_aUnnamedRules == null)
      return null;
    if (aItem instanceof final IXdmNode aNode)
    {
      final ICommonsMap <XdmQName, int []> aMap = aNode.isElement () ? m_aElementRules
                                                                    : aNode.isAttribute () ? m_aAttributeRules : null;
      if (aMap != null)
      {
        final int [] ret = aMap.get (aNode.getName ());
        if (ret != null)
          return ret;
      }
    }
    return NO_RULES;
  }

  /**
   * The rules of the index whose pattern names no element or attribute but the
   * parent of the nodes it matches, and names the parent of the item.
   *
   * @param aItem
   *        The item to find rules for.
   * @return The positions (in {@link #rules()}) in ascending order (do not
   *         modify); empty for an item that is no node or has no element
   *         parent; <code>null</code> if the mode has no rule index (see
   *         {@link #getNamedRuleIndexes(IXdmItem)}).
   */
  @Nullable
  public int [] getParentRuleIndexes (@NonNull final IXdmItem aItem)
  {
    if (m_aUnnamedRules == null)
      return null;
    if (m_aParentRules.isEmpty () || !(aItem instanceof final IXdmNode aNode))
      return NO_RULES;
    final IXdmNode aParent = aNode.getParent ();
    if (aParent == null || !aParent.isElement ())
      return NO_RULES;
    final int [] ret = m_aParentRules.get (aParent.getName ());
    return ret != null ? ret : NO_RULES;
  }

  /**
   * Get the rules of the index whose pattern names no element or attribute and
   * can match the item: for a node those whose pattern can match a node of its
   * kind and names no parent
   * ({@link #getParentRuleIndexes(IXdmItem)}), for any other item all of
   * them.
   *
   * @param aItem
   *        The item to find rules for.
   * @return The positions (in {@link #rules()}) of these rules in ascending
   *         order (do not modify); <code>null</code> if the mode has no rule
   *         index (see {@link #getNamedRuleIndexes(IXdmItem)}).
   */
  @Nullable
  public int [] getUnnamedRuleIndexes (@NonNull final IXdmItem aItem)
  {
    if (m_aUnnamedRules == null)
      return null;
    if (aItem instanceof final IXdmNode aNode)
      return m_aUnnamedRulesByKind[aNode.getKind ().ordinal ()];
    return m_aUnnamedRules;
  }

  /**
   * The rules of the index that can match the item, except those of
   * {@link #getParentRuleIndexes(IXdmItem)}: the union of
   * {@link #getNamedRuleIndexes(IXdmItem)} and
   * {@link #getUnnamedRuleIndexes(IXdmItem)}, merged when the index was built.
   *
   * @param aItem
   *        The item to find rules for.
   * @return The positions (in {@link #rules()}) in ascending order (do not
   *         modify), disjoint from those of
   *         {@link #getParentRuleIndexes(IXdmItem)}; <code>null</code> if the
   *         mode has no rule index.
   */
  @Nullable
  public int [] getCandidateRuleIndexes (@NonNull final IXdmItem aItem)
  {
    if (m_aUnnamedRules == null)
      return null;
    if (!(aItem instanceof final IXdmNode aNode))
      return m_aUnnamedRules;
    final ENodeKind eKind = aNode.getKind ();
    final ICommonsMap <XdmQName, int []> aMap = eKind == ENodeKind.ELEMENT ? m_aElementCandidates
                                                                          : eKind == ENodeKind.ATTRIBUTE ? m_aAttributeCandidates
                                                                                                         : null;
    if (aMap != null)
    {
      final int [] ret = aMap.get (aNode.getName ());
      if (ret != null)
        return ret;
    }
    return m_aUnnamedRulesByKind[eKind.ordinal ()];
  }

  /**
   * The node kinds a rule matches without matching its pattern: a rule whose pattern is decided by
   * the node kind alone ({@link XsltPattern#isMatchedByNodeKind()}, as <code>@*|node()</code>)
   * matches every node of a kind in this mask and no other item. Kept with the rule index, so only
   * for a mode that has one.
   *
   * @param nRule
   *        The position of the rule in {@link #rules()}.
   * @return The kinds as a bit mask (<code>1 &lt;&lt; ENodeKind.ordinal ()</code>), 0 if the pattern of
   *         the rule must be matched or the mode has no rule index.
   */
  public int getMatchedKindMask (final int nRule)
  {
    return m_aMatchedKindMasks == null ? 0 : m_aMatchedKindMasks[nRule];
  }

  /** @return <code>true</code> if the ascending array contains the value. */
  private static boolean _contains (@Nullable final int [] aArray, final int nValue)
  {
    return aArray != null && Arrays.binarySearch (aArray, nValue) >= 0;
  }

  /** @return The names under which the index keeps a rule, as a space separated list. */
  @NonNull
  private static String _getIndexNames (@NonNull final ICommonsMap <XdmQName, int []> aIndex, final int nRule)
  {
    final ICommonsList <String> aNames = new CommonsArrayList <> ();
    for (final Map.Entry <XdmQName, int []> aEntry : aIndex.entrySet ())
      if (_contains (aEntry.getValue (), nRule))
        aNames.add (aEntry.getKey ().getEQName ());
    // The index is a hash map: sort for a stable explanation
    aNames.sort (Comparator.naturalOrder ());
    return String.join (" ", aNames);
  }

  /**
   * For the explanation: where the rule index keeps a rule, read from the index itself.
   *
   * @param nRule
   *        The position of the rule in {@link #rules()}.
   * @param aNode
   *        The explanation node of the rule.
   */
  private void _explainIndex (final int nRule, @NonNull final ExplainNode aNode)
  {
    if (m_aUnnamedRules == null)
      return;
    if (m_aMatchedKindMasks[nRule] != 0)
      aNode.setAttribute ("match", "by node kind, the pattern is not matched");
    final String sElements = _getIndexNames (m_aElementRules, nRule);
    final String sAttributes = _getIndexNames (m_aAttributeRules, nRule);
    final String sParents = _getIndexNames (m_aParentRules, nRule);
    if (!sElements.isEmpty () || !sAttributes.isEmpty ())
    {
      aNode.setAttribute ("index", "by name");
      if (!sElements.isEmpty ())
        aNode.setAttribute ("index-elements", sElements);
      if (!sAttributes.isEmpty ())
        aNode.setAttribute ("index-attributes", sAttributes);
      return;
    }
    if (!sParents.isEmpty ())
    {
      aNode.setAttribute ("index", "by parent name");
      aNode.setAttribute ("index-parents", sParents);
      return;
    }
    final ICommonsList <String> aKinds = new CommonsArrayList <> ();
    final ENodeKind [] aAllKinds = ENodeKind.values ();
    for (final ENodeKind eKind : aAllKinds)
      if (_contains (m_aUnnamedRulesByKind[eKind.ordinal ()], nRule))
        aKinds.add (eKind.name ().toLowerCase (Locale.ROOT));
    aNode.setAttribute ("index", aKinds.size () == aAllKinds.length ? "every node" : "by node kind");
    if (aKinds.size () < aAllKinds.length)
      aNode.setAttribute ("index-kinds", String.join (" ", aKinds));
  }

  /**
   * Explain the mode: its settings, whether it has a rule index ({@link #MIN_INDEXED_RULES}), and
   * its template rules in the order the rule search tries them, each with its priority, import
   * precedence, where the index keeps it (by element or attribute name, by parent name, by node
   * kind, or tested for every node), the explanation of its pattern and that of its template.
   *
   * @param aParent
   *        The explanation node to add to.
   * @param aTemplateExplainer
   *        Explains the template of a rule into the node of the rule.
   * @return The new <code>mode</code> node. Never <code>null</code>.
   * @since 0.6.0
   */
  @NonNull
  public ExplainNode explain (@NonNull final ExplainNode aParent,
                              @NonNull final BiConsumer <Template, ExplainNode> aTemplateExplainer)
  {
    final ExplainNode ret = aParent.addChild ("mode");
    ret.setAttribute ("name", toString ());
    ret.setAttribute ("on-no-match", m_eOnNoMatch.getID ());
    ret.setAttribute ("rules", Integer.toString (m_aRules.size ()));
    ret.setAttribute ("rule-index",
                      m_aUnnamedRules != null ? "yes" : "no (fewer than " + MIN_INDEXED_RULES + " rules)");
    for (int i = 0; i < m_aRules.size (); ++i)
    {
      final TemplateRule aRule = m_aRules.get (i);
      final ExplainNode aRuleNode = ret.addChild ("rule");
      aRuleNode.setAttribute ("priority", Double.toString (aRule.getPriority ()));
      aRuleNode.setAttribute ("precedence", Integer.toString (aRule.getPrecedence ()));
      _explainIndex (i, aRuleNode);
      aRule.getPattern ().pattern ().explain (aRuleNode);
      aTemplateExplainer.accept (aRule.getTemplate (), aRuleNode);
    }
    return ret;
  }

  @Override
  public String toString ()
  {
    return isUnnamed () ? "#unnamed" : m_aName.getEQName ();
  }
}
