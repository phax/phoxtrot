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
package com.helger.phoxtrot.xpath.fn;

import java.util.function.Function;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.ThreadSafe;

/**
 * What the evaluator keeps about memoising one expression (a static call, a filter expression),
 * for one function library state like the resolution of {@link FunctionCallSite}: kept for the
 * same library instance with an unchanged modification stamp (for a library that was frozen
 * before the creation without reading the stamp), otherwise created again.
 * <p>
 * Safe for concurrent use: the entry is immutable and published through a volatile field;
 * concurrent callers may each create and store a plan, all equal.
 *
 * @author Philip Helger
 */
@ThreadSafe
public final class MemoPlanHolder
{
  /** The plan for one library state. */
  @Immutable
  private record Entry (@NonNull FunctionLibrary library, boolean frozen, long stamp, @NonNull Object plan)
  {}

  private volatile Entry m_aEntry;

  /** Create a holder without a plan. */
  public MemoPlanHolder ()
  {}

  /**
   * Get the plan for a function library, created if there is none for its current state. The
   * frozen state and the stamp are read before the creation.
   *
   * @param aLib
   *        The function library of the static context of the evaluation.
   * @param aCreator
   *        Creates the plan for the library; the result must be immutable.
   * @return The plan. Never <code>null</code>.
   */
  @NonNull
  public Object getPlan (@NonNull final FunctionLibrary aLib, @NonNull final Function <FunctionLibrary, Object> aCreator)
  {
    final Entry aEntry = m_aEntry;
    // As for the resolution: a library frozen before the creation cannot change any more
    if (aEntry != null && aEntry.library () == aLib && aEntry.frozen ())
      return aEntry.plan ();
    final boolean bFrozen = aLib.isFrozen ();
    final long nStamp = aLib.getModificationStamp ();
    if (aEntry != null && aEntry.library () == aLib && aEntry.stamp () == nStamp)
    {
      if (bFrozen)
        m_aEntry = new Entry (aLib, true, nStamp, aEntry.plan ());
      return aEntry.plan ();
    }
    final Object ret = aCreator.apply (aLib);
    m_aEntry = new Entry (aLib, bFrozen, nStamp, ret);
    return ret;
  }
}
