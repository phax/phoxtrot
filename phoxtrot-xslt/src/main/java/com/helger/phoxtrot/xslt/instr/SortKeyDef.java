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
package com.helger.phoxtrot.xslt.instr;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.VisibleForTesting;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.collation.CollationRegistry;
import com.helger.phoxtrot.xpath.collation.ICollation;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.ops.AtomicCaster;
import com.helger.phoxtrot.xpath.ops.AtomicComparator;
import com.helger.phoxtrot.xpath.ops.Atomizer;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.XsltException;
import com.helger.phoxtrot.xslt.compile.Avt;
import com.helger.phoxtrot.xslt.compile.CompileContext;
import com.helger.phoxtrot.xslt.compile.StaticContexts;
import com.helger.phoxtrot.xslt.compile.XPathExpr;
import com.helger.phoxtrot.xslt.runtime.Engine;
import com.helger.phoxtrot.xslt.runtime.SequenceOutput;
import com.helger.phoxtrot.xslt.runtime.XsltContext;
import com.helger.phoxtrot.xslt.tree.XslElement;
import com.helger.phoxtrot.xslt.tree.XsltNames;

/**
 * A compiled xsl:sort (XSLT 3.0 section 13), plus the sorting of a sequence by
 * a list of sort keys.
 *
 * @author Philip Helger
 */
@Immutable
public final class SortKeyDef
{
  // The sort key columns compared by a specialised comparison, for tests
  private static final AtomicLong SPECIALISED_COLUMNS = new AtomicLong (0);

  private final XslElement m_aElement;
  private final XPathExpr m_aSelect;
  private final SequenceConstructor m_aBody;
  private final Avt m_aOrder;
  private final Avt m_aDataType;
  private final Avt m_aCaseOrder;
  private final Avt m_aCollation;
  private final Avt m_aLang;
  private final Avt m_aStable;
  private final String m_sDefaultCollation;
  // An xsl:sort processed with XSLT 1.0 behaviour (XSLT 3.0 section 13.1.2)
  private final boolean m_bXslt10;

  private SortKeyDef (@NonNull final XslElement aElement,
                      @Nullable final XPathExpr aSelect,
                      @Nullable final SequenceConstructor aBody,
                      @Nullable final Avt aOrder,
                      @Nullable final Avt aDataType,
                      @Nullable final Avt aCaseOrder,
                      @Nullable final Avt aCollation,
                      @Nullable final Avt aLang,
                      @Nullable final Avt aStable,
                      @NonNull final String sDefaultCollation,
                      final boolean bXslt10)
  {
    m_aElement = aElement;
    m_aSelect = aSelect;
    m_aBody = aBody;
    m_aOrder = aOrder;
    m_aDataType = aDataType;
    m_aCaseOrder = aCaseOrder;
    m_aCollation = aCollation;
    m_aLang = aLang;
    m_aStable = aStable;
    m_sDefaultCollation = sDefaultCollation;
    m_bXslt10 = bXslt10;
  }

  /**
   * Get the element this sort key was compiled from.
   *
   * @return The xsl:sort element (or another element with the same attributes).
   *         Never <code>null</code>.
   */
  @NonNull
  public XslElement getElement ()
  {
    return m_aElement;
  }

  /**
   * @param s
   *        A lang value, already trimmed.
   * @return <code>true</code> if it is empty or has the shape of an
   *         <code>xml:lang</code> language tag: subtags of 1 to 8 ASCII
   *         letters or digits, the first one letters only, separated by
   *         hyphens.
   */
  private static boolean _isValidLang (@NonNull final String s)
  {
    return s.isEmpty () || s.matches ("[a-zA-Z]{1,8}(-[a-zA-Z0-9]{1,8})*");
  }

