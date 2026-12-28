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
package com.helger.phoxtrot.xslt.pkg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.IResourceResolver;
import com.helger.phoxtrot.xpath.context.ResourceUri;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTestHelper;
import com.helger.phoxtrot.xslt.XsltTransformRequest;
import com.helger.phoxtrot.xslt.XsltTransformResult;

/**
 * End-to-end tests for xsl:use-package, xsl:override and xsl:accept.
 *
 * @author Philip Helger
 */
public final class PackagesTest
{
  private static final String LIB = "<xsl:package name='urn:lib' package-version='1.2' version='3.0'" +
                                    " xmlns:xsl='http://www.w3.org/1999/XSL/Transform' xmlns:f='urn:f'>" +
                                    "<xsl:function name='f:pub' visibility='public'><xsl:param name='a'/>" +
                                    "<xsl:sequence select=\"'lib:' || f:priv($a)\"/></xsl:function>" +
                                    "<xsl:function name='f:priv'><xsl:param name='a'/><xsl:sequence select='$a'/></xsl:function>" +
                                    "<xsl:variable name='v' select=\"'lib-v'\" visibility='public'/>" +
                                    "<xsl:template name='t' visibility='public'><xsl:value-of select='$v'/></xsl:template>" +
                                    "</xsl:package>";

  private static String _principal (final String sUse, final String sBody)
  {
    return "<xsl:package version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform' xmlns:f='urn:f'>" +
           "<xsl:output method='text'/>" +
           sUse +
           "<xsl:template name='xsl:initial-template' visibility='public'>" +
           sBody +
           "</xsl:template></xsl:package>";
  }

  private static XsltTransformResult _run (final String sPrincipal)
  {
    final XsltCompileOptions aOptions = new XsltCompileOptions ().addPackage (new XsltCompileOptions.PackageSource (LIB,
                                                                                                                  null,
                                                                                                                  null));
    final XsltExecutable aExec = XsltCompiler.compile (sPrincipal, aOptions);
    return aExec.transform (new XsltTransformRequest ());
  }

  private static String _errorCode (final String sPrincipal)
  {
    try
    {
      _run (sPrincipal);
    }
    catch (final XPathException ex)
    {
      return ex.getCode ();
    }
    fail ("No error");
    return null;
  }

  @Test
  public void testUsePackage ()
  {
    assertEquals ("lib:x lib-v",
                  _run (_principal ("<xsl:use-package name='urn:lib' package-version='1.0 to 2.0'/>",
                                    "<xsl:value-of select=\"f:pub('x')\"/><xsl:text> </xsl:text><xsl:call-template name='t'/>")).principalSerialized ());
  }

  @Test
  public void testOverride ()
  {
    assertEquals ("[lib:x] mine",
                  _run (_principal ("<xsl:use-package name='urn:lib'><xsl:override>" +
                                    "<xsl:function name='f:pub' visibility='public'><xsl:param name='a'/>" +
                                    "<xsl:sequence select=\"'[' || xsl:original($a) || ']'\"/></xsl:function>" +
                                    "<xsl:variable name='v' select=\"'mine'\" visibility='public'/>" +
                                    "</xsl:override></xsl:use-package>",
                                    "<xsl:value-of select=\"f:pub('x')\"/><xsl:text> </xsl:text><xsl:call-template name='t'/>")).principalSerialized ());
  }

  @Test
  public void testErrors ()
  {
    // A private function of the used package is not visible
    assertEquals ("XPST0017", _errorCode (_principal ("<xsl:use-package name='urn:lib'/>", "<xsl:value-of select=\"f:priv('x')\"/>")));
    // Hidden by xsl:accept
    assertEquals ("XTSE0650",
                  _errorCode (_principal ("<xsl:use-package name='urn:lib'><xsl:accept component='template' names='t' visibility='hidden'/></xsl:use-package>",
                                          "<xsl:call-template name='t'/>")));
    // No matching version
    assertEquals ("XTSE3000", _errorCode (_principal ("<xsl:use-package name='urn:lib' package-version='2.0+'/>", "")));
    // Overriding something that does not exist
    assertEquals ("XTSE3058",
                  _errorCode (_principal ("<xsl:use-package name='urn:lib'><xsl:override><xsl:variable name='w' visibility='public'/></xsl:override></xsl:use-package>",
                                          "")));
  }

