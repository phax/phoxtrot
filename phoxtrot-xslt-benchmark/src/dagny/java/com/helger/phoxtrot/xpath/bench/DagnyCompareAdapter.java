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
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;

import de.lyca.dagny.compiler.codegen.BytecodeCompiler;
import de.lyca.dagny.compiler.xslt.loader.XsltLoader;
import de.lyca.dagny.compiler.xslt.model.Stylesheet;
import de.lyca.dagny.runtime.loader.XmlTreeLoader;
import de.lyca.dagny.runtime.nodestore.FlatNodeStore;
import de.lyca.dagny.runtime.nodestore.NamePool;
import de.lyca.dagny.runtime.serializer.OutputProperties;
import de.lyca.dagny.runtime.serializer.XmlSerializer;
import de.lyca.dagny.runtime.transform.CompiledStylesheet;

/**
 * The comparison through the direct pipeline of Dagný (compiled only with the Maven profile
 * <code>dagny</code>, Java 25), as its README describes it: stylesheet and document share a child
 * name pool, the document is loaded once into a node store, every run transforms it into an
 * {@link XmlSerializer} with the output properties of the stylesheet (as Dagný's JAXP transformer
 * does).
 *
 * @author Philip Helger
 */
@Immutable
public final class DagnyCompareAdapter implements ICompareAdapter
{
  /** Called by reflection. */
  public DagnyCompareAdapter ()
  {}

  @NonNull
  public IRun prepare (@NonNull final TransformInput aInput) throws Exception
  {
    final NamePool aNamePool = NamePool.getDefault ().createChildPool ();
    final Stylesheet aStylesheet = new XsltLoader (aNamePool).load (new StringReader (aInput.stylesheet ()));
    final CompiledStylesheet aCompiled = new BytecodeCompiler (aNamePool).compile (aStylesheet);
    final OutputProperties aOutputProperties = aStylesheet.effectiveOutputProperties ();
    final FlatNodeStore aStore;
    try (final Reader aReader = new InputStreamReader (new ByteArrayInputStream (aInput.document ()), StandardCharsets.UTF_8))
    {
      aStore = new XmlTreeLoader (aNamePool).load (aReader, aCompiled.getWhitespaceFilter ());
    }
    return () -> {
      final StringWriter aSW = new StringWriter ();
      aCompiled.transform (aStore, new XmlSerializer (aSW, aOutputProperties));
      return aSW.toString ();
    };
  }
}
