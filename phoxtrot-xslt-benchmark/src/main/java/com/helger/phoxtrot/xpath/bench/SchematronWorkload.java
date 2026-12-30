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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.base.string.StringImplode;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTransformRequest;

/**
 * Stylesheets of the shape the ISO Schematron skeleton generates (suggestion S62), over the
 * invoice document of {@link BenchData} with faults: every pattern is a mode of its own, which the
 * <code>/</code> template applies to the document node; each rule is a template with a priority
 * that falls in rule order, which tests its assertion with <code>xsl:choose</code> and applies the
 * mode to <code>@*|*|comment()|processing-instruction()</code>; every mode ends with
 * <code>text()</code> at priority -1 and <code>@*|node()</code> at priority -2, which walk the
 * whole tree once per pattern. A failed assertion writes a letter and the line ID. The case is the
 * kind of rules:
 * <ul>
 * <li><code>skeleton</code>: eight patterns with rules on exact names, the pattern <code>/</code>
 * and an absolute path</li>
 * <li><code>codelist</code>: code list checks <code>some $c in $list satisfies $c = @a</code>
 * (and <code>E = $c</code>) against global lists of about 150 codes</li>
 * <li><code>parent</code>: rules <code>p/*</code> and <code>p/@*</code>, most of them for
 * parents the document does not contain, as the EHF rules have them</li>
 * <li><code>descendant</code>: rules <code>p//*[q]</code> with a predicate on the last step, most
 * of them for names the document does not contain</li>
 * <li><code>samepath</code>: many rules with the same steps and different predicates on the last
 * step (<code>/invoice/lines/line/tax[@rate = 'R1']</code>, ...), which the node passes structurally
 * and fails by the predicate, before the rule that matches, as the PINT rules have them (suggestion
 * S69)</li>
 * <li><code>scope-rules</code>, <code>scope-paths</code>, <code>scope-names</code>: a scope check
 * (whitelist) of 68 allowed element paths under 30 names, most of them for elements the document
 * does not contain, in which <code>note</code> is not allowed (suggestion S76):
 * <code>scope-rules</code> as one rule with an empty assertion per allowed path and a last rule
 * <code>//*</code>; <code>scope-paths</code> as one rule
 * <code>*[not((self::C and parent::B[parent::A[not(parent::*)]]) or ...)]</code> with one operand
 * per path in path order; <code>scope-names</code> as <code>scope-paths</code> with the operands
 * grouped by the element name (<code>self::C and (parent::B[...] or parent::X[...])</code>)</li>
 * </ul>
 * Measured: one transformation including the serialisation of the text result; not measured:
 * generating and parsing the document and compiling the stylesheet.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class SchematronWorkload implements IWorkload
{
  /** The number of invoice lines of the document of the JMH benchmark (about 2,000 elements). */
  public static final int DEFAULT_SIZE = 200;

  /** The number of rules for names the document does not contain, per pattern that has them. */
  private static final int ABSENT_RULES = 60;

  /** The number of rules with the same steps that differ only in their predicate. */
  private static final int SAME_PATH_RULES = 20;

  /** The number of additional codes of each code list. */
  private static final int EXTRA_CODES = 150;

  /** The number of element names of the scope check that the document does not contain. */
  private static final int SCOPE_ABSENT_NAMES = 16;

  /** The IDs of all cases in their order. */
  private static final List <String> CASES = List.of ("skeleton",
                                                      "codelist",
                                                      "parent",
                                                      "descendant",
                                                      "samepath",
                                                      "scope-rules",
                                                      "scope-paths",
                                                      "scope-names");

  /**
   * One rule: its pattern, its assertion, the report of a failed assertion and the lines whose node
   * fails it (in document order, one report per failing line; <code>null</code> for a rule that
   * never fails).
   */
  @Immutable
  private record Rule (@NonNull String sMatch,
                       @NonNull String sTest,
                       @NonNull String sReport,
                       @Nullable Predicate <BenchData.Line> aFails,
                       @Nullable Function <BenchData.Line, String> aReport)
  {
    Rule (@NonNull final String sMatch, @NonNull final String sTest)
    {
      this (sMatch, sTest, "'never'", null, null);
    }
  }

  @NonNull
  private static String _getNormalizedSpace (@NonNull final String sText)
  {
    return sText.trim ().replaceAll (" +", " ");
  }

  @NonNull
  private static List <Rule> _absentRules (@NonNull final String sFormat)
  {
    final ICommonsList <Rule> ret = new CommonsArrayList <> ();
    for (int i = 0; i < ABSENT_RULES; ++i)
      ret.add (new Rule (sFormat.replace ("#", Integer.toString (i)), "false()"));
    return ret;
  }

  @NonNull
  private static List <Rule> _samePathRules (@NonNull final String sFormat)
  {
    final ICommonsList <Rule> ret = new CommonsArrayList <> ();
    for (int i = 0; i < SAME_PATH_RULES; ++i)
      ret.add (new Rule (sFormat.replace ("#", Integer.toString (i)), "false()"));
    return ret;
  }

  /**
   * @return The allowed element paths of the scope check, each as its element names from the
   *         document element down, in the order of a document: every element that the document
   *         contains except <code>note</code>, the names of the document below other parents, and
   *         names the document does not contain below the document element, the supplier and the
   *         lines.
   */
  @NonNull
  private static List <List <String>> _getScopePaths ()
  {
    final ICommonsList <List <String>> ret = new CommonsArrayList <> ();
    ret.add (List.of ("invoice"));
    for (int i = 0; i < SCOPE_ABSENT_NAMES; ++i)
      ret.add (List.of ("invoice", "ext" + i));
    ret.add (List.of ("invoice", "supplier"));
    for (final String sName : new String [] { "name", "country", "item", "sku", "qty", "price" })
      ret.add (List.of ("invoice", "supplier", sName));
    for (int i = 0; i < SCOPE_ABSENT_NAMES; ++i)
      ret.add (List.of ("invoice", "supplier", "ext" + i));
    ret.add (List.of ("invoice", "lines"));
    ret.add (List.of ("invoice", "lines", "line"));
    for (final String sName : new String [] { "item", "sku", "qty", "price", "tax", "period" })
      ret.add (List.of ("invoice", "lines", "line", sName));
    for (int i = 0; i < SCOPE_ABSENT_NAMES; ++i)
      ret.add (List.of ("invoice", "lines", "line", "ext" + i));
    for (final String sName : new String [] { "start", "end", "name", "country" })
      ret.add (List.of ("invoice", "lines", "line", "period", sName));
    return ret;
  }

  /**
   * @return The test of the ancestors of a scope path for its last element:
   *         <code>parent::B[parent::A[not(parent::*)]]</code> for <code>/A/B/C</code>,
   *         <code>not(parent::*)</code> for <code>/A</code>.
   */
  @NonNull
  private static String _getScopeParentChain (@NonNull final List <String> aPath)
  {
    String ret = "not(parent::*)";
    for (int i = 0; i < aPath.size () - 1; ++i)
      ret = "parent::" + aPath.get (i) + "[" + ret + "]";
    return ret;
  }

  /**
   * @param bGrouped
   *        <code>true</code> to group the operands by the element name
   * @return The rule context <code>*[not(...)]</code> of the scope check as one predicate.
   */
  @NonNull
  private static String _getScopePredicateMatch (final boolean bGrouped)
  {
    final List <List <String>> aPaths = _getScopePaths ();
    final ICommonsList <String> aOperands = new CommonsArrayList <> ();
    if (bGrouped)
    {
      final Map <String, ICommonsList <String>> aChains = new LinkedHashMap <> ();
      for (final List <String> aPath : aPaths)
        aChains.computeIfAbsent (aPath.get (aPath.size () - 1), k -> new CommonsArrayList <> ()).add (_getScopeParentChain (aPath));
      for (final Map.Entry <String, ICommonsList <String>> aEntry : aChains.entrySet ())
        aOperands.add ("(self::" + aEntry.getKey () + " and (" + StringImplode.getImploded (" or ", aEntry.getValue ()) + "))");
    }
    else
      for (final List <String> aPath : aPaths)
        aOperands.add ("(self::" + aPath.get (aPath.size () - 1) + " and " + _getScopeParentChain (aPath) + ")");
    return "*[not(" + StringImplode.getImploded (" or ", aOperands) + ")]";
  }

  /**
   * @return The rules of each pattern of a case, <code>null</code> for an unknown case.
   */
  @Nullable
  private static List <List <Rule>> _getPatterns (@NonNull final String sCase)
  {
    final Rule aQty = new Rule ("line",
                                "xs:integer(qty) gt 0",
                                "concat('q', @id, ';')",
                                aLine -> aLine.qty () == 0,
                                aLine -> "q" + aLine.id () + ";");
    final Rule aTax = new Rule ("tax",
                                "@rate != '0' or @reason",
                                "concat('t', ../@id, ';')",
                                aLine -> "0".equals (aLine.taxRate ()) && aLine.reason () == null,
                                aLine -> "t" + aLine.id () + ";");
    switch (sCase)
    {
      case "skeleton":
        return List.of (List.of (new Rule ("/", "exists(invoice)"), new Rule ("invoice", "@currency = 'EUR'")),
                        List.of (aQty),
                        List.of (new Rule ("sku",
                                           ". = upper-case(.)",
                                           "concat('s', ../@id, ';')",
                                           aLine -> !aLine.sku ().equals (aLine.sku ().toUpperCase (Locale.ROOT)),
                                           aLine -> "s" + aLine.id () + ";")),
                        List.of (new Rule ("period",
                                           "xs:date(start) le xs:date(end)",
                                           "concat('p', ../@id, ';')",
                                           aLine -> aLine.start ().isAfter (aLine.end ()),
                                           aLine -> "p" + aLine.id () + ";")),
                        List.of (aTax),
                        List.of (new Rule ("item", "normalize-space(.) != ''"), new Rule ("price", ". castable as xs:decimal")),
                        List.of (new Rule ("/", "true()"),
                                 new Rule ("/invoice/supplier/country", ". = 'AT'"),
                                 new Rule ("supplier/name", ". != ''")),
                        List.of (new Rule ("@id", ". castable as xs:integer or starts-with(., 'INV-')"), new Rule ("note", "string-length(.) lt 100")));
      case "codelist":
        return List.of (List.of (new Rule ("tax", "some $c in $rates satisfies $c = @rate")),
                        List.of (new Rule ("tax[@rate = '0']",
                                           "some $c in $reasons satisfies $c = @reason",
                                           "concat('t', ../@id, ';')",
                                           aLine -> "0".equals (aLine.taxRate ()) && aLine.reason () == null,
                                           aLine -> "t" + aLine.id () + ";")),
                        List.of (new Rule ("line",
                                           "some $c in $cats satisfies $c = @cat",
                                           "concat('c', @id, ';')",
                                           aLine -> "C".equals (aLine.cat ()),
                                           aLine -> "c" + aLine.id () + ";")),
                        List.of (new Rule ("sku",
                                           "some $c in $letters satisfies substring(., 1, 1) = $c",
                                           "concat('s', ../@id, ';')",
                                           aLine -> !Character.isUpperCase (aLine.sku ().charAt (0)),
                                           aLine -> "s" + aLine.id () + ";")));
      case "parent":
      {
        final ICommonsList <Rule> aElements = new CommonsArrayList <> (_absentRules ("x#/*"));
        aElements.add (new Rule ("line/*",
                                 "not(self::note) or . = normalize-space(.)",
                                 "concat('n', ../@id, ';')",
                                 aLine -> !aLine.note ().equals (_getNormalizedSpace (aLine.note ())),
                                 aLine -> "n" + aLine.id () + ";"));
        aElements.add (new Rule ("period/*", ". castable as xs:date"));
        aElements.add (new Rule ("supplier/*", ". != ''"));
        final ICommonsList <Rule> aAttributes = new CommonsArrayList <> (_absentRules ("x#/@*"));
        aAttributes.add (new Rule ("line/@cat", ". = ('A', 'B', 'C')"));
        aAttributes.add (new Rule ("tax/@*", ". != ''"));
        return List.of (aElements, aAttributes);
      }
      case "descendant":
      {
        final ICommonsList <Rule> aRules = new CommonsArrayList <> (_absentRules ("x#//*[@y]"));
        aRules.add (new Rule ("lines//*[@reason]", "@rate = '0'"));
        aRules.add (new Rule ("invoice//*[qty = 0]", "false()", "concat('q', @id, ';')", aLine -> aLine.qty () == 0, aLine -> "q" + aLine.id () + ";"));
        aRules.add (new Rule ("lines//*[period]", "exists(sku)"));
        return List.of (aRules);
      }
      case "samepath":
      {
        // The values in the predicates of the leading rules never occur in the document
        final ICommonsList <Rule> aTaxRules = new CommonsArrayList <> (_samePathRules ("/invoice/lines/line/tax[normalize-space(@rate) = 'R#']"));
        aTaxRules.add (new Rule ("/invoice/lines/line/tax[normalize-space(@rate) = '0']",
                                 "exists(@reason)",
                                 "concat('t', ../@id, ';')",
                                 aLine -> "0".equals (aLine.taxRate ()) && aLine.reason () == null,
                                 aLine -> "t" + aLine.id () + ";"));
        final ICommonsList <Rule> aLines = new CommonsArrayList <> (_samePathRules ("/invoice/lines/line[@cat = 'K#'][qty]"));
        aLines.add (new Rule ("/invoice/lines/line[@cat = 'C'][qty]",
                              "false()",
                              "concat('c', @id, ';')",
                              aLine -> "C".equals (aLine.cat ()),
                              aLine -> "c" + aLine.id () + ";"));
        return List.of (aTaxRules, aLines);
      }
      case "scope-rules":
      {
        final ICommonsList <Rule> aRules = new CommonsArrayList <> ();
        for (final List <String> aPath : _getScopePaths ())
          aRules.add (new Rule ("/" + StringImplode.getImploded ("/", aPath), "true()"));
        aRules.add (new Rule ("//*", "false()", "concat('n', ../@id, ';')", aLine -> true, aLine -> "n" + aLine.id () + ";"));
        return List.of (aRules);
      }
      case "scope-paths":
      case "scope-names":
        return List.of (List.of (new Rule (_getScopePredicateMatch ("scope-names".equals (sCase)),
                                           "false()",
                                           "concat('n', ../@id, ';')",
                                           aLine -> true,
                                           aLine -> "n" + aLine.id () + ";")));
      default:
        return null;
    }
  }

  private final TransformInput m_aInput;
  private final IXdmNode m_aDoc;
  private final XsltExecutable m_aExecutable;

  @NonNull
  private static String _getCodeList (@NonNull final String sName, @NonNull final String sPrefix, @NonNull final String... aCodes)
  {
    final StringBuilder aSB = new StringBuilder ("<xsl:variable name=\"").append (sName).append ("\" select=\"(");
    for (final String sCode : aCodes)
      aSB.append ('\'').append (sCode).append ("', ");
    for (int i = 0; i < EXTRA_CODES; ++i)
    {
      if (i > 0)
        aSB.append (", ");
      aSB.append ('\'').append (sPrefix).append (i).append ('\'');
    }
    return aSB.append (")\"/>").toString ();
  }

  @NonNull
  private static String _createStylesheet (@NonNull final List <List <Rule>> aPatterns)
  {
    final StringBuilder aSB = new StringBuilder ();
    aSB.append ("<xsl:stylesheet version=\"2.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\"" +
                " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">");
    aSB.append ("<xsl:output method=\"text\"/>");
    aSB.append (_getCodeList ("rates", "R", "19", "7", "0"));
    aSB.append (_getCodeList ("reasons", "E", "export"));
    aSB.append (_getCodeList ("cats", "K", "A", "B"));
    aSB.append ("<xsl:variable name=\"letters\" select=\"('A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'I', 'J', 'K', 'L', 'M'," +
                " 'N', 'O', 'P', 'Q', 'R', 'S', 'T', 'U', 'V', 'W', 'X', 'Y', 'Z')\"/>");
    aSB.append ("<xsl:template match=\"text()\" priority=\"-1\"/>");
    aSB.append ("<xsl:template match=\"/\">");
    for (int i = 0; i < aPatterns.size (); ++i)
      aSB.append ("<xsl:apply-templates mode=\"M").append (i).append ("\" select=\"/\"/>");
    aSB.append ("</xsl:template>");
    for (int i = 0; i < aPatterns.size (); ++i)
    {
      final String sMode = "M" + i;
      final List <Rule> aRules = aPatterns.get (i);
      for (int j = 0; j < aRules.size (); ++j)
      {
        final Rule aRule = aRules.get (j);
        aSB.append ("<xsl:template match=\"")
           .append (aRule.sMatch ())
           .append ("\" mode=\"")
           .append (sMode)
           .append ("\" priority=\"")
           .append (1000 - j)
           .append ("\"><xsl:choose><xsl:when test=\"")
           .append (aRule.sTest ())
           .append ("\"/><xsl:otherwise><xsl:value-of select=\"")
           .append (aRule.sReport ())
           .append ("\"/></xsl:otherwise></xsl:choose><xsl:apply-templates mode=\"")
           .append (sMode)
           .append ("\" select=\"@*|*|comment()|processing-instruction()\"/></xsl:template>");
      }
      aSB.append ("<xsl:template match=\"text()\" mode=\"").append (sMode).append ("\" priority=\"-1\"/>");
      aSB.append ("<xsl:template match=\"@*|node()\" mode=\"")
         .append (sMode)
         .append ("\" priority=\"-2\"><xsl:apply-templates mode=\"")
         .append (sMode)
         .append ("\" select=\"@*|*|comment()|processing-instruction()\"/></xsl:template>");
    }
    aSB.append ("</xsl:stylesheet>");
    return aSB.toString ();
  }

  /**
   * @param sCase
   *        One of {@link #getAllCaseIDs()}.
   * @param nSize
   *        The number of invoice lines of the document.
   * @throws Exception
   *         if parsing or compiling fails
   */
  public SchematronWorkload (@NonNull final String sCase, final int nSize) throws Exception
  {
    m_aInput = createInput (sCase, nSize);
    m_aDoc = BenchData.parse (m_aInput.document (), m_aInput.systemID ());
    m_aExecutable = BenchExplain.apply (XsltCompiler.compile (m_aInput.stylesheet (), new XsltCompileOptions ()));
  }

  /**
   * Check the result: the patterns run one after the other, each over the document in document
   * order; a pattern whose rules can fail has one failing rule, which fires once per line.
   */
  private static void _verify (@NonNull final List <List <Rule>> aPatterns,
                               @NonNull final BenchData aData,
                               @NonNull final String sResult)
  {
    final StringBuilder aExpected = new StringBuilder ();
    final ICommonsList <BenchData.Line> aLines = aData.getAllLines ();
    for (final List <Rule> aRules : aPatterns)
      for (final Rule aRule : aRules)
        if (aRule.aFails () != null)
          for (final BenchData.Line aLine : aLines)
            if (aRule.aFails ().test (aLine))
              aExpected.append (aRule.aReport ().apply (aLine));
    BenchAssert.assertEquals ("Schematron output", aExpected.toString (), sResult);
  }

  /**
   * @param sCase
   *        The case ID.
   * @param nSize
   *        The number of invoice lines of the document.
   * @return The generated stylesheet and document and the check of the result. Never
   *         <code>null</code>.
   * @throws IllegalArgumentException
   *         for an unknown case
   */
  @NonNull
  public static TransformInput createInput (@NonNull final String sCase, final int nSize)
  {
    final List <List <Rule>> aPatterns = _getPatterns (sCase);
    if (aPatterns == null)
      throw new IllegalArgumentException ("Unknown Schematron case '" + sCase + "'");
    final BenchData aData = BenchData.create (nSize, true);
    return new TransformInput (_createStylesheet (aPatterns),
                               aData.getBytes (),
                               "urn:bench:invoice.xml",
                               sResult -> _verify (aPatterns, aData, sResult));
  }

  /** @return The IDs of all cases in their order. Never <code>null</code>. */
  @NonNull
  public static List <String> getAllCaseIDs ()
  {
    return CASES;
  }

  @NonNull
  public Object run ()
  {
    // No instruction limit: the default limit would stop large sizes
    final XsltTransformRequest aRequest = new XsltTransformRequest ().setGlobalContextItem (m_aDoc)
                                                                     .setMaxSteps (Long.MAX_VALUE);
    return m_aExecutable.transform (aRequest).principalSerialized ();
  }

  public void verify (@NonNull final Object aResult)
  {
    m_aInput.verify ((String) aResult);
  }
}
