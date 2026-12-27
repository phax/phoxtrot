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

import java.util.Comparator;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.ThreadSafe;
import com.helger.annotation.style.ReturnsMutableCopy;
import com.helger.base.concurrent.SimpleReadWriteLock;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.CommonsTreeSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsSet;
import com.helger.collection.commons.ICommonsSortedSet;

/**
 * The read-only schema component model of a compiled {@link XsdSchema} (go-xslt
 * <code>model.go</code>). The view classes wrap the compiler's own components,
 * which stay free to change: only what is exposed here is API. A view is
 * immutable and safe for concurrent use; wrappers are created lazily and
 * cached, so the same component always yields the same view object.
 *
 * @author Philip Helger
 */
@ThreadSafe
public final class XsdSchemaView
{
  /** Bound for the walks of {@link #getAllUnresolved()} over nested types. */
  private static final int MAX_DEPTH = 4096;

  private static final Comparator <XsdName> NAME_ORDER = Comparator.comparing (XsdName::space)
                                                                    .thenComparing (XsdName::local);

  private final XsdSchema m_aSchema;
  private final SimpleReadWriteLock m_aRWLock = new SimpleReadWriteLock ();
  private final ICommonsMap <XsdElementDecl, XsdElementView> m_aElements = new CommonsHashMap <> ();
  private final ICommonsMap <XsdSimpleType, XsdSimpleTypeView> m_aSimpleTypes = new CommonsHashMap <> ();
  private final ICommonsMap <XsdComplexType, XsdComplexTypeView> m_aComplexTypes = new CommonsHashMap <> ();
  private final ICommonsMap <XsdAttributeDecl, XsdAttributeDeclView> m_aAttributes = new CommonsHashMap <> ();
  private XsdComplexTypeView m_aAnyType;
  /** The built-in simple types {@link #getType} was asked for, by local name. */
  private final ICommonsMap <String, XsdSimpleType> m_aBuiltins = new CommonsHashMap <> ();

  /**
   * Create the view of a compiled schema. No view object is built here; they
   * are made on first request.
   *
   * @param aSchema
   *        The compiled schema to expose.
   */
  XsdSchemaView (@NonNull final XsdSchema aSchema)
  {
    m_aSchema = aSchema;
  }

  /**
   * @param aMap
   *        A component map keyed by expanded name.
   * @return A new list of the map's names, ordered by namespace URI and then
   *         by local name.
   */
  @NonNull
  private static <T> ICommonsList <XsdName> _sortedNames (@NonNull final ICommonsMap <XsdName, T> aMap)
  {
    final ICommonsList <XsdName> ret = new CommonsArrayList <> (aMap.keySet ());
    ret.sort (NAME_ORDER);
    return ret;
  }

  /**
   * Part of {@link #getAllUnresolved()}: add <code>sWhere</code> to the output
   * if the simple type is the unresolved-reference placeholder
   * {@link XsdSimpleType#ABSENT}, otherwise descend into its base type, list
   * item type and union member types. Each real type is visited only once per
   * walk (shared <code>aSeen</code> set), so a type reached a second time from
   * another place is not reported again; the placeholder itself is never
   * marked seen and is reported for every place that refers to it. Walks
   * deeper than <code>MAX_DEPTH</code> and <code>null</code> stop silently.
   *
   * @param aType
   *        The simple type to inspect. May be <code>null</code>.
   * @param sWhere
   *        The description of the referring component, such as
   *        <code>element {urn:x}e</code>.
   * @param aSeen
   *        The components already visited in this walk. Modified.
   * @param aOut
   *        The collected descriptions. Modified.
   * @param nDepth
   *        The current nesting depth.
   */
  private static void _walkSimple (@Nullable final XsdSimpleType aType,
                                   @NonNull final String sWhere,
                                   @NonNull final ICommonsSet <Object> aSeen,
                                   @NonNull final ICommonsSortedSet <String> aOut,
                                   final int nDepth)
  {
    if (aType == null || nDepth > MAX_DEPTH)
      return;
    if (aType == XsdSimpleType.ABSENT)
    {
      aOut.add (sWhere);
      return;
    }
    if (!aSeen.add (aType))
      return;
    _walkSimple (aType.m_aBase, sWhere, aSeen, aOut, nDepth + 1);
    _walkSimple (aType.m_aItem, sWhere, aSeen, aOut, nDepth + 1);
    for (final XsdSimpleType aMember : aType.m_aMembers)
      _walkSimple (aMember, sWhere, aSeen, aOut, nDepth + 1);
  }

