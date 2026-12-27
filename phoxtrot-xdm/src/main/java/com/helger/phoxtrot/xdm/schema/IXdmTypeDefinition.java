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
package com.helger.phoxtrot.xdm.schema;

import java.util.function.UnaryOperator;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xdm.XdmValidationException;

/**
 * A schema type definition of the schema component model, simple or complex. Two instances
 * describing the same component are equal.
 *
 * @author Philip Helger
 */
public interface IXdmTypeDefinition
{
  /**
   * Get the name of the type.
   *
   * @return The type name, <code>null</code> for an anonymous type.
   */
  @Nullable
  XdmQName getName ();

  /**
   * Check whether the type is anonymous.
   *
   * @return <code>true</code> if the type is anonymous.
   */
  default boolean isAnonymous ()
  {
    return getName () == null;
  }

  /**
   * Get the type annotation name of a node annotated with this type.
   *
   * @return The name a node annotated with this type reports as its type annotation: the type name,
   *         or for an anonymous type a name whose local part starts with <code>#</code>.
   */
  @NonNull
  default XdmQName getAnnotationName ()
  {
    final XdmQName aName = getName ();
    return aName != null ? aName : new XdmQName ("", "#anonymous");
  }

  /**
   * Check whether the definition is part of a full schema component model.
   *
   * @return <code>true</code> if the definition is part of a full schema component model.
   *         <code>false</code> for a provider that only knows type names and derivation (the JDK
   *         validator): then the content type, member types and base type are not known,
   *         {@link #validate(String, UnaryOperator)} is not supported, and the simple content type
   *         of a complex type is the type itself.
   */
  default boolean hasComponentModel ()
  {
    return true;
  }

  /**
   * Check whether the type is a complex type.
   *
   * @return <code>true</code> for a complex type, <code>false</code> for a simple type.
   */
  boolean isComplex ();

  /**
   * Get the content type.
   *
   * @return The content type. A simple type has {@link EXdmContentType#SIMPLE} content.
   */
  @NonNull
  EXdmContentType getContentType ();

  /**
   * Get the simple type of the content.
   *
   * @return The simple type of the content: the type itself for a simple type, the content simple
   *         type for a complex type with simple content, otherwise <code>null</code>.
   */
  @Nullable
  IXdmTypeDefinition getSimpleContentType ();

  /**
   * Get the variety of a simple type.
   *
   * @return The variety of a simple type, <code>null</code> for a complex type and for
   *         <code>xs:anySimpleType</code>.
   */
  @Nullable
  EXdmSimpleVariety getVariety ();

  /**
   * Get the item type of a list type.
   *
   * @return The item type of a list type, otherwise <code>null</code>.
   */
  @Nullable
  IXdmTypeDefinition getItemType ();

  /**
   * Get the member types of a union type.
   *
   * @return The member types of a union type (empty for other types).
   */
  @NonNull
  ICommonsList <IXdmTypeDefinition> getMemberTypes ();

  /**
   * Check whether a union type has facets: a non-empty {facets} property,
   * which a restriction of a union shares with the union it restricts (an
   * assertion is a facet in XSD 1.1). Such a union is no pure union type (XPath
   * 3.1 section 2.5.6.1).
   *
   * @return <code>true</code> if the type is a union type with facets. The
   *         default <code>false</code> is the answer of a provider without a
   *         component model.
   */
  default boolean hasUnionFacets ()
  {
    return false;
  }

  /**
   * Get the built-in atomic type of an atomic type.
   *
   * @return The most specific built-in atomic type an atomic type is, or is derived from;
   *         <code>null</code> for other types.
   */
  @Nullable
  XdmQName getBuiltinAtomicType ();

  /**
   * Get the base type definition.
   *
   * @return The base type definition, <code>null</code> for <code>xs:anyType</code>.
   */
  @Nullable
  IXdmTypeDefinition getBaseType ();

  /**
   * The schema derivation check: is this type the given type, or derived from it by restriction or
   * extension? Union membership and list item types are not derivation steps here.
   *
   * @param aBase
   *        The candidate base type.
   * @return <code>true</code> if derived.
   */
  boolean isDerivedFrom (@NonNull IXdmTypeDefinition aBase);

  /**
   * The derivation check by name: is this type the named type, or derived from it by restriction or
   * extension?
   *
   * @param aBase
   *        The name of the candidate base type.
   * @return <code>true</code> if derived.
   */
  boolean isDerivedFrom (@NonNull XdmQName aBase);

  /**
   * Check whether the type is namespace-sensitive.
   *
   * @return <code>true</code> if the type is <code>xs:QName</code> or <code>xs:NOTATION</code> or
   *         derived from one of them, or a list or union with such an item or member type.
   */
  boolean isNamespaceSensitive ();

  /**
   * Validate a lexical value against this simple type (or the simple content type of a complex
   * type).
   *
   * @param sLexical
   *        The value.
   * @param aNamespaceResolver
   *        Prefix to namespace URI (the empty prefix gives the default namespace), for
   *        namespace-sensitive types. May be <code>null</code>.
   * @return The atomic values: one for an atomic type, one per item for a list type.
   * @throws XdmValidationException
   *         if the value is not valid
   */
  @NonNull
  ICommonsList <XdmTypedToken> validate (@NonNull String sLexical,
                                         @Nullable UnaryOperator <String> aNamespaceResolver) throws XdmValidationException;
}
