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
package com.helger.phoxtrot.xsd;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmDateTimeValue;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xsd.XsdValidationRun.ChildModel;

/**
 * Evaluation of identity constraints on an instance (the run-time half of
 * go-xslt <code>identity.go</code>: key tables, tuples, keyref checks). The
 * compile-time half (parsing, the restricted XPath grammar, keyref
 * cross-checks) is part of the loader ({@link XsdIdentityCompiler}).
 *
 * @author Philip Helger
 */
@Immutable
final class XsdIdentityValidator
{
  private static final String TUPLE_SEP = "\u0000";
  // Starts every item key of a list key that does not have exactly one item;
  // no XML character
  private static final String LIST_SEP = "\u0001";
  private static final int MAX_DEPTH = 64;
  // The key prefix of each primitive type ("STRING:"), by ordinal, so that it is
  // not concatenated again for every field value
  private static final String [] PRIM_PREFIXES = new String [EAtomicType.values ().length];

  static
  {
    for (final EAtomicType e : EAtomicType.values ())
      PRIM_PREFIXES[e.ordinal ()] = e.name () + ":";
  }

  @PresentForCodeCoverage
  private static final XsdIdentityValidator INSTANCE = new XsdIdentityValidator ();

  private XsdIdentityValidator ()
  {}

  /**
   * The set of key tuples gathered for one key/unique constraint at one scope
   * element (go-xslt <code>keyTable</code>).
   */
  @NotThreadSafe
  static final class KeyTable
  {
    private final ICommonsSet <String> m_aTuples = new CommonsHashSet <> ();

    /**
     * @param sTuple
     *        A serialised key tuple.
     * @return <code>true</code> if the table holds the tuple.
     */
    boolean contains (@NonNull final String sTuple)
    {
      return m_aTuples.contains (sTuple);
    }

    /**
     * @param sTuple
     *        A serialised key tuple.
     * @return <code>true</code> if it was added, <code>false</code> if the
     *         table already held it (a duplicate key).
     */
    boolean add (@NonNull final String sTuple)
    {
      return m_aTuples.add (sTuple);
    }

    /** @return The tuples of the table, not to be changed. */
    @NonNull
    Iterable <String> tuples ()
    {
      return m_aTuples;
    }
  }

  /**
   * go-xslt <code>evalNodes</code>: the nodes a selector or field selects from
   * a context node, in document order. A path parsed at compile time is
   * walked directly on the tree; otherwise the compiled XPath is evaluated.
   *
   * @throws XsdUnsupportedException
   *         if the XPath engine cannot evaluate the expression
   */
  @NonNull
  private static ICommonsList <IXdmNode> _evalNodes (@NonNull final CompiledXPath aXPath,
                                                    @Nullable final XsdIdentityPath aPath,
                                                    @NonNull final IXdmNode aContext)
  {
    if (aPath != null)
      return aPath.evaluate (aContext);
    final XdmSequence aSeq;
    try
    {
      final DynamicContext aCtx = aXPath.createDynamicContext ().withFocus (aContext, 1, 1);
      aSeq = aXPath.evaluate (aCtx);
    }
    catch (final XPathException ex)
    {
      throw new XsdUnsupportedException ("identity-constraint XPath " +
                                         XsdLexHelper.quote (aXPath.getSource ()) +
                                         " cannot be evaluated: " +
                                         ex.getMessage (),
                                         ex);
    }
    final ICommonsList <IXdmNode> ret = new CommonsArrayList <> ();
    for (final IXdmItem aItem : aSeq)
      if (aItem instanceof final IXdmNode aNode)
        ret.add (aNode);
    return ret;
  }

  /**
   * An attribute that a field selects although the instance does not have it:
   * the element and the attribute use whose default or fixed value supplies
   * it.
   */
  @Immutable
  private record DefaultedAttribute (@NonNull IXdmNode owner, @NonNull XsdAttributeUse use)
  {}

