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

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.ast.SeqType;
import com.helger.phoxtrot.xpath.context.VariableSlot;
import com.helger.phoxtrot.xpath.eval.SequenceTypeMatcher;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.compile.XPathExpr;
import com.helger.phoxtrot.xslt.instr.SequenceConstructor;
import com.helger.phoxtrot.xslt.runtime.ContentOutput;
import com.helger.phoxtrot.xslt.runtime.Engine;
import com.helger.phoxtrot.xslt.runtime.SequenceOutput;
import com.helger.phoxtrot.xslt.runtime.XsltContext;
import com.helger.phoxtrot.xslt.tree.XslElement;

/**
 * A compiled xsl:variable, xsl:param or xsl:with-param (XSLT 3.0 section 9):
 * name, value from select or content, required type.
 *
 * @author Philip Helger
 */
@Immutable
public final class VariableDef
{
  /**
   * Where the definition appears. Each kind carries the error code for a
   * value that cannot be converted to the declared type: XTTE0570 for
   * variables, XTTE0590 for parameters (XSLT 3.0 sections 9.1 and 9.2),
   * XTTE0790 for function parameters (an XSLT 2.0 code that XSLT 3.0 no
   * longer lists; stylesheet function arguments are converted by the XPath
   * function call instead).
   */
  public enum EKind
  {
    /** A global xsl:variable */
    GLOBAL_VARIABLE ("XTTE0570"),
    /** A global xsl:param */
    GLOBAL_PARAM ("XTTE0590"),
    /** A local xsl:variable */
    LOCAL_VARIABLE ("XTTE0570"),
    /** An xsl:param of a template */
    TEMPLATE_PARAM ("XTTE0590"),
    /** An xsl:param of a stylesheet function */
    FUNCTION_PARAM ("XTTE0790"),
    /** An xsl:with-param */
    WITH_PARAM ("XTTE0590"),
    /** Parameters of other constructs (xsl:iterate, ...) */
    OTHER_PARAM ("XTTE0590");

    private final String m_sTypeErrorCode;

    EKind (@NonNull final String sTypeErrorCode)
    {
      m_sTypeErrorCode = sTypeErrorCode;
    }

    /**
     * Get the type error code of this kind.
     *
     * @return The error code for a value that does not match the type.
     */
    @NonNull
    public String getTypeErrorCode ()
    {
      return m_sTypeErrorCode;
    }

    /**
     * Check whether this kind is a parameter.
     *
     * @return <code>true</code> for the parameter kinds (global, template,
     *         function and other parameters); xsl:with-param, which supplies a
     *         value, is not a parameter.
     */
    public boolean isParam ()
    {
      return this != GLOBAL_VARIABLE && this != LOCAL_VARIABLE && this != WITH_PARAM;
    }
  }

  private final XslElement m_aElement;
  private final EKind m_eKind;
  private final XdmQName m_aName;
  private final XPathExpr m_aSelect;
  private final SequenceConstructor m_aBody;
  private final SeqType m_aAs;
  private final boolean m_bTunnel;
  private final boolean m_bRequired;
  // The slot of a parameter bound by slot; set once while compiling, null for
  // a definition that is not bound by slot
  private VariableSlot m_aSlot;
  // The slot of the variable if the value is only a reference to a variable bound by slot
  // (select="$v" without content), otherwise null
  private final VariableSlot m_aSelectFrameSlot;

  /**
   * Create a variable or parameter definition.
   *
   * @param aElement
   *        The declaring element. May not be <code>null</code>.
   * @param eKind
   *        The kind of declaration. May not be <code>null</code>.
   * @param aName
   *        The variable name. May not be <code>null</code>.
   * @param aSelect
   *        The select expression, <code>null</code> if none.
   * @param aBody
   *        The sequence constructor, <code>null</code> if none.
   * @param aAs
   *        The declared type, <code>null</code> if none.
   * @param bTunnel
   *        <code>true</code> for tunnel="yes".
   * @param bRequired
   *        <code>true</code> if the parameter must be supplied.
   */
  public VariableDef (@NonNull final XslElement aElement,
                      @NonNull final EKind eKind,
                      @NonNull final XdmQName aName,
                      @Nullable final XPathExpr aSelect,
                      @Nullable final SequenceConstructor aBody,
                      @Nullable final SeqType aAs,
                      final boolean bTunnel,
                      final boolean bRequired)
  {
    m_aElement = aElement;
    m_eKind = eKind;
    m_aName = aName;
    m_aSelect = aSelect;
    m_aBody = aBody;
    m_aAs = aAs;
    m_bTunnel = bTunnel;
    m_bRequired = bRequired;
    m_aSelectFrameSlot = aSelect != null &&
                         (aBody == null || aBody.isEmpty ()) &&
                         aSelect.getExpression () instanceof final IExpr.VarRefExpr aRef ? aSelect.getStaticContext ()
                                                                                                  .getFrameVariable (aRef.name ())
                                                                                         : null;
  }

  /**
   * Get the declaring element.
   *
   * @return The declaring element, never <code>null</code>.
   */
  @NonNull
  public XslElement getElement ()
  {
    return m_aElement;
  }

  /**
   * Get the kind of declaration.
   *
   * @return The kind, never <code>null</code>.
   */
  @NonNull
  public EKind getKind ()
  {
    return m_eKind;
  }

  /**
   * Get the variable name.
   *
   * @return The variable name, never <code>null</code>.
   */
  @NonNull
  public XdmQName getName ()
  {
    return m_aName;
  }

