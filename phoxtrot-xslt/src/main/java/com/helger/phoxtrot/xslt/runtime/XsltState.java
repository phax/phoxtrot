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
package com.helger.phoxtrot.xslt.runtime;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsLinkedHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsOrderedMap;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.model.Mode;
import com.helger.phoxtrot.xslt.model.TemplateRule;

/**
 * The XSLT part of the dynamic context that XPath does not know: current
 * template rule and mode, tunnel parameters, captured regex groups and the
 * extension slots of instruction families. Immutable; it travels as the host
 * state of the {@link com.helger.phoxtrot.xpath.context.DynamicContext}, so XSLT
 * functions called from XPath (current-group(), regex-group(), ...) see the
 * state of the instruction the expression belongs to.
 *
 * @author Philip Helger
 */
@Immutable
public final class XsltState
{
  /** A state with nothing set. */
  public static final XsltState EMPTY = new XsltState (null, null, null, null, null);

  /** A state derived by {@link XsltState#withCurrentRule(TemplateRule, Mode)}, with its rule and mode. */
  @Immutable
  private record RuleState (@Nullable TemplateRule rule, @Nullable Mode mode, @NonNull XsltState state)
  {}

  /** The number of states derived for other rules that a state keeps. */
  private static final int RULE_STATE_CACHE_SIZE = 8;

  @Immutable
  private record Tunnel (@NonNull XdmQName name, @NonNull XdmSequence value, @Nullable Tunnel next)
  {}

  @Immutable
  private record Slot (@NonNull XsltStateKey <?> key, @Nullable Object value, @Nullable Slot next)
  {}

  private final TemplateRule m_aCurrentRule;
  private final Mode m_aCurrentMode;
  private final Tunnel m_aTunnel;
  private final String [] m_aRegexGroups;
  private final Slot m_aSlots;
  // The state of a stylesheet function called in this state, computed on first use; immutable
  private volatile XsltState m_aFunctionCallState;
  // The state at the start of a template invoked in this state, computed on first use; immutable
  private volatile XsltState m_aTemplateCallState;
  // The states derived by withCurrentRule for other rules, at most RULE_STATE_CACHE_SIZE, in the
  // order they were derived (never kept by EMPTY, which all runs share: it would keep their
  // stylesheets); an immutable array replaced as a whole
  private volatile RuleState [] m_aRuleStates;

  private XsltState (@Nullable final TemplateRule aCurrentRule,
                     @Nullable final Mode aCurrentMode,
                     @Nullable final Tunnel aTunnel,
                     @Nullable final String [] aRegexGroups,
                     @Nullable final Slot aSlots)
  {
    m_aCurrentRule = aCurrentRule;
    m_aCurrentMode = aCurrentMode;
    m_aTunnel = aTunnel;
    m_aRegexGroups = aRegexGroups;
    m_aSlots = aSlots;
  }

  /**
   * @return <code>true</code> if {@link #_filterSlots(Slot, boolean)} drops a slot of the list: one
   *         whose scope does not survive the call, or a binding of a key that an inner slot binds
   *         too. Allocates nothing.
   */
  private static boolean _isChangedByFilter (@NonNull final Slot aSlots, final boolean bTemplateCall)
  {
    for (Slot aCur = aSlots; aCur != null; aCur = aCur.next ())
    {
      final XsltStateKey.EScope eScope = aCur.key ().getScope ();
      if (eScope != XsltStateKey.EScope.KEPT && !(bTemplateCall && eScope == XsltStateKey.EScope.CLEARED_IN_FUNCTIONS))
        return true;
      // All slots before this one are kept, so a key among them shadows this binding
      for (Slot aPrev = aSlots; aPrev != aCur; aPrev = aPrev.next ())
        if (aPrev.key () == aCur.key ())
          return true;
    }
    return false;
  }