  /**
   * Compile the sort key of an element.
   *
   * @param aCtx
   *        Compile context.
   * @param aEl
   *        An xsl:sort element (or another element with the same attributes,
   *        such as xsl:merge-key).
   * @return The compiled sort key.
   */
  @NonNull
  public static SortKeyDef compile (@NonNull final CompileContext aCtx, @NonNull final XslElement aEl)
  {
    XPathExpr aSelect = aCtx.compileOptionalExpression (aEl, "select");
    SequenceConstructor aBody = aSelect == null ? aCtx.compileSequenceConstructor (aEl, aEl.getChildren ()) : null;
    if (aBody != null && aBody.isEmpty ())
    {
      // Neither select nor content: the sort key is the item itself
      aSelect = aCtx.compileExpression (aEl, "select", ".");
      aBody = null;
    }
    // XTSE0020 for an invalid lang written without curly brackets (XTDE0030
    // is only for an attribute value template with expressions)
    final String sLang = aEl.getAttr ("lang");
    if (sLang != null && sLang.indexOf ('{') < 0 && !_isValidLang (sLang.trim ()))
      throw XsltException.at (aEl, "XTSE0020", "lang='" + sLang + "' is not a valid language code");
    return new SortKeyDef (aEl,
                           aSelect,
                           aBody,
                           aCtx.compileOptionalAvt (aEl, "order"),
                           aCtx.compileOptionalAvt (aEl, "data-type"),
                           aCtx.compileOptionalAvt (aEl, "case-order"),
                           aCtx.compileOptionalAvt (aEl, "collation"),
                           aCtx.compileOptionalAvt (aEl, "lang"),
                           aCtx.compileOptionalAvt (aEl, "stable"),
                           StaticContexts.getDefaultCollation (aEl),
                           aEl.isXsl ("sort") && aCtx.isXslt10Behaviour (aEl));
  }

  /** The evaluated attributes of a sort key. */
  @Immutable
  @VisibleForTesting
  record Settings (boolean descending, @Nullable String dataType, int caseOrder, @Nullable ICollation collation)
  {}

  /**
   * Evaluate the attribute value templates of the sort key once for the
   * sorting instruction (XSLT 3.0 section 13.1), all values trimmed:
   * <ul>
   * <li>order: ascending (default) or descending, otherwise XTDE0030.</li>
   * <li>data-type: text or number; another value with a colon (a prefixed
   * QName) is accepted and treated as if data-type were absent, any other
   * value is XTDE0030.</li>
   * <li>case-order: upper-first or lower-first, otherwise XTDE0030; it is
   * neither evaluated nor checked if there is a collation attribute.</li>
   * <li>stable: only checked to be a boolean (XTDE0030); sorting is always
   * stable.</li>
   * <li>lang: must be a valid language code (XTDE0030).</li>
   * <li>collation: resolved against the static base URI of the element. If
   * absent but lang is given (and not empty), the UCA collation for that
   * language with fallback is used, with case-order turned into its
   * caseFirst parameter (and no longer applied separately). Otherwise the
   * default collation of the element applies.</li>
   * </ul>
   * The Unicode codepoint collation is represented as <code>null</code>; an
   * unknown collation is XTDE1035.
   *
   * @param aCtx
   *        The context of the sorting instruction.
   * @return The settings.
   */
  @NonNull
  private Settings _evaluateSettings (@NonNull final XsltContext aCtx)
  {
    boolean bDescending = false;
    if (m_aOrder != null)
    {
      final String s = m_aOrder.evaluate (aCtx).trim ();
      if ("descending".equals (s))
        bDescending = true;
      else
        if (!"ascending".equals (s))
          throw new XPathException ("XTDE0030", "order='" + s + "' is not ascending or descending");
    }
    String sDataType = null;
    if (m_aDataType != null)
    {
      final String s = m_aDataType.evaluate (aCtx).trim ();
      if (!"text".equals (s) && !"number".equals (s))
      {
        if (s.indexOf (':') < 0)
          throw new XPathException ("XTDE0030", "data-type='" + s + "' is not text or number");
      }
      else
        sDataType = s;
    }
    int nCaseOrder = 0;
    if (m_aCaseOrder != null && m_aCollation == null)
    {
      final String s = m_aCaseOrder.evaluate (aCtx).trim ();
      if ("upper-first".equals (s))
        nCaseOrder = 1;
      else
        if ("lower-first".equals (s))
          nCaseOrder = -1;
        else
          throw new XPathException ("XTDE0030", "case-order='" + s + "' is not upper-first or lower-first");
    }
    if (m_aStable != null)
    {
      final String s = m_aStable.evaluate (aCtx).trim ();
      if (!XsltNames.isXsltBooleanLexical (s))
        throw new XPathException ("XTDE0030", "stable='" + s + "' is not a boolean");
    }
    String sLang = null;
    if (m_aLang != null)
    {
      sLang = m_aLang.evaluate (aCtx).trim ();
      if (!_isValidLang (sLang))
        throw new XPathException ("XTDE0030", "lang='" + sLang + "' is not a valid language code");
    }
    String sCollation = m_sDefaultCollation;
    if (m_aCollation != null)
      sCollation = CollationRegistry.resolveUri (m_aCollation.evaluate (aCtx).trim (), m_aElement.getStaticBaseUri ());
    else
      if (sLang != null && !sLang.isEmpty ())
      {
        // lang without collation: a collation for that language (XSLT 3.0
        // leaves the choice to the processor), with case-order as its
        // case-first parameter. Swedish sorts å, ä and ö after z.
        sCollation = CollationRegistry.UCA_URI + "?fallback=yes;lang=" + sLang;
        if (nCaseOrder != 0)
          sCollation += ";caseFirst=" + (nCaseOrder > 0 ? "upper" : "lower");
        nCaseOrder = 0;
      }
    final ICollation aCollation;
    if (CollationRegistry.CODEPOINT_URI.equals (sCollation))
      aCollation = null;
    else
    {
      aCollation = CollationRegistry.getCollation (sCollation);
      if (aCollation == null)
        throw new XPathException ("XTDE1035", "The collation '" + sCollation + "' is not supported");
    }
    return new Settings (bDescending, sDataType, nCaseOrder, aCollation);
  }

