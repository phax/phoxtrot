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
package com.helger.phoxtrot.xpath.bench;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.NotThreadSafe;
import com.helger.collection.commons.ICommonsList;
import com.helger.phoxtrot.xdm.IXdmItem;
import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xdm.XdmConstants;
import com.helger.phoxtrot.xdm.XdmQName;
import com.helger.phoxtrot.xpath.CompiledXPath;
import com.helger.phoxtrot.xpath.EThreading;
import com.helger.phoxtrot.xpath.LargeStackRunner;
import com.helger.phoxtrot.xpath.XPathCompiler;
import com.helger.phoxtrot.xpath.XPathException;
import com.helger.phoxtrot.xpath.context.DynamicContext;
import com.helger.phoxtrot.xpath.context.StaticContext;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;
import com.helger.phoxtrot.xslt.XsltCompileOptions;
import com.helger.phoxtrot.xslt.XsltCompiler;
import com.helger.phoxtrot.xslt.XsltExecutable;
import com.helger.phoxtrot.xslt.XsltTransformRequest;

/**
 * Scaling probe: runs every case of {@link ScalingCatalogue} (XPath expressions and XSLT
 * stylesheets) at doubling sizes and estimates how
 * the time grows (the exponent <code>e</code> of <code>t ~ n^e</code> between two sizes), to find
 * super-linear or exponential growth. Not a benchmark of absolute speed and not part of any build.
 * <p>
 * Each case runs in a JVM of its own (same JVM options and class path), so that a case that hangs
 * or runs out of memory is killed without affecting the others, and the JIT profile of one case
 * does not slow down the next. Per size: one checked evaluation (its result must equal the expected
 * one), then repeated evaluations of which the fastest counts. The sizes double until one
 * evaluation takes more than {@link #STOP_NANOS} or the maximum of the case is reached; an
 * evaluation that takes more than {@link #TIMEOUT_NANOS} is interrupted.
 * <p>
 * Usage: <code>MainScaling [--out DIR] [--list] [filter...]</code>, a filter selects the cases whose
 * ID contains it. The report is written to <code>DIR/scaling.md</code> and <code>DIR/scaling.csv</code>
 * (default <code>target/scaling</code>).
 *
 * @author Philip Helger
 */
@Immutable
public final class MainScaling
{
  /** A measured time below this is too small for an exponent */
  static final long MIN_MEASURABLE_NANOS = 1_000_000L;
  /** The sizes stop doubling once an evaluation takes longer */
  static final long STOP_NANOS = 500_000_000L;
  /** An evaluation that takes longer is interrupted */
  static final long TIMEOUT_NANOS = 10_000_000_000L;
  /** A child that prints nothing for so long is killed */
  static final long SILENCE_SECONDS = 90;
  /** The minimum time spent on the repetitions of one size */
  static final long MEASURE_NANOS = 300_000_000L;
  /** The time of the warm-up runs at the first size */
  static final long WARMUP_NANOS = 500_000_000L;

  /**
   * The JVM options of the child JVMs, unless the system property <code>scaling.jvmArgs</code> gives
   * others: a fixed heap with a young generation large enough that a measured evaluation runs without
   * a collection (with a small young generation every collection copies the live sequences again, so
   * that linear work measures as super-linear).
   */
  static final String DEFAULT_CHILD_JVM_ARGS = "-Xms10g -Xmx10g -Xmn7g -XX:+UseParallelGC";

  /** An exponent this much above the expected one is reported as CHECK */
  static final double CHECK_EXCESS = 0.3;
  /** An exponent this much above the expected one is reported as SUPERLINEAR */
  static final double SUPERLINEAR_EXCESS = 0.6;

  private static final XdmQName VAR_N = new XdmQName ("n");
  private static final XdmQName VAR_S = new XdmQName ("s");
  private static final XdmQName VAR_AS = new XdmQName ("as");
  private static final XdmQName INITIAL_TEMPLATE = new XdmQName (XdmConstants.NS_XSL, "initial-template", "xsl");