  /**
   * Filter the slot list for a call: a slot of scope
   * {@link XsltStateKey.EScope#KEPT} always survives, one of
   * {@link XsltStateKey.EScope#CLEARED_IN_FUNCTIONS} only in a template call,
   * {@link XsltStateKey.EScope#CLEARED_IN_CALLS} never. Of several bindings of
   * the same key only the innermost (first in the list) is kept; the relative
   * order of the kept slots is unchanged. Works iteratively.
   *
   * @param aSlots
   *        The slot list (innermost first). May be <code>null</code>.
   * @param bTemplateCall
   *        <code>true</code> for a template invocation, <code>false</code> for
   *        a stylesheet function call.
   * @return The same list object if nothing was dropped (so callers can test
   *         with <code>==</code>), otherwise a new list; <code>null</code> if
   *         no slot survives.
   */
  @Nullable
  private static Slot _filterSlots (@Nullable final Slot aSlots, final boolean bTemplateCall)
  {
    // Iterative: keep the innermost binding of each key that survives the call
    if (aSlots == null)
      return null;
    // Optimisation: a list that loses nothing (the slots of a template already filtered when it
    // was invoked) is recognised without allocating anything
    if (!_isChangedByFilter (aSlots, bTemplateCall))
      return aSlots;
    final ICommonsList <Slot> aKept = new CommonsArrayList <> ();
    boolean bChanged = false;
    for (Slot aCur = aSlots; aCur != null; aCur = aCur.next ())
    {
      final XsltStateKey.EScope eScope = aCur.key ().getScope ();
      final boolean bKeep = eScope == XsltStateKey.EScope.KEPT ||
                            (bTemplateCall && eScope == XsltStateKey.EScope.CLEARED_IN_FUNCTIONS);
      boolean bDuplicate = false;
      if (bKeep)
        for (final Slot aPrev : aKept)
          if (aPrev.key () == aCur.key ())
          {
            bDuplicate = true;
            break;
          }
      if (bKeep && !bDuplicate)
        aKept.add (aCur);
      else
        bChanged = true;
    }
    if (!bChanged)
      return aSlots;
    Slot ret = null;
    for (int i = aKept.size () - 1; i >= 0; --i)
    {
      final Slot aSlot = aKept.get (i);
      ret = new Slot (aSlot.key (), aSlot.value (), ret);
    }
    return ret;
  }

  /**
   * Get the current template rule.
   *
   * @return The current template rule (for xsl:apply-imports and
   *         xsl:next-match), or <code>null</code> if there is none.
   */
  @Nullable
  public TemplateRule getCurrentRule ()
  {
    return m_aCurrentRule;
  }

  /**
   * Get the current mode.
   *
   * @return The current mode, or <code>null</code> before any template rule
   *         was invoked (the default mode then applies).
   */
  @Nullable
  public Mode getCurrentMode ()
  {
    return m_aCurrentMode;
  }

  /**
   * Derive a state with another current template rule and mode.
   *
   * @param aRule
   *        The new current template rule. May be <code>null</code>.
   * @param aMode
   *        The new current mode. May be <code>null</code>.
   * @return The derived state; this state if it has that rule and mode.
   */
  @NonNull
  public XsltState withCurrentRule (@Nullable final TemplateRule aRule, @Nullable final Mode aMode)
  {
    // Optimisation: a template rule that invokes itself for the children (the built-in rules,
    // "@*|node()" of a Schematron pattern) keeps its state
    if (aRule == m_aCurrentRule && aMode == m_aCurrentMode)
      return this;
    if (this == EMPTY)
      return new XsltState (aRule, aMode, m_aTunnel, m_aRegexGroups, m_aSlots);
    // Optimisation: the calls of one xsl:apply-templates start from the same state, and the rules
    // they invoke are few, so the derived states are kept (one state per rule instead of one per
    // call)
    final RuleState [] aCache = m_aRuleStates;
    if (aCache != null)
      for (final RuleState aEntry : aCache)
        if (aEntry.rule () == aRule && aEntry.mode () == aMode)
          return aEntry.state ();
    final XsltState ret = new XsltState (aRule, aMode, m_aTunnel, m_aRegexGroups, m_aSlots);
    // A full cache stays as it is: with many rules, copying it per call would cost more than it saves
    final int nCached = aCache == null ? 0 : aCache.length;
    if (nCached < RULE_STATE_CACHE_SIZE)
    {
      final RuleState [] aNew = new RuleState [nCached + 1];
      if (nCached > 0)
        System.arraycopy (aCache, 0, aNew, 0, nCached);
      aNew[nCached] = new RuleState (aRule, aMode, ret);
      m_aRuleStates = aNew;
    }
    return ret;
  }

