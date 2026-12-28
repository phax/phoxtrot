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

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsOrderedMap;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.fn.FnAccessor;
import com.helger.phoxtrot.xpath.value.EAtomicType;

/**
 * Compiles complex types, particles, local declarations, wildcards and attribute uses (the parsing
 * half of go-xslt <code>structure.go</code>, plus the parse entry points of <code>xsd11.go</code>).
 *
 * @author Philip Helger
 */
@NotThreadSafe
final class XsdComponentParser
{
  private final XsdCompiler m_aC;

  XsdComponentParser (@NonNull final XsdCompiler aCompiler)
  {
    m_aC = aCompiler;
  }

  /**
   * go-xslt <code>checkFacetsBeforeAttrs</code>: in a simpleContent restriction every constraining
   * facet (and the inline simple type) must precede the attribute uses.
   */
  private static void _checkFacetsBeforeAttrs (@NonNull final IXdmNode aBody)
  {
    boolean bSeenAttr = false;
    for (final IXdmNode aChild : XsdNodes.children (aBody))
    {
      if (!XsdNodes.isXSElement (aChild))
        continue;
      final String sLocal = XsdNodes.localName (aChild);
      switch (sLocal)
      {
        case "attribute":
        case "attributeGroup":
        case "anyAttribute":
          bSeenAttr = true;
          break;
        case "annotation":
        case "assert":
          // order-neutral here
          break;
        case "simpleType":
          if (bSeenAttr)
            throw XsdCompiler.invalid ("", "xs:simpleType must precede attribute declarations");
          break;
        default:
          if (bSeenAttr)
            throw XsdCompiler.invalid ("", "facet xs:" + sLocal + " must precede attribute declarations");
          break;
      }
    }
  }

  /**
   * go-xslt <code>occursOf</code>: minOccurs and maxOccurs (default 1). The values are
   * whitespace-collapsed first (both are typed as <code>xs:nonNegativeInteger</code> or
   * <code>unbounded</code>).
   */
  @NonNull
  private static int [] _occursOf (@NonNull final IXdmNode aNode)
  {
    int nMin = 1;
    final String sMin = XsdNodes.attr (aNode, "minOccurs");
    if (sMin != null)
      nMin = XsdLexHelper.atoiOr (sMin);
    int nMax = 1;
    final String sMax = XsdNodes.attr (aNode, "maxOccurs");
    if (sMax != null)
      nMax = "unbounded".equals (XsdWhiteSpace.collapse (sMax)) ? XsdConstants.UNBOUNDED : XsdLexHelper.atoiOr (sMax);
    return new int [] { nMin, nMax };
  }

  /**
   * go-xslt <code>hasFacetChildren</code>: whether the element has an XSD child element other than
   * xs:annotation, xs:attribute, xs:attributeGroup, xs:anyAttribute and xs:simpleType. In a
   * simpleContent restriction such a child is a constraining facet (xs:assert counts as well).
   */
  private static boolean _hasFacetChildren (@NonNull final IXdmNode aNode)
  {
    for (final IXdmNode aChild : XsdNodes.children (aNode))
    {
      if (!XsdNodes.isXSElement (aChild))
        continue;
      switch (XsdNodes.localName (aChild))
      {
        case "annotation":
        case "attribute":
        case "attributeGroup":
        case "anyAttribute":
        case "simpleType":
          break;
        default:
          return true;
      }
    }
    return false;
  }

  /**
   * go-xslt <code>excludeNS</code>: the list without the dropped namespace and without the absent
   * namespace.
   */
  @NonNull
  private static ICommonsList <String> _excludeNS (@NonNull final ICommonsList <String> aList,
                                                   @NonNull final String sDrop)
  {
    final ICommonsList <String> ret = new CommonsArrayList <> ();
    for (final String sNS : aList)
      if (!sNS.equals (sDrop) && !sNS.isEmpty ())
        ret.add (sNS);
    return ret;
  }

  /**
   * go-xslt <code>builtinXMLAttr</code> / <code>builtinXLinkAttr</code>: the attributes of the XML
   * and XLink namespaces any schema may reference without an import.
   */
  @Nullable
  private static XsdAttributeDecl _builtinAttrDecl (@NonNull final XsdName aName)
  {
    EAtomicType eType = null;
    if (XsdConstants.NS_XML.equals (aName.space ()))
      switch (aName.local ())
      {
        case "base":
          eType = EAtomicType.ANY_URI;
          break;
        case "id":
          eType = EAtomicType.ID;
          break;
        case "lang":
        case "space":
          // modelled as string
          eType = EAtomicType.STRING;
          break;
        default:
          break;
      }
    else
      if (XsdConstants.NS_XLINK.equals (aName.space ()))
        switch (aName.local ())
        {
          case "href":
          case "role":
          case "arcrole":
            eType = EAtomicType.ANY_URI;
            break;
          case "title":
            eType = EAtomicType.STRING;
            break;
          case "type":
          case "show":
          case "actuate":
            eType = EAtomicType.TOKEN;
            break;
          case "label":
          case "from":
          case "to":
            eType = EAtomicType.NCNAME;
            break;
          default:
            break;
        }
    return eType == null ? null : new XsdAttributeDecl (aName, XsdSimpleType.builtin (eType));
  }

  /**
   * go-xslt <code>localTargetNS</code>: the XSD 1.1 @targetNamespace of a local element or
   * attribute declaration.
   *
   * @return The namespace, or <code>null</code> if the attribute is absent.
   */
  @Nullable
  private String _localTargetNS (@NonNull final IXdmNode aNode)
  {
    final String sValue = XsdNodes.attr (aNode, "targetNamespace");
    if (sValue == null)
      return null;
    if (m_aC.isXsd10 ())
      throw XsdCompiler.invalid ("src-element", "@targetNamespace on a local declaration is an XSD 1.1 feature");
    final String v = XsdWhiteSpace.collapse (sValue);
    if (v.equals (m_aC.m_sTNS))
      return v;
    if (XsdNodes.hasAttr (aNode, "form"))
      throw XsdCompiler.invalid ("src-element", "@targetNamespace and @form are mutually exclusive");
    for (IXdmNode n = aNode.getParent (); n != null && n.isElement (); n = n.getParent ())
    {
      if (!XsdNodes.isXSElement (n))
        continue;
      switch (XsdNodes.localName (n))
      {
        case "restriction":
        {
          // A restriction of xs:anyType is no restriction context at all
          final String sBase = XsdNodes.attr (n, "base");
          if (sBase != null && XsdComplexType.ANY_TYPE_NAME.equals (XsdNodes.resolveQName (n, sBase)))
            throw XsdCompiler.invalid ("src-element",
                                       "a targetNamespace-divergent local declaration requires a restriction of a real base type");
          return v;
        }
        case "extension":
        case "complexType":
        case "schema":
          throw XsdCompiler.invalid ("src-element",
                                     "a local declaration may take a different targetNamespace only inside a restriction");
        default:
          break;
      }
    }
    throw XsdCompiler.invalid ("src-element",
                               "a local declaration may take a different targetNamespace only inside a restriction");
  }

  /**
   * go-xslt <code>parseOpenContent</code>: an xs:openContent or xs:defaultOpenContent. The
   * wildcard's processContents defaults to lax.
   */
  @NonNull
  private XsdOpenContent _parseOpenContent (@NonNull final IXdmNode aNode)
  {
    final String sModeAttr = XsdNodes.attr (aNode, "mode");
    final String sMode = sModeAttr == null ? XsdOpenContent.MODE_INTERLEAVE : XsdWhiteSpace.collapse (sModeAttr);
    if (XsdOpenContent.MODE_NONE.equals (sMode))
      return new XsdOpenContent (XsdOpenContent.MODE_NONE, null);
    final IXdmNode aAny = XsdNodes.firstXSChild (aNode, "any");
    if (aAny == null)
      throw XsdCompiler.invalid ("",
                                 "xs:openContent with mode " +
                                     XsdLexHelper.quote (sMode) +
                                     " requires an xs:any child");
    final XsdWildcard aWC = parseWildcard (aAny);
    if (aWC.m_sProcess.isEmpty ())
      aWC.m_sProcess = XsdWildcard.PROCESS_LAX;
    return new XsdOpenContent (sMode, aWC);
  }