  private MainScaling ()
  {}

  @NonNull
  private static CompiledXPath _compile (@NonNull final String sExpr)
  {
    final StaticContext aSC = new StaticContext ();
    aSC.declareVariable (VAR_N);
    aSC.declareVariable (VAR_S);
    aSC.declareVariable (VAR_AS);
    return XPathCompiler.compile (sExpr, aSC);
  }

  /** Compile a stylesheet on the calling thread (the measurement runs on a large stack). */
  @NonNull
  private static XsltExecutable _compileXslt (@NonNull final String sStylesheet)
  {
    return XsltCompiler.compile (sStylesheet, new XsltCompileOptions ().setThreading (EThreading.CALLING_THREAD));
  }

  @NonNull
  private static String _getResultString (@NonNull final XdmSequence aResult)
  {
    final StringBuilder aSB = new StringBuilder ();
    for (int i = 0; i < aResult.size (); ++i)
    {
      if (i > 0)
        aSB.append (' ');
      final IXdmItem aItem = aResult.get (i);
      if (aItem instanceof final XdmAtomic aAtomic)
        aSB.append (aAtomic.getLexical ());
      else
        aSB.append ('<').append (aItem.getClass ().getSimpleName ()).append ('>');
    }
    return aSB.toString ();
  }

  /** The inputs of one size of a case, built before the time is taken. */
  @NotThreadSafe
  private static final class SizeInput
  {
    private final ScalingCase m_aCase;
    private final int m_nSize;
    private final String m_sExpression;
    private final IXdmNode m_aDocument;
    private final XdmSequence m_aString;
    private final XdmSequence m_aRepeatedA;
    // A CompiledXPath or an XsltExecutable
    private Object m_aCompiled;

    SizeInput (@NonNull final ScalingCase aCase, final int nSize, @Nullable final Object aCompiled)
    {
      m_aCase = aCase;
      m_nSize = nSize;
      m_sExpression = aCase.expression ().apply (nSize);
      m_aDocument = switch (aCase.input ())
      {
        case FLAT -> EScalingInput.parse (EScalingInput.getFlatDocumentText (nSize));
        case DEEP -> EScalingInput.parse (EScalingInput.getDeepDocumentText (nSize));
        case EXPRESSION -> EScalingInput.parse (EScalingInput.getFlatDocumentText (EScalingInput.EXPRESSION_DOCUMENT_SIZE));
        default -> null;
      };
      final boolean bString = aCase.input () == EScalingInput.STRING;
      m_aString = XdmSequence.of (XdmAtomic.string (bString ? EScalingInput.getString (nSize) : ""));
      m_aRepeatedA = XdmSequence.of (XdmAtomic.string (bString ? EScalingInput.getRepeatedA (nSize) : ""));
      // The expression of the other inputs does not depend on the size: compiled once per case
      m_aCompiled = aCase.input () == EScalingInput.EXPRESSION ? null : aCompiled;
    }

    @Nullable
    Object getCompiled ()
    {
      return m_aCompiled;
    }

    /** Compile (for the expression input every time, otherwise once) and transform. */
    @NonNull
    private String _transform (final long nDeadline)
    {
      XsltExecutable aExecutable = (XsltExecutable) m_aCompiled;
      if (aExecutable == null)
      {
        aExecutable = _compileXslt (m_sExpression);
        if (m_aCase.input () != EScalingInput.EXPRESSION)
          m_aCompiled = aExecutable;
      }
      // Messages are recorded but not printed; secondary results stay in memory
      final XsltTransformRequest aRequest = new XsltTransformRequest ().setThreading (EThreading.CALLING_THREAD)
                                                                     .setInterrupt ( () -> System.nanoTime () > nDeadline)
                                                                     .setMessageListener (x -> {})
                                                                     .setBaseOutputUri ("file:///scaling/out.txt");
      aRequest.params ().put (VAR_N, XdmSequence.of (XdmAtomic.integer (m_nSize)));
      aRequest.params ().put (VAR_S, m_aString);
      aRequest.params ().put (VAR_AS, m_aRepeatedA);
      if (m_aDocument != null)
        aRequest.setGlobalContextItem (m_aDocument).setInitialMatchSelection (XdmSequence.of (m_aDocument));
      else
        aRequest.setInitialTemplate (INITIAL_TEMPLATE);
      return aExecutable.transform (aRequest).principalSerialized ();
    }

