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
package com.helger.phoxtrot.xpath.bench;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.io.StringWriter;

import javax.xml.transform.stream.StreamSource;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;

import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.Xslt30Transformer;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XsltExecutable;

/**
 * The comparison through s9api of Saxon-HE (12 and 13, compiled only with the Maven profiles
 * <code>saxon12</code> and <code>saxon13</code>): the document is built once, every run applies the
 * templates to it with a new transformer and serialises into a string.
 *
 * @author Philip Helger
 */
@Immutable
public final class SaxonCompareAdapter implements ICompareAdapter
{
  /** Called by reflection. */
  public SaxonCompareAdapter ()
  {}

  @NonNull
  public IRun prepare (@NonNull final TransformInput aInput) throws Exception
  {
    final Processor aProcessor = new Processor (false);
    final XsltExecutable aExecutable = aProcessor.newXsltCompiler ()
                                                 .compile (new StreamSource (new StringReader (aInput.stylesheet ()),
                                                                             "urn:bench:stylesheet.xsl"));
    final XdmNode aDoc = aProcessor.newDocumentBuilder ()
                                   .build (new StreamSource (new ByteArrayInputStream (aInput.document ()), aInput.systemID ()));
    return () -> {
      final StringWriter aSW = new StringWriter ();
      final Xslt30Transformer aTransformer = aExecutable.load30 ();
      aTransformer.setGlobalContextItem (aDoc);
      aTransformer.applyTemplates (aDoc, aTransformer.newSerializer (aSW));
      return aSW.toString ();
    };
  }
}