  /**
   * go-xslt <code>applyOpenContent</code>: set a complex type's {open content} (XSD 1.1): an
   * explicit xs:openContent in one of the bodies wins; otherwise the document's
   * xs:defaultOpenContent applies - never to simple content, and to an empty effective content type
   * only with appliesToEmpty="true" (XSD 1.1 Part 1, 3.4.2.3.3 and 3.17.2). Under 1.0 nothing
   * happens.
   */
  private void _applyOpenContent (@NonNull final XsdComplexType aCT, @NonNull final IXdmNode... aBodies)
  {
    if (!m_aC.isXsd11 ())
      return;
    for (final IXdmNode aBody : aBodies)
      if (aBody != null)
      {
        final IXdmNode aOC = XsdNodes.firstXSChild (aBody, "openContent");
        if (aOC != null)
        {
          aCT.m_aOpenContent = _parseOpenContent (aOC);
          return;
        }
      }
    final XsdSchemaDocument aSD = m_aC.m_aCurDoc;
    if (aSD == null || aSD.m_aDefaultOpenNode == null || aCT.m_eKind == EXsdContentKind.SIMPLE)
      return;
    // An empty content type (no particle content, not mixed - an empty
    // xs:sequence counts) takes the default only with appliesToEmpty="true";
    // mixed with an empty particle is not empty
    if (aCT.m_eKind != EXsdContentKind.MIXED &&
        XsdComponentChecks.isEmptyParticle (m_aC.m_aSchema.effectiveParticle (aCT)) &&
        !XsdNodes.boolAttrTrue (aSD.m_aDefaultOpenNode, "appliesToEmpty"))
      return;
    aCT.m_aOpenContent = _parseOpenContent (aSD.m_aDefaultOpenNode);
  }

  /**
   * go-xslt <code>applyDefaultAttrs</code>: merge the document-wide xs:schema/@defaultAttributes
   * group into a complex type unless it opts out (XSD 1.1).
   */
  private void _applyDefaultAttrs (@NonNull final XsdComplexType aCT, @NonNull final IXdmNode aNode)
  {
    final XsdSchemaDocument aSD = m_aC.m_aCurDoc;
    if (!m_aC.isXsd11 () ||
        aSD == null ||
        !aSD.m_bHasDefaultAttrs ||
        XsdNodes.attrIs (aNode, "defaultAttributesApply", "false"))
      return;
    final XsdAttributeGroup aAG = m_aC.m_aAttrGroups.get (aSD.m_aDefaultAttrs);
    if (aAG == null)
      throw XsdCompiler.invalid ("src-resolve", "defaultAttributes group " + aSD.m_aDefaultAttrs + " does not resolve");
    final ICommonsMap <XsdName, XsdAttributeUse> aSeen = new CommonsHashMap <> ();
    for (final XsdAttributeUse aUse : aCT.m_aAttrUses)
      aSeen.put (aUse.m_aDecl.m_aName, aUse);
    final ICommonsList <XsdAttributeUse> aUses = new CommonsArrayList <> (aCT.m_aAttrUses);
    for (final XsdAttributeUse aUse : aAG.m_aUses)
    {
      final XsdAttributeUse aPrev = aSeen.get (aUse.m_aDecl.m_aName);
      // The same attribute use, as when the type refers to the default group
      // itself, is no second one (ct-props-correct.4 speaks of two distinct
      // attribute uses)
      if (aPrev == aUse)
        continue;
      if (aPrev != null)
        throw XsdCompiler.invalid ("ct-props-correct.4",
                                   "attribute " +
                                                         aUse.m_aDecl.m_aName +
                                                         " appears both on the type and in the defaultAttributes group");
      aUses.add (aUse);
    }
    aCT.m_aAttrUses = aUses;
    if (aAG.m_aWildcard != null)
      aCT.m_aAttrWildcard = intersectWildcards (aCT.m_aAttrWildcard, aAG.m_aWildcard, true);
  }