    /**
     * Compile (for the expression input every time, otherwise once) and evaluate.
     *
     * @param nDeadline
     *        System nano time after which the evaluation is interrupted.
     * @return The result as string.
     */
    @NonNull
    String evaluate (final long nDeadline)
    {
      if (m_aCase.language () == EScalingLanguage.XSLT)
        return _transform (nDeadline);
      CompiledXPath aXPath = (CompiledXPath) m_aCompiled;
      if (aXPath == null)
      {
        aXPath = _compile (m_sExpression);
        if (m_aCase.input () != EScalingInput.EXPRESSION)
          m_aCompiled = aXPath;
      }
      DynamicContext aCtx = aXPath.createDynamicContext ()
                                  .withVariable (VAR_N, XdmSequence.of (XdmAtomic.integer (m_nSize)))
                                  .withVariable (VAR_S, m_aString)
                                  .withVariable (VAR_AS, m_aRepeatedA);
      if (m_aDocument != null)
        aCtx = aCtx.withFocus (m_aDocument, 1, 1);
      aCtx.setInterrupt ( () -> System.nanoTime () > nDeadline);
      return _getResultString (aXPath.evaluate (aCtx));
    }
  }

  @NonNull
  private static String _oneLine (@Nullable final String s)
  {
    if (s == null)
      return "";
    final String ret = s.replace ('\n', ' ').replace ('\r', ' ');
    return ret.length () > 300 ? ret.substring (0, 300) + "..." : ret;
  }

  /**
   * The measurement of one case, in the child JVM. Prints one line per size and a last line.
   */
  private static void _measure (@NonNull final ScalingCase aCase)
  {
    int n = aCase.startSize ();
    boolean bFirst = true;
    Object aCompiled = null;
    while (true)
    {
      final SizeInput aInput;
      try
      {
        aInput = new SizeInput (aCase, n, aCompiled);
      }
      catch (final RuntimeException | OutOfMemoryError ex)
      {
        System.out.println ("ERROR " + n + " input " + _oneLine (ex.toString ()));
        return;
      }
      final long nDeadline = System.nanoTime () + TIMEOUT_NANOS;
      final String sResult;
      try
      {
        sResult = aInput.evaluate (nDeadline);
      }
      catch (final XPathException ex)
      {
        if (System.nanoTime () > nDeadline)
          System.out.println ("TIMEOUT " + n);
        else
          System.out.println ("ERROR " + n + " " + ex.getCode () + " " + _oneLine (ex.getMessage ()));
        return;
      }
      catch (final RuntimeException | StackOverflowError | OutOfMemoryError ex)
      {
        System.out.println ("ERROR " + n + " " + _oneLine (ex.toString ()));
        return;
      }
      aCompiled = aInput.getCompiled ();
      final String sExpected = aCase.expected ().apply (n);
      if (!sExpected.equals (sResult))
      {
        System.out.println ("WRONG " + n + " expected '" + _oneLine (sExpected) + "' got '" + _oneLine (sResult) + "'");
        return;
      }
      try
      {
        if (bFirst)
        {
          // Warm up the JIT at the first size
          final long nEnd = System.nanoTime () + WARMUP_NANOS;
          while (System.nanoTime () < nEnd)
            aInput.evaluate (System.nanoTime () + TIMEOUT_NANOS);
          bFirst = false;
        }
        System.gc ();
        long nMin = Long.MAX_VALUE;
        long nTotal = 0;
        int nReps = 0;
        // At least 3 runs and MEASURE_NANOS, unless one run alone takes more than a second
        while ((nReps < 3 || nTotal < MEASURE_NANOS) && nReps < 50 && !(nReps >= 1 && nTotal > 1_000_000_000L))
        {
          final long nStart = System.nanoTime ();
          aInput.evaluate (nStart + TIMEOUT_NANOS);
          final long nTime = System.nanoTime () - nStart;
          nMin = Math.min (nMin, nTime);
          nTotal += nTime;
          nReps++;
        }
        System.out.println ("SIZE " + n + " " + nMin + " " + nReps);
        if (nMin > STOP_NANOS || (long) n * 2 > aCase.maxSize ())
          break;
      }
      catch (final XPathException ex)
      {
        System.out.println ("TIMEOUT " + n);
        return;
      }
      catch (final RuntimeException | StackOverflowError | OutOfMemoryError ex)
      {
        System.out.println ("ERROR " + n + " " + _oneLine (ex.toString ()));
        return;
      }
      n *= 2;
    }
    System.out.println ("DONE");
  }

