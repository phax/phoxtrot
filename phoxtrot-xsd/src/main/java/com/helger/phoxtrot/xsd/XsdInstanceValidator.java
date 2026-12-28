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

import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.function.BiConsumer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.annotation.style.VisibleForTesting;
import com.helger.base.string.XmlWhitespace;
import com.helger.base.wrapper.Wrapper;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmDocumentNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xpath.fn.FnAccessor;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.phoxtrot.xsd.XsdIdentityValidator.KeyTable;
import com.helger.phoxtrot.xsd.XsdValidationRun.ChildModel;

/**
 * Instance validation (go-xslt <code>instance.go</code>): parse the instance,
 * assess it strictly from the document element, <code>xsi:type</code>,
 * <code>xsi:nil</code>, <code>xsi:schemaLocation</code> hints, ID/IDREF. The
 * per-call state go-xslt keeps on its per-call <code>Schema</code> copy lives
 * in {@link XsdValidationRun}, never in {@link XsdSchema}.
 * <p>
 * Only the first error is reported unless the run collects all errors (go-xslt
 * <code>collect.go</code>). XSD 1.1 conditional type assignment and
 * assertions are evaluated by {@link XsdAssertions}. Nesting of instance
 * elements is bounded (see
 * {@link #validateRoot}); every other walk over the instance is iterative.
 *
 * @author Philip Helger
 */
@Immutable
final class XsdInstanceValidator
{
  /** Saturation bound of the occurrence arithmetic of {@link #_elementCapacityFor}. */
  private static final long CAPACITY_CAP = 1L << 50;

  /** The stack of the thread that validates a deeply nested instance. */
  private static final long BIG_STACK_BYTES = 512L * 1024 * 1024;

  /** The local name of a probe element no declaration can match. */
  private static final String PROBE_NAME = "\u0000wildcard-probe";

  @PresentForCodeCoverage
  private static final XsdInstanceValidator INSTANCE = new XsdInstanceValidator ();

  private XsdInstanceValidator ()
  {}

  /**
   * Whether a text consists of XML white space only (space, tab, CR, LF). The
   * element-only content of cvc-complex-type.2.3 admits only character
   * children that are white space in the sense of XML; other Unicode white
   * space (U+00A0, U+3000, ...) is character data.
   *
   * @return <code>true</code> if the string is empty or consists of XML white
   *         space only.
   */
  private static boolean _isBlank (@NonNull final String s)
  {
    // Unlike XmlWhitespace.isAllXmlWhitespace, the empty string counts as whitespace only
    return s.isEmpty () || XmlWhitespace.isAllXmlWhitespace (s);
  }

  /**
   * go-xslt <code>nameOf</code>.
   *
   * @param aNode
   *        An element or attribute.
   * @return Its expanded name.
   */
  @NonNull
  static XsdName nameOf (@NonNull final IXdmNode aNode)
  {
    return XsdName.of (aNode.getName ());
  }

  /** go-xslt <code>childElements</code>: the element children, in order (a fresh list). */
  @NonNull
  private static ICommonsList <IXdmNode> _childElements (@NonNull final IXdmNode aElement)
  {
    final ICommonsList <IXdmNode> ret = new CommonsArrayList <> ();
    final int nCount = aElement.getChildCount ();
    for (int i = 0; i < nCount; i++)
    {
      final IXdmNode aChild = aElement.getChildAtIndex (i);
      if (aChild.isElement ())
        ret.add (aChild);
    }
    return ret;
  }

  /**
   * @return <code>true</code> if the element has at least one element child.
   *         Attributes and other node kinds do not count.
   */
  private static boolean _hasChildElements (@NonNull final IXdmNode aElement)
  {
    final int nCount = aElement.getChildCount ();
    for (int i = 0; i < nCount; i++)
      if (aElement.getChildAtIndex (i).isElement ())
        return true;
    return false;
  }

  /**
   * @return <code>true</code> if some text child of the element contains a
   *         character that is not XML white space. Each text node
   *         is checked on its own.
   */
  private static boolean _hasNonWSText (@NonNull final IXdmNode aElement)
  {
    final int nCount = aElement.getChildCount ();
    for (int i = 0; i < nCount; i++)
    {
      final IXdmNode aChild = aElement.getChildAtIndex (i);
      if (aChild.isText () && !_isBlank (aChild.getValue ()))
        return true;
    }
    return false;
  }

  /** go-xslt <code>elementText</code>: the concatenated text children. */
  @NonNull
  static String elementText (@NonNull final IXdmNode aElement)
  {
    final int nCount = aElement.getChildCount ();
    if (nCount == 1 && aElement.getChildAtIndex (0).isText ())
      return aElement.getChildAtIndex (0).getValue ();
    final StringBuilder aSB = new StringBuilder ();
    for (int i = 0; i < nCount; i++)
    {
      final IXdmNode aChild = aElement.getChildAtIndex (i);
      if (aChild.isText ())
        aSB.append (aChild.getValue ());
    }
    return aSB.toString ();
  }

  /**
   * Whether the element has character children: any text child, white space
   * included (white space is character content for value constraints, empty
   * content and nilled elements in both versions). Comments and processing
   * instructions are no character children.
   */
  private static boolean _elementHasAnyText (@NonNull final IXdmNode aElement)
  {
    final int nCount = aElement.getChildCount ();
    for (int i = 0; i < nCount; i++)
    {
      final IXdmNode aChild = aElement.getChildAtIndex (i);
      if (aChild.isText () && !aChild.getValue ().isEmpty ())
        return true;
    }
    return false;
  }

  /**
   * @return <code>true</code> if the element carries <code>xsi:nil</code> with
   *         the exact value <code>true</code> or <code>1</code>. The value is
   *         compared as written, so <code>" true"</code> is not nilled; the
   *         presence check of cvc-elt.3.1 is done by the caller.
   */
  static boolean isNilled (@NonNull final IXdmNode aElement)
  {
    final String s = XsdNodes.attrNS (aElement, XsdConstants.NS_XSI, "nil");
    if (s == null)
      return false;
    // xsi:nil is an xs:boolean: its value is whitespace-collapsed
    final String sValue = XsdWhiteSpace.collapse (s);
    return "true".equals (sValue) || "1".equals (sValue);
  }

  /**
   * @return <code>true</code> if at least one of the wildcards admits the
   *         expanded name (namespace constraint only, regardless of
   *         processContents). <code>false</code> for an empty list.
   */
  static boolean matchesAnyWildcard (@NonNull final ICommonsList <XsdWildcard> aWildcards,
                                              @NonNull final XsdName aName)
  {
    for (final XsdWildcard aWC : aWildcards)
      if (aWC.matches (aName))
        return true;
    return false;
  }

  /** A copy of an element whose local name no declaration can match. */
  @NonNull
  private static IXdmNode _probeOf (@NonNull final IXdmNode aElement)
  {
    return IXdmNode.createElement (new XdmQName (aElement.getName ().namespaceUri (), PROBE_NAME),
                                   aElement.getLine (),
                                   aElement.getColumn ());
  }

  /**
   * go-xslt <code>elementPath</code>: render the position of an element as
   * <code>/Root[1]/Child[2]</code> (local names, 1-based index among
   * same-named element siblings).
   *
   * @param aElement
   *        The element.
   * @return The path.
   */
  @NonNull
  static String elementPath (@NonNull final IXdmNode aElement)
  {
    final ICommonsList <String> aSegs = new CommonsArrayList <> ();
    for (IXdmNode aCur = aElement; aCur != null && aCur.isElement (); aCur = aCur.getParent ())
    {
      int nIndex = 1;
      final IXdmNode aParent = aCur.getParent ();
      if (aParent != null)
      {
        nIndex = 0;
        final int nCount = aParent.getChildCount ();
        for (int i = 0; i < nCount; i++)
        {
          final IXdmNode aSibling = aParent.getChildAtIndex (i);
          if (aSibling.isElement () && aSibling.getName ().equals (aCur.getName ()))
            nIndex++;
          if (aSibling == aCur)
            break;
        }
      }
      aSegs.add (aCur.getName ().localName () + "[" + nIndex + "]");
    }
    final StringBuilder aSB = new StringBuilder ();
    for (int i = aSegs.size () - 1; i >= 0; i--)
      aSB.append ('/').append (aSegs.get (i));
    return aSB.toString ();
  }

  /**
   * go-xslt <code>stampLoc</code>: give an error a source location (the
   * innermost element being assessed when it occurred) if it does not carry
   * one. The deepest failing element stamps first; an ancestor then sees the
   * location already set and leaves it alone.
   */
  @NonNull
  private static XsdInvalidException _stamp (@NonNull final XsdInvalidException ex, @NonNull final IXdmNode aElement)
  {
    final XsdError aError = ex.getError ();
    final boolean bNoLocation = aError.line () == 0 && aError.column () == 0;
    final boolean bNoPath = aError.path ().isEmpty ();
    if (!bNoLocation && !bNoPath)
      return ex;
    return new XsdInvalidException (new XsdError (bNoLocation ? aElement.getLine () : aError.line (),
                                                  bNoLocation ? aElement.getColumn () : aError.column (),
                                                  aError.code (),
                                                  aError.message (),
                                                  aError.rule (),
                                                  bNoPath ? elementPath (aElement) : aError.path (),
                                                  aError.kind (),
                                                  aError.particle ()),
                                    ex.getMessages ());
  }

  /**
   * go-xslt <code>soft</code>: record an instance-validation error located at
   * an element and carry on, if the run collects all errors. Otherwise - and
   * for everything that is not an invalid verdict, notably
   * {@link XsdUnsupportedException} - the error is passed up unchanged.
   *
   * @param aRun
   *        The validation run.
   * @param ex
   *        The error.
   * @param aElement
   *        The element it is located at, if it has no location of its own.
   * @throws XsdInvalidException
   *         <code>ex</code> if the run does not collect
   * @throws XsdErrorCollector.Stopped
   *         if the error limit is reached
   */
  static void soft (@NonNull final XsdValidationRun aRun,
                    @NonNull final XsdInvalidException ex,
                    @NonNull final IXdmNode aElement)
  {
    final XsdErrorCollector aCollector = aRun.getCollector ();
    if (aCollector == null)
      throw ex;
    final XsdInvalidException aStamped = _stamp (ex, aElement);
    aCollector.add (new XsdErrorCollector.Entry (aStamped.getError (), aStamped.getMessages ()));
  }

  /** An invalid verdict located at an element. */
  @NonNull
  private static XsdInvalidException _invalidAt (@NonNull final String sCode,
                                                 @NonNull final String sMessage,
                                                 @NonNull final IXdmNode aElement)
  {
    return new XsdInvalidException (XsdError.of (sCode, sMessage).withLocation (aElement.getLine (), aElement.getColumn ()));
  }

  /**
   * go-xslt <code>describeChildren</code>: the actual child element sequence
   * for a cvc-complex-type.2.4 diagnostic.
   */
  @NonNull
  private static String _describeChildren (@NonNull final ICommonsList <IXdmNode> aKids)
  {
    if (aKids.isEmpty ())
      return "found: (none)";
    final ICommonsList <String> aNames = new CommonsArrayList <> ();
    for (final IXdmNode aKid : aKids)
      aNames.add (nameOf (aKid).toString ());
    return "found: " + String.join (", ", aNames);
  }

  /**
   * go-xslt <code>describeAllowedNames</code>: the deduplicated, sorted set of
   * element names that appear anywhere in a content model - a coarse "what is
   * legal here at all" hint.
   */
  @NonNull
  private static String _describeAllowedNames (@NonNull final ChildModel aModel)
  {
    if (aModel.m_aDecls.isEmpty ())
      return "(none)";
    final ICommonsList <String> aNames = new CommonsArrayList <> ();
    for (final XsdName aName : aModel.m_aDecls.keySet ())
      aNames.add (aName.toString ());
    Collections.sort (aNames);
    return String.join (", ", aNames);
  }

  /**
   * go-xslt <code>resolveInstanceType</code>: the type an <code>xsi:type</code>
   * names.
   *
   * @param aRun
   *        The validation run.
   * @param aElement
   *        The element carrying the attribute (for its namespace context).
   * @param sQName
   *        The attribute value.
   * @return The type. Never <code>null</code>.
   * @throws XsdInvalidException
   *         if it does not resolve (cvc-elt.4.2)
   */
  @NonNull
  static IXsdType resolveInstanceType (@NonNull final XsdValidationRun aRun,
                                       @NonNull final IXdmNode aElement,
                                       @NonNull final String sQName)
  {
    final XsdName aName = XsdNodes.resolveQName (aElement, sQName);
    if (XsdConstants.NS_XS.equals (aName.space ()))
    {
      final String sLocal = aName.local ();
      // XDM-only types are not schema types, and 1.1-only built-ins do not
      // resolve under 1.0 - same gate as the schema-side resolveType
      if ("untypedAtomic".equals (sLocal) ||
          "untyped".equals (sLocal) ||
          (!aRun.isXsd11 () && XsdCompiler.isXsd11OnlyBuiltin (sLocal)))
        throw XsdCompiler.invalid ("cvc-elt.4.2", "xsi:type " + aName + " is not a schema type");
      if ("error".equals (sLocal))
        return XsdSimpleType.ERROR;
      final XsdSimpleType aList = XsdCompiler.builtinList (sLocal);
      if (aList != null)
        return aList;
      final EAtomicType eAtom = XsdCompiler.builtinAtom (sLocal);
      if (eAtom != null)
        return XsdSimpleType.builtin (eAtom);
      if ("anyType".equals (sLocal))
        return XsdComplexType.anyType ();
      throw XsdCompiler.invalid ("cvc-elt.4.2", "xsi:type names an unknown built-in xs:" + sLocal);
    }
    final IXsdType aType = aRun.getSchema ().m_aTypes.get (aName);
    if (aType != null)
      return aType;
    throw XsdCompiler.invalid ("cvc-elt.4.2", "xsi:type " + aName + " cannot be resolved");
  }

