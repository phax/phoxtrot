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
package com.helger.phoxtrot.xslt.compile;

import java.math.BigDecimal;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.CommonsLinkedHashSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsOrderedSet;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.ast.SeqType;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.context.VariableFrameLayout;
import com.helger.phoxtrot.xpath.context.VariableSlot;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary;
import com.helger.phoxtrot.xpath.parser.XPathParser;
import com.helger.phoxtrot.xpath.pattern.XsltPattern;
import com.helger.phoxtrot.xpath.pattern.XsltPatternParser;
import com.helger.phoxtrot.xslt.IXsltCompileWarningListener;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompileWarning;
import com.helger.phoxtrot.xslt.XsltException;
import com.helger.phoxtrot.xslt.instr.CoreInstructions;
import com.helger.phoxtrot.xslt.instr.IInstruction;
import com.helger.phoxtrot.xslt.instr.LocalVariable;
import com.helger.phoxtrot.xslt.instr.SequenceConstructor;
import com.helger.phoxtrot.xslt.instr.SortKeyDef;
import com.helger.phoxtrot.xslt.model.CompiledStylesheet;
import com.helger.phoxtrot.xslt.model.VariableDef;
import com.helger.phoxtrot.xslt.stream.StreamabilityIndex;
import com.helger.phoxtrot.xslt.tree.AbstractXslNode;
import com.helger.phoxtrot.xslt.tree.XslElement;
import com.helger.phoxtrot.xslt.tree.XsltNames;

/**
 * The context in which stylesheet elements are compiled: the stylesheet being
 * built and the local variables in scope. Immutable; a construct that brings
 * variables into scope for its content compiles the content with
 * {@link #withVariable(XdmQName)}. This is the main API for instruction
 * compilers.
 *
 * @author Philip Helger
 */
@Immutable
public final class CompileContext
{
  /**
   * One local variable binding in a singly linked list of the local variables
   * in scope, innermost first, with the slot of the declaration in the frame
   * layout of the body (all bindings of one list share one layout). Shared
   * between contexts, never changed.
   */
  @Immutable
  private record Scope (@NonNull XdmQName name, @NonNull VariableSlot slot, @Nullable Scope next)
  {}

  private final StylesheetCompiler m_aCompiler;
  private final Scope m_aScope;
  private final XdmQName m_aHiddenGlobal;

  /**
   * Create a context without a hidden global variable; used by
   * {@link StylesheetCompiler} with a <code>null</code> scope for the global
   * context.
   *
   * @param aCompiler
   *        The compiler of the stylesheet.
   * @param aScope
   *        The local variables in scope, or <code>null</code> for none.
   */
  CompileContext (@NonNull final StylesheetCompiler aCompiler, @Nullable final Scope aScope)
  {
    this (aCompiler, aScope, null);
  }

  private CompileContext (@NonNull final StylesheetCompiler aCompiler,
                          @Nullable final Scope aScope,
                          @Nullable final XdmQName aHiddenGlobal)
  {
    m_aCompiler = aCompiler;
    m_aScope = aScope;
    m_aHiddenGlobal = aHiddenGlobal;
  }

  /**
   * Create a context in which a global variable is hidden.
   *
   * @param aName
   *        A global variable.
   * @return A context in which that global variable is not in scope (a global
   *         variable is not in scope in its own definition).
   */
  @NonNull
  public CompileContext withoutGlobalVariable (@NonNull final XdmQName aName)
  {
    return new CompileContext (m_aCompiler, m_aScope, aName);
  }

  /**
   * Get the compiler of this context.
   *
   * @return The compiler (global stylesheet information).
   */
  @NonNull
  public StylesheetCompiler getCompiler ()
  {
    return m_aCompiler;
  }

  /**
   * Get the stylesheet being compiled.
   *
   * @return The stylesheet being built.
   */
  @NonNull
  public CompiledStylesheet getStylesheet ()
  {
    return m_aCompiler.getStylesheet ();
  }

  /**
   * Get the function library of the stylesheet being compiled.
   *
   * @return The function library. Never <code>null</code>.
   */
  @NonNull
  public FunctionLibrary getFunctionLibrary ()
  {
    return m_aCompiler.getStylesheet ().getFunctionLibrary ();
  }

