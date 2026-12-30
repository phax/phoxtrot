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
package com.helger.phoxtrot.xpath.fn;

import java.util.List;

import org.jspecify.annotations.NonNull;

import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Implementation of a built-in or extension function, registered in a
 * {@link FunctionLibrary} with its signature (as text with
 * {@link FunctionLibrary#register(String, String, String, IXPathFunction)} or
 * as types with
 * {@link FunctionLibrary#register(com.helger.phoxtrot.xdm.XdmQName, List, com.helger.phoxtrot.xpath.ast.SeqType, IXPathFunction)}).
 * Before the call the evaluator applies the function conversion rules of XPath
 * 3.1 section 3.1.5.2 to every argument against its declared parameter type,
 * so an implementation can rely on the declared types:
 * <ul>
 * <li>Expected atomic type (e.g. <code>xs:string?</code>,
 * <code>xs:double*</code>): the argument is atomised; each
 * <code>xs:untypedAtomic</code> value (e.g. the value of a node without schema
 * type) is cast to the expected type (FORG0001 if that fails); numeric
 * promotion (<code>xs:decimal</code> to <code>xs:float</code> or
 * <code>xs:double</code>, <code>xs:float</code> to <code>xs:double</code>) and
 * URI promotion (<code>xs:anyURI</code> to <code>xs:string</code>) are
 * applied.</li>
 * <li>Expected function type: a function item is coerced (its arguments and
 * result are checked when it is called).</li>
 * <li>Any other expected type (<code>node()</code>, <code>item()*</code>,
 * maps, arrays): the value is passed as it is.</li>
 * <li>Then the value must match the type, including its cardinality
 * (<code>?</code>, <code>*</code>, <code>+</code> or exactly one), otherwise
 * the call fails with XPTY0004 before the implementation runs.</li>
 * <li>In a static call in XPath 1.0 compatibility mode (see
 * {@link com.helger.phoxtrot.xpath.context.StaticContext#setXPath10Compatibility(boolean)}, and
 * {@link #isXPath10ArgumentConversion()}) the XPath 1.0 rules come first: for an expected single atomic value only the
 * first item is used, and it is converted with <code>fn:string</code> for
 * <code>xs:string</code> and with <code>fn:number</code> for
 * <code>xs:double</code>.</li>
 * </ul>
 * The returned value is not checked against the declared return type: the
 * implementation must return a matching value. An error is raised by throwing
 * a {@link com.helger.phoxtrot.xpath.XPathException} with its code. An
 * implementation that reads the focus (context item, position or size) must be
 * registered as focus dependent.
 *
 * @author Philip Helger
 */
@FunctionalInterface
public interface IXPathFunction
{
  /**
   * Call the function.
   *
   * @param aCtx
   *        Dynamic context of the call (focus = the caller's focus).
   * @param aArgs
   *        The converted arguments, one per parameter.
   * @return The result; it is not checked against the declared return type.
   */
  @NonNull
  XdmSequence call (@NonNull DynamicContext aCtx, @NonNull List <XdmSequence> aArgs);

  /**
   * Is this function pure: for the same arguments it returns the same value everywhere within one
   * run (one transformation or evaluation), reads no focus, has no side effects and constructs no
   * new nodes? The evaluator may then keep the value of a call per run, evaluate a call with
   * literal arguments only once, and treat a call like a built-in function that reads no focus.
   * A dynamic error is never kept. This default is <code>false</code>: an extension function is
   * only treated as pure if it declares it.
   *
   * @return <code>true</code> if the function is pure. The value must not change after the
   *         function was registered.
   * @since 0.5.1
   */
  default boolean isDeterministic ()
  {
    return false;
  }

  /**
   * Is the value of a call in this evaluation the same as in every other evaluation, in any run,
   * with the same implicit timezone and default language: does it depend on nothing but its
   * arguments and these two settings? A call site whose arguments are all literals then keeps the
   * value of its first successful evaluation for all later evaluations with the same settings, also
   * in other runs and on other threads (only a value of atomic values, maps and arrays, see
   * {@link com.helger.phoxtrot.xpath.eval.RunIndependentValue}), and the function is no longer
   * called there. A dynamic error is never kept. Asked on every evaluation of such a call site,
   * with the dynamic context of the call, so that a run may refuse (a stylesheet run with a trace
   * listener, which reports every call it makes). This default is <code>false</code>.
   *
   * @param aCtx
   *        The dynamic context of the call.
   * @return <code>true</code> if the value of the call may be kept for all evaluations with the
   *         same implicit timezone and default language. A function that returns
   *         <code>true</code> must also be pure (see {@link #isDeterministic()}).
   * @since 0.5.1
   */
  default boolean isRunIndependent (@NonNull final DynamicContext aCtx)
  {
    return false;
  }

  /**
   * Are the arguments of a static call of this function converted with the conversions of XPath
   * 1.0 compatibility mode when the call is evaluated in that mode (XPath 3.1 section 3.1.5.2)?
   * This default is <code>true</code>. A stylesheet function answers <code>false</code>: XSLT 3.0
   * section 10.3.2 converts its arguments with XPath 1.0 compatibility mode set to false. Dynamic
   * calls never use the mode, whatever this method says.
   *
   * @return <code>true</code> if static calls in XPath 1.0 compatibility mode convert the
   *         arguments with its rules.
   * @since 0.7.0
   */
  default boolean isXPath10ArgumentConversion ()
  {
    return true;
  }

  /**
   * The kind of function an explanation names for a call of this function that is no built-in
   * function (attribute <code>function</code>, see
   * {@link com.helger.phoxtrot.xpath.CompiledXPath#explain()}). Only read by the explanation, never
   * by an evaluation. This default is <code>host</code>: a function the host registered (an
   * extension function).
   *
   * @return The kind, e.g. <code>host</code> or <code>stylesheet</code>. Neither
   *         <code>null</code> nor empty.
   * @since 0.6.0
   */
  @NonNull
  default String getExplainKind ()
  {
    return "host";
  }
}
