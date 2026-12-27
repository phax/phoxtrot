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

import org.jspecify.annotations.NonNull;
import org.junit.Test;

/**
 * Decimal values that are the same xs:double, sorted, merged, grouped and looked up by value (go-xslt issue 63).
 * {@link #testDecimalKeysCompareByValue()} is a port of go-xslt's
 * <code>internal/xslt/decimal_order_test.go</code> (commit 8d50501, Apache 2.0); the other tests cover numbers of
 * mixed kinds in one sort key (XSLT 3.0 section 13.1.2: all values compared as the most specific type they can all be
 * promoted to) and in xsl:key (section 20.2.2: equal under eq).
 *
 * @author Philip Helger
 */
public final class DecimalOrderSpecTest
{
  // Of the four numbers a to d the first three are one double; b < a = c < d
  private static final String SRC = "<r><i id=\"a\">563.7857142857143</i><i id=\"b\">563.7857142857142857</i><i id=\"c\">563.7857142857143</i><i id=\"d\">563.8</i></r>";

  // Numbers of several kinds (attribute t), some equal under eq to numbers of another kind
  private static final String MIXED = "<r><i id=\"a\" t=\"dec\">563.7857142857143</i><i id=\"b\" t=\"dec\">563.7857142857142857</i>" +
                                      "<i id=\"c\" t=\"dbl\">563.7857142857143</i><i id=\"f\" t=\"flt\">0.1</i>" +
                                      "<i id=\"g\" t=\"dec\">0.1</i><i id=\"h\" t=\"dbl\">0.1</i>" +
                                      "<i id=\"j\" t=\"int\">9007199254740993</i><i id=\"k\" t=\"int\">9007199254740992</i></r>";

  private static final String TYPED = "if (@t = 'dbl') then xs:double(.) else if (@t = 'flt') then xs:float(.) else if (@t = 'int') then xs:integer(.) else xs:decimal(.)";

  @NonNull
  private static String _sorted (@NonNull final String sSort)
  {
    return "<xsl:template match=\"/\"><xsl:for-each select=\"reverse(r/i)\">" + sSort + "<xsl:value-of select=\"@id\"/></xsl:for-each></xsl:template>";
  }

  @NonNull
  private static String _merge (@NonNull final String sKey)
  {
    return "<xsl:template match=\"/\"><xsl:merge><xsl:merge-source select=\"r/i[@id = ('b', 'a', 'd')]\" sort-before-merge=\"yes\">" +
           sKey +
           "</xsl:merge-source><xsl:merge-source select=\"r/i[@id = 'c']\">" +
           sKey +
           "</xsl:merge-source><xsl:merge-action>[<xsl:value-of select=\"current-merge-group()/@id\"/>]</xsl:merge-action></xsl:merge></xsl:template>";
  }

  @NonNull
  private static String _key (@NonNull final String sSearch)
  {
    return "<xsl:key name=\"k\" match=\"i\" use=\"" +
           TYPED +
           "\"/><xsl:template match=\"/\"><xsl:value-of select=\"key('k', " +
           sSearch +
           ")/@id\"/></xsl:template>";
  }

  @NonNull
  private static String _compositeKey (@NonNull final String sSearch)
  {
    return "<xsl:key name=\"k\" match=\"i\" composite=\"yes\" use=\"'x', " +
           TYPED +
           "\"/><xsl:template match=\"/\"><xsl:value-of select=\"key('k', ('x', " +
           sSearch +
           "))/@id\"/></xsl:template>";
  }