  /**
   * Compute the sort key value of one item (XSLT 3.0 section 13.1.2): the
   * select expression, or else the content evaluated in temporary output
   * state, is atomised. An empty result is the empty key
   * (<code>null</code>), more than one item is XTTE1020, except for an
   * xsl:sort processed with XSLT 1.0 behaviour, whose key is then the first
   * item. With data-type text
   * the value becomes its string value. With data-type number the value is
   * converted like fn:number: a numeric value becomes an xs:double, a boolean
   * 1 or 0, a string or untyped value is cast from its trimmed value to
   * xs:double (NaN if that fails), any other value is NaN. Without data-type an
   * xs:untypedAtomic value becomes an xs:string and every other value is
   * kept.
   *
   * @param aCtx
   *        The context with the item to sort as focus.
   * @param aSettings
   *        The evaluated settings of this key.
   * @return The key value or <code>null</code> for an empty key.
   */
  @Nullable
  private XdmAtomic _computeKey (@NonNull final XsltContext aCtx, @NonNull final Settings aSettings)
  {
    final XdmSequence aValue;
    if (m_aSelect != null)
      aValue = m_aSelect.evaluate (aCtx);
    else
    {
      final SequenceOutput aOut = new SequenceOutput ();
      m_aBody.execute (Engine.withTemporaryOutputState (aCtx), aOut);
      aValue = aOut.getSequence ();
    }
    final XdmSequence aAtoms = Atomizer.atomize (aValue);
    if (aAtoms.isEmpty ())
      return null;
    if (aAtoms.size () > 1 && !m_bXslt10)
      throw new XPathException ("XTTE1020", "A sort key evaluates to more than one item");
    final XdmAtomic aAtom = (XdmAtomic) aAtoms.get (0);
    if ("text".equals (aSettings.dataType ()))
      return XdmAtomic.string (Atomizer.getStringValue (aAtom));
    if ("number".equals (aSettings.dataType ()))
    {
      if (aAtom.getType ().isNumeric ())
        return XdmAtomic.dbl (aAtom.getAsDouble ());
      // Like fn:number: a boolean is 1 or 0, a string or untyped value is cast,
      // anything else is NaN
      if (aAtom.getType () == EAtomicType.BOOLEAN)
        return XdmAtomic.dbl (aAtom.getBoolean () ? 1 : 0);
      if (!aAtom.isStringLike () || aAtom.getType () == EAtomicType.ANY_URI)
        return XdmAtomic.dbl (Double.NaN);
      try
      {
        return AtomicCaster.castFromString (Atomizer.getStringValue (aAtom).trim (),
                                            EAtomicType.DOUBLE,
                                            aCtx.getDynamicContext ().getStaticContext ());
      }
      catch (final XPathException ex)
      {
        return XdmAtomic.dbl (Double.NaN);
      }
    }
    if (aAtom.getType () == EAtomicType.UNTYPED_ATOMIC)
      return XdmAtomic.string (aAtom.getString ());
    return aAtom;
  }

