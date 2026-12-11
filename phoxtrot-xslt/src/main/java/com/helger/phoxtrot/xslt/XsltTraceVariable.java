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
import com.helger.phoxtrot.xdm.XdmQName;

/**
 * An evaluated global variable or parameter (a top-level
 * <code>xsl:variable</code> or <code>xsl:param</code>) as passed to an
 * {@link IXsltTraceListener}. Two values are equal when all components are
 * equal.
 *
 * @param name
 *        The name of the variable or parameter.
 * @param parameter
 *        <code>true</code> for an <code>xsl:param</code>,
 *        <code>false</code> for an <code>xsl:variable</code>.
 * @param moduleUri
 *        The URI of the stylesheet module of the declaration, or
 *        <code>null</code> if unknown.
 * @param line
 *        The 1-based line of the declaration, 0 if unknown.
 * @param column
 *        The 1-based column of the declaration, 0 if unknown.
 * @author Philip Helger
 * @since 0.6.1
 */
@Immutable
public record XsltTraceVariable (@NonNull XdmQName name,
                                 boolean parameter,
                                 @Nullable String moduleUri,
                                 int line,
                                 int column)
{}