  /**
   * Get the value of a tunnel parameter.
   *
   * @param aName
   *        Parameter name.
   * @return The value of the tunnel parameter or <code>null</code> if it is
   *         not set.
   */
  @Nullable
  public XdmSequence getTunnelParam (@NonNull final XdmQName aName)
  {
    for (Tunnel aCur = m_aTunnel; aCur != null; aCur = aCur.next ())
      if (aCur.name ().equals (aName))
        return aCur.value ();
    return null;
  }

  /**
   * Get all tunnel parameters in scope.
   *
   * @return All tunnel parameters, innermost binding of each name.
   */
  @NonNull
  public ICommonsOrderedMap <XdmQName, XdmSequence> getAllTunnelParams ()
  {
    final ICommonsOrderedMap <XdmQName, XdmSequence> ret = new CommonsLinkedHashMap <> ();
    for (Tunnel aCur = m_aTunnel; aCur != null; aCur = aCur.next ())
      if (!ret.containsKey (aCur.name ()))
        ret.put (aCur.name (), aCur.value ());
    return ret;
  }

  /**
   * Derive a state with an additional tunnel parameter.
   *
   * @param aName
   *        Parameter name.
   * @param aValue
   *        Value.
   * @return A state with the tunnel parameter set (shadowing an older binding).
   */
  @NonNull
  public XsltState withTunnelParam (@NonNull final XdmQName aName, @NonNull final XdmSequence aValue)
  {
    return new XsltState (m_aCurrentRule, m_aCurrentMode, new Tunnel (aName, aValue, m_aTunnel), m_aRegexGroups, m_aSlots);
  }

  /**
   * Get the captured groups of the innermost xsl:analyze-string match.
   *
   * @return The captured substrings of the innermost xsl:analyze-string match
   *         (index 0 is the whole match), or <code>null</code> if there are
   *         none.
   */
  @Nullable
  public String [] getRegexGroups ()
  {
    return m_aRegexGroups;
  }

  /**
   * Derive a state with other captured regex groups.
   *
   * @param aGroups
   *        The captured groups of the current xsl:analyze-string match (index
   *        0 the whole match), or <code>null</code> outside a matching
   *        substring. The array is stored, not copied.
   * @return The derived state.
   */
  @NonNull
  public XsltState withRegexGroups (@Nullable final String [] aGroups)
  {
    return new XsltState (m_aCurrentRule, m_aCurrentMode, m_aTunnel, aGroups, m_aSlots);
  }

  /**
   * Get the value of an extension slot.
   *
   * @param aKey
   *        Slot key.
   * @param <T>
   *        Value type.
   * @return The value of the innermost binding of the key, or
   *         <code>null</code> if the slot is not set or bound to
   *         <code>null</code>.
   */
  @Nullable
  @SuppressWarnings ("unchecked")
  public <T> T get (@NonNull final XsltStateKey <T> aKey)
  {
    for (Slot aCur = m_aSlots; aCur != null; aCur = aCur.next ())
      if (aCur.key () == aKey)
        return (T) aCur.value ();
    return null;
  }

  /**
   * Check whether an extension slot is bound.
   *
   * @param aKey
   *        Slot key.
   * @return <code>true</code> if the slot is set (possibly to
   *         <code>null</code>).
   */
  public boolean isSet (@NonNull final XsltStateKey <?> aKey)
  {
    for (Slot aCur = m_aSlots; aCur != null; aCur = aCur.next ())
      if (aCur.key () == aKey)
        return true;
    return false;
  }