  /**
   * Part of {@link #getAllUnresolved()}: a simple type goes to
   * {@link #_walkSimple}; a complex type not yet seen has its base type, its
   * simple content type, its particle and the types of its attribute uses
   * walked. Inside a complex type the place reported becomes the type itself
   * (<code>type {ns}name</code>, or <code>an anonymous complex type</code>),
   * and for an attribute use the attribute. Anything else (including
   * <code>null</code>) is ignored, as is a walk deeper than
   * <code>MAX_DEPTH</code>.
   *
   * @param aType
   *        The type to inspect. May be <code>null</code>.
   * @param sWhere
   *        The description of the referring component, used for a simple
   *        type.
   * @param aSeen
   *        The components already visited in this walk. Modified.
   * @param aOut
   *        The collected descriptions. Modified.
   * @param nDepth
   *        The current nesting depth.
   */
  private static void _walkType (@Nullable final IXsdType aType,
                                 @NonNull final String sWhere,
                                 @NonNull final ICommonsSet <Object> aSeen,
                                 @NonNull final ICommonsSortedSet <String> aOut,
                                 final int nDepth)
  {
    if (nDepth > MAX_DEPTH)
      return;
    if (aType instanceof final XsdSimpleType aST)
      _walkSimple (aST, sWhere, aSeen, aOut, nDepth + 1);
    else
      if (aType instanceof final XsdComplexType aCT)
      {
        if (!aSeen.add (aCT))
          return;
        final String sCTWhere = aCT.m_aName.isZero () ? "an anonymous complex type" : "type " + aCT.m_aName;
        _walkType (aCT.m_aBaseType, sCTWhere, aSeen, aOut, nDepth + 1);
        _walkSimple (aCT.m_aSimpleType, sCTWhere, aSeen, aOut, nDepth + 1);
        _walkParticle (aCT.m_aParticle, sCTWhere, aSeen, aOut, nDepth + 1);
        for (final XsdAttributeUse aUse : aCT.m_aAttrUses)
          _walkSimple (aUse.m_aDecl.m_aType, "attribute " + aUse.m_aDecl.m_aName, aSeen, aOut, nDepth + 1);
      }
  }

  /**
   * Part of {@link #getAllUnresolved()}: for an element declaration not yet
   * seen its type is walked with <code>element {ns}name</code> as the place;
   * a model group has each of its particles walked; a wildcard has nothing to
   * resolve.
   *
   * @param aParticle
   *        The particle to inspect. May be <code>null</code>.
   * @param sWhere
   *        The description of the enclosing component, passed on to nested
   *        model groups.
   * @param aSeen
   *        The components already visited in this walk. Modified.
   * @param aOut
   *        The collected descriptions. Modified.
   * @param nDepth
   *        The current nesting depth.
   */
  private static void _walkParticle (@Nullable final XsdParticle aParticle,
                                     @NonNull final String sWhere,
                                     @NonNull final ICommonsSet <Object> aSeen,
                                     @NonNull final ICommonsSortedSet <String> aOut,
                                     final int nDepth)
  {
    if (aParticle == null || nDepth > MAX_DEPTH)
      return;
    if (aParticle.m_aTerm instanceof final XsdElementDecl aDecl)
    {
      if (aSeen.add (aDecl))
        _walkType (aDecl.m_aType, "element " + aDecl.m_aName, aSeen, aOut, nDepth + 1);
    }
    else
      if (aParticle.m_aTerm instanceof final XsdModelGroup aMG)
        for (final XsdParticle aSub : aMG.m_aParticles)
          _walkParticle (aSub, sWhere, aSeen, aOut, nDepth + 1);
  }

  @NonNull
  XsdSchema getSchema ()
  {
    return m_aSchema;
  }

