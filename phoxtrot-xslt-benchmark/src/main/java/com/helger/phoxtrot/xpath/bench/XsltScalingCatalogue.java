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
import com.helger.collection.commons.ICommonsList;

/**
 * The XSLT 3.0 cases of the scaling probe ({@link MainScaling}), grouped by the sections of XSLT
 * 3.0. Every stylesheet writes text (unless the case is about another output method), the result
 * is compared with the expected text computed in Java. The document inputs are the source of the
 * transformation, the other inputs start <code>xsl:initial-template</code>; the stylesheet
 * parameters <code>$n</code>, <code>$s</code> and <code>$as</code> are always declared.
 *
 * @author Philip Helger
 */
@Immutable
public final class XsltScalingCatalogue
{
  private static final String STYLESHEET_START = "<xsl:stylesheet version='3.0'" +
                                                 " xmlns:xsl='http://www.w3.org/1999/XSL/Transform'" +
                                                 " xmlns:xs='http://www.w3.org/2001/XMLSchema'" +
                                                 " xmlns:map='http://www.w3.org/2005/xpath-functions/map'" +
                                                 " xmlns:f='urn:f' exclude-result-prefixes='#all'>" +
                                                 "<xsl:param name='n' as='xs:integer' select='0'/>" +
                                                 "<xsl:param name='s' as='xs:string' select='\"\"'/>" +
                                                 "<xsl:param name='as' as='xs:string' select='\"\"'/>";
  private static final String TEXT_OUTPUT = "<xsl:output method='text'/>";

  private XsltScalingCatalogue ()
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

  /** @return The numbers 1..n joined by the separator */
  @NonNull
  private static String _join (final int n, @NonNull final String sSeparator)
  {
    final StringBuilder aSB = new StringBuilder ();
    for (int i = 1; i <= n; ++i)
    {
      if (i > 1)
        aSB.append (sSeparator);
      aSB.append (i);
    }
    return aSB.toString ();
  }

  /** @return The template body repeated with <code>{i}</code> replaced by 1..n */
  @NonNull
  private static String _repeat (@NonNull final String sTemplate, final int n)
  {
    final StringBuilder aSB = new StringBuilder ();
    for (int i = 1; i <= n; ++i)
      aSB.append (sTemplate.replace ("{i}", Integer.toString (i)).replace ("{p}", Integer.toString (i - 1)));
    return aSB.toString ();
  }

  /** @return A stylesheet with text output and the given declarations */
  @NonNull
  private static String _xsl (@NonNull final String sDeclarations)
  {
    return STYLESHEET_START + TEXT_OUTPUT + sDeclarations + "</xsl:stylesheet>";
  }

  /** @return The initial template with the given content */
  @NonNull
  private static String _main (@NonNull final String sContent)
  {
    return "<xsl:template name='xsl:initial-template'>" + sContent + "</xsl:template>";
  }

  /** @return The template rule for the document node with the given content */
  @NonNull
  private static String _root (@NonNull final String sContent)
  {
    return "<xsl:template match='/'>" + sContent + "</xsl:template>";
  }

  /** @return Content that counts the items its content gives, as <code>count</code> of a variable */
  @NonNull
  private static String _countItems (@NonNull final String sContent)
  {
    return "<xsl:variable name='r' as='item()*'>" + sContent + "</xsl:variable><xsl:value-of select='count($r)'/>";
  }

  /** @return Content that writes the string length of the tree its content builds */
  @NonNull
  private static String _stringLength (@NonNull final String sContent)
  {
    return "<xsl:variable name='r'>" + sContent + "</xsl:variable><xsl:value-of select='string-length($r)'/>";
  }

  private static void _add (@NonNull final ICommonsList <ScalingCase> aList,
                            @NonNull final String sID,
                            @NonNull final String sSection,
                            @NonNull final EScalingInput eInput,
                            @NonNull final IntFunction <String> aStylesheet,
                            @NonNull final IntFunction <String> aExpected,
                            final int nExponent,
                            final int nStart,
                            final int nMax)
  {
    aList.add (new ScalingCase ("xslt-" + sID,
                                "XSLT " + sSection,
                                eInput,
                                aStylesheet,
                                aExpected,
                                nExponent,
                                nStart > 0 ? nStart : eInput.getStartSize (),
                                nMax > 0 ? nMax : eInput.getMaxSize (),
                                EScalingLanguage.XSLT));
  }

  /** A linear case with a text output stylesheet of fixed declarations. */
  private static void _add (@NonNull final ICommonsList <ScalingCase> aList,
                            @NonNull final String sID,
                            @NonNull final String sSection,
                            @NonNull final EScalingInput eInput,
                            @NonNull final String sDeclarations,
                            @NonNull final IntFunction <String> aExpected)
  {
    final String sStylesheet = _xsl (sDeclarations);
    _add (aList, sID, sSection, eInput, n -> sStylesheet, aExpected, 1, 0, 0);
  }

  /** A linear case with a fixed stylesheet and a maximum size. */
  private static void _add (@NonNull final ICommonsList <ScalingCase> aList,
                            @NonNull final String sID,
                            @NonNull final String sSection,
                            @NonNull final EScalingInput eInput,
                            @NonNull final String sDeclarations,
                            @NonNull final IntFunction <String> aExpected,
                            final int nMax)
  {
    final String sStylesheet = _xsl (sDeclarations);
    _add (aList, sID, sSection, eInput, n -> sStylesheet, aExpected, 1, 0, nMax);
  }

  /** A linear case whose stylesheet grows with the size (text output). */
  private static void _addGrowing (@NonNull final ICommonsList <ScalingCase> aList,
                                   @NonNull final String sID,
                                   @NonNull final String sSection,
                                   @NonNull final IntFunction <String> aDeclarations,
                                   @NonNull final IntFunction <String> aExpected)
  {
    _add (aList, sID, sSection, EScalingInput.EXPRESSION, n -> _xsl (aDeclarations.apply (n)), aExpected, 1, 0, 0);
  }

