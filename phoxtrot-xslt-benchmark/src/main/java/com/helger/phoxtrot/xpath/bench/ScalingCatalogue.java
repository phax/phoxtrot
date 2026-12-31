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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.function.IntFunction;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.ReturnsMutableCopy;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsSet;

/**
 * The cases of the scaling probe ({@link MainScaling}), grouped by the sections of XPath 3.1 and
 * F&amp;O 3.1, followed by the XSLT 3.0 cases of {@link XsltScalingCatalogue}. Each case states its
 * expected result as a function of the size, computed in Java,
 * so that no case measures an error or a shortcut that gives a wrong answer.
 *
 * @author Philip Helger
 */
@Immutable
public final class ScalingCatalogue
{
  private static final String HTML_CI = "http://www.w3.org/2005/xpath-functions/collation/html-ascii-case-insensitive";

  private ScalingCatalogue ()
  {}

  @NonNull
  private static String _str (final long n)
  {
    return Long.toString (n);
  }

  /** @return 1 + 2 + ... + n */
  private static long _sumTo (final long n)
  {
    return n * (n + 1) / 2;
  }

  /** @return The number of digits of all numbers 1..n together */
  private static long _digits (final int n)
  {
    long ret = 0;
    for (int i = 1; i <= n; ++i)
      ret += Integer.toString (i).length ();
    return ret;
  }

  @NonNull
  private static String _decimal (@NonNull final BigDecimal aValue)
  {
    final BigDecimal aStripped = aValue.stripTrailingZeros ();
    return (aStripped.signum () == 0 ? BigDecimal.ZERO : aStripped).toPlainString ();
  }

  /**
   * @return The canonical lexical form of an integer as xs:double: plain up to 999999, with an
   *         exponent from 1000000 on (1.0E6, 1.024E6).
   */
  @NonNull
  private static String _doubleLexical (final long n)
  {
    if (n < 1_000_000)
      return Long.toString (n);
    final int nExp = Long.toString (n).length () - 1;
    String sMantissa = BigDecimal.valueOf (n).movePointLeft (nExp).stripTrailingZeros ().toPlainString ();
    if (sMantissa.indexOf ('.') < 0)
      sMantissa += ".0";
    return sMantissa + "E" + nExp;
  }

  /** @return The smallest value of i * 7919 mod 1000003 for i in 1..n */
  private static long _pseudoRandomMin (final int n)
  {
    long ret = Long.MAX_VALUE;
    for (long i = 1; i <= n; ++i)
      ret = Math.min (ret, i * 7919 % 1_000_003);
    return ret;
  }

  /** @return The number of strings of 1..n that are less than "5" */
  private static long _stringsBelow5 (final int n)
  {
    long ret = 0;
    for (int i = 1; i <= n; ++i)
      if (Integer.toString (i).compareTo ("5") < 0)
        ret++;
    return ret;
  }

  @NonNull
  private static String _stringMax (final int n)
  {
    String ret = "1";
    for (int i = 2; i <= n; ++i)
    {
      final String s = Integer.toString (i);
      if (s.compareTo (ret) > 0)
        ret = s;
    }
    return ret;
  }

  @NonNull
  private static String _stringMin (final int n)
  {
    String ret = "1";
    for (int i = 2; i <= n; ++i)
    {
      final String s = Integer.toString (i);
      if (s.compareTo (ret) < 0)
        ret = s;
    }
    return ret;
  }

  private static long _count (@NonNull final String s, @NonNull final String sPart)
  {
    long ret = 0;
    int nIdx = s.indexOf (sPart);
    while (nIdx >= 0)
    {
      ret++;
      nIdx = s.indexOf (sPart, nIdx + sPart.length ());
    }
    return ret;
  }

  private static void _add (@NonNull final ICommonsList <ScalingCase> aList,
                            @NonNull final String sID,
                            @NonNull final String sSection,
                            @NonNull final EScalingInput eInput,
                            @NonNull final IntFunction <String> aExpression,
                            @NonNull final IntFunction <String> aExpected,
                            final int nExponent,
                            final int nStart,
                            final int nMax)
  {
    aList.add (new ScalingCase (sID,
                                sSection,
                                eInput,
                                aExpression,
                                aExpected,
                                nExponent,
                                nStart > 0 ? nStart : eInput.getStartSize (),
                                nMax > 0 ? nMax : eInput.getMaxSize (),
                                EScalingLanguage.XPATH));
  }

  /** A linear case with the default sizes of its input. */
  private static void _add (@NonNull final ICommonsList <ScalingCase> aList,
                            @NonNull final String sID,
                            @NonNull final String sSection,
                            @NonNull final EScalingInput eInput,
                            @NonNull final String sExpression,
                            @NonNull final IntFunction <String> aExpected)
  {
    _add (aList, sID, sSection, eInput, n -> sExpression, aExpected, 1, 0, 0);
  }

  private static void _addCalibration (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    _add (aList, "calibration/linear", "-", N, "count((1 to $n) ! (. * 2))", n -> _str (n));
    _add (aList,
          "calibration/quadratic",
          "-",
          N,
          n -> "count(for $i in 1 to $n, $j in 1 to $n return 1)",
          n -> _str ((long) n * n),
          2,
          0,
          0);
  }

  private static void _addPrimaryAndPostfix (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    _add (aList, "primary/static-call", "XP 3.1.5", N, "sum((1 to $n) ! abs(-.))", n -> _str (_sumTo (n)));
    _add (aList, "primary/named-function-ref", "XP 3.1.6", N, "sum(for-each(1 to $n, abs#1))", n -> _str (_sumTo (n)));
    _add (aList,
          "primary/inline-function",
          "XP 3.1.7",
          N,
          "sum(for-each(1 to $n, function($x) { $x * 2 }))",
          n -> _str (2 * _sumTo (n)));
    _add (aList,
          "primary/partial-application",
          "XP 3.1.5.1",
          N,
          "let $add := function($a, $b) { $a + $b } return sum(for-each(1 to $n, $add(?, 1)))",
          n -> _str (_sumTo (n) + n));
    _add (aList, "primary/context-item", "XP 3.1.4", N, "sum((1 to $n) ! (. + .))", n -> _str (2 * _sumTo (n)));
    _add (aList, "primary/variable", "XP 3.1.2", N, "let $v := 3 return sum((1 to $n) ! ($v * .))", n -> _str (3 * _sumTo (n)));

    _add (aList, "postfix/filter-value", "XP 3.2.1", N, "sum((1 to $n)[. mod 2 = 0])", n -> {
      final long m = n / 2;
      return _str (m * (m + 1));
    });
    _add (aList, "postfix/filter-position", "XP 3.2.1", N, "(1 to $n)[$n idiv 2]", n -> _str (n / 2));
    _add (aList, "postfix/filter-last", "XP 3.2.1", N, "(1 to $n)[last()]", n -> _str (n));
    _add (aList,
          "postfix/filter-chained",
          "XP 3.2.1",
          N,
          "count((1 to $n)[position() > 1][position() > 1][. mod 2 = 1])",
          n -> _str ((n - 1) / 2));
    _add (aList,
          "postfix/filter-repeated-on-variable",
          "XP 3.2.1",
          N,
          "let $s := (1 to $n) ! string(.) return count((1 to 50) ! $s[. = '7'])",
          n -> "50");
    _add (aList,
          "postfix/dynamic-call",
          "XP 3.2.2",
          N,
          "let $f := function($x) { $x } return sum((1 to $n) ! $f(.))",
          n -> _str (_sumTo (n)));
    _add (aList,
          "postfix/array-lookup",
          "XP 3.11.3.1",
          N,
          "let $a := array { 1 to $n } return sum((1 to $n) ! $a(.))",
          n -> _str (_sumTo (n)));
    _add (aList, "postfix/array-lookup-wildcard", "XP 3.11.3.1", N, "sum(array { 1 to $n }?*)", n -> _str (_sumTo (n)));
    _add (aList,
          "postfix/map-lookup",
          "XP 3.11.3.1",
          N,
          "let $m := map:merge((1 to $n) ! map { .: . }) return sum((1 to $n) ! $m(.))",
          n -> _str (_sumTo (n)));
    _add (aList,
          "postfix/unary-lookup",
          "XP 3.11.3.2",
          N,
          "sum(map:merge((1 to $n) ! map { .: . }) ! (for $k in 1 to $n return ?($k)))",
          n -> _str (_sumTo (n)));
    _add (aList,
          "postfix/lookup-array-of-maps",
          "XP 3.11.3.1",
          N,
          "sum(array { (1 to $n) ! map { 'v': . } }?*?v)",
          n -> _str (_sumTo (n)));
  }

