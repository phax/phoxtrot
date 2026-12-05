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
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import com.helger.phoxtrot.xdm.IXdmNode;
import com.helger.phoxtrot.xpath.EThreading;
import com.helger.phoxtrot.xpath.LargeStackRunner;
import com.helger.phoxtrot.xpath.XPathException;

/**
 * Test class for {@link EThreading}: the thread each mode runs on, the
 * same results, errors and stack overflows in every mode, and the
 * interruption of the waiting caller.
 *
 * @author Philip Helger
 */
public final class XsltThreadingTest
{
  private static final String SHEET = XsltTestHelper.SHEET +
                                      "<xsl:template match='/'><r><xsl:value-of select='sum(//v)'/></r></xsl:template>" +
                                      XsltTestHelper.END;

  /** Endless recursion of the Java stack; never returns normally. */
  private static int _recurse (final int n)
  {
    return _recurse (n + 1) + 1;
  }

  @Test
  public void testThreadOfEachMode ()
  {
    final Thread aCaller = Thread.currentThread ();
    final Thread aNew = LargeStackRunner.run (Thread::currentThread, "phoxtrot-test", EThreading.NEW_THREAD);
    assertNotSame (aCaller, aNew);
    assertEquals ("phoxtrot-test", aNew.getName ());
    final Thread aPooled = LargeStackRunner.run (Thread::currentThread, "phoxtrot-test", EThreading.THREAD_POOL);
    assertNotSame (aCaller, aPooled);
    assertTrue (aPooled.getName (), aPooled.getName ().startsWith ("phoxtrot-pool-"));
    assertTrue (aPooled.isDaemon ());
    assertSame (aCaller, LargeStackRunner.run (Thread::currentThread, "phoxtrot-test", EThreading.CALLING_THREAD));

    // A nested run stays on the worker thread, whatever its mode
    for (final EThreading eOuter : new EThreading [] { EThreading.NEW_THREAD,
                                                               EThreading.THREAD_POOL })
      for (final EThreading eInner : EThreading.values ())
      {
        final Thread [] aThreads = LargeStackRunner.run ( () -> new Thread [] { Thread.currentThread (),
                                                                                LargeStackRunner.run (Thread::currentThread,
                                                                                                      "inner",
                                                                                                      eInner) },
                                                          "outer",
                                                          eOuter);
        assertSame (eOuter + "/" + eInner, aThreads[0], aThreads[1]);
      }
  }

  @Test
  public void testStackSize ()
  {
    // The build sets the system property for the tests (see the root POM)
    final String sProperty = System.getProperty (LargeStackRunner.SYSTEM_PROPERTY_STACK_SIZE);
    final long nExpected = sProperty == null ? LargeStackRunner.STACK_SIZE : Long.parseLong (sProperty);
    assertEquals (nExpected, LargeStackRunner.getStackSize ());
    assertTrue (LargeStackRunner.getStackSize () >= LargeStackRunner.MIN_STACK_SIZE);
  }

  @Test
  public void testErrors ()
  {
    for (final EThreading eMode : EThreading.values ())
    {
      // A runtime exception arrives unchanged
      final IllegalArgumentException aEx = new IllegalArgumentException ("test");
      try
      {
        LargeStackRunner.run ( () -> {
          throw aEx;
        }, "phoxtrot-test", eMode);
        fail ();
      }
      catch (final IllegalArgumentException ex)
      {
        assertSame (aEx, ex);
      }

      // A stack overflow becomes XPDY0130
      try
      {
        LargeStackRunner.run ( () -> Integer.valueOf (_recurse (0)), "phoxtrot-test", eMode);
        fail ();
      }
      catch (final XPathException ex)
      {
        assertEquals (eMode.name (), "XPDY0130", ex.getCode ());
      }
    }
  }

  @Test
  public void testInterruptedCaller ()
  {
    for (final EThreading eMode : new EThreading [] { EThreading.NEW_THREAD,
                                                              EThreading.THREAD_POOL })
    {
      Thread.currentThread ().interrupt ();
      try
      {
        LargeStackRunner.run ( () -> "x", "phoxtrot-test", eMode);
        fail ();
      }
      catch (final XPathException ex)
      {
        assertEquals ("FOER0000", ex.getCode ());
      }
      // The interrupt flag is set again
      assertTrue (Thread.interrupted ());
    }
  }