  /**
   * go-xslt <code>defaultedAttrs</code>: the absent attributes with a default
   * or fixed value that a field selects. The post-schema-validation infoset
   * has them (XSD 1.1 section 3.11.4, its Note: the attributes supplied by
   * default are part of it), so they count for every kind of constraint like
   * present ones, from every alternative of the field that ends in an
   * attribute step. A field the parsed path subset does not cover is
   * evaluated by the XPath engine and gets none.
   *
   * @param aRun
   *        The validation run.
   * @param aPath
   *        The parsed field; may be <code>null</code>.
   * @param aTarget
   *        The target node the field is evaluated from.
   * @return The defaulted attributes, each element and use once. Never
   *         <code>null</code>.
   */
  @NonNull
  private static ICommonsList <DefaultedAttribute> _absentAttrDefaults (@NonNull final XsdValidationRun aRun,
                                                                        @Nullable final XsdIdentityPath aPath,
                                                                        @NonNull final IXdmNode aTarget)
  {
    final ICommonsList <DefaultedAttribute> ret = new CommonsArrayList <> ();
    if (aPath == null)
      return ret;
    for (final XsdIdentityPath.AttributeOwner aOwner : aPath.getAttributeOwners (aTarget))
    {
      final IXdmNode aElement = aOwner.getElement ();
      if (!(aRun.elementTypeOf (aElement) instanceof final XsdComplexType aCT) || !aRun.isICNodeVisible (aElement))
        continue;
      for (final XsdAttributeUse aUse : aRun.getSchema ().effectiveAttrs (aCT).uses ())
      {
        if (aUse.m_bProhibited || !(aUse.m_bHasDefault || aUse.m_bHasFixed))
          continue;
        final XsdName aName = aUse.m_aDecl.m_aName;
        if (!aOwner.matchesName (aName) || aElement.getAttribute (aName.space (), aName.local ()) != null)
          continue;
        boolean bSeen = false;
        for (final DefaultedAttribute aPrev : ret)
          if (aPrev.owner () == aElement && aPrev.use () == aUse)
            bSeen = true;
        if (!bSeen)
          ret.add (new DefaultedAttribute (aElement, aUse));
      }
    }
    return ret;
  }

  /**
   * go-xslt <code>fieldTypeOK</code>: enforce cvc-identity-constraint.3: a
   * field must select a node with a simple type - a simple-typed element, an
   * element whose complex type has simple content, or a declared attribute. An
   * untyped (anyType) element, an element-only/mixed complex type, or an
   * attribute known only through a skip wildcard has no key value.
   */
  private static void _fieldTypeOK (@NonNull final XsdValidationRun aRun, @NonNull final IXdmNode aNode)
  {
    final IXdmNode aOwner = aNode.isAttribute () ? aNode.getParent () : aNode;
    if (aOwner == null || !aOwner.isElement ())
      return;
    final IXsdType aType = aRun.elementTypeOf (aOwner);
    if (aNode.isAttribute ())
    {
      if (!(aType instanceof final XsdComplexType aCT))
        return; // conservative: owner's type unknown or simple
      final XsdName aName = XsdInstanceValidator.nameOf (aNode);
      for (final XsdAttributeUse aUse : aRun.getSchema ().effectiveAttrs (aCT).uses ())
        if (aUse.m_aDecl.m_aName.equals (aName))
          return; // declared attribute - always simple-typed
      if (aRun.getSchema ().m_aAttributes.containsKey (aName))
        return; // matched via a wildcard, assessed against its global decl
      if (XsdConstants.NS_XSI.equals (aName.space ()) || XsdConstants.NS_XML.equals (aName.space ()))
        return;
      throw XsdCompiler.invalid ("cvc-identity-constraint.3",
                                 "field selects attribute " + aName + ", which has no declaration");
    }
    if (aType instanceof final XsdComplexType aCT && XsdComponentParser.simpleContentType (aCT) == null)
      throw XsdCompiler.invalid ("cvc-identity-constraint.3",
                                 "field selects element " +
                                                              XsdInstanceValidator.nameOf (aOwner) +
                                                              ", whose type has no simple content");
  }

  /**
   * go-xslt <code>declaredTypeOf</code>: the simple type an identity-constraint
   * field's value is validated against. Key comparison happens in the type's
   * value space, so the type has to be known even when the instance carries no
   * xsi:type: a field on two xs:decimal elements must see "1.0" and "1.00" as
   * the same key. The type is found by walking from the document element down
   * to the node (identity constraints are evaluated at a scope element before
   * its subtree has been walked, so nothing is recorded yet).
   */
  @Nullable
  private static XsdSimpleType _declaredTypeOf (@NonNull final XsdValidationRun aRun, @NonNull final IXdmNode aNode)
  {
    final IXdmNode aOwner = aNode.isAttribute () ? aNode.getParent () : aNode;
    if (aOwner == null || !aOwner.isElement ())
      return null;
    final IXsdType aType = aRun.elementTypeOf (aOwner);
    if (aType == null)
      return null;
    if (aNode.isAttribute ())
    {
      if (!(aType instanceof final XsdComplexType aCT))
        return null;
      final XsdName aName = XsdInstanceValidator.nameOf (aNode);
      final XsdEffectiveAttributes aAttrs = aRun.getSchema ().effectiveAttrs (aCT);
      for (final XsdAttributeUse aUse : aAttrs.uses ())
        if (aUse.m_aDecl.m_aName.equals (aName))
          return aUse.m_aDecl.m_aType;
      // An attribute taken by a strict or lax wildcard is assessed against its
      // global declaration, so its key value is a value of that type (XSD 1.1
      // section 3.11.4): 1 and 01 of an xs:int are one key
      final XsdWildcard aWC = aAttrs.wildcard ();
      final XsdAttributeDecl aGlobal = aRun.getSchema ().m_aAttributes.get (aName);
      if (aGlobal != null &&
          aWC != null &&
          !XsdWildcard.PROCESS_SKIP.equals (aWC.m_sProcess) &&
          aWC.matches (aName))
        return aGlobal.m_aType;
      return null;
    }
    return XsdComponentParser.simpleContentType (aType);
  }