  /** The result of one case in the parent. */
  @NotThreadSafe
  static final class CaseResult
  {
    final ScalingCase m_aCase;
    final List <long []> m_aSizes = new ArrayList <> ();
    /** "TIMEOUT", "ERROR", "WRONG" or <code>null</code> */
    String m_sFailure;
    String m_sFailureText = "";
    int m_nFailureSize;
    String m_sVerdict;
    double m_dExponent = Double.NaN;
    double m_dPreviousExponent = Double.NaN;

    CaseResult (@NonNull final ScalingCase aCase)
    {
      m_aCase = aCase;
    }

    private static double _exponent (final long [] a1, final long [] a2)
    {
      return Math.log ((double) a2[1] / a1[1]) / Math.log ((double) a2[0] / a1[0]);
    }

    void computeVerdict ()
    {
      // The exponents over two doublings (n/4 to n, half the noise of one doubling) from a time
      // large enough to measure; over one doubling if there are not enough such sizes
      final List <Double> aExponents = new ArrayList <> ();
      for (int i = 2; i < m_aSizes.size (); ++i)
        if (m_aSizes.get (i - 2)[1] >= MIN_MEASURABLE_NANOS)
          aExponents.add (Double.valueOf (_exponent (m_aSizes.get (i - 2), m_aSizes.get (i))));
      if (aExponents.isEmpty ())
        for (int i = 1; i < m_aSizes.size (); ++i)
          if (m_aSizes.get (i - 1)[1] >= MIN_MEASURABLE_NANOS)
            aExponents.add (Double.valueOf (_exponent (m_aSizes.get (i - 1), m_aSizes.get (i))));
      if (!aExponents.isEmpty ())
      {
        m_dExponent = aExponents.get (aExponents.size () - 1).doubleValue ();
        if (aExponents.size () > 1)
          m_dPreviousExponent = aExponents.get (aExponents.size () - 2).doubleValue ();
      }
      if ("ERROR".equals (m_sFailure) && !m_aSizes.isEmpty ())
      {
        // Smaller sizes worked: a limit of the engine (nesting depth, stack, memory)
        m_sVerdict = "LIMIT";
        return;
      }
      if ("WRONG".equals (m_sFailure) || "ERROR".equals (m_sFailure) || "KILLED".equals (m_sFailure))
      {
        m_sVerdict = m_sFailure;
        return;
      }
      if ("TIMEOUT".equals (m_sFailure))
      {
        // A lower bound: the timed out size took at least TIMEOUT_NANOS
        if (!m_aSizes.isEmpty ())
        {
          final long [] aLast = m_aSizes.get (m_aSizes.size () - 1);
          m_dPreviousExponent = m_dExponent;
          m_dExponent = _exponent (aLast, new long [] { m_nFailureSize, TIMEOUT_NANOS });
        }
        m_sVerdict = "TIMEOUT";
        return;
      }
      if (aExponents.isEmpty ())
      {
        // Even the largest size is too fast to measure, or there is only one size
        m_sVerdict = m_aSizes.size () < 2 ? "CHECK" : "FAST";
        return;
      }
      // The smaller of the last two exponents: one noisy pair does not raise an alarm
      final double dRobust = Double.isNaN (m_dPreviousExponent) ? m_dExponent : Math.min (m_dExponent, m_dPreviousExponent);
      final double dExcess = dRobust - m_aCase.expectedExponent ();
      if (dExcess >= SUPERLINEAR_EXCESS)
        m_sVerdict = "SUPERLINEAR";
      else
        if (dExcess >= CHECK_EXCESS)
          m_sVerdict = "CHECK";
        else
          m_sVerdict = "OK";
    }

