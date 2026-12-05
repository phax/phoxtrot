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
package com.helger.phoxtrot.xpath;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.Nonempty;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.annotation.style.ReturnsMutableCopy;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsLinkedHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsOrderedMap;

/**
 * One node of the explanation of a compiled expression or stylesheet (see
 * {@link CompiledXPath#explain()}): a name, attributes in the order they were set, and child
 * nodes. It describes what the compilation decided (which fast paths an expression, a pattern or a
 * rule uses), not what a run did. It can be written as indented text ({@link #getAsText()}) or as
 * XML ({@link #getAsXml()}).
 *
 * @author Philip Helger
 * @since 0.6.0
 */
@NotThreadSafe
public final class ExplainNode
{
  private static final String INDENT = "  ";

  private final String m_sName;
  private final ICommonsOrderedMap <String, String> m_aAttributes = new CommonsLinkedHashMap <> ();
  private final ICommonsList <ExplainNode> m_aChildren = new CommonsArrayList <> ();

  /**
   * Constructor.
   *
   * @param sName
   *        The name of the node, an XML name such as <code>path</code> or <code>rule</code>.
   */
  public ExplainNode (@NonNull @Nonempty final String sName)
  {
    m_sName = sName;
  }

  /**
   * @return The name of the node. Never <code>null</code>.
   */
  @NonNull
  @Nonempty
  public String getName ()
  {
    return m_sName;
  }

  /**
   * Set an attribute. A value set before under the same name is replaced and keeps its position.
   *
   * @param sName
   *        The attribute name, an XML name.
   * @param sValue
   *        The value. <code>null</code> removes the attribute.
   * @return this for chaining
   */
  @NonNull
  public ExplainNode setAttribute (@NonNull @Nonempty final String sName, @Nullable final String sValue)
  {
    if (sValue == null)
      m_aAttributes.remove (sName);
    else
      m_aAttributes.put (sName, sValue);
    return this;
  }

  /**
   * @param sName
   *        The attribute name.
   * @return The value of the attribute, or <code>null</code> if it is not set.
   */
  @Nullable
  public String getAttribute (@Nullable final String sName)
  {
    return m_aAttributes.get (sName);
  }

  /**
   * @return The attributes in the order they were first set. Never <code>null</code>.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsOrderedMap <String, String> getAllAttributes ()
  {
    return m_aAttributes.getClone ();
  }

  /**
   * Add a new child node at the end.
   *
   * @param sName
   *        The name of the child.
   * @return The new child. Never <code>null</code>.
   */
  @NonNull
  public ExplainNode addChild (@NonNull @Nonempty final String sName)
  {
    final ExplainNode ret = new ExplainNode (sName);
    m_aChildren.add (ret);
    return ret;
  }

  /**
   * Add an existing node as the last child.
   *
   * @param aChild
   *        The child to add.
   * @return this for chaining
   */
  @NonNull
  public ExplainNode addChild (@NonNull final ExplainNode aChild)
  {
    m_aChildren.add (aChild);
    return this;
  }

  /**
   * @return The number of child nodes.
   */
  public int getChildCount ()
  {
    return m_aChildren.size ();
  }

  /**
   * @return The child nodes in order. Never <code>null</code>.
   */
  @NonNull
  @ReturnsMutableCopy
  public ICommonsList <ExplainNode> getAllChildren ()
  {
    return m_aChildren.getClone ();
  }

  /**
   * Find the first node with a name in this subtree, in document order (this node first).
   *
   * @param sName
   *        The name to search for.
   * @return The node, or <code>null</code> if there is none.
   */
  @Nullable
  public ExplainNode findFirst (@NonNull final String sName)
  {
    final Deque <ExplainNode> aStack = new ArrayDeque <> ();
    aStack.push (this);
    while (!aStack.isEmpty ())
    {
      final ExplainNode aNode = aStack.pop ();
      if (aNode.m_sName.equals (sName))
        return aNode;
      for (int i = aNode.m_aChildren.size () - 1; i >= 0; --i)
        aStack.push (aNode.m_aChildren.get (i));
    }
    return null;
  }

