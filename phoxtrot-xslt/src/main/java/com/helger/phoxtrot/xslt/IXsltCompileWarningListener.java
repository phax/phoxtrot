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
package com.helger.phoxtrot.xslt;

import org.jspecify.annotations.NonNull;

/**
 * Receives the warnings of the stylesheet compiler (see
 * {@link XsltCompileOptions#setCompileWarningListener(IXsltCompileWarningListener)}). It is called
 * while the stylesheet is compiled, on the thread that compiles (with the default threading a
 * worker thread of {@link com.helger.phoxtrot.xpath.LargeStackRunner}), in the order the compiler
 * finds them. A runtime exception thrown by the listener ends the compilation.
 *
 * @author Philip Helger
 * @since 0.6.1
 */
@FunctionalInterface
public interface IXsltCompileWarningListener
{
  /**
   * Called for one warning.
   *
   * @param aWarning
   *        The warning. Never <code>null</code>.
   */
  void onWarning (@NonNull XsltCompileWarning aWarning);
}
