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

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.VariableFrame;
import com.helger.phoxtrot.xpath.context.VariableSlot;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.model.VariableDef;

/**
 * A supplied xsl:with-param: its value, or for a parameter passed lazily (see
 * {@link #evaluateForTemplate(List, XsltContext)}) the source that evaluates it on the first read.
 *
 * @param name
 *        Parameter name.
 * @param suppliedValue
 *        Value, <code>null</code> for a lazily passed parameter.
 * @param tunnel
 *        <code>true</code> for a tunnel parameter.
 * @param lazy
 *        The source of a lazily passed parameter, otherwise <code>null</code>.
 * @author Philip Helger
 */
@Immutable
public record ParamValue (@NonNull XdmQName name,
                          @Nullable XdmSequence suppliedValue,
                          boolean tunnel,
                          @Nullable LazySource lazy)
{
  /**
   * The value of a lazily passed xsl:with-param: evaluated in the context of the calling
   * instruction, with the variables as they were at the call (a snapshot of the frame, so that an
   * inline function that keeps the parameter beyond the call still sees them), when it is first
   * read, and only then; computed once, also for several templates (xsl:apply-templates), and a
   * failure is raised again on every later read. A failure carries the xsl:try scope of the call,
   * as a lazily evaluated local variable does.
   */
  @NotThreadSafe
  public static final class LazySource
  {
    private final VariableDef m_aDef;
    // The context of the call, with the snapshot of its frame; released after the evaluation
    private XsltContext m_aCtx;
    private XdmSequence m_aValue;
    private RuntimeException m_aFailure;

    LazySource (@NonNull final VariableDef aDef, @NonNull final XsltContext aCtx)
    {
      m_aDef = aDef;
      m_aCtx = aCtx;
    }

    /**
     * @return The value, evaluated on the first call and kept.
     * @throws RuntimeException
     *         the error of the evaluation, on the first and on every later call
     */
    @NonNull
    public XdmSequence get ()
    {
      if (m_aValue != null)
        return m_aValue;
      if (m_aFailure != null)
        throw m_aFailure;
      final XsltContext aCtx = m_aCtx;
      try
      {
        m_aValue = m_aDef.evaluate (aCtx);
        return m_aValue;
      }
      catch (final LazyVariableException ex)
      {
        // The error of a lazily evaluated variable keeps the scope of its declaration
        m_aFailure = ex;
        throw ex;
      }
      catch (final XPathException ex)
      {
        m_aFailure = LazyVariableException.of (ex, m_aDef.getElement (), aCtx.get (TryScope.KEY));
        throw m_aFailure;
      }
      catch (final RuntimeException ex)
      {
        m_aFailure = ex;
        throw ex;
      }
      finally
      {
        m_aCtx = null;
      }
    }
  }

  /**
   * Create an evaluated parameter.
   *
   * @param aName
   *        Parameter name.
   * @param aValue
   *        Value.
   * @param bTunnel
   *        <code>true</code> for a tunnel parameter.
   */
  public ParamValue (@NonNull final XdmQName aName, @NonNull final XdmSequence aValue, final boolean bTunnel)
  {
    this (aName, aValue, bTunnel, null);
  }

  /**
   * @return The value of the parameter; for a lazily passed one evaluated now (on the first read).
   */
  @NonNull
  public XdmSequence value ()
  {
    return lazy != null ? lazy.get () : suppliedValue;
  }

  /**
   * Evaluate xsl:with-param definitions in the context of the calling
   * instruction.
   *
   * @param aDefs
   *        The definitions.
   * @param aCtx
   *        The caller's context.
   * @return The values.
   */
  @NonNull
  public static ICommonsList <ParamValue> evaluate (@NonNull final List <VariableDef> aDefs, @NonNull final XsltContext aCtx)
  {
    final ICommonsList <ParamValue> ret = new CommonsArrayList <> (aDefs.size ());
    for (final VariableDef aDef : aDefs)
      ret.add (new ParamValue (aDef.getName (), aDef.evaluate (aCtx), aDef.isTunnel ()));
    return ret;
  }

  /**
   * Evaluate the xsl:with-param definitions of a template invocation (xsl:call-template,
   * xsl:apply-templates, xsl:next-match, xsl:apply-imports) in the context of the calling
   * instruction, as {@link #evaluate(List, XsltContext)} does, except that a non-tunnel parameter
   * whose value is only a reference to a local variable that is not evaluated yet
   * (<code>select="$v"</code>) is passed lazily: the template evaluates it when it reads the
   * parameter, and a template that does not read it never does (XPath 3.1 section 2.3.4 leaves
   * the order of evaluation open; Saxon passes such a variable unevaluated as well).
   *
   * @param aDefs
   *        The definitions.
   * @param aCtx
   *        The caller's context.
   * @return The values.
   */
  @NonNull
  public static ICommonsList <ParamValue> evaluateForTemplate (@NonNull final List <VariableDef> aDefs,
                                                               @NonNull final XsltContext aCtx)
  {
    final ICommonsList <ParamValue> ret = new CommonsArrayList <> (aDefs.size ());
    VariableFrame aSnapshot = null;
    for (final VariableDef aDef : aDefs)
    {
      final VariableSlot aSlot = aDef.isTunnel () ? null : aDef.getSelectFrameSlot ();
      final VariableFrame aFrame = aSlot == null ? null : aCtx.getDynamicContext ().getFrame ();
      if (aFrame != null &&
          aFrame.getLayout () == aSlot.layout () &&
          aFrame.getToken (aSlot.index ()) instanceof VariableFrame.AbstractLazyValue)
      {
        // Optimisation: a variable that is only passed on is evaluated when the template reads it
        if (aSnapshot == null)
          aSnapshot = aFrame.getSnapshot ();
        ret.add (new ParamValue (aDef.getName (), null, false, new LazySource (aDef, aCtx.withFrame (aSnapshot))));
      }
      else
        ret.add (new ParamValue (aDef.getName (), aDef.evaluate (aCtx), aDef.isTunnel ()));
    }
    return ret;
  }
}