  private static void _addFlatPaths (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput F = EScalingInput.FLAT;
    _add (aList, "path/child", "XP 3.3.2", F, "count(/doc/item/val)", n -> _str (n));
    _add (aList, "path/descendant", "XP 3.3.2", F, "count(//val)", n -> _str (n));
    _add (aList, "path/text", "XP 3.3.2", F, "count(//item/name/text())", n -> _str (n));
    _add (aList, "path/attribute", "XP 3.3.2", F, "xs:integer(sum(//item/@n))", n -> _str (_sumTo (n)));
    _add (aList, "path/all-attributes", "XP 3.3.2", F, "count(//item/@*)", n -> _str (3L * n));
    _add (aList, "path/parent", "XP 3.3.2", F, "count(//name/..)", n -> _str (n));
    _add (aList, "path/ancestor", "XP 3.3.2", F, "count(//val/ancestor::*)", n -> _str (n + 1L));
    _add (aList, "path/ancestor-or-self", "XP 3.3.2", F, "count(//val/ancestor-or-self::node())", n -> _str (2L * n + 2));
    _add (aList, "path/following-sibling", "XP 3.3.2", F, "count(/doc/item[1]/following-sibling::item)", n -> _str (n - 1L));
    _add (aList,
          "path/preceding-sibling",
          "XP 3.3.2",
          F,
          "count(/doc/item[last()]/preceding-sibling::item)",
          n -> _str (n - 1L));
    _add (aList, "path/following", "XP 3.3.2", F, "count(/doc/item[1]/following::val)", n -> _str (n - 1L));
    _add (aList, "path/preceding", "XP 3.3.2", F, "count(/doc/item[last()]/preceding::val)", n -> _str (n - 1L));
    _add (aList, "path/self", "XP 3.3.2", F, "count(//*/self::item)", n -> _str (n));
    _add (aList,
          "path/descendant-or-self",
          "XP 3.3.2",
          F,
          "count(/descendant-or-self::node())",
          n -> _str (2L + 5L * n + n / 10));
    _add (aList, "path/namespace", "XP 3.3.2", F, "count(//item/namespace::*)", n -> _str (2L * n));
    _add (aList, "path/comment", "XP 3.3.2", F, "count(//comment())", n -> _str (n / 10));
    _add (aList, "path/absent-names", "XP 3.3.2", F, "count(//absent) + count(/doc/item/absent)", n -> "0");
    _add (aList, "path/positional-step", "XP 3.3.3", F, "string(/doc/item[$n idiv 2]/@n)", n -> _str (n / 2));
    _add (aList, "path/last-step", "XP 3.3.3", F, "string(/doc/item[last()]/@n)", n -> _str (n));
    _add (aList,
          "path/next-sibling-per-node",
          "XP 3.3.2",
          F,
          "count(//item[following-sibling::item[1]/@cat = 'A'])",
          n -> _str (n / 3));
    _add (aList,
          "path/previous-sibling-per-node",
          "XP 3.3.2",
          F,
          "count(//item[preceding-sibling::item[1]/@cat = 'A'])",
          n -> _str ((n - 1) / 3));
    _add (aList, "path/last-sibling-per-node", "XP 3.3.2", F, "count(//item[not(following-sibling::item)])", n -> "1");
    _add (aList, "path/first-preceding-per-node", "XP 3.3.2", F, "count(//item[not(preceding::item)])", n -> "1");
    _add (aList,
          "path/following-named-per-node",
          "XP 3.3.2",
          F,
          "count(//item[following::item[@cat = 'A']])",
          n -> _str (3L * (n / 3) - 1));
    _add (aList,
          "path/sibling-count-per-node",
          "XP 3.3.2",
          F,
          n -> "count(//item[count(preceding-sibling::item) mod 2 = 0])",
          n -> _str ((n + 1) / 2),
          2,
          0,
          0);
    _add (aList, "path/predicate-attribute", "XP 3.3.3", F, "count(//item[@cat = 'A']/name)", n -> _str (n / 3));
    _add (aList, "path/predicate-variable", "XP 3.3.3", F, "string(//item[@n = $n]/name)", n -> "N" + n);
    _add (aList, "path/predicate-numeric", "XP 3.3.3", F, "count(//item[val > $n div 2])", n -> _str (n - n / 2));
    _add (aList, "path/predicate-absolute-path", "XP 3.3.3", F, "count(//item[. is (//item)[1]])", n -> "1");
    _add (aList, "path/predicate-node-order", "XP 3.7.3", F, "count(//item[. << (//item)[last()]])", n -> _str (n - 1L));
    _add (aList,
          "path/predicate-general-absolute",
          "XP 3.7.2",
          F,
          "count(//item[name = //val])",
          n -> "0");
    _add (aList,
          "path/predicate-general-variable",
          "XP 3.7.2",
          F,
          "let $vals := //val return count(//item[@n = $vals])",
          n -> _str (n));
    _add (aList, "path/untyped-compare", "XP 3.7.2", F, "count(//val[. = 5])", n -> "1");
    _add (aList, "path/from-reversed", "XP 3.3.1.1", F, "count(reverse(//item)/name)", n -> _str (n));
    _add (aList, "path/parent-dedup", "XP 3.3.1.1", F, "count((//val, //name)/..)", n -> _str (n));
    _add (aList, "path/union", "XP 3.4.2", F, "count(//name | //val)", n -> _str (2L * n));
    _add (aList, "path/intersect", "XP 3.4.2", F, "count(//item intersect //item[@cat = 'A'])", n -> _str (n / 3));
    _add (aList, "path/except", "XP 3.4.2", F, "count(//item except //item[@cat = 'A'])", n -> _str (n - n / 3));
    _add (aList, "path/treat", "XP 3.14.5", F, "count(//item treat as element(item)+)", n -> _str (n));
    _add (aList, "path/instance-of", "XP 3.14.1", F, "//item instance of element(item)+", n -> "true");
    _add (aList, "path/quantified", "XP 3.12", F, "some $i in //item satisfies $i/@n = $n", n -> "true");
    _add (aList, "path/sort-nodes", "FO 14.4.4", F, "string(sort(//item, (), function($i) { -xs:integer($i/@n) })[1]/@n)", n -> _str (n));
    _add (aList, "path/distinct-attribute-values", "FO 14.2.1", F, "count(distinct-values(//item/@cat))", n -> _str (Math.min (3, n)));
    _add (aList, "path/untyped-max", "FO 14.4.3", F, "xs:integer(max(//val))", n -> _str (n));
    _add (aList, "path/untyped-avg", "FO 14.4.2", F, "xs:integer(avg(//val) * 2)", n -> _str (n + 1L));

    _add (aList, "node/fn-id", "FO 14.5.2", F, "count(id((1 to $n) ! ('i' || .)))", n -> _str (n));
    _add (aList, "node/fn-idref", "FO 14.5.3", F, "count(idref((1 to $n) ! ('i' || .)))", n -> "0");
    _add (aList, "node/fn-lang", "FO 14.5.4", F, "count(//item[lang('en')])", n -> _str (n));
    _add (aList, "node/fn-root", "FO 14.5.5", F, "count(//val/root(.))", n -> "1");
    _add (aList, "node/fn-path", "FO 14.5.6", F, "count(distinct-values(//val ! path(.)))", n -> _str (n));
    _add (aList, "node/fn-has-children", "FO 14.5.7", F, "count(//*[has-children()])", n -> _str (1L + 3L * n));
    _add (aList, "node/fn-innermost", "FO 14.5.8", F, "count(innermost(//*))", n -> _str (2L * n));
    _add (aList, "node/fn-outermost", "FO 14.5.9", F, "count(outermost(//*))", n -> "1");
    _add (aList, "node/fn-generate-id", "FO 14.1.4", F, "count(distinct-values(//item ! generate-id(.)))", n -> _str (n));
    _add (aList, "node/fn-local-name", "FO 14.1.3", F, "count(//*[local-name() = 'val'])", n -> _str (n));
    _add (aList, "node/string-value", "FO 2.4", F, "string-length(string(/))", n -> _str (n + 2 * _digits (n)));
    _add (aList,
          "node/deep-equal",
          "FO 13.2",
          F,
          "deep-equal(/doc/item, reverse(reverse(/doc/item)))",
          n -> "true");
    _add (aList, "node/serialize", "FO 17.1", F, "contains(serialize(/), '<val>' || $n || '</val>')", n -> "true");
    _add (aList, "node/parse-xml-roundtrip", "FO 14.6.1", F, "count(parse-xml(serialize(/))//item)", n -> _str (n));
  }