  /**
   * go-xslt <code>parseAttrUse</code>: build the attribute use of a local xs:attribute (XSD 1.1
   * Part 1, 3.2.2.2, 3.2.2.3 and 3.5).
   * <p>
   * With <code>ref</code> the global declaration is looked up (src-resolve if its namespace is not
   * imported), then under the chameleon-adjusted name, then among the built-in xml:* and xlink:*
   * attributes; an unresolved reference, or <code>ref</code> together with <code>name</code> or
   * <code>type</code>, is a schema error. Without <code>ref</code> a new local declaration is made:
   * the name must be an NCName (src-attribute); the namespace is the target namespace if
   * <code>form</code> is "qualified" or, without <code>form</code>, if attributeFormDefault is
   * qualified, and is overridden by a 1.1 local <code>targetNamespace</code>; the XSI namespace is
   * rejected (no-xsi).
   * <p>
   * {inheritable} comes from the use's own attribute, else from the declaration; <code>use</code>,
   * <code>default</code> and <code>fixed</code> are recorded. Prohibited together with fixed is a
   * src-attribute error under 1.1, while under 1.0 the prohibition is dropped. A use without a
   * value constraint of its own takes the declaration's fixed or default value. If the declaration
   * is fixed, the use may neither give a default nor a different fixed value (au-props-correct.2).
   * Finally the value constraint is checked against the declaration's type.
   *
   * @throws XsdInvalidException
   *         for any of the errors above
   */
  @NonNull
  private XsdAttributeUse _parseAttrUse (@NonNull final IXdmNode aNode)
  {
    final XsdAttributeUse aUse = new XsdAttributeUse ();
    aUse.m_aDocs = m_aC.docsOf (aNode);
    aUse.m_aMsgs = XsdMessages.messagesOf (aNode);
    // Use-level {inheritable}: an explicit attribute on the use wins
    final String sUseInheritable = XsdNodes.attr (aNode, "inheritable");
    final String sRef = XsdNodes.attr (aNode, "ref");
    if (sRef != null)
    {
      if (XsdNodes.hasAttr (aNode, "name"))
        throw XsdCompiler.invalid ("", "xs:attribute has both ref and name");
      if (XsdNodes.hasAttr (aNode, "type"))
        throw XsdCompiler.invalid ("", "xs:attribute ref cannot also have a type");
      final XsdName aRefName = XsdNodes.resolveQName (aNode, sRef);
      XsdAttributeDecl aDecl = m_aC.m_aSchema.m_aAttributes.get (aRefName);
      if (aDecl != null && !m_aC.reachableNS (aRefName.space ()))
        throw XsdCompiler.invalid ("src-resolve",
                                   "attribute " + aRefName + " is in a namespace this schema does not import");
      if (aDecl == null)
      {
        // The XML and XLink namespaces provide built-in attributes
        aDecl = _builtinAttrDecl (aRefName);
        if (aDecl == null)
          throw XsdCompiler.invalid ("", "unresolved attribute ref " + sRef);
      }
      aUse.m_aDecl = aDecl;
    }
    else
    {
      final String sName = XsdNodes.declName (aNode);
      if (sName.isEmpty () || !XsdLexHelper.isNCName (sName))
        throw XsdCompiler.invalid ("src-attribute",
                                   "local xs:attribute requires a valid NCName name or a ref (got " +
                                                    XsdLexHelper.quote (sName) +
                                                    ")");
      String sNS = "";
      final String sForm = XsdNodes.attr (aNode, "form");
      if (sForm != null)
      {
        if ("qualified".equals (sForm))
          sNS = m_aC.m_sTNS;
      }
      else
        if (m_aC.m_bAttributeQualified)
          sNS = m_aC.m_sTNS;
      final String sLocalTNS = _localTargetNS (aNode);
      if (sLocalTNS != null)
        sNS = sLocalTNS;
      // no-xsi: an attribute declaration may not target the XSI namespace
      if (XsdConstants.NS_XSI.equals (sNS))
        throw XsdCompiler.invalid ("no-xsi", "an attribute declaration cannot target the XSI namespace");
      final XsdSimpleType aType = m_aC.attributeType (aNode);
      final XsdAttributeDecl aDecl = new XsdAttributeDecl (new XsdName (sNS, sName), aType);
      aDecl.m_bInheritable = XsdNodes.boolAttrTrue (aNode, "inheritable");
      aDecl.m_aDocs = aUse.m_aDocs;
      aDecl.m_aMsgs = aUse.m_aMsgs;
      aUse.m_aDecl = aDecl;
    }
    if (sUseInheritable != null)
    {
      final String s = XsdWhiteSpace.collapse (sUseInheritable);
      aUse.m_bInheritable = "true".equals (s) || "1".equals (s);
    }
    else
      aUse.m_bInheritable = aUse.m_aDecl.m_bInheritable;
    final String sUse = XsdNodes.attrOrEmpty (aNode, "use");
    if ("required".equals (sUse))
      aUse.m_bRequired = true;
    else
      if ("prohibited".equals (sUse))
        aUse.m_bProhibited = true;
    final String sDefault = XsdNodes.attr (aNode, "default");
    if (sDefault != null)
    {
      aUse.m_sDefault = sDefault;
      aUse.m_bHasDefault = true;
    }
    final String sFixed = XsdNodes.attr (aNode, "fixed");
    if (sFixed != null)
    {
      aUse.m_sFixed = sFixed;
      aUse.m_bHasFixed = true;
    }
    if (aUse.m_bHasDefault || aUse.m_bHasFixed)
      aUse.m_aValueConstraintScope = XsdNodes.namespaceScopeOf (aNode);
    if (aUse.m_bProhibited && aUse.m_bHasFixed)
    {
      // XSD 1.1 makes prohibited + fixed a schema error; in 1.0 the fixed use
      // survives and the prohibition is dropped (attP031)
      if (m_aC.isXsd11 ())
        throw XsdCompiler.invalid ("src-attribute",
                                   "attribute " + aUse.m_aDecl.m_aName + " cannot be both prohibited and fixed");
      aUse.m_bProhibited = false;
    }
    // A reference with no value constraint of its own inherits the
    // declaration's
    if (!aUse.m_bHasDefault && !aUse.m_bHasFixed)
    {
      if (aUse.m_aDecl.m_bHasFixed)
      {
        aUse.m_sFixed = aUse.m_aDecl.m_sFixed;
        aUse.m_bHasFixed = true;
      }
      else
        if (aUse.m_aDecl.m_bHasDefault)
        {
          aUse.m_sDefault = aUse.m_aDecl.m_sDefault;
          aUse.m_bHasDefault = true;
        }
      aUse.m_aValueConstraintScope = aUse.m_aDecl.m_aValueConstraintScope;
    }
    // au-props-correct.2: a reference may repeat the declaration's fixed value
    // but not change it, nor turn it into a default
    if (aUse.m_aDecl.m_bHasFixed)
    {
      if (aUse.m_bHasDefault)
        throw XsdCompiler.invalid ("au-props-correct.2",
                                   "attribute " +
                                                         aUse.m_aDecl.m_aName +
                                                         " is fixed in its declaration and cannot take a default");
      if (aUse.m_bHasFixed &&
          !XsdSimpleTypeValidator.sameFixed (aUse.m_aDecl.m_aType,
                                             aUse.m_sFixed,
                                             aUse.m_aValueConstraintScope,
                                             aUse.m_aDecl.m_sFixed,
                                             aUse.m_aDecl.m_aValueConstraintScope,
                                             m_aC.m_eVersion))
        throw XsdCompiler.invalid ("au-props-correct.2",
                                   "attribute " +
                                                         aUse.m_aDecl.m_aName +
                                                         " must keep the fixed value of its declaration");
    }
    m_aC.checkValueConstraint (aUse.m_aDecl.m_aType, aNode);
    return aUse;
  }

  /**
   * go-xslt <code>parseAttributes</code>: the attribute uses and the attribute wildcard that are
   * direct children of a complexType, extension, restriction or attributeGroup. The wildcard is the
   * complete wildcard: the intersection of the local xs:anyAttribute and the wildcards of the
   * referenced attribute groups, with the processContents of the local one, or, without a local
   * one, of the first group wildcard.
   *
   * @throws XsdInvalidException
   *         if the intersection is not expressible (XSD 1.0)
   */
  @NonNull
  private XsdEffectiveAttributes _parseAttributes (@NonNull final IXdmNode aNode)
  {
    final ICommonsList <XsdAttributeUse> aUses = new CommonsArrayList <> ();
    XsdWildcard aWC = null;
    XsdWildcard aLocalWC = null;
    // The uses by name: {attribute uses} is a set (1.1 section 3.4.2.4), so
    // one use reached through two attribute groups is there once
    final ICommonsMap <XsdName, XsdAttributeUse> aSeen = new CommonsHashMap <> ();
    for (final IXdmNode aChild : XsdNodes.children (aNode))
    {
      if (XsdNodes.isXS (aChild, "attribute"))
      {
        final XsdAttributeUse aUse = _parseAttrUse (aChild);
        if (aSeen.putIfAbsent (aUse.m_aDecl.m_aName, aUse) != null)
          throw XsdCompiler.invalid ("", "duplicate attribute " + aUse.m_aDecl.m_aName);
        aUses.add (aUse);
      }
      else
        if (XsdNodes.isXS (aChild, "attributeGroup"))
        {
          final String sRef = XsdNodes.attr (aChild, "ref");
          if (sRef == null)
            throw XsdCompiler.invalid ("", "attributeGroup without a ref");
          final XsdName aAGName = XsdNodes.resolveQName (aChild, sRef);
          XsdAttributeGroup aAG = m_aC.m_aAttrGroups.get (aAGName);
          if (aAG != null && !m_aC.reachableNS (aAGName.space ()))
            throw XsdCompiler.invalid ("src-resolve",
                                       "attributeGroup " + aAGName + " is in a namespace this schema does not import");
          final XsdAttributeGroup aOrig = m_aC.m_aRedefineAttrGroup.get (aAGName);
          if (aOrig != null && XsdCompiler.withinRedefine (aChild))
          {
            // Redefined attributeGroup self-reference
            aAG = aOrig;
          }
          if (aAG == null)
            throw XsdCompiler.invalid ("", "unresolved attributeGroup ref " + sRef);
          // ct-props-correct.4: two distinct attribute uses of the same name,
          // however they are reached, are an error; the same use reached again
          // is no second one
          for (final XsdAttributeUse aGroupUse : aAG.m_aUses)
          {
            final XsdAttributeUse aPrev = aSeen.putIfAbsent (aGroupUse.m_aDecl.m_aName, aGroupUse);
            if (aPrev == null)
              aUses.add (aGroupUse);
            else
              if (aPrev != aGroupUse)
                throw XsdCompiler.invalid ("ct-props-correct.4", "duplicate attribute " + aGroupUse.m_aDecl.m_aName);
          }
          aWC = intersectWildcards (aWC, aAG.m_aWildcard, m_aC.isXsd11 ());
        }
        else
          if (XsdNodes.isXS (aChild, "anyAttribute"))
            aLocalWC = parseWildcard (aChild);
    }
    // The complete wildcard (XSD 1.1 Part 1, 3.6.2.2; 1.0 3.4.2): the local
    // wildcard comes first, so its processContents wins; without one, that of
    // the first group wildcard
    if (aLocalWC != null)
      aWC = intersectWildcards (aLocalWC, aWC, m_aC.isXsd11 ());
    return new XsdEffectiveAttributes (aUses, aWC);
  }

