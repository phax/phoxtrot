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
package com.helger.phoxtrot.xpath.fn;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

import org.jspecify.annotations.NonNull;

import com.helger.annotation.concurrent.Immutable;
import com.helger.annotation.style.PresentForCodeCoverage;
import com.helger.phoxtrot.xpath.value.XdmAtomic;
import com.helger.phoxtrot.xpath.value.XdmSequence;

/**
 * Function family: the trigonometric and exponential functions in the math
 * namespace (math:pi, exp, exp10, log, log10, pow, sqrt, sin, cos, tan, asin,
 * acos, atan, atan2). {@link StrictMath} is used throughout, so the results do
 * not depend on the platform.
 *
 * @author Philip Helger
 */
@Immutable
public final class FnMath
{
  /** 2^53: below it every integral double is exact as a long and vice versa. */
  private static final double TWO_POW_53 = 9007199254740992d;
  /** The largest exponent the exact power takes (a bound of its cost). */
  private static final long MAX_EXACT_EXPONENT = 1L << 31;
  /** The largest number of bits of base times exponent the exact power takes (a bound of its cost). */
  private static final long MAX_EXACT_POWER_BITS = 1L << 16;
  /** The smallest positive value that rounds to infinity: Double.MAX_VALUE plus half an ulp. */
  private static final BigDecimal OVERFLOW_THRESHOLD = new BigDecimal (Double.MAX_VALUE).add (new BigDecimal (Math.ulp (Double.MAX_VALUE)).multiply (new BigDecimal ("0.5")));
  private static final BigDecimal HALF = new BigDecimal ("0.5");

  @PresentForCodeCoverage
  private static final FnMath INSTANCE = new FnMath ();

  private FnMath ()
  {}

  /**
   * Apply a function of one double to the optional first argument.
   *
   * @param aArgs
   *        The arguments; the first is <code>xs:double?</code>.
   * @param aOp
   *        The operation.
   * @return The empty sequence for an empty argument, otherwise the result as
   *         xs:double.
   */
  @NonNull
  private static XdmSequence _unary (@NonNull final List <XdmSequence> aArgs, @NonNull final DoubleUnaryOperator aOp)
  {
    final XdmSequence aArg = aArgs.get (0);
    if (aArg.isEmpty ())
      return XdmSequence.EMPTY;
    return XdmSequence.of (XdmAtomic.dbl (aOp.applyAsDouble (((XdmAtomic) aArg.get (0)).getAsDouble ())));
  }

  /**
   * @return The value halfway between two adjacent finite doubles, exactly.
   */
  @NonNull
  private static BigDecimal _midpoint (final double dLow, final double dHigh)
  {
    return new BigDecimal (dLow).add (new BigDecimal (dHigh)).multiply (HALF);
  }

  /**
   * @return <code>true</code> if the last bit of the significand is set (round half to even).
   */
  private static boolean _isOdd (final double d)
  {
    return (Double.doubleToRawLongBits (d) & 1) != 0;
  }

  /**
   * The double nearest to 1/P (ties to even), found from a close candidate by comparing P with the
   * reciprocals of the midpoints to the neighbouring doubles, exactly.
   *
   * @param aP
   *        A positive exact value.
   * @return The correctly rounded reciprocal, possibly 0 or infinity.
   */
  private static double _reciprocalCorrectlyRounded (@NonNull final BigDecimal aP)
  {
    double d = BigDecimal.ONE.divide (aP, new MathContext (40, RoundingMode.HALF_EVEN)).doubleValue ();
    if (Double.isInfinite (d))
      d = Double.MAX_VALUE;
    // The candidate is at most one double off; the loop moves it at most twice
    for (int i = 0; i < 4; ++i)
    {
      // 1/P above the upper midpoint (P * mid < 1), or on it with an odd candidate: move up
      final BigDecimal aHigh = d == Double.MAX_VALUE ? OVERFLOW_THRESHOLD : _midpoint (d, Math.nextUp (d));
      final int nHigh = aP.multiply (aHigh).compareTo (BigDecimal.ONE);
      if (nHigh < 0 || (nHigh == 0 && (d == Double.MAX_VALUE || _isOdd (d))))
      {
        if (d == Double.MAX_VALUE)
          return Double.POSITIVE_INFINITY;
        d = Math.nextUp (d);
        continue;
      }
      // 1/P below the lower midpoint (P * mid > 1), or on it with an odd candidate: move down
      if (d > 0)
      {
        final int nLow = aP.multiply (_midpoint (Math.nextDown (d), d)).compareTo (BigDecimal.ONE);
        if (nLow > 0 || (nLow == 0 && _isOdd (d)))
        {
          d = Math.nextDown (d);
          continue;
        }
      }
      return d;
    }
    return d;
  }