  private static void _addDeepPaths (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput D = EScalingInput.DEEP;
    _add (aList, "deep/descendant", "XP 3.3.2", D, "count(//e)", n -> _str (n));
    _add (aList, "deep/descendant-of-descendant", "XP 3.3.2", D, "count(//e//e)", n -> _str (n - 1L));
    _add (aList, "deep/ancestor", "XP 3.3.2", D, "count((//e)[last()]/ancestor::*)", n -> _str (n - 1L));
    _add (aList, "deep/nearest-ancestor-per-node", "XP 3.3.2", D, "count(//e/ancestor::e[1])", n -> _str (n - 1L));
    _add (aList,
          "deep/ancestor-filter-per-node",
          "XP 3.3.2",
          D,
          n -> "count(//e[ancestor::e[@d = '1']])",
          n -> _str (n - 1L),
          2,
          0,
          0);
    _add (aList, "deep/leaf", "XP 3.3.2", D, "count(//e[not(*)])", n -> "1");
    _add (aList, "deep/parent", "XP 3.3.2", D, "count(//e/..)", n -> _str (n));
    _add (aList, "deep/following-per-node", "XP 3.3.2", D, "count(//e/following::e)", n -> "0");
    _add (aList, "deep/preceding-per-node", "XP 3.3.2", D, "count(//e/preceding::node())", n -> "0");
    _add (aList, "deep/namespace-per-node", "XP 3.3.2", D, "count(//e/namespace::*)", n -> _str (2L * n));
    _add (aList, "deep/attributes", "XP 3.3.2", D, "xs:integer(sum(//e/@d))", n -> _str (_sumTo (n)));
    _add (aList, "deep/fn-path", "FO 14.5.6", D, "string-length(path((//e)[last()]))", n -> _str (8L * n));
    _add (aList, "deep/fn-lang", "FO 14.5.4", D, "lang('en', (//e)[last()])", n -> "true");
    _add (aList, "deep/string-value", "FO 2.4", D, "string(/)", n -> "leaf");
    _add (aList, "deep/fn-innermost", "FO 14.5.8", D, "count(innermost(//e))", n -> "1");
    _add (aList, "deep/fn-outermost", "FO 14.5.9", D, "count(outermost(//e))", n -> "1");
    _add (aList, "deep/serialize", "FO 17.1", D, "contains(serialize(/*), 'leaf</e></e>')", n -> "true");
    // fn:parse-xml has the default depth limit of 10,000
    _add (aList,
          "deep/parse-xml-roundtrip",
          "FO 14.6.1",
          D,
          n -> "count(parse-xml(serialize(/))//e)",
          n -> _str (n),
          1,
          0,
          8_192);
    _add (aList,
          "deep/deep-equal",
          "FO 13.2",
          D,
          n -> "deep-equal(/*, parse-xml(serialize(/))/*)",
          n -> "true",
          1,
          0,
          8_192);
  }