  private static void _appendTextValue (@NonNull final StringBuilder aSB, @NonNull final String sValue)
  {
    aSB.append ('"');
    for (int i = 0; i < sValue.length (); ++i)
    {
      final char c = sValue.charAt (i);
      switch (c)
      {
        case '"':
          aSB.append ("\\\"");
          break;
        case '\\':
          aSB.append ("\\\\");
          break;
        case '\n':
          aSB.append ("\\n");
          break;
        case '\r':
          aSB.append ("\\r");
          break;
        case '\t':
          aSB.append ("\\t");
          break;
        default:
          aSB.append (c);
      }
    }
    aSB.append ('"');
  }

  private static void _appendXmlValue (@NonNull final StringBuilder aSB, @NonNull final String sValue)
  {
    for (int i = 0; i < sValue.length (); ++i)
    {
      final char c = sValue.charAt (i);
      switch (c)
      {
        case '&':
          aSB.append ("&amp;");
          break;
        case '<':
          aSB.append ("&lt;");
          break;
        case '>':
          aSB.append ("&gt;");
          break;
        case '"':
          aSB.append ("&quot;");
          break;
        case '\n':
          aSB.append ("&#xA;");
          break;
        case '\r':
          aSB.append ("&#xD;");
          break;
        case '\t':
          aSB.append ("&#x9;");
          break;
        default:
          // Characters that XML 1.0 does not allow are replaced
          if (c < 0x20 || c == 0xfffe || c == 0xffff)
            aSB.append ('�');
          else
            aSB.append (c);
      }
    }
  }

  /** One node of the iterative walks of the writers, with its depth. */
  private record Pending (@NonNull ExplainNode node, int depth, boolean close)
  {}

  /**
   * The subtree as indented text: one line per node, its name followed by its attributes as
   * <code>name="value"</code> (quotes, backslashes and line breaks escaped with a backslash),
   * children indented by two spaces more than their parent.
   *
   * @return The text, with a line break after each line. Never <code>null</code>.
   */
  @NonNull
  public String getAsText ()
  {
    final StringBuilder aSB = new StringBuilder ();
    final Deque <Pending> aStack = new ArrayDeque <> ();
    aStack.push (new Pending (this, 0, false));
    while (!aStack.isEmpty ())
    {
      final Pending aCur = aStack.pop ();
      final ExplainNode aNode = aCur.node ();
      aSB.append (INDENT.repeat (aCur.depth ())).append (aNode.m_sName);
      for (final Map.Entry <String, String> aEntry : aNode.m_aAttributes.entrySet ())
      {
        aSB.append (' ').append (aEntry.getKey ()).append ('=');
        _appendTextValue (aSB, aEntry.getValue ());
      }
      aSB.append ('\n');
      for (int i = aNode.m_aChildren.size () - 1; i >= 0; --i)
        aStack.push (new Pending (aNode.m_aChildren.get (i), aCur.depth () + 1, false));
    }
    return aSB.toString ();
  }

  /**
   * The subtree as an XML fragment: one element per node with the attributes as XML attributes,
   * indented by two spaces per level, without an XML declaration. Characters that XML 1.0 does
   * not allow in attribute values are replaced by U+FFFD.
   *
   * @return The XML, with a line break after each line. Never <code>null</code>.
   */
  @NonNull
  public String getAsXml ()
  {
    final StringBuilder aSB = new StringBuilder ();
    final Deque <Pending> aStack = new ArrayDeque <> ();
    aStack.push (new Pending (this, 0, false));
    while (!aStack.isEmpty ())
    {
      final Pending aCur = aStack.pop ();
      final ExplainNode aNode = aCur.node ();
      aSB.append (INDENT.repeat (aCur.depth ()));
      if (aCur.close ())
      {
        aSB.append ("</").append (aNode.m_sName).append (">\n");
        continue;
      }
      aSB.append ('<').append (aNode.m_sName);
      for (final Map.Entry <String, String> aEntry : aNode.m_aAttributes.entrySet ())
      {
        aSB.append (' ').append (aEntry.getKey ()).append ("=\"");
        _appendXmlValue (aSB, aEntry.getValue ());
        aSB.append ('"');
      }
      if (aNode.m_aChildren.isEmpty ())
        aSB.append ("/>\n");
      else
      {
        aSB.append (">\n");
        aStack.push (new Pending (aNode, aCur.depth (), true));
        for (int i = aNode.m_aChildren.size () - 1; i >= 0; --i)
          aStack.push (new Pending (aNode.m_aChildren.get (i), aCur.depth () + 1, false));
      }
    }
    return aSB.toString ();
  }

  @Override
  public String toString ()
  {
    return getAsText ();
  }
}