  /**
   * Whether the value constraint of an element declaration is replaced by the
   * element's own content (cvc-elt.5.2): the element has element children or
   * character children, whitespace-only text included. Otherwise the value
   * constraint supplies the value (cvc-elt.5.1).
   *
   * @return <code>true</code> if the element has element or character
   *         children.
   */
  static boolean hasValueConstraintContent (@NonNull final IXdmNode aElement)
  {
    return _hasChildElements (aElement) || _elementHasAnyText (aElement);
  }

  /**
   * go-xslt <code>constraintText</code>: the {lexical form} of the value
   * constraint of a declaration: the value written in the schema, normalised
   * as the declared type says (for a union as the member that accepts it; for
   * content that is not simple not at all).
   *
   * @param aRun
   *        The validation run.
   * @param aDecl
   *        The declaration, with a default or fixed value.
   * @param aElement
   *        The element, to resolve prefixes.
   * @return The normalised value.
   */
  @NonNull
  static String constraintText (@NonNull final XsdValidationRun aRun,
                                @NonNull final XsdElementDecl aDecl,
                                @NonNull final IXdmNode aElement)
  {
    final String sValue = aDecl.m_bHasFixed ? aDecl.m_sFixed : aDecl.m_sDefault;
    XsdSimpleType aST = XsdComponentParser.simpleContentType (aDecl.m_aType);
    // A member of a union can be a union again
    while (aST != null && aST != XsdSimpleType.ABSENT && aST.m_eVariety == EXsdVariety.UNION)
      aST = XsdTypeDefinition.acceptingMember (aST, sValue, aElement, aRun.getSchema ().getVersion ());
    if (aST == null || aST == XsdSimpleType.ABSENT)
      return sValue;
    return XsdWhiteSpace.apply (aST.effectiveWhiteSpace (), sValue);
  }

  /**
   * go-xslt <code>effectiveSimpleText</code>: the value to validate as an
   * element's simple content. cvc-elt.5.1: an element with neither character
   * (whitespace included) nor element children but a default or fixed value
   * constraint on its declaration takes the constraint value as its
   * schema-normalised value. The supplied value is recorded in the run for
   * the in-place write-back.
   */
  @NonNull
  private static String _effectiveSimpleText (@NonNull final XsdValidationRun aRun,
                                              @Nullable final XsdElementDecl aDecl,
                                              @NonNull final IXdmNode aElement,
                                              @NonNull final XsdSimpleType aType)
  {
    // The content is looked at only for a declaration with a value constraint
    // (few have one): without one the value is the text
    if (aDecl != null && (aDecl.m_bHasFixed || aDecl.m_bHasDefault) && !hasValueConstraintContent (aElement))
    {
      String sSupplied = null;
      if (aDecl.m_bHasFixed)
        sSupplied = aDecl.m_sFixed;
      else
        if (aDecl.m_bHasDefault)
          sSupplied = aDecl.m_sDefault;
      if (sSupplied != null)
      {
        aRun.noteDefaultContent (aElement, sSupplied, aType);
        return sSupplied;
      }
    }
    return elementText (aElement);
  }

  /**
   * Saturating multiplication of two non-negative occurrence counts: the
   * product, or {@link #CAPACITY_CAP} if it would exceed that bound, so that
   * nested <code>maxOccurs</code> values never overflow.
   */
  private static long _satMul (final long a, final long b)
  {
    return b > 0 && a > CAPACITY_CAP / b ? CAPACITY_CAP : a * b;
  }

  /**
   * go-xslt <code>elementCapacityFor</code> below one particle.
   *
   * @return The number of children the like-named element particles can
   *         consume, -1 if unbounded.
   */
  private static long _capacityRecursive (@NonNull final XsdParticle aParticle,
                                          @NonNull final XsdName aName,
                                          final long nMult,
                                          @NonNull final ICommonsSet <XsdModelGroup> aSeen,
                                          final int nDepth)
  {
    if (aParticle.m_nMax == 0)
      return 0;
    if (aParticle.m_aTerm instanceof final XsdElementDecl aDecl)
    {
      if (!aDecl.m_aName.equals (aName))
        return 0;
      if (aParticle.m_nMax == XsdConstants.UNBOUNDED || nMult < 0)
        return -1;
      return _satMul (nMult, aParticle.m_nMax);
    }
    if (aParticle.m_aTerm instanceof final XsdModelGroup aGroup)
    {
      // A cyclic model group is never exhausted; so is a group nested deeper
      // than the bound (go-xslt's stack is unbounded, ours is not)
      if (nDepth > XsdCompiler.MAX_NESTING || !aSeen.add (aGroup))
        return -1;
      final long nMult2 = aParticle.m_nMax != XsdConstants.UNBOUNDED && nMult > 0 ? _satMul (nMult, aParticle.m_nMax)
                                                                                  : -1;
      long nTotal = 0;
      for (final XsdParticle aSub : aGroup.m_aParticles)
      {
        final long nSub = _capacityRecursive (aSub, aName, nMult2, aSeen, nDepth + 1);
        if (nSub < 0)
        {
          nTotal = -1;
          break;
        }
        nTotal += nSub;
      }
      aSeen.remove (aGroup);
      return nTotal;
    }
    return 0;
  }

  /**
   * go-xslt <code>elementCapacityFor</code>.
   *
   * @return The total number of children the like-named element particles of
   *         the model can consume, or -1 when that is unbounded.
   */
  private static long _elementCapacityFor (@Nullable final XsdParticle aParticle, @NonNull final XsdName aName)
  {
    if (aParticle == null)
      return 0;
    return _capacityRecursive (aParticle, aName, 1, new CommonsHashSet <> (), 0);
  }

  /**
   * go-xslt <code>wildcardParseExists</code>: whether some parse of the
   * content model attributes child i to a wildcard. The probe rename keeps the
   * namespace (so namespace-constrained wildcards still admit it) but takes a
   * local name no declaration can match. The children may already carry probes
   * for children pinned to wildcards by earlier attribution decisions.
   */
  private static boolean _wildcardParseExists (@NonNull final XsdValidationRun aRun,
                                               @Nullable final XsdParticle aParticle,
                                               @Nullable final XsdOpenContent aOpenContent,
                                               @NonNull final ICommonsList <IXdmNode> aKids,
                                               final int nIndex)
  {
    final ICommonsList <IXdmNode> aCopy = new CommonsArrayList <> (aKids);
    aCopy.set (nIndex, _probeOf (aKids.get (nIndex)));
    final XsdMatchResult aResult = XsdContentMatcher.contentMatchesOpen (aRun.getSchema (),
                                                                         aParticle,
                                                                         aCopy,
                                                                         aOpenContent);
    return aResult.decided () && aResult.matched ();
  }

  /**
   * go-xslt <code>skipWildcardParseExcuses</code>: whether some parse of the
   * content model attributes child i to a processContents="skip" wildcard (in
   * which case that child is not assessed under that parse). The probe
   * replaces the child with a name no declaration can match: if the model
   * still matches structurally, a wildcard can absorb that position. The name
   * must match only skip wildcards - a lax or strict wildcard would still
   * assess it against its global declaration.
   */
  private static boolean _skipWildcardParseExcuses (@NonNull final XsdValidationRun aRun,
                                                    @NonNull final ChildModel aModel,
                                                    @NonNull final ICommonsList <IXdmNode> aKids,
                                                    final int nIndex,
                                                    @NonNull final XsdName aName)
  {
    if (!matchesAnyWildcard (aModel.m_aSkipWc, aName))
      return false;
    final XsdOpenContent aOC = aModel.m_aOpenContent;
    if (aOC != null && aOC.m_aWildcard != null && XsdOpenContent.MODE_INTERLEAVE.equals (aOC.m_sMode))
    {
      final BitSet aOpen = XsdContentMatcher.greedyOpenAttribution (aRun.getSchema (),
                                                                              aModel.m_aParticle,
                                                                              aKids,
                                                                              aOC);
      if (aOpen != null && !aOpen.get (nIndex))
        return false; // the model takes this child greedily
    }
    // The lax and strict wildcards of the model (the open-content wildcard
    // joins its list unless it is a skip wildcard); the child model already
    // holds them that way
    if (matchesAnyWildcard (aModel.m_aLaxWc, aName) || matchesAnyWildcard (aModel.m_aStrictWc, aName))
      return false;
    return _wildcardParseExists (aRun, aModel.m_aParticle, aOC, aKids, nIndex);
  }

  /**
   * go-xslt <code>substMatchesAnyDecl</code>: whether a child name is
   * governed by one of the element declarations of a content model, directly
   * or as a member of the substitution group of one of them.
   *
   * @param aRun
   *        The validation run.
   * @param aModel
   *        The child model of the parent's type.
   * @param aName
   *        The expanded name of the child.
   * @return <code>true</code> if a declaration of the model matches the name.
   */
  private static boolean _substMatchesAnyDecl (@NonNull final XsdValidationRun aRun,
                                               @NonNull final ChildModel aModel,
                                               @NonNull final XsdName aName)
  {
    for (final XsdElementDecl aDecl : aModel.m_aDecls.values ())
      if (aRun.getSchema ().matchesElementName (aDecl, aName))
        return true;
    return false;
  }

  /**
   * go-xslt <code>baseChainContextType</code>: the type of a like-named
   * element particle in the base chain of a complex type (the
   * context-determined type a restriction removed from the model).
   */
  @Nullable
  private static IXsdType _baseChainContextType (@NonNull final XsdValidationRun aRun,
                                                 @NonNull final XsdComplexType aType,
                                                 @NonNull final XsdName aName)
  {
    XsdComplexType aCur = aType;
    for (int n = 0; n < 64; n++)
    {
      if (!(aCur.m_aBaseType instanceof final XsdComplexType aBase) || aBase == aCur)
        return null;
      final XsdElementDecl aDecl = aRun.childModelOf (aBase).m_aDecls.get (aName);
      if (aDecl != null)
        return aDecl.m_aType;
      aCur = aBase;
    }
    return null;
  }

  /**
   * XSD 1.1 conditional type assignment (go-xslt
   * <code>selectAlternativeType</code>).
   *
   * @return The assigned type, or <code>null</code> for the declared type.
   */
  @Nullable
  private static IXsdType _selectAlternativeType (@NonNull final XsdValidationRun aRun,
                                                  @NonNull final XsdElementDecl aDecl,
                                                  @NonNull final IXdmNode aElement)
  {
    if (!aRun.isXsd11 () || aDecl.m_aAlternatives.isEmpty ())
      return null;
    return XsdAssertions.selectAlternativeType (aRun, aDecl, aElement);
  }

  /**
   * XSD 1.1 assertions (go-xslt <code>checkAsserts</code>): evaluate a complex
   * type's assertions against an element. A nilled element has an empty
   * <code>$value</code> whatever its content type.
   */
  private static void _checkAsserts (@NonNull final XsdValidationRun aRun,
                                     @NonNull final XsdComplexType aType,
                                     @NonNull final IXdmNode aElement,
                                     final boolean bNilled)
  {
    if (!aRun.isXsd11 () || !aRun.getSchema ().m_bHasAsserts)
      return;
    final ICommonsList <XsdAssertion> aAsserts = aRun.childModelOf (aType).m_aAsserts;
    if (aAsserts.isNotEmpty ())
      XsdAssertions.checkAsserts (aRun, aType, aElement, aAsserts, bNilled);
  }

  /**
   * go-xslt <code>assessWildcardChild</code>: handle a child attributed to a
   * non-skip wildcard whose name also has a like-named model particle (dynamic
   * EDC, 1.1): the governing type must be validly derived from the
   * context-determined type, then the child is assessed against its global
   * declaration (or its xsi:type when no declaration exists; a lax match with
   * neither is accepted as-is).
   */
  private static void _assessWildcardChild (@NonNull final XsdValidationRun aRun,
                                            @Nullable final IXsdType aContextType,
                                            @NonNull final IXdmNode aKid,
                                            @NonNull final XsdName aName,
                                            @NonNull final ICommonsMap <XsdName, KeyTable> aScopes,
                                            @NonNull final ChildModel aModel)
  {
    IXsdType aGoverning = null;
    final String sXsiType = XsdNodes.attrNS (aKid, XsdConstants.NS_XSI, "type");
    final XsdElementDecl aGlobal = aRun.getSchema ().m_aElements.get (aName);
    if (sXsiType != null)
      aGoverning = resolveInstanceType (aRun, aKid, sXsiType);
    else
      if (aGlobal != null)
        aGoverning = aGlobal.m_aType;
    if (aGoverning != null && aContextType != null && !XsdDerivation.derivesFrom (aGoverning, aContextType))
      throw XsdCompiler.invalid ("cvc-assess-elt",
                                 "element " + aName + ": governing type is not validly derived from its context-determined type");
    if (aGlobal != null)
    {
      validateElementAgainst (aRun, aGlobal, aKid, aScopes, null);
      return;
    }
    if (sXsiType != null)
    {
      validateElementAgainst (aRun, new XsdElementDecl (aName), aKid, aScopes, null);
      return;
    }
    if (matchesAnyWildcard (aModel.m_aStrictWc, aName) && !matchesAnyWildcard (aModel.m_aLaxWc, aName))
      throw XsdCompiler.invalid ("cvc-assess-elt", "element " + aName + " has no declaration to assess it against");
  }