  /** go-xslt <code>parseLocalElement</code>: a local declaration or a reference. */
  @NonNull
  private XsdElementDecl _parseLocalElement (@NonNull final IXdmNode aNode)
  {
    final String sRef = XsdNodes.attr (aNode, "ref");
    if (sRef != null)
    {
      if (XsdNodes.hasAttr (aNode, "name"))
        throw XsdCompiler.invalid ("", "xs:element has both ref and name");
      if (XsdNodes.hasAttr (aNode, "targetNamespace"))
        throw XsdCompiler.invalid ("src-element", "xs:element ref cannot carry targetNamespace");
      if (XsdNodes.hasAttr (aNode, "type"))
        throw XsdCompiler.invalid ("", "xs:element ref cannot also have a type");
      final XsdName aRefName = XsdNodes.resolveQName (aNode, sRef);
      final XsdElementDecl aDecl = m_aC.m_aSchema.m_aElements.get (aRefName);
      if (aDecl != null)
      {
        if (!m_aC.reachableNS (aRefName.space ()))
          throw XsdCompiler.invalid ("src-resolve",
                                     "element " + aRefName + " is in a namespace this schema does not import");
        return aDecl;
      }
      throw XsdCompiler.invalid ("", "unresolved element ref " + aRefName);
    }
    final String sName = XsdNodes.declName (aNode);
    if (sName.isEmpty () || !XsdLexHelper.isNCName (sName))
      throw XsdCompiler.invalid ("src-element",
                                 "local xs:element requires a valid NCName name or a ref (got " +
                                                XsdLexHelper.quote (sName) +
                                                ")");
    String sNS = "";
    final String sForm = XsdNodes.attr (aNode, "form");
    if (sForm != null)
    {
      if ("qualified".equals (sForm))
        sNS = m_aC.m_sTNS;
    }
    else
      if (m_aC.m_bElementQualified)
        sNS = m_aC.m_sTNS;
    final String sLocalTNS = _localTargetNS (aNode);
    if (sLocalTNS != null)
      sNS = sLocalTNS;
    final XsdElementDecl aDecl = new XsdElementDecl (new XsdName (sNS, sName));
    m_aC.fillElementCommon (aDecl, aNode);
    // A local element's fixed/default must fit its type
    m_aC.checkElementValue (aDecl, aNode);
    aDecl.m_bAbstract = XsdNodes.attrIs (aNode, "abstract", "true");
    aDecl.m_aConstraints = m_aC.m_aIdentity.parseIdentityConstraints (aNode);
    aDecl.m_aAlternatives = parseAlternatives (aNode);
    if (aDecl.m_aAlternatives.isNotEmpty ())
      m_aC.m_aAlternated.add (aDecl);
    return aDecl;
  }

  /** go-xslt <code>parseModelGroup</code>: a sequence, choice or all. */
  @NonNull
  private XsdModelGroup _parseModelGroup (@NonNull final IXdmNode aNode)
  {
    final XsdModelGroup aMG = new XsdModelGroup ();
    aMG.m_aMsgs = XsdMessages.messagesOf (aNode);
    aMG.m_eCompositor = switch (XsdNodes.localName (aNode))
    {
      case "choice" -> EXsdCompositor.CHOICE;
      case "all" -> EXsdCompositor.ALL;
      default -> EXsdCompositor.SEQUENCE;
    };
    for (final IXdmNode aChild : XsdNodes.children (aNode))
    {
      if (!XsdNodes.isXSElement (aChild))
        continue;
      switch (XsdNodes.localName (aChild))
      {
        case "element":
        case "group":
        case "sequence":
        case "choice":
        case "any":
        {
          // A particle with maxOccurs="0" is no component (3.9.2), so no
          // model group holds one: the matchers, the automata and the UPA
          // and restriction checks rely on that (a choice with such a branch
          // is not emptiable through it)
          final XsdParticle aParticle = parseParticle (aChild);
          if (aParticle.m_nMax != 0)
            aMG.m_aParticles.add (aParticle);
          break;
        }
        default:
          break;
      }
    }
    return aMG;
  }

  /**
   * go-xslt <code>parseContentModel</code>: the particle of the model-group or group-reference
   * child, or <code>null</code>.
   */
  @Nullable
  private XsdParticle _parseContentModel (@NonNull final IXdmNode aNode)
  {
    for (final IXdmNode aChild : XsdNodes.children (aNode))
    {
      if (!XsdNodes.isXSElement (aChild))
        continue;
      switch (XsdNodes.localName (aChild))
      {
        case "sequence":
        case "choice":
        case "all":
        case "group":
          return parseParticle (aChild);
        default:
          break;
      }
    }
    return null;
  }

  /**
   * go-xslt <code>parseSimpleContent</code>: fill a complex type with simple content from its
   * xs:simpleContent child (XSD 1.1 Part 1, 3.4.2.2). The kind becomes simple; the derivation is
   * extension if an xs:extension child exists, else restriction; neither is a schema error.
   * <p>
   * For a restriction, facets must precede the attribute declarations, and a base whose simple
   * content type is xs:anySimpleType cannot be restricted without an inline xs:simpleType (raised
   * as src-ct.2; under 1.0 only if the restriction has facets). For an extension of a simple type,
   * that type's {final} must not contain extension (cos-ct-extends.2.2).
   * <p>
   * The simple content type is the inline xs:simpleType if present (a list or union inline type
   * restricting an atomic, non-anyAtomicType base content type is rejected with
   * derivation-ok-restriction.5.1.1), else the base's simple content type, narrowed by the facets
   * of a restriction into a new anonymous type, else xs:anySimpleType if the base has none. The
   * attribute uses, attribute wildcard and assertions are taken from the extension or restriction.
   */
  private void _parseSimpleContent (@NonNull final XsdComplexType aCT, @NonNull final IXdmNode aSC)
  {
    aCT.m_eKind = EXsdContentKind.SIMPLE;
    final IXdmNode aExt = XsdNodes.firstXSChild (aSC, "extension");
    final IXdmNode aRes = XsdNodes.firstXSChild (aSC, "restriction");
    IXdmNode aBody = aExt;
    aCT.m_sDerivation = XsdDerivation.EXTENSION;
    if (aBody == null)
    {
      aBody = aRes;
      aCT.m_sDerivation = XsdDerivation.RESTRICTION;
    }
    if (aBody == null)
      throw XsdCompiler.invalid ("", "simpleContent without extension/restriction");
    if (aRes != null)
    {
      // The simpleContent restriction orders facets strictly before attributes
      _checkFacetsBeforeAttrs (aBody);
    }
    final IXsdType aBase = m_aC.resolveType (aBody, XsdNodes.attrOrEmpty (aBody, "base"));
    // A simpleContent restriction starting from ur-type content has no value
    // space to restrict (1.1 always, 1.0 when it constrains with facets); an
    // inline xs:simpleType legitimises it
    if (aRes != null && XsdNodes.firstXSChild (aBody, "simpleType") == null)
    {
      final XsdSimpleType aBST = simpleContentType (aBase);
      if (XsdSimpleType.isURType (aBST) && (m_aC.isXsd11 () || _hasFacetChildren (aBody)))
        throw XsdCompiler.invalid ("src-ct.2",
                                   "a simpleContent restriction cannot start from xs:anySimpleType content");
    }
    // cos-ct-extends 1.5: a simple base whose {final} contains extension bars
    // a simpleContent extension
    if (aBase instanceof final XsdSimpleType aBST && XsdDerivation.EXTENSION.equals (aCT.m_sDerivation))
      XsdSimpleTypeParser.checkSimpleFinal (aBST, XsdDerivation.EXTENSION);
    aCT.m_aBaseType = aBase;
    // Effective simple type: an inline restriction simple type, else the
    // base's
    XsdSimpleType aSimple = simpleContentType (aBase);
    final IXdmNode aInline = XsdNodes.firstXSChild (aBody, "simpleType");
    if (aInline != null)
    {
      final XsdSimpleType aST = new XsdSimpleType ();
      m_aC.m_aSimpleTypes.parseSimpleTypeInto (aST, aInline);
      // derivation-ok-restriction 5.1.1: checked once every type is complete
      if (XsdDerivation.RESTRICTION.equals (aCT.m_sDerivation))
        m_aC.m_aInlinedSimpleTypes.add (new XsdCompiler.InlinedSimple (aST, aBase));
      aSimple = aST;
    }
    if (aSimple != null)
    {
      // A restriction may narrow the simple type with facets: the inline one,
      // or else the base's (3.4.2)
      aCT.m_aSimpleType = aSimple;
      if (aRes != null && _hasFacetChildren (aBody))
      {
        final XsdSimpleType aNST = new XsdSimpleType ();
        XsdSimpleTypeParser.linkBase (aNST, aSimple);
        m_aC.m_aSimpleTypes.restrictSimple (aNST, aBody);
        aCT.m_aSimpleType = aNST;
      }
    }
    else
      aCT.m_aSimpleType = XsdSimpleType.anySimpleType ();
    final XsdEffectiveAttributes aAttrs = _parseAttributes (aBody);
    aCT.m_aAttrUses = aAttrs.uses ();
    aCT.m_aAttrWildcard = aAttrs.wildcard ();
    aCT.m_aAsserts = parseAsserts (aBody);
  }

