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
package com.helger.phoxtrot.xslt.model;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.ast.SeqType;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.eval.RunIndependentValue;
import com.helger.phoxtrot.xpath.eval.SequenceTypeMatcher;
import com.helger.phoxtrot.xpath.fn.IXPathFunction;
import com.helger.phoxtrot.xpath.ops.AtomicComparator;
import com.helger.phoxtrot.xpath.value.XdmArray;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmMap;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.IXsltTraceListener;
import com.helger.phoxtrot.xslt.XsltException;
import com.helger.phoxtrot.xslt.XsltException.FunctionFrame;
import com.helger.phoxtrot.xslt.XsltTraceFunction;
import com.helger.phoxtrot.xslt.compile.XPathExpr;
import com.helger.phoxtrot.xslt.instr.SequenceConstructor;
import com.helger.phoxtrot.xslt.runtime.Engine;
import com.helger.phoxtrot.xslt.runtime.SequenceOutput;
import com.helger.phoxtrot.xslt.runtime.XsltContext;
import com.helger.phoxtrot.xslt.tree.XslElement;

/**
 * A compiled xsl:function. It is registered in the function library of the
 * stylesheet with its parsed signature; the evaluator converts the arguments,
 * this class runs the body with an absent focus and converts the result to the
 * declared type (XTTE0780).
 *
 * @author Philip Helger
 */
@NotThreadSafe
public final class UserFunction implements IXPathFunction
{
  /** The maximum number of call values a run-independent function keeps for all runs. */
  private static final int MAX_RUN_INDEPENDENT_VALUES = 256;
  /** The deepest nesting of maps and arrays in an argument that still gives a memo key. */
  private static final int MAX_MEMO_KEY_DEPTH = 64;

  private final XslElement m_aElement;
  private final XdmQName m_aName;
  private final ICommonsList <VariableDef> m_aParams;
  private final SeqType m_aAs;
  private final String m_sVisibility;
  // Set while compiling: the expressions of the body (null if it is not of the pure kind) and
  // whether the function is pure
  private List <XPathExpr> m_aBodyExpressions;
  private boolean m_bDeterministic;
  // The values of the calls of a run-independent function by the memo key of their arguments,
  // shared by all runs of the stylesheet; null unless the function is run-independent
  private Map <ICommonsList <Object>, RunIndependentValue> m_aRunIndependentValues;
  private SequenceConstructor m_aBody = SequenceConstructor.EMPTY;
  private boolean m_bMemoize;

  /**
   * Create a stylesheet function. The body is set afterwards.
   *
   * @param aElement
   *        The xsl:function element. May not be <code>null</code>.
   * @param aName
   *        The function name. May not be <code>null</code>.
   * @param aParams
   *        The parameters in declaration order. May not be
   *        <code>null</code>.
   * @param aAs
   *        The declared result type, <code>null</code> if none.
   * @param sVisibility
   *        The declared visibility, <code>null</code> if none.
   */
  public UserFunction (@NonNull final XslElement aElement,
                       @NonNull final XdmQName aName,
                       @NonNull final List <VariableDef> aParams,
                       @Nullable final SeqType aAs,
                       @Nullable final String sVisibility)
  {
    m_aElement = aElement;
    m_aName = aName;
    m_aParams = new CommonsArrayList <> (aParams);
    m_aAs = aAs;
    m_sVisibility = sVisibility;
  }

  /**
   * Get the declaring element.
   *
   * @return The xsl:function element, never <code>null</code>.
   */
  @NonNull
  public XslElement getElement ()
  {
    return m_aElement;
  }

  /**
   * Get the function name.
   *
   * @return The function name, never <code>null</code>.
   */
  @NonNull
  public XdmQName getName ()
  {
    return m_aName;
  }

  /**
   * Get the arity of the function.
   *
   * @return The number of parameters.
   */
  public int getArity ()
  {
    return m_aParams.size ();
  }

  /**
   * Get a copy of the function parameters.
   *
   * @return The parameters in declaration order, never <code>null</code>.
   */
  @NonNull
  public ICommonsList <VariableDef> getParams ()
  {
    return m_aParams.getClone ();
  }

  /**
   * Get the declared result type.
   *
   * @return The declared result type, <code>null</code> if none.
   */
  @Nullable
  public SeqType getAs ()
  {
    return m_aAs;
  }

