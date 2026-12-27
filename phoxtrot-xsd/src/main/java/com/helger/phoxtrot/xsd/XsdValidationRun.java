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
package com.helger.phoxtrot.xsd;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.CommonsLinkedHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmSchemaType;
import com.helger.phoxtrot.xpath.value.EAtomicType;

/**
 * The per-call state of one instance validation (go-xslt keeps it in a
 * per-call shallow copy of <code>Schema</code>: <code>ids</code>,
 * <code>typeCache</code>, <code>childModels</code>, <code>unassessed</code>,
 * <code>unparsed</code> and the node annotation maps). The {@link XsdSchema}
 * itself is never changed by a validation. Nodes and components compare by
 * identity, so the maps are identity based like go-xslt's pointer maps.
 *
 * @author Philip Helger
 */
@NotThreadSafe
final class XsdValidationRun
{
  /**
   * How deep the validation walk follows nested instance elements on the
   * calling thread. Every level costs six Java frames: about 2.3 kilobytes
   * interpreted, more than 5 while the JIT has only compiled the walk with
   * profiling, so 50 levels fit a 512 KB stack with a margin. go-xslt relies
   * on its growable stack here, so a deeper document is validated on a thread
   * with a big stack
   * ({@link #MAX_DEPTH_BIG_STACK}, see
   * {@link XsdInstanceValidator#validateRoot}); a deeper one still ends in
   * {@link XsdUnsupportedException}, never in a stack overflow.
   */
  static final int MAX_DEPTH = 50;

  /** The depth bound on a thread with a big stack (the parser's own limit is 10,000). */
  static final int MAX_DEPTH_BIG_STACK = 20_000;

  /** How far {@link #noteIDValues} follows a union that contains itself. */
  private static final int MAX_ID_UNION_DEPTH = 64;

  /**
   * The static, per-complex-type part of the child validation (go-xslt
   * <code>childModel</code>): what would otherwise be recomputed for every
   * element of the instance.
   */
  @NotThreadSafe
  static final class ChildModel
  {
    final XsdParticle m_aParticle;
    final XsdOpenContent m_aOpenContent;
    /** The type's effective assertions (1.1). */
    ICommonsList <XsdAssertion> m_aAsserts = new CommonsArrayList <> ();
    final ICommonsMap <XsdName, XsdElementDecl> m_aDecls = new CommonsLinkedHashMap <> ();
    /**
     * The names whose declaration in {@link #m_aDecls} need not be the one
     * governing a child ({@link XsdDeclAttribution}); <code>null</code> for
     * nearly every model, where the lookup by name is the answer.
     */
    ICommonsSet <XsdName> m_aSplit;
    /** The automaton of the model, built when the children of one must be followed. */
    XsdExplain.Nfa m_aNfa;
    boolean m_bNfaTried;
    /**
     * Whether the model has a wildcard particle as well as element particles,
     * which may compete (see {@link XsdExplain#hasValidationPath}).
     */
    boolean m_bElementsAndWildcards;
    /** The exact automaton of the model for the validation-path, built on first use. */
    XsdExplain.Nfa m_aPathNfa;
    boolean m_bPathNfaTried;
    final ICommonsMap <XsdName, ICommonsList <String>> m_aFixedsByName = new CommonsHashMap <> ();
    final ICommonsList <XsdWildcard> m_aSkipWc = new CommonsArrayList <> ();
    final ICommonsList <XsdWildcard> m_aLaxWc = new CommonsArrayList <> ();
    final ICommonsList <XsdWildcard> m_aStrictWc = new CommonsArrayList <> ();

    /**
     * Create a child model with empty declaration, fixed value and wildcard
     * tables, which the caller fills.
     *
     * @param aParticle
     *        The effective content model; <code>null</code> for empty content.
     * @param aOpenContent
     *        The effective open content; <code>null</code> for none.
     */
    ChildModel (@Nullable final XsdParticle aParticle, @Nullable final XsdOpenContent aOpenContent)
    {
      m_aParticle = aParticle;
      m_aOpenContent = aOpenContent;
    }

    /** Put a wildcard into the list of its processContents. */
    void addWildcard (@NonNull final XsdWildcard aWildcard)
    {
      switch (aWildcard.m_sProcess)
      {
        case XsdWildcard.PROCESS_SKIP:
          m_aSkipWc.add (aWildcard);
          break;
        case XsdWildcard.PROCESS_LAX:
          m_aLaxWc.add (aWildcard);
          break;
        default:
          m_aStrictWc.add (aWildcard);
          break;
      }
    }
  }

  /** The element and the node an ID value is bound to (go-xslt <code>idBinding</code>). */
  @Immutable
  private record IdBinding (IXdmNode el, IXdmNode src)
  {}

  /** An attribute a value constraint supplied (go-xslt <code>defaultAttr</code>). */
  @Immutable
  record DefaultAttr (@NonNull XsdName name, @NonNull String value, @Nullable IXsdType type)
  {}

  /** The key/unique table of one scope element (see {@link #recordKeyTable}). */
  @Immutable
  record RecordedTable (@NonNull IXdmNode host, XsdIdentityValidator.@NonNull KeyTable table)
  {}

  /**
   * The content a value constraint supplied to an element without character
   * or element children (cvc-elt.5.1), and the simple type it was validated
   * against.
   */
  @Immutable
  record DefaultContent (@NonNull String value, @NonNull XsdSimpleType type)
  {}

  private final XsdSchema m_aSchema;
  private final IXdmNode m_aDocument;

