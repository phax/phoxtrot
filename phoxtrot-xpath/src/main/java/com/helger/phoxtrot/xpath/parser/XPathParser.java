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
package com.helger.phoxtrot.xpath.parser;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.phoxtrot.xpath.IXPathLanguageWarningListener;
import com.helger.phoxtrot.xpath.XPathLanguageWarning;
import com.helger.phoxtrot.xpath.ast.IExpr;
import com.helger.phoxtrot.xpath.ast.SeqType;
import com.helger.phoxtrot.xpath.context.StaticContext;

/**
 * Recursive-descent parser for XPath 3.1 (a port of go-xslt's
 * <code>internal/xpath/parser.go</code> and <code>lexer.go</code>). All QNames
 * are resolved against the static context at parse time; unbound prefixes are
 * XPST0081, syntax errors XPST0003. Nesting depth is limited so that hostile
 * input cannot overflow the Java stack (XPDY0130 as go-xslt does); a parse that
 * still overflows a small caller stack is repeated once on a helper thread
 * with a large stack, so the result does not depend on the caller's stack. Further
 * static checks done here: XPST0017 (unknown function name/arity), XPST0008
 * (undeclared variable, unknown type in a kind test, schema-element and
 * schema-attribute tests without a schema), XPST0051 (unknown atomic type in
 * a SequenceType), XPST0080 and XQST0052 (invalid cast targets), XQST0039
 * (duplicate inline function parameter) and XQST0070 (the xmlns namespace in
 * a name test).
 *
 * @author Philip Helger
 */
@Immutable
public final class XPathParser
{
  /**
   * Result of {@link #parseFunctionSignature(String, StaticContext)}.
   *
   * @param paramTypes
   *        The parameter types in order.
   * @param returnType
   *        The return type.
   */
  @Immutable
  public record FunctionSignature (@NonNull List <SeqType> paramTypes, @NonNull SeqType returnType)
  {}

  /**
   * Result of {@link #parsePattern(String, StaticContext)}.
   *
   * @param pattern
   *        The pattern AST.
   * @param sources
   *        The source text of every union operand of the pattern, keyed by
   *        identity (an {@link IdentityHashMap}).
   */
  @Immutable
  public record PatternParseResult (@NonNull IExpr pattern, @NonNull Map <IExpr, String> sources)
  {}

  /**
   * A parse result with the constructs the XPath 2.0 language check found.
   *
   * @param value
   *        The parse result.
   * @param warnings
   *        The constructs, in text order.
   */
  @Immutable
  private record Checked <T> (@NonNull T value, @NonNull List <XPathLanguageWarning> warnings)
  {}

  @PresentForCodeCoverage
  private static final XPathParser INSTANCE = new XPathParser ();

  private XPathParser ()
  {}

  /**
   * Run a parse in the stack guard and hand the constructs the XPath 2.0 language check found to
   * the listener of the static context, after the parse succeeded and on the calling thread (the
   * stack guard may run the parse on a helper thread, and a parse it repeats must not report
   * twice).
   */
  @NonNull
  private static <T> T _parseChecked (@NonNull final String sSrc,
                                      @NonNull final StaticContext aStaticCtx,
                                      @NonNull final Function <XPathParserImpl, T> aParse)
  {
    final Checked <T> aChecked = XPathParserImpl.runWithStackGuard ( () -> {
      final XPathParserImpl aParser = new XPathParserImpl (sSrc, aStaticCtx);
      final T ret = aParse.apply (aParser);
      return new Checked <> (ret, aParser.getLanguageWarnings ());
    }, sSrc);
    final IXPathLanguageWarningListener aListener = aStaticCtx.getXPath20WarningListener ();
    if (aListener != null)
      for (final XPathLanguageWarning aWarning : aChecked.warnings ())
        aListener.onWarning (aWarning);
    return aChecked.value ();
  }