  /**
   * @param ePrim
   *        A primitive type.
   * @return <code>true</code> for the date/time primitives (xs:dateTime,
   *         xs:dateTimeStamp, xs:date, xs:time and the five Gregorian types),
   *         whose key identity depends on the timezone. xs:duration and its
   *         subtypes are not included.
   */
  private static boolean _isDateTimePrim (@NonNull final EAtomicType ePrim)
  {
    switch (ePrim)
    {
      case DATE_TIME:
      case DATE_TIME_STAMP:
      case DATE:
      case TIME:
      case G_YEAR:
      case G_YEAR_MONTH:
      case G_MONTH:
      case G_MONTH_DAY:
      case G_DAY:
        return true;
      default:
        return false;
    }
  }

  /**
   * go-xslt <code>canonAtomic</code>: render one atomic value in its type's
   * value space, prefixed with the type so values of different types cannot
   * collide.
   *
   * @return The key form, or <code>null</code> if the value does not cast.
   */
  @Nullable
  private static String _canonAtomic (@NonNull final XsdSimpleType aType,
                                      @NonNull final IXdmNode aNode,
                                      @NonNull final String sRaw)
  {
    final EAtomicType ePrim = XsdComponentChecks.xsdPrimitiveOf (aType.resolvePrim ());
    final String sPrefix = PRIM_PREFIXES[ePrim.ordinal ()];
    // Fast path: a cast to xs:string gives the value unchanged (its whiteSpace
    // processing was applied by the caller)
    if (ePrim == EAtomicType.STRING)
      return sPrefix + sRaw;
    if (ePrim == EAtomicType.QNAME || ePrim == EAtomicType.NOTATION)
    {
      // QName values are equal when their namespace and local part match; the
      // prefix carries no identity of its own
      final IXdmNode aScope = aNode.isAttribute () && aNode.getParent () != null ? aNode.getParent () : aNode;
      return sPrefix + XsdNodes.resolveQName (aScope, sRaw);
    }
    String sValue = sRaw;
    if (ePrim == EAtomicType.TIME)
    {
      // Section 3.3.8: the time value space maps 24:00:00 to 00:00:00 of the
      // same (arbitrary) reference date - normalise before casting so the
      // dummy date does not roll over
      final String sTrimmed = sValue.strip ();
      if (sTrimmed.startsWith ("24:"))
        sValue = "00:" + sTrimmed.substring (3);
    }
    final XdmAtomic aAtomic = XsdValueCompare.castOrNull (sValue, ePrim);
    if (aAtomic == null)
      return null;
    if (_isDateTimePrim (ePrim))
    {
      // Key identity is on the timeline for timezoned values (02:00:00-05:00
      // equals 07:00:00Z); values without a timezone live in their own
      // partition and never collide with timezoned ones
      if (aAtomic.getValue () instanceof final XdmDateTimeValue aDT && aDT.hasTimezone ())
        return sPrefix + "Z:" + aDT.getEpochSeconds (0).stripTrailingZeros ().toPlainString ();
      return sPrefix + "-:" + aAtomic.getLexical ();
    }
    // The two zeros of xs:float and xs:double are equal (Datatypes 1.1
    // section 3.3.5; identical in 1.0)
    if ((ePrim == EAtomicType.DOUBLE || ePrim == EAtomicType.FLOAT) && aAtomic.getAsDouble () == 0)
      return sPrefix + "0";
    return sPrefix + aAtomic.getLexical ();
  }

  /**
   * go-xslt <code>nodeStringValue</code>.
   */
  @NonNull
  private static String _nodeStringValue (@NonNull final IXdmNode aNode)
  {
    return aNode.isAttribute () ? aNode.getValue () : aNode.getStringValue ();
  }