  @Test
  public void testComponentsOfIncludedModules ()
  {
    // The components of a module included by the package module belong to the
    // package like its own (XSLT 3.0 section 3.5): a private function there is
    // not visible to the user, a public one can be named in xsl:accept
    final String sLib = "<xsl:package name='urn:lib2' package-version='1.0' version='3.0'" +
                        " xmlns:xsl='http://www.w3.org/1999/XSL/Transform'><xsl:include href='inc.xsl'/></xsl:package>";
    final String sInc = "<xsl:stylesheet version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform' xmlns:f='urn:f'>" +
                        "<xsl:function name='f:pub' visibility='public'><xsl:param name='a'/><xsl:sequence select=\"'inc:' || f:hid($a)\"/></xsl:function>" +
                        "<xsl:function name='f:hid'><xsl:param name='a'/><xsl:sequence select='$a'/></xsl:function>" +
                        "</xsl:stylesheet>";
    final IResourceResolver aResolver = new IResourceResolver ()
    {
      @Nullable
      public IXdmNode resolveDocument (@NonNull final ResourceUri aUri)
      {
        if (!"http://example.org/inc.xsl".equals (aUri.absoluteUri ()))
          return null;
        final IXdmNode ret = XsltTestHelper.parse (sInc);
        ret.setDocumentUri (aUri.absoluteUri ());
        return ret;
      }

      @Nullable
      public String resolveText (@NonNull final ResourceUri aUri, @Nullable final String sEncoding)
      {
        return null;
      }
    };
    final XsltCompileOptions aOptions = new XsltCompileOptions ().setResolver (aResolver)
                                                                 .addPackage (new XsltCompileOptions.PackageSource (sLib,
                                                                                                                  null,
                                                                                                                  "http://example.org/lib2.xsl"));
    assertEquals ("inc:x",
                  XsltCompiler.compile (_principal ("<xsl:use-package name='urn:lib2'>" +
                                                    "<xsl:accept component='function' names='f:pub#1' visibility='final'/></xsl:use-package>",
                                                    "<xsl:value-of select=\"f:pub('x')\"/>"),
                                        aOptions)
                              .transform (new XsltTransformRequest ())
                              .principalSerialized ());
    try
    {
      XsltCompiler.compile (_principal ("<xsl:use-package name='urn:lib2'/>", "<xsl:value-of select=\"f:hid('x')\"/>"), aOptions);
      fail ("No error");
    }
    catch (final XPathException ex)
    {
      assertEquals ("XPST0017", ex.getCode ());
    }
  }

  /**
   * @return The resolver of the documents of {@link #testStripSpacePerPackage()}:
   *         <code>urn:d</code> is <code>&lt;r&gt; &lt;a/&gt; &lt;/r&gt;</code>, the
   *         collection <code>urn:c</code> holds another copy of it.
   */
  @NonNull
  private static IResourceResolver _createSpaceResolver ()
  {
    return new IResourceResolver ()
    {
      @Nullable
      public IXdmNode resolveDocument (@NonNull final ResourceUri aUri)
      {
        if (!"urn:d".equals (aUri.absoluteUri ()))
          return null;
        final IXdmNode ret = XsltTestHelper.parse ("<r> <a/> </r>");
        ret.setDocumentUri (aUri.absoluteUri ());
        return ret;
      }

      @Nullable
      public String resolveText (@NonNull final ResourceUri aUri, @Nullable final String sEncoding)
      {
        return null;
      }

      @Override
      @Nullable
      public ICommonsList <? extends IXdmItem> resolveCollection (@NonNull final ResourceUri aUri)
      {
        return "urn:c".equals (aUri.absoluteUri ()) ? new CommonsArrayList <> (XsltTestHelper.parse ("<r> <a/> </r>"))
                                                    : null;
      }
    };
  }

