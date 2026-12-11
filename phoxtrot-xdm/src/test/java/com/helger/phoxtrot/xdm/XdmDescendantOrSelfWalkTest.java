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
package com.helger.phoxtrot.xdm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.base.wrapper.Wrapper;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;

/**
 * Test class for {@link IXdmNode#forEachDescendantOrSelf(boolean, java.util.function.Consumer)}.
 *
 * @author Philip Helger
 */
public final class XdmDescendantOrSelfWalkTest
{
  @NonNull
  private static ICommonsList <IXdmNode> _walk (@NonNull final IXdmNode aStart, final boolean bIncludeAttributes)
  {
    final ICommonsList <IXdmNode> ret = new CommonsArrayList <> ();
    aStart.forEachDescendantOrSelf (bIncludeAttributes, ret::add);
    return ret;
  }

  private static void _assertSameNodes (@NonNull final List <IXdmNode> aExpected, @NonNull final List <IXdmNode> aActual)
  {
    assertEquals (aExpected.size (), aActual.size ());
    for (int i = 0; i < aExpected.size (); ++i)
      assertSame ("Index " + i, aExpected.get (i), aActual.get (i));
  }

  @Test
  public void testElementWithAllKinds ()
  {
    final IXdmNode aRoot = IXdmNode.createElement (new XdmQName ("r"));
    final IXdmNode aAttr1 = IXdmNode.createAttribute (new XdmQName ("a"), "1");
    final IXdmNode aAttr2 = IXdmNode.createAttribute (new XdmQName ("b"), "2");
    aRoot.addAttribute (aAttr1);
    aRoot.addAttribute (aAttr2);
    aRoot.declareNamespace ("p", "urn:p");
    final IXdmNode aText = IXdmNode.createText ("t");
    final IXdmNode aChild = IXdmNode.createElement (new XdmQName ("c"));
    final IXdmNode aChildAttr = IXdmNode.createAttribute (new XdmQName ("x"), "y");
    aChild.addAttribute (aChildAttr);
    final IXdmNode aComment = IXdmNode.createComment ("c");
    final IXdmNode aPI = IXdmNode.createProcessingInstruction ("pi", "data");
    final IXdmNode aGrandChild = IXdmNode.createElement (new XdmQName ("g"));
    final IXdmNode aGrandText = IXdmNode.createText ("gt");
    final IXdmNode aLast = IXdmNode.createText ("last");
    aRoot.appendChild (aText);
    aRoot.appendChild (aChild);
    aChild.appendChild (aComment);
    aChild.appendChild (aGrandChild);
    aGrandChild.appendChild (aGrandText);
    aChild.appendChild (aPI);
    aRoot.appendChild (aLast);

    // Namespace nodes are never visited
    _assertSameNodes (List.of (aRoot,
                               aAttr1,
                               aAttr2,
                               aText,
                               aChild,
                               aChildAttr,
                               aComment,
                               aGrandChild,
                               aGrandText,
                               aPI,
                               aLast),
                      _walk (aRoot, true));
    _assertSameNodes (List.of (aRoot, aText, aChild, aComment, aGrandChild, aGrandText, aPI, aLast), _walk (aRoot, false));

    // From a node in the middle: only its subtree
    _assertSameNodes (List.of (aChild, aChildAttr, aComment, aGrandChild, aGrandText, aPI), _walk (aChild, true));
    _assertSameNodes (List.of (aChild, aComment, aGrandChild, aGrandText, aPI), _walk (aChild, false));

    // Leaves: only the node itself, an attribute also without attributes
    _assertSameNodes (List.of (aAttr1), _walk (aAttr1, true));
    _assertSameNodes (List.of (aAttr1), _walk (aAttr1, false));
    _assertSameNodes (List.of (aGrandText), _walk (aGrandText, true));
    _assertSameNodes (List.of (aComment), _walk (aComment, true));
    _assertSameNodes (List.of (aPI), _walk (aPI, false));

    // A parentless tree built with the factories stays unnumbered
    assertNull (((AbstractXdmNode) aRoot).internalGetTree ());
  }