  /**
   * go-xslt <code>fieldKeyValue</code>: the comparison key for one
   * identity-constraint field value. Values are compared in their type's value
   * space (Datatypes 1.1 section 2.2.2), so the value is canonicalised and
   * prefixed with the type: boolean "1" and decimal "1" are distinct keys, while
   * decimal "1.0" and "1.00" are the same one. A union value is the value of
   * the first member that accepts it (with that member's whiteSpace), a list
   * with one item equals that item, and a list of any other length is the keys
   * of its items, each after {@link #LIST_SEP}. Without a determinable type it
   * falls back to the collapsed lexical string.
   *
   * @param aType
   *        The simple type of the field value; may be <code>null</code>.
   * @param aScope
   *        The node whose in-scope namespaces a QName in the value is read
   *        with (for an attribute, its element).
   * @param sValue
   *        The field value as written.
   * @param eVersion
   *        The XSD version of the schema.
   * @param nDepth
   *        The nesting depth of unions and lists; beyond {@link #MAX_DEPTH}
   *        the value is taken as written.
   */
  @NonNull
  private static String _fieldKeyValueRecursive (@Nullable final XsdSimpleType aType,
                                                 @NonNull final IXdmNode aScope,
                                                 @NonNull final String sValue,
                                                 @NonNull final EXsdVersion eVersion,
                                                 final int nDepth)
  {
    if (aType == null)
      return XsdWhiteSpace.collapse (sValue);
    // The comparison value is the field's value after the type's own
    // whiteSpace processing - xs:string preserves, so "  test  " and " test "
    // are distinct keys
    final String sRaw = XsdWhiteSpace.apply (aType.effectiveWhiteSpace (), sValue);
    if (nDepth > MAX_DEPTH)
      return sRaw;
    switch (aType.m_eVariety)
    {
      case ATOMIC:
      {
        final String sCanon = _canonAtomic (aType, aScope, sRaw);
        if (sCanon != null)
          return sCanon;
        break;
      }
      case LIST:
      {
        if (aType.m_aItem == null)
          break;
        final ICommonsList <String> aItems = XsdLexHelper.xmlFields (sRaw);
        // A list of length one equals its item (Datatypes 1.1 section 2.2.2)
        if (aItems.size () == 1)
          return _fieldKeyValueRecursive (aType.m_aItem, aScope, aItems.getFirstOrNull (), eVersion, nDepth + 1);
        // The empty list is the separator alone
        if (aItems.isEmpty ())
          return LIST_SEP;
        final StringBuilder aSB = new StringBuilder ();
        for (final String sItem : aItems)
          aSB.append (LIST_SEP).append (_fieldKeyValueRecursive (aType.m_aItem, aScope, sItem, eVersion, nDepth + 1));
        return aSB.toString ();
      }
      case UNION:
      {
        // The value of a union is that of the first member that accepts it
        // (Datatypes 1.1 section 2.4.1.3), read with that member's whiteSpace
        final IXdmNode aAt = aScope.isAttribute () && aScope.getParent () != null ? aScope.getParent () : aScope;
        final XsdSimpleType aMember = XsdTypeDefinition.acceptingMember (aType, sValue, aAt, eVersion);
        if (aMember != null)
          return _fieldKeyValueRecursive (aMember, aScope, sValue, eVersion, nDepth + 1);
        break;
      }
      default:
        break;
    }
    return sRaw;
  }

  /**
   * {@link #_fieldKeyValueRecursive} from the top, with the version of the
   * run's schema.
   */
  @NonNull
  private static String _fieldKeyValue (@NonNull final XsdValidationRun aRun,
                                        @Nullable final XsdSimpleType aType,
                                        @NonNull final IXdmNode aScope,
                                        @NonNull final String sValue)
  {
    return _fieldKeyValueRecursive (aType, aScope, sValue, aRun.getSchema ().m_eVersion, 0);
  }

  /**
   * go-xslt <code>defaultedContent</code>: the key of an element field whose
   * value a default or fixed value constraint supplies. A key-sequence holds
   * the field's [schema actual value] (XSD 1.1 section 3.11.4; 1.0: the values
   * of its [schema normalized value]), and for an element with neither element
   * nor character children (white space is character children) that is not
   * nilled, that is the value constraint of its declaration (cvc-elt.5.1).
   * Unlike an absent attribute's default, this one counts for a keyref too:
   * the field did select a node.
   *
   * @return The key, or <code>null</code> if no value constraint supplies the
   *         value.
   */
  @Nullable
  private static String _defaultedContentKey (@NonNull final XsdValidationRun aRun,
                                              @NonNull final IXdmNode aNode,
                                              @Nullable final XsdSimpleType aType)
  {
    if (!aNode.isElement () ||
        aType == null ||
        XsdInstanceValidator.hasValueConstraintContent (aNode) ||
        XsdInstanceValidator.isNilled (aNode))
      return null;
    final XsdElementDecl aDecl = aRun.elementDeclOf (aNode);
    if (aDecl == null || !(aDecl.m_bHasFixed || aDecl.m_bHasDefault))
      return null;
    final String sValue = aDecl.m_bHasFixed ? aDecl.m_sFixed : aDecl.m_sDefault;
    final IXdmNode aScope = aDecl.m_aValueConstraintScope != null ? aDecl.m_aValueConstraintScope : aNode;
    return _fieldKeyValue (aRun, aType, aScope, sValue);
  }

