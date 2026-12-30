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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.PrintWriter;
import java.io.StringWriter;

import org.junit.Test;

/**
 * Test class for class {@link CliLogHandler}.
 *
 * @author Philip Helger
 */
public final class CliLogHandlerTest
{
  @Test
  public void testQuiet ()
  {
    final StringWriter aOut = new StringWriter ();
    final StringWriter aErr = new StringWriter ();
    final CliLogHandler aLog = new CliLogHandler (new PrintWriter (aOut), new PrintWriter (aErr), false, true);
    assertFalse (aLog.isVerbose ());
    aLog.info ("info", null);
    aLog.debug ("debug", null);
    aLog.trace ("trace", null);
    aLog.warn ("warn", null);
    aLog.error ("error", null);
    aLog.printRunLine ("run");
    assertEquals ("", aOut.toString ());
    assertEquals ("[warning] warn\n[error] error\nrun\n", aErr.toString ().replace ("\r\n", "\n"));
  }

  @Test
  public void testExceptionNotVerbose ()
  {
    final StringWriter aOut = new StringWriter ();
    final StringWriter aErr = new StringWriter ();
    final CliLogHandler aLog = new CliLogHandler (new PrintWriter (aOut), new PrintWriter (aErr), false, false);
    // The message of the exception is part of the text: not repeated
    aLog.error ("failed: boom", new IllegalStateException ("boom"));
    // Otherwise the exception is appended
    aLog.error ("failed", new IllegalStateException ("bang"));
    aLog.info ("done", null);
    assertEquals ("done\n", aOut.toString ().replace ("\r\n", "\n"));
    assertEquals ("[error] failed: boom\n[error] failed (IllegalStateException: bang)\n",
                  aErr.toString ().replace ("\r\n", "\n"));
  }

  @Test
  public void testVerbose ()
  {
    final StringWriter aOut = new StringWriter ();
    final StringWriter aErr = new StringWriter ();
    final CliLogHandler aLog = new CliLogHandler (new PrintWriter (aOut), new PrintWriter (aErr), true, false);
    assertTrue (aLog.isVerbose ());
    aLog.debug ("debug", null);
    aLog.trace ("trace", null);
    aLog.error ("failed", new IllegalStateException ("bang"));
    final String sErr = aErr.toString ();
    assertTrue (sErr, sErr.contains ("[debug] debug"));
    assertTrue (sErr, sErr.contains ("[trace] trace"));
    assertTrue (sErr, sErr.contains ("[error] failed"));
    // The stack trace
    assertTrue (sErr, sErr.contains ("java.lang.IllegalStateException: bang"));
    assertTrue (sErr, sErr.contains ("\tat "));
  }
}