  @Test
  public void testDocument () throws XdmParseException
  {
    final IXdmNode aDoc = new XdmParser ().parse ("<?pi d?><!--c--><r a='1'><s b='2'>t</s></r>");
    final IXdmNode aPI = aDoc.getChildAtIndex (0);
    final IXdmNode aComment = aDoc.getChildAtIndex (1);
    final IXdmNode aRoot = aDoc.getChildAtIndex (2);
    final IXdmNode aChild = aRoot.getChildAtIndex (0);
    final IXdmNode aText = aChild.getChildAtIndex (0);
    final Object aTree = ((AbstractXdmNode) aDoc).internalGetTree ();
    _assertSameNodes (List.of (aDoc,
                               aPI,
                               aComment,
                               aRoot,
                               aRoot.getAttributeAtIndex (0),
                               aChild,
                               aChild.getAttributeAtIndex (0),
                               aText),
                      _walk (aDoc, true));
    _assertSameNodes (List.of (aDoc, aPI, aComment, aRoot, aChild, aText), _walk (aDoc, false));
    // The numbering of the parser is kept
    assertSame (aTree, ((AbstractXdmNode) aDoc).internalGetTree ());
    assertSame (aTree, ((AbstractXdmNode) aText).internalGetTree ());

    // An empty document
    final IXdmNode aEmpty = IXdmNode.createDocument ();
    _assertSameNodes (List.of (aEmpty), _walk (aEmpty, true));
  }

  @Test
  public void testParentlessLeaves ()
  {
    final IXdmNode aText = IXdmNode.createText ("t");
    _assertSameNodes (List.of (aText), _walk (aText, true));
    final IXdmNode aAttr = IXdmNode.createAttribute (new XdmQName ("a"), "v");
    _assertSameNodes (List.of (aAttr), _walk (aAttr, true));
    final IXdmNode aElement = IXdmNode.createElement (new XdmQName ("e"));
    _assertSameNodes (List.of (aElement), _walk (aElement, true));
  }

  @Test
  public void testConsumerException ()
  {
    final IXdmNode aRoot = IXdmNode.createElement (new XdmQName ("r"));
    for (int i = 0; i < 3; ++i)
      aRoot.appendChild (IXdmNode.createText ("t" + i));
    final Wrapper <Integer> aCount = new Wrapper <> (Integer.valueOf (0));
    try
    {
      aRoot.forEachDescendantOrSelf (true, aNode -> {
        aCount.set (Integer.valueOf (aCount.get ().intValue () + 1));
        if (aNode.isText ())
          throw new IllegalStateException ("stop");
      });
      fail ("The exception of the consumer was not passed on");
    }
    catch (final IllegalStateException ex)
    {
      assertEquals ("stop", ex.getMessage ());
    }
    // The root and the first text node
    assertEquals (2, aCount.get ().intValue ());
  }

  /**
   * A tree of 100,000 nested elements, each with an attribute and a text node after its child
   * element: the walk must not overflow the stack and must visit the nodes in document order.
   */
  @Test
  public void testDeepTree ()
  {
    final int nDepth = 100_000;
    final IXdmNode aRoot = IXdmNode.createElement (new XdmQName ("e"));
    IXdmNode aCur = aRoot;
    for (int i = 1; i < nDepth; ++i)
    {
      final IXdmNode aNew = IXdmNode.createElement (new XdmQName ("e"));
      aCur.appendChild (aNew);
      aCur.addAttribute (IXdmNode.createAttribute (new XdmQName ("a"), Integer.toString (i)));
      aCur = aNew;
    }
    // Text after the nested elements: visited only once the walk climbs up again
    for (IXdmNode aNode = aCur; aNode != null; aNode = aNode.getParent ())
      aNode.appendChild (IXdmNode.createText ("t"));

    final ICommonsList <IXdmNode> aNodes = _walk (aRoot, true);
    // Every element, the attributes of all but the innermost one, a text per element
    assertEquals (nDepth + (nDepth - 1) + nDepth, aNodes.size ());
    assertSame (aRoot, aNodes.getFirstOrNull ());
    assertSame (aRoot.getAttributeAtIndex (0), aNodes.get (1));
    assertSame (aCur, aNodes.get (2 * nDepth - 2));
    assertSame (aCur.getChildAtIndex (0), aNodes.get (2 * nDepth - 1));
    assertSame (aRoot.getChildAtIndex (1), aNodes.getLastOrNull ());

    assertEquals (2 * nDepth, _walk (aRoot, false).size ());
  }
}
