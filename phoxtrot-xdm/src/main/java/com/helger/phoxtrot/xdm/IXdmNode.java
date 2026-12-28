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

import java.util.Map;
import java.util.function.Consumer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.Nonnegative;
import com.helger.annotation.style.ReturnsMutableCopy;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsOrderedMap;

/**
 * A node of the XPath data model. Nodes are mutable while a tree is built and must be treated as
 * read-only afterwards. Document order is only defined after {@link #assignDocumentOrder()} was
 * called on the root, or for a tree that {@link XdmTreeBuilder} numbered while building it;
 * {@link #compareDocumentOrder(IXdmNode, IXdmNode)} numbers an unnumbered tree on demand. Adding or
 * removing a child or an attribute in a numbered tree removes the numbering of the whole tree,
 * which is then assigned again on demand.<br>
 * The numbering on demand writes to every node of the tree without synchronisation. A tree that
 * several threads read at the same time must therefore be numbered before it is handed to them:
 * trees of {@link XdmParser}, {@link XdmTreeBuilder} and {@link XdmStreamReader} already are, a
 * tree built with the <code>create*</code> factories, {@link #appendChild(IXdmNode)} or
 * {@link #removeChild(IXdmNode)} needs a call of {@link #assignDocumentOrder()} on its root, and
 * the hand-over itself must be safe (for example a <code>final</code> or <code>volatile</code>
 * field, a concurrent collection or the start of the thread).<br>
 * Every node kind has its own implementation class that only carries the fields of that kind; a
 * property a kind does not have reads as its default value. Namespace nodes are not stored: an
 * element only keeps the namespace declarations it carries itself, see
 * {@link #getInScopeNamespaces()}. The namespace axis is materialised on demand by
 * {@link #getNamespaceNodes()}.
 * <p>
 * All traversals are iterative, so the depth of a tree never threatens the Java stack.
 *
 * @author Philip Helger
 */
public sealed interface IXdmNode extends IXdmItem permits AbstractXdmNode
{
  /**
   * Create a new document node.
   *
   * @return A new, empty document node.
   */
  @NonNull
  static IXdmNode createDocument ()
  {
    return new XdmDocumentNode ();
  }

  /**
   * Create a new element node.
   *
   * @param aName
   *        The element name. May not be <code>null</code>.
   * @return A new parentless element node without attributes, namespace declarations or children.
   */
  @NonNull
  static IXdmNode createElement (@NonNull final XdmQName aName)
  {
    ValueEnforcer.notNull (aName, "Name");
    return new XdmElementNode (aName);
  }

  /**
   * Like {@link #createElement(XdmQName)}, for a copy that keeps the location of its original: a
   * node with a location other than 0:0 holds it in fields of its own, as the nodes of a parsed
   * tree do, instead of the holder that {@link #setLocation(int, int)} creates on a node without
   * location.
   *
   * @param aName
   *        The element name. May not be <code>null</code>.
   * @param nLine
   *        The line in the source, 0 if unknown.
   * @param nColumn
   *        The column in the source, 0 if unknown.
   * @return A new parentless element node without attributes, namespace declarations or children.
   */
  @NonNull
  static IXdmNode createElement (@NonNull final XdmQName aName,
                                 @Nonnegative final int nLine,
                                 @Nonnegative final int nColumn)
  {
    ValueEnforcer.notNull (aName, "Name");
    if (nLine == 0 && nColumn == 0)
      return new XdmElementNode (aName);
    return new XdmElementNode.Located (aName, nLine, nColumn);
  }

  /**
   * Create a new attribute node.
   *
   * @param aName
   *        The attribute name. May not be <code>null</code>.
   * @param sValue
   *        The attribute value. May not be <code>null</code>.
   * @return A new parentless attribute node with ID kind {@link EIDKind#NONE}.
   */
  @NonNull
  static IXdmNode createAttribute (@NonNull final XdmQName aName, @NonNull final String sValue)
  {
    ValueEnforcer.notNull (aName, "Name");
    ValueEnforcer.notNull (sValue, "Value");
    return new XdmAttributeNode (aName, sValue);
  }