  /**
   * Port of go-xslt's TestDecimalKeysCompareByValue: decimals that are the same double are sorted, merged, grouped and
   * looked up by value. XSLT 3.0 section 13.1.2: keys given no data-type compare by the lt operator, as xs:double when
   * one of them is; data-type="number" converts them all. Sections 14.3, 15.6 and 20.2: grouping, merge and xsl:key
   * values compare by eq.
   */
  @Test
  public void testDecimalKeysCompareByValue ()
  {
    specRunAll (ok ("decimal", _sorted ("<xsl:sort select=\"xs:decimal(.)\"/>"), SRC, "bcad"),
                ok ("decimal descending", _sorted ("<xsl:sort select=\"xs:decimal(.)\" order=\"descending\"/>"), SRC, "dcab"),
                ok ("decimal then id", _sorted ("<xsl:sort select=\"xs:decimal(.)\"/><xsl:sort select=\"@id\"/>"), SRC, "bacd"),
                ok ("an empty key first", _sorted ("<xsl:sort select=\"xs:decimal(.[. != '563.8'])\"/>"), SRC, "dbca"),
                ok ("integers",
                    "<xsl:template match=\"/\"><xsl:for-each select=\"r/i\"><xsl:sort select=\"xs:integer(.)\"/><xsl:value-of select=\"@id\"/></xsl:for-each></xsl:template>",
                    "<r><i id=\"a\">9007199254740993</i><i id=\"b\">9007199254740992</i></r>",
                    "ba"),
                // As doubles: a, b and c are equal and stay in the order they came in
                ok ("data-type number", _sorted ("<xsl:sort select=\"xs:decimal(.)\" data-type=\"number\"/>"), SRC, "cbad"),
                ok ("a double among them",
                    _sorted ("<xsl:sort select=\"if (@id = 'd') then xs:double(.) else xs:decimal(.)\"/>"),
                    SRC,
                    "cbad"),
                ok ("merge", _merge ("<xsl:merge-key select=\"xs:decimal(.)\"/>"), SRC, "[b][a c][d]"),
                ok ("merge as numbers", _merge ("<xsl:merge-key select=\"xs:decimal(.)\" data-type=\"number\"/>"), SRC, "[a b c][d]"),
                ok ("group-by",
                    "<xsl:template match=\"/\"><xsl:for-each-group select=\"r/i\" group-by=\"xs:decimal(.)\">[<xsl:value-of select=\"current-group()/@id\"/>]</xsl:for-each-group></xsl:template>",
                    SRC,
                    "[a c][b][d]"),
                ok ("group-by a quotient",
                    "<xsl:template match=\"/\"><xsl:for-each-group select=\"1 div 3, 0.333333333333333333\" group-by=\".\"><xsl:value-of select=\"count(current-group())\"/></xsl:for-each-group></xsl:template>",
                    "<r/>",
                    "2"),
                ok ("key",
                    "<xsl:key name=\"k\" match=\"i\" use=\"xs:decimal(.)\"/><xsl:template match=\"/\"><xsl:value-of select=\"key('k', 563.7857142857143)/@id\"/></xsl:template>",
                    SRC,
                    "a c"),
                // PEPPOL-EN16931-R120: a quotient with the slack against its limit
                ok ("slack",
                    "<xsl:function name=\"u:slack\" xmlns:u=\"urn:u\" as=\"xs:boolean\"><xsl:param name=\"exp\" as=\"xs:decimal\"/><xsl:param name=\"val\" as=\"xs:decimal\"/><xsl:param name=\"slack\" as=\"xs:decimal\"/><xsl:value-of select=\"xs:decimal($exp + $slack) &gt;= $val and xs:decimal($exp - $slack) &lt;= $val\"/></xsl:function><xsl:template match=\"/\"><xsl:value-of xmlns:u=\"urn:u\" select=\"u:slack(7893 div 14, 563.7657142857142857, 0.02)\"/></xsl:template>",
                    "<r/>",
                    "false"));
  }

