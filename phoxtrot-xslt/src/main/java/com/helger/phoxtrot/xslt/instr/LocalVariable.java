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
package com.helger.phoxtrot.xslt.instr;

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.VariableFrame;
import com.helger.phoxtrot.xpath.context.VariableSlot;
import com.helger.phoxtrot.xpath.eval.SequenceTypeMatcher;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.compile.XPathExpr;
import com.helger.phoxtrot.xslt.model.VariableDef;
import com.helger.phoxtrot.xslt.runtime.LazyVariableException;
import com.helger.phoxtrot.xslt.runtime.RunIndependentValue;
import com.helger.phoxtrot.xslt.runtime.TryScope;
import com.helger.phoxtrot.xslt.runtime.XsltContext;
import com.helger.phoxtrot.xslt.tree.AbstractXslNode;

/**
 * A local xsl:variable: binds its value for the following siblings. The value
 * is evaluated on first use, in the context of the declaration, and only then
 * (as by Saxon; XPath 3.1 section 2.3.4 leaves the order of evaluation open):
 * a variable no path uses raises no error. The required type ("as") is checked
 * at that point as well, and an error is located at the xsl:variable element
 * unless it has a location of its own.
 *
 * @author Philip Helger
 */
@Immutable
public final class LocalVariable implements IBindingInstruction
{
  /**
   * The value of one binding, evaluated on first use in the context of the
   * declaration with the frame it is read from.
   */
  @NotThreadSafe
  private static final class LazyValue extends VariableFrame.AbstractLazyValue
  {
    private final LocalVariable m_aOwner;
    // The context of the declaration; set right after binding, released after
    // the evaluation
    private XsltContext m_aCtx;

    LazyValue (@NonNull final LocalVariable aOwner)
    {
      m_aOwner = aOwner;
    }

    @Override
    @NonNull
    protected XdmSequence compute (@NonNull final VariableFrame aHolder)
    {
      final XsltContext aCtx = m_aCtx.withFrame (aHolder);
      try
      {
        if (m_aOwner.m_bInvariant)
        {
          // Optimisation: the same value everywhere in the transformation, evaluated once per run;
          // an error is not kept
          final InvariantValue aKept = aCtx.getEngine ().getRunData (m_aOwner, InvariantValue::new);
          if (aKept.m_aValue == null)
          {
            // A run with a trace listener reports every evaluation, independent of earlier runs
            if (m_aOwner.m_bRunIndependent && aCtx.getEngine ().getTraceListener () == null)
              aKept.m_aValue = m_aOwner._getRunIndependentValue (aCtx);
            else
              aKept.m_aValue = m_aOwner.m_aDef.evaluate (aCtx);
          }
          return aKept.m_aValue;
        }
        return m_aOwner.m_aDef.evaluate (aCtx);
      }
      catch (final XPathException ex)
      {
        throw LazyVariableException.of (ex, m_aOwner.m_aDef.getElement (), aCtx.get (TryScope.KEY));
      }
    }

    @Override
    protected void onComputed ()
    {
      m_aCtx = null;
    }
  }

  /** The value of an invariant variable in one run (run data of the engine). */
  @NotThreadSafe
  private static final class InvariantValue
  {
    private XdmSequence m_aValue;
  }

  private final VariableDef m_aDef;
  private final VariableSlot m_aSlot;
  // Set while compiling: the expressions of the value (null if the value is not of the kind that
  // can be invariant) and whether the value is the same everywhere in a transformation
  private List <XPathExpr> m_aValueExpressions;
  private boolean m_bInvariant;
  // Set while compiling: whether the value depends on nothing of the transformation
  private boolean m_bRunIndependent;
  // The value of a run-independent variable, shared by all runs of the stylesheet (an immutable
  // value, written by whichever run computes it first); null before
  private volatile RunIndependentValue m_aRunIndependentValue;
  // The value of a variable whose select is a literal (no "as", or one the literal matches without
  // conversion, and no content), the same object for every binding; null otherwise
  private final XdmSequence m_aConstant;

  /**
   * @return The value of a variable whose select is a literal, without content and without an
   *         "as" or with one the literal matches; <code>null</code> for any other variable.
   */
  @Nullable
  private static XdmSequence _getConstant (@NonNull final VariableDef aDef)
  {
    if (aDef.getSelect () == null || (aDef.getBody () != null && !aDef.getBody ().isEmpty ()))
      return null;
    if (!(aDef.getSelect ().getExpression () instanceof final IExpr.LiteralExpr aLiteral))
      return null;
    // A literal that matches the declared type is not converted (as="xs:string" select="'fatal'",
    // as SchXslt2 writes it), so its value is the literal itself as well; one that does not match
    // raises its type error when the variable is read
    if (aDef.getAs () != null && !SequenceTypeMatcher.matches (aLiteral.sequence (), aDef.getAs ()))
      return null;
    return aLiteral.sequence ();
  }

  /**
   * Create a local variable instruction.
   *
   * @param aDef
   *        The definition.
   * @param aSlot
   *        The slot of the declaration in the frame of its body.
   */
  public LocalVariable (@NonNull final VariableDef aDef, @NonNull final VariableSlot aSlot)
  {
    m_aDef = aDef;
    m_aSlot = aSlot;
    m_aConstant = _getConstant (aDef);
  }