  /**
   * Like {@link #createAttribute(XdmQName, String)}, with a location. An attribute has no location
   * fields: a location other than 0:0 is kept in the details holder (as by
   * {@link #setLocation(int, int)}) and is only reported while the attribute has no parent; once
   * added to an element, the attribute reports the location of that element. A copy that is added
   * to a copied element should therefore use {@link #createAttribute(XdmQName, String)}.
   *
   * @param aName
   *        The attribute name. May not be <code>null</code>.
   * @param sValue
   *        The attribute value. May not be <code>null</code>.
   * @param nLine
   *        The line in the source, 0 if unknown.
   * @param nColumn
   *        The column in the source, 0 if unknown.
   * @return A new parentless attribute node with ID kind {@link EIDKind#NONE}.
   */
  @NonNull
  static IXdmNode createAttribute (@NonNull final XdmQName aName,
                                   @NonNull final String sValue,
                                   @Nonnegative final int nLine,
                                   @Nonnegative final int nColumn)
  {
    ValueEnforcer.notNull (aName, "Name");
    ValueEnforcer.notNull (sValue, "Value");
    final XdmAttributeNode ret = new XdmAttributeNode (aName, sValue);
    ret.setLocation (nLine, nColumn);
    return ret;
  }

  /**
   * Create a new text node.
   *
   * @param sValue
   *        The text. May not be <code>null</code>; an empty text is not rejected.
   * @return A new parentless text node.
   */
  @NonNull
  static IXdmNode createText (@NonNull final String sValue)
  {
    ValueEnforcer.notNull (sValue, "Value");
    return new XdmTextNode (sValue);
  }

  /**
   * Like {@link #createText(String)}, with a location. A text node has no location fields: a
   * location other than 0:0 is kept in the details holder (as by {@link #setLocation(int, int)})
   * and is only reported while the node has no parent; once appended, the text node reports the
   * location of its parent. A copy that is appended to a copied parent should therefore use
   * {@link #createText(String)}.
   *
   * @param sValue
   *        The text. May not be <code>null</code>; an empty text is not rejected.
   * @param nLine
   *        The line in the source, 0 if unknown.
   * @param nColumn
   *        The column in the source, 0 if unknown.
   * @return A new parentless text node.
   */
  @NonNull
  static IXdmNode createText (@NonNull final String sValue,
                              @Nonnegative final int nLine,
                              @Nonnegative final int nColumn)
  {
    ValueEnforcer.notNull (sValue, "Value");
    final XdmTextNode ret = new XdmTextNode (sValue);
    ret.setLocation (nLine, nColumn);
    return ret;
  }

  /**
   * Create a new comment node.
   *
   * @param sValue
   *        The comment text. May not be <code>null</code>.
   * @return A new parentless comment node.
   */
  @NonNull
  static IXdmNode createComment (@NonNull final String sValue)
  {
    ValueEnforcer.notNull (sValue, "Value");
    return new XdmCommentNode (sValue);
  }

  /**
   * Create a new processing instruction node.
   *
   * @param sTarget
   *        The PI target; becomes the local name of the node name. Never empty.
   * @param sData
   *        The PI data. Never <code>null</code>.
   * @return A new processing instruction node.
   */
  @NonNull
  static IXdmNode createProcessingInstruction (@NonNull final String sTarget, @NonNull final String sData)
  {
    ValueEnforcer.notNull (sData, "Data");
    return new XdmProcessingInstructionNode (new XdmQName (sTarget), sData);
  }

  /**
   * Create a parentless namespace node. The namespace nodes of an element are obtained with
   * {@link #getNamespaceNodes()}, which links them to the element.
   *
   * @param sPrefix
   *        The prefix; the empty string for the default namespace. It becomes the local name of the
   *        node name (no namespace); the default namespace node has no name.
   * @param sNamespaceUri
   *        The namespace URI, the string value of the node. Never <code>null</code>.
   * @return A new namespace node.
   */
  @NonNull
  static IXdmNode createNamespace (@NonNull final String sPrefix, @NonNull final String sNamespaceUri)
  {
    ValueEnforcer.notNull (sPrefix, "Prefix");
    ValueEnforcer.notNull (sNamespaceUri, "NamespaceUri");
    return new XdmNamespaceNode (sPrefix, sNamespaceUri, 0);
  }