  /**
   * go-xslt <code>parseComplexContent</code>: fill a complex type with complex content from its
   * xs:complexContent child (XSD 1.1 Part 1, 3.4.2.3). Under 1.1 a <code>mixed</code> on both
   * xs:complexType and xs:complexContent must agree (raised as src-ct.5). The derivation is
   * extension if an xs:extension child exists, else restriction; neither is a schema error. The
   * base type, the particle (checked for consistent element declarations), the attribute uses, the
   * attribute wildcard and the assertions come from the extension or restriction. The kind is mixed
   * if either <code>mixed</code> says so, else element-only; an extension that adds no particle to
   * a mixed complex base stays mixed. Last the open content is applied.
   *
   * @param bMixedIn
   *        Whether the enclosing xs:complexType has <code>mixed</code> true.
   */
  private void _parseComplexContent (@NonNull final XsdComplexType aCT,
                                     @NonNull final IXdmNode aCC,
                                     final boolean bMixedIn)
  {
    boolean bMixed = bMixedIn;
    // src-ct.5 (1.1): @mixed on complexType and complexContent must agree
    if (m_aC.isXsd11 ())
    {
      final String sCCM = XsdNodes.attr (aCC, "mixed");
      final String sCTM = aCC.getParent () == null ? null : XsdNodes.attr (aCC.getParent (), "mixed");
      if (sCCM != null && sCTM != null)
      {
        final String sA = XsdWhiteSpace.collapse (sCCM);
        final String sB = XsdWhiteSpace.collapse (sCTM);
        final boolean bA = "true".equals (sA) || "1".equals (sA);
        final boolean bB = "true".equals (sB) || "1".equals (sB);
        if (bA != bB)
          throw XsdCompiler.invalid ("src-ct.5", "conflicting @mixed on complexType and complexContent");
      }
    }
    if (XsdNodes.boolAttrTrue (aCC, "mixed"))
      bMixed = true;
    final IXdmNode aExt = XsdNodes.firstXSChild (aCC, "extension");
    final IXdmNode aRes = XsdNodes.firstXSChild (aCC, "restriction");
    IXdmNode aBody = aExt;
    aCT.m_sDerivation = XsdDerivation.EXTENSION;
    if (aBody == null)
    {
      aBody = aRes;
      aCT.m_sDerivation = XsdDerivation.RESTRICTION;
    }
    if (aBody == null)
      throw XsdCompiler.invalid ("", "complexContent without extension/restriction");
    final IXsdType aBase = m_aC.resolveType (aBody, XsdNodes.attrOrEmpty (aBody, "base"));
    aCT.m_aBaseType = aBase;
    aCT.m_aParticle = _parseContentModel (aBody);
    XsdComponentChecks.checkElementConsistency (aCT.m_aParticle);
    final XsdEffectiveAttributes aAttrs = _parseAttributes (aBody);
    aCT.m_aAttrUses = aAttrs.uses ();
    aCT.m_aAttrWildcard = aAttrs.wildcard ();
    aCT.m_aAsserts = parseAsserts (aBody);
    aCT.m_eKind = bMixed ? EXsdContentKind.MIXED : EXsdContentKind.ELEMENT_ONLY;
    // An extension that adds only attributes inherits a mixed base's content
    // type verbatim (XSD 3.4.2 clause 2.3.1)
    if (XsdDerivation.EXTENSION.equals (aCT.m_sDerivation) &&
        aCT.m_aParticle == null &&
        !bMixed &&
        aBase instanceof final XsdComplexType aBC &&
        aBC.m_eKind == EXsdContentKind.MIXED)
      aCT.m_eKind = EXsdContentKind.MIXED;
    _applyOpenContent (aCT, aBody);
  }

  /** go-xslt <code>simpleContentType</code>: the simple content type of a type. */
  @Nullable
  static XsdSimpleType simpleContentType (@Nullable final IXsdType aType)
  {
    if (aType instanceof final XsdSimpleType aST)
      return aST;
    if (aType instanceof final XsdComplexType aCT)
      return aCT.m_aSimpleType;
    return null;
  }

