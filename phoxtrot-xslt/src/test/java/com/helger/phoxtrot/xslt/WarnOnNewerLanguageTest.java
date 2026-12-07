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
package com.helger.phoxtrot.xslt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.jspecify.annotations.NonNull;
import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;

/**
 * {@link XsltCompileOptions#setWarnOnNewerLanguage(boolean)}: XPath 3.0/3.1 constructs in elements
 * of version 2.0 are reported with the location of the element.
 *
 * @author Philip Helger
 */
public final class WarnOnNewerLanguageTest
{
  @NonNull
  private static String _stylesheet (@NonNull final String sVersion)
  {
    return "<xsl:stylesheet version='" +
           sVersion +
           "' xmlns:xsl='http://www.w3.org/1999/XSL/Transform' xmlns:map='http://www.w3.org/2005/xpath-functions/map'>\n" +
           "<xsl:variable name='m' select='map { 1: 2 }' as='map(*)'/>\n" +
           "<xsl:template match='.[a]'>\n" +
           "  <xsl:value-of select=\"string-join(('a', 'b'), ',')\"/>\n" +
           "  <xsl:value-of select=\"'a' || 'b'\"/>\n" +
           "  <out a='{1 ! 2}' xsl:version='3.0' b='{map:size($m)}'/>\n" +
           "</xsl:template>\n" +
           "</xsl:stylesheet>";
  }

  @NonNull
  private static ICommonsList <XsltCompileWarning> _compile (@NonNull final String sVersion,
                                                             final boolean bWarn,
                                                             final boolean bListener)
  {
    final ICommonsList <XsltCompileWarning> ret = new CommonsArrayList <> ();
    final XsltCompileOptions aOptions = new XsltCompileOptions ().setWarnOnNewerLanguage (bWarn);
    if (bListener)
      aOptions.setCompileWarningListener (ret::add);
    assertNotNull (XsltCompiler.compile (_stylesheet (sVersion), aOptions));
    return ret;
  }

  @Test
  public void testVersion20 ()
  {
    final ICommonsList <XsltCompileWarning> aWarnings = _compile ("2.0", true, true);
    final ICommonsList <String> aConstructs = aWarnings.getAllMapped (x -> x.languageWarning ().construct () +
                                                                           "@" +
                                                                           x.line ());
    // The literal result element has version 3.0: nothing from it
    assertEquals ("[map constructor@2, map test@2, predicate pattern@3, string concatenation operator '||'@5]",
                  aConstructs.getSortedInline (String::compareTo).toString ());
    for (final XsltCompileWarning aWarning : aWarnings)
    {
      assertTrue (aWarning.message (), aWarning.message ().startsWith ("XPath 2.0 is promised by version 2.0, but "));
      assertTrue (aWarning.column () > 0);
    }
  }

  @Test
  public void testNothingReported ()
  {
    assertEquals (0, _compile ("3.0", true, true).size ());
    assertEquals (0, _compile ("2.0", false, true).size ());
    assertEquals (0, _compile ("2.0", true, false).size ());
  }
}