  /**
   * Compare two nodes in document order. Nodes of different trees are ordered by the creation order
   * of their trees, which is stable but otherwise implementation dependent as XPath allows. An
   * unnumbered tree is numbered first, without synchronisation: for a tree that other threads read
   * at the same time, call {@link #assignDocumentOrder()} before handing it over (see the type
   * description).
   *
   * @param aLeft
   *        First node. May not be <code>null</code>.
   * @param aRight
   *        Second node. May not be <code>null</code>.
   * @return negative, 0 or positive like {@link Comparable#compareTo(Object)}.
   */
  static int compareDocumentOrder (@NonNull final IXdmNode aLeft, @NonNull final IXdmNode aRight)
  {
    return AbstractXdmNode.compareDocumentOrder ((AbstractXdmNode) aLeft, (AbstractXdmNode) aRight);
  }

  /**
   * Get the kind of this node.
   *
   * @return The node kind. Never <code>null</code>.
   */
  @NonNull
  ENodeKind getKind ();

  /**
   * Check whether this is a document node.
   *
   * @return <code>true</code> if the kind is {@link ENodeKind#DOCUMENT}.
   */
  default boolean isDocument ()
  {
    return getKind () == ENodeKind.DOCUMENT;
  }

  /**
   * Check whether this is an element node.
   *
   * @return <code>true</code> if the kind is {@link ENodeKind#ELEMENT}.
   */
  default boolean isElement ()
  {
    return getKind () == ENodeKind.ELEMENT;
  }

  /**
   * Check whether this is an attribute node.
   *
   * @return <code>true</code> if the kind is {@link ENodeKind#ATTRIBUTE}.
   */
  default boolean isAttribute ()
  {
    return getKind () == ENodeKind.ATTRIBUTE;
  }

  /**
   * Check whether this is a text node.
   *
   * @return <code>true</code> if the kind is {@link ENodeKind#TEXT}.
   */
  default boolean isText ()
  {
    return getKind () == ENodeKind.TEXT;
  }

  /**
   * Get the name of this node.
   *
   * @return The node name. Only elements, attributes and processing instructions have one (for the
   *         latter the local name is the target); <code>null</code> for all other kinds.
   */
  @Nullable
  XdmQName getName ();

  /**
   * Get the raw value of this node.
   *
   * @return The raw value: the content of attributes, text, comments and processing instructions.
   *         <code>null</code> for documents and elements, use {@link #getStringValue()} for those.
   */
  @Nullable
  String getValue ();

  /**
   * Replace the raw value.
   *
   * @param sValue
   *        The new value. May not be <code>null</code>.
   * @throws IllegalStateException
   *         for documents and elements, which have no raw value
   */
  void setValue (@NonNull String sValue);

  /**
   * Get the parent of this node.
   *
   * @return The parent node, or <code>null</code> for a parentless node.
   */
  @Nullable
  IXdmNode getParent ();

  /**
   * Get the line of this node in its source.
   *
   * @return The line of the node in its source as the parser reported it, 0 if no location was set.
   *         Attribute and text nodes with a parent report the line of their parent.
   */
  @Nonnegative
  int getLine ();

  /**
   * Get the column of this node in its source.
   *
   * @return The column of the node in its source as the parser reported it, 0 if no location was
   *         set. Attribute and text nodes with a parent report the column of their parent.
   */
  @Nonnegative
  int getColumn ();

  /**
   * Set the location of this node. On an attribute or text node it is only reported while the node
   * has no parent (see {@link #getLine()}).
   *
   * @param nLine
   *        The line, 0 if unknown.
   * @param nColumn
   *        The column, 0 if unknown.
   */
  void setLocation (@Nonnegative int nLine, @Nonnegative int nColumn);

  /**
   * Get the ID kind of this node.
   *
   * @return The ID kind of an attribute (from its DTD or schema type) or of an element of a
   *         schema-validated tree (from its schema type); {@link EIDKind#NONE} for all other nodes.
   */
  @NonNull
  EIDKind getIDKind ();

  /**
   * Set the ID kind of this node.
   *
   * @param eIDKind
   *        The ID kind. Only elements and attributes accept a value other than
   *        {@link EIDKind#NONE}.
   */
  void setIDKind (@NonNull EIDKind eIDKind);

  /**
   * Get the type annotation of this node.
   *
   * @return The name of the type annotation of an element or attribute node, or <code>null</code>
   *         for the default of an unvalidated node (<code>xs:untyped</code> for elements,
   *         <code>xs:untypedAtomic</code> for attributes). For a node of a schema-validated tree it
   *         is the name of its {@link #getSchemaType() schema type} (anonymous types have a local
   *         name starting with <code>#</code>); otherwise only built-in schema types are used, e.g.
   *         by the result tree of fn:analyze-string.
   */
  @Nullable
  XdmQName getTypeAnnotation ();

