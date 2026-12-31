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

/**
 * The language of a scaling case ({@link ScalingCase}).
 *
 * @author Philip Helger
 */
public enum EScalingLanguage
{
  /** The case is an XPath 3.1 expression. */
  XPATH,
  /**
   * The case is an XSLT 3.0 stylesheet with text output: the document inputs are its source (global
   * context item and initial match selection), the other inputs start the initial template
   * <code>xsl:initial-template</code>; the stylesheet parameters <code>$n</code>, <code>$s</code>
   * and <code>$as</code> get the values the XPath cases get as variables.
   */
  XSLT
}