  private final ICommonsMap <XsdComplexType, ChildModel> m_aChildModels = new CommonsHashMap <> ();
  private final ICommonsMap <String, IdBinding> m_aBound = new CommonsHashMap <> ();
  private final ICommonsList <String> m_aRefs = new CommonsArrayList <> ();
  private final ICommonsMap <IXdmNode, IXsdType> m_aTypeCache = new CommonsHashMap <> ();
  private final ICommonsSet <IXdmNode> m_aUnassessed = new CommonsHashSet <> ();
  /*
   * The parent asked for last by elementDeclOf, its child elements and the
   * declarations attributed to them (null slots: by name).
   */
  private IXdmNode m_aPosParent;
  private ICommonsList <IXdmNode> m_aPosKids;
  private XsdElementDecl [] m_aPosDecls;

  /*
   * The node tables handed up to a keyref (XSD 1.1 section 3.11.5): the
   * number of open elements with a keyref per referenced constraint name, and
   * the key/unique tables built below them per name, in the order their scope
   * elements were entered. A list is dropped when the last keyref referring to
   * it closes; nothing is recorded for a name no open keyref refers to.
   */
  private final ICommonsMap <XsdName, int []> m_aOpenRefers = new CommonsHashMap <> ();
  private final ICommonsMap <XsdName, ICommonsList <RecordedTable>> m_aRecordedTables = new CommonsHashMap <> ();

  private XsdErrorCollector m_aCollector;
  private boolean m_bElementScope;
  private boolean m_bLenientEntities;
  private int m_nDepth;
  private int m_nMaxDepth = MAX_DEPTH;

  /*
   * The node annotation maps of phase V6 (ValidateNode annotates a caller's
   * tree). null while nothing records them, which is the case on the string
   * Validate path.
   */
  private ICommonsMap <IXdmNode, IXsdType> m_aNodeTypes;
  private ICommonsMap <IXdmNode, XsdElementDecl> m_aNodeDecls;
  private ICommonsSet <IXdmNode> m_aNodeNilled;
  private ICommonsMap <IXdmNode, ICommonsList <DefaultAttr>> m_aNodeDefaults;
  private ICommonsMap <IXdmNode, DefaultContent> m_aNodeDefaultContent;
  /*
   * The types simple-typed nodes validated against, for the typed view of XSD
   * 1.1 assertions. null unless the schema has assertions.
   */
  private ICommonsMap <IXdmNode, XsdSimpleType> m_aAssertTypes;
  /*
   * The number of open elements whose complex type has assertions. While it is
   * zero, nothing recorded in m_aAssertTypes can be read again.
   */
  private int m_nOpenAssertedElements;
  private XsdBridge m_aAssertBridge;
  /*
   * The schema types of the assertion trees of this run by pair of types, so
   * that all nodes with the same pair share one immutable annotation instead
   * of deriving it again per node.
   */
  private ICommonsMap <XsdBridge.TypeKey, XdmSchemaType> m_aAssertSchemaTypes;
  /*
   * The schema normalised values of the elements with simple content whose
   * value constraint supplied it (cvc-elt 5.1), for $value and the assertion
   * tree. Recorded only while an element with assertions is open, emptied with
   * m_aAssertTypes, created on first use.
   */
  private ICommonsMap <IXdmNode, String> m_aSuppliedText;

  /**
   * Create a run without an instance document, so no unparsed entity is
   * known.
   *
   * @param aSchema
   *        The schema validated against.
   */
  XsdValidationRun (@NonNull final XsdSchema aSchema)
  {
    this (aSchema, null);
  }

  /**
   * @param aSchema
   *        The schema validated against.
   * @param aDocument
   *        The document node of the instance (for its unparsed entities);
   *        may be <code>null</code>.
   */
  XsdValidationRun (@NonNull final XsdSchema aSchema, @Nullable final IXdmNode aDocument)
  {
    m_aSchema = aSchema;
    m_aDocument = aDocument;
    if (aSchema.isXsd11 () && aSchema.m_bHasAsserts)
    {
      // Recorded only where an assertion tree can ever read them. The default
      // attributes are part of the element an assertion sees, on every path
      m_aAssertTypes = new CommonsHashMap <> ();
      m_aNodeDefaults = new CommonsHashMap <> ();
    }
  }

  /**
   * Collect all errors instead of stopping at the first one (go-xslt
   * <code>Schema.coll</code>, set on the string <code>Validate</code> path
   * only; the in-place path of the bridge keeps its first-error behaviour).
   *
   * @param aCollector
   *        The collector. May not be <code>null</code>.
   */
  void setCollector (@NonNull final XsdErrorCollector aCollector)
  {
    m_aCollector = aCollector;
  }

  /** @return The collector; <code>null</code> when the first error ends the validation. */
  @Nullable
  XsdErrorCollector getCollector ()
  {
    return m_aCollector;
  }

  /** @return <code>true</code> if all errors are collected. */
  boolean isCollecting ()
  {
    return m_aCollector != null;
  }

  /** @return The number of errors collected so far (go-xslt <code>collected</code>); 0 when not collecting. */
  int collected ()
  {
    return m_aCollector == null ? 0 : m_aCollector.size ();
  }

  /**
   * Withdraw the errors recorded after a {@link #collected()} reading (go-xslt
   * <code>uncollect</code>; see the skip-wildcard excuse of the children
   * check).
   *
   * @param nCollected
   *        The reading.
   */
  void uncollect (final int nCollected)
  {
    if (m_aCollector != null)
      m_aCollector.truncate (nCollected);
  }

