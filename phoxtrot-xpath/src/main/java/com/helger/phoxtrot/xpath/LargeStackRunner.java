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
package com.helger.phoxtrot.xpath;

import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.concurrent.ThreadSafe;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.base.enforce.ValueEnforcer;
import com.helger.base.wrapper.Wrapper;

/**
 * Runs compilations, transformations and XPath evaluations on a thread with a large stack: template
 * and function recursion follows the input, and the depth limits (10,000 nested templates or
 * functions) must be reachable without overflowing the Java stack. A stack overflow that still
 * happens becomes XPDY0130. Which thread is used is chosen by {@link EThreading}. A plain XPath
 * caller wraps its evaluation, e.g.
 * <code>LargeStackRunner.run (() -&gt; aXPath.evaluate (aCtx), "my-xpath", EThreading.THREAD_POOL)</code>.
 *
 * @author Philip Helger
 */
@Immutable
public final class LargeStackRunner
{
  /**
   * Default stack size of the worker threads (reserved address space, committed on use). The size
   * in use is {@link #getStackSize()}.
   */
  public static final long STACK_SIZE = 2L * 1024 * 1024 * 1024;

  /**
   * The system property that sets the stack size of the worker threads in bytes, read once when
   * the class is loaded; values below {@link #MIN_STACK_SIZE} or that are no number are ignored.
   * A stack overflow commits the whole stack, and unwinding it through JIT-compiled frames takes
   * native memory of several times the stack size (measured on JDK 21 and 25: about 1.4 GB for a
   * 256 MB stack of small frames), which the JVM keeps for reuse; so a host with little memory, or a
   * test run that provokes overflows on purpose, may set a smaller size at the price of a lower
   * nesting limit.
   *
   * @since 0.6.0
   */
  public static final String SYSTEM_PROPERTY_STACK_SIZE = "phoxtrot.stack.size";

  /**
   * The smallest stack size {@link #SYSTEM_PROPERTY_STACK_SIZE} can set.
   *
   * @since 0.6.0
   */
  public static final long MIN_STACK_SIZE = 16L * 1024 * 1024;

  /** The stack size in use, from {@link #SYSTEM_PROPERTY_STACK_SIZE} or {@link #STACK_SIZE}. */
  private static final long CONFIGURED_STACK_SIZE = _getConfiguredStackSize ();

  /** Seconds a pool thread is kept without a call. */
  private static final long POOL_KEEP_ALIVE_SECONDS = 60;

  /** Nanoseconds a pool thread and its caller spin before they park. */
  private static final long POOL_SPIN_NANOS = 50_000;

  @PresentForCodeCoverage
  private static final LargeStackRunner INSTANCE = new LargeStackRunner ();

  private LargeStackRunner ()
  {}

  private static long _getConfiguredStackSize ()
  {
    final String sValue = System.getProperty (SYSTEM_PROPERTY_STACK_SIZE);
    if (sValue != null)
      try
      {
        final long nValue = Long.parseLong (sValue.trim ());
        if (nValue >= MIN_STACK_SIZE)
          return nValue;
      }
      catch (final NumberFormatException ex)
      {
        // Ignored: the default applies
      }
    return STACK_SIZE;
  }

  /**
   * @return The stack size of the worker threads in bytes: the value of
   *         {@link #SYSTEM_PROPERTY_STACK_SIZE} when the class was loaded, otherwise
   *         {@link #STACK_SIZE}.
   * @since 0.6.0
   */
  public static long getStackSize ()
  {
    return CONFIGURED_STACK_SIZE;
  }

  /** The worker threads, so that a nested run (e.g. fn:transform) stays on its thread. */
  private static final class WorkerThread extends Thread
  {
    WorkerThread (@NonNull final Runnable aRunnable, @NonNull final String sName)
    {
      super (null, aRunnable, sName, CONFIGURED_STACK_SIZE);
    }
  }

  /**
   * One run on a pool thread: the action, the calling thread that waits for it, and the outcome.
   * The worker writes the result or error before it sets the volatile done flag, so a caller that
   * sees the flag sees them.
   */
  @ThreadSafe
  private static final class PoolTask
  {
    private final Supplier <?> m_aAction;
    private final Thread m_aCaller;
    private Object m_aResult;
    private Throwable m_aError;
    private volatile boolean m_bDone;

    PoolTask (@NonNull final Supplier <?> aAction, @NonNull final Thread aCaller)
    {
      m_aAction = aAction;
      m_aCaller = aCaller;
    }

    /** Run the action on the current (pool) thread and wake the caller. */
    void execute ()
    {
      try
      {
        m_aResult = _runHere (m_aAction);
      }
      catch (final Throwable t)
      {
        m_aError = t;
      }
      m_bDone = true;
      LockSupport.unpark (m_aCaller);
    }
  }

