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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.context.EXsdVersion;
import com.helger.phoxtrot.xsd.XsdTestSupport.Compiled;
import com.helger.phoxtrot.xsd.XsdTestSupport.EVerdict;
import com.helger.phoxtrot.xsd.XsdValidationRun.ChildModel;

/**
 * The attribution of children to the particles they matched
 * ({@link XsdDeclAttribution}), against a reference that needs no automaton:
 * the model with the particles of the name renamed apart, matched by
 * {@link XsdContentMatcher} for every assignment of the new names (go-xslt
 * <code>TestAttributionMatchesCounting</code> compares with its counting
 * matcher instead, which records no declarations here).
 *
 * @author Philip Helger
 */
public final class XsdDeclAttributionTest
{
  private static final String [] MODELS = { "<xs:sequence><xs:element name=\"a\" type=\"xs:string\" nillable=\"true\" minOccurs=\"0\" maxOccurs=\"2\"/><xs:element name=\"b\"/><xs:element name=\"a\" type=\"xs:string\" maxOccurs=\"unbounded\"/></xs:sequence>",
                                            "<xs:choice maxOccurs=\"3\"><xs:sequence><xs:element name=\"b\"/><xs:element name=\"a\" type=\"xs:string\"/></xs:sequence><xs:sequence><xs:element name=\"c\"/><xs:element name=\"a\" type=\"xs:string\" default=\"x\" minOccurs=\"0\"/></xs:sequence></xs:choice>",
                                            "<xs:sequence><xs:choice minOccurs=\"0\" maxOccurs=\"unbounded\"><xs:element name=\"a\" type=\"xs:string\"/><xs:element name=\"b\"/></xs:choice><xs:element name=\"c\"/><xs:element name=\"a\" type=\"xs:string\" fixed=\"1\" minOccurs=\"0\"/></xs:sequence>",
                                            "<xs:sequence><xs:element name=\"a\" type=\"xs:string\" nillable=\"true\" minOccurs=\"0\" maxOccurs=\"200\"/><xs:element name=\"b\"/><xs:element name=\"a\" type=\"xs:string\" minOccurs=\"0\"/><xs:element name=\"c\" minOccurs=\"0\"/></xs:sequence>" };
  private static final int MAX_KIDS = 6;

  private static XsdSchema _compile (final String sModel)
  {
    final Compiled aCompiled = XsdTestSupport.compile ("<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:element name=\"r\"><xs:complexType>" +
                                                       sModel +
                                                       "</xs:complexType></xs:element></xs:schema>",
                                                       null,
                                                       EXsdVersion.V10);
    assertSame (aCompiled.message (), EVerdict.VALID, aCompiled.verdict ());
    return aCompiled.schema ();
  }

  /** The element declarations of a name in the particle tree, in document order. */
  private static void _collectDeclsRecursive (final XsdParticle aParticle, final String sName, final ICommonsList <XsdElementDecl> aOut)
  {
    if (aParticle.m_aTerm instanceof final XsdElementDecl aDecl)
    {
      if (aDecl.m_aName.local ().equals (sName))
        aOut.add (aDecl);
    }
    else
      if (aParticle.m_aTerm instanceof final XsdModelGroup aMG)
        for (final XsdParticle aSub : aMG.m_aParticles)
          _collectDeclsRecursive (aSub, sName, aOut);
  }

  private static ICommonsList <IXdmNode> _kids (final String sNames)
  {
    final ICommonsList <IXdmNode> ret = new CommonsArrayList <> ();
    for (int i = 0; i < sNames.length (); i++)
    {
      final char c = sNames.charAt (i);
      // '1' and '2' stand for the renamed particles a1 and a2
      ret.add (IXdmNode.createElement (new XdmQName (c == '1' || c == '2' ? "a" + c : Character.toString (c))));
    }
    return ret;
  }

  @Test
  public void testAttributionMatchesRenamedModel ()
  {
    for (final String sModel : MODELS)
    {
      final XsdSchema aSchema = _compile (sModel);
      final int nFirst = sModel.indexOf ("name=\"a\"");
      final int nSecond = sModel.indexOf ("name=\"a\"", nFirst + 1);
      final XsdSchema aRenamed = _compile (sModel.substring (0, nFirst) +
                                           "name=\"a1\"" +
                                           sModel.substring (nFirst + 8, nSecond) +
                                           "name=\"a2\"" +
                                           sModel.substring (nSecond + 8));
      final XsdComplexType aType = (XsdComplexType) aSchema.m_aElements.get (new XsdName ("", "r")).m_aType;
      final ChildModel aModel = new XsdValidationRun (aSchema).childModelOf (aType);
      assertNotNull (sModel, aModel.m_aSplit);
      assertTrue (sModel, aModel.m_aSplit.contains (new XsdName ("", "a")));
      final ICommonsList <XsdElementDecl> aDeclsOfA = new CommonsArrayList <> ();
      _collectDeclsRecursive (aModel.m_aParticle, "a", aDeclsOfA);
      assertEquals (sModel, 2, aDeclsOfA.size ());
      final XsdParticle aRenamedParticle = aRenamed.effectiveParticle ((XsdComplexType) aRenamed.m_aElements.get (new XsdName ("",
                                                                                                                                   "r")).m_aType);
      int nCompared = 0;
      // Every sequence over a, b and c up to MAX_KIDS children
      final ICommonsList <String> aQueue = new CommonsArrayList <> ("");
      while (aQueue.isNotEmpty ())
      {
        final String sNames = aQueue.removeFirst ();
        if (sNames.length () < MAX_KIDS)
          for (final String s : new String [] { "a", "b", "c" })
            aQueue.add (sNames + s);
        final ICommonsList <IXdmNode> aKids = _kids (sNames);
        if (!XsdContentMatcher.contentMatches (aSchema, aModel.m_aParticle, aKids).matched ())
          continue;
        // The reference: the assignments of a1/a2 under which the renamed model matches
        final int nAs = (int) sNames.chars ().filter (c -> c == 'a').count ();
        String sOnly = null;
        int nMatches = 0;
        for (int nMask = 0; nMask < (1 << nAs); nMask++)
        {
          final StringBuilder aSB = new StringBuilder ();
          int nA = 0;
          for (int i = 0; i < sNames.length (); i++)
            if (sNames.charAt (i) == 'a')
              aSB.append ((nMask & (1 << nA++)) == 0 ? '1' : '2');
            else
              aSB.append (sNames.charAt (i));
          if (XsdContentMatcher.contentMatches (aRenamed, aRenamedParticle, _kids (aSB.toString ())).matched ())
          {
            nMatches++;
            sOnly = aSB.toString ();
          }
        }
        assertEquals (sNames + " in " + sModel, 1, nMatches);
        final XsdElementDecl [] aGot = new XsdElementDecl [aKids.size ()];
        XsdDeclAttribution.attributeDecls (aSchema, aModel, aKids, aGot);
        for (int i = 0; i < sNames.length (); i++)
          if (sNames.charAt (i) == 'a')
          {
            assertSame (sNames + ", child " + i + " in " + sModel, aDeclsOfA.get (sOnly.charAt (i) - '1'), aGot[i]);
            nCompared++;
          }
      }
      assertTrue (sModel, nCompared > 0);
    }
  }
}
