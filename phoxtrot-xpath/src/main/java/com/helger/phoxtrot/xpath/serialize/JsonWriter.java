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
package com.helger.phoxtrot.xpath.serialize;

import java.util.ArrayDeque;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.base.string.StringHex;
import com.helger.collection.commons.CommonsHashSet;
import com.helger.collection.commons.ICommonsSet;
import com.helger.phoxtrot.xdm.ENodeKind;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.value.EAtomicType;
import com.helger.phoxtrot.xpath.value.XdmArray;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmMap;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * The JSON output method (Serialization 3.1 section 9). Nested maps and arrays
 * are processed with an explicit work stack.
 *
 * @author Philip Helger
 */
@NotThreadSafe
final class JsonWriter
{
  /**
   * A value still to be written on the work stack, with the nesting depth
   * used for indentation.
   */
  @Immutable
  private record Task (XdmSequence value, int depth)
  {}

  /**
   * The maximum number of members of an object whose names are checked for duplicates by comparing
   * each with those before it; larger objects use a hash set.
   */
  static final int MAX_LINEAR_DUPLICATE_CHECK = 8;

  /*
   * The ASCII characters a JSON string holds as they are: the printable ones except the quotation
   * mark, the reverse solidus and the solidus.
   */
  private static final boolean [] AS_IS = new boolean [0x80];
  static
  {
    for (char c = 0x20; c < 0x7F; c++)
      AS_IS[c] = c != '"' && c != '\\' && c != '/';
  }

  private final SerializationParams m_aParams;
  private final OutputCharset m_aCharset;
  private final StringBuilder m_aSB;

  JsonWriter (@NonNull final SerializationParams aParams,
              @NonNull final OutputCharset aCharset,
              @NonNull final StringBuilder aSB)
  {
    m_aParams = aParams;
    m_aCharset = aCharset;
    m_aSB = aSB;
  }

  /**
   * Append one character of a JSON string that is not written as part of a run: the quotation mark,
   * the reverse solidus, the solidus and the control characters with their escapes, the other
   * control characters #x0 to #x1F and #x7F to #x9F as a <code>u</code> escape with four upper-case
   * hexadecimal digits, a character the encoding cannot represent as the <code>u</code> escapes (lower
   * case) of its UTF-16 code units, every other character as it is.
   *
   * @param aTarget
   *        Target.
   * @param cp
   *        The code point.
   * @param aCharset
   *        Output repertoire; may be <code>null</code> for one that represents every character.
   */
  private static void _appendCharacter (@NonNull final StringBuilder aTarget,
                                        final int cp,
                                        @Nullable final OutputCharset aCharset)
  {
    switch (cp)
    {
      case '"':
        aTarget.append ("\\\"");
        break;
      case '\\':
        aTarget.append ("\\\\");
        break;
      case '/':
        aTarget.append ("\\/");
        break;
      case '\b':
        aTarget.append ("\\b");
        break;
      case '\f':
        aTarget.append ("\\f");
        break;
      case '\n':
        aTarget.append ("\\n");
        break;
      case '\r':
        aTarget.append ("\\r");
        break;
      case '\t':
        aTarget.append ("\\t");
        break;
      default:
        if (cp < 0x20 || (cp >= 0x7F && cp <= 0x9F))
        {
          // F&O 3.1 §17.5.4 (xml-to-json): upper-case hexadecimal
          StringHex.appendHexStringLeadingZero (aTarget.append ("\\u"), cp, 4, true);
        }
        else
          if (aCharset != null && !aCharset.canEncode (cp))
          {
            for (final char c : Character.toChars (cp))
              StringHex.appendHexStringLeadingZero (aTarget.append ("\\u"), c, 4, false);
          }
          else
            aTarget.appendCodePoint (cp);
    }
  }