  /**
   * A finite base other than 0 to the power of a whole exponent, correctly rounded as IEEE 754-2008
   * section 9.2 asks of pown and pow (F&amp;O 3.1 section 4.8: the functions are specified by reference
   * to it): 10^-5 is exactly the double 1.0E-5, which {@link StrictMath#pow} misses by one ulp.
   *
   * @param x
   *        The base, finite and not 0.
   * @param n
   *        The exponent, not 0.
   * @return The power, or NaN if the exact power would cost too much (the caller then takes
   *         {@link StrictMath#pow}).
   */
  private static double _powIntegral (final double x, final long n)
  {
    final double dAbs = Math.abs (x);
    final long nAbs = Math.abs (n);
    final boolean bNegate = x < 0 && (nAbs & 1) != 0;
    double ret = Double.NaN;
    // Fast path: an integral base whose power is exact as a double (10^5); its
    // reciprocal is one correctly rounded division
    if (dAbs < TWO_POW_53 && dAbs == Math.rint (dAbs) && nAbs <= 64)
    {
      final long nBase = (long) dAbs;
      long nPow = 1;
      boolean bExact = true;
      for (long i = 0; i < nAbs; ++i)
      {
        final long nHigh = Math.multiplyHigh (nPow, nBase);
        nPow *= nBase;
        if (nHigh != 0 || nPow < 0 || nPow > (1L << 53))
        {
          bExact = false;
          break;
        }
      }
      if (bExact)
        ret = n > 0 ? (double) nPow : 1.0 / nPow;
    }
    if (Double.isNaN (ret))
    {
      final BigDecimal aBase = new BigDecimal (dAbs);
      if ((long) aBase.unscaledValue ().bitLength () * nAbs > MAX_EXACT_POWER_BITS)
        return Double.NaN;
      final BigDecimal aPow = aBase.pow ((int) nAbs);
      ret = n > 0 ? aPow.doubleValue () : _reciprocalCorrectlyRounded (aPow);
    }
    return bNegate ? -ret : ret;
  }

  /**
   * math:pow with the special cases of F&amp;O 3.1 section 4.8.6, which follow
   * IEEE 754-2008 <code>pow</code> and differ from {@link StrictMath#pow} for a
   * base of +1 or -1. A whole exponent of a finite base other than 0 gives the
   * correctly rounded power where its exact value is cheap enough to compute
   * ({@link #_powIntegral(double, long)}).
   *
   * @param x
   *        Base.
   * @param y
   *        Exponent.
   * @return x<sup>y</sup>
   */
  static double pow (final double x, final double y)
  {
    if (y == 0)
      return 1;
    if (x == 1)
      return 1;
    if (x == -1 && Double.isInfinite (y))
      return 1;
    if (x != 0 && Double.isFinite (x) && y == Math.rint (y) && Math.abs (y) <= MAX_EXACT_EXPONENT)
    {
      final double ret = _powIntegral (x, (long) y);
      if (!Double.isNaN (ret))
        return ret;
    }
    return StrictMath.pow (x, y);
  }

  /**
   * Register the functions of F&amp;O 3.1 section 4.8 in the math namespace:
   * <code>math:pi()</code> ({@link Math#PI}), <code>math:exp</code>,
   * <code>math:exp10</code> (as {@link #pow(double, double)} with base 10),
   * <code>math:log</code>, <code>math:log10</code>, <code>math:sqrt</code>,
   * <code>math:sin</code>, <code>math:cos</code>, <code>math:tan</code>,
   * <code>math:asin</code>, <code>math:acos</code>, <code>math:atan</code>
   * (all <code>(xs:double?) as xs:double?</code>, empty for an empty
   * argument), <code>math:pow($x as xs:double?, $y as xs:numeric) as
   * xs:double?</code> (empty if <code>$x</code> is empty) and
   * <code>math:atan2($y as xs:double, $x as xs:double) as xs:double</code>.
   * None of them raises an error; NaN and the infinities follow
   * {@link StrictMath}.
   *
   * @param aLib
   *        The library to register into.
   */
  public static void register (@NonNull final FunctionLibrary aLib)
  {
    final String sNS = FunctionLibrary.NS_MATH;
    aLib.register (sNS, "pi", "() as xs:double", (aCtx, aArgs) -> XdmSequence.of (XdmAtomic.dbl (Math.PI)));
    aLib.register (sNS, "exp", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::exp));
    aLib.register (sNS,
                   "exp10",
                   "(xs:double?) as xs:double?",
                   (aCtx, aArgs) -> _unary (aArgs, d -> pow (10, d)));
    aLib.register (sNS, "log", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::log));
    aLib.register (sNS, "log10", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::log10));
    aLib.register (sNS, "sqrt", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::sqrt));
    aLib.register (sNS, "sin", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::sin));
    aLib.register (sNS, "cos", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::cos));
    aLib.register (sNS, "tan", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::tan));
    aLib.register (sNS, "asin", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::asin));
    aLib.register (sNS, "acos", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::acos));
    aLib.register (sNS, "atan", "(xs:double?) as xs:double?", (aCtx, aArgs) -> _unary (aArgs, StrictMath::atan));
    aLib.register (sNS, "pow", "(xs:double?, xs:numeric) as xs:double?", (aCtx, aArgs) -> {
      final XdmSequence aX = aArgs.get (0);
      if (aX.isEmpty ())
        return XdmSequence.EMPTY;
      final double x = ((XdmAtomic) aX.get (0)).getAsDouble ();
      final double y = ((XdmAtomic) aArgs.get (1).get (0)).getAsDouble ();
      return XdmSequence.of (XdmAtomic.dbl (pow (x, y)));
    });
    aLib.register (sNS, "atan2", "(xs:double, xs:double) as xs:double", (aCtx, aArgs) -> {
      final double y = ((XdmAtomic) aArgs.get (0).get (0)).getAsDouble ();
      final double x = ((XdmAtomic) aArgs.get (1).get (0)).getAsDouble ();
      return XdmSequence.of (XdmAtomic.dbl (StrictMath.atan2 (y, x)));
    });
  }
}
