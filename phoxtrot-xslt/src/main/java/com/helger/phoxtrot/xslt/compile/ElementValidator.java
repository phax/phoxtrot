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

import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.collection.commons.CommonsHashMap;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.ICommonsList;
import com.helger.collection.commons.ICommonsMap;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.XdmConstants;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.collation.CollationRegistry;
import com.helger.phoxtrot.xslt.XsltException;
import com.helger.phoxtrot.xslt.tree.AbstractXslNode;
import com.helger.phoxtrot.xslt.tree.XslElement;
import com.helger.phoxtrot.xslt.tree.XslText;
import com.helger.phoxtrot.xslt.tree.XsltNames;

/**
 * Static validation of stylesheet elements (a port of go-xslt's validate.go):
 * allowed and required attributes (XTSE0090, XTSE0010), attribute values
 * (XTSE0020, XTSE0110, XTSE0280, ...), content models and positions (XTSE0010,
 * XTSE0260, ...). Unknown XSLT elements under forwards-compatible processing
 * are skipped with their content.
 *
 * @author Philip Helger
 */
@Immutable
public final class ElementValidator
{
  /** Per XSLT element: the attributes whose value must be an EQName. */
  private static final ICommonsMap <String, ICommonsSet <String>> QNAME_ATTRS = new CommonsHashMap <> ();
  /** Per XSLT element: the attributes whose value must be an XSLT boolean. */
  private static final ICommonsMap <String, ICommonsSet <String>> BOOL_ATTRS = new CommonsHashMap <> ();
  /**
   * Per XSLT element: the boolean attributes that are attribute value
   * templates; only checked when the value contains no curly bracket.
   */
  private static final ICommonsMap <String, ICommonsSet <String>> BOOL_AVT_ATTRS = new CommonsHashMap <> ();
  /**
   * Per XSLT element where a select attribute excludes content: the error code
   * (a {@link String}) and the set of XSLT child element local names that are
   * still allowed next to select.
   */
  private static final ICommonsMap <String, Object []> SELECT_EXCLUSIVE = new CommonsHashMap <> ();
  /**
   * The XSLT elements whose name attribute must not be in a reserved namespace
   * (XTSE0080, XSLT 3.0 section 5.1.3).
   */
  private static final ICommonsSet <String> RESERVED_NS_NAMES = new CommonsHashSet <> ("template",
                                                                                       "mode",
                                                                                       "attribute-set",
                                                                                       "key",
                                                                                       "decimal-format",
                                                                                       "variable",
                                                                                       "param",
                                                                                       "function",
                                                                                       "output",
                                                                                       "character-map",
                                                                                       "accumulator");
  /** The attributes in the XSLT namespace allowed on a literal result element. */
  private static final ICommonsSet <String> LRE_XSL_ATTRS = new CommonsHashSet <> ("version",
                                                                                   "exclude-result-prefixes",
                                                                                   "extension-element-prefixes",
                                                                                   "xpath-default-namespace",
                                                                                   "expand-text",
                                                                                   "default-collation",
                                                                                   "use-when",
                                                                                   "default-validation",
                                                                                   "default-mode",
                                                                                   "use-attribute-sets",
                                                                                   "type",
                                                                                   "validation",
                                                                                   "inherit-namespaces");
  /** The XSLT elements allowed as children of xsl:stylesheet (unmodifiable, shared by all threads). */
  public static final Set <String> TOP_LEVEL_DECLARATIONS = Set.of ("accumulator",
                                                                    "attribute-set",
                                                                    "character-map",
                                                                    "decimal-format",
                                                                    "function",
                                                                    "global-context-item",
                                                                    "import",
                                                                    "import-schema",
                                                                    "include",
                                                                    "key",
                                                                    "mode",
                                                                    "namespace-alias",
                                                                    "output",
                                                                    "param",
                                                                    "preserve-space",
                                                                    "strip-space",
                                                                    "template",
                                                                    "variable",
                                                                    "use-package",
                                                                    "expose");
  /**
   * Per XSLT element: the local names of the XSLT elements it may appear in.
   * Elements not listed may appear wherever their parent's content model
   * allows them.
   */
  private static final ICommonsMap <String, ICommonsSet <String>> ALLOWED_PARENTS = new CommonsHashMap <> ();
  /** The attributes of xsl:decimal-format whose value is a single character. */
  private static final ICommonsSet <String> ONE_CHAR_ATTRS = new CommonsHashSet <> ("decimal-separator",
                                                                                    "grouping-separator",
                                                                                    "percent",
                                                                                    "per-mille",
                                                                                    "zero-digit",
                                                                                    "digit",
                                                                                    "pattern-separator",
                                                                                    "exponent-separator");
  /**
   * XSLT elements that may follow xsl:break or xsl:next-iteration without
   * taking away its tail position, as they are no instructions of the
   * enclosing sequence constructor.
   */
  private static final ICommonsSet <String> NON_INSTRUCTION_SIBLINGS = new CommonsHashSet <> ("fallback",
                                                                                              "param",
                                                                                              "on-completion",
                                                                                              "sort",
                                                                                              "with-param",
                                                                                              "catch");

