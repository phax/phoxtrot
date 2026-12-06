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
package com.helger.phoxtrot.xslt;

import java.io.StringReader;

import org.jspecify.annotations.NonNull;
import org.xml.sax.InputSource;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xdm.XdmParser;
import com.helger.phoxtrot.xpath.LargeStackRunner;
import com.helger.phoxtrot.xslt.compile.StylesheetCompiler;

/**
 * Entry point: compile an XSLT 3.0 stylesheet (or package). Owner: XSLT core
 * workstream.
 *
 * @author Philip Helger
 */
@Immutable
public final class XsltCompiler
{
  @PresentForCodeCoverage
  private static final XsltCompiler INSTANCE = new XsltCompiler ();

  private XsltCompiler ()
  {}

  /**
   * Parse the stylesheet text (with the base URI of the options as system ID
   * and document URI, and their external entity setting) and compile it with
   * {@link #compile(IXdmNode, XsltCompileOptions)}.
   *
   * @param sStylesheet
   *        The stylesheet text.
   * @param aOptions
   *        Compile options.
   * @return The compiled stylesheet.
   * @throws XsltException
   *         for static errors; XTSE0010 if the text is not well-formed XML.
   */
  @NonNull
  public static XsltExecutable compile (@NonNull final String sStylesheet, @NonNull final XsltCompileOptions aOptions)
  {
    ValueEnforcer.notNull (sStylesheet, "Stylesheet");
    ValueEnforcer.notNull (aOptions, "Options");
    final IXdmNode aDoc;
    try
    {
      // StringReader reads from the string itself, NonBlockingStringReader would copy it
      final InputSource aSource = new InputSource (new StringReader (sStylesheet));
      if (aOptions.getBaseUri () != null)
        aSource.setSystemId (aOptions.getBaseUri ());
      aDoc = new XdmParser ().setRecordLocations (true).setLoadExternalEntities (aOptions.isLoadExternalEntities ()).parse (aSource);
    }
    catch (final XdmParseException ex)
    {
      throw new XsltException ("XTSE0010", "The stylesheet is not well-formed: " + ex.getMessage (), aOptions.getBaseUri (), 0, 0);
    }
    if (aOptions.getBaseUri () != null && aDoc.getDocumentUri () == null)
      aDoc.setDocumentUri (aOptions.getBaseUri ());
    return compile (aDoc, aOptions);
  }

  /**
   * Compile from an already parsed stylesheet document (e.g. an embedded
   * stylesheet element or a stylesheet built in memory). The compilation runs
   * on the thread {@link XsltCompileOptions#getThreading()} selects, by
   * default a worker thread with a large stack (see {@link LargeStackRunner};
   * in place when already on one), so deeply nested stylesheets and
   * expressions do not overflow the caller's stack.
   *
   * @param aStylesheet
   *        Document or element node of the stylesheet.
   * @param aOptions
   *        Compile options.
   * @return The compiled stylesheet.
   */
  @NonNull
  public static XsltExecutable compile (@NonNull final IXdmNode aStylesheet, @NonNull final XsltCompileOptions aOptions)
  {
    ValueEnforcer.notNull (aStylesheet, "Stylesheet");
    ValueEnforcer.notNull (aOptions, "Options");
    return LargeStackRunner.run ( () -> StylesheetCompiler.compile (aStylesheet, aOptions),
                                  "phoxtrot-compile",
                                  aOptions.getThreading ());
  }
}