  /**
   * Open an element with a keyref: from now on the tables of the constraint it
   * refers to are recorded by {@link #recordKeyTable} until the matching
   * {@link #closeKeyrefHost}.
   *
   * @param aRefer
   *        The name of the referenced key or unique constraint.
   * @return The number of tables recorded for the name so far: the tables of
   *         the subtree of the element are those recorded from this index on.
   */
  int openKeyrefHost (@NonNull final XsdName aRefer)
  {
    m_aOpenRefers.computeIfAbsent (aRefer, k -> new int [1])[0]++;
    final ICommonsList <RecordedTable> aTables = m_aRecordedTables.get (aRefer);
    return aTables == null ? 0 : aTables.size ();
  }

  /**
   * Close an element with a keyref opened by {@link #openKeyrefHost}; with the
   * last one referring to the name, its recorded tables are dropped.
   *
   * @param aRefer
   *        The name of the referenced key or unique constraint.
   */
  void closeKeyrefHost (@NonNull final XsdName aRefer)
  {
    final int [] aCount = m_aOpenRefers.get (aRefer);
    if (aCount != null && --aCount[0] <= 0)
    {
      m_aOpenRefers.remove (aRefer);
      m_aRecordedTables.remove (aRefer);
    }
  }

  /**
   * Record the key/unique table of a scope element if an open keyref refers
   * to its constraint (see {@link #openKeyrefHost}).
   *
   * @param aName
   *        The name of the key or unique constraint.
   * @param aHost
   *        The scope element.
   * @param aTable
   *        Its table.
   */
  void recordKeyTable (@NonNull final XsdName aName,
                       @NonNull final IXdmNode aHost,
                       final XsdIdentityValidator.@NonNull KeyTable aTable)
  {
    if (m_aOpenRefers.containsKey (aName))
      m_aRecordedTables.computeIfAbsent (aName, k -> new CommonsArrayList <> ()).add (new RecordedTable (aHost, aTable));
  }

  /**
   * @param aName
   *        The name of the key or unique constraint.
   * @param nFrom
   *        The index {@link #openKeyrefHost} returned.
   * @return The tables recorded for the name from the index on, in the order
   *         their scope elements were entered. Never <code>null</code>.
   */
  @NonNull
  ICommonsList <RecordedTable> getRecordedKeyTables (@NonNull final XsdName aName, final int nFrom)
  {
    final ICommonsList <RecordedTable> aTables = m_aRecordedTables.get (aName);
    if (aTables == null || nFrom >= aTables.size ())
      return new CommonsArrayList <> ();
    return new CommonsArrayList <> (aTables.subList (nFrom, aTables.size ()));
  }

  /** @return The schema validated against. */
  @NonNull
  XsdSchema getSchema ()
  {
    return m_aSchema;
  }

  /** @return <code>true</code> if the schema is validated as XSD 1.1. */
  boolean isXsd11 ()
  {
    return m_aSchema.isXsd11 ();
  }

  /**
   * go-xslt <code>idTable.elementScope</code>: suppress the cvc-id.2
   * uniqueness conflict (ID/IDREF are document-level constraints).
   *
   * @param bElementScope
   *        <code>true</code> if the validation root is an element.
   */
  void setElementScope (final boolean bElementScope)
  {
    m_bElementScope = bElementScope;
  }

  /**
   * go-xslt <code>lenientEntities</code>: drop the XSD 1.1 rule that an
   * ENTITY value must name an unparsed entity.
   *
   * @param bLenientEntities
   *        <code>true</code> to drop it.
   */
  void setLenientEntities (final boolean bLenientEntities)
  {
    m_bLenientEntities = bLenientEntities;
  }

  /** Enable recording of the type annotations of validated nodes. */
  void enableNodeTypes ()
  {
    if (m_aNodeTypes == null)
      m_aNodeTypes = new CommonsHashMap <> ();
  }

  /** Enable recording of the element declarations validated elements were assessed against. */
  void enableNodeDeclarations ()
  {
    if (m_aNodeDecls == null)
      m_aNodeDecls = new CommonsHashMap <> ();
  }

  /** Enable recording of the [nilled] property of validated elements. */
  void enableNodeNilled ()
  {
    if (m_aNodeNilled == null)
      m_aNodeNilled = new CommonsHashSet <> ();
  }

  /**
   * Enable recording of the attributes and the element content value
   * constraints supplied.
   */
  void enableNodeDefaults ()
  {
    if (m_aNodeDefaults == null)
      m_aNodeDefaults = new CommonsHashMap <> ();
    if (m_aNodeDefaultContent == null)
      m_aNodeDefaultContent = new CommonsHashMap <> ();
  }

  /** @return The recorded element declarations; <code>null</code> if not enabled. */
  @Nullable
  ICommonsMap <IXdmNode, XsdElementDecl> getNodeDeclarations ()
  {
    return m_aNodeDecls;
  }

  /** @return The recorded type annotations; <code>null</code> if not enabled. */
  @Nullable
  ICommonsMap <IXdmNode, IXsdType> getNodeTypes ()
  {
    return m_aNodeTypes;
  }

  /** @return The recorded nilled elements; <code>null</code> if not enabled. */
  @Nullable
  ICommonsSet <IXdmNode> getNodeNilled ()
  {
    return m_aNodeNilled;
  }

  /** @return The recorded supplied attributes; <code>null</code> if not enabled. */
  @Nullable
  ICommonsMap <IXdmNode, ICommonsList <DefaultAttr>> getNodeDefaults ()
  {
    return m_aNodeDefaults;
  }

  /**
   * @return The recorded supplied element content; <code>null</code> if not
   *         enabled.
   */
  @Nullable
  ICommonsMap <IXdmNode, DefaultContent> getNodeDefaultContent ()
  {
    return m_aNodeDefaultContent;
  }