  private static void _addSequences (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    _add (aList, "sequence/comma", "XP 3.4.1", N, "count((1 to $n, 1 to $n))", n -> _str (2L * n));
    _add (aList, "sequence/range-sum", "XP 3.4.1", N, "sum(1 to $n)", n -> _str (_sumTo (n)));
    _add (aList, "sequence/simple-map-nested", "XP 3.16", N, "count((1 to $n) ! (1 to 3) ! .)", n -> _str (3L * n));
    _add (aList,
          "sequence/distinct-values-few",
          "FO 14.2.1",
          N,
          "count(distinct-values((1 to $n) ! (. mod 100)))",
          n -> _str (Math.min (n, 100)));
    _add (aList,
          "sequence/distinct-values-strings",
          "FO 14.2.1",
          N,
          "count(distinct-values((1 to $n) ! string(.)))",
          n -> _str (n));
    _add (aList, "sequence/index-of", "FO 14.2.2", N, "index-of((1 to $n) ! ., $n)", n -> _str (n));
    _add (aList, "sequence/reverse", "FO 14.1.9", N, "reverse((1 to $n) ! .)[1]", n -> _str (n));
    _add (aList, "sequence/subsequence", "FO 14.1.10", N, "sum(subsequence((1 to $n) ! ., 2))", n -> _str (_sumTo (n) - 1));
    _add (aList, "sequence/insert-before", "FO 14.1.6", N, "count(insert-before((1 to $n) ! ., 5, 0))", n -> _str (n + 1L));
    _add (aList, "sequence/remove", "FO 14.1.7", N, "count(remove((1 to $n) ! ., 1))", n -> _str (n - 1L));
    _add (aList, "sequence/tail", "FO 14.1.12", N, "sum(tail((1 to $n) ! .))", n -> _str (_sumTo (n) - 1));
    _add (aList, "sequence/deep-equal", "FO 13.2", N, "deep-equal(1 to $n, (1 to $n) ! .)", n -> "true");
    _add (aList,
          "sequence/sort",
          "FO 14.4.4",
          N,
          "sort((1 to $n) ! (. * 7919 mod 1000003))[1]",
          n -> _str (_pseudoRandomMin (n)));
    _add (aList, "sequence/sort-key", "FO 14.4.4", N, "sort(1 to $n, (), function($x) { -$x })[1]", n -> _str (n));
    _add (aList, "sequence/sort-strings", "FO 14.4.4", N, "sort((1 to $n) ! string(.))[last()]", ScalingCatalogue::_stringMax);
    _add (aList,
          "sequence/string-join",
          "FO 5.4.2",
          N,
          "string-length(string-join((1 to $n) ! 'ab', ','))",
          n -> _str (3L * n - 1));
    // Recursion over the rest of a sequence, n levels deep
    final int nRecMax = 131_072;
    _add (aList,
          "recursion/tail",
          "FO 14.1.12",
          N,
          n -> "let $f := function($s, $self) { if (empty($s)) then 0 else 1 + $self(tail($s), $self) } return $f((1 to $n) ! ., $f)",
          n -> _str (n),
          1,
          0,
          nRecMax);
    _add (aList,
          "recursion/position",
          "XP 3.2.1",
          N,
          n -> "let $f := function($s, $self) { if (empty($s)) then 0 else 1 + $self($s[position() > 1], $self) } return $f((1 to $n) ! ., $f)",
          n -> _str (n),
          1,
          0,
          nRecMax);
    _add (aList,
          "recursion/subsequence",
          "FO 14.1.10",
          N,
          n -> "let $f := function($s, $self) { if (empty($s)) then 0 else 1 + $self(subsequence($s, 2), $self) } return $f((1 to $n) ! ., $f)",
          n -> _str (n),
          1,
          0,
          nRecMax);
    _add (aList,
          "recursion/index",
          "XP 3.2.1",
          N,
          n -> "let $f := function($s, $i, $self) { if ($i > count($s)) then 0 else $s[$i] + $self($s, $i + 1, $self) } return $f((1 to $n) ! ., 1, $f)",
          n -> _str (_sumTo (n)),
          1,
          0,
          nRecMax);
    _add (aList,
          "recursion/counter",
          "XP 3.1.7",
          N,
          n -> "let $f := function($k, $self) { if ($k = 0) then 0 else 1 + $self($k - 1, $self) } return $f($n, $f)",
          n -> _str (n),
          1,
          0,
          nRecMax);
  }

  private static void _addOperators (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    _add (aList, "arithmetic/integer", "XP 3.5", N, "sum((1 to $n) ! (. * 3 - 1))", n -> _str (3 * _sumTo (n) - n));
    _add (aList,
          "arithmetic/decimal",
          "XP 3.5",
          N,
          "sum((1 to $n) ! (. div 4))",
          n -> _decimal (BigDecimal.valueOf (_sumTo (n)).divide (BigDecimal.valueOf (4))));
    _add (aList, "arithmetic/double", "XP 3.5", N, "xs:integer(sum((1 to $n) ! (. * 1.0e0)))", n -> _str (_sumTo (n)));
    _add (aList, "arithmetic/idiv-mod", "XP 3.5", N, "sum((1 to $n) ! (. idiv 3 + . mod 3))", n -> {
      long ret = 0;
      for (int i = 1; i <= n; ++i)
        ret += i / 3 + i % 3;
      return _str (ret);
    });
    _add (aList,
          "arithmetic/big-integer",
          "XP 3.5",
          N,
          n -> "string-length(string(fold-left(1 to $n, 1, function($a, $x) { $a * 2 })))",
          n -> _str (BigInteger.ONE.shiftLeft (n).toString ().length ()),
          2,
          0,
          0);
    _add (aList,
          "arithmetic/date",
          "XP 3.5",
          N,
          "sum((1 to $n) ! days-from-duration((xs:date('2000-01-01') + xs:dayTimeDuration('P1D') * .) - xs:date('2000-01-01')))",
          n -> _str (_sumTo (n)));
    _add (aList,
          "concat/operator",
          "XP 3.6",
          N,
          "string-length(string-join((1 to $n) ! ('a' || .)))",
          n -> _str (n + _digits (n)));
    _add (aList,
          "concat/accumulate",
          "XP 3.6",
          N,
          n -> "string-length(fold-left(1 to $n, '', function($a, $x) { $a || 'x' }))",
          n -> _str (n),
          2,
          0,
          0);

    _add (aList, "compare/value", "XP 3.7.1", N, "count((1 to $n)[. eq 5])", n -> "1");
    _add (aList, "compare/general-sequences", "XP 3.7.2", N, "(1 to $n) = ($n + 1 to 2 * $n)", n -> "false");
    _add (aList,
          "compare/general-string-sequences",
          "XP 3.7.2",
          N,
          "((1 to $n) ! string(.)) = (($n + 1 to 2 * $n) ! string(.))",
          n -> "false");
    _add (aList,
          "compare/general-filter-same",
          "XP 3.7.2",
          N,
          "let $s := (1 to $n) ! string(.) return count($s[. = $s])",
          n -> _str (n));
    _add (aList,
          "compare/general-filter-other",
          "XP 3.7.2",
          N,
          "let $s := (1 to $n) ! string(.), $t := (1 to $n) ! string(. * 2) return count($s[. = $t])",
          n -> _str (n / 2));
    _add (aList,
          "compare/string-lt",
          "XP 3.7.1",
          N,
          "count(((1 to $n) ! string(.))[. lt '5'])",
          n -> _str (_stringsBelow5 (n)));
    _add (aList,
          "compare/collation",
          "FO 5.3.6",
          N,
          "count(((1 to $n) ! string(.))[compare(., '5', '" + HTML_CI + "') lt 0])",
          n -> _str (_stringsBelow5 (n)));
    _add (aList, "compare/untyped", "XP 3.7.2", N, "count(((1 to $n) ! xs:untypedAtomic(.))[. = 5])", n -> "1");

    _add (aList, "logical/and", "XP 3.8", N, "count((1 to $n)[. mod 2 = 0 and . mod 3 = 0])", n -> _str (n / 6));
    _add (aList,
          "logical/or",
          "XP 3.8",
          N,
          "count((1 to $n)[. mod 2 = 0 or . mod 3 = 0])",
          n -> _str (n / 2 + n / 3 - n / 6));
    _add (aList, "flwor/for", "XP 3.9", N, "sum(for $i in 1 to $n return $i)", n -> _str (_sumTo (n)));
    _add (aList, "flwor/for-two", "XP 3.9", N, "count(for $i in 1 to $n, $j in 1 to 10 return $i + $j)", n -> _str (10L * n));
    _add (aList,
          "flwor/let",
          "XP 3.9",
          N,
          "sum(for $i in 1 to $n return let $j := $i * 2, $k := $j + 1 return $k)",
          n -> _str (2 * _sumTo (n) + n));
    _add (aList, "conditional/if", "XP 3.10", N, "sum((1 to $n) ! (if (. mod 2) then 1 else 0))", n -> _str ((n + 1) / 2));
    _add (aList, "quantified/some", "XP 3.12", N, "some $x in 1 to $n satisfies $x = $n", n -> "true");
    _add (aList, "quantified/every", "XP 3.12", N, "every $x in 1 to $n satisfies $x > 0", n -> "true");
    _add (aList,
          "quantified/two-variables",
          "XP 3.12",
          N,
          "some $x in 1 to $n, $y in (1, 2) satisfies $x * $y = 2 * $n",
          n -> "true");

    _add (aList, "types/instance-of-sequence", "XP 3.14.1", N, "((1 to $n) ! .) instance of xs:integer+", n -> "true");
    _add (aList, "types/instance-of-items", "XP 3.14.1", N, "count((1 to $n)[. instance of xs:integer])", n -> _str (n));
    _add (aList, "types/cast", "XP 3.14.2", N, "sum((1 to $n) ! string(.) ! xs:integer(.))", n -> _str (_sumTo (n)));
    _add (aList,
          "types/castable",
          "XP 3.14.3",
          N,
          "count(((1 to $n) ! string(.))[. castable as xs:integer])",
          n -> _str (n));
    _add (aList, "types/treat", "XP 3.14.5", N, "sum(((1 to $n) ! .) treat as xs:integer+)", n -> _str (_sumTo (n)));
    _add (aList,
          "types/instance-of-function",
          "XP 3.14.1",
          N,
          "count((1 to $n) ! function($x) { $x }[. instance of function(xs:integer) as item()*])",
          n -> _str (n));
    _add (aList,
          "types/instance-of-small-maps",
          "XP 3.14.1",
          N,
          "count((1 to $n) ! map { 'a': . }[. instance of map(xs:string, xs:integer)])",
          n -> _str (n));
    _add (aList,
          "types/instance-of-large-array",
          "XP 3.14.1",
          N,
          "array { 1 to $n } instance of array(xs:integer)",
          n -> "true");
    _add (aList,
          "types/instance-of-large-map",
          "XP 3.14.1",
          N,
          "map:merge((1 to $n) ! map { .: string(.) }) instance of map(xs:integer, xs:string)",
          n -> "true");
    _add (aList, "arrow/sequence", "XP 3.17", N, "(1 to $n) => sum()", n -> _str (_sumTo (n)));
    _add (aList, "arrow/per-item", "XP 3.17", N, "sum((1 to $n) ! (. => abs()))", n -> _str (_sumTo (n)));
  }

