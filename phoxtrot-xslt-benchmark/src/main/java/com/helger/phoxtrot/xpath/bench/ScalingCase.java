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

import java.util.function.IntFunction;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;

/**
 * One case of the scaling probe ({@link MainScaling}).
 *
 * @param id
 *        Unique ID, <code>group/name</code>.
 * @param section
 *        The section of XPath 3.1, F&amp;O 3.1 or XSLT 3.0 the case covers, as text.
 * @param input
 *        What grows.
 * @param expression
 *        The expression (or stylesheet) for size <code>n</code> (the same for every <code>n</code> unless the input
 *        is {@link EScalingInput#EXPRESSION}).
 * @param expected
 *        The expected result for size <code>n</code>: the lexical forms of the atomic items, separated
 *        by a space.
 * @param expectedExponent
 *        The growth a good implementation achieves (1 for linear and n log n, 2 for quadratic work
 *        that is in the nature of the case).
 * @param startSize
 *        First size.
 * @param maxSize
 *        Largest size.
 * @param language
 *        XPath expression or XSLT stylesheet.
 * @author Philip Helger
 */
@Immutable
public record ScalingCase (@NonNull String id,
                           @NonNull String section,
                           @NonNull EScalingInput input,
                           @NonNull IntFunction <String> expression,
                           @NonNull IntFunction <String> expected,
                           int expectedExponent,
                           int startSize,
                           int maxSize,
                           @NonNull EScalingLanguage language)
{}
