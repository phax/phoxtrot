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
 */package com.helger.phoxtrot.xslt.spec;

import static com.helger.phoxtrot.xslt.spec.XsltSpecTestHelper.ok;
import static com.helger.phoxtrot.xslt.spec.XsltSpecTestHelper.specRunAll;

import org.junit.Test;

/**
 * A function declared new-each-time="no" is deterministic (XSLT 3.0 section 10.3.7): two calls
 * whose arguments are identical (F&amp;O 3.1 section 1.7.4) return the same nodes, whatever the
 * arguments are, maps and arrays included. Port of go-xslt
 * <code>internal/xslt/covcore_deterministic_test.go</code> (<code>TestCoreDeterministicFunction</code>).
 *
 * @author Philip Helger
 */
public final class DeterministicFunctionSpecTest
{
  private static final String SRC = "<r xmlns:p=\"urn:p\" a=\"1\"><b/><b/></r>";

  private static String _same (final String sX, final String sY)
  {
    return "<xsl:function name=\"f:x\" new-each-time=\"no\"><xsl:param name=\"a\"/><e/></xsl:function>" +
           "<xsl:template match=\"/\"><xsl:value-of select=\"f:x(" +
           sX +
           ") is f:x(" +
           sY +
           ")\"/></xsl:template>";
  }

  @Test
  public void testIdenticalArguments ()
  {
    specRunAll (
                ok ("1 and 1", _same ("1", "1"), SRC, "true"),
                ok ("1 and 2", _same ("1", "2"), SRC, "false"),
                ok ("1 and 1.0", _same ("1", "1.0"), SRC, "false"),
                ok ("'1' and xs:untypedAtomic('1')", _same ("'1'", "xs:untypedAtomic('1')"), SRC, "false"),
                ok ("() and ()", _same ("()", "()"), SRC, "true"),
                ok ("(1, 2) and (1, 2)", _same ("(1, 2)", "(1, 2)"), SRC, "true"),
                ok ("(1, 2) and (2, 1)", _same ("(1, 2)", "(2, 1)"), SRC, "false"),
                ok ("('a', 'b') and 'a b'", _same ("('a', 'b')", "'a b'"), SRC, "false"),
                ok ("xs:QName('xs:a') and xs:QName('xs:a')", _same ("xs:QName('xs:a')", "xs:QName('xs:a')"), SRC, "true"),
                ok ("xs:QName('xs:a') and xs:QName('fn:a')", _same ("xs:QName('xs:a')", "xs:QName('fn:a')"), SRC, "false"),
                ok ("/r and /r", _same ("/r", "/r"), SRC, "true"),
                ok ("/r/b[1] and /r/b[2]", _same ("/r/b[1]", "/r/b[2]"), SRC, "false"),
                ok ("/r/@a and /r/@a", _same ("/r/@a", "/r/@a"), SRC, "true"),
                ok ("/r/namespace::p and /r/namespace::p", _same ("/r/namespace::p", "/r/namespace::p"), SRC, "true"),
                ok ("/r/namespace::p and /r/namespace::xml", _same ("/r/namespace::p", "/r/namespace::xml"), SRC, "false"),
                ok ("/r/namespace::p and /r/b[1]/namespace::p", _same ("/r/namespace::p", "/r/b[1]/namespace::p"), SRC, "false"),
                ok ("[1, (2, 3)] and [1, (2, 3)]", _same ("[1, (2, 3)]", "[1, (2, 3)]"), SRC, "true"),
                ok ("[1, (2, 3)] and [(1, 2), 3]", _same ("[1, (2, 3)]", "[(1, 2), 3]"), SRC, "false"),
                ok ("[] and ()", _same ("[]", "()"), SRC, "false"),
                ok ("map{'a': 1, 'b': /r} and map{'b': /r, 'a': 1}", _same ("map{'a': 1, 'b': /r}", "map{'b': /r, 'a': 1}"), SRC, "true"),
                ok ("map{'a': 1} and map{'a': 2}", _same ("map{'a': 1}", "map{'a': 2}"), SRC, "false"),
                ok ("map{'a': 1} and map{'b': 1}", _same ("map{'a': 1}", "map{'b': 1}"), SRC, "false"),
                ok ("map{'a': [/r/b[1]]} and map{'a': [/r/b[2]]}", _same ("map{'a': [/r/b[1]]}", "map{'a': [/r/b[2]]}"), SRC, "false"));
  }

  @Test
  public void testCacheAndFunctionItems ()
  {
    specRunAll (
                // A cache alone is a hint; the result is the same value
                ok ("cached",
                    "<xsl:function name=\"f:x\" cache=\"yes\"><xsl:param name=\"a\"/>" +
                              "<xsl:sequence select=\"count($a), $a instance of map(*)\"/></xsl:function>" +
                              "<xsl:template match=\"/\"><xsl:value-of select=\"for $i in 1 to 2 return " +
                              "(f:x(/r), f:x(map{'a': 1}), f:x([1]), f:x(true#0), f:x([true#0]))\"/></xsl:template>",
                    SRC,
                    "1 false 1 true 1 false 1 false 1 false 1 false 1 true 1 false 1 false 1 false"),
                // Functions in the arguments: each call is evaluated
                ok ("a map and an array with functions",
                    "<xsl:function name=\"f:x\" new-each-time=\"no\"><xsl:param name=\"a\"/>" +
                                                         "<xsl:sequence select=\"$a?1(2)\"/></xsl:function>" +
                                                         "<xsl:template match=\"/\"><xsl:value-of select=\"f:x([function($n) { $n + 1 }]), " +
                                                         "f:x([function($n) { $n + 2 }]), f:x(map{1: function($n) { $n + 3 }})\"/></xsl:template>",
                    SRC,
                    "3 4 5"),
                // The items of a loop are values, not nodes
                ok ("items of a loop",
                    "<xsl:function name=\"f:x\" new-each-time=\"no\"><xsl:param name=\"a\"/>" +
                                       "<xsl:sequence select=\"$a + 1\"/></xsl:function>" +
                                       "<xsl:template match=\"/\"><xsl:for-each select=\"1, 2, 1\"><xsl:value-of select=\"f:x(.)\"/></xsl:for-each></xsl:template>",
                    SRC,
                    "232"));
  }
}