  @Test
  public void testTransformInEachMode () throws Exception
  {
    final IXdmNode aDoc = XsltTestHelper.parse ("<d><v>1</v><v>2</v><v>3</v></d>");
    for (final EThreading eMode : EThreading.values ())
    {
      final XsltExecutable aExec = XsltCompiler.compile (SHEET, new XsltCompileOptions ().setThreading (eMode));
      final XsltTransformRequest aRequest = new XsltTransformRequest ().setGlobalContextItem (aDoc)
                                                                       .setThreading (eMode);
      final String sOut = aExec.transform (aRequest).principalSerialized ();
      assertTrue (eMode.name () + ": " + sOut, sOut.endsWith (">6</r>"));
    }

    // Unbounded recursion ends with XPDY0130 on the calling thread as well
    final XsltExecutable aDeep = XsltCompiler.compile (XsltTestHelper.SHEET +
                                                       "<xsl:template match='/'><xsl:call-template name='t'/></xsl:template>" +
                                                       "<xsl:template name='t'><x/><xsl:call-template name='t'/></xsl:template>" +
                                                       XsltTestHelper.END,
                                                       new XsltCompileOptions ());
    try
    {
      aDeep.transform (new XsltTransformRequest ().setGlobalContextItem (aDoc)
                                                  .setThreading (EThreading.CALLING_THREAD));
      fail ();
    }
    catch (final XPathException ex)
    {
      assertEquals ("XPDY0130", ex.getCode ());
    }
  }

  @Test
  public void testConcurrentPool () throws Exception
  {
    final IXdmNode aDoc = XsltTestHelper.parse ("<d><v>1</v><v>2</v></d>");
    final XsltExecutable aExec = XsltCompiler.compile (SHEET, new XsltCompileOptions ());
    final ExecutorService aCallers = Executors.newFixedThreadPool (8);
    try
    {
      final List <Future <String>> aResults = new ArrayList <> ();
      for (int i = 0; i < 400; ++i)
        aResults.add (aCallers.submit ( () -> aExec.transform (new XsltTransformRequest ().setGlobalContextItem (aDoc)
                                                                                          .setThreading (EThreading.THREAD_POOL))
                                                   .principalSerialized ()));
      for (final Future <String> aResult : aResults)
        assertTrue (aResult.get ().endsWith (">3</r>"));
    }
    finally
    {
      aCallers.shutdown ();
    }
  }

  @Test
  public void testPoolInterruptedWhileWaiting () throws Exception
  {
    // A caller interrupted while it waits gets FOER0000 with the flag set; the run goes on
    final CountDownLatch aStarted = new CountDownLatch (1);
    final CountDownLatch aRelease = new CountDownLatch (1);
    final CountDownLatch aFinished = new CountDownLatch (1);
    final Thread aCaller = Thread.currentThread ();
    final Thread aInterrupter = new Thread ( () -> {
      try
      {
        aStarted.await ();
        // Past the spinning of the caller, so that it is parked
        Thread.sleep (20);
        aCaller.interrupt ();
      }
      catch (final InterruptedException ex)
      {
        Thread.currentThread ().interrupt ();
      }
    });
    aInterrupter.start ();
    try
    {
      LargeStackRunner.run ( () -> {
        aStarted.countDown ();
        try
        {
          aRelease.await ();
        }
        catch (final InterruptedException ex)
        {
          Thread.currentThread ().interrupt ();
        }
        aFinished.countDown ();
        return "x";
      }, "phoxtrot-test", EThreading.THREAD_POOL);
      fail ();
    }
    catch (final XPathException ex)
    {
      assertEquals ("FOER0000", ex.getCode ());
    }
    assertTrue (Thread.interrupted ());
    aInterrupter.join ();
    aRelease.countDown ();
    assertTrue (aFinished.await (10, TimeUnit.SECONDS));
  }

  @Test
  public void testPoolReusesIdleThreads () throws Exception
  {
    // Consecutive runs of one caller take an idle thread instead of starting a new one. The worker of
    // the run before may not be idle again yet when the next run starts (it hands the result over
    // first), so on a busy machine other idle threads of the pool are taken too: only a bound far
    // below one thread per run is independent of the scheduling
    final Set <Thread> aThreads = new HashSet <> ();
    for (int i = 0; i < 200; ++i)
      aThreads.add (LargeStackRunner.run (Thread::currentThread, "phoxtrot-test", EThreading.THREAD_POOL));
    assertTrue (aThreads.toString (), aThreads.size () <= 16);

    // Runs longer than the spinning of the idle threads and their callers, concurrently
    final ExecutorService aCallers = Executors.newFixedThreadPool (8);
    try
    {
      final List <Future <Integer>> aResults = new ArrayList <> ();
      for (int i = 0; i < 200; ++i)
      {
        final int n = i;
        aResults.add (aCallers.submit ( () -> LargeStackRunner.run ( () -> {
          try
          {
            Thread.sleep (n % 3);
          }
          catch (final InterruptedException ex)
          {
            Thread.currentThread ().interrupt ();
          }
          return Integer.valueOf (n);
        }, "phoxtrot-test", EThreading.THREAD_POOL)));
      }
      for (int i = 0; i < 200; ++i)
        assertEquals (i, aResults.get (i).get ().intValue ());
    }
    finally
    {
      aCallers.shutdown ();
    }
  }
}