  static
  {
    for (final String s : new String [] { "template",
                                          "call-template",
                                          "variable",
                                          "param",
                                          "with-param",
                                          "attribute-set",
                                          "key",
                                          "function",
                                          "character-map",
                                          "accumulator",
                                          "decimal-format",
                                          "mode" })
      QNAME_ATTRS.put (s, new CommonsHashSet <> ("name"));
    BOOL_ATTRS.put ("param", new CommonsHashSet <> ("required", "tunnel", "static"));
    BOOL_ATTRS.put ("with-param", new CommonsHashSet <> ("tunnel"));
    BOOL_ATTRS.put ("variable", new CommonsHashSet <> ("static"));
    BOOL_ATTRS.put ("copy-of", new CommonsHashSet <> ("copy-namespaces", "copy-accumulators"));
    BOOL_ATTRS.put ("text", new CommonsHashSet <> ("disable-output-escaping"));
    BOOL_ATTRS.put ("value-of", new CommonsHashSet <> ("disable-output-escaping"));
    BOOL_ATTRS.put ("copy", new CommonsHashSet <> ("copy-namespaces", "inherit-namespaces"));
    BOOL_ATTRS.put ("element", new CommonsHashSet <> ("inherit-namespaces"));
    BOOL_ATTRS.put ("key", new CommonsHashSet <> ("composite"));
    BOOL_ATTRS.put ("for-each-group", new CommonsHashSet <> ("composite"));
    BOOL_ATTRS.put ("output",
                    new CommonsHashSet <> ("indent",
                                           "omit-xml-declaration",
                                           "byte-order-mark",
                                           "escape-uri-attributes",
                                           "include-content-type",
                                           "undeclare-prefixes",
                                           "allow-duplicate-names",
                                           "build-tree"));
    BOOL_ATTRS.put ("mode", new CommonsHashSet <> ("streamable", "warning-on-no-match", "warning-on-multiple-match"));
    BOOL_ATTRS.put ("attribute-set", new CommonsHashSet <> ("streamable"));
    BOOL_ATTRS.put ("function", new CommonsHashSet <> ("override", "override-extension-function", "cache", "identity-sensitive"));
    BOOL_AVT_ATTRS.put ("message", new CommonsHashSet <> ("terminate"));
    BOOL_AVT_ATTRS.put ("assert", new CommonsHashSet <> ("terminate"));
    BOOL_AVT_ATTRS.put ("sort", new CommonsHashSet <> ("stable"));

    SELECT_EXCLUSIVE.put ("attribute", new Object [] { "XTSE0840", new CommonsHashSet <> () });
    SELECT_EXCLUSIVE.put ("value-of", new Object [] { "XTSE0870", new CommonsHashSet <> () });
    SELECT_EXCLUSIVE.put ("processing-instruction", new Object [] { "XTSE0880", new CommonsHashSet <> () });
    SELECT_EXCLUSIVE.put ("comment", new Object [] { "XTSE0940", new CommonsHashSet <> () });
    SELECT_EXCLUSIVE.put ("namespace", new Object [] { "XTSE0910", new CommonsHashSet <> ("fallback") });
    SELECT_EXCLUSIVE.put ("sort", new Object [] { "XTSE1015", new CommonsHashSet <> () });
    SELECT_EXCLUSIVE.put ("perform-sort", new Object [] { "XTSE1040", new CommonsHashSet <> ("sort", "fallback") });
    SELECT_EXCLUSIVE.put ("break", new Object [] { "XTSE3125", new CommonsHashSet <> () });
    SELECT_EXCLUSIVE.put ("on-completion", new Object [] { "XTSE3125", new CommonsHashSet <> () });
    SELECT_EXCLUSIVE.put ("try", new Object [] { "XTSE3140", new CommonsHashSet <> ("catch", "fallback") });
    SELECT_EXCLUSIVE.put ("catch", new Object [] { "XTSE3150", new CommonsHashSet <> () });
    SELECT_EXCLUSIVE.put ("sequence", new Object [] { "XTSE3185", new CommonsHashSet <> ("fallback") });
    SELECT_EXCLUSIVE.put ("merge-key", new Object [] { "XTSE3200", new CommonsHashSet <> () });

    final String [] aTop = { "stylesheet", "transform", "package" };
    ALLOWED_PARENTS.put ("sort", new CommonsHashSet <> ("for-each", "for-each-group", "apply-templates", "perform-sort"));
    ALLOWED_PARENTS.put ("with-param",
                         new CommonsHashSet <> ("apply-templates",
                                                "call-template",
                                                "apply-imports",
                                                "next-match",
                                                "next-iteration",
                                                "evaluate"));
    ALLOWED_PARENTS.put ("param",
                         new CommonsHashSet <> ("stylesheet",
                                                "transform",
                                                "package",
                                                "template",
                                                "function",
                                                "iterate",
                                                "override"));
    ALLOWED_PARENTS.put ("when", new CommonsHashSet <> ("choose"));
    ALLOWED_PARENTS.put ("otherwise", new CommonsHashSet <> ("choose"));
    ALLOWED_PARENTS.put ("matching-substring", new CommonsHashSet <> ("analyze-string"));
    ALLOWED_PARENTS.put ("non-matching-substring", new CommonsHashSet <> ("analyze-string"));
    ALLOWED_PARENTS.put ("output-character", new CommonsHashSet <> ("character-map"));
    ALLOWED_PARENTS.put ("merge-source", new CommonsHashSet <> ("merge"));
    ALLOWED_PARENTS.put ("merge-action", new CommonsHashSet <> ("merge"));
    ALLOWED_PARENTS.put ("merge-key", new CommonsHashSet <> ("merge-source"));
    ALLOWED_PARENTS.put ("accumulator-rule", new CommonsHashSet <> ("accumulator"));
    ALLOWED_PARENTS.put ("catch", new CommonsHashSet <> ("try"));
    ALLOWED_PARENTS.put ("on-completion", new CommonsHashSet <> ("iterate"));
    ALLOWED_PARENTS.put ("context-item", new CommonsHashSet <> ("template"));
    ALLOWED_PARENTS.put ("function", new CommonsHashSet <> ("stylesheet", "transform", "package", "override"));
    ALLOWED_PARENTS.put ("attribute-set", new CommonsHashSet <> ("stylesheet", "transform", "package", "override"));
    ALLOWED_PARENTS.put ("accept", new CommonsHashSet <> ("use-package"));
    ALLOWED_PARENTS.put ("expose", new CommonsHashSet <> ("package"));
    ALLOWED_PARENTS.put ("override", new CommonsHashSet <> ("use-package"));
    for (final String s : new String [] { "key",
                                          "character-map",
                                          "decimal-format",
                                          "namespace-alias",
                                          "strip-space",
                                          "preserve-space",
                                          "output",
                                          "accumulator",
                                          "import",
                                          "include",
                                          "mode",
                                          "global-context-item",
                                          "import-schema" })
      ALLOWED_PARENTS.put (s, new CommonsHashSet <> (aTop));
  }

  @PresentForCodeCoverage
  private static final ElementValidator INSTANCE = new ElementValidator ();

  private ElementValidator ()
  {}

  /**
   * @param aEl
   *        The element for the error location.
   * @param sName
   *        The attribute name, for the message.
   * @param sValue
   *        The attribute value.
   * @throws XsltException
   *         XTSE0020 if the value is not an XSLT boolean (yes, no, true, false,
   *         1, 0, surrounding whitespace allowed)
   */
  private static void _checkBoolean (@NonNull final XslElement aEl, @NonNull final String sName, @NonNull final String sValue)
  {
    if (!XsltNames.isXsltBooleanLexical (sValue))
      throw XsltException.at (aEl, "XTSE0020", sName + "='" + sValue + "' is not an XSLT boolean");
  }

  /**
   * Check that the prefix of a lexical QName is bound on the element. An
   * unprefixed name or an EQName (<code>Q{...}local</code>) is not checked.
   *
   * @param aEl
   *        The element.
   * @param sQName
   *        The name; leading and trailing whitespace is ignored.
   * @throws XsltException
   *         XTSE0280 if the prefix has no namespace binding
   */
  private static void _checkPrefixBound (@NonNull final XslElement aEl, @NonNull final String sQName)
  {
    final String s = sQName.trim ();
    final int n = s.indexOf (':');
    if (n <= 0 || s.startsWith ("Q{"))
      return;
    if (aEl.lookupNamespaceUri (s.substring (0, n)) == null)
      throw XsltException.at (aEl, "XTSE0280", "The prefix in '" + s + "' has no namespace binding");
  }

  /**
   * Check the tokens of [xsl:]exclude-result-prefixes (XSLT 3.0 section
   * 11.1.3): <code>#all</code> is always fine, <code>#default</code> needs a
   * default namespace, every other token must be a bound prefix.
   *
   * @param aEl
   *        The element carrying the attribute.
   * @param sValue
   *        The attribute value.
   * @throws XsltException
   *         XTSE0809 for <code>#default</code> without default namespace,
   *         XTSE0808 for an unbound prefix
   */
  private static void _checkExcludeResultPrefixes (@NonNull final XslElement aEl, @NonNull final String sValue)
  {
    for (final String sToken : XsltNames.tokenize (sValue))
    {
      if ("#all".equals (sToken))
        continue;
      if ("#default".equals (sToken))
      {
        if (aEl.lookupNamespaceUri ("") == null)
          throw XsltException.at (aEl, "XTSE0809", "#default in exclude-result-prefixes, but there is no default namespace");
        continue;
      }
      if (aEl.lookupNamespaceUri (sToken) == null)
        throw XsltException.at (aEl, "XTSE0808", "The prefix '" + sToken + "' in exclude-result-prefixes is not bound");
    }
  }

