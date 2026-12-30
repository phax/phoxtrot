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

import java.util.function.Consumer;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;

/**
 * The processor-independent part of an XSLT workload: the stylesheet, the source document and the
 * check of the serialised principal result. Used by the phoxtrot workloads and by the comparison
 * with other processors ({@link CompareWorkload}).
 *
 * @param stylesheet
 *        The stylesheet text. May not be <code>null</code>.
 * @param document
 *        The source document as UTF-8 bytes. May not be <code>null</code>.
 * @param systemID
 *        The system ID of the source document. May not be <code>null</code>.
 * @param verifier
 *        Checks the serialised principal result and throws an {@link IllegalStateException} if
 *        it is not the expected one. May not be <code>null</code>.
 * @author Philip Helger
 */
@Immutable
public record TransformInput (@NonNull String stylesheet,
                              byte @NonNull [] document,
                              @NonNull String systemID,
                              @NonNull Consumer <String> verifier)
{
  /**
   * Check a serialised principal result.
   *
   * @param sOutput
   *        The result. May not be <code>null</code>.
   * @throws IllegalStateException
   *         if it is not the expected one
   */
  public void verify (@NonNull final String sOutput)
  {
    verifier.accept (sOutput);
  }
}
