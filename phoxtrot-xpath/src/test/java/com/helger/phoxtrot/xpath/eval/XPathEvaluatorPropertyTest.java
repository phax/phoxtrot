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
package com.helger.phoxtrot.xpath.eval;

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

import com.helger.base.wrapper.Wrapper;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.XPathPropertyTestHelper;
import com.helger.phoxtrot.xpath.ast.ExprPrinter;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.unittest.property.ChoiceSequence;
import com.helger.unittest.property.Generators;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests for the optimised evaluation paths of
 * {@link XPathEvaluator} (early exit, the name index, step unions,
 * focus-independent predicates, name predicates and loop-invariant calls).
 * Each optimised expression is compared on random documents with an
 * equivalent expression that is written so that the optimisation does not
 * apply: both must raise the same error or return the same items.
 *
 * @author Philip Helger
 */
public final class XPathEvaluatorPropertyTest
{
  /** Relative and absolute paths, with and without predicates */
  private static final String [] PATHS = { "@x",
                                           "@*",
                                           "@p:x",
                                           "@zz",
                                           "attribute::node()",
                                           "b",
                                           "p:a",
                                           "text()",
                                           "comment()",
                                           "node()",
                                           "self::a",
                                           "//a",
                                           "//b",
                                           "//p:a",
                                           "//d:a",
                                           "//zz",
                                           "//*",
                                           "//a/b",
                                           "//a//c",
                                           "/*/a",
                                           "a",
                                           "*",
                                           ".//b",
                                           "//@x",
                                           "//@p:x",
                                           "//a/@y",
                                           "//text()",
                                           "//comment()",
                                           "//processing-instruction()",
                                           "//a[2]",
                                           "//b[@x]",
                                           "//*[@y = '1']",
                                           "(//a)[1]",
                                           "//a[last()]",
                                           "//c/..",
                                           "//a/ancestor::b",
                                           "descendant::b[1]",
                                           "//b/following-sibling::a",
                                           "//a/preceding::c",
                                           "//node()",
                                           "child::node()",
                                           "//b[a]/c",
                                           "//a[b][2]",
                                           "//zz/a",
                                           "(//zz | //a)/b",
                                           // Depth-first existence: child, attribute and self steps after the first
                                           "/*/a/b",
                                           "/*/a/b/@x",
                                           "a/b/c",
                                           "a/b[2]/c",
                                           "a/b[last()]/c",
                                           "*/*[@x]/c",
                                           "//a/b/c",
                                           "//a/b[1]/@y",
                                           "//b/self::*/a[last()]/*",
                                           "a/@x",
                                           "ancestor::*/b/a",
                                           // Depth-first with boolean predicates tested on the visited nodes
                                           "/*/a[@x]/b[c]/@y",
                                           "//a[@y = '1']/*[not(@x)]",
                                           "a[b and @x]/b[2]" };

  /** Element names as name test and as the QName constructor of the reference */
  private static final String [] [] ELEMENT_NAMES = { { "a", "QName('', 'a')" },
                                                      { "b", "QName('', 'b')" },
                                                      { "c", "QName('', 'c')" },
                                                      { "p:a", "QName('urn:p', 'a')" },
                                                      { "p:b", "QName('urn:p', 'b')" },
                                                      { "d:a", "QName('urn:d', 'a')" },
                                                      { "zz", "QName('', 'zz')" },
                                                      { "p:zz", "QName('urn:p', 'zz')" } };

  private static final String [] [] ATTRIBUTE_NAMES = { { "x", "QName('', 'x')" },
                                                        { "y", "QName('', 'y')" },
                                                        { "p:x", "QName('urn:p', 'x')" },
                                                        { "zz", "QName('', 'zz')" } };

  /** The keys of the maps of {@link #testConstantMaps()}: strings and integers */
  private static final String [] MAP_KEYS = { "'a'", "'b'", "'c'", "1", "2" };

  /**
   * The values of the maps of {@link #testConstantMaps()}: function references (focus-dependent
   * ones too) and literals
   */
  private static final String [] MAP_VALUES = { "abs#1", "round#1", "string#1", "name#0", "position#0", "last#0", "1", "'v'" };

  /**
   * Pairs of an expression using the name index and a reference without name
   * tests; <code>{N}</code>/<code>{M}</code> are element name tests,
   * <code>{QN}</code>/<code>{QM}</code> their QNames, <code>{A}</code> an
   * attribute name test and <code>{QA}</code> its QName.
   */
  private static final String [] [] NAME_INDEX_PAIRS = { { "//{N}", "root(.)/descendant::*[node-name(.) eq {QN}]" },
                                                         { ".//{N}", "descendant::*[node-name(.) eq {QN}]" },
                                                         { "descendant::{N}", "descendant::*[node-name(.) eq {QN}]" },
                                                         { "{N}", "*[node-name(.) eq {QN}]" },
                                                         { "{N}[2]", "*[node-name(.) eq {QN}][2]" },
                                                         { "//{N}[1]",
                                                           "root(.)/descendant-or-self::node()/*[node-name(.) eq {QN}][1]" },
                                                         { "//{N}/{M}",
                                                           "root(.)/descendant::*[node-name(.) eq {QN}]/*[node-name(.) eq {QM}]" },
                                                         { "//{N}//{M}",
                                                           "root(.)/descendant::*[node-name(.) eq {QN}]/descendant::*[node-name(.) eq {QM}]" },
                                                         { "count(//{N})", "count(root(.)/descendant::*[node-name(.) eq {QN}])" },
                                                         { "//@{A}", "root(.)/descendant::*/@*[node-name(.) eq {QA}]" },
                                                         { ".//@{A}", "descendant-or-self::*/@*[node-name(.) eq {QA}]" },
                                                         { "@{A}", "@*[node-name(.) eq {QA}]" },
                                                         { "//{N}/@{A}",
                                                           "root(.)/descendant::*[node-name(.) eq {QN}]/@*[node-name(.) eq {QA}]" },
                                                         { "//{N} | //{M}",
                                                           "root(.)/descendant::*[node-name(.) eq {QN} or node-name(.) eq {QM}]" },
                                                         { "(//{N})[last()]", "(root(.)/descendant::*[node-name(.) eq {QN}])[last()]" },
                                                         { "exists(//{N}/{M})",
                                                           "count(root(.)/descendant::*[node-name(.) eq {QN}]/*[node-name(.) eq {QM}]) gt 0" },
                                                         // The preceding and following axes from the index, and their early exit
                                                         { "preceding::{N}", "preceding::*[node-name(.) eq {QN}]" },
                                                         { "following::{N}", "following::*[node-name(.) eq {QN}]" },
                                                         { "preceding::{N}[1]", "preceding::*[node-name(.) eq {QN}][1]" },
                                                         { "following::{N}[last()]", "following::*[node-name(.) eq {QN}][last()]" },
                                                         { "string-join(reverse(preceding::{N}) ! name(), ',')",
                                                           "string-join(reverse(preceding::*[node-name(.) eq {QN}]) ! name(), ',')" },
                                                         { "//@*/preceding::{N}", "root(.)/descendant::*/@*/preceding::*[node-name(.) eq {QN}]" },
                                                         { "//@*/following::{N}", "root(.)/descendant::*/@*/following::*[node-name(.) eq {QN}]" },
                                                         { "//text()/following::{N}/{M}",
                                                           "root(.)/descendant::text()/following::*[node-name(.) eq {QN}]/*[node-name(.) eq {QM}]" },
                                                         { "//namespace::*/preceding::{N}",
                                                           "root(.)/descendant::*/namespace::*/preceding::*[node-name(.) eq {QN}]" },
                                                         { "exists(preceding::{N})", "count(preceding::*[node-name(.) eq {QN}]) gt 0" },
                                                         { "exists(preceding::*)", "count(preceding::node()[self::*]) gt 0" },
                                                         { "exists(following::node())", "count(following::node()) gt 0" },
                                                         { "exists(//@*/following::comment())", "count(root(.)/descendant::*/@*/following::comment()) gt 0" },
                                                         { "empty(preceding::text())", "count(preceding::text()) eq 0" },
                                                         { "//*[exists(preceding::*)]", "root(.)/descendant::*[count(preceding::node()[self::*]) gt 0]" },
                                                         { "//@*[empty(following::{N})]",
                                                           "root(.)/descendant::*/@*[count(following::*[node-name(.) eq {QN}]) eq 0]" } };

