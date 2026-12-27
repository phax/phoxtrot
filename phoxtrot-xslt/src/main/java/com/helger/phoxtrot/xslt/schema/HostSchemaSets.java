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
package com.helger.phoxtrot.xslt.schema;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.ThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.schema.IXdmSchemaSet;
import com.helger.phoxtrot.xdm.schema.XdmSchemaException;
import com.helger.phoxtrot.xdm.schema.XdmSchemaSource;
import com.helger.phoxtrot.xdm.schema.XdmSchemaSupport;
import com.helger.phoxtrot.xslt.XsltCompileOptions;

/**
 * The schemas the host offers ({@link XsltCompileOptions#hostSchemas()}) as a further source of
 * declarations for strict and lax validation. XSLT 3.0 section 25.4.1.1 guarantees only the
 * in-scope schema components, and adds that "if additional schema components are needed, they may
 * be located in other ways, for example implicitly from knowledge of the namespace in which the
 * elements and attributes appear". A request whose element or attribute has no top-level declaration
 * among the imported schemas takes it from the host schema for its namespace, if there is one. The
 * schema set of a namespace is compiled on first use and kept for all runs of the stylesheet; a host
 * schema that does not compile counts as none.
 *
 * @author Philip Helger
 */
@ThreadSafe
public final class HostSchemaSets
{
  private final ICommonsList <XsltCompileOptions.HostSchema> m_aHostSchemas;
  private final ConcurrentHashMap <String, Optional <IXdmSchemaSet>> m_aByNamespace = new ConcurrentHashMap <> ();

  /**
   * Constructor.
   *
   * @param aHostSchemas
   *        The host schemas of the compilation, copied. May not be <code>null</code>.
   */
  public HostSchemaSets (@NonNull final List <XsltCompileOptions.HostSchema> aHostSchemas)
  {
    m_aHostSchemas = new CommonsArrayList <> (aHostSchemas);
  }

  @NonNull
  private Optional <IXdmSchemaSet> _compile (@NonNull final String sNamespace)
  {
    final XdmSchemaSource aSource = SchemaImportCompiler.getHostSchema (m_aHostSchemas, sNamespace);
    if (aSource == null)
      return Optional.empty ();
    try
    {
      // The host chose the schema, so the local files it references are read
      return Optional.of (XdmSchemaSupport.compile (new CommonsArrayList <> (aSource), true));
    }
    catch (final XdmSchemaException ex)
    {
      return Optional.empty ();
    }
  }

  /**
   * Get the schema set of the host schema for a namespace.
   *
   * @param sNamespace
   *        The namespace, "" for no namespace. May not be <code>null</code>.
   * @return The compiled host schema, or <code>null</code> if the host offers none for the
   *         namespace or it does not compile.
   */
  @Nullable
  public IXdmSchemaSet getSchemaSet (@NonNull final String sNamespace)
  {
    return m_aByNamespace.computeIfAbsent (sNamespace, this::_compile).orElse (null);
  }
}
