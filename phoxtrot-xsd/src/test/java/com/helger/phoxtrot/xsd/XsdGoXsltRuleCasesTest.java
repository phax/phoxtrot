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
 */package com.helger.phoxtrot.xsd;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.Test;

import com.helger.collection.commons.CommonsArrayList;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xpath.context.EXsdVersion;

/**
 * Rule cases of go-xslt (Tim Riep, Apache License 2.0) v0.5.3, from the tables
 * of &lt;code&gt;internal/xsd/*_rules_test.go&lt;/code&gt; (commits a3d873a, 159b995,
 * 82a2630, 03ce827, 91280ab, 426d489, 23a4616, bffbee2, 6822efd, 8b6c177,
 * da1cdac and the error codes of the review): override contents, the
 * governing declaration in large models and with open content,
 * &lt;code&gt;$value&lt;/code&gt; of lists and unions, type tables and extended simple
 * content in a restriction, fixed values and fixed bounds as values, attribute
 * wildcard unions and redefinitions, xs:all members shared in a restriction,
 * redefine circles, keys on wildcard attributes and the assessment under
 * wildcards. Each case is a directory of the test resources
 * &lt;code&gt;go-xslt-rules&lt;/code&gt; with the schema &lt;code&gt;__main.xsd&lt;/code&gt;, the
 * documents it refers to and the instances; &lt;code&gt;cases.txt&lt;/code&gt; gives the
 * version, the expected schema outcome and the expected instance verdicts.
 *
 * @author Philip Helger
 */
public final class XsdGoXsltRuleCasesTest
{
  @Test
  public void testRuleCases () throws IOException
  {
    final Path aRoot = XsdTestSupport.resourceDir ("go-xslt-rules");
    final ICommonsList <String> aWrong = new CommonsArrayList <> ();
    int nChecks = 0;
    for (final String sLine : Files.readAllLines (aRoot.resolve ("cases.txt"), StandardCharsets.UTF_8))
    {
      if (sLine.isEmpty () || sLine.startsWith ("#"))
        continue;
      final String [] aCols = sLine.split ("\t");
      final String sLabel = aCols[0];
      final EXsdVersion eVersion = "1.0".equals (aCols[1]) ? EXsdVersion.V10 : EXsdVersion.V11;
      final String sWant = aCols[2];
      final Path aDir = aRoot.resolve (sLabel);
      String sError = null;
      XsdSchema aSchema = null;
      try
      {
        aSchema = XsdSchema.compileFiles (List.of (aDir.resolve ("__main.xsd")), eVersion, null);
      }
      catch (final XsdInvalidException | XsdUnsupportedException ex)
      {
        sError = ex.getMessage ();
      }
      nChecks++;
      if ("-".equals (sWant))
      {
        if (sError != null)
        {
          aWrong.add (sLabel + ": schema does not compile: " + sError);
          continue;
        }
      }
      else
      {
        if (sError == null)
          aWrong.add (sLabel + ": schema compiles, want an error " + sWant);
        else
          if (!"!".equals (sWant) && !sError.contains (sWant))
            aWrong.add (sLabel + ": got " + sError + ", want " + sWant);
        continue;
      }
      for (int i = 3; i < aCols.length; i++)
      {
        final String sFile = aCols[i].substring (0, aCols[i].length () - 2);
        final boolean bWantValid = aCols[i].endsWith ("+");
        final String sInstance = Files.readString (aDir.resolve (sFile), StandardCharsets.UTF_8);
        // Location hints are followed where an instance gives one
        final XsdTestSupport.EVerdict eGot = XsdTestSupport.validate (aSchema, sInstance, sInstance.contains ("ocation="));
        nChecks++;
        if (eGot == XsdTestSupport.EVerdict.UNSUPPORTED || (eGot == XsdTestSupport.EVerdict.VALID) != bWantValid)
          aWrong.add (sLabel + " " + sFile + ": " + eGot + ", want " + (bWantValid ? "valid" : "invalid"));
      }
    }
    assertTrue (nChecks + " checks: " + aWrong, aWrong.isEmpty () && nChecks > 0);
  }
}
