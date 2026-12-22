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

import java.util.List;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.ops.Atomizer;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * A JSON round trip (suggestion S77): the lines of {@link BenchData} written as a compact JSON array
 * of records (<code>{"id":1,"cat":"A","item":"widget 17","sku":"ABC-0017","qty":5,"price":"12.34",
 * "rate":"19","note":"fast delivery","start":"2026-01-02","end":"2026-02-01"}</code>, eleven
 * members each), given as the context item of one expression. The case is the expression:
 * <ul>
 * <li><code>parse</code>: <code>fn:parse-json</code>, the number of values of all records</li>
 * <li><code>lookup</code>: <code>fn:parse-json</code>, then lookups and aggregations over the
 * records: a map from SKU to the quantities (<code>map:merge</code> with
 * <code>duplicates=combine</code>), the number of its keys, the quantity of category A and the total
 * quantity read back through the map</li>
 * <li><code>json-to-xml</code>: <code>fn:json-to-xml</code>, the number of elements</li>
 * <li><code>xml-to-json</code>: <code>fn:xml-to-json</code> of <code>fn:json-to-xml</code>, which
 * gives back the text as it was generated</li>
 * </ul>
 * Measured: the evaluation, including the creation of the dynamic context; not measured: the
 * generation of the text and the compilation.
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class JsonWorkload implements IWorkload
{
  /** The number of records of the JMH benchmark. */
  public static final int DEFAULT_SIZE = 2000;

  /** The number of members of every record. */
  private static final int MEMBERS = 11;

  private static final List <String> CASES = List.of ("parse", "lookup", "json-to-xml", "xml-to-json");

  private final String m_sCase;
  private final BenchData m_aData;
  private final String m_sJson;
  private final CompiledXPath m_aXPath;

  /**
   * @param sCase
   *        One of {@link #getAllCaseIDs()}.
   * @param nLines
   *        The number of records.
   */
  public JsonWorkload (@NonNull final String sCase, final int nLines)
  {
    final String sExpression = switch (sCase)
    {
      case "parse" -> "count(parse-json(.)?*?*)";
      case "lookup" -> "let $a := parse-json(.)?*, " +
                       "$m := map:merge($a ! map { ?sku : ?qty }, map { 'duplicates' : 'combine' }) " +
                       "return string-join ((map:size($m), xs:integer(sum($a[?cat = 'A']?qty)), " +
                       "xs:integer(sum(map:keys($m) ! sum($m(.))))), ',')";
      case "json-to-xml" -> "count(json-to-xml(.)//*)";
      case "xml-to-json" -> "xml-to-json(json-to-xml(.))";
      default -> throw new IllegalArgumentException ("Unknown JSON case '" + sCase + "'");
    };
    m_sCase = sCase;
    m_aData = BenchData.create (nLines, false);
    m_sJson = _createJson (m_aData);
    m_aXPath = BenchExplain.apply (XPathCompiler.compile (sExpression, new StaticContext ()));
  }

  private static void _appendString (@NonNull final StringBuilder aSB, @NonNull final String sName, @NonNull final String sValue)
  {
    // The generated values contain no character that JSON escapes
    aSB.append (",\"").append (sName).append ("\":\"").append (sValue).append ('"');
  }

  /**
   * @return The lines as a JSON array without whitespace between the tokens, in the form
   *         <code>fn:xml-to-json</code> writes (integers without fraction).
   */
  @NonNull
  private static String _createJson (@NonNull final BenchData aData)
  {
    final StringBuilder aSB = new StringBuilder (aData.getLineCount () * 200);
    aSB.append ('[');
    for (final BenchData.Line aLine : aData.getAllLines ())
    {
      if (aSB.length () > 1)
        aSB.append (',');
      aSB.append ("{\"id\":").append (aLine.id ());
      _appendString (aSB, "cat", aLine.cat ());
      _appendString (aSB, "item", aLine.item ());
      _appendString (aSB, "sku", aLine.sku ());
      aSB.append (",\"qty\":").append (aLine.qty ());
      _appendString (aSB, "price", aLine.price ().toPlainString ());
      _appendString (aSB, "rate", aLine.taxRate ());
      _appendString (aSB, "note", aLine.note ());
      _appendString (aSB, "start", aLine.start ().toString ());
      _appendString (aSB, "end", aLine.end ().toString ());
      _appendString (aSB, "reason", aLine.reason () == null ? "" : aLine.reason ());
      aSB.append ('}');
    }
    aSB.append (']');
    return aSB.toString ();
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
    return m_aXPath.evaluate (m_aXPath.createDynamicContext ().withFocus (XdmAtomic.string (m_sJson), 1, 1));
  }

  /** @return The expected result of the case, computed from the lines. */
  @NonNull
  private String _getExpected ()
  {
    final List <BenchData.Line> aLines = m_aData.getAllLines ();
    return switch (m_sCase)
    {
      case "parse" -> Integer.toString (aLines.size () * MEMBERS);
      case "lookup" ->
      {
        long nCatA = 0;
        long nTotal = 0;
        for (final BenchData.Line aLine : aLines)
        {
          if ("A".equals (aLine.cat ()))
            nCatA += aLine.qty ();
          nTotal += aLine.qty ();
        }
        final long nSkus = aLines.stream ().map (BenchData.Line::sku).distinct ().count ();
        yield nSkus + "," + nCatA + "," + nTotal;
      }
      // The array, and per record the map and its members
      case "json-to-xml" -> Integer.toString (1 + aLines.size () * (1 + MEMBERS));
      default -> m_sJson;
    };
  }

  public void verify (@NonNull final Object aResult)
  {
    final XdmSequence aSeq = (XdmSequence) aResult;
    BenchAssert.assertEquals ("Result size of json " + m_sCase, Integer.valueOf (1), Integer.valueOf (aSeq.size ()));
    BenchAssert.assertEquals ("Result of json " + m_sCase, _getExpected (), Atomizer.getStringValue (aSeq.getFirst ()));
  }
}
