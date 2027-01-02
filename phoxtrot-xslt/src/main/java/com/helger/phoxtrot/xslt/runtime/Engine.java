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
package com.helger.phoxtrot.xslt.runtime;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.annotation.style.ReturnsMutableCopy;
import com.helger.base.string.XmlWhitespace;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.CommonsLinkedHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsOrderedMap;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.EIDKind;
import com.helger.phoxtrot.xdm.ENodeKind;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmConstants;
import com.helger.phoxtrot.xdm.XdmDocumentNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xdm.XdmStreamReader;
import com.helger.phoxtrot.xdm.XdmStreamUnsupportedException;
import com.helger.phoxtrot.xdm.XmlNames;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.ast.EAxis;
import com.helger.phoxtrot.xpath.ast.EComparisonOp;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.ast.NodeTest;
import com.helger.phoxtrot.xpath.collation.CollationRegistry;
import com.helger.phoxtrot.xpath.collation.ICollation;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.IResourceResolver;
import com.helger.phoxtrot.xpath.context.ResourceUri;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.context.VariableFrame;
import com.helger.phoxtrot.xpath.context.VariableFrameLayout;
import com.helger.phoxtrot.xpath.eval.NodeSorter;
import com.helger.phoxtrot.xpath.eval.NodeTestMatcher;
import com.helger.phoxtrot.xpath.eval.SequenceTypeMatcher;
import com.helger.phoxtrot.xpath.fn.FnAccessor;
import com.helger.phoxtrot.xpath.ops.AtomicComparator;
import com.helger.phoxtrot.xpath.ops.Atomizer;
import com.helger.phoxtrot.xpath.pattern.PatternFinalNames;
import com.helger.phoxtrot.xpath.value.XdmArray;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.EXsltMessageKind;
import com.helger.phoxtrot.xslt.IXsltMessageListener;
import com.helger.phoxtrot.xslt.IXsltTraceListener;
import com.helger.phoxtrot.xslt.XsltException;
import com.helger.phoxtrot.xslt.XsltMessage;
import com.helger.phoxtrot.xslt.XsltTraceTemplate;
import com.helger.phoxtrot.xslt.XsltTraceVariable;
import com.helger.phoxtrot.xslt.XsltTransformRequest;
import com.helger.phoxtrot.xslt.XsltTransformResult;
import com.helger.phoxtrot.xslt.model.AttributeSet;
import com.helger.phoxtrot.xslt.model.CompiledStylesheet;
import com.helger.phoxtrot.xslt.model.DocumentScope;
import com.helger.phoxtrot.xslt.model.EOnNoMatch;
import com.helger.phoxtrot.xslt.model.KeyDefinition;
import com.helger.phoxtrot.xslt.model.Mode;
import com.helger.phoxtrot.xslt.model.OutputDefinition;
import com.helger.phoxtrot.xslt.model.SpaceRules;
import com.helger.phoxtrot.xslt.model.Template;
import com.helger.phoxtrot.xslt.model.TemplateRule;
import com.helger.phoxtrot.xslt.model.VariableDef;
import com.helger.phoxtrot.xslt.pkg.PackageModel;
import com.helger.phoxtrot.xslt.pkg.PackageUnit;
import com.helger.phoxtrot.xslt.tree.AbstractXslNode;
import com.helger.phoxtrot.xslt.tree.XslElement;
import com.helger.phoxtrot.xslt.tree.XslModule;
import com.helger.phoxtrot.xslt.tree.XsltNames;