  /**
   * Get the value of a run-independent variable for a run without a trace listener that has not
   * evaluated it yet: the value kept for all runs of the stylesheet if it was computed with the
   * same implicit timezone and default language, otherwise the evaluated value, which is then kept
   * if it can be shared.
   *
   * @param aCtx
   *        The context of the declaration.
   * @return The value. Never <code>null</code>.
   */
  @NonNull
  private XdmSequence _getRunIndependentValue (@NonNull final XsltContext aCtx)
  {
    // Optimisation: a value that depends on nothing of the transformation is kept for all runs of
    // the stylesheet (SchXslt2 builds the same severity map in every rule, often only once per
    // transformation); the run-wide settings are read from the pattern context, which is never
    // created anew
    final DynamicContext aRunCtx = aCtx.getEngine ().getPatternContext ();
    final RunIndependentValue aKept = m_aRunIndependentValue;
    if (aKept != null && aKept.isValidFor (aRunCtx))
      return aKept.getValue ();
    final XdmSequence ret = m_aDef.evaluate (aCtx);
    final RunIndependentValue aNew = RunIndependentValue.createIfShareable (ret, aRunCtx);
    if (aNew != null)
      m_aRunIndependentValue = aNew;
    return ret;
  }

  /**
   * Set the expressions of the value, as collected while it was compiled, for the decision whether
   * the value is the same within a transformation. Only while compiling.
   *
   * @param aExprs
   *        The expressions, or <code>null</code> if the value contains anything but the
   *        instructions of an invariant value (see
   *        {@link com.helger.phoxtrot.xslt.compile.FunctionPurity#isInvariantVariableStructure}).
   */
  public void setValueExpressions (@Nullable final List <XPathExpr> aExprs)
  {
    m_aValueExpressions = aExprs;
  }

  /**
   * @return The expressions of the value, or <code>null</code> if the value is not of the kind
   *         that can be invariant.
   */
  @Nullable
  public List <XPathExpr> getValueExpressions ()
  {
    return m_aValueExpressions;
  }

  /**
   * @return <code>true</code> if the variable is bound to a literal (the same object for every
   *         binding).
   */
  public boolean isConstant ()
  {
    return m_aConstant != null;
  }

  /**
   * Set whether the value of the variable is the same everywhere within a transformation, so that
   * it is evaluated once per run (still on first use, never if it is not used). Only while
   * compiling, once all functions and variables are known.
   *
   * @param bInvariant
   *        <code>true</code> if the value is invariant.
   */
  public void setInvariant (final boolean bInvariant)
  {
    m_bInvariant = bInvariant;
  }

  /**
   * @return <code>true</code> if the value of the variable is evaluated once per run.
   */
  public boolean isInvariant ()
  {
    return m_bInvariant;
  }

  /**
   * Set whether the value of an invariant variable depends on nothing of the transformation, so
   * that a value made of atomic values, maps and arrays is kept for all runs of the stylesheet
   * (see {@link RunIndependentValue}). Only while compiling, together with
   * {@link #setInvariant(boolean)}.
   *
   * @param bRunIndependent
   *        <code>true</code> if the value is run-independent.
   */
  public void setRunIndependent (final boolean bRunIndependent)
  {
    m_bRunIndependent = bRunIndependent;
  }

  /**
   * @return <code>true</code> if the value of the variable can be kept for all runs of the
   *         stylesheet.
   */
  public boolean isRunIndependent ()
  {
    return m_bRunIndependent;
  }

  /**
   * @return The slot of the declaration in the frame of its body. Never <code>null</code>.
   */
  @NonNull
  public VariableSlot getSlot ()
  {
    return m_aSlot;
  }

  /**
   * Get the definition of the variable.
   *
   * @return The definition. Never <code>null</code>.
   */
  @NonNull
  public VariableDef getDefinition ()
  {
    return m_aDef;
  }

  /**
   * Bind the variable lazily in its slot: the value is evaluated in the
   * context of the declaration (with the variables bound before it, not at the
   * first use) when it is first needed. The innermost xsl:try scope of the
   * declaration context is used when the evaluation fails later, so that the
   * dynamic error is wrapped in a {@link LazyVariableException} that carries
   * this scope and is located at the xsl:variable element if it has no
   * location of its own.
   *
   * @param aCtx
   *        The context at the declaration.
   * @return The context for the following siblings, with the variable bound;
   *         the same context unless the variable is the first binding of its
   *         body.
   */
  @NonNull
  public XsltContext bind (@NonNull final XsltContext aCtx)
  {
    // Optimisation: a variable bound to a literal gets the value of the literal itself, which
    // needs no evaluation and is the same object for every binding, so the memo of calls that
    // use it (f:ns($severity)) finds it again
    if (m_aConstant != null)
      return aCtx.withSlotValue (m_aSlot, m_aConstant);
    final LazyValue aValue = new LazyValue (this);
    final XsltContext ret = aCtx.withLazySlotValue (m_aSlot, aValue);
    aValue.m_aCtx = ret;
    return ret;
  }

  @Nullable
  public AbstractXslNode getLocation ()
  {
    return m_aDef.getElement ();
  }
}
