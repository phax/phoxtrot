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

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.ast.ExprWalker;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.context.VariableSlot;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary.FunctionDef;
import com.helger.phoxtrot.xpath.fn.IXPathFunction;
import com.helger.phoxtrot.xslt.instr.LocalVariable;
import com.helger.phoxtrot.xslt.model.UserFunction;
import com.helger.phoxtrot.xslt.tree.AbstractXslNode;
import com.helger.phoxtrot.xslt.tree.XslElement;
import com.helger.phoxtrot.xslt.tree.XslText;

/**
 * Decides which stylesheet functions are pure (see {@link IXPathFunction#isDeterministic()}): for
 * the same arguments the same value everywhere within a transformation, no side effects, no new
 * nodes. It fails closed:
 * <ul>
 * <li>The body may only consist of <code>xsl:sequence</code> (with <code>select</code>, or with
 * content of the same kind), <code>xsl:variable</code> with <code>select</code> and without content
 * (content would build a temporary tree), <code>xsl:choose</code>/<code>xsl:when</code>/
 * <code>xsl:otherwise</code> and <code>xsl:if</code>; no literal result element, no text (except
 * whitespace that is stripped), no other instruction (node construction, <code>xsl:message</code>,
 * <code>xsl:result-document</code>, ...).</li>
 * <li>Every expression of the body must pass
 * {@link ExprWalker#isDeterminedByContextItem(IExpr, java.util.function.Predicate, java.util.function.Predicate)}:
 * static calls only of the listed built-in functions (resolving to the implementation of the
 * shared default library) or of other pure functions; no function items, dynamic calls or
 * lookups. The body of a stylesheet function has no focus, so a focus-dependent expression only
 * raises an error, which is never kept.</li>
 * <li>A function that calls itself, directly or through other functions, is not pure (the walk does
 * not look for a fixpoint).</li>
 * </ul>
 *
 * @author Philip Helger
 */
@Immutable
public final class FunctionPurity
{
  /** The maximum length of a chain of calls that is followed. */
  private static final int MAX_DEPTH = 256;

  /**
   * The listed built-in functions whose value is the same within a run but not between runs (the
   * implicit timezone and the default language are recorded with a kept value instead).
   */
  private static final Set <String> RUN_DEPENDENT_FUNCTIONS = Set.of ("current-dateTime", "current-date", "current-time");

  @PresentForCodeCoverage
  private static final FunctionPurity INSTANCE = new FunctionPurity ();

  private FunctionPurity ()
  {}

  /** @return <code>true</code> for an instruction of the body of a pure function. */
  private static boolean _isPureInstruction (@NonNull final XslElement aEl)
  {
    if (!aEl.isXsl ())
      return false;
    return switch (aEl.getLocalName ())
    {
      case "sequence" -> true;
      // Content would build a temporary tree
      case "variable" -> aEl.hasAttr ("select") && aEl.getChildren ().isEmpty ();
      case "choose", "when", "otherwise", "if" -> true;
      default -> false;
    };
  }

  /**
   * @return <code>true</code> if the children of an element (and their descendants) are only the
   *         instructions of a pure function or, with <code>bMaps</code>, also
   *         <code>xsl:map</code> and <code>xsl:map-entry</code>, and whitespace that is stripped.
   *         Works iteratively.
   */
  private static boolean _hasPureContent (@NonNull final XslElement aParent, final boolean bMaps)
  {
    final ArrayDeque <AbstractXslNode> aStack = new ArrayDeque <> ();
    for (final AbstractXslNode aChild : aParent.getChildren ())
      if (!(aChild instanceof final XslElement aEl && aEl.isXsl ("param")))
        aStack.push (aChild);
    while (!aStack.isEmpty ())
    {
      final AbstractXslNode aNode = aStack.pop ();
      if (aNode instanceof final XslText aText)
      {
        // Whitespace that is not stripped is a text node of the result
        if (!aText.isWhitespaceOnly () || aText.isXmlSpacePreserve ())
          return false;
      }
      else
        if (aNode instanceof final XslElement aEl)
        {
          if (!_isPureInstruction (aEl) && !(bMaps && (aEl.isXsl ("map") || aEl.isXsl ("map-entry"))))
            return false;
          for (final AbstractXslNode aChild : aEl.getChildren ())
            aStack.push (aChild);
        }
        else
          return false;
    }
    return true;
  }