  /**
   * go-xslt <code>fieldNilled</code>: whether a field's node is a nilled
   * element: xsi:nil is true and the governing declaration is nillable
   * (cvc-elt.3.2).
   */
  private static boolean _isFieldNilled (@NonNull final XsdValidationRun aRun, @NonNull final IXdmNode aNode)
  {
    if (!aNode.isElement () || !XsdInstanceValidator.isNilled (aNode))
      return false;
    final XsdElementDecl aDecl = aRun.elementDeclOf (aNode);
    return aDecl != null && aDecl.m_bNillable;
  }

  /**
   * go-xslt <code>allNillable</code>: whether every element particle of a name
   * below a particle is declared nillable. Walks the particle tree iteratively.
   */
  private static boolean _isAllNillable (@Nullable final XsdParticle aParticle, @NonNull final XsdName aName)
  {
    if (aParticle == null)
      return true;
    final ICommonsList <XsdParticle> aStack = new CommonsArrayList <> ();
    aStack.add (aParticle);
    while (aStack.isNotEmpty ())
    {
      final XsdParticle p = aStack.removeLast ();
      if (p.m_aTerm instanceof final XsdElementDecl aDecl)
      {
        if (aDecl.m_aName.equals (aName) && !aDecl.m_bNillable)
          return false;
      }
      else
        if (p.m_aTerm instanceof final XsdModelGroup aMG)
          aStack.addAll (aMG.m_aParticles);
    }
    return true;
  }

  /**
   * go-xslt <code>fieldOnNillable</code>: whether a key's field node is an
   * element assessed against a nillable declaration, which
   * cvc-identity-constraint.4.2.3 forbids whether or not the element is
   * nilled. Key tables are built before the subtree is validated, so the
   * declaration comes from {@link XsdValidationRun#elementDeclOf}; where it is
   * open which one governs (the particle cannot be told, a wildcard of the
   * model may admit the child), the answer is yes only if every candidate is
   * nillable: a valid document must not be rejected on a guess. The types of
   * the ancestors are those type alternatives select
   * ({@link XsdValidationRun#elementTypeOf}).
   */
  private static boolean _isFieldOnNillable (@NonNull final XsdValidationRun aRun, @NonNull final IXdmNode aNode)
  {
    if (!aNode.isElement ())
      return false;
    final XsdElementDecl aDecl = aRun.elementDeclOf (aNode);
    // Not assessed at all inside a skip wildcard
    if (aDecl == null || !aDecl.m_bNillable || !aRun.isICNodeVisible (aNode))
      return false;
    final IXdmNode aParent = aNode.getParent ();
    if (aParent == null || !aParent.isElement ())
      return true;
    if (aRun.elementTypeOf (aParent) instanceof final XsdComplexType aPT)
    {
      final XsdName aName = XsdInstanceValidator.nameOf (aNode);
      final ChildModel aModel = aRun.childModelOf (aPT);
      if (aModel.m_aDecls.containsKey (aName))
      {
        // Particles of one name need the same type, not the same {nillable}:
        // the child's position decides, unless its particle cannot be told
        if (aModel.m_aSplit != null &&
            aModel.m_aSplit.contains (aName) &&
            aRun.matchedDecl (aParent, aModel, aNode) == null &&
            !_isAllNillable (aModel.m_aParticle, aName))
          return false;
        // A wildcard of the model may be what admits this child
        if (XsdInstanceValidator.matchesAnyWildcard (aModel.m_aSkipWc, aName))
          return false;
        if (XsdInstanceValidator.matchesAnyWildcard (aModel.m_aLaxWc, aName) ||
            XsdInstanceValidator.matchesAnyWildcard (aModel.m_aStrictWc, aName))
        {
          final XsdElementDecl aGlobal = aRun.getSchema ().m_aElements.get (aName);
          if (aGlobal == null || !aGlobal.m_bNillable)
            return false;
        }
      }
    }
    return true;
  }

