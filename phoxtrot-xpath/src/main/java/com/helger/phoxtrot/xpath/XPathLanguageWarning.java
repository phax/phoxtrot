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

import com.helger.annotation.concurrent.Immutable;

/**
 * An XPath 3.0 or 3.1 construct, or a function that is not in the XPath 2.0 function library, found
 * while an expression is parsed with the XPath 2.0 language check of the static context (see
 * {@link com.helger.phoxtrot.xpath.context.StaticContext#setXPath20WarningListener(IXPathLanguageWarningListener)}).
 *
 * @param errorCode
 *        The code the strict check raises for it: <code>XPST0003</code> for syntax,
 *        <code>XPST0017</code> for a function.
 * @param construct
 *        A short description of the construct, e.g. <code>simple map operator '!'</code> or
 *        <code>function fn:sort#1</code>.
 * @param expression
 *        The whole expression text.
 * @param offset
 *        The 0-based offset of the construct in the expression.
 * @param line
 *        The 1-based line of the construct in the expression.
 * @param column
 *        The 1-based column of the construct in the expression.
 * @author Philip Helger
 * @since 0.6.1
 */
@Immutable
public record XPathLanguageWarning (@NonNull String errorCode,
                                    @NonNull String construct,
                                    @NonNull String expression,
                                    int offset,
                                    int line,
                                    int column)
{
  /**
   * @return A message for the warning, e.g.
   *         <code>simple map operator '!' is not XPath 2.0 (line 1, column 5)</code>.
   */
  @NonNull
  public String getMessage ()
  {
    return construct + " is not XPath 2.0 (line " + line + ", column " + column + ")";
  }
}