  /**
   * @param aParent
   *        The parent element.
   * @param aChild
   *        A child of it.
   * @return <code>true</code> if the child is the last instruction of the
   *         parent: everything after it is whitespace-only text or an
   *         xsl:fallback, xsl:param, xsl:on-completion, xsl:sort,
   *         xsl:with-param or xsl:catch element. <code>false</code> if the
   *         child is not among the children.
   */
  private static boolean _isLastInstruction (@NonNull final XslElement aParent, @NonNull final XslElement aChild)
  {
    boolean bSeen = false;
    for (final AbstractXslNode aNode : aParent.getChildren ())
    {
      if (aNode == aChild)
      {
        bSeen = true;
        continue;
      }
      if (!bSeen)
        continue;
      if (aNode instanceof final XslElement aEl)
      {
        if (aEl.isXsl () && NON_INSTRUCTION_SIBLINGS.contains (aEl.getLocalName ()))
          continue;
        return false;
      }
      if (aNode instanceof final XslText aText && !aText.isWhitespaceOnly ())
        return false;
    }
    return bSeen;
  }

  /**
   * @param aEl
   *        The element.
   * @return <code>true</code> if an xsl:iterate is among its proper
   *         ancestors.
   */
  private static boolean _hasIterateAncestor (@NonNull final XslElement aEl)
  {
    for (XslElement aCur = aEl.getParent (); aCur != null; aCur = aCur.getParent ())
      if (aCur.isXsl ("iterate"))
        return true;
    return false;
  }

  /**
   * Check the position of xsl:break or xsl:next-iteration (XSLT 3.0 section
   * 7.2): it must be in a tail position of the body of an xsl:iterate. Walking
   * up from the element, it must be the last instruction of each parent (see
   * {@link #_isLastInstruction(XslElement, XslElement)}), and the walk may
   * pass through xsl:if, xsl:try and xsl:catch, and through
   * xsl:when/xsl:otherwise to their xsl:choose, until it reaches the
   * xsl:iterate; these are the constructs of the spec's definition of tail
   * position. For
   * xsl:next-iteration every xsl:with-param must name a parameter declared
   * on that xsl:iterate.
   *
   * @param aEl
   *        The xsl:break or xsl:next-iteration element.
   * @throws XsltException
   *         XTSE3120 if it is not in a tail position but has an xsl:iterate
   *         ancestor, XTSE0010 if there is no xsl:iterate ancestor, XTSE3130
   *         for an xsl:with-param that matches no parameter
   */
  private static void _checkIterateExit (@NonNull final XslElement aEl)
  {
    XslElement aIterate = null;
    XslElement aCur = aEl;
    while (true)
    {
      final XslElement aParent = aCur.getParent ();
      if (aParent == null)
        break;
      if (!_isLastInstruction (aParent, aCur))
      {
        if (_hasIterateAncestor (aEl))
          throw XsltException.at (aEl, "XTSE3120", "xsl:" + aEl.getLocalName () + " must be the last instruction in its sequence constructor");
        throw XsltException.at (aEl, "XTSE0010", "xsl:" + aEl.getLocalName () + " must appear within xsl:iterate");
      }
      if (aParent.isXsl ())
      {
        final String sLocal = aParent.getLocalName ();
        if ("iterate".equals (sLocal))
        {
          aIterate = aParent;
          break;
        }
        if ("if".equals (sLocal) || "try".equals (sLocal) || "catch".equals (sLocal))
        {
          aCur = aParent;
          continue;
        }
        if (("when".equals (sLocal) || "otherwise".equals (sLocal)) &&
            aParent.getParent () != null &&
            aParent.getParent ().isXsl ("choose"))
        {
          aCur = aParent.getParent ();
          continue;
        }
      }
      break;
    }
    if (aIterate == null)
    {
      if (_hasIterateAncestor (aEl))
        throw XsltException.at (aEl, "XTSE3120", "xsl:" + aEl.getLocalName () + " is not in a permitted position within xsl:iterate");
      throw XsltException.at (aEl, "XTSE0010", "xsl:" + aEl.getLocalName () + " must appear within xsl:iterate");
    }
    if (!aEl.isXsl ("next-iteration"))
      return;
    final ICommonsSet <XdmQName> aDeclared = new CommonsHashSet <> ();
    for (final XslElement aParam : aIterate.getXslChildren ("param"))
    {
      final String sName = aParam.getAttr ("name");
      if (sName != null)
        aDeclared.add (aParam.resolveQName (sName, false));
    }
    for (final XslElement aWithParam : aEl.getXslChildren ("with-param"))
    {
      final String sName = aWithParam.getAttr ("name");
      if (sName != null && !aDeclared.contains (aWithParam.resolveQName (sName, false)))
        throw XsltException.at (aWithParam,
                                "XTSE3130",
                                "xsl:next-iteration/xsl:with-param '" + sName + "' matches no parameter of the enclosing xsl:iterate");
    }
  }

  /**
   * Check the mode attribute of xsl:template (XSLT 3.0 section 6.6.2): a
   * non-empty whitespace-separated list without duplicates of EQNames with
   * bound prefixes, <code>#default</code>, <code>#unnamed</code>, or
   * <code>#all</code> alone.
   *
   * @param aEl
   *        The xsl:template element.
   * @param sMode
   *        The attribute value.
   * @throws XsltException
   *         XTSE0550 for an empty list, a duplicate token, <code>#all</code>
   *         with other tokens or an invalid name, XTSE0280 for an unbound
   *         prefix
   */
  private static void _validateModeList (@NonNull final XslElement aEl, @NonNull final String sMode)
  {
    final String [] aTokens = XsltNames.tokenize (sMode);
    if (aTokens.length == 0)
      throw XsltException.at (aEl, "XTSE0550", "Empty mode list");
    final ICommonsSet <String> aSeen = new CommonsHashSet <> ();
    for (final String sToken : aTokens)
    {
      if (!aSeen.add (sToken))
        throw XsltException.at (aEl, "XTSE0550", "Duplicate mode '" + sToken + "'");
      if ("#all".equals (sToken))
      {
        if (aTokens.length > 1)
          throw XsltException.at (aEl, "XTSE0550", "#all must be the only mode");
      }
      else
        if (!"#default".equals (sToken) && !"#unnamed".equals (sToken))
        {
          if (!XsltNames.isEQName (sToken))
            throw XsltException.at (aEl, "XTSE0550", "The mode '" + sToken + "' is not a valid QName");
          _checkPrefixBound (aEl, sToken);
        }
    }
  }

  /**
   * @param s
   *        A trimmed validation value.
   * @return <code>true</code> for the values a processor without
   *         schema-awareness accepts: strip, preserve and lax.
   */
  private static boolean _isValidationOk (@NonNull final String s)
  {
    return "strip".equals (s) || "preserve".equals (s) || "lax".equals (s);
  }

  /**
   * The validation attributes of a schema-aware processor: validation takes
   * strict, lax, preserve and strip; default-validation only preserve and
   * strip (XSLT 3.0 section 3.15); validation and type are mutually exclusive
   * (XTSE1505).
   */
  private static void _checkSchemaAwareValidation (@NonNull final XslElement aEl,
                                                   @Nullable final String sValidation,
                                                   @Nullable final String sDefVal,
                                                   final boolean bHasType)
  {
    if (sValidation != null)
    {
      final String s = sValidation.trim ();
      if (!_isValidationOk (s) && !"strict".equals (s))
        throw XsltException.at (aEl, "XTSE0020", "validation='" + sValidation + "' is not a valid value");
      if (bHasType)
        throw XsltException.at (aEl, "XTSE1505", "The type and validation attributes are mutually exclusive");
    }
    if (sDefVal != null)
    {
      final String s = sDefVal.trim ();
      if (!"strip".equals (s) && !"preserve".equals (s))
        throw XsltException.at (aEl,
                                "XTSE0020",
                                "default-validation='" + sDefVal + "' is not permitted; the only values are preserve and strip");
    }
  }