  /**
   * go-xslt <code>intersectWildcards</code>: the complete attribute wildcard is the intersection of
   * the own one and those of the referenced groups (XSD 1.1 Part 1, 3.6.2.2 and 3.10.6.4).
   * <p>
   * A <code>null</code> operand yields the other one, and if either operand is a union (has parts)
   * <code>aA</code> is returned unchanged. Otherwise a new wildcard is built: processContents is
   * that of <code>aA</code> (the caller passes the local wildcard or the first group wildcard
   * first); the notNamespace sets, the notQName names, the <code>##defined</code> flag and its
   * names are united. The namespace constraint is the other operand's if one is <code>##any</code>;
   * two <code>##other</code> of the same target namespace stay <code>##other</code>; of different
   * ones they are, under 1.1, <code>##other</code> that also excludes the second target namespace
   * (3.10.6.4 clause 4: the union of the excluded sets); under 1.0 the one of a non-absent target
   * namespace if the other's is absent, and not expressible if both are non-absent (1.0 3.10.6
   * clause 5 with Errata E1-10); <code>##other</code> with a list keeps the list members that are
   * neither the <code>##other</code> target namespace nor absent; two lists keep the members of
   * <code>aA</code> also in <code>aB</code>.
   *
   * @param aA
   *        The first operand; may be <code>null</code>.
   * @param aB
   *        The second operand; may be <code>null</code>.
   * @param bXsd11
   *        <code>true</code> for the XSD 1.1 rules.
   * @return The intersection, <code>null</code> only if both operands are <code>null</code>.
   * @throws XsdInvalidException
   *         under 1.0 for two <code>##other</code> of different target namespaces
   */
  @Nullable
  static XsdWildcard intersectWildcards (@Nullable final XsdWildcard aA,
                                         @Nullable final XsdWildcard aB,
                                         final boolean bXsd11)
  {
    if (aA == null)
      return aB;
    if (aB == null)
      return aA;
    if (aA.m_aParts.isNotEmpty () || aB.m_aParts.isNotEmpty ())
    {
      // A union operand: leave the already computed result alone
      return aA;
    }
    final XsdWildcard ret = new XsdWildcard ();
    // The first operand's processContents (3.6.2.2)
    ret.m_sProcess = aA.m_sProcess;
    ret.m_sTargetNS = aA.m_sTargetNS;
    ret.m_aNotNS.addAll (aA.m_aNotNS);
    ret.m_aNotNS.addAll (aB.m_aNotNS);
    ret.m_aNotNames.addAll (aA.m_aNotNames);
    ret.m_aNotNames.addAll (aB.m_aNotNames);
    // ##defined survives an intersection when either operand carries it
    ret.m_bNotDefined = aA.m_bNotDefined || aB.m_bNotDefined;
    ret.m_aNotDefNames.addAll (aA.m_aNotDefNames);
    ret.m_aNotDefNames.addAll (aB.m_aNotDefNames);
    if (XsdWildcard.NS_ANY.equals (aA.m_sNsMode))
    {
      ret.m_sNsMode = aB.m_sNsMode;
      ret.m_aNamespaces = aB.m_aNamespaces;
      ret.m_sTargetNS = aB.m_sTargetNS;
    }
    else
      if (XsdWildcard.NS_ANY.equals (aB.m_sNsMode))
      {
        ret.m_sNsMode = aA.m_sNsMode;
        ret.m_aNamespaces = aA.m_aNamespaces;
      }
      else
        if (XsdWildcard.NS_OTHER.equals (aA.m_sNsMode) && XsdWildcard.NS_OTHER.equals (aB.m_sNsMode))
        {
          ret.m_sNsMode = XsdWildcard.NS_OTHER;
          if (!aA.m_sTargetNS.equals (aB.m_sTargetNS))
          {
            // Two different negations: under 1.1 the union of the excluded
            // namespaces. Under 1.0 (Errata E1-10) ##other always excludes
            // absent, so the negation of absent yields the other operand;
            // two negated namespace names are not expressible
            if (!bXsd11)
            {
              if (aA.m_sTargetNS.isEmpty ())
                ret.m_sTargetNS = aB.m_sTargetNS;
              else
                if (!aB.m_sTargetNS.isEmpty ())
                  throw XsdCompiler.invalid ("src-ct.4",
                                             "the intersection of the ##other wildcards of " +
                                                         XsdLexHelper.quote (aA.m_sTargetNS) +
                                                         " and " +
                                                         XsdLexHelper.quote (aB.m_sTargetNS) +
                                                         " is not expressible");
            }
            else
              ret.m_aNotNS.add (aB.m_sTargetNS);
          }
        }
        else
          if (XsdWildcard.NS_OTHER.equals (aA.m_sNsMode))
          {
            ret.m_sNsMode = XsdWildcard.NS_LIST;
            ret.m_aNamespaces = _excludeNS (aB.m_aNamespaces, aA.m_sTargetNS);
          }
          else
            if (XsdWildcard.NS_OTHER.equals (aB.m_sNsMode))
            {
              ret.m_sNsMode = XsdWildcard.NS_LIST;
              ret.m_aNamespaces = _excludeNS (aA.m_aNamespaces, aB.m_sTargetNS);
            }
            else
            {
              ret.m_sNsMode = XsdWildcard.NS_LIST;
              ret.m_aNamespaces = new CommonsArrayList <> ();
              for (final String sNS : aA.m_aNamespaces)
                if (aB.m_aNamespaces.contains (sNS))
                  ret.m_aNamespaces.add (sNS);
            }
    return ret;
  }

  /**
   * Compile the XPath of an assertion or a type alternative. A static error is a schema error. The
   * static base URI is the [base URI] of the host element (XSD 1.1 Part 1, 3.13.2 {base URI}).
   */
  @NonNull
  private CompiledXPath _compileTest (@NonNull final String sTest,
                                      @Nullable final String sBaseUri,
                                      @NonNull final ICommonsOrderedMap <String, String> aNS,
                                      @NonNull final String sDefaultNS,
                                      final boolean bValueVar,
                                      @NonNull final String sWhat)
  {
    final StaticContext aSC = new StaticContext ();
    for (final var aEntry : aNS.entrySet ())
      if (!aEntry.getKey ().isEmpty ())
        aSC.declareNamespace (aEntry.getKey (), aEntry.getValue ());
    aSC.setDefaultElementNamespace (sDefaultNS);
    aSC.setXsdVersion (m_aC.m_eVersion);
    aSC.setBaseUri (sBaseUri);
    if (bValueVar)
      aSC.declareVariable (XsdAssertions.VAR_VALUE);
    try
    {
      return XPathCompiler.compile (sTest, aSC);
    }
    catch (final XPathException ex)
    {
      throw XsdCompiler.invalid ("", "invalid XPath in " + sWhat + ": " + ex.getMessage ());
    }
  }

  /**
   * go-xslt <code>parseAssert</code>: an XSD 1.1 xs:assert or xs:assertion (XSD 1.1 Part 1,
   * 3.13.2). Records the <code>test</code> (empty if absent), the in-scope namespaces, the resolved
   * XPath default namespace and the messages, and compiles the test with <code>$value</code>
   * declared.
   *
   * @throws XsdInvalidException
   *         if the test has a static XPath error
   */
  @NonNull
  XsdAssertion parseAssert (@NonNull final IXdmNode aNode)
  {
    final XsdAssertion ret = new XsdAssertion ();
    ret.m_sTest = XsdNodes.attrOrEmpty (aNode, "test");
    ret.m_aNS = XsdNodes.inScopeNamespaces (aNode);
    ret.m_sDefaultNS = m_aC.m_aIdentity.resolveXPathDefaultNamespace (aNode);
    ret.m_aMsgs = XsdMessages.messagesOf (aNode);
    ret.m_aXPath = _compileTest (ret.m_sTest,
                                 FnAccessor.getBaseUri (aNode),
                                 ret.m_aNS,
                                 ret.m_sDefaultNS,
                                 true,
                                 "@test");
    return ret;
  }

  /**
   * go-xslt <code>parseAsserts</code>: the xs:assert children of a complex type body, extension or
   * restriction, in document order. If there is at least one, the schema is marked as having
   * assertions.
   */
  @NonNull
  ICommonsList <XsdAssertion> parseAsserts (@NonNull final IXdmNode aNode)
  {
    final ICommonsList <XsdAssertion> ret = new CommonsArrayList <> ();
    for (final IXdmNode aChild : XsdNodes.children (aNode))
      if (XsdNodes.isXS (aChild, "assert"))
        ret.add (parseAssert (aChild));
    if (ret.isNotEmpty ())
      m_aC.m_aSchema.m_bHasAsserts = true;
    return ret;
  }

