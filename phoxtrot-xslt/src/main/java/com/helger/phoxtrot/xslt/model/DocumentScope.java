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
package com.helger.phoxtrot.xslt.model;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;

/**
 * The available documents of a library package whose xsl:strip-space and xsl:preserve-space
 * declarations strip differently from those of the top-level package (XSLT 3.0 section 4.4): the
 * documents that <code>document()</code>, <code>fn:doc</code>, <code>fn:collection</code> and
 * xsl:source-document read in that package are stripped by its own rules and kept apart from those of
 * the other packages. A compilation creates one per such package; a stylesheet with one package, or
 * with packages that all strip alike, has none.
 *
 * @param spaceRules
 *        The xsl:strip-space and xsl:preserve-space declarations of the package. May not be
 *        <code>null</code>.
 * @param cacheScope
 *        Distinguishes the run cache entries of the documents and collections of the package: a
 *        string that starts with <code>{</code> and differs per package. May not be
 *        <code>null</code>.
 * @author Philip Helger
 */
@Immutable
public record DocumentScope (@NonNull SpaceRules spaceRules, @NonNull String cacheScope)
{}