  /**
   * A thread of the pool of {@link EThreading#THREAD_POOL}: it runs the task it was started with,
   * then waits for the next one as an idle worker, first spinning for {@link #POOL_SPIN_NANOS}
   * (the next small run of a busy caller usually comes within that time, and waking a parked
   * thread costs several microseconds), then parked; after {@link #POOL_KEEP_ALIVE_SECONDS}
   * without a task it ends.
   */
  @ThreadSafe
  private static final class PoolWorker implements Runnable
  {
    private final AtomicReference <PoolTask> m_aNext;
    private Thread m_aThread;

    PoolWorker (@NonNull final PoolTask aFirst)
    {
      m_aNext = new AtomicReference <> (aFirst);
    }

    /**
     * Hand a task to this idle worker (taken from the idle workers, so no other caller does).
     */
    void hand (@NonNull final PoolTask aTask)
    {
      m_aNext.set (aTask);
      LockSupport.unpark (m_aThread);
    }

    /**
     * Wait for the next task as an idle worker.
     *
     * @return The task, or <code>null</code> if none came within the keep alive time and the
     *         worker ends.
     */
    @Nullable
    private PoolTask _awaitNext ()
    {
      PoolHolder.IDLE.push (this);
      final long nSpinEnd = System.nanoTime () + POOL_SPIN_NANOS;
      PoolTask ret;
      while ((ret = m_aNext.getAndSet (null)) == null && System.nanoTime () < nSpinEnd)
        Thread.onSpinWait ();
      if (ret != null)
        return ret;
      final long nKeepAliveEnd = System.nanoTime () + TimeUnit.SECONDS.toNanos (POOL_KEEP_ALIVE_SECONDS);
      while ((ret = m_aNext.getAndSet (null)) == null)
      {
        final long nLeft = nKeepAliveEnd - System.nanoTime ();
        if (nLeft <= 0)
        {
          // Only a worker that is still idle may end: one a caller took gets its task
          if (PoolHolder.IDLE.remove (this))
            return null;
          LockSupport.park (this);
        }
        else
          LockSupport.parkNanos (this, nLeft);
      }
      return ret;
    }

    public void run ()
    {
      PoolTask aTask = m_aNext.getAndSet (null);
      while (aTask != null)
      {
        aTask.execute ();
        aTask = _awaitNext ();
      }
    }
  }

  /**
   * The pool of {@link EThreading#THREAD_POOL}, created on first use: daemon worker threads, as
   * many as there are concurrent calls (a call never waits for another one), each kept for
   * {@link #POOL_KEEP_ALIVE_SECONDS} after its last call. The most recently idle worker is used
   * first.
   */
  @ThreadSafe
  private static final class PoolHolder
  {
    private static final AtomicInteger THREAD_COUNTER = new AtomicInteger (0);
    private static final ConcurrentLinkedDeque <PoolWorker> IDLE = new ConcurrentLinkedDeque <> ();

    /** Run a task on an idle worker, or on a new one if none is idle. */
    static void submit (@NonNull final PoolTask aTask)
    {
      final PoolWorker aIdle = IDLE.pollFirst ();
      if (aIdle != null)
        aIdle.hand (aTask);
      else
      {
        final PoolWorker aWorker = new PoolWorker (aTask);
        final Thread aThread = new WorkerThread (aWorker, "phoxtrot-pool-" + THREAD_COUNTER.incrementAndGet ());
        aThread.setDaemon (true);
        aWorker.m_aThread = aThread;
        aThread.start ();
      }
    }
  }

  /**
   * Run an action on the current thread, a {@link StackOverflowError} turned into XPDY0130.
   */
  private static <T> T _runHere (@NonNull final Supplier <T> aAction)
  {
    try
    {
      return aAction.get ();
    }
    catch (final StackOverflowError ex)
    {
      throw new XPathException ("XPDY0130", "The processing is nested too deeply", ex);
    }
  }

  /**
   * Rethrow what an action ended with on another thread: a runtime exception or error unchanged,
   * anything else wrapped in an {@link IllegalStateException}. Nothing happens for
   * <code>null</code>.
   */
  private static void _rethrow (final Throwable aThrowable)
  {
    if (aThrowable instanceof final RuntimeException aRtEx)
      throw aRtEx;
    if (aThrowable instanceof final Error aErr)
      throw aErr;
    if (aThrowable != null)
      throw new IllegalStateException (aThrowable);
  }