  /** Pairs of a step union and the equivalent expression without union */
  private static final String [] [] STEP_UNION_PAIRS = { { "@*|node()", "(@*, node())" },
                                                         { "node()|@*", "(@*, node())" },
                                                         { "*|comment()", "node()[self::* or self::comment()]" },
                                                         { "text()|*", "node()[self::text() or self::*]" },
                                                         { "@*|*|comment()|processing-instruction()",
                                                           "(@*, node()[self::* or self::comment() or self::processing-instruction()])" },
                                                         { "processing-instruction()|text()", "node()[self::processing-instruction() or self::text()]" },
                                                         { "@node()|node()", "(@*, node())" },
                                                         { "processing-instruction('t')|*", "node()[self::processing-instruction('t') or self::*]" },
                                                         { "@x|@y", "@*[node-name(.) = (QName('', 'x'), QName('', 'y'))]" },
                                                         { "a|@*", "(@*, *[node-name(.) eq QName('', 'a')])" },
                                                         { "p:a|b|processing-instruction()",
                                                           "node()[node-name(.) = (QName('urn:p', 'a'), QName('', 'b')) or self::processing-instruction()]" },
                                                         { "root(.)/descendant-or-self::node()/(@*|node())",
                                                           "(root(.)/descendant-or-self::node()/@*, root(.)/descendant-or-self::node()/node())/." },
                                                         { "count(//(@*|node()))", "count(//@*) + count(//node())" } };

  /** Sequences a predicate is applied to */
  private static final String [] FILTERED = { "//*",
                                              "//a",
                                              "child::node()",
                                              "//@*",
                                              "(1 to 7)",
                                              "('a', 'b', 'c')",
                                              "//text()",
                                              "descendant::*",
                                              "(//b, //a)" };

  /** Predicates that are focus-independent; only <code>$v</code> and <code>$w</code> vary */
  private static final String [] FOCUS_INDEPENDENT_PREDICATES = { "$v",
                                                                  "$v + 0",
                                                                  "abs($v)",
                                                                  "$v[1]",
                                                                  "floor($v)",
                                                                  "($v, 1)[1]",
                                                                  "string-length($w)",
                                                                  "count($w)",
                                                                  "exists($w)",
                                                                  "$v = 2",
                                                                  "$w",
                                                                  "not($v)",
                                                                  "round($v) - 1" };

  /** Values for <code>$v</code> and <code>$w</code> */
  private static final IGenerator <XdmSequence> VALUES = Generators.oneOf (Generators.ints (-1, 8)
                                                                                     .map (x -> XdmSequence.of (XdmAtomic.integer (x.longValue ()))),
                                                                           Generators.of (XdmSequence.EMPTY,
                                                                                          XdmSequence.of (XdmAtomic.decimal (new BigDecimal ("2.0"))),
                                                                                          XdmSequence.of (XdmAtomic.decimal (new BigDecimal ("1.5"))),
                                                                                          XdmSequence.of (XdmAtomic.dbl (2.0)),
                                                                                          XdmSequence.of (XdmAtomic.dbl (Double.NaN)),
                                                                                          XdmSequence.of (XdmAtomic.dbl (Double.POSITIVE_INFINITY)),
                                                                                          XdmSequence.of (XdmAtomic.flt (3.0f)),
                                                                                          XdmSequence.of (XdmAtomic.string ("")),
                                                                                          XdmSequence.of (XdmAtomic.string ("ab")),
                                                                                          XdmSequence.of (XdmAtomic.untyped ("2")),
                                                                                          XdmSequence.of (XdmAtomic.bool (true)),
                                                                                          XdmSequence.of (XdmAtomic.bool (false)),
                                                                                          XdmSequence.of (XdmAtomic.integer (1),
                                                                                                          XdmAtomic.integer (2)),
                                                                                          XdmSequence.of (XdmAtomic.string ("a"),
                                                                                                          XdmAtomic.integer (3))));

  /**
   * Name predicates as written (with <code>{V}</code> for the compared value)
   * and the same predicate with the name accessors replaced by expressions
   * over <code>node-name(.)</code> of the same type.
   */
  private static final String [] NAME_PREDICATES = { "name() = {V}",
                                                     "name() eq {V}",
                                                     "{V} = name()",
                                                     "local-name() = {V}",
                                                     "local-name() eq {V}",
                                                     "namespace-uri() = {V}",
                                                     "namespace-uri() eq {V}",
                                                     "local-name() = {V} and namespace-uri() = 'urn:p'",
                                                     "name() = {V} and local-name() = 'a'",
                                                     "name() != {V}" };

  private static final String [] NAME_VALUES = { "'a'",
                                                 "'p:a'",
                                                 "'x'",
                                                 "'pi'",
                                                 "'urn:p'",
                                                 "'urn:d'",
                                                 "''",
                                                 "xs:untypedAtomic('a')",
                                                 "xs:untypedAtomic('urn:p')",
                                                 "xs:anyURI('urn:p')",
                                                 "('a', 'b')",
                                                 "('urn:p', '')",
                                                 "()",
                                                 "1",
                                                 "$v",
                                                 "$w" };

  /** Values for <code>$v</code> and <code>$w</code> in name predicates */
  private static final IGenerator <XdmSequence> NAME_VARIABLE_VALUES = Generators.of (XdmSequence.EMPTY,
                                                                                      XdmSequence.of (XdmAtomic.string ("a")),
                                                                                      XdmSequence.of (XdmAtomic.string ("p:b")),
                                                                                      XdmSequence.of (XdmAtomic.untyped ("b")),
                                                                                      XdmSequence.of (XdmAtomic.anyUri ("urn:p")),
                                                                                      XdmSequence.of (XdmAtomic.string ("a"),
                                                                                                      XdmAtomic.string ("c")),
                                                                                      XdmSequence.of (XdmAtomic.integer (1)));

  private static final String [] NAME_CANDIDATES = { "//node()", "//*", "child::node()", "//@*", "(//*, //@*)" };

  /**
   * Predicates that compare a string of the candidate (attribute, child elements, the candidate
   * itself, <code>fn:string</code> of these) with a value that is the same for every candidate,
   * with <code>{V}</code> for the value, and two existence predicates.
   */
  private static final String [] STRING_PREDICATES = { "@x = {V}",
                                                       "@x eq {V}",
                                                       "{V} = @x",
                                                       "@p:x = {V}",
                                                       "a = {V}",
                                                       "p:b = {V}",
                                                       ". = {V}",
                                                       ". eq {V}",
                                                       "string(@x) = {V}",
                                                       "string(@y) eq {V}",
                                                       "string() = {V}",
                                                       "string(.) eq {V}",
                                                       "@x = {V} and . = 'a'",
                                                       "@x != {V}",
                                                       "@x",
                                                       "a" };

  private static final String [] STRING_VALUES = { "'1'",
                                                   "'a'",
                                                   "''",
                                                   "' '",
                                                   "xs:untypedAtomic('a')",
                                                   "xs:anyURI('a')",
                                                   "xs:token('a')",
                                                   "1",
                                                   "('1', 'a')",
                                                   "()",
                                                   "$v",
                                                   "substring($v, 2)",
                                                   "concat($v, '')",
                                                   "error()",
                                                   "//@y" };

  private static final String [] STRING_CANDIDATES = { "//node()", "//*", "//@*", "(//*, //@*)", "(//*, 1)" };

  /**
   * Comparisons of <code>position()</code> with a value that is the same for every candidate
   * (position predicates, see <code>XPathEvaluator._getPositionRange</code>); <code>{B}</code> is
   * one of {@link #POSITION_BOUNDS}.
   */
  private static final String [] POSITION_PREDICATES = { "position() > {B}",
                                                         "position() <= {B}",
                                                         "position() ge {B}",
                                                         "position() lt {B}",
                                                         "{B} < position()",
                                                         "{B} ge position()",
                                                         "position() = {B} to 3",
                                                         "position() = 2 to {B}" };

  /** The other operands of {@link #POSITION_PREDICATES}, with $v of {@link #VALUES}. */
  private static final String [] POSITION_BOUNDS = { "1", "0", "2.5", "$v", "count(//*) idiv 2", "(1, $v)", "()", "'1'" };

  /** The sequences the position predicates select from: filters and steps, in forward and reverse axis order. */
  private static final String [] POSITION_CANDIDATES = { "(//node())[#]",
                                                         "(//*, //@*)[#]",
                                                         "//*/node()[#]",
                                                         "//*/preceding-sibling::node()[#]",
                                                         "//*/ancestor::*[#]",
                                                         "(1 to 9)[#]",
                                                         "//*[#][1]",
                                                         "exists(//*[#])" };

  /**
   * Expressions with built-in calls in loops that the run memo keeps
   * (<code>CallMemo</code>), each with a reference whose arguments are passed
   * through an inline function, which makes the calls ineligible.
   */
  /**
   * Operands of the <code>fn:generate-id</code> comparisons, with empty arguments, the context
   * node, single nodes and errors (more than one node, a variable that holds no node)
   */
  private static final String [] GENERATE_ID_OPERANDS = { "generate-id()",
                                                          "generate-id(.)",
                                                          "generate-id(..)",
                                                          "generate-id(())",
                                                          "generate-id(//zz)",
                                                          "generate-id((//a)[1])",
                                                          "generate-id((//*)[last()])",
                                                          "generate-id(@x)",
                                                          "generate-id(//a)",
                                                          "generate-id($v)",
                                                          "generate-id(root())" };