    int getSeverity ()
    {
      return switch (m_sVerdict)
      {
        case "WRONG" -> 0;
        case "KILLED" -> 1;
        case "TIMEOUT" -> 2;
        case "ERROR" -> 3;
        case "SUPERLINEAR" -> 4;
        case "CHECK" -> 5;
        case "LIMIT" -> 6;
        case "OK" -> 7;
        default -> 8;
      };
    }

    @NonNull
    String getLargestSize ()
    {
      return m_aSizes.isEmpty () ? "-" : Long.toString (m_aSizes.get (m_aSizes.size () - 1)[0]);
    }

    @NonNull
    String getTimes ()
    {
      final StringBuilder aSB = new StringBuilder ();
      for (final long [] a : m_aSizes)
      {
        if (aSB.length () > 0)
          aSB.append (", ");
        aSB.append (_formatMillis (a[1]));
      }
      return aSB.toString ();
    }
  }

  @NonNull
  static String _formatMillis (final long nNanos)
  {
    final double dMillis = nNanos / 1_000_000.0;
    if (dMillis >= 100)
      return String.format (Locale.ROOT, "%.0f", Double.valueOf (dMillis));
    if (dMillis >= 1)
      return String.format (Locale.ROOT, "%.1f", Double.valueOf (dMillis));
    return String.format (Locale.ROOT, "%.3f", Double.valueOf (dMillis));
  }

  @NonNull
  static String _formatExponent (final double d)
  {
    return Double.isNaN (d) ? "-" : String.format (Locale.ROOT, "%.2f", Double.valueOf (d));
  }

