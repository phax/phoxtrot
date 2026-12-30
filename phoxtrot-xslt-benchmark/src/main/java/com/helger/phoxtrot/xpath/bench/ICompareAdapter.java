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

import org.jspecify.annotations.NonNull;

/**
 * Prepares the transformation of a {@link TransformInput} with one XSLT processor through one API,
 * for the comparison of processors ({@link CompareWorkload}).
 *
 * @author Philip Helger
 */
public interface ICompareAdapter
{
  /**
   * One prepared transformation.
   */
  @FunctionalInterface
  interface IRun
  {
    /**
     * Transform once.
     *
     * @return The serialised principal result. Never <code>null</code>.
     * @throws Exception
     *         if the processor fails
     */
    @NonNull
    String run () throws Exception;
  }

  /**
   * Compile the stylesheet (and, for a native API, parse the document); not measured.
   *
   * @param aInput
   *        The stylesheet and document. May not be <code>null</code>.
   * @return The prepared transformation. Never <code>null</code>.
   * @throws Exception
   *         if compiling or parsing fails
   */
  @NonNull
  IRun prepare (@NonNull TransformInput aInput) throws Exception;
}
