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
package com.helger.phoxtrot.xpath.parser;

import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.phoxtrot.xdm.XdmConstants;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary;

/**
 * The function library of XPath 2.0, for the XPath 2.0 language check of the parser: the functions
 * of XQuery 1.0 and XPath 2.0 Functions and Operators (Second Edition) in the <code>fn</code>
 * namespace, and the functions XSLT 2.0 adds to it, by name and arity. The <code>math</code>,
 * <code>map</code> and <code>array</code> namespaces did not exist in XPath 2.0; functions of any
 * other namespace (constructors, extension and stylesheet functions) are not checked.
 *
 * @author Philip Helger
 */
@Immutable
final class XPath20Functions
{
  // Local name to the arities; fn:concat is variadic (2 or more)
  private static final Map <String, Set <Integer>> FN_ARITIES = Map.ofEntries (_e ("node-name", 1),
                                                                               _e ("nilled", 1),
                                                                               _e ("string", 0, 1),
                                                                               _e ("data", 1),
                                                                               _e ("base-uri", 0, 1),
                                                                               _e ("document-uri", 1),
                                                                               _e ("error", 0, 1, 2, 3),
                                                                               _e ("trace", 2),
                                                                               _e ("abs", 1),
                                                                               _e ("ceiling", 1),
                                                                               _e ("floor", 1),
                                                                               _e ("round", 1),
                                                                               _e ("round-half-to-even", 1, 2),
                                                                               _e ("codepoints-to-string", 1),
                                                                               _e ("string-to-codepoints", 1),
                                                                               _e ("compare", 2, 3),
                                                                               _e ("codepoint-equal", 2),
                                                                               _e ("string-join", 2),
                                                                               _e ("substring", 2, 3),
                                                                               _e ("string-length", 0, 1),
                                                                               _e ("normalize-space", 0, 1),
                                                                               _e ("normalize-unicode", 1, 2),
                                                                               _e ("upper-case", 1),
                                                                               _e ("lower-case", 1),
                                                                               _e ("translate", 3),
                                                                               _e ("encode-for-uri", 1),
                                                                               _e ("iri-to-uri", 1),
                                                                               _e ("escape-html-uri", 1),
                                                                               _e ("contains", 2, 3),
                                                                               _e ("starts-with", 2, 3),
                                                                               _e ("ends-with", 2, 3),
                                                                               _e ("substring-before", 2, 3),
                                                                               _e ("substring-after", 2, 3),
                                                                               _e ("matches", 2, 3),
                                                                               _e ("replace", 3, 4),
                                                                               _e ("tokenize", 2, 3),
                                                                               _e ("resolve-uri", 1, 2),
                                                                               _e ("true", 0),
                                                                               _e ("false", 0),
                                                                               _e ("not", 1),
                                                                               _e ("boolean", 1),
                                                                               _e ("years-from-duration", 1),
                                                                               _e ("months-from-duration", 1),
                                                                               _e ("days-from-duration", 1),
                                                                               _e ("hours-from-duration", 1),
                                                                               _e ("minutes-from-duration", 1),
                                                                               _e ("seconds-from-duration", 1),
                                                                               _e ("year-from-dateTime", 1),
                                                                               _e ("month-from-dateTime", 1),
                                                                               _e ("day-from-dateTime", 1),
                                                                               _e ("hours-from-dateTime", 1),
                                                                               _e ("minutes-from-dateTime", 1),
                                                                               _e ("seconds-from-dateTime", 1),
                                                                               _e ("timezone-from-dateTime", 1),
                                                                               _e ("year-from-date", 1),
                                                                               _e ("month-from-date", 1),
                                                                               _e ("day-from-date", 1),
                                                                               _e ("timezone-from-date", 1),
                                                                               _e ("hours-from-time", 1),
                                                                               _e ("minutes-from-time", 1),
                                                                               _e ("seconds-from-time", 1),
                                                                               _e ("timezone-from-time", 1),
                                                                               _e ("adjust-dateTime-to-timezone", 1, 2),
                                                                               _e ("adjust-date-to-timezone", 1, 2),
                                                                               _e ("adjust-time-to-timezone", 1, 2),
                                                                               _e ("dateTime", 2),
                                                                               _e ("resolve-QName", 2),
                                                                               _e ("QName", 2),
                                                                               _e ("prefix-from-QName", 1),
                                                                               _e ("local-name-from-QName", 1),
                                                                               _e ("namespace-uri-from-QName", 1),
                                                                               _e ("namespace-uri-for-prefix", 2),
                                                                               _e ("in-scope-prefixes", 1),
                                                                               _e ("name", 0, 1),
                                                                               _e ("local-name", 0, 1),
                                                                               _e ("namespace-uri", 0, 1),
                                                                               _e ("number", 0, 1),
                                                                               _e ("lang", 1, 2),
                                                                               _e ("root", 0, 1),
                                                                               _e ("index-of", 2, 3),
                                                                               _e ("remove", 2),
                                                                               _e ("insert-before", 3),
                                                                               _e ("reverse", 1),
                                                                               _e ("subsequence", 2, 3),
                                                                               _e ("unordered", 1),
                                                                               _e ("distinct-values", 1, 2),
                                                                               _e ("empty", 1),
                                                                               _e ("exists", 1),
                                                                               _e ("zero-or-one", 1),
                                                                               _e ("one-or-more", 1),
                                                                               _e ("exactly-one", 1),
                                                                               _e ("deep-equal", 2, 3),
                                                                               _e ("count", 1),
                                                                               _e ("avg", 1),
                                                                               _e ("max", 1, 2),
                                                                               _e ("min", 1, 2),
                                                                               _e ("sum", 1, 2),
                                                                               _e ("id", 1, 2),
                                                                               _e ("idref", 1, 2),
                                                                               _e ("element-with-id", 1, 2),
                                                                               _e ("doc", 1),
                                                                               _e ("doc-available", 1),
                                                                               _e ("collection", 0, 1),
                                                                               _e ("position", 0),
                                                                               _e ("last", 0),
                                                                               _e ("current-dateTime", 0),
                                                                               _e ("current-date", 0),
                                                                               _e ("current-time", 0),
                                                                               _e ("implicit-timezone", 0),
                                                                               _e ("default-collation", 0),
                                                                               _e ("static-base-uri", 0),
                                                                               // XSLT 2.0 section 16 and 18
                                                                               _e ("current", 0),
                                                                               _e ("document", 1, 2),
                                                                               _e ("key", 2, 3),
                                                                               _e ("format-number", 2, 3),
                                                                               _e ("format-dateTime", 2, 5),
                                                                               _e ("format-date", 2, 5),
                                                                               _e ("format-time", 2, 5),
                                                                               _e ("unparsed-text", 1, 2),
                                                                               _e ("unparsed-text-available", 1, 2),
                                                                               _e ("system-property", 1),
                                                                               _e ("element-available", 1),
                                                                               _e ("function-available", 1, 2),
                                                                               _e ("type-available", 1),
                                                                               _e ("generate-id", 0, 1),
                                                                               _e ("current-group", 0),
                                                                               _e ("current-grouping-key", 0),
                                                                               _e ("regex-group", 1),
                                                                               _e ("unparsed-entity-uri", 1),
                                                                               _e ("unparsed-entity-public-id", 1));