  private static final String [] GENERATE_ID_OPERATORS = { " = ", " != ", " eq ", " ne ", " lt " };

  /**
   * Operands compared with string literals (see {@link #LITERAL_STRINGS}): strings, untyped values,
   * nodes and values the string comparison must leave to the generic one.
   */
  /**
   * @return A literal list long enough for the hash set of the string comparison with literals,
   *         with duplicates and the values of the documents.
   */
  @NonNull
  private static String _getLongLiteralList ()
  {
    final StringBuilder aSB = new StringBuilder ("('a', '1', '', 'a'");
    for (int i = 0; i < 70; ++i)
      aSB.append (", 'x").append (i).append ('\'');
    return aSB.append (')').toString ();
  }

  private static final String [] LITERAL_OPERANDS = { "@x",
                                                      "normalize-space(@x)",
                                                      "upper-case(string(.))",
                                                      "a",
                                                      "*",
                                                      "text()",
                                                      ".",
                                                      "$v",
                                                      "$w",
                                                      "(@x, 1)",
                                                      "data(@x)",
                                                      "xs:anyURI('a')",
                                                      "xs:token(' a ')",
                                                      "1",
                                                      "()",
                                                      "comment()",
                                                      "error()" };

  /** Literals of only xs:string items, compared with {@link #LITERAL_OPERANDS}. */
  private static final String [] LITERAL_STRINGS = { "'a'",
                                                     "'1'",
                                                     "''",
                                                     "' a '",
                                                     "('a', 'b')",
                                                     "('1', 'x', '')",
                                                     _getLongLiteralList () };

  private static final String [] [] LOOP_INVARIANT_PAIRS = { { "let $a := //* return for $x in //* return count($a[@x = $x/@y])",
                                                               "let $a := //* return for $x in //* return count((function ($q) { $q })($a)[@x = $x/@y])" },
                                                             { "let $a := //@* return for $x in (1, 2) return string-join($a[. = $v] ! string(), ',')",
                                                               "let $a := //@* return for $x in (1, 2) return string-join((function ($q) { $q })($a)[. = $v] ! string(), ',')" },
                                                             { "for $x in //* return count($x//a)",
                                                               "for $x in //* return count((function ($q) { $q })($x//a))" },
                                                             { "for $x in //* return string-join($x/@* ! string(.), ',')",
                                                               "for $x in //* return string-join((function ($q) { $q })($x/@* ! string(.)), ',')" },
                                                             { "for $x in (0, 1, 2, 3) return count(//*[count(*) ge $x])",
                                                               "for $x in (0, 1, 2, 3) return count((function ($q) { $q })(//*[count(*) ge $x]))" },
                                                             { "for $x in //* return for $y in $x/* return count($y/*) + count($x/*)",
                                                               "for $x in //* return for $y in $x/* return count((function ($q) { $q })($y/*)) + count((function ($q) { $q })($x/*))" },
                                                             { "some $x in //* satisfies count($x/*) eq 2",
                                                               "some $x in //* satisfies count((function ($q) { $q })($x/*)) eq 2" },
                                                             { "for $x in //* return (count($x/*), count($x/*))",
                                                               "for $x in //* return (count((function ($q) { $q })($x/*)), count((function ($q) { $q })($x/*)))" },
                                                             { "for $x in //* return for $x in ($x, $x/*) return count($x/*)",
                                                               "for $x in //* return for $x in ($x, $x/*) return count((function ($q) { $q })($x/*))" },
                                                             { "for $x in //* return let $x := $x/.. return count($x/*)",
                                                               "for $x in //* return let $x := $x/.. return count((function ($q) { $q })($x/*))" },
                                                             { "for $x in //*, $y in $x/* return count($y/..//*)",
                                                               "for $x in //*, $y in $x/* return count((function ($q) { $q })($y/..//*))" },
                                                             { "for $x in //* return count(.//a)",
                                                               "for $x in //* return count((function ($q) { $q })(.//a))" },
                                                             { "//*/count(.//b)", "//*/count((function ($q) { $q })(.//b))" },
                                                             { "for $x in //* return $x/string-length(string(.))",
                                                               "for $x in //* return $x/string-length((function ($q) { $q })(string(.)))" },
                                                             { "for $x in //*, $i in (1, 2) return count($x/node()[$i])",
                                                               "for $x in //*, $i in (1, 2) return count((function ($q) { $q })($x/node()[$i]))" },
                                                             { "every $x in //* satisfies every $y in $x/* satisfies count($y//*) lt count($x//*)",
                                                               "every $x in //* satisfies every $y in $x/* satisfies count((function ($q) { $q })($y//*)) lt count((function ($q) { $q })($x//*))" },
                                                             { "for $x in //* return count($x/*) + count($v)",
                                                               "for $x in //* return count((function ($q) { $q })($x/*)) + count((function ($q) { $q })($v))" },
                                                             // Filters whose predicates read position() and last() of their items (the reference wraps
                                                             // the primary expression, which makes the filter ineligible)
                                                             { "for $x in //* return ($x/*)[last()] ! name()",
                                                               "for $x in //* return ((function ($q) { $q })($x/*))[last()] ! name()" },
                                                             { "for $i in (1, 2, 3) return string-join(($v, //*)[position() le $i] ! string(), ',')",
                                                               "for $i in (1, 2, 3) return string-join(((function ($q) { $q })(($v, //*)))[position() le $i] ! string(), ',')" },
                                                             { "for $x in //* return count(($x//*)[*[last()]][position() ne last()])",
                                                               "for $x in //* return count(((function ($q) { $q })($x//*))[*[last()]][position() ne last()])" },
                                                             { "//*[. is (ancestor::*)[last()]]", "//*[. is ((function ($q) { $q })(ancestor::*))[last()]]" },
                                                             { "//*[(//*)[position() = last() - 1] is .]",
                                                               "//*[((function ($q) { $q })(//*))[position() = last() - 1] is .]" },
                                                             { "//*[. << (//*)[last()]]", "//*[. << ((function ($q) { $q })(//*))[last()]]" },
                                                             // A call that reads the outer position() is no filter predicate: never kept
                                                             { "(//*, //*) ! concat(name(), position())",
                                                               "(//*, //*) ! concat(name(), (function ($q) { $q })(position()))" },
                                                             { "(//*, //*) ! count(*[position() lt 3]) + last()",
                                                               "(//*, //*) ! count(*[position() lt 3]) + (function ($q) { $q })(last())" },
                                                             { "//* ! concat(name(/*), position())",
                                                               "//* ! concat(name(/*), (function ($q) { $q })(position()))" },
                                                             { "//*[count(//*[position() le 2]) + position() gt 3]",
                                                               "//*[count(//*[position() le 2]) + (function ($q) { $q })(position()) gt 3]" },
                                                             // Absolute paths: kept per root of the context node
                                                             { "//*[. << (//*)[last()]]", "//*[. << (function ($q) { $q })((//*)[last()])]" },
                                                             { "//node()[count(//a) gt count(*)]",
                                                               "//node()[count((function ($q) { $q })(//a)) gt count(*)]" },
                                                             { "(., parse-xml('<r><a/><a/></r>'), parse-xml('<s><a/></s>'))//a ! count(//a)",
                                                               "(., parse-xml('<r><a/><a/></r>'), parse-xml('<s><a/></s>'))//a ! count((function ($q) { $q })(//a))" },
                                                             { "(., parse-xml('<r><a x=\"1\"/><a/></r>'))//@* ! count(//a[@x = $v])",
                                                               "(., parse-xml('<r><a x=\"1\"/><a/></r>'))//@* ! count((function ($q) { $q })(//a[@x = $v]))" },
                                                             { "(1, 2, .) ! count(//a)", "(1, 2, .) ! count((function ($q) { $q })(//a))" } };

  /**
   * Steps on the self and parent axes as written and as a filter expression that defeats the
   * direct test of the one candidate (<code>(parent::a)[@x]</code>): <code>{S}</code> is the step,
   * <code>{N}</code> an element name test.
   */
  private static final String [] SELF_PARENT_TEMPLATES = { "exists({S})",
                                                           "//node()[{S}]",
                                                           "//@*[{S}]",
                                                           "(/, //node(), //@*) ! boolean({S})",
                                                           "(/, //node(), //@*) ! not({S})",
                                                           "//*[not({S})]" };