  /**
   * @param nMaxDepth
   *        The number of nested instance elements the walk may follow on the
   *        thread it runs on.
   */
  void setMaxDepth (final int nMaxDepth)
  {
    m_nMaxDepth = nMaxDepth;
  }

  /**
   * Enter one more level of nested instance elements.
   *
   * @throws XsdUnsupportedException
   *         beyond the maximum depth
   */
  void enterElement ()
  {
    if (++m_nDepth > m_nMaxDepth)
      throw new XsdUnsupportedException ("instance elements nested deeper than " + m_nMaxDepth + " levels");
  }

  /** Leave a level entered with {@link #enterElement()}. */
  void leaveElement ()
  {
    m_nDepth--;
  }

  /**
   * Record the element declaration an element is assessed against. Does
   * nothing unless declarations are recorded (see
   * {@link #enableNodeDeclarations()}).
   *
   * @param aElement
   *        The element.
   * @param aDecl
   *        Its declaration.
   */
  void noteNodeDeclaration (@NonNull final IXdmNode aElement, @NonNull final XsdElementDecl aDecl)
  {
    if (m_aNodeDecls != null)
      m_aNodeDecls.put (aElement, aDecl);
  }

  /**
   * go-xslt <code>noteNodeType</code>: record the type a node was assessed
   * with, for the write-back of an in-place validation. Does nothing unless
   * node types are recorded (see {@link #enableNodeTypes()}), or if the node
   * or the type is <code>null</code>.
   *
   * @param aNode
   *        The element or attribute.
   * @param aType
   *        Its type.
   */
  void noteNodeType (@Nullable final IXdmNode aNode, @Nullable final IXsdType aType)
  {
    if (m_aNodeTypes == null || aNode == null || aType == null)
      return;
    m_aNodeTypes.put (aNode, aType);
  }

  /**
   * go-xslt <code>noteNodeNilled</code>: record that an element is nilled.
   * Does nothing unless nilled elements are recorded (see
   * {@link #enableNodeNilled()}), or if the node is <code>null</code>.
   *
   * @param aNode
   *        The element.
   */
  void noteNodeNilled (@Nullable final IXdmNode aNode)
  {
    if (m_aNodeNilled == null || aNode == null)
      return;
    m_aNodeNilled.add (aNode);
  }

  /**
   * go-xslt <code>noteDefaultAttr</code>: record an attribute that a default
   * or fixed value constraint supplies on an element that omits it, for the
   * write-back of an in-place validation and for the assertion tree. Does
   * nothing unless defaults are recorded (see {@link #enableNodeDefaults()};
   * a 1.1 schema with assertions records them from the start), or if the
   * element is <code>null</code>.
   *
   * @param aElement
   *        The element.
   * @param aName
   *        The attribute name.
   * @param sValue
   *        The supplied value.
   * @param aType
   *        The attribute's simple type; may be <code>null</code>.
   */
  void noteDefaultAttr (@Nullable final IXdmNode aElement,
                        @NonNull final XsdName aName,
                        @NonNull final String sValue,
                        @Nullable final IXsdType aType)
  {
    if (m_aNodeDefaults == null || aElement == null)
      return;
    m_aNodeDefaults.computeIfAbsent (aElement, k -> new CommonsArrayList <> ())
                   .add (new DefaultAttr (aName, sValue, aType));
  }

  /**
   * Record the content that a default or fixed value constraint supplies to an
   * element without character or element children, for the write-back of an
   * in-place validation. Does nothing unless recorded (see
   * {@link #enableNodeDefaults()}).
   *
   * @param aElement
   *        The element.
   * @param sValue
   *        The value constraint's lexical form.
   * @param aType
   *        The simple type the value was validated against.
   */
  void noteDefaultContent (@NonNull final IXdmNode aElement, @NonNull final String sValue, @NonNull final XsdSimpleType aType)
  {
    if (m_aNodeDefaultContent == null)
      return;
    m_aNodeDefaultContent.put (aElement, new DefaultContent (sValue, aType));
  }

  /**
   * @return <code>true</code> if the types of simple-typed nodes are recorded
   *         for XSD 1.1 assertions (see {@link #annotateAssertType}), which is
   *         the case only for an XSD 1.1 schema with assertions.
   */
  boolean isAssertTypesRecorded ()
  {
    return m_aAssertTypes != null;
  }

  /**
   * Note that the validation of an element whose complex type has assertions
   * starts. Its assertions read the types recorded for its subtree, so they
   * are kept until {@link #leaveComplexElement} was called for it.
   */
  void enterAssertedElement ()
  {
    m_nOpenAssertedElements++;
  }

  /**
   * Note that the validation of an element against a complex type ended (go-xslt
   * <code>validateComplex</code>, <code>assertOpen</code>). The recorded types
   * of simple-typed nodes are read only by the assertions of an open element
   * (for its subtree, after its content was validated), so while no element
   * with assertions is open, nothing recorded so far can be read again and the
   * record is emptied. It then stays at the size of the largest asserted
   * subtree instead of growing by one entry per simple-typed node of the
   * instance.
   *
   * @param bAsserted
   *        <code>true</code> if {@link #enterAssertedElement} was called for
   *        the element.
   */
  void leaveComplexElement (final boolean bAsserted)
  {
    if (bAsserted)
      m_nOpenAssertedElements--;
    // Fast path: nothing to empty while an asserted element is open, or when
    // nothing was recorded since the last emptying
    if (m_nOpenAssertedElements == 0)
    {
      if (m_aAssertTypes != null && m_aAssertTypes.isNotEmpty ())
        m_aAssertTypes.clear ();
      if (m_aSuppliedText != null && m_aSuppliedText.isNotEmpty ())
        m_aSuppliedText.clear ();
    }
  }

