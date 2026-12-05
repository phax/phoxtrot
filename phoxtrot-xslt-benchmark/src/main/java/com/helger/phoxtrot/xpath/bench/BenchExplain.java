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
package com.helger.phoxtrot.xpath.bench;

import java.lang.reflect.Method;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;

/**
 * The switch <code>-Dphoxtrot.bench.explain=true</code>: every workload explains its compiled
 * stylesheet or expression once before the measured runs (<code>explain ()</code> of 0.6.0), to
 * measure that an explained stylesheet runs as fast as one that was never explained. The method is
 * called by reflection, so that the benchmark still runs against engines without it, where the
 * switch does nothing.
 *
 * @author Philip Helger
 */
@Immutable
final class BenchExplain
{
  /** The system property of the switch. */
  static final String PROPERTY = "phoxtrot.bench.explain";
  private static final boolean ENABLED = Boolean.getBoolean (PROPERTY);

  private BenchExplain ()
  {}

  /**
   * Explain a compiled stylesheet or expression if the switch is on and the engine can explain.
   *
   * @param <T>
   *        The type of the compiled object.
   * @param aCompiled
   *        The compiled stylesheet or expression.
   * @return The compiled object itself.
   */
  @NonNull
  static <T> T apply (@NonNull final T aCompiled)
  {
    if (ENABLED)
      try
      {
        final Method aExplain = aCompiled.getClass ().getMethod ("explain");
        if (aExplain.invoke (aCompiled) == null)
          throw new IllegalStateException ("No explanation");
      }
      catch (final NoSuchMethodException ex)
      {
        // An engine before 0.6.0: nothing to explain
      }
      catch (final ReflectiveOperationException ex)
      {
        throw new IllegalStateException ("Failed to explain " + aCompiled, ex);
      }
    return aCompiled;
  }
}