  /**
   * Bring a local variable into scope. It gets its own slot in the frame
   * layout of the body (a new layout for the first local variable of a body),
   * which the run-time binding must use (see {@link #getVariableSlot(XdmQName)}
   * and {@link com.helger.phoxtrot.xslt.runtime.XsltContext#withSlotValue}).
   *
   * @param aName
   *        Variable name.
   * @return A context in which the variable is in scope as well.
   */
  @NonNull
  public CompileContext withVariable (@NonNull final XdmQName aName)
  {
    final VariableFrameLayout aLayout = m_aScope == null ? new VariableFrameLayout () : m_aScope.slot ().layout ();
    return new CompileContext (m_aCompiler, new Scope (aName, aLayout.allocateSlot (aName), m_aScope), m_aHiddenGlobal);
  }

  /**
   * Look up the slot of a local variable in scope.
   *
   * @param aName
   *        Variable name.
   * @return The slot of the innermost local variable of that name in scope,
   *         or <code>null</code> if there is none.
   */
  @Nullable
  public VariableSlot getVariableSlot (@NonNull final XdmQName aName)
  {
    for (Scope aCur = m_aScope; aCur != null; aCur = aCur.next ())
      if (aCur.name ().equals (aName))
        return aCur.slot ();
    return null;
  }

  /**
   * Look up the slot of a local variable that must be in scope.
   *
   * @param aName
   *        Variable name.
   * @return The slot of the innermost local variable of that name in scope.
   * @throws IllegalStateException
   *         if there is none
   */
  @NonNull
  public VariableSlot getVariableSlotOrThrow (@NonNull final XdmQName aName)
  {
    final VariableSlot ret = getVariableSlot (aName);
    if (ret == null)
      throw new IllegalStateException ("The variable $" + aName.getEQName () + " is not in scope");
    return ret;
  }

  /**
   * Create a context without local variables.
   *
   * @return A context with only the global variables in scope.
   */
  @NonNull
  public CompileContext withGlobalScopeOnly ()
  {
    return m_aScope == null ? this : new CompileContext (m_aCompiler, null, m_aHiddenGlobal);
  }

  /**
   * The names of all variables in scope: the global variable names of the
   * compiler in their order, without the global hidden by
   * {@link #withoutGlobalVariable(XdmQName)}, followed by the local variables
   * from the innermost outwards. A local with the same name as a global does
   * not add a second entry. Package visibility is not applied here (see
   * {@link #createStaticContext(XslElement)}).
   *
   * @return A new mutable set of the names.
   */
  @NonNull
  public ICommonsOrderedSet <XdmQName> getVariablesInScope ()
  {
    final ICommonsOrderedSet <XdmQName> ret = new CommonsLinkedHashSet <> (m_aCompiler.getGlobalVariableNames ());
    if (m_aHiddenGlobal != null)
      ret.remove (m_aHiddenGlobal);
    for (Scope aCur = m_aScope; aCur != null; aCur = aCur.next ())
      ret.add (aCur.name ());
    return ret;
  }

  /**
   * Check whether an element is processed with XSLT 1.0 behaviour.
   *
   * @param aEl
   *        A stylesheet element.
   * @return <code>true</code> if the element is processed with XSLT 1.0
   *         behaviour (XSLT 3.0 section 3.9.1), see
   *         {@link StylesheetCompiler#isXslt10Behaviour(XslElement)}.
   */
  public boolean isXslt10Behaviour (@NonNull final XslElement aEl)
  {
    return m_aCompiler.isXslt10Behaviour (aEl);
  }