  /** What became of the key-sequence of a target node (go-xslt <code>tupleState</code>). */
  private enum ETupleState
  {
    /** A field gives no value, so the target is not in the qualified node set. */
    MISSING,
    /** Every field has a value. */
    COMPLETE,
    /**
     * XSD 1.0 only: every field selects a node, so the target is in the
     * qualified node set, but a selected element is nilled. See
     * {@link XsdIdentityValidator#_tupleFor}.
     */
    NILLED
  }

  /**
   * The key-sequence of a target node: its state, and the serialised tuple of
   * a complete one.
   */
  @Immutable
  private record Tuple (@NonNull ETupleState state, @Nullable String tuple)
  {
    static final Tuple MISSING = new Tuple (ETupleState.MISSING, null);
    static final Tuple NILLED = new Tuple (ETupleState.NILLED, null);
  }

  /**
   * go-xslt <code>tupleFor</code>: evaluate the fields against a target node.
   * <p>
   * A field that selects a nilled element has no value in either version, but
   * the qualified node set is defined differently (section 3.11.4): XSD 1.1
   * defines it by the length of the key-sequence, which the nilled element
   * shortens (the target is not in it: {@link ETupleState#MISSING}). XSD 1.0
   * asks only that each field selects exactly one element or attribute node
   * with a simple type, and the key-sequence is the values of their [schema
   * normalized value], which a nilled element has none of. Like go-xslt, this
   * keeps the target in the 1.0 qualified node set with a value that equals
   * nothing ({@link ETupleState#NILLED}); the text does not say how an absent
   * value compares. A unique accepts it, a key fails (cvc-identity-constraint
   * 4.2.3, its declaration is nillable), and a keyref finds no matching key
   * (4.3).
   *
   * @return The key-sequence. Never <code>null</code>.
   * @throws XsdInvalidException
   *         if a field selects more than one node or a node without a simple
   *         type, or a key field selects an element whose declaration is
   *         nillable (cvc-identity-constraint.4.2.3, only for a complete
   *         tuple)
   */
  @NonNull
  private static Tuple _tupleFor (@NonNull final XsdValidationRun aRun,
                                  @NonNull final XsdIdentityConstraint aConstraint,
                                  @NonNull final IXdmNode aTarget)
  {
    final boolean bKey = "key".equals (aConstraint.m_sKind);
    ETupleState eState = ETupleState.COMPLETE;
    // A key's first field on an element with a nillable declaration
    IXdmNode aNillable = null;
    // The tuple of a single field is its key, more keys are joined with
    // TUPLE_SEP; the builder is created for the second key only
    String sFirst = "";
    StringBuilder aSB = null;
    // Set once a field gives no value: the target is not in the qualified
    // node set, but clause 3 still holds for the remaining fields
    boolean bMissing = false;
    for (int nField = 0; nField < aConstraint.m_aFields.size (); nField++)
    {
      final XsdIdentityPath aFieldPath = aConstraint.m_aFieldPaths.get (nField);
      final ICommonsList <IXdmNode> aNodes = _evalNodes (aConstraint.m_aFields.get (nField), aFieldPath, aTarget);
      // A present attribute is the only node "@a" can select, so the absent
      // ones need no lookup then
      final ICommonsList <DefaultedAttribute> aDefaulted = aFieldPath != null &&
                                                           aFieldPath.isOwnAttribute () &&
                                                           aNodes.isNotEmpty () ? new CommonsArrayList <> ()
                                                                                : _absentAttrDefaults (aRun,
                                                                                                       aFieldPath,
                                                                                                       aTarget);
      if (aNodes.size () + aDefaulted.size () > 1)
        throw XsdCompiler.invalid ("cvc-identity-constraint.3", "field selects more than one node");
      if (aNodes.isNotEmpty ())
        _fieldTypeOK (aRun, aNodes.getFirstOrNull ());
      if (bMissing)
        continue;
      final String sKey;
      if (aNodes.isEmpty ())
      {
        if (aDefaulted.isEmpty ())
        {
          bMissing = true;
          continue;
        }
        // The supplied value takes the same key form as an explicit one, or
        // "test" and the defaulted "test" would never collide
        final DefaultedAttribute aDefault = aDefaulted.getFirstOrNull ();
        final XsdAttributeUse aUse = aDefault.use ();
        final String sValue = aUse.m_bHasDefault ? aUse.m_sDefault : aUse.m_sFixed;
        sKey = _fieldKeyValue (aRun, aUse.m_aDecl.m_aType, aDefault.owner (), sValue);
      }
      else
      {
        final IXdmNode aNode = aNodes.getFirstOrNull ();
        if (_isFieldNilled (aRun, aNode))
        {
          // The remaining fields are still evaluated: clause 3 holds for each
          // of them, and one that selects nothing decides in 1.0
          eState = ETupleState.NILLED;
          continue;
        }
        if (bKey && aNillable == null && _isFieldOnNillable (aRun, aNode))
          aNillable = aNode;
        final XsdSimpleType aType = _declaredTypeOf (aRun, aNode);
        final String sDefaulted = _defaultedContentKey (aRun, aNode, aType);
        sKey = sDefaulted != null ? sDefaulted : _fieldKeyValue (aRun, aType, aNode, _nodeStringValue (aNode));
      }
      if (nField == 0)
        sFirst = sKey;
      else
      {
        if (aSB == null)
          aSB = new StringBuilder (sFirst);
        aSB.append (TUPLE_SEP).append (sKey);
      }
    }
    if (bMissing)
      return Tuple.MISSING;
    if (eState == ETupleState.NILLED)
      return aRun.isXsd11 () ? Tuple.MISSING : Tuple.NILLED;
    // Reported only for a complete tuple: the clause is about the members of
    // the qualified node set, and a target with a field missing is none
    // (4.2.1 is what it violates)
    if (aNillable != null)
      throw XsdCompiler.invalid ("cvc-identity-constraint.4.2.3",
                                 "key " +
                                                                  aConstraint.m_aName +
                                                                  ": a field selects element " +
                                                                  XsdInstanceValidator.nameOf (aNillable) +
                                                                  ", which is declared nillable");
    return new Tuple (ETupleState.COMPLETE, aSB == null ? sFirst : aSB.toString ());
  }

