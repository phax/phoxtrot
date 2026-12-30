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
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTransformRequest;

/**
 * A compiled Schematron whose time goes into the rules and their tests (go-xslt `b6e6b1c`,
 * suggestion S82): the lines of {@link BenchData} with faults written as a trade document in a
 * vocabulary of deep, long names in namespaces with long URIs, and one mode of about a hundred rules,
 * most of them for a few names and told apart by the value of a child element
 * (&lt;code&gt;ram:Tax[ram:CategoryCode = 'S']&lt;/code&gt;) or of an attribute
 * (&lt;code&gt;ram:ID[@schemeID = 'VA']&lt;/code&gt;, &lt;code&gt;ram:*[@schemeID = 'X1']&lt;/code&gt;), with tests of a
 * hundred characters and more that begin with &lt;code&gt;//&lt;/code&gt; and join paths by
 * &lt;code&gt;and&lt;/code&gt; and &lt;code&gt;or&lt;/code&gt;. Each rule tests its assertions with
 * &lt;code&gt;xsl:choose&lt;/code&gt; and applies the mode to the child elements; &lt;code&gt;text()&lt;/code&gt; at
 * priority -1 and &lt;code&gt;@*|node()&lt;/code&gt; at priority -2 walk the rest of the tree. A failed
 * assertion writes its ID and the ID of its line. Two assertions fail: the quantity of a line
 * (every 41st is 0) and the exemption reason of a line taxed with category &lt;code&gt;E&lt;/code&gt; (rate 0,
 * every third without a reason).
 * &lt;p&gt;
 * Measured: one transformation including the serialisation of the text result; not measured:
 * generating and parsing the document and compiling the stylesheet.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class SchematronValueWorkload implements IWorkload
{
  /** The only case of this workload. */
  public static final String CASE = "values";

  /** The namespaces of the trade document: long URIs that differ in a few letters. */
  private static final String TRADE_NS = " xmlns:rsm=\"urn:example:organisation:trade:data:standard:CrossBorderInvoiceMessage:release:100\"" +
                                         " xmlns:ram=\"urn:example:organisation:trade:data:standard:ReusableBusinessInformationEntity:100\"" +
                                         " xmlns:udt=\"urn:example:organisation:trade:data:standard:UnqualifiedDataTypeEntity:release:100\"" +
                                         " xmlns:qdt=\"urn:example:organisation:trade:data:standard:QualifiedDataTypeEntity:release:100\"";

  /** The tax categories the rules are written for; the document uses S, AA and E. */
  private static final List <String> TAX_CATEGORIES = List.of ("S", "Z", "E", "AE", "K", "G", "O", "L", "M", "AA");

  /** The parties the rules are written for; the document has the first two. */
  private static final List <String> PARTIES = List.of ("SellerParty", "BuyerParty", "SellerAgentParty", "ShipToParty", "Payee");

  /** The number of rules for elements the document does not contain. */
  private static final int ABSENT_RULES = 30;

  /** The number of rules for attribute values the document does not contain. */
  private static final int ABSENT_SCHEME_RULES = 10;

  /** The total of the taxes of the document, a fixed value. */
  private static final BigDecimal TAX_TOTAL = new BigDecimal ("57.00");

  /** The amount of the allowance of the document, a fixed value. */
  private static final BigDecimal ALLOWANCE = new BigDecimal ("1.00");

  private static final String SELLER_VA = "//ram:SellerParty/ram:TaxRegistration/ram:ID[@schemeID = 'VA']";
  private static final String AGENT_VA = "//ram:SellerAgentParty/ram:TaxRegistration/ram:ID[@schemeID = 'VA']";
  private static final String BUYER_VA = "//ram:BuyerParty/ram:TaxRegistration/ram:ID[@schemeID = 'VA']";

  /** One rule: its pattern and its assertions. */
  @Immutable
  private record Rule (@NonNull String sMatch, @NonNull List <String> aTests)
  {}

  private final TransformInput m_aInput;
  private final IXdmNode m_aDoc;
  private final XsltExecutable m_aExecutable;

  /**
   * @return The tax category of a line: S for 19, AA for 7, E for 0.
   */
  @NonNull
  private static String _getCategory (final BenchData.@NonNull Line aLine)
  {
    switch (aLine.taxRate ())
    {
      case "19":
        return "S";
      case "7":
        return "AA";
      default:
        return "E";
    }
  }

  @NonNull
  private static BigDecimal _getLineAmount (final BenchData.@NonNull Line aLine)
  {
    return aLine.price ().multiply (BigDecimal.valueOf (aLine.qty ()));
  }

  private static void _appendParty (@NonNull final StringBuilder aSB, @NonNull final String sName, @NonNull final String sRole)
  {
    aSB.append ("   <ram:")
       .append (sName)
       .append ("><ram:ID>")
       .append (sRole)
       .append ("</ram:ID><ram:Name>")
       .append (sRole)
       .append (" Ltd</ram:Name><ram:Contact><ram:PersonName>N N</ram:PersonName><ram:Phone><ram:Number>0123 456</ram:Number></ram:Phone></ram:Contact>")
       .append ("<ram:Address><ram:Postcode>12345</ram:Postcode><ram:Line>Street 1</ram:Line><ram:City>Town</ram:City><ram:Country>DE</ram:Country></ram:Address>")
       .append ("<ram:TaxRegistration><ram:ID schemeID=\"FC\">12/345</ram:ID></ram:TaxRegistration>")
       .append ("<ram:TaxRegistration><ram:ID schemeID=\"VA\">DE123456789</ram:ID></ram:TaxRegistration></ram:")
       .append (sName)
       .append (">\n");
  }

  /**
   * @return The trade document of the lines: per line its ID, product, net price, quantity, tax
   *         (category, an exemption reason if the line has one, rate) and line amount; the
   *         settlement with one tax per category of the lines, an allowance and the totals.
   */
  @NonNull
  private static String _createDocument (@NonNull final List <BenchData.Line> aLines)
  {
    final StringBuilder aSB = new StringBuilder (aLines.size () * 800 + 4000);
    aSB.append ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<rsm:Message")
       .append (TRADE_NS)
       .append (">\n <rsm:Context><ram:Guideline><ram:ID>urn:example:guideline:1</ram:ID></ram:Guideline></rsm:Context>\n")
       .append (" <rsm:Document><ram:ID>R-1</ram:ID><ram:TypeCode>380</ram:TypeCode><ram:IssueDate><udt:Date format=\"102\">20260115</udt:Date></ram:IssueDate>")
       .append ("<ram:Note><ram:Content>Thank you</ram:Content></ram:Note></rsm:Document>\n <rsm:Transaction>\n");
    BigDecimal aLineTotal = BigDecimal.ZERO;
    for (final BenchData.Line aLine : aLines)
    {
      final BigDecimal aAmount = _getLineAmount (aLine);
      aLineTotal = aLineTotal.add (aAmount);
      aSB.append ("  <ram:IncludedLine><ram:LineDocument><ram:LineID>")
         .append (aLine.id ())
         .append ("</ram:LineID></ram:LineDocument><ram:Product><ram:SellerID>")
         .append (aLine.sku ())
         .append ("</ram:SellerID><ram:Name>")
         .append (aLine.item ())
         .append ("</ram:Name></ram:Product>\n   <ram:LineAgreement><ram:NetPrice><ram:Amount>")
         .append (aLine.price ().toPlainString ())
         .append ("</ram:Amount></ram:NetPrice></ram:LineAgreement><ram:LineDelivery><ram:Quantity unitCode=\"C62\">")
         .append (aLine.qty ())
         .append ("</ram:Quantity></ram:LineDelivery>\n   <ram:LineSettlement><ram:Tax><ram:TypeCode>VAT</ram:TypeCode><ram:CategoryCode>")
         .append (_getCategory (aLine))
         .append ("</ram:CategoryCode>");
      if (aLine.reason () != null)
        aSB.append ("<ram:ExemptionReason>").append (aLine.reason ()).append ("</ram:ExemptionReason>");
      aSB.append ("<ram:Rate>")
         .append (aLine.taxRate ())
         .append ("</ram:Rate></ram:Tax><ram:Total><ram:LineAmount>")
         .append (aAmount.toPlainString ())
         .append ("</ram:LineAmount></ram:Total></ram:LineSettlement></ram:IncludedLine>\n");
    }
    aSB.append ("  <ram:Agreement>\n");
    _appendParty (aSB, "SellerParty", "Seller");
    _appendParty (aSB, "BuyerParty", "Buyer");
    aSB.append ("  </ram:Agreement>\n  <ram:Delivery><ram:Event><ram:Date><udt:Date format=\"102\">20260114</udt:Date></ram:Date></ram:Event></ram:Delivery>\n")
       .append ("  <ram:Settlement><ram:Reference>R-1</ram:Reference><ram:Currency>EUR</ram:Currency>\n")
       .append ("   <ram:Means><ram:TypeCode>58</ram:TypeCode><ram:Account><ram:IBAN>DE0012</ram:IBAN></ram:Account></ram:Means>\n");
    for (final String sCategory : new String [] { "S", "AA", "E" })
      aSB.append ("   <ram:Tax><ram:Amount>19.00</ram:Amount><ram:TypeCode>VAT</ram:TypeCode><ram:Basis>100.00</ram:Basis><ram:CategoryCode>")
         .append (sCategory)
         .append ("</ram:CategoryCode><ram:Rate>19</ram:Rate></ram:Tax>\n");
    final BigDecimal aBasis = aLineTotal.subtract (ALLOWANCE);
    final BigDecimal aGrand = aBasis.add (TAX_TOTAL);
    aSB.append ("   <ram:Allowance><ram:Charge><udt:Indicator>false</udt:Indicator></ram:Charge><ram:Amount>")
       .append (ALLOWANCE.toPlainString ())
       .append ("</ram:Amount><ram:Reason>Bonus</ram:Reason><ram:Tax><ram:TypeCode>VAT</ram:TypeCode><ram:CategoryCode>S</ram:CategoryCode><ram:Rate>19</ram:Rate></ram:Tax></ram:Allowance>\n")
       .append ("   <ram:Summation><ram:LineTotal>")
       .append (aLineTotal.toPlainString ())
       .append ("</ram:LineTotal><ram:TaxBasisTotal>")
       .append (aBasis.toPlainString ())
       .append ("</ram:TaxBasisTotal><ram:TaxTotal currencyID=\"EUR\">")
       .append (TAX_TOTAL.toPlainString ())
       .append ("</ram:TaxTotal><ram:GrandTotal>")
       .append (aGrand.toPlainString ())
       .append ("</ram:GrandTotal><ram:Due>")
       .append (aGrand.toPlainString ())
       .append ("</ram:Due></ram:Summation>\n  </ram:Settlement>\n </rsm:Transaction>\n</rsm:Message>\n");
    return aSB.toString ();
  }

  /**
   * @return The rules in priority order, best first.
   */
  @NonNull
  private static ICommonsList <Rule> _createRules ()
  {
    final ICommonsList <Rule> ret = new CommonsArrayList <> ();
    for (final String sCategory : TAX_CATEGORIES)
    {
      final String sIs = "[ram:CategoryCode = '" + sCategory + "']";
      ret.add (new Rule ("//ram:Settlement/ram:Tax" + sIs,
                         List.of ("(//ram:Settlement/ram:Tax/ram:Amount) and ram:Rate != ''",
                                  "not((" + SELLER_VA + " or " + AGENT_VA + ") and not(" + BUYER_VA + " or //ram:BuyerParty/ram:Legal/ram:ID))",
                                  "count(//ram:Settlement/ram:Tax" + sIs + ") = 1")));
      final ICommonsList <String> aLineTests = new CommonsArrayList <> ();
      aLineTests.add ("(" + SELLER_VA + " or " + AGENT_VA + ") and ram:Rate &gt;= 0");
      aLineTests.add ("exists(//ram:Settlement/ram:Tax[ram:TypeCode = 'VAT']" + sIs + ") or not(ram:TypeCode = 'VAT')");
      // The one failing assertion of the line taxes: a line taxed with category E needs a reason
      if ("E".equals (sCategory))
        aLineTests.add ("normalize-space(ram:ExemptionReason) != ''");
      ret.add (new Rule ("//ram:LineSettlement/ram:Tax" + sIs, aLineTests));
      for (final String sIndicator : new String [] { "false", "true" })
        ret.add (new Rule ("//ram:Allowance[ram:Charge/udt:Indicator = '" + sIndicator + "']/ram:Tax" + sIs,
                           List.of ("(" + SELLER_VA + " or " + AGENT_VA + ") and not(ram:Rate = 0)")));
    }
    ret.add (new Rule ("/rsm:Message",
                       List.of ("normalize-space(rsm:Context/ram:Guideline/ram:ID) != ''",
                                "not(//ram:IncludedLine/ram:LineSettlement/ram:Tax[ram:CategoryCode = 'O']) or not(//ram:Settlement/ram:Tax[ram:CategoryCode != 'O'])",
                                "not(//ram:Tax/ram:CategoryCode[. = 'IC']) or (//ram:Delivery/ram:Address/ram:Country and //ram:Delivery/ram:Event/ram:Date)",
                                "exists(//ram:IncludedLine) and not(//ram:Settlement/ram:Payee[ram:Name = //ram:SellerParty/ram:Name])")));
    ret.add (new Rule ("//ram:Summation",
                       List.of ("ram:LineTotal and ram:TaxBasisTotal and ram:GrandTotal and ram:Due",
                                "xs:decimal(ram:GrandTotal) = xs:decimal(ram:TaxBasisTotal) + sum(ram:TaxTotal[@currencyID = //ram:Settlement/ram:Currency]/xs:decimal(.))",
                                "ram:Due = 0 or (//ram:Settlement/ram:Means/ram:TypeCode = '58' and //ram:Settlement/ram:Means/ram:Account/ram:IBAN)")));
    // The one failing assertion of the lines: the quantity must not be 0 (the third test)
    ret.add (new Rule ("//ram:IncludedLine",
                       List.of ("ram:LineDocument/ram:LineID != '' and ram:Product/ram:Name != ''",
                                "ram:LineDelivery/ram:Quantity/@unitCode and ram:LineAgreement/ram:NetPrice/ram:Amount &gt;= 0",
                                "xs:decimal(ram:LineDelivery/ram:Quantity) gt 0",
                                "xs:decimal(ram:LineAgreement/ram:NetPrice/ram:Amount) * xs:decimal(ram:LineDelivery/ram:Quantity) = xs:decimal(ram:LineSettlement/ram:Total/ram:LineAmount)")));
    for (final String sParty : PARTIES)
    {
      ret.add (new Rule ("//ram:Agreement/ram:" + sParty + "/ram:Address",
                         List.of ("ram:Country != '' and ram:City and not(ram:Postcode = '')")));
      ret.add (new Rule ("//ram:Agreement/ram:" + sParty, List.of ("ram:Name != '' and (ram:Address or ram:Contact/ram:Phone/ram:Number)")));
      for (final String sScheme : new String [] { "VA", "FC" })
        ret.add (new Rule ("//ram:" + sParty + "/ram:TaxRegistration/ram:ID[@schemeID = '" + sScheme + "']",
                           List.of ("string-length(normalize-space(.)) &gt; 3 and not(contains(., '  '))")));
    }
    // Rules for attribute values the document does not contain, on any element of a namespace
    for (int i = 0; i < ABSENT_SCHEME_RULES; ++i)
      ret.add (new Rule ("ram:*[@schemeID = 'X" + i + "']", List.of ("false()")));
    // Rules for elements such a document can have, and has not
    for (int i = 0; i < ABSENT_RULES; ++i)
      ret.add (new Rule ("//ram:Settlement/ram:Optional" + i + "/ram:Date", List.of (". != ''")));
    return ret;
  }

  /**
   * @return The number of the first assertion of the rule with the pattern (assertions are numbered
   *         from 1 in rule order).
   */
  private static int _getFirstTestNumber (@NonNull final List <Rule> aRules, @NonNull final String sMatch)
  {
    int ret = 1;
    for (final Rule aRule : aRules)
    {
      if (aRule.sMatch ().equals (sMatch))
        return ret;
      ret += aRule.aTests ().size ();
    }
    throw new IllegalStateException ("No rule " + sMatch);
  }

  @NonNull
  private static String _createStylesheet (@NonNull final List <Rule> aRules)
  {
    final StringBuilder aSB = new StringBuilder ();
    aSB.append ("<xsl:stylesheet version=\"2.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\"" +
                " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"")
       .append (TRADE_NS)
       .append (">\n<xsl:output method=\"text\"/>\n")
       .append ("<xsl:template match=\"/\"><xsl:apply-templates select=\"/\" mode=\"m\"/></xsl:template>\n")
       .append ("<xsl:template match=\"text()\" priority=\"-1\" mode=\"m\"/>\n")
       .append ("<xsl:template match=\"@*|node()\" priority=\"-2\" mode=\"m\"><xsl:apply-templates select=\"*\" mode=\"m\"/></xsl:template>\n");
    int nTest = 0;
    int nPriority = 1200;
    for (final Rule aRule : aRules)
    {
      nPriority--;
      aSB.append ("<xsl:template match=\"").append (aRule.sMatch ()).append ("\" priority=\"").append (nPriority).append ("\" mode=\"m\">\n");
      for (final String sTest : aRule.aTests ())
      {
        nTest++;
        aSB.append ("  <xsl:choose><xsl:when test=\"")
           .append (sTest)
           .append ("\"/><xsl:otherwise><xsl:value-of select=\"concat('TR-")
           .append (nTest)
           .append (":', (ancestor-or-self::ram:IncludedLine/ram:LineDocument/ram:LineID, '-')[1], ';')\"/></xsl:otherwise></xsl:choose>\n");
      }
      aSB.append ("  <xsl:apply-templates select=\"*\" mode=\"m\"/>\n</xsl:template>\n");
    }
    aSB.append ("</xsl:stylesheet>\n");
    return aSB.toString ();
  }

  /**
   * @param nSize
   *        The number of invoice lines of the document.
   * @throws Exception
   *         if parsing or compiling fails
   */
  public SchematronValueWorkload (final int nSize) throws Exception
  {
    m_aInput = createInput (nSize);
    m_aDoc = BenchData.parse (m_aInput.document (), m_aInput.systemID ());
    m_aExecutable = BenchExplain.apply (XsltCompiler.compile (m_aInput.stylesheet (), new XsltCompileOptions ()));
  }

  /**
   * Check the result: in document order, per line first its quantity (the rule of the line), then
   * the exemption reason of its tax; nothing else fails.
   */
  private static void _verify (@NonNull final BenchData aData,
                               final int nQuantityTest,
                               final int nExemptionTest,
                               @NonNull final String sResult)
  {
    final StringBuilder aExpected = new StringBuilder ();
    for (final BenchData.Line aLine : aData.getAllLines ())
    {
      if (aLine.qty () == 0)
        aExpected.append ("TR-").append (nQuantityTest).append (':').append (aLine.id ()).append (';');
      if ("E".equals (_getCategory (aLine)) && aLine.reason () == null)
        aExpected.append ("TR-").append (nExemptionTest).append (':').append (aLine.id ()).append (';');
    }
    BenchAssert.assertEquals ("Schematron output", aExpected.toString (), sResult);
  }

  /**
   * @param nSize
   *        The number of invoice lines of the document.
   * @return The generated stylesheet and document and the check of the result. Never
   *         <code>null</code>.
   */
  @NonNull
  public static TransformInput createInput (final int nSize)
  {
    final ICommonsList <Rule> aRules = _createRules ();
    final BenchData aData = BenchData.create (nSize, true);
    // The numbers of the two assertions that fail
    final int nQuantityTest = _getFirstTestNumber (aRules, "//ram:IncludedLine") + 2;
    final int nExemptionTest = _getFirstTestNumber (aRules, "//ram:LineSettlement/ram:Tax[ram:CategoryCode = 'E']") + 2;
    return new TransformInput (_createStylesheet (aRules),
                               _createDocument (aData.getAllLines ()).getBytes (StandardCharsets.UTF_8),
                               "urn:bench:trade.xml",
                               sResult -> _verify (aData, nQuantityTest, nExemptionTest, sResult));
  }

  /** @return The IDs of all cases. Never &lt;code&gt;null&lt;/code&gt;. */
  @NonNull
  public static List <String> getAllCaseIDs ()
  {
    return List.of (CASE);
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