  /**
   * The attributes of an element that lax assessment descends into: the
   * element has no declaration, so it is assessed against the ur-type, whose
   * attribute wildcard is lax (XSD 1.0 section 3.4.7): an attribute with a
   * global declaration is validated against it, which is how an xml:id or an
   * ID arriving this way is counted and bound. The xsi attributes are left
   * alone, as are attributes without a declaration.
   */
  private static void _laxAssessAttributes (@NonNull final XsdValidationRun aRun, @NonNull final IXdmNode aElement)
  {
    final int nAttrs = aElement.getAttributeCount ();
    for (int i = 0; i < nAttrs; i++)
    {
      final IXdmNode aAttr = aElement.getAttributeAtIndex (i);
      final XsdName aName = nameOf (aAttr);
      if (XsdConstants.NS_XSI.equals (aName.space ()))
        continue;
      final XsdAttributeDecl aGlobal = aRun.getSchema ().m_aAttributes.get (aName);
      if (aGlobal == null || aGlobal.m_aType == null)
        continue;
      final String sValue = aAttr.getValue ();
      XsdSimpleTypeValidator.validateIn (aGlobal.m_aType, sValue, aAttr, aRun.getSchema ().getVersion ());
      aRun.noteIDValues (aGlobal.m_aType, sValue, aElement, aAttr);
      aRun.annotateAssertType (aAttr, aGlobal.m_aType);
      aRun.noteNodeType (aAttr, aGlobal.m_aType);
    }
  }

  /**
   * Lax assessment of an element no declaration governs: an explicit
   * <code>xsi:type</code> supplies the type it is assessed against (validation
   * "as a type", like an undeclared document element), otherwise its
   * attributes are assessed. Not in go-xslt, which assesses neither.
   *
   * @return <code>true</code> if the children are to be assessed as well,
   *         <code>false</code> if an <code>xsi:type</code> governs the whole
   *         element.
   */
  private static boolean _laxAssessOwn (@NonNull final XsdValidationRun aRun, @NonNull final IXdmNode aElement)
  {
    final String sXsiType = XsdNodes.attrNS (aElement, XsdConstants.NS_XSI, "type");
    if (sXsiType != null)
    {
      IXsdType aType = null;
      try
      {
        aType = resolveInstanceType (aRun, aElement, sXsiType);
      }
      catch (final XsdInvalidException ex)
      {
        // An xsi:type that resolves to no type gives no governing type
        // definition, so the element stays laxly assessed (XSD 1.1 section
        // 3.3.4.6, 1.0 section 3.3.4 Schema-Validity Assessment (Element)
        // clause 2); cvc-elt.4.2 belongs to an element with a declaration
      }
      if (aType != null)
      {
        validateAsType (aRun, aType, aElement);
        return false;
      }
    }
    _laxAssessAttributes (aRun, aElement);
    return true;
  }

  /**
   * Validate an element against the global declaration of its name, which
   * governs it because a strict or lax wildcard took it, through lax
   * assessment or as a member of a substitution group: an abstract declaration
   * cannot govern an element (cvc-elt.2).
   *
   * @throws XsdInvalidException
   *         if the element is not valid
   */
  private static void _validateAgainstGlobal (@NonNull final XsdValidationRun aRun,
                                              @NonNull final XsdElementDecl aGlobal,
                                              @NonNull final IXdmNode aElement,
                                              @NonNull final ICommonsMap <XsdName, KeyTable> aScopes)
  {
    if (aGlobal.m_bAbstract)
      throw _stamp (XsdCompiler.invalid ("cvc-elt.2", "abstract element " + aGlobal.m_aName + " cannot appear directly"),
                    aElement);
    validateElementAgainst (aRun, aGlobal, aElement, aScopes, null);
  }

  /** One level of the iterative walk of {@link #_laxAssessSubtree}: an element and the next child to look at. */
  @NotThreadSafe
  private static final class LaxFrame
  {
    final IXdmNode m_aNode;
    int m_nNext;

    LaxFrame (@NonNull final IXdmNode aNode)
    {
      m_aNode = aNode;
    }
  }

  /**
   * go-xslt <code>laxAssessSubtree</code>: carry out lax assessment (XSD 1.0
   * section 3.3.4 clause 2) below an element that a lax wildcard admitted but
   * no declaration governs: each descendant element is assessed against its
   * own global declaration as soon as one can be found, and descended into
   * otherwise. Without it a lax region is a black hole rather than a lenient
   * one. Iterative and depth first in document order, so the first error is
   * the one go-xslt's recursion reports.
   */
  private static void _laxAssessSubtree (@NonNull final XsdValidationRun aRun,
                                         @NonNull final IXdmNode aRoot,
                                         @NonNull final ICommonsMap <XsdName, KeyTable> aScopes)
  {
    if (!_laxAssessOwn (aRun, aRoot))
      return;
    final ICommonsList <LaxFrame> aStack = new CommonsArrayList <> ();
    aStack.add (new LaxFrame (aRoot));
    while (aStack.isNotEmpty ())
    {
      final LaxFrame aFrame = aStack.getLast ();
      if (aFrame.m_nNext >= aFrame.m_aNode.getChildCount ())
      {
        aStack.removeLast ();
        continue;
      }
      final IXdmNode aKid = aFrame.m_aNode.getChildAtIndex (aFrame.m_nNext++);
      if (!aKid.isElement ())
        continue;
      final XsdElementDecl aGlobal = aRun.getSchema ().m_aElements.get (nameOf (aKid));
      if (aGlobal != null)
        _validateAgainstGlobal (aRun, aGlobal, aKid, aScopes);
      else
        if (_laxAssessOwn (aRun, aKid))
          aStack.add (new LaxFrame (aKid));
    }
  }

  /**
   * Whether children that the content model matches also have a
   * validation-path in it (XSD 1.1 section 3.8.4.2,
   * {@link XsdExplain#hasValidationPath}): an element particle takes a child
   * before a wildcard that competes with it, so (any?, a) does not take
   * &lt;a/&gt;&lt;a/&gt;. Only a model with element and wildcard particles can
   * fail it; XSD 1.0 lets no wildcard compete with an element particle (Unique
   * Particle Attribution). A model with open content, an xs:all (whose matcher
   * prefers the element particles itself) and a model whose automaton cannot
   * be built are left to the matcher.
   */
  private static boolean _hasValidationPath (@NonNull final XsdValidationRun aRun,
                                             @NonNull final ChildModel aModel,
                                             @NonNull final ICommonsList <IXdmNode> aKids)
  {
    if (!aRun.isXsd11 () ||
        !aModel.m_bElementsAndWildcards ||
        (aModel.m_aOpenContent != null && aModel.m_aOpenContent.m_aWildcard != null))
      return true;
    if (!aModel.m_bPathNfaTried)
    {
      aModel.m_aPathNfa = XsdExplain.buildValidationPathNfa (aModel.m_aParticle);
      aModel.m_bPathNfaTried = true;
    }
    return aModel.m_aPathNfa == null ||
           XsdExplain.hasValidationPath (aRun.getSchema (), aModel.m_aPathNfa, XsdContentMatcher.namesOf (aKids));
  }

  /**
   * go-xslt <code>validateChildren</code>: check the child element sequence
   * against the content model and validate each child against its governing
   * declaration.
   */
  private static void _validateChildren (@NonNull final XsdValidationRun aRun,
                                         @NonNull final XsdComplexType aType,
                                         @NonNull final IXdmNode aElement,
                                         @NonNull final ICommonsList <IXdmNode> aKids,
                                         @NonNull final ICommonsMap <XsdName, KeyTable> aScopes)
  {
    final XsdSchema aSchema = aRun.getSchema ();
    final ChildModel aModel = aRun.childModelOf (aType);
    final XsdParticle aParticle = aModel.m_aParticle;
    final XsdOpenContent aOC = aModel.m_aOpenContent;
    final XsdMatchResult aMatch = XsdContentMatcher.contentMatchesOpen (aSchema, aParticle, aKids, aOC);
    if (!aMatch.decided ())
      throw new XsdUnsupportedException ("pathological content model - no verdict");
    if (!aMatch.matched () || !_hasValidationPath (aRun, aModel, aKids))
    {
      final XsdInvalidException aGeneric = _invalidAt ("cvc-complex-type.2.4",
                                                       "element " +
                                                                               nameOf (aElement) +
                                                                               ": content does not match its content model (" +
                                                                               _describeChildren (aKids) +
                                                                               "; allowed child elements: " +
                                                                               _describeAllowedNames (aModel) +
                                                                               ")",
                                                       aElement);
      if (!aRun.isCollecting ())
        throw aGeneric;
      // Collecting: say precisely what is wrong when that can be worked out (no
      // open content, a model the explainer can express); the generic message
      // above is the fallback
      if (aOC == null)
      {
        final ICommonsList <XsdErrorCollector.Entry> aCards = XsdExplain.cardinalityErrors (aSchema,
                                                                                            aElement,
                                                                                            aParticle,
                                                                                            aKids);
        if (aCards.isNotEmpty ())
        {
          for (final XsdErrorCollector.Entry aCard : aCards)
            aRun.getCollector ().add (aCard);
          throw new XsdErrorCollector.ModelMismatch ();
        }
      }
      soft (aRun, aGeneric, aElement);
      throw new XsdErrorCollector.ModelMismatch ();
    }
    // The children per name are counted only for the 1.1 dynamic EDC check
    // below, which needs a lax or strict wildcard in the model (go-xslt
    // 99bf54d): without one, nothing reads the counts
    final boolean bCheckEDC = aRun.isXsd11 () && (aModel.m_aLaxWc.isNotEmpty () || aModel.m_aStrictWc.isNotEmpty ());
    ICommonsMap <XsdName, Integer> aElemUsed = null; // allocated on first use (1.1 EDC only)
    ICommonsList <IXdmNode> aPinned = aKids; // lazily copied; wildcard-attributed children get probed out
    boolean bPinnedCopied = false;
    // A name declared by several particles that differ: each child is
    // governed by the declaration of the particle it matched. Nearly every
    // model has none, and the lookup by name is the answer
    XsdElementDecl [] aAttributed = null;
    if (aModel.m_aSplit != null)
    {
      aAttributed = new XsdElementDecl [aKids.size ()];
      XsdDeclAttribution.attributeDecls (aSchema, aModel, aKids, aAttributed);
    }
    for (int i = 0; i < aKids.size (); i++)
    {
      final IXdmNode aKid = aKids.get (i);
      final XsdName aName = nameOf (aKid);
      XsdElementDecl aDecl = aModel.m_aDecls.get (aName);
      ICommonsList <String> aExtraFixed = aModel.m_aFixedsByName.get (aName);
      if (aAttributed != null && aAttributed[i] != null)
      {
        // The particle the child matched decides, and no other fixed value
        // of its name is acceptable
        aDecl = aAttributed[i];
        aExtraFixed = null;
      }
      if (aDecl != null)
      {
        // XSD 1.1 dynamic Element Declarations Consistent: once the like-named
        // element particles are exhausted, a further same-named child is
        // attributed to a non-skip wildcard - its governing type (xsi:type,
        // else the global declaration's) must then be validly derived from the
        // like-named particle's type, and assessment runs against the global
        // declaration, not the local one
        if (bCheckEDC && (matchesAnyWildcard (aModel.m_aLaxWc, aName) || matchesAnyWildcard (aModel.m_aStrictWc, aName)))
        {
          final long nCap = _elementCapacityFor (aParticle, aName);
          final Integer aUsed = aElemUsed == null ? null : aElemUsed.get (aName);
          final long nUsed = aUsed == null ? 0 : aUsed.intValue ();
          if (nCap >= 0 && nUsed >= nCap && _wildcardParseExists (aRun, aParticle, aOC, aPinned, i))
          {
            _assessWildcardChild (aRun, aDecl.m_aType, aKid, aName, aScopes, aModel);
            if (!bPinnedCopied)
            {
              aPinned = new CommonsArrayList <> (aKids);
              bPinnedCopied = true;
            }
            aPinned.set (i, _probeOf (aKid));
            continue;
          }
        }
        if (bCheckEDC)
        {
          if (aElemUsed == null)
            aElemUsed = new CommonsHashMap <> ();
          final Integer aUsed = aElemUsed.get (aName);
          aElemUsed.put (aName, Integer.valueOf (aUsed == null ? 1 : aUsed.intValue () + 1));
        }
        final int nSnap = aRun.collected ();
        RuntimeException aFailure = null;
        try
        {
          validateElementAgainst (aRun, aDecl, aKid, aScopes, aExtraFixed);
        }
        catch (final XsdInvalidException | XsdUnsupportedException | XsdErrorCollector.Stopped ex)
        {
          aFailure = ex;
        }
        if (aFailure != null || aRun.collected () > nSnap)
        {
          // Attribution is by name, but the model may also offer a
          // processContents="skip" wildcard absorbing this child at this
          // position - under that parse the child is not assessed at all. A
          // child for which some parse validates is not an error; the errors
          // it already recorded while collecting are withdrawn.
          if (_skipWildcardParseExcuses (aRun, aModel, aKids, i, aName))
          {
            aRun.uncollect (nSnap);
            aRun.markUnassessed (aKid);
            continue;
          }
          if (aFailure instanceof final XsdInvalidException aInvalid)
            soft (aRun, aInvalid, aKid);
          else
            if (aFailure != null)
              throw aFailure;
        }
        continue;
      }
      // A child matched by a processContents="skip" wildcard is not assessed
      if (matchesAnyWildcard (aModel.m_aSkipWc, aName))
      {
        aRun.markUnassessed (aKid);
        continue;
      }
      // Substitution-group member or a strict/lax wildcard match: its own
      // global declaration governs, if one exists
      final XsdElementDecl aGlobal = aSchema.m_aElements.get (aName);
      if (aGlobal != null)
      {
        // Dynamic EDC also reaches a wildcard-attributed child whose
        // like-named particle lives only in the base chain - a restriction
        // dropped it, but the context-determined type survives. A child that
        // can arrive as a substitution-group member is exempt: that
        // attribution is not a wildcard match.
        if (bCheckEDC &&
            (matchesAnyWildcard (aModel.m_aLaxWc, aName) || matchesAnyWildcard (aModel.m_aStrictWc, aName)) &&
            !_substMatchesAnyDecl (aRun, aModel, aName))
        {
          final IXsdType aContextType = _baseChainContextType (aRun, aType, aName);
          if (aContextType != null)
          {
            IXsdType aGoverning = aGlobal.m_aType;
            final String sXsiType = XsdNodes.attrNS (aKid, XsdConstants.NS_XSI, "type");
            if (sXsiType != null)
              try
              {
                aGoverning = resolveInstanceType (aRun, aKid, sXsiType);
              }
              catch (final XsdInvalidException ex)
              {
                // keeps the global declaration's type
              }
            if (aGoverning != null && !XsdDerivation.derivesFrom (aGoverning, aContextType))
              throw XsdCompiler.invalid ("cvc-assess-elt",
                                         "element " +
                                                          aName +
                                                          ": governing type is not validly derived from its context-determined type");
          }
        }
        try
        {
          _validateAgainstGlobal (aRun, aGlobal, aKid, aScopes);
        }
        catch (final XsdInvalidException ex)
        {
          soft (aRun, ex, aKid);
        }
        continue;
      }
      // A strict wildcard demands that the match be assessed, so a name with
      // no declaration (and no xsi:type to supply one) is invalid. Attribution
      // is positional: if a lax or skip wildcard in the model also admits the
      // name, some parse assigns the child there and no strict assessment is
      // demanded.
      final boolean bHasXsiType = XsdNodes.attrNS (aKid, XsdConstants.NS_XSI, "type") != null;
      if (!bHasXsiType &&
          matchesAnyWildcard (aModel.m_aStrictWc, aName) &&
          !matchesAnyWildcard (aModel.m_aLaxWc, aName) &&
          !matchesAnyWildcard (aModel.m_aSkipWc, aName))
        throw XsdCompiler.invalid ("cvc-assess-elt", "element " + aName + " has no declaration to assess it against");
      // An xsi:type governs an element that no declaration governs (XSD 1.1
      // section 3.3.4.1, 1.0 section 3.3.4 clause 1.2, as for a lax wildcard
      // below): the element is validated against that type
      if (bHasXsiType && !matchesAnyWildcard (aModel.m_aLaxWc, aName))
      {
        try
        {
          validateAsType (aRun, resolveInstanceType (aRun, aKid, XsdNodes.attrNS (aKid, XsdConstants.NS_XSI, "type")), aKid);
        }
        catch (final XsdInvalidException ex)
        {
          soft (aRun, ex, aKid);
        }
        continue;
      }
      // Otherwise (skip/lax wildcard) accept as-is.
      // Accepting the element as-is is not the same as ignoring its contents:
      // XSD 1.0 section 3.3.4 clause 2 says an element a lax wildcard admits
      // but for which no declaration can be found is laxly assessed, and lax
      // assessment recurses. Only a processContents="skip" wildcard makes a
      // subtree opaque.
      if (matchesAnyWildcard (aModel.m_aLaxWc, aName) && !matchesAnyWildcard (aModel.m_aSkipWc, aName))
        _laxAssessSubtree (aRun, aKid, aScopes);
    }
  }

