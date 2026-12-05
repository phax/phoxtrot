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
package com.helger.phoxtrot.xpath.ast;

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.phoxtrot.xdm.XdmConstants;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xdm.XmlNames;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.phoxtrot.xpath.value.XdmAtomic;

/**
 * Prints an expression tree back as XPath text, for the explanation of compiled expressions (see
 * {@link com.helger.phoxtrot.xpath.CompiledXPath#explain()}). The text has the meaning of the
 * tree, not the spelling of the source: abbreviations are used where the tree allows them
 * (<code>@a</code>, <code>//</code>, a child step without axis), operands that are not primary
 * expressions are put in parentheses, and names are written with their prefix if they have one,
 * otherwise as URI-qualified names. Only explain uses it; evaluation never prints an expression.
 *
 * @author Philip Helger
 * @since 0.6.0
 */
@NotThreadSafe
public final class ExprPrinter
{
  /** The default maximum length of a printed expression. */
  public static final int DEFAULT_MAX_LENGTH = 200;
  private static final String ELLIPSIS = "...";
  // The expression tree comes from the parser, whose depth is limited, but the printer runs on the
  // caller's stack: deeper parts are elided
  private static final int MAX_DEPTH = 100;

  private final StringBuilder m_aSB = new StringBuilder ();
  private final int m_nMaxLength;

  private ExprPrinter (final int nMaxLength)
  {
    m_nMaxLength = nMaxLength;
  }

  private boolean _isFull ()
  {
    return m_aSB.length () > m_nMaxLength;
  }

  @NonNull
  private ExprPrinter _append (@NonNull final String s)
  {
    m_aSB.append (s);
    return this;
  }

  @NonNull
  private static String _getName (@NonNull final XdmQName aName, final boolean bFunction)
  {
    if (aName.hasPrefix ())
      return aName.getLexicalName ();
    if (!aName.hasNamespace ())
      return aName.localName ();
    // Unprefixed function names are in the default function namespace
    if (bFunction && XdmConstants.NS_FN.equals (aName.namespaceUri ()))
      return aName.localName ();
    return aName.getEQName ();
  }

  @NonNull
  private static String _getStringLiteral (@NonNull final String s)
  {
    return "'" + s.replace ("'", "''") + "'";
  }

  private void _literal (@NonNull final XdmAtomic aValue)
  {
    final EAtomicType eType = aValue.getType ();
    if (eType == EAtomicType.STRING)
      _append (_getStringLiteral (aValue.getString ()));
    else
      if (eType == EAtomicType.INTEGER)
        _append (aValue.getLexical ());
      else
        if (eType == EAtomicType.DECIMAL)
        {
          final String sLexical = aValue.getLexical ();
          // A decimal literal needs a dot, or it would be read as an integer
          _append (sLexical.indexOf ('.') >= 0 ? sLexical : sLexical + ".0");
        }
        else
          _append (eType.getQualifiedName ())._append ("(")._append (_getStringLiteral (aValue.getLexical ()))._append (")");
  }

  @NonNull
  private static String _getNameTest (@NonNull final NodeTest aTest)
  {
    if (aTest.anyName ())
      return "*";
    final XdmQName aName = aTest.name ();
    if (aTest.anyNamespace ())
      return "*:" + (aName == null ? "*" : aName.localName ());
    if (aTest.anyLocalName ())
    {
      if (aName == null)
        return "*";
      return aName.hasPrefix () ? aName.prefix () + ":*" : "Q{" + aName.namespaceUri () + "}*";
    }
    return aName == null ? "*" : _getName (aName, false);
  }