  /**
   * Report the XPath 3.0/3.1 constructs of the expressions on an element of
   * version 2.0 (at least 2.0, below 3.0) to the compile warning listener, if
   * {@link XsltCompileOptions#isWarnOnNewerLanguage()} is on. A parse-time
   * setting of the static context only.
   */
  private void _setXPath20Check (@NonNull final StaticContext aStaticCtx, @NonNull final XslElement aEl)
  {
    final XsltCompileOptions aOptions = m_aCompiler.getOptions ();
    final IXsltCompileWarningListener aListener = aOptions.getCompileWarningListener ();
    if (aListener == null || !aOptions.isWarnOnNewerLanguage ())
      return;
    final BigDecimal aVersion = aEl.getEffectiveVersion ();
    if (aVersion.compareTo (XslElement.VERSION_20) < 0 || aVersion.compareTo (XslElement.VERSION_30) >= 0)
      return;
    aStaticCtx.setXPath20WarningListener (aWarning -> aListener.onWarning (new XsltCompileWarning ("XPath 2.0 is promised by version " +
                                                                                                   aVersion.toPlainString () +
                                                                                                   ", but " +
                                                                                                   aWarning.getMessage () +
                                                                                                   " in '" +
                                                                                                   aWarning.expression () +
                                                                                                   "' on " +
                                                                                                   aEl.getName ().getEQName (),
                                                                                                   aEl.getModule ().getUri (),
                                                                                                   aEl.getLine (),
                                                                                                   aEl.getColumn (),
                                                                                                   aWarning)));
  }

  /**
   * Create the XPath static context for expressions on an element: the
   * variables of {@link #getVariablesInScope()}, minus the globals that the
   * package of the element cannot see when several packages are compiled
   * together (XSLT 3.0 section 3.5), the function library and the decimal
   * formats that apply to the element's declaration or package, its
   * namespaces and base URI (via {@link StaticContexts}), and the schema set of
   * the stylesheet. For an element processed with XSLT 1.0 behaviour (see
   * {@link #isXslt10Behaviour(XslElement)}) XPath 1.0 compatibility mode is on
   * (XSLT 3.0 section 5.3.1) and unknown functions outside the standard
   * function namespace are bound to the fallback error function, which raises
   * XTDE1425 when called (section 3.9.1).
   *
   * @param aEl
   *        Element.
   * @return A new XPath static context for expressions on that element.
   */
  @NonNull
  public StaticContext createStaticContext (@NonNull final XslElement aEl)
  {
    final StaticContext ret;
    if (m_aCompiler.getPackages () != null && m_aCompiler.getPackages ().isMultiPackage ())
    {
      // Each package sees its own subset of the globals
      final ICommonsOrderedSet <XdmQName> aVariables = getVariablesInScope ();
      aVariables.removeIf (x -> m_aCompiler.isGlobalVariableHidden (aEl, x));
      ret = StaticContexts.create (aEl,
                                   m_aCompiler.getFunctionLibraryFor (aEl),
                                   aVariables,
                                   m_aCompiler.getDefaultDecimalFormat (aEl),
                                   m_aCompiler.getDecimalFormats (aEl));
    }
    else
    {
      // The locals are declared one by one, the globals as the set all static
      // contexts share instead of a copy per expression (a stylesheet with
      // hundreds of globals and thousands of expressions spent most of its
      // compilation copying them)
      final ICommonsList <XdmQName> aLocals = new CommonsArrayList <> ();
      for (Scope aCur = m_aScope; aCur != null; aCur = aCur.next ())
        aLocals.add (aCur.name ());
      ret = StaticContexts.create (aEl,
                                   m_aCompiler.getFunctionLibraryFor (aEl),
                                   aLocals,
                                   m_aCompiler.getDefaultDecimalFormat (aEl),
                                   m_aCompiler.getDecimalFormats (aEl));
      ret.declareSharedVariables (m_aCompiler.getGlobalVariableNameSnapshot (), m_aHiddenGlobal);
    }
    // The locals are bound by slot; innermost first, so that a shadowing one
    // wins
    for (Scope aCur = m_aScope; aCur != null; aCur = aCur.next ())
      ret.declareFrameVariable (aCur.slot ());
    ret.setSchemaSet (m_aCompiler.getStylesheet ().getSchemaSet ());
    if (isXslt10Behaviour (aEl))
      ret.setXPath10Compatibility (true).setUnknownFunctionErrorCode ("XTDE1425");
    _setXPath20Check (ret, aEl);
    // A later change of a run-time field drops the identity again
    ret.internRunTimeIdentity (m_aCompiler.getRunTimeIdentities ());
    return ret;
  }