  /**
   * go-xslt <code>assessDeclaredChildren</code>: validate the children of an
   * element whose content model did not match, as far as their declarations
   * can be told by name.
   *
   * @return <code>true</code> if every child could be assigned
   */
  private static boolean _assessDeclaredChildren (@NonNull final XsdValidationRun aRun,
                                                  @NonNull final XsdComplexType aType,
                                                  @NonNull final ICommonsList <IXdmNode> aKids,
                                                  @NonNull final ICommonsMap <XsdName, KeyTable> aScopes)
  {
    final ChildModel aModel = aRun.childModelOf (aType);
    // The children up to the defect are attributed to their particles
    XsdElementDecl [] aAttributed = null;
    if (aModel.m_aSplit != null)
    {
      aAttributed = new XsdElementDecl [aKids.size ()];
      XsdDeclAttribution.attributeDecls (aRun.getSchema (), aModel, aKids, aAttributed);
    }
    boolean bAll = true;
    for (int i = 0; i < aKids.size (); i++)
    {
      final IXdmNode aKid = aKids.get (i);
      final XsdName aName = nameOf (aKid);
      XsdElementDecl aDecl = aModel.m_aDecls.get (aName);
      ICommonsList <String> aExtraFixed = aModel.m_aFixedsByName.get (aName);
      if (aAttributed != null && aModel.m_aSplit.contains (aName))
      {
        // Past the defect the declaration cannot be told
        aDecl = aAttributed[i];
        aExtraFixed = null;
      }
      if (aDecl == null)
      {
        bAll = false;
        continue;
      }
      try
      {
        validateElementAgainst (aRun, aDecl, aKid, aScopes, aExtraFixed);
      }
      catch (final XsdInvalidException ex)
      {
        soft (aRun, ex, aKid);
      }
    }
    return bAll;
  }

  /**
   * go-xslt <code>afterModelError</code> around <code>validateChildren</code>:
   * a content-model mismatch that was recorded still lets the declared children
   * and - when every child could be assigned - the element's own assertions be
   * checked.
   *
   * @return <code>true</code> if the content model did not match, which is
   *         recorded and finished; the caller is done with the element
   */
  private static boolean _validateChildrenOrMismatch (@NonNull final XsdValidationRun aRun,
                                                      @NonNull final XsdComplexType aType,
                                                      @NonNull final IXdmNode aElement,
                                                      @NonNull final ICommonsList <IXdmNode> aKids,
                                                      @NonNull final ICommonsMap <XsdName, KeyTable> aScopes)
  {
    try
    {
      _validateChildren (aRun, aType, aElement, aKids, aScopes);
      return false;
    }
    catch (final XsdErrorCollector.ModelMismatch ex)
    {
      if (_assessDeclaredChildren (aRun, aType, aKids, aScopes))
        _checkAsserts (aRun, aType, aElement, false);
      return true;
    }
  }

  /**
   * go-xslt <code>validateComplexContent</code>: validate an element against
   * a complex type. An abstract type is cvc-type.2. The attributes are
   * validated first (an error is recorded, the content is still checked).
   * Then, by content kind: empty content admits no children and no
   * non-whitespace text (under 1.1 no text at all), unless open content lets
   * wildcard children in; simple content admits no child elements, and the
   * text (or the declaration's default or fixed value for an element without
   * character or element children) is validated against the simple type;
   * element-only content admits no non-whitespace text and the children are
   * validated against the content model; mixed content validates the
   * children only. Last, the type's assertions are evaluated (after a
   * recorded content-model mismatch only if every child could still be
   * assigned a declaration).
   *
   * @param aRun
   *        The validation run.
   * @param aType
   *        The governing complex type.
   * @param aElement
   *        The element.
   * @param aScopes
   *        The key/unique tables in scope for the children.
   * @param aDecl
   *        The governing declaration, for its value constraint; may be
   *        <code>null</code>.
   * @throws XsdInvalidException
   *         if the element is not valid
   */
  private static void _validateComplexContent (@NonNull final XsdValidationRun aRun,
                                               @NonNull final XsdComplexType aType,
                                               @NonNull final IXdmNode aElement,
                                               @NonNull final ICommonsMap <XsdName, KeyTable> aScopes,
                                               @Nullable final XsdElementDecl aDecl)
  {
    if (aType.m_bAbstract)
      throw XsdCompiler.invalid ("cvc-type.2", "type is abstract and cannot be used directly");
    try
    {
      XsdAttributeValidator.validateAttributes (aRun, aType, aElement);
    }
    catch (final XsdInvalidException ex)
    {
      soft (aRun, ex, aElement);
    }
    final ICommonsList <IXdmNode> aKids = _childElements (aElement);
    switch (aType.m_eKind)
    {
      case EMPTY:
        // An empty content type opened by appliesToEmpty admits wildcard
        // children; character data stays forbidden
        if (aRun.getSchema ().effectiveOpenContent (aType) != null)
        {
          if (_hasNonWSText (aElement))
            throw XsdCompiler.invalid ("cvc-complex-type.2.1", "open empty content admits no character data");
          if (_validateChildrenOrMismatch (aRun, aType, aElement, aKids, aScopes))
            return;
          break;
        }
        if (!aKids.isEmpty () || _hasNonWSText (aElement))
          throw XsdCompiler.invalid ("cvc-complex-type.2.1", "element must be empty");
        // cvc-complex-type 2.1 (1.1: 1.1) forbids every character information
        // item in empty content, white space included, in both versions (no
        // 1.0 case of the W3C suite asks for tolerance)
        if (_elementHasAnyText (aElement))
          throw XsdCompiler.invalid ("cvc-complex-type.2.1", "empty content admits no character data at all");
        break;
      case SIMPLE:
        if (!aKids.isEmpty ())
          throw XsdCompiler.invalid ("cvc-complex-type.2.2", "simple content must not contain child elements");
        if (aType.m_aSimpleType != null)
        {
          final String sText = _effectiveSimpleText (aRun, aDecl, aElement, aType.m_aSimpleType);
          XsdSimpleTypeValidator.validateIn (aType.m_aSimpleType, sText, aElement, aRun.getSchema ().getVersion ());
          aRun.noteSuppliedText (aDecl, aElement);
          aRun.annotateAssertType (aElement, aType.m_aSimpleType);
          aRun.noteIDValues (aType.m_aSimpleType, sText, _idBindingParent (aElement), aElement);
        }
        break;
      case ELEMENT_ONLY:
        if (_hasNonWSText (aElement))
          throw XsdCompiler.invalid ("cvc-complex-type.2.3", "element-only content must not contain character data");
        // A model such as <xs:sequence/> is the empty {content type} per the
        // mapping rules (how it is written, not what it matches), so white
        // space is not allowed there either, in both versions. With element
        // children the model itself says no.
        if (aKids.isEmpty () &&
            _elementHasAnyText (aElement) &&
            aRun.getSchema ().effectiveOpenContent (aType) == null &&
            XsdComponentChecks.isEmptyContentType (aType))
          throw XsdCompiler.invalid ("cvc-complex-type.2.1", "empty content admits no character data at all");
        if (_validateChildrenOrMismatch (aRun, aType, aElement, aKids, aScopes))
          return;
        break;
      default:
        if (_validateChildrenOrMismatch (aRun, aType, aElement, aKids, aScopes))
          return;
        break;
    }
    _checkAsserts (aRun, aType, aElement, false);
  }

  /**
   * go-xslt <code>validateComplex</code> with its assertion bookkeeping:
   * validate an element against a complex type (see
   * {@link #_validateComplexContent}). For an XSD 1.1 schema with assertions,
   * the run is told when an element with assertions is open, so that it can
   * drop the recorded types of simple-typed nodes that no assertion can read
   * any more.
   *
   * @param aRun
   *        The validation run.
   * @param aType
   *        The governing complex type.
   * @param aElement
   *        The element.
   * @param aScopes
   *        The key/unique tables in scope for the children.
   * @param aDecl
   *        The governing declaration, for its value constraint; may be
   *        <code>null</code>.
   * @throws XsdInvalidException
   *         if the element is not valid
   */
  private static void _validateComplex (@NonNull final XsdValidationRun aRun,
                                        @NonNull final XsdComplexType aType,
                                        @NonNull final IXdmNode aElement,
                                        @NonNull final ICommonsMap <XsdName, KeyTable> aScopes,
                                        @Nullable final XsdElementDecl aDecl)
  {
    // Fast path: no types are recorded without assertions in the schema
    if (!aRun.isAssertTypesRecorded ())
    {
      _validateComplexContent (aRun, aType, aElement, aScopes, aDecl);
      return;
    }
    final boolean bAsserted = aRun.childModelOf (aType).m_aAsserts.isNotEmpty ();
    if (bAsserted)
      aRun.enterAssertedElement ();
    try
    {
      _validateComplexContent (aRun, aType, aElement, aScopes, aDecl);
    }
    finally
    {
      aRun.leaveComplexElement (bAsserted);
    }
  }