  /**
   * go-xslt <code>noteSuppliedText</code>: records that the value constraint of
   * a declaration supplied the simple content of an element, for the
   * assertions of the elements open around it and its own (XSD 1.1 3.13.4.1:
   * <code>$value</code> is the [schema actual value], and the assertion tree
   * holds the value as a text node, XDM 6.2.4).
   *
   * @param aDecl
   *        The declaration of the element; may be <code>null</code>.
   * @param aElement
   *        The element, whose simple content was just validated.
   */
  void noteSuppliedText (@Nullable final XsdElementDecl aDecl, @NonNull final IXdmNode aElement)
  {
    // Fast path: nothing is recorded while no element with assertions is open,
    // and few declarations have a value constraint
    if (m_nOpenAssertedElements == 0 || aDecl == null || !(aDecl.m_bHasFixed || aDecl.m_bHasDefault))
      return;
    if (XsdInstanceValidator.hasValueConstraintContent (aElement))
      return;
    if (m_aSuppliedText == null)
      m_aSuppliedText = new CommonsHashMap <> ();
    m_aSuppliedText.put (aElement, XsdInstanceValidator.constraintText (this, aDecl, aElement));
  }

  /**
   * @param aElement
   *        The element.
   * @return The value recorded by {@link #noteSuppliedText} for the element,
   *         or <code>null</code> if its value constraint supplied none.
   */
  @Nullable
  String getSuppliedText (@NonNull final IXdmNode aElement)
  {
    return m_aSuppliedText == null ? null : m_aSuppliedText.get (aElement);
  }

  /**
   * go-xslt <code>annotateAssertType</code>: records the type a simple-typed
   * node validated against for the typed view of later XSD 1.1 assertion
   * evaluations. Unions are resolved when the assertion tree is built.
   * Nothing is recorded while no element with assertions is open: the
   * assertion trees read only the types of the subtree of an open asserted
   * element, all recorded after {@link #enterAssertedElement} for it.
   *
   * @param aNode
   *        The element or attribute.
   * @param aType
   *        The type its content validated against.
   */
  void annotateAssertType (@Nullable final IXdmNode aNode, @Nullable final XsdSimpleType aType)
  {
    // Fast path: while no element with assertions is open, nothing recorded
    // now would ever be read (see leaveComplexElement)
    if (m_aAssertTypes == null ||
        m_nOpenAssertedElements == 0 ||
        aNode == null ||
        aType == null ||
        aType == XsdSimpleType.ABSENT)
      return;
    m_aAssertTypes.put (aNode, aType);
  }

  /**
   * @param aNode
   *        The element or attribute.
   * @return The type recorded by {@link #annotateAssertType}, or
   *         <code>null</code>.
   */
  @Nullable
  XsdSimpleType getAssertType (@NonNull final IXdmNode aNode)
  {
    return m_aAssertTypes == null ? null : m_aAssertTypes.get (aNode);
  }

  /**
   * The schema type a node of an assertion tree is annotated with: the type
   * its value validated against and, for a union, the member that accepted the
   * value. The union member is resolved for every call, as it depends on the
   * value; the schema type of a pair of types is created once per run and then
   * shared, as <code>XdmSchemaType</code> is immutable and derived from the two
   * types only.
   *
   * @param aType
   *        The type.
   * @param sValue
   *        The value.
   * @param aAt
   *        The node, for QName resolution.
   * @return The schema type.
   */
  @NonNull
  XdmSchemaType getAssertSchemaType (@NonNull final XsdSimpleType aType,
                                     @NonNull final String sValue,
                                     @NonNull final IXdmNode aAt)
  {
    if (m_aAssertBridge == null)
    {
      m_aAssertBridge = new XsdBridge (m_aSchema);
      m_aAssertSchemaTypes = new CommonsHashMap <> ();
    }
    XsdSimpleType aValueType = aType;
    if (aType.m_eVariety == EXsdVariety.UNION)
    {
      final XsdSimpleType aMember = XsdTypeDefinition.acceptingMember (aType, sValue, aAt, m_aSchema.m_eVersion);
      if (aMember != null)
        aValueType = aMember;
    }
    final XsdBridge aBridge = m_aAssertBridge;
    return m_aAssertSchemaTypes.computeIfAbsent (new XsdBridge.TypeKey (aType, aValueType),
                                                 k -> XdmSchemaType.of (aBridge.definitionOf (k.type ()),
                                                                        aBridge.definitionOf (k.valueType ())));
  }

  /**
   * go-xslt <code>markUnassessed</code>: a subtree absorbed by a skip wildcard
   * (identity constraints must not select into it; 1.1 only).
   *
   * @param aElement
   *        The root of the subtree.
   */
  void markUnassessed (@NonNull final IXdmNode aElement)
  {
    if (isXsd11 ())
      m_aUnassessed.add (aElement);
  }

  /**
   * go-xslt <code>idTable.bindID</code>: record that an element carries an ID
   * with the given value, sourced from a node (the attribute node, or the
   * element itself for content IDs). The same source repeating a value is
   * never a conflict. Beyond that, 1.1 tolerates two bindings of one value on
   * the same element; 1.0 keeps strict document-wide uniqueness.
   */
  private void _bindID (@NonNull final String sValue, @NonNull final IXdmNode aElement, @NonNull final IXdmNode aSource)
  {
    final IdBinding aPrev = m_aBound.get (sValue);
    if (aPrev != null && aPrev.src () != aSource && !m_bElementScope)
      if (!isXsd11 () || aPrev.el () != aElement)
        throw XsdCompiler.invalid ("cvc-id.2", "duplicate ID value " + XsdLexHelper.quote (sValue));
    m_aBound.put (sValue, new IdBinding (aElement, aSource));
  }