  /**
   * go-xslt <code>parseAlternatives</code>: the xs:alternative children of an element declaration
   * (XSD 1.1 conditional type assignment, XSD 1.1 Part 1, 3.12.2), in document order. Only the last
   * alternative may omit <code>test</code>; a present test is compiled without <code>$value</code>.
   * The type is the <code>type</code> attribute, else an inline xs:complexType, else an inline
   * xs:simpleType; an alternative with none of them keeps no type.
   *
   * @throws XsdInvalidException
   *         for a missing test on a non-last alternative, a static XPath error or an unresolved
   *         type
   */
  @NonNull
  ICommonsList <XsdTypeAlternative> parseAlternatives (@NonNull final IXdmNode aNode)
  {
    final ICommonsList <XsdTypeAlternative> ret = new CommonsArrayList <> ();
    IXdmNode aLast = null;
    for (final IXdmNode aChild : XsdNodes.children (aNode))
      if (XsdNodes.isXS (aChild, "alternative"))
        aLast = aChild;
    for (final IXdmNode aChild : XsdNodes.children (aNode))
    {
      if (!XsdNodes.isXS (aChild, "alternative"))
        continue;
      final String sTest = XsdNodes.attr (aChild, "test");
      // Only the last alternative (the default) may omit @test (3.3.3)
      if (sTest == null && aChild != aLast)
        throw XsdCompiler.invalid ("", "only the last xs:alternative may omit @test");
      final XsdTypeAlternative aAlt = new XsdTypeAlternative ();
      aAlt.m_aNS = XsdNodes.inScopeNamespaces (aChild);
      aAlt.m_sDefaultNS = m_aC.m_aIdentity.resolveXPathDefaultNamespace (aChild);
      if (sTest != null)
      {
        aAlt.m_aXPath = _compileTest (sTest,
                                      FnAccessor.getBaseUri (aChild),
                                      aAlt.m_aNS,
                                      aAlt.m_sDefaultNS,
                                      false,
                                      "xs:alternative/@test");
        aAlt.m_sRawTest = sTest;
      }
      final String sTypeRef = XsdNodes.attr (aChild, "type");
      if (sTypeRef != null)
        aAlt.m_aType = m_aC.resolveType (aChild, sTypeRef);
      else
      {
        final IXdmNode aInlineCT = XsdNodes.firstXSChild (aChild, "complexType");
        if (aInlineCT != null)
        {
          final XsdComplexType aCT = new XsdComplexType ();
          parseComplexTypeInto (aCT, aInlineCT);
          aAlt.m_aType = aCT;
        }
        else
        {
          final IXdmNode aInlineST = XsdNodes.firstXSChild (aChild, "simpleType");
          if (aInlineST != null)
          {
            final XsdSimpleType aST = new XsdSimpleType ();
            m_aC.m_aSimpleTypes.parseSimpleTypeInto (aST, aInlineST);
            aAlt.m_aType = aST;
          }
        }
      }
      ret.add (aAlt);
    }
    return ret;
  }

  /**
   * go-xslt <code>parseWildcard</code>: an xs:any or xs:anyAttribute (XSD 1.1 Part 1, 3.10.2.2).
   * processContents defaults to strict and is taken verbatim otherwise. <code>namespace</code>:
   * absent or <code>##any</code> admits any namespace, <code>##other</code> any other than the
   * target namespace and absent, an empty value nothing, and a list the named namespaces with
   * <code>##targetNamespace</code> and <code>##local</code> resolved. <code>notNamespace</code>
   * (1.1) adds excluded namespaces the same way and must not be empty or combined with
   * <code>namespace</code>. <code>notQName</code> (1.1) adds excluded names: <code>##defined</code>
   * excludes every global element (or attribute) declaration known at this point,
   * <code>##definedSibling</code> (not on xs:anyAttribute) sets the sibling flag, and a QName must
   * use a declared prefix and lie in a namespace the wildcard admits.
   *
   * @throws XsdInvalidException
   *         for an invalid <code>##</code> token or QName, or a violation of the rules above
   */
  @NonNull
  XsdWildcard parseWildcard (@NonNull final IXdmNode aNode)
  {
    final XsdWildcard aWC = new XsdWildcard ();
    aWC.m_sTargetNS = m_aC.m_sTNS;
    aWC.m_sProcess = XsdWildcard.PROCESS_STRICT;
    final String sProcess = XsdNodes.attr (aNode, "processContents");
    if (sProcess != null)
      aWC.m_sProcess = sProcess;
    final String sNSC = XsdNodes.attr (aNode, "namespace");
    final String sNotNS = XsdNodes.attr (aNode, "notNamespace");
    final String sLocal = XsdNodes.localName (aNode);
    if (sNSC != null && sNotNS != null)
      throw XsdCompiler.invalid ("", "xs:" + sLocal + " must not carry both namespace and notNamespace");
    if (sNSC != null && sNSC.isEmpty ())
    {
      // An explicit empty list admits nothing
      aWC.m_sNsMode = XsdWildcard.NS_LIST;
    }
    else
      if (sNSC == null || "##any".equals (sNSC))
        aWC.m_sNsMode = XsdWildcard.NS_ANY;
      else
        if ("##other".equals (sNSC))
          aWC.m_sNsMode = XsdWildcard.NS_OTHER;
        else
        {
          aWC.m_sNsMode = XsdWildcard.NS_LIST;
          for (final String sToken : XsdLexHelper.xmlFields (sNSC))
          {
            if ("##targetNamespace".equals (sToken))
              aWC.m_aNamespaces.add (m_aC.m_sTNS);
            else
              if ("##local".equals (sToken))
                aWC.m_aNamespaces.add ("");
              else
                if (sToken.startsWith ("##"))
                  throw XsdCompiler.invalid ("", "invalid wildcard namespace token " + XsdLexHelper.quote (sToken));
                else
                  aWC.m_aNamespaces.add (sToken);
          }
        }
    if (sNotNS != null)
    {
      // XSD 1.1 @notNamespace: everything except these namespaces
      final ICommonsList <String> aTokens = XsdLexHelper.xmlFields (sNotNS);
      if (aTokens.isEmpty ())
        throw XsdCompiler.invalid ("", "notNamespace must not be empty");
      for (final String sToken : aTokens)
      {
        if ("##targetNamespace".equals (sToken))
          aWC.m_aNotNS.add (m_aC.m_sTNS);
        else
          if ("##local".equals (sToken))
            aWC.m_aNotNS.add ("");
          else
            if (sToken.startsWith ("##"))
              throw XsdCompiler.invalid ("", "invalid notNamespace token " + XsdLexHelper.quote (sToken));
            else
              aWC.m_aNotNS.add (sToken);
      }
    }
    final String sNotQName = XsdNodes.attr (aNode, "notQName");
    if (sNotQName != null)
    {
      final boolean bAttrWildcard = "anyAttribute".equals (sLocal);
      for (final String sToken : XsdLexHelper.xmlFields (sNotQName))
      {
        if ("##defined".equals (sToken))
        {
          // Every global declaration of the schema; pass 1 registered them all
          aWC.m_bNotDefined = true;
          if (bAttrWildcard)
            aWC.m_aNotDefNames.addAll (m_aC.m_aSchema.m_aAttributes.keySet ());
          else
            aWC.m_aNotDefNames.addAll (m_aC.m_aSchema.m_aElements.keySet ());
        }
        else
          if ("##definedSibling".equals (sToken))
          {
            if (bAttrWildcard)
              throw XsdCompiler.invalid ("", "##definedSibling is not allowed on xs:anyAttribute");
            aWC.m_bNotSibling = true;
          }
          else
            if (sToken.startsWith ("##"))
              throw XsdCompiler.invalid ("", "invalid notQName token " + XsdLexHelper.quote (sToken));
            else
            {
              if (!XsdLexHelper.validQNameLexical (sToken))
                throw XsdCompiler.invalid ("", "invalid QName in notQName " + XsdLexHelper.quote (sToken));
              final int i = sToken.indexOf (':');
              if (i >= 0 && XsdNodes.lookupPrefix (aNode, sToken.substring (0, i)) == null)
                throw XsdCompiler.invalid ("", "undeclared prefix in notQName " + XsdLexHelper.quote (sToken));
              final XsdName n = XsdNodes.resolveQName (aNode, sToken);
              // A name the wildcard would not admit anyway cannot be excluded
              if (!aWC.admitsNamespace (n.space ()))
                throw XsdCompiler.invalid ("",
                                           "notQName " +
                                               XsdLexHelper.quote (sToken) +
                                               " is not in a namespace the wildcard allows");
              aWC.m_aNotNames.add (n);
            }
      }
    }
    return aWC;
  }