  /**
   * Compile an XPath expression written on an element with a new static
   * context from {@link #createStaticContext(XslElement)}, for a text value
   * template without XPath 1.0 compatibility mode and without the fallback
   * error function. When the compiler collects a {@link StreamabilityIndex},
   * the parsed expression is recorded in it.
   *
   * @param aEl
   *        The element (namespaces, base URI, ...).
   * @param aAttrName
   *        The name of the attribute the expression belongs to (for the trace
   *        listener), <code>null</code> for a text value template.
   * @param sExpr
   *        The expression text.
   * @param bTextValueTemplate
   *        <code>true</code> for an expression of a text value template, which
   *        is always compiled without XPath 1.0 compatibility mode (XSLT 3.0
   *        section 3.9.1).
   * @return The compiled expression.
   * @throws XsltException
   *         the static error of the parser, located at the element
   */
  @NonNull
  private XPathExpr _compileExpression (@NonNull final XslElement aEl,
                                        @Nullable final XdmQName aAttrName,
                                        @NonNull final String sExpr,
                                        final boolean bTextValueTemplate)
  {
    try
    {
      final StaticContext aSC = createStaticContext (aEl);
      if (bTextValueTemplate)
        aSC.setXPath10Compatibility (false).setUnknownFunctionErrorCode (null).internRunTimeIdentity (m_aCompiler.getRunTimeIdentities ());
      final IExpr aExpr = XPathParser.parse (sExpr, aSC);
      final StreamabilityIndex aIndex = m_aCompiler.getStreamabilityIndex ();
      if (aIndex != null)
        aIndex.addExpression (aEl, sExpr, aExpr);
      final XPathExpr ret = new XPathExpr (sExpr, aExpr, aSC, aEl, aAttrName);
      m_aCompiler.noteCompiledExpression (ret);
      return ret;
    }
    catch (final XPathException ex)
    {
      throw XsltException.locate (ex, aEl);
    }
  }

  /**
   * Compile an XPath expression written on an element with a new static
   * context from {@link #createStaticContext(XslElement)}. When the compiler
   * collects a {@link StreamabilityIndex}, the parsed expression is recorded in
   * it for the streamability check at the end of compilation.
   *
   * @param aEl
   *        The element (namespaces, base URI, ...).
   * @param sAttr
   *        The name (no namespace) of the attribute the expression belongs to,
   *        also when it is the default of an absent attribute (for the trace
   *        listener).
   * @param sExpr
   *        The expression text.
   * @return The compiled expression.
   * @throws XsltException
   *         the static error of the parser (for example XPST0003, XPST0008),
   *         located at the element
   */
  @NonNull
  public XPathExpr compileExpression (@NonNull final XslElement aEl,
                                      @NonNull final String sAttr,
                                      @NonNull final String sExpr)
  {
    return _compileExpression (aEl, new XdmQName (sAttr), sExpr, false);
  }

  /**
   * Compile the expression of a required attribute.
   *
   * @param aEl
   *        Element.
   * @param sAttr
   *        Attribute name (no namespace).
   * @return The compiled expression of a required attribute.
   * @throws XsltException
   *         XTSE0010 if the attribute is missing
   */
  @NonNull
  public XPathExpr compileRequiredExpression (@NonNull final XslElement aEl, @NonNull final String sAttr)
  {
    final String s = aEl.getAttr (sAttr);
    if (s == null)
      throw XsltException.at (aEl, "XTSE0010", "xsl:" + aEl.getLocalName () + " requires the attribute " + sAttr);
    return compileExpression (aEl, sAttr, s);
  }

  /**
   * Compile the expression of an optional attribute.
   *
   * @param aEl
   *        Element.
   * @param sAttr
   *        Attribute name (no namespace).
   * @return The compiled expression or <code>null</code> if the attribute is
   *         missing.
   */
  @Nullable
  public XPathExpr compileOptionalExpression (@NonNull final XslElement aEl, @NonNull final String sAttr)
  {
    final String s = aEl.getAttr (sAttr);
    return s == null ? null : compileExpression (aEl, sAttr, s);
  }