  /**
   * Get the select expression.
   *
   * @return The select expression, <code>null</code> if none.
   */
  @Nullable
  public XPathExpr getSelect ()
  {
    return m_aSelect;
  }

  /**
   * Get the sequence constructor.
   *
   * @return The sequence constructor, <code>null</code> if none.
   */
  @Nullable
  public SequenceConstructor getBody ()
  {
    return m_aBody;
  }

  /**
   * Get the declared type.
   *
   * @return The declared type or <code>null</code> if there is none.
   */
  @Nullable
  public SeqType getAs ()
  {
    return m_aAs;
  }

  /**
   * Get the slot of a parameter bound by slot.
   *
   * @return The slot the parameter is bound in (see
   *         {@link com.helger.phoxtrot.xslt.compile.CompileContext#withVariable(XdmQName)}),
   *         or <code>null</code> if it is not bound by slot.
   */
  @Nullable
  public VariableSlot getSlot ()
  {
    return m_aSlot;
  }

  /**
   * Get the slot of a parameter that must be bound by slot.
   *
   * @return The slot the parameter is bound in.
   * @throws IllegalStateException
   *         if it has none
   */
  @NonNull
  public VariableSlot getSlotOrThrow ()
  {
    if (m_aSlot == null)
      throw new IllegalStateException ("The parameter $" + m_aName.getEQName () + " has no slot");
    return m_aSlot;
  }

  /**
   * @return The slot of the variable whose value this definition takes, if its value is only a
   *         reference to a variable bound by slot (<code>select="$v"</code> without content);
   *         otherwise <code>null</code>.
   */
  @Nullable
  public VariableSlot getSelectFrameSlot ()
  {
    return m_aSelectFrameSlot;
  }

  /**
   * Set the slot of a parameter. Only while compiling.
   *
   * @param aSlot
   *        The slot.
   */
  public void setSlot (@NonNull final VariableSlot aSlot)
  {
    m_aSlot = aSlot;
  }

  /**
   * Check whether this is a tunnel parameter.
   *
   * @return <code>true</code> for tunnel="yes".
   */
  public boolean isTunnel ()
  {
    return m_bTunnel;
  }

  /**
   * Check whether the parameter is required.
   *
   * @return <code>true</code> if the parameter must be supplied: required="yes",
   *         or an <code>as</code> type that does not allow the empty sequence
   *         with no default value.
   */
  public boolean isRequired ()
  {
    return m_bRequired;
  }

  /**
   * Convert a value to the declared type (function conversion rules). Without
   * an <code>as</code> attribute the value is returned unchanged.
   *
   * @param aValue
   *        Value.
   * @param aCtx
   *        Context.
   * @return The converted value.
   * @throws com.helger.phoxtrot.xpath.XPathException
   *         with the type error code of the kind.
   */
  @NonNull
  public XdmSequence convert (@NonNull final XdmSequence aValue, @NonNull final XsltContext aCtx)
  {
    if (m_aAs == null)
      return aValue;
    // XSLT 3.0 section 5.2: the function conversion rules without XPath 1.0 compatibility mode
    return SequenceTypeMatcher.convert (aValue, m_aAs, aCtx.getDynamicContext (), m_eKind.getTypeErrorCode (), false);
  }

  /**
   * Evaluate the value from select or content (for a parameter: its default
   * value) and convert it to the declared type (XSLT 3.0 section 9.3). The
   * select expression is evaluated in the given context. A non-empty
   * sequence constructor runs in temporary output state; with an
   * <code>as</code> attribute it yields the constructed sequence, without one
   * a new document node (a temporary tree, section 9.4) whose base URI is the
   * static base URI of the declaration. With neither select nor content the
   * value is the empty sequence if <code>as</code> is given, else the
   * zero-length string.
   *
   * @param aCtx
   *        The context of the definition.
   * @return The value.
   * @throws com.helger.phoxtrot.xpath.XPathException
   *         if the evaluation fails or, with the type error code of the kind,
   *         if the value does not match the declared type.
   */
  @NonNull
  public XdmSequence evaluate (@NonNull final XsltContext aCtx)
  {
    final XdmSequence aValue;
    if (m_aSelect != null)
      aValue = m_aSelect.evaluate (aCtx);
    else
      if (m_aBody != null && !m_aBody.isEmpty ())
      {
        // A sequence constructor body is evaluated in temporary output state
        final XsltContext aBodyCtx = Engine.withTemporaryOutputState (aCtx);
        if (m_aAs != null)
        {
          final SequenceOutput aOut = new SequenceOutput ();
          m_aBody.execute (aBodyCtx, aOut);
          aValue = aOut.getSequence ();
        }
        else
        {
          // A temporary tree (XSLT 3.0 section 9.4)
          final IXdmNode aDoc = IXdmNode.createDocument ();
          final String sBase = m_aElement.getStaticBaseUri ();
          if (sBase != null)
            aDoc.setBaseUri (sBase);
          final ContentOutput aOut = new ContentOutput (aDoc);
          m_aBody.execute (aBodyCtx, aOut);
          aOut.finishTree ();
          aValue = XdmSequence.of (aDoc);
        }
      }
      else
        aValue = m_aAs != null ? XdmSequence.EMPTY : XdmSequence.of (XdmAtomic.string (""));
    return convert (aValue, aCtx);
  }

  @Override
  public String toString ()
  {
    return m_eKind + " $" + m_aName.getEQName ();
  }
}