  /**
   * Get the cached view of an element declaration, creating it on first use
   * (a read lock for the lookup, the write lock only to create).
   *
   * @param aDecl
   *        The element declaration.
   * @return The one view object for that declaration.
   */
  @NonNull
  XsdElementView element (@NonNull final XsdElementDecl aDecl)
  {
    final XsdElementView ret = m_aRWLock.readLockedGet ( () -> m_aElements.get (aDecl));
    if (ret != null)
      return ret;
    return m_aRWLock.writeLockedGet ( () -> m_aElements.computeIfAbsent (aDecl, k -> new XsdElementView (this, k)));
  }

  /**
   * Get the cached view of an attribute declaration, creating it on first
   * use.
   *
   * @param aDecl
   *        The attribute declaration.
   * @return The one view object for that declaration.
   */
  @NonNull
  XsdAttributeDeclView attr (@NonNull final XsdAttributeDecl aDecl)
  {
    final XsdAttributeDeclView ret = m_aRWLock.readLockedGet ( () -> m_aAttributes.get (aDecl));
    if (ret != null)
      return ret;
    return m_aRWLock.writeLockedGet ( () -> m_aAttributes.computeIfAbsent (aDecl,
                                                                           k -> new XsdAttributeDeclView (this, k)));
  }

  /**
   * Get the cached view of a simple type, creating it on first use.
   *
   * @param aType
   *        The simple type. May be <code>null</code>.
   * @return The one view object for that type, <code>null</code> for a
   *         <code>null</code> type.
   */
  @Nullable
  XsdSimpleTypeView simple (@Nullable final XsdSimpleType aType)
  {
    if (aType == null)
      return null;
    final XsdSimpleTypeView ret = m_aRWLock.readLockedGet ( () -> m_aSimpleTypes.get (aType));
    if (ret != null)
      return ret;
    return m_aRWLock.writeLockedGet ( () -> m_aSimpleTypes.computeIfAbsent (aType,
                                                                            k -> new XsdSimpleTypeView (this, k)));
  }

  /**
   * Get the cached view of a complex type, creating it on first use.
   *
   * @param aType
   *        The complex type.
   * @return The one view object for that type.
   */
  @NonNull
  XsdComplexTypeView complexType (@NonNull final XsdComplexType aType)
  {
    final XsdComplexTypeView ret = m_aRWLock.readLockedGet ( () -> m_aComplexTypes.get (aType));
    if (ret != null)
      return ret;
    return m_aRWLock.writeLockedGet ( () -> m_aComplexTypes.computeIfAbsent (aType,
                                                                             k -> new XsdComplexTypeView (this, k)));
  }

  /** @return The ur-type, standing in for an element declared without a type. */
  @NonNull
  XsdComplexTypeView anyTypeView ()
  {
    final XsdComplexTypeView ret = m_aRWLock.readLockedGet ( () -> m_aAnyType);
    if (ret != null)
      return ret;
    return m_aRWLock.writeLockedGet ( () -> {
      if (m_aAnyType == null)
      {
        final XsdComplexType aAny = new XsdComplexType (XsdComplexType.ANY_TYPE_NAME);
        aAny.m_eKind = EXsdContentKind.MIXED;
        final XsdModelGroup aSeq = new XsdModelGroup (EXsdCompositor.SEQUENCE);
        aSeq.m_aParticles.add (new XsdParticle (0, XsdConstants.UNBOUNDED, XsdWildcard.anyLax ()));
        aAny.m_aParticle = new XsdParticle (1, 1, aSeq);
        aAny.m_aAttrWildcard = XsdWildcard.anyLax ();
        m_aAnyType = new XsdComplexTypeView (this, aAny);
      }
      return m_aAnyType;
    });
  }

  /**
   * @param aType
   *        A simple or complex type. May be <code>null</code>.
   * @return The cached view of the type, <code>null</code> for
   *         <code>null</code> or any other kind of type.
   */
  @Nullable
  IXsdTypeDefinitionView typeDef (@Nullable final IXsdType aType)
  {
    if (aType instanceof final XsdSimpleType aST)
      return simple (aST);
    if (aType instanceof final XsdComplexType aCT)
    {
      // The compiler creates xs:anyType for every reference: one view
      if (aCT.isAnyType () && !m_aSchema.m_aTypes.containsKey (aCT.m_aName))
        return anyTypeView ();
      return complexType (aCT);
    }
    return null;
  }

