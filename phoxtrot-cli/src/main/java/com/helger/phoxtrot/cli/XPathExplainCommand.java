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
package com.helger.phoxtrot.cli;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;
import java.util.concurrent.Callable;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xpath.ExplainNode;
import com.helger.phoxtrot.xpath.LargeStackRunner;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.fn.FunctionLibrary;

import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

/**
 * <code>xpath explain</code>: compile expressions and print how they were compiled (see
 * {@link com.helger.phoxtrot.xpath.CompiledXPath#explain()}), without evaluating them.
 *
 * @author Philip Helger
 */
@Command (name = "explain",
          mixinStandardHelpOptions = true,
          description = "Compile XPath expressions and print how they were compiled: the fast paths each part takes (early exit, the name index, candidate and position predicates, the memo of calls, kept values), without evaluating them.")
@NotThreadSafe
final class XPathExplainCommand implements Callable <Integer>
{
  /** The model of this command. Injected by picocli. */
  @Spec
  CommandSpec m_aSpec;

  /** The variables to declare. */
  @Option (names = "--declare",
           paramLabel = "NAME",
           description = "Declare a variable the expressions may reference. May be repeated.")
  List <String> m_aVariables;

  /** <code>true</code> for XPath 1.0 compatibility mode. */
  @Option (names = "--xpath10-compatibility", description = "Compile in XPath 1.0 compatibility mode.")
  boolean m_bXPath10;

  /** <code>true</code> to know the XSLT functions. */
  @Option (names = "--xslt-functions",
           description = "Also know the signatures of the XSLT functions (key, current, document, ...), for expressions of an XSLT-based language such as Schematron.")
  boolean m_bXsltFunctions;

  /** The output format. */
  @Option (names = "--format",
           paramLabel = "FORMAT",
           defaultValue = "text",
           description = "The output format: ${COMPLETION-CANDIDATES}. Default: ${DEFAULT-VALUE}.")
  CliHelper.EExplainFormat m_eFormat;

  /** The expression options. */
  @Mixin
  CliXPathOptions m_aXPathOptions;

  /** The engine options. */
  @Mixin
  CliEngineOptions m_aEngineOptions;

  /** The log options. */
  @Mixin
  CliLogOptions m_aLogOptions;

  /** Constructor. Called by picocli. */
  XPathExplainCommand ()
  {}

  public Integer call () throws IOException
  {
    final ICommonsList <CliXPathOptions.Expression> aExprs = m_aXPathOptions.getAllExpressions ();
    if (aExprs.isEmpty ())
      throw new ParameterException (m_aSpec.commandLine (), "At least one expression or --file is required");
    final StaticContext aSC;
    try
    {
      aSC = m_aXPathOptions.createStaticContext ();
      if (m_bXsltFunctions)
        aSC.setFunctionLibrary (FunctionLibrary.createDefaultWithXsltSignatures ());
      aSC.setXPath10Compatibility (m_bXPath10);
      if (m_aVariables != null)
        for (final String sVar : m_aVariables)
          aSC.declareVariable (CliHelper.parseName (sVar, aSC));
    }
    catch (final IllegalArgumentException | XPathException ex)
    {
      throw new ParameterException (m_aSpec.commandLine (), ex.getMessage (), ex);
    }

    final CliLogHandler aLog = m_aLogOptions.createLogHandler (m_aSpec, false);
    final PrintWriter aOut = m_aSpec.commandLine ().getOut ();
    int nFailed = 0;
    for (final CliXPathOptions.Expression aExpr : aExprs)
      try
      {
        // Compiled on the first explanation, on the thread of the engine options
        final ExplainNode aExplain = LargeStackRunner.run ( () -> XPathCompiler.compile (aExpr.text (), aSC).explain (),
                                                           "phoxtrot-cli-xpath",
                                                           m_aEngineOptions.m_eThreading);
        aOut.print (m_eFormat.format (aExplain));
        aOut.flush ();
      }
      catch (final XPathException ex)
      {
        aLog.error (aExpr.getErrorText (ex), aLog.isVerbose () ? ex : null);
        nFailed++;
      }
    return Integer.valueOf (nFailed > 0 ? PhoxtrotCli.EXIT_FAILURE : PhoxtrotCli.EXIT_OK);
  }
}