  /**
   * Check the structure of the value of a local xsl:variable, without its expressions: a select
   * expression without content, or content with an <code>as</code> attribute (without one it
   * would build a temporary tree, a new node on every evaluation) made only of the instructions of
   * a pure function, <code>xsl:map</code> and <code>xsl:map-entry</code>.
   *
   * @param aVariable
   *        The xsl:variable element.
   * @return <code>true</code> if the value can be the same everywhere in a transformation, as far
   *         as its structure tells.
   */
  public static boolean isInvariantVariableStructure (@NonNull final XslElement aVariable)
  {
    if (!aVariable.isXsl ("variable"))
      return false;
    if (aVariable.hasAttr ("select"))
      return aVariable.getChildren ().isEmpty ();
    return aVariable.hasAttr ("as") && _hasPureContent (aVariable, true);
  }

  /**
   * Check the structure of the body of a stylesheet function, without its expressions. Works
   * iteratively.
   *
   * @param aFunction
   *        The xsl:function element.
   * @return <code>true</code> if the body consists only of the instructions of a pure function.
   */
  public static boolean isPureStructure (@NonNull final XslElement aFunction)
  {
    return _hasPureContent (aFunction, false);
  }


  /**
   * @return <code>true</code> if a static call resolves, in the given library, to the
   *         implementation of the shared default library.
   */
  private static boolean _isBuiltIn (final IExpr.@NonNull FunctionCallExpr aCall, @NonNull final FunctionLibrary aLib)
  {
    final int nArity = aCall.args ().size ();
    final FunctionDef aDef = aCall.site ().getFunction (aLib, aCall.name (), nArity);
    if (aDef == null)
      return false;
    final FunctionDef aDefault = FunctionLibrary.getDefault ().getFunction (aCall.name (), nArity);
    return aDefault != null && aDefault.getImpl () == aDef.getImpl ();
  }

  /**
   * @return <code>true</code> if a static call resolves to a built-in function (see
   *         {@link #_isBuiltIn(IExpr.FunctionCallExpr, FunctionLibrary)}) whose value is the same in
   *         every run. Fails closed on the local name only.
   */
  private static boolean _isRunIndependentBuiltIn (final IExpr.@NonNull FunctionCallExpr aCall,
                                                   @NonNull final FunctionLibrary aLib)
  {
    return !RUN_DEPENDENT_FUNCTIONS.contains (aCall.name ().localName ()) && _isBuiltIn (aCall, aLib);
  }

  /**
   * @return <code>true</code> if an expression references a variable that is neither a local
   *         variable or parameter of the stylesheet (a frame variable) nor unknown to its static
   *         context (a variable the expression binds itself): a global variable or parameter, whose
   *         value can differ between runs. A name the expression binds that is also the name of a
   *         global variable counts as a reference to it (fails closed).
   */
  private static boolean _referencesGlobalVariable (@NonNull final XPathExpr aExpr)
  {
    final StaticContext aStatic = aExpr.getStaticContext ();
    for (final XdmQName aName : ExprWalker.getAllVariableReferences (aExpr.getExpression ()))
      if (aStatic.getFrameVariable (aName) == null && aStatic.isVariableDeclared (aName))
        return true;
    return false;
  }