  /**
   * Compare two strings for case-order without a collation: first
   * case-insensitively (lower-cased in the root locale, then by UTF-16 code
   * units); if they are equal that way, the first position at which they
   * differ decides: with <code>nCaseOrder</code> 1 (upper-first) the string
   * with the upper-case character there sorts first, with -1 (lower-first)
   * the other one. Otherwise the shorter string sorts first.
   *
   * @param a
   *        First string.
   * @param b
   *        Second string.
   * @param nCaseOrder
   *        1 for upper-first, -1 for lower-first.
   * @return negative, 0 or positive.
   */
  private static int _compareCase (@NonNull final String a, @NonNull final String b, final int nCaseOrder)
  {
    final int nLower = a.toLowerCase (Locale.ROOT).compareTo (b.toLowerCase (Locale.ROOT));
    if (nLower != 0)
      return nLower;
    for (int i = 0; i < Math.min (a.length (), b.length ()); ++i)
    {
      final char ca = a.charAt (i);
      final char cb = b.charAt (i);
      if (ca != cb)
      {
        final boolean bUpperA = Character.isUpperCase (ca);
        return bUpperA ? -nCaseOrder : nCaseOrder;
      }
    }
    return Integer.compare (a.length (), b.length ());
  }

  private static boolean _isNaN (@NonNull final XdmAtomic a)
  {
    // Optimisation: only xs:double and xs:float can be NaN; the payload type tells them apart
    // without converting an integer or decimal to double for every comparison
    final Object aPayload = a.getValue ();
    return (aPayload instanceof final Double aDouble && aDouble.isNaN ()) ||
           (aPayload instanceof final Float aFloat && aFloat.isNaN ());
  }

  /**
   * Compare two sort key values in ascending order (XSLT 3.0 section
   * 13.1.2): empty keys are equal to each other and less than any other
   * value, NaN values are equal to each other and less than any other value
   * except the empty key. With a case-order, the codepoint collation and two
   * string-like values the strings are compared by
   * {@link #_compareCase(String, String, int)}; everything else uses the
   * value comparison for ordering with the collation of the key.
   *
   * @param a
   *        First key value or <code>null</code> for an empty key.
   * @param b
   *        Second key value or <code>null</code> for an empty key.
   * @param aSettings
   *        The evaluated settings of the key.
   * @param aCtx
   *        The context of the sorting instruction.
   * @return negative, 0 or positive, before applying descending order.
   * @throws XPathException
   *         XTDE1030 if the values are not comparable
   */
  private static int _compare (@Nullable final XdmAtomic a,
                               @Nullable final XdmAtomic b,
                               @NonNull final Settings aSettings,
                               @NonNull final DynamicContext aCtx)
  {
    if (a == null || b == null)
      return a == null ? b == null ? 0 : -1 : 1;
    final boolean bNaNA = _isNaN (a);
    final boolean bNaNB = _isNaN (b);
    if (bNaNA || bNaNB)
      return bNaNA ? bNaNB ? 0 : -1 : 1;
    if (aSettings.caseOrder () != 0 && aSettings.collation () == null && a.isStringLike () && b.isStringLike ())
      return _compareCase (a.getString (), b.getString (), aSettings.caseOrder ());
    try
    {
      return AtomicComparator.compareForOrder (a, b, aSettings.collation (), aCtx);
    }
    catch (final XPathException ex)
    {
      throw new XPathException ("XTDE1030", "Sort key values are not comparable: " + ex.getDescription ());
    }
  }

