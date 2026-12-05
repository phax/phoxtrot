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

import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.phoxtrot.xdm.XdmParseException;
import com.helger.phoxtrot.xpath.ExplainNode;
import com.helger.phoxtrot.xpath.LargeStackRunner;
import com.helger.phoxtrot.xslt.XsltExecutable;

import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

/**
 * <code>xslt explain</code>: compile stylesheets and print how they were compiled (see
 * {@link XsltExecutable#explain()}), without running them.
 *
 * @author Philip Helger
 */
@Command (name = "explain",
          mixinStandardHelpOptions = true,
          description = "Compile stylesheets and print how they were compiled: the template rules of each mode with the rule index bucket and pattern matcher of each, the expressions of each template and function body, the purity of the functions, the global variables and keys, the streamability verdicts with --streamed, and whether the result can be written while it is built.")
@NotThreadSafe
final class XsltExplainCommand implements Callable <Integer>
{
  /** The model of this command. Injected by picocli. */
  @Spec
  CommandSpec m_aSpec;

  /** The stylesheets to explain. */
  @Parameters (paramLabel = "STYLESHEET", arity = "1..*", description = "The stylesheets to explain.")
  List <Path> m_aStylesheets;

  /** The output format. */
  @Option (names = "--format",
           paramLabel = "FORMAT",
           defaultValue = "text",
           description = "The output format: ${COMPLETION-CANDIDATES}. Default: ${DEFAULT-VALUE}.")
  CliHelper.EExplainFormat m_eFormat;

  /** Claim streaming, for the streamability verdicts. */
  @Option (names = "--streamed",
           description = "Claim streaming, so that the explanation lists what the streamability analysis proved guaranteed streamable.")
  boolean m_bStreamed;

  /** The compile options. */
  @Mixin
  CliXsltCompileOptions m_aCompileOptions;

  /** The file access options. */
  @Mixin
  CliAccessOptions m_aAccessOptions;

  /** The engine options. */
  @Mixin
  CliEngineOptions m_aEngineOptions;

  /** The log options. */
  @Mixin
  CliLogOptions m_aLogOptions;

  /** Constructor. Called by picocli. */
  XsltExplainCommand ()
  {}

  public Integer call ()
  {
    final CliLogHandler aLog = m_aLogOptions.createLogHandler (m_aSpec, false);
    final PrintWriter aOut = m_aSpec.commandLine ().getOut ();
    int nFailed = 0;
    for (final Path aStylesheet : m_aStylesheets)
    {
      final CliResourceResolver aResolver = m_aAccessOptions.createResolver (aLog, aStylesheet);
      try
      {
        final XsltExecutable aExec = m_aCompileOptions.compile (aStylesheet,
                                                                aResolver,
                                                                m_aAccessOptions.m_bAllowFileAccess,
                                                                m_aEngineOptions.m_eThreading,
                                                                m_bStreamed,
                                                                false,
                                                                true,
                                                                true);
        final ExplainNode aExplain = LargeStackRunner.run (aExec::explain, "phoxtrot-cli-xslt", m_aEngineOptions.m_eThreading);
        aExplain.setAttribute ("file", aStylesheet.toString ());
        aOut.print (m_eFormat.format (aExplain));
        aOut.flush ();
      }
      catch (final IllegalArgumentException ex)
      {
        // Malformed static parameter
        throw new ParameterException (m_aSpec.commandLine (), ex.getMessage (), ex);
      }
      catch (final XdmParseException ex)
      {
        aLog.error (aStylesheet + ": XTSE0010: The stylesheet is not well-formed: " + ex.getMessage ());
        nFailed++;
      }
      catch (final RuntimeException ex)
      {
        // Static errors (XsltException, XPathException) and anything the compiler throws otherwise
        aLog.error (CliHelper.getErrorText (ex, aStylesheet), aLog.isVerbose () ? ex : null);
        nFailed++;
      }
    }
    return Integer.valueOf (nFailed > 0 ? PhoxtrotCli.EXIT_FAILURE : PhoxtrotCli.EXIT_OK);
  }
}
