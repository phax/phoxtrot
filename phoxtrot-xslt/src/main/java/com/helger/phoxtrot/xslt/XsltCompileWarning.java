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
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.phoxtrot.xpath.XPathLanguageWarning;

/**
 * A warning of the stylesheet compiler, reported to the {@link IXsltCompileWarningListener} of
 * {@link XsltCompileOptions#setCompileWarningListener(IXsltCompileWarningListener)}.
 *
 * @param message
 *        The message, with the position in the expression where there is one.
 * @param moduleUri
 *        The URI of the stylesheet module, <code>null</code> if unknown.
 * @param line
 *        The 1-based line of the stylesheet element, 0 if unknown.
 * @param column
 *        The 1-based column of the stylesheet element, 0 if unknown.
 * @param languageWarning
 *        For an XPath 3.0/3.1 construct in an element of version 2.0
 *        ({@link XsltCompileOptions#setWarnOnNewerLanguage(boolean)}): the construct and its position
 *        in the expression; otherwise <code>null</code>.
 * @author Philip Helger
 * @since 0.6.1
 */
@Immutable
public record XsltCompileWarning (@NonNull String message,
                                  @Nullable String moduleUri,
                                  int line,
                                  int column,
                                  @Nullable XPathLanguageWarning languageWarning)
{}