  /**
   * go-xslt <code>buildKeyTable</code>: evaluate a key/unique constraint at a
   * scope element, checking uniqueness (and, for a key, that every selected
   * target has all fields, none of them an element whose declaration is
   * nillable).
   *
   * @param aRun
   *        The validation run.
   * @param aConstraint
   *        The key or unique constraint.
   * @param aScope
   *        The instance element the declaration governs.
   * @return The key table of this scope.
   * @throws XsdInvalidException
   *         if the constraint is violated
   */
  @NonNull
  static KeyTable buildKeyTable (@NonNull final XsdValidationRun aRun,
                                 @NonNull final XsdIdentityConstraint aConstraint,
                                 @NonNull final IXdmNode aScope)
  {
    final ICommonsList <IXdmNode> aTargets = aRun.icFilter (_evalNodes (aConstraint.m_aSelector,
                                                                        aConstraint.m_aSelectorPath,
                                                                        aScope));
    final KeyTable aTable = new KeyTable ();
    for (final IXdmNode aTarget : aTargets)
    {
      final Tuple aTuple = _tupleFor (aRun, aConstraint, aTarget);
      if (aTuple.state () != ETupleState.COMPLETE)
      {
        if ("key".equals (aConstraint.m_sKind))
        {
          if (aTuple.state () == ETupleState.NILLED)
            throw XsdCompiler.invalid ("cvc-identity-constraint.4.2.3",
                                       "key " + aConstraint.m_aName + ": a field selects a nilled element");
          throw XsdCompiler.invalid ("cvc-identity-constraint.4.2.1",
                                     "key " + aConstraint.m_aName + ": a field is missing or nilled");
        }
        continue; // unique: a tuple without all its values equals no other
      }
      if (!aTable.add (aTuple.tuple ()))
        throw XsdCompiler.invalid ("cvc-identity-constraint.4.1",
                                   "duplicate key/unique value for " + aConstraint.m_aName);
    }
    return aTable;
  }