/**
 * The state of one transformation: global variables (evaluated on first use, XTDE0640 for circular
 * definitions), template rule selection and invocation, built-in template rules, keys, documents,
 * messages, secondary results and the execution budget (XPDY0130 when the number of instructions or
 * the nesting depth exceeds the limits).
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class Engine
{
  /** The current output URI (fn:current-output-uri). */
  public static final XsltStateKey <String> CURRENT_OUTPUT_URI = new XsltStateKey <> ("current-output-uri",
                                                                                      XsltStateKey.EScope.CLEARED_IN_FUNCTIONS);

  /**
   * Default maximum number of executed instructions, used when the request sets none (see
   * {@link XsltTransformRequest#setMaxSteps(long)}).
   */
  public static final long DEFAULT_MAX_STEPS = 20_000_000L;
  /** Default maximum nesting depth of templates and functions. */
  public static final int DEFAULT_MAX_DEPTH = 10_000;

  // NaN equals nothing: a unique key that is never searched for
  private static final Object NAN_KEY = new Object ();
  // The key indexes built from the name index of the document, for tests
  private static final AtomicLong KEY_INDEXES_FROM_NAMES = new AtomicLong (0);
  // The rule sets ruled out for a document by the element names they need, for tests
  private static final AtomicLong IMPOSSIBLE_RULE_SETS = new AtomicLong (0);
  // The key values read from the node without evaluating the use expression, for tests
  private static final AtomicLong KEY_DIRECT_USES = new AtomicLong (0);
  // The key() calls that looked up the declarations, the index and the collation themselves, for
  // tests
  private static final AtomicLong KEY_FULL_LOOKUPS = new AtomicLong (0);

  /**
   * Identifies one built key index: a key name, the root of the tree it indexes and, in a
   * multi-package stylesheet, the package whose xsl:key declarations it uses (<code>null</code>
   * otherwise).
   */
  @Immutable
  private record KeyIndexId (@NonNull XdmQName name, @NonNull IXdmNode root, @Nullable PackageUnit unit)
  {}

  /**
   * A key name as written in a key() call, the static context it was resolved in and the resolved
   * name (see {@link #getRecentKeyName(String, StaticContext)}).
   */
  @Immutable
  private record KeyName (@NonNull String lexical, @NonNull StaticContext staticContext, @NonNull XdmQName name)
  {}

  /**
   * A composite key value that contains a number, with its node (see {@link KeyIndex}).
   */
  @Immutable
  private record NumericTuple (@NonNull ICommonsList <Object> keys, @NonNull XdmSequence atoms, @NonNull IXdmNode node)
  {}

  /**
   * A built key index (XSLT 3.0 section 20.2.2): a node is found by a searched value if one of its
   * key values is equal to it under <code>eq</code>. Values are kept by their lookup keys (see
   * {@link Engine#_getKeyValue(XdmAtomic, ICollation)}): strings and other values, and numbers by
   * kind, xs:decimal (with xs:integer) by exact value, xs:double and xs:float by their value. eq
   * compares numbers of different kinds after promotion (a decimal as the double or float it is
   * cast to), which is not transitive: two different decimals can both equal one double. So a
   * number is looked up under its own kind and under each other kind present in the index, promoted
   * as eq promotes it; the decimals by their double and by their float value are views built on the
   * first lookup that needs them. The nodes of a lookup key are one sequence in document order
   * without duplicates, which a lookup of one value returns as it is when it finds only one of
   * them.
   * <p>
   * A composite key value is kept as the list of the lookup keys of its atoms; one that contains a
   * number is kept apart under the list with every number as its double value (equal values under
   * eq have equal doubles, except a decimal and a float) and is compared atom by atom.
   */
  @NotThreadSafe
  private static final class KeyIndex
  {
    // The nodes of each lookup key in document order without duplicates
    private final ICommonsMap <Object, XdmSequence> m_aEntries;
    private final boolean m_bHasDecimals;
    private final boolean m_bHasDoubles;
    private final boolean m_bHasFloats;
    // Composite keys only: the values with a number, by the lists with numbers as doubles; null if
    // none
    private final ICommonsMap <ICommonsList <Object>, ICommonsList <NumericTuple>> m_aNumericTuples;
    private final boolean m_bTuplesHaveDecimals;
    private final boolean m_bTuplesHaveFloats;
    private ICommonsMap <Double, XdmSequence> m_aDecimalsByDouble;
    private ICommonsMap <Float, XdmSequence> m_aDecimalsByFloat;

    private KeyIndex (@NonNull final ICommonsMap <Object, XdmSequence> aEntries,
                      final boolean bHasDecimals,
                      final boolean bHasDoubles,
                      final boolean bHasFloats,
                      @Nullable final ICommonsMap <ICommonsList <Object>, ICommonsList <NumericTuple>> aNumericTuples,
                      final boolean bTuplesHaveDecimals,
                      final boolean bTuplesHaveFloats)
    {
      m_aEntries = aEntries;
      m_bHasDecimals = bHasDecimals;
      m_bHasDoubles = bHasDoubles;
      m_bHasFloats = bHasFloats;
      m_aNumericTuples = aNumericTuples;
      m_bTuplesHaveDecimals = bTuplesHaveDecimals;
      m_bTuplesHaveFloats = bTuplesHaveFloats;
    }

    /**
     * @param d
     *        key
     * @return The lookup key of an xs:double value that is no NaN, with negative zero normalised to
     *         zero.
     */
    @NonNull
    static Double getDoubleKey (final double d)
    {
      return Double.valueOf (d == 0 ? 0d : d);
    }

    /**
     * @param f
     *        key
     * @return The lookup key of an xs:float value that is no NaN, with negative zero normalised to
     *         zero.
     */
    @NonNull
    static Float getFloatKey (final float f)
    {
      return Float.valueOf (f == 0 ? 0f : f);
    }

    /**
     * @param aKey
     *        key
     * @return <code>true</code> if the lookup key is that of an xs:decimal or xs:integer value.
     */
    static boolean isDecimalKey (@NonNull final Object aKey)
    {
      return aKey instanceof BigInteger || aKey instanceof BigDecimal;
    }

    /**
     * @return The nodes of the given sequences (each in document order) in document order without
     *         duplicates; the only non-null one itself, <code>null</code> if all are
     *         <code>null</code>.
     */
    @Nullable
    private static XdmSequence _merge (@Nullable final XdmSequence a,
                                       @Nullable final XdmSequence b,
                                       @Nullable final XdmSequence c)
    {
      if (b == null && c == null)
        return a;
      if (a == null && c == null)
        return b;
      if (a == null && b == null)
        return c;
      final XdmSequence.Builder aAll = new XdmSequence.Builder ();
      if (a != null)
        aAll.addAll (a);
      if (b != null)
        aAll.addAll (b);
      if (c != null)
        aAll.addAll (c);
      return NodeSorter.sortAndDeduplicate (aAll.build ());
    }

    /**
     * @return The nodes of the decimal lookup keys, merged by the key the function gives for the
     *         exact value.
     */
    @NonNull
    private <K> ICommonsMap <K, XdmSequence> _getDecimalsBy (@NonNull final Function <Number, K> aKeyOf)
    {
      final ICommonsMap <K, XdmSequence> ret = new CommonsHashMap <> ();
      for (final Map.Entry <Object, XdmSequence> aEntry : m_aEntries.entrySet ())
        if (isDecimalKey (aEntry.getKey ()))
          ret.merge (aKeyOf.apply ((Number) aEntry.getKey ()), aEntry.getValue (), (a, b) -> _merge (a, b, null));
      return ret;
    }

    /**
     * Find the nodes of one searched value that is no composite value.
     *
     * @param aKey
     *        The lookup key of the value.
     * @return The nodes in document order without duplicates, or <code>null</code> if there are
     *         none.
     */
    @Nullable
    XdmSequence find (@NonNull final Object aKey)
    {
      if (aKey == NAN_KEY)
        return null;
      final XdmSequence aSame = m_aEntries.get (aKey);
      // Optimisation: a string or any other value that is no number only equals values of its own
      // kind
      if (!(aKey instanceof Number))
        return aSame;
      XdmSequence aOther1 = null;
      XdmSequence aOther2 = null;
      if (aKey instanceof final Double aDouble)
      {
        // eq promotes a float to double (exactly) and a decimal to double
        final float f = aDouble.floatValue ();
        if (m_bHasFloats && f == aDouble.doubleValue ())
          aOther1 = m_aEntries.get (getFloatKey (f));
        if (m_bHasDecimals)
        {
          if (m_aDecimalsByDouble == null)
            m_aDecimalsByDouble = _getDecimalsBy (x -> getDoubleKey (x.doubleValue ()));
          aOther2 = m_aDecimalsByDouble.get (aDouble);
        }
      }
      else
        if (aKey instanceof final Float aFloat)
        {
          // eq promotes a float to double (exactly) and a decimal to float
          if (m_bHasDoubles)
            aOther1 = m_aEntries.get (getDoubleKey (aFloat.doubleValue ()));
          if (m_bHasDecimals)
          {
            if (m_aDecimalsByFloat == null)
              m_aDecimalsByFloat = _getDecimalsBy (x -> getFloatKey (x.floatValue ()));
            aOther2 = m_aDecimalsByFloat.get (aFloat);
          }
        }
        else
        {
          // An exact value: eq promotes it to the double or float it is compared with
          final Number aDecimal = (Number) aKey;
          if (m_bHasDoubles)
            aOther1 = m_aEntries.get (getDoubleKey (aDecimal.doubleValue ()));
          if (m_bHasFloats)
            aOther2 = m_aEntries.get (getFloatKey (aDecimal.floatValue ()));
        }
      return _merge (aSame, aOther1, aOther2);
    }

    /**
     * Find the nodes of a composite searched value without numbers.
     *
     * @param aKeys
     *        The lookup keys of its atoms.
     * @return The nodes in document order without duplicates, or <code>null</code> if there are
     *         none.
     */
    @Nullable
    XdmSequence findTuple (@NonNull final ICommonsList <Object> aKeys)
    {
      return m_aEntries.get (aKeys);
    }

    /**
     * @return <code>true</code> if a kept composite value is equal to a searched one: numbers by eq
     *         (NaN equal to NaN, as deep-equal has it), all other atoms by their lookup keys.
     */
    private static boolean _isTupleEqual (@NonNull final NumericTuple aTuple,
                                          @NonNull final ICommonsList <Object> aKeys,
                                          @NonNull final XdmSequence aAtoms,
                                          @NonNull final DynamicContext aDyn)
    {
      if (aTuple.atoms ().size () != aAtoms.size ())
        return false;
      for (int i = 0; i < aAtoms.size (); ++i)
      {
        final XdmAtomic a = (XdmAtomic) aTuple.atoms ().get (i);
        final XdmAtomic b = (XdmAtomic) aAtoms.get (i);
        if (a.isNumeric () && b.isNumeric ())
        {
          final boolean bNaNA = Double.isNaN (a.getAsDouble ());
          final boolean bNaNB = Double.isNaN (b.getAsDouble ());
          if (bNaNA || bNaNB)
          {
            if (bNaNA != bNaNB)
              return false;
          }
          else
            if (!AtomicComparator.valueCompare (EComparisonOp.VALUE_EQ, a, b, null, aDyn))
              return false;
        }
        else
          if (!aTuple.keys ().get (i).equals (aKeys.get (i)))
            return false;
      }
      return true;
    }

    /**
     * Find the nodes of a composite searched value with at least one number.
     *
     * @param aKeys
     *        The lookup keys of its atoms, numbers as doubles.
     * @param aAtoms
     *        Its atoms.
     * @param aDyn
     *        For the comparison of numbers.
     * @return The nodes in document order without duplicates, or <code>null</code> if there are
     *         none.
     */
    @Nullable
    XdmSequence findNumericTuple (@NonNull final ICommonsList <Object> aKeys,
                                  @NonNull final XdmSequence aAtoms,
                                  @NonNull final DynamicContext aDyn)
    {
      if (m_aNumericTuples == null)
        return null;
      // A decimal and a float that eq finds equal can have different doubles: then every kept value
      // with a number is compared
      boolean bAll = false;
      for (final IXdmItem aAtom : aAtoms)
      {
        final Object aPayload = ((XdmAtomic) aAtom).getValue ();
        if ((aPayload instanceof Float && m_bTuplesHaveDecimals) || (isDecimalKey (aPayload) && m_bTuplesHaveFloats))
          bAll = true;
      }
      final ICommonsList <NumericTuple> aCandidates;
      if (bAll)
      {
        aCandidates = new CommonsArrayList <> ();
        for (final ICommonsList <NumericTuple> aList : m_aNumericTuples.values ())
          aCandidates.addAll (aList);
      }
      else
        aCandidates = m_aNumericTuples.get (aKeys);
      if (aCandidates == null)
        return null;
      final XdmSequence.Builder ret = new XdmSequence.Builder ();
      for (final NumericTuple aTuple : aCandidates)
        if (_isTupleEqual (aTuple, aKeys, aAtoms, aDyn))
          ret.add (aTuple.node ());
      final XdmSequence aNodes = ret.build ();
      return aNodes.isEmpty () ? null : NodeSorter.sortAndDeduplicate (aNodes);
    }
  }

  /**
   * Collects the entries of a {@link KeyIndex} while the tree is walked in document order.
   */
  @NotThreadSafe
  private static final class KeyIndexBuilder
  {
    // Per lookup key the node (one node) or a CommonsArrayList of nodes (two or more)
    private final ICommonsMap <Object, Object> m_aLists = new CommonsHashMap <> ();
    private boolean m_bHasDecimals;
    private boolean m_bHasDoubles;
    private boolean m_bHasFloats;
    private ICommonsMap <ICommonsList <Object>, ICommonsList <NumericTuple>> m_aNumericTuples;
    private boolean m_bTuplesHaveDecimals;
    private boolean m_bTuplesHaveFloats;

    /**
     * Add a node to the entry of a lookup key. A node that is already the last one in the entry
     * (the same node with several equal key values) is not added twice. The nodes must be added in
     * document order (both ways of filling an index, the walk over the tree and the candidates of
     * the name index, visit the nodes in document order), so every entry is in document order
     * without duplicates.
     *
     * @param aKey
     *        Key
     * @param aNode
     *        Node
     */
    @SuppressWarnings ("unchecked")
    void add (@NonNull final Object aKey, @NonNull final IXdmNode aNode)
    {
      // The kinds of numbers, for the lookups of numbers of the other kinds
      if (aKey instanceof Number)
      {
        if (aKey instanceof Double)
          m_bHasDoubles = true;
        else
          if (aKey instanceof Float)
            m_bHasFloats = true;
          else
            m_bHasDecimals = true;
      }
      // Optimisation: a key with one node keeps the node without a list (unique keys are common)
      final Object aOld = m_aLists.putIfAbsent (aKey, aNode);
      if (aOld == null || aOld == aNode)
        return;
      if (aOld instanceof final IXdmNode aOldNode)
      {
        final ICommonsList <IXdmNode> aList = new CommonsArrayList <> (4);
        aList.add (aOldNode);
        aList.add (aNode);
        m_aLists.put (aKey, aList);
      }
      else
      {
        final ICommonsList <IXdmNode> aList = (ICommonsList <IXdmNode>) aOld;
        if (aList.getLast () != aNode)
          aList.add (aNode);
      }
    }

    /* Add a composite key value that contains a number. */
    void addNumericTuple (@NonNull final ICommonsList <Object> aKeys,
                          @NonNull final XdmSequence aAtoms,
                          @NonNull final IXdmNode aNode)
    {
      for (final IXdmItem aAtom : aAtoms)
      {
        final Object aPayload = ((XdmAtomic) aAtom).getValue ();
        if (aPayload instanceof Float)
          m_bTuplesHaveFloats = true;
        else
          if (KeyIndex.isDecimalKey (aPayload))
            m_bTuplesHaveDecimals = true;
      }
      if (m_aNumericTuples == null)
        m_aNumericTuples = new CommonsHashMap <> ();
      m_aNumericTuples.computeIfAbsent (aKeys, k -> new CommonsArrayList <> ())
                      .add (new NumericTuple (aKeys, aAtoms, aNode));
    }

    /**
     * Turn the node lists into the sequences that <code>key()</code> returns, each in document
     * order without duplicates, so that a lookup of one value returns its sequence without copying
     * or sorting it.
     *
     * @return Key index
     */
    @SuppressWarnings ("unchecked")
    @NonNull
    KeyIndex build ()
    {
      final ICommonsMap <Object, XdmSequence> aEntries = new CommonsHashMap <> (m_aLists.size ());
      // The nodes were added in document order without duplicates (see add), so no sorting is
      // needed
      for (final Map.Entry <Object, Object> aEntry : m_aLists.entrySet ())
      {
        final Object aValue = aEntry.getValue ();
        aEntries.put (aEntry.getKey (),
                      aValue instanceof final IXdmNode aNode ? XdmSequence.of (aNode)
                                                             : XdmSequence.of ((List <? extends IXdmItem>) aValue));
      }
      return new KeyIndex (aEntries,
                           m_bHasDecimals,
                           m_bHasDoubles,
                           m_bHasFloats,
                           m_aNumericTuples,
                           m_bTuplesHaveDecimals,
                           m_bTuplesHaveFloats);
    }
  }

  /**
   * The rules of a mode ruled out for a document (see
   * {@link Engine#_getImpossibleRules(Mode, IXdmItem)}).
   */
  @Immutable
  private record ImpossibleRules (@NonNull XdmDocumentNode document, boolean @Nullable [] rules)
  {}

  /**
   * One key lookup that succeeded (see
   * {@link #findKeyNodes(XsltContext, XdmQName, XdmSequence, IXdmNode)}): the key name, the tree
   * root, the static context of the caller (in a multi-package stylesheet, where it selects the
   * package, <code>null</code> otherwise), the built index and the settings of the first
   * declaration.
   */
  @Immutable
  private record KeyLookup (@NonNull XdmQName name,
                            @NonNull IXdmNode root,
                            @Nullable StaticContext staticContext,
                            @NonNull KeyIndex index,
                            @Nullable ICollation collation,
                            boolean composite,
                            boolean asStrings)
  {}

  private final CompiledStylesheet m_aSheet;
  private final XsltTransformRequest m_aRequest;
  // Per mode the rules ruled out for the last document (see _getImpossibleRules), created on first
  // use
  private Map <Mode, ImpossibleRules> m_aImpossibleRules;
  private final DynamicContext m_aRootDyn;
  private final DynamicContext m_aPatternDyn;
  // The resolvers of the document scopes of library packages, created on first use (see
  // getDocumentResolver), null before
  private ICommonsMap <DocumentScope, IResourceResolver> m_aScopeResolvers;
  // The pattern context with the static context of the last pattern matched (getPatternContext
  // (StaticContext))
  private DynamicContext m_aLastPatternDyn;
  private IXdmItem m_aGlobalContextItem;
  private boolean m_bGlobalVariablesWithoutFocus;
  private final ICommonsMap <XdmQName, XdmSequence> m_aGlobalValues = new CommonsHashMap <> ();
  private final ICommonsSet <XdmQName> m_aGlobalsInProgress = new CommonsHashSet <> ();
  private final ICommonsMap <VariableDef, XdmSequence> m_aOriginalValues = new CommonsHashMap <> ();
  private final ICommonsSet <VariableDef> m_aOriginalsInProgress = new CommonsHashSet <> ();
  // Per key: the nodes of each lookup key as a sequence in document order without duplicates
  private final ICommonsMap <KeyIndexId, KeyIndex> m_aKeyIndexes = new CommonsHashMap <> ();
  private final ICommonsSet <XdmQName> m_aKeysInProgress = new CommonsHashSet <> ();
  private final ICommonsList <XsltMessage> m_aMessages = new CommonsArrayList <> ();
  private final ICommonsList <XsltTransformResult.SecondaryResult> m_aSecondaryResults = new CommonsArrayList <> ();
  private IXsltOutput m_aPrincipalOutput;
  private OutputDefinition m_aPrincipalOutputDefinition;
  private int m_nPrincipalSealedSize = -1;
  private final ICommonsMap <Object, Object> m_aRunData = new CommonsHashMap <> ();
  private final ExecutionBudget m_aBudget;
  // The trace listener of the request, null for none
  private final IXsltTraceListener m_aTraceListener;
  // The trace listener if it wants instructions, null otherwise
  private final IXsltTraceListener m_aInstructionTraceListener;
  // The trace listener if it wants pattern matches, expressions and global variables, null
  // otherwise
  private final IXsltTraceListener m_aExpressionTraceListener;
  // The source element with namespace declarations whose in-scope namespaces were copied last
  // (see copyInScopeNamespaces), null before the first one
  private IXdmNode m_aLastNamespaceSource;
  // The declarations the copies of m_aLastNamespaceSource and of the elements below it get, shared
  // by all of them
  private ICommonsOrderedMap <String, String> m_aLastCopiedNamespaces;
  // The last source element of copyInScopeNamespaces and its nearest declaring ancestor-or-self,
  // and the same for its parent (null: none), so that a child or a sibling of it finds its own
  // without walking up
  private IXdmNode m_aLastScopeSource;
  private IXdmNode m_aLastScopeSourceDeclaring;
  private IXdmNode m_aLastScopeParent;
  private IXdmNode m_aLastScopeParentDeclaring;
  // The key names of the last two key() calls with another name, most recent first, null before
  private KeyName m_aRecentKeyName0;
  private KeyName m_aRecentKeyName1;
  // The lookups of the last two key() calls with another name or tree, most recent first, null
  // before
  private KeyLookup m_aRecentKeyLookup0;
  private KeyLookup m_aRecentKeyLookup1;

  /**
   * Set up the run-wide state of one transformation. The execution budget is the shared one of the
   * request (a nested <code>fn:transform</code>) or a new one with the requested limits; a
   * non-positive limit means the default, a maximum number of steps of
   * {@link XsltTransformRequest#UNLIMITED_STEPS} means no step limit and a maximum depth of
   * {@link XsltTransformRequest#UNLIMITED_DEPTH} no depth limit. The dynamic context gets the
   * function library of the stylesheet, the static base URI of the principal module, the current
   * date/time and interrupt of the request, a resolver that applies xsl:strip-space to every
   * document it returns, and this engine as resolver of global variables. Two contexts are derived
   * from it: the root context, whose state always holds {@link #CURRENT_OUTPUT_URI} (the base
   * output URI of the request, or the empty string) so that its absence marks temporary output
   * state, and the pattern context with an empty state. The trace listener of the request is asked
   * once whether it traces instructions and once whether it traces expressions.
   *
   * @param aSheet
   *        The compiled stylesheet.
   * @param aRequest
   *        The transformation request.
   */
  public Engine (@NonNull final CompiledStylesheet aSheet, @NonNull final XsltTransformRequest aRequest)
  {
    m_aSheet = aSheet;
    m_aRequest = aRequest;
    if (aRequest.getSharedBudget () != null)
      m_aBudget = aRequest.getSharedBudget ();
    else
      m_aBudget = new ExecutionBudget (aRequest.getMaxSteps () > 0 ? aRequest.getMaxSteps () : DEFAULT_MAX_STEPS,
                                       aRequest.getMaxDepth () > 0 ? aRequest.getMaxDepth () : DEFAULT_MAX_DEPTH);
    m_aTraceListener = aRequest.getTraceListener ();
    m_aInstructionTraceListener = m_aTraceListener != null && m_aTraceListener.isTraceInstructions () ? m_aTraceListener
                                                                                                      : null;
    m_aExpressionTraceListener = m_aTraceListener != null && m_aTraceListener.isTraceExpressions () ? m_aTraceListener
                                                                                                    : null;
    final StaticContext aSC = new StaticContext ();
    aSC.setFunctionLibrary (aSheet.getFunctionLibrary ());
    final XslModule aPrincipal = aSheet.getPrincipalModule ();
    if (aPrincipal.getRoot () != null)
      aSC.setBaseUri (aPrincipal.getRoot ().getStaticBaseUri ());
    final DynamicContext aDyn = new DynamicContext (aSC);
    aDyn.setHost (this);
    if (aRequest.getCurrentDateTime () != null)
      aDyn.setCurrentDateTime (aRequest.getCurrentDateTime ());
    aDyn.setInterrupt (aRequest.getInterrupt ());
    aDyn.setResourceResolver (new StrippingResolver (aRequest.getResolver (), aSheet.getSpaceRules ()));
    aDyn.setParseXmlEntityResolver (aRequest.getParseXmlEntityResolver ());
    aDyn.setContextGlobalVariableResolver (this::_resolveGlobal);
    final String sOutputUri = aRequest.getBaseOutputUri ();
    XsltState aState = XsltState.EMPTY;
    // Always set, so that its absence marks temporary output state
    aState = aState.with (CURRENT_OUTPUT_URI, sOutputUri != null ? sOutputUri : "");
    m_aRootDyn = aDyn.withHostState (aState);
    m_aPatternDyn = aDyn.withHostState (XsltState.EMPTY);
  }

  /**
   * A resolver that applies the xsl:strip-space and xsl:preserve-space declarations of one package
   * to the documents it returns, so that documents read by document(), fn:doc and fn:collection are
   * stripped too (XSLT 3.0 section 4.4).
   */
  @Immutable
  private static final class StrippingResolver implements IResourceResolver
  {
    private final IResourceResolver m_aDelegate;
    private final SpaceRules m_aRules;
    // Optimisation: decided once instead of per document
    private final boolean m_bStrips;

    StrippingResolver (@Nullable final IResourceResolver aDelegate, @NonNull final SpaceRules aRules)
    {
      m_aDelegate = aDelegate;
      m_aRules = aRules;
      m_bStrips = !aRules.isNoStripping ();
    }

    /**
     * @return The document itself if the rules strip nothing, else the result of
     *         {@link WhitespaceStripper#strip(IXdmNode, SpaceRules)}.
     */
    @NonNull
    static IXdmNode strip (@NonNull final IXdmNode aDoc, @NonNull final SpaceRules aRules)
    {
      if (aRules.isNoStripping ())
        return aDoc;
      return WhitespaceStripper.strip (aDoc, aRules);
    }

    @Nullable
    public IXdmNode resolveDocument (@NonNull final ResourceUri aUri)
    {
      final IXdmNode aDoc = m_aDelegate == null ? null : m_aDelegate.resolveDocument (aUri);
      if (aDoc == null || !m_bStrips)
        return aDoc;
      return WhitespaceStripper.strip (aDoc, m_aRules);
    }

    /**
     * A stylesheet module comes from the delegate as it is: xsl:strip-space of this stylesheet does
     * not apply to it.
     */
    @Override
    @Nullable
    public IXdmNode resolveStylesheetModule (@NonNull final ResourceUri aUri)
    {
      return m_aDelegate == null ? null : m_aDelegate.resolveStylesheetModule (aUri);
    }

    @Nullable
    public String resolveText (@NonNull final ResourceUri aUri, @Nullable final String sEncoding)
    {
      return m_aDelegate == null ? null : m_aDelegate.resolveText (aUri, sEncoding);
    }

    /**
     * The roots of the trees in a collection are stripped like documents (XSLT 3.0 section 4.4:
     * "Any document containing a node that is returned by [...] collection"); other items are
     * returned as they are.
     */
    @Override
    @Nullable
    public ICommonsList <? extends IXdmItem> resolveCollection (@NonNull final ResourceUri aUri)
    {
      final ICommonsList <? extends IXdmItem> aItems = m_aDelegate == null ? null
                                                                           : m_aDelegate.resolveCollection (aUri);
      if (aItems == null || !m_bStrips)
        return aItems;
      final ICommonsList <IXdmItem> ret = new CommonsArrayList <> (aItems.size ());
      for (final IXdmItem aItem : aItems)
        ret.add (aItem instanceof final IXdmNode aNode && aNode.getParent () == null ? WhitespaceStripper.strip (aNode,
                                                                                                                 m_aRules)
                                                                                     : aItem);
      return ret;
    }

    @Override
    @Nullable
    public ICommonsList <String> resolveUriCollection (@NonNull final ResourceUri aUri)
    {
      return m_aDelegate == null ? null : m_aDelegate.resolveUriCollection (aUri);
    }
  }

  /**
   * Get the compiled stylesheet this engine runs.
   *
   * @return The stylesheet, never <code>null</code>.
   */
  @NonNull
  public CompiledStylesheet getStylesheet ()
  {
    return m_aSheet;
  }

  /**
   * Get the request of this transformation.
   *
   * @return The transform request, never <code>null</code>.
   */
  @NonNull
  public XsltTransformRequest getRequest ()
  {
    return m_aRequest;
  }

  /**
   * Get the trace listener of the request.
   *
   * @return The trace listener of the request, <code>null</code> for none.
   */
  @Nullable
  public IXsltTraceListener getTraceListener ()
  {
    return m_aTraceListener;
  }

  /**
   * Get the trace listener for instructions.
   *
   * @return The trace listener of the request if it traces instructions
   *         ({@link IXsltTraceListener#isTraceInstructions()} was <code>true</code> when this
   *         engine was created), <code>null</code> otherwise.
   */
  @Nullable
  public IXsltTraceListener getInstructionTraceListener ()
  {
    return m_aInstructionTraceListener;
  }

  /**
   * Get the trace listener for pattern matches, expressions and global variables.
   *
   * @return The trace listener of the request if it traces expressions
   *         ({@link IXsltTraceListener#isTraceExpressions()} was <code>true</code> when this engine
   *         was created), <code>null</code> otherwise.
   */
  @Nullable
  public IXsltTraceListener getExpressionTraceListener ()
  {
    return m_aExpressionTraceListener;
  }

  /**
   * Get the step count the trace listener measures with: the executed instructions of the execution
   * budget (shared with the transformations started by <code>fn:transform</code>) plus the XPath
   * steps of this run. Only the difference of two values is meaningful.
   *
   * @return The current step count.
   */
  public long getTraceStepCount ()
  {
    return m_aBudget.getSteps () + m_aRootDyn.getStepCount ();
  }

  /**
   * Count one executed instruction.
   *
   * @throws XPathException
   *         XPDY0130 when the budget is used up, FOER0000 when cancelled
   */
  public void step ()
  {
    if (m_aBudget.step ())
      m_aRootDyn.checkInterrupt ();
  }

  /**
   * Enter a template or function invocation.
   *
   * @throws XPathException
   *         XPDY0130 when nested too deeply
   */
  public void enterDepth ()
  {
    m_aBudget.enterDepth ();
  }

  /**
   * Leave a template or function invocation: the counterpart of {@link #enterDepth()}.
   */
  public void leaveDepth ()
  {
    m_aBudget.leaveDepth ();
  }

  /**
   * Get the execution budget.
   *
   * @return The execution budget of this transformation (shared with the transformations it starts
   *         with fn:transform).
   */
  @NonNull
  public ExecutionBudget getBudget ()
  {
    return m_aBudget;
  }

  /**
   * Get the context patterns are matched in.
   *
   * @return The context patterns are matched in: no local variables, empty XSLT state, the run-wide
   *         settings of this transformation.
   */
  @NonNull
  public DynamicContext getPatternContext ()
  {
    return m_aPatternDyn;
  }

  /**
   * Get the pattern context for a static context.
   *
   * @param aStatic
   *        The static context of a pattern.
   * @return The pattern context ({@link #getPatternContext()}) with that static context. The
   *         context of the last call is reused if its static context is equivalent at run time
   *         ({@link StaticContext#isRunTimeEquivalent(StaticContext)}).
   */
  @NonNull
  public DynamicContext getPatternContext (@NonNull final StaticContext aStatic)
  {
    final DynamicContext aLast = m_aLastPatternDyn;
    // Optimisation: the patterns of a stylesheet mostly have equivalent static contexts, so a match
    // creates no context
    if (aLast != null && aLast.getStaticContext ().isRunTimeEquivalent (aStatic))
      return aLast;
    final DynamicContext ret = m_aPatternDyn.withStaticContext (aStatic);
    m_aLastPatternDyn = ret;
    return ret;
  }

  /**
   * Create the root context of the transformation.
   *
   * @return A context without focus and variables, with the initial XSLT state.
   */
  @NonNull
  public XsltContext createRootContext ()
  {
    return new XsltContext (this, m_aRootDyn);
  }

  /**
   * Get the global context item.
   *
   * @return The global context item or <code>null</code>.
   */
  @Nullable
  public IXdmItem getGlobalContextItem ()
  {
    return m_aGlobalContextItem;
  }

  /**
   * Set the global context item.
   *
   * @param aItem
   *        The global context item. May be <code>null</code>.
   */
  public void setGlobalContextItem (@Nullable final IXdmItem aItem)
  {
    m_aGlobalContextItem = aItem;
  }

  /**
   * Evaluate global variables (not parameters) without context item: the principal source is
   * declared streamed and the initial mode is streamable, so a global variable cannot navigate the
   * streamed document (go-xslt <code>streamedVarsNoFocus</code>, <code>streamable-116</code>).
   *
   * @param bWithoutFocus
   *        <code>true</code> to evaluate them without focus.
   */
  public void setGlobalVariablesWithoutFocus (final boolean bWithoutFocus)
  {
    m_bGlobalVariablesWithoutFocus = bWithoutFocus;
  }

  /**
   * Per-run data of instruction families (accumulator values, ...).
   *
   * @param aKey
   *        Key.
   * @param aFactory
   *        Creates the value on first use.
   * @param <T>
   *        Value type.
   * @return The value.
   */
  @NonNull
  @SuppressWarnings ("unchecked")
  public <T> T getRunData (@NonNull final Object aKey, @NonNull final Supplier <T> aFactory)
  {
    return (T) m_aRunData.computeIfAbsent (aKey, k -> aFactory.get ());
  }

  /**
   * Evaluate one global variable or parameter (XSLT 3.0 section 9.5), without caching. An abstract
   * variable that was not overridden raises XTDE3052. The evaluation context has an empty XSLT
   * state; the global context item is the focus (with no current item) unless it is absent, the
   * declaration belongs to a used library package rather than the principal one, or it is a
   * variable (not a parameter) while global variables are evaluated without focus (see
   * {@link #setGlobalVariablesWithoutFocus(boolean)}). A declaration in xsl:override sees the value
   * of the declaration it overrides as <code>$xsl:original</code>. For a parameter the value
   * supplied in the request is converted to the declared type; with no supplied value a required
   * parameter raises XTDE0050 and any other falls back to its default (the select expression or
   * content).
   *
   * @param aDef
   *        The global variable or parameter.
   * @return The value.
   */
  @NonNull
  private XdmSequence _evaluateGlobal (@NonNull final VariableDef aDef)
  {
    final XdmQName aName = aDef.getName ();
    final String sVisibility = aDef.getElement ().getAttr ("visibility");
    if (sVisibility != null && "abstract".equals (sVisibility.trim ()))
      throw XsltException.at (aDef.getElement (),
                              "XTDE3052",
                              "The abstract variable $" + aName.getEQName () + " was not overridden");
    XsltContext aCtx = createRootContext ().withState (XsltState.EMPTY);
    // A global of a used library package has no global context item
    if (m_aGlobalContextItem != null &&
        (!m_aSheet.isMultiPackage () || m_aSheet.getPackages ().isInPrincipal (aDef.getElement ())) &&
        !(m_bGlobalVariablesWithoutFocus && aDef.getKind () != VariableDef.EKind.GLOBAL_PARAM))
    {
      // The global context item is the focus, but there is no current item
      aCtx = new XsltContext (this,
                              aCtx.withFocus (m_aGlobalContextItem, 1, 1).getDynamicContext ().withCurrentItem (null));
    }
    final VariableDef aOriginal = m_aSheet.originalVariables ().get (aDef);
    if (aOriginal != null)
      aCtx = aCtx.withSlotValue (m_aSheet.originalVariableSlots ().get (aDef), _getOriginalValue (aOriginal));
    XdmSequence aValue = null;
    if (aDef.getKind () == VariableDef.EKind.GLOBAL_PARAM)
    {
      final XdmSequence aSupplied = m_aRequest.params ().get (aName);
      if (aSupplied != null)
        aValue = aDef.convert (aSupplied, aCtx);
      else
        if (aDef.isRequired ())
          throw XsltException.at (aDef.getElement (),
                                  "XTDE0050",
                                  "No value was supplied for the required parameter $" + aName.getEQName ());
    }
    if (aValue == null)
      aValue = aDef.evaluate (aCtx);
    return aValue;
  }

  /**
   * Evaluate one global variable or parameter with {@link #_evaluateGlobal(VariableDef)}. With an
   * expression trace listener the evaluation is enclosed in its global variable enter and leave
   * calls; the leave call also happens when the evaluation ends with an error.
   *
   * @param aDef
   *        The global variable or parameter.
   * @return The value.
   */
  @NonNull
  private XdmSequence _computeGlobal (@NonNull final VariableDef aDef)
  {
    final IXsltTraceListener aTrace = m_aExpressionTraceListener;
    if (aTrace == null)
      return _evaluateGlobal (aDef);
    final XslElement aEl = aDef.getElement ();
    final XsltTraceVariable aInfo = new XsltTraceVariable (aDef.getName (),
                                                           aDef.getKind () == VariableDef.EKind.GLOBAL_PARAM,
                                                           aEl.getModule ().getUri (),
                                                           aEl.getLine (),
                                                           aEl.getColumn ());
    aTrace.onGlobalVariableEnter (aInfo);
    final long nStart = getTraceStepCount ();
    try
    {
      return _evaluateGlobal (aDef);
    }
    finally
    {
      aTrace.onGlobalVariableLeave (aInfo, getTraceStepCount () - nStart);
    }
  }

  /**
   * The value of a global declaration looked up as a declaration rather than by name: the
   * overridden original seen as <code>$xsl:original</code>, or the declaration a package sees for a
   * name. Cached per declaration (separately from the by-name cache of
   * {@link #getGlobalValue(VariableDef)}); a re-entrant request for the same declaration raises
   * XTDE0640 (XSLT 3.0 section 9.11), and errors are located at the declaration.
   *
   * @param aDef
   *        The declaration.
   * @return Its value, evaluated on first use.
   */
  @NonNull
  private XdmSequence _getOriginalValue (@NonNull final VariableDef aDef)
  {
    final XdmSequence aKnown = m_aOriginalValues.get (aDef);
    if (aKnown != null)
      return aKnown;
    if (!m_aOriginalsInProgress.add (aDef))
      throw XsltException.at (aDef.getElement (),
                              "XTDE0640",
                              "Circular definition of the global variable $" + aDef.getName ().getEQName ());
    try
    {
      final XdmSequence ret = _computeGlobal (aDef);
      m_aOriginalValues.put (aDef, ret);
      return ret;
    }
    catch (final XPathException ex)
    {
      throw XsltException.locate (ex, aDef.getElement ());
    }
    finally
    {
      m_aOriginalsInProgress.remove (aDef);
    }
  }

  /**
   * Resolve a global variable reference for the XPath evaluator. In a stylesheet with
   * package-specific globals, the package of the referencing expression is found from its function
   * library, and a declaration that package sees for the name wins. Otherwise the declaration with
   * the highest import precedence applies: the compile-time value of a static variable or parameter
   * is returned unless a non-static declaration of the same name is in effect, then an already
   * computed value, then the value computed now.
   *
   * @param aDyn
   *        The context of the reference.
   * @param aName
   *        The variable name.
   * @return The value or <code>null</code> if there is no such global variable.
   */
  @Nullable
  private XdmSequence _resolveGlobal (@NonNull final DynamicContext aDyn, @NonNull final XdmQName aName)
  {
    if (m_aSheet.packageGlobals ().isNotEmpty ())
    {
      final PackageUnit aUnit = m_aSheet.getPackages ()
                                        .getUnitForScope (aDyn.getStaticContext ().getFunctionLibrary ());
      final ICommonsMap <XdmQName, VariableDef> aOwn = m_aSheet.packageGlobals ().get (aUnit);
      final VariableDef aDef = aOwn == null ? null : aOwn.get (aName);
      if (aDef != null)
        return _getOriginalValue (aDef);
    }
    final VariableDef aDef = m_aSheet.globals ().get (aName);
    // A non-static declaration with higher import precedence than a static
    // one of the same name is in effect at run time (static-027)
    final XdmSequence aStatic = m_aSheet.staticValues ().get (aName);
    if (aStatic != null && (aDef == null || XsltNames.isXsltTrue (aDef.getElement ().getAttr ("static"))))
      return aStatic;
    final XdmSequence aKnown = m_aGlobalValues.get (aName);
    if (aKnown != null)
      return aKnown;
    if (aDef == null)
      return null;
    return getGlobalValue (aDef);
  }

  /**
   * Get the value of a global variable or parameter.
   *
   * @param aDef
   *        A global variable or parameter.
   * @return Its value, evaluated on first use.
   * @throws XPathException
   *         XTDE0640 for a circular definition, XTDE0050 for a missing required parameter
   */
  @NonNull
  public XdmSequence getGlobalValue (@NonNull final VariableDef aDef)
  {
    final XdmQName aName = aDef.getName ();
    final XdmSequence aKnown = m_aGlobalValues.get (aName);
    if (aKnown != null)
      return aKnown;
    if (!m_aGlobalsInProgress.add (aName))
      throw XsltException.at (aDef.getElement (),
                              "XTDE0640",
                              "Circular definition of the global variable $" + aName.getEQName ());
    try
    {
      final XdmSequence aValue = _computeGlobal (aDef);
      m_aGlobalValues.put (aName, aValue);
      return aValue;
    }
    catch (final XPathException ex)
    {
      throw XsltException.locate (ex, aDef.getElement ());
    }
    finally
    {
      m_aGlobalsInProgress.remove (aName);
    }
  }

  /**
   * Evaluate all global parameters, so that missing required parameters and type errors are
   * reported even if the parameter is never used.
   */
  public void checkGlobalParams ()
  {
    for (final VariableDef aDef : m_aSheet.globals ().values ())
      if (aDef.getKind () == VariableDef.EKind.GLOBAL_PARAM && !m_aSheet.staticValues ().containsKey (aDef.getName ()))
        if (aDef.isRequired () || m_aRequest.params ().containsKey (aDef.getName ()))
          getGlobalValue (aDef);
  }

  /**
   * Strip whitespace text nodes from a document according to xsl:strip-space/xsl:preserve-space
   * (XSLT 3.0 section 4.4.2). Returns the same document if nothing is stripped.
   *
   * @param aDoc
   *        Document (or other root).
   * @return The stripped copy or the document itself.
   */
  @NonNull
  public IXdmNode stripWhitespace (@NonNull final IXdmNode aDoc)
  {
    return StrippingResolver.strip (aDoc, m_aSheet.getSpaceRules ());
  }

  /**
   * @param aIndexes
   *        Rule positions in ascending order.
   * @param nStart
   *        The first position of interest.
   * @return The index in the array of the first position that is at least <code>nStart</code>, the
   *         array length if there is none.
   */
  private static int _getFirstIndexFrom (@NonNull final int [] aIndexes, final int nStart)
  {
    if (nStart == 0)
      return 0;
    final int nPos = Arrays.binarySearch (aIndexes, nStart);
    return nPos >= 0 ? nPos : -nPos - 1;
  }

  /**
   * Describe a template for the trace listener.
   *
   * @param aTemplate
   *        The template.
   * @param aRule
   *        The rule it was invoked as, <code>null</code> for a named template.
   * @param aMode
   *        The mode of the rule, <code>null</code> for a named template.
   * @return The description: match pattern alternative, mode and priority of the rule
   *         (<code>null</code>, <code>null</code> and NaN for a named template), the template name
   *         and the location of its element.
   */
  @NonNull
  private static XsltTraceTemplate _createTraceTemplate (@NonNull final Template aTemplate,
                                                         @Nullable final TemplateRule aRule,
                                                         @Nullable final Mode aMode)
  {
    final XslElement aEl = aTemplate.getElement ();
    return new XsltTraceTemplate (aRule != null ? aRule.getPattern ().pattern ().getSource () : null,
                                  aMode != null ? aMode.getName () : null,
                                  aTemplate.getName (),
                                  aRule != null ? aRule.getPriority () : Double.NaN,
                                  aEl.getModule ().getUri (),
                                  aEl.getLine (),
                                  aEl.getColumn ());
  }

  /**
   * Match the pattern of a template rule against an item. With an expression trace listener the
   * match is enclosed in its pattern match enter and leave calls; the leave call also happens when
   * the match ends with an error (then as not matched).
   */
  private boolean _isPatternMatch (@NonNull final TemplateRule aRule,
                                   @NonNull final Mode aMode,
                                   @NonNull final IXdmItem aItem,
                                   @NonNull final XsltContext aCtx)
  {
    final IXsltTraceListener aTrace = m_aExpressionTraceListener;
    if (aTrace == null)
      return aRule.getPattern ().matches (aItem, aCtx);
    final XsltTraceTemplate aInfo = _createTraceTemplate (aRule.getTemplate (), aRule, aMode);
    aTrace.onPatternMatchEnter (aInfo, aItem);
    final long nStart = getTraceStepCount ();
    boolean bMatched = false;
    try
    {
      bMatched = aRule.getPattern ().matches (aItem, aCtx);
      return bMatched;
    }
    finally
    {
      aTrace.onPatternMatchLeave (aInfo, aItem, bMatched, getTraceStepCount () - nStart);
    }
  }

  /**
   * Match the pattern of the rule at a position of a mode against an item, as
   * {@link #_isPatternMatch(TemplateRule, Mode, IXdmItem, XsltContext)} does. A rule that the rule
   * index marks as matched by node kind ({@link Mode#getMatchedKindMask(int)}) is answered from the
   * kind of the item, unless an expression trace listener wants to see the match.
   */
  private boolean _isRulePatternMatch (@NonNull final Mode aMode,
                                       final int nIndex,
                                       @NonNull final TemplateRule aRule,
                                       @NonNull final IXdmItem aItem,
                                       @NonNull final XsltContext aCtx)
  {
    final int nKindMask = aMode.getMatchedKindMask (nIndex);
    // Optimisation: a pattern that reads only the node kind (@*|node(), *, text()) is not matched;
    // the cancellation check of _findRule stands for its own
    if (nKindMask != 0 && m_aExpressionTraceListener == null)
      return aItem instanceof final IXdmNode aNode &&
             (nKindMask & (1 << NodeTestMatcher.getKind (aNode).ordinal ())) != 0;
    return _isPatternMatch (aRule, aMode, aItem, aCtx);
  }

  /**
   * Test one rule of a mode for {@link #_findRule}: its import precedence must lie in the range and
   * its pattern must match the item. With <code>bCheckMultiple</code> the following rules of the
   * same precedence and priority are tested as well (on-multiple-match="fail" or
   * warning-on-multiple-match="yes").
   *
   * @return <code>true</code> if the rule at the position is the one to use.
   * @throws XPathException
   *         XTDE0540 if another template of the same precedence and priority matches and the mode
   *         has on-multiple-match="fail"
   */
  private boolean _isRuleMatch (@NonNull final Mode aMode,
                                final int nIndex,
                                @NonNull final IXdmItem aItem,
                                @NonNull final XsltContext aCtx,
                                final int nMinPrecedence,
                                final int nMaxPrecedence,
                                final boolean bCheckMultiple)
  {
    final ICommonsList <TemplateRule> aRules = aMode.rules ();
    final TemplateRule aRule = aRules.get (nIndex);
    final int nPrec = aRule.getPrecedence ();
    if (nPrec < nMinPrecedence || nPrec > nMaxPrecedence)
      return false;
    if (!_isRulePatternMatch (aMode, nIndex, aRule, aItem, aCtx))
      return false;
    if (bCheckMultiple)
    {
      final int nSize = aRules.size ();
      for (int j = nIndex + 1; j < nSize; ++j)
      {
        final TemplateRule aOther = aRules.get (j);
        if (aOther.getPrecedence () != nPrec || aOther.getPriority () != aRule.getPriority ())
          break;
        if (aOther.getTemplate () != aRule.getTemplate () && _isRulePatternMatch (aMode, j, aOther, aItem, aCtx))
        {
          if (aMode.isFailOnMultipleMatch ())
            throw XsltException.at (aRule.getTemplate ().getElement (),
                                    "XTDE0540",
                                    "Several template rules match the item and the mode specifies on-multiple-match='fail'");
          addWarning (aRule.getTemplate ().getElement (),
                      "Several template rules of the same import precedence and priority match the item in mode " +
                                                          aMode.getName ().getEQName () +
                                                          "; the one declared last is used");
          break;
        }
      }
    }
    return true;
  }

  /**
   * The rules of a mode that cannot match any node of the document of an item, because their
   * patterns need element names the document does not contain
   * ({@link Mode#getRequiredElementNames(int)}, decided with the name index of the document). Kept
   * per mode for the last document. Not used with an expression trace listener (the match attempts
   * of the rules are traced).
   *
   * @return Per rule position <code>true</code> for a rule that cannot match, or <code>null</code>
   *         if no rule is ruled out (or the mode keeps no names, the item is no node of a numbered
   *         document).
   */
  private boolean @Nullable [] _getImpossibleRules (@NonNull final Mode aMode, @NonNull final IXdmItem aItem)
  {
    if (!aMode.hasRequiredElementNames () ||
        m_aExpressionTraceListener != null ||
        !(aItem instanceof final IXdmNode aNode) ||
        !(aNode.getRoot () instanceof final XdmDocumentNode aDoc))
      return null;
    if (m_aImpossibleRules == null)
      m_aImpossibleRules = new IdentityHashMap <> ();
    final ImpossibleRules aKept = m_aImpossibleRules.get (aMode);
    if (aKept != null && aKept.document () == aDoc)
      return aKept.rules ();
    final int nRules = aMode.rules ().size ();
    boolean [] ret = new boolean [nRules];
    boolean bAny = false;
    for (int i = 0; i < nRules; ++i)
    {
      final List <List <XdmQName>> aAlternatives = aMode.getRequiredElementNames (i);
      if (aAlternatives == null)
        continue;
      boolean bAllLack = true;
      for (final List <XdmQName> aNames : aAlternatives)
      {
        boolean bLacks = false;
        for (final XdmQName aName : aNames)
        {
          // null if the tree is not numbered or the document is streamed: then nothing is known
          final List <IXdmNode> aElements = aDoc.getElementsByName (aName);
          if (aElements != null && aElements.isEmpty ())
          {
            bLacks = true;
            break;
          }
        }
        if (!bLacks)
        {
          bAllLack = false;
          break;
        }
      }
      if (bAllLack)
      {
        ret[i] = true;
        bAny = true;
      }
    }
    if (bAny)
      IMPOSSIBLE_RULE_SETS.incrementAndGet ();
    else
      ret = null;
    m_aImpossibleRules.put (aMode, new ImpossibleRules (aDoc, ret));
    return ret;
  }

  /**
   * Find the first rule of a mode that matches an item, scanning the rules in their sorted order
   * (import precedence, then priority, then declaration order, best first; XSLT 3.0 section 6.4).
   * Only rules whose import precedence lies in the given range are considered (xsl:apply-imports),
   * and with <code>aAfter</code> the scan starts behind that rule (xsl:next-match). For a plain
   * selection in a mode with on-multiple-match="fail", the following rules of the same precedence
   * and priority are tested as well and another matching template raises XTDE0540; with
   * warning-on-multiple-match="yes" (and a message listener) they are tested too, and another
   * matching template gives a warning before the best rule is used.
   *
   * @param aMode
   *        The mode.
   * @param aItem
   *        The item to match.
   * @param aCtx
   *        Context the patterns are matched in.
   * @param aAfter
   *        The rule after which the scan starts, or <code>null</code> to start at the best rule.
   * @param nMinPrecedence
   *        Lowest import precedence considered.
   * @param nMaxPrecedence
   *        Highest import precedence considered.
   * @return The matching rule, or <code>null</code> if none matches or <code>aAfter</code> is not a
   *         rule of the mode.
   */
  @Nullable
  private TemplateRule _findRule (@NonNull final Mode aMode,
                                  @NonNull final IXdmItem aItem,
                                  @NonNull final XsltContext aCtx,
                                  @Nullable final TemplateRule aAfter,
                                  final int nMinPrecedence,
                                  final int nMaxPrecedence)
  {
    final ICommonsList <TemplateRule> aRules = aMode.rules ();
    int nStart = 0;
    if (aAfter != null)
    {
      nStart = aRules.indexOf (aAfter) + 1;
      if (nStart == 0)
        return null;
    }
    final boolean bCheckMultiple = aAfter == null &&
                                   (aMode.isFailOnMultipleMatch () ||
                                    (aMode.isWarningOnMultipleMatch () && hasMessageListener ()));
    final int [] aCandidates = aMode.getCandidateRuleIndexes (aItem);
    // Optimisation: rules whose patterns need element names the document of the item lacks are
    // skipped (Schematron rules for elements of other document types)
    final boolean [] aImpossible = _getImpossibleRules (aMode, aItem);
    if (aCandidates == null)
    {
      // No rule index: every rule in order
      final int nSize = aRules.size ();
      for (int i = nStart; i < nSize; ++i)
        if ((aImpossible == null || !aImpossible[i]) &&
            _isRuleMatch (aMode, i, aItem, aCtx, nMinPrecedence, nMaxPrecedence, bCheckMultiple))
          return aRules.get (i);
      return null;
    }
    // Optimisation: only the candidates of the rule index, merged in rule order; the rules left
    // out cannot match the item. One cancellation check stands for those of the
    // matches skipped
    aCtx.getEngine ().getPatternContext ().checkInterrupt ();
    final int [] aParent = aMode.getParentRuleIndexes (aItem);
    int nCandidate = _getFirstIndexFrom (aCandidates, nStart);
    int nParent = _getFirstIndexFrom (aParent, nStart);
    // The two lists are disjoint and ascending (the named and kind rules of the name were merged
    // when the index was built): the smaller next position first
    while (nCandidate < aCandidates.length || nParent < aParent.length)
    {
      final int i;
      if (nParent >= aParent.length || (nCandidate < aCandidates.length && aCandidates[nCandidate] < aParent[nParent]))
        i = aCandidates[nCandidate++];
      else
        i = aParent[nParent++];
      if ((aImpossible == null || !aImpossible[i]) &&
          _isRuleMatch (aMode, i, aItem, aCtx, nMinPrecedence, nMaxPrecedence, bCheckMultiple))
        return aRules.get (i);
    }
    return null;
  }

  /**
   * Find the template rule of a mode that best matches an item.
   *
   * @param aMode
   *        Mode.
   * @param aItem
   *        Item.
   * @param aCtx
   *        Context.
   * @return The best matching rule or <code>null</code>.
   * @throws XPathException
   *         XTDE0540 if the mode has on-multiple-match="fail" and several rules of the best
   *         precedence and priority match
   */
  @Nullable
  public TemplateRule findRule (@NonNull final Mode aMode,
                                @NonNull final IXdmItem aItem,
                                @NonNull final XsltContext aCtx)
  {
    return _findRule (aMode, aItem, aCtx, null, Integer.MIN_VALUE, Integer.MAX_VALUE);
  }

  /**
   * @return <code>true</code> if both sequences hold the very same item objects in the same order,
   *         i.e. a type conversion left the sequence unchanged.
   */
  private static boolean _isSameItems (@NonNull final XdmSequence a, @NonNull final XdmSequence b)
  {
    if (a == b)
      return true;
    if (a.size () != b.size ())
      return false;
    for (int i = 0; i < a.size (); ++i)
      if (a.get (i) != b.get (i))
        return false;
    return true;
  }

  /**
   * The value of a template parameter that was passed lazily (see
   * {@link ParamValue#evaluateForTemplate(java.util.List, XsltContext)}): the supplied value,
   * converted to the declared type of the parameter, computed when the body first reads it. A
   * conversion error is located at the parameter and carries the xsl:try scope of the call, so that
   * an xsl:try in the body does not catch it.
   */
  @NotThreadSafe
  private static final class LazyParamValue extends VariableFrame.AbstractLazyValue
  {
    private final VariableDef m_aParam;
    private final ParamValue.LazySource m_aSource;
    // The context of the body at the binding; set right after binding, released after the
    // evaluation
    private XsltContext m_aCtx;

    LazyParamValue (@NonNull final VariableDef aParam, final ParamValue.@NonNull LazySource aSource)
    {
      m_aParam = aParam;
      m_aSource = aSource;
    }

    @Override
    @NonNull
    protected XdmSequence compute (@NonNull final VariableFrame aHolder)
    {
      final XdmSequence aSupplied = m_aSource.get ();
      final XsltContext aCtx = m_aCtx.withFrame (aHolder);
      try
      {
        return m_aParam.convert (aSupplied, aCtx);
      }
      catch (final XPathException ex)
      {
        throw LazyVariableException.of (ex, m_aParam.getElement (), aCtx.get (TryScope.KEY));
      }
    }

    @Override
    protected void onComputed ()
    {
      m_aCtx = null;
    }
  }

  /**
   * Bind the parameters of a template and run its body. The supplied tunnel parameters are added to
   * the tunnel parameters of the state. A declared xsl:context-item is checked first:
   * use="required" without a context item raises XTTE3090, use="absent" removes the focus, and a
   * context item that does not match the declared type raises XTTE0590. Each declared parameter
   * takes the supplied value of the same name (a tunnel parameter from the state, any other from
   * the non-tunnel supplied values), converted to its declared type; without one a required
   * parameter raises XTDE0700 and any other is evaluated from its default. Supplied parameters the
   * template does not declare are ignored. The body runs one nesting level deeper; with an
   * <code>as</code> type its result is buffered and converted (XTTE0505 when it does not match),
   * and the buffered output is replayed unchanged if the conversion kept the very same items.
   *
   * @param aTemplate
   *        Template.
   * @param aCaller
   *        Context of the caller. The body gets a context of its own (see
   *        {@link XsltContext#forCall(IXdmItem, int, int, XsltState, VariableFrameLayout)}).
   * @param aItem
   *        Context item of the invocation, <code>null</code> for an absent focus.
   * @param nPosition
   *        Context position of the invocation.
   * @param nSize
   *        Context size of the invocation.
   * @param aCallState
   *        State of the invocation, before the supplied tunnel parameters.
   * @param aParams
   *        Supplied parameters.
   * @param aOut
   *        Output.
   */
  private void _runTemplate (@NonNull final Template aTemplate,
                             @NonNull final XsltContext aCaller,
                             @Nullable final IXdmItem aItem,
                             final int nPosition,
                             final int nSize,
                             @NonNull final XsltState aCallState,
                             @NonNull final List <ParamValue> aParams,
                             @NonNull final IXsltOutput aOut)
  {
    XsltState aState = aCallState;
    for (final ParamValue aParam : aParams)
      if (aParam.tunnel ())
        aState = aState.withTunnelParam (aParam.name (), aParam.value ());
    final Template.ContextItemDecl aCI = aTemplate.getContextItem ();
    boolean bAbsentFocus = false;
    if (aCI != null)
    {
      if ("required".equals (aCI.use ()) && aItem == null)
        throw XsltException.at (aTemplate.getElement (), "XTTE3090", "The template requires a context item");
      if ("absent".equals (aCI.use ()))
        bAbsentFocus = true;
      else
        if (aItem != null && aCI.as () != null && !SequenceTypeMatcher.matches (XdmSequence.of (aItem), aCI.as ()))
          throw XsltException.at (aTemplate.getElement (),
                                  "XTTE0590",
                                  "The context item does not match the declared type");
    }
    final ICommonsList <VariableDef> aDeclared = aTemplate.params ();
    // Optimisation: the context of the body is created once, with the frame of the parameters
    // (they share the layout of the body), so binding them changes the frame in place
    final VariableFrameLayout aLayout = aDeclared.isEmpty () ? null
                                                             : aDeclared.getFirstOrNull ().getSlotOrThrow ().layout ();
    XsltContext aCtx = bAbsentFocus ? aCaller.forCall (null, 0, 0, aState, aLayout)
                                    : aCaller.forCall (aItem, nPosition, nSize, aState, aLayout);
    for (final VariableDef aParam : aTemplate.params ())
    {
      XdmSequence aValue = null;
      ParamValue.LazySource aLazy = null;
      if (aParam.isTunnel ())
        aValue = aState.getTunnelParam (aParam.getName ());
      else
        for (final ParamValue aSupplied : aParams)
          if (!aSupplied.tunnel () && aSupplied.name ().equals (aParam.getName ()))
          {
            aLazy = aSupplied.lazy ();
            if (aLazy == null)
              aValue = aSupplied.value ();
            break;
          }
      if (aLazy != null)
      {
        // Optimisation: a parameter passed lazily is evaluated and converted when the body reads it
        final LazyParamValue aLazyValue = new LazyParamValue (aParam, aLazy);
        aCtx = aCtx.withLazySlotValue (aParam.getSlotOrThrow (), aLazyValue);
        aLazyValue.m_aCtx = aCtx;
        continue;
      }
      try
      {
        if (aValue == null)
        {
          if (aParam.isRequired ())
            throw XsltException.at (aParam.getElement (),
                                    "XTDE0700",
                                    "No value was supplied for the required parameter $" +
                                                aParam.getName ().getEQName ());
          aValue = aParam.evaluate (aCtx);
        }
        else
          aValue = aParam.convert (aValue, aCtx);
      }
      catch (final XPathException ex)
      {
        throw XsltException.locate (ex, aParam.getElement ());
      }
      aCtx = aCtx.withSlotValue (aParam.getSlotOrThrow (), aValue);
    }
    enterDepth ();
    try
    {
      if (aTemplate.getAs () == null)
        aTemplate.getBody ().execute (aCtx, aOut);
      else
      {
        final BufferedOutput aBuffer = new BufferedOutput ();
        aTemplate.getBody ().execute (aCtx, aBuffer);
        final XdmSequence aRaw = aBuffer.getSequence ();
        final XdmSequence aConverted;
        try
        {
          // XSLT 3.0 section 5.2: without XPath 1.0 compatibility mode
          aConverted = SequenceTypeMatcher.convert (aRaw,
                                                    aTemplate.getAs (),
                                                    aCtx.getDynamicContext (),
                                                    "XTTE0505",
                                                    false);
        }
        catch (final XPathException ex)
        {
          throw XsltException.locate (ex, aTemplate.getElement ());
        }
        if (_isSameItems (aRaw, aConverted))
          aBuffer.replayAll (aOut);
        else
          aOut.appendAll (aConverted);
      }
    }
    finally
    {
      leaveDepth ();
    }
  }

  /**
   * Invoke a template rule for an item (apply-templates, next-match, apply-imports). With a trace
   * listener the run of the template is enclosed in its template rule enter and leave calls; the
   * leave call also happens when the template ends with an error.
   */
  private void _invokeRule (@NonNull final TemplateRule aRule,
                            @NonNull final Mode aMode,
                            @NonNull final XsltContext aCaller,
                            @NonNull final IXdmItem aItem,
                            final int nPosition,
                            final int nSize,
                            @NonNull final List <ParamValue> aParams,
                            @NonNull final IXsltOutput aOut)
  {
    final XsltState aState = aCaller.getState ().forTemplateCall ().withCurrentRule (aRule, aMode);
    final IXsltTraceListener aTrace = m_aTraceListener;
    if (aTrace == null)
      _runTemplate (aRule.getTemplate (), aCaller, aItem, nPosition, nSize, aState, aParams, aOut);
    else
    {
      final XsltTraceTemplate aInfo = _createTraceTemplate (aRule.getTemplate (), aRule, aMode);
      aTrace.onTemplateRuleEnter (aInfo, aItem);
      try
      {
        _runTemplate (aRule.getTemplate (), aCaller, aItem, nPosition, nSize, aState, aParams, aOut);
      }
      finally
      {
        aTrace.onTemplateRuleLeave (aInfo, aItem);
      }
    }
  }

  /**
   * Apply templates in the same mode to the children of a node, preceded by its attributes if
   * requested, passing the parameters on (the implicit xsl:apply-templates of a built-in rule).
   *
   * @param aNode
   *        The node.
   * @param bAttributes
   *        <code>true</code> to process the attributes before the children.
   * @param aMode
   *        The mode.
   * @param aCtx
   *        Context of the built-in rule.
   * @param aParams
   *        Parameters passed on.
   * @param aOut
   *        Output.
   */
  private void _applyToChildren (@NonNull final IXdmNode aNode,
                                 final boolean bAttributes,
                                 @NonNull final Mode aMode,
                                 @NonNull final XsltContext aCtx,
                                 @NonNull final List <ParamValue> aParams,
                                 @NonNull final IXsltOutput aOut)
  {
    final int nAttributes = bAttributes ? aNode.getAttributeCount () : 0;
    final int nChildren = aNode.getChildCount ();
    final int nSize = nAttributes + nChildren;
    // Optimisation: the items are taken from the node one by one, without a sequence of them (the
    // walk of the built-in rules runs this for every element)
    for (int i = 0; i < nAttributes; ++i)
      _applyTemplatesFromBuiltIn (aCtx, aNode.getAttributeAtIndex (i), i + 1, nSize, aMode, aParams, aOut);
    for (int i = 0; i < nChildren; ++i)
      _applyTemplatesFromBuiltIn (aCtx, aNode.getChildAtIndex (i), nAttributes + i + 1, nSize, aMode, aParams, aOut);
  }

  /**
   * Apply templates to one item for the implicit xsl:apply-templates of a built-in rule, as
   * {@link #applyTemplates(XsltContext, IXdmItem, int, int, Mode, List, IXsltOutput)} does, except
   * that the built-in rule of an item no rule matches runs with the context of the calling built-in
   * rule instead of a new one: that context has the same state (no current rule, this mode), no
   * local variables and differs only in its focus, which the built-in rules never read (they work
   * on the item they are given), and a rule found for a child gets a context of its own anyway.
   *
   * @param aBuiltInCtx
   *        Context of the calling built-in rule.
   * @param aItem
   *        The item.
   * @param nPosition
   *        Its position.
   * @param nSize
   *        The number of items.
   * @param aMode
   *        Mode.
   * @param aParams
   *        Parameters passed on.
   * @param aOut
   *        Output.
   */
  private void _applyTemplatesFromBuiltIn (@NonNull final XsltContext aBuiltInCtx,
                                           @NonNull final IXdmItem aItem,
                                           final int nPosition,
                                           final int nSize,
                                           @NonNull final Mode aMode,
                                           @NonNull final List <ParamValue> aParams,
                                           @NonNull final IXsltOutput aOut)
  {
    _checkTypedMode (aMode, aItem);
    final TemplateRule aRule = findRule (aMode, aItem, aBuiltInCtx);
    if (aRule != null)
    {
      _invokeRule (aRule, aMode, aBuiltInCtx, aItem, nPosition, nSize, aParams, aOut);
      return;
    }
    if (aMode.isWarningOnNoMatch ())
      addWarning (aMode.getDeclaration (),
                  "No template rule matches the item in mode " +
                                           aMode.getName ().getEQName () +
                                           "; the built-in rule (on-no-match) is used");
    enterDepth ();
    try
    {
      applyBuiltIn (aMode, aItem, aBuiltInCtx, aParams, aOut);
    }
    finally
    {
      leaveDepth ();
    }
  }

  /**
   * Declare the in-scope namespaces of a source element on its shallow copy (xsl:copy with
   * copy-namespaces="yes", the built-in shallow-copy rule), with the result of
   * {@link NodeCopier#copyNamespaces(IXdmNode, IXdmNode, boolean)} in the all-in-scope mode: every
   * in-scope namespace except the <code>xml</code> one, in the order of
   * {@link IXdmNode#getInScopeNamespaces()}. The in-scope namespaces of an element are those of its
   * nearest ancestor-or-self that declares namespaces; without one nothing is declared and nothing
   * is built. Otherwise the declarations are built once for that element and shared
   * ({@link IXdmNode#declareSharedNamespaces(ICommonsOrderedMap)}) by the copies of every element
   * whose nearest declaring ancestor-or-self it is, until another one is met. This relies on a node
   * reachable by xsl:copy not changing its namespace declarations within a run (trees are finished
   * before an expression can reach them).
   *
   * @param aSource
   *        The source element.
   * @param aCopy
   *        Its new shallow copy, without namespace declarations.
   */
  public void copyInScopeNamespaces (@NonNull final IXdmNode aSource, @NonNull final IXdmNode aCopy)
  {
    // Optimisation: the nearest declaring ancestor of the parent is known when the parent is the
    // last source (a copy descending into a deep tree) or the parent of the last source (siblings);
    // otherwise the walk up reads only the declarations and builds no map
    final IXdmNode aParent = aSource.getParent ();
    IXdmNode aParentDeclaring;
    if (aParent != null && aParent == m_aLastScopeSource)
      aParentDeclaring = m_aLastScopeSourceDeclaring;
    else
      if (aParent != null && aParent == m_aLastScopeParent)
        aParentDeclaring = m_aLastScopeParentDeclaring;
      else
      {
        aParentDeclaring = aParent;
        while (aParentDeclaring != null && !aParentDeclaring.hasDeclaredNamespaces ())
          aParentDeclaring = aParentDeclaring.getParent ();
      }
    final IXdmNode aDeclaring = aSource.hasDeclaredNamespaces () ? aSource : aParentDeclaring;
    m_aLastScopeParent = aParent;
    m_aLastScopeParentDeclaring = aParentDeclaring;
    m_aLastScopeSource = aSource;
    m_aLastScopeSourceDeclaring = aDeclaring;
    if (aDeclaring == null)
      return;
    // Optimisation: the copies of the elements below one declaring element (an identity transform
    // of
    // a document whose namespaces are declared on its document element) share one map instead of
    // building the in-scope namespaces per element
    if (aDeclaring != m_aLastNamespaceSource)
    {
      final ICommonsOrderedMap <String, String> aNamespaces = new CommonsLinkedHashMap <> ();
      for (final Map.Entry <String, String> aEntry : aDeclaring.getInScopeNamespaces ().entrySet ())
        if (!"xml".equals (aEntry.getKey ()) && !aEntry.getValue ().isEmpty ())
          aNamespaces.put (aEntry.getKey (), aEntry.getValue ());
      m_aLastNamespaceSource = aDeclaring;
      m_aLastCopiedNamespaces = aNamespaces;
    }
    if (m_aLastCopiedNamespaces.isNotEmpty ())
      aCopy.declareSharedNamespaces (m_aLastCopiedNamespaces);
  }

  /**
   * Apply the built-in template rule of a mode (XSLT 3.0 section 6.7). Any item in a mode with
   * on-no-match="fail" raises XTDE0555. An array is copied unchanged with shallow-copy and
   * deep-copy, ignored with deep-skip, and with text-only-copy and shallow-skip templates are
   * applied to its flattened members. Atomic values, maps and other function items are copied
   * unchanged (shallow-copy, deep-copy) or dropped (the skip variants and text-only-copy); with
   * text-only-copy an atomic value produces its lexical form as text. For nodes:
   * <ul>
   * <li>deep-skip: templates are applied to the children of a document node; every other node
   * produces nothing.</li>
   * <li>shallow-skip: templates are applied to the attributes and children of a document or element
   * node; other nodes produce nothing.</li>
   * <li>deep-copy: a deep copy that keeps type annotations.</li>
   * <li>shallow-copy: an element is copied without content but with its base URI and namespaces,
   * and the results of applying templates to its attributes and children become its content; for a
   * document node the results are written into the document the output is building, if it builds
   * one, otherwise into a new document node with the base URI of the source; any other node is
   * copied shallowly.</li>
   * <li>text-only-copy: templates are applied to the children of a document or element node, text
   * and attribute nodes produce their string value as text, other nodes produce nothing.</li>
   * </ul>
   *
   * @param aMode
   *        The mode.
   * @param aItem
   *        The item no rule matched.
   * @param aCtx
   *        Context (state of the caller).
   * @param aParams
   *        Parameters passed on to the implicit xsl:apply-templates.
   * @param aOut
   *        Output.
   * @throws XPathException
   *         XTDE0555 with on-no-match="fail"
   */
  public void applyBuiltIn (@NonNull final Mode aMode,
                            @NonNull final IXdmItem aItem,
                            @NonNull final XsltContext aCtx,
                            @NonNull final List <ParamValue> aParams,
                            @NonNull final IXsltOutput aOut)
  {
    final EOnNoMatch eOnNoMatch = aMode.getOnNoMatch ();
    if (eOnNoMatch == EOnNoMatch.FAIL)
      throw new XPathException ("XTDE0555",
                                "No template rule matches the item and the mode " + aMode + " has on-no-match='fail'");
    if (aItem instanceof final XdmArray aArray &&
        (eOnNoMatch == EOnNoMatch.TEXT_ONLY_COPY || eOnNoMatch == EOnNoMatch.SHALLOW_SKIP))
    {
      final XdmSequence.Builder aMembers = new XdmSequence.Builder ();
      for (final XdmSequence aMember : aArray.members ())
        aMembers.addAll (aMember);
      applyTemplates (aCtx, aMembers.build (), aMode, aParams, aOut);
      return;
    }
    if (!(aItem instanceof final IXdmNode aNode))
    {
      // Atomic values and function items, including maps and arrays
      switch (eOnNoMatch)
      {
        case TEXT_ONLY_COPY:
          if (aItem instanceof final XdmAtomic aAtomic)
            aOut.appendText (aAtomic.getLexical ());
          break;
        case SHALLOW_COPY:
        case DEEP_COPY:
          aOut.append (aItem);
          break;
        default:
          break;
      }
      return;
    }
    final ENodeKind eKind = aNode.getKind ();
    switch (eOnNoMatch)
    {
      case DEEP_SKIP:
        if (eKind == ENodeKind.DOCUMENT)
          _applyToChildren (aNode, false, aMode, aCtx, aParams, aOut);
        break;
      case SHALLOW_SKIP:
        if (eKind == ENodeKind.DOCUMENT || eKind == ENodeKind.ELEMENT)
          _applyToChildren (aNode, true, aMode, aCtx, aParams, aOut);
        break;
      case DEEP_COPY:
        // As xsl:copy-of with validation="preserve": annotations are kept
        aOut.appendNew (NodeCopier.copyDeep (aNode, true, true));
        break;
      case SHALLOW_COPY:
        if (eKind == ENodeKind.ELEMENT)
        {
          final IXdmNode aCopy = NodeCopier.copyShallow (aNode);
          // Like xsl:copy, the copy keeps the base URI (base-uri-053). Optimisation: the content of
          // a node takes its base URI from its position and drops a set one, so the walk to the
          // root is only made for a copy that can stay parentless
          if (!aOut.isNodeContent ())
          {
            final String sBase = FnAccessor.getBaseUri (aNode);
            if (sBase != null)
              aCopy.setBaseUri (sBase);
          }
          copyInScopeNamespaces (aNode, aCopy);
          final ContentOutput aContent = ContentOutput.createFor (aCopy, aOut, true);
          _applyToChildren (aNode, true, aMode, aCtx, aParams, aContent);
          aOut.appendNew (aContent.getParent ());
        }
        else
          if (eKind == ENodeKind.DOCUMENT)
          {
            final IXsltOutput aDocOut = aOut.getDocumentContentOutput ();
            if (aDocOut != null)
              _applyToChildren (aNode, false, aMode, aCtx, aParams, aDocOut);
            else
            {
              final IXdmNode aDoc = IXdmNode.createDocument ();
              final String sBase = FnAccessor.getBaseUri (aNode);
              if (sBase != null)
                aDoc.setBaseUri (sBase);
              _applyToChildren (aNode, false, aMode, aCtx, aParams, new ContentOutput (aDoc));
              aOut.appendNew (aDoc);
            }
          }
          else
            if (eKind == ENodeKind.TEXT)
            {
              // Optimisation: the text without a text node of its own (a copied text node has the
              // value and no other property, which is what appendText appends)
              aOut.appendText (aNode.getValue ());
            }
            else
              aOut.appendNew (NodeCopier.copyShallow (aNode));
        break;
      default:
        // text-only-copy
        if (eKind == ENodeKind.DOCUMENT || eKind == ENodeKind.ELEMENT)
          _applyToChildren (aNode, false, aMode, aCtx, aParams, aOut);
        else
          if (eKind == ENodeKind.TEXT || eKind == ENodeKind.ATTRIBUTE)
            aOut.appendText (aNode.getStringValue ());
        break;
    }
  }

  /**
   * XSLT 3.0 section 6.6.3: typed="yes", "strict" and "lax" require the elements and attributes a
   * mode processes to be typed (XTTE3100), typed="no" requires them to be untyped (XTTE3110).
   */
  private static void _checkTypedMode (@NonNull final Mode aMode, @NonNull final IXdmItem aItem)
  {
    final String sTyped = aMode.getTyped ();
    if (sTyped == null || !(aItem instanceof final IXdmNode aNode) || (!aNode.isElement () && !aNode.isAttribute ()))
      return;
    final XdmQName aType = aNode.getTypeAnnotation ();
    final boolean bTyped = aType != null &&
                           !(XdmConstants.NS_XS.equals (aType.namespaceUri ()) &&
                             ("untyped".equals (aType.localName ()) || "untypedAtomic".equals (aType.localName ())));
    switch (sTyped)
    {
      case "yes", "true", "1", "strict", "lax":
        if (!bTyped)
          throw new XPathException ("XTTE3100",
                                    "The mode is declared typed='" +
                                                sTyped +
                                                "' but the node " +
                                                aNode.getName ().getLexicalName () +
                                                " is untyped");
        break;
      case "no", "false", "0":
        if (bTyped)
          throw new XPathException ("XTTE3110",
                                    "The mode is declared typed='no' but the node " +
                                                aNode.getName ().getLexicalName () +
                                                " has a type annotation");
        break;
      default:
        break;
    }
  }

  /**
   * xsl:apply-templates: process each item with the best matching rule of the mode, or the built-in
   * rule, with its position and the size of the selection as focus. See
   * {@link #applyTemplates(XsltContext, IXdmItem, int, int, Mode, List, IXsltOutput)}.
   *
   * @param aCaller
   *        Context of the caller.
   * @param aItems
   *        The items (already sorted).
   * @param aMode
   *        Mode.
   * @param aParams
   *        Evaluated xsl:with-param values.
   * @param aOut
   *        Output.
   */
  public void applyTemplates (@NonNull final XsltContext aCaller,
                              @NonNull final XdmSequence aItems,
                              @NonNull final Mode aMode,
                              @NonNull final List <ParamValue> aParams,
                              @NonNull final IXsltOutput aOut)
  {
    final int nSize = aItems.size ();
    for (int i = 0; i < nSize; ++i)
      applyTemplates (aCaller, aItems.get (i), i + 1, nSize, aMode, aParams, aOut);
  }

  /**
   * Apply templates to one item of a selection (also used for xsl:apply-templates over the records
   * of a streamed document). The typed attribute of the mode is checked (XTTE3100/XTTE3110). With a
   * matching rule, the rule runs with the item as focus, no local variables, and the caller's state
   * with this rule as current rule and this mode as current mode. Otherwise (after a warning to the
   * message listener if the mode has warning-on-no-match="yes") the built-in rule runs one nesting
   * level deeper with the same focus and the current rule cleared, keeping the mode for its
   * implicit xsl:apply-templates.
   *
   * @param aCaller
   *        Context of the instruction.
   * @param aItem
   *        The item.
   * @param nPosition
   *        Its position in the selection.
   * @param nSize
   *        The size of the selection.
   * @param aMode
   *        Mode.
   * @param aParams
   *        Evaluated xsl:with-param values.
   * @param aOut
   *        Output.
   */
  public void applyTemplates (@NonNull final XsltContext aCaller,
                              @NonNull final IXdmItem aItem,
                              final int nPosition,
                              final int nSize,
                              @NonNull final Mode aMode,
                              @NonNull final List <ParamValue> aParams,
                              @NonNull final IXsltOutput aOut)
  {
    _checkTypedMode (aMode, aItem);
    final TemplateRule aRule = findRule (aMode, aItem, aCaller);
    if (aRule != null)
      _invokeRule (aRule, aMode, aCaller, aItem, nPosition, nSize, aParams, aOut);
    else
    {
      if (aMode.isWarningOnNoMatch ())
        addWarning (aMode.getDeclaration (),
                    "No template rule matches the item in mode " +
                                             aMode.getName ().getEQName () +
                                             "; the built-in rule (on-no-match) is used");
      // The built-in rule runs with the focus on the item and keeps the mode. Optimisation: derived
      // in one step, as withoutFocusAndVariables ().withFocus (...).withState (...) would give it
      final XsltContext aCtx = aCaller.forCall (aItem,
                                                nPosition,
                                                nSize,
                                                aCaller.getState ().withCurrentRule (null, aMode),
                                                null);
      enterDepth ();
      try
      {
        applyBuiltIn (aMode, aItem, aCtx, aParams, aOut);
      }
      finally
      {
        leaveDepth ();
      }
    }
  }

  /**
   * xsl:next-match and xsl:apply-imports (XSLT 3.0 section 6.8). Both work in the current mode (the
   * default mode if none is set) on the context item, keeping its position and size. xsl:next-match
   * looks for the next matching rule after the current rule in the sorted rule list;
   * xsl:apply-imports looks for the best matching rule among the modules imported by the module of
   * the current rule, i.e. with an import precedence from the lowest precedence of those modules up
   * to just below that of the current template. If no rule is found the built-in rule of the mode
   * runs, with the current rule cleared.
   *
   * @param aCtx
   *        Context of the instruction.
   * @param bImports
   *        <code>true</code> for xsl:apply-imports.
   * @param aParams
   *        Parameters.
   * @param aOut
   *        Output.
   * @throws XPathException
   *         XTDE0560 if there is no current template rule or the context item is absent
   */
  public void applyNextMatch (@NonNull final XsltContext aCtx,
                              final boolean bImports,
                              @NonNull final List <ParamValue> aParams,
                              @NonNull final IXsltOutput aOut)
  {
    final XsltState aState = aCtx.getState ();
    final TemplateRule aCurrent = aState.getCurrentRule ();
    if (aCurrent == null)
      throw new XPathException ("XTDE0560",
                                "xsl:" +
                                            (bImports ? "apply-imports" : "next-match") +
                                            " is used while there is no current template rule");
    final Mode aMode = aState.getCurrentMode () != null ? aState.getCurrentMode ()
                                                        : m_aSheet.getOrCreateMode (m_aSheet.getDefaultModeName ());
    final IXdmItem aItem = aCtx.getContextItem ();
    if (aItem == null)
      throw new XPathException ("XTDE0560",
                                "xsl:" +
                                            (bImports ? "apply-imports" : "next-match") +
                                            " is used while the context item is absent");
    final TemplateRule aNext;
    if (bImports)
    {
      final Template aTemplate = aCurrent.getTemplate ();
      aNext = _findRule (aMode, aItem, aCtx, null, aTemplate.getImportLo (), aTemplate.getPrecedence () - 1);
    }
    else
      aNext = _findRule (aMode, aItem, aCtx, aCurrent, Integer.MIN_VALUE, Integer.MAX_VALUE);
    if (aNext != null)
      _invokeRule (aNext, aMode, aCtx, aItem, aCtx.getPosition (), aCtx.getSize (), aParams, aOut);
    else
    {
      enterDepth ();
      try
      {
        applyBuiltIn (aMode, aItem, aCtx.withState (aState.withCurrentRule (null, aMode)), aParams, aOut);
      }
      finally
      {
        leaveDepth ();
      }
    }
  }

  /**
   * xsl:call-template (also the initial template). The template runs with the focus of the caller,
   * no local variables, and the caller's state as prepared by {@link XsltState#forTemplateCall()}.
   * With a trace listener the run is enclosed in its named template enter and leave calls; the
   * leave call also happens when the template ends with an error.
   *
   * @param aCaller
   *        Context of the caller: its focus stays.
   * @param aTemplate
   *        The template.
   * @param aParams
   *        Parameters.
   * @param aOut
   *        Output.
   * @throws XPathException
   *         XTDE3052 if the template is abstract and was not overridden
   */
  public void callTemplate (@NonNull final XsltContext aCaller,
                            @NonNull final Template aTemplate,
                            @NonNull final List <ParamValue> aParams,
                            @NonNull final IXsltOutput aOut)
  {
    final String sVisibility = aTemplate.getElement ().getAttr ("visibility");
    if (sVisibility != null && "abstract".equals (sVisibility.trim ()))
      throw new XPathException ("XTDE3052",
                                "The abstract template " + aTemplate.getName ().getEQName () + " was not overridden");
    final XsltState aState = aCaller.getState ().forTemplateCall ();
    final IXsltTraceListener aTrace = m_aTraceListener;
    if (aTrace == null)
      _runTemplate (aTemplate,
                    aCaller,
                    aCaller.getContextItem (),
                    aCaller.getPosition (),
                    aCaller.getSize (),
                    aState,
                    aParams,
                    aOut);
    else
    {
      final XsltTraceTemplate aInfo = _createTraceTemplate (aTemplate, null, null);
      final IXdmItem aItem = aCaller.getContextItem ();
      aTrace.onNamedTemplateEnter (aInfo, aItem);
      try
      {
        _runTemplate (aTemplate, aCaller, aItem, aCaller.getPosition (), aCaller.getSize (), aState, aParams, aOut);
      }
      finally
      {
        aTrace.onNamedTemplateLeave (aInfo, aItem);
      }
    }
  }

  /**
   * Evaluate one named attribute set (XSLT 3.0 section 10.2.4): for each of its declarations in
   * order, first the attribute sets it uses, then its own attribute instructions, evaluated with
   * the focus of the caller but no local variables. A missing set raises XTSE0710, a set that is
   * already being evaluated further up raises XTSE0720 (the recursion depth is bounded by the
   * number of attribute sets), an abstract declaration raises XTDE3052.
   *
   * @param aName
   *        The attribute set name.
   * @param aCtx
   *        Context of the instruction.
   * @param aOut
   *        The output of the element being constructed.
   * @param aActive
   *        The names of the attribute sets being evaluated (modified while this set is evaluated).
   */
  private void _applyAttributeSet (@NonNull final XdmQName aName,
                                   @NonNull final XsltContext aCtx,
                                   @NonNull final IXsltOutput aOut,
                                   @NonNull final ICommonsList <XdmQName> aActive)
  {
    final AttributeSet aSet = m_aSheet.getAttributeSet (aName);
    if (aSet == null)
      throw new XPathException ("XTSE0710", "No attribute set named " + aName.getEQName ());
    if (aActive.contains (aName))
      throw new XPathException ("XTSE0720", "The attribute set " + aName.getEQName () + " uses itself");
    aActive.add (aName);
    // Attribute sets are evaluated with the focus of the caller but no local
    // variables
    final XsltContext aSetCtx = aCtx.withoutFocusAndVariables ()
                                    .withFocus (aCtx.getContextItem (), aCtx.getPosition (), aCtx.getSize ());
    for (final AttributeSet.Decl aDecl : aSet.decls ())
    {
      final String sVisibility = aDecl.element ().getAttr ("visibility");
      if (sVisibility != null && "abstract".equals (sVisibility.trim ()))
        throw new XPathException ("XTDE3052",
                                  "The abstract attribute set " + aName.getEQName () + " was not overridden");
      for (final XdmQName aUse : aDecl.uses ())
        _applyAttributeSet (aUse, aCtx, aOut, aActive);
      aDecl.body ().execute (aSetCtx, aOut);
    }
    aActive.removeLast ();
  }

  /**
   * Add the attributes of attribute sets (use-attribute-sets).
   *
   * @param aNames
   *        The attribute set names.
   * @param aCtx
   *        Context of the instruction.
   * @param aOut
   *        The output of the element being constructed.
   */
  public void applyAttributeSets (@NonNull final List <XdmQName> aNames,
                                  @NonNull final XsltContext aCtx,
                                  @NonNull final IXsltOutput aOut)
  {
    final ICommonsList <XdmQName> aActive = new CommonsArrayList <> ();
    for (final XdmQName aName : aNames)
      _applyAttributeSet (aName, aCtx, aOut, aActive);
  }

  /**
   * The lookup key of an atomic key value, built so that values of one kind that are equal under
   * <code>eq</code> map to equal keys. String-like values give the string itself or, with a
   * collation, its collation key (no other kind of value gives a {@link String}, so no prefix is
   * needed; the string itself keeps its hash code, a new prefixed string per indexed node and per
   * lookup had to hash it again). xs:decimal and xs:integer values give their exact value
   * ({@link AtomicComparator#getCanonicalNumber(Object)}, a {@link BigInteger} or
   * {@link BigDecimal}), xs:double values a {@link Double} and xs:float values a {@link Float},
   * with negative zero normalised to zero; {@link KeyIndex#find(Object)} finds the numbers of the
   * other kinds that eq makes equal. NaN gives a unique object that is never searched for in a
   * single-value lookup. Other values use {@link AtomicComparator#getMapKey(XdmAtomic)}.
   *
   * @param aValue
   *        The atomic value.
   * @param aCollation
   *        The collation of the key, or <code>null</code> for the codepoint collation.
   * @return The lookup key.
   */
  @NonNull
  private static Object _getKeyValue (@NonNull final XdmAtomic aValue, @Nullable final ICollation aCollation)
  {
    if (aValue.isStringLike ())
    {
      final String s = aValue.getString ();
      return aCollation == null ? s : aCollation.getCollationKey (s);
    }
    if (aValue.isNumeric ())
    {
      final Object aPayload = aValue.getValue ();
      if (aPayload instanceof final Double aDouble)
        return aDouble.isNaN () ? NAN_KEY : KeyIndex.getDoubleKey (aDouble.doubleValue ());
      if (aPayload instanceof final Float aFloat)
        return aFloat.isNaN () ? NAN_KEY : KeyIndex.getFloatKey (aFloat.floatValue ());
      // eq compares two decimals (integers included) by their exact value, without promotion
      return AtomicComparator.getCanonicalNumber (aPayload);
    }
    return AtomicComparator.getMapKey (aValue);
  }

  /**
   * The lookup key of an atom of a composite key value: a number gives its xs:double value
   * (negative zero normalised, NaN a unique object), any other value its lookup key of
   * {@link #_getKeyValue(XdmAtomic, ICollation)}. Numbers equal under eq give equal keys, except a
   * decimal and a float (see
   * {@link KeyIndex#findNumericTuple(ICommonsList, XdmSequence, DynamicContext)}).
   */
  @NonNull
  private static Object _getTupleKeyValue (@NonNull final XdmAtomic aValue, @Nullable final ICollation aCollation)
  {
    if (aValue.isNumeric ())
    {
      final double d = aValue.getAsDouble ();
      return Double.isNaN (d) ? NAN_KEY : KeyIndex.getDoubleKey (d);
    }
    return _getKeyValue (aValue, aCollation);
  }

  /**
   * @param aDefs
   *        The declarations of a key (not empty).
   * @return <code>true</code> if the key is processed in backwards compatible mode (XSLT 3.0
   *         section 20.2.2): at least one declaration is processed with XSLT 1.0 behaviour and the
   *         key is not composite. Its key values and searched values are then cast to xs:string and
   *         compared as strings.
   */
  private static boolean _isBackwardsCompatibleKey (@NonNull final ICommonsList <KeyDefinition> aDefs)
  {
    return !aDefs.getFirst ().isComposite () && aDefs.containsAny (KeyDefinition::isXslt10);
  }

  /**
   * @param aAtom
   *        A key value or a searched value, atomised.
   * @param aCollation
   *        The collation, or <code>null</code> for the codepoint collation.
   * @param bAsString
   *        <code>true</code> for a key in backwards compatible mode (see
   *        {@link #_isBackwardsCompatibleKey(ICommonsList)}): the value is cast to xs:string first.
   * @return The lookup key of the value, see {@link #_getKeyValue(XdmAtomic, ICollation)}.
   */
  @NonNull
  private static Object _getKeyValue (@NonNull final IXdmItem aAtom,
                                      @Nullable final ICollation aCollation,
                                      final boolean bAsString)
  {
    final XdmAtomic aValue = (XdmAtomic) aAtom;
    return _getKeyValue (bAsString ? XdmAtomic.string (Atomizer.getStringValue (aValue)) : aValue, aCollation);
  }

  /** @return <code>true</code> if the node has neither a schema type nor a type annotation. */
  private static boolean _isUntyped (@NonNull final IXdmNode aNode)
  {
    return aNode.getSchemaType () == null && aNode.getTypeAnnotation () == null;
  }

  /**
   * Add the key values of a declaration whose use expression is a single attribute or child step
   * with an exact name ({@link KeyDefinition#getDirectUseStep()}) to the index, read from the node
   * directly: the atomised value of an untyped attribute or element is an xs:untypedAtomic with its
   * string value, whose lookup key is the string (or its collation key), in backwards compatible
   * mode too. Not used with an expression trace listener (the use expression would not be traced)
   * or when a selected node is typed.
   *
   * @return <code>true</code> if the values were added, <code>false</code> if the use expression
   *         must be evaluated (nothing was added).
   */
  private static boolean _indexDirectUse (@NonNull final IXdmNode aNode,
                                          @NonNull final KeyDefinition aDef,
                                          @NonNull final XsltContext aUseCtx,
                                          @Nullable final ICollation aCollation,
                                          @NonNull final KeyIndexBuilder aIndex)
  {
    final IExpr.StepExpr aStep = aDef.getDirectUseStep ();
    if (aStep == null || aUseCtx.getEngine ().getExpressionTraceListener () != null)
      return false;
    final NodeTest aTest = aStep.test ();
    if (aStep.axis () == EAxis.ATTRIBUTE)
    {
      final int nCount = aNode.getAttributeCount ();
      for (int i = 0; i < nCount; ++i)
      {
        final IXdmNode aAttr = aNode.getAttributeAtIndex (i);
        if (NodeTestMatcher.matches (aTest, aAttr, ENodeKind.ATTRIBUTE))
        {
          if (!_isUntyped (aAttr))
            return false;
          final String sValue = aAttr.getValue ();
          aIndex.add (aCollation == null ? sValue : aCollation.getCollationKey (sValue), aNode);
          KEY_DIRECT_USES.incrementAndGet ();
          return true;
        }
      }
      // No such attribute: no key value
      KEY_DIRECT_USES.incrementAndGet ();
      return true;
    }
    final int nCount = aNode.getChildCount ();
    // First make sure every selected child is untyped, so that nothing is added before a fallback
    for (int i = 0; i < nCount; ++i)
    {
      final IXdmNode aChild = aNode.getChildAtIndex (i);
      if (NodeTestMatcher.matches (aTest, aChild, ENodeKind.ELEMENT) && !_isUntyped (aChild))
        return false;
    }
    for (int i = 0; i < nCount; ++i)
    {
      final IXdmNode aChild = aNode.getChildAtIndex (i);
      if (NodeTestMatcher.matches (aTest, aChild, ENodeKind.ELEMENT))
      {
        final String sValue = aChild.getStringValue ();
        aIndex.add (aCollation == null ? sValue : aCollation.getCollationKey (sValue), aNode);
      }
    }
    KEY_DIRECT_USES.incrementAndGet ();
    return true;
  }

  /**
   * Add one node to a key index: for every xsl:key declaration whose match pattern matches the
   * node, the key specifier (use attribute or content) is evaluated with the node as focus and
   * atomised. With composite keys the whole sequence of values forms one key (kept apart if it
   * contains a number), otherwise each value is a key of its own, cast to xs:string first for a key
   * in backwards compatible mode.
   *
   * @param aNode
   *        The node.
   * @param aDefs
   *        The declarations of the key.
   * @param aUseCtx
   *        Context without focus and with empty state.
   * @param aCollation
   *        The collation, or <code>null</code> for the codepoint collation.
   * @param bComposite
   *        <code>true</code> for a composite key.
   * @param bAsStrings
   *        <code>true</code> for a key in backwards compatible mode.
   * @param aIndex
   *        The index to fill.
   */
  private void _indexNode (@NonNull final IXdmNode aNode,
                           @NonNull final ICommonsList <KeyDefinition> aDefs,
                           @NonNull final XsltContext aUseCtx,
                           @Nullable final ICollation aCollation,
                           final boolean bComposite,
                           final boolean bAsStrings,
                           @NonNull final KeyIndexBuilder aIndex)
  {
    for (final KeyDefinition aDef : aDefs)
    {
      if (!aDef.getMatch ().matches (aNode, aUseCtx))
        continue;
      // Optimisation: use="@a" or use="c" on untyped nodes reads the values without evaluating
      if (!bComposite && _indexDirectUse (aNode, aDef, aUseCtx, aCollation, aIndex))
        continue;
      final XsltContext aFocus = aUseCtx.withFocus (aNode, 1, 1);
      final XdmSequence aValues;
      if (aDef.getUse () != null)
        aValues = aDef.getUse ().evaluate (aFocus);
      else
      {
        final SequenceOutput aOut = new SequenceOutput ();
        aDef.getBody ().execute (aFocus, aOut);
        aValues = aOut.getSequence ();
      }
      final XdmSequence aAtoms = Atomizer.atomize (aValues);
      if (bComposite)
      {
        final ICommonsList <Object> aKey = new CommonsArrayList <> ();
        boolean bNumeric = false;
        for (final IXdmItem aAtom : aAtoms)
        {
          final XdmAtomic aValue = (XdmAtomic) aAtom;
          if (aValue.isNumeric ())
            bNumeric = true;
          aKey.add (_getTupleKeyValue (aValue, aCollation));
        }
        if (bNumeric)
          aIndex.addNumericTuple (aKey, aAtoms, aNode);
        else
          aIndex.add (aKey, aNode);
      }
      else
        for (final IXdmItem aAtom : aAtoms)
          aIndex.add (_getKeyValue (aAtom, aCollation, bAsStrings), aNode);
    }
  }

  /**
   * The candidates of a key index from the name index of the document: if the match pattern of
   * every declaration names the elements and attributes it can match
   * ({@link com.helger.phoxtrot.xpath.pattern.XsltPattern#getFinalNames()}), the elements and
   * attributes of these names, merged in document order. Every node the walk of the whole tree
   * would find matching is among them, and they come in the order of the walk, so testing only
   * these against the full patterns gives the same index.
   *
   * @param aDefs
   *        The declarations of the key.
   * @param aRoot
   *        The root of the tree.
   * @return The candidates, or <code>null</code> if a pattern can match other nodes, the root is no
   *         document node, the document is streamed or the tree is not numbered (no name index):
   *         then the whole tree must be walked.
   */
  @Nullable
  private static List <IXdmNode> _getKeyCandidatesFromNames (@NonNull final ICommonsList <KeyDefinition> aDefs,
                                                             @NonNull final IXdmNode aRoot)
  {
    if (!(aRoot instanceof final XdmDocumentNode aDoc) || aDoc.isStreamed ())
      return null;
    final ICommonsList <XdmQName> aElementNames = new CommonsArrayList <> ();
    final ICommonsList <XdmQName> aAttributeNames = new CommonsArrayList <> ();
    for (final KeyDefinition aDef : aDefs)
    {
      final PatternFinalNames aNames = aDef.getMatch ().pattern ().getFinalNames ();
      if (aNames == null)
        return null;
      for (final XdmQName aName : aNames.elementNames ())
        if (!aElementNames.contains (aName))
          aElementNames.add (aName);
      for (final XdmQName aName : aNames.attributeNames ())
        if (!aAttributeNames.contains (aName))
          aAttributeNames.add (aName);
    }
    // Distinct names give disjoint lists, each in document order
    final ICommonsList <List <IXdmNode>> aLists = new CommonsArrayList <> ();
    for (final XdmQName aName : aElementNames)
    {
      final List <IXdmNode> aNodes = aDoc.getElementsByName (aName);
      if (aNodes == null)
        return null;
      if (!aNodes.isEmpty ())
        aLists.add (aNodes);
    }
    for (final XdmQName aName : aAttributeNames)
    {
      final List <IXdmNode> aNodes = aDoc.getAttributesByName (aName);
      if (aNodes == null)
        return null;
      if (!aNodes.isEmpty ())
        aLists.add (aNodes);
    }
    if (aLists.isEmpty ())
      return List.of ();
    if (aLists.size () == 1)
      return aLists.getFirst ();
    final ICommonsList <IXdmNode> ret = new CommonsArrayList <> ();
    for (final List <IXdmNode> aNodes : aLists)
      ret.addAll (aNodes);
    ret.sort (Comparator.comparing (IXdmNode::getOrder));
    return ret;
  }

  /**
   * Get the number of key indexes built from the name index.
   *
   * @return The number of key indexes built so far (in this JVM) from the name index of the
   *         document instead of a walk of the whole tree. For tests that need to know which path
   *         ran: the index is the same either way.
   */
  public static long getKeyIndexFromNamesCount ()
  {
    return KEY_INDEXES_FROM_NAMES.get ();
  }

  /**
   * Get the number of rule sets ruled out by the element names of documents.
   *
   * @return The number of times (in this JVM) rules of a mode were ruled out for a document because
   *         it lacks element names their patterns need (see
   *         {@link Mode#getRequiredElementNames(int)}). For tests that need to know which path ran.
   */
  public static long getImpossibleRuleSetCount ()
  {
    return IMPOSSIBLE_RULE_SETS.get ();
  }

  /**
   * Get the number of nodes whose key values were read directly.
   *
   * @return The number of nodes (in this JVM) whose key values a use expression <code>@a</code> or
   *         <code>c</code> gave without being evaluated (see
   *         {@link KeyDefinition#getDirectUseStep()}). For tests that need to know which path ran:
   *         the index is the same either way.
   */
  public static long getKeyDirectUseCount ()
  {
    return KEY_DIRECT_USES.get ();
  }

  /**
   * Get the number of key() calls that looked up the key themselves.
   *
   * @return The number of key() calls so far (in this JVM) that looked up the declarations, the
   *         index and the collation of the key, instead of taking them from one of the last two
   *         lookups of their run. For tests that need to know which path ran: the result is the
   *         same either way.
   */
  public static long getKeyFullLookupCount ()
  {
    return KEY_FULL_LOOKUPS.get ();
  }

  /**
   * The key name a key() call with this name as written and this static context resolved to, if it
   * is one of the last two names resolved (see
   * {@link #setRecentKeyName(String, StaticContext, XdmQName)}). A key name is resolved against the
   * namespaces of the static context only, so the same text in the same static context always gives
   * the same name.
   *
   * @param sLexical
   *        The key name as written.
   * @param aSC
   *        The static context of the call.
   * @return The resolved name, or <code>null</code> if it must be resolved.
   */
  @Nullable
  public XdmQName getRecentKeyName (@NonNull final String sLexical, @NonNull final StaticContext aSC)
  {
    final KeyName aName0 = m_aRecentKeyName0;
    if (aName0 != null && aName0.staticContext () == aSC && aName0.lexical ().equals (sLexical))
      return aName0.name ();
    final KeyName aName1 = m_aRecentKeyName1;
    if (aName1 != null && aName1.staticContext () == aSC && aName1.lexical ().equals (sLexical))
      return aName1.name ();
    return null;
  }

  /**
   * Remember a key name resolved for a key() call, for
   * {@link #getRecentKeyName(String, StaticContext)}.
   *
   * @param sLexical
   *        The key name as written.
   * @param aSC
   *        The static context it was resolved in.
   * @param aName
   *        The resolved name.
   */
  public void setRecentKeyName (@NonNull final String sLexical,
                                @NonNull final StaticContext aSC,
                                @NonNull final XdmQName aName)
  {
    m_aRecentKeyName1 = m_aRecentKeyName0;
    m_aRecentKeyName0 = new KeyName (sLexical, aSC, aName);
  }

  /**
   * Build the index of a key over the whole tree below a root in document order. If the match
   * patterns allow it, only the candidates from the name index of the document are tested
   * ({@link #_getKeyCandidatesFromNames(ICommonsList, IXdmNode)}); otherwise the tree is walked
   * iteratively: every node, its attributes and, only if one of the match patterns mentions
   * <code>namespace-node</code>, its namespace nodes. The collation and the composite setting are
   * taken from the first declaration.
   *
   * @param aDefs
   *        The declarations of the key (not empty).
   * @param aRoot
   *        The root of the tree.
   * @param aCtx
   *        Context of the fn:key call (not used).
   * @return The index.
   * @throws XPathException
   *         if the collation is not known
   */
  @NonNull
  private KeyIndex _buildKeyIndex (@NonNull final ICommonsList <KeyDefinition> aDefs,
                                   @NonNull final IXdmNode aRoot,
                                   @NonNull final XsltContext aCtx)
  {
    final KeyIndexBuilder ret = new KeyIndexBuilder ();
    final String sCollation = aDefs.getFirst ().getCollation ();
    final ICollation aCollation = CollationRegistry.CODEPOINT_URI.equals (sCollation) ? null
                                                                                      : CollationRegistry.getCollationOrThrow (sCollation);
    final boolean bComposite = aDefs.getFirst ().isComposite ();
    final boolean bAsStrings = _isBackwardsCompatibleKey (aDefs);
    final XsltContext aUseCtx = createRootContext ().withState (XsltState.EMPTY);
    // Optimisation: candidates from the document's name index where every match pattern ends in an
    // exact name, instead of a walk over the whole tree
    final List <IXdmNode> aCandidates = _getKeyCandidatesFromNames (aDefs, aRoot);
    if (aCandidates != null)
    {
      KEY_INDEXES_FROM_NAMES.incrementAndGet ();
      for (final IXdmNode aNode : aCandidates)
        _indexNode (aNode, aDefs, aUseCtx, aCollation, bComposite, bAsStrings, ret);
      return ret.build ();
    }
    boolean bNamespaces = false;
    for (final KeyDefinition aDef : aDefs)
      if (aDef.getMatch ().pattern ().getSource ().contains ("namespace-node"))
        bNamespaces = true;
    final ArrayDeque <IXdmNode> aStack = new ArrayDeque <> ();
    aStack.push (aRoot);
    while (!aStack.isEmpty ())
    {
      final IXdmNode aNode = aStack.pop ();
      _indexNode (aNode, aDefs, aUseCtx, aCollation, bComposite, bAsStrings, ret);
      if (bNamespaces)
        for (final IXdmNode aNS : aNode.getNamespaceNodes ())
          _indexNode (aNS, aDefs, aUseCtx, aCollation, bComposite, bAsStrings, ret);
      for (int i = 0; i < aNode.getAttributeCount (); ++i)
        _indexNode (aNode.getAttributeAtIndex (i), aDefs, aUseCtx, aCollation, bComposite, bAsStrings, ret);
      for (int i = aNode.getChildCount () - 1; i >= 0; --i)
        aStack.push (aNode.getChildAtIndex (i));
    }
    return ret.build ();
  }

  /**
   * @return The lookup of one of the last two key() calls with this key name, tree root and static
   *         context of the caller (<code>null</code> outside a multi-package stylesheet), or
   *         <code>null</code>.
   */
  @Nullable
  private KeyLookup _getRecentKeyLookup (@NonNull final XdmQName aName,
                                         @NonNull final IXdmNode aRoot,
                                         @Nullable final StaticContext aCallerSC)
  {
    final KeyLookup aLookup0 = m_aRecentKeyLookup0;
    if (aLookup0 != null &&
        aLookup0.root () == aRoot &&
        aLookup0.staticContext () == aCallerSC &&
        aLookup0.name ().equals (aName))
      return aLookup0;
    final KeyLookup aLookup1 = m_aRecentKeyLookup1;
    if (aLookup1 != null &&
        aLookup1.root () == aRoot &&
        aLookup1.staticContext () == aCallerSC &&
        aLookup1.name ().equals (aName))
      return aLookup1;
    return null;
  }

  /**
   * The full lookup of a key() call: the xsl:key declarations of the name (in a multi-package
   * stylesheet only those of the package of the caller), the check of the tree, the index (built on
   * first use per key name, tree root and package, and kept for the run) and the settings of the
   * first declaration.
   *
   * @return The lookup. Never <code>null</code>.
   * @throws XPathException
   *         XTDE1260 if there is no such key (in the calling package), XTSE3430 if the tree is a
   *         streamed document, XTDE0640 if building the index of a key needs the same key again
   */
  @NonNull
  private KeyLookup _lookupKey (@NonNull final XsltContext aCtx,
                                @NonNull final XdmQName aName,
                                @NonNull final IXdmNode aRoot,
                                @Nullable final StaticContext aCallerSC)
  {
    KEY_FULL_LOOKUPS.incrementAndGet ();
    ICommonsList <KeyDefinition> aDefs = m_aSheet.getKey (aName);
    PackageUnit aUnit = null;
    if (aDefs != null && aCallerSC != null)
    {
      // Keys are local to a package
      final PackageModel aPackages = m_aSheet.getPackages ();
      final PackageUnit aCaller = aPackages.getUnitForScope (aCallerSC.getFunctionLibrary ());
      aUnit = aCaller;
      aDefs = aDefs.getAll (x -> aPackages.getUnit (x.getElement ()) == aCaller);
      if (aDefs.isEmpty ())
        aDefs = null;
    }
    if (aDefs == null)
      throw new XPathException ("XTDE1260", "There is no key named " + aName.getEQName ());
    // Building the index would read the whole document, of which a streamed
    // one holds only a part (go-xslt raises the same run-time error)
    if (aRoot instanceof final XdmDocumentNode aDoc && aDoc.isStreamed ())
      throw new XPathException ("XTSE3430",
                                "The key " +
                                            aName.getEQName () +
                                            " cannot be used over a document that is read as a stream");
    final KeyIndexId aId = new KeyIndexId (aName, aRoot, aUnit);
    KeyIndex aIndex = m_aKeyIndexes.get (aId);
    if (aIndex == null)
    {
      if (!m_aKeysInProgress.add (aName))
        throw new XPathException ("XTDE0640", "The definition of the key " + aName.getEQName () + " depends on itself");
      try
      {
        aIndex = _buildKeyIndex (aDefs, aRoot, aCtx);
      }
      finally
      {
        m_aKeysInProgress.remove (aName);
      }
      m_aKeyIndexes.put (aId, aIndex);
    }
    final String sCollation = aDefs.getFirst ().getCollation ();
    final ICollation aCollation = CollationRegistry.CODEPOINT_URI.equals (sCollation) ? null
                                                                                      : CollationRegistry.getCollationOrThrow (sCollation);
    return new KeyLookup (aName,
                          aRoot,
                          aCallerSC,
                          aIndex,
                          aCollation,
                          aDefs.getFirst ().isComposite (),
                          _isBackwardsCompatibleKey (aDefs));
  }

  /**
   * @return The nodes of a key lookup that are the top node or below it (the third argument of
   *         <code>key()</code>); the nodes themselves if the top node is the root of the tree.
   */
  @NonNull
  private static XdmSequence _getWithinTop (@NonNull final XdmSequence aNodes,
                                            @NonNull final IXdmNode aTop,
                                            @NonNull final IXdmNode aRoot)
  {
    if (aTop == aRoot)
      return aNodes;
    final XdmSequence.Builder aFiltered = new XdmSequence.Builder ();
    for (final IXdmItem aItem : aNodes)
      for (IXdmNode aCur = (IXdmNode) aItem; aCur != null; aCur = aCur.getParent ())
        if (aCur == aTop)
        {
          aFiltered.add (aItem);
          break;
        }
    return aFiltered.build ();
  }

  /**
   * fn:key (XSLT 3.0 section 20.2.2). In a multi-package stylesheet only the xsl:key declarations
   * of the package of the calling expression are used. The index is built on first use per key
   * name, tree root and package, and cached for the run. Values are atomised; with a non-composite
   * key each value is looked up separately (NaN finds nothing; in backwards compatible mode,
   * section 20.2.2, as its string value), with a composite key the whole sequence is one lookup
   * key. The result is restricted to <code>aTop</code> and its descendants when it is not the root.
   *
   * @param aCtx
   *        Context.
   * @param aName
   *        Key name.
   * @param aValues
   *        Searched values (atomized).
   * @param aTop
   *        The node whose tree is searched; only its descendants-or-self are returned.
   * @return Matching nodes in document order.
   * @throws XPathException
   *         XTDE1260 if there is no such key (in the calling package), XTSE3430 if the tree is a
   *         streamed document, XTDE0640 if building the index of a key needs the same key again
   */
  @NonNull
  public XdmSequence findKeyNodes (@NonNull final XsltContext aCtx,
                                   @NonNull final XdmQName aName,
                                   @NonNull final XdmSequence aValues,
                                   @NonNull final IXdmNode aTop)
  {
    final IXdmNode aRoot = aTop.getRoot ();
    // Only a multi-package stylesheet selects the declarations by the package of the caller
    final StaticContext aCallerSC = m_aSheet.isMultiPackage () ? aCtx.getDynamicContext ().getStaticContext () : null;
    // Optimisation: a call with the name and tree of one of the last two lookups (Muenchian
    // grouping calls one key over one tree per node) takes its index and settings without the
    // lookups of the declarations, the index and the collation
    KeyLookup aLookup = _getRecentKeyLookup (aName, aRoot, aCallerSC);
    if (aLookup == null)
    {
      aLookup = _lookupKey (aCtx, aName, aRoot, aCallerSC);
      m_aRecentKeyLookup1 = m_aRecentKeyLookup0;
      m_aRecentKeyLookup0 = aLookup;
    }
    final KeyIndex aIndex = aLookup.index ();
    final ICollation aCollation = aLookup.collation ();
    XdmSequence ret;
    if (!aLookup.composite () &&
        aValues.size () == 1 &&
        aValues.get (0) instanceof final IXdmNode aValueNode &&
        _isUntyped (aValueNode))
    {
      // Optimisation: an untyped node atomises to one string-like value, its string value, whose
      // lookup key is the string (or its collation key), also in backwards compatible mode; no
      // atomised sequence and no atomic value per call
      final String sValue = aValueNode.getStringValue ();
      ret = aIndex.find (aCollation == null ? sValue : aCollation.getCollationKey (sValue));
      return ret == null ? XdmSequence.EMPTY : _getWithinTop (ret, aTop, aRoot);
    }
    final XdmSequence aAtoms = Atomizer.atomize (aValues);
    if (aLookup.composite ())
    {
      final ICommonsList <Object> aKey = new CommonsArrayList <> ();
      boolean bNumeric = false;
      for (final IXdmItem aAtom : aAtoms)
      {
        final XdmAtomic aValue = (XdmAtomic) aAtom;
        if (aValue.isNumeric ())
          bNumeric = true;
        aKey.add (_getTupleKeyValue (aValue, aCollation));
      }
      ret = bNumeric ? aIndex.findNumericTuple (aKey, aAtoms, m_aRootDyn) : aIndex.findTuple (aKey);
    }
    else
    {
      final boolean bAsStrings = aLookup.asStrings ();
      if (aAtoms.size () == 1)
      {
        // Optimisation: the sequence of one value is returned as kept in the index, without a
        // copy and a sort per call (key('k', @a)[1] per node of a group was quadratic)
        ret = aIndex.find (_getKeyValue (aAtoms.get (0), aCollation, bAsStrings));
      }
      else
      {
        final XdmSequence.Builder aResult = new XdmSequence.Builder ();
        for (final IXdmItem aAtom : aAtoms)
        {
          final XdmSequence aNodes = aIndex.find (_getKeyValue (aAtom, aCollation, bAsStrings));
          if (aNodes != null)
            for (final IXdmItem aNode : aNodes)
              aResult.add (aNode);
        }
        ret = NodeSorter.sortAndDeduplicate (aResult.build ());
      }
    }
    if (ret == null)
      return XdmSequence.EMPTY;
    return _getWithinTop (ret, aTop, aRoot);
  }

  /**
   * Make <code>fn:doc</code> and <code>document()</code> return the source document itself for its
   * document URI, instead of reading it a second time as another tree.
   *
   * @param aNode
   *        The global context item. Only a document node with a document URI is registered.
   */
  public void registerSourceDocument (@NonNull final IXdmNode aNode)
  {
    final String sDocUri = aNode.getDocumentUri ();
    if (aNode.isDocument () && sDocUri != null && !sDocUri.isEmpty ())
      m_aRootDyn.getRunCache ().putIfAbsent ("fn:doc#" + sDocUri, aNode);
  }

  /**
   * Get the resolver of the documents and collections of a library package with its own available
   * documents: the resolver of the request, with the whitespace stripping of the package. Created
   * once per run and package.
   *
   * @param aScope
   *        The available documents of the package. May not be <code>null</code>.
   * @return The resolver, never <code>null</code>.
   */
  @NonNull
  public IResourceResolver getDocumentResolver (@NonNull final DocumentScope aScope)
  {
    if (m_aScopeResolvers == null)
      m_aScopeResolvers = new CommonsHashMap <> ();
    return m_aScopeResolvers.computeIfAbsent (aScope,
                                              k -> new StrippingResolver (m_aRequest.getResolver (), k.spaceRules ()));
  }

  /**
   * Check the syntax of a scheme-based XPointer (XPointer Framework section 3.3): one or more parts
   * <code>SchemeName(SchemeData)</code>, separated by optional whitespace, with balanced
   * parentheses in the data and <code>^</code> escaping <code>(</code>, <code>)</code> and
   * <code>^</code>.
   *
   * @param s
   *        The fragment identifier.
   * @return <code>true</code> if it is a scheme-based pointer.
   */
  private static boolean _isSchemeBasedPointer (@NonNull final String s)
  {
    final int nLen = s.length ();
    int i = 0;
    int nParts = 0;
    while (true)
    {
      while (i < nLen && XmlWhitespace.isXmlWhitespace (s.charAt (i)))
        ++i;
      if (i == nLen)
        return nParts > 0;
      final int nOpen = s.indexOf ('(', i);
      if (nOpen < 0)
        return false;
      if (!XmlNames.isQName (s.substring (i, nOpen)))
        return false;
      int nDepth = 1;
      i = nOpen + 1;
      while (i < nLen && nDepth > 0)
      {
        final char c = s.charAt (i);
        if (c == '^')
        {
          if (i + 1 >= nLen || "()^".indexOf (s.charAt (i + 1)) < 0)
            return false;
          ++i;
        }
        else
          if (c == '(')
            ++nDepth;
          else
            if (c == ')')
              --nDepth;
        ++i;
      }
      if (nDepth > 0)
        return false;
      ++nParts;
    }
  }

  /**
   * Load a document for document() (cached per run together with fn:doc, whitespace stripped).
   *
   * @param aCtx
   *        Context.
   * @param aUri
   *        The URI, possibly with a fragment identifier, with the reference as written and its base
   *        URI.
   * @param aScope
   *        The available documents of the library package that reads the document,
   *        <code>null</code> for those of the top-level package.
   * @return The document (or the element identified by the fragment), or <code>null</code> if the
   *         fragment identifies nothing.
   * @throws XPathException
   *         FODC0002 if the document cannot be retrieved
   */
  @Nullable
  public IXdmNode getDocument (@NonNull final XsltContext aCtx,
                               @NonNull final ResourceUri aUri,
                               @Nullable final DocumentScope aScope)
  {
    final String sUri = aUri.absoluteUri ();
    String sDocUri = sUri;
    String sFragment = null;
    final int nHash = sUri.indexOf ('#');
    if (nHash >= 0)
    {
      sDocUri = sUri.substring (0, nHash);
      sFragment = sUri.substring (nHash + 1);
      // XSLT 3.0 section 20.1: a fragment identifier of an XML resource is an XPointer (RFC 7303
      // section 5), a shorthand pointer (an NCName) or scheme-based; anything else is XTDE1160
      // (go-xslt e366e1a, W3C case error-1160a)
      if (!sFragment.isEmpty () && !XmlNames.isNCName (sFragment) && !_isSchemeBasedPointer (sFragment))
        throw new XPathException ("XTDE1160",
                                  "The fragment identifier '" +
                                              sFragment +
                                              "' is not a valid XPointer for an XML resource");
    }
    IXdmNode aDoc;
    // The same key as fn:doc, of the same package
    final String sKey = aScope == null ? "fn:doc#" + sDocUri : "fn:doc#" + aScope.cacheScope () + sDocUri;
    final ICommonsMap <String, Object> aCache = m_aRootDyn.getRunCache ();
    if (aCache.get (sKey) instanceof final IXdmNode aCached)
      aDoc = aCached;
    else
    {
      // document('') and the URI of a stylesheet module give the module
      aDoc = sDocUri.isEmpty () ? m_aSheet.getPrincipalModule ().getSourceDocument () : null;
      for (final XslModule aModule : m_aSheet.modules ())
        if (sDocUri.equals (aModule.getUri ()))
        {
          aDoc = aModule.getSourceDocument ();
          break;
        }
      if (aDoc != null)
        aDoc = StrippingResolver.strip (aDoc, aScope == null ? m_aSheet.getSpaceRules () : aScope.spaceRules ());
      else
      {
        final int nHrefHash = aUri.href ().indexOf ('#');
        final String sHref = nHrefHash >= 0 ? aUri.href ().substring (0, nHrefHash) : aUri.href ();
        final IResourceResolver aResolver = aScope == null ? m_aRootDyn.getResourceResolver ()
                                                           : getDocumentResolver (aScope);
        aDoc = aResolver.resolveDocument (ResourceUri.of (sDocUri, sHref, aUri.baseUri ()));
        if (aDoc == null)
          throw new XPathException ("FODC0002", "The document '" + sDocUri + "' cannot be retrieved");
      }
      aCache.put (sKey, aDoc);
    }
    if (sFragment == null || sFragment.isEmpty ())
      return aDoc;
    final ArrayDeque <IXdmNode> aStack = new ArrayDeque <> ();
    aStack.push (aDoc);
    while (!aStack.isEmpty ())
    {
      final IXdmNode aCur = aStack.pop ();
      if (aCur.isElement ())
      {
        final IXdmNode aXmlId = aCur.getAttribute (XdmConstants.NS_XML, "id");
        if (aXmlId != null && sFragment.equals (aXmlId.getValue ().trim ()))
          return aCur;
        for (int i = 0; i < aCur.getAttributeCount (); ++i)
        {
          final IXdmNode aAttr = aCur.getAttributeAtIndex (i);
          if (aAttr.getIDKind () != EIDKind.NONE && sFragment.equals (aAttr.getValue ().trim ()))
            return aCur;
        }
      }
      for (int i = aCur.getChildCount () - 1; i >= 0; --i)
        aStack.push (aCur.getChildAtIndex (i));
    }
    return null;
  }

  /**
   * Load a document for document() with the available documents of the top-level package: see
   * {@link #getDocument(XsltContext, ResourceUri, DocumentScope)}.
   *
   * @param aCtx
   *        Context.
   * @param aUri
   *        The URI, possibly with a fragment identifier.
   * @return The document (or the element identified by the fragment), or <code>null</code> if the
   *         fragment identifies nothing.
   * @throws XPathException
   *         FODC0002 if the document cannot be retrieved
   */
  @Nullable
  public IXdmNode getDocument (@NonNull final XsltContext aCtx, @NonNull final ResourceUri aUri)
  {
    return getDocument (aCtx, aUri, null);
  }

  /**
   * Open a document for streamed processing with the resolver of the request, applying
   * xsl:strip-space while it is read.
   *
   * @param aUri
   *        The URI of the document.
   * @param aScope
   *        The available documents of the library package that reads the document,
   *        <code>null</code> for those of the top-level package: whose xsl:strip-space applies.
   * @return The open reader, or <code>null</code> if the document is to be read in full (no
   *         resolver that streams it, a fragment identifier, or a document the reader does not
   *         stream).
   * @throws XPathException
   *         FODC0002 if the document cannot be read
   */
  @Nullable
  public XdmStreamReader openStreamedDocument (@NonNull final ResourceUri aUri, @Nullable final DocumentScope aScope)
  {
    final String sAbsoluteUri = aUri.absoluteUri ();
    final IResourceResolver aResolver = m_aRequest.getResolver ();
    if (aResolver == null || sAbsoluteUri.indexOf ('#') >= 0)
      return null;
    final SpaceRules aRules = aScope == null ? m_aSheet.getSpaceRules () : aScope.spaceRules ();
    try
    {
      return aResolver.openDocumentStream (aUri, aRules.isNoStripping () ? null : aRules::isStripped);
    }
    catch (final XdmStreamUnsupportedException ex)
    {
      return null;
    }
    catch (final XdmParseException ex)
    {
      throw new XPathException ("FODC0002",
                                "The document '" + sAbsoluteUri + "' cannot be retrieved: " + ex.getMessage ());
    }
  }

  /**
   * Open a document for streamed processing with the available documents of the top-level package:
   * see {@link #openStreamedDocument(ResourceUri, DocumentScope)}.
   *
   * @param aUri
   *        The URI of the document.
   * @return The open reader, or <code>null</code> if the document is to be read in full.
   * @throws XPathException
   *         FODC0002 if the document cannot be read
   */
  @Nullable
  public XdmStreamReader openStreamedDocument (@NonNull final ResourceUri aUri)
  {
    return openStreamedDocument (aUri, null);
  }

  /**
   * Record the message of an xsl:message or a failed xsl:assert and pass it to the message listener
   * of the request, if there is one, right away.
   *
   * @param eKind
   *        {@link EXsltMessageKind#MESSAGE} or {@link EXsltMessageKind#ASSERTION}.
   * @param sText
   *        The text of the message.
   * @param aContent
   *        The content of the message.
   * @param aErrorCode
   *        The code of the error the message ends the transformation with, or <code>null</code> if
   *        it does not terminate.
   * @param aNode
   *        The instruction, for its location. May be <code>null</code>.
   */
  public void addMessage (@NonNull final EXsltMessageKind eKind,
                          @NonNull final String sText,
                          @NonNull final XdmSequence aContent,
                          @Nullable final XdmQName aErrorCode,
                          @Nullable final AbstractXslNode aNode)
  {
    final XsltMessage aMessage = new XsltMessage (eKind,
                                                  sText,
                                                  aContent,
                                                  aErrorCode != null,
                                                  aErrorCode,
                                                  aNode != null ? aNode.getModule ().getUri () : null,
                                                  aNode != null ? aNode.getLine () : 0,
                                                  aNode != null ? aNode.getColumn () : 0);
    m_aMessages.add (aMessage);
    final IXsltMessageListener aListener = m_aRequest.getMessageListener ();
    if (aListener != null)
      aListener.onMessage (aMessage);
  }

  /**
   * Check whether the request has a message listener.
   *
   * @return <code>true</code> if the request has a message listener, so that warnings are worth
   *         computing.
   */
  public boolean hasMessageListener ()
  {
    return m_aRequest.getMessageListener () != null;
  }

  /**
   * Pass a processor warning to the message listener of the request; without a listener nothing
   * happens. Warnings are not recorded.
   *
   * @param aNode
   *        The stylesheet node the warning is about, for its location. May be <code>null</code>.
   * @param sText
   *        The text of the warning.
   */
  public void addWarning (@Nullable final AbstractXslNode aNode, @NonNull final String sText)
  {
    final IXsltMessageListener aListener = m_aRequest.getMessageListener ();
    if (aListener != null)
      aListener.onWarning (new XsltMessage (EXsltMessageKind.WARNING,
                                            sText,
                                            XdmSequence.EMPTY,
                                            false,
                                            null,
                                            aNode != null ? aNode.getModule ().getUri () : null,
                                            aNode != null ? aNode.getLine () : 0,
                                            aNode != null ? aNode.getColumn () : 0));
  }

  /**
   * Get the recorded messages.
   *
   * @return A copy of the messages recorded so far, in the order they were produced.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <XsltMessage> getMessages ()
  {
    return m_aMessages.getClone ();
  }

  /**
   * Get the texts of the recorded messages.
   *
   * @return The texts of the messages recorded so far, in the order they were produced.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <String> getMessageTexts ()
  {
    return m_aMessages.getAllMapped (XsltMessage::text);
  }

  /**
   * Record a secondary result.
   *
   * @param aResult
   *        A secondary result (xsl:result-document).
   */
  public void addSecondaryResult (final XsltTransformResult.@NonNull SecondaryResult aResult)
  {
    m_aSecondaryResults.add (aResult);
  }

  /**
   * Get the secondary results (xsl:result-document) recorded so far.
   *
   * @return The list of secondary results itself, not a copy. Never <code>null</code>.
   */
  @NonNull
  public ICommonsList <XsltTransformResult.SecondaryResult> getSecondaryResults ()
  {
    return m_aSecondaryResults;
  }

  /**
   * Get a context in temporary output state.
   *
   * @param aCtx
   *        A context.
   * @return The context in temporary output state (XSLT 3.0 section 25.2): there is no current
   *         output URI and xsl:result-document is not allowed.
   */
  @NonNull
  public static XsltContext withTemporaryOutputState (@NonNull final XsltContext aCtx)
  {
    return aCtx.get (CURRENT_OUTPUT_URI) == null ? aCtx : aCtx.with (CURRENT_OUTPUT_URI, null);
  }

  /**
   * Check whether a context is in temporary output state.
   *
   * @param aCtx
   *        A context.
   * @return <code>true</code> if the context is in temporary output state (in a variable, function,
   *         key, sort key, pattern, ...).
   */
  public static boolean isTemporaryOutputState (@NonNull final XsltContext aCtx)
  {
    return aCtx.get (CURRENT_OUTPUT_URI) == null;
  }

  /**
   * Set the output the principal result is written to.
   *
   * @param aOut
   *        The output the principal result is written to.
   */
  public void setPrincipalOutput (@Nullable final IXsltOutput aOut)
  {
    m_aPrincipalOutput = aOut;
  }

  /**
   * Get the output of the principal result.
   *
   * @return The output of the principal result, or <code>null</code>.
   */
  @Nullable
  public IXsltOutput getPrincipalOutput ()
  {
    return m_aPrincipalOutput;
  }

  /**
   * Set the output definition of the principal result.
   *
   * @param aDef
   *        The output definition that replaces the unnamed one for the principal result (an
   *        xsl:result-document without href).
   */
  public void setPrincipalOutputDefinition (@Nullable final OutputDefinition aDef)
  {
    m_aPrincipalOutputDefinition = aDef;
  }

  /**
   * Get the replacement output definition of the principal result.
   *
   * @return The replacement output definition of the principal result, or <code>null</code>.
   */
  @Nullable
  public OutputDefinition getPrincipalOutputDefinition ()
  {
    return m_aPrincipalOutputDefinition;
  }

  /**
   * Mark the principal result as complete (written by an xsl:result-document without href):
   * anything written to it afterwards is XTDE1490.
   *
   * @param nSize
   *        The number of items in the principal output at that point.
   */
  public void sealPrincipalOutput (final int nSize)
  {
    m_nPrincipalSealedSize = nSize;
  }

  /**
   * Get the size at which the principal output was sealed.
   *
   * @return The size at which the principal output was sealed, or -1.
   */
  public int getPrincipalSealedSize ()
  {
    return m_nPrincipalSealedSize;
  }

  /**
   * Get the stylesheet element of the principal module.
   *
   * @return The stylesheet element of the principal module, or <code>null</code>.
   */
  @Nullable
  public XslElement getPrincipalRoot ()
  {
    return m_aSheet.getPrincipalModule ().getRoot ();
  }
}