  /**
   * XSLT 3.0 section 13.1.2: with an xs:double (or, without one, an xs:float) among the values of a sort key, all
   * values are compared as that type, also two decimals with each other; in xsl:sort, xsl:perform-sort, the sorted
   * groups of xsl:for-each-group and xsl:merge, whose merge keys are sort keys over all inputs (section 15).
   */
  @Test
  public void testMixedNumericSortKeys ()
  {
    specRunAll (ok ("a float among them",
                    _sorted ("<xsl:sort select=\"if (@id = 'd') then xs:float(.) else xs:decimal(.)\"/>"),
                    SRC,
                    "cbad"),
                ok ("a double among them descending",
                    _sorted ("<xsl:sort select=\"if (@id = 'd') then xs:double(.) else xs:decimal(.)\" order=\"descending\"/>"),
                    SRC,
                    "dcba"),
                ok ("perform-sort with a double",
                    "<xsl:template match=\"/\"><xsl:perform-sort select=\"(563.7857142857143, 563.7857142857142857, 1e0)\"><xsl:sort select=\".\"/></xsl:perform-sort></xsl:template>",
                    "<r/>",
                    "1 563.7857142857143 563.7857142857142857"),
                ok ("perform-sort of decimals only",
                    "<xsl:template match=\"/\"><xsl:perform-sort select=\"(563.7857142857143, 563.7857142857142857, 1)\"><xsl:sort select=\".\"/></xsl:perform-sort></xsl:template>",
                    "<r/>",
                    "1 563.7857142857142857 563.7857142857143"),
                ok ("sorted groups with a double",
                    "<xsl:template match=\"/\"><xsl:for-each-group select=\"reverse(r/i)\" group-by=\"@id\"><xsl:sort select=\"if (@id = 'd') then xs:double(.) else xs:decimal(.)\"/><xsl:value-of select=\"@id\"/></xsl:for-each-group></xsl:template>",
                    SRC,
                    "cbad"),
                ok ("merge with a double among them",
                    _merge ("<xsl:merge-key select=\"if (@id = 'd') then xs:double(.) else xs:decimal(.)\"/>"),
                    SRC,
                    "[a b c][d]"),
                ok ("merge key values stay decimals",
                    "<xsl:template match=\"/\"><xsl:merge><xsl:merge-source select=\"r/i\" sort-before-merge=\"yes\"><xsl:merge-key select=\"if (@id = 'd') then xs:double(.) else xs:decimal(.)\"/></xsl:merge-source><xsl:merge-action>[<xsl:value-of select=\"current-merge-key() instance of xs:decimal\"/>]</xsl:merge-action></xsl:merge></xsl:template>",
                    SRC,
                    "[true][false]"));
  }

  /**
   * XSLT 3.0 section 20.2.2: a node is found if one of its key values is equal to the searched value under eq, with
   * numbers of different kinds promoted pair by pair (a decimal to the double or float it is compared with); decimals
   * and integers compare by their exact values. The same for composite keys, atom by atom.
   */
  @Test
  public void testMixedNumericKeys ()
  {
    specRunAll (ok ("decimal finds the equal decimal and double", _key ("563.7857142857143"), MIXED, "a c"),
                ok ("other decimal finds itself and the double", _key ("563.7857142857142857"), MIXED, "b c"),
                ok ("double finds both decimals", _key ("xs:double('563.7857142857143')"), MIXED, "a b c"),
                ok ("float finds the decimal", _key ("xs:float('0.1')"), MIXED, "f g"),
                ok ("decimal finds float and double", _key ("0.1"), MIXED, "f g h"),
                ok ("double finds the decimal", _key ("xs:double('0.1')"), MIXED, "g h"),
                ok ("integer by exact value", _key ("9007199254740993"), MIXED, "j"),
                ok ("integer as double finds both", _key ("xs:double('9007199254740992')"), MIXED, "j k"),
                ok ("several values", _key ("(563.7857142857143, 0.1)"), MIXED, "a c f g h"),
                ok ("NaN finds nothing", _key ("xs:double('NaN')"), MIXED, ""),
                ok ("composite decimal", _compositeKey ("563.7857142857143"), MIXED, "a c"),
                ok ("composite double", _compositeKey ("xs:double('563.7857142857143')"), MIXED, "a b c"),
                ok ("composite float", _compositeKey ("xs:float('0.1')"), MIXED, "f g"),
                ok ("composite decimal against float", _compositeKey ("0.1"), MIXED, "f g h"),
                ok ("composite integer", _compositeKey ("9007199254740993"), MIXED, "j"));
  }
}