  /**
   * Validate the attributes in the XSLT namespace of a literal result element
   * (XSLT 3.0 section 11.1). Without schema-awareness xsl:type and
   * validation values other than strip, preserve and lax are rejected; with it
   * they are checked by
   * {@link #_checkSchemaAwareValidation(XslElement, String, String, boolean)}.
   * An xsl:version must be a decimal number (one below 2.0 is handled when
   * the element is evaluated, see
   * {@link com.helger.phoxtrot.xslt.instr.CoreInstructions#compileInstruction(CompileContext, XslElement)}).
   * Unless in forwards compatible mode, only the attributes
   * of {@link #LRE_XSL_ATTRS} may be in the XSLT namespace. The prefixes of
   * xsl:exclude-result-prefixes and xsl:extension-element-prefixes must be
   * bound, xsl:inherit-namespaces and xsl:expand-text must be booleans.
   *
   * @param aEl
   *        The literal result element.
   * @param bSchemaAware
   *        <code>true</code> for a schema-aware processor.
   * @throws XsltException
   *         XTSE1660, XTSE1505, XTSE0020, XTSE0110 (xsl:version not a
   *         number), XTSE0805, XTSE0808,
   *         XTSE0809, XTSE1430
   */
  private static void _validateLiteralResultElement (@NonNull final XslElement aEl, final boolean bSchemaAware)
  {
    if (bSchemaAware)
      _checkSchemaAwareValidation (aEl,
                                   aEl.getAttribute (XsltNames.NS_XSL, "validation"),
                                   aEl.getAttribute (XsltNames.NS_XSL, "default-validation"),
                                   aEl.getAttribute (XsltNames.NS_XSL, "type") != null);
    else
    {
      if (aEl.getAttribute (XsltNames.NS_XSL, "type") != null)
        throw XsltException.at (aEl, "XTSE1660", "xsl:type requires a schema-aware processor");
      final String sValidation = aEl.getAttribute (XsltNames.NS_XSL, "validation");
      if (sValidation != null && !_isValidationOk (sValidation.trim ()))
        throw XsltException.at (aEl, "XTSE1660", "xsl:validation='" + sValidation + "' requires a schema-aware processor");
      final String sDefVal = aEl.getAttribute (XsltNames.NS_XSL, "default-validation");
      if (sDefVal != null && !_isValidationOk (sDefVal.trim ()))
        throw XsltException.at (aEl, "XTSE1660", "xsl:default-validation='" + sDefVal + "' requires a schema-aware processor");
    }
    final String sVersion = aEl.getAttribute (XsltNames.NS_XSL, "version");
    if (sVersion != null)
    {
      final String s = sVersion.trim ();
      if (!XsltNames.isDecimalLexical (s))
        throw XsltException.at (aEl, "XTSE0110", "xsl:version='" + sVersion + "' is not a valid number");
    }
    for (final XdmQName aName : aEl.getAllAttributes ().keySet ())
      if (XsltNames.NS_XSL.equals (aName.namespaceUri ()) &&
          !LRE_XSL_ATTRS.contains (aName.localName ()) &&
          !aEl.isForwardsCompatible ())
        throw XsltException.at (aEl, "XTSE0805", "xsl:" + aName.localName () + " is not allowed on a literal result element");
    final String sExclude = aEl.getAttribute (XsltNames.NS_XSL, "exclude-result-prefixes");
    if (sExclude != null)
      _checkExcludeResultPrefixes (aEl, sExclude);
    final String sExt = aEl.getAttribute (XsltNames.NS_XSL, "extension-element-prefixes");
    if (sExt != null)
      for (final String sToken : XsltNames.tokenize (sExt))
      {
        final String sUri = aEl.lookupNamespaceUri ("#default".equals (sToken) ? "" : sToken);
        if (sUri == null)
          throw XsltException.at (aEl, "XTSE1430", "The prefix '" + sToken + "' in extension-element-prefixes is not bound");
        // XSLT 3.0 section 24: a prefix bound to a reserved namespace is XTSE0085 (go-xslt fd08749);
        // on an XSLT element the check below raises XTSE0800 (extension-functions-0105)
        if (XsltNames.isReservedNamespace (sUri))
          throw XsltException.at (aEl,
                                  "XTSE0085",
                                  "The prefix '" + sToken + "' in xsl:extension-element-prefixes names a reserved namespace");
      }
    final String sInherit = aEl.getAttribute (XsltNames.NS_XSL, "inherit-namespaces");
    if (sInherit != null)
      _checkBoolean (aEl, "xsl:inherit-namespaces", sInherit);
    final String sExpand = aEl.getAttribute (XsltNames.NS_XSL, "expand-text");
    if (sExpand != null)
      _checkBoolean (aEl, "xsl:expand-text", sExpand);
  }

  /**
   * Check that all children named <code>sFirst</code> come before the rest
   * of the content; whitespace-only text is ignored, and so is xsl:context-item
   * in an xsl:template.
   *
   * @param aEl
   *        The parent element.
   * @param sFirst
   *        The local name of the XSLT element that must come first (sort or
   *        param).
   * @param sCode
   *        The error code to raise.
   * @throws XsltException
   *         with <code>sCode</code> if such an element follows other content
   */
  private static void _checkSortFirst (@NonNull final XslElement aEl, @NonNull final String sFirst, @NonNull final String sCode)
  {
    boolean bSeenBody = false;
    for (final AbstractXslNode aNode : aEl.getChildren ())
    {
      if (aNode instanceof final XslText aText)
      {
        if (!aText.isWhitespaceOnly ())
          bSeenBody = true;
        continue;
      }
      final XslElement aChild = (XslElement) aNode;
      if (aChild.isXsl (sFirst))
      {
        if (bSeenBody)
          throw XsltException.at (aEl, sCode, "xsl:" + sFirst + " must come first in xsl:" + aEl.getLocalName ());
        continue;
      }
      if (aChild.isXsl ("context-item") && aEl.isXsl ("template"))
        continue;
      bSeenBody = true;
    }
  }

  /**
   * @param aEl
   *        The element.
   * @return <code>true</code> if it has no element child and only
   *         whitespace-only text.
   */
  private static boolean _isEmptyContent (@NonNull final XslElement aEl)
  {
    for (final AbstractXslNode aNode : aEl.getChildren ())
      if (aNode instanceof XslElement || !((XslText) aNode).isWhitespaceOnly ())
        return false;
    return true;
  }

  /**
   * Check that an optional attribute, trimmed, has one of the allowed values.
   *
   * @param aEl
   *        The element.
   * @param sAttr
   *        The attribute name (no namespace).
   * @param aAllowed
   *        The allowed values.
   * @throws XsltException
   *         XTSE0020 if the attribute is present with another value
   */
  private static void _checkVocabulary (@NonNull final XslElement aEl, @NonNull final String sAttr, @NonNull final String... aAllowed)
  {
    final String v = aEl.getAttr (sAttr);
    if (v == null)
      return;
    final String s = v.trim ();
    for (final String a : aAllowed)
      if (a.equals (s))
        return;
    throw XsltException.at (aEl, "XTSE0020", sAttr + "='" + s + "' is not allowed on xsl:" + aEl.getLocalName ());
  }