  /**
   * A list of sort keys whose attributes (order, data-type, collation, ...)
   * have been evaluated once, for instructions that evaluate the key values
   * themselves: xsl:for-each-group sorts groups, xsl:merge compares merge
   * keys. Valid for one execution of the instruction only.
   */
  @Immutable
  public static final class Evaluated
  {
    private final ICommonsList <SortKeyDef> m_aKeys;
    private final Settings [] m_aSettings;
    private final XsltContext m_aCtx;

    private Evaluated (@NonNull final ICommonsList <SortKeyDef> aKeys,
                       @NonNull final Settings [] aSettings,
                       @NonNull final XsltContext aCtx)
    {
      m_aKeys = aKeys;
      m_aSettings = aSettings;
      m_aCtx = aCtx;
    }

    /**
     * Get the number of evaluated sort keys.
     *
     * @return The number of keys.
     */
    public int getKeyCount ()
    {
      return m_aSettings.length;
    }

    /**
     * Evaluate all sort keys for one item.
     *
     * @param aItemCtx
     *        The context in which the key values are evaluated (focus on the
     *        item to sort).
     * @return One value per key; <code>null</code> for an empty key.
     * @throws XPathException
     *         XTTE1020 if a key value has more than one item
     */
    @NonNull
    public XdmAtomic [] computeKeys (@NonNull final XsltContext aItemCtx)
    {
      final XdmAtomic [] ret = new XdmAtomic [m_aSettings.length];
      for (int k = 0; k < m_aSettings.length; ++k)
        ret[k] = m_aKeys.get (k)._computeKey (aItemCtx, m_aSettings[k]);
      return ret;
    }

    /**
     * Compare two key tuples computed with {@link #computeKeys(XsltContext)}.
     *
     * @param a
     *        First tuple.
     * @param b
     *        Second tuple.
     * @return negative, 0 or positive, honouring the order of each key.
     * @throws XPathException
     *         XTDE1030 if two values are not comparable
     */
    public int compare (@NonNull final XdmAtomic [] a, @NonNull final XdmAtomic [] b)
    {
      for (int k = 0; k < m_aSettings.length; ++k)
      {
        int c = _compare (a[k], b[k], m_aSettings[k], m_aCtx.getDynamicContext ());
        if (m_aSettings[k].descending ())
          c = -c;
        if (c != 0)
          return c;
      }
      return 0;
    }

    /**
     * Check whether a key has the same settings in two evaluated key lists.
     *
     * @param nKey
     *        Key index.
     * @param aOther
     *        Other evaluated keys.
     * @return <code>true</code> if key <code>nKey</code> has the same
     *         effective order, data type, case order and collation in both.
     */
    public boolean hasSameSettings (final int nKey, @NonNull final Evaluated aOther)
    {
      final Settings a = m_aSettings[nKey];
      final Settings b = aOther.m_aSettings[nKey];
      if (a.descending () != b.descending () || a.caseOrder () != b.caseOrder ())
        return false;
      if (a.dataType () == null ? b.dataType () != null : !a.dataType ().equals (b.dataType ()))
        return false;
      final String sCollA = a.collation () == null ? CollationRegistry.CODEPOINT_URI : a.collation ().getUri ();
      final String sCollB = b.collation () == null ? CollationRegistry.CODEPOINT_URI : b.collation ().getUri ();
      return sCollA.equals (sCollB);
    }
  }