  @NonNull
  private static CaseResult _runChild (@NonNull final ScalingCase aCase) throws IOException, InterruptedException
  {
    final List <String> aCmd = new ArrayList <> ();
    aCmd.add (ProcessHandle.current ().info ().command ().orElse ("java"));
    for (final String sArg : System.getProperty ("scaling.jvmArgs", DEFAULT_CHILD_JVM_ARGS).trim ().split ("\\s+"))
      if (!sArg.isEmpty ())
        aCmd.add (sArg);
    // The stack size of the worker threads, if the driver was given one
    for (final String sArg : ManagementFactory.getRuntimeMXBean ().getInputArguments ())
      if (sArg.startsWith ("-Dphoxtrot."))
        aCmd.add (sArg);
    aCmd.add ("-cp");
    aCmd.add (System.getProperty ("java.class.path"));
    aCmd.add (MainScaling.class.getName ());
    aCmd.add ("--child");
    aCmd.add (aCase.id ());
    final Process aProcess = new ProcessBuilder (aCmd).redirectErrorStream (true).start ();
    final BlockingQueue <String> aLines = new LinkedBlockingQueue <> ();
    final String sEnd = "\u0000end";
    final Thread aReader = new Thread ( () -> {
      try (final BufferedReader aBR = new BufferedReader (new InputStreamReader (aProcess.getInputStream (),
                                                                                  StandardCharsets.UTF_8)))
      {
        String sLine;
        while ((sLine = aBR.readLine ()) != null)
          aLines.add (sLine);
      }
      catch (final IOException ex)
      {
        // The process was killed
      }
      aLines.add (sEnd);
    }, "scaling-reader");
    aReader.setDaemon (true);
    aReader.start ();

    final CaseResult ret = new CaseResult (aCase);
    while (true)
    {
      final String sLine = aLines.poll (SILENCE_SECONDS, TimeUnit.SECONDS);
      if (sLine == null)
      {
        aProcess.destroyForcibly ();
        ret.m_sFailure = "TIMEOUT";
        ret.m_sFailureText = "killed after " + SILENCE_SECONDS + " s without output";
        ret.m_nFailureSize = ret.m_aSizes.isEmpty () ? aCase.startSize () : (int) ret.m_aSizes.get (ret.m_aSizes.size () - 1)[0] * 2;
        break;
      }
      if (sLine.equals (sEnd) || sLine.equals ("DONE"))
      {
        if (sLine.equals (sEnd) && ret.m_sFailure == null)
        {
          ret.m_sFailure = "KILLED";
          ret.m_sFailureText = "the JVM ended without a result";
        }
        break;
      }
      final String [] aParts = sLine.split (" ", 3);
      switch (aParts[0])
      {
        case "SIZE" -> ret.m_aSizes.add (new long [] { Long.parseLong (aParts[1]), Long.parseLong (aParts[2].split (" ")[0]) });
        case "TIMEOUT", "ERROR", "WRONG" ->
        {
          ret.m_sFailure = aParts[0];
          ret.m_nFailureSize = Integer.parseInt (aParts[1]);
          ret.m_sFailureText = aParts.length > 2 ? aParts[2] : "";
        }
        default -> ret.m_sFailureText = _oneLine (ret.m_sFailureText + " " + sLine);
      }
    }
    aProcess.waitFor (10, TimeUnit.SECONDS);
    aProcess.destroyForcibly ();
    ret.computeVerdict ();
    return ret;
  }

  private static void _writeReport (@NonNull final Path aDir, @NonNull final List <CaseResult> aResults) throws IOException
  {
    Files.createDirectories (aDir);
    final StringBuilder aCsv = new StringBuilder ("case,section,input,expected_exponent,n,nanos\n");
    for (final CaseResult aRes : aResults)
      for (final long [] a : aRes.m_aSizes)
        aCsv.append (aRes.m_aCase.id ())
            .append (',')
            .append (aRes.m_aCase.section ())
            .append (',')
            .append (aRes.m_aCase.input ().getID ())
            .append (',')
            .append (aRes.m_aCase.expectedExponent ())
            .append (',')
            .append (a[0])
            .append (',')
            .append (a[1])
            .append ('\n');
    Files.writeString (aDir.resolve ("scaling.csv"), aCsv.toString (), StandardCharsets.UTF_8);

    final List <CaseResult> aSorted = new ArrayList <> (aResults);
    aSorted.sort (Comparator.comparingInt (CaseResult::getSeverity)
                            .thenComparing (Comparator.comparingDouble ( (final CaseResult x) -> Double.isNaN (x.m_dExponent) ? 0
                                                                                                                                 : x.m_dExponent -
                                                                                                                                   x.m_aCase.expectedExponent ())
                                                      .reversed ()));
    final StringBuilder aMd = new StringBuilder ("# Scaling probe\n\n");
    aMd.append ("Exponent: e in t ~ n^e from n/4 to the largest n (the span before in parentheses); expected: what a good implementation achieves.\n");
    aMd.append ("Times: the fastest evaluation per size in ms, sizes doubling from the start size.\n\n");
    aMd.append ("| Verdict | Case | Section | Input | Expected | Exponent | Largest n | Times (ms) | Note |\n");
    aMd.append ("|---|---|---|---|---|---|---|---|---|\n");
    for (final CaseResult aRes : aSorted)
    {
      aMd.append ("| ")
         .append (aRes.m_sVerdict)
         .append (" | `")
         .append (aRes.m_aCase.id ())
         .append ("` | ")
         .append (aRes.m_aCase.section ())
         .append (" | ")
         .append (aRes.m_aCase.input ().getID ())
         .append (" (")
         .append (aRes.m_aCase.startSize ())
         .append (") | ")
         .append (aRes.m_aCase.expectedExponent ())
         .append (" | ")
         .append ("TIMEOUT".equals (aRes.m_sVerdict) ? ">= " : "")
         .append (_formatExponent (aRes.m_dExponent))
         .append (Double.isNaN (aRes.m_dPreviousExponent) ? "" : " (" + _formatExponent (aRes.m_dPreviousExponent) + ")")
         .append (" | ")
         .append (aRes.getLargestSize ())
         .append (" | ")
         .append (aRes.getTimes ())
         .append (" | ")
         .append (aRes.m_sFailure == null ? "" : (aRes.m_sFailure + " at n=" + aRes.m_nFailureSize + " " + aRes.m_sFailureText).replace ("|", "\\|"))
         .append (" |\n");
    }
    Files.writeString (aDir.resolve ("scaling.md"), aMd.toString (), StandardCharsets.UTF_8);
  }

