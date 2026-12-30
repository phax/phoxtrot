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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;

/**
 * Test class for class {@link XdmSchemaSupport} without the native validator on the class path
 * (phoxtrot-xsd depends on this module, never the other way round).
 *
 * @author Philip Helger
 */
public final class XdmSchemaSupportTest
{
  @Test
  public void testWithoutNativeProvider ()
  {
    assertFalse (XdmSchemaSupport.isAvailable ());
    assertNull (XdmSchemaSupport.getProviderName ());
    assertThrows (IllegalStateException.class, () -> XdmSchemaSupport.compile (new CommonsArrayList <> ()));
    assertThrows (IllegalStateException.class, () -> XdmSchemaSupport.compile (new CommonsArrayList <> (), false));
    assertThrows (IllegalStateException.class, XdmSchemaSupport::getBuiltinSchemaSet);
  }
}
