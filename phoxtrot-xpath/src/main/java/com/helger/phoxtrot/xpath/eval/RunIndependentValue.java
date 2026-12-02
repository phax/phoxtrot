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

import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicLong;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.value.XdmArray;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmMap;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * A value that depends on nothing of a transformation, kept by a compiled stylesheet for all its
 * runs (the value of a run-independent local variable or of a call of a run-independent stylesheet
 * function, see <code>compile.FunctionPurity</code> of <code>phoxtrot-xslt</code>), or by the call
 * site of a run-independent function whose arguments are all literals (see
 * {@link com.helger.phoxtrot.xpath.fn.IXPathFunction#isRunIndependent(DynamicContext)}). The only parts of the dynamic context such a
 * value can still depend on, the implicit timezone (date and time comparisons) and the default
 * language (formatting), are recorded with it, and the value is only used by a run with the same
 * ones. Only values made of atomic values, maps and arrays are kept: they are immutable and can be
 * shared by concurrent runs, while a node or a function item belongs to its run. A run with a
 * trace listener neither uses nor keeps such values, so that what it reports does not depend on
 * earlier runs.
 *
 * @author Philip Helger
 */
@Immutable
public final class RunIndependentValue
{
  private static final AtomicLong CREATED = new AtomicLong (0);

  private final XdmSequence m_aValue;
  private final int m_nImplicitTimezoneMinutes;
  private final String m_sDefaultLanguage;

  private RunIndependentValue (@NonNull final XdmSequence aValue,
                               final int nImplicitTimezoneMinutes,
                               @NonNull final String sDefaultLanguage)
  {
    m_aValue = aValue;
    m_nImplicitTimezoneMinutes = nImplicitTimezoneMinutes;
    m_sDefaultLanguage = sDefaultLanguage;
  }

  /**
   * @return The kept value. Never <code>null</code>.
   */
  @NonNull
  public XdmSequence getValue ()
  {
    return m_aValue;
  }

  /**
   * Check whether the value may be used by a run.
   *
   * @param aCtx
   *        The dynamic context of the run.
   * @return <code>true</code> if the run has the implicit timezone and the default language the
   *         value was computed with.
   */
  public boolean isValidFor (@NonNull final DynamicContext aCtx)
  {
    return m_nImplicitTimezoneMinutes == aCtx.getImplicitTimezoneMinutes () &&
           m_sDefaultLanguage.equals (aCtx.getDefaultLanguage ());
  }

  /**
   * Check whether a value consists only of atomic values, maps and arrays (also nested), which can
   * be shared between runs. Works iteratively.
   *
   * @param aValue
   *        The value.
   * @return <code>true</code> if the value can be kept.
   */
  public static boolean isShareable (@NonNull final XdmSequence aValue)
  {
    final ArrayDeque <XdmSequence> aStack = new ArrayDeque <> ();
    aStack.push (aValue);
    while (!aStack.isEmpty ())
    {
      final XdmSequence aSeq = aStack.pop ();
      final int nSize = aSeq.size ();
      for (int i = 0; i < nSize; ++i)
      {
        final IXdmItem aItem = aSeq.get (i);
        switch (aItem)
        {
          case final XdmAtomic aAtomic ->
          {
            // shareable
          }
          case final XdmMap aMap ->
          {
            for (final XdmMap.Entry aEntry : aMap.entries ())
              aStack.push (aEntry.value ());
          }
          case final XdmArray aArray ->
          {
            for (final XdmSequence aMember : aArray.members ())
              aStack.push (aMember);
          }
          default ->
          {
            // A node or a function item
            return false;
          }
        }
      }
    }
    return true;
  }

  /**
   * Get the number of values created to be kept.
   *
   * @return The number of values {@link #createIfShareable(XdmSequence, DynamicContext)} created so
   *         far (in this JVM). For tests that need to know whether a value was computed again or
   *         taken from an earlier run: the result is the same either way.
   */
  public static long getCreatedCount ()
  {
    return CREATED.get ();
  }

  /**
   * Create the kept form of a value, if it can be kept.
   *
   * @param aValue
   *        The value computed by the run.
   * @param aCtx
   *        The dynamic context of the run.
   * @return The kept value, or <code>null</code> if the value cannot be shared between runs (see
   *         {@link #isShareable(XdmSequence)}).
   */
  @Nullable
  public static RunIndependentValue createIfShareable (@NonNull final XdmSequence aValue,
                                                       @NonNull final DynamicContext aCtx)
  {
    if (!isShareable (aValue))
      return null;
    CREATED.incrementAndGet ();
    return new RunIndependentValue (aValue, aCtx.getImplicitTimezoneMinutes (), aCtx.getDefaultLanguage ());
  }
}
