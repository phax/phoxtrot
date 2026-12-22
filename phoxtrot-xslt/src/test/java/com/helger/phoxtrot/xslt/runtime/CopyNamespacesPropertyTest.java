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
 */package com.helger.phoxtrot.xslt.runtime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTestHelper;
import com.helger.phoxtrot.xslt.XsltTransformRequest;
import com.helger.unittest.property.ChoiceSequence;
import com.helger.unittest.property.IGenerator;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based tests for the namespaces of shallow copies ({@link Engine#copyInScopeNamespaces(IXdmNode, IXdmNode)}:
 * xsl:copy and the built-in shallow-copy rule): an identity transformation of documents whose namespaces are declared
 * on some elements only (also redeclared and the default namespace undeclared) gives the same serialized result as the
 * same transformation that copies the elements without namespaces and adds every in-scope namespace with
 * xsl:namespace, which never takes the shared declarations.
 *
 * @author Philip Helger
 */
public final class CopyNamespacesPropertyTest
{
  private static final int MAX_DEPTH = 4;
  /** The declarations an element may make: prefix and URI, an empty URI undeclares the default namespace */
  private static final String [] [] DECLARATIONS = { { "", "urn:d" },
                                                     { "", "" },
                                                     { "p", "urn:p" },
                                                     { "p", "urn:p2" },
                                                     { "q", "urn:q" } };

  private static final String TEMPLATES_REST = "<xsl:template match='@*|text()|comment()|processing-instruction()'>" +
                                               "<xsl:copy/>" +
                                               "</xsl:template>";

  /** Documents whose namespaces are declared on some elements only */
  private static final IGenerator <String> DOCUMENTS = aChoices -> {
    final StringBuilder aSB = new StringBuilder ();
    _appendElementRecursive (aChoices, aSB, new LinkedHashMap <> (), 1);
    return aSB.toString ();
  };

  /** The identity transformation with xsl:copy */
  private static final XsltExecutable COPY = _compile ("<xsl:template match='@*|node()'>" +
                                                       "<xsl:copy><xsl:apply-templates select='@*|node()'/></xsl:copy>" +
                                                       "</xsl:template>");
  /** The identity transformation by the built-in shallow-copy rules */
  private static final XsltExecutable SHALLOW_COPY = _compile ("<xsl:mode on-no-match='shallow-copy'/>");
  /** The identity transformation with xsl:copy inherit-namespaces="no" */
  private static final XsltExecutable COPY_NO_INHERIT = _compile ("<xsl:template match='*'>" +
                                                                  "<xsl:copy inherit-namespaces='no'>" +
                                                                  "<xsl:apply-templates select='@*|node()'/>" +
                                                                  "</xsl:copy>" +
                                                                  "</xsl:template>" +
                                                                  TEMPLATES_REST);
  /** The reference: every in-scope namespace added by xsl:namespace to a copy without namespaces */
  private static final XsltExecutable REFERENCE = _compile (_reference (""));
  /** The reference of {@link #COPY_NO_INHERIT} */
  private static final XsltExecutable REFERENCE_NO_INHERIT = _compile (_reference (" inherit-namespaces='no'"));

  @NonNull
  private static String _reference (@NonNull final String sCopyAttributes)
  {
    return "<xsl:template match='*'>" +
           "<xsl:copy copy-namespaces='no'" +
           sCopyAttributes +
           ">" +
           "<xsl:for-each select=\"namespace::*[name() != 'xml']\">" +
           "<xsl:namespace name='{name()}' select='string(.)'/>" +
           "</xsl:for-each>" +
           "<xsl:apply-templates select='@*|node()'/>" +
           "</xsl:copy>" +
           "</xsl:template>" +
           TEMPLATES_REST;
  }

  @NonNull
  private static XsltExecutable _compile (@NonNull final String sTemplates)
  {
    return XsltCompiler.compile (XsltTestHelper.SHEET + "<xsl:output method='xml'/>" + sTemplates + XsltTestHelper.END,
                                 new XsltCompileOptions ());
  }

  private static int _draw (@NonNull final ChoiceSequence aChoices, final int nMaxInclusive)
  {
    return (int) aChoices.draw (nMaxInclusive);
  }

  /**
   * Append an element with its subtree. About every third element declares namespaces; its name and attributes use
   * the prefixes in scope.
   */
  private static void _appendElementRecursive (@NonNull final ChoiceSequence aChoices,
                                               @NonNull final StringBuilder aSB,
                                               @NonNull final Map <String, String> aOuterScope,
                                               final int nDepth)
  {
    final Map <String, String> aScope = new LinkedHashMap <> (aOuterScope);
    final StringBuilder aDecls = new StringBuilder ();
    if (_draw (aChoices, 2) == 0)
    {
      final int nDecls = 1 + _draw (aChoices, 1);
      for (int i = 0; i < nDecls; ++i)
      {
        final String [] aDecl = DECLARATIONS[_draw (aChoices, DECLARATIONS.length - 1)];
        // One declaration per prefix; no undeclaration of an unbound default namespace
        if (aDecls.indexOf (aDecl[0].isEmpty () ? " xmlns=" : " xmlns:" + aDecl[0] + "=") >= 0)
          continue;
        if (aDecl[1].isEmpty () && aScope.getOrDefault ("", "").isEmpty ())
          continue;
        aDecls.append (aDecl[0].isEmpty () ? " xmlns" : " xmlns:" + aDecl[0])
              .append ("='")
              .append (aDecl[1])
              .append ('\'');
        aScope.put (aDecl[0], aDecl[1]);
      }
    }
    final String sName;
    switch (_draw (aChoices, 2))
    {
      case 1:
        sName = aScope.containsKey ("p") ? "p:e" : "e";
        break;
      case 2:
        sName = aScope.containsKey ("q") ? "q:f" : "f";
        break;
      default:
        sName = "g";
        break;
    }
    aSB.append ('<').append (sName).append (aDecls);
    if (_draw (aChoices, 1) == 1)
      aSB.append (" a='1'");
    if (aScope.containsKey ("p") && _draw (aChoices, 1) == 1)
      aSB.append (" p:b='2'");
    if (aScope.containsKey ("q") && _draw (aChoices, 1) == 1)
      aSB.append (" q:b='3'");
    aSB.append ('>');
    final int nChildren = nDepth >= MAX_DEPTH ? 0 : _draw (aChoices, 3);
    for (int i = 0; i < nChildren; ++i)
      switch (_draw (aChoices, 3))
      {
        case 0:
          aSB.append ("t");
          break;
        case 1:
          aSB.append ("<!--c-->");
          break;
        default:
          _appendElementRecursive (aChoices, aSB, aScope, nDepth + 1);
          break;
      }
    aSB.append ("</").append (sName).append ('>');
  }

  @NonNull
  private static String _run (@NonNull final XsltExecutable aExec, @NonNull final String sSource)
  {
    return aExec.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                .principalSerialized ();
  }

  /** @return The document element of the principal result, whether it comes as a document node or as its content. */
  @NonNull
  private static IXdmNode _getDocumentElement (@NonNull final XsltExecutable aExec, @NonNull final String sSource)
  {
    final IXdmNode ret = (IXdmNode) aExec.transform (new XsltTransformRequest ().setGlobalContextItem (XsltTestHelper.parse (sSource)))
                                         .principalRaw ()
                                         .get (0);
    return ret.isDocument () ? ret.getChildAtIndex (0) : ret;
  }

  /**
   * xsl:copy and the built-in shallow-copy rule, with and without inherit-namespaces="no", give the characters of the
   * transformation that adds the in-scope namespaces one by one with xsl:namespace.
   */
  @Test
  public void testSharedNamespacesMatchNamespaceInstructions ()
  {
    new PropertyChecker ().setTries (2000).forAll (DOCUMENTS, sSource -> {
      final String sExpected = _run (REFERENCE, sSource);
      assertEquals (sSource, sExpected, _run (COPY, sSource));
      assertEquals (sSource, sExpected, _run (SHALLOW_COPY, sSource));
      assertEquals (sSource, _run (REFERENCE_NO_INHERIT, sSource), _run (COPY_NO_INHERIT, sSource));
    });
  }

  /**
   * The copies of the elements below the element that declares the namespaces share one map of declarations; a copy
   * of an element without a declaration on itself or an ancestor declares nothing.
   */
  @Test
  public void testCopiesShareTheDeclarations ()
  {
    final IXdmNode aR = _getDocumentElement (COPY, "<r xmlns:p='urn:p'><p:a><b/></p:a><c/></r>");
    final IXdmNode aA = aR.getChildAtIndex (0);
    final IXdmNode aB = aA.getChildAtIndex (0);
    final IXdmNode aC = aR.getChildAtIndex (1);
    assertEquals ("urn:p", aB.getDeclaredNamespaceUri ("p"));
    assertTrue (aB.isSharingDeclaredNamespaces (aR));
    assertTrue (aA.isSharingDeclaredNamespaces (aR));
    assertTrue (aC.isSharingDeclaredNamespaces (aR));

    final IXdmNode aPlain = _getDocumentElement (COPY, "<r><a/></r>");
    assertFalse (aPlain.hasDeclaredNamespaces ());
    assertFalse (aPlain.getChildAtIndex (0).hasDeclaredNamespaces ());
  }
}