  private static void _addCalibration (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    _add (aList,
          "calibration/linear",
          "-",
          N,
          _main (_countItems ("<xsl:for-each select='1 to $n'><xsl:sequence select='. * 2'/></xsl:for-each>")),
          n -> _str (n));
    final String sQuadratic = _xsl (_main (_countItems ("<xsl:for-each select='1 to $n'><xsl:for-each select='1 to $n'>" +
                                                        "<xsl:sequence select='1'/></xsl:for-each></xsl:for-each>")));
    _add (aList, "calibration/quadratic", "-", N, n -> sQuadratic, n -> _str ((long) n * n), 2, 0, 0);
  }

  /** XSLT 3.0 section 6: template rules, patterns, modes and built-in rules. */
  private static void _addRules (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput F = EScalingInput.FLAT;
    final EScalingInput D = EScalingInput.DEEP;
    _add (aList,
          "rules/apply-templates",
          "6.3",
          F,
          _root (_stringLength ("<xsl:apply-templates select='doc/item'/>")) + "<xsl:template match='item'>x</xsl:template>",
          n -> _str (n));
    _add (aList, "rules/built-in", "6.7", F, _root (_stringLength ("<xsl:apply-templates select='doc'/>")), n -> _str (n + 2 * _digits (n)));
    _add (aList,
          "rules/shallow-copy",
          "6.7.3",
          F,
          "<xsl:mode name='c' on-no-match='shallow-copy'/>" +
             _root ("<xsl:variable name='r'><xsl:apply-templates select='doc' mode='c'/></xsl:variable>" +
                    "<xsl:value-of select='count($r//item), count($r//@*), count($r//comment())'/>"),
          n -> n + " " + (3L * n + 1) + " " + n / 10);
    _add (aList,
          "rules/shallow-copy-deep",
          "6.7.3",
          D,
          "<xsl:mode name='c' on-no-match='shallow-copy'/>" +
             _root ("<xsl:variable name='r'><xsl:apply-templates select='e' mode='c'/></xsl:variable>" +
                    "<xsl:value-of select='count($r//e)'/>"),
          n -> _str (n));
    _add (aList,
          "rules/copy-template-deep",
          "11.9.1",
          D,
          _root ("<xsl:variable name='r'><xsl:apply-templates select='e'/></xsl:variable>" +
                 "<xsl:value-of select='count($r//e), count($r//@d)'/>") +
             "<xsl:template match='node() | @*'><xsl:copy><xsl:apply-templates select='node() | @*'/></xsl:copy></xsl:template>",
          n -> n + " " + n);
    _add (aList, "rules/built-in-deep", "6.7", D, _root ("<xsl:apply-templates/>"), n -> "leaf");
    _add (aList,
          "rules/next-match",
          "6.8",
          F,
          _root (_stringLength ("<xsl:apply-templates select='doc/item'/>")) +
             "<xsl:template match='item' priority='2'>a<xsl:next-match/></xsl:template>" +
             "<xsl:template match='item'>b</xsl:template>",
          n -> _str (2L * n));
    _add (aList,
          "rules/predicate-pattern",
          "5.5",
          F,
          _root (_stringLength ("<xsl:apply-templates select='doc/item'/>")) +
             "<xsl:template match='item[@cat = \"A\"]'>x</xsl:template><xsl:template match='item'/>",
          n -> _str (n / 3));
    _add (aList,
          "rules/last-pattern",
          "5.5",
          F,
          _root (_stringLength ("<xsl:apply-templates select='doc/item'/>")) +
             "<xsl:template match='item[last()]'>x</xsl:template><xsl:template match='item'/>",
          n -> "1");
    _add (aList,
          "rules/position-pattern",
          "5.5",
          F,
          _root (_stringLength ("<xsl:apply-templates select='doc/item'/>")) +
             "<xsl:template match='item[position() mod 2 = 0]'>x</xsl:template><xsl:template match='item'/>",
          n -> _str (n / 2));
    _add (aList,
          "rules/sibling-pattern",
          "5.5",
          F,
          _root (_stringLength ("<xsl:apply-templates select='doc/item'/>")) +
             "<xsl:template match='item[preceding-sibling::item[1]/@cat = \"A\"]'>x</xsl:template><xsl:template match='item'/>",
          n -> _str ((n - 1) / 3));
    _add (aList,
          "rules/descendant-pattern",
          "5.5",
          F,
          _root (_stringLength ("<xsl:apply-templates select='doc'/>")) +
             "<xsl:template match='doc//val'>x</xsl:template><xsl:template match='text()'/>",
          n -> _str (n));
    _add (aList,
          "rules/key-pattern",
          "5.5",
          F,
          "<xsl:key name='kc' match='item' use='@cat'/>" +
             _root (_stringLength ("<xsl:apply-templates select='doc/item'/>")) +
             "<xsl:template match='key(\"kc\", \"A\")'>x</xsl:template><xsl:template match='item'/>",
          n -> _str (n / 3));
    _add (aList,
          "rules/value-rules",
          "6.4",
          F,
          _root (_stringLength ("<xsl:apply-templates select='doc/item'/>")) +
             _repeat ("<xsl:template match='item[@n = \"{i}\"]'>x</xsl:template>", 20) +
             "<xsl:template match='item'/>",
          n -> "20");
    _addGrowing (aList,
                 "rules/many-rules",
                 "6.4",
                 n -> _root (_stringLength ("<xsl:apply-templates select='doc/item'/>")) +
                      _repeat ("<xsl:template match='item[@n = \"{i}\"]'>x</xsl:template>", n) +
                      "<xsl:template match='item'/>",
                 n -> _str (Math.min (n, EScalingInput.EXPRESSION_DOCUMENT_SIZE)));
    _addGrowing (aList,
                 "rules/many-names",
                 "6.4",
                 n -> _root (_stringLength ("<xsl:apply-templates select='doc'/>")) +
                      _repeat ("<xsl:template match='x{i}'>x</xsl:template>", n) +
                      "<xsl:template match='text()'/>",
                 n -> "0");
    _addGrowing (aList,
                 "rules/many-modes",
                 "6.6",
                 n -> _root (_stringLength ("<xsl:apply-templates select='doc/item' mode='m" + n + "'/>")) +
                      _repeat ("<xsl:template match='item' mode='m{i}'>x</xsl:template>", n),
                 n -> _str (EScalingInput.EXPRESSION_DOCUMENT_SIZE));
  }