  /**
   * Validate one XSLT element (not its descendants). In this order:
   * <ul>
   * <li>version must be a number (XTSE0110), expand-text a boolean; the
   * validation, default-validation and type attributes are checked for the
   * schema-awareness of the processor (XTSE1660 without it; the type attribute
   * of xsl:function is not meant here); default-collation must name at least
   * one supported collation (XTSE0125);</li>
   * <li>xsl:break and xsl:next-iteration are checked by
   * {@link #_checkIterateExit(XslElement)};</li>
   * <li>the parent must be one of {@link #ALLOWED_PARENTS} (XTSE0010); under
   * a literal result element only xsl:sort and xsl:with-param pass this
   * check;</li>
   * <li>for an element known to {@link XsltElementSpecs}: attributes in no
   * namespace must be defined for it or standard attributes unless in
   * forwards compatible mode, and attributes in the XSLT namespace are never
   * allowed (XTSE0090); required attributes must be present (XTSE0010);</li>
   * <li>the rules of single elements: xsl:template needs match or name, mode
   * and priority only with match, visibility only with name (XTSE0500), and a
   * valid mode list; QName attributes (XTSE0020, XTSE0280); names in a reserved
   * namespace (XTSE0080, except xsl:initial-template) and unprefixed function
   * names (XTSE0740); boolean attributes; single characters of
   * xsl:decimal-format; as and use of xsl:global-context-item and
   * xsl:context-item (XTSE3088, XTSE3089); standalone, html-version and
   * method of xsl:output (XTSE1570); the vocabularies of xsl:mode; the mode
   * of xsl:apply-templates;</li>
   * <li>the content model: text with xml:space="preserve" or an element in an
   * element that must be empty (XTSE0260, also for a literal child or other text),
   * an XSLT child not allowed (XTSE0010, skipped for unknown elements in
   * forwards compatible mode), non-whitespace text where none is allowed
   * (XTSE0010), content next to select where select excludes it (the code of
   * {@link #SELECT_EXCLUSIVE});</li>
   * <li>xsl:param: no tunnel on a stylesheet or function parameter, function
   * parameters always required and without default value (XTSE0760), no
   * select on a required parameter; static variables and parameters only at
   * top level (XTSE0090) and private; xsl:function new-each-time and
   * agreeing override attributes; prefixes of exclude-result-prefixes and
   * extension-element-prefixes (XTSE0808, XTSE0809, XTSE1430, XTSE0800);</li>
   * <li>xsl:number value excludes select, count, from and level (XTSE0975);
   * xsl:for-each-group has exactly one grouping attribute (XTSE1080);
   * xsl:analyze-string child order and at least one substring branch
   * (XTSE1130); xsl:choose has at least one xsl:when before at most one
   * xsl:otherwise; xsl:fork has xsl:sequence children or one
   * xsl:for-each-group; xsl:sort and xsl:param come first;</li>
   * <li>only the first xsl:sort has stable (XTSE1017); xsl:with-param
   * (XTSE0670) and xsl:param (XTSE0580) children have distinct names.</li>
   * </ul>
   *
   * @param aEl
   *        The XSLT element.
   * @param bSchemaAware
   *        <code>true</code> for a schema-aware processor.
   * @throws XsltException
   *         the first violation found
   */
  private static void _validateXslElement (@NonNull final XslElement aEl, final boolean bSchemaAware)
  {
    final String sLocal = aEl.getLocalName ();
    final String sVersion = aEl.getAttr ("version");
    if (sVersion != null && !XsltNames.isDecimalLexical (sVersion.trim ()))
      throw XsltException.at (aEl, "XTSE0110", "version='" + sVersion + "' is not a valid number");
    final String sDefVal = aEl.getAttr ("default-validation");
    final String sExpand = aEl.getAttr ("expand-text");
    if (sExpand != null)
      _checkBoolean (aEl, "expand-text", sExpand);
    final String sValidation = aEl.getAttr ("validation");
    if (bSchemaAware)
      _checkSchemaAwareValidation (aEl, sValidation, sDefVal, aEl.hasAttr ("type") && !"function".equals (sLocal));
    else
    {
      if (sDefVal != null && !_isValidationOk (sDefVal.trim ()))
        throw XsltException.at (aEl, "XTSE1660", "default-validation='" + sDefVal + "' requires a schema-aware processor");
      if (sValidation != null && "strict".equals (sValidation.trim ()))
        throw XsltException.at (aEl, "XTSE1660", "validation='strict' requires a schema-aware processor");
      if (aEl.hasAttr ("type") && !"function".equals (sLocal))
        throw XsltException.at (aEl, "XTSE1660", "The type attribute requires a schema-aware processor");
    }
    final String sDefColl = aEl.getAttr ("default-collation");
    if (sDefColl != null)
    {
      boolean bFound = false;
      for (final String sToken : XsltNames.tokenize (sDefColl))
        if (CollationRegistry.getCollation (CollationRegistry.resolveUri (sToken, aEl.getStaticBaseUri ())) != null)
        {
          bFound = true;
          break;
        }
      if (!bFound)
        throw XsltException.at (aEl, "XTSE0125", "default-collation='" + sDefColl + "' names no supported collation");
    }
    if ("break".equals (sLocal) || "next-iteration".equals (sLocal))
      _checkIterateExit (aEl);

    final ICommonsSet <String> aParents = ALLOWED_PARENTS.get (sLocal);
    final XslElement aParent = aEl.getParent ();
    if (aParents != null && aParent != null)
    {
      if (aParent.isXsl () && !aParents.contains (aParent.getLocalName ()))
        throw XsltException.at (aEl, "XTSE0010", "xsl:" + sLocal + " is not allowed inside xsl:" + aParent.getLocalName ());
      if (!aParent.isXsl () && !"sort".equals (sLocal) && !"with-param".equals (sLocal))
        throw XsltException.at (aEl, "XTSE0010", "xsl:" + sLocal + " is not allowed inside a literal result element");
    }

    final XsltElementSpecs.Spec aSpec = XsltElementSpecs.getSpec (sLocal);
    if (aSpec == null)
      return;
    for (final XdmQName aName : aEl.getAllAttributes ().keySet ())
    {
      if (aName.namespaceUri ().isEmpty ())
      {
        final String sAttr = aName.localName ();
        if (aSpec.attrs ().contains (sAttr) ||
            XsltElementSpecs.STANDARD_ATTRIBUTES.contains (sAttr) ||
            aEl.isForwardsCompatible ())
          continue;
        throw XsltException.at (aEl, "XTSE0090", "The attribute '" + sAttr + "' is not allowed on xsl:" + sLocal);
      }
      if (XsltNames.NS_XSL.equals (aName.namespaceUri ()))
        throw XsltException.at (aEl, "XTSE0090", "The attribute xsl:" + aName.localName () + " is not allowed on xsl:" + sLocal);
    }
    for (final String sReq : aSpec.required ())
      if (!aEl.hasAttr (sReq))
        throw XsltException.at (aEl, "XTSE0010", "xsl:" + sLocal + " requires the attribute " + sReq);

    if ("template".equals (sLocal))
    {
      final boolean bMatch = aEl.hasAttr ("match");
      final boolean bName = aEl.hasAttr ("name");
      if (!bMatch && !bName)
        throw XsltException.at (aEl, "XTSE0500", "xsl:template requires a match or name attribute");
      if (!bMatch && (aEl.hasAttr ("mode") || aEl.hasAttr ("priority")))
        throw XsltException.at (aEl, "XTSE0500", "mode and priority require a match attribute");
      if (aEl.hasAttr ("mode"))
        _validateModeList (aEl, aEl.getAttr ("mode"));
      if (!bName && aEl.hasAttr ("visibility"))
        throw XsltException.at (aEl, "XTSE0500", "A template without a name cannot have a visibility");
    }

    final ICommonsSet <String> aQNames = QNAME_ATTRS.get (sLocal);
    if (aQNames != null)
      for (final String sAttr : aQNames)
      {
        final String v = aEl.getAttr (sAttr);
        if (v != null)
        {
          if (!XsltNames.isEQName (v.trim ()))
            throw XsltException.at (aEl, "XTSE0020", sAttr + "='" + v + "' is not a valid QName");
          _checkPrefixBound (aEl, v);
        }
      }
    if (RESERVED_NS_NAMES.contains (sLocal))
    {
      final String sName = aEl.getAttr ("name");
      if (sName != null && !sName.isEmpty ())
      {
        final XdmQName aName = aEl.resolveQName (sName, false);
        if (aName != null)
        {
          final boolean bInitial = "template".equals (sLocal) &&
                                   XsltNames.NS_XSL.equals (aName.namespaceUri ()) &&
                                   "initial-template".equals (aName.localName ());
          if (!bInitial && (XsltNames.NS_XSL.equals (aName.namespaceUri ()) ||
                            XdmConstants.NS_XML.equals (aName.namespaceUri ()) ||
                            ("function".equals (sLocal) && XsltNames.isReservedNamespace (aName.namespaceUri ()))))
            throw XsltException.at (aEl, "XTSE0080", "'" + sName + "' uses a reserved namespace");
          if ("function".equals (sLocal) && aName.namespaceUri ().isEmpty ())
            throw XsltException.at (aEl, "XTSE0740", "A stylesheet function must have a prefixed name");
        }
      }
    }
    final ICommonsSet <String> aBools = BOOL_ATTRS.get (sLocal);
    if (aBools != null)
      for (final String sAttr : aBools)
      {
        final String v = aEl.getAttr (sAttr);
        if (v != null)
          _checkBoolean (aEl, sAttr, v);
      }
    final ICommonsSet <String> aBoolAvts = BOOL_AVT_ATTRS.get (sLocal);
    if (aBoolAvts != null)
      for (final String sAttr : aBoolAvts)
      {
        final String v = aEl.getAttr (sAttr);
        if (v != null && v.indexOf ('{') < 0 && v.indexOf ('}') < 0)
          _checkBoolean (aEl, sAttr, v);
      }
    if ("decimal-format".equals (sLocal))
      for (final Map.Entry <XdmQName, String> aEntry : aEl.getAllAttributes ().entrySet ())
        if (aEntry.getKey ().namespaceUri ().isEmpty () &&
            ONE_CHAR_ATTRS.contains (aEntry.getKey ().localName ()) &&
            aEntry.getValue ().codePointCount (0, aEntry.getValue ().length ()) != 1)
          throw XsltException.at (aEl,
                                  "XTSE0020",
                                  "xsl:decimal-format/@" + aEntry.getKey ().localName () + " must be a single character");
    if ("global-context-item".equals (sLocal) || "context-item".equals (sLocal))
    {
      final String sAs = aEl.getAttr ("as");
      if (sAs != null && !sAs.trim ().isEmpty () && "?*+".indexOf (sAs.trim ().charAt (sAs.trim ().length () - 1)) >= 0)
        throw XsltException.at (aEl, "XTSE0020", "as='" + sAs + "' must be an item type without occurrence indicator");
      final String sUse = aEl.getAttr ("use");
      if (sUse != null && !"required".equals (sUse.trim ()) && !"optional".equals (sUse.trim ()) && !"absent".equals (sUse.trim ()))
        throw XsltException.at (aEl, "XTSE0020", "use='" + sUse + "' is not allowed on xsl:global-context-item");
      if (aEl.hasAttr ("as") && sUse != null && "absent".equals (sUse.trim ()))
        throw XsltException.at (aEl,
                                "context-item".equals (sLocal) ? "XTSE3088" : "XTSE3089",
                                "use='absent' cannot be combined with an as attribute");
    }
    if ("output".equals (sLocal))
    {
      final String sStandalone = aEl.getAttr ("standalone");
      if (sStandalone != null && !XsltNames.isXsltBooleanLexical (sStandalone) && !"omit".equals (sStandalone.trim ()))
        throw XsltException.at (aEl, "XTSE0020", "standalone='" + sStandalone + "' is not allowed");
      final String sHtmlVersion = aEl.getAttr ("html-version");
      if (sHtmlVersion != null && !XsltNames.isDecimalLexical (sHtmlVersion.trim ()))
        throw XsltException.at (aEl, "XTSE0020", "html-version='" + sHtmlVersion + "' is not a number");
      final String sMethod = aEl.getAttr ("method");
      if (sMethod != null)
      {
        final String s = sMethod.trim ();
        if (!XsltNames.isEQName (s))
          throw XsltException.at (aEl, "XTSE1570", "method='" + sMethod + "' is not a valid QName");
        if (s.indexOf (':') < 0 && !s.startsWith ("Q{"))
          switch (s)
          {
            case "xml", "html", "xhtml", "text", "json", "adaptive":
              break;
            default:
              throw XsltException.at (aEl, "XTSE1570", "method='" + sMethod + "' is not a known output method");
          }
      }
    }
    if ("mode".equals (sLocal))
    {
      _checkVocabulary (aEl, "on-no-match", "deep-copy", "shallow-copy", "deep-skip", "shallow-skip", "text-only-copy", "fail");
      _checkVocabulary (aEl, "on-multiple-match", "use-last", "fail");
      _checkVocabulary (aEl, "typed", "yes", "no", "true", "false", "1", "0", "lax", "strict", "unspecified");
      // A mode cannot be abstract (XSLT 3.0 section 6.6.1)
      _checkVocabulary (aEl, "visibility", "public", "private", "final");
      if (!aEl.hasAttr ("name") && aEl.hasAttr ("visibility") && !"private".equals (aEl.getAttr ("visibility").trim ()))
        throw XsltException.at (aEl, "XTSE0020", "The unnamed mode can only be private");
    }
    if ("apply-templates".equals (sLocal) && aEl.hasAttr ("mode"))
    {
      final String m = aEl.getAttr ("mode").trim ();
      if (!"#current".equals (m) && !"#default".equals (m) && !"#unnamed".equals (m))
      {
        if (!XsltNames.isEQName (m))
          throw XsltException.at (aEl, "XTSE0020", "mode='" + m + "' is not a valid mode name");
        _checkPrefixBound (aEl, m);
      }
    }

    // Content model
    final ICommonsSet <String> aChildren = aSpec.children ();
    if (aChildren != null)
      for (final AbstractXslNode aNode : aEl.getChildren ())
      {
        if (aNode instanceof final XslText aText)
        {
          // Any text but white space that is stripped (XSLT 3.0 section 4.3)
          if (aChildren.isEmpty () &&
              !"text".equals (sLocal) &&
              !aText.getValue ().isEmpty () &&
              (aText.isXmlSpacePreserve () || !aText.isWhitespaceOnly ()))
            throw XsltException.at (aEl, "XTSE0260", "xsl:" + sLocal + " must be empty");
          continue;
        }
        final XslElement aChild = (XslElement) aNode;
        if (aChildren.isEmpty ())
          throw XsltException.at (aEl, "XTSE0260", "xsl:" + sLocal + " must be empty");
        if (!aChild.isXsl () || !aChildren.contains (aChild.getLocalName ()))
        {
          if (aChild.isXsl () && aChild.isForwardsCompatible () && !XsltElementSpecs.isKnown (aChild.getLocalName ()))
            continue;
          throw XsltException.at (aChild, "XTSE0010", "<" + aChild.getName ().getLexicalName () + "> is not allowed inside xsl:" + sLocal);
        }
      }
    if (aSpec.noText ())
      for (final AbstractXslNode aNode : aEl.getChildren ())
        if (aNode instanceof final XslText aText && !aText.isWhitespaceOnly ())
          throw XsltException.at (aEl, "XTSE0010", "Text is not allowed inside xsl:" + sLocal);

    final Object [] aExcl = SELECT_EXCLUSIVE.get (sLocal);
    if (aExcl != null && aEl.hasAttr ("select"))
    {
      @SuppressWarnings ("unchecked")
      final ICommonsSet <String> aAllowed = (ICommonsSet <String>) aExcl[1];
      for (final AbstractXslNode aNode : aEl.getChildren ())
      {
        final boolean bBad = aNode instanceof final XslText aText ? !aText.isWhitespaceOnly ()
                                                                  : !((XslElement) aNode).isXsl () ||
                                                                    !aAllowed.contains (((XslElement) aNode).getLocalName ());
        if (bBad)
          throw XsltException.at (aEl, (String) aExcl[0], "xsl:" + sLocal + " must have empty content when select is present");
      }
    }

    if ("param".equals (sLocal))
    {
      final String sTunnel = aEl.getAttr ("tunnel");
      if (sTunnel != null && XsltNames.isXsltTrue (sTunnel) && aParent != null && aParent.isXsl ())
      {
        final String sP = aParent.getLocalName ();
        if ("stylesheet".equals (sP) || "transform".equals (sP) || "package".equals (sP) || "function".equals (sP))
          throw XsltException.at (aEl, "XTSE0020", "A tunnel parameter is not allowed on xsl:" + sP);
      }
      final String sRequired = aEl.getAttr ("required");
      if (sRequired != null && !XsltNames.isXsltTrue (sRequired) && aParent != null && aParent.isXsl ("function"))
        throw XsltException.at (aEl, "XTSE0020", "A parameter of xsl:function is always required");
      if (sRequired != null && XsltNames.isXsltTrue (sRequired) && aEl.hasAttr ("select"))
        throw XsltException.at (aEl, "XTSE0010", "A required parameter cannot have a select attribute");
      // An explicitly mandatory parameter must be empty (XSLT 3.0 section 9.2.1)
      if (sRequired != null && XsltNames.isXsltTrue (sRequired) && !_isEmptyContent (aEl))
        throw XsltException.at (aEl, "XTSE0010", "A required parameter cannot have content");
      if (aParent != null && aParent.isXsl ("function") && (aEl.hasAttr ("select") || !_isEmptyContent (aEl)))
        throw XsltException.at (aEl, "XTSE0760", "A parameter of xsl:function cannot have a default value");
    }
    if ("param".equals (sLocal) || "variable".equals (sLocal))
    {
      final String sStatic = aEl.getAttr ("static");
      if (sStatic != null && XsltNames.isXsltTrue (sStatic))
      {
        final boolean bTop = aParent != null &&
                             aParent.isXsl () &&
                             ("stylesheet".equals (aParent.getLocalName ()) ||
                              "transform".equals (aParent.getLocalName ()) ||
                              "package".equals (aParent.getLocalName ()) ||
                              "override".equals (aParent.getLocalName ()));
        if (!bTop)
          throw XsltException.at (aEl, "XTSE0090", "static='yes' is only allowed on a top-level xsl:" + sLocal);
        final String sVis = aEl.getAttr ("visibility");
        if (sVis != null && !"private".equals (sVis.trim ()))
          throw XsltException.at (aEl, "XTSE0020", "A static variable must be private");
      }
    }
    if ("function".equals (sLocal))
    {
      final String sNet = aEl.getAttr ("new-each-time");
      if (sNet != null && !"yes".equals (sNet) && !"no".equals (sNet) && !"maybe".equals (sNet))
        throw XsltException.at (aEl, "XTSE0020", "new-each-time='" + sNet + "' is not yes, no or maybe");
      final String sOv = aEl.getAttr ("override");
      final String sOvExt = aEl.getAttr ("override-extension-function");
      if (sOv != null && sOvExt != null && XsltNames.isXsltTrue (sOv) != XsltNames.isXsltTrue (sOvExt))
        throw XsltException.at (aEl, "XTSE0020", "override and override-extension-function conflict");
    }
    final String sExclude = aEl.getAttr ("exclude-result-prefixes");
    if (sExclude != null)
      _checkExcludeResultPrefixes (aEl, sExclude);
    final String sExt = aEl.getAttr ("extension-element-prefixes");
    if (sExt != null)
      for (final String sToken : XsltNames.tokenize (sExt))
      {
        if ("#all".equals (sToken))
          continue;
        final String sUri = aEl.lookupNamespaceUri ("#default".equals (sToken) ? "" : sToken);
        if (sUri == null)
          throw XsltException.at (aEl, "XTSE1430", "The prefix '" + sToken + "' in extension-element-prefixes is not bound");
        if (XsltNames.isReservedNamespace (sUri))
          throw XsltException.at (aEl, "XTSE0800", "The prefix '" + sToken + "' in extension-element-prefixes names a reserved namespace");
      }

    switch (sLocal)
    {
      case "number":
        if (aEl.hasAttr ("value"))
          for (final String s : new String [] { "select", "count", "from", "level" })
            if (aEl.hasAttr (s))
              throw XsltException.at (aEl, "XTSE0975", "The value attribute of xsl:number excludes " + s);
        break;
      case "for-each-group":
      {
        int n = 0;
        for (final String s : new String [] { "group-by", "group-adjacent", "group-starting-with", "group-ending-with" })
          if (aEl.hasAttr (s))
            n++;
        if (n != 1)
          throw XsltException.at (aEl, "XTSE1080", "xsl:for-each-group requires exactly one grouping attribute");
        _checkSortFirst (aEl, "sort", "XTSE0010");
        break;
      }
      case "analyze-string":
      {
        int nState = 0;
        boolean bAny = false;
        for (final XslElement aChild : aEl.getElementChildren ())
          switch (aChild.getLocalName ())
          {
            case "matching-substring":
              if (nState > 0)
                throw XsltException.at (aEl, "XTSE0010", "xsl:matching-substring must come first");
              bAny = true;
              nState = 1;
              break;
            case "non-matching-substring":
              if (nState > 1)
                throw XsltException.at (aEl, "XTSE0010", "xsl:non-matching-substring must precede xsl:fallback");
              bAny = true;
              nState = 2;
              break;
            default:
              nState = 2;
              break;
          }
        if (!bAny)
          throw XsltException.at (aEl, "XTSE1130", "xsl:analyze-string requires xsl:matching-substring or xsl:non-matching-substring");
        break;
      }
      case "choose":
      {
        boolean bWhen = false;
        boolean bOtherwise = false;
        for (final XslElement aChild : aEl.getElementChildren ())
          if (aChild.isXsl ("when"))
          {
            if (bOtherwise)
              throw XsltException.at (aEl, "XTSE0010", "xsl:when must precede xsl:otherwise");
            bWhen = true;
          }
          else
            if (aChild.isXsl ("otherwise"))
            {
              if (bOtherwise)
                throw XsltException.at (aEl, "XTSE0010", "xsl:choose allows at most one xsl:otherwise");
              bOtherwise = true;
            }
        if (!bWhen)
          throw XsltException.at (aEl, "XTSE0010", "xsl:choose requires at least one xsl:when");
        break;
      }
      case "fork":
      {
        // Either xsl:sequence children or a single xsl:for-each-group, each
        // with xsl:fallback around (section 17)
        int nSequences = 0;
        int nGroups = 0;
        for (final XslElement aChild : aEl.getElementChildren ())
          if (aChild.isXsl ("sequence"))
            nSequences++;
          else
            if (aChild.isXsl ("for-each-group"))
              nGroups++;
        if (nGroups > 1 || (nGroups == 1 && nSequences > 0))
          throw XsltException.at (aEl, "XTSE0010", "xsl:fork contains either xsl:sequence children or a single xsl:for-each-group");
        break;
      }
      case "template":
      case "function":
        _checkSortFirst (aEl, "param", "XTSE0010");
        break;
      case "for-each":
      case "perform-sort":
        _checkSortFirst (aEl, "sort", "XTSE0010");
        break;
      default:
        break;
    }

    // Only the first xsl:sort may have a stable attribute (XTSE1017)
    final ICommonsList <XslElement> aSorts = aEl.getXslChildren ("sort");
    for (int i = 1; i < aSorts.size (); ++i)
      if (aSorts.get (i).hasAttr ("stable"))
        throw XsltException.at (aSorts.get (i), "XTSE1017", "Only the first xsl:sort may have a stable attribute");

    // Duplicate with-param (XTSE0670) and param (XTSE0580) names
    final ICommonsSet <XdmQName> aWithParams = new CommonsHashSet <> ();
    final ICommonsSet <XdmQName> aParams = new CommonsHashSet <> ();
    for (final XslElement aChild : aEl.getElementChildren ())
    {
      if (!aChild.isXsl ("with-param") && !aChild.isXsl ("param"))
        continue;
      final String sName = aChild.getAttr ("name");
      final XdmQName aName = sName == null ? null : aChild.resolveQName (sName, false);
      if (aName == null)
        continue;
      if (aChild.isXsl ("with-param") ? !aWithParams.add (aName) : !aParams.add (aName))
        throw XsltException.at (aChild,
                                aChild.isXsl ("with-param") ? "XTSE0670" : "XTSE0580",
                                "Duplicate xsl:" + aChild.getLocalName () + " '" + sName + "'");
    }
  }