  /**
   * go-xslt <code>parseParticle</code>: one particle (model group, group reference, element or
   * wildcard) with its occurrence bounds, one nesting level deeper. A group reference resolves like
   * an attribute group reference: src-resolve for a namespace that is not imported, the original
   * group for a self-reference inside xs:redefine, then the chameleon-adjusted name. An element
   * particle keeps the element's documentation.
   *
   * @throws XsdInvalidException
   *         for a group without <code>ref</code>, an unresolved reference or an element that is no
   *         particle
   */
  @NonNull
  XsdParticle parseParticle (@NonNull final IXdmNode aNode)
  {
    m_aC.enterNesting ();
    try
    {
      final int [] aOccurs = _occursOf (aNode);
      final int nMin = aOccurs[0];
      final int nMax = aOccurs[1];
      final String sLocal = XsdNodes.localName (aNode);
      switch (sLocal)
      {
        case "sequence":
        case "choice":
        case "all":
          return new XsdParticle (nMin, nMax, _parseModelGroup (aNode));
        case "group":
        {
          final String sRef = XsdNodes.attr (aNode, "ref");
          if (sRef == null)
            throw XsdCompiler.invalid ("", "group without a ref");
          final XsdName aGroupName = XsdNodes.resolveQName (aNode, sRef);
          XsdModelGroup aGroup = m_aC.m_aGroups.get (aGroupName);
          if (aGroup != null && !m_aC.reachableNS (aGroupName.space ()))
            throw XsdCompiler.invalid ("src-resolve",
                                       "group " + aGroupName + " is in a namespace this schema does not import");
          final XsdModelGroup aOrig = m_aC.m_aRedefineGroup.get (aGroupName);
          if (aOrig != null && XsdCompiler.withinRedefine (aNode))
          {
            // Reference to a redefined group from inside the redefine
            aGroup = aOrig;
          }
          if (aGroup == null)
            throw XsdCompiler.invalid ("", "unresolved group ref " + sRef);
          final XsdParticle ret = new XsdParticle (nMin, nMax, aGroup);
          ret.m_bGroupRef = true;
          return ret;
        }
        case "element":
        {
          final XsdElementDecl aDecl = _parseLocalElement (aNode);
          final XsdParticle ret = new XsdParticle (nMin, nMax, aDecl);
          final ICommonsList <XsdDocumentation> aDocs = m_aC.docsOf (aNode);
          if (aDocs.isNotEmpty ())
            ret.m_aDocs = aDocs;
          return ret;
        }
        case "any":
          return new XsdParticle (nMin, nMax, parseWildcard (aNode));
        default:
          throw XsdCompiler.invalid ("", "unexpected particle xs:" + sLocal);
      }
    }
    finally
    {
      m_aC.leaveNesting ();
    }
  }

  /**
   * go-xslt <code>parseComplexTypeInto</code>: fill a complex type from an xs:complexType element
   * (XSD 1.1 Part 1, 3.4.2), one nesting level deeper. The type is registered for the whole-schema
   * checks; abstract, <code>final</code> and <code>block</code> are read, the latter two falling
   * back to finalDefault and blockDefault. xs:simpleContent and xs:complexContent are delegated;
   * otherwise the shorthand form (an implicit restriction of xs:anyType) takes the direct model
   * group, attributes and assertions, and the kind is mixed, element-only or empty (no particle),
   * followed by the open content. The defaultAttributes group is merged in all three forms.
   */
  void parseComplexTypeInto (@NonNull final XsdComplexType aCT, @NonNull final IXdmNode aNode)
  {
    m_aC.enterNesting ();
    try
    {
      // Named and anonymous alike, for the whole-schema checks
      m_aC.m_aAllCTs.add (aCT);
      aCT.m_aDocs = m_aC.docsOf (aNode);
      aCT.m_bAbstract = XsdNodes.attrIs (aNode, "abstract", "true");
      final String sFinal = XsdNodes.attr (aNode, "final");
      if (sFinal != null)
        aCT.m_aFinal = XsdDerivation.parseBlockSet (sFinal);
      else
        if (!m_aC.m_sFinalDefault.isEmpty ())
          aCT.m_aFinal = XsdDerivation.parseBlockSet (m_aC.m_sFinalDefault);
      final String sBlock = XsdNodes.attr (aNode, "block");
      if (sBlock != null)
        aCT.m_aBlock = XsdDerivation.parseBlockSet (sBlock);
      else
        if (!m_aC.m_sBlockDefault.isEmpty ())
          aCT.m_aBlock = XsdDerivation.parseBlockSet (m_aC.m_sBlockDefault);
      final boolean bMixed = XsdNodes.boolAttrTrue (aNode, "mixed");
      final IXdmNode aSC = XsdNodes.firstXSChild (aNode, "simpleContent");
      if (aSC != null)
      {
        _parseSimpleContent (aCT, aSC);
        _applyDefaultAttrs (aCT, aNode);
        return;
      }
      final IXdmNode aCC = XsdNodes.firstXSChild (aNode, "complexContent");
      if (aCC != null)
      {
        _parseComplexContent (aCT, aCC, bMixed);
        _applyDefaultAttrs (aCT, aNode);
        return;
      }
      // Shorthand: a direct model group plus attributes, an implicit
      // restriction of xs:anyType
      final XsdParticle aParticle = _parseContentModel (aNode);
      aCT.m_aParticle = aParticle;
      XsdComponentChecks.checkElementConsistency (aParticle);
      final XsdEffectiveAttributes aAttrs = _parseAttributes (aNode);
      aCT.m_aAttrUses = aAttrs.uses ();
      aCT.m_aAttrWildcard = aAttrs.wildcard ();
      aCT.m_aAsserts = parseAsserts (aNode);
      if (bMixed)
        aCT.m_eKind = EXsdContentKind.MIXED;
      else
        aCT.m_eKind = aParticle != null ? EXsdContentKind.ELEMENT_ONLY : EXsdContentKind.EMPTY;
      _applyOpenContent (aCT, aNode);
      _applyDefaultAttrs (aCT, aNode);
    }
    finally
    {
      m_aC.leaveNesting ();
    }
  }

  /**
   * go-xslt <code>parseGroupBody</code>: the model group of a named group definition, from its
   * first xs:sequence, xs:choice or xs:all child.
   *
   * @throws XsdInvalidException
   *         if there is no such child
   */
  @NonNull
  XsdModelGroup parseGroupBody (@NonNull final IXdmNode aNode)
  {
    for (final IXdmNode aChild : XsdNodes.children (aNode))
      if (XsdNodes.isXS (aChild, "sequence") || XsdNodes.isXS (aChild, "choice") || XsdNodes.isXS (aChild, "all"))
        return _parseModelGroup (aChild);
    throw XsdCompiler.invalid ("", "group without a model group");
  }

  /**
   * go-xslt <code>parseAttrGroupBody</code>: the uses and wildcard of an attribute group.
   * Prohibited uses contribute nothing through a group reference (attZ015).
   */
  @NonNull
  XsdAttributeGroup parseAttrGroupBody (@NonNull final IXdmNode aNode)
  {
    final XsdEffectiveAttributes aAttrs = _parseAttributes (aNode);
    final ICommonsList <XsdAttributeUse> aKept = new CommonsArrayList <> ();
    for (final XsdAttributeUse aUse : aAttrs.uses ())
      if (!aUse.m_bProhibited)
        aKept.add (aUse);
    return new XsdAttributeGroup (aKept, aAttrs.wildcard ());
  }
}