  /**
   * go-xslt <code>idTable.check</code>: resolve the collected IDREF values
   * against the bound IDs.
   *
   * @throws XsdInvalidException
   *         if an IDREF has no ID
   */
  void checkIDRefs ()
  {
    for (final String sRef : m_aRefs)
      if (!m_aBound.containsKey (sRef))
        throw XsdCompiler.invalid ("cvc-id.1", "IDREF " + XsdLexHelper.quote (sRef) + " does not match any ID");
  }

  /**
   * @param sName
   *        An xs:ENTITY value.
   * @return <code>true</code> if the instance document declares an unparsed
   *         entity of that name; always <code>false</code> without a document.
   */
  private boolean _isUnparsedEntity (@NonNull final String sName)
  {
    return m_aDocument != null && m_aDocument.getUnparsedEntity (sName) != null;
  }

  /**
   * Recursive worker of {@link #noteIDValues}. For an atomic type whose
   * primitive is xs:ID the collapsed value is bound to <code>aBind</code>
   * (nothing happens without one), for xs:IDREF it is recorded for
   * {@link #checkIDRefs()}, and for xs:ENTITY in 1.1 (unless lenient) it must
   * name an unparsed entity of the instance document. Other atomic types are
   * ignored without touching the value. A list is handled per item token with
   * its item type; a union by the first member type the value validates
   * against (without namespace context), if any.
   *
   * @param aType
   *        The type; <code>null</code> is ignored.
   * @param sValue
   *        The value.
   * @param aBind
   *        The element an ID binds to; may be <code>null</code>.
   * @param aSource
   *        The node the value sits on.
   * @param nDepth
   *        The nesting depth; beyond {@link #MAX_ID_UNION_DEPTH} nothing more
   *        is recorded.
   * @throws XsdInvalidException
   *         with cvc-id.2 for a duplicate ID (see {@link #_bindID}), or
   *         cvc-datatype-valid for an xs:ENTITY value that names no unparsed
   *         entity
   */
  private void _noteIDValues (@Nullable final XsdSimpleType aType,
                              @NonNull final String sValue,
                              @Nullable final IXdmNode aBind,
                              @NonNull final IXdmNode aSource,
                              final int nDepth)
  {
    if (aType == null || nDepth > MAX_ID_UNION_DEPTH)
      return;
    switch (aType.m_eVariety)
    {
      case ATOMIC:
      {
        final EAtomicType ePrim = aType.getCachedPrim ();
        if (ePrim != EAtomicType.ID && ePrim != EAtomicType.IDREF && ePrim != EAtomicType.ENTITY)
          return; // (and spare collapsing a value that may be megabytes long)
        final String sV = XsdWhiteSpace.apply (XsdWhiteSpace.COLLAPSE, sValue);
        if (ePrim == EAtomicType.ID)
        {
          if (aBind != null) // root-content ID: nothing to bind to
            _bindID (sV, aBind, aSource);
        }
        else
          if (ePrim == EAtomicType.IDREF)
            m_aRefs.add (sV);
          else
          {
            // ENTITY: 1.1 enforces that the value names an unparsed entity
            // declared in the instance's DTD
            if (isXsd11 () && !m_bLenientEntities && !_isUnparsedEntity (sV))
              throw XsdCompiler.invalid ("cvc-datatype-valid",
                                         XsdLexHelper.quote (sV) + " does not name an unparsed entity");
          }
        return;
      }
      case LIST:
      {
        if (aType.m_aItem == null)
          return;
        // Recurse per item token: the item type may itself be a union whose
        // members carry ID/IDREF
        for (final String sToken : XsdLexHelper.xmlFields (sValue))
          _noteIDValues (aType.m_aItem, sToken, aBind, aSource, nDepth + 1);
        return;
      }
      default:
      {
        // The value belongs to the first member type it validates against;
        // only that member decides whether it is an ID or an IDREF
        for (final XsdSimpleType aMember : aType.m_aMembers)
        {
          // Fast path: a member whose primitive refuses the lexical is skipped
          // without an exception
          if (XsdSimpleTypeValidator.isLexicallyRefused (aMember, sValue, m_aSchema.m_eVersion))
            continue;
          boolean bValid = true;
          try
          {
            XsdSimpleTypeValidator.validate (aMember, sValue, m_aSchema.m_eVersion);
          }
          catch (final XsdInvalidException ex)
          {
            bValid = false;
          }
          if (bValid)
          {
            _noteIDValues (aMember, sValue, aBind, aSource, nDepth + 1);
            return;
          }
        }
      }
    }
  }

  /**
   * go-xslt <code>noteIDValues</code>: record the ID / IDREF values a
   * validated simple value carries, so the document-level ID/IDREF binding can
   * be checked once the whole instance has been assessed.
   *
   * @param aType
   *        The type the value validated against.
   * @param sValue
   *        The raw value.
   * @param aBind
   *        The element an ID binds to: the element carrying the attribute, or
   *        for an ID in element content that element's parent (so several ID
   *        children of one element may share a value); <code>null</code> for
   *        none.
   * @param aSource
   *        The node the value sits on.
   * @throws XsdInvalidException
   *         on a duplicate ID or an ENTITY that is not declared
   */
  void noteIDValues (@Nullable final XsdSimpleType aType,
                     @NonNull final String sValue,
                     @Nullable final IXdmNode aBind,
                     @NonNull final IXdmNode aSource)
  {
    // Fast path: the cache tells that a value of the type carries no ID,
    // IDREF or ENTITY, which is the answer for nearly every value
    if (aType == null || (aType.m_aValidationCache != null && !aType.m_aValidationCache.idLike ()))
      return;
    _noteIDValues (aType, sValue, aBind, aSource, 0);
  }