  /**
   * @param aEl
   *        The element.
   * @return <code>true</code> for xsl:stylesheet, xsl:transform or
   *         xsl:package.
   */
  private static boolean _isStylesheetRoot (@NonNull final XslElement aEl)
  {
    return aEl.isXsl ("stylesheet") || aEl.isXsl ("transform") || aEl.isXsl ("package");
  }

  /**
   * Check whether a child of a stylesheet module root is ignored with its
   * content under forwards compatible behaviour (XSLT 3.0 section 3.10): an
   * XSLT element with an effective version above 3.0 that XSLT 3.0 does not
   * allow there, an unknown one or one allowed only elsewhere (xsl:expose
   * outside xsl:package).
   *
   * @param aChild
   *        A child element of xsl:stylesheet, xsl:transform or xsl:package.
   * @return <code>true</code> if it is ignored.
   */
  public static boolean isIgnoredTopLevelElement (@NonNull final XslElement aChild)
  {
    if (!aChild.isXsl () || !aChild.isForwardsCompatible ())
      return false;
    final String sLocal = aChild.getLocalName ();
    if (!TOP_LEVEL_DECLARATIONS.contains (sLocal))
      return true;
    final ICommonsSet <String> aParents = ALLOWED_PARENTS.get (sLocal);
    return aParents != null && aChild.getParent () != null && !aParents.contains (aChild.getParent ().getLocalName ());
  }

