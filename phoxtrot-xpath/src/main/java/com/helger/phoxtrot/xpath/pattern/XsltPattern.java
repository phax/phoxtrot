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
package com.helger.phoxtrot.xpath.pattern;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.style.ReturnsMutableCopy;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.ENodeKind;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.ExplainNode;
import com.helger.phoxtrot.xpath.context.DynamicContext;

/**
 * A compiled XSLT 3.0 pattern (XSLT 3.0 section 5.5): a predicate pattern
 * (<code>.[...]</code>), a type pattern, or a path pattern with unions,
 * intersections and excepts. Implementations are immutable and thread-safe.
 * Owner: pattern workstream.
 *
 * @author Philip Helger
 */
public interface XsltPattern
{
  /**
   * Get the source text of this pattern.
   *
   * @return The pattern text as written.
   */
  @NonNull
  String getSource ();

  /**
   * Check if an item matches this pattern.
   *
   * @param aItem
   *        The candidate item.
   * @param aCtx
   *        Dynamic context for predicates and variable references; the
   *        current item (<code>fn:current()</code>) must be the candidate.
   * @return <code>true</code> if the item matches.
   */
  boolean matches (@NonNull IXdmItem aItem, @NonNull DynamicContext aCtx);

  /**
   * A test on the item alone, without evaluating anything: <code>false</code> means that
   * {@link #matches(IXdmItem, DynamicContext)} is <code>false</code> for the item with every
   * context. <code>true</code> decides nothing.
   *
   * @param aItem
   *        The candidate item.
   * @return <code>false</code> if the item cannot match.
   */
  default boolean canMatch (@NonNull final IXdmItem aItem)
  {
    return true;
  }

  /**
   * Check if {@link #matches(IXdmItem, DynamicContext)} includes the test of {@link #canMatch(IXdmItem)}.
   *
   * @return <code>true</code> if {@link #matches(IXdmItem, DynamicContext)} rejects every item that
   *         {@link #canMatch(IXdmItem)} rejects itself, before it evaluates anything, so that a
   *         host need not call {@link #canMatch(IXdmItem)} first.
   */
  default boolean isCanMatchTestedByMatches ()
  {
    return false;
  }

  /**
   * The names the nodes this pattern matches must have: if every alternative of the pattern (the
   * operands of top-level unions) is a path whose last step tests an exact element or attribute
   * name (no wildcard, no kind test, not the namespace axis), every matching node is an element
   * or attribute with one of these names. A parenthesised union with predicates that are never
   * read as a position counts as the union of its paths. A host may then take the candidate nodes from a name
   * index and test only those with {@link #matches(IXdmItem, DynamicContext)}.
   *
   * @return The names, or <code>null</code> if the pattern can match other nodes.
   */
  @Nullable
  default PatternFinalNames getFinalNames ()
  {
    return null;
  }

  /**
   * The kinds of the nodes this pattern can match: every item it matches is a node of one of these
   * kinds, so a host may skip the pattern for any other item (a rule index by node kind).
   *
   * @return The node kinds (do not modify), or <code>null</code> if the pattern can match items of
   *         any kind, also items that are no nodes.
   */
  @Nullable
  default Set <ENodeKind> getNodeKinds ()
  {
    return null;
  }

  /**
   * Check whether the pattern is decided by the node kind alone: every alternative is a single
   * relative step on the child or attribute axis without predicates whose node test accepts every
   * node of the kinds the step can select (<code>*</code>, <code>node()</code>, <code>text()</code>,
   * <code>comment()</code>, <code>processing-instruction()</code> without a name, <code>@*</code>,
   * <code>element()</code> and <code>attribute()</code> without name and type), as in
   * <code>@*|node()</code>. A host may then answer {@link #matches(IXdmItem, DynamicContext)} from
   * {@link #getNodeKinds()} without matching.
   *
   * @return <code>true</code> if {@link #matches(IXdmItem, DynamicContext)} is <code>true</code> for
   *         every node of a kind in {@link #getNodeKinds()} and <code>false</code> for every other
   *         item, whatever the context, without evaluating anything.
   */
  default boolean isMatchedByNodeKind ()
  {
    return false;
  }