  /**
   * go-xslt <code>idBindingParent</code>: the element an ID carried as the
   * content of an element binds to, or <code>null</code> for the document
   * element: with no parent element the ID binds nothing at all - it
   * establishes no binding an IDREF could resolve against.
   */
  @Nullable
  private static IXdmNode _idBindingParent (@NonNull final IXdmNode aElement)
  {
    final IXdmNode aParent = aElement.getParent ();
    return aParent != null && aParent.isElement () ? aParent : null;
  }

  /**
   * go-xslt <code>validateAgainstType</code>: validate an element against its
   * governing type (xsi:type, conditional type assignment and substitution
   * already resolved) and record that type as the element's annotation. For
   * a simple type, attributes other than the four xsi ones (xsi:type, xsi:nil
   * and the two schema location hints) are cvc-type.3.1.1
   * and child elements cvc-type.3.1.2; the text (or the declaration's default
   * or fixed value for an element without character or element children) is
   * validated against the type and its ID values are noted. A complex type is
   * validated with {@link #_validateComplex}.
   *
   * @param aRun
   *        The validation run.
   * @param aType
   *        The governing type; <code>null</code> gives no verdict.
   * @param aElement
   *        The element.
   * @param aScopes
   *        The key/unique tables in scope for the children.
   * @param aDecl
   *        The governing declaration, for its value constraint; may be
   *        <code>null</code>.
   * @throws XsdInvalidException
   *         if the element is not valid
   * @throws XsdUnsupportedException
   *         if there is no type to assess the element against
   */
  private static void _validateAgainstType (@NonNull final XsdValidationRun aRun,
                                            @Nullable final IXsdType aType,
                                            @NonNull final IXdmNode aElement,
                                            @NonNull final ICommonsMap <XsdName, KeyTable> aScopes,
                                            @Nullable final XsdElementDecl aDecl)
  {
    // Every element reaches its governing type here, with xsi:type,
    // conditional type assignment and substitution already resolved - the one
    // place the node annotation can learn what a node was actually assessed
    // against (a no-op unless phase V6 enabled it)
    aRun.noteNodeType (aElement, aType);
    if (aType instanceof final XsdSimpleType aST)
    {
      final int nAttrs = aElement.getAttributeCount ();
      for (int i = 0; i < nAttrs; i++)
      {
        final IXdmNode aAttr = aElement.getAttributeAtIndex (i);
        // cvc-type.3.1.1: only the four xsi attributes, no xml:* attribute
        if (XsdAttributeValidator.isExemptAttribute (aAttr.getName ().namespaceUri (), aAttr.getName ().localName ()))
          continue;
        throw XsdCompiler.invalid ("cvc-type.3.1.1",
                                   "attribute " + aAttr.getName ().localName () + " not allowed on a simple-typed element");
      }
      if (_hasChildElements (aElement))
        throw XsdCompiler.invalid ("cvc-type.3.1.2", "simple-typed element must not have child elements");
      final String sText = _effectiveSimpleText (aRun, aDecl, aElement, aST);
      XsdSimpleTypeValidator.validateIn (aST, sText, aElement, aRun.getSchema ().getVersion ());
      aRun.noteSuppliedText (aDecl, aElement);
      aRun.annotateAssertType (aElement, aST);
      aRun.noteIDValues (aST, sText, _idBindingParent (aElement), aElement);
      return;
    }
    if (aType instanceof final XsdComplexType aCT)
    {
      _validateComplex (aRun, aCT, aElement, aScopes, aDecl);
      return;
    }
    throw new XsdUnsupportedException ("element " + nameOf (aElement) + " has no type to be assessed against");
  }

  /**
   * go-xslt <code>assessNilledComplex</code>: the complex type checks for a
   * nilled element. XSD 1.1 cvc-complex-type (3.4.4.2) waives only its clause
   * 1, the content: the attributes (clauses 2 to 4) and the assertions (clause
   * 6) apply as to any element, with an empty <code>$value</code>
   * (cvc-assertion 2.3.2). While the attributes are assessed the element counts
   * as an open asserted element, so that the assertions see them typed; an
   * attribute error is collected and the assertions are still evaluated, as on
   * any element.
   */
  private static void _assessNilledComplex (@NonNull final XsdValidationRun aRun,
                                            @NonNull final XsdComplexType aType,
                                            @NonNull final IXdmNode aElement)
  {
    // Fast path: no assertions in the schema (always so in 1.0)
    if (!aRun.isAssertTypesRecorded () || aRun.childModelOf (aType).m_aAsserts.isEmpty ())
    {
      XsdAttributeValidator.validateAttributes (aRun, aType, aElement);
      return;
    }
    aRun.enterAssertedElement ();
    try
    {
      try
      {
        XsdAttributeValidator.validateAttributes (aRun, aType, aElement);
      }
      catch (final XsdInvalidException ex)
      {
        soft (aRun, ex, aElement);
      }
      _checkAsserts (aRun, aType, aElement, true);
    }
    finally
    {
      aRun.leaveComplexElement (true);
    }
  }

  /**
   * go-xslt <code>assessNilledElement</code>: the type checks that survive
   * xsi:nil="true": the type must not be abstract (cvc-type.2), then the
   * attribute assessment (cvc-type 3.1.1 for simple types, the full attribute
   * rules for complex ones) and, in 1.1, the complex type's assertions. Content
   * and value-constraint checks are waived.
   */
  private static void _assessNilledElement (@NonNull final XsdValidationRun aRun,
                                            @Nullable final IXsdType aType,
                                            @NonNull final IXdmNode aElement)
  {
    // A nilled element keeps its declared type annotation - only the value
    // checks are waived, so the annotation is as real as any other element's
    aRun.noteNodeType (aElement, aType);
    if (aType instanceof XsdSimpleType)
    {
      final int nAttrs = aElement.getAttributeCount ();
      for (int i = 0; i < nAttrs; i++)
      {
        final IXdmNode aAttr = aElement.getAttributeAtIndex (i);
        // cvc-type.3.1.1: only the four xsi attributes, no xml:* attribute
        if (XsdAttributeValidator.isExemptAttribute (aAttr.getName ().namespaceUri (), aAttr.getName ().localName ()))
          continue;
        throw XsdCompiler.invalid ("cvc-type.3.1.1",
                                   "attribute " + aAttr.getName ().localName () + " not allowed on a simple-typed element");
      }
    }
    else
      if (aType instanceof final XsdComplexType aCT)
      {
        if (aCT.m_bAbstract)
          throw XsdCompiler.invalid ("cvc-type.2", "type is abstract and cannot be used directly");
        _assessNilledComplex (aRun, aCT, aElement);
      }
  }

  /**
   * The body of {@link #validateElementAgainst} without the location stamp.
   * In order:
   * <ol>
   * <li>The governing type: an <code>xsi:type</code> is resolved
   * (cvc-elt.4.2) and must be validly derived from the declared type, by no
   * method the element's {disallowed substitutions} or the declared complex
   * type's {prohibited substitutions} block (cvc-elt.4.3). Without
   * <code>xsi:type</code> an XSD 1.1 type alternative may replace the
   * declared type.</li>
   * <li><code>xsi:nil</code> (any value) on a non-nillable declaration is
   * cvc-elt.3.1. A nilled element must have no content (cvc-elt.3.2.1;
   * under 1.1 not even whitespace text) and no fixed value constraint
   * (cvc-elt.3.2.2). Its type must not be abstract (cvc-type.2); its
   * attributes and, in 1.1, its assertions (with an empty
   * <code>$value</code>) are assessed instead of the type, it is recorded as
   * nilled, and the identity constraints of the declaration still apply
   * (cvc-elt clause 6).</li>
   * <li>The key and unique tables of the declaration's identity constraints
   * are built over the element and added to the scopes passed to the
   * descendants.</li>
   * <li>An element that is not nilled is validated against the governing
   * type, one level deeper in the run's depth count.</li>
   * <li>Value constraints: an element with a fixed value must have no element
   * children (cvc-elt.5.2.2.1); the value constraint that supplies the content
   * of an element with xsi:type must be a valid default for that type
   * (cvc-elt.5.1.1); an element without element children
   * but with character children (whitespace only included) must equal the
   * fixed value in the value space of its simple content type, or that of one
   * of <code>aExtraFixed</code> (cvc-elt.5.2.2.2). Absent content is not
   * compared here.</li>
   * <li>The declaration's keyrefs are checked against the tables whose scope
   * is this element.</li>
   * </ol>
   *
   * @param aRun
   *        The validation run.
   * @param aDecl
   *        The declaration.
   * @param aElement
   *        The instance element.
   * @param aScopes
   *        The key/unique tables in scope; not modified.
   * @param aExtraFixed
   *        Further acceptable fixed values; may be <code>null</code>.
   * @throws XsdInvalidException
   *         if the element is not valid
   */
  private static void _validateElementAgainstImpl (@NonNull final XsdValidationRun aRun,
                                                   @NonNull final XsdElementDecl aDecl,
                                                   @NonNull final IXdmNode aElement,
                                                   @NonNull final ICommonsMap <XsdName, KeyTable> aScopes,
                                                   @Nullable final ICommonsList <String> aExtraFixed)
  {
    aRun.noteNodeDeclaration (aElement, aDecl);
    IXsdType aType = aDecl.m_aType;
    final String sXsiType = XsdNodes.attrNS (aElement, XsdConstants.NS_XSI, "type");
    if (sXsiType != null)
    {
      final IXsdType aXsiType = resolveInstanceType (aRun, aElement, sXsiType);
      // The xsi:type overrides the selected type definition (1.1 cvc-elt.4):
      // the type that the XSD 1.1 type alternatives select, else the declared
      // type (1.0 cvc-elt.4.3)
      IXsdType aSelected = aDecl.m_aType;
      final IXsdType aAlternative = _selectAlternativeType (aRun, aDecl, aElement);
      if (aAlternative != null)
        aSelected = aAlternative;
      // cvc-elt.4.3: an xsi:type must be validly derived from the selected
      // type
      if (aSelected != null && !XsdDerivation.derivesFrom (aXsiType, aSelected))
        throw XsdCompiler.invalid ("cvc-elt.4.3",
                                   "xsi:type is not derived from the declared type of " + aDecl.m_aName);
      // @block on the element forbids xsi:type substitution by a blocked
      // derivation method (restriction/extension). cvc-elt.4.3 tests the
      // element's {disallowed substitutions} together with the selected
      // type's {prohibited substitutions} - a complex type's @block bars
      // substitution by that method just as the element's own @block does.
      ICommonsSet <String> aBlocked = aDecl.m_aBlocked;
      if (aSelected instanceof final XsdComplexType aSelectedCT && !aSelectedCT.m_aBlock.isEmpty ())
      {
        aBlocked = new CommonsHashSet <> (aDecl.m_aBlocked);
        aBlocked.addAll (aSelectedCT.m_aBlock);
      }
      if (!aBlocked.isEmpty () && aXsiType != aSelected)
        for (final String sMethod : XsdDerivation.derivationMethodsTo (aXsiType, aSelected))
          if (aBlocked.contains (sMethod))
            throw XsdCompiler.invalid ("cvc-elt.4.3",
                                       "xsi:type substitution by " + sMethod + " is blocked on " + aDecl.m_aName);
      aType = aXsiType;
    }
    else
    {
      final IXsdType aAlternative = _selectAlternativeType (aRun, aDecl, aElement);
      if (aAlternative != null)
        aType = aAlternative; // XSD 1.1 conditional type assignment
    }
    boolean bNilled = false;
    if (XsdNodes.attrNS (aElement, XsdConstants.NS_XSI, "nil") != null)
    {
      // cvc-elt.3.1: xsi:nil may appear only on a nillable element - its value
      // does not matter
      if (!aDecl.m_bNillable)
        throw XsdCompiler.invalid ("cvc-elt.3.1", "element " + aDecl.m_aName + " is not nillable");
      // cvc-elt.3.2: on a nillable element xsi:nil is false or true, an
      // xs:boolean (white space collapsed); any other value satisfies none of
      // the clauses
      final String sNil = XsdWhiteSpace.collapse (XsdNodes.attrNS (aElement, XsdConstants.NS_XSI, "nil"));
      if (!"true".equals (sNil) && !"1".equals (sNil) && !"false".equals (sNil) && !"0".equals (sNil))
        throw XsdCompiler.invalid ("cvc-elt.3.2", "xsi:nil " + XsdLexHelper.quote (sNil) + " is not a valid xs:boolean");
      if (isNilled (aElement))
      {
        // cvc-elt.3.2.1 (1.1: 3.2.3.1) demands no character children at all,
        // white space included, in both versions
        if (hasValueConstraintContent (aElement))
          throw XsdCompiler.invalid ("cvc-elt.3.2.1", "nilled element " + aDecl.m_aName + " must be empty");
        // cvc-elt.3.2.2: a nilled element must not carry a fixed value constraint
        if (aDecl.m_bHasFixed)
          throw XsdCompiler.invalid ("cvc-elt.3.2.2",
                                     "nilled element " + aDecl.m_aName + " has a fixed value constraint");
        bNilled = true;
      }
    }

    // A keyref resolves against the node table of the referenced constraint
    // at this element: its own table, and those of the scope elements below,
    // which the run records while this element is open (section 3.11.5)
    int [] aFirstRecorded = null;
    if (!aDecl.m_aConstraints.isEmpty ())
    {
      aFirstRecorded = new int [aDecl.m_aConstraints.size ()];
      for (int i = 0; i < aFirstRecorded.length; i++)
      {
        final XsdIdentityConstraint aConstraint = aDecl.m_aConstraints.get (i);
        if ("keyref".equals (aConstraint.m_sKind))
          aFirstRecorded[i] = aRun.openKeyrefHost (aConstraint.m_aRefer);
      }
    }
    try
    {
      ICommonsMap <XsdName, KeyTable> aChildScopes = aScopes;
      final ICommonsMap <XsdName, KeyTable> aOwnScopes = new CommonsHashMap <> ();
      if (aFirstRecorded != null)
      {
        aChildScopes = new CommonsHashMap <> (aScopes);
        for (final XsdIdentityConstraint aConstraint : aDecl.m_aConstraints)
        {
          if ("keyref".equals (aConstraint.m_sKind))
            continue;
          final KeyTable aTable = XsdIdentityValidator.buildKeyTable (aRun, aConstraint, aElement);
          aChildScopes.put (aConstraint.m_aName, aTable);
          aOwnScopes.put (aConstraint.m_aName, aTable);
          aRun.recordKeyTable (aConstraint.m_aName, aElement, aTable);
        }
      }

      if (bNilled)
      {
        // cvc-type still applies to a nilled element - only the value checks
        // are waived - and so do the identity constraints of its declaration
        // (cvc-elt clause 6), in 1.0 and 1.1. The fixed-value checks below do
        // not concern it: cvc-elt.3.2.2 left no fixed value.
        _assessNilledElement (aRun, aType, aElement);
        // The element is nilled and its type accepts it: record the XDM
        // [nilled] property for the in-place annotation path. It keeps its type
        // annotation - nilled says the element has no value, not that it has no
        // type.
        aRun.noteNodeNilled (aElement);
      }
      else
      {
        aRun.enterElement ();
        try
        {
          _validateAgainstType (aRun, aType, aElement, aChildScopes, aDecl);
        }
        finally
        {
          aRun.leaveElement ();
        }
      }

      // cvc-elt.5.2.2.2: an element with a fixed value constraint and simple
      // content must have that exact value (compared in the type's value space).
      // When the content model holds several same-named declarations with
      // different fixed values, matching any of them is enough. cvc-elt.5.2.2.1:
      // an element with a fixed value must have no element children at all,
      // whatever its type (an element-only one can govern it through xsi:type or
      // a type alternative) - the fixed value is the whole content.
      if (aDecl.m_bHasFixed && _hasChildElements (aElement))
        throw XsdCompiler.invalid ("cvc-elt.5.2.2.1",
                                   "element " + aDecl.m_aName.local () + " has a fixed value and must have no element children");
      // cvc-elt.5.1.1: where the value constraint supplies the content and
      // xsi:type the type, the one must be a valid default for the other (a type
      // alternative is no instance-specified type)
      if (sXsiType != null &&
          (aDecl.m_bHasFixed || aDecl.m_bHasDefault) &&
          !bNilled &&
          !hasValueConstraintContent (aElement) &&
          !_isValidDefaultFor (aRun, aDecl, aType, aElement))
        throw XsdCompiler.invalid ("cvc-elt.5.1.1",
                                   "the value constraint of element " +
                                                    aDecl.m_aName.local () +
                                                    " is not a valid default for its xsi:type");
      // The clause has a case for simple content (compared by value, white space
      // normalised as the type says) and one for mixed content (the initial value
      // must match as it is written); xsi:type can also bring in an element-only
      // type, whose white space is not compared with anything
      final XsdSimpleType aST = XsdComponentParser.simpleContentType (aType);
      if (aDecl.m_bHasFixed &&
          (aST != null || (aType instanceof final XsdComplexType aCT && aCT.m_eKind == EXsdContentKind.MIXED)) &&
          !_hasChildElements (aElement) &&
          _elementHasAnyText (aElement))
      {
        final String sContent = elementText (aElement);
        boolean bEqual = _fixedMatches (aST,
                                        sContent,
                                        aElement,
                                        aDecl.m_sFixed,
                                        aDecl.m_aValueConstraintScope,
                                        aRun.getSchema ().getVersion ());
        if (aExtraFixed != null)
          for (final String sAlt : aExtraFixed)
            bEqual = bEqual || _fixedMatches (aST, sContent, null, sAlt, null, aRun.getSchema ().getVersion ());
        if (!bEqual)
          throw XsdCompiler.invalid ("cvc-elt.5.2.2.2", "element " + aDecl.m_aName.local () + " must equal its fixed value");
      }

      if (aFirstRecorded != null)
        for (int i = 0; i < aFirstRecorded.length; i++)
        {
          final XsdIdentityConstraint aConstraint = aDecl.m_aConstraints.get (i);
          if ("keyref".equals (aConstraint.m_sKind))
            XsdIdentityValidator.checkKeyref (aRun, aConstraint, aElement, aOwnScopes, aFirstRecorded[i]);
        }
    }
    finally
    {
      if (aFirstRecorded != null)
        for (final XsdIdentityConstraint aConstraint : aDecl.m_aConstraints)
          if ("keyref".equals (aConstraint.m_sKind))
            aRun.closeKeyrefHost (aConstraint.m_aRefer);
    }
  }