  private void _nodeTest (@Nullable final NodeTest aTest)
  {
    if (aTest == null)
    {
      _append ("node()");
      return;
    }
    switch (aTest.kind ())
    {
      case NAME:
        _append (_getNameTest (aTest));
        break;
      case ANY_NODE:
        _append ("node()");
        break;
      case TEXT:
        _append ("text()");
        break;
      case COMMENT:
        _append ("comment()");
        break;
      case PROCESSING_INSTRUCTION:
        _append ("processing-instruction(")._append (aTest.name () == null ? "" : aTest.name ().localName ())._append (")");
        break;
      case ELEMENT:
      case ATTRIBUTE:
        _append (aTest.kind () == ENodeTestKind.ELEMENT ? "element(" : "attribute(");
        if (aTest.name () != null || aTest.anyName () || aTest.typeName () != null)
        {
          _append (aTest.name () == null ? "*" : _getNameTest (aTest));
          if (aTest.typeName () != null)
          {
            _append (", ")._append (_getName (aTest.typeName (), false));
            if (aTest.nillable ())
              _append ("?");
          }
        }
        _append (")");
        break;
      case DOCUMENT:
        _append ("document-node(");
        if (aTest.inner () != null)
          _nodeTest (aTest.inner ());
        _append (")");
        break;
      case NAMESPACE_NODE:
        _append ("namespace-node()");
        break;
      case SCHEMA_ELEMENT:
        _append ("schema-element(")._append (aTest.name () == null ? "" : _getName (aTest.name (), false))._append (")");
        break;
      case SCHEMA_ATTRIBUTE:
        _append ("schema-attribute(")._append (aTest.name () == null ? "" : _getName (aTest.name (), false))._append (")");
        break;
      default:
        _append (aTest.kind ().name ());
    }
  }

  private void _itemType (@Nullable final ItemType aType)
  {
    if (aType == null)
    {
      _append ("item()");
      return;
    }
    if (aType.schemaType () != null && aType.schemaType ().getName () != null)
    {
      _append (_getName (aType.schemaType ().getName (), false));
      return;
    }
    switch (aType.kind ())
    {
      case ATOMIC:
        _append (aType.atomicType () == null ? "xs:anyAtomicType" : aType.atomicType ().getQualifiedName ());
        break;
      case NODE:
        _nodeTest (aType.nodeTest ());
        break;
      case FUNCTION:
        if (aType.wildcard () || aType.paramTypes () == null)
          _append ("function(*)");
        else
        {
          _append ("function(");
          final List <SeqType> aParams = aType.paramTypes ();
          for (int i = 0; i < aParams.size (); ++i)
          {
            if (i > 0)
              _append (", ");
            _seqType (aParams.get (i));
          }
          _append (") as ");
          _seqType (aType.returnType ());
        }
        break;
      case MAP:
        if (aType.wildcard () || aType.mapKeyType () == null)
          _append ("map(*)");
        else
        {
          _append ("map(")._append (aType.mapKeyType ().getQualifiedName ())._append (", ");
          _seqType (aType.valueType ());
          _append (")");
        }
        break;
      case ARRAY:
        if (aType.wildcard () || aType.valueType () == null)
          _append ("array(*)");
        else
        {
          _append ("array(");
          _seqType (aType.valueType ());
          _append (")");
        }
        break;
      default:
        _append ("item()");
    }
  }

  private void _seqType (@Nullable final SeqType aType)
  {
    if (aType == null)
    {
      _append ("item()*");
      return;
    }
    if (aType.empty ())
    {
      _append ("empty-sequence()");
      return;
    }
    final ItemType aItemType = aType.itemType ();
    // An occurrence indicator after a function test needs parentheses around the test
    final boolean bParens = aItemType != null &&
                            aItemType.kind () == ItemType.Kind.FUNCTION &&
                            !aItemType.wildcard () &&
                            aType.occurrence () != EOccurrence.ONE;
    if (bParens)
      _append ("(");
    _itemType (aItemType);
    if (bParens)
      _append (")");
    switch (aType.occurrence ())
    {
      case ZERO_OR_ONE:
        _append ("?");
        break;
      case ZERO_OR_MORE:
        _append ("*");
        break;
      case ONE_OR_MORE:
        _append ("+");
        break;
      default:
        break;
    }
  }

  @NonNull
  private static String _getBinaryOp (@NonNull final EBinaryOp eOp)
  {
    return switch (eOp)
    {
      case AND -> "and";
      case OR -> "or";
      case ADD -> "+";
      case SUBTRACT -> "-";
      case MULTIPLY -> "*";
      case DIVIDE -> "div";
      case INTEGER_DIVIDE -> "idiv";
      case MODULO -> "mod";
    };
  }