  /** XSLT 3.0 sections 7, 8 and 13: repetition, conditionals and sorting. */
  private static void _addRepetition (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    final EScalingInput F = EScalingInput.FLAT;
    _add (aList,
          "iterate/sum",
          "7.2",
          N,
          _main ("<xsl:iterate select='1 to $n'><xsl:param name='t' as='xs:integer' select='0'/>" +
                 "<xsl:on-completion><xsl:value-of select='$t'/></xsl:on-completion>" +
                 "<xsl:next-iteration><xsl:with-param name='t' select='$t + .'/></xsl:next-iteration></xsl:iterate>"),
          n -> _str (_sumTo (n)));
    _add (aList,
          "iterate/accumulate",
          "7.2",
          N,
          _main ("<xsl:iterate select='1 to $n'><xsl:param name='acc' as='xs:integer*' select='()'/>" +
                 "<xsl:on-completion><xsl:value-of select='count($acc)'/></xsl:on-completion>" +
                 "<xsl:next-iteration><xsl:with-param name='acc' select='($acc, .)'/></xsl:next-iteration></xsl:iterate>"),
          n -> _str (n));
    _add (aList,
          "iterate/break",
          "7.2",
          N,
          _main ("<xsl:iterate select='1 to 2 * $n'><xsl:param name='t' as='xs:integer' select='0'/>" +
                 "<xsl:choose><xsl:when test='. gt $n'><xsl:break select='$t'/></xsl:when><xsl:otherwise>" +
                 "<xsl:next-iteration><xsl:with-param name='t' select='$t + .'/></xsl:next-iteration>" +
                 "</xsl:otherwise></xsl:choose></xsl:iterate>"),
          n -> _str (_sumTo (n)));
    _add (aList,
          "iterate/items",
          "7.2",
          F,
          _root ("<xsl:iterate select='doc/item'><xsl:param name='t' as='xs:integer' select='0'/>" +
                 "<xsl:on-completion><xsl:value-of select='$t'/></xsl:on-completion>" +
                 "<xsl:next-iteration><xsl:with-param name='t' select='$t + xs:integer(@n)'/></xsl:next-iteration></xsl:iterate>"),
          n -> _str (_sumTo (n)));
    _add (aList,
          "for-each/items",
          "7.1",
          F,
          _root (_stringLength ("<xsl:for-each select='doc/item'><xsl:value-of select='@n'/></xsl:for-each>")),
          n -> _str (_digits (n)));
    _add (aList,
          "choose/per-item",
          "8.2",
          F,
          _root (_stringLength ("<xsl:for-each select='doc/item'><xsl:choose><xsl:when test='@cat = \"A\"'>a</xsl:when>" +
                                "<xsl:when test='@cat = \"B\"'>b</xsl:when><xsl:otherwise>c</xsl:otherwise></xsl:choose></xsl:for-each>")),
          n -> _str (n));
    _add (aList,
          "sort/numbers",
          "13.1",
          N,
          _main ("<xsl:variable name='r' as='xs:integer*'><xsl:perform-sort select='for $i in 1 to $n return $i * 7919 mod 1000003'>" +
                 "<xsl:sort select='.'/></xsl:perform-sort></xsl:variable><xsl:value-of select='$r[1], count($r)'/>"),
          n -> {
            long nMin = Long.MAX_VALUE;
            for (long i = 1; i <= n; ++i)
              nMin = Math.min (nMin, i * 7919 % 1_000_003);
            return nMin + " " + n;
          });
    _add (aList,
          "sort/strings",
          "13.1",
          F,
          _root ("<xsl:variable name='r' as='element()*'><xsl:perform-sort select='doc/item'><xsl:sort select='name'/>" +
                 "</xsl:perform-sort></xsl:variable><xsl:value-of select='$r[1]/name, $r[last()]/name'/>"),
          n -> {
            String sMax = "1";
            for (int i = 2; i <= n; ++i)
              if (Integer.toString (i).compareTo (sMax) > 0)
                sMax = Integer.toString (i);
            return "N1 N" + sMax;
          });
    _add (aList,
          "sort/two-keys",
          "13.1",
          F,
          _root ("<xsl:variable name='r' as='element()*'><xsl:perform-sort select='doc/item'><xsl:sort select='@cat'/>" +
                 "<xsl:sort select='xs:integer(@n)' order='descending'/></xsl:perform-sort></xsl:variable>" +
                 "<xsl:value-of select='$r[1]/@n'/>"),
          n -> _str (n / 3 * 3));
    _add (aList,
          "sort/equal-keys",
          "13.1",
          F,
          _root ("<xsl:variable name='r' as='element()*'><xsl:perform-sort select='doc/item'><xsl:sort select='@cat'/>" +
                 "</xsl:perform-sort></xsl:variable><xsl:value-of select='$r[1]/@n, $r[last()]/@n'/>"),
          n -> {
            int nLastC = n;
            while (nLastC % 3 != 2)
              nLastC--;
            return "3 " + nLastC;
          });
  }