  /**
   * Annotate the node with a built-in schema type, without schema information. Ignored while a
   * {@link #getSchemaType() schema type} is set.
   *
   * @param aTypeAnnotation
   *        The type name, <code>null</code> for the default.
   */
  void setTypeAnnotation (@Nullable XdmQName aTypeAnnotation);

  /**
   * Get the schema type of this node.
   *
   * @return The schema type an element or attribute node was validated against, or
   *         <code>null</code> if the node was not validated.
   */
  @Nullable
  XdmSchemaType getSchemaType ();

  /**
   * Set the schema type of this node.
   *
   * @param aSchemaType
   *        The schema type. Only elements and attributes accept a value other than
   *        <code>null</code>.
   */
  void setSchemaType (@Nullable XdmSchemaType aSchemaType);

  /**
   * Check whether this node is nilled.
   *
   * @return The XDM <code>nilled</code> property: <code>true</code> for a validated element with
   *         <code>xsi:nil="true"</code>. Always <code>false</code> for other nodes.
   */
  boolean isNilled ();

  /**
   * Set the XDM <code>nilled</code> property of this node.
   *
   * @param bNilled
   *        <code>true</code> if the node is nilled.
   */
  void setNilled (boolean bNilled);

  /**
   * Get the URI the document was read from.
   *
   * @return The URI the document was read from. Only set on document nodes.
   */
  @Nullable
  String getDocumentUri ();

  /**
   * Set the URI the document was read from.
   *
   * @param sDocumentUri
   *        The document URI. May be <code>null</code>.
   */
  void setDocumentUri (@Nullable String sDocumentUri);

  /**
   * Get the explicit base URI of this node.
   *
   * @return The explicit base URI of this node, or <code>null</code>. It is set where the base URI
   *         does not follow from the parent: on nodes read from an external entity (the entity's
   *         URI) and on document nodes whose base URI differs from their document URI. An
   *         <code>xml:base</code> attribute of the node itself is resolved against it.
   */
  @Nullable
  String getBaseUri ();

  /**
   * Set the explicit base URI of this node (see {@link #getBaseUri()}).
   *
   * @param sBaseUri
   *        The base URI. May be <code>null</code>.
   */
  void setBaseUri (@Nullable String sBaseUri);

  /**
   * Check whether this text node is written without escaping.
   *
   * @return <code>true</code> if this text node is written without escaping by the XML and HTML
   *         output methods (XSLT disable-output-escaping).
   */
  boolean isDisableOutputEscaping ();

  /**
   * Decide whether this text node is written without escaping by the XML and HTML output methods
   * (XSLT disable-output-escaping).
   *
   * @param bDisableOutputEscaping
   *        <code>true</code> to write it without escaping.
   */
  void setDisableOutputEscaping (boolean bDisableOutputEscaping);

  /**
   * Record an unparsed entity declared in the DTD of a document.
   *
   * @param sName
   *        Entity name.
   * @param sSystemId
   *        The (absolute) system identifier.
   * @param sPublicId
   *        The public identifier or <code>null</code>.
   */
  void addUnparsedEntity (@NonNull String sName, @NonNull String sSystemId, @Nullable String sPublicId);

  /**
   * Get an unparsed entity of this document node by name.
   *
   * @param sName
   *        Entity name.
   * @return The system identifier (index 0) and public identifier (index 1, possibly
   *         <code>null</code>) of an unparsed entity of this document node, or <code>null</code> if
   *         there is none.
   */
  @Nullable
  String [] getUnparsedEntity (@NonNull String sName);

  /**
   * Record a parsed general entity declared in the DTD of a document.
   *
   * @param sName
   *        Entity name.
   */
  void addParsedEntityName (@NonNull String sName);

  /**
   * Get the names of the parsed general entities of this document node.
   *
   * @return The names of the parsed general entities of this document node.
   */
  @NonNull
  @ReturnsMutableCopy
  ICommonsList <String> getAllParsedEntityNames ();

  /**
   * Get the names of the unparsed entities of this document node.
   *
   * @return The names of the unparsed entities of this document node.
   */
  @NonNull
  @ReturnsMutableCopy
  ICommonsList <String> getAllUnparsedEntityNames ();