  public static void main (final String [] aArgs) throws Exception
  {
    if (aArgs.length == 2 && aArgs[0].equals ("--child"))
    {
      final ScalingCase aCase = ScalingCatalogue.getCaseOfID (aArgs[1]);
      if (aCase == null)
      {
        System.out.println ("ERROR 0 unknown case " + aArgs[1]);
        return;
      }
      // A large stack for the deep documents and recursions
      LargeStackRunner.run ( () -> {
        _measure (aCase);
        return null;
      }, "scaling", EThreading.NEW_THREAD);
      return;
    }

    Path aOutDir = Path.of ("target", "scaling");
    boolean bList = false;
    final List <String> aFilters = new ArrayList <> ();
    for (int i = 0; i < aArgs.length; ++i)
      if (aArgs[i].equals ("--out") && i + 1 < aArgs.length)
        aOutDir = Path.of (aArgs[++i]);
      else
        if (aArgs[i].equals ("--list"))
          bList = true;
        else
          aFilters.add (aArgs[i]);

    final ICommonsList <ScalingCase> aCases = ScalingCatalogue.getAllCases ()
                                                              .getAll (x -> aFilters.isEmpty () ||
                                                                            aFilters.stream ().anyMatch (f -> x.id ().contains (f)));
    if (bList)
    {
      for (final ScalingCase aCase : aCases)
        System.out.println (aCase.id () + "  [" + aCase.section () + ", " + aCase.input ().getID () + "]");
      return;
    }
    System.out.println ("Running " + aCases.size () + " scaling cases, report in " + aOutDir.toAbsolutePath ());
    final List <CaseResult> aResults = new ArrayList <> ();
    for (final ScalingCase aCase : aCases)
    {
      final CaseResult aRes = _runChild (aCase);
      aResults.add (aRes);
      System.out.println (String.format (Locale.ROOT, "%-12s %-45s exp %s (%s) n<=%s  %s",
                                         aRes.m_sVerdict,
                                         aCase.id (),
                                         _formatExponent (aRes.m_dExponent),
                                         _formatExponent (aRes.m_dPreviousExponent),
                                         aRes.getLargestSize (),
                                         aRes.m_sFailure == null ? "" : aRes.m_sFailure + " at n=" + aRes.m_nFailureSize + " " + aRes.m_sFailureText));
      // Write after every case, so that an interrupted run keeps its results
      _writeReport (aOutDir, aResults);
    }
  }
}