  /**
   * Build a new (uncached) view of a wildcard. An empty namespace mode is
   * exposed as {@link XsdWildcard#NS_ANY}; the namespace list is copied.
   *
   * @param aWC
   *        The wildcard.
   * @return A new view.
   */
  @NonNull
  static XsdWildcardView wildcard (@NonNull final XsdWildcard aWC)
  {
    final String sMode = aWC.m_sNsMode.isEmpty () ? XsdWildcard.NS_ANY : aWC.m_sNsMode;
    return new XsdWildcardView (sMode, aWC.m_aNamespaces.getClone (), aWC.m_sProcess);
  }

  /**
   * Build a new view of a particle. The particle view itself is not cached:
   * its documentation is copied (empty if the particle has none), an element
   * term becomes the cached element view, a model group a new
   * {@link XsdModelGroupView} over the views of its particles (built
   * recursively), and a wildcard a new {@link XsdWildcardView}.
   *
   * @param aParticle
   *        The particle.
   * @return A new view.
   */
  @NonNull
  XsdParticleView particle (@NonNull final XsdParticle aParticle)
  {
    final ICommonsList <XsdDocumentation> aDocs = aParticle.m_aDocs == null ? new CommonsArrayList <> ()
                                                                             : aParticle.m_aDocs.getClone ();
    final IXsdTermView aTerm;
    if (aParticle.m_aTerm instanceof final XsdElementDecl aDecl)
      aTerm = element (aDecl);
    else
      if (aParticle.m_aTerm instanceof final XsdModelGroup aMG)
      {
        final ICommonsList <XsdParticleView> aParticles = new CommonsArrayList <> ();
        for (final XsdParticle aSub : aMG.m_aParticles)
          aParticles.add (particle (aSub));
        aTerm = new XsdModelGroupView (aMG.m_eCompositor, aParticles);
      }
      else
        aTerm = wildcard ((XsdWildcard) aParticle.m_aTerm);
    return new XsdParticleView (aDocs, aParticle.m_nMin, aParticle.m_nMax, aTerm);
  }

  /**
   * Get all global element declarations.
   *
   * @return The global element declarations, ordered by namespace then local
   *         name.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <XsdElementView> getAllGlobalElements ()
  {
    final ICommonsList <XsdElementView> ret = new CommonsArrayList <> ();
    for (final XsdName aName : _sortedNames (m_aSchema.m_aElements))
      ret.add (element (m_aSchema.m_aElements.get (aName)));
    return ret;
  }

  /**
   * Get all named type definitions.
   *
   * @return The named type definitions (user-defined and built-in ones the
   *         schema declares), ordered by namespace then local name.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <IXsdTypeDefinitionView> getAllGlobalTypes ()
  {
    final ICommonsList <IXsdTypeDefinitionView> ret = new CommonsArrayList <> ();
    for (final XsdName aName : _sortedNames (m_aSchema.m_aTypes))
    {
      final IXsdTypeDefinitionView aView = typeDef (m_aSchema.m_aTypes.get (aName));
      if (aView != null)
        ret.add (aView);
    }
    return ret;
  }

  /**
   * Get all global attribute declarations.
   *
   * @return The global attribute declarations, ordered by name.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <XsdAttributeDeclView> getAllGlobalAttributes ()
  {
    final ICommonsList <XsdAttributeDeclView> ret = new CommonsArrayList <> ();
    for (final XsdName aName : _sortedNames (m_aSchema.m_aAttributes))
      ret.add (attr (m_aSchema.m_aAttributes.get (aName)));
    return ret;
  }

  /**
   * Find a global element declaration by name.
   *
   * @param aName
   *        The element name.
   * @return The global element declaration, or <code>null</code>.
   */
  @Nullable
  public XsdElementView getElement (@NonNull final XsdName aName)
  {
    final XsdElementDecl aDecl = m_aSchema.m_aElements.get (aName);
    return aDecl == null ? null : element (aDecl);
  }

