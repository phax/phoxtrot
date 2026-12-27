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

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsSet;

/**
 * An <code>xs:any</code> or <code>xs:anyAttribute</code> - go-xslt
 * <code>wildcard</code>. The string-valued properties keep go-xslt's values
 * (see the constants).
 *
 * @author Philip Helger
 */
@NotThreadSafe
final class XsdWildcard implements IXsdTerm
{
  static final String NS_ANY = "any";
  static final String NS_OTHER = "other";
  static final String NS_LIST = "list";

  static final String PROCESS_STRICT = "strict";
  static final String PROCESS_LAX = "lax";
  static final String PROCESS_SKIP = "skip";

  /** {@link #NS_ANY}, {@link #NS_OTHER} or {@link #NS_LIST}. */
  String m_sNsMode = "";
  /** For {@link #NS_LIST}: the namespaces, <code>##local</code> as the empty string. */
  ICommonsList <String> m_aNamespaces = new CommonsArrayList <> ();
  /** The schema target namespace (for <code>##other</code>). */
  String m_sTargetNS = "";
  /** strict, lax or skip (the raw attribute value). */
  String m_sProcess = "";
  /** XSD 1.1 <code>@notNamespace</code> (<code>##local</code> as the empty string). */
  ICommonsList <String> m_aNotNS = new CommonsArrayList <> ();
  /** XSD 1.1 <code>@notQName</code> names, <code>##definedSibling</code> filled in later. */
  ICommonsList <XsdName> m_aNotNames = new CommonsArrayList <> ();
  boolean m_bNotSibling;
  /** <code>@notQName</code> listed <code>##defined</code>; its expansion is {@link #m_aNotDefNames}. */
  boolean m_bNotDefined;
  ICommonsList <XsdName> m_aNotDefNames = new CommonsArrayList <> ();
  /**
   * When non-empty this is a union wildcard: a name matches iff it matches any
   * part.
   */
  ICommonsList <XsdWildcard> m_aParts = new CommonsArrayList <> ();

  /** @return A new <code>##any</code> lax wildcard. */
  @NonNull
  static XsdWildcard anyLax ()
  {
    final XsdWildcard ret = new XsdWildcard ();
    ret.m_sNsMode = NS_ANY;
    ret.m_sProcess = PROCESS_LAX;
    return ret;
  }

  /**
   * @param sProcess
   *        processContents value.
   * @return Strictness rank: skip 0, lax 1, strict (and anything else) 2.
   */
  static int processRank (@NonNull final String sProcess)
  {
    switch (sProcess)
    {
      case PROCESS_SKIP:
        return 0;
      case PROCESS_LAX:
        return 1;
      default:
        return 2;
    }
  }

  /**
   * @param sNS
   *        Namespace URI, empty for none.
   * @return <code>true</code> if the namespace constraint (positive part plus
   *         <code>@notNamespace</code>, ignoring <code>@notQName</code>)
   *         admits the namespace; a union if one of its parts does.
   */
  boolean admitsNamespace (@NonNull final String sNS)
  {
    if (m_aParts.isNotEmpty ())
    {
      for (final XsdWildcard aPart : m_aParts)
        if (aPart.admitsNamespace (sNS))
          return true;
      return false;
    }
    if (m_aNotNS.contains (sNS))
      return false;
    switch (m_sNsMode)
    {
      case NS_OTHER:
        return !sNS.equals (m_sTargetNS) && !sNS.isEmpty ();
      case NS_LIST:
        return m_aNamespaces.contains (sNS);
      default:
        return true;
    }
  }

  /**
   * @return <code>true</code> if the namespace constraint admits a namespace
   *         that it does not name (neither as list member, nor as
   *         <code>##other</code> target namespace, nor in
   *         <code>@notNamespace</code>) and that is not absent. Whether a
   *         wildcard admits such a namespace depends on nothing else, so one
   *         answer stands for all of them.
   */
  boolean admitsUnnamedNamespace ()
  {
    if (m_aParts.isNotEmpty ())
    {
      for (final XsdWildcard aPart : m_aParts)
        if (aPart.admitsUnnamedNamespace ())
          return true;
      return false;
    }
    return NS_ANY.equals (m_sNsMode) || NS_OTHER.equals (m_sNsMode);
  }

  /**
   * Add the namespaces this wildcard names (list members, <code>##other</code>
   * target namespace, <code>@notNamespace</code>), also those of the parts of
   * a union.
   *
   * @param aTarget
   *        The set to add to. Modified.
   */
  void collectNamedNamespaces (@NonNull final ICommonsSet <String> aTarget)
  {
    for (final XsdWildcard aPart : m_aParts)
      aPart.collectNamedNamespaces (aTarget);
    aTarget.addAll (m_aNamespaces);
    aTarget.addAll (m_aNotNS);
    aTarget.add (m_sTargetNS);
  }

  /**
   * go-xslt <code>excludesDefined</code>: whether <code>##defined</code> is
   * among the disallowed names. A union excludes it only where every part
   * does (XSD 1.1 Part 1, 3.10.6.3), also through nested unions.
   *
   * @return <code>true</code> if <code>##defined</code> is excluded.
   */
  boolean excludesDefined ()
  {
    if (m_aParts.isEmpty ())
      return m_bNotDefined;
    for (final XsdWildcard aPart : m_aParts)
      if (!aPart.excludesDefined ())
        return false;
    return true;
  }

  /**
   * Add the names excluded by <code>@notQName</code> of this wildcard and of
   * the parts of a union.
   *
   * @param aTarget
   *        The list to add to. Modified.
   */
  void collectNotNames (@NonNull final ICommonsList <XsdName> aTarget)
  {
    for (final XsdWildcard aPart : m_aParts)
      aPart.collectNotNames (aTarget);
    aTarget.addAll (m_aNotNames);
  }

  /**
   * @param aName
   *        The expanded name.
   * @param bUseDefined
   *        Whether the <code>##defined</code> exclusion applies.
   * @return <code>true</code> if this wildcard admits the name. A union admits
   *         a name unless every part excludes it; <code>##defined</code>
   *         applies in a union only where every part carries it.
   */
  boolean admits (@NonNull final XsdName aName, final boolean bUseDefined)
  {
    if (m_aParts.isNotEmpty ())
    {
      final boolean bPartsUseDefined = bUseDefined && excludesDefined ();
      for (final XsdWildcard aPart : m_aParts)
        if (aPart.admits (aName, bPartsUseDefined))
          return true;
      return false;
    }
    final String sNS = aName.space ();
    if (m_aNotNS.contains (sNS))
      return false;
    if (m_aNotNames.contains (aName))
      return false;
    if (bUseDefined && m_aNotDefNames.contains (aName))
      return false;
    switch (m_sNsMode)
    {
      case NS_ANY:
        return true;
      case NS_OTHER:
        return !sNS.equals (m_sTargetNS) && !sNS.isEmpty ();
      case NS_LIST:
        return m_aNamespaces.contains (sNS);
      default:
        return false;
    }
  }

  /**
   * go-xslt <code>wildcardMatches</code>.
   *
   * @param aName
   *        The expanded name.
   * @return <code>true</code> if the wildcard admits the name, see
   *         {@link #admits(XsdName, boolean)}.
   */
  boolean matches (@NonNull final XsdName aName)
  {
    return admits (aName, true);
  }

  @Override
  public String toString ()
  {
    return "XsdWildcard[" + m_sNsMode + " " + m_aNamespaces + " " + m_sProcess + "]";
  }
}
