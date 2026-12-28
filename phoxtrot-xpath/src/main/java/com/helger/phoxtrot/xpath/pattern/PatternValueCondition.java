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
package com.helger.phoxtrot.xpath.pattern;

import java.util.List;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.phoxtrot.xdm.XdmQName;

/**
 * A condition a pattern puts on the value of one attribute or one child element of the nodes it
 * matches (see {@link XsltPattern#getValueConditions()}): a matching node has the attribute, or
 * child elements of the name, and if it has exactly one and that is untyped (no schema type, no
 * type annotation), its string value is one of the values.
 *
 * @param child
 *        &lt;code&gt;true&lt;/code&gt; for a child element, &lt;code&gt;false&lt;/code&gt; for an attribute.
 * @param name
 *        The exact name of the attribute or child element (interned).
 * @param values
 *        The distinct values, at least one (unmodifiable).
 * @author Philip Helger
 */
@Immutable
public record PatternValueCondition (boolean child, @NonNull XdmQName name, @NonNull List <String> values)
{}