  /**
   * Get the declared visibility of the function.
   *
   * @return The declared visibility (public, private, final, abstract) or
   *         <code>null</code>.
   */
  @Nullable
  public String getVisibility ()
  {
    return m_sVisibility;
  }

  /**
   * Set the compiled body of the function.
   *
   * @param aBody
   *        The body. May not be <code>null</code>.
   */
  public void setBody (@NonNull final SequenceConstructor aBody)
  {
    m_aBody = aBody;
  }

  /**
   * Set the expressions of the body, as collected while it was compiled, for the decision whether
   * the function is pure ({@link com.helger.phoxtrot.xslt.compile.FunctionPurity}). Only while
   * compiling.
   *
   * @param aExprs
   *        The expressions, or <code>null</code> if the body contains anything but the instructions
   *        of a pure function.
   */
  public void setBodyExpressions (@Nullable final List <XPathExpr> aExprs)
  {
    m_aBodyExpressions = aExprs;
  }

  /**
   * @return The expressions of the body, or <code>null</code> if the body contains anything but
   *         the instructions of a pure function (see
   *         {@link com.helger.phoxtrot.xslt.compile.FunctionPurity}).
   */
  @Nullable
  public List <XPathExpr> getBodyExpressions ()
  {
    return m_aBodyExpressions;
  }

  /**
   * Set whether the function is pure. Only while compiling, once all functions are known.
   *
   * @param bDeterministic
   *        <code>true</code> if it is pure.
   */
  public void setDeterministic (final boolean bDeterministic)
  {
    m_bDeterministic = bDeterministic;
  }

  /**
   * A pure stylesheet function (as decided by
   * {@link com.helger.phoxtrot.xslt.compile.FunctionPurity}): its calls may be kept per
   * transformation by the evaluator. Kept calls are not reported to a trace listener and count no
   * steps, as with <code>cache="yes"</code>.
   */
  @Override
  public boolean isDeterministic ()
  {
    return m_bDeterministic;
  }

  /**
   * Set whether the function is run-independent: pure, and its value depends on nothing of the
   * transformation (see {@link com.helger.phoxtrot.xslt.compile.FunctionPurity}), so that the
   * values of its calls with atomic arguments are kept for all runs of the stylesheet. Only while
   * compiling, after {@link #setDeterministic(boolean)}.
   *
   * @param bRunIndependent
   *        <code>true</code> if it is run-independent.
   */
  public void setRunIndependent (final boolean bRunIndependent)
  {
    m_aRunIndependentValues = bRunIndependent ? new ConcurrentHashMap <> () : null;
  }

  /**
   * @return <code>true</code> if the values of the calls of the function are kept for all runs of
   *         the stylesheet.
   */
  public boolean isRunIndependent ()
  {
    return m_aRunIndependentValues != null;
  }

  /**
   * A run-independent function (see {@link #isRunIndependent()}) is run-independent in every
   * evaluation of a transformation without a trace listener: a call site with literal arguments
   * then keeps the value of the call for all runs of the stylesheet. A run with a trace listener
   * reports every call it makes, independent of earlier runs.
   */
  @Override
  public boolean isRunIndependent (@NonNull final DynamicContext aCtx)
  {
    return m_aRunIndependentValues != null &&
           aCtx.getHost () instanceof final Engine aEngine &&
           aEngine.getTraceListener () == null;
  }

  /**
   * A stylesheet function (<code>xsl:function</code>) is named as such in an explanation.
   */
  @Override
  @NonNull
  public String getExplainKind ()
  {
    return "stylesheet";
  }

  /**
   * XSLT 3.0 section 10.3.2: the arguments of a stylesheet function are converted with XPath 1.0
   * compatibility mode set to false, also in a call from an element processed with XSLT 1.0
   * behaviour (go-xslt a19bdde).
   */
  @Override
  public boolean isXPath10ArgumentConversion ()
  {
    return false;
  }

  /**
   * Set whether the results of the function are cached.
   *
   * @param bMemoize
   *        <code>true</code> if results are cached by argument values
   *        (cache="yes" or new-each-time="no").
   */
  public void setMemoize (final boolean bMemoize)
  {
    m_bMemoize = bMemoize;
  }