  /**
   * Decide whether one pure function is run-independent: its body references no global variable
   * or parameter, calls none of {@link #RUN_DEPENDENT_FUNCTIONS} and calls only built-in functions
   * and other run-independent stylesheet functions (no extension function, which only promises the
   * same value within one run).
   *
   * @param aFunction
   *        The function.
   * @param aDecided
   *        The functions decided so far, with the functions being decided as <code>false</code>.
   * @param nDepth
   *        The number of functions being decided, limited by {@link #MAX_DEPTH}.
   * @return <code>true</code> if the function is run-independent.
   */
  private static boolean _isRunIndependentRecursive (@NonNull final UserFunction aFunction,
                                                     @NonNull final Map <UserFunction, Boolean> aDecided,
                                                     final int nDepth)
  {
    final Boolean aKnown = aDecided.get (aFunction);
    if (aKnown != null)
      return aKnown.booleanValue ();
    final List <XPathExpr> aExprs = aFunction.getBodyExpressions ();
    if (!aFunction.isDeterministic () || aExprs == null || nDepth > MAX_DEPTH)
    {
      aDecided.put (aFunction, Boolean.FALSE);
      return false;
    }
    aDecided.put (aFunction, Boolean.FALSE);
    boolean bRunIndependent = true;
    for (final XPathExpr aExpr : aExprs)
    {
      if (!_isRunIndependentExpr (aExpr, x -> _isRunIndependentRecursive (x, aDecided, nDepth + 1)))
      {
        bRunIndependent = false;
        break;
      }
    }
    aDecided.put (aFunction, Boolean.valueOf (bRunIndependent));
    return bRunIndependent;
  }

  /**
   * @return <code>true</code> if a determined expression (see
   *         {@link ExprWalker#isDeterminedByContextItem(IExpr, java.util.function.Predicate, java.util.function.Predicate)})
   *         references no global variable and calls only run-independent built-in functions and
   *         the stylesheet functions the predicate accepts.
   */
  private static boolean _isRunIndependentExpr (@NonNull final XPathExpr aExpr,
                                                @NonNull final Predicate <UserFunction> aRunIndependentFunction)
  {
    if (_referencesGlobalVariable (aExpr))
      return false;
    final FunctionLibrary aLib = aExpr.getStaticContext ().getFunctionLibrary ();
    return ExprWalker.isDeterminedByContextItem (aExpr.getExpression (),
                                                 x -> _isRunIndependentBuiltIn (x, aLib),
                                                 x -> {
                                                   final FunctionDef aDef = x.site ()
                                                                             .getFunction (aLib, x.name (), x.args ().size ());
                                                   return aDef != null &&
                                                          aDef.getImpl () instanceof final UserFunction aCalled &&
                                                          aRunIndependentFunction.test (aCalled);
                                                 });
  }

  /**
   * Decide whether one function is pure.
   *
   * @param aFunction
   *        The function.
   * @param aDecided
   *        The functions decided so far, with the functions being decided (on the stack of this
   *        walk) as <code>false</code>, so that a recursion counts as not pure.
   * @param nDepth
   *        The number of functions being decided; beyond {@link #MAX_DEPTH} a function counts as
   *        not pure, so that a long chain of calls cannot exhaust the stack.
   * @return <code>true</code> if the function is pure.
   */
  private static boolean _isPureRecursive (@NonNull final UserFunction aFunction,
                                           @NonNull final Map <UserFunction, Boolean> aDecided,
                                           final int nDepth)
  {
    final Boolean aKnown = aDecided.get (aFunction);
    if (aKnown != null)
      return aKnown.booleanValue ();
    final List <XPathExpr> aExprs = aFunction.getBodyExpressions ();
    if (aExprs == null || nDepth > MAX_DEPTH)
    {
      aDecided.put (aFunction, Boolean.FALSE);
      return false;
    }
    // While it is decided, a call of itself counts as not pure
    aDecided.put (aFunction, Boolean.FALSE);
    boolean bPure = true;
    for (final XPathExpr aExpr : aExprs)
    {
      final FunctionLibrary aLib = aExpr.getStaticContext ().getFunctionLibrary ();
      bPure = ExprWalker.isDeterminedByContextItem (aExpr.getExpression (), x -> _isBuiltIn (x, aLib), x -> {
        final FunctionDef aDef = x.site ().getFunction (aLib, x.name (), x.args ().size ());
        if (aDef == null)
          return false;
        final IXPathFunction aImpl = aDef.getImpl ();
        if (aImpl instanceof final UserFunction aCalled)
          return _isPureRecursive (aCalled, aDecided, nDepth + 1);
        return aImpl.isDeterministic ();
      });
      if (!bPure)
        break;
    }
    aDecided.put (aFunction, Boolean.valueOf (bPure));
    return bPure;
  }

