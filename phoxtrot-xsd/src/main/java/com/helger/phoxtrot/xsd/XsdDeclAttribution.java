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

import java.util.BitSet;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xsd.XsdValidationRun.ChildModel;

/**
 * Which declaration governs a child, where its name does not say (go-xslt
 * <code>declmatch.go</code>).
 * <p>
 * A content model may declare one name in several particles. Element
 * Declarations Consistent makes them share their type, but {nillable}, the
 * value constraint, {disallowed substitutions} and the identity constraints
 * are each declaration's own, and the child is validated against the
 * declaration of the particle it matched (XSD 1.0 section 3.9.4 clause 2.3,
 * the context-determined declaration; XSD 1.1 section 3.8.6.4, the particle the
 * child is attributed to). Unique Particle Attribution makes that particle a
 * function of the children up to it.
 *
 * @author Philip Helger
 */
@Immutable
final class XsdDeclAttribution
{
  @PresentForCodeCoverage
  private static final XsdDeclAttribution INSTANCE = new XsdDeclAttribution ();

  private XsdDeclAttribution ()
  {}

  /**
   * @return <code>true</code> if the declaration has no value constraint, no
   *         identity constraint and no type alternative: nothing that would
   *         have to be compared further.
   */
  private static boolean _isPlain (@NonNull final XsdElementDecl aDecl)
  {
    return !aDecl.m_bHasDefault &&
           !aDecl.m_bHasFixed &&
           aDecl.m_aConstraints.isEmpty () &&
           aDecl.m_aAlternatives.isEmpty ();
  }

  /**
   * go-xslt <code>interchangeable</code>: whether it makes no difference to a
   * child of their name which of two declarations governs it. Anything that
   * would have to be compared further counts as a difference.
   *
   * @param aDecl1
   *        The first declaration. May be <code>null</code>.
   * @param aDecl2
   *        The second declaration. May be <code>null</code>.
   * @return <code>true</code> if both govern a child alike.
   */
  static boolean isInterchangeable (@Nullable final XsdElementDecl aDecl1, @Nullable final XsdElementDecl aDecl2)
  {
    if (aDecl1 == aDecl2)
      return true;
    if (aDecl1 == null || aDecl2 == null)
      return false;
    if (aDecl1.m_aType != aDecl2.m_aType ||
        aDecl1.m_bNillable != aDecl2.m_bNillable ||
        aDecl1.m_bAbstract != aDecl2.m_bAbstract ||
        !_isPlain (aDecl1) ||
        !_isPlain (aDecl2))
      return false;
    return aDecl1.m_aBlocked.equals (aDecl2.m_aBlocked);
  }

  /**
   * go-xslt <code>splitNames</code>: the names under which a child of a
   * content model can be governed by one of several declarations that are not
   * interchangeable. Walks the particle tree iteratively.
   *
   * @param aSchema
   *        The schema, for the substitution groups.
   * @param aParticle
   *        The content model. May be <code>null</code>.
   * @param aDecls
   *        The declaration per name the content model holds (the last one of a
   *        name, {@link XsdSchema#contentDecls}).
   * @return The names, or <code>null</code> for none, which is the answer for
   *         nearly every model.
   */
  @Nullable
  static ICommonsSet <XsdName> splitNames (@NonNull final XsdSchema aSchema,
                                          @Nullable final XsdParticle aParticle,
                                          @NonNull final Map <XsdName, XsdElementDecl> aDecls)
  {
    ICommonsSet <XsdName> ret = null;
    if (aParticle != null)
    {
      final ICommonsList <XsdParticle> aStack = new CommonsArrayList <> ();
      aStack.add (aParticle);
      while (aStack.isNotEmpty ())
      {
        final XsdParticle p = aStack.removeLast ();
        if (p.m_aTerm instanceof final XsdElementDecl aDecl)
        {
          // Fast path: the declaration the map holds for its name
          if (aDecl != aDecls.get (aDecl.m_aName) && !isInterchangeable (aDecl, aDecls.get (aDecl.m_aName)))
          {
            if (ret == null)
              ret = new CommonsHashSet <> ();
            ret.add (aDecl.m_aName);
          }
        }
        else
          if (p.m_aTerm instanceof final XsdModelGroup aMG)
            for (int i = aMG.m_aParticles.size () - 1; i >= 0; i--)
              aStack.add (aMG.m_aParticles.get (i));
      }
    }
    if (aSchema.m_aSubstMembers.isEmpty ())
      return ret;
    // A local declaration beside the head of a substitution group with a
    // member of the same name: the member's global declaration may govern too
    for (final Map.Entry <XsdName, XsdElementDecl> aEntry : aDecls.entrySet ())
    {
      final XsdName aName = aEntry.getKey ();
      final XsdElementDecl aGlobal = aSchema.m_aElements.get (aName);
      if (aGlobal == null || isInterchangeable (aEntry.getValue (), aGlobal))
        continue;
      for (final Map.Entry <XsdName, XsdElementDecl> aHead : aDecls.entrySet ())
        if (!aHead.getKey ().equals (aName) && aSchema.matchesElementName (aHead.getValue (), aName))
        {
          if (ret == null)
            ret = new CommonsHashSet <> ();
          ret.add (aName);
          break;
        }
    }
    return ret;
  }