  /**
   * Identity of a node as part of a memo key: equal only to a key for the
   * same node object, hashed by identity.
   */
  @Immutable
  private record NodeKey (@NonNull IXdmNode node)
  {
    @Override
    public boolean equals (final Object o)
    {
      return o instanceof final NodeKey aOther && aOther.node == node;
    }

    @Override
    public int hashCode ()
    {
      return System.identityHashCode (node);
    }
  }

  /**
   * A map as part of a memo key: equal to the key of a map with the same keys
   * (op:same-key) whose values have equal keys, as F&O 3.1 section 1.7.4
   * defines identical maps.
   */
  @Immutable
  private record MapKey (@NonNull Map <Object, ICommonsList <Object>> entries)
  {}

  /**
   * An array as part of a memo key: equal to the key of an array whose
   * members have pairwise equal keys (F&O 3.1 section 1.7.4).
   */
  @Immutable
  private record ArrayKey (@NonNull ICommonsList <ICommonsList <Object>> members)
  {}

  /**
   * The memo key of one value: per item, for an atomic value its type name
   * plus its map key (so values of different types never share an entry), for
   * a node its identity, for a map or an array the keys of its contents (F&O
   * 3.1 section 1.7.4, "identical"; go-xslt c8a64dc).
   *
   * @param nDepth
   *        The nesting of maps and arrays so far; a value nested deeper than
   *        {@link #MAX_MEMO_KEY_DEPTH} gives no key.
   * @return <code>null</code> if the value cannot be part of a key (a function
   *         item, a nesting too deep, or with <code>bAtomicOnly</code> a node,
   *         map or array or a value of a schema type).
   */
  @Nullable
  private static ICommonsList <Object> _getValueKeyRecursive (@NonNull final XdmSequence aValue,
                                                             final boolean bAtomicOnly,
                                                             final int nDepth)
  {
    final ICommonsList <Object> ret = new CommonsArrayList <> (aValue.size ());
    for (final IXdmItem aItem : aValue)
      if (aItem instanceof final XdmAtomic aAtomic)
      {
        // A value of a schema type is not told apart from its primitive type by the key
        if (bAtomicOnly && aAtomic.getSchemaType () != null)
          return null;
        ret.add (aAtomic.getType ().getQualifiedName () + " " + AtomicComparator.getMapKey (aAtomic));
      }
      else
        if (bAtomicOnly)
          return null;
        else
          if (aItem instanceof final IXdmNode aNode)
            ret.add (new NodeKey (aNode));
          else
            if (aItem instanceof final XdmMap aMap)
            {
              // Depth-limited: the arguments may come from the input
              if (nDepth >= MAX_MEMO_KEY_DEPTH)
                return null;
              final Map <Object, ICommonsList <Object>> aEntries = new HashMap <> ();
              for (final XdmMap.Entry aEntry : aMap.entries ())
              {
                final ICommonsList <Object> aEntryValue = _getValueKeyRecursive (aEntry.value (), false, nDepth + 1);
                if (aEntryValue == null)
                  return null;
                aEntries.put (AtomicComparator.getMapKey (aEntry.key ()), aEntryValue);
              }
              ret.add (new MapKey (aEntries));
            }
            else
              if (aItem instanceof final XdmArray aArray)
              {
                if (nDepth >= MAX_MEMO_KEY_DEPTH)
                  return null;
                final ICommonsList <ICommonsList <Object>> aMembers = new CommonsArrayList <> (aArray.size ());
                for (final XdmSequence aMember : aArray.members ())
                {
                  final ICommonsList <Object> aMemberKey = _getValueKeyRecursive (aMember, false, nDepth + 1);
                  if (aMemberKey == null)
                    return null;
                  aMembers.add (aMemberKey);
                }
                ret.add (new ArrayKey (aMembers));
              }
              else
              {
                // A function item: each call is evaluated
                return null;
              }
    return ret;
  }

  /**
   * Build the memo key of a call: one list per argument (see
   * {@link #_getValueKeyRecursive(XdmSequence, boolean, int)}). Two calls with
   * equal keys get the cached result.
   *
   * @param aArgs
   *        The converted arguments.
   * @param bAtomicOnly
   *        <code>true</code> if a node, map or array makes the arguments
   *        unusable as a key.
   * @return The memo key of the arguments, or <code>null</code> if they cannot
   *         be used as a key.
   */
  @Nullable
  private static ICommonsList <Object> _getMemoKey (@NonNull final List <XdmSequence> aArgs, final boolean bAtomicOnly)
  {
    final ICommonsList <Object> ret = new CommonsArrayList <> (aArgs.size ());
    for (final XdmSequence aArg : aArgs)
    {
      final ICommonsList <Object> aItems = _getValueKeyRecursive (aArg, bAtomicOnly, 0);
      if (aItems == null)
        return null;
      ret.add (aItems);
    }
    return ret;
  }