  /**
   * Append a parentless node as the last child of this document or element. In a numbered tree this
   * removes the numbering of the whole tree, which is then assigned again on demand.
   *
   * @param aChild
   *        The child to append. May not be <code>null</code>.
   * @throws IllegalArgumentException
   *         if the node already has a parent, is this node or one of its ancestors, or is an
   *         attribute, namespace or document node
   * @throws IllegalStateException
   *         if this node cannot have children
   */
  void appendChild (@NonNull IXdmNode aChild);

  /**
   * Remove a child node, which becomes a parentless root of its own. In a numbered tree this
   * removes the numbering of the whole tree (the removed subtree included), which is then assigned
   * again on demand.
   *
   * @param aChild
   *        The child to remove. May not be <code>null</code>.
   * @throws IllegalArgumentException
   *         if the node is not a child of this node
   */
  void removeChild (@NonNull IXdmNode aChild);

  /**
   * Append a parentless attribute node to this element. In a numbered tree this removes the
   * numbering of the whole tree, which is then assigned again on demand.
   *
   * @param aAttribute
   *        The attribute to add. May not be <code>null</code>.
   * @throws IllegalArgumentException
   *         if the node is no attribute node or already has a parent
   * @throws IllegalStateException
   *         if this node is no element
   */
  void addAttribute (@NonNull IXdmNode aAttribute);

  /**
   * Append parentless attribute nodes to this element, in the order of the array, as
   * {@link #addAttribute(IXdmNode)} does for each of them. There is no check for attributes of the
   * same name. This implementation adds them one by one.
   *
   * @param aAttributes
   *        The attributes to add. May not be <code>null</code> and may not contain
   *        <code>null</code>. The array is not kept.
   * @throws IllegalArgumentException
   *         if a node is no attribute node or already has a parent
   * @throws IllegalStateException
   *         if this node is no element
   * @since 0.6.2
   */
  default void addAttributes (@NonNull final IXdmNode [] aAttributes)
  {
    for (final IXdmNode aAttribute : aAttributes)
      addAttribute (aAttribute);
  }

  /**
   * Declare a namespace on this element.
   *
   * @param sPrefix
   *        The prefix; the empty string for the default namespace.
   * @param sNamespaceUri
   *        The namespace URI. The empty string undeclares the default namespace.
   */
  void declareNamespace (@NonNull String sPrefix, @NonNull String sNamespaceUri);

  /**
   * Declare several namespaces on this element, as {@link #declareNamespace(String, String)} does
   * for each entry in order. An element without declarations of its own may keep the map itself
   * instead of a copy (it copies it before its first own change), so that many elements can share
   * one map.
   *
   * @param aNamespaces
   *        The declarations, prefix to namespace URI. The caller must never change the map after
   *        the call.
   */
  void declareSharedNamespaces (@NonNull ICommonsOrderedMap <String, String> aNamespaces);

  /**
   * Get the number of children of this node.
   *
   * @return The number of children. Always &ge; 0; 0 for nodes that cannot have children.
   */
  @Nonnegative
  int getChildCount ();

  /**
   * Get the child at the given position.
   *
   * @param nIndex
   *        The 0-based index of the child.
   * @return The child node. Never <code>null</code>.
   * @throws IndexOutOfBoundsException
   *        if the index is not a valid child index
   */
  @NonNull
  IXdmNode getChildAtIndex (@Nonnegative int nIndex);

  /**
   * Get the number of attributes of this node.
   *
   * @return The number of attributes. Always &ge; 0; 0 for nodes other than elements.
   */
  @Nonnegative
  int getAttributeCount ();

  /**
   * Get the attribute at the given position.
   *
   * @param nIndex
   *        The 0-based index of the attribute.
   * @return The attribute node. Never <code>null</code>.
   * @throws IndexOutOfBoundsException
   *        if the index is not a valid attribute index
   */
  @NonNull
  IXdmNode getAttributeAtIndex (@Nonnegative int nIndex);

  /**
   * Get all children of this node in order.
   *
   * @return A new list with the children; empty for nodes without children. Never
   *         <code>null</code>.
   */
  @NonNull
  @ReturnsMutableCopy
  ICommonsList <IXdmNode> getAllChildren ();

  /**
   * Get all attributes of this node in order.
   *
   * @return A new list with the attributes; empty for nodes other than elements. Never
   *         <code>null</code>.
   */
  @NonNull
  @ReturnsMutableCopy
  ICommonsList <IXdmNode> getAllAttributes ();