  /**
   * Split the template text into fixed text and expression parts with
   * {@link AvtParser#split(String)} and compile each expression part with
   * {@link #compileExpression(XslElement, String, String)}; fixed text parts
   * are kept as strings.
   *
   * @param aEl
   *        The element for the static context and error location.
   * @param aAttrName
   *        The name of the attribute of an attribute value template,
   *        <code>null</code> for a text value template.
   * @param sText
   *        The template text.
   * @param bTvt
   *        <code>true</code> for a text value template, <code>false</code> for
   *        an attribute value template.
   * @return The compiled template.
   * @throws XsltException
   *         for a syntax error in the template (unmatched curly bracket) or
   *         in one of its expressions, located at the element
   */
  @NonNull
  private Avt _compileAvt (@NonNull final XslElement aEl,
                           @Nullable final XdmQName aAttrName,
                           @NonNull final String sText,
                           final boolean bTvt)
  {
    final ICommonsList <Object> aParts;
    try
    {
      aParts = AvtParser.split (sText);
    }
    catch (final XPathException ex)
    {
      throw XsltException.locate (ex, aEl);
    }
    final ICommonsList <Object> aCompiled = new CommonsArrayList <> ();
    for (final Object aPart : aParts)
      if (aPart instanceof final AvtParser.ExprPart aExpr)
        aCompiled.add (_compileExpression (aEl, aAttrName, aExpr.text (), bTvt));
      else
        aCompiled.add (aPart);
    return new Avt (aCompiled, bTvt);
  }

  /**
   * Compile an attribute value template.
   *
   * @param aEl
   *        The element for the static context.
   * @param aAttrName
   *        The name of the attribute (for the trace listener), also when the
   *        template is the default of an absent attribute.
   * @param sText
   *        The template text.
   * @return The compiled template.
   */
  @NonNull
  public Avt compileAvt (@NonNull final XslElement aEl, @NonNull final XdmQName aAttrName, @NonNull final String sText)
  {
    return _compileAvt (aEl, aAttrName, sText, false);
  }

  /**
   * Compile an attribute value template of an attribute without namespace.
   *
   * @param aEl
   *        The element for the static context.
   * @param sAttr
   *        The name (no namespace) of the attribute (for the trace listener),
   *        also when the template is the default of an absent attribute.
   * @param sText
   *        The template text.
   * @return The compiled template.
   */
  @NonNull
  public Avt compileAvt (@NonNull final XslElement aEl, @NonNull final String sAttr, @NonNull final String sText)
  {
    return compileAvt (aEl, new XdmQName (sAttr), sText);
  }

  /**
   * Compile a text value template (XSLT 3.0 section 5.6.2).
   *
   * @param aEl
   *        The element for the static context.
   * @param sText
   *        The text.
   * @return The compiled template.
   */
  @NonNull
  public Avt compileTextValueTemplate (@NonNull final XslElement aEl, @NonNull final String sText)
  {
    return _compileAvt (aEl, null, sText, true);
  }

  /**
   * Compile the attribute value template of an optional attribute.
   *
   * @param aEl
   *        Element.
   * @param sAttr
   *        Attribute name (no namespace).
   * @return The compiled AVT or <code>null</code> if the attribute is
   *         missing.
   */
  @Nullable
  public Avt compileOptionalAvt (@NonNull final XslElement aEl, @NonNull final String sAttr)
  {
    final String s = aEl.getAttr (sAttr);
    return s == null ? null : compileAvt (aEl, sAttr, s);
  }

  /**
   * Compile a pattern (XSLT 3.0 section 5.5); only global variables are in
   * scope, as a pattern cannot see local variables. When the compiler
   * collects a {@link StreamabilityIndex}, the parsed pattern is recorded in
   * it.
   *
   * @param aEl
   *        Element.
   * @param sPattern
   *        Pattern text.
   * @return The compiled pattern.
   * @throws XsltException
   *         for a syntax or static error of the pattern, located at the
   *         element
   */
  @NonNull
  public CompiledPattern compilePattern (@NonNull final XslElement aEl, @NonNull final String sPattern)
  {
    try
    {
      final StaticContext aSC = withGlobalScopeOnly ().createStaticContext (aEl);
      final XsltPattern aPattern = XsltPatternParser.parse (sPattern, aSC);
      final StreamabilityIndex aIndex = m_aCompiler.getStreamabilityIndex ();
      if (aIndex != null)
        aIndex.addPattern (aEl, sPattern, aPattern);
      return new CompiledPattern (aPattern, aSC);
    }
    catch (final XPathException ex)
    {
      throw XsltException.locate (ex, aEl);
    }
  }