  /**
   * Parse an XPath expression into its AST.
   *
   * @param sExpr
   *        The expression text.
   * @param aStaticCtx
   *        The static context for name resolution. With
   *        {@link StaticContext#isStaticTyping()} set, provably empty axis
   *        steps are additionally rejected with XPST0005, and function
   *        arguments whose inferred static type the parameter type does not
   *        subsume with XPTY0004.
   * @return The AST.
   * @throws com.helger.phoxtrot.xpath.XPathException
   *         for static errors.
   */
  @NonNull
  public static IExpr parse (@NonNull final String sExpr, @NonNull final StaticContext aStaticCtx)
  {
    ValueEnforcer.notNull (sExpr, "Expr");
    ValueEnforcer.notNull (aStaticCtx, "StaticCtx");
    return _parseChecked (sExpr, aStaticCtx, aParser -> {
      final IExpr ret = aParser.parseExpression ();
      if (aStaticCtx.isStaticTyping ())
      {
        XPathStaticAxes.checkStaticEmptyPaths (ret);
        XPathStaticTyping.checkTypes (ret, aStaticCtx);
      }
      return ret;
    });
  }

  /**
   * Parse an XSLT 3.0 pattern (production Pattern30 of XSLT 3.0 section
   * 5.5.2). Syntax errors are reported as XPST0003 like in expressions; the
   * caller maps them to XTSE0340. See <code>XsltPatternParser</code> for the
   * shape of the AST.
   *
   * @param sPattern
   *        The pattern text.
   * @param aStaticCtx
   *        The static context for name resolution.
   * @return The AST and the source text of the union operands.
   * @throws com.helger.phoxtrot.xpath.XPathException
   *         for static errors.
   */
  @NonNull
  public static PatternParseResult parsePattern (@NonNull final String sPattern, @NonNull final StaticContext aStaticCtx)
  {
    ValueEnforcer.notNull (sPattern, "Pattern");
    ValueEnforcer.notNull (aStaticCtx, "StaticCtx");
    final Map <IExpr, String> aSources = new IdentityHashMap <> ();
    final IExpr ret = _parseChecked (sPattern, aStaticCtx, aParser -> {
      aSources.clear ();
      return aParser.parsePattern (aSources);
    });
    return new PatternParseResult (ret, aSources);
  }

  /**
   * Parse a SequenceType on its own, e.g. <code>xs:string?</code> or <code>element(a)*</code>.
   *
   * @param sType
   *        The SequenceType text. May not be <code>null</code>.
   * @param aStaticCtx
   *        The static context for name resolution. May not be <code>null</code>.
   * @return The parsed sequence type. Never <code>null</code>.
   */
  @NonNull
  public static SeqType parseSequenceType (@NonNull final String sType, @NonNull final StaticContext aStaticCtx)
  {
    ValueEnforcer.notNull (sType, "Type");
    ValueEnforcer.notNull (aStaticCtx, "StaticCtx");
    return _parseChecked (sType, aStaticCtx, XPathParserImpl::parseSequenceTypeOnly);
  }

  /**
   * Parse a function signature in F&amp;O notation without parameter names: <code>(xs:string?, item()*) as
   * xs:boolean</code>.
   *
   * @param sSignature
   *        The signature text. May not be <code>null</code>.
   * @param aStaticCtx
   *        The static context for name resolution. May not be <code>null</code>.
   * @return The parsed parameter and return types. Never <code>null</code>.
   */
  @NonNull
  public static FunctionSignature parseFunctionSignature (@NonNull final String sSignature,
                                                          @NonNull final StaticContext aStaticCtx)
  {
    ValueEnforcer.notNull (sSignature, "Signature");
    ValueEnforcer.notNull (aStaticCtx, "StaticCtx");
    return XPathParserImpl.runWithStackGuard ( () -> new XPathParserImpl (sSignature, aStaticCtx).parseFunctionSignature (),
                                               sSignature);
  }
}