  private static void _addMapsAndArrays (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    _add (aList, "map/merge", "FO 17.1.1", N, "map:size(map:merge((1 to $n) ! map { .: . }))", n -> _str (n));
    _add (aList,
          "map/merge-combine",
          "FO 17.1.1",
          N,
          "count(map:merge((1 to $n) ! map { . mod 10: . }, map { 'duplicates': 'combine' })(1))",
          n -> _str ((n + 9) / 10));
    _add (aList,
          "map/put-fold",
          "FO 17.1.6",
          N,
          "map:size(fold-left(1 to $n, map {}, function($m, $k) { map:put($m, $k, $k) }))",
          n -> _str (n));
    _add (aList,
          "map/remove-fold",
          "FO 17.1.8",
          N,
          "map:size(fold-left(1 to $n, map:merge((1 to $n) ! map { .: . }), map:remove#2))",
          n -> "0");
    _add (aList, "map/keys", "FO 17.1.3", N, "sum(map:keys(map:merge((1 to $n) ! map { .: . })))", n -> _str (_sumTo (n)));
    _add (aList,
          "map/for-each",
          "FO 17.1.9",
          N,
          "sum(map:for-each(map:merge((1 to $n) ! map { .: . }), function($k, $v) { $v }))",
          n -> _str (_sumTo (n)));
    _add (aList,
          "map/contains",
          "FO 17.1.4",
          N,
          "let $m := map:merge((1 to $n) ! map { string(.): . }) return count((1 to $n)[map:contains($m, string(.))])",
          n -> _str (n));
    _add (aList,
          "map/find",
          "FO 17.1.10",
          N,
          "array:size(map:find(array { (1 to $n) ! map { 'k': . } }, 'k'))",
          n -> _str (n));
    _add (aList,
          "map/nested-entries",
          "FO 17.1.7",
          N,
          "map:size(map:merge((1 to $n) ! map:entry(., map { 'x': . })))",
          n -> _str (n));

    _add (aList, "array/append-fold", "FO 17.3.5", N, "array:size(fold-left(1 to $n, [], array:append#2))", n -> _str (n));
    _add (aList,
          "array/insert-front-fold",
          "FO 17.3.8",
          N,
          "array:size(fold-left(1 to $n, [], function($a, $x) { array:insert-before($a, 1, $x) }))",
          n -> _str (n));
    _add (aList,
          "array/put-fold",
          "FO 17.3.4",
          N,
          "sum(fold-left(1 to $n, array { 1 to $n }, function($b, $i) { array:put($b, $i, 0) })?*)",
          n -> "0");
    _add (aList,
          "array/tail-recursion",
          "FO 17.3.10",
          N,
          n -> "let $f := function($a, $self) { if (array:size($a) = 0) then 0 else 1 + $self(array:tail($a), $self) } return $f(array { 1 to $n }, $f)",
          n -> _str (n),
          1,
          0,
          131_072);
    _add (aList, "array/join", "FO 17.3.12", N, "array:size(array:join((1 to $n) ! [.]))", n -> _str (n));
    _add (aList, "array/flatten", "FO 17.3.19", N, "count(array:flatten(array { (1 to $n) ! [., [.]] }))", n -> _str (2L * n));
    _add (aList,
          "array/sort",
          "FO 17.3.18",
          N,
          "array:sort(array { (1 to $n) ! (. * 7919 mod 1000003) })(1)",
          n -> _str (_pseudoRandomMin (n)));
    _add (aList,
          "array/fold-left",
          "FO 17.3.15",
          N,
          "array:fold-left(array { 1 to $n }, 0, function($a, $x) { $a + $x })",
          n -> _str (_sumTo (n)));
    _add (aList,
          "array/for-each",
          "FO 17.3.13",
          N,
          "sum(array:for-each(array { 1 to $n }, function($x) { $x * 2 })?*)",
          n -> _str (2 * _sumTo (n)));
    _add (aList,
          "array/filter",
          "FO 17.3.14",
          N,
          "array:size(array:filter(array { 1 to $n }, function($x) { $x mod 2 = 0 }))",
          n -> _str (n / 2));
    _add (aList, "array/subarray", "FO 17.3.7", N, "array:size(array:subarray(array { 1 to $n }, 2))", n -> _str (n - 1L));
    _add (aList, "array/reverse", "FO 17.3.11", N, "array:reverse(array { 1 to $n })(1)", n -> _str (n));
    _add (aList,
          "array/remove",
          "FO 17.3.9",
          N,
          "array:size(array:remove(array { 1 to $n }, 1 to $n idiv 2))",
          n -> _str (n - n / 2));
    _add (aList, "array/constructor", "XP 3.11.2", N, "array:size(array { (1 to $n) ! [.] })", n -> _str (n));
  }