  /**
   * A caller that is already interrupted does not start a run on another thread: waiting for it
   * would only notice the interrupt if the action had not finished yet (<code>Thread.join</code>
   * and <code>Future.get</code> return a finished result without checking the flag), so the outcome
   * would depend on timing. The flag stays set.
   *
   * @throws XPathException
   *         FOER0000 if the calling thread is interrupted
   */
  private static void _checkNotInterrupted ()
  {
    if (Thread.currentThread ().isInterrupted ())
      throw new XPathException ("FOER0000", "The processing was interrupted");
  }

  /**
   * Run an action on a new daemon worker thread and wait for it.
   */
  private static <T> T _runOnNewThread (@NonNull final Supplier <T> aAction, @NonNull final String sThreadName)
  {
    final Wrapper <T> aResult = new Wrapper <> ();
    final Wrapper <Throwable> aError = new Wrapper <> ();
    final Thread aThread = new WorkerThread (() -> {
      try
      {
        aResult.set (_runHere (aAction));
      }
      catch (final Throwable t)
      {
        aError.set (t);
      }
    }, sThreadName);
    aThread.setDaemon (true);
    aThread.start ();
    try
    {
      aThread.join ();
    }
    catch (final InterruptedException ex)
    {
      Thread.currentThread ().interrupt ();
      throw new XPathException ("FOER0000", "The processing was interrupted");
    }
    _rethrow (aError.get ());
    return aResult.get ();
  }

  /**
   * Run an action on a thread of the shared pool and wait for it.
   */
  @SuppressWarnings ("unchecked")
  private static <T> T _runOnPool (@NonNull final Supplier <T> aAction)
  {
    final PoolTask aTask = new PoolTask (aAction, Thread.currentThread ());
    PoolHolder.submit (aTask);
    // Optimisation: a short run is awaited by spinning, without parking the calling thread
    final long nSpinEnd = System.nanoTime () + POOL_SPIN_NANOS;
    while (!aTask.m_bDone && System.nanoTime () < nSpinEnd)
      Thread.onSpinWait ();
    while (!aTask.m_bDone)
    {
      LockSupport.park (aTask);
      // The run goes on, as on a thread of its own
      if (!aTask.m_bDone && Thread.currentThread ().isInterrupted ())
        throw new XPathException ("FOER0000", "The processing was interrupted");
    }
    _rethrow (aTask.m_aError);
    return (T) aTask.m_aResult;
  }

  /**
   * Run an action on a new daemon worker thread with a stack of {@link #getStackSize()} and wait for it
   * ({@link EThreading#NEW_THREAD}).
   *
   * @param aAction
   *        The action.
   * @param sThreadName
   *        Name of the worker thread.
   * @param <T>
   *        Result type.
   * @return The result of the action.
   * @throws XPathException
   *         XPDY0130 when the action overflows the stack, FOER0000 when the calling thread is
   *         interrupted while waiting (its interrupt flag is set again)
   * @see #run(Supplier, String, EThreading)
   */
  public static <T> T run (@NonNull final Supplier <T> aAction, @NonNull final String sThreadName)
  {
    return run (aAction, sThreadName, EThreading.NEW_THREAD);
  }

  /**
   * Run an action on the thread the mode selects and return its result. On a worker thread already
   * (a nested run started by <code>fn:transform</code>) the action runs in place, whatever the
   * mode. A {@link StackOverflowError} of the action becomes XPDY0130; any other runtime exception
   * or error is rethrown unchanged on the calling thread.
   *
   * @param aAction
   *        The action.
   * @param sThreadName
   *        Name of a new worker thread ({@link EThreading#NEW_THREAD}).
   * @param eThreading
   *        The thread to run on.
   * @param <T>
   *        Result type.
   * @return The result of the action.
   * @throws XPathException
   *         XPDY0130 when the action overflows the stack, FOER0000 when the calling thread is
   *         interrupted before a run on another thread starts (the action is not started) or while
   *         waiting for it (the action goes on); its interrupt flag is set in both cases
   */
  public static <T> T run (@NonNull final Supplier <T> aAction,
                           @NonNull final String sThreadName,
                           @NonNull final EThreading eThreading)
  {
    ValueEnforcer.notNull (eThreading, "Threading");
    // Already on a worker thread (a transformation started by fn:transform):
    // run in place; the shared depth budget bounds the nesting
    if (Thread.currentThread () instanceof WorkerThread)
      return aAction.get ();
    return switch (eThreading)
    {
      case NEW_THREAD ->
      {
        _checkNotInterrupted ();
        yield _runOnNewThread (aAction, sThreadName);
      }
      case THREAD_POOL ->
      {
        _checkNotInterrupted ();
        yield _runOnPool (aAction);
      }
      case CALLING_THREAD -> _runHere (aAction);
    };
  }
}