  /**
   * Parse a sequence type written on an element.
   *
   * @param aEl
   *        Element.
   * @param sType
   *        A SequenceType.
   * @return The parsed type; it is also recorded in the
   *         {@link StreamabilityIndex} of the compiler if there is one.
   * @throws XsltException
   *         for a syntax or static error (for example an unknown type),
   *         located at the element
   */
  @NonNull
  public SeqType compileSequenceType (@NonNull final XslElement aEl, @NonNull final String sType)
  {
    try
    {
      final SeqType ret = XPathParser.parseSequenceType (sType, createStaticContext (aEl));
      final StreamabilityIndex aIndex = m_aCompiler.getStreamabilityIndex ();
      if (aIndex != null)
        aIndex.addSequenceType (aEl, sType, ret);
      return ret;
    }
    catch (final XPathException ex)
    {
      throw XsltException.locate (ex, aEl);
    }
  }

  /**
   * Resolve a QName-valued attribute.
   *
   * @param aEl
   *        Element.
   * @param sAttr
   *        Attribute name.
   * @param bUseDefaultNamespace
   *        <code>true</code> if an unprefixed name is in the default
   *        namespace.
   * @return The name or <code>null</code> if the attribute is missing.
   * @throws XsltException
   *         XTSE0020 for an invalid name, XTSE0280 for an unbound prefix
   */
  @Nullable
  public XdmQName resolveQNameAttr (@NonNull final XslElement aEl, @NonNull final String sAttr, final boolean bUseDefaultNamespace)
  {
    final String s = aEl.getAttr (sAttr);
    if (s == null)
      return null;
    return resolveQName (aEl, s, bUseDefaultNamespace);
  }

  /**
   * Resolve a lexical QName or EQName (leading and trailing whitespace is
   * ignored) against the in-scope namespaces of an element.
   *
   * @param aEl
   *        Element.
   * @param sLexical
   *        The name.
   * @param bUseDefaultNamespace
   *        <code>true</code> if an unprefixed name is in the default
   *        namespace.
   * @return The resolved name.
   * @throws XsltException
   *         XTSE0020 for an invalid name, XTSE0280 for an unbound prefix
   */
  @NonNull
  public XdmQName resolveQName (@NonNull final XslElement aEl, @NonNull final String sLexical, final boolean bUseDefaultNamespace)
  {
    final String s = sLexical.trim ();
    if (!XsltNames.isEQName (s))
      throw XsltException.at (aEl, "XTSE0020", "'" + sLexical + "' is not a valid QName");
    final XdmQName ret = aEl.resolveQName (s, bUseDefaultNamespace);
    if (ret == null)
      throw XsltException.at (aEl, "XTSE0280", "The prefix of '" + sLexical + "' is not bound");
    return ret;
  }

  /**
   * Text value templates (XSLT 3.0 section 5.6.2): for an element the lookup
   * starts at the element itself, for a text node at its parent; a node
   * without a parent element never expands text.
   *
   * @param aNode
   *        A stylesheet node.
   * @return <code>true</code> if text value templates are enabled for it
   *         ([xsl:]expand-text of the nearest ancestor that has one).
   */
  public static boolean isExpandText (@NonNull final AbstractXslNode aNode)
  {
    final XslElement aStart = aNode instanceof final XslElement aEl ? aEl : aNode.getParent ();
    if (aStart == null)
      return false;
    final String s = aStart.getInheritedStandardAttr ("expand-text");
    return s != null && XsltNames.isXsltTrue (s);
  }

  /**
   * Compile a sequence constructor.
   *
   * @param aParent
   *        The element containing it (location).
   * @param aChildren
   *        The children forming it.
   * @return The compiled sequence constructor.
   */
  @NonNull
  public SequenceConstructor compileSequenceConstructor (@NonNull final XslElement aParent,
                                                         @NonNull final List <AbstractXslNode> aChildren)
  {
    return CoreInstructions.compileSequenceConstructor (this, aParent, aChildren);
  }

