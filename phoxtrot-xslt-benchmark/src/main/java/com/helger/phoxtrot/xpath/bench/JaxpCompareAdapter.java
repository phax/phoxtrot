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
import java.util.Map;

import javax.xml.transform.Templates;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.base.enforce.ValueEnforcer;

/**
 * The comparison through JAXP: the stylesheet is compiled once into {@link Templates}; every run
 * creates a transformer, parses the document from the bytes in memory and serialises the result
 * into a string. The factory is created by its class name, never looked up by the JAXP service
 * mechanism (Dagný registers itself there).
 *
 * @author Philip Helger
 */
@Immutable
public final class JaxpCompareAdapter implements ICompareAdapter
{
  private final String m_sFactoryClass;
  private final Map <String, Object> m_aAttributes;

  /**
   * @param sFactoryClass
   *        The class name of the {@link TransformerFactory}.
   * @param aAttributes
   *        The factory attributes to set. May be empty.
   */
  public JaxpCompareAdapter (@NonNull final String sFactoryClass, @NonNull final Map <String, Object> aAttributes)
  {
    ValueEnforcer.notEmpty (sFactoryClass, "FactoryClass");
    ValueEnforcer.notNull (aAttributes, "Attributes");
    m_sFactoryClass = sFactoryClass;
    m_aAttributes = Map.copyOf (aAttributes);
  }

  @NonNull
  public IRun prepare (@NonNull final TransformInput aInput) throws Exception
  {
    final TransformerFactory aFactory = (TransformerFactory) Class.forName (m_sFactoryClass)
                                                                  .getDeclaredConstructor ()
                                                                  .newInstance ();
    for (final Map.Entry <String, Object> aEntry : m_aAttributes.entrySet ())
      aFactory.setAttribute (aEntry.getKey (), aEntry.getValue ());
    final Templates aTemplates = aFactory.newTemplates (new StreamSource (new StringReader (aInput.stylesheet ()),
                                                                          "urn:bench:stylesheet.xsl"));
    final byte [] aDocument = aInput.document ();
    final String sSystemID = aInput.systemID ();
    return () -> {
      final StringWriter aSW = new StringWriter ();
      aTemplates.newTransformer ()
                .transform (new StreamSource (new ByteArrayInputStream (aDocument), sSystemID), new StreamResult (aSW));
      return aSW.toString ();
    };
  }
}