  /**
   * Append the characters of a JSON string, escaped (see
   * {@link #_appendCharacter(StringBuilder, int, OutputCharset)}). Runs of characters that need no
   * escape are appended in one piece.
   *
   * @param aTarget
   *        Target.
   * @param sRun
   *        The characters, character map and normalisation already applied.
   * @param aCharset
   *        Output repertoire; may be <code>null</code> for one that represents every character.
   */
  private static void _appendEscaped (@NonNull final StringBuilder aTarget,
                                      @NonNull final String sRun,
                                      @Nullable final OutputCharset aCharset)
  {
    // From U+00A0 on nothing is escaped if the encoding can represent every character
    final boolean bEncodesAll = aCharset == null || aCharset.canEncodeAll ();
    final int nLen = sRun.length ();
    // The start of the run of characters written as they are, not yet appended
    int nRunStart = 0;
    for (int i = 0; i < nLen;)
    {
      final char c = sRun.charAt (i);
      // Fast path: a character without escaping extends the run, which is
      // appended in one go (a surrogate as one of the pair or on its own,
      // as the code point would be written)
      if (c < 0x80 ? AS_IS[c] : (bEncodesAll && c >= 0xA0))
      {
        i++;
        continue;
      }
      if (nRunStart < i)
        aTarget.append (sRun, nRunStart, i);
      final int cp = sRun.codePointAt (i);
      i += Character.charCount (cp);
      nRunStart = i;
      _appendCharacter (aTarget, cp, aCharset);
    }
    if (nRunStart < nLen)
      aTarget.append (sRun, nRunStart, nLen);
  }

  /**
   * Append a JSON string literal.
   *
   * @param aSB
   *        Target.
   * @param s
   *        The string.
   * @param aCharset
   *        Output repertoire, character map and normalisation; may be
   *        <code>null</code> for plain UTF-8 without a character map.
   * @param bApplyCharMap
   *        <code>false</code> for text that was already character-mapped.
   */
  static void appendString (@NonNull final StringBuilder aSB,
                            @NonNull final String s,
                            @Nullable final OutputCharset aCharset,
                            final boolean bApplyCharMap)
  {
    aSB.append ('"');
    if (aCharset == null)
      _appendEscaped (aSB, s, null);
    else
      if (bApplyCharMap && aCharset.hasCharacterMap ())
        aCharset.mapAndEscape (aSB, s, (aTarget, sRun) -> _appendEscaped (aTarget, sRun, aCharset));
      else
      {
        // Without a character map, mapAndEscape would only normalise
        _appendEscaped (aSB, aCharset.normalize (s), aCharset);
      }
    aSB.append ('"');
  }

  /**
   * @param nDepth
   *        The nesting depth of the line that follows.
   * @return A line feed plus two spaces per depth level if the indent
   *         parameter is set, the empty string otherwise.
   */
  @NonNull
  private String _getNewline (final int nDepth)
  {
    if (!m_aParams.isIndent ())
      return "";
    final StringBuilder aSB = new StringBuilder (1 + 2 * nDepth).append ('\n');
    for (int i = 0; i < nDepth; ++i)
      aSB.append ("  ");
    return aSB.toString ();
  }

  /**
   * Serialize a node with the method of the json-node-output-method parameter
   * (Serialization 3.1 section 9): the other parameters are taken over,
   * but without XML declaration, indentation, item separator and byte order
   * mark. The caller writes the result as a JSON string.
   *
   * @param aNode
   *        The node.
   * @return The serialized node.
   * @throws XPathException
   *         SENR0001 for an attribute or namespace node, and the errors of the
   *         nested serialization
   */
  @NonNull
  private String _serializeNode (@NonNull final IXdmNode aNode)
  {
    if (aNode.getKind () == ENodeKind.ATTRIBUTE || aNode.getKind () == ENodeKind.NAMESPACE)
      throw XPathException.of ("SENR0001", "An attribute or namespace node cannot be serialized as JSON");
    final SerializationParams aNodeParams = new SerializationParams (m_aParams);
    aNodeParams.setMethod (m_aParams.getJsonNodeOutputMethod ());
    aNodeParams.setOmitXmlDeclaration (true);
    aNodeParams.setIndent (false);
    aNodeParams.setItemSeparator (null);
    aNodeParams.setByteOrderMark (false);
    return XdmSerializer.serialize (XdmSequence.of (aNode), aNodeParams);
  }

  /**
   * Write an atomic value: a numeric value as its lexical form, a boolean as
   * <code>true</code> or <code>false</code>, every other value as a JSON
   * string of its lexical form with the character map applied.
   *
   * @param aAtomic
   *        The value.
   * @throws XPathException
   *         SERE0020 for an xs:double or xs:float NaN or infinity
   */
  private void _writeAtomic (@NonNull final XdmAtomic aAtomic)
  {
    final EAtomicType eType = aAtomic.getType ();
    if (eType.isNumeric ())
    {
      final double d = aAtomic.getAsDouble ();
      if ((eType == EAtomicType.DOUBLE || eType == EAtomicType.FLOAT) && (Double.isNaN (d) || Double.isInfinite (d)))
        throw XPathException.of ("SERE0020", "The number " + aAtomic.getLexical () + " cannot be serialized as JSON");
      m_aSB.append (aAtomic.getLexical ());
    }
    else
      if (eType == EAtomicType.BOOLEAN)
        m_aSB.append (aAtomic.getBoolean () ? "true" : "false");
      else
        appendString (m_aSB, aAtomic.getLexical (), m_aCharset, true);
  }