  /**
   * go-xslt <code>validDefaultFor</code>: whether the value constraint of a
   * declaration is a valid default for the type the element names with
   * xsi:type (Element Default Valid (Immediate): 1.0 3.3.6, 1.1 3.3.6.2), as far
   * as validating the element against the type has not decided it: that the
   * value is valid for simple content was checked there, and so was that the
   * particle of a mixed type is emptiable, since the element matched it without
   * children. Element-only and empty content are no valid default; an atomic
   * value must be in the lexical space as it stands, without the normalisation
   * the element's own content gets (" x " is no xs:token).
   */
  private static boolean _isValidDefaultFor (@NonNull final XsdValidationRun aRun,
                                             @NonNull final XsdElementDecl aDecl,
                                             @Nullable final IXsdType aType,
                                             @NonNull final IXdmNode aElement)
  {
    if (aType instanceof final XsdComplexType aCT && aCT.m_eKind != EXsdContentKind.SIMPLE)
      return aCT.m_eKind == EXsdContentKind.MIXED;
    // For a list or union the answer of the validation is kept
    final XsdSimpleType aST = XsdComponentParser.simpleContentType (aType);
    if (aST == null || aST == XsdSimpleType.ABSENT || aST.m_eVariety != EXsdVariety.ATOMIC)
      return true;
    final String sValue = constraintText (aRun, aDecl, aElement);
    return XsdWhiteSpace.apply (aST.effectiveWhiteSpace (), sValue).equals (sValue);
  }

  /**
   * Whether element content equals a fixed value: in the value space of the
   * simple content type if there is one, otherwise (mixed content, cvc-elt
   * 5.2.2.2.1) as written, without normalisation.
   */
  private static boolean _fixedMatches (@Nullable final XsdSimpleType aType,
                                        @NonNull final String sContent,
                                        @Nullable final IXdmNode aContentAt,
                                        @NonNull final String sFixed,
                                        @Nullable final IXdmNode aFixedScope,
                                        @NonNull final EXsdVersion eVersion)
  {
    if (aType != null)
      return XsdSimpleTypeValidator.fixedEqual (aType, sContent, aContentAt, sFixed, aFixedScope, eVersion);
    return sContent.equals (sFixed);
  }

  /**
   * go-xslt <code>validateElementAgainst</code>: validate an element against
   * an element declaration, honouring xsi:type, xsi:nil and the declaration's
   * identity constraints.
   *
   * @param aRun
   *        The validation run.
   * @param aDecl
   *        The declaration.
   * @param aElement
   *        The instance element.
   * @param aScopes
   *        The key/unique tables in scope for keyref resolution.
   * @param aExtraFixed
   *        Fixed values of further same-named declarations of the content
   *        model; may be <code>null</code>.
   * @throws XsdInvalidException
   *         if the element is not valid; the error carries the location of the
   *         innermost failing element
   */
  static void validateElementAgainst (@NonNull final XsdValidationRun aRun,
                                      @NonNull final XsdElementDecl aDecl,
                                      @NonNull final IXdmNode aElement,
                                      @NonNull final ICommonsMap <XsdName, KeyTable> aScopes,
                                      @Nullable final ICommonsList <String> aExtraFixed)
  {
    try
    {
      _validateElementAgainstImpl (aRun, aDecl, aElement, aScopes, aExtraFixed);
    }
    catch (final XsdInvalidException ex)
    {
      throw _stamp (ex, aElement);
    }
  }

  /**
   * go-xslt <code>validateElement</code>: validate a top-level (document)
   * element against its global declaration, or "as a type" when it has no
   * declaration but an explicit xsi:type.
   *
   * @param aRun
   *        The validation run.
   * @param aElement
   *        The document element.
   * @throws XsdInvalidException
   *         if the element is not valid
   */
  static void validateElement (@NonNull final XsdValidationRun aRun, @NonNull final IXdmNode aElement)
  {
    try
    {
      final XsdName aName = nameOf (aElement);
      final XsdElementDecl aDecl = aRun.getSchema ().m_aElements.get (aName);
      if (aDecl == null)
      {
        // A document element with no governing declaration may still be
        // assessed against an explicit xsi:type (validation "as a type")
        final String sXsiType = XsdNodes.attrNS (aElement, XsdConstants.NS_XSI, "type");
        if (sXsiType != null)
        {
          final IXsdType aType = resolveInstanceType (aRun, aElement, sXsiType);
          aRun.enterElement ();
          try
          {
            _validateAgainstType (aRun, aType, aElement, new CommonsHashMap <> (), null);
          }
          finally
          {
            aRun.leaveElement ();
          }
          return;
        }
        throw XsdCompiler.invalid ("cvc-elt.1", "element " + aName + " is not declared");
      }
      if (aDecl.m_bAbstract)
        throw XsdCompiler.invalid ("cvc-elt.2", "abstract element " + aName + " cannot appear directly");
      _validateElementAgainstImpl (aRun, aDecl, aElement, new CommonsHashMap <> (), null);
    }
    catch (final XsdInvalidException ex)
    {
      throw _stamp (ex, aElement);
    }
  }

  /**
   * Validate an element against a type ("validation as a type", the
   * <code>[xsl:]type</code> episode of the bridge), the same assessment
   * {@link #validateElement} makes for an undeclared element with an
   * <code>xsi:type</code>.
   *
   * @param aRun
   *        The validation run.
   * @param aType
   *        The type the element is assessed against.
   * @param aElement
   *        The element.
   * @throws XsdInvalidException
   *         if the element is not valid
   */
  static void validateAsType (@NonNull final XsdValidationRun aRun,
                              @NonNull final IXsdType aType,
                              @NonNull final IXdmNode aElement)
  {
    try
    {
      aRun.enterElement ();
      try
      {
        _validateAgainstType (aRun, aType, aElement, new CommonsHashMap <> (), null);
      }
      finally
      {
        aRun.leaveElement ();
      }
    }
    catch (final XsdInvalidException ex)
    {
      throw _stamp (ex, aElement);
    }
  }