  /** XSLT 3.0 sections 14 and 15: grouping and merging. */
  private static void _addGrouping (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput F = EScalingInput.FLAT;
    _add (aList,
          "group/by",
          "14.3",
          F,
          _root ("<xsl:for-each-group select='doc/item' group-by='@cat'><xsl:sort select='current-grouping-key()'/>" +
                 "<xsl:value-of select='current-grouping-key(), count(current-group())' separator=':'/>;</xsl:for-each-group>"),
          n -> "A:" + n / 3 + ";B:" + (n + 2) / 3 + ";C:" + (n + 1) / 3 + ";");
    _add (aList,
          "group/by-unique",
          "14.3",
          F,
          _root (_countItems ("<xsl:for-each-group select='doc/item' group-by='@n'><xsl:sequence select='1'/></xsl:for-each-group>")),
          n -> _str (n));
    _add (aList,
          "group/adjacent",
          "14.3",
          F,
          _root (_countItems ("<xsl:for-each-group select='doc/item' group-adjacent='@cat'><xsl:sequence select='1'/></xsl:for-each-group>")),
          n -> _str (n));
    _add (aList,
          "group/adjacent-long",
          "14.3",
          F,
          _root (_countItems ("<xsl:for-each-group select='doc/item' group-adjacent='xs:integer(@n) idiv 100'>" +
                              "<xsl:sequence select='1'/></xsl:for-each-group>")),
          n -> _str (n / 100 + 1));
    _add (aList,
          "group/starting-with",
          "14.3",
          F,
          _root (_countItems ("<xsl:for-each-group select='doc/item' group-starting-with='item[@cat = \"A\"]'>" +
                              "<xsl:sequence select='1'/></xsl:for-each-group>")),
          n -> _str (1 + n / 3));
    _add (aList,
          "group/ending-with",
          "14.3",
          F,
          _root (_countItems ("<xsl:for-each-group select='doc/item' group-ending-with='item[@cat = \"A\"]'>" +
                              "<xsl:sequence select='1'/></xsl:for-each-group>")),
          n -> _str (n / 3 + (n % 3 != 0 ? 1 : 0)));
    _add (aList,
          "group/nested",
          "14.3",
          F,
          _root (_countItems ("<xsl:for-each-group select='doc/item' group-by='@cat'>" +
                              "<xsl:for-each-group select='current-group()' group-by='xs:integer(@n) mod 10'>" +
                              "<xsl:sequence select='1'/></xsl:for-each-group></xsl:for-each-group>")),
          n -> "30");
    _add (aList,
          "group/composite",
          "14.5",
          F,
          _root (_countItems ("<xsl:for-each-group select='doc/item' group-by='@cat, xs:integer(@n) mod 2' composite='yes'>" +
                              "<xsl:sequence select='1'/></xsl:for-each-group>")),
          n -> "6");
    _add (aList,
          "merge/two-sources",
          "15",
          F,
          _root ("<xsl:variable name='r' as='xs:integer*'><xsl:merge>" +
                 "<xsl:merge-source name='a' select='doc/item[@cat = \"A\"]'><xsl:merge-key select='xs:integer(@n)'/></xsl:merge-source>" +
                 "<xsl:merge-source name='b' select='doc/item[@cat != \"A\"]'><xsl:merge-key select='xs:integer(@n)'/></xsl:merge-source>" +
                 "<xsl:merge-action><xsl:sequence select='current-merge-key()'/></xsl:merge-action></xsl:merge></xsl:variable>" +
                 "<xsl:value-of select='count($r), deep-equal($r, 1 to count($r))'/>"),
          n -> n + " true");
  }