  /**
   * Check the member names of an object for duplicates (Serialization 3.1 section 9, SERE0022, without
   * allow-duplicate-names). The first name, in the order of the members, that equals a name before
   * it is reported.
   *
   * @param aNames
   *        The member names in the order they are written.
   * @throws XPathException
   *         SERE0022 for a duplicate name
   */
  private static void _checkDuplicateNames (@NonNull final String [] aNames)
  {
    final int nCount = aNames.length;
    // Fast path: a small object compares each name with those before it
    // instead of building a hash set
    if (nCount <= MAX_LINEAR_DUPLICATE_CHECK)
    {
      for (int i = 1; i < nCount; ++i)
        for (int j = 0; j < i; ++j)
          if (aNames[i].equals (aNames[j]))
            throw XPathException.of ("SERE0022", "The map has two keys with the string value '" + aNames[i] + "'");
      return;
    }
    final ICommonsSet <String> aSeen = new CommonsHashSet <> (nCount);
    for (final String sName : aNames)
      if (!aSeen.add (sName))
        throw XPathException.of ("SERE0022", "The map has two keys with the string value '" + sName + "'");
  }

  /**
   * Write a value.
   *
   * @param aValue
   *        The sequence to serialise: empty (null) or a single item.
   */
  void write (@NonNull final XdmSequence aValue)
  {
    final ArrayDeque <Object> aStack = new ArrayDeque <> ();
    aStack.push (new Task (aValue, 0));
    while (!aStack.isEmpty ())
    {
      final Object aTop = aStack.pop ();
      if (aTop instanceof final String sLiteral)
      {
        m_aSB.append (sLiteral);
        continue;
      }
      final Task aTask = (Task) aTop;
      final XdmSequence aSeq = aTask.value ();
      if (aSeq.isEmpty ())
      {
        m_aSB.append ("null");
        continue;
      }
      if (aSeq.size () > 1)
        throw XPathException.of ("SERE0023", "A sequence of " + aSeq.size () + " items cannot be serialized as JSON");
      final IXdmItem aItem = aSeq.get (0);
      final int nDepth = aTask.depth ();
      if (aItem instanceof final XdmMap aMap)
      {
        if (aMap.isEmpty ())
        {
          m_aSB.append ("{}");
          continue;
        }
        m_aSB.append ('{');
        final var aEntries = aMap.getAllEntries ();
        // The member names, each computed once
        final String [] aNames = new String [aEntries.size ()];
        for (int i = 0; i < aNames.length; ++i)
          aNames[i] = aEntries.get (i).key ().getLexical ();
        // Fast path: with allow-duplicate-names nothing is checked
        if (!m_aParams.isAllowDuplicateNames ())
          _checkDuplicateNames (aNames);
        // Push in reverse order
        aStack.push (_getNewline (nDepth) + "}");
        for (int i = aEntries.size () - 1; i >= 0; --i)
        {
          final XdmMap.Entry aEntry = aEntries.get (i);
          aStack.push (new Task (aEntry.value (), nDepth + 1));
          final StringBuilder aKey = new StringBuilder ();
          if (i > 0)
            aKey.append (',');
          aKey.append (_getNewline (nDepth + 1));
          appendString (aKey, aNames[i], m_aCharset, true);
          aKey.append (m_aParams.isIndent () ? ": " : ":");
          aStack.push (aKey.toString ());
        }
      }
      else
        if (aItem instanceof final XdmArray aArray)
        {
          if (aArray.isEmpty ())
          {
            m_aSB.append ("[]");
            continue;
          }
          m_aSB.append ('[');
          aStack.push (_getNewline (nDepth) + "]");
          for (int i = aArray.size () - 1; i >= 0; --i)
          {
            aStack.push (new Task (aArray.get (i), nDepth + 1));
            aStack.push ((i > 0 ? "," : "") + _getNewline (nDepth + 1));
          }
        }
        else
          if (aItem instanceof final IXdmNode aNode)
            appendString (m_aSB, _serializeNode (aNode), m_aCharset, false);
          else
            if (aItem instanceof final XdmAtomic aAtomic)
              _writeAtomic (aAtomic);
            else
              throw XPathException.of ("SERE0021", "A function item cannot be serialized as JSON");
    }
  }
}