  /**
   * go-xslt <code>soleDecl</code>: the declaration all particles of a name
   * that may occur share. Walks the particle tree iteratively.
   *
   * @return The declaration, or <code>null</code> if there is none or several.
   */
  @Nullable
  private static XsdElementDecl _soleDecl (@Nullable final XsdParticle aParticle, @NonNull final XsdName aName)
  {
    if (aParticle == null)
      return null;
    XsdElementDecl ret = null;
    final ICommonsList <XsdParticle> aStack = new CommonsArrayList <> ();
    aStack.add (aParticle);
    while (aStack.isNotEmpty ())
    {
      final XsdParticle p = aStack.removeLast ();
      if (p.m_nMax == 0)
        continue;
      if (p.m_aTerm instanceof final XsdElementDecl aDecl)
      {
        if (aDecl.m_aName.equals (aName))
        {
          if (ret != null && ret != aDecl)
            return null;
          ret = aDecl;
        }
      }
      else
        if (p.m_aTerm instanceof final XsdModelGroup aMG)
          for (int i = aMG.m_aParticles.size () - 1; i >= 0; i--)
            aStack.add (aMG.m_aParticles.get (i));
    }
    return ret;
  }

  /**
   * go-xslt <code>attributeDecls</code>: fill the slots of the children named
   * in the split names of the child model that are still empty with the
   * declaration of the particle each matched, following the children through
   * the model's automaton (built once per child model). A slot stays
   * <code>null</code> where a wildcard took the child or its particle cannot
   * be told; the caller then goes by the name. It works on children that do
   * not match the model too: those up to the defect are attributed.
   *
   * @param aSchema
   *        The schema.
   * @param aModel
   *        The child model of the parent's type; its split names are not
   *        <code>null</code>.
   * @param aKids
   *        The child elements.
   * @param aDecls
   *        One slot per child, filled where empty.
   */
  static void attributeDecls (@NonNull final XsdSchema aSchema,
                              @NonNull final ChildModel aModel,
                              @NonNull final List <IXdmNode> aKids,
                              @NonNull final XsdElementDecl [] aDecls)
  {
    final ICommonsSet <XsdName> aSplit = aModel.m_aSplit;
    final int nKids = aKids.size ();
    final XsdName [] aNames = new XsdName [nKids];
    boolean bOpen = false;
    for (int i = 0; i < nKids; i++)
    {
      aNames[i] = XsdInstanceValidator.nameOf (aKids.get (i));
      if (aDecls[i] == null && aSplit.contains (aNames[i]))
        bOpen = true;
    }
    if (!bOpen)
      return;
    if (!aModel.m_bNfaTried)
    {
      aModel.m_bNfaTried = true;
      aModel.m_aNfa = XsdExplain.buildAttributionNfa (aModel.m_aParticle);
    }
    final XsdExplain.Nfa aNfa = aModel.m_aNfa;
    if (aNfa == null)
    {
      // An xs:all, where a name has one particle (UPA) unless others of the
      // name are prohibited by maxOccurs="0", or a model too large for the
      // automaton: the matcher that decides the content tells which
      // declaration completes it
      for (int i = 0; i < nKids; i++)
        if (aDecls[i] == null && aSplit.contains (aNames[i]))
        {
          XsdElementDecl aDecl = _soleDecl (aModel.m_aParticle, aNames[i]);
          if (aDecl == null && aModel.m_aParticle != null)
          {
            aDecl = XsdContentMatcher.attributedDecl (aSchema, aModel.m_aParticle, aModel.m_aOpenContent, aKids, i);
            if (aDecl != null && !aDecl.m_aName.equals (aNames[i]))
            {
              // A member of the declaration's substitution group
              aDecl = aSchema.m_aElements.get (aNames[i]);
            }
          }
          aDecls[i] = aDecl;
        }
      return;
    }
    final XsdOpenContent aOC = aModel.m_aOpenContent;
    final BitSet aStart = new BitSet ();
    aStart.set (aNfa.m_nStart);
    BitSet aCur = aNfa.closure (aStart);
    for (int i = 0; i < nKids; i++)
    {
      final XsdName aName = aNames[i];
      final BitSet aElem = new BitSet ();
      final BitSet aWild = new BitSet ();
      XsdElementDecl aBy = null;
      boolean bSame = true;
      for (int q = aCur.nextSetBit (0); q >= 0; q = aCur.nextSetBit (q + 1))
        for (final XsdExplain.Edge aEdge : aNfa.m_aOut.get (q))
        {
          if (!XsdExplain.labelMatches (aSchema, aEdge.label (), aName))
            continue;
          XsdElementDecl aDecl = aEdge.label ().m_aDecl;
          if (aDecl == null)
          {
            aWild.set (aEdge.to ());
            continue;
          }
          if (!aDecl.m_aName.equals (aName))
          {
            // A member of the declaration's substitution group
            aDecl = aSchema.m_aElements.get (aName);
          }
          aElem.set (aEdge.to ());
          bSame = bSame && (aBy == null || aBy == aDecl);
          aBy = aDecl;
        }
      if (!aElem.isEmpty ())
      {
        // An element particle goes before a wildcard (1.1 section 3.8.6.4, note)
        if (bSame && aDecls[i] == null)
          aDecls[i] = aBy;
        aCur = aNfa.closure (aElem);
      }
      else
        if (!aWild.isEmpty ())
          aCur = aNfa.closure (aWild);
        else
          if (aOC == null || aOC.m_aWildcard == null || !aOC.m_aWildcard.matches (aName))
            return;
      // Otherwise open content took the child: the model does not move
    }
  }
}