  /**
   * @return The output of a principal package that counts the text children of
   *         the documents read by its own fn:doc, document() and fn:collection
   *         calls after those of a used package, each with the given
   *         xsl:strip-space elements (none if <code>null</code>).
   */
  @NonNull
  private static String _runStripSpace (@Nullable final String sLibStrip, @Nullable final String sPrincipalStrip)
  {
    final String sCount = "count(doc('urn:d')/*/text()), count(document('urn:d')/*/text()), count(collection('urn:c')/*/text())";
    final String sLib = "<xsl:package name='urn:strip' package-version='1.0' version='3.0'" +
                        " xmlns:xsl='http://www.w3.org/1999/XSL/Transform' xmlns:f='urn:f'>" +
                        (sLibStrip == null ? "" : "<xsl:strip-space elements='" + sLibStrip + "'/>") +
                        "<xsl:function name='f:count' visibility='public'><xsl:sequence select=\"" +
                        sCount +
                        "\"/></xsl:function></xsl:package>";
    final String sPrincipal = "<xsl:package version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform' xmlns:f='urn:f'>" +
                              "<xsl:output method='text'/>" +
                              (sPrincipalStrip == null ? "" : "<xsl:strip-space elements='" + sPrincipalStrip + "'/>") +
                              "<xsl:use-package name='urn:strip'/>" +
                              "<xsl:template name='xsl:initial-template' visibility='public'>" +
                              "<xsl:value-of select=\"f:count(), " +
                              sCount +
                              "\"/></xsl:template></xsl:package>";
    final XsltCompileOptions aOptions = new XsltCompileOptions ().addPackage (new XsltCompileOptions.PackageSource (sLib,
                                                                                                                  null,
                                                                                                                  null));
    return XsltCompiler.compile (sPrincipal, aOptions)
                       .transform (new XsltTransformRequest ().setResolver (_createSpaceResolver ()))
                       .principalSerialized ();
  }

  @Test
  public void testStripSpacePerPackage ()
  {
    // XSLT 3.0 section 4.4: the xsl:strip-space declarations of a package apply
    // to the documents read by the fn:doc, document() and fn:collection calls
    // written in that package, and to no others
    assertEquals ("0 0 0 2 2 2", _runStripSpace ("*", null));
    assertEquals ("2 2 2 0 0 0", _runStripSpace (null, "*"));
    assertEquals ("2 2 2 0 0 0", _runStripSpace ("", "*"));
    assertEquals ("0 0 0 0 0 0", _runStripSpace ("*", "*"));
    assertEquals ("2 2 2 2 2 2", _runStripSpace (null, null));
  }

  /**
   * @return The output of a principal package that counts with xsl:evaluate the text children of
   *         the documents read by fn:doc and fn:collection, first in a used package and
   *         then in itself, each with the given xsl:strip-space elements (none if <code>null</code>).
   */
  @NonNull
  private static String _runStripSpaceEvaluate (@Nullable final String sLibStrip, @Nullable final String sPrincipalStrip)
  {
    final String sEval = "<xsl:variable name='e'>count(doc('urn:d')/*/text()), count(collection('urn:c')/*/text())</xsl:variable>" +
                         "<xsl:evaluate xpath='$e'/>";
    final String sLib = "<xsl:package name='urn:strip' package-version='1.0' version='3.0'" +
                        " xmlns:xsl='http://www.w3.org/1999/XSL/Transform' xmlns:f='urn:f'>" +
                        (sLibStrip == null ? "" : "<xsl:strip-space elements='" + sLibStrip + "'/>") +
                        "<xsl:function name='f:eval' visibility='public'>" +
                        sEval +
                        "</xsl:function></xsl:package>";
    final String sPrincipal = "<xsl:package version='3.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform' xmlns:f='urn:f'>" +
                              "<xsl:output method='text'/>" +
                              (sPrincipalStrip == null ? "" : "<xsl:strip-space elements='" + sPrincipalStrip + "'/>") +
                              "<xsl:use-package name='urn:strip'/>" +
                              "<xsl:template name='xsl:initial-template' visibility='public'>" +
                              "<xsl:variable name='v' as='xs:integer*' xmlns:xs='http://www.w3.org/2001/XMLSchema'>" +
                              "<xsl:sequence select='f:eval()'/>" +
                              sEval +
                              "</xsl:variable><xsl:value-of select='$v'/></xsl:template></xsl:package>";
    final XsltCompileOptions aOptions = new XsltCompileOptions ().addPackage (new XsltCompileOptions.PackageSource (sLib,
                                                                                                                  null,
                                                                                                                  null));
    return XsltCompiler.compile (sPrincipal, aOptions)
                       .transform (new XsltTransformRequest ().setResolver (_createSpaceResolver ()))
                       .principalSerialized ();
  }

  @Test
  public void testStripSpacePerPackageEvaluate ()
  {
    // XSLT 3.0 sections 4.4 and 10.4.2: the target expression of xsl:evaluate
    // reads with the available documents of the package of the instruction
    assertEquals ("0 0 2 2", _runStripSpaceEvaluate ("*", null));
    assertEquals ("2 2 0 0", _runStripSpaceEvaluate (null, "*"));
    assertEquals ("0 0 0 0", _runStripSpaceEvaluate ("*", "*"));
    assertEquals ("2 2 2 2", _runStripSpaceEvaluate (null, null));
  }
}
