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
 * An evaluated XPath expression of a stylesheet as passed to an
 * {@link IXsltTraceListener}: the expression of an attribute such as
 * <code>test</code> or <code>select</code>, one expression part of an
 * attribute value template, or one expression part of a text value template.
 * Two values are equal when all components are equal, so they can serve as
 * keys for per-expression statistics.
 *
 * @param elementName
 *        The expanded name of the element the expression is written on, e.g.
 *        <code>{http://www.w3.org/1999/XSL/Transform}if</code> or the name of
 *        a literal result element. For a text value template it is the
 *        element that contains the text.
 * @param attributeName
 *        The name of the attribute the expression belongs to (also when the
 *        expression is the default of an absent attribute, such as
 *        <code>child::node()</code> for the <code>select</code> of
 *        <code>xsl:apply-templates</code>), or <code>null</code> for an
 *        expression of a text value template.
 * @param source
 *        The source text of the expression: the attribute value, or for an
 *        attribute or text value template the text between the curly
 *        brackets.
 * @param moduleUri
 *        The URI of the stylesheet module of the element, or
 *        <code>null</code> if unknown.
 * @param line
 *        The 1-based line of the element, 0 if unknown.
 * @param column
 *        The 1-based column of the element, 0 if unknown.
 * @author Philip Helger
 * @since 0.6.1
 */
@Immutable
public record XsltTraceExpression (@NonNull XdmQName elementName,
                                   @Nullable XdmQName attributeName,
                                   @NonNull String source,
                                   @Nullable String moduleUri,
                                   int line,
                                   int column)
{}