  /**
   * Run the body enclosed in the function enter and leave calls of the trace
   * listener; the leave call also happens when the body raises an error.
   *
   * @param aCtx
   *        The context of the body.
   * @param aOut
   *        Where the result of the body goes.
   * @param aTrace
   *        The trace listener.
   */
  private void _executeTraced (@NonNull final XsltContext aCtx,
                               @NonNull final SequenceOutput aOut,
                               @NonNull final IXsltTraceListener aTrace)
  {
    final XsltTraceFunction aInfo = new XsltTraceFunction (m_aName,
                                                           m_aParams.size (),
                                                           m_aElement.getModule ().getUri (),
                                                           m_aElement.getLine (),
                                                           m_aElement.getColumn ());
    aTrace.onFunctionEnter (aInfo);
    try
    {
      m_aBody.execute (aCtx, aOut);
    }
    finally
    {
      aTrace.onFunctionLeave (aInfo);
    }
  }

  /** @return The frame of this function for its errors (see {@link XsltException#getFunctionFrame()}). */
  @NonNull
  private FunctionFrame _getFunctionFrame ()
  {
    return new FunctionFrame (m_aName, getArity (), m_aElement.getModule ().getUri (), m_aElement.getLine (), m_aElement.getColumn ());
  }

  /**
   * Run the body: in a context without focus and without local variables
   * (global variables stay visible), with the state reduced for a function
   * body (no current template rule or mode, no tunnel parameters, no regex
   * groups), each parameter bound to its argument by position. The call
   * counts towards the nesting depth limit. With a trace listener the body is
   * enclosed in its function enter and leave calls (the leave call also on an
   * error of the body). The result is converted to the declared type, if
   * any.
   *
   * @param aCaller
   *        The context of the caller.
   * @param aArgs
   *        The arguments, already converted, one per parameter.
   * @return The result.
   * @throws XPathException
   *         XTTE0780 (located at the xsl:function) if the result does not
   *         match the declared type; XPDY0130 when nested too deeply; any
   *         error of the body.
   */
  @NonNull
  private XdmSequence _invoke (@NonNull final XsltContext aCaller, @NonNull final List <XdmSequence> aArgs)
  {
    // Optimisation: the context of the body is created once, with the frame of the parameters
    // (they share the layout of the body), so binding them changes the frame in place
    XsltContext aCtx = aCaller.forCall (null,
                                        0,
                                        0,
                                        aCaller.getState ().forFunctionCall (),
                                        m_aParams.isEmpty () ? null : m_aParams.getFirstOrNull ().getSlotOrThrow ().layout ());
    for (int i = 0; i < m_aParams.size (); ++i)
      aCtx = aCtx.withSlotValue (m_aParams.get (i).getSlotOrThrow (), aArgs.get (i));
    final SequenceOutput aOut = new SequenceOutput ();
    final IXsltTraceListener aTrace = aCtx.getEngine ().getTraceListener ();
    aCtx.getEngine ().enterDepth ();
    try
    {
      if (aTrace == null)
        m_aBody.execute (aCtx, aOut);
      else
        _executeTraced (aCtx, aOut, aTrace);
    }
    catch (final XPathException ex)
    {
      throw XsltException.withFunctionFrame (ex, _getFunctionFrame ());
    }
    finally
    {
      aCtx.getEngine ().leaveDepth ();
    }
    final XdmSequence aResult = aOut.getSequence ();
    if (m_aAs == null)
      return aResult;
    try
    {
      // XSLT 3.0 section 5.2: without XPath 1.0 compatibility mode, also in a 1.0 stylesheet (go-xslt
      // a19bdde)
      return SequenceTypeMatcher.convert (aResult, m_aAs, aCtx.getDynamicContext (), "XTTE0780", false);
    }
    catch (final XPathException ex)
    {
      throw XsltException.locate (ex, m_aElement);
    }
  }