  /** XSLT 3.0 sections 9, 10, 16, 18 and 20: variables, callables, regex, accumulators, keys. */
  private static void _addCallables (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    final EScalingInput F = EScalingInput.FLAT;
    final EScalingInput D = EScalingInput.DEEP;
    final EScalingInput S = EScalingInput.STRING;
    _add (aList,
          "recursion/named-template",
          "10.1",
          N,
          _main ("<xsl:call-template name='r'><xsl:with-param name='i' select='1'/><xsl:with-param name='t' select='0'/></xsl:call-template>") +
             "<xsl:template name='r'><xsl:param name='i' as='xs:integer'/><xsl:param name='t' as='xs:integer'/>" +
             "<xsl:choose><xsl:when test='$i gt $n'><xsl:value-of select='$t'/></xsl:when><xsl:otherwise>" +
             "<xsl:call-template name='r'><xsl:with-param name='i' select='$i + 1'/><xsl:with-param name='t' select='$t + $i'/>" +
             "</xsl:call-template></xsl:otherwise></xsl:choose></xsl:template>",
          n -> _str (_sumTo (n)));
    _add (aList,
          "recursion/function",
          "10.3",
          N,
          _main ("<xsl:value-of select='f:s(1, 0)'/>") +
             "<xsl:function name='f:s' as='xs:integer'><xsl:param name='i' as='xs:integer'/><xsl:param name='t' as='xs:integer'/>" +
             "<xsl:sequence select='if ($i gt $n) then $t else f:s($i + 1, $t + $i)'/></xsl:function>",
          n -> _str (_sumTo (n)));
    _add (aList,
          "recursion/divide",
          "10.3",
          N,
          _main ("<xsl:value-of select='f:d(1, $n)'/>") +
             "<xsl:function name='f:d' as='xs:integer'><xsl:param name='lo' as='xs:integer'/><xsl:param name='hi' as='xs:integer'/>" +
             "<xsl:sequence select='if ($lo eq $hi) then $lo else f:d($lo, ($lo + $hi) idiv 2) + f:d(($lo + $hi) idiv 2 + 1, $hi)'/>" +
             "</xsl:function>",
          n -> _str (_sumTo (n)));
    _add (aList,
          "function/cache",
          "10.3.8",
          N,
          _main ("<xsl:value-of select='f:c($n)'/>") +
             "<xsl:function name='f:c' as='xs:integer' cache='yes'><xsl:param name='i' as='xs:integer'/>" +
             "<xsl:sequence select='if ($i le 1) then $i else (f:c($i - 1) + f:c($i - 2)) mod 1000'/></xsl:function>",
          n -> {
            long a = 0;
            long b = 1;
            for (int i = 2; i <= n; ++i)
            {
              final long c = (a + b) % 1000;
              a = b;
              b = c;
            }
            return _str (b);
          },
          65_536);
    _add (aList,
          "function/per-item",
          "10.3",
          F,
          _root ("<xsl:value-of select='sum(doc/item ! f:twice(xs:integer(@n)))'/>") +
             "<xsl:function name='f:twice' as='xs:integer'><xsl:param name='i' as='xs:integer'/><xsl:sequence select='$i * 2'/></xsl:function>",
          n -> _str (2 * _sumTo (n)));
    _add (aList,
          "tunnel/deep",
          "10.1.3",
          D,
          _root ("<xsl:apply-templates select='e'><xsl:with-param name='p' select='\"x\"' tunnel='yes'/></xsl:apply-templates>") +
             "<xsl:template match='e'><xsl:param name='p' tunnel='yes'/><xsl:param name='k' select='0'/><xsl:choose>" +
             "<xsl:when test='e'><xsl:apply-templates select='e'><xsl:with-param name='k' select='$k + 1'/></xsl:apply-templates></xsl:when>" +
             "<xsl:otherwise><xsl:value-of select='$p, $k'/></xsl:otherwise></xsl:choose></xsl:template>",
          n -> "x " + (n - 1));
    _addGrowing (aList,
                 "template/many-params",
                 "10.1",
                 n -> _root ("<xsl:call-template name='t'>" +
                             _repeat ("<xsl:with-param name='p{i}' select='{i}'/>", n) +
                             "</xsl:call-template>") +
                      "<xsl:template name='t'>" +
                      _repeat ("<xsl:param name='p{i}' as='xs:integer'/>", n) +
                      "<xsl:value-of select='sum((" +
                      _repeat ("$p{i},", n) +
                      "0))'/></xsl:template>",
                 n -> _str (_sumTo (n)));
    _add (aList,
          "variable/temporary-tree",
          "9.4",
          F,
          _root ("<xsl:variable name='r' as='xs:integer*'><xsl:for-each select='doc/item'><xsl:variable name='t'><x>" +
                 "<xsl:value-of select='@n'/></x></xsl:variable><xsl:sequence select='xs:integer($t/x)'/></xsl:for-each>" +
                 "</xsl:variable><xsl:value-of select='sum($r)'/>"),
          n -> _str (_sumTo (n)));
    _addGrowing (aList,
                 "variable/global-chain",
                 "9.5",
                 n -> "<xsl:variable name='v0' select='0'/>" +
                      _repeat ("<xsl:variable name='v{i}' select='$v{p} + 1'/>", n) +
                      _root ("<xsl:value-of select='$v" + n + "'/>"),
                 n -> _str (n));
    _addGrowing (aList,
                 "variable/local-chain",
                 "9.4",
                 n -> _root ("<xsl:variable name='v0' select='0'/>" +
                             _repeat ("<xsl:variable name='v{i}' select='$v{p} + 1'/>", n) +
                             "<xsl:value-of select='$v" +
                             n +
                             "'/>"),
                 n -> _str (n));
    _addGrowing (aList,
                 "variable/many-globals",
                 "9.5",
                 n -> _repeat ("<xsl:variable name='v{i}' select='{i}'/>", n) +
                      _root ("<xsl:value-of select='sum((" + _repeat ("$v{i},", n) + "0))'/>"),
                 n -> _str (_sumTo (n)));
    _add (aList,
          "regex/analyze-string",
          "16.1",
          S,
          _main (_countItems ("<xsl:analyze-string select='$s' regex='[0-9]+'><xsl:matching-substring>" +
                              "<xsl:sequence select='1'/></xsl:matching-substring></xsl:analyze-string>")),
          n -> {
            final String s = EScalingInput.getString (n);
            long nCount = 0;
            for (int i = 0; i < s.length (); ++i)
              if (s.charAt (i) == '1')
                nCount++;
            return _str (nCount);
          });
    _add (aList,
          "regex/non-matching",
          "16.1",
          S,
          _main (_countItems ("<xsl:analyze-string select='$s' regex=' '><xsl:non-matching-substring>" +
                              "<xsl:sequence select='1'/></xsl:non-matching-substring></xsl:analyze-string>")),
          n -> {
            final String s = EScalingInput.getString (n);
            long nCount = 0;
            boolean bIn = false;
            for (int i = 0; i < s.length (); ++i)
            {
              final boolean bSpace = s.charAt (i) == ' ';
              if (!bSpace && !bIn)
                nCount++;
              bIn = !bSpace;
            }
            return _str (nCount);
          });
    final String sAccumulator = "<xsl:accumulator name='c' initial-value='0' as='xs:integer'>" +
                                "<xsl:accumulator-rule match='item' select='$value + 1'/></xsl:accumulator>" +
                                "<xsl:mode use-accumulators='c'/>";
    _add (aList,
          "accumulator/after",
          "18",
          F,
          sAccumulator + _root ("<xsl:value-of select='accumulator-after(\"c\")'/>"),
          n -> _str (n));
    _add (aList,
          "accumulator/before-per-node",
          "18",
          F,
          sAccumulator + _root ("<xsl:value-of select='sum(doc/item ! accumulator-before(\"c\"))'/>"),
          // The rule of an item fires at its start, before accumulator-before reads the value
          n -> _str (_sumTo (n)));
    _add (aList,
          "key/unique-lookups",
          "20.2",
          F,
          "<xsl:key name='k' match='item' use='@n'/>" + _root ("<xsl:value-of select='sum(doc/item ! count(key(\"k\", string(@n))))'/>"),
          n -> _str (n));
    _add (aList,
          "key/one-lookup",
          "20.2",
          F,
          "<xsl:key name='k' match='item' use='@cat'/>" + _root ("<xsl:value-of select='count(key(\"k\", \"A\"))'/>"),
          n -> _str (n / 3));
    _add (aList,
          "key/composite",
          "20.2",
          F,
          "<xsl:key name='k' match='item' use='@cat, xs:integer(@n) mod 2' composite='yes'/>" +
             _root ("<xsl:value-of select='count(key(\"k\", (\"A\", 0)))'/>"),
          n -> _str (n / 6));
    _add (aList,
          "key/child-use",
          "20.2",
          F,
          "<xsl:key name='k' match='item' use='name'/>" + _root ("<xsl:value-of select='sum(doc/item ! count(key(\"k\", name)))'/>"),
          n -> _str (n));
    _addGrowing (aList,
                 "key/many-keys",
                 "20.2",
                 n -> _repeat ("<xsl:key name='k{i}' match='item' use='@n'/>", n) +
                      _root ("<xsl:value-of select='count(key(\"k" + n + "\", \"3\"))'/>"),
                 n -> "1");
    _add (aList,
          "fn/generate-id",
          "20.4",
          F,
          _root ("<xsl:value-of select='count(distinct-values(doc/item ! generate-id()))'/>"),
          n -> _str (n));
    _add (aList, "fn/snapshot", "20.5", F, _root ("<xsl:value-of select='count(doc/item ! snapshot(.))'/>"), n -> _str (n));
    _add (aList, "fn/copy-of", "20.5", F, _root ("<xsl:value-of select='sum(doc/item ! count(copy-of(.)/*))'/>"), n -> _str (2L * n));
    _add (aList,
          "fn/current",
          "20.4",
          F,
          _root ("<xsl:value-of select='count(doc/item[@cat = current()/doc/item[1]/@cat])'/>"),
          n -> _str ((n + 2) / 3));
  }