  /**
   * The names the parent of a node this pattern matches must have: if every alternative of the
   * pattern is a path whose last step takes the child or attribute axis (without parentheses) and
   * whose step before it is a child step with an exact element name test (<code>a/b/*</code>,
   * <code>a/@*</code>), every matching node is a child or attribute of an element with one of
   * these names. A host may then test the pattern only for nodes with such a parent.
   *
   * @return The distinct names (do not modify), or <code>null</code> if the pattern can match
   *         other nodes.
   */
  @Nullable
  default List <XdmQName> getParentNames ()
  {
    return null;
  }

  /**
   * The element names a document must contain for this pattern to match one of its nodes: per
   * alternative (the paths of top-level unions) the exact element names of the axis steps before
   * the last one (child, descendant, descendant-or-self and self steps with a name test without
   * wildcard, also with predicates). Every such step selects an element of the tree of the node the
   * path matches (the ancestors of the node, or descendants of a start expression of which the node
   * is a descendant too), so a path one of whose names does not occur in the document of a node
   * cannot match the node (<code>x//*[@y]</code> where the document has no <code>x</code>). A host
   * may skip the pattern for the nodes of a document in which every alternative lacks a name.
   *
   * @return Per alternative the distinct names (do not modify), or <code>null</code> if an
   *         alternative names none (or the pattern is no union of paths): then no document rules out
   *         the pattern.
   */
  @Nullable
  default List <List <XdmQName>> getRequiredElementNames ()
  {
    return null;
  }

  /**
   * The conditions this pattern puts on the value of an attribute or child element of the nodes it
   * matches: every alternative is a path whose last step has, as a predicate or as an operand of an
   * &lt;code&gt;and&lt;/code&gt; in a predicate, a comparison by &lt;code&gt;=&lt;/code&gt; of a single attribute or child
   * step with an exact name and without predicates (&lt;code&gt;@a&lt;/code&gt;, &lt;code&gt;p:c&lt;/code&gt;) with
   * string literals, or by &lt;code&gt;eq&lt;/code&gt; with one string literal, either way round
   * (&lt;code&gt;[ram:CategoryCode = 'S']&lt;/code&gt;, &lt;code&gt;[@schemeID = ('VA', 'FC')]&lt;/code&gt;), under the
   * codepoint collation and outside XPath 1.0 compatibility mode. For such a comparison and a node
   * with no or exactly one such attribute or child, which is untyped, the generic comparison gives
   * the same result as comparing the string value with the literals. A node whose attribute or
   * child does not have one of the values of a condition, or that has none, does not match, so a
   * host may skip the pattern for it (a rule index by value).
   *
   * @return The conditions, one per attribute or child name that every alternative compares, with
   *         the values of all alternatives (do not modify); empty if there are none.
   */
  @NonNull
  default List <PatternValueCondition> getValueConditions ()
  {
    return List.of ();
  }

  /**
   * Get the default priority of this pattern.
   *
   * @return The default priority (XSLT 3.0 section 6.5). For a pattern with
   *         top-level union alternatives this is only meaningful per
   *         alternative, see {@link #getAlternatives()}.
   */
  double getDefaultPriority ();

  /**
   * Get the top-level union alternatives of this pattern.
   *
   * @return The top-level union alternatives (a template rule with a union
   *         pattern is treated as one rule per alternative, each with its own
   *         default priority); a single-element list containing this pattern
   *         if there is no top-level union.
   */
  @NonNull
  @ReturnsMutableCopy
  ICommonsList <XsltPattern> getAlternatives ();

  /**
   * Explain how the pattern is matched: add a <code>pattern</code> node with the source and
   * default priority to the parent. This implementation knows nothing about the matcher and says
   * so (<code>matcher="general"</code>).
   *
   * @param aParent
   *        The explanation node to add to.
   * @return The new explanation node. Never <code>null</code>.
   * @since 0.6.0
   */
  @NonNull
  default ExplainNode explain (@NonNull final ExplainNode aParent)
  {
    final ExplainNode ret = aParent.addChild ("pattern");
    ret.setAttribute ("source", getSource ());
    ret.setAttribute ("default-priority", Double.toString (getDefaultPriority ()));
    ret.setAttribute ("matcher", "general");
    return ret;
  }
}