  /**
   * Evaluate the attributes of sort keys.
   *
   * @param aKeys
   *        The sort keys, most significant first.
   * @param aCtx
   *        The context of the instruction (for the attribute value
   *        templates).
   * @return The evaluated keys.
   */
  @NonNull
  public static Evaluated evaluate (@NonNull final ICommonsList <SortKeyDef> aKeys, @NonNull final XsltContext aCtx)
  {
    final Settings [] aSettings = new Settings [aKeys.size ()];
    for (int k = 0; k < aSettings.length; ++k)
      aSettings[k] = aKeys.get (k)._evaluateSettings (aCtx);
    return new Evaluated (aKeys, aSettings, aCtx);
  }

  /** How the values of one sort key column are compared (see {@link #_getColumnKind}). */
  private enum EColumnKind
  {
    /** {@link #_compare}: every value type, collation and case order */
    GENERIC,
    /** Only xs:string values (or empty keys) under the codepoint collation without case order */
    STRING,
    /** Only xs:double values (or empty keys) */
    DOUBLE,
    /** Only xs:integer values (or subtypes) that fit into a long (or empty keys) */
    LONG
  }

  /**
   * Decide once, after all key values are computed, how the values of one column are compared. A
   * column whose non-empty values are all of one kind is compared without the generic comparison:
   * all xs:string under the codepoint collation without case order by code points, all xs:double
   * as doubles (NaN before every number, -0 equal to 0), all xs:integer (including its subtypes)
   * that fit into a long as longs. These values are all comparable with each other, so the generic
   * comparison could raise no error for them, and it gives the same order. Any other column
   * (several types, another collation, a case order, decimals, floats) is compared generically.
   *
   * @param aValues
   *        The key values, item i at i * nKeys + k.
   * @param nItems
   *        The number of items.
   * @param nKeys
   *        The number of keys.
   * @param k
   *        The column.
   * @param aSettings
   *        The settings of the key of the column.
   * @return The kind of the column. Never <code>null</code>.
   */
  @NonNull
  private static EColumnKind _getColumnKind (@NonNull final XdmAtomic [] aValues,
                                             final int nItems,
                                             final int nKeys,
                                             final int k,
                                             @NonNull final Settings aSettings)
  {
    final boolean bStringsPossible = aSettings.collation () == null && aSettings.caseOrder () == 0;
    EColumnKind ret = null;
    for (int i = 0; i < nItems; ++i)
    {
      final XdmAtomic aValue = aValues[i * nKeys + k];
      if (aValue == null)
        continue;
      final EColumnKind eKind;
      final Object aPayload = aValue.getValue ();
      if (aValue.getType () == EAtomicType.STRING && bStringsPossible)
        eKind = EColumnKind.STRING;
      else
        if (aValue.getType () == EAtomicType.DOUBLE && aPayload instanceof Double)
          eKind = EColumnKind.DOUBLE;
        else
          if (aValue.isNumeric () && aPayload instanceof final BigInteger aInt && aInt.bitLength () < 64)
            eKind = EColumnKind.LONG;
          else
            return EColumnKind.GENERIC;
      if (ret == null)
        ret = eKind;
      else
        if (ret != eKind)
          return EColumnKind.GENERIC;
    }
    // Only empty keys: they are equal to each other either way
    return ret == null ? EColumnKind.GENERIC : ret;
  }