  private static void _addFunctions (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    _add (aList,
          "hof/filter",
          "FO 16.2.2",
          N,
          "count(filter(1 to $n, function($x) { $x mod 2 = 0 }))",
          n -> _str (n / 2));
    _add (aList,
          "hof/fold-left",
          "FO 16.2.3",
          N,
          "fold-left(1 to $n, 0, function($a, $x) { $a + $x })",
          n -> _str (_sumTo (n)));
    _add (aList,
          "hof/fold-right",
          "FO 16.2.4",
          N,
          "fold-right(1 to $n, 0, function($x, $a) { $a + $x })",
          n -> _str (_sumTo (n)));
    _add (aList,
          "hof/for-each-pair",
          "FO 16.2.5",
          N,
          "sum(for-each-pair(1 to $n, 1 to $n, function($a, $b) { $a * $b }))",
          n -> _str ((long) n * (n + 1) * (2L * n + 1) / 6));
    _add (aList, "hof/apply", "FO 16.2.6", N, "sum((1 to $n) ! apply(abs#1, [.]))", n -> _str (_sumTo (n)));
    _add (aList,
          "hof/function-lookup",
          "FO 16.1.1",
          N,
          "sum((1 to $n) ! function-lookup(xs:QName('fn:abs'), 1)(.))",
          n -> _str (_sumTo (n)));
    _add (aList, "hof/function-arity", "FO 16.1.3", N, "sum((1 to $n) ! function-arity(substring#2))", n -> _str (2L * n));
    _add (aList,
          "hof/fold-left-append",
          "FO 16.2.3",
          N,
          "count(fold-left(1 to $n, (), function($a, $x) { ($a, $x) }))",
          n -> _str (n));
    _add (aList,
          "hof/fold-left-prepend",
          "FO 16.2.3",
          N,
          "count(fold-left(1 to $n, (), function($a, $x) { ($x, $a) }))",
          n -> _str (n));
    _add (aList,
          "hof/fold-right-append",
          "FO 16.2.4",
          N,
          "count(fold-right(1 to $n, (), function($x, $a) { ($a, $x) }))",
          n -> _str (n));
    _add (aList,
          "hof/random-permute",
          "FO 16.4",
          N,
          "count(random-number-generator(1)?permute(1 to $n))",
          n -> _str (n));

    _add (aList,
          "numeric/rounding",
          "FO 4.4",
          N,
          "xs:integer(sum((1 to $n) ! (round(. div 3) + floor(. div 3) + ceiling(. div 3) + abs(-.))))",
          n -> {
            long ret = 0;
            for (int i = 1; i <= n; ++i)
              ret += (i % 3 == 2 ? i / 3 + 1 : i / 3) + i / 3 + (i + 2) / 3 + i;
            return _str (ret);
          });
    _add (aList, "numeric/math-sqrt", "FO 4.8", N, "count((1 to $n) ! math:sqrt(.)[. = floor(.)])", n -> {
      long r = (long) Math.sqrt (n);
      while (r * r > n)
        r--;
      while ((r + 1) * (r + 1) <= n)
        r++;
      return _str (r);
    });
    _add (aList,
          "numeric/format-number",
          "FO 4.7.2",
          N,
          "count((1 to $n) ! format-number(., '#,##0.00')[ends-with(., '.00')])",
          n -> _str (n));
    _add (aList,
          "numeric/format-integer",
          "FO 4.6.1",
          N,
          "count((1 to $n) ! format-integer(., 'w')[string-length(.) > 2])",
          n -> _str (n));
    _add (aList,
          "aggregate/avg",
          "FO 14.4.2",
          N,
          "avg(1 to $n)",
          n -> _decimal (BigDecimal.valueOf (n + 1L).divide (BigDecimal.valueOf (2))));
    _add (aList, "aggregate/max-strings", "FO 14.4.3", N, "max((1 to $n) ! string(.))", ScalingCatalogue::_stringMax);
    _add (aList, "aggregate/min-strings", "FO 14.4.4", N, "min((1 to $n) ! string(.))", ScalingCatalogue::_stringMin);
    _add (aList,
          "date/years",
          "FO 9.5",
          N,
          "count(distinct-values((1 to $n) ! year-from-date(xs:date('2000-01-01') + xs:dayTimeDuration('P1D') * .)))",
          n -> _str (LocalDate.of (2000, 1, 1).plusDays (n).getYear () - 1999L));
    _add (aList,
          "date/format-date",
          "FO 9.8",
          N,
          "count((1 to $n) ! format-date(xs:date('2000-01-01') + xs:dayTimeDuration('P1D') * ., '[Y0001]-[M01]-[D01]'))",
          n -> _str (n));
    _add (aList,
          "date/compare",
          "FO 9.4",
          N,
          "count((1 to $n) ! (xs:dateTime('2000-01-01T00:00:00Z') + xs:dayTimeDuration('PT1H') * .)[. lt xs:dateTime('2000-01-02T00:00:00Z')])",
          n -> _str (Math.min (n, 23)));
    _add (aList,
          "qname/distinct",
          "FO 10.1",
          N,
          "count(distinct-values((1 to $n) ! QName('urn:x', 'l' || (. mod 10))))",
          n -> _str (Math.min (n, 10)));
    _add (aList,
          "uri/resolve-uri",
          "FO 6.1",
          N,
          "count((1 to $n) ! resolve-uri('a' || ., 'http://example.org/b/'))",
          n -> _str (n));
    _add (aList,
          "binary/base64",
          "FO 19.1",
          N,
          "string-length(string(xs:base64Binary(xs:hexBinary(string-join((1 to $n) ! 'AB')))))",
          n -> _str (4L * ((n + 2) / 3)));

    _add (aList,
          "json/parse-object",
          "FO 17.5.1",
          N,
          "map:size(parse-json('{' || string-join((1 to $n) ! ('\"k' || . || '\":' || .), ',') || '}'))",
          n -> _str (n));
    _add (aList,
          "json/parse-array",
          "FO 17.5.1",
          N,
          "array:size(parse-json('[' || string-join((1 to $n) ! string(.), ',') || ']'))",
          n -> _str (n));
    _add (aList,
          "json/parse-nested",
          "FO 17.5.1",
          N,
          "array:size(parse-json(string-join((1 to $n) ! '[') || string-join((1 to $n) ! ']')))",
          n -> "1");
    _add (aList,
          "json/json-to-xml",
          "FO 17.5.3",
          N,
          "count(json-to-xml('[' || string-join((1 to $n) ! string(.), ',') || ']')//*:number)",
          n -> _str (n));
    _add (aList,
          "json/xml-to-json",
          "FO 17.5.4",
          N,
          "string-length(xml-to-json(json-to-xml('[' || string-join((1 to $n) ! string(.), ',') || ']')))",
          n -> {
            // xml-to-json writes a number as xs:double: 1000000 is 1.0E6
            long ret = 2 + n - 1;
            for (int i = 1; i <= n; ++i)
              ret += _doubleLexical (i).length ();
            return _str (ret);
          });
    _add (aList,
          "serialize/json-array",
          "FO 14.6.3",
          N,
          "string-length(serialize(array { 1 to $n }, map { 'method': 'json' }))",
          n -> _str (2 + _digits (n) + n - 1));
    _add (aList,
          "serialize/json-map",
          "FO 14.6.3",
          N,
          "count(tokenize(serialize(map:merge((1 to $n) ! map { string(.): . }), map { 'method': 'json' }), ','))",
          n -> _str (n));
    _add (aList,
          "serialize/atomic-sequence",
          "FO 14.6.3",
          N,
          "string-length(serialize(1 to $n))",
          n -> _str (_digits (n) + n - 1));
  }