  /**
   * @param eOp
   *        The comparison operator.
   * @return The operator as written in XPath, e.g. <code>=</code>, <code>eq</code> or
   *         <code>&lt;&lt;</code>. Never <code>null</code>.
   */
  @NonNull
  public static String getComparisonOp (@NonNull final EComparisonOp eOp)
  {
    return switch (eOp)
    {
      case GENERAL_EQ -> "=";
      case GENERAL_NE -> "!=";
      case GENERAL_LT -> "<";
      case GENERAL_LE -> "<=";
      case GENERAL_GT -> ">";
      case GENERAL_GE -> ">=";
      case VALUE_EQ -> "eq";
      case VALUE_NE -> "ne";
      case VALUE_LT -> "lt";
      case VALUE_LE -> "le";
      case VALUE_GT -> "gt";
      case VALUE_GE -> "ge";
      case NODE_IS -> "is";
      case NODE_PRECEDES -> "<<";
      case NODE_FOLLOWS -> ">>";
    };
  }

  /**
   * @return <code>true</code> for expressions that can be an operand without parentheses: primary
   *         and postfix expressions and paths.
   */
  private static boolean _isPrimaryLike (@NonNull final IExpr aExpr)
  {
    return aExpr instanceof IExpr.LiteralExpr ||
           aExpr instanceof IExpr.VarRefExpr ||
           aExpr instanceof IExpr.ContextItemExpr ||
           aExpr instanceof IExpr.FunctionCallExpr ||
           aExpr instanceof IExpr.NamedFunctionRefExpr ||
           aExpr instanceof IExpr.InlineFunctionExpr ||
           aExpr instanceof IExpr.DynamicCallExpr ||
           aExpr instanceof IExpr.SequenceExpr ||
           aExpr instanceof IExpr.PathExpr ||
           aExpr instanceof IExpr.FilterExpr ||
           aExpr instanceof IExpr.MapConstructorExpr ||
           aExpr instanceof IExpr.ArrayConstructorExpr ||
           aExpr instanceof IExpr.LookupExpr ||
           aExpr instanceof IExpr.PlaceholderExpr;
  }

  private void _operand (@NonNull final IExpr aExpr, final int nDepth)
  {
    if (_isPrimaryLike (aExpr))
      _expr (aExpr, nDepth);
    else
    {
      _append ("(");
      _expr (aExpr, nDepth);
      _append (")");
    }
  }

  /**
   * Print the operand of a postfix expression (the primary of a filter, the base of a lookup or a
   * dynamic call) or a step: a path needs parentheses there too, since <code>(a/b)[1]</code> is
   * not <code>a/b[1]</code>.
   */
  private void _postfixOperand (@NonNull final IExpr aExpr, final int nDepth)
  {
    if (aExpr instanceof IExpr.PathExpr)
    {
      _append ("(");
      _expr (aExpr, nDepth);
      _append (")");
    }
    else
      _operand (aExpr, nDepth);
  }

  private void _list (@NonNull final List <IExpr> aExprs, final int nDepth)
  {
    for (int i = 0; i < aExprs.size () && !_isFull (); ++i)
    {
      if (i > 0)
        _append (", ");
      _expr (aExprs.get (i), nDepth);
    }
  }

  private void _predicates (@NonNull final List <IExpr> aPredicates, final int nDepth)
  {
    for (final IExpr aPredicate : aPredicates)
    {
      if (_isFull ())
        return;
      _append ("[");
      _expr (aPredicate, nDepth);
      _append ("]");
    }
  }

  private void _bindings (@NonNull final List <IExpr.Binding> aBindings, @NonNull final String sAssign, final int nDepth)
  {
    for (int i = 0; i < aBindings.size () && !_isFull (); ++i)
    {
      final IExpr.Binding aBinding = aBindings.get (i);
      if (i > 0)
        _append (", ");
      _append ("$")._append (_getName (aBinding.name (), false));
      if (aBinding.type () != null)
      {
        _append (" as ");
        _seqType (aBinding.type ());
      }
      _append (sAssign);
      _expr (aBinding.expr (), nDepth);
    }
  }

