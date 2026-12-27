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
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.value.EAtomicType;

/**
 * Attribute assessment of an element against a complex type (go-xslt
 * <code>attributes.go</code>). The attributes are checked against the
 * effective attribute uses and the attribute wildcard of the type.
 * <p>
 * A run that collects all errors reports every missing required attribute,
 * with the wording of the appinfo messages; otherwise the first error ends the
 * check.
 *
 * @author Philip Helger
 */
@Immutable
final class XsdAttributeValidator
{
  /** Up to this many uses a linear scan and a bit set replace the two maps. */
  private static final int INDEX_LINEAR_MAX = 64;

  @PresentForCodeCoverage
  private static final XsdAttributeValidator INSTANCE = new XsdAttributeValidator ();

  private XsdAttributeValidator ()
  {}

  /**
   * Answers the two questions validateAttributes asks about an element's
   * attribute uses - which use a name denotes (the last one of that name, as
   * a map filled in order would hold) and whether an attribute of a use's
   * name was present (go-xslt <code>attrUseIndex</code>).
   */
  @NotThreadSafe
  private static final class AttrUseIndex
  {
    private final ICommonsList <XsdAttributeUse> m_aUses;
    private long m_nSeen;
    private final ICommonsMap <XsdName, XsdAttributeUse> m_aByName;
    private final ICommonsSet <XsdName> m_aSeenSet;

    /**
     * Up to <code>INDEX_LINEAR_MAX</code> uses are searched linearly and presence
     * is kept as one bit per use position; above that a name map and a name
     * set are built once.
     *
     * @param aUses
     *        The attribute uses in order; kept, not copied.
     */
    AttrUseIndex (@NonNull final ICommonsList <XsdAttributeUse> aUses)
    {
      m_aUses = aUses;
      if (aUses.size () > INDEX_LINEAR_MAX)
      {
        m_aByName = new CommonsHashMap <> ();
        for (final XsdAttributeUse aUse : aUses)
          m_aByName.put (aUse.m_aDecl.m_aName, aUse);
        m_aSeenSet = new CommonsHashSet <> ();
      }
      else
      {
        m_aByName = null;
        m_aSeenSet = null;
      }
    }

    /**
     * @param aName
     *        The attribute name.
     * @return The last use declaring that name, <code>null</code> if none.
     */
    @Nullable
    XsdAttributeUse lookup (@NonNull final XsdName aName)
    {
      if (m_aByName != null)
        return m_aByName.get (aName);
      for (int i = m_aUses.size () - 1; i >= 0; i--)
        if (m_aUses.get (i).m_aDecl.m_aName.equals (aName))
          return m_aUses.get (i);
      return null;
    }

    /**
     * Record that an attribute of the given name occurred on the element. In
     * the linear mode every use of that name gets its bit set; a name no use
     * declares leaves no trace.
     *
     * @param aName
     *        The attribute name.
     */
    void markPresent (@NonNull final XsdName aName)
    {
      if (m_aSeenSet != null)
      {
        m_aSeenSet.add (aName);
        return;
      }
      for (int i = 0; i < m_aUses.size (); i++)
        if (m_aUses.get (i).m_aDecl.m_aName.equals (aName))
          m_nSeen |= 1L << i;
    }

    /**
     * @param nIndex
     *        The position of a use in the list of uses.
     * @param aName
     *        The name of that use.
     * @return <code>true</code> if {@link #markPresent} was called for that
     *         name. In the linear mode this is the bit of the position, which
     *         markPresent sets for every use of the name, so no scan of the
     *         uses by name is needed.
     */
    boolean isPresentAt (final int nIndex, @NonNull final XsdName aName)
    {
      if (m_aSeenSet != null)
        return m_aSeenSet.contains (aName);
      // markPresent sets the bit of every use with the name
      return (m_nSeen & 1L << nIndex) != 0;
    }
  }

  /** @return The messages of a list that apply to a missing attribute. */
  @NonNull
  private static ICommonsList <XsdMessage> _missingMessages (@NonNull final ICommonsList <XsdMessage> aCandidates)
  {
    final ICommonsList <XsdMessage> ret = new CommonsArrayList <> ();
    for (final XsdMessage aMsg : aCandidates)
      if (aMsg.on ().isEmpty () || "missing".equals (aMsg.on ()))
        ret.add (aMsg);
    return ret;
  }