  /**
   * Compare two non-empty values of a specialised column (see {@link #_getColumnKind}) in ascending
   * order, as {@link #_compare} would.
   */
  private static int _compareSpecialised (@NonNull final EColumnKind eKind,
                                          @NonNull final Object aColumn,
                                          final int nX,
                                          final int nY)
  {
    switch (eKind)
    {
      case STRING:
      {
        final String [] aStrings = (String []) aColumn;
        return CollationRegistry.CODEPOINT.compare (aStrings[nX], aStrings[nY]);
      }
      case DOUBLE:
      {
        final double [] aDoubles = (double []) aColumn;
        final double dX = aDoubles[nX];
        final double dY = aDoubles[nY];
        final boolean bNaNX = Double.isNaN (dX);
        final boolean bNaNY = Double.isNaN (dY);
        if (bNaNX || bNaNY)
          return bNaNX ? bNaNY ? 0 : -1 : 1;
        // Not Double.compare: -0 and 0 are equal
        return dX < dY ? -1 : dX > dY ? 1 : 0;
      }
      case LONG:
      {
        final long [] aLongs = (long []) aColumn;
        return Long.compare (aLongs[nX], aLongs[nY]);
      }
      default:
        throw new IllegalStateException ("Not a specialised column: " + eKind);
    }
  }

  /**
   * The values of a specialised column (see {@link #_getColumnKind}) in an array of their Java
   * type, indexed by item, so that a comparison reads no payload; an empty key keeps the default
   * value, which is never read.
   */
  @NonNull
  private static Object _getColumnValues (@NonNull final EColumnKind eKind,
                                          @NonNull final XdmAtomic [] aValues,
                                          final int nItems,
                                          final int nKeys,
                                          final int k)
  {
    switch (eKind)
    {
      case STRING:
      {
        final String [] ret = new String [nItems];
        for (int i = 0; i < nItems; ++i)
          if (aValues[i * nKeys + k] != null)
            ret[i] = aValues[i * nKeys + k].getString ();
        return ret;
      }
      case DOUBLE:
      {
        final double [] ret = new double [nItems];
        for (int i = 0; i < nItems; ++i)
          if (aValues[i * nKeys + k] != null)
            ret[i] = ((Double) aValues[i * nKeys + k].getValue ()).doubleValue ();
        return ret;
      }
      case LONG:
      {
        final long [] ret = new long [nItems];
        for (int i = 0; i < nItems; ++i)
          if (aValues[i * nKeys + k] != null)
            ret[i] = ((BigInteger) aValues[i * nKeys + k].getValue ()).longValue ();
        return ret;
      }
      default:
        throw new IllegalStateException ("Not a specialised column: " + eKind);
    }
  }

  /**
   * Sort the positions of items by their key values (XSLT 3.0 section 13.1.2): stable, the keys
   * most significant first, each in ascending or descending order, empty keys before NaN before
   * every other value (in ascending order). With <code>bSpecialise</code> the comparison of
   * each column is decided once ({@link #_getColumnKind}), otherwise every comparison is the
   * generic one.
   *
   * @param aValues
   *        The key values, item i at i * nKeys + k; <code>null</code> for an empty key.
   * @param nItems
   *        The number of items.
   * @param aSettings
   *        The evaluated settings, one per key.
   * @param aCtx
   *        The dynamic context of the comparisons (implicit timezone).
   * @param bSpecialise
   *        <code>true</code> to compare the columns of one kind without the generic comparison,
   *        <code>false</code> for the generic comparison only (the reference of tests).
   * @return The item positions (0-based) in sorted order.
   * @throws XPathException
   *         XTDE1030 if two values are not comparable
   */
  @NonNull
  @VisibleForTesting
  static int [] getSortOrder (@NonNull final XdmAtomic [] aValues,
                              final int nItems,
                              @NonNull final Settings [] aSettings,
                              @NonNull final DynamicContext aCtx,
                              final boolean bSpecialise)
  {
    final int nKeys = aSettings.length;
    final EColumnKind [] aKinds = new EColumnKind [nKeys];
    final Object [] aColumns = new Object [nKeys];
    for (int k = 0; k < nKeys; ++k)
    {
      // Optimisation: a column whose values are all of one kind (the usual case) is compared
      // without the type checks, promotions and payload reads of the generic comparison
      aKinds[k] = bSpecialise ? _getColumnKind (aValues, nItems, nKeys, k, aSettings[k]) : EColumnKind.GENERIC;
      if (aKinds[k] != EColumnKind.GENERIC)
      {
        aColumns[k] = _getColumnValues (aKinds[k], aValues, nItems, nKeys, k);
        SPECIALISED_COLUMNS.incrementAndGet ();
      }
    }
    // The JDK sort (stable TimSort) on boxed positions: it detects runs in the input and needs far
    // fewer calls of the key comparison than CollectionSort.getSortedIndices on sorted, reversed or
    // nearly sorted input; the JDK has no stable sort of an int array with a comparator
    final Integer [] aOrder = new Integer [nItems];
    for (int i = 0; i < nItems; ++i)
      aOrder[i] = Integer.valueOf (i);
    Arrays.sort (aOrder, (x, y) -> {
      final int nX = x.intValue ();
      final int nY = y.intValue ();
      for (int k = 0; k < nKeys; ++k)
      {
        final XdmAtomic a = aValues[nX * nKeys + k];
        final XdmAtomic b = aValues[nY * nKeys + k];
        int c;
        if (aKinds[k] == EColumnKind.GENERIC)
          c = _compare (a, b, aSettings[k], aCtx);
        else
          if (a == null || b == null)
          {
            // Empty keys are equal to each other and before every value
            c = a == null ? b == null ? 0 : -1 : 1;
          }
          else
            c = _compareSpecialised (aKinds[k], aColumns[k], nX, nY);
        if (aSettings[k].descending ())
          c = -c;
        if (c != 0)
          return c;
      }
      return 0;
    });
    final int [] ret = new int [nItems];
    for (int i = 0; i < nItems; ++i)
      ret[i] = aOrder[i].intValue ();
    return ret;
  }