  /**
   * @return <code>true</code> for a step <code>descendant-or-self::node()</code> without
   *         predicates, which can be written as the empty step of <code>//</code> between two
   *         steps.
   */
  private static boolean _isDescendantOrSelfNode (final IExpr.@NonNull StepExpr aStep)
  {
    return aStep.axis () == EAxis.DESCENDANT_OR_SELF &&
           aStep.postfix () == null &&
           aStep.predicates ().isEmpty () &&
           aStep.test () != null &&
           aStep.test ().kind () == ENodeTestKind.ANY_NODE;
  }

  /**
   * Print a step, abbreviated where the abbreviation means the same (the parser does not record
   * whether it was written abbreviated): <code>@</code> for the attribute axis, no axis for the
   * child axis, <code>..</code> for <code>parent::node()</code>, and nothing for
   * <code>descendant-or-self::node()</code> between two steps (<code>//</code>).
   *
   * @param bInner
   *        <code>true</code> if a step comes before and after this one, so that an empty step
   *        reads as <code>//</code>.
   */
  private void _step (final IExpr.@NonNull StepExpr aStep, final boolean bInner, final int nDepth)
  {
    if (aStep.postfix () != null)
      _postfixOperand (aStep.postfix (), nDepth);
    else
      if (!bInner || !_isDescendantOrSelfNode (aStep))
      {
        final EAxis eAxis = aStep.axis ();
        if (eAxis == EAxis.ATTRIBUTE)
          _append ("@");
        else
          if (eAxis == EAxis.PARENT && aStep.test () != null && aStep.test ().kind () == ENodeTestKind.ANY_NODE)
          {
            _append ("..");
            _predicates (aStep.predicates (), nDepth);
            return;
          }
          else
            if (eAxis != null && eAxis != EAxis.CHILD)
              _append (eAxis.getName ())._append ("::");
        _nodeTest (aStep.test ());
      }
    _predicates (aStep.predicates (), nDepth);
  }

  private void _lookupKey (@Nullable final IExpr aKey, final int nDepth)
  {
    if (aKey == null)
      _append ("*");
    else
      if (aKey instanceof final IExpr.LiteralExpr aLiteral &&
          aLiteral.value ().getType () == EAtomicType.STRING &&
          XmlNames.isNCName (aLiteral.value ().getString ()))
        _append (aLiteral.value ().getString ());
      else
        if (aKey instanceof final IExpr.LiteralExpr aLiteral && aLiteral.value ().getType () == EAtomicType.INTEGER)
          _append (aLiteral.value ().getLexical ());
        else
        {
          _append ("(");
          _expr (aKey, nDepth);
          _append (")");
        }
  }