  /**
   * Call the function, with the cache of the run if memoisation is on.
   *
   * @param aCaller
   *        The context of the caller.
   * @param aArgs
   *        The arguments.
   * @return The converted result.
   */
  @NonNull
  private XdmSequence _invokeMemoized (@NonNull final XsltContext aCaller, @NonNull final List <XdmSequence> aArgs)
  {
    if (m_bMemoize)
    {
      final ICommonsList <Object> aKey = _getMemoKey (aArgs, false);
      if (aKey != null)
      {
        final ICommonsMap <ICommonsList <Object>, XdmSequence> aMemo = aCaller.getEngine ()
                                                                               .getRunData (this, CommonsHashMap::new);
        final XdmSequence aCached = aMemo.get (aKey);
        if (aCached != null)
          return aCached;
        final XdmSequence ret = _invoke (aCaller, aArgs);
        aMemo.put (aKey, ret);
        return ret;
      }
    }
    return _invoke (aCaller, aArgs);
  }

  /**
   * Call the function with arguments that were already converted to the
   * parameter types. An abstract function that was not overridden raises
   * XTDE3052. With memoisation on, results are cached per transformation run
   * (the run data of the engine) under the key built from the arguments;
   * arguments that cannot form a key are evaluated without the cache.
   * The calls of a run-independent function with atomic arguments are kept
   * for all runs of the stylesheet (see {@link #setRunIndependent(boolean)}).
   *
   * @param aCaller
   *        The context of the caller.
   * @param aArgs
   *        The arguments.
   * @return The converted result.
   * @throws XPathException
   *         XTDE3052 for an abstract function, otherwise as for the body.
   */
  @NonNull
  public XdmSequence invoke (@NonNull final XsltContext aCaller, @NonNull final List <XdmSequence> aArgs)
  {
    if ("abstract".equals (m_sVisibility))
      throw new XPathException ("XTDE3052", "The abstract function " + m_aName.getEQName () + "#" + getArity () + " was not overridden");
    final Map <ICommonsList <Object>, RunIndependentValue> aKeptValues = m_aRunIndependentValues;
    // A run with a trace listener reports every call it makes, independent of earlier runs
    if (aKeptValues != null && aCaller.getEngine ().getTraceListener () == null)
    {
      // Optimisation: a call of a run-independent function with atomic arguments has the same
      // value in every run of the stylesheet with the same implicit timezone and default language
      // (SchXslt2 calls schxslt:numeric-severity ('info') at hundreds of call sites, each reached
      // about once per transformation); an error is not kept
      final ICommonsList <Object> aKey = _getMemoKey (aArgs, true);
      if (aKey != null)
      {
        // The run-wide settings, from the pattern context, which is never created anew
        final DynamicContext aDyn = aCaller.getEngine ().getPatternContext ();
        final RunIndependentValue aKept = aKeptValues.get (aKey);
        if (aKept != null && aKept.isValidFor (aDyn))
          return aKept.getValue ();
        final XdmSequence ret = _invokeMemoized (aCaller, aArgs);
        // Bounded, as the arguments can come from the input of the runs
        if (aKeptValues.size () < MAX_RUN_INDEPENDENT_VALUES)
        {
          final RunIndependentValue aNew = RunIndependentValue.createIfShareable (ret, aDyn);
          if (aNew != null)
            aKeptValues.put (aKey, aNew);
        }
        return ret;
      }
    }
    return _invokeMemoized (aCaller, aArgs);
  }

  /**
   * The entry point of the function library: find the XSLT context of the
   * dynamic context and {@link #invoke(XsltContext, List)}.
   *
   * @param aCtx
   *        The dynamic context of the call.
   * @param aArgs
   *        The converted arguments.
   * @return The converted result.
   * @throws XPathException
   *         XPST0017 if the call is evaluated outside a transformation (no
   *         XSLT context, e.g. in a use-when expression).
   */
  @NonNull
  public XdmSequence call (@NonNull final DynamicContext aCtx, @NonNull final List <XdmSequence> aArgs)
  {
    final XsltContext aXCtx = XsltContext.of (aCtx);
    if (aXCtx == null)
      throw new XPathException ("XPST0017",
                                "The stylesheet function " + m_aName.getEQName () + " is not available here");
    return invoke (aXCtx, aArgs);
  }

  @Override
  public String toString ()
  {
    return "function " + m_aName.getEQName () + "#" + m_aParams.size ();
  }
}