  private static void _addStrings (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput S = EScalingInput.STRING;
    _add (aList, "string/length", "FO 5.4.4", S, "string-length($s)", n -> _str (n));
    _add (aList, "string/upper-case", "FO 5.4.7", S, "string-length(upper-case($s))", n -> _str (n));
    _add (aList, "string/lower-case", "FO 5.4.8", S, "string-length(lower-case($s))", n -> _str (n));
    _add (aList,
          "string/translate",
          "FO 5.4.9",
          S,
          "string-length(translate($s, 'ab', 'A'))",
          n -> _str (n - _count (EScalingInput.getString (n), "b")));
    _add (aList, "string/normalize-space", "FO 5.4.5", S, "string-length(normalize-space($s))", n -> _str (n));
    _add (aList, "string/normalize-unicode", "FO 5.4.6", S, "string-length(normalize-unicode($s, 'NFD'))", n -> _str (n));
    _add (aList, "string/concat", "FO 5.4.1", S, "string-length(concat($s, $s, $s))", n -> _str (3L * n));
    _add (aList, "string/substring", "FO 5.4.3", S, "string-length(substring($s, 2))", n -> _str (n - 1L));
    _add (aList,
          "string/substring-per-position",
          "FO 5.4.3",
          S,
          "string-length(string-join((1 to $n idiv 10) ! substring($s, ., 1)))",
          n -> _str (n / 10));
    _add (aList, "string/contains", "FO 5.5.1", S, "contains($s, 'z')", n -> "true");
    _add (aList, "string/contains-collation", "FO 5.5.1", S, "contains($s, 'Z', '" + HTML_CI + "')", n -> "true");
    _add (aList, "string/starts-ends-with", "FO 5.5.2", S, "starts-with($s, 'ab') and ends-with($s, 'z')", n -> "true");
    _add (aList, "string/substring-before", "FO 5.5.4", S, "string-length(substring-before($s, 'z'))", n -> _str (n - 1L));
    _add (aList, "string/substring-after", "FO 5.5.5", S, "string-length(substring-after($s, 'b'))", n -> _str (n - 2L));
    _add (aList, "string/codepoints", "FO 5.2.2", S, "count(string-to-codepoints($s))", n -> _str (n));
    _add (aList,
          "string/codepoints-roundtrip",
          "FO 5.2.1",
          S,
          "string-length(codepoints-to-string(string-to-codepoints($s)))",
          n -> _str (n));
    _add (aList, "string/compare", "FO 5.3.6", S, "compare($s, $s || 'a')", n -> "-1");
    _add (aList, "string/codepoint-equal", "FO 5.3.7", S, "codepoint-equal($s, concat($s, ''))", n -> "true");
    _add (aList, "string/contains-token", "FO 5.6.7", S, "contains-token($s, 'ab1')", n -> "true");
    _add (aList,
          "string/tokenize-upper-join",
          "FO 5.6.6",
          S,
          "string-length(string-join(tokenize($s, ' ') ! upper-case(.), ' '))",
          n -> _str (n));
    _add (aList,
          "string/encode-for-uri",
          "FO 6.2",
          S,
          "string-length(encode-for-uri($s))",
          n -> _str (n + 2 * _count (EScalingInput.getString (n), " ")));
    _add (aList,
          "string/iri-to-uri",
          "FO 6.3",
          S,
          "string-length(iri-to-uri($s))",
          n -> _str (n + 2 * _count (EScalingInput.getString (n), " ")));
    _add (aList, "string/escape-html-uri", "FO 6.4", S, "string-length(escape-html-uri($s))", n -> _str (n));
    _add (aList, "string/serialize", "FO 14.6.3", S, "string-length(serialize($s))", n -> _str (n));
    _add (aList, "string/untyped-cast", "XP 3.14.2", S, "string-length(xs:string(xs:untypedAtomic($s)))", n -> _str (n));

    _add (aList, "regex/matches-plain", "FO 5.6.3", S, "matches($s, 'z')", n -> "true");
    _add (aList, "regex/matches-anchored", "FO 5.6.3", S, "matches($s, '1 ?z$')", n -> "true");
    _add (aList,
          "regex/replace",
          "FO 5.6.4",
          S,
          "string-length(replace($s, 'a', 'xy'))",
          n -> _str (n + _count (EScalingInput.getString (n), "a")));
    _add (aList,
          "regex/replace-groups",
          "FO 5.6.4",
          S,
          "string-length(replace($s, '(a)(b)', '$2$1$1'))",
          n -> _str (n + _count (EScalingInput.getString (n), "ab")));
    _add (aList,
          "regex/tokenize-plain",
          "FO 5.6.5",
          S,
          "count(tokenize($s, ' '))",
          n -> _str (EScalingInput.getString (n).split (" ", -1).length));
    _add (aList,
          "regex/tokenize-regex",
          "FO 5.6.5",
          S,
          "count(tokenize($s, '\\s+'))",
          n -> _str (EScalingInput.getString (n).split (" ", -1).length));
    _add (aList,
          "regex/tokenize-whitespace",
          "FO 5.6.5",
          S,
          "count(tokenize($s))",
          n -> _str (EScalingInput.getString (n).split (" ", -1).length));
    _add (aList,
          "regex/analyze-string",
          "FO 5.6.6",
          S,
          "count(analyze-string($s, '[0-9]+')/*:match)",
          n -> _str (_count (EScalingInput.getString (n), "1")));
    _add (aList, "regex/back-reference-in-repetition", "FO 5.6.1", S, "matches($as, '^((a)\\2)*a?!$')", n -> "true");
    // Backtracking regular expressions: exponential in a backtracking matcher
    _add (aList, "regex/nested-quantifier", "FO 5.6.1", S, n -> "matches($as, '^(a+)+$')", n -> "false", 1, 8, 4_096);
    _add (aList, "regex/alternation-star", "FO 5.6.1", S, n -> "matches($as, '^(a|aa)*$')", n -> "false", 1, 8, 4_096);
  }