  /**
   * Hand this node and all its descendants to a consumer, in document order: a node, then (if
   * requested) its attributes in their order, then its children in order, each with its own
   * attributes and descendants before the next sibling. This is the <code>descendant-or-self</code>
   * axis of this node, with the attributes of each element directly after it. Namespace nodes are
   * never visited. For an attribute, text, comment or processing instruction node only the node
   * itself is visited.<br>
   * The walk is iterative, so the depth of the tree does not matter, and read-only: it neither
   * needs nor changes the document order numbering (see {@link #assignDocumentOrder()}) and
   * builds no index, so it works the same on numbered, unnumbered and parentless trees. For a
   * {@link XdmDocumentNode#isStreamed() streamed} document only the nodes present at the time of
   * the call are visited (those not yet read or already dropped are not).<br>
   * The consumer must not change the structure of the tree (children, attributes) during the walk;
   * if it does, which nodes are visited is undefined, and the walk may fail. An exception thrown by
   * the consumer ends the walk and is passed on to the caller.
   *
   * @param bIncludeAttributes
   *        <code>true</code> to visit the attributes of each element directly after the element,
   *        <code>false</code> to visit no attributes (except this node itself, if it is one).
   * @param aConsumer
   *        Called once per visited node. May not be <code>null</code>.
   * @since 0.6.1
   */
  void forEachDescendantOrSelf (boolean bIncludeAttributes, @NonNull Consumer <? super IXdmNode> aConsumer);

  /**
   * Find an attribute by expanded name.
   *
   * @param sNamespaceUri
   *        The namespace URI. <code>null</code> or empty for no namespace.
   * @param sLocalName
   *        The local name to search.
   * @return <code>null</code> if no such attribute exists.
   */
  @Nullable
  IXdmNode getAttribute (@Nullable String sNamespaceUri, @NonNull String sLocalName);

  /**
   * Get a copy of the namespace declarations of this element.
   *
   * @return The namespace declarations of this element only, prefix to URI, in declaration order.
   */
  @NonNull
  @ReturnsMutableCopy
  ICommonsOrderedMap <String, String> getDeclaredNamespaces ();

  /**
   * Get a view of the namespace declarations of this element.
   *
   * @return A read-only view of the namespace declarations of this element only, prefix to URI, in
   *         declaration order, without copying (an empty map for an element without declarations).
   *         It reflects later changes of the declarations, so a caller that changes them while
   *         iterating uses {@link #getDeclaredNamespaces()} instead.
   */
  @NonNull
  Map <String, String> declaredNamespaces ();

  /**
   * Check whether this element declares namespaces itself.
   *
   * @return <code>true</code> if this element declares (or undeclares) at least one namespace
   *         itself. Unlike {@link #getDeclaredNamespaces()} nothing is copied.
   */
  boolean hasDeclaredNamespaces ();

  /**
   * Get the declaration map of this element if it is shared with other elements (see
   * {@link #declareSharedNamespaces(ICommonsOrderedMap)}) and therefore never changed in place: a
   * copy of the element can share it too. This default answers <code>null</code>.
   *
   * @return The shared map, or <code>null</code> if the element declares nothing or keeps a map of
   *         its own. The caller must never change it.
   * @since 0.6.2
   */
  @Nullable
  default ICommonsOrderedMap <String, String> getSharedDeclaredNamespaces ()
  {
    return null;
  }

  /**
   * Check whether this element keeps the same namespace declarations as another element: both
   * share one declaration map (see {@link #declareSharedNamespaces(ICommonsOrderedMap)}, as the
   * elements created by one literal result element do). Answered by identity, without comparing
   * the declarations, so <code>false</code> does not mean that they differ. This default answers
   * <code>false</code>.
   *
   * @param aOther
   *        The other node. May be <code>null</code>.
   * @return <code>true</code> if both elements declare namespaces and share their declaration map,
   *         so their declarations are equal.
   * @since 0.6.0
   */
  default boolean isSharingDeclaredNamespaces (@Nullable final IXdmNode aOther)
  {
    return false;
  }

  /**
   * Look up a prefix in the namespace declarations of this element only, without copying them as
   * {@link #getDeclaredNamespaces()} does.
   *
   * @param sPrefix
   *        The prefix, empty for the default namespace.
   * @return The declared URI, the empty string if the prefix is undeclared here, <code>null</code>
   *         if this element has no declaration of the prefix.
   */
  @Nullable
  String getDeclaredNamespaceUri (@NonNull String sPrefix);