  /** The steps of {@link #SELF_PARENT_TEMPLATES}: axis and node test, then the predicates */
  private static final String [] [] SELF_PARENT_STEPS = { { "self::{N}", "" },
                                                          { "parent::{N}", "" },
                                                          { "parent::*", "" },
                                                          { "parent::node()", "" },
                                                          { "self::text()", "" },
                                                          { "parent::document-node()", "" },
                                                          { "self::{N}", "[@x]" },
                                                          { "parent::{N}", "[@y = '1']" },
                                                          { "parent::*", "[not(parent::*)]" },
                                                          { "parent::{N}", "[parent::*[not(parent::*)]]" },
                                                          { "self::*", "[1]" },
                                                          { "parent::*", "[2]" },
                                                          { "parent::node()", "[last()]" },
                                                          { "self::{N}", "[position() = 1][@x]" },
                                                          { "parent::*", "[xs:integer(@x) = 1]" } };

  /**
   * The operands of the disjunctions of {@link #testNameDispatchedDisjunction()}:
   * <code>{S:axis:name:predicates}</code> is a step on the self or parent axis (written as a filter
   * expression in the reference), <code>{N}</code>, <code>{M}</code> and <code>{K}</code> element
   * name tests. Some raise an error for an attribute value that is no integer.
   */
  private static final String [] DISJUNCTION_OPERANDS = { "{S:self:{N}:}",
                                                          "{S:self:{N}:} and @x",
                                                          "({S:self:{N}:} and {S:parent:{M}:[not(parent::*)]})",
                                                          "{S:parent:{N}:}",
                                                          "{S:parent:{N}:[@y = '1']}",
                                                          "({S:self:{N}:} and ({S:parent:{M}:[parent::{K}]} or not(parent::*)))",
                                                          "@x = '1'",
                                                          "xs:integer(@x) = 1",
                                                          "{S:self:{N}:} and xs:integer(@x) = 1",
                                                          "{S:parent:{N}:[xs:integer(@y) = 2]}",
                                                          "self::*",
                                                          "self::text()",
                                                          "{S:self:{N}:[2]}",
                                                          "{S:parent:{N}:[1]}",
                                                          "({S:self:{N}:} or {S:parent:{M}:})" };

  private static final String [] RANDOM_LEAVES = { "1",
                                                   "2.5",
                                                   "'a'",
                                                   "''",
                                                   "true()",
                                                   "()",
                                                   "xs:double('NaN')",
                                                   "xs:untypedAtomic('1')",
                                                   ".",
                                                   "$v",
                                                   "map { 'a' : 1 }",
                                                   "[1, 2]" };
  private static final String [] RANDOM_FUNCTIONS = { "count",
                                                      "exists",
                                                      "empty",
                                                      "not",
                                                      "boolean",
                                                      "string",
                                                      "data",
                                                      "distinct-values",
                                                      "reverse",
                                                      "head",
                                                      "tail",
                                                      "sum",
                                                      "name",
                                                      "number",
                                                      "normalize-space",
                                                      "zero-or-one",
                                                      "exactly-one",
                                                      "root" };
  private static final String [] RANDOM_OPERATORS = { " = ",
                                                      " != ",
                                                      " < ",
                                                      " eq ",
                                                      " + ",
                                                      " - ",
                                                      " and ",
                                                      " or ",
                                                      " | ",
                                                      " except ",
                                                      ", ",
                                                      " ! ",
                                                      "/",
                                                      " is ",
                                                      " << " };
  private static final String [] RANDOM_PREDICATES = { "[1]", "[last()]", "[2]", "[. = 'a']", "[@x]", "[b]", "[position() lt 3]" };

  private static void _appendRandomExprRecursive (@NonNull final ChoiceSequence aChoices,
                                                  @NonNull final StringBuilder aSB,
                                                  final int nDepth)
  {
    // The depth limit keeps the expressions small
    final int nKind = nDepth >= 3 ? (int) aChoices.draw (1) : (int) aChoices.draw (7);
    switch (nKind)
    {
      case 0:
        aSB.append (PATHS[(int) aChoices.draw (PATHS.length - 1)]);
        break;
      case 1:
        aSB.append (RANDOM_LEAVES[(int) aChoices.draw (RANDOM_LEAVES.length - 1)]);
        break;
      case 2:
        aSB.append (RANDOM_FUNCTIONS[(int) aChoices.draw (RANDOM_FUNCTIONS.length - 1)]).append ('(');
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append (')');
        break;
      case 3:
        // Both operands in parentheses, so that "/" is always followed by a step
        aSB.append ("((");
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append (')').append (RANDOM_OPERATORS[(int) aChoices.draw (RANDOM_OPERATORS.length - 1)]).append ('(');
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append ("))");
        break;
      case 4:
        aSB.append ('(');
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append (')').append (RANDOM_PREDICATES[(int) aChoices.draw (RANDOM_PREDICATES.length - 1)]);
        break;
      case 5:
        aSB.append ("(if (");
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append (") then ");
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append (" else ");
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append (')');
        break;
      case 6:
        aSB.append ("(for $x in ");
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append (" return ($x, ");
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append ("))");
        break;
      default:
        aSB.append ("(some $x in ");
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append (" satisfies ");
        _appendRandomExprRecursive (aChoices, aSB, nDepth + 1);
        aSB.append (')');
        break;
    }
  }

  /** Random expressions over paths, literals, functions, operators, predicates and clauses */
  private static final IGenerator <String> RANDOM_EXPRESSIONS = aChoices -> {
    final StringBuilder aSB = new StringBuilder ();
    _appendRandomExprRecursive (aChoices, aSB, 0);
    return aSB.toString ();
  };

  private final XPathPropertyTestHelper m_aHelper = new XPathPropertyTestHelper ();

  /**
   * @return The document or, depending on the selector, one of its elements
   *         as context item.
   */
  @NonNull
  private IXdmItem _getContextItem (@NonNull final IXdmNode aDoc, final int nSelector)
  {
    final XdmSequence aElements = m_aHelper.eval ("//*", aDoc);
    if (nSelector == 0)
      return aDoc;
    return aElements.get ((nSelector - 1) % aElements.size ());
  }

  @NonNull
  private static String _fill (@NonNull final String sTemplate,
                               final String @NonNull [] aN,
                               final String @NonNull [] aM,
                               final String @NonNull [] aA)
  {
    return sTemplate.replace ("{QN}", aN[1])
                    .replace ("{QM}", aM[1])
                    .replace ("{QA}", aA[1])
                    .replace ("{N}", aN[0])
                    .replace ("{M}", aM[0])
                    .replace ("{A}", aA[0]);
  }