  /** XSLT 3.0 sections 11, 12 and 21: node construction, numbering, maps. */
  private static void _addConstruction (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    final EScalingInput F = EScalingInput.FLAT;
    final EScalingInput D = EScalingInput.DEEP;
    _add (aList,
          "create/literal-elements",
          "11.1",
          F,
          _root ("<xsl:variable name='r'><xsl:for-each select='doc/item'><r a='{@n}'><c/></r></xsl:for-each></xsl:variable>" +
                 "<xsl:value-of select='count($r/r)'/>"),
          n -> _str (n));
    _add (aList,
          "create/attributes",
          "11.3",
          N,
          _main ("<xsl:variable name='v'><xsl:element name='e'><xsl:for-each select='1 to $n'><xsl:attribute name='a{.}' select='.'/>" +
                 "</xsl:for-each></xsl:element></xsl:variable><xsl:value-of select='count($v/e/@*)'/>"),
          n -> _str (n));
    _add (aList,
          "create/same-attribute",
          "11.3",
          N,
          _main ("<xsl:variable name='v'><xsl:element name='e'><xsl:for-each select='1 to $n'><xsl:attribute name='a' select='.'/>" +
                 "</xsl:for-each></xsl:element></xsl:variable><xsl:value-of select='count($v/e/@*), string($v/e/@a)'/>"),
          n -> "1 " + n);
    _add (aList,
          "create/children",
          "11.2",
          N,
          _main ("<xsl:variable name='v'><xsl:element name='e'><xsl:for-each select='1 to $n'><c/></xsl:for-each></xsl:element>" +
                 "</xsl:variable><xsl:value-of select='count($v/e/c)'/>"),
          n -> _str (n));
    _add (aList,
          "create/namespaces",
          "11.7",
          N,
          _main ("<xsl:variable name='v'><xsl:element name='e'><xsl:for-each select='1 to $n'>" +
                 "<xsl:namespace name='p{.}' select='\"urn:\" || .'/></xsl:for-each></xsl:element></xsl:variable>" +
                 "<xsl:value-of select='count($v/e/namespace::*)'/>"),
          n -> _str (n + 1L));
    _add (aList,
          "create/text-merge",
          "11.4",
          N,
          _main ("<xsl:variable name='v'><xsl:for-each select='1 to $n'><xsl:text>a</xsl:text></xsl:for-each></xsl:variable>" +
                 "<xsl:value-of select='count($v/node()), string-length($v)'/>"),
          n -> "1 " + n);
    _add (aList,
          "create/sequence-to-text",
          "5.7.2",
          N,
          _main (_stringLength ("<xsl:sequence select='1 to $n'/>")),
          n -> _str (_digits (n) + n - 1));
    _add (aList,
          "create/value-of-separator",
          "11.4.3",
          N,
          _main (_stringLength ("<xsl:value-of select='1 to $n' separator=','/>")),
          n -> _str (_digits (n) + n - 1));
    _add (aList,
          "create/comments",
          "11.6",
          N,
          _main ("<xsl:variable name='v'><xsl:for-each select='1 to $n'><xsl:comment select='.'/></xsl:for-each></xsl:variable>" +
                 "<xsl:value-of select='count($v/comment())'/>"),
          n -> _str (n));
    _add (aList,
          "create/copy-of-flat",
          "11.9.2",
          F,
          _root ("<xsl:variable name='c'><xsl:copy-of select='.'/></xsl:variable><xsl:value-of select='count($c//*)'/>"),
          n -> _str (3L * n + 1));
    _add (aList,
          "create/copy-of-deep",
          "11.9.2",
          D,
          _root ("<xsl:variable name='c'><xsl:copy-of select='.'/></xsl:variable><xsl:value-of select='count($c//e)'/>"),
          n -> _str (n));
    _add (aList,
          "create/where-populated",
          "8.4",
          F,
          _root ("<xsl:variable name='v'><xsl:for-each select='doc/item'><r><xsl:where-populated><w>" +
                 "<xsl:if test='@cat = \"A\"'>x</xsl:if></w></xsl:where-populated></r></xsl:for-each></xsl:variable>" +
                 "<xsl:value-of select='count($v//w)'/>"),
          n -> _str (n / 3));
    _add (aList,
          "number/single",
          "12",
          F,
          _root (_stringLength ("<xsl:for-each select='doc/item'><xsl:number/></xsl:for-each>")),
          n -> _str (_digits (n)));
    _add (aList,
          "number/any",
          "12",
          F,
          _root (_stringLength ("<xsl:for-each select='doc/item/val'><xsl:number level='any' count='val'/></xsl:for-each>")),
          n -> _str (_digits (n)));
    _add (aList,
          "number/any-from",
          "12",
          F,
          _root (_stringLength ("<xsl:for-each select='doc/item'><xsl:number level='any' count='item' from='item[@cat = \"A\"]'/>" +
                                "</xsl:for-each>")),
          n -> _str (n));
    _add (aList,
          "number/multiple-deep",
          "12",
          D,
          _root (_stringLength ("<xsl:for-each select='(//e)[last()]'><xsl:number level='multiple' count='e'/></xsl:for-each>")),
          n -> _str (2L * n - 1));
    _add (aList,
          "number/format-number",
          "12",
          N,
          _main ("<xsl:value-of select='sum((1 to $n) ! string-length(format-number(., \"#,##0.00\")))'/>"),
          n -> {
            long ret = 0;
            for (int i = 1; i <= n; ++i)
            {
              final int d = Integer.toString (i).length ();
              ret += d + (d - 1) / 3 + 3;
            }
            return _str (ret);
          });
    _add (aList,
          "map/entries",
          "21.1",
          N,
          _main ("<xsl:variable name='m' as='map(*)'><xsl:map><xsl:for-each select='1 to $n'><xsl:map-entry key='.' select='. * 2'/>" +
                 "</xsl:for-each></xsl:map></xsl:variable><xsl:value-of select='map:size($m)'/>"),
          n -> _str (n));
    _add (aList,
          "map/merged-maps",
          "21.1",
          N,
          _main ("<xsl:variable name='m' as='map(*)'><xsl:map><xsl:for-each select='1 to $n'><xsl:sequence select='map { .: . }'/>" +
                 "</xsl:for-each></xsl:map></xsl:variable><xsl:value-of select='map:size($m)'/>"),
          n -> _str (n));
  }

