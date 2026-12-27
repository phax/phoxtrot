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
package com.helger.phoxtrot.xslt.runtime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.helger.collection.commons.CommonsLinkedHashMap;
import com.helger.collection.commons.ICommonsOrderedMap;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;

/**
 * A deep copy shares the declaration map of a source element that shares it (literal result
 * elements), and a change of the copy does not reach the source.
 *
 * @author Philip Helger
 */
public final class NodeCopierSharedNamespacesTest
{
  @Test
  public void testSharedMapIsShared ()
  {
    final ICommonsOrderedMap <String, String> aMap = new CommonsLinkedHashMap <> ();
    aMap.put ("p", "urn:p");
    aMap.put ("", "urn:d");
    final IXdmNode aRoot = IXdmNode.createElement (new XdmQName ("r"));
    final IXdmNode aShared = IXdmNode.createElement (new XdmQName ("a"));
    aShared.declareSharedNamespaces (aMap);
    aRoot.appendChild (aShared);
    final IXdmNode aOwn = IXdmNode.createElement (new XdmQName ("b"));
    aOwn.declareNamespace ("q", "urn:q");
    aRoot.appendChild (aOwn);

    final IXdmNode aCopy = NodeCopier.copyDeep (aRoot, true);
    final IXdmNode aSharedCopy = aCopy.getChildAtIndex (0);
    final IXdmNode aOwnCopy = aCopy.getChildAtIndex (1);
    assertTrue (aSharedCopy.isSharingDeclaredNamespaces (aShared));
    assertEquals (aShared.getDeclaredNamespaces (), aSharedCopy.getDeclaredNamespaces ());
    // A map of its own is copied entry by entry, as before
    assertFalse (aOwnCopy.isSharingDeclaredNamespaces (aOwn));
    assertNull (aOwn.getSharedDeclaredNamespaces ());
    assertEquals (aOwn.getDeclaredNamespaces (), aOwnCopy.getDeclaredNamespaces ());

    // A change of the copy copies the map first
    aSharedCopy.declareNamespace ("x", "urn:x");
    assertEquals ("urn:x", aSharedCopy.getDeclaredNamespaceUri ("x"));
    assertNull (aShared.getDeclaredNamespaceUri ("x"));
    assertNull (aMap.get ("x"));
    assertFalse (aSharedCopy.isSharingDeclaredNamespaces (aShared));
  }
}