  /**
   * The attributes that need neither an attribute use nor a wildcard: the four
   * <code>xsi</code> attributes of cvc-complex-type.3 (1.0) and
   * cvc-complex-type.3.2 (1.1), which cvc-type.3.1.1 also allows on a
   * simple-typed element. No <code>xml:*</code> attribute is exempt: an
   * undeclared <code>xml:lang</code> needs an attribute use (usually
   * <code>ref="xml:lang"</code>) or an admitting wildcard, as does an
   * <code>xsi</code> attribute of another local name.
   *
   * @param sNamespaceURI
   *        Namespace URI of the attribute.
   * @param sLocalName
   *        Local name of the attribute.
   * @return <code>true</code> for <code>xsi:type</code>, <code>xsi:nil</code>,
   *         <code>xsi:schemaLocation</code> and
   *         <code>xsi:noNamespaceSchemaLocation</code>.
   */
  static boolean isExemptAttribute (@Nullable final String sNamespaceURI, @NonNull final String sLocalName)
  {
    if (!XsdConstants.NS_XSI.equals (sNamespaceURI))
      return false;
    return switch (sLocalName)
    {
      case "type", "nil", "schemaLocation", "noNamespaceSchemaLocation" -> true;
      default -> false;
    };
  }

  /**
   * go-xslt <code>validateAttributes</code>: check an element's attributes
   * against a complex type's (effective) attribute uses and attribute
   * wildcard.
   * <p>
   * Each attribute is matched to the last use of its name. A prohibited use
   * counts as no use. Without a use, one of the four <code>xsi</code>
   * attributes of {@link #isExemptAttribute(String, String)} is always
   * allowed; anything else, <code>xml:*</code> attributes included, must match
   * the attribute wildcard (cvc-complex-type.3.2.2). A skip wildcard accepts it unchecked, a lax or
   * strict one assesses it against the global attribute declaration of that
   * name; a missing declaration is cvc-assess-attr for a strict wildcard
   * and ignored for a lax one. An attribute with a use is validated against
   * the declared type and, with a fixed value, compared to it in the type's
   * value space (cvc-attribute.4). Validated attributes register their ID
   * and IDREF values and their type annotation with the run; under 1.0 a
   * second ID-typed attribute is cvc-complex-type.5.1.
   * <p>
   * Afterwards every required use without its attribute is reported as
   * cvc-complex-type.4 through {@link XsdInstanceValidator#soft} (so all of
   * them are collected), with the <code>msg:message</code> entries for
   * <code>on="missing"</code> of the use or else of its declaration. An
   * absent attribute whose use has a default (else a fixed) value
   * contributes that value: its ID/IDREF values are noted and the run
   * records it as a defaulted attribute.
   *
   * @param aRun
   *        The validation run.
   * @param aType
   *        The governing complex type.
   * @param aElement
   *        The instance element.
   * @throws XsdInvalidException
   *         if an attribute is not valid
   */
  static void validateAttributes (@NonNull final XsdValidationRun aRun,
                                  @NonNull final XsdComplexType aType,
                                  @NonNull final IXdmNode aElement)
  {
    final XsdEffectiveAttributes aEff = aRun.getSchema ().effectiveAttrs (aType);
    final ICommonsList <XsdAttributeUse> aUses = aEff.uses ();
    final int nAttrs = aElement.getAttributeCount ();
    // Fast path: no attribute to check and no use that could be missing or
    // supply a value, so both loops below would be empty
    if (nAttrs == 0 && aUses.isEmpty ())
      return;
    final XsdWildcard aWC = aEff.wildcard ();
    final AttrUseIndex aIndex = new AttrUseIndex (aUses);
    int nIDCount = 0;
    for (int nAttr = 0; nAttr < nAttrs; nAttr++)
    {
      final IXdmNode aAttr = aElement.getAttributeAtIndex (nAttr);
      final XsdName aName = XsdName.of (aAttr.getName ());
      final String sValue = aAttr.getValue ();
      XsdAttributeUse aUse = aIndex.lookup (aName);
      // xsi:type, xsi:nil, xsi:schemaLocation and xsi:noNamespaceSchemaLocation
      // are always permitted, but when one is explicitly declared (e.g.
      // ref="xsi:type" with a fixed value) it must still be validated and
      // counted present - so only skip one that is not declared. Any other
      // xsi:* or xml:* attribute needs a use or the wildcard, under 1.0 and
      // 1.1 (cvc-complex-type.3.2 / 3.2.2)
      if (aUse == null && isExemptAttribute (aName.space (), aName.local ()))
        continue;
      // A prohibited attribute use denotes absence, not an active ban: the
      // attribute is simply not a named use, so it must instead be permitted
      // by the attribute wildcard (XSD 1.0 cvc-complex-type.3.2)
      if (aUse != null && aUse.m_bProhibited)
        aUse = null;
      if (aUse == null)
      {
        if (aWC == null || !aWC.matches (aName))
          throw XsdCompiler.invalid ("cvc-complex-type.3.2.2", "attribute " + aName + " is not allowed");
        // Permitted by the wildcard - but a strict/lax wildcard still has the
        // attribute assessed against its global declaration, which is how an
        // ID arriving through xs:anyAttribute gets counted and bound
        if (XsdWildcard.PROCESS_SKIP.equals (aWC.m_sProcess))
          continue;
        final XsdAttributeDecl aGlobal = aRun.getSchema ().m_aAttributes.get (aName);
        if (aGlobal == null)
        {
          // A strict wildcard demands assessment, but only where we actually
          // hold components for the namespace: matching one we never loaded a
          // schema for is routine and must not be an error
          if (XsdWildcard.PROCESS_STRICT.equals (aWC.m_sProcess))
            throw XsdCompiler.invalid ("cvc-assess-attr",
                                       "attribute " + aName + " has no declaration to assess it against");
          continue;
        }
        if (aGlobal.m_aType != null)
        {
          XsdSimpleTypeValidator.validateIn (aGlobal.m_aType, sValue, aAttr, aRun.getSchema ().getVersion ());
          aRun.noteIDValues (aGlobal.m_aType, sValue, aElement, aAttr);
          aRun.annotateAssertType (aAttr, aGlobal.m_aType);
          aRun.noteNodeType (aAttr, aGlobal.m_aType); // wildcard-assessed: the global declaration governs
          // XSD 1.0 permits at most one ID-typed attribute per element; 1.1
          // dropped the restriction (see noteIDValues, where one element may
          // bind several ID values)
          if (!aRun.isXsd11 () && aGlobal.m_aType.resolvePrim () == EAtomicType.ID && ++nIDCount > 1)
            throw XsdCompiler.invalid ("cvc-complex-type.5.1",
                                       "an element may carry at most one ID-typed attribute");
        }
        continue;
      }
      aIndex.markPresent (aName);
      final XsdSimpleType aDeclType = aUse.m_aDecl.m_aType;
      if (aDeclType != null)
      {
        XsdSimpleTypeValidator.validateIn (aDeclType, sValue, aAttr, aRun.getSchema ().getVersion ());
        aRun.noteIDValues (aDeclType, sValue, aElement, aAttr);
        aRun.annotateAssertType (aAttr, aDeclType);
        aRun.noteNodeType (aAttr, aDeclType); // a named attribute use governs
        if (!aRun.isXsd11 () && aDeclType.resolvePrim () == EAtomicType.ID && ++nIDCount > 1)
          throw XsdCompiler.invalid ("cvc-complex-type.5.1", "an element may carry at most one ID-typed attribute");
      }
      if (aUse.m_bHasFixed)
      {
        // cvc-attribute.4 compares in the governing type's value space - no
        // blanket collapse: a preserve-whiteSpace string keeps its spacing
        // significant
        final boolean bEqual;
        if (aDeclType != null)
          bEqual = XsdSimpleTypeValidator.fixedEqual (aDeclType,
                                                      sValue,
                                                      aElement,
                                                      aUse.m_sFixed,
                                                      aUse.m_aValueConstraintScope,
                                                      aRun.getSchema ().getVersion ());
        else
          bEqual = XsdLexHelper.lexEqualCollapsed (sValue, aUse.m_sFixed);
        if (!bEqual)
          throw XsdCompiler.invalid ("cvc-attribute.4",
                                     "attribute " +
                                                       aName +
                                                       " must equal the fixed value " +
                                                       XsdLexHelper.quote (aUse.m_sFixed));
      }
    }
    final int nUses = aUses.size ();
    for (int nUse = 0; nUse < nUses; nUse++)
    {
      final XsdAttributeUse aUse = aUses.get (nUse);
      final XsdName aUseName = aUse.m_aDecl.m_aName;
      if (aUse.m_bRequired && !aIndex.isPresentAt (nUse, aUseName))
      {
        // Own wording: the xs:attribute's appinfo (the use's, else the
        // referenced declaration's), msg:message on="missing" or unspecified
        ICommonsList <XsdMessage> aMessages = _missingMessages (aUse.m_aMsgs);
        if (aMessages.isEmpty ())
          aMessages = _missingMessages (aUse.m_aDecl.m_aMsgs);
        final XsdInvalidException aMissing = new XsdInvalidException (XsdError.of ("cvc-complex-type.4",
                                                                                   "required attribute " +
                                                                                                          aUseName +
                                                                                                          " is missing"),
                                                                      aMessages);
        // Collecting: every missing attribute is reported, not only the first
        XsdInstanceValidator.soft (aRun, aMissing, aElement);
        continue;
      }
      // An absent attribute with a value constraint contributes that value to
      // the instance, so an ID default still binds (and an IDREF default
      // still has to resolve)
      if (!aIndex.isPresentAt (nUse, aUseName) && !aUse.m_bProhibited && aUse.m_aDecl.m_aType != null)
        if (aUse.m_bHasDefault)
        {
          aRun.noteIDValues (aUse.m_aDecl.m_aType, aUse.m_sDefault, aElement, aElement);
          aRun.noteDefaultAttr (aElement, aUseName, aUse.m_sDefault, aUse.m_aDecl.m_aType);
        }
        else
          if (aUse.m_bHasFixed)
          {
            aRun.noteIDValues (aUse.m_aDecl.m_aType, aUse.m_sFixed, aElement, aElement);
            aRun.noteDefaultAttr (aElement, aUseName, aUse.m_sFixed, aUse.m_aDecl.m_aType);
          }
    }
  }
}