  /**
   * Collect the fixed values per element name and the wildcards by
   * processContents of a content model (go-xslt
   * <code>collectFixedsByName</code> and <code>collectWildcards</code>),
   * iteratively; a group reached through several references is visited once.
   */
  private static void _collectModel (@NonNull final ChildModel aModel)
  {
    if (aModel.m_aParticle == null)
      return;
    final ICommonsSet <XsdModelGroup> aSeen = new CommonsHashSet <> ();
    final ICommonsList <XsdParticle> aStack = new CommonsArrayList <> ();
    aStack.add (aModel.m_aParticle);
    while (aStack.isNotEmpty ())
    {
      final XsdParticle aParticle = aStack.removeLast ();
      if (aParticle.m_aTerm instanceof final XsdElementDecl aDecl)
      {
        if (aDecl.m_bHasFixed)
          aModel.m_aFixedsByName.computeIfAbsent (aDecl.m_aName, k -> new CommonsArrayList <> ()).add (aDecl.m_sFixed);
      }
      else
        if (aParticle.m_aTerm instanceof final XsdWildcard aWC)
        {
          aModel.addWildcard (aWC);
          aModel.m_bElementsAndWildcards = true;
        }
        else
          if (aParticle.m_aTerm instanceof final XsdModelGroup aMG && aSeen.add (aMG))
            for (int i = aMG.m_aParticles.size () - 1; i >= 0; i--)
              aStack.add (aMG.m_aParticles.get (i));
    }
  }

  /**
   * go-xslt <code>childModelOf</code>.
   *
   * @param aType
   *        The complex type.
   * @return Its child model; cached per run.
   */
  @NonNull
  ChildModel childModelOf (@NonNull final XsdComplexType aType)
  {
    final ChildModel aCached = m_aChildModels.get (aType);
    if (aCached != null)
      return aCached;
    final ChildModel ret = new ChildModel (m_aSchema.effectiveParticle (aType),
                                           m_aSchema.effectiveOpenContent (aType));
    XsdSchema.contentDecls (ret.m_aParticle, ret.m_aDecls);
    if (ret.m_aDecls.isNotEmpty ())
      ret.m_aSplit = XsdDeclAttribution.splitNames (m_aSchema, ret.m_aParticle, ret.m_aDecls);
    _collectModel (ret);
    ret.m_bElementsAndWildcards = ret.m_bElementsAndWildcards && ret.m_aDecls.isNotEmpty ();
    // Children admitted by the open-content wildcard are assessed per its
    // processContents, exactly like model wildcards
    if (ret.m_aOpenContent != null && ret.m_aOpenContent.m_aWildcard != null)
      ret.addWildcard (ret.m_aOpenContent.m_aWildcard);
    if (isXsd11 () && m_aSchema.m_bHasAsserts)
      ret.m_aAsserts = XsdAssertions.effectiveAsserts (aType);
    m_aChildModels.put (aType, ret);
    return ret;
  }

  /**
   * go-xslt <code>elementTypeOf</code>: resolve the type governing an element
   * node, walking the ancestor chain down from the document element
   * (iteratively; the result is cached per node): the type of its declaration,
   * unless xsi:type names another one or, in XSD 1.1, a type alternative
   * selects one.
   *
   * @param aElement
   *        The element.
   * @return The type, or <code>null</code> if none can be determined.
   */
  @Nullable
  IXsdType elementTypeOf (@NonNull final IXdmNode aElement)
  {
    // One lookup for the common case of a resolved type; a cached null (no
    // type could be determined) needs the second
    final IXsdType aCached = m_aTypeCache.get (aElement);
    if (aCached != null || m_aTypeCache.containsKey (aElement))
      return aCached;
    // The uncached ancestors up to the first cached one, innermost first
    final ICommonsList <IXdmNode> aChain = new CommonsArrayList <> ();
    IXdmNode aCur = aElement;
    while (aCur != null && aCur.isElement () && !m_aTypeCache.containsKey (aCur))
    {
      aChain.add (aCur);
      aCur = aCur.getParent ();
    }
    for (int i = aChain.size () - 1; i >= 0; i--)
    {
      final IXdmNode aEl = aChain.get (i);
      final XsdName aName = XsdInstanceValidator.nameOf (aEl);
      XsdElementDecl aDecl = null;
      final IXdmNode aParent = aEl.getParent ();
      if (aParent != null && aParent.isElement () && m_aTypeCache.get (aParent) instanceof final XsdComplexType aPT)
        aDecl = childModelOf (aPT).m_aDecls.get (aName);
      if (aDecl == null)
      {
        // The document element, a substitution-group member, or a child
        // admitted by a lax wildcard (whose own global declaration governs,
        // as in validateChildren) - and the same fallback keeps the walk
        // going when an ancestor is itself unresolvable
        aDecl = m_aSchema.m_aElements.get (aName);
      }
      IXsdType aType = aDecl == null ? null : aDecl.m_aType;
      // An xsi:type on the instance overrides the declared type
      final String sXsiType = XsdNodes.attrNS (aEl, XsdConstants.NS_XSI, "type");
      if (sXsiType != null)
        try
        {
          aType = XsdInstanceValidator.resolveInstanceType (this, aEl, sXsiType);
        }
        catch (final XsdInvalidException ex)
        {
          // keeps the declared type
        }
      else
        if (aDecl != null && isXsd11 () && aDecl.m_aAlternatives.isNotEmpty ())
        {
          // Otherwise the type a type alternative selects governs it (XSD 1.1
          // section 3.3.4.1, the selected type definition), and so the types
          // below it
          try
          {
            final IXsdType aAlternative = XsdAssertions.selectAlternativeType (this, aDecl, aEl);
            if (aAlternative != null)
              aType = aAlternative;
          }
          catch (final XsdInvalidException | XsdUnsupportedException ex)
          {
            // keeps the declared type; the validation of the element reports it
          }
        }
      m_aTypeCache.put (aEl, aType);
    }
    return m_aTypeCache.get (aElement);
  }

