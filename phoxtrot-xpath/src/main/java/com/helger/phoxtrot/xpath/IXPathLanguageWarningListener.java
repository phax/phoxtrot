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
package com.helger.phoxtrot.xpath;

import org.jspecify.annotations.NonNull;

/**
 * Receives the XPath 3.0 and 3.1 constructs that the XPath 2.0 language check of a static context
 * finds (see
 * {@link com.helger.phoxtrot.xpath.context.StaticContext#setXPath20WarningListener(IXPathLanguageWarningListener)}).
 * It is called on the thread that parses, after the expression was parsed without error, once per
 * construct in the order of the text. A runtime exception thrown by the listener ends the
 * compilation.
 *
 * @author Philip Helger
 * @since 0.6.1
 */
@FunctionalInterface
public interface IXPathLanguageWarningListener
{
  /**
   * Called for one construct.
   *
   * @param aWarning
   *        The construct and its position. Never <code>null</code>.
   */
  void onWarning (@NonNull XPathLanguageWarning aWarning);
}