  /**
   * go-xslt <code>checkLateHints</code>: enforce XSD 1.0's rule on where
   * schema location hints may appear (Structures section 4.3.2): an
   * xsi:schemaLocation or xsi:noNamespaceSchemaLocation on an element is an
   * error when an element or attribute in a namespace it addresses already
   * appeared before that element within the validation root. A hint that
   * repeats a namespace and location given earlier names nothing new and is no
   * error. XSD 1.1 dropped the rule, so it is a no-op there.
   *
   * @param aSchema
   *        The schema (for its version).
   * @param aRoot
   *        The validation root.
   * @return The error, or <code>null</code> if there is none.
   */
  @Nullable
  static XsdError checkLateHints (@NonNull final XsdSchema aSchema, @NonNull final IXdmNode aRoot)
  {
    if (aSchema.isXsd11 ())
      return null;
    // Optimisation: a hint on the validation root itself comes before everything and is never an
    // error, so without any xsi attribute below the document element (recorded by the parser)
    // there is nothing to check
    if (aRoot.getRoot () instanceof final XdmDocumentNode aDoc &&
        aDoc.getHasDescendantAttributeNamespace (XsdConstants.NS_XSI).isFalse ())
      return null;
    final ICommonsSet <String> aSeen = new CommonsHashSet <> (); // namespaces of the elements and attributes so far
    final ICommonsSet <String> aHinted = new CommonsHashSet <> (); // {namespace, location} pairs hinted so far
    final ICommonsList <IXdmNode> aStack = new CommonsArrayList <> ();
    // The namespace added to aSeen last: most elements and attributes are in
    // the namespace of the previous one, which needs no second hash lookup
    String sLastSeen = null;
    aStack.add (aRoot);
    while (aStack.isNotEmpty ())
    {
      final IXdmNode aEl = aStack.removeLast ();
      final String sSchemaLocation = XsdNodes.attrNS (aEl, XsdConstants.NS_XSI, "schemaLocation");
      final String sNoNS = XsdNodes.attrNS (aEl, XsdConstants.NS_XSI, "noNamespaceSchemaLocation");
      // Fast path: the lists are only needed for an element with a hint
      final ICommonsList <String> aAddressedNS = sSchemaLocation == null && sNoNS == null ? null
                                                                                          : new CommonsArrayList <> ();
      final ICommonsList <String> aAddressedLoc = aAddressedNS == null ? null : new CommonsArrayList <> ();
      if (sSchemaLocation != null)
      {
        final ICommonsList <String> aFields = XsdLexHelper.xmlFields (sSchemaLocation);
        for (int i = 0; i + 1 < aFields.size (); i += 2)
        {
          aAddressedNS.add (aFields.get (i));
          aAddressedLoc.add (aFields.get (i + 1));
        }
      }
      if (sNoNS != null)
      {
        aAddressedNS.add ("");
        aAddressedLoc.add (XmlWhitespace.trimXmlWhitespace (sNoNS));
      }
      final int nAddressed = aAddressedNS == null ? 0 : aAddressedNS.size ();
      for (int i = 0; i < nAddressed; i++)
      {
        final String sNS = aAddressedNS.get (i);
        final boolean bFirst = aHinted.add (sNS + "\u0000" + aAddressedLoc.get (i));
        if (bFirst && aSeen.contains (sNS))
          return new XsdError (aEl.getLine (),
                               aEl.getColumn (),
                               "",
                               "a schema location hint for namespace " +
                                     XsdLexHelper.quote (sNS) +
                                     " comes after an element or attribute in that namespace (XSD 1.0 section 4.3.2)",
                               "",
                               elementPath (aEl),
                               "",
                               "");
      }
      final String sElementNS = aEl.getName ().namespaceUri ();
      if (!sElementNS.equals (sLastSeen))
      {
        aSeen.add (sElementNS);
        sLastSeen = sElementNS;
      }
      final int nAttrs = aEl.getAttributeCount ();
      for (int i = 0; i < nAttrs; i++)
      {
        final String sAttrNS = aEl.getAttributeAtIndex (i).getName ().namespaceUri ();
        if (!sAttrNS.equals (sLastSeen))
        {
          aSeen.add (sAttrNS);
          sLastSeen = sAttrNS;
        }
      }
      for (int i = aEl.getChildCount () - 1; i >= 0; i--)
      {
        final IXdmNode aChild = aEl.getChildAtIndex (i);
        if (aChild.isElement ())
          aStack.add (aChild);
      }
    }
    return null;
  }

  /**
   * go-xslt <code>hintDocs</code>: read the schema documents referenced by the
   * document element's xsi:schemaLocation / xsi:noNamespaceSchemaLocation. A
   * hint that cannot be read is ignored, and so is one that names a document
   * of the compiled set (it adds nothing; a document the compile read is not
   * read again). The locations resolve against the schema's base directory, or
   * the instance's own directory when the schema has none (the empty schema
   * set).
   */
  @NonNull
  private static ICommonsList <XsdSchemaSource> _hintDocs (@NonNull final XsdSchema aSchema,
                                                           @NonNull final IXdmNode aRoot,
                                                           @Nullable final Path aInstanceDir)
  {
    final ICommonsList <XsdSchemaSource> ret = new CommonsArrayList <> ();
    final Path aBaseDir = aSchema.m_aBaseDir != null ? aSchema.m_aBaseDir : aInstanceDir;
    if (aBaseDir == null)
      return ret;
    final ICommonsList <String> aLocations = new CommonsArrayList <> ();
    final String sSchemaLocation = XsdNodes.attrNS (aRoot, XsdConstants.NS_XSI, "schemaLocation");
    if (sSchemaLocation != null)
    {
      final ICommonsList <String> aFields = XsdLexHelper.xmlFields (sSchemaLocation);
      for (int i = 0; i + 1 < aFields.size (); i += 2)
        aLocations.add (aFields.get (i + 1)); // a known namespace may still gain declarations
    }
    final String sNoNS = XsdNodes.attrNS (aRoot, XsdConstants.NS_XSI, "noNamespaceSchemaLocation");
    if (sNoNS != null)
      aLocations.add (XmlWhitespace.trimXmlWhitespace (sNoNS));
    for (final String sLocation : aLocations)
    {
      final Path aPath = XsdFileAccess.resolveLocation (aBaseDir, sLocation);
      if (aPath == null)
        continue;
      // Fast path: a document the compile read itself is part of the compiled
      // set (not for the empty schema set, where it becomes the entry document)
      if (aSchema.m_aSourceDocs.isNotEmpty () && aSchema.m_aLoadedDocs.containsKey (aPath))
        continue;
      final byte [] aBytes = aSchema.m_aFileAccess.readFile (aPath);
      if (aBytes == null)
        continue; // hints are hints
      final XsdSchemaSource aSource = XsdSchemaSource.ofBytes (aBytes, aPath, aPath.getParent ());
      if (!aSchema.isCompiledDocument (aSource.getContentKey ()))
        ret.add (aSource);
    }
    return ret;
  }

  /**
   * The number of nested element levels of a tree, the root counting as one,
   * by an iterative depth-first walk over the elements: the stack holds the
   * open elements and, per element, the index of the next child to look at, so
   * nothing is allocated per element. The walk stops as soon as the depth
   * exceeds {@link XsdValidationRun#MAX_DEPTH_BIG_STACK}, the largest depth
   * that is validated at all.
   *
   * @param aRoot
   *        The root element.
   * @return The depth, or a value above
   *         {@link XsdValidationRun#MAX_DEPTH_BIG_STACK} if it is deeper.
   */
  @VisibleForTesting
  static int elementDepth (@NonNull final IXdmNode aRoot)
  {
    IXdmNode [] aOpen = new IXdmNode [64];
    int [] aNextChild = new int [64];
    int nTop = 0;
    aOpen[0] = aRoot;
    int nMaxDepth = 1;
    while (nTop >= 0)
    {
      final IXdmNode aCur = aOpen[nTop];
      final int nCount = aCur.getChildCount ();
      int i = aNextChild[nTop];
      while (i < nCount && !aCur.getChildAtIndex (i).isElement ())
        i++;
      if (i >= nCount)
      {
        aOpen[nTop] = null;
        nTop--;
        continue;
      }
      aNextChild[nTop] = i + 1;
      nTop++;
      if (nTop == aOpen.length)
      {
        aOpen = Arrays.copyOf (aOpen, nTop * 2);
        aNextChild = Arrays.copyOf (aNextChild, nTop * 2);
      }
      aOpen[nTop] = aCur.getChildAtIndex (i);
      aNextChild[nTop] = 0;
      if (nTop + 1 > nMaxDepth)
      {
        nMaxDepth = nTop + 1;
        if (nMaxDepth > XsdValidationRun.MAX_DEPTH_BIG_STACK)
          return nMaxDepth;
      }
    }
    return nMaxDepth;
  }

  /**
   * The element depth of a subtree for the choice of the stack in
   * {@link #validateRoot(XsdValidationRun, IXdmNode, BiConsumer)}, from the
   * maximum element depth the tree builder recorded for the document where it
   * is known ({@link XdmDocumentNode#getMaxElementDepth()}), else from
   * {@link #elementDepth(IXdmNode)}. The recorded value minus the element
   * ancestors of the root is exact for the document element and an upper
   * bound for a deeper root; such a bound is only used if it does not exceed
   * {@link XsdValidationRun#MAX_DEPTH}, so the decision is the same as with
   * the walk.
   *
   * @param aRoot
   *        The root element.
   * @return The depth as {@link #elementDepth(IXdmNode)} gives it, or an upper
   *         bound of it that is at most {@link XsdValidationRun#MAX_DEPTH}.
   */
  @VisibleForTesting
  static int elementDepthForStack (@NonNull final IXdmNode aRoot)
  {
    if (aRoot.getRoot () instanceof final XdmDocumentNode aDoc)
    {
      final int nDocDepth = aDoc.getMaxElementDepth ();
      if (nDocDepth > 0)
      {
        int nAncestors = 0;
        for (IXdmNode aCur = aRoot.getParent (); aCur != null; aCur = aCur.getParent ())
          if (aCur.isElement ())
            nAncestors++;
        final int nBound = nDocDepth - nAncestors;
        if (nAncestors == 0 || nBound <= XsdValidationRun.MAX_DEPTH)
          return nBound;
      }
    }
    return elementDepth (aRoot);
  }

  /**
   * Validate the document element (or the root of a subtree) of an instance,
   * on a thread with a big stack if it is nested deeper than
   * {@link XsdValidationRun#MAX_DEPTH} levels. go-xslt relies on its growable
   * stack for this; a Java thread has a fixed one.
   *
   * @param aRun
   *        The validation run.
   * @param aRoot
   *        The element to validate.
   * @throws XsdInvalidException
   *         if the element is not valid
   * @throws XsdUnsupportedException
   *         if the element is nested deeper than
   *         {@link XsdValidationRun#MAX_DEPTH_BIG_STACK} levels
   */
  static void validateRoot (@NonNull final XsdValidationRun aRun, @NonNull final IXdmNode aRoot)
  {
    validateRoot (aRun, aRoot, XsdInstanceValidator::validateElement);
  }

  /**
   * {@link #validateRoot(XsdValidationRun, IXdmNode)} with the assessment of
   * the root given: its declaration ({@link #validateElement}) or a type
   * ({@link #validateAsType}).
   *
   * @param aRun
   *        The validation run.
   * @param aRoot
   *        The element to validate.
   * @param aAssess
   *        The assessment of the root.
   * @throws XsdInvalidException
   *         if the element is not valid
   * @throws XsdUnsupportedException
   *         if the element is nested deeper than
   *         {@link XsdValidationRun#MAX_DEPTH_BIG_STACK} levels
   */
  static void validateRoot (@NonNull final XsdValidationRun aRun,
                            @NonNull final IXdmNode aRoot,
                            @NonNull final BiConsumer <XsdValidationRun, IXdmNode> aAssess)
  {
    final int nDepth = elementDepthForStack (aRoot);
    if (nDepth <= XsdValidationRun.MAX_DEPTH)
    {
      aRun.setMaxDepth (XsdValidationRun.MAX_DEPTH);
      aAssess.accept (aRun, aRoot);
      return;
    }
    if (nDepth > XsdValidationRun.MAX_DEPTH_BIG_STACK)
      throw new XsdUnsupportedException ("instance elements nested deeper than " +
                                         XsdValidationRun.MAX_DEPTH_BIG_STACK +
                                         " levels");
    aRun.setMaxDepth (XsdValidationRun.MAX_DEPTH_BIG_STACK);
    final Wrapper <RuntimeException> aFailure = new Wrapper <> ();
    final Thread aThread = new Thread (null, () -> {
      try
      {
        aAssess.accept (aRun, aRoot);
      }
      catch (final RuntimeException ex)
      {
        aFailure.set (ex);
      }
    }, "xsd-deep-instance", BIG_STACK_BYTES);
    aThread.start ();
    try
    {
      aThread.join ();
    }
    catch (final InterruptedException ex)
    {
      Thread.currentThread ().interrupt ();
      throw new XsdUnsupportedException ("validation interrupted", ex);
    }
    if (aFailure.get () != null)
      throw aFailure.get ();
  }

  /**
   * Validate the validation root of an instance.
   *
   * @param aDocument
   *        The document of the instance (for its unparsed entities),
   *        <code>null</code> for a tree without document node.
   * @param aRoot
   *        The validation root, <code>null</code> if the document has no
   *        document element.
   * @param aInstanceDir
   *        The directory against which the schema location hints resolve if
   *        the schema has no base directory, <code>null</code> if unknown.
   * @param aOptions
   *        The options, <code>null</code> to stop at the first error (the
   *        verdict is the same; only the list of errors is shorter).
   * @param aRunHolder
   *        If not <code>null</code>, the governing types of the nodes are
   *        recorded and the run is passed out, so that they can be read.
   */
  @NonNull
  private static XsdValidationResult _validateDocument (@NonNull final XsdSchema aSchemaIn,
                                                        @Nullable final IXdmNode aDocument,
                                                        @Nullable final IXdmNode aRoot,
                                                        @Nullable final Path aInstanceDir,
                                                        @Nullable final XsdValidationOptions aOptions,
                                                        @Nullable final Wrapper <XsdValidationRun> aRunHolder)
  {
    XsdSchema aSchema = aSchemaIn;
    if (aRoot == null)
      return XsdValidationResult.createInvalid (XsdError.of ("", "no document element"));
    // xsi:schemaLocation hints on the document element may supply schema
    // documents beyond the compiled set; they can only add components, and a
    // broken hint never invalidates the instance. Only if asked for: the
    // instance decides which files they read. Hints that name only documents
    // of the compiled set cause no second compile (go-xslt withHints)
    final boolean bFollowHints = aOptions != null ? aOptions.isFollowSchemaLocationHints ()
                                                  : XsdValidationOptions.DEFAULT_FOLLOW_SCHEMA_LOCATION_HINTS;
    final ICommonsList <XsdSchemaSource> aHinted = bFollowHints ? _hintDocs (aSchema, aRoot, aInstanceDir)
                                                                : new CommonsArrayList <> ();
    if (aHinted.isNotEmpty ())
    {
      final ICommonsList <XsdSchemaSource> aMerged = new CommonsArrayList <> (aSchema.m_aSourceDocs);
      aMerged.addAll (aHinted);
      try
      {
        aSchema = new XsdCompiler (aSchema.m_eVersion,
                                   new XsdCompileOptions ().setFileAccess (aSchema.m_aFileAccess)).compile (aMerged);
      }
      catch (final XsdInvalidException | XsdUnsupportedException ex)
      {
        // keeps the schema without the hints
      }
    }
    final XsdError aLateHint = checkLateHints (aSchema, aRoot);
    if (aLateHint != null)
      return XsdValidationResult.createInvalid (aLateHint);
    final XsdValidationRun aRun = new XsdValidationRun (aSchema, aDocument);
    if (aRunHolder != null)
    {
      aRun.enableNodeTypes ();
      aRun.enableNodeDeclarations ();
      aRunHolder.set (aRun);
    }
    final XsdErrorCollector aCollector = aOptions == null ? null : new XsdErrorCollector (aOptions.getMaxErrors ());
    final String sLanguage = aOptions == null ? "" : aOptions.getLanguage ();
    if (aCollector != null)
      aRun.setCollector (aCollector);
    try
    {
      try
      {
        validateRoot (aRun, aRoot);
      }
      catch (final XsdInvalidException ex)
      {
        soft (aRun, ex, aRoot);
      }
      catch (final XsdErrorCollector.Stopped ex)
      {
        // the limit is reached: the list is complete
      }
      catch (final XsdUnsupportedException ex)
      {
        // Once an error is known, anything further the walk trips over must not
        // turn that verdict into "no verdict": the instance IS invalid, the
        // list just ends early
        if (aCollector == null || aCollector.size () == 0)
          throw ex;
      }
      if (aCollector != null && aCollector.size () > 0)
        return new XsdValidationResult (false, aCollector.getSorted (sLanguage));
      aRun.checkIDRefs ();
    }
    catch (final XsdInvalidException ex)
    {
      return XsdValidationResult.createInvalid (ex.getError ());
    }
    catch (final XsdErrorCollector.Stopped ex)
    {
      return new XsdValidationResult (false, aCollector.getSorted (sLanguage));
    }
    return XsdValidationResult.createValid ();
  }