  /**
   * Validate a module tree for a processor without schema-awareness; see
   * {@link #validateTree(XslElement, boolean)}.
   *
   * @param aEl
   *        The element to start at (module root).
   */
  public static void validateTree (@NonNull final XslElement aEl)
  {
    validateTree (aEl, false);
  }

  /**
   * The recursion of {@link #validateTree(XslElement, boolean)}.
   *
   * @param nDepth
   *        The nesting depth of the element below the start element.
   * @throws XsltException
   *         XPDY0130 if the tree is nested deeper than
   *         {@link StylesheetLoader#MAX_DEPTH}
   */
  private static void _validateTreeRecursive (@NonNull final XslElement aEl, final boolean bSchemaAware, final int nDepth)
  {
    if (nDepth >= StylesheetLoader.MAX_DEPTH)
      throw XsltException.at (aEl, "XPDY0130", "The stylesheet is nested more than " + StylesheetLoader.MAX_DEPTH + " levels deep");
    if (aEl.isXsl () && aEl.isForwardsCompatible () && !XsltElementSpecs.isKnown (aEl.getLocalName ()))
      return;
    if (aEl.isXsl ())
      _validateXslElement (aEl, bSchemaAware);
    else
      _validateLiteralResultElement (aEl, bSchemaAware);
    // An inline schema is not part of the stylesheet
    if (bSchemaAware && aEl.isXsl ("import-schema"))
      return;
    final boolean bSheet = _isStylesheetRoot (aEl);
    for (final AbstractXslNode aNode : aEl.getChildren ())
    {
      if (aNode instanceof final XslText aText)
      {
        if (bSheet && !aText.isWhitespaceOnly ())
          throw XsltException.at (aEl, "XTSE0120", "Text is not allowed at the top level of a stylesheet");
        continue;
      }
      final XslElement aChild = (XslElement) aNode;
      if (bSheet && isIgnoredTopLevelElement (aChild))
        continue;
      _validateTreeRecursive (aChild, bSchemaAware, nDepth + 1);
    }
  }

  /**
   * Validate a module tree: each XSLT element with
   * {@link #_validateXslElement(XslElement, boolean)}, each literal result
   * element with {@link #_validateLiteralResultElement(XslElement, boolean)},
   * then its children recursively. An unknown XSLT element in forwards
   * compatible mode is skipped with its content, and so is a top-level child
   * that {@link #isIgnoredTopLevelElement(XslElement)} ignores.
   * With schema-awareness the content of xsl:import-schema (an inline schema)
   * is not validated. The recursion depth follows the nesting depth of the
   * stylesheet and is limited to {@link StylesheetLoader#MAX_DEPTH}.
   *
   * @param aEl
   *        The element to start at (module root).
   * @param bSchemaAware
   *        <code>true</code> for a schema-aware processor (validation and type
   *        attributes are allowed).
   * @throws XsltException
   *         the first static error found, including XTSE0120 for
   *         non-whitespace text directly in xsl:stylesheet, xsl:transform or
   *         xsl:package; XPDY0130 for a tree nested too deeply
   */
  public static void validateTree (@NonNull final XslElement aEl, final boolean bSchemaAware)
  {
    _validateTreeRecursive (aEl, bSchemaAware, 0);
  }
}