  /** XSLT 3.0 sections 8.3, 23, 24, 25 and 26: try, diagnostics, evaluate, output. */
  private static void _addRuntime (@NonNull final ICommonsList <ScalingCase> aList)
  {
    final EScalingInput N = EScalingInput.NUMBER;
    final EScalingInput F = EScalingInput.FLAT;
    final EScalingInput D = EScalingInput.DEEP;
    _add (aList,
          "try/per-item",
          "8.3",
          N,
          _main ("<xsl:variable name='r' as='xs:decimal*'><xsl:for-each select='1 to $n'><xsl:try select='1 div (. mod 2)'>" +
                 "<xsl:catch select='0'/></xsl:try></xsl:for-each></xsl:variable><xsl:value-of select='sum($r)'/>"),
          n -> _str ((n + 1L) / 2));
    _add (aList,
          "message/many",
          "23.1",
          N,
          _main ("<xsl:for-each select='1 to $n'><xsl:message select='.'/></xsl:for-each><xsl:value-of select='$n'/>"),
          n -> _str (n),
          256_000);
    _add (aList,
          "assert/many",
          "23.2",
          N,
          _main (_countItems ("<xsl:for-each select='1 to $n'><xsl:assert test='. gt 0'/><xsl:sequence select='1'/></xsl:for-each>")),
          n -> _str (n));
    _add (aList,
          "evaluate/same",
          "10.4",
          N,
          _main ("<xsl:variable name='r' as='xs:integer*'><xsl:for-each select='1 to $n'><xsl:evaluate xpath='\". * 2\"' context-item='.'/>" +
                 "</xsl:for-each></xsl:variable><xsl:value-of select='sum($r)'/>"),
          n -> _str (2 * _sumTo (n)),
          128_000);
    _add (aList,
          "evaluate/distinct",
          "10.4",
          N,
          _main ("<xsl:variable name='r' as='xs:integer*'><xsl:for-each select='1 to $n'><xsl:evaluate xpath='\". + \" || .' context-item='.'/>" +
                 "</xsl:for-each></xsl:variable><xsl:value-of select='sum($r)'/>"),
          n -> _str (2 * _sumTo (n)),
          64_000);
    final String sXmlStart = STYLESHEET_START + "<xsl:output method='xml' omit-xml-declaration='yes'/>";
    _add (aList,
          "output/xml-flat",
          "25",
          F,
          n -> sXmlStart + _root ("<xsl:copy-of select='.'/>") + "</xsl:stylesheet>",
          EScalingInput::getFlatDocumentText,
          1,
          0,
          0);
    _add (aList,
          "output/xml-deep",
          "25",
          D,
          n -> sXmlStart + _root ("<xsl:copy-of select='.'/>") + "</xsl:stylesheet>",
          EScalingInput::getDeepDocumentText,
          1,
          0,
          0);
    _add (aList,
          "output/html-flat",
          "25",
          F,
          n -> STYLESHEET_START + "<xsl:output method='html' indent='no'/>" + _root ("<xsl:copy-of select='.'/>") + "</xsl:stylesheet>",
          EScalingInput::getFlatDocumentText,
          1,
          0,
          0);
    _add (aList,
          "output/text",
          "25",
          N,
          _main ("<xsl:for-each select='1 to $n'><xsl:value-of select='.'/></xsl:for-each>"),
          n -> _join (n, ""));
    _add (aList,
          "output/json-array",
          "25",
          N,
          n -> STYLESHEET_START + "<xsl:output method='json'/>" + _main ("<xsl:sequence select='array { 1 to $n }'/>") + "</xsl:stylesheet>",
          n -> "[" + _join (n, ",") + "]",
          1,
          0,
          0);
    _add (aList,
          "output/indent",
          "25",
          F,
          _root ("<xsl:value-of select='string-length(serialize(., map { \"method\": \"xml\", \"indent\": true() })) gt $n * 64'/>"),
          n -> "true");
    _addGrowing (aList,
                 "output/character-maps",
                 "25.1",
                 n -> "<xsl:output use-character-maps='m'/><xsl:character-map name='m'>" +
                      _characterMappings (n) +
                      "</xsl:character-map>" +
                      _root ("<xsl:text>abc</xsl:text>"),
                 n -> "abc");
    _add (aList,
          "result-document/many",
          "26",
          N,
          _main ("<xsl:for-each select='1 to $n'><xsl:result-document href='r{.}.txt'><xsl:value-of select='.'/></xsl:result-document>" +
                 "</xsl:for-each><xsl:text>done</xsl:text>"),
          n -> "done",
          128_000);
  }