  @NonNull
  private static String _repeat (@NonNull final String s, final int n)
  {
    return s.repeat (Math.max (0, n));
  }

  @NonNull
  private static String _joinRange (final int n, @NonNull final IntFunction <String> aItem, @NonNull final String sSep)
  {
    final StringBuilder aSB = new StringBuilder ();
    for (int i = 1; i <= n; ++i)
    {
      if (i > 1)
        aSB.append (sSep);
      aSB.append (aItem.apply (i));
    }
    return aSB.toString ();
  }

  private static void _addExpressions (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput E = EScalingInput.EXPRESSION;
    _add (aList,
          "parser/sequence-literal",
          "XP 3.4.1",
          E,
          n -> "count((" + _joinRange (n, Integer::toString, ", ") + "))",
          n -> _str (n),
          1,
          0,
          0);
    _add (aList, "parser/nested-parentheses", "XP 3.1.3", E, n -> _repeat ("(", n) + "1" + _repeat (")", n), n -> "1", 1, 0, 0);
    _add (aList, "parser/plus-chain", "XP 3.5", E, n -> "1" + _repeat (" + 1", n - 1), n -> _str (n), 1, 0, 0);
    _add (aList,
          "parser/or-chain",
          "XP 3.8",
          E,
          n -> _joinRange (n, i -> "$n = -" + i, " or "),
          n -> "false",
          1,
          0,
          0);
    _add (aList,
          "parser/and-chain",
          "XP 3.8",
          E,
          n -> _joinRange (n, i -> "$n > -" + i, " and "),
          n -> "true",
          1,
          0,
          0);
    _add (aList, "parser/simple-map-chain", "XP 3.16", E, n -> "1" + _repeat (" ! .", n), n -> "1", 1, 0, 0);
    _add (aList,
          "parser/path-chain",
          "XP 3.3",
          E,
          n -> "string(/doc/item[1]" + _repeat ("/name/..", n) + "/@n)",
          n -> "1",
          1,
          0,
          0);
    _add (aList, "parser/predicates", "XP 3.2.1", E, n -> "count((1 to 3)" + _repeat ("[true()]", n) + ")", n -> "3", 1, 0, 0);
    _add (aList,
          "parser/if-nested",
          "XP 3.10",
          E,
          n -> _repeat ("if ($n gt 0) then ", n) + "1" + _repeat (" else 0", n),
          n -> "1",
          1,
          0,
          0);
    _add (aList, "parser/let-nested", "XP 3.9", E, n -> {
      final StringBuilder aSB = new StringBuilder ("let $v0 := 0 return ");
      for (int i = 1; i <= n; ++i)
        aSB.append ("let $v").append (i).append (" := $v").append (i - 1).append (" + 1 return ");
      return aSB.append ("$v").append (n).toString ();
    }, n -> _str (n), 1, 0, 0);
    _add (aList, "parser/for-nested", "XP 3.9", E, n -> {
      final StringBuilder aSB = new StringBuilder ("for $v0 in 0 return ");
      for (int i = 1; i <= n; ++i)
        aSB.append ("for $v").append (i).append (" in $v").append (i - 1).append (" + 1 return ");
      return aSB.append ("$v").append (n).toString ();
    }, n -> _str (n), 1, 0, 0);
    _add (aList,
          "parser/let-many-variables",
          "XP 3.9",
          E,
          n -> "let " + _joinRange (n, i -> "$v" + i + " := " + i, ", ") + " return $v1 + $v" + n,
          n -> _str (n + 1L),
          1,
          0,
          0);
    _add (aList,
          "parser/concat-chain",
          "XP 3.6",
          E,
          n -> "string-length(" + _repeat ("'a' || ", n) + "'a')",
          n -> _str (n + 1L),
          1,
          0,
          0);
    _add (aList,
          "parser/map-literal",
          "XP 3.11.1",
          E,
          n -> "map:size(map { " + _joinRange (n, i -> i + ": " + i, ", ") + " })",
          n -> _str (n),
          1,
          0,
          0);
    _add (aList,
          "parser/array-literal",
          "XP 3.11.2",
          E,
          n -> "array:size([" + _joinRange (n, Integer::toString, ", ") + "])",
          n -> _str (n),
          1,
          0,
          0);
    _add (aList, "parser/string-literal", "XP 3.1.1", E, n -> "string-length('" + _repeat ("a", n) + "')", n -> _str (n), 1, 0, 0);
    _add (aList, "parser/string-escapes", "XP 3.1.1", E, n -> "string-length('" + _repeat ("''", n) + "')", n -> _str (n), 1, 0, 0);
    _add (aList, "parser/comment", "XP 2.1", E, n -> "1 (:" + _repeat ("x", n) + ":)", n -> "1", 1, 0, 0);
    _add (aList, "parser/comment-nested", "XP 2.1", E, n -> "1 " + _repeat ("(:", n) + _repeat (":)", n), n -> "1", 1, 0, 0);
    _add (aList, "parser/nested-calls", "XP 3.1.5", E, n -> _repeat ("abs(", n) + "1" + _repeat (")", n), n -> "1", 1, 0, 0);
    _add (aList, "parser/arrow-chain", "XP 3.17", E, n -> "(-1)" + _repeat (" => abs()", n), n -> "1", 1, 0, 0);
    _add (aList, "parser/union-chain", "XP 3.4.2", E, n -> "count(." + _repeat (" | .", n) + ")", n -> "1", 1, 0, 0);
    _add (aList, "parser/unary-minus-chain", "XP 3.5", E, n -> _repeat ("-", n) + "1", n -> n % 2 == 0 ? "1" : "-1", 1, 0, 0);
  }

  /**
   * @return All cases, in catalogue order. Never <code>null</code>.
   */
  @NonNull
  @ReturnsMutableCopy
  public static ICommonsList <ScalingCase> getAllCases ()
  {
    final ICommonsList <ScalingCase> ret = new CommonsArrayList <> ();
    _addCalibration (ret);
    _addPrimaryAndPostfix (ret);
    _addFlatPaths (ret);
    _addDeepPaths (ret);
    _addSequences (ret);
    _addOperators (ret);
    _addMapsAndArrays (ret);
    _addFunctions (ret);
    _addStrings (ret);
    _addExpressions (ret);
    XsltScalingCatalogue.addAllCases (ret);
    final ICommonsSet <String> aIDs = new CommonsHashSet <> ();
    for (final ScalingCase aCase : ret)
      if (!aIDs.add (aCase.id ()))
        throw new IllegalStateException ("Duplicate scaling case ID '" + aCase.id () + "'");
    return ret;
  }

  /**
   * @param sID
   *        Case ID.
   * @return The case with that ID or <code>null</code>.
   */
  @Nullable
  public static ScalingCase getCaseOfID (@Nullable final String sID)
  {
    return getAllCases ().findFirst (x -> x.id ().equals (sID));
  }
}