  private void _expr (@NonNull final IExpr aExpr, final int nParentDepth)
  {
    if (_isFull ())
      return;
    final int nDepth = nParentDepth + 1;
    if (nDepth > MAX_DEPTH)
    {
      _append (ELLIPSIS);
      return;
    }
    switch (aExpr)
    {
      case final IExpr.LiteralExpr aLiteral -> _literal (aLiteral.value ());
      case final IExpr.VarRefExpr aVar -> _append ("$")._append (_getName (aVar.name (), false));
      case final IExpr.ContextItemExpr aCtx -> _append (".");
      case final IExpr.FunctionCallExpr aCall ->
      {
        _append (_getName (aCall.name (), true))._append ("(");
        _list (aCall.args (), nDepth);
        _append (")");
      }
      case final IExpr.PlaceholderExpr aPlaceholder -> _append ("?");
      case final IExpr.NamedFunctionRefExpr aRef -> _append (_getName (aRef.name (), true))._append ("#")
                                                                                             ._append (Integer.toString (aRef.arity ()));
      case final IExpr.InlineFunctionExpr aInline ->
      {
        _append ("function(");
        final List <IExpr.Param> aParams = aInline.params ();
        for (int i = 0; i < aParams.size (); ++i)
        {
          if (i > 0)
            _append (", ");
          _append ("$")._append (_getName (aParams.get (i).name (), false));
          if (aParams.get (i).type () != null)
          {
            _append (" as ");
            _seqType (aParams.get (i).type ());
          }
        }
        _append (")");
        if (aInline.returnType () != null)
        {
          _append (" as ");
          _seqType (aInline.returnType ());
        }
        _append (" { ");
        _expr (aInline.body (), nDepth);
        _append (" }");
      }
      case final IExpr.DynamicCallExpr aDyn ->
      {
        _postfixOperand (aDyn.base (), nDepth);
        _append ("(");
        _list (aDyn.args (), nDepth);
        _append (")");
      }
      case final IExpr.SequenceExpr aSeq ->
      {
        _append ("(");
        _list (aSeq.items (), nDepth);
        _append (")");
      }
      case final IExpr.BinaryExpr aBin ->
      {
        _operand (aBin.left (), nDepth);
        _append (" ")._append (_getBinaryOp (aBin.op ()))._append (" ");
        _operand (aBin.right (), nDepth);
      }
      case final IExpr.UnaryExpr aUnary ->
      {
        _append (aUnary.negate () ? "-" : "+");
        _operand (aUnary.operand (), nDepth);
      }
      case final IExpr.ComparisonExpr aComp ->
      {
        _operand (aComp.left (), nDepth);
        _append (" ")._append (getComparisonOp (aComp.op ()))._append (" ");
        _operand (aComp.right (), nDepth);
      }
      case final IExpr.SetExpr aSet ->
      {
        _operand (aSet.left (), nDepth);
        _append (switch (aSet.op ())
        {
          case UNION -> " | ";
          case INTERSECT -> " intersect ";
          case EXCEPT -> " except ";
        });
        _operand (aSet.right (), nDepth);
      }
      case final IExpr.RangeExpr aRange ->
      {
        _operand (aRange.from (), nDepth);
        _append (" to ");
        _operand (aRange.to (), nDepth);
      }
      case final IExpr.StringConcatExpr aConcat ->
      {
        for (int i = 0; i < aConcat.parts ().size () && !_isFull (); ++i)
        {
          if (i > 0)
            _append (" || ");
          _operand (aConcat.parts ().get (i), nDepth);
        }
      }
      case final IExpr.IfExpr aIf ->
      {
        _append ("if (");
        _expr (aIf.condition (), nDepth);
        _append (") then ");
        _operand (aIf.thenExpr (), nDepth);
        _append (" else ");
        _operand (aIf.elseExpr (), nDepth);
      }
      case final IExpr.ForExpr aFor ->
      {
        _append ("for ");
        _bindings (aFor.bindings (), " in ", nDepth);
        _append (" return ");
        _operand (aFor.body (), nDepth);
      }
      case final IExpr.LetExpr aLet ->
      {
        _append ("let ");
        _bindings (aLet.bindings (), " := ", nDepth);
        _append (" return ");
        _operand (aLet.body (), nDepth);
      }
      case final IExpr.QuantifiedExpr aQuant ->
      {
        _append (aQuant.every () ? "every " : "some ");
        _bindings (aQuant.bindings (), " in ", nDepth);
        _append (" satisfies ");
        _operand (aQuant.satisfies (), nDepth);
      }
      case final IExpr.SimpleMapExpr aMap ->
      {
        for (int i = 0; i < aMap.steps ().size () && !_isFull (); ++i)
        {
          if (i > 0)
            _append (" ! ");
          _operand (aMap.steps ().get (i), nDepth);
        }
      }
      case final IExpr.PathExpr aPath ->
      {
        if (aPath.start () != null)
          _postfixOperand (aPath.start (), nDepth);
        final List <IExpr.StepExpr> aSteps = aPath.steps ();
        if (aPath.absolute ())
          _append ("/");
        for (int i = 0; i < aSteps.size () && !_isFull (); ++i)
        {
          if (i > 0 || aPath.start () != null)
            _append ("/");
          // A step before this one: the start expression, the root or an earlier step
          final boolean bAfterStep = i > 0 || aPath.start () != null || aPath.absolute ();
          _step (aSteps.get (i), bAfterStep && i + 1 < aSteps.size (), nDepth);
        }
      }
      case final IExpr.FilterExpr aFilter ->
      {
        _postfixOperand (aFilter.primary (), nDepth);
        _predicates (aFilter.predicates (), nDepth);
      }
      case final IExpr.InstanceOfExpr aInstance ->
      {
        _operand (aInstance.operand (), nDepth);
        _append (" instance of ");
        _seqType (aInstance.type ());
      }
      case final IExpr.TreatExpr aTreat ->
      {
        _operand (aTreat.operand (), nDepth);
        _append (" treat as ");
        _seqType (aTreat.type ());
      }
      case final IExpr.CastExpr aCast ->
      {
        _operand (aCast.operand (), nDepth);
        _append (aCast.castable () ? " castable as " : " cast as ");
        _seqType (aCast.type ());
      }
      case final IExpr.MapConstructorExpr aMapCons ->
      {
        _append ("map { ");
        for (int i = 0; i < aMapCons.keys ().size () && !_isFull (); ++i)
        {
          if (i > 0)
            _append (", ");
          _operand (aMapCons.keys ().get (i), nDepth);
          _append (" : ");
          _operand (aMapCons.values ().get (i), nDepth);
        }
        _append (" }");
      }
      case final IExpr.ArrayConstructorExpr aArray ->
      {
        _append (aArray.curly () ? "array { " : "[");
        _list (aArray.items (), nDepth);
        _append (aArray.curly () ? " }" : "]");
      }
      case final IExpr.LookupExpr aLookup ->
      {
        if (aLookup.base () != null)
          _postfixOperand (aLookup.base (), nDepth);
        _append ("?");
        _lookupKey (aLookup.key (), nDepth);
      }
      default -> _append (aExpr.getClass ().getSimpleName ());
    }
  }