  /**
   * Decide for the local variables of a compilation whether their value is the same everywhere
   * within a transformation, and set the result ({@link LocalVariable#setInvariant(boolean)}):
   * the structure must pass {@link #isInvariantVariableStructure(XslElement)}, and every expression
   * of the value must be focus-independent
   * ({@link ExprWalker#isFocusIndependent(IExpr, java.util.function.Predicate, java.util.function.Predicate)}:
   * the listed built-in functions and pure functions only) and reference no local variable or
   * parameter other than one bound to a literal (global variables and parameters, and the
   * variables an expression binds itself, are the same within a transformation). A variable bound
   * to a literal is left as it is. An invariant variable is also run-independent
   * ({@link LocalVariable#setRunIndependent(boolean)}, its value kept for all runs of the
   * stylesheet) if its expressions reference no global variable or parameter and call none of
   * {@link #RUN_DEPENDENT_FUNCTIONS} and no stylesheet function that is not run-independent. Called
   * once at the end of the compilation, after {@link #decide(List)}.
   *
   * @param aVariables
   *        The local variables.
   */
  public static void decideInvariantVariables (@NonNull final List <LocalVariable> aVariables)
  {
    final Map <VariableSlot, LocalVariable> aBySlot = new HashMap <> ();
    for (final LocalVariable aVariable : aVariables)
      aBySlot.put (aVariable.getSlot (), aVariable);
    for (final LocalVariable aVariable : aVariables)
    {
      final List <XPathExpr> aExprs = aVariable.getValueExpressions ();
      if (aExprs == null || aVariable.isConstant ())
        continue;
      boolean bInvariant = true;
      for (final XPathExpr aExpr : aExprs)
      {
        final StaticContext aStatic = aExpr.getStaticContext ();
        final FunctionLibrary aLib = aStatic.getFunctionLibrary ();
        if (!ExprWalker.isFocusIndependent (aExpr.getExpression (), x -> _isBuiltIn (x, aLib), x -> {
          final FunctionDef aDef = x.site ().getFunction (aLib, x.name (), x.args ().size ());
          return aDef != null && aDef.getImpl ().isDeterministic ();
        }))
        {
          bInvariant = false;
          break;
        }
        for (final XdmQName aName : ExprWalker.getAllVariableReferences (aExpr.getExpression ()))
        {
          // A local variable or parameter of the stylesheet: only one bound to a literal
          final VariableSlot aSlot = aStatic.getFrameVariable (aName);
          if (aSlot != null)
          {
            final LocalVariable aRef = aBySlot.get (aSlot);
            if (aRef == null || !aRef.isConstant ())
            {
              bInvariant = false;
              break;
            }
          }
        }
        if (!bInvariant)
          break;
      }
      aVariable.setInvariant (bInvariant);
      if (bInvariant)
      {
        // The value is focus-independent (checked above); the walk only adds the stricter
        // conditions on variables and calls
        boolean bRunIndependent = true;
        for (final XPathExpr aExpr : aExprs)
          if (!_isRunIndependentExpr (aExpr, UserFunction::isRunIndependent))
          {
            bRunIndependent = false;
            break;
          }
        aVariable.setRunIndependent (bRunIndependent);
      }
      else
        aVariable.setRunIndependent (false);
    }
  }

  /**
   * Decide for all stylesheet functions of a compilation whether they are pure, and set the
   * result ({@link UserFunction#setDeterministic(boolean)}), then whether the pure ones are
   * run-independent ({@link UserFunction#setRunIndependent(boolean)}). Called once at the end of
   * the compilation, when the function libraries are complete.
   *
   * @param aFunctions
   *        The functions.
   */
  public static void decide (@NonNull final List <UserFunction> aFunctions)
  {
    final Map <UserFunction, Boolean> aDecided = new IdentityHashMap <> ();
    for (final UserFunction aFunction : aFunctions)
      aFunction.setDeterministic (_isPureRecursive (aFunction, aDecided, 0));
    // Second pass, once every function's purity is known
    final Map <UserFunction, Boolean> aRunIndependent = new IdentityHashMap <> ();
    for (final UserFunction aFunction : aFunctions)
      aFunction.setRunIndependent (_isRunIndependentRecursive (aFunction, aRunIndependent, 0));
  }
}