  /**
   * Derive a state with an extension slot bound to a value.
   *
   * @param aKey
   *        Slot key.
   * @param aValue
   *        The value; <code>null</code> marks the slot as explicitly absent.
   * @param <T>
   *        Value type.
   * @return The derived state, in which the new binding shadows any older
   *         binding of the key; a binding of the same key at the head of the
   *         list is replaced instead of shadowed.
   */
  @NonNull
  public <T> XsltState with (@NonNull final XsltStateKey <T> aKey, @Nullable final T aValue)
  {
    // Replace a binding of the same key at the head, so repeated updates do not
    // grow the list
    final Slot aRest = m_aSlots != null && m_aSlots.key () == aKey ? m_aSlots.next () : m_aSlots;
    return new XsltState (m_aCurrentRule, m_aCurrentMode, m_aTunnel, m_aRegexGroups, new Slot (aKey, aValue, aRest));
  }

  /**
   * Derive a state in which an extension slot is unbound.
   *
   * @param aKey
   *        Slot key.
   * @return This state if the key has no binding, otherwise a derived state
   *         in which the key is bound to <code>null</code> (shadowing the
   *         outer binding: {@link #get(XsltStateKey)} returns
   *         <code>null</code>, but {@link #isSet(XsltStateKey)} stays
   *         <code>true</code>).
   */
  @NonNull
  public XsltState without (@NonNull final XsltStateKey <?> aKey)
  {
    if (!isSet (aKey))
      return this;
    return with (aKey, null);
  }

  /**
   * Get the state for the start of a template invocation.
   *
   * @return The state at the start of a template invocation: tunnel
   *         parameters and regex groups kept, the slots that do not survive
   *         template calls cleared (see the scopes of
   *         {@link XsltStateKey.EScope}; shadowed bindings are dropped too).
   *         Rule and mode are set by the caller. This state itself if nothing
   *         changes.
   */
  @NonNull
  public XsltState forTemplateCall ()
  {
    // Optimisation: the templates an xsl:apply-templates invokes for its items start in the same
    // state, which keeps that start state instead of filtering the slots per invocation
    XsltState ret = m_aTemplateCallState;
    if (ret == null)
    {
      final Slot aSlots = _filterSlots (m_aSlots, true);
      if (aSlots == m_aSlots)
        ret = this;
      else
        ret = new XsltState (m_aCurrentRule, m_aCurrentMode, m_aTunnel, m_aRegexGroups, aSlots);
      m_aTemplateCallState = ret;
    }
    return ret;
  }

  /**
   * Get the state for the body of a stylesheet function.
   *
   * @return The state in the body of a stylesheet function: no current rule
   *         or mode, no tunnel parameters, no regex groups, only the slots
   *         marked {@link XsltStateKey.EScope#KEPT}. {@link #EMPTY} if
   *         nothing at all was set.
   */
  @NonNull
  public XsltState forFunctionCall ()
  {
    // Optimisation: the calls of a loop are made in the same state, which keeps the state of their
    // bodies instead of filtering the slots and creating it per call
    XsltState ret = m_aFunctionCallState;
    if (ret == null)
    {
      final Slot aSlots = _filterSlots (m_aSlots, false);
      if (aSlots == null)
        ret = EMPTY;
      else
        if (m_aCurrentRule == null && m_aCurrentMode == null && m_aTunnel == null && m_aRegexGroups == null && aSlots == m_aSlots)
          ret = this;
        else
          ret = new XsltState (null, null, null, null, aSlots);
      m_aFunctionCallState = ret;
    }
    return ret;
  }

  /**
   * Derive a state without tunnel parameters.
   *
   * @return A state without the tunnel parameters (e.g. for templates called
   *         from a stylesheet function).
   */
  @NonNull
  public XsltState withoutTunnelParams ()
  {
    if (m_aTunnel == null)
      return this;
    return new XsltState (m_aCurrentRule, m_aCurrentMode, null, m_aRegexGroups, m_aSlots);
  }
}
