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
package com.helger.phoxtrot.xdm.schema;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.junit.Test;
import org.w3c.dom.ls.LSInput;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;

/**
 * Test class for class {@link LocalSchemaResourceResolver} and the default method of
 * {@link IXdmSchemaProvider}.
 *
 * @author Philip Helger
 */
public final class LocalSchemaResourceResolverTest
{
  private static final String XSD_NS = "http://www.w3.org/2001/XMLSchema";

  @Test
  public void testLocalFilesAllowed ()
  {
    final LocalSchemaResourceResolver aResolver = new LocalSchemaResourceResolver (true);
    // A local file: the processor reads it itself
    assertNull (aResolver.resolveResource (XSD_NS, null, null, "file:/tmp/a.xsd", null));
    assertNull (aResolver.resolveResource (XSD_NS, null, null, "b.xsd", "file:/tmp/a.xsd"));
    assertNull (aResolver.resolveResource (XSD_NS, null, null, "FILE:/tmp/a.xsd", null));

    // The network is never used
    LSInput aInput = aResolver.resolveResource (XSD_NS, null, null, "http://example.org/a.xsd", null);
    assertNotNull (aInput);
    assertEquals ("http://example.org/a.xsd", aInput.getSystemId ());
    aInput = aResolver.resolveResource (XSD_NS, null, null, "b.xsd", "http://example.org/a.xsd");
    assertEquals ("http://example.org/b.xsd", aInput.getSystemId ());

    // No system ID, a relative one without base, one that is no URI
    assertNull (aResolver.resolveResource (XSD_NS, null, null, null, null).getSystemId ());
    assertEquals ("b.xsd", aResolver.resolveResource (XSD_NS, null, null, "b.xsd", null).getSystemId ());
    assertEquals ("a b:/%", aResolver.resolveResource (XSD_NS, null, null, "a b:/%", "file:/tmp/").getSystemId ());
  }

  @Test
  public void testRefusedInput () throws Exception
  {
    final LocalSchemaResourceResolver aResolver = new LocalSchemaResourceResolver (false);
    final LSInput aInput = aResolver.resolveResource (XSD_NS, null, null, "file:/tmp/a.xsd", null);
    assertNotNull (aInput);
    assertEquals ("file:/tmp/a.xsd", aInput.getSystemId ());
    assertNull (aInput.getCharacterStream ());
    assertNull (aInput.getStringData ());
    assertNull (aInput.getPublicId ());
    assertNull (aInput.getBaseURI ());
    assertNull (aInput.getEncoding ());
    assertFalse (aInput.getCertifiedText ());
    // The setters change nothing
    aInput.setCharacterStream (null);
    aInput.setByteStream (null);
    aInput.setStringData ("x");
    aInput.setSystemId ("y");
    aInput.setPublicId ("z");
    aInput.setBaseURI ("w");
    aInput.setEncoding ("UTF-8");
    aInput.setCertifiedText (true);
    assertEquals ("file:/tmp/a.xsd", aInput.getSystemId ());
    assertNull (aInput.getStringData ());

    try (final InputStream aIS = aInput.getByteStream ())
    {
      assertThrows (IOException.class, aIS::read);
    }
  }

  @Test
  public void testProviderDefaultCompile () throws XdmSchemaException
  {
    final IXdmSchemaSet aDummy = new IXdmSchemaSet ()
    {
      public IXdmTypeDefinition getTypeDefinition (final XdmQName aName)
      {
        return null;
      }

      public IXdmElementDeclaration getElementDeclaration (final XdmQName aName)
      {
        return null;
      }

      public IXdmAttributeDeclaration getAttributeDeclaration (final XdmQName aName)
      {
        return null;
      }

      public void validateElement (final IXdmNode aElement,
                                   final IXdmTypeDefinition aType,
                                   final boolean bDocumentLevel)
      {}

      public void validateDocument (final IXdmNode aDocument)
      {}
    };
    // A provider that only knows how to compile with referenced files
    final IXdmSchemaProvider aProvider = new IXdmSchemaProvider ()
    {
      @NonNull
      public IXdmSchemaSet compile (@NonNull final List <XdmSchemaSource> aSources)
      {
        return aDummy;
      }
    };
    assertEquals (aDummy, aProvider.compile (new CommonsArrayList <> (), true));
    // Without sources nothing is read anyway
    assertEquals (aDummy, aProvider.compile (new CommonsArrayList <> (), false));
    assertThrows (XdmSchemaException.class,
                  () -> aProvider.compile (new CommonsArrayList <> (new XdmSchemaSource (null, "<x/>")), false));
  }
}