  /**
   * Resolve a prefix against the declarations of this node and its ancestors.
   *
   * @param sPrefix
   *        The prefix, empty for the default namespace.
   * @return The namespace URI, or <code>null</code> if the prefix is not bound. The
   *         <code>xml</code> prefix is always bound. A default namespace that was undeclared yields
   *         <code>null</code>.
   */
  @Nullable
  String lookupNamespaceUri (@NonNull String sPrefix);

  /**
   * Get all namespaces in scope for this node.
   *
   * @return All namespaces in scope for this node (the <code>xml</code> prefix included), prefix to
   *         URI. Closer declarations win and undeclared default namespaces are left out.
   */
  @NonNull
  @ReturnsMutableCopy
  ICommonsOrderedMap <String, String> getInScopeNamespaces ();

  /**
   * The namespace axis of an element: one namespace node per in-scope namespace (see
   * {@link #getInScopeNamespaces()}), each with this element as parent. The nodes are created on
   * first access and then kept, so repeated calls return identical nodes (node identity matters for
   * <code>is</code> and duplicate elimination). In document order they come after the element and
   * before its attributes. Call only once the tree is complete.
   *
   * @return The namespace nodes in a stable order; empty for nodes other than elements.
   */
  @NonNull
  @ReturnsMutableCopy
  ICommonsList <IXdmNode> getNamespaceNodes ();

  /**
   * Get the document order position of this node.
   *
   * @return The position of this node in document order, counted from 0 at the root. Only
   *         meaningful while the tree is numbered (see {@link #assignDocumentOrder()}); namespace
   *         nodes are never numbered.
   */
  @Nonnegative
  int getOrder ();

  /**
   * Check whether the tree of this node is numbered in document order, so that reading the order
   * (for example {@link #compareDocumentOrder(IXdmNode, IXdmNode)}) writes nothing to it. Trees of
   * {@link XdmParser}, {@link XdmTreeBuilder} and {@link XdmStreamReader} are numbered as built; a
   * structural change removes the numbering until {@link #assignDocumentOrder()} is called again.
   *
   * @return <code>true</code> if the tree of this node is numbered; always <code>false</code> for a
   *         namespace node.
   */
  boolean isDocumentOrderAssigned ();

  /**
   * Get the document order position of the last node of the subtree of this node.
   *
   * @return The {@link #getOrder() order} of the last node of the subtree of this node: its last
   *         descendant or, if it has none, its last attribute or itself. The descendants and
   *         attributes of a node are exactly the nodes with an order above its own and up to this
   *         one. Only meaningful while the tree is numbered.
   */
  @Nonnegative
  default int getEndOrder ()
  {
    return getOrder ();
  }

  /**
   * Get the root of the tree this node belongs to, following the parents up.
   *
   * @return The topmost ancestor, or this node itself if it has no parent. Never <code>null</code>.
   */
  @NonNull
  IXdmNode getRoot ();

  /**
   * Get the document this node belongs to.
   *
   * @return The document this node belongs to, or <code>null</code> if the tree is rooted in a
   *         parentless node of another kind.
   */
  @Nullable
  IXdmNode getOwnerDocument ();

  /**
   * Get the XDM string value of this node.
   *
   * @return The XDM string value: for documents and elements the concatenation of all descendant
   *         text nodes in document order, otherwise the raw value.
   */
  @NonNull
  String getStringValue ();

  /**
   * Number all nodes of the tree this node belongs to in document order: an element comes first,
   * then its attributes, then its children. Numbering starts at the root, so calling this on any
   * node is fine. It must be called again after the structure was changed.
   */
  void assignDocumentOrder ();

  /**
   * Like {@link #assignDocumentOrder()}, and call a visitor for every element of the tree in
   * document order (an element after all its ancestors), in the same walk, so that a caller that
   * must look at every element after building a tree needs no second pass over it. The visitor may
   * declare namespaces on the element it gets, but must not change the structure of the tree
   * (children, attributes, names).
   *
   * @param aElementVisitor
   *        Called for every element. May be <code>null</code> for none.
   */
  void assignDocumentOrder (@Nullable Consumer <? super IXdmNode> aElementVisitor);
}