  /**
   * Get the number of sort key columns compared by a specialised comparison.
   *
   * @return The number of sort key columns sorted so far (in this JVM) whose values were all of one
   *         kind and compared without the generic comparison. For tests that need to know which
   *         path ran: the order is the same either way.
   */
  public static long getSpecialisedColumnCount ()
  {
    return SPECIALISED_COLUMNS.get ();
  }

  /**
   * Sort a sequence.
   *
   * @param aKeys
   *        The sort keys, most significant first.
   * @param aSeq
   *        The sequence.
   * @param aCtx
   *        The context of the sorting instruction (for the attribute value
   *        templates of the keys); each key is evaluated with the item as
   *        focus.
   * @return The sorted sequence (stable).
   */
  @NonNull
  public static XdmSequence sort (@NonNull final ICommonsList <SortKeyDef> aKeys,
                                  @NonNull final XdmSequence aSeq,
                                  @NonNull final XsltContext aCtx)
  {
    final int nItems = aSeq.size ();
    if (aKeys.isEmpty ())
      return aSeq;
    final int nKeys = aKeys.size ();
    final Settings [] aSettings = new Settings [nKeys];
    for (int k = 0; k < nKeys; ++k)
      aSettings[k] = aKeys.get (k)._evaluateSettings (aCtx);
    if (nItems < 2)
      return aSeq;
    // The key values of item i at i * nKeys + k: one flat array, as a two-dimensional one allocates
    // an array per item
    final XdmAtomic [] aValues = new XdmAtomic [nItems * nKeys];
    final XsltContext aBase = aCtx.withState (aCtx.getState ().withCurrentRule (null, aCtx.getState ().getCurrentMode ()));
    for (int i = 0; i < nItems; ++i)
    {
      final XsltContext aItemCtx = aBase.withFocus (aSeq.get (i), i + 1, nItems);
      for (int k = 0; k < nKeys; ++k)
        aValues[i * nKeys + k] = aKeys.get (k)._computeKey (aItemCtx, aSettings[k]);
    }
    final int [] aOrder = getSortOrder (aValues, nItems, aSettings, aCtx.getDynamicContext (), true);
    final XdmSequence.Builder ret = new XdmSequence.Builder ();
    for (final int nIdx : aOrder)
      ret.add (aSeq.get (nIdx));
    return ret.build ();
  }
}