  /** @return n output characters of the private use area mapped to "x" */
  @NonNull
  private static String _characterMappings (final int n)
  {
    final StringBuilder aSB = new StringBuilder ();
    for (int i = 0; i < n; ++i)
      aSB.append ("<xsl:output-character character='&#x").append (Integer.toHexString (0xF0000 + i)).append (";' string='x'/>");
    return aSB.toString ();
  }

  /** @return The attribute sets s1..sn, each using the one before and adding one attribute */
  @NonNull
  private static String _attributeSetChain (final int n)
  {
    final StringBuilder aSB = new StringBuilder ("<xsl:attribute-set name='s1'><xsl:attribute name='a1' select='1'/></xsl:attribute-set>");
    for (int i = 2; i <= n; ++i)
      aSB.append ("<xsl:attribute-set name='s")
         .append (i)
         .append ("' use-attribute-sets='s")
         .append (i - 1)
         .append ("'><xsl:attribute name='a")
         .append (i)
         .append ("' select='")
         .append (i)
         .append ("'/></xsl:attribute-set>");
    return aSB.toString ();
  }

  /** @return The named templates t1..tn, each calling the next, the last writing <code>x</code> */
  @NonNull
  private static String _templateChain (final int n)
  {
    final StringBuilder aSB = new StringBuilder ();
    for (int i = 1; i < n; ++i)
      aSB.append ("<xsl:template name='t").append (i).append ("'><xsl:call-template name='t").append (i + 1).append ("'/></xsl:template>");
    return aSB.append ("<xsl:template name='t").append (n).append ("'>x</xsl:template>").toString ();
  }

  /** The stylesheet itself grows: compiled and run for every measurement. */
  private static void _addStylesheets (@NonNull final ICommonsList <ScalingCase> aList)
  {
    _addGrowing (aList,
                 "stylesheet/named-template-chain",
                 "10.1",
                 n -> _root ("<xsl:call-template name='t1'/>") + _templateChain (n),
                 n -> "x");
    _addGrowing (aList,
                 "stylesheet/functions",
                 "10.3",
                 n -> _repeat ("<xsl:function name='f:g{i}' as='xs:integer'><xsl:sequence select='1'/></xsl:function>", n) +
                      _root ("<xsl:value-of select='sum((" + _repeat ("f:g{i}(),", n) + "0))'/>"),
                 n -> _str (n));
    _addGrowing (aList,
                 "stylesheet/nested-if",
                 "8.1",
                 n -> _root (_repeat ("<xsl:if test='$n ge 0'>", n) + "x" + "</xsl:if>".repeat (n)),
                 n -> "x");
    _addGrowing (aList,
                 "stylesheet/choose",
                 "8.2",
                 n -> _root ("<xsl:choose>" + _repeat ("<xsl:when test='$n = -{i}'>w</xsl:when>", n) + "<xsl:otherwise>o</xsl:otherwise></xsl:choose>"),
                 n -> "o");
    _addGrowing (aList,
                 "stylesheet/attribute-set-chain",
                 "10.2",
                 n -> _attributeSetChain (n) +
                      _root ("<xsl:variable name='v'><e xsl:use-attribute-sets='s" +
                             n +
                             "'/></xsl:variable><xsl:value-of select='count($v/e/@*)'/>"),
                 n -> _str (n));
    _addGrowing (aList,
                 "stylesheet/literal-nesting",
                 "11.1",
                 n -> _root ("<xsl:variable name='v'>" + "<x>".repeat (n) + "</x>".repeat (n) + "</xsl:variable><xsl:value-of select='count($v//x)'/>"),
                 n -> _str (n));
    _addGrowing (aList,
                 "stylesheet/text-run",
                 "11.4",
                 n -> _root (_stringLength ("<xsl:text>a</xsl:text>".repeat (n))),
                 n -> _str (n));
    _addGrowing (aList,
                 "stylesheet/avt-parts",
                 "5.6",
                 n -> _root ("<xsl:variable name='v'><e a='" + _repeat ("{{i}}", n) + "'/></xsl:variable><xsl:value-of select='string-length($v/e/@a)'/>"),
                 n -> _str (_digits (n)));
    _addGrowing (aList,
                 "stylesheet/tvt-parts",
                 "5.6.2",
                 n -> _root (_stringLength ("<xsl:text expand-text='yes'>" + _repeat ("{{i}}", n) + "</xsl:text>")),
                 n -> _str (_digits (n)));
  }

  /**
   * Add all XSLT cases.
   *
   * @param aList
   *        The list to add to.
   */
  static void addAllCases (@NonNull final ICommonsList <ScalingCase> aList)
  {
    _addCalibration (aList);
    _addRules (aList);
    _addRepetition (aList);
    _addGrouping (aList);
    _addCallables (aList);
    _addConstruction (aList);
    _addRuntime (aList);
    _addStylesheets (aList);
  }
}