  /**
   * Print an expression as XPath text.
   *
   * @param aExpr
   *        The expression to print.
   * @param nMaxLength
   *        The maximum number of characters before the text is cut off and ends with
   *        <code>...</code>. Must be &gt; 0.
   * @return The text. Never <code>null</code>.
   */
  @NonNull
  public static String getAsString (@NonNull final IExpr aExpr, final int nMaxLength)
  {
    final ExprPrinter aPrinter = new ExprPrinter (nMaxLength);
    aPrinter._expr (aExpr, 0);
    final StringBuilder aSB = aPrinter.m_aSB;
    if (aSB.length () > nMaxLength)
    {
      aSB.setLength (nMaxLength);
      aSB.append (ELLIPSIS);
    }
    return aSB.toString ();
  }

  /**
   * Print an expression as XPath text, cut off after {@link #DEFAULT_MAX_LENGTH} characters.
   *
   * @param aExpr
   *        The expression to print.
   * @return The text. Never <code>null</code>.
   */
  @NonNull
  public static String getAsString (@NonNull final IExpr aExpr)
  {
    return getAsString (aExpr, DEFAULT_MAX_LENGTH);
  }

  /**
   * Print a sequence type as XPath text (<code>xs:string?</code>, <code>element(a)*</code>).
   *
   * @param aType
   *        The type. <code>null</code> prints <code>item()*</code>.
   * @return The text. Never <code>null</code>.
   */
  @NonNull
  public static String getAsString (@Nullable final SeqType aType)
  {
    final ExprPrinter aPrinter = new ExprPrinter (Integer.MAX_VALUE);
    aPrinter._seqType (aType);
    return aPrinter.m_aSB.toString ();
  }

  /**
   * Print a node test as XPath text (<code>a</code>, <code>*:b</code>, <code>text()</code>).
   *
   * @param aTest
   *        The node test. <code>null</code> prints <code>node()</code>.
   * @return The text. Never <code>null</code>.
   */
  @NonNull
  public static String getAsString (@Nullable final NodeTest aTest)
  {
    final ExprPrinter aPrinter = new ExprPrinter (Integer.MAX_VALUE);
    aPrinter._nodeTest (aTest);
    return aPrinter.m_aSB.toString ();
  }
}