  /**
   * Whether the node table of a keyref's scope element has an entry for a
   * key-sequence that its own table of the referenced constraint does not
   * hold, from the tables of the scope elements below it (XSD 1.1 section
   * 3.11.5, the same in 1.0). The table of an element holds its own entries
   * and those of the tables of its children whose key-sequence no other child
   * and no own entry has: an entry of a child conflicts with that of another
   * child, and only an own entry survives a conflict. So an element has an
   * entry if its own table holds the key-sequence or exactly one child has
   * one. Decided bottom-up over the elements between the scope elements and
   * the keyref's scope element, deepest first, iteratively.
   *
   * @param aScope
   *        The keyref's scope element.
   * @param aHosts
   *        The scope elements below it whose own table holds the
   *        key-sequence, each once.
   * @return <code>true</code> if the node table of the scope element has an
   *         entry for it.
   */
  private static boolean _isHandedUp (@NonNull final IXdmNode aScope, @NonNull final ICommonsList <IXdmNode> aHosts)
  {
    // One table with the key-sequence: nothing it could conflict with
    if (aHosts.size () == 1)
      return true;
    final ICommonsSet <IXdmNode> aOwn = new CommonsHashSet <> (aHosts);
    // The elements on the paths from the hosts up to the scope element (which
    // is left out), with their depth below it
    final ICommonsMap <IXdmNode, Integer> aDepths = new CommonsHashMap <> ();
    for (final IXdmNode aHost : aHosts)
    {
      int nLength = 0;
      for (IXdmNode aCur = aHost; aCur != null && aCur != aScope; aCur = aCur.getParent ())
        nLength++;
      int nDepth = nLength;
      for (IXdmNode aCur = aHost; aCur != null && aCur != aScope && !aDepths.containsKey (aCur); aCur = aCur.getParent ())
        aDepths.put (aCur, Integer.valueOf (nDepth--));
    }
    final ICommonsList <IXdmNode> aNodes = new CommonsArrayList <> (aDepths.keySet ());
    aNodes.sort ( (a, b) -> Integer.compare (aDepths.get (b).intValue (), aDepths.get (a).intValue ()));
    // The number of children with an entry, per element
    final ICommonsMap <IXdmNode, int []> aCounts = new CommonsHashMap <> ();
    int nScopeCount = 0;
    for (final IXdmNode aNode : aNodes)
    {
      final int [] aCount = aCounts.get (aNode);
      if (aOwn.contains (aNode) || (aCount != null && aCount[0] == 1))
      {
        final IXdmNode aParent = aNode.getParent ();
        if (aParent == aScope)
          nScopeCount++;
        else
          if (aParent != null)
            aCounts.computeIfAbsent (aParent, k -> new int [1])[0]++;
      }
    }
    return nScopeCount == 1;
  }

  /**
   * go-xslt <code>checkKeyref</code>: verify that each complete keyref tuple
   * has an entry in the node table of the referenced key/unique constraint at
   * the scope element (cvc-identity-constraint.4.3): its own table, or one
   * handed up from the scope elements of the constraint below it.
   *
   * @param aRun
   *        The validation run.
   * @param aConstraint
   *        The keyref constraint.
   * @param aScope
   *        The instance element the declaration governs.
   * @param aScopes
   *        The tables of the key/unique constraints whose scope is this
   *        element.
   * @param nFirstRecorded
   *        The index {@link XsdValidationRun#openKeyrefHost} returned when the
   *        element was entered: the tables recorded from it on are those of
   *        its subtree.
   * @throws XsdInvalidException
   *         if a tuple has no matching key
   */
  static void checkKeyref (@NonNull final XsdValidationRun aRun,
                           @NonNull final XsdIdentityConstraint aConstraint,
                           @NonNull final IXdmNode aScope,
                           @NonNull final ICommonsMap <XsdName, KeyTable> aScopes,
                           final int nFirstRecorded)
  {
    final KeyTable aRef = aScopes.get (aConstraint.m_aRefer);
    final ICommonsList <IXdmNode> aTargets = aRun.icFilter (_evalNodes (aConstraint.m_aSelector,
                                                                        aConstraint.m_aSelectorPath,
                                                                        aScope));
    // The scope elements below with a table holding each key-sequence, built
    // on the first tuple the own table does not hold
    ICommonsMap <String, ICommonsList <IXdmNode>> aBelow = null;
    for (final IXdmNode aTarget : aTargets)
    {
      final Tuple aTuple = _tupleFor (aRun, aConstraint, aTarget);
      if (aTuple.state () == ETupleState.MISSING)
        continue;
      // A nilled field (1.0) leaves the target in the qualified node set with
      // a key-sequence that no entry of the table equals
      boolean bFound = false;
      if (aTuple.state () == ETupleState.COMPLETE)
      {
        if (aRef != null && aRef.contains (aTuple.tuple ()))
          bFound = true;
        else
        {
          if (aBelow == null)
          {
            aBelow = new CommonsHashMap <> ();
            for (final XsdValidationRun.RecordedTable aRecorded : aRun.getRecordedKeyTables (aConstraint.m_aRefer,
                                                                                               nFirstRecorded))
              if (aRecorded.host () != aScope)
                for (final String sTuple : aRecorded.table ().tuples ())
                {
                  final ICommonsList <IXdmNode> aHosts = aBelow.computeIfAbsent (sTuple, k -> new CommonsArrayList <> ());
                  // An element validated twice has one table
                  if (!aHosts.contains (aRecorded.host ()))
                    aHosts.add (aRecorded.host ());
                }
          }
          final ICommonsList <IXdmNode> aHosts = aBelow.get (aTuple.tuple ());
          bFound = aHosts != null && _isHandedUp (aScope, aHosts);
        }
      }
      if (!bFound)
        throw XsdCompiler.invalid ("cvc-identity-constraint.4.3", "keyref " + aConstraint.m_aName + " has no matching key");
    }
  }
}