  /**
   * Find a named type definition by name.
   *
   * @param aName
   *        The type name.
   * @return The named type definition (a schema type or a built-in one), or
   *         <code>null</code>.
   */
  @Nullable
  public IXsdTypeDefinitionView getType (@NonNull final XsdName aName)
  {
    final IXsdType aType = m_aSchema.m_aTypes.get (aName);
    if (aType != null)
      return typeDef (aType);
    if (XsdConstants.NS_XS.equals (aName.space ()))
    {
      final String sLocal = aName.local ();
      if ("anyType".equals (sLocal))
        return anyTypeView ();
      // xs:untypedAtomic and xs:untyped are XDM types, no XML Schema types
      if ("untypedAtomic".equals (sLocal) || "untyped".equals (sLocal))
        return null;
      // Every built-in simple type of the schema's version: the lists
      // (xs:NMTOKENS), xs:anySimpleType; no 1.1 type in a 1.0 schema. One
      // type, and so one view, per name
      XsdSimpleType aBuiltin = m_aRWLock.readLockedGet ( () -> m_aBuiltins.get (sLocal));
      if (aBuiltin == null)
      {
        final XsdSimpleType aNew = XsdCompiler.builtinSimpleType (sLocal, m_aSchema.m_eVersion);
        if (aNew == null)
          return null;
        aBuiltin = m_aRWLock.writeLockedGet ( () -> m_aBuiltins.computeIfAbsent (sLocal, k -> aNew));
      }
      return simple (aBuiltin);
    }
    return null;
  }

  /**
   * Get the global elements that may substitute for a head element.
   *
   * @param aHead
   *        The head element name.
   * @return The global elements that may substitute for the head,
   *         transitively, the head excluded, in name order.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <XsdElementView> getAllSubstitutionMembers (@NonNull final XsdName aHead)
  {
    final ICommonsSet <XsdElementDecl> aSeen = new CommonsHashSet <> ();
    final ICommonsList <XsdElementDecl> aDecls = new CommonsArrayList <> ();
    final ICommonsList <XsdName> aStack = new CommonsArrayList <> ();
    aStack.add (aHead);
    while (aStack.isNotEmpty ())
    {
      final XsdName aCur = aStack.removeLast ();
      for (final XsdElementDecl aMember : m_aSchema.substMembersOf (aCur))
        if (aSeen.add (aMember))
        {
          aDecls.add (aMember);
          aStack.add (aMember.m_aName);
        }
    }
    aDecls.sort ( (a, b) -> NAME_ORDER.compare (a.m_aName, b.m_aName));
    final ICommonsList <XsdElementView> ret = new CommonsArrayList <> ();
    for (final XsdElementDecl aDecl : aDecls)
      ret.add (element (aDecl));
    return ret;
  }

  /**
   * The declarations whose type (or list item, union member, base) reference
   * names a type the schema does not define. The compiler accepts such a
   * schema (XSD 1.0 missing sub-components); the error surfaces at validation
   * time, but a tool walking the model must be told.
   *
   * @return Sorted descriptions such as <code>element {urn:x}e</code>.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <String> getAllUnresolved ()
  {
    final ICommonsSortedSet <String> aOut = new CommonsTreeSet <> ();
    final ICommonsSet <Object> aSeen = new CommonsHashSet <> ();
    for (final XsdName aName : _sortedNames (m_aSchema.m_aElements))
    {
      final XsdElementDecl aDecl = m_aSchema.m_aElements.get (aName);
      aSeen.add (aDecl);
      _walkType (aDecl.m_aType, "element " + aDecl.m_aName, aSeen, aOut, 0);
    }
    for (final XsdName aName : _sortedNames (m_aSchema.m_aTypes))
      _walkType (m_aSchema.m_aTypes.get (aName), "type " + aName, aSeen, aOut, 0);
    for (final XsdName aName : _sortedNames (m_aSchema.m_aAttributes))
      _walkSimple (m_aSchema.m_aAttributes.get (aName).m_aType, "attribute " + aName, aSeen, aOut, 0);
    return new CommonsArrayList <> (aOut);
  }

  @Override
  public String toString ()
  {
    return "XsdSchemaView[" + m_aSchema + "]";
  }
}