  /**
   * Existence and the effective boolean value of a path (early exit, also from
   * the name index) agree with a test of its full count: <code>exists</code>,
   * <code>empty</code>, <code>boolean</code>, <code>not</code>, conditions,
   * quantifiers, predicates and
   * {@link CompiledXPath#evaluateEffectiveBooleanValue}.
   */
  @Test
  public void testExistenceMatchesCount ()
  {
    new PropertyChecker ().setTries (150)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.of (PATHS),
                                   Generators.ints (0, 20),
                                   (sXml, sPath, aSelector) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final IXdmItem aCtx = _getContextItem (aDoc, aSelector.intValue ());
                                     final String sCount = "count(" + sPath + ")";
                                     m_aHelper.assertEquivalent ("exists(" + sPath + ")", sCount + " gt 0", aCtx);
                                     m_aHelper.assertEquivalent ("empty(" + sPath + ")", sCount + " eq 0", aCtx);
                                     m_aHelper.assertEquivalent ("boolean(" + sPath + ")", sCount + " gt 0", aCtx);
                                     m_aHelper.assertEquivalent ("not(" + sPath + ")", sCount + " eq 0", aCtx);
                                     m_aHelper.assertEquivalent ("if (" + sPath + ") then 1 else 0",
                                                                 "if (" + sCount + " gt 0) then 1 else 0",
                                                                 aCtx);
                                     m_aHelper.assertEquivalent ("some $n in " + sPath + " satisfies true()",
                                                                 sCount + " gt 0",
                                                                 aCtx);
                                     m_aHelper.assertEquivalent ("(" + sPath + ") and true()", sCount + " gt 0", aCtx);
                                     m_aHelper.assertEquivalent ("//*[" + sPath + "]", "//*[" + sCount + " gt 0]", aCtx);

                                     final CompiledXPath aXPath = m_aHelper.compile (sPath);
                                     final boolean bExpected = ((XdmAtomic) m_aHelper.eval (sCount + " gt 0", aCtx).get (0)).getBoolean ();
                                     assertEquals (sPath,
                                                   Boolean.valueOf (bExpected),
                                                   Boolean.valueOf (aXPath.evaluateEffectiveBooleanValue (aXPath.createDynamicContext ()
                                                                                                                .withFocus (aCtx,
                                                                                                                            1,
                                                                                                                            1))));
                                   });
  }

  /**
   * Named child, descendant and attribute steps (answered from the name
   * indexes of the document) select the same nodes in the same order as a
   * wildcard step filtered by <code>node-name</code>, also for names the
   * document does not contain.
   */
  @Test
  public void testNameIndexMatchesWildcard ()
  {
    new PropertyChecker ().setTries (150)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.of (NAME_INDEX_PAIRS),
                                   Generators.lists (Generators.ints (0, 7), 3, 3),
                                   Generators.ints (0, 20),
                                   (sXml, aPair, aNames, aSelector) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final IXdmItem aCtx = _getContextItem (aDoc, aSelector.intValue ());
                                     final String [] aN = ELEMENT_NAMES[aNames.get (0).intValue ()];
                                     final String [] aM = ELEMENT_NAMES[aNames.get (1).intValue ()];
                                     final String [] aA = ATTRIBUTE_NAMES[aNames.get (2).intValue () % ATTRIBUTE_NAMES.length];
                                     m_aHelper.assertEquivalent (_fill (aPair[0], aN, aM, aA),
                                                                 _fill (aPair[1], aN, aM, aA),
                                                                 aCtx);
                                   });
  }

  /**
   * A union of predicate-free attribute and child steps (evaluated in one pass
   * per axis) returns the nodes of both steps in document order without
   * duplicates.
   */
  @Test
  public void testStepUnionMatchesSequence ()
  {
    new PropertyChecker ().setTries (150)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.of (STEP_UNION_PAIRS),
                                   Generators.ints (0, 20),
                                   (sXml, aPair, aSelector) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final IXdmItem aCtx = _getContextItem (aDoc, aSelector.intValue ());
                                     m_aHelper.assertEquivalent (aPair[0], aPair[1], aCtx);
                                   });
  }

  /**
   * A focus-independent predicate (evaluated once per step) selects the same
   * items as the predicate evaluated per item with the rule of XPath 3.1
   * section 3.3.2: a single numeric value is compared with the position,
   * anything else gives its effective boolean value. Errors must be the same.
   */
  @Test
  public void testFocusIndependentPredicates ()
  {
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.lists (Generators.ints (0, 100), 2, 2),
                                   VALUES,
                                   VALUES,
                                   (sXml, aChoice, aV, aW) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final String sSeq = FILTERED[aChoice.get (0).intValue () % FILTERED.length];
                                     final String sPred = FOCUS_INDEPENDENT_PREDICATES[aChoice.get (1).intValue () %
                                                                                       FOCUS_INDEPENDENT_PREDICATES.length];
                                     final String sReference = "(let $q := " +
                                                               sPred +
                                                               " return if ($q instance of xs:numeric) then position() eq $q else boolean($q))";
                                     m_aHelper.assertEquivalent (sSeq + "[" + sPred + "]",
                                                                 sSeq + "[" + sReference + "]",
                                                                 aDoc,
                                                                 aV,
                                                                 aW);
                                     m_aHelper.assertEquivalent ("count(" + sSeq + "[" + sPred + "][1])",
                                                                 "count(" + sSeq + "[" + sReference + "][position() eq 1])",
                                                                 aDoc,
                                                                 aV,
                                                                 aW);
                                     m_aHelper.assertEquivalent ("exists(" + sSeq + "[" + sPred + "])",
                                                                 "count(" + sSeq + "[" + sReference + "]) gt 0",
                                                                 aDoc,
                                                                 aV,
                                                                 aW);
                                   });
  }

  /**
   * A predicate comparing <code>name()</code>, <code>local-name()</code> or
   * <code>namespace-uri()</code> with a value (tested as strings) selects the
   * same nodes as the comparison with expressions of the same type over
   * <code>node-name(.)</code>, and raises the same errors.
   */
  @Test
  public void testNamePredicates ()
  {
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.lists (Generators.ints (0, 100), 3, 3),
                                   NAME_VARIABLE_VALUES,
                                   NAME_VARIABLE_VALUES,
                                   (sXml, aChoice, aV, aW) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final String sCandidates = NAME_CANDIDATES[aChoice.get (0).intValue () % NAME_CANDIDATES.length];
                                     final String sPred = NAME_PREDICATES[aChoice.get (1).intValue () % NAME_PREDICATES.length].replace ("{V}",
                                                                                                                                         NAME_VALUES[aChoice.get (2)
                                                                                                                                                            .intValue () %
                                                                                                                                                     NAME_VALUES.length]);
                                     final String sReference = sPred.replace ("namespace-uri()",
                                                                              "(namespace-uri-from-QName(node-name(.)), xs:anyURI(''))[1]")
                                                                    .replace ("local-name()",
                                                                              "string(local-name-from-QName(node-name(.)))")
                                                                    .replace ("name()", "string(node-name(.))");
                                     m_aHelper.assertEquivalent (sCandidates + "[" + sPred + "]",
                                                                 sCandidates + "[" + sReference + "]",
                                                                 aDoc,
                                                                 aV,
                                                                 aW);
                                   });
  }

  /**
   * A predicate that compares a string of the candidate with a value that is the same for every
   * candidate (evaluated once per filter and compared as strings, see
   * <code>XPathEvaluator._isCandidatePredicateTrue</code>) and an existence predicate
   * <code>[@x]</code> give the same results and errors as the same predicate in a form that takes
   * the generic evaluation, also when the value raises an error.
   */
  @Test
  public void testStringPredicates ()
  {
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.lists (Generators.ints (0, 100), 3, 3),
                                   NAME_VARIABLE_VALUES,
                                   NAME_VARIABLE_VALUES,
                                   (sXml, aChoice, aV, aW) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final String sCandidates = STRING_CANDIDATES[aChoice.get (0).intValue () %
                                                                                  STRING_CANDIDATES.length];
                                     final String sPred = STRING_PREDICATES[aChoice.get (1).intValue () %
                                                                            STRING_PREDICATES.length].replace ("{V}",
                                                                                                               STRING_VALUES[aChoice.get (2)
                                                                                                                                    .intValue () %
                                                                                                                             STRING_VALUES.length]);
                                     // The reference has another shape, so it takes the generic evaluation
                                     m_aHelper.assertEquivalent (sCandidates + "[" + sPred + "]",
                                                                 sCandidates + "[if (exists(.)) then (" + sPred + ") else ()]",
                                                                 aDoc,
                                                                 aV,
                                                                 aW);
                                   });
  }

  /**
   * A position predicate, which keeps a range of positions without a focus per candidate, gives the
   * same results and errors as the same predicate in a form that takes the generic evaluation.
   */
  @Test
  public void testPositionPredicates ()
  {
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.lists (Generators.ints (0, 100), 3, 3),
                                   VALUES,
                                   (sXml, aChoice, aV) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final String sCandidates = POSITION_CANDIDATES[aChoice.get (0).intValue () %
                                                                                    POSITION_CANDIDATES.length];
                                     final String sPred = POSITION_PREDICATES[aChoice.get (1).intValue () %
                                                                              POSITION_PREDICATES.length].replace ("{B}",
                                                                                                                   POSITION_BOUNDS[aChoice.get (2)
                                                                                                                                          .intValue () %
                                                                                                                                   POSITION_BOUNDS.length]);
                                     // The reference has another shape, so it takes the generic evaluation
                                     m_aHelper.assertEquivalent (sCandidates.replace ("#", sPred),
                                                                 sCandidates.replace ("#", "if (true()) then (" + sPred + ") else ()"),
                                                                 aDoc,
                                                                 aV,
                                                                 XdmSequence.EMPTY);
                                   });
  }

  /**
   * An (in)equality of two <code>fn:generate-id</code> calls, which compares the nodes, gives the
   * same result or error as the same comparison of the identifiers as strings, at the top level and
   * as a predicate over every node.
   */
  @Test
  public void testGenerateIdComparison ()
  {
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.lists (Generators.ints (0, 100), 3, 3),
                                   VALUES,
                                   (sXml, aChoice, aV) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final String sLeft = GENERATE_ID_OPERANDS[aChoice.get (0).intValue () % GENERATE_ID_OPERANDS.length];
                                     final String sOp = GENERATE_ID_OPERATORS[aChoice.get (1).intValue () % GENERATE_ID_OPERATORS.length];
                                     final String sRight = GENERATE_ID_OPERANDS[aChoice.get (2).intValue () % GENERATE_ID_OPERANDS.length];
                                     final String sExpr = sLeft + sOp + sRight;
                                     final String sReference = "string(" + sLeft + ")" + sOp + "string(" + sRight + ")";
                                     m_aHelper.assertEquivalent (sExpr, sReference, aDoc, aV, XdmSequence.EMPTY);
                                     m_aHelper.assertEquivalent ("(//node(), //@*)[" + sExpr + "]",
                                                                 "(//node(), //@*)[" + sReference + "]",
                                                                 aDoc,
                                                                 aV,
                                                                 XdmSequence.EMPTY);
                                   });
  }

  /**
   * A general <code>=</code> or <code>!=</code> with string literals, which compares strings (see
   * <code>XPathEvaluator.ComparisonNode</code>), gives the same result or error as the same
   * comparison with the literals as a filter expression, which takes the generic comparison, at the
   * top level and as a predicate over every node.
   */
  @Test
  public void testLiteralStringComparison ()
  {
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.lists (Generators.ints (0, 100), 4, 4),
                                   NAME_VARIABLE_VALUES,
                                   NAME_VARIABLE_VALUES,
                                   (sXml, aChoice, aV, aW) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final String sOperand = LITERAL_OPERANDS[aChoice.get (0).intValue () % LITERAL_OPERANDS.length];
                                     final String sLiteral = LITERAL_STRINGS[aChoice.get (1).intValue () % LITERAL_STRINGS.length];
                                     final String sOp = aChoice.get (2).intValue () % 2 == 0 ? " = " : " != ";
                                     final boolean bLiteralLeft = aChoice.get (3).intValue () % 2 == 0;
                                     final String sReferenceLiteral = "(" + sLiteral + ")[true()]";
                                     final String sExpr = bLiteralLeft ? sLiteral + sOp + sOperand : sOperand + sOp + sLiteral;
                                     final String sReference = bLiteralLeft ? sReferenceLiteral + sOp + sOperand
                                                                            : sOperand + sOp + sReferenceLiteral;
                                     m_aHelper.assertEquivalent (sExpr, sReference, aDoc, aV, aW);
                                     m_aHelper.assertEquivalent ("(//node(), //@*)[" + sExpr + "]",
                                                                 "(//node(), //@*)[" + sReference + "]",
                                                                 aDoc,
                                                                 aV,
                                                                 aW);
                                   });
  }

  /**
   * Built-in calls and filters in loops that the run memo keeps return the
   * same values as the same calls and filters made ineligible for the memo,
   * also with shadowed variables, nested loops and calls that read the focus.
   */
  @Test
  public void testLoopInvariantCalls ()
  {
    new PropertyChecker ().setTries (150)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.of (LOOP_INVARIANT_PAIRS),
                                   VALUES,
                                   (sXml, aPair, aV) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     m_aHelper.assertEquivalent (aPair[0], aPair[1], aDoc, aV, XdmSequence.EMPTY);
                                   });
  }

  /**
   * A map of literal keys and literal or function reference values, which is
   * kept for the resolved functions, gives the same entries in every
   * evaluation as the same map with keys that are no literals (built each
   * time), also with focus-dependent functions, which capture the focus of
   * each evaluation, and with duplicate keys.
   */
  @Test
  public void testConstantMaps ()
  {
    // Each entry is a pair of indices into MAP_KEYS and MAP_VALUES
    final IGenerator <List <List <Integer>>> aEntries = Generators.lists (Generators.lists (Generators.ints (0, 39), 2, 2),
                                                                         0,
                                                                         5);
    final String sTemplate = "//* ! (let $m := {MAP} return string-join(" +
                             "for $k in sort(map:keys($m), (), function ($x) { string($x) || ($x instance of xs:integer) }) " +
                             "return let $v := $m($k) return string(if ($v instance of function(*)) " +
                             "then (if (function-arity($v) eq 0) then $v() else $v(-2.5)) else $v), ','))";
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS, aEntries, (sXml, aEntryList) -> {
                            final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                            final StringBuilder aMap = new StringBuilder ("map { ");
                            final StringBuilder aRef = new StringBuilder ("map { ");
                            for (int i = 0; i < aEntryList.size (); ++i)
                            {
                              final String sKey = MAP_KEYS[aEntryList.get (i).get (0).intValue () % MAP_KEYS.length];
                              final String sValue = MAP_VALUES[aEntryList.get (i).get (1).intValue () % MAP_VALUES.length];
                              if (i > 0)
                              {
                                aMap.append (", ");
                                aRef.append (", ");
                              }
                              aMap.append (sKey).append (" : ").append (sValue);
                              // data() makes the key no literal, so the map is built each time
                              aRef.append ("data(").append (sKey).append (") : ").append (sValue);
                            }
                            aMap.append (" }");
                            aRef.append (" }");
                            m_aHelper.assertEquivalent (sTemplate.replace ("{MAP}", aMap),
                                                        sTemplate.replace ("{MAP}", aRef),
                                                        aDoc,
                                                        XdmSequence.EMPTY,
                                                        XdmSequence.EMPTY);
                          });
  }

  /**
   * A general comparison with a range expression operand (answered from the
   * bounds without building the range) agrees with the existential comparison
   * against the members of the range, for integer, decimal, double and float
   * values of any magnitude and all operators, in both operand orders.
   */
  /**
   * @return The operand of a disjunction with its steps resolved, as written (<code>bReference</code>
   *         <code>false</code>) or as filter expressions, which no name dispatch and no direct test
   *         of the step applies to.
   */
  @NonNull
  private static String _resolveSteps (@NonNull final String sTemplate, final boolean bReference)
  {
    final StringBuilder aSB = new StringBuilder ();
    int nPos = 0;
    while (true)
    {
      final int nStart = sTemplate.indexOf ("{S:", nPos);
      if (nStart < 0)
        break;
      aSB.append (sTemplate, nPos, nStart);
      // The name is one placeholder such as "{N}", the predicates contain no braces
      final int nAxisEnd = sTemplate.indexOf (':', nStart + 3);
      final int nNameEnd = sTemplate.indexOf ("}:", nAxisEnd + 1) + 1;
      final int nEnd = sTemplate.indexOf ('}', nNameEnd + 1);
      final String sStep = sTemplate.substring (nStart + 3, nAxisEnd) + "::" + sTemplate.substring (nAxisEnd + 1, nNameEnd);
      final String sPredicates = sTemplate.substring (nNameEnd + 1, nEnd);
      if (bReference)
        aSB.append ('(').append (sStep).append (')').append (sPredicates.isEmpty () ? "[true()]" : sPredicates);
      else
        aSB.append (sStep).append (sPredicates);
      nPos = nEnd + 1;
    }
    return aSB.append (sTemplate, nPos, sTemplate.length ()).toString ();
  }

  private static final String [] SEARCHED_AXES = { "self",
                                                   "parent",
                                                   "ancestor",
                                                   "ancestor-or-self",
                                                   "child",
                                                   "following-sibling",
                                                   "preceding-sibling",
                                                   "following",
                                                   "preceding" };

  private static final String [] SEARCHED_TESTS = { "node()", "*", "a", "b", "p:a", "text()", "comment()" };

  private static final String [] SEARCHED_CONTEXTS = { "//a", "//@x", "(//b, //a/@*)", "//node()", "(//c, //text())" };

  private static final String [] SEARCHED_PREDICATES = { "@x", "b", ". = 'a'", "@y = '1'", "not(@x)", "*[2]", "@x and c" };

  /**
   * A step whose first predicate is a literal position (the axis walked only to that node, named
   * preceding and following steps through the name index) selects the node of the same step with
   * the position compared per item; a step in a boolean context (the axis walked to the first
   * node passing the test and the focus-free predicates) agrees with the count of the step; a step
   * from several context nodes selects the union of the step from each of them. For
   * every axis searched that way and from every kind of node, attributes and namespace nodes
   * included.
   */
  @Test
  public void testAxisSearch ()
  {
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.of (SEARCHED_AXES),
                                   Generators.of (SEARCHED_TESTS),
                                   Generators.lists (Generators.ints (0, 100), 2, 2),
                                   (sXml, sAxis, sTest, aChoices) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final String sNodes = "(//node(), //@*, //*/namespace::*)";
                                     final String sStep = sAxis + "::" + sTest;
                                     final int nPos = aChoices.get (0).intValue () % 3 + 1;
                                     final String sPredicate = SEARCHED_PREDICATES[aChoices.get (1).intValue () %
                                                                                   SEARCHED_PREDICATES.length];
                                     m_aHelper.assertEquivalent (sNodes + " ! (" + sStep + "[" + nPos + "] ! generate-id())",
                                                                 sNodes + " ! (" + sStep + "[position() eq " + nPos + "] ! generate-id())",
                                                                 aDoc);
                                     m_aHelper.assertEquivalent (sNodes +
                                                                 " ! (" +
                                                                 sStep +
                                                                 "[" +
                                                                 nPos +
                                                                 "][" +
                                                                 sPredicate +
                                                                 "] ! generate-id())",
                                                                 sNodes +
                                                                 " ! (" +
                                                                 sStep +
                                                                 "[position() eq " +
                                                                 nPos +
                                                                 "][" +
                                                                 sPredicate +
                                                                 "] ! generate-id())",
                                                                 aDoc);
                                     m_aHelper.assertEquivalent (sNodes + " ! exists(" + sStep + "[" + sPredicate + "])",
                                                                 sNodes + " ! (count(" + sStep + "[" + sPredicate + "]) gt 0)",
                                                                 aDoc);
                                     m_aHelper.assertEquivalent (sNodes + " ! exists(" + sStep + "[" + nPos + "])",
                                                                 sNodes + " ! (count(" + sStep + ") ge " + nPos + ")",
                                                                 aDoc);
                                     // A step from several context nodes (one walk from the node whose result
                                     // contains all others for preceding and following)
                                     for (final String sContext : SEARCHED_CONTEXTS)
                                       m_aHelper.assertEquivalent (sContext + "/" + sStep + "[" + sPredicate + "]",
                                                                   "(" + sContext + " ! " + sStep + "[" + sPredicate + "]) | ()",
                                                                   aDoc);
                                     m_aHelper.assertEquivalent ("count(//*[" + sStep + "[" + sPredicate + "]])",
                                                                 "count(//*[count(" + sStep + "[" + sPredicate + "]) gt 0])",
                                                                 aDoc);
                                   });
  }

  /**
   * A step on the self or parent axis in a boolean context (tested directly on the one node it can
   * select, its predicates in one focus) gives the same result or error as the same step as a
   * filter expression, for every kind of context node.
   */
  @Test
  public void testSelfAndParentSteps ()
  {
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.of (SELF_PARENT_TEMPLATES),
                                   Generators.of (SELF_PARENT_STEPS),
                                   Generators.ints (0, ELEMENT_NAMES.length - 1),
                                   (sXml, sTemplate, aStep, aName) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final String sName = ELEMENT_NAMES[aName.intValue ()][0];
                                     final String sStep = aStep[0].replace ("{N}", sName);
                                     final String sPredicates = aStep[1];
                                     final String sReference = "(" + sStep + ")" + (sPredicates.isEmpty () ? "[true()]" : sPredicates);
                                     m_aHelper.assertEquivalent (sTemplate.replace ("{S}", sStep + sPredicates),
                                                                 sTemplate.replace ("{S}", sReference),
                                                                 aDoc);
                                   });
  }

  /**
   * A disjunction whose operands start with name tests on the context node or its parent (the
   * scope checks of Schematron, evaluated only for the operands of the names of the node and its
   * parent) gives the same result or error as the disjunction with these tests as filter
   * expressions, which evaluates every operand: for every kind of context node, as a predicate,
   * with operands that raise errors, and with a context item that is no node.
   */
  @Test
  public void testNameDispatchedDisjunction ()
  {
    new PropertyChecker ().setTries (300)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.lists (Generators.ints (0, 1000), 9, 9),
                                   Generators.lists (Generators.ints (0, ELEMENT_NAMES.length - 1), 24, 24),
                                   (sXml, aChoices, aNames) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     // 3 to 8 operands, so that some disjunctions have fewer name
                                     // tests than the dispatch needs
                                     final int nOperands = 3 + aChoices.get (0).intValue () % 6;
                                     final StringBuilder aExpr = new StringBuilder ();
                                     final StringBuilder aReference = new StringBuilder ();
                                     for (int i = 0; i < nOperands; ++i)
                                     {
                                       final String sOperand = DISJUNCTION_OPERANDS[aChoices.get (i + 1).intValue () %
                                                                                    DISJUNCTION_OPERANDS.length];
                                       final String sN = ELEMENT_NAMES[aNames.get (3 * i).intValue ()][0];
                                       final String sM = ELEMENT_NAMES[aNames.get (3 * i + 1).intValue ()][0];
                                       final String sK = ELEMENT_NAMES[aNames.get (3 * i + 2).intValue ()][0];
                                       if (i > 0)
                                       {
                                         aExpr.append (" or ");
                                         aReference.append (" or ");
                                       }
                                       // The steps first: the names may contain a colon
                                       aExpr.append (_resolveSteps (sOperand, false).replace ("{N}", sN)
                                                                                    .replace ("{M}", sM)
                                                                                    .replace ("{K}", sK));
                                       aReference.append (_resolveSteps (sOperand, true).replace ("{N}", sN)
                                                                                        .replace ("{M}", sM)
                                                                                        .replace ("{K}", sK));
                                     }
                                     final String sExpr = aExpr.toString ();
                                     final String sReference = aReference.toString ();
                                     m_aHelper.assertEquivalent ("(/, //node(), //@*) ! (" + sExpr + ")",
                                                                 "(/, //node(), //@*) ! (" + sReference + ")",
                                                                 aDoc);
                                     m_aHelper.assertEquivalent ("//*[not(" + sExpr + ")]", "//*[not(" + sReference + ")]", aDoc);
                                     m_aHelper.assertEquivalent ("('a', 1) ! (" + sExpr + ")", "('a', 1) ! (" + sReference + ")", aDoc);
                                   });
  }

  @Test
  public void testRangeComparison ()
  {
    // Both bounds share a base, so that the reference only builds small ranges
    final IGenerator <String> aBases = Generators.of ("0", "9007199254740992", "170141183460469231731687303715884105728");
    final IGenerator <String> aRanges = Generators.oneOf (aBases.flatMap (sBase -> Generators.lists (Generators.ints (-5, 5), 2, 2)
                                                                                          .map (x -> "((" +
                                                                                                     sBase +
                                                                                                     " + " +
                                                                                                     x.get (0) +
                                                                                                     ") to (" +
                                                                                                     sBase +
                                                                                                     " + " +
                                                                                                     x.get (1) +
                                                                                                     "))")),
                                                          Generators.of ("(() to 3)", "(1 to ())", "(xs:untypedAtomic('1') to 3)"));
    final IGenerator <String> aValues = Generators.oneOf (Generators.ints (-6, 6).map (x -> x.toString ()),
                                                          Generators.ints (-6, 6).map (x -> x + ".5"),
                                                          Generators.ints (-6, 6).map (x -> x + ".0"),
                                                          Generators.ints (-6, 6).map (x -> "xs:double(" + x + ")"),
                                                          Generators.ints (-6, 6).map (x -> "xs:float(" + x + ".5)"),
                                                          Generators.ints (-6, 6).map (x -> "(9007199254740992 + " + x + ")"),
                                                          Generators.ints (-6, 6).map (x -> "xs:double(9007199254740992 + " + x + ")"),
                                                          Generators.ints (-6, 6).map (x -> "xs:float(16777216 + " + x + ")"),
                                                          Generators.ints (-6, 6)
                                                                    .map (x -> "(170141183460469231731687303715884105728 + " +
                                                                               x +
                                                                               ")"),
                                                          Generators.ints (-6, 6)
                                                                    .map (x -> "xs:double(170141183460469231731687303715884105728 + " +
                                                                               x +
                                                                               ")"),
                                                          Generators.of ("xs:double('NaN')",
                                                                         "xs:double('INF')",
                                                                         "xs:double('-INF')",
                                                                         "xs:double('-0')",
                                                                         "xs:untypedAtomic('2')",
                                                                         "xs:untypedAtomic('2.5')",
                                                                         "()",
                                                                         "(1, 100)",
                                                                         "(-100, 2.5)"));
    final IGenerator <String> aOperators = Generators.of ("=", "!=", "<", "<=", ">", ">=");
    new PropertyChecker ().setTries (2000)
                          .forAll (aRanges,
                                   aValues,
                                   aOperators,
                                   (sRange, sValue, sOp) -> {
                                     m_aHelper.assertEquivalent ("(" + sValue + ") " + sOp + " " + sRange,
                                                                 "some $a in (" +
                                                                                                           sValue +
                                                                                                           "), $b in " +
                                                                                                           sRange +
                                                                                                           " satisfies $a " +
                                                                                                           sOp +
                                                                                                           " $b",
                                                                 null,
                                                                 XdmSequence.EMPTY,
                                                                 XdmSequence.EMPTY);
                                     m_aHelper.assertEquivalent (sRange + " " + sOp + " (" + sValue + ")",
                                                                 "some $b in " + sRange + ", $a in (" + sValue + ") satisfies $b " + sOp + " $a",
                                                                 null,
                                                                 XdmSequence.EMPTY,
                                                                 XdmSequence.EMPTY);
                                   });
  }

  /**
   * @return The effective boolean value of a sequence (XPath 3.1 section
   *         2.4.3), or <code>null</code> where it is the error FORG0006.
   */
  private static Boolean _getEbv (@NonNull final XdmSequence aSeq)
  {
    if (aSeq.isEmpty ())
      return Boolean.FALSE;
    final IXdmItem aFirst = aSeq.get (0);
    if (aFirst instanceof IXdmNode)
      return Boolean.TRUE;
    if (aSeq.size () > 1 || !(aFirst instanceof final XdmAtomic aAtomic))
      return null;
    final EAtomicType eType = aAtomic.getType ();
    if (eType == EAtomicType.BOOLEAN)
      return Boolean.valueOf (aAtomic.getBoolean ());
    if (eType.isNumeric ())
    {
      final double d = aAtomic.getAsDouble ();
      return Boolean.valueOf (d != 0 && !Double.isNaN (d));
    }
    if (eType.isDerivedFrom (EAtomicType.STRING) || eType == EAtomicType.UNTYPED_ATOMIC || eType == EAtomicType.ANY_URI)
      return Boolean.valueOf (!aAtomic.getString ().isEmpty ());
    return null;
  }

  @Nullable
  private static String _getErrorCode (@NonNull final Runnable aRunnable)
  {
    try
    {
      aRunnable.run ();
      return null;
    }
    catch (final XPathException ex)
    {
      return ex.getCode ();
    }
  }

  /**
   * For random expressions, an evaluation stopped early never contradicts the
   * complete one: if the complete evaluation succeeds, the effective boolean
   * value from {@link CompiledXPath#evaluateEffectiveBooleanValue} is the one
   * of the complete result (or FORG0006 exactly where that has none), and
   * <code>exists</code>, <code>empty</code> and <code>boolean</code> agree
   * with <code>count</code>. Only {@link XPathException}s may be raised.
   */
  @Test
  public void testRandomExpressionsEarlyExitConsistent ()
  {
    new PropertyChecker ().setTries (1500)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   RANDOM_EXPRESSIONS,
                                   Generators.ints (0, 20),
                                   VALUES,
                                   (sXml, sExpr, aSelector, aV) -> {
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final IXdmItem aCtx = _getContextItem (aDoc, aSelector.intValue ());
                                     final Wrapper <XdmSequence> aFull = new Wrapper <> ();
                                     final String sFullError = _getErrorCode ( () -> aFull.set (m_aHelper.eval (sExpr,
                                                                                                                aCtx,
                                                                                                                aV,
                                                                                                                XdmSequence.EMPTY)));
                                     final Wrapper <Boolean> aEbv = new Wrapper <> ();
                                     final String sEbvError = _getErrorCode ( () -> {
                                       final CompiledXPath aXPath = m_aHelper.compile (sExpr);
                                       final DynamicContext aDynCtx = aXPath.createDynamicContext ()
                                                                            .withVariable (XPathPropertyTestHelper.VAR_V, aV)
                                                                            .withVariable (XPathPropertyTestHelper.VAR_W, XdmSequence.EMPTY)
                                                                            .withFocus (aCtx, 1, 1);
                                       aEbv.set (Boolean.valueOf (aXPath.evaluateEffectiveBooleanValue (aDynCtx)));
                                     });
                                     if (sFullError != null)
                                       return;
                                     final Boolean aExpected = _getEbv (aFull.get ());
                                     if (aExpected == null)
                                       assertEquals (sExpr, "FORG0006", sEbvError);
                                     else
                                     {
                                       assertEquals (sExpr, null, sEbvError);
                                       assertEquals (sExpr, aExpected, aEbv.get ());
                                     }
                                     final String sCount = "count(" + sExpr + ")";
                                     m_aHelper.assertEquivalent ("exists(" + sExpr + ")", sCount + " gt 0", aCtx, aV, XdmSequence.EMPTY);
                                     m_aHelper.assertEquivalent ("empty(" + sExpr + ")", sCount + " eq 0", aCtx, aV, XdmSequence.EMPTY);
                                     if (aExpected != null)
                                       assertEquals (sExpr,
                                                     aExpected,
                                                     Boolean.valueOf (((XdmAtomic) m_aHelper.eval ("boolean(" + sExpr + ")",
                                                                                                   aCtx,
                                                                                                   aV,
                                                                                                   XdmSequence.EMPTY)
                                                                                         .get (0)).getBoolean ()));
                                   });
  }

  /**
   * Assert that two results are the same: nodes by identity and atomic values by type and lexical
   * form ({@link XPathPropertyTestHelper#assertSameItems(String, XdmSequence, XdmSequence)}); a
   * result with maps or arrays, which are new objects on every evaluation, by
   * <code>fn:deep-equal</code>, and one with other function items by its size only.
   */
  private void _assertSameResult (@NonNull final String sMsg, @NonNull final XdmSequence aExpected, @NonNull final XdmSequence aActual)
  {
    boolean bAllPlain = true;
    for (final IXdmItem aItem : aExpected)
      if (!(aItem instanceof IXdmNode) && !(aItem instanceof XdmAtomic))
      {
        bAllPlain = false;
        break;
      }
    if (bAllPlain)
    {
      XPathPropertyTestHelper.assertSameItems (sMsg, aExpected, aActual);
      return;
    }
    assertEquals (sMsg + ": size", aExpected.size (), aActual.size ());
    final Wrapper <XdmSequence> aEqual = new Wrapper <> ();
    final String sError = _getErrorCode ( () -> aEqual.set (m_aHelper.eval ("deep-equal($v, $w)", null, aExpected, aActual)));
    // deep-equal raises an error for function items that are no maps or arrays
    if (sError == null)
      assertEquals (sMsg, "true", ((XdmAtomic) aEqual.get ().get (0)).getLexical ());
  }

  /**
   * The text {@link ExprPrinter} gives means the same as the expression it was printed from: for
   * random expressions and the paths above, the printed text evaluates to the same items or raises
   * the same error.
   */
  @Test
  public void testPrintedExpressionMeansTheSame ()
  {
    new PropertyChecker ().setTries (1000)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.oneOf (RANDOM_EXPRESSIONS, Generators.of (PATHS)),
                                   Generators.ints (0, 20),
                                   VALUES,
                                   (sXml, sExpr, aSelector, aV) -> {
                                     final CompiledXPath aXPath;
                                     try
                                     {
                                       aXPath = m_aHelper.compile (sExpr);
                                     }
                                     catch (final XPathException ex)
                                     {
                                       // A static error: nothing to print
                                       return;
                                     }
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final IXdmItem aCtx = _getContextItem (aDoc, aSelector.intValue ());
                                     final String sPrinted = ExprPrinter.getAsString (aXPath.getExpression (), Integer.MAX_VALUE);
                                     final Wrapper <XdmSequence> aExpected = new Wrapper <> ();
                                     final String sExpectedError = _getErrorCode ( () -> aExpected.set (m_aHelper.eval (sExpr,
                                                                                                                        aCtx,
                                                                                                                        aV,
                                                                                                                        XdmSequence.EMPTY)));
                                     final Wrapper <XdmSequence> aActual = new Wrapper <> ();
                                     final String sActualError = _getErrorCode ( () -> aActual.set (m_aHelper.eval (sPrinted,
                                                                                                                    aCtx,
                                                                                                                    aV,
                                                                                                                    XdmSequence.EMPTY)));
                                     final String sMsg = "'" + sExpr + "' printed as '" + sPrinted + "'";
                                     assertEquals (sMsg, sExpectedError, sActualError);
                                     if (sExpectedError == null)
                                       _assertSameResult (sMsg, aExpected.get (), aActual.get ());
                                   });
  }

  /**
   * {@link CompiledXPath#explain()} changes nothing that an evaluation reads: an expression
   * explained before its first evaluation and again between two evaluations gives the same items
   * or the same error as one that is never explained, and explaining raises no error.
   */
  @Test
  public void testExplainChangesNothing ()
  {
    new PropertyChecker ().setTries (1000)
                          .forAll (XPathPropertyTestHelper.DOCUMENTS,
                                   Generators.oneOf (RANDOM_EXPRESSIONS, Generators.of (PATHS)),
                                   Generators.ints (0, 20),
                                   VALUES,
                                   (sXml, sExpr, aSelector, aV) -> {
                                     final XPathPropertyTestHelper aPlain = new XPathPropertyTestHelper ();
                                     final XPathPropertyTestHelper aExplained = new XPathPropertyTestHelper ();
                                     final CompiledXPath aXPath;
                                     try
                                     {
                                       aXPath = aExplained.compile (sExpr);
                                     }
                                     catch (final XPathException ex)
                                     {
                                       return;
                                     }
                                     final IXdmNode aDoc = XPathPropertyTestHelper.parse (sXml);
                                     final IXdmItem aCtx = _getContextItem (aDoc, aSelector.intValue ());
                                     final Wrapper <XdmSequence> aExpected = new Wrapper <> ();
                                     final String sExpectedError = _getErrorCode ( () -> aExpected.set (aPlain.eval (sExpr,
                                                                                                                     aCtx,
                                                                                                                     aV,
                                                                                                                     XdmSequence.EMPTY)));
                                     final String sText = aXPath.explain ().getAsText ();
                                     for (int nRound = 0; nRound < 2; ++nRound)
                                     {
                                       final Wrapper <XdmSequence> aActual = new Wrapper <> ();
                                       final String sActualError = _getErrorCode ( () -> aActual.set (aExplained.eval (sExpr,
                                                                                                                       aCtx,
                                                                                                                       aV,
                                                                                                                       XdmSequence.EMPTY)));
                                       assertEquals (sExpr + " round " + nRound, sExpectedError, sActualError);
                                       if (sExpectedError == null)
                                         _assertSameResult (sExpr + " round " + nRound, aExpected.get (), aActual.get ());
                                       // Explaining again gives the same explanation
                                       assertEquals (sExpr, sText, aXPath.explain ().getAsText ());
                                     }
                                   });
  }
}