  /**
   * go-xslt <code>Schema.ValidateOpts</code> for an instance file. Not
   * well-formed input is invalid.
   *
   * @param aSchema
   *        The compiled schema.
   * @param aInstance
   *        The instance file.
   * @param aOptions
   *        The options.
   * @return The result, with all errors in document order. Never
   *         <code>null</code>.
   */
  @NonNull
  static XsdValidationResult validate (@NonNull final XsdSchema aSchema,
                                       @NonNull final Path aInstance,
                                       @NonNull final XsdValidationOptions aOptions)
  {
    final IXdmNode aDocument;
    try
    {
      aDocument = new XdmParser ().setRecordLocations (true).parse (aInstance);
    }
    catch (final XdmParseException ex)
    {
      return XsdValidationResult.createInvalid (XsdError.of ("", "instance not well-formed: " + ex.getMessage ()));
    }
    final Path aAbsolute = aInstance.toAbsolutePath ();
    return _validateDocument (aSchema,
                              aDocument,
                              XsdNodes.rootElement (aDocument),
                              aAbsolute.getParent (),
                              aOptions,
                              null);
  }

  /**
   * go-xslt <code>Schema.ValidateOpts</code> for instance text.
   *
   * @param aSchema
   *        The compiled schema.
   * @param sInstance
   *        The instance document text.
   * @param aOptions
   *        The options, <code>null</code> to stop at the first error.
   * @return The result. Never <code>null</code>.
   */
  @NonNull
  static XsdValidationResult validateText (@NonNull final XsdSchema aSchema,
                                           @NonNull final String sInstance,
                                           @Nullable final XsdValidationOptions aOptions)
  {
    final IXdmNode aDocument;
    try
    {
      aDocument = new XdmParser ().setRecordLocations (true).parse (sInstance);
    }
    catch (final XdmParseException ex)
    {
      return XsdValidationResult.createInvalid (XsdError.of ("", "instance not well-formed: " + ex.getMessage ()));
    }
    return _validateDocument (aSchema, aDocument, XsdNodes.rootElement (aDocument), null, aOptions, null);
  }

  private static void _collectNodeTypesRecursive (@NonNull final IXdmNode aElement,
                                                  @NonNull final ICommonsList <Integer> aPath,
                                                  @NonNull final ICommonsMap <IXdmNode, IXsdType> aTypes,
                                                  @NonNull final ICommonsMap <IXdmNode, XsdElementDecl> aDecls,
                                                  @NonNull final XsdSchemaView aView,
                                                  @NonNull final ICommonsList <XsdNodeType> aTarget)
  {
    final IXsdTypeDefinitionView aType = aView.typeDef (aTypes.get (aElement));
    if (aType != null)
    {
      final XsdElementDecl aDecl = aDecls.get (aElement);
      aTarget.add (new XsdNodeType (aPath.getClone (), null, aType, aDecl == null ? null : aView.element (aDecl)));
    }
    final int nAttrs = aElement.getAttributeCount ();
    for (int i = 0; i < nAttrs; i++)
    {
      final IXdmNode aAttr = aElement.getAttributeAtIndex (i);
      final IXsdTypeDefinitionView aAttrType = aView.typeDef (aTypes.get (aAttr));
      if (aAttrType != null)
        aTarget.add (new XsdNodeType (aPath.getClone (), nameOf (aAttr), aAttrType, null));
    }
    int nElementIndex = 0;
    final int nCount = aElement.getChildCount ();
    for (int i = 0; i < nCount; i++)
    {
      final IXdmNode aChild = aElement.getChildAtIndex (i);
      if (aChild.isElement ())
      {
        aPath.add (Integer.valueOf (nElementIndex++));
        _collectNodeTypesRecursive (aChild, aPath, aTypes, aDecls, aView, aTarget);
        aPath.removeLast ();
      }
    }
  }

  /**
   * The 0-based element-only positions from the root of the tree down to an
   * element, as {@link XsdNodeType#elementPath()} gives them: the document
   * element is <code>[0]</code>, and so is a parentless element.
   *
   * @param aElement
   *        The element.
   * @return A new list. Never <code>null</code> or empty.
   */
  @NonNull
  private static ICommonsList <Integer> _elementPositionPath (@NonNull final IXdmNode aElement)
  {
    final ICommonsList <Integer> aReversed = new CommonsArrayList <> ();
    IXdmNode aCur = aElement;
    for (IXdmNode aParent = aCur.getParent (); aParent != null; aCur = aParent, aParent = aCur.getParent ())
    {
      int nIndex = 0;
      final int nCount = aParent.getChildCount ();
      for (int i = 0; i < nCount; i++)
      {
        final IXdmNode aSibling = aParent.getChildAtIndex (i);
        if (aSibling == aCur)
          break;
        if (aSibling.isElement ())
          nIndex++;
      }
      aReversed.add (Integer.valueOf (nIndex));
    }
    // A parentless element stands where the document element would
    if (aCur.isElement ())
      aReversed.add (Integer.valueOf (0));
    final ICommonsList <Integer> ret = new CommonsArrayList <> (aReversed.size ());
    for (int i = aReversed.size () - 1; i >= 0; i--)
      ret.add (aReversed.get (i));
    return ret;
  }

  /**
   * Validate the validation root of an instance and record the governing type
   * of every element and attribute below it.
   *
   * @param aDocument
   *        The document of the instance, <code>null</code> for a tree without
   *        document node.
   * @param aRoot
   *        The validation root, <code>null</code> if the document has no
   *        document element.
   * @param aInstanceDir
   *        The directory of the instance for the schema location hints,
   *        <code>null</code> if unknown.
   * @param aOptions
   *        The options.
   * @return The assessment. Never <code>null</code>.
   */
  @NonNull
  private static XsdAssessment _assess (@NonNull final XsdSchema aSchema,
                                        @Nullable final IXdmNode aDocument,
                                        @Nullable final IXdmNode aRoot,
                                        @Nullable final Path aInstanceDir,
                                        @NonNull final XsdValidationOptions aOptions)
  {
    final Wrapper <XsdValidationRun> aRunHolder = new Wrapper <> ();
    final XsdValidationResult aResult = _validateDocument (aSchema,
                                                           aDocument,
                                                           aRoot,
                                                           aInstanceDir,
                                                           aOptions,
                                                           aRunHolder);
    final ICommonsList <XsdNodeType> aNodeTypes = new CommonsArrayList <> ();
    final XsdValidationRun aRun = aRunHolder.get ();
    // No run if the validation stopped before (e.g. a misplaced schema location hint)
    if (aRun != null && aRoot != null)
      _collectNodeTypesRecursive (aRoot,
                                  _elementPositionPath (aRoot),
                                  aRun.getNodeTypes (),
                                  aRun.getNodeDeclarations (),
                                  aRun.getSchema ().getView (),
                                  aNodeTypes);
    return new XsdAssessment (aResult, aNodeTypes);
  }

  /**
   * Validate instance text and record the governing type of every element
   * and attribute.
   *
   * @param aSchema
   *        The compiled schema.
   * @param sInstance
   *        The instance document text.
   * @param aOptions
   *        The options.
   * @return The assessment. Never <code>null</code>.
   */
  @NonNull
  static XsdAssessment assessText (@NonNull final XsdSchema aSchema,
                                   @NonNull final String sInstance,
                                   @NonNull final XsdValidationOptions aOptions)
  {
    final IXdmNode aDocument;
    try
    {
      aDocument = new XdmParser ().setRecordLocations (true).parse (sInstance);
    }
    catch (final XdmParseException ex)
    {
      return new XsdAssessment (XsdValidationResult.createInvalid (XsdError.of ("",
                                                                                "instance not well-formed: " +
                                                                                    ex.getMessage ())),
                                new CommonsArrayList <> ());
    }
    return _assess (aSchema, aDocument, XsdNodes.rootElement (aDocument), null, aOptions);
  }

  /**
   * The tree a validation of a caller's node reads: the node itself if its
   * tree is numbered in document order, otherwise the copy of the node in a
   * numbered copy of its tree. The validation reads the document order
   * (identity constraints), and numbering the caller's tree on demand would
   * write to it without synchronisation, while another thread may read it.
   *
   * @param aNode
   *        A document or element node.
   * @return The node to validate. Never <code>null</code>.
   * @throws IllegalArgumentException
   *         if the node is neither a document nor an element node, or belongs
   *         to a document read as a stream
   */
  @NonNull
  private static IXdmNode _getReadableNode (@NonNull final IXdmNode aNode)
  {
    if (!aNode.isDocument () && !aNode.isElement ())
      throw new IllegalArgumentException ("Only a document or an element node can be validated, not a " +
                                          aNode.getKind () +
                                          " node");
    if (aNode.getOwnerDocument () instanceof final XdmDocumentNode aDoc && aDoc.isStreamed ())
      throw new IllegalArgumentException ("A document read as a stream cannot be validated as a tree");
    if (aNode.isDocumentOrderAssigned ())
      return aNode;
    final Wrapper <IXdmNode> aCopy = new Wrapper <> ();
    XsdNodes.copyTreeOf (aNode, aCopy);
    return aCopy.get ();
  }

  /**
   * The directory of an instance node for the schema location hints: that of
   * its base URI if it is a <code>file:</code> URI.
   *
   * @param aRoot
   *        The validation root, <code>null</code> for none.
   * @return The directory or <code>null</code>.
   */
  @Nullable
  private static Path _getInstanceDir (@Nullable final IXdmNode aRoot)
  {
    if (aRoot == null)
      return null;
    final String sBaseUri = FnAccessor.getBaseUri (aRoot);
    if (sBaseUri == null || !sBaseUri.regionMatches (true, 0, "file:", 0, 5))
      return null;
    try
    {
      return Paths.get (URI.create (sBaseUri)).normalize ().getParent ();
    }
    catch (final RuntimeException ex)
    {
      return null;
    }
  }

  /**
   * Validate a parsed instance: a document node (from its document element) or
   * an element (the validation root). The tree is only read.
   *
   * @param aSchema
   *        The compiled schema.
   * @param aNode
   *        The document or element node.
   * @param aOptions
   *        The options.
   * @return The result. Never <code>null</code>.
   */
  @NonNull
  static XsdValidationResult validateNode (@NonNull final XsdSchema aSchema,
                                           @NonNull final IXdmNode aNode,
                                           @NonNull final XsdValidationOptions aOptions)
  {
    final IXdmNode aOwn = _getReadableNode (aNode);
    final IXdmNode aRoot = XsdNodes.rootElement (aOwn);
    return _validateDocument (aSchema, aOwn.getOwnerDocument (), aRoot, _getInstanceDir (aRoot), aOptions, null);
  }

  /**
   * {@link #validateNode(XsdSchema, IXdmNode, XsdValidationOptions)} that also
   * records the governing type of every element and attribute below the
   * validation root.
   *
   * @param aSchema
   *        The compiled schema.
   * @param aNode
   *        The document or element node.
   * @param aOptions
   *        The options.
   * @return The assessment. Never <code>null</code>.
   */
  @NonNull
  static XsdAssessment assessNode (@NonNull final XsdSchema aSchema,
                                   @NonNull final IXdmNode aNode,
                                   @NonNull final XsdValidationOptions aOptions)
  {
    final IXdmNode aOwn = _getReadableNode (aNode);
    final IXdmNode aRoot = XsdNodes.rootElement (aOwn);
    return _assess (aSchema, aOwn.getOwnerDocument (), aRoot, _getInstanceDir (aRoot), aOptions);
  }
}