  @PresentForCodeCoverage
  private static final XPath20Functions INSTANCE = new XPath20Functions ();

  private XPath20Functions ()
  {}

  @NonNull
  private static Entry <String, Set <Integer>> _e (@NonNull final String sLocalName, final int... aArities)
  {
    final Integer [] aBoxed = new Integer [aArities.length];
    for (int i = 0; i < aArities.length; ++i)
      aBoxed[i] = Integer.valueOf (aArities[i]);
    return Map.entry (sLocalName, Set.of (aBoxed));
  }

  /**
   * @param aName
   *        The resolved function name.
   * @param nArity
   *        The number of arguments.
   * @return <code>false</code> if the call is not possible in XPath 2.0 (with the XSLT 2.0
   *         functions): a function of the <code>fn</code> namespace that F&amp;O 1.0 and XSLT 2.0
   *         do not define with this arity, or any function of the <code>math</code>,
   *         <code>map</code> or <code>array</code> namespace; <code>true</code> for anything else.
   */
  static boolean isAllowed (@NonNull final XdmQName aName, final int nArity)
  {
    final String sNamespaceUri = aName.namespaceUri ();
    if (XdmConstants.NS_FN.equals (sNamespaceUri))
    {
      final String sLocalName = aName.localName ();
      // fn:concat is variadic
      if (sLocalName.equals ("concat"))
        return nArity >= 2;
      final Set <Integer> aArities = FN_ARITIES.get (sLocalName);
      return aArities != null && aArities.contains (Integer.valueOf (nArity));
    }
    return !FunctionLibrary.NS_MATH.equals (sNamespaceUri) &&
           !FunctionLibrary.NS_MAP.equals (sNamespaceUri) &&
           !FunctionLibrary.NS_ARRAY.equals (sNamespaceUri);
  }
}
