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
package com.helger.phoxtrot.xpath.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

import com.helger.phoxtrot.xdm.XdmConstants;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.XPathException;

/**
 * Test class for {@link StaticContext#resolveQName(String)}.
 *
 * @author Philip Helger
 */
public final class StaticContextResolveQNameTest
{
  private static void _assertError (final StaticContext aSC, final String sLexical, final String sCode)
  {
    try
    {
      aSC.resolveQName (sLexical);
      fail ("'" + sLexical + "' should fail with " + sCode);
    }
    catch (final XPathException ex)
    {
      assertEquals ("'" + sLexical + "'", sCode, ex.getCode ());
    }
  }

  private static void _assertName (final XdmQName aExpected, final XdmQName aActual)
  {
    assertEquals (aExpected.namespaceUri (), aActual.namespaceUri ());
    assertEquals (aExpected.localName (), aActual.localName ());
    assertEquals (aExpected.prefix (), aActual.prefix ());
  }

  @Test
  public void testLocal ()
  {
    final StaticContext aSC = new StaticContext ().setDefaultElementNamespace ("urn:elem")
                                                  .setDefaultFunctionNamespace ("urn:func");
    // No namespace: neither the default element nor the default function namespace applies
    _assertName (new XdmQName ("local"), aSC.resolveQName ("local"));
    _assertName (new XdmQName ("a-b.c_d"), aSC.resolveQName ("a-b.c_d"));
    _assertName (new XdmQName ("été"), aSC.resolveQName ("été"));
  }

  @Test
  public void testPrefixed ()
  {
    final StaticContext aSC = new StaticContext ().declareNamespace ("p", "urn:p");
    _assertName (new XdmQName ("urn:p", "local", "p"), aSC.resolveQName ("p:local"));
    // Predeclared prefixes
    _assertName (new XdmQName (XdmConstants.NS_XML, "lang", "xml"), aSC.resolveQName ("xml:lang"));
    _assertName (new XdmQName (XdmConstants.NS_XS, "string", "xs"), aSC.resolveQName ("xs:string"));
    // xml stays declared when the others are removed
    aSC.removeAllNamespacesExceptXml ();
    _assertName (new XdmQName (XdmConstants.NS_XML, "space", "xml"), aSC.resolveQName ("xml:space"));
    _assertError (aSC, "xs:string", "XPST0081");
    _assertError (aSC, "p:local", "XPST0081");
  }

  @Test
  public void testEQName ()
  {
    final StaticContext aSC = new StaticContext ();
    _assertName (new XdmQName ("urn:x", "local"), aSC.resolveQName ("Q{urn:x}local"));
    // No namespace
    _assertName (new XdmQName ("local"), aSC.resolveQName ("Q{}local"));
    // The URI is whitespace collapsed as by the lexer
    _assertName (new XdmQName ("urn:a b", "local"), aSC.resolveQName ("Q{ urn:a \t b\n}local"));
    // A colon in the URI is fine, a prefix is not needed
    _assertName (new XdmQName ("http://example.org/a:b", "c"), aSC.resolveQName ("Q{http://example.org/a:b}c"));
  }

  @Test
  public void testSameAsVariableReference ()
  {
    final StaticContext aSC = new StaticContext ().declareNamespace ("p", "urn:p").setDefaultElementNamespace ("urn:elem");
    aSC.declareVariable (aSC.resolveQName ("v"));
    aSC.declareVariable (aSC.resolveQName ("p:w"));
    aSC.declareVariable (aSC.resolveQName ("Q{ urn:q }x"));
    // The parser resolves the variable references to the same names
    XPathCompiler.compile ("$v, $Q{}v, $Q{urn:p}w, $p:w, $Q{urn:q}x", aSC);
  }

  @Test
  public void testUndeclaredPrefix ()
  {
    final StaticContext aSC = new StaticContext ();
    _assertError (aSC, "p:local", "XPST0081");
    _assertError (aSC, "xmlns:local", "XPST0081");
    // A prefix bound to the empty string counts as not bound, as in an expression
    aSC.declareNamespace ("e", "");
    _assertError (aSC, "e:local", "XPST0081");
  }

  @Test
  public void testLexicalErrors ()
  {
    final StaticContext aSC = new StaticContext ().declareNamespace ("a", "urn:a");
    for (final String s : new String [] { "",
                                          " ",
                                          " a",
                                          "a ",
                                          "a b",
                                          "a: b",
                                          "1abc",
                                          "-a",
                                          "a:",
                                          ":a",
                                          ":",
                                          "a:b:c",
                                          "a::b",
                                          "a:1b",
                                          "1a:b",
                                          "{urn:x}local",
                                          "Q{",
                                          "Q{urn:x",
                                          "Q{urn:x}",
                                          "Q{urn:x}1a",
                                          "Q{urn:x}a:b",
                                          "Q{urn:x} a",
                                          "Q{a{b}c",
                                          "Q{a}}b",
                                          " Q{urn:x}a" })
      _assertError (aSC, s, "FOCA0002");
  }

  @Test
  public void testLexicalBeforePrefix ()
  {
    // An undeclared prefix of a name that is no QName is a lexical error
    _assertError (new StaticContext (), "p:1a", "FOCA0002");
  }
}