  /**
   * go-xslt <code>matchedDecls</code>: the declaration attributed to a child
   * of a parent by the particle it matched ({@link XsdDeclAttribution}). The
   * last parent's attribution is kept for its other children.
   *
   * @return The declaration, or <code>null</code> if its particle cannot be
   *         told.
   */
  @Nullable
  XsdElementDecl matchedDecl (@NonNull final IXdmNode aParent,
                                       @NonNull final ChildModel aModel,
                                       @NonNull final IXdmNode aElement)
  {
    if (m_aPosParent != aParent)
    {
      final ICommonsList <IXdmNode> aKids = new CommonsArrayList <> ();
      final int nCount = aParent.getChildCount ();
      for (int i = 0; i < nCount; i++)
      {
        final IXdmNode aKid = aParent.getChildAtIndex (i);
        if (aKid.isElement ())
          aKids.add (aKid);
      }
      final XsdElementDecl [] aDecls = new XsdElementDecl [aKids.size ()];
      XsdDeclAttribution.attributeDecls (m_aSchema, aModel, aKids, aDecls);
      m_aPosParent = aParent;
      m_aPosKids = aKids;
      m_aPosDecls = aDecls;
    }
    for (int i = 0; i < m_aPosKids.size (); i++)
      if (m_aPosKids.get (i) == aElement)
        return m_aPosDecls[i];
    return null;
  }

  /**
   * go-xslt <code>elementDeclOf</code>: the declaration governing an element
   * node, resolved before its parent's content has been validated (identity
   * constraints are evaluated first). It is the declaration of its name in
   * the content model of its parent's type ({@link #elementTypeOf}); where
   * that model has several declarations of the name that are not
   * interchangeable, the one of the particle the element matched, if that can
   * be told. Otherwise, the global declaration of the name.
   *
   * @param aElement
   *        The element.
   * @return The declaration, or <code>null</code> if there is none.
   */
  @Nullable
  XsdElementDecl elementDeclOf (@NonNull final IXdmNode aElement)
  {
    final XsdName aName = XsdInstanceValidator.nameOf (aElement);
    final IXdmNode aParent = aElement.getParent ();
    if (aParent != null && aParent.isElement () && elementTypeOf (aParent) instanceof final XsdComplexType aPT)
    {
      final ChildModel aModel = childModelOf (aPT);
      final XsdElementDecl aDecl = aModel.m_aDecls.get (aName);
      if (aDecl != null)
      {
        // Fast path: one declaration of the name, or several alike
        if (aModel.m_aSplit == null || !aModel.m_aSplit.contains (aName))
          return aDecl;
        final XsdElementDecl aMatched = matchedDecl (aParent, aModel, aElement);
        return aMatched != null ? aMatched : aDecl;
      }
    }
    // The document element, a substitution-group member, or a child admitted
    // by a lax wildcard (whose own global declaration governs)
    return m_aSchema.m_aElements.get (aName);
  }

  /**
   * Whether an element selected by an identity constraint was strictly
   * assessed. Walking up from the element, it is not if the element or an
   * ancestor was recorded as not assessed, or if some element on the path is
   * not declared in its parent's content model but matches one of the
   * parent's skip wildcards (checked before the global declaration fallback,
   * like the child validation). A parent without a complex type does not stop
   * the walk. A node that is not an element passes.
   *
   * @param aNode
   *        The selected node.
   * @return <code>true</code> if the node counts for the constraint.
   */
  boolean isICNodeVisible (@NonNull final IXdmNode aNode)
  {
    for (IXdmNode aCur = aNode; aCur != null && aCur.isElement (); aCur = aCur.getParent ())
    {
      if (m_aUnassessed.contains (aCur))
        return false;
      final IXdmNode aPar = aCur.getParent ();
      if (aPar == null || !aPar.isElement ())
        break;
      if (!(elementTypeOf (aPar) instanceof final XsdComplexType aPT))
        continue;
      final XsdName aName = XsdInstanceValidator.nameOf (aCur);
      final ChildModel aModel = childModelOf (aPT);
      if (aModel.m_aDecls.containsKey (aName))
        continue;
      // Mirror validateChildren's attribution order: a skip wildcard absorbs
      // the child before the global-declaration fallback is consulted
      for (final XsdWildcard aWC : aModel.m_aSkipWc)
        if (aWC.matches (aName))
          return false;
    }
    return true;
  }

  /**
   * go-xslt <code>icFilter</code>: drop identity-constraint-selected nodes
   * that sit inside a skip-absorbed subtree (1.1 section 3.11.4: only
   * strictly-assessed nodes reach the target and qualified node sets).
   *
   * @param aNodes
   *        The selected nodes.
   * @return The nodes that count.
   */
  @NonNull
  ICommonsList <IXdmNode> icFilter (@NonNull final ICommonsList <IXdmNode> aNodes)
  {
    if (!isXsd11 ())
      return aNodes;
    final ICommonsList <IXdmNode> ret = new CommonsArrayList <> ();
    for (final IXdmNode aNode : aNodes)
      if (isICNodeVisible (aNode))
        ret.add (aNode);
    return ret;
  }
}
