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

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.ops.Atomizer;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Constructing simple content (XSLT 3.0 section 5.7.2), as for the value of
 * xsl:attribute, xsl:value-of, xsl:comment, ...: zero-length text nodes are
 * dropped, adjacent text nodes merged, every other item atomized, and the
 * string values joined with the separator.
 *
 * @author Philip Helger
 */
@Immutable
public final class SimpleContent
{
  @PresentForCodeCoverage
  private static final SimpleContent INSTANCE = new SimpleContent ();

  private SimpleContent ()
  {}

  /**
   * Join the string values of a sequence by the rules for simple content.
   *
   * @param aSeq
   *        The result of the select expression or sequence constructor.
   * @param sSeparator
   *        The separator.
   * @return The string value.
   */
  @NonNull
  public static String join (@NonNull final XdmSequence aSeq, @NonNull final String sSeparator)
  {
    // Fast path: a single atomic value (most attribute value templates and
    // xsl:value-of selects) is its own string value
    if (aSeq.size () == 1 && aSeq.get (0) instanceof final XdmAtomic aAtomic)
      return Atomizer.getStringValue (aAtomic);
    // Fast path: a single untyped node (xsl:value-of select="@id") atomizes to one value, its
    // string value (xs:untypedAtomic, or xs:string for comments, processing instructions and
    // namespace nodes), without an atomized sequence and a builder
    if (aSeq.size () == 1 &&
        aSeq.get (0) instanceof final IXdmNode aNode &&
        aNode.getSchemaType () == null &&
        aNode.getTypeAnnotation () == null)
      return aNode.getStringValue ();
    final StringBuilder aSB = new StringBuilder ();
    boolean bFirst = true;
    boolean bLastText = false;
    for (final IXdmItem aItem : aSeq)
    {
      if (aItem instanceof final IXdmNode aNode && aNode.isText ())
      {
        final String s = aNode.getValue ();
        if (s.isEmpty ())
          continue;
        if (!bLastText)
        {
          if (!bFirst)
            aSB.append (sSeparator);
          bFirst = false;
        }
        aSB.append (s);
        bLastText = true;
        continue;
      }
      bLastText = false;
      // Fast path: an atomic value is its own atomized value
      if (aItem instanceof final XdmAtomic aAtomic)
      {
        if (!bFirst)
          aSB.append (sSeparator);
        aSB.append (Atomizer.getStringValue (aAtomic));
        bFirst = false;
        continue;
      }
      for (final IXdmItem aAtom : Atomizer.atomize (XdmSequence.of (aItem)))
      {
        if (!bFirst)
          aSB.append (sSeparator);
        aSB.append (Atomizer.getStringValue (aAtom));
        bFirst = false;
      }
    }
    return aSB.toString ();
  }

  /**
   * The string value of XSLT 1.0 behaviour (XSLT 3.0 sections 5.6.1 and
   * 11.4.3): the value is atomized, every item but the first is discarded and
   * the first is converted to a string; an empty atomized value gives the
   * zero-length string.
   *
   * @param aSeq
   *        The result of the expression.
   * @return The string value of the first atomized item.
   */
  @NonNull
  public static String getFirstItemString (@NonNull final XdmSequence aSeq)
  {
    final XdmSequence aAtoms = Atomizer.atomize (aSeq);
    return aAtoms.isEmpty () ? "" : Atomizer.getStringValue (aAtoms.getFirst ());
  }
}