  /**
   * Compile the content of an element, leaving out xsl:param, xsl:sort and
   * xsl:with-param children, and xsl:context-item children of xsl:template
   * (under any other parent an xsl:context-item is compiled like other
   * content).
   *
   * @param aEl
   *        The element.
   * @return The compiled sequence constructor.
   */
  @NonNull
  public SequenceConstructor compileContent (@NonNull final XslElement aEl)
  {
    final ICommonsList <AbstractXslNode> aChildren = new CommonsArrayList <> ();
    for (final AbstractXslNode aNode : aEl.getChildren ())
    {
      if (aNode instanceof final XslElement aChild && aChild.isXsl ())
      {
        final String sLocal = aChild.getLocalName ();
        if ("param".equals (sLocal) ||
            "sort".equals (sLocal) ||
            "with-param".equals (sLocal) ||
            ("context-item".equals (sLocal) && aEl.isXsl ("template")))
          continue;
      }
      aChildren.add (aNode);
    }
    return compileSequenceConstructor (aEl, aChildren);
  }

  /**
   * Compile an xsl:variable or xsl:param and collect the expressions it compiles (for
   * {@link FunctionPurity#decideInvariantVariables}).
   *
   * @param aEl
   *        The element.
   * @param eKind
   *        What kind of definition it is.
   * @param aExprs
   *        The list that receives the compiled expressions.
   * @return The compiled definition.
   */
  @NonNull
  public VariableDef compileVariableCollecting (@NonNull final XslElement aEl,
                                                final VariableDef.@NonNull EKind eKind,
                                                @NonNull final ICommonsList <XPathExpr> aExprs)
  {
    return m_aCompiler.compileCollecting (aExprs, () -> compileVariable (aEl, eKind));
  }

  /**
   * Note a compiled local variable for the decision at the end of the compilation whether its
   * value is the same within a transformation.
   *
   * @param aVariable
   *        The local variable.
   */
  public void registerLocalVariable (@NonNull final LocalVariable aVariable)
  {
    m_aCompiler.registerLocalVariable (aVariable);
  }

  /**
   * Compile an instruction element (XSLT instruction, extension instruction or
   * literal result element).
   *
   * @param aEl
   *        The element.
   * @return The instruction or <code>null</code> if the registered
   *         instruction compiler of the XSLT element returns none (the element
   *         contributes nothing at run time).
   * @throws XsltException
   *         XTSE0010 for an XSLT element that is no instruction here or not
   *         supported and has no xsl:fallback child
   */
  @Nullable
  public IInstruction compileInstruction (@NonNull final XslElement aEl)
  {
    return CoreInstructions.compileInstruction (this, aEl);
  }

  /**
   * Compile xsl:variable, xsl:param or xsl:with-param.
   *
   * @param aEl
   *        The element.
   * @param eKind
   *        What kind of definition it is.
   * @return The compiled definition.
   */
  @NonNull
  public VariableDef compileVariable (@NonNull final XslElement aEl, final VariableDef.@NonNull EKind eKind)
  {
    return CoreInstructions.compileVariable (this, aEl, eKind);
  }

  /**
   * Compile the xsl:with-param children of an instruction.
   *
   * @param aEl
   *        The instruction (xsl:apply-templates, xsl:call-template, ...).
   * @return Its xsl:with-param children, compiled.
   */
  @NonNull
  public ICommonsList <VariableDef> compileWithParams (@NonNull final XslElement aEl)
  {
    final ICommonsList <VariableDef> ret = new CommonsArrayList <> ();
    for (final XslElement aChild : aEl.getXslChildren ("with-param"))
      ret.add (compileVariable (aChild, VariableDef.EKind.WITH_PARAM));
    return ret;
  }

  /**
   * Compile the xsl:sort children of an instruction.
   *
   * @param aEl
   *        The instruction (xsl:for-each, xsl:apply-templates,
   *        xsl:perform-sort, xsl:for-each-group, ...).
   * @return Its xsl:sort children, compiled.
   */
  @NonNull
  public ICommonsList <SortKeyDef> compileSortKeys (@NonNull final XslElement aEl)
  {
    final ICommonsList <SortKeyDef> ret = new CommonsArrayList <> ();
    for (final XslElement aChild : aEl.getXslChildren ("sort"))
      ret.add (SortKeyDef.compile (this, aChild));
    return ret;
  }
}
