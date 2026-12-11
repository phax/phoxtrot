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

import java.util.ArrayDeque;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.unittest.property.PropertyChecker;

/**
 * Property based test for
 * {@link IXdmNode#forEachDescendantOrSelf(boolean, java.util.function.Consumer)} on documents of
 * {@link XdmDocumentGenerator}. The <code>descendant-or-self</code> axis itself lives in
 * <code>phoxtrot-xpath</code>, so the walk is compared with a reference built from
 * {@link IXdmNode#getChildAtIndex(int)} and {@link IXdmNode#getAttributeAtIndex(int)}, from every
 * node of the tree as start, and with the document order numbering: on an unnumbered copy the walk
 * must not number the tree, and after {@link IXdmNode#assignDocumentOrder()} the walk from a node
 * gives exactly the numbers from its order up to its end order, ascending.
 *
 * @author Philip Helger
 */
public final class XdmDescendantOrSelfWalkPropertyTest
{
  /**
   * @return The reference: the start node, then (if requested) its attributes, then its children
   *         with their subtrees, in document order.
   */
  @NonNull
  private static ICommonsList <IXdmNode> _getReference (@NonNull final IXdmNode aStart, final boolean bIncludeAttributes)
  {
    final ICommonsList <IXdmNode> ret = new CommonsArrayList <> ();
    final ArrayDeque <IXdmNode> aStack = new ArrayDeque <> ();
    aStack.push (aStart);
    while (!aStack.isEmpty ())
    {
      final IXdmNode aCur = aStack.pop ();
      ret.add (aCur);
      if (bIncludeAttributes)
        ret.addAll (aCur.getAllAttributes ());
      for (int i = aCur.getChildCount () - 1; i >= 0; --i)
        aStack.push (aCur.getChildAtIndex (i));
    }
    return ret;
  }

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

  @NonNull
  private static IXdmNode _copyShallow (@NonNull final IXdmNode aNode)
  {
    return switch (aNode.getKind ())
    {
      case DOCUMENT -> IXdmNode.createDocument ();
      case ELEMENT -> IXdmNode.createElement (aNode.getName ());
      case TEXT -> IXdmNode.createText (aNode.getValue ());
      case COMMENT -> IXdmNode.createComment (aNode.getValue ());
      case PROCESSING_INSTRUCTION -> IXdmNode.createProcessingInstruction (aNode.getName ().localName (), aNode.getValue ());
      default -> throw new IllegalArgumentException ("Unexpected node " + aNode);
    };
  }

  /**
   * Copy a tree with the factories, iteratively, so that the copy is not numbered (namespace
   * declarations are not copied, the walk does not see them).
   */
  @NonNull
  private static IXdmNode _copyUnnumbered (@NonNull final IXdmNode aSource)
  {
    final IXdmNode ret = _copyShallow (aSource);
    final ArrayDeque <IXdmNode> aSources = new ArrayDeque <> ();
    final ArrayDeque <IXdmNode> aTargets = new ArrayDeque <> ();
    aSources.push (aSource);
    aTargets.push (ret);
    while (!aSources.isEmpty ())
    {
      final IXdmNode aFrom = aSources.pop ();
      final IXdmNode aTo = aTargets.pop ();
      for (int i = 0; i < aFrom.getAttributeCount (); ++i)
      {
        final IXdmNode aAttr = aFrom.getAttributeAtIndex (i);
        aTo.addAttribute (IXdmNode.createAttribute (aAttr.getName (), aAttr.getValue ()));
      }
      for (int i = 0; i < aFrom.getChildCount (); ++i)
      {
        final IXdmNode aChild = aFrom.getChildAtIndex (i);
        final IXdmNode aChildCopy = _copyShallow (aChild);
        // Appended while still childless, then filled
        aTo.appendChild (aChildCopy);
        aSources.push (aChild);
        aTargets.push (aChildCopy);
      }
    }
    return ret;
  }

  @NonNull
  private static String _describe (@NonNull final IXdmNode aNode)
  {
    return aNode.getKind () + " " + aNode.getName () + " " + aNode.getValue ();
  }

  /**
   * The walk from every node of a parsed document (attributes included) gives the reference
   * nodes, with and without attributes.
   */
  @Test
  public void testWalkMatchesReference ()
  {
    new PropertyChecker ().setTries (300).forAll (XdmDocumentGenerator.documents (), aGen -> {
      final IXdmNode aDoc = new XdmParser ().parse (aGen.getAsXml ());
      for (final IXdmNode aStart : _getReference (aDoc, true))
      {
        _assertSameNodes (_getReference (aStart, true), _walk (aStart, true));
        _assertSameNodes (_getReference (aStart, false), _walk (aStart, false));
      }
    });
  }

  /**
   * On an unnumbered copy the walk leaves the tree unnumbered and visits nodes equal to those of
   * the original; numbered afterwards, the walk from each node gives the numbers from its order up
   * to its end order.
   */
  @Test
  public void testWalkMatchesDocumentOrder ()
  {
    new PropertyChecker ().setTries (300).forAll (XdmDocumentGenerator.documents (), aGen -> {
      final IXdmNode aDoc = new XdmParser ().parse (aGen.getAsXml ());
      final IXdmNode aCopy = _copyUnnumbered (aDoc);
      final ICommonsList <IXdmNode> aOriginalNodes = _walk (aDoc, true);
      final ICommonsList <IXdmNode> aCopyNodes = _walk (aCopy, true);
      assertEquals (aOriginalNodes.size (), aCopyNodes.size ());
      for (int i = 0; i < aOriginalNodes.size (); ++i)
      {
        assertEquals (_describe (aOriginalNodes.get (i)), _describe (aCopyNodes.get (i)));
        // The walk did not number the copy
        assertNull (((AbstractXdmNode) aCopyNodes.get (i)).internalGetTree ());
      }

      aCopy.assignDocumentOrder ();
      for (final IXdmNode aStart : aCopyNodes)
      {
        final ICommonsList <IXdmNode> aNodes = _walk (aStart, true);
        assertEquals (aStart.getEndOrder () - aStart.getOrder () + 1, aNodes.size ());
        for (int i = 0; i < aNodes.size (); ++i)
          assertEquals (aStart.getOrder () + i, aNodes.get (i).getOrder ());
      }
    });
  }
}
